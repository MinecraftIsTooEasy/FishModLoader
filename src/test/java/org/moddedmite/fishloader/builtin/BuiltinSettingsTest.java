package org.moddedmite.fishloader.builtin;

import com.google.gson.JsonParser;
import net.xiaoyu233.fml.config.LoaderConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BuiltinSettingsTest {
    private static BuiltinModule module(String id, String key) {
        var doc = JsonParser.parseString("""
                {"schema":1,"kind":"mod","required":false,"environment":"client",
                 "depends":{"fishloader":"*"},"mixins":[],"entrypoints":{},
                 "settings":[{"key":"%s","default":false,"comment":"test"}]}
                """.formatted(key)).getAsJsonObject();
        doc.addProperty("id", id);
        return BuiltinModule.parse(id, doc);
    }

    private static BuiltinSettings assemble(BuiltinModule... extra) {
        var modules = new ArrayList<>(BuiltinCatalog.load().modules());
        modules.addAll(List.of(extra));
        return new BuiltinSettings(new BuiltinCatalog(List.of(), modules));
    }

    @Test
    void sharesHandlesAndChecksOwners() {
        assertSame(LoaderConfig.TNT_FIX, BuiltinSettings.flag("fish-fixes", "Fix.TNTFix"));
        assertThrows(IllegalArgumentException.class, () -> BuiltinSettings.flag("fish-debug", "Fix.TNTFix"));
        assertThrows(IllegalArgumentException.class, () -> BuiltinSettings.flag("fish-probe", "Probe.enabled"));
        var settings = assemble(module("sample", "Debug.extra"));
        assertFalse(settings.lookup("sample", "Debug.extra").get());
        assertThrows(IllegalArgumentException.class, () -> new BuiltinSettings(new BuiltinCatalog(List.of(), List.of())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Fix.TNTFix", "Fix", "Fix.TNTFix.child", "Debug.debug", "Debug.DumpClass.custom",
            "Debug", "Bad..key", "Bad._comment", "config_version", "Bad."})
    void rejectsCollisionsAndInvalidKeys(String key) {
        var error = assertThrows(IllegalArgumentException.class, () -> assemble(module("sample", key)));
        assertTrue(error.getMessage().contains("sample/builtin.json") && error.getMessage().contains(key), error::getMessage);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Extra.flag", "Extra.flag.child", "Extra"})
    void reportsBothOwnersAcrossInactiveModules(String key) {
        var error = assertThrows(IllegalArgumentException.class, () ->
                assemble(module("alpha", "Extra.flag"), module("beta", key)));
        assertTrue(error.getMessage().contains("alpha") && error.getMessage().contains("beta"), error::getMessage);
    }
}
