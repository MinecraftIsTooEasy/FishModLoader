package net.xiaoyu233.fml.util;

import java.lang.reflect.Constructor;
import java.util.Arrays;
import net.xiaoyu233.fml.FishLoader;

public class ReflectHelper {
   public static <T> T dyCast(Object from) {
      return (T) from;
   }

   public static <T> T dyCast(Class<T> to, Object from) {
      return (T) from;
   }

   public static <T> T createInstance(Class<T> tClass, Object... args) {
      Class<?>[] types = Arrays.stream(args).map(Object::getClass).toArray(Class<?>[]::new);
      return createInstance(tClass, types, args);
   }

   public static <T> T createInstance(Class<T> tClass, Class<?>[] types, Object... args) {
      try {
         Constructor<T> ctor = tClass.getDeclaredConstructor(types);
         if (!ctor.canAccess(null) && !ctor.trySetAccessible()) {
            throw new IllegalAccessException("Cannot access " + ctor);
         }
         return ctor.newInstance(args);
      } catch (ReflectiveOperationException failure) {
         FishLoader.LOGGER.error("Cannot construct {}", tClass.getName(), failure);
         return null;
      }
   }
}
