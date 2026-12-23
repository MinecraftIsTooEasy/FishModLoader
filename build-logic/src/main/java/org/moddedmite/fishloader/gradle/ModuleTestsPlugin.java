package org.moddedmite.fishloader.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.jvm.JvmTestSuite;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.testing.Test;
import org.gradle.testing.base.TestingExtension;

/** Shared by loader libraries and builtins with unit tests. */
public final class ModuleTestsPlugin implements Plugin<Project> {
    public interface Options {
        Property<String> getJunitVersion();
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        var options = project.getExtensions().create("fishModuleTests", Options.class);
        var testing = project.getExtensions().getByType(TestingExtension.class);
        testing.getSuites().named("test", JvmTestSuite.class, suite -> suite.useJUnitJupiter(options.getJunitVersion()));

        // Gradle forwards unqualified 'test --tests ...' filters to every subproject.
        boolean allProjects = project.getGradle().getStartParameter().getTaskNames().contains("test");
        var work = project.getLayout().getBuildDirectory().dir("work");
        project.getTasks().named("test", Test.class, test -> {
            if (allProjects) test.getFilter().setFailOnNoMatchingTests(false);
            test.setWorkingDir(work);
            test.doFirst(task -> test.getWorkingDir().mkdirs());
        });
    }
}
