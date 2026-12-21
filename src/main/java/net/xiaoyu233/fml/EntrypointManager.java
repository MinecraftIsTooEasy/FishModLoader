package net.xiaoyu233.fml;

import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.entrypoint.EntrypointStorage;
import net.fabricmc.loader.impl.metadata.EntrypointMetadata;
import net.fabricmc.loader.impl.metadata.LoaderModMetadata;
import net.fabricmc.loader.impl.util.DefaultLanguageAdapter;
import net.fabricmc.loader.impl.util.ExceptionUtil;
import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;
import net.xiaoyu233.fml.relaunch.StartupProfiler;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

final class EntrypointManager {
   private final Map<String, LanguageAdapter> adapterMap = new HashMap<>();
   private final EntrypointStorage entrypointStorage = new EntrypointStorage();

   void setupLanguageAdapters(List<ModContainerImpl> mods, ClassLoader loader) {
      adapterMap.put("default", DefaultLanguageAdapter.INSTANCE);

      for (ModContainerImpl mod : mods) {
         for (Map.Entry<String, String> laEntry : mod.getInfo().getLanguageAdapterDefinitions().entrySet()) {
            if (adapterMap.containsKey(laEntry.getKey())) {
               throw new RuntimeException("Duplicate language adapter key: " + laEntry.getKey() + "! (" + laEntry.getValue() + ", " + adapterMap.get(laEntry.getKey()).getClass().getName() + ")");
            }

            try {
               adapterMap.put(laEntry.getKey(), (LanguageAdapter) Class.forName(laEntry.getValue(), true, loader).getDeclaredConstructor().newInstance());
            } catch (Exception e) {
               throw new RuntimeException("Failed to instantiate language adapter: " + laEntry.getKey(), e);
            }
         }
      }
   }

   void register(ModContainerImpl mod) {
      LoaderModMetadata info = mod.getInfo();
      try {
         for (String initializer : info.getOldInitializers()) {
            entrypointStorage.addDeprecated(mod, info.getOldStyleLanguageAdapter(), initializer);
         }
         for (String key : info.getEntrypointKeys()) {
            for (EntrypointMetadata entry : info.getEntrypoints(key)) {
               entrypointStorage.add(mod, key, entry, adapterMap);
            }
         }
      } catch (Exception e) {
         throw new RuntimeException(String.format("Failed to setup mod %s (%s)", info.getName(), mod.getOrigin()), e);
      }
   }

   boolean hasEntrypoints(String key) {
      return entrypointStorage.hasEntrypoints(key);
   }

   <T> void invokeEntrypoints(String key, Class<T> type, Consumer<? super T> invoker) {
      if (!hasEntrypoints(key)) {
         Log.debug(LogCategory.ENTRYPOINT, "No subscribers for entrypoint '%s'", key);
         return;
      }

      RuntimeException exception = null;
      Collection<EntrypointContainer<T>> entrypoints = getEntrypointContainers(key, type);

      Log.debug(LogCategory.ENTRYPOINT, "Iterating over entrypoint '%s'", key);

      for (EntrypointContainer<T> container : entrypoints) {
         long start = StartupProfiler.active() ? System.nanoTime() : 0;
         try {
            invoker.accept(container.getEntrypoint());
         } catch (Throwable t) {
            exception = ExceptionUtil.gatherExceptions(t,
                    exception,
                    exc -> new RuntimeException(String.format("Could not execute entrypoint stage '%s' due to errors, provided by '%s'!",
                            key, container.getProvider().getMetadata().getId()),
                            exc));
         } finally {
            if (start != 0) StartupProfiler.entrypoint(key, container.getProvider().getMetadata().getId(), start);
         }
      }

      if (exception != null) {
         throw exception;
      }
   }

   <T> List<EntrypointContainer<T>> getEntrypointContainers(String key, Class<T> type) {
      return entrypointStorage.getEntrypointContainers(key, type);
   }
}
