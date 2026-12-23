package net.xiaoyu233.fml.util;

import net.xiaoyu233.fml.FishLoader;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.annotation.Annotation;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;

public class PackageLoader {
    public static List<String> getClasses(String packageName, ClassLoader classLoader,
                                          Class<? extends Annotation> targetAnnotation) {
        String resource = packageName.replace('.', '/');
        List<String> classes = new ArrayList<>();
        try {
            var roots = classLoader.getResources(resource);
            if (!roots.hasMoreElements()) {
                // A JAR can contain class entries without explicit package directories.
                URL source = FishLoader.class.getProtectionDomain().getCodeSource().getLocation();
                if ("file".equals(source.getProtocol()) && Files.isDirectory(UrlUtil.asPath(source))) {
                    return classes;
                }
                return findClassInJar(packageName, source, targetAnnotation);
            }

            while (roots.hasMoreElements()) {
                URL root = roots.nextElement();
                switch (root.getProtocol()) {
                    case "file" -> classes.addAll(findClassByDirectory(packageName, UrlUtil.asPath(root).toString(),
                            classLoader, targetAnnotation));
                    case "jar" -> classes.addAll(findClassInJar(packageName, root, targetAnnotation));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot enumerate package " + packageName, e);
        }
        return classes;
    }

    public static List<String> findClassByDirectory(String packageName, String packagePath, ClassLoader classLoader,
                                                     Class<? extends Annotation> targetAnnotation) {
        Path root = Path.of(packagePath);
        List<String> classes = new ArrayList<>();
        if (!Files.isDirectory(root)) return classes;

        try (var files = Files.walk(root)) {
            for (var iterator = files.iterator(); iterator.hasNext();) {
                Path path = iterator.next();
                if (!path.toString().endsWith(".class") || !Files.isRegularFile(path)) continue;
                try (InputStream in = Files.newInputStream(path)) {
                    collectClass(in, targetAnnotation, classes);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot scan package " + packageName + " in " + root, e);
        }
        return classes;
    }

    public static List<String> findClassInJar(String packageName, URL url, Class<? extends Annotation> targetAnnotation) {
        String prefix = packageName.replace('.', '/') + "/";
        List<String> classes = new ArrayList<>();
        try (JarFile jar = openJar(url)) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                String name = entry.getName();
                if (name.startsWith("/")) name = name.substring(1);
                if (!name.startsWith(prefix) || !name.endsWith(".class")) continue;
                try (InputStream in = jar.getInputStream(entry)) {
                    collectClass(in, targetAnnotation, classes);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot scan package " + packageName + " in " + url, e);
        }
        return classes;
    }

    private static JarFile openJar(URL url) throws IOException {
        if (url.openConnection() instanceof JarURLConnection connection) {
            // Closing this scan must not close the class loader's cached JAR.
            connection.setUseCaches(false);
            return connection.getJarFile();
        }
        return new JarFile(UrlUtil.asPath(url).toFile());
    }

    // Read annotations without defining any game or Mixin classes before transformation.
    private static void collectClass(InputStream in, Class<? extends Annotation> annotation, List<String> classes)
            throws IOException {
        ClassReader reader = new ClassReader(in);
        String name = reader.getClassName().replace('/', '.');
        if (annotation == null) {
            classes.add(name);
            return;
        }

        String descriptor = Type.getDescriptor(annotation);
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                if (descriptor.equals(desc)) classes.add(name);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }
}
