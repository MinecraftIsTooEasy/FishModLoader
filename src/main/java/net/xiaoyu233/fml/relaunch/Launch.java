package net.xiaoyu233.fml.relaunch;

import com.chocohead.mm.AsmTransformer;
import com.llamalad7.mixinextras.MixinExtrasBootstrap;
import net.fabricmc.loader.impl.FormattedException;
import net.fabricmc.loader.impl.discovery.ModResolutionException;
import net.fabricmc.loader.impl.gui.FabricGuiEntry;
import net.fabricmc.loader.impl.util.Arguments;
import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.classloading.KnotClassLoaderInterface;
import net.xiaoyu233.fml.classloading.Lwjgl3Transformer;
import net.xiaoyu233.fml.mapping.CachedMappedJar;
import net.xiaoyu233.fml.mapping.RuntimeNamespace;
import net.xiaoyu233.fml.util.MITEReleaseReader;
import net.xiaoyu233.fml.config.LoaderConfig;
import net.xiaoyu233.fml.config.VideoOption;
import net.xiaoyu233.fml.util.MITEReleaseAccess;
import net.xiaoyu233.fml.util.EnumExtends;
import net.xiaoyu233.fml.util.LogProxy;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;

import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.jar.JarFile;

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
      if (!server) checkClientLibraries();
      String gameDir = arguments.get("gameDir");
      if (gameDir != null && !gameDir.isEmpty()) System.setProperty("user.dir", gameDir);
      minecraftHome = System.getProperty("user.dir");

      StartupProfiler.mark("bootstrap");
      Path mappedJar = remapGame(gameJarPath);
      StartupProfiler.mark("gameMapping");
      knotInterface.addCodeSource(mappedJar);
      ClassLoader gameLoader = knotInterface.getClassLoader();
      Thread.currentThread().setContextClassLoader(gameLoader);
      if (!server) {
         if (MITEReleaseAccess.miteRelease == 196) VideoOption.initialize();
         else LoaderConfig.useLegacyFrameLimit();
         Lwjgl3Transformer.Selection.initialize(gameLoader);
      }
      FishLoader.setup(mappedJar);
      ModEntrypoints.discovered();
      onEnvironmentChanged();
      FishLoader.freeze();
      StartupProfiler.mark("modSetup");
      FishLoader.loadAccessWideners();
      StartupProfiler.mark("accessWideners");
      FishLoader.initModMixin();
      StartupProfiler.mark("mixinInit");
      LogProxy.proxySysout();
      initializeTransformers(knotInterface);
      StartupProfiler.mark("transformersAndPreLaunch");
      invokeMain(gameLoader, mainClass, args);
   }

   private static void checkClientLibraries() {
      ClassLoader loader = Launch.class.getClassLoader();
      if (loader.getResource("org/lwjgl/opengl/Display.class") != null) {
         throw new IllegalStateException("Remove LWJGL 2 from the client classpath. FishLoader requires LWJGL 3 and SDL3.");
      }
      for (String resource : new String[]{"org/lwjglx/opengl/Display.class", "org/lwjgl/Version.class",
              "org/lwjgl/sdl/SDLInit.class", "org/lwjgl/opengl/GL.class", "org/lwjgl/openal/AL.class"}) {
         if (loader.getResource(resource) == null) {
            throw new IllegalStateException("Missing " + resource + ". Install org.moddedmite:fishloader:" + FishLoader.VERSION
                    + ":lwjgl3 and the client libraries listed in META-INF/fishloader/runtime.json.");
         }
      }
   }

   private static Path remapGame(Path gameJarPath) throws IOException {
      if (FishLoader.getRuntimeNamespace() == RuntimeNamespace.NAMED) {
         String release = MITEReleaseReader.fromJar(gameJarPath);
         try (var jar = new JarFile(gameJarPath.toFile())) {
            if (jar.getJarEntry("net/minecraft/client/MinecraftClient.class") == null
                    || jar.getJarEntry("net/minecraft/server/MinecraftServer.class") == null
                    || jar.getJarEntry("atv.class") != null || jar.getJarEntry("net/minecraft/Minecraft.class") != null
                    || !java.util.Set.of("195", "196").contains(release)
                    || !release.equals(System.getProperty("fish.gameRelease", "196"))) {
               throw new IOException("Fish Loom requires the named MITE game JAR for the selected release: " + gameJarPath);
            }
         }
         return gameJarPath;
      }

      try (InputStream mappings = Objects.requireNonNull(Launch.class.getResourceAsStream("/mappings.tiny"),
              "FishLoader is missing mappings.tiny")) {
         return CachedMappedJar.fromTiny(gameJarPath, mappings, Path.of(minecraftHome)).ensureJarMapped();
      }
   }

   private static void initializeTransformers(KnotClassLoaderInterface loader) {
      FishLoader.LOGGER.info("Starting Minecraft");
      // MixinBootstrap.init() already initialized and prepared the platform.
      MixinBootstrap.getPlatform().inject();
      AsmTransformer asmTransformer = new AsmTransformer();
      loader.initializeTransformers(asmTransformer);
      MixinExtrasBootstrap.init();
      onEnvironmentChanged();
      try {
         ModEntrypoints.preLaunch(() -> {
            EnumExtends.buildEnumExtending();
            asmTransformer.buildAndInitializeTransformer(loader::addUrl);
         });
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
            if (e instanceof FormattedException formatted) {
               handleFormattedException(formatted);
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
      if (LoaderConfig.DEBUG.get()) currentEnvironment.setOption(MixinEnvironment.Option.DEBUG_VERBOSE, true);
   }
}
