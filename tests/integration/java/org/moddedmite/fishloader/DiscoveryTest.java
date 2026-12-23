package org.moddedmite.fishloader;

import net.fabricmc.loader.impl.util.SystemProperties;
import net.xiaoyu233.fml.DiscoveryProbe;
import net.xiaoyu233.fml.DiscoveryProbe.Source;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.moddedmite.fishloader.builtin.DiscoveryPolicy;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DiscoveryTest {
    @TempDir Path root;

    private final String disabled = System.getProperty(SystemProperties.DISABLE_MOD_IDS);

    @AfterEach
    void restoreDisabledIds() {
        if (disabled == null) System.clearProperty(SystemProperties.DISABLE_MOD_IDS);
        else System.setProperty(SystemProperties.DISABLE_MOD_IDS, disabled);
    }

    @BeforeAll
    static void captureWarnings() {
        DiscoveryProbe.startCapture();
    }

    @AfterAll
    static void releaseLogger() {
        DiscoveryProbe.stopCapture();
    }

    static Stream<Arguments> metadata() {
        return Arrays.stream(Source.values()).flatMap(source ->
                Stream.of(DiscoveryProbe.FISH, DiscoveryProbe.FML, DiscoveryProbe.FABRIC)
                        .map(name -> Arguments.of(source, name)));
    }

    @ParameterizedTest(name = "{0} selects {1}")
    @MethodSource("metadata")
    void selectsHighestPriority(Source source, String winner) throws Exception {
        DiscoveryProbe.checkSelection(root, source, winner, false);
    }

    @ParameterizedTest(name = "{0} rejects malformed {1}")
    @MethodSource("metadata")
    void rejectsBrokenWinner(Source source, String winner) throws Exception {
        DiscoveryProbe.checkSelection(root, source, winner, true);
    }

    @ParameterizedTest(name = "{0} with fish-legacy disabled and {1} present")
    @MethodSource("metadata")
    void disablesFallbacks(Source source, String winner) throws Exception {
        System.setProperty(SystemProperties.DISABLE_MOD_IDS, "fish-legacy");
        DiscoveryProbe.checkSelection(root.resolve("valid"), source, winner, false, false);
        DiscoveryProbe.checkSelection(root.resolve("broken"), source, winner, true, false);
    }

    @Test
    void ignoresExternalCatalogsWhenPackaged() {
        // The integration classpath includes an invalid index ahead of the loader archive.
        String resource = "META-INF/fishloader/builtins/index.json";
        assertEquals(2, DiscoveryPolicy.class.getClassLoader().resources(resource).count());
        String key = "fishloader.builtinResources";
        String previous = System.setProperty(key, root.toString());
        try {
            assertEquals(List.of(DiscoveryProbe.FISH, DiscoveryProbe.FML, DiscoveryProbe.FABRIC), DiscoveryPolicy.load().names());
        } finally {
            if (previous == null) System.clearProperty(key);
            else System.setProperty(key, previous);
        }
    }

    @Test
    void isolatesSuccessivePlansAndPrivateJars() throws Exception {
        DiscoveryProbe.checkIsolation(root);
    }

    @Test
    void filtersBySideAndReportsLegacyMetadata() throws Exception {
        DiscoveryProbe.checkPriority(root);
    }

    @Test
    void validatesNestedCacheAndRemovesOrphans() throws Exception {
        DiscoveryProbe.checkNested(root);
    }

    @Test
    void resolvesDuplicateVersions() throws Exception {
        DiscoveryProbe.checkVariants(root);
    }

    @Test
    void reservesDiscoveryIdsInNestedAliasesEvenOnTheOtherSide() throws Exception {
        DiscoveryProbe.checkNestedConflict(root);
    }

    @Test
    void diagnosesMixinOwnersBeforeRegistration() throws Exception {
        DiscoveryProbe.checkMixinConflict(root);
    }

    @Test
    void diagnosesAliasConflictsAndDependencies() throws Exception {
        DiscoveryProbe.checkFailures(root);
    }
}
