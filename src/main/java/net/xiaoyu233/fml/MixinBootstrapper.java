package net.xiaoyu233.fml;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.xiaoyu233.fml.config.InjectionConfig;
import net.xiaoyu233.fml.relaunch.Launch;
import net.xiaoyu233.fml.reload.transform.MinecraftServerTrans;
import net.xiaoyu233.fml.util.Constants;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.service.MixinService;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class MixinBootstrapper {
   private MixinBootstrapper() {}

   // MixinBootstrap selects its service during class initialization, before init() runs.
   static void prepare() {
      System.setProperty("mixin.bootstrapService", net.xiaoyu233.fml.mixin.service.MixinServiceBootstrap.class.getName());
      System.setProperty("mixin.service", net.xiaoyu233.fml.mixin.service.MixinService.class.getName());

      MixinBootstrap.init();
   }

   static void initialize(List<ModContainerImpl> mods, EnvType environment) {
      registerModloaderMixin(Launch.knotLoader.getClassLoader());
      if (environment == EnvType.CLIENT && net.xiaoyu233.fml.util.MITEReleaseAccess.miteRelease == 196) {
         Mixins.addConfiguration("fish.video.mixins.json");
         String renderer = System.getProperty("fish.renderer", "opengl").strip();
         if (Boolean.getBoolean("fish.vulkan.terrainBudget")
                 && ("auto".equalsIgnoreCase(renderer) || "vulkan".equalsIgnoreCase(renderer))) {
            Mixins.addConfiguration("fish.terrain.mixins.json");
            FishLoader.LOGGER.info("R196 terrain budget requested for {} (Vulkan only)", renderer);
         }
      }
      Map<String, ModContainerImpl> configToModMap = new HashMap<>();

      for (ModContainerImpl mod : mods) {
         for (String config : mod.getMetadata().getMixinConfigs(environment)) {
            ModContainerImpl prev = configToModMap.putIfAbsent(config, mod);
            if (prev != null) throw new RuntimeException(String.format("Non-unique Mixin config name %s used by the mods %s and %s", config, prev.getMetadata().getId(), mod.getMetadata().getId()));

            try {
               Mixins.addConfiguration(config);
            } catch (Throwable t) {
               throw new RuntimeException(String.format("Error creating Mixin config %s for mod %s", config, mod.getMetadata().getId()), t);
            }
         }
      }

      finishMixinBootstrapping();
   }

   static void registerModloaderMixin(ClassLoader classLoader) {
      InjectionConfig config = InjectionConfig.Builder.of(Constants.MOD_ID, MinecraftServerTrans.class.getPackage(),
              MixinEnvironment.Phase.DEFAULT).build();
      Mixins.registerConfiguration(config.toConfig(classLoader, MixinService.getService(), MixinEnvironment.getCurrentEnvironment()));
   }

   private static void finishMixinBootstrapping() {
      try {
         Method m = MixinEnvironment.class.getDeclaredMethod("gotoPhase", MixinEnvironment.Phase.class);
         if (!m.trySetAccessible()) throw new IllegalAccessException("Cannot access " + m);
         m.invoke(null, MixinEnvironment.Phase.INIT);
         m.invoke(null, MixinEnvironment.Phase.DEFAULT);
      } catch (InvocationTargetException e) {
         throw new IllegalStateException("Failed to advance Mixin from " + MixinEnvironment.getCurrentEnvironment().getPhase(), e.getCause());
      } catch (ReflectiveOperationException e) {
         throw new IllegalStateException("Cannot access MixinEnvironment.gotoPhase", e);
      }
   }
}
