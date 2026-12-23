package org.moddedmite.fishloader;

import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.xiaoyu233.fml.network.LoginModCheck;
import net.xiaoyu233.fml.util.RemoteModInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static net.fabricmc.loader.api.metadata.ModEnvironment.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class LoginModCheckTest {
    private static RemoteModInfo mod(String id, ModEnvironment side) throws VersionParsingException {
        return new RemoteModInfo(side, Version.parse("2.0.0"), id);
    }

    @Test
    void comparesOnlySharedRequirements() throws Exception {
        var common = mod("common", UNIVERSAL);
        var server = List.of(common, mod("server", SERVER));
        var client = List.of(common, mod("client", CLIENT));
        assertEquals(List.of(), LoginModCheck.compare(server, client, true));
        assertEquals(List.of(), LoginModCheck.compare(client, List.of(common), false));
        assertEquals(List.of("服务端不允许添加客户端模组 client"), LoginModCheck.compare(server, client, false));
    }

    @Test
    void reportsExtrasBeforeSortedMissingMods() throws Exception {
        var common = mod("common", UNIVERSAL);
        var extra = mod("extra", UNIVERSAL);
        assertEquals(List.of("客户端额外安装了模组 extra", "客户端缺少模组 common 2.0.0"),
                LoginModCheck.compare(List.of(common, mod("server", SERVER)), List.of(extra), true));
        assertEquals(List.of("客户端缺少模组 common 2.0.0", "客户端缺少模组 extra 2.0.0"),
                LoginModCheck.compare(List.of(extra, common), List.of(), false));
    }

    @Test
    void reportsNewerClientVersion() throws Exception {
        var newer = new RemoteModInfo(UNIVERSAL, Version.parse("2.1.0"), "common");
        assertEquals(List.of("客户端模组 common 版本过高，需要 2.0.0，当前为 2.1.0"),
                LoginModCheck.compare(List.of(mod("common", UNIVERSAL)), List.of(newer), false));
    }

    @Test
    void matchesLegacyLoaderId() throws Exception {
        assertEquals(List.of(), LoginModCheck.compare(List.of(mod("fishloader", UNIVERSAL)),
                List.of(mod("fishmodloader", UNIVERSAL)), false));
    }
}
