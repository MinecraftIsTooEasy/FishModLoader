package org.moddedmite.fishloader.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.jvm.toolchain.JavaLanguageVersion;

/** Compilation conventions shared by executable builtins and test-only mods. */
public final class BuiltinPlugin implements Plugin<Project> {
    public interface Inputs {
        DirectoryProperty getModulesDirectory();
        ConfigurableFileCollection getCompileLibraries();
        ConfigurableFileCollection getTestLibraries();
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        var inputs = project.getExtensions().create("fishBuiltin", Inputs.class);
        project.getLayout().getBuildDirectory().set(inputs.getModulesDirectory().dir(project.getName()));
        var java = project.getExtensions().getByType(JavaPluginExtension.class);
        java.getToolchain().getLanguageVersion().set(JavaLanguageVersion.of(25));
        project.getTasks().withType(JavaCompile.class).configureEach(task -> task.getOptions().setEncoding("UTF-8"));
        project.getDependencies().add(JavaPlugin.COMPILE_ONLY_CONFIGURATION_NAME, inputs.getCompileLibraries());
        project.getDependencies().add(JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME, inputs.getTestLibraries());
    }
}
