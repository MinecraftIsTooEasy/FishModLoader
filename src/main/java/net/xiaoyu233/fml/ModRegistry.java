package net.xiaoyu233.fml;

import com.google.common.collect.ImmutableMap;
import com.google.gson.JsonElement;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.discovery.ModCandidate;
import net.xiaoyu233.fml.util.RemoteModInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Aliases participate in lookups only. Registry and login lists contain each mod once. */
final class ModRegistry {
   private final List<ModContainerImpl> mods;
   private final ImmutableMap<String, ModContainerImpl> byId;
   private final Map<String, ModContainerImpl> loginMods = new HashMap<>();

   ModRegistry(List<ModCandidate> candidates) {
      List<ModContainerImpl> ordered = new ArrayList<>(candidates.size());
      Map<String, ModContainerImpl> index = HashMap.newHashMap(candidates.size());
      for (ModCandidate candidate : candidates) {
         ModContainerImpl container = new ModContainerImpl(candidate);
         ordered.add(container);
         addId(index, candidate.getId(), container);
         for (String alias : candidate.getProvides()) addId(index, alias, container);
      }
      mods = List.copyOf(ordered);
      byId = ImmutableMap.copyOf(index);
   }

   private static void addId(Map<String, ModContainerImpl> byId, String id, ModContainerImpl container) {
      var previous = byId.putIfAbsent(id, container);
      if (previous != null && previous != container) {
         throw new IllegalStateException("Duplicate mod ID or alias " + id + " from " + previous + " and " + container);
      }
   }

   List<ModContainerImpl> all() {
      return mods;
   }

   Optional<ModContainer> find(String id) {
      return Optional.ofNullable(byId.get(id));
   }

   boolean contains(String id) {
      return byId.containsKey(id);
   }

   ImmutableMap<String, ModContainerImpl> snapshot() {
      return byId;
   }

   JsonElement toJson() {
      return RemoteModInfo.writeToJson(mods.stream()
              .map(ModContainerImpl::getMetadata)
              .map(RemoteModInfo::new)
              .toList());
   }

   void registerForLogin(ModContainerImpl mod) {
      if (mod.getMetadata().getEnvironment().matches(EnvType.CLIENT)) {
         loginMods.put(mod.getMetadata().getId(), mod);
      }
   }

   Map<String, ModContainerImpl> loginSnapshot() {
      // Keep the public snapshot mutable without sharing state across logins.
      return new HashMap<>(loginMods);
   }
}
