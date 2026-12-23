package org.moddedmite.fishloader.builtin;

import net.xiaoyu233.fml.classloading.KnotClassLoaderInterface;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertSame;

class LegacyClassRoutingTest {
    @Test
    void routesNestedClassesWithoutOpeningSimilarNames() throws Exception {
        var knot = KnotClassLoaderInterface.create();
        Path source = Path.of(LegacyBridge.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        knot.setValidParentClassPath(Set.of(source));
        knot.addCodeSource(source);
        knot.blockClassPrefix(getClass().getPackageName() + ".");
        knot.whitelistClassFamily(LegacyBridge.class.getName());

        var game = knot.getClassLoader();
        assertSame(game, game.loadClass(LegacyBridge.class.getName()).getClassLoader());
        assertSame(game, game.loadClass(LegacyBridge.Nested.class.getName()).getClassLoader());
        assertSame(LegacyBridgeHelper.class, game.loadClass(LegacyBridgeHelper.class.getName()));
    }
}

class LegacyBridge {
    static class Nested {}
}

class LegacyBridgeHelper {}
