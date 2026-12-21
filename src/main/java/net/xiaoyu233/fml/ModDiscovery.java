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

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ModDiscovery {
   private ModDiscovery() {}

   static List<ModCandidate> resolve(Path configDir, Path modDir, boolean development, EnvType environment)
           throws ModResolutionException {
      ModDiscoverer discoverer = new ModDiscoverer(new VersionOverrides(), new DependencyOverrides(configDir));
      discoverer.addCandidateFinder(new ClasspathModCandidateFinder());
      discoverer.addCandidateFinder(new DirectoryModCandidateFinder(modDir, development));
      discoverer.addCandidateFinder(new ArgumentModCandidateFinder(development));

      Map<String, Set<ModCandidate>> disabled = new HashMap<>();
      List<ModCandidate> candidates = discoverer.discoverMods(disabled);
      List<ModCandidate> resolved = ModResolver.resolve(candidates, environment, disabled);
      ModListLogger.log(resolved);
      return resolved;
   }

   static void extractIfNested(ModCandidate candidate, Path modDir) {
      if (candidate.hasPath() || candidate.isBuiltin()) return;

      try {
         candidate.setPaths(Collections.singletonList(candidate.copyToDir(modDir, false)));
      } catch (IOException e) {
         throw new RuntimeException("Error extracting mod " + candidate, e);
      }
   }
}
