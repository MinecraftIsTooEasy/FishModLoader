package net.xiaoyu233.fml;

import com.google.common.collect.ImmutableMap;
import com.google.gson.JsonElement;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.discovery.ModCandidate;
import net.xiaoyu233.fml.util.RemoteModInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Aliases participate in lookups only. Network data uses each mod's canonical ID. */
final class ModRegistry {
   private final List<ModContainerImpl> mods = new ArrayList<>();
   private final Map<String, ModContainerImpl> byId = new HashMap<>();
   private final Map<String, ModContainerImpl> loginMods = new HashMap<>();

   void add(ModCandidate candidate) {
      ModContainerImpl container = new ModContainerImpl(candidate);
      mods.add(container);
      byId.put(candidate.getId(), container);

      for (String provides : candidate.getProvides()) {
         byId.put(provides, container);
      }
   }

   List<ModContainerImpl> all() {
      return Collections.unmodifiableList(mods);
   }

   Optional<ModContainer> find(String id) {
      return Optional.ofNullable(byId.get(id));
   }

   boolean contains(String id) {
      return byId.containsKey(id);
   }

   ImmutableMap<String, ModContainerImpl> snapshot() {
      return ImmutableMap.copyOf(byId);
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
