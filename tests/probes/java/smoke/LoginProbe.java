package smoke;

import net.minecraft.CryptManager;
import net.minecraft.Packet2ClientProtocol;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.FishModLoader;
import net.xiaoyu233.fml.config.Configs;
import org.moddedmite.fishloader.builtin.handshake.HandshakeSettings;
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
import java.util.Set;

final class LoginProbe {
    static void verify() throws Exception {
        checkLoginSnapshot();
        checkRoundTrip();
        checkInvalidPackets();
    }

    private static void checkLoginSnapshot() {
        // Reproduce the pre-split call through the old facade, including the metadata constructor.
        var legacy = FishModLoader.getModsMapForLoginCheck().values().stream()
                .map(mod -> new RemoteModInfo(mod.getMetadata())).toList();
        var snapshot = FishLoader.getModInfosForLoginCheck();
        if (!RemoteModInfo.writeToJson(snapshot).equals(RemoteModInfo.writeToJson(legacy))) {
            throw new AssertionError("Login requirements or their iteration order changed");
        }
        try {
            snapshot.clear();
            throw new AssertionError("Login requirements must be read-only");
        } catch (UnsupportedOperationException expected) {
            // The legacy map remains a mutable copy.
        }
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

    // Keep the old peer's order, spelling and fields independent of both registry views.
    private static String expectedWireMods() {
        boolean ric = Boolean.getBoolean("probe.ric");
        String external = ric ? "rusted_iron_core" : "fishloader_lifecycle_probe";
        var expectedIds = Set.of("fishloader", external, "java", "minecraft", "mite");
        var actualIds = FishLoader.getModsMapForLoginCheck().keySet();
        if (!actualIds.equals(expectedIds)) throw new AssertionError("Unexpected login check IDs " + actualIds);

        var loader = entry("fishmodloader", FishLoader.VERSION);
        var java = entry("java", Integer.toString(Runtime.version().feature()));
        var minecraft = entry("minecraft", "1.6.4-mite");
        var mite = entry("mite", "196");
        var mods = ric
                ? List.of(loader, java, minecraft, mite, entry(external, FishLoader.getModContainer(external)
                        .orElseThrow().getMetadata().getVersion().getFriendlyString()))
                : List.of(loader, entry(external, "1.0.0"), java, minecraft, mite);
        return "[" + String.join(",", mods) + "]";
    }

    private static String entry(String id, String version) {
        return """
                {"modId":"%s","version":"%s","env":"UNIVERSAL"}""".formatted(id, version);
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
        String wire = expectedWireMods();
        String local = wire.replace("\"fishmodloader\"", "\"fishloader\"");
        if (!FishLoader.getModsJson().toString().equals(local)) {
            throw new AssertionError("Unexpected local login list " + FishLoader.getModsJson());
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
        for (boolean allowClientMods : List.of(true, false)) {
            if (LoginModCheck.check(decoded, allowClientMods).isPresent()) {
                throw new AssertionError("Matching clients must pass independent login checks");
            }
        }

        String withClient = wire.substring(0, wire.length() - 1) + """
                ,{"modId":"client_only","version":"1.0.0","env":"CLIENT"}]""";
        read(inbound, legacyPacket(withClient, "FishModLoader"));
        var setting = Configs.Server.ALLOW_CLIENT_MODS;
        boolean previous = setting.get();
        try {
            for (boolean allow : List.of(false, true)) {
                setting.set(allow);
                var reason = LoginModCheck.check(decoded, HandshakeSettings.allowClientMods());
                if (FishModLoader.isAllowsClientMods() != allow || reason.isPresent() == allow
                        || !allow && !reason.orElseThrow().equals("服务端不允许添加客户端模组 client_only")) {
                    throw new AssertionError("Incorrect client-only login policy");
                }
            }
        } finally {
            setting.set(previous);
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
