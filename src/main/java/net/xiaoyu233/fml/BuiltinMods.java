package net.xiaoyu233.fml;

import com.google.common.collect.Lists;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.impl.discovery.ModCandidate;
import net.fabricmc.loader.impl.metadata.BuiltinModMetadata;
import net.fabricmc.loader.impl.metadata.ModDependencyImpl;
import net.xiaoyu233.fml.relaunch.JavaVersionCheck;
import net.xiaoyu233.fml.util.Constants;
import net.xiaoyu233.fml.util.MITEReleaseAccess;
import net.xiaoyu233.fml.util.UrlUtil;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;

final class BuiltinMods {
   private BuiltinMods() {}

   static List<ModCandidate.BuiltinMod> create(Path gameJarPath) {
      ModDependencyImpl javaDep;
      try {
         javaDep = new ModDependencyImpl(
                 ModDependency.Kind.DEPENDS,
                 "java",
                 List.of(">=" + JavaVersionCheck.MIN_JAVA_VERSION));
      } catch (VersionParsingException e) {
         throw new RuntimeException(e);
      }

      return Lists.newArrayList(
              new ModCandidate.BuiltinMod(
                      Collections.singletonList(UrlUtil.asPath(FishLoader.class
                              .getProtectionDomain()
                              .getCodeSource()
                              .getLocation())),
                      new BuiltinModMetadata.Builder(Constants.MOD_ID, Constants.VERSION)
                              .addProvides(Constants.LEGACY_MOD_ID)
                              .setEnvironment(ModEnvironment.UNIVERSAL)
                              .setName("FishLoader")
                              .setDescription("A mod loader for Minecraft is Too Easy Mod")
                              .addAuthor("Modded MITE Community",
                                      Map.of(
                                              "homepage",
                                              "https://minecraftistooeasy.github.io/",
                                              "github",
                                              "https://github.com/MinecraftIsTooEasy"))
                              .addContributor("XiaoYu233", Map.of("github", "https://github.com/XiaoYuOvO"))
                              .addContributor("Xy_Luce", Map.of("github", "https://github.com/ysesiq"))
                              .addContributor("Debris", Map.of("github", "https://github.com/de6ris"))
                              .addLicense("GPLv3")
                              .addIcon(16, "assets/ui/icon/fabric_x16.png")
                              .addDependency(javaDep)
                              .accesswidener("fishmodloader.accesswidener")
                              .build()),
              new ModCandidate.BuiltinMod(
                      Collections.singletonList(gameJarPath),
                      new BuiltinModMetadata.Builder("minecraft", "1.6.4-mite")
                              .setEnvironment(ModEnvironment.UNIVERSAL)
                              .setName("Minecraft")
                              .build()),
               new ModCandidate.BuiltinMod(
                      Collections.singletonList(gameJarPath),
                      new BuiltinModMetadata.Builder("mite", String.valueOf(MITEReleaseAccess.miteRelease))
                              .setEnvironment(ModEnvironment.UNIVERSAL)
                              .setName("Minecraft is Too Easy")
                              .addAuthor("Avernite", Map.of("homepage", "https://avernite.ca"))
                              .build())
      );
   }
}
