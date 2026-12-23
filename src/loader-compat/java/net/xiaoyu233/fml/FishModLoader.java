package net.xiaoyu233.fml;

import com.google.common.collect.ImmutableMap;
import com.google.gson.JsonElement;
import net.fabricmc.accesswidener.AccessWidener;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.discovery.ModCandidate;
import net.fabricmc.loader.impl.discovery.ModResolutionException;
import net.xiaoyu233.fml.config.ConfigRegistry;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.MixinEnvironment;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * @deprecated Use {@link FishLoader}. This entry point remains for mods compiled against older releases.
 */
@Deprecated(since = "4.0.0", forRemoval = false)
public class FishModLoader {
   private FishModLoader() {}

   public static final File CONFIG_DIR = FishLoader.CONFIG_DIR;
   public static final String VERSION = FishLoader.VERSION;
   public static final Logger LOGGER = FishLoader.LOGGER;
   public static final File MOD_DIR = FishLoader.MOD_DIR;
   public static final ConfigRegistry CONFIG_REGISTRY = FishLoader.CONFIG_REGISTRY;

   public static void addConfigRegistry(ConfigRegistry configRegistry) {
      FishLoader.addConfigRegistry(configRegistry);
   }

   public static List<ConfigRegistry> getAllConfigRegistries() {
      return FishLoader.getAllConfigRegistries();
   }

   public static void reloadAllConfigs() {
      FishLoader.reloadAllConfigs();
   }

   public static EnvType getEnvironmentType() {
      return FishLoader.getEnvironmentType();
   }

   public static Optional<ModContainer> getModContainer(String parentModId) {
      return FishLoader.getModContainer(parentModId);
   }

   public static void freeze() {
      FishLoader.freeze();
   }

   public static void initModMixin() {
      FishLoader.initModMixin();
   }

   public static boolean hasEntrypoints(String key) {
      return FishLoader.hasEntrypoints(key);
   }

   public static <T> void invokeEntrypoints(String key, Class<T> type, Consumer<? super T> invoker) {
      FishLoader.invokeEntrypoints(key, type, invoker);
   }

   public static <T> List<EntrypointContainer<T>> getEntrypointContainers(String key, Class<T> type) {
      return FishLoader.getEntrypointContainers(key, type);
   }

   public static AccessWidener getAccessWidener() {
      return FishLoader.getAccessWidener();
   }

   public static void loadAccessWideners() {
      FishLoader.loadAccessWideners();
   }

   public static ImmutableMap<String, ModContainerImpl> getModsMap() {
      return FishLoader.getModsMap();
   }

   public static JsonElement getModsJson() {
      return FishLoader.getModsJson();
   }

   public static Map<String, ModContainerImpl> getModsMapForLoginCheck() {
      return FishLoader.getModsMapForLoginCheck();
   }

   public static boolean hasMod(String modid) {
      return FishLoader.hasMod(modid);
   }

   public static boolean isAllowsClientMods() {
      return net.xiaoyu233.fml.config.LoaderConfig.ALLOW_CLIENT_MODS.get();
   }

   public static boolean isServer() {
      return FishLoader.isServer();
   }

   public static void registerModloaderMixin(ClassLoader classLoader) {
      FishLoader.registerModloaderMixin(classLoader);
   }

   public static MixinEnvironment.Side getSide() {
      return FishLoader.getSide();
   }

   public static void loadConfig() {
      FishLoader.loadConfig();
   }

   public static void setup(Path gameJarPath) throws ModResolutionException {
      FishLoader.setup(gameJarPath);
   }

   public static boolean isDevelopmentEnvironment() {
      return FishLoader.isDevelopmentEnvironment();
   }

   public static void setIsServer(boolean isServer) {
      FishLoader.setIsServer(isServer);
   }

   public static List<ModCandidate.BuiltinMod> getBuiltinMods() {
      return FishLoader.getBuiltinMods();
   }
}
