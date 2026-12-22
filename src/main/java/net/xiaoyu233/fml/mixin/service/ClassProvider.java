package net.xiaoyu233.fml.mixin.service;

import net.xiaoyu233.fml.relaunch.Launch;
import org.spongepowered.asm.service.IClassProvider;
import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Arrays;
import java.util.regex.Pattern;

/** Legacy entry points for mods that used the old Mixin class provider. */
@Deprecated
public class ClassProvider implements IClassProvider {
   ClassProvider() {}

   public static URL[] getSystemClassPathURLs() {
      return Arrays.stream(System.getProperty("java.class.path").split(Pattern.quote(File.pathSeparator), -1))
              .map(entry -> {
                 try {
                    return new File(entry).toURI().toURL();
                 } catch (MalformedURLException ex) {
                    throw new IllegalArgumentException(entry, ex);
                 }
              }).toArray(URL[]::new);
   }

   /** @deprecated */
   @Deprecated
   public URL[] getClassPath() {
      return getSystemClassPathURLs();
   }

   public Class<?> findClass(String name) throws ClassNotFoundException {
      return Class.forName(name, true, Launch.knotLoader.getClassLoader());
   }

   public Class<?> findClass(String name, boolean initialize) throws ClassNotFoundException {
      return Class.forName(name, initialize, Launch.knotLoader.getClassLoader());
   }

   public Class<?> findAgentClass(String name, boolean initialize) throws ClassNotFoundException {
      return Class.forName(name, initialize, Launch.knotLoader.getClassLoader());
   }
}
