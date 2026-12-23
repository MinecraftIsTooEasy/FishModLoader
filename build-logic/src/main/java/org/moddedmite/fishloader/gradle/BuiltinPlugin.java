package org.moddedmite.fishloader.gradle;

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.Sync;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.jvm.toolchain.JavaLanguageVersion;

import java.util.HashSet;
import java.util.List;

/** Compilation conventions shared by executable builtins and test-only mods. */
public final class BuiltinPlugin implements Plugin<Project> {
    public interface Inputs {
        DirectoryProperty getModulesDirectory();
        ConfigurableFileCollection getCompileLibraries();
        ConfigurableFileCollection getInternalClasses();
        ConfigurableFileCollection getChecker();
        ListProperty<String> getGrants();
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

        // A module sees only the class files needed by its grants. Sync removes revoked classes.
        String id = project.getName();
        var internal = project.getTasks().register("prepareBuiltinInternals", Sync.class, task -> {
            var classes = new HashSet<String>();
            for (String grant : inputs.getGrants().get()) {
                if (grant.indexOf('#') < 1 || grant.endsWith("#") || grant.contains("*") || grant.contains(" ")) {
                    throw new GradleException(id + ": invalid builtin access grant " + grant);
                }
                String owner = grant.substring(0, grant.indexOf('#'));
                classes.add(owner.replace('.', '/') + ".class");
            }
            task.from(inputs.getInternalClasses());
            task.into(project.getLayout().getBuildDirectory().dir("internal-api"));
            task.include(file -> file.isDirectory() || classes.contains(file.getRelativePath().getPathString()));
            task.setIncludeEmptyDirs(false);
        });
        var allowed = project.files(inputs.getCompileLibraries(), internal);
        allowed.disallowChanges();
        project.getDependencies().add(JavaPlugin.COMPILE_ONLY_CONFIGURATION_NAME, allowed);
        project.getDependencies().add(JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME, inputs.getTestLibraries());
        project.getTasks().named(JavaPlugin.COMPILE_JAVA_TASK_NAME, JavaCompile.class, task -> {
            // javac discovers plugins on the processor path. Keep the checker out of the compile API.
            task.getOptions().setAnnotationProcessorPath(inputs.getChecker());
            task.getOptions().getCompilerArgumentProviders().add(() ->
                    List.of("-Xplugin:FishAccess " + id + " " + String.join(" ", inputs.getGrants().get())));
            task.getInputs().property("builtinGrants", inputs.getGrants());
            task.doFirst(ignored -> {
                var extra = new HashSet<>(task.getClasspath().getFiles());
                extra.removeAll(allowed.getFiles());
                if (!extra.isEmpty()) throw new GradleException(id + " cannot add compile dependencies: " + extra);
            });
        });
    }
}
