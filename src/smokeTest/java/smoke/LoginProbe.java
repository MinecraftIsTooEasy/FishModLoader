package smoke;

import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.minecraft.CryptManager;
import net.minecraft.Packet2ClientProtocol;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.network.FMLClientProtocol;
import net.xiaoyu233.fml.network.LoginModCheck;
import net.xiaoyu233.fml.util.RemoteModInfo;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

final class LoginProbe {
    static void verify() throws Exception {
        checkRoundTrip();
        checkMatching();
        checkInvalidPackets();
    }

    private static void checkEncryptedStream(byte[] packet) throws Exception {
        var key = CryptManager.createNewSharedKey();
        var bytes = new ByteArrayOutputStream();
        try (var out = CryptManager.encryptOuputStream(key, bytes)) {
            out.write(packet, 0, 1);
            out.flush();
            out.write(packet, 1, packet.length - 1);
        }
        // Compare with the Java provider so a matching change on both sides cannot hide a wire change.
        var reference = Cipher.getInstance("AES/CFB8/NoPadding");
        reference.init(Cipher.ENCRYPT_MODE, key, new IvParameterSpec(key.getEncoded()));
        byte[] encrypted = reference.doFinal(packet);
        if (!Arrays.equals(encrypted, bytes.toByteArray())) throw new AssertionError("Encrypted wire format changed");
        try (var in = CryptManager.decryptInputStream(key, new ByteArrayInputStream(encrypted))) {
            if (!Arrays.equals(packet, in.readAllBytes())) throw new AssertionError("Encrypted input mismatch");
        }
    }

    private static void checkRoundTrip() throws Exception {
        var outbound = new Packet2ClientProtocol(78, "Player", "localhost", 25565);
        var protocol = (FMLClientProtocol) outbound;
        if (!protocol.getSignatures().equals(List.of("FishModLoader"))) {
            throw new AssertionError("Legacy login signature changed");
        }
        protocol.getSignatures().add("附加标记");
        var bytes = new ByteArrayOutputStream();
        outbound.writePacketData(new DataOutputStream(bytes));
        String local = FishLoader.getModsJson().toString();
        String wire = local.replace("\"modId\":\"fishloader\"", "\"modId\":\"fishmodloader\"");
        if (wire.equals(local) || local.contains("\"modId\":\"fishmodloader\"")) {
            throw new AssertionError("Expected only the canonical loader ID in the registry");
        }
        var expected = legacyPacket(wire, "FishModLoader", "附加标记");
        if (!Arrays.equals(bytes.toByteArray(), expected)) {
            throw new AssertionError("Login wire format changed");
        }

        checkEncryptedStream(expected);
        var inbound = new Packet2ClientProtocol();
        read(inbound, expected);
        var decoded = (FMLClientProtocol) inbound;
        if (inbound.getProtocolVersion() != 78 || !inbound.getUsername().equals("Player")
                || !decoded.getSignatures().equals(protocol.getSignatures())
                || !RemoteModInfo.writeToJson(decoded.getModInfos()).toString().equals(wire)) {
            throw new AssertionError("Incorrect login round trip");
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            if (LoginModCheck.check(decoded, true).isPresent()) {
                throw new AssertionError("Matching clients must pass independent login checks");
            }
        }

        read(inbound, legacyPacket(local, "FishModLoader"));
        if (LoginModCheck.check(decoded, true).isPresent()) throw new AssertionError("Canonical login ID rejected");

        String legacy = """
                [{"modId":"fishmodloader","version":"3.4.2","env":"UNIVERSAL"}]
                """;
        read(inbound, legacyPacket(legacy, "FishModLoader"));
        if (!decoded.getSignatures().equals(List.of("FishModLoader"))
                || !RemoteModInfo.writeToJson(decoded.getModInfos()).toString().equals(legacy.strip())
                || !LoginModCheck.check(decoded, true).orElseThrow().contains("fishmodloader 版本过低")) {
            throw new AssertionError("Reading another packet must replace all previous login data");
        }
        read(inbound, legacyPacket(legacy, "other"));
        if (LoginModCheck.check(decoded, false).isPresent()) {
            throw new AssertionError("Other protocols must retain their original handling");
        }
    }

    private static void checkMatching() throws VersionParsingException {
        var version = Version.parse("2.0.0");
        var common = new RemoteModInfo(ModEnvironment.UNIVERSAL, version, "common");
        var serverOnly = new RemoteModInfo(ModEnvironment.SERVER, version, "server");
        var clientOnly = new RemoteModInfo(ModEnvironment.CLIENT, version, "client");
        var extra = new RemoteModInfo(ModEnvironment.UNIVERSAL, version, "extra");
        var server = List.of(common, serverOnly);
        var client = List.of(common, clientOnly);
        if (!LoginModCheck.compare(server, client, true).isEmpty()
                || !LoginModCheck.compare(List.of(common, clientOnly), List.of(common), false).isEmpty()) {
            throw new AssertionError("Side-specific mods must not be required on the other side");
        }
        var denied = LoginModCheck.compare(server, client, false);
        if (denied.size() != 1 || !denied.getFirst().contains("客户端模组 client")) {
            throw new AssertionError("Incorrect client-only policy " + denied);
        }
        var differences = LoginModCheck.compare(server, List.of(extra), true);
        if (differences.size() != 2 || !differences.getFirst().contains("额外安装了模组 extra")
                || !differences.getLast().contains("缺少模组 common 2.0.0")) {
            throw new AssertionError("Incorrect extra/missing mods " + differences);
        }
        var missing = LoginModCheck.compare(List.of(extra, common), List.of(), false);
        if (!missing.equals(List.of("客户端缺少模组 common 2.0.0", "客户端缺少模组 extra 2.0.0"))) {
            throw new AssertionError("Missing mods should be sorted by ID " + missing);
        }
        var newer = new RemoteModInfo(ModEnvironment.UNIVERSAL, Version.parse("2.1.0"), "common");
        var mismatch = LoginModCheck.compare(server, List.of(newer), false);
        if (!mismatch.equals(List.of("客户端模组 common 版本过高，需要 2.0.0，当前为 2.1.0"))) {
            throw new AssertionError("Incorrect version diagnostic " + mismatch);
        }
    }

    private static void checkInvalidPackets() throws Exception {
        var packet = new Packet2ClientProtocol();
        for (String json : List.of("[null]", "[{}]", """
                [{"modId":"example","version":"1","env":"UNKNOWN"}]
                """)) {
            read(packet, legacyPacket(json, "FishModLoader"));
            if (!LoginModCheck.check((FMLClientProtocol) packet, true).orElseThrow().contains("格式错误")) {
                throw new AssertionError("Expected a mod metadata error");
            }
        }
        expectReadFailure(legacyPacket("{}", "FishModLoader"));
        expectReadFailure(legacyPacket("[", "FishModLoader"));
        var negative = legacyPacket("[]");
        Arrays.fill(negative, negative.length - Integer.BYTES, negative.length, (byte) -1);
        expectReadFailure(negative);
        var complete = legacyPacket("[]", "FishModLoader");
        expectReadFailure(Arrays.copyOf(complete, complete.length - 1));
    }

    private static void expectReadFailure(byte[] bytes) throws IOException {
        try {
            read(new Packet2ClientProtocol(), bytes);
            throw new AssertionError("Expected invalid packet to fail during decoding");
        } catch (IOException expected) {
            // Transport errors should follow the game's IOException path.
        }
    }

    private static void read(Packet2ClientProtocol packet, byte[] bytes) throws IOException {
        var input = new DataInputStream(new ByteArrayInputStream(bytes));
        packet.readPacketData(input);
        if (input.available() != 0) throw new AssertionError("Unread login bytes");
    }

    // Independent fixture for the original MITE packet and the appended loader fields.
    private static byte[] legacyPacket(String json, String... signatures) throws IOException {
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.writeByte(78);
        writeString(out, "Player:1.6.4:R196");
        writeString(out, "localhost");
        out.writeInt(25565);
        writeString(out, json);
        out.writeInt(signatures.length);
        for (String signature : signatures) writeString(out, signature);
        return bytes.toByteArray();
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        out.writeShort(value.length());
        out.writeChars(value);
    }
}
