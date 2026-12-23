package org.moddedmite.fishloader.gradle;

import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class BuiltinPluginTest {
    @TempDir Path root;

    private GradleRunner project(String id, String source, String extra) throws IOException {
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = '" + id + "'");
        Files.writeString(root.resolve("build.gradle"), """
                plugins { id 'org.moddedmite.fishloader.builtin' }
                fishBuiltin {
                    modulesDirectory.set(layout.projectDirectory.dir('out'))
                    sharedApi.from(files(project.property('shared')))
                    internalClasses.from(files(project.property('parents').split(File.pathSeparator)))
                    checker.from(files(project.property('checkerJar')))
                    grants.set(project.property('policy').tokenize())
                }
                """ + extra);
        var dir = Files.createDirectories(root.resolve("src/main/java"));
        Files.writeString(dir.resolve("Consumer.java"), source);
        return GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath()
                .withArguments(":compileJava", "--offline", "--no-build-cache",
                        "-Pshared=" + System.getProperty("builtin.shared"),
                        "-Pparents=" + System.getProperty("builtin.internal"),
                        "-PcheckerJar=" + System.getProperty("builtin.checker"),
                        "-Ppolicy=" + System.getProperty("builtin.grants." + id));
    }

    private void rejected(GradleRunner runner, String reason) {
        var result = runner.buildAndFail();
        assertNotNull(result.task(":compileJava"), result.getOutput());
        assertEquals(TaskOutcome.FAILED, result.task(":compileJava").getOutcome(), result.getOutput());
        assertTrue(result.getOutput().contains(reason), result.getOutput());
    }

    private Path write(String path, String content) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }

    private GradleRunner graph(String type) throws IOException {
        var runner = project("fish-menu", "class Consumer { " + type + " value; }", """
                subprojects {
                    apply plugin: 'org.moddedmite.fishloader.builtin'
                    fishBuiltin.modulesDirectory.set(rootProject.layout.projectDirectory.dir('out'))
                    fishBuiltin.sharedApi.from(files(project.property('shared')))
                }
                allprojects { mod -> mod.fishBuiltin.connectApis(mod.file('builtin.json'), rootProject.childProjects) }
                """);
        write("settings.gradle", "rootProject.name = 'fish-menu'\ninclude 'fish-middle', 'fish-leaf'");
        write("builtin.json", """
                {"depends":{"fish-middle":"*", "java":">=25"}}
                """);
        write("fish-middle/builtin.json", """
                {"depends":{"fish-leaf":"*"}}
                """);
        write("fish-leaf/builtin.json", "{}");
        write("fish-middle/src/api/java/Export.java", """
                package org.moddedmite.fishloader.builtin.middle.api;
                public record Export(net.fabricmc.api.EnvType side) {}
                """);
        write("fish-middle/src/main/java/Hidden.java", """
                package org.moddedmite.fishloader.builtin.middle.game;
                public class Hidden {}
                """);
        write("fish-leaf/src/api/java/Leaf.java", """
                package org.moddedmite.fishloader.builtin.leaf.api;
                public interface Leaf {}
                """);
        return runner;
    }

    private static final String EXPORT = "org.moddedmite.fishloader.builtin.middle.api.Export";

    @Test
    void directApiOnlyAndRevokedEdge() throws IOException {
        var runner = graph(EXPORT);
        var result = runner.build();
        assertEquals(TaskOutcome.SUCCESS, result.task(":fish-middle:compileApiJava").getOutcome());
        assertNull(result.task(":fish-middle:compileJava"));
        assertNull(result.task(":fish-leaf:compileApiJava"));
        write("builtin.json", "{\"depends\":{}}");
        rejected(runner, EXPORT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"org.moddedmite.fishloader.builtin.middle.game.Hidden",
            "org.moddedmite.fishloader.builtin.leaf.api.Leaf"})
    void implementationsAndTransitiveExportsAreInvisible(String type) throws IOException {
        rejected(graph(type), type);
    }

    @Test
    void handshakeCannotReadTheLegacyContainerMap() throws IOException {
        rejected(project("fish-handshake", """
                class Consumer { Object map = net.xiaoyu233.fml.FishLoader.getModsMapForLoginCheck(); }
                """, ""), "fish-handshake cannot access net.xiaoyu233.fml.FishLoader#getModsMapForLoginCheck()");
    }

    @Test
    void constantsCheckedBeforeInlining() throws IOException {
        rejected(project("fish-menu", """
                import static net.xiaoyu233.fml.util.Constants.LOGIN_SIGNATURE;
                class Consumer { static final String VALUE = LOGIN_SIGNATURE; }
                """, ""), "fish-menu cannot access net.xiaoyu233.fml.util.Constants#LOGIN_SIGNATURE");
    }
}
