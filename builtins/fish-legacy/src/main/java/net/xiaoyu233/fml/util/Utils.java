package net.xiaoyu233.fml.util;

import org.moddedmite.fishloader.api.Loader;

import javax.annotation.Nonnull;
import java.io.*;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

public class Utils {
   private static final DateTimeFormatter format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

   public static String calcMD5(File file) {
      try {

         try (InputStream stream = Files.newInputStream(file.toPath(), StandardOpenOption.READ)) {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] buf = new byte[8192];

            int len;
            while ((len = stream.read(buf)) > 0) {
               digest.update(buf, 0, len);
            }

            return toHexString(digest.digest());
         }
      } catch (NoSuchAlgorithmException | IOException var18) {
         var18.printStackTrace();
         return "";
      }
   }

   public static void extractFileFromJar(String path, @Nonnull File outFile, boolean override) throws IOException {
      if (outFile.exists() && !override){
         return;
      }
      try (InputStream in = Utils.class.getResourceAsStream(path)) {
         if (in == null) throw new FileNotFoundException(path);
         Files.createDirectories(outFile.toPath().toAbsolutePath().getParent());
         try (OutputStream out = Files.newOutputStream(outFile.toPath())) {
            copy(in, out);
         }
      }
   }

   public static void copy(InputStream source, OutputStream target) throws IOException {
      source.transferTo(target);
   }

   public static String getLibFileLocation() {
      try {
         return new File(Loader.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
      } catch (URISyntaxException e) {
         throw new IllegalStateException(e);
      }
   }

   public static String getLibFileLocationRawURL() {
      return Loader.class.getProtectionDomain().getCodeSource().getLocation().getFile();
   }

   public static Map<String, InputStream> getAllFilesBelow(File dir, String ext) throws FileNotFoundException {
      Map<String, InputStream> files = new HashMap<>();
      if (dir.isDirectory()) {
         File[] files1 = dir.listFiles();
         if (files1 != null) {

            for (File listFile : files1) {
               if (listFile.isFile() && listFile.getName().endsWith(ext)) {
                  files.put(listFile.getAbsolutePath().replace(dir.getAbsolutePath(), ""), new FileInputStream(listFile));
               } else {
                  files.putAll(getAllFilesBelow(listFile, ext));
               }
            }
         }
      }

      return files;
   }

   public static Map<String, InputStream> getInternalClassesFromJar(Predicate<String> nameChecker) throws IOException {
      File lib = new File(getLibFileLocation());
      Map<String, InputStream> result = new HashMap<>();
      if (lib.isFile()) {
         try (JarFile jar = new JarFile(lib)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
               JarEntry entry = entries.nextElement();
               if (!nameChecker.test(entry.getName())) continue;
               try (InputStream in = jar.getInputStream(entry)) {
                  result.put(entry.getName(), new ByteArrayInputStream(in.readAllBytes()));
               }
            }
         }
      }
      return result;
   }

   public static Map<String, InputStream> getInternalClassesFromJar(String packageName) throws IOException {
      File lib = new File(getLibFileLocation());
      if (lib.isDirectory()) return getAllFilesBelow(new File(lib, packageName), ".class");
      return getInternalClassesFromJar(name -> name.contains(packageName) && name.endsWith(".class"));
   }

   public static byte[] readAllBytes(InputStream stream) throws IOException {
      return stream.readAllBytes();
   }

   public static File createJar(String name) throws IOException {
      File jarFile = new File((new File(getLibFileLocation())).getParentFile(), name + ".jar");
      Manifest manifest = new Manifest();
      manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
      try (JarOutputStream out = new JarOutputStream(new FileOutputStream(jarFile), manifest)) {
         out.finish();
      }
      return jarFile;
   }

   public static String toHexString(byte[] data) {
      return HexFormat.of().withUpperCase().formatHex(data);
   }

   public static String getInternalNameFromDesc(String desc) {
      int startIndex = 1;

      while(true) {
         char c = desc.charAt(startIndex);
         if (c != '[' && c != 'L') {
            return desc.substring(startIndex, desc.length() - 1);
         }

         ++startIndex;
      }
   }

   public static <R> R safeMake(Utils.DangerConsumer<R> maker, R defaultResult) {
      try {
         return maker.dangerGet();
      } catch (Throwable failure) {
         failure.printStackTrace();
         return defaultResult;
      }
   }

   public static void logInfoConsole(String msg) {
      System.out.println(format.format(LocalDateTime.now()) + " [INFO] " + msg);
   }

   public static boolean isJavaType(String name) {
      return !name.endsWith(";");
   }

   @FunctionalInterface
   public interface DangerConsumer<R> {
      R dangerGet() throws Throwable;
   }
}
