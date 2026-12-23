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
import java.util.LinkedHashMap;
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
      var configs = new LinkedHashMap<String, String>();
      claim(configs, Constants.MOD_ID, Constants.MOD_ID);
      for (ModContainerImpl mod : mods) {
         for (String config : mod.getMetadata().getMixinConfigs(environment)) {
            claim(configs, config, mod.getMetadata().getId());
         }
      }

      // Validate every owner before registering even the legacy programmatic configuration.
      registerModloaderMixin(Launch.knotLoader.getClassLoader());
      configs.remove(Constants.MOD_ID);
      configs.forEach((config, owner) -> {
         try {
            Mixins.addConfiguration(config);
         } catch (Throwable t) {
            throw new RuntimeException("Error creating Mixin config " + config + " for mod " + owner, t);
         }
      });
      finishMixinBootstrapping();
   }

   private static void claim(Map<String, String> owners, String config, String id) {
      String previous = owners.putIfAbsent(config, id);
      if (previous != null) throw new IllegalArgumentException("Non-unique Mixin config " + config
              + " used by " + previous + " and " + id);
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
