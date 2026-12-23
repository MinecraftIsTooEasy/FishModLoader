package org.moddedmite.fishloader.gradle;

import groovy.json.JsonSlurper;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.Sync;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.jvm.toolchain.JavaLanguageVersion;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Compilation conventions shared by executable builtins and test-only mods. */
public final class BuiltinPlugin implements Plugin<Project> {
    public interface Inputs {
        DirectoryProperty getModulesDirectory();
        ConfigurableFileCollection getSharedApi();
        ConfigurableFileCollection getDependencyApis();
        ConfigurableFileCollection getCompileLibraries();
        ConfigurableFileCollection getInternalClasses();
        ConfigurableFileCollection getChecker();
        ListProperty<String> getGrants();
        ConfigurableFileCollection getTestLibraries();

        // Only wire direct API outputs. The catalog remains responsible for validating the graph.
        default void connectApis(File declaration, Map<String, Project> providers) {
            var json = (Map<?, ?>) new JsonSlurper().parse(declaration);
            if (json.get("depends") instanceof Map<?, ?> depends) {
                for (var id : depends.keySet()) {
                    var provider = providers.get(id);
                    if (provider != null) {
                        var java = provider.getExtensions().getByType(JavaPluginExtension.class);
                        getDependencyApis().from(java.getSourceSets().getByName("api").getOutput().getClassesDirs());
                    }
                }
            }
            getDependencyApis().disallowChanges();
        }
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        var inputs = project.getExtensions().create("fishBuiltin", Inputs.class);
        project.getLayout().getBuildDirectory().set(inputs.getModulesDirectory().dir(project.getName()));
        var java = project.getExtensions().getByType(JavaPluginExtension.class);
        java.getToolchain().getLanguageVersion().set(JavaLanguageVersion.of(25));
        project.getTasks().withType(JavaCompile.class).configureEach(task -> task.getOptions().setEncoding("UTF-8"));

        var api = java.getSourceSets().create("api");
        restrict(project, api, project.files(inputs.getSharedApi()));
        var ownApi = api.getOutput().getClassesDirs();
        var main = java.getSourceSets().getByName(SourceSet.MAIN_SOURCE_SET_NAME);
        main.getOutput().dir(project.getTasks().named(api.getCompileJavaTaskName(), JavaCompile.class)
                .flatMap(JavaCompile::getDestinationDirectory));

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
        restrict(project, main, project.files(inputs.getSharedApi(), inputs.getCompileLibraries(),
                internal, ownApi, inputs.getDependencyApis()));
        project.getDependencies().add(JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME,
                project.files(inputs.getTestLibraries(), inputs.getDependencyApis()));
        project.getTasks().named(JavaPlugin.COMPILE_JAVA_TASK_NAME, JavaCompile.class, task -> {
            // javac discovers plugins on the processor path. Keep the checker out of the compile API.
            task.getOptions().setAnnotationProcessorPath(inputs.getChecker());
            task.getOptions().getCompilerArgumentProviders().add(() ->
                    List.of("-Xplugin:FishAccess " + id + " " + String.join(" ", inputs.getGrants().get())));
            task.getInputs().property("builtinGrants", inputs.getGrants());
        });
    }

    private static void restrict(Project project, SourceSet source, ConfigurableFileCollection allowed) {
        allowed.disallowChanges();
        String id = project.getName();
        project.getDependencies().add(source.getCompileOnlyConfigurationName(), allowed);
        project.getTasks().named(source.getCompileJavaTaskName(), JavaCompile.class, task -> {
            task.doFirst(ignored -> {
                var extra = new HashSet<>(task.getClasspath().getFiles());
                extra.removeAll(allowed.getFiles());
                if (!extra.isEmpty()) throw new GradleException(id + " cannot add compile dependencies: " + extra);
            });
        });
    }
}
