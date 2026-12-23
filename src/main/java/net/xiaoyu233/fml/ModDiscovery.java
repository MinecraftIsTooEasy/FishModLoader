package net.xiaoyu233.fml;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.discovery.ArgumentModCandidateFinder;
import net.fabricmc.loader.impl.discovery.ClasspathModCandidateFinder;
import net.fabricmc.loader.impl.discovery.DirectoryModCandidateFinder;
import net.fabricmc.loader.impl.discovery.ModCandidate;
import net.fabricmc.loader.impl.discovery.ModDiscoverer;
import net.fabricmc.loader.impl.discovery.ModResolutionException;
import net.fabricmc.loader.impl.discovery.ModResolver;
import net.fabricmc.loader.impl.metadata.DependencyOverrides;
import net.fabricmc.loader.impl.metadata.VersionOverrides;
import net.fabricmc.loader.impl.util.Arguments;
import net.xiaoyu233.fml.classloading.KnotClassLoaderInterface;
import net.xiaoyu233.fml.relaunch.StartupProfiler;
import org.moddedmite.fishloader.builtin.BuiltinPlan;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

record ModDiscovery(Path configDir, Path modDir, Path nestedDir, boolean development, EnvType environment) {
   List<ModCandidate> resolve(KnotClassLoaderInterface loader, Arguments arguments, List<ModCandidate.BuiltinMod> builtins)
           throws ModResolutionException {
      return resolve(loader, arguments, builtins, BuiltinPlan.load(environment, builtins));
   }

   List<ModCandidate> resolve(KnotClassLoaderInterface loader, Arguments arguments, List<ModCandidate.BuiltinMod> builtins,
                              BuiltinPlan plan) throws ModResolutionException {
      plan.gamePackages().forEach(loader::whitelistClassPrefix);
      plan.legacyGameClasses().forEach(loader::whitelistClassFamily);
      ModDiscoverer discoverer = new ModDiscoverer(new VersionOverrides(), new DependencyOverrides(configDir),
              environment, development, builtins, plan);
      discoverer.addCandidateFinder(new ClasspathModCandidateFinder(development, loader));
      discoverer.addCandidateFinder(new DirectoryModCandidateFinder(modDir, development));
      discoverer.addCandidateFinder(new ArgumentModCandidateFinder(development, arguments));

      Map<String, Set<ModCandidate>> disabled = new HashMap<>();
      List<ModCandidate> candidates = discoverer.discoverMods(disabled);
      StartupProfiler.mark("modDiscovery");
      List<ModCandidate> resolved = ModResolver.resolve(candidates, environment, disabled);
      for (String id : plan.activeIds()) {
         if (resolved.stream().noneMatch(mod -> mod.isBuiltin() && mod.getId().equals(id))) {
            throw new ModResolutionException("Missing active builtin " + id + "/builtin.json after dependency resolution");
         }
      }
      StartupProfiler.mark("dependencyResolution");
      for (ModCandidate candidate : resolved) {
         if (candidate.hasPath() || candidate.isBuiltin()) continue;
         try {
            // Extract only selected children, outside the user-scanned mods directory.
            candidate.setPaths(List.of(candidate.copyToDir(nestedDir, false)));
         } catch (IOException e) {
            throw new ModResolutionException("Cannot extract " + candidate + " from " + candidate.getParentMods()
                    + " to " + nestedDir, e);
         }
      }
      ModListLogger.log(resolved);
      StartupProfiler.mark("nestedJarsAndListing");
      return resolved;
   }
}
