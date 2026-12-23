package net.xiaoyu233.fml;

import com.google.common.collect.ImmutableMap;
import com.google.gson.JsonElement;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.discovery.ModCandidate;
import net.xiaoyu233.fml.util.Constants;
import net.xiaoyu233.fml.util.RemoteModInfo;
import org.moddedmite.fishloader.builtin.BuiltinPlan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Aliases participate in lookups only. Registry and login lists contain each mod once. */
final class ModRegistry {
   private final List<ModContainerImpl> mods;
   private final ImmutableMap<String, ModContainerImpl> byId;
   private final List<ModContainerImpl> registrationOrder;
   private final Set<ModContainerImpl> bundled;
   private final BuiltinPlan plan;
   private final Map<String, ModContainerImpl> loginMods = new HashMap<>();

   ModRegistry(List<ModCandidate> candidates) {
      this(candidates, null);
   }

   ModRegistry(List<ModCandidate> candidates, BuiltinPlan plan) {
      this.plan = plan;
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

      // Public enumeration and outgoing login JSON retain resolver order. Callbacks and resources use plan order.
      var callbacks = new ArrayList<ModContainerImpl>();
      if (plan != null) plan.activeIds().forEach(id -> callbacks.add(byId.get(id)));
      bundled = Set.copyOf(callbacks);
      // Keep the platform first, followed by the planned modules and external mods.
      var loader = byId.get(Constants.MOD_ID);
      if (loader != null) callbacks.addFirst(loader);
      for (var mod : mods) if (mod != loader && !bundled.contains(mod)) callbacks.add(mod);
      registrationOrder = List.copyOf(callbacks);
   }

   List<ModCandidate.BuiltinMod> builtins(List<ModCandidate.BuiltinMod> platform) {
      return plan == null ? platform : new ArrayList<>(plan.candidates(platform));
   }

   List<ModContainerImpl> registrationOrder() {
      return registrationOrder;
   }

   boolean isBundled(ModContainerImpl mod) {
      return bundled.contains(mod);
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
              .filter(mod -> !isBundled(mod))
              .map(ModContainerImpl::getMetadata)
              .map(RemoteModInfo::new)
              .toList());
   }

   void registerForLogin(ModContainerImpl mod) {
      if (!isBundled(mod) && mod.getMetadata().getEnvironment().matches(EnvType.CLIENT)) {
         loginMods.put(mod.getMetadata().getId(), mod);
      }
   }

   Map<String, ModContainerImpl> loginSnapshot() {
      // Keep the public snapshot mutable without sharing state across logins.
      return new HashMap<>(loginMods);
   }
}
