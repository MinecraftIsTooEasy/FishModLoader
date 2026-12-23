package net.xiaoyu233.fml;

import com.google.common.collect.ImmutableMap;
import com.google.gson.JsonElement;
import net.fabricmc.accesswidener.AccessWidener;
import net.fabricmc.accesswidener.AccessWidenerReader;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.MappingResolver;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.discovery.ModCandidate;
import net.fabricmc.loader.impl.discovery.ModResolutionException;
import net.fabricmc.loader.impl.metadata.LoaderModMetadata;
import net.fabricmc.loader.impl.util.SystemProperties;
import net.xiaoyu233.fml.config.ConfigRegistry;
import net.xiaoyu233.fml.config.LoaderConfig;
import net.xiaoyu233.fml.config.ModConfig;
import net.xiaoyu233.fml.mapping.RuntimeNamespace;
import net.xiaoyu233.fml.relaunch.Launch;
import net.xiaoyu233.fml.relaunch.ModEntrypoints;
import net.xiaoyu233.fml.relaunch.StartupProfiler;
import net.xiaoyu233.fml.util.Constants;
import net.xiaoyu233.fml.util.RemoteModInfo;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.moddedmite.fishloader.builtin.BuiltinPlan;
import org.moddedmite.fishloader.config.ConfigRegistries;
import org.moddedmite.fishloader.diagnostics.LoaderLog;
import org.moddedmite.fishloader.mapping.RuntimeMappings;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

public final class FishLoader {
   public static final File CONFIG_DIR = ModConfig.DIRECTORY.toAbsolutePath().normalize().toFile();
   public static final String VERSION = Constants.VERSION;
   private static final String MOD_ID = Constants.MOD_ID;
   public static final Logger LOGGER = LoaderLog.LOGGER;
   public static final File MOD_DIR = new File("mods");
   private static volatile ModRegistry mods = new ModRegistry(List.of());
   private static final EntrypointManager entrypoints = new EntrypointManager();
   private static boolean isServer;
   @Deprecated(since = "4.0.0")
   public static final ConfigRegistry CONFIG_REGISTRY = LoaderConfig.legacyRegistry();
   private static final AccessWidener accessWidener = new AccessWidener();
   private static Path gameJarPath;
   private static boolean frozen;
   private static final boolean IS_DEVELOPMENT = Boolean.parseBoolean(System.getProperty(SystemProperties.DEVELOPMENT, "false"));
   private static final RuntimeNamespace RUNTIME_NAMESPACE = RuntimeMappings.namespace();

   public static RuntimeNamespace getRuntimeNamespace() {
      return RUNTIME_NAMESPACE;
   }

   public static MappingResolver getMappingResolver() {
      return RuntimeMappings.resolver();
   }

   /** @deprecated Use ModConfig.register() or ModInitializer.createModConfig(). */
   @Deprecated(since = "4.0.0")
   public static synchronized void addConfigRegistry(ConfigRegistry configRegistry) {
      ConfigRegistries.add(configRegistry);
   }

   @Deprecated(since = "4.0.0")
   public static synchronized List<ConfigRegistry> getAllConfigRegistries() {
      return ConfigRegistries.snapshot();
   }

   public static void reloadAllConfigs() {
      ConfigRegistries.reloadAll();
   }

   public static EnvType getEnvironmentType() {
      return isServer ? EnvType.SERVER : EnvType.CLIENT;
   }

   /** Read-only progress of the built-in entrypoints, independent of custom entrypoint keys. */
   public static LifecyclePhase getLifecyclePhase() {
      return ModEntrypoints.getPhase();
   }

   private FishLoader() {}

   public static Optional<ModContainer> getModContainer(String parentModId) {
      return mods.find(parentModId);
   }

   public static void freeze() {
      if (frozen) {
         throw new IllegalStateException("Already frozen!");
      }

      frozen = true;
      // Adapters can reference classes from other mods, so install all code sources first.
      for (ModContainerImpl mod : mods.all()) {
         if (!MOD_ID.equals(mod.getMetadata().getId()) && !"builtin".equals(mod.getMetadata().getType())) {
            mod.getCodeSourcePaths().forEach(Launch.knotLoader::addCodeSource);
         }
      }

      entrypoints.setupLanguageAdapters(mods.all(), Launch.knotLoader.getClassLoader());
      for (ModContainerImpl mod : mods.registrationOrder()) {
         entrypoints.register(mod);
         mods.registerForLogin(mod);
      }
   }

   public static void initModMixin() {
      MixinBootstrapper.initialize(mods.registrationOrder(), getEnvironmentType());
   }

   public static boolean hasEntrypoints(String key) {
      return entrypoints.hasEntrypoints(key);
   }

   public static <T> void invokeEntrypoints(String key, Class<T> type, Consumer<? super T> invoker) {
      entrypoints.invokeEntrypoints(key, type, invoker);
   }

   public static <T> List<EntrypointContainer<T>> getEntrypointContainers(String key, Class<T> type) {
      return entrypoints.getEntrypointContainers(key, type);
   }

   public static AccessWidener getAccessWidener() {
      return accessWidener;
   }

   public static void loadAccessWideners() {
      AccessWidenerReader accessWidenerReader = new AccessWidenerReader(accessWidener);

      for (ModContainerImpl modContainer : mods.all()) {
         LoaderModMetadata modMetadata = modContainer.getMetadata();
         String fileName = modMetadata.getAccessWidener();
         if (fileName == null) continue;

         Path path = modContainer.findPath(fileName).orElseThrow(() -> new RuntimeException(
                 "Missing accessWidener file " + fileName + " from mod " + modMetadata.getId()));

         try {
            readAccessWidener(accessWidenerReader, Files.readString(path), RUNTIME_NAMESPACE);
         } catch (Exception e) {
            throw new RuntimeException("Failed to read " + fileName + " from mod " + modMetadata.getId()
                    + " in " + RUNTIME_NAMESPACE.id() + " namespace", e);
         }
      }
   }

   static void readAccessWidener(AccessWidenerReader reader, String content, RuntimeNamespace namespace) {
      // Older Fish mods use a named header for MCP rules. Normalize only the header
      // so legacy and current files can be merged into the same AccessWidener.
      if (namespace == RuntimeNamespace.INTERMEDIARY) {
         content = content.replaceFirst("\\A(accessWidener[ \\t]+v[12][ \\t]+)named(?=\\s|$)", "$1intermediary");
      }
      reader.read(content.getBytes(StandardCharsets.UTF_8), namespace.id());
   }

   /** Code sources can be shared by several builtins or absent for generated classes. */
   public static Optional<String> getModIdForClass(Class<?> type) {
      try {
         var source = type.getProtectionDomain().getCodeSource();
         if (source == null || source.getLocation() == null) return Optional.empty();
         var path = Path.of(source.getLocation().toURI());
         var matches = getModsMap().values().stream().distinct()
                 .filter(mod -> mod.getCodeSourcePaths().contains(path))
                 .map(mod -> mod.getMetadata().getId()).limit(2).toList();
         if (matches.size() == 1) return Optional.of(matches.getFirst());
      } catch (java.net.URISyntaxException | RuntimeException ignored) {
         // A diagnostic must never obscure a subscriber failure.
      }
      return Optional.empty();
   }

   public static ImmutableMap<String, ModContainerImpl> getModsMap() {
      return mods.snapshot();
   }

   public static JsonElement getModsJson() {
      return mods.toJson();
   }

   public static Map<String, ModContainerImpl> getModsMapForLoginCheck() {
      return mods.loginSnapshot();
   }

   /** Read-only login requirements in the iteration order of the legacy map snapshot. */
   public static List<RemoteModInfo> getModInfosForLoginCheck() {
      return getModsMapForLoginCheck().values().stream()
              .map(ModContainerImpl::getMetadata)
              .map(RemoteModInfo::new)
              .toList();
   }

   public static boolean hasMod(String modid) {
      return mods.contains(modid);
   }

   public static boolean isServer() {
      return isServer;
   }

   public static void registerModloaderMixin(ClassLoader classLoader) {
      MixinBootstrapper.registerModloaderMixin(classLoader);
   }

   public static MixinEnvironment.Side getSide() {
      return isServer ? MixinEnvironment.Side.SERVER : MixinEnvironment.Side.CLIENT;
   }

   public static void loadConfig() {
      LoaderConfig.INSTANCE.register();
   }

   public static void setup(Path gameJarPath) throws ModResolutionException {
      FishLoader.gameJarPath = gameJarPath;
      FishLoader.loadConfig();
      StartupProfiler.configure(LoaderConfig.PROFILE_STARTUP.get());
      StartupProfiler.mark("configuration");

      var discovery = new ModDiscovery(CONFIG_DIR.toPath(), MOD_DIR.toPath(),
              Path.of(Launch.minecraftHome, Constants.CACHE_DIR, "nestedMods"), IS_DEVELOPMENT, getEnvironmentType());
      var platform = BuiltinMods.create(gameJarPath);
      var plan = BuiltinPlan.load(getEnvironmentType(), platform);
      mods = new ModRegistry(discovery.resolve(Launch.knotLoader, Launch.arguments, platform, plan), plan);
      if (!isServer) ModResourceManager.initialize(mods);
      MixinBootstrapper.prepare();
      StartupProfiler.mark("registryAndMixinBootstrap");
   }

   public static boolean isDevelopmentEnvironment() {
      return IS_DEVELOPMENT;
   }

   public static void setIsServer(boolean isServer) {
      FishLoader.isServer = isServer;
   }

   public static List<ModCandidate.BuiltinMod> getBuiltinMods() {
      return mods.builtins(BuiltinMods.create(gameJarPath));
   }
}
