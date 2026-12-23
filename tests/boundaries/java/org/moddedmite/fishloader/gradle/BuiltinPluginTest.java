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
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class BuiltinPluginTest {
    @TempDir Path root;

    private GradleRunner project(String id, String source, String extra) throws IOException {
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = '" + id + "'");
        Files.writeString(root.resolve("build.gradle"), """
                plugins { id 'org.moddedmite.fishloader.builtin' }
                fishBuiltin {
                    modulesDirectory.set(layout.projectDirectory.dir('out'))
                    compileLibraries.from(files(project.property('shared')))
                    internalClasses.from(files(project.property('parents').split(File.pathSeparator)))
                    checker.from(files(project.property('checkerJar')))
                    grants.set(project.property('policy').tokenize())
                }
                """ + extra);
        var dir = Files.createDirectories(root.resolve("src/main/java"));
        Files.writeString(dir.resolve("Consumer.java"), source);
        return GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath()
                .withArguments("compileJava", "--offline", "--no-build-cache",
                        "-Pshared=" + System.getProperty("builtin.shared"),
                        "-Pparents=" + System.getProperty("builtin.internal"),
                        "-PcheckerJar=" + System.getProperty("builtin.checker"),
                        "-Ppolicy=" + System.getProperty("builtin.grants." + id));
    }

    private void rejected(GradleRunner runner, String reason) {
        var result = runner.buildAndFail();
        assertEquals(TaskOutcome.FAILED, result.task(":compileJava").getOutcome(), result.getOutput());
        assertTrue(result.getOutput().contains(reason), result.getOutput());
    }

    @Test
    void publicQueriesAndGrantedConstantCompile() throws IOException {
        var result = project("fish-menu", """
                import org.moddedmite.fishloader.api.Loader;
                import static net.xiaoyu233.fml.util.Constants.VERSION;
                class Consumer {
                    String version = VERSION;
                    boolean active = Loader.getInstance().hasMod("fish-menu");
                }
                """, "").build();
        assertEquals(TaskOutcome.SUCCESS, result.task(":compileJava").getOutcome());
    }

    @ParameterizedTest
    @ValueSource(strings = {"net.xiaoyu233.fml.relaunch.Launch", "org.moddedmite.fishloader.api.internal.LoaderAccess",
            "net.xiaoyu233.fml.config.LoaderConfig", "org.moddedmite.fishloader.config.ConfigRegistries",
            "org.spongepowered.asm.mixin.MixinEnvironment"})
    void hiddenClassesAreAbsent(String type) throws IOException {
        rejected(project("fish-menu", "class Consumer { " + type + " value; }", ""), type);
    }

    @Test
    void constantsCheckedBeforeInlining() throws IOException {
        rejected(project("fish-menu", """
                import static net.xiaoyu233.fml.util.Constants.LOGIN_SIGNATURE;
                class Consumer { static final String VALUE = LOGIN_SIGNATURE; }
                """, ""), "fish-menu cannot access net.xiaoyu233.fml.util.Constants#LOGIN_SIGNATURE");
    }

    @Test
    void probePrivilegesDoNotExtendToSkin() throws IOException {
        rejected(project("fish-skin", """
                class Consumer { Object map = net.xiaoyu233.fml.relaunch.Launch.blackboard; }
                """, ""), "fish-skin cannot access net.xiaoyu233.fml.relaunch.Launch#blackboard");
    }

    @Test
    void methodReferenceUsesDeclaringClass() throws IOException {
        rejected(project("fish-debug", """
                class Consumer { Runnable callback = net.xiaoyu233.fml.FishLoader::reloadAllConfigs; }
                """, ""), "fish-debug cannot access net.xiaoyu233.fml.FishLoader#reloadAllConfigs()");
    }

    @Test
    void overloadsAreIndependent() throws IOException {
        rejected(project("fish-fixes", """
                class Consumer { String s = net.xiaoyu233.fml.util.ReflectHelper.dyCast(String.class, "x"); }
                """, ""), "ReflectHelper#dyCast(java.lang.Class,java.lang.Object)");
    }

    @Test
    void signatureOnlyTypeIsNotAnApi() throws IOException {
        rejected(project("fish-menu", """
                class Consumer { net.fabricmc.loader.util.version.VersionParsingException error; }
                """, ""), "fish-menu cannot access net.fabricmc.loader.util.version.VersionParsingException");
    }

    @Test
    void rejectsDirectClasspathChanges() throws IOException {
        rejected(project("fish-menu", "class Consumer {}", """
                tasks.named('compileJava') { classpath += files(project.property('parents').split(File.pathSeparator)) }
                """), "fish-menu cannot add compile dependencies");
    }

    @Test
    void rejectsImplementationDependency() throws IOException {
        rejected(project("fish-menu", "class Consumer {}", """
                dependencies { implementation files(project.property('parents').split(File.pathSeparator)) }
                """), "fish-menu cannot add compile dependencies");
    }

    @Test
    void revokingAGrantRechecksUnchangedSources() throws IOException {
        var runner = project("fish-menu", """
                class Consumer { String version = net.xiaoyu233.fml.util.Constants.VERSION; }
                """, "");
        runner.build();
        var args = new ArrayList<>(runner.getArguments());
        args.removeIf(arg -> arg.startsWith("-Ppolicy="));
        args.add("-Ppolicy=net.xiaoyu233.fml.util.Constants#MOD_ID");
        rejected(runner.withArguments(args), "fish-menu cannot access net.xiaoyu233.fml.util.Constants#VERSION");

        args.set(args.size() - 1, "-Ppolicy=net.fabricmc.loader.util.version.VersionParsingException#-");
        rejected(runner.withArguments(args), "net.xiaoyu233.fml.util");
        assertFalse(Files.exists(root.resolve("out/fish-menu/internal-api/net/xiaoyu233/fml/util/Constants.class")));
    }
}
