package net.xiaoyu233.fml.relaunch;

import com.chocohead.mm.AsmTransformer;
import com.llamalad7.mixinextras.MixinExtrasBootstrap;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.fabricmc.loader.impl.FormattedException;
import net.fabricmc.loader.impl.discovery.ModResolutionException;
import net.fabricmc.loader.impl.gui.FabricGuiEntry;
import net.fabricmc.loader.impl.util.Arguments;
import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;
import net.fabricmc.tinyremapper.IMappingProvider;
import net.fabricmc.tinyremapper.TinyUtils;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.classloading.KnotClassLoaderInterface;
import net.xiaoyu233.fml.mapping.CachedMappedJar;
import net.xiaoyu233.fml.util.EnumExtends;
import net.xiaoyu233.fml.util.LogProxy;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.launch.platform.MixinPlatformManager;
import org.spongepowered.asm.mixin.MixinEnvironment;

import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public class Launch {
   public static Map<String, Object> blackboard = new HashMap<>();
   public static String minecraftHome;
   public static KnotClassLoaderInterface knotLoader;
   public static Arguments arguments;

   public static void launch(KnotClassLoaderInterface knotInterface, String mainClass, String[] args,
                             boolean server, Path gameJarPath)
           throws IOException, ClassNotFoundException, NoSuchMethodException, ModResolutionException {
      setupUncaughtExceptionHandler();
      knotLoader = knotInterface;
      arguments = new Arguments();
      arguments.parse(args);
      FishLoader.setIsServer(server);
      String gameDir = arguments.get("gameDir");
      if (gameDir != null && !gameDir.isEmpty()) System.setProperty("user.dir", gameDir);
      minecraftHome = System.getProperty("user.dir");

      Path mappedJar = remapGame(gameJarPath);
      knotInterface.addCodeSource(mappedJar);
      ClassLoader gameLoader = knotInterface.getClassLoader();
      Thread.currentThread().setContextClassLoader(gameLoader);
      FishLoader.setup(mappedJar);
      onEnvironmentChanged();
      FishLoader.freeze();
      FishLoader.loadAccessWideners();
      FishLoader.initModMixin();
      LogProxy.proxySysout();
      initializeTransformers(knotInterface);
      invokeMain(gameLoader, mainClass, args);
   }

   private static Path remapGame(Path gameJarPath) throws IOException {
      InputStream mappings = Objects.requireNonNull(Launch.class.getResourceAsStream("/mappings.tiny"),
              "FishLoader is missing mappings.tiny");
      try (var reader = new BufferedReader(new InputStreamReader(mappings, StandardCharsets.UTF_8))) {
         IMappingProvider provider = TinyUtils.createTinyMappingProvider(reader, "official", "named");
         return new CachedMappedJar(gameJarPath, provider, new File(minecraftHome)).ensureJarMapped();
      }
   }

   private static void initializeTransformers(KnotClassLoaderInterface loader) {
      MixinPlatformManager platform = MixinBootstrap.getPlatform();
      platform.init();
      FishLoader.LOGGER.info("Starting Minecraft");
      platform.inject();
      AsmTransformer asmTransformer = new AsmTransformer();
      loader.initializeTransformers(asmTransformer);
      MixinExtrasBootstrap.init();
      onEnvironmentChanged();
      try {
         FishLoader.invokeEntrypoints("preLaunch", PreLaunchEntrypoint.class, PreLaunchEntrypoint::onPreLaunch);
         EnumExtends.buildEnumExtending();
         asmTransformer.buildAndInitializeTransformer(loader::addUrl);
      } catch (RuntimeException e) {
         throw FormattedException.ofLocalized("exception.initializerFailure", e);
      }
   }

   private static void invokeMain(ClassLoader gameLoader, String mainClass, String[] args)
           throws ClassNotFoundException, NoSuchMethodException {
      try {
         gameLoader.loadClass(mainClass).getMethod("main", String[].class).invoke(null, (Object) args);
      } catch (IllegalAccessException e) {
         throw new IllegalStateException("Cannot access " + mainClass + ".main", e);
      } catch (InvocationTargetException e) {
         Throwable cause = e.getCause();
         if (cause instanceof Error error) throw error;
         if (cause instanceof RuntimeException runtime) throw runtime;
         throw new RuntimeException("Cannot launch " + mainClass, cause);
      }
   }

   protected static void handleFormattedException(FormattedException exc) {
      Throwable actualExc = exc.getMessage() != null ? exc : exc.getCause();
      Log.error(LogCategory.GENERAL, exc.getMainText(), actualExc);
      FabricGuiEntry.displayError(exc.getDisplayedText(), actualExc, true);
      throw new AssertionError("exited");
   }

   protected static void setupUncaughtExceptionHandler() {
      Thread mainThread = Thread.currentThread();
      Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
         try {
            if (e instanceof FormattedException) {
               handleFormattedException((FormattedException) e);
            } else {
               String mainText = String.format("Uncaught exception in thread \"%s\"", t.getName());
               Log.error(LogCategory.GENERAL, mainText, e);
               if (Thread.currentThread() == mainThread) {
                  FabricGuiEntry.displayError(mainText, e, false);
               }
            }
         } catch (Throwable e2) { // just in case
            e.addSuppressed(e2);

            try {
               e.printStackTrace();
            } catch (Throwable e3) {
               PrintWriter pw = new PrintWriter(new FileOutputStream(FileDescriptor.err));
               e.printStackTrace(pw);
               pw.flush();
            }
         }
      });
   }

   public static void onEnvironmentChanged(){
      MixinEnvironment currentEnvironment = MixinEnvironment.getCurrentEnvironment();
      currentEnvironment.setSide(FishLoader.getSide());
      currentEnvironment.setOption(MixinEnvironment.Option.DEBUG_VERBOSE,true);
   }
}
