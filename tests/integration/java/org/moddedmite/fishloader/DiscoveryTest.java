package org.moddedmite.fishloader;

import net.fabricmc.loader.impl.util.SystemProperties;
import net.xiaoyu233.fml.DiscoveryProbe.Source;
import net.xiaoyu233.fml.DiscoveryProbe;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junitpioneer.jupiter.RestoreSystemProperties;
import org.junitpioneer.jupiter.SetSystemProperty;
import org.moddedmite.fishloader.builtin.DiscoveryPolicy;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@RestoreSystemProperties
class DiscoveryTest {
    @TempDir Path root;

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
    @SetSystemProperty(key = SystemProperties.DISABLE_MOD_IDS, value = "fish-legacy")
    void disablesFallbacks(Source source, String winner) throws Exception {
        DiscoveryProbe.checkSelection(root.resolve("valid"), source, winner, false, false);
        DiscoveryProbe.checkSelection(root.resolve("broken"), source, winner, true, false);
    }

    @Test
    void ignoresExternalCatalogsWhenPackaged() {
        // The integration classpath includes an invalid index ahead of the loader archive.
        String resource = "META-INF/fishloader/builtins/index.json";
        assertThat(DiscoveryPolicy.class.getClassLoader().resources(resource)).hasSize(2);
        System.setProperty("fishloader.builtinResources", root.toString());
        assertThat(DiscoveryPolicy.load().names())
                .containsExactly(DiscoveryProbe.FISH, DiscoveryProbe.FML, DiscoveryProbe.FABRIC);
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
