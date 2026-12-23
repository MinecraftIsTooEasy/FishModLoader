package net.xiaoyu233.fml.network;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.VersionParsingException;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.util.Constants;
import net.xiaoyu233.fml.util.RemoteModInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Checks the mod list only for peers using the legacy FishModLoader handshake. */
public final class LoginModCheck {
    private LoginModCheck() {}

    public static Optional<String> check(FMLClientProtocol packet, boolean allowClientMods) {
        if (!packet.getSignatures().contains(Constants.LOGIN_SIGNATURE)) return Optional.empty();

        List<RemoteModInfo> client;
        try {
            client = packet.getModInfos();
        } catch (VersionParsingException e) {
            return Optional.of("客户端模组信息格式错误");
        }
        if (client == null) return Optional.empty();

        var server = FishLoader.getModsMapForLoginCheck().values().stream()
                .map(mod -> new RemoteModInfo(mod.getMetadata())).toList();
        var problems = compare(server, client, allowClientMods);
        return problems.isEmpty() ? Optional.empty() : Optional.of(String.join("\n", problems));
    }

    private static String canonicalId(String id) {
        return Constants.LEGACY_MOD_ID.equals(id) ? Constants.MOD_ID : id;
    }

    public static List<String> compare(List<RemoteModInfo> server, List<RemoteModInfo> client, boolean allowClientMods) {
        // Match both loader IDs once, and report missing mods in a stable order.
        Map<String, RemoteModInfo> remaining = new TreeMap<>();
        for (var mod : server) {
            if (mod.canBeUsedAt(EnvType.CLIENT)) remaining.put(canonicalId(mod.getModid()), mod);
        }

        List<String> problems = new ArrayList<>();
        for (var mod : client) {
            String id = mod.getModid();
            var expected = remaining.remove(canonicalId(id));
            if (expected != null) {
                int comparison = expected.getModVer().compareTo(mod.getModVer());
                if (comparison != 0) {
                    String difference = comparison > 0 ? "过低" : "过高";
                    problems.add("客户端模组 " + id + " 版本" + difference + "，需要 " + expected.getModVer()
                            + "，当前为 " + mod.getModVer());
                }
            } else if (mod.canBeUsedAt(EnvType.SERVER)) {
                problems.add("客户端额外安装了模组 " + id);
            } else if (!allowClientMods) {
                problems.add("服务端不允许添加客户端模组 " + id);
            }
        }
        for (var mod : remaining.values()) {
            if (mod.canBeUsedAt(EnvType.SERVER)) {
                problems.add("客户端缺少模组 " + mod.getModid() + " " + mod.getModVer());
            }
        }
        return problems;
    }
}
