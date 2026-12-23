/*
 * Copyright 2016 FabricMC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.xiaoyu233.fml.classloading;

import com.chocohead.mm.AsmTransformer;
import com.llamalad7.mixinextras.utils.ClassGenUtils;
import net.fabricmc.loader.impl.util.SystemProperties;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.classloading.dump.DumpClassExtension;
import net.xiaoyu233.fml.mixin.service.MixinService;
import net.xiaoyu233.fml.relaunch.StartupProfiler;
import net.xiaoyu233.fml.util.LoaderUtil;
import net.xiaoyu233.fml.util.Log;
import net.xiaoyu233.fml.util.ManifestUtil;
import net.xiaoyu233.fml.util.UrlConversionException;
import net.xiaoyu233.fml.util.UrlUtil;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;

import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.cert.Certificate;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.jar.Manifest;

public final class KnotClassDelegate<T extends ClassLoader & KnotClassDelegate.ClassLoaderAccess> implements KnotClassLoaderInterface {
	private static final boolean LOG_CLASS_LOAD = System.getProperty(SystemProperties.DEBUG_LOG_CLASS_LOAD) != null;
	private static final boolean LOG_CLASS_LOAD_ERRORS = LOG_CLASS_LOAD || System.getProperty(SystemProperties.DEBUG_LOG_CLASS_LOAD_ERRORS) != null;
	private static final boolean LOG_TRANSFORM_ERRORS = System.getProperty(SystemProperties.DEBUG_LOG_TRANSFORM_ERRORS) != null;
	private static final boolean DISABLE_ISOLATION = System.getProperty(SystemProperties.DEBUG_DISABLE_CLASS_PATH_ISOLATION) != null;
	private static final ClassLoader PLATFORM_CLASS_LOADER = ClassLoader.getPlatformClassLoader();
	private final Map<Path, Metadata> metadataCache = new ConcurrentHashMap<>();
	private final T classLoader;
	private final ClassLoader parentClassLoader;
	private final Set<String> blockedClassPrefix = new CopyOnWriteArraySet<>();
	private final Set<String> whitelistClassPrefix = new CopyOnWriteArraySet<>();
	private final Set<String> whitelistClassFamilies = ConcurrentHashMap.newKeySet();
	private final Map<Path, String[]> allowedPrefixes = new ConcurrentHashMap<>();
	private final Set<String> parentSourcedClasses = ConcurrentHashMap.newKeySet();
	// Publish the transformer only after both transformation stages are ready.
	private volatile IMixinTransformer mixinTransformer;
	private boolean lwjgl3;
	private boolean dedicatedServer;
	private volatile Set<Path> codeSources = Collections.emptySet();
	private volatile Set<Path> validParentCodeSources = Collections.emptySet();
	private volatile AsmTransformer asmTransformer;

	KnotClassDelegate(T classLoader, ClassLoader parentClassLoader) {
		this.classLoader = classLoader;
		this.parentClassLoader = parentClassLoader;
	}

	private IMixinTransformer transformerFor(String name) {
		return name.startsWith("org.apache.logging.log4j.") ? null : mixinTransformer;
	}

	static boolean hasRegularCodeSource(URL url) {
		return url.getProtocol().equals("file") || url.getProtocol().equals("jar");
	}

	private static Path getCodeSource(URL url, String fileName) {
		try {
			return LoaderUtil.normalizeExistingPath(UrlUtil.getCodeSource(url, fileName));
		} catch (UrlConversionException e) {
			throw new RuntimeException(e);
		}
	}

	@Override
	public ClassLoader getClassLoader() {
		return classLoader;
	}

	@Override
	public synchronized void initializeTransformers(AsmTransformer asmTransformer) {
		if (mixinTransformer != null) throw new IllegalStateException("Cannot initialize KnotClassDelegate twice!");

		IMixinTransformer transformer = MixinService.getTransformer();
		if (transformer == null) {
			throw new IllegalStateException("Mixin did not offer a transformer to the FishLoader service before Knot initialization");
		}
		setAsmPlugin(asmTransformer);
		if (transformer.getExtensions() instanceof Extensions extensions) {
			extensions.add(new DumpClassExtension());
		}
		dedicatedServer = FishLoader.isServer();
		lwjgl3 = !dedicatedServer;
		mixinTransformer = transformer;
	}

	@Override
	public synchronized void addCodeSource(Path path) {
		path = LoaderUtil.normalizeExistingPath(path);
		if (codeSources.contains(path)) return;

		try {
			classLoader.addUrlFwd(UrlUtil.asUrl(path));
		} catch (MalformedURLException e) {
			throw new RuntimeException(e);
		}

		Set<Path> updated = new HashSet<>(codeSources);
		updated.add(path);
		codeSources = Set.copyOf(updated);
		if (LOG_CLASS_LOAD_ERRORS) Log.info("added code source {}", path);
	}

	@Override
	public void addUrl(URL url) {
		this.classLoader.addUrlFwd(url);
	}

	@Override
	public void setAllowedPrefixes(Path codeSource, String... prefixes) {
		codeSource = LoaderUtil.normalizeExistingPath(codeSource);

		if (prefixes.length == 0) {
			allowedPrefixes.remove(codeSource);
		} else {
			allowedPrefixes.put(codeSource, prefixes.clone());
		}
	}

	@Override
	public void setValidParentClassPath(Collection<Path> paths) {
		Set<Path> validPaths = new HashSet<>(paths.size(), 1);

		for (Path path : paths) {
			validPaths.add(LoaderUtil.normalizeExistingPath(path));
		}

		this.validParentCodeSources = validPaths;
	}

	@Override
	public Manifest getManifest(Path codeSource) {
		return getMetadata(LoaderUtil.normalizeExistingPath(codeSource)).manifest();
	}

	@Override
	public void blockClassPrefix(String prefix) {
		this.blockedClassPrefix.add(prefix);
	}

	@Override
	public void whitelistClassPrefix(String prefix){
		this.whitelistClassPrefix.add(prefix);
	}

	@Override
	public void whitelistClassFamily(String name) {
		whitelistClassFamilies.add(name);
	}

	@Override
	public void unlockBlocking() {
		this.blockedClassPrefix.clear();
	}

	@Override
	public boolean isClassLoaded(String name) {
		synchronized (classLoader.getClassLoadingLockFwd(name)) {
			return classLoader.findLoadedClassFwd(name) != null;
		}
	}

	@Override
	public Class<?> loadIntoTarget(String name) throws ClassNotFoundException {
		synchronized (classLoader.getClassLoadingLockFwd(name)) {
			Class<?> c = classLoader.findLoadedClassFwd(name);

			if (c == null) {
				c = tryLoadClass(name, true);

				if (c == null) {
					throw new ClassNotFoundException("can't find class "+name);
				} else if (LOG_CLASS_LOAD) {
					Log.info("loaded class {} into target", name);
				}
			}

			classLoader.resolveClassFwd(c);

			return c;
		}
	}

	Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
		synchronized (classLoader.getClassLoadingLockFwd(name)) {
			Class<?> c = classLoader.findLoadedClassFwd(name);

			if (c == null) {
				if (name.startsWith("java.")) { // fast path for java.** (can only be loaded by the platform CL anyway)
					c = PLATFORM_CLASS_LOADER.loadClass(name);
				}  else {
					c = tryLoadClass(name, false); // try local load

					if (c == null) { // not available locally, try system class loader
						String fileName = LoaderUtil.getClassFileName(name);
						URL url = parentClassLoader.getResource(fileName);

						if (url == null) { // no .class file
							try {
								c = PLATFORM_CLASS_LOADER.loadClass(name);
								if (LOG_CLASS_LOAD) Log.info("loaded resource-less class {} from platform class loader", name);
							} catch (ClassNotFoundException e) {
								if (LOG_CLASS_LOAD_ERRORS) Log.warn("can't find class {}", name);
								throw e;
							}
						} else if (!isValidParentUrl(url, fileName)) { // available, but restricted
							// The class would technically be available, but the game provider restricted it from being
							// loaded by setting validParentUrls and not including "url". Typical causes are:
							// - accessing classes too early (game libs shouldn't be used until Loader is ready)
							// - using jars that are only transient (deobfuscation input or pass-through installers)
							String msg = String.format("can't load class %s at %s as it hasn't been exposed to the game (yet? The system property "+SystemProperties.PATH_GROUPS+" may not be set correctly in-dev)",
									name, getCodeSource(url, fileName));
							if (LOG_CLASS_LOAD_ERRORS) Log.warn( msg);
							throw new ClassNotFoundException(msg);
						} else { // load from system cl
							if (LOG_CLASS_LOAD) Log.info("loading class {} using the parent class loader", name);
							c = parentClassLoader.loadClass(name);
						}
					} else if (LOG_CLASS_LOAD) {
						Log.info("loaded class {}", name);
					}
				}
			}

			if (resolve) {
				classLoader.resolveClassFwd(c);
			}

			return c;
		}
	}

	/**
	 * Check if an url is loadable by the parent class loader.
	 *
	 * <p>This handles explicit parent url whitelisting by {@link #validParentCodeSources} or shadowing by {@link #codeSources}
	 */
	private boolean isValidParentUrl(URL url, String fileName) {
		if (url == null) return false;
		if (DISABLE_ISOLATION) return true;
		if (!hasRegularCodeSource(url)) return true;

		Path codeSource = getCodeSource(url, fileName);
		Set<Path> validParentCodeSources = this.validParentCodeSources;

		if (validParentCodeSources != null) { // explicit whitelist (in addition to platform cl classes)
			return validParentCodeSources.contains(codeSource) || PLATFORM_CLASS_LOADER.getResource(fileName) != null;
		} else { // reject urls shadowed by this cl
			return !codeSources.contains(codeSource);
		}
	}

	private static boolean matchesPrefix(String name, Set<String> prefixes) {
		for (String prefix : prefixes) {
			if (name.startsWith(prefix)) return true;
		}
		return false;
	}

	Class<?> tryLoadClass(String name, boolean allowFromParent) throws ClassNotFoundException {
		if (name.startsWith("java.")) return null;
		if (matchesPrefix(name, blockedClassPrefix) && !matchesPrefix(name, whitelistClassPrefix)) {
			int nested = name.indexOf('$');
			if (!whitelistClassFamilies.contains(nested < 0 ? name : name.substring(0, nested))) return null;
		}

		if (!allowedPrefixes.isEmpty() && !DISABLE_ISOLATION) { // check prefix restrictions (allows exposing libraries partially during startup)
			String fileName = LoaderUtil.getClassFileName(name);
			URL url = classLoader.getResource(fileName);

			if (url != null && hasRegularCodeSource(url)) {
				Path codeSource = getCodeSource(url, fileName);
				String[] prefixes = allowedPrefixes.get(codeSource);

				if (prefixes != null) {
					assert prefixes.length > 0;
					boolean found = false;

					for (String prefix : prefixes) {
						if (name.startsWith(prefix)) {
							found = true;
							break;
						}
					}

					if (!found) {
						String msg = "class "+name+" is currently restricted from being loaded";
						if (LOG_CLASS_LOAD_ERRORS) Log.warn(msg);
						throw new ClassNotFoundException(msg);
					}
				}
			}
		}

		if (!allowFromParent && !parentSourcedClasses.isEmpty()) { // propagate loadIntoTarget behavior to its nested classes
			int pos = name.length();

			while ((pos = name.lastIndexOf('$', pos - 1)) > 0) {
				if (parentSourcedClasses.contains(name.substring(0, pos))) {
					allowFromParent = true;
					break;
				}
			}
		}

		String fileName = LoaderUtil.getClassFileName(name);
		URL source = findClassResource(fileName, allowFromParent);
		// MixinExtras generates LocalRef implementations in the parent loader.
		// Define the same bytes in Knot so they implement the game's copy of LocalRef.
		byte[] input = source == null && name.startsWith("com.llamalad7.mixinextras.sugar.impl.ref.generated.")
				? ClassGenUtils.getDefinitions().get(name) : null;
		if (input == null) input = getPostMixinClassByteArray(name, source);
		if (input == null) return null;
		// Keep the original LWJGL descriptors available to Mixin injection points.
		if (lwjgl3 && !name.startsWith("org.lwjgl.") && !name.startsWith("org.lwjglx.")
				&& !name.startsWith("org.objectweb.asm.") && !name.startsWith("org.spongepowered.asm.")
				&& !name.startsWith("net.xiaoyu233.fml.classloading.")) {
			input = Lwjgl3Transformer.transform(input);
		} else if (dedicatedServer && name.equals(Lwjgl3Transformer.CLIENT_CLASS)) {
			input = Lwjgl3Transformer.transformServerClientClass(input);
		}

		// The class we're currently loading could have been loaded already during Mixin initialization triggered by `getPostMixinClassByteArray`.
		// If this is the case, we want to return the instance that was already defined to avoid attempting a duplicate definition.
		Class<?> existingClass = classLoader.findLoadedClassFwd(name);

		if (existingClass != null) {
			return existingClass;
		}

		if (allowFromParent) {
			parentSourcedClasses.add(name);
		}

		// Reuse the URL that supplied the bytes. Generated classes have no input resource.
		Metadata metadata = source != null && hasRegularCodeSource(source)
				? getMetadata(getCodeSource(source, fileName)) : Metadata.EMPTY;

		int pkgDelimiterPos = name.lastIndexOf('.');

		if (pkgDelimiterPos > 0) {
			// TODO: package definition stub
			String pkgString = name.substring(0, pkgDelimiterPos);

			if (classLoader.getPackageFwd(pkgString) == null) {
				try {
					classLoader.definePackageFwd(pkgString, null, null, null, null, null, null, null);
				} catch (IllegalArgumentException e) { // presumably concurrent package definition
					if (classLoader.getPackageFwd(pkgString) == null) throw e; // still not defined?
				}
			}
		}

		Class<?> defined = classLoader.defineClassFwd(name, input, 0, input.length, metadata.codeSource());
		StartupProfiler.classDefined();
		return defined;
	}

	private Metadata getMetadata(Path codeSource) {
		return metadataCache.computeIfAbsent(codeSource, Metadata::read);
	}

	private byte[] getPostMixinClassByteArray(String name, URL source) {
		IMixinTransformer transformer = transformerFor(name);
		byte[] input = getPreMixinClassByteArray(name, source, transformer != null);
		if (transformer == null) return input;

		try {
			// Mixin can generate synthetic classes even when no input file exists.
			if (!StartupProfiler.active()) return transformer.transformClassBytes(name, name, input);
			long start = System.nanoTime();
			byte[] result = transformer.transformClassBytes(name, name, input);
			StartupProfiler.transformed(start);
			return result;
		} catch (Throwable t) {
			String msg = String.format("Mixin transformation of %s failed", name);
			if (LOG_TRANSFORM_ERRORS) Log.warn( msg, t);

			throw new RuntimeException(msg, t);
		}
	}

	@Override
	public byte[] getPreMixinClassBytes(String name) {
		name = name.replace('/', '.');
		URL source = findClassResource(LoaderUtil.getClassFileName(name), true);
		return getPreMixinClassByteArray(name, source, transformerFor(name) != null);
	}

	@Override
	public Optional<Path> findClassCodeSource(String className) {
		String classFileName = LoaderUtil.getClassFileName(className);
		URL url = this.classLoader.getResource(classFileName);
		if (url != null && hasRegularCodeSource(url)) {
			return Optional.of(getCodeSource(url, classFileName));
		}
		return Optional.empty();
	}

	/**
	 * Runs all the class transformers except mixin.
	 */
	private byte[] getPreMixinClassByteArray(String name, URL source, boolean transform) {
		try {
			byte[] input = readClassBytes(source);
			if (!transform || input == null) return input;
			return FMLClassTransformer.transform(name, input, asmTransformer);
		} catch (IOException e) {
			throw new RuntimeException("Failed to load class file for '" + name + "'!", e);
		}
	}

	@Override
	public byte[] getRawClassBytes(String name) throws IOException {
		return readClassBytes(findClassResource(LoaderUtil.getClassFileName(name), true));
	}

	private URL findClassResource(String file, boolean allowFromParent) {
		URL local = classLoader.findResourceFwd(file);
		if (local != null || !allowFromParent) return local;
		URL parent = parentClassLoader.getResource(file);
		if (parent == null || isValidParentUrl(parent, file)) return parent;
		if (LOG_CLASS_LOAD) Log.info("refusing to load class {} at {} from parent class loader", file, getCodeSource(parent, file));
		return null;
	}

	private static byte[] readClassBytes(URL source) throws IOException {
		if (source == null) return null;
		try (InputStream stream = source.openStream()) {
			return stream.readAllBytes();
		}
	}

	@Override
	public Set<Path> getCodeSource() {
		return this.codeSources;
	}

    public void setAsmPlugin(AsmTransformer asmTransformer) {
        this.asmTransformer = Objects.requireNonNull(asmTransformer, "asmTransformer");
    }

    public interface ClassLoaderAccess {
		void addUrlFwd(URL url);
		URL findResourceFwd(String name);
		Package getPackageFwd(String name);
		Package definePackageFwd(String name, String specTitle, String specVersion, String specVendor, String implTitle, String implVersion, String implVendor, URL sealBase) throws IllegalArgumentException;

		Object getClassLoadingLockFwd(String name);
		Class<?> findLoadedClassFwd(String name);
		Class<?> defineClassFwd(String name, byte[] b, int off, int len, CodeSource cs);
		void resolveClassFwd(Class<?> cls);
	}

	record Metadata(Manifest manifest, CodeSource codeSource) {
		static final Metadata EMPTY = new Metadata(null, null);

		static Metadata read(Path path) {
			Manifest manifest = null;
			Certificate[] certificates = null;
			try {
				if (Files.isDirectory(path)) {
					manifest = ManifestUtil.readManifest(path);
				} else if (URI.create("jar:" + path.toUri() + "!/").toURL().openConnection() instanceof JarURLConnection jar) {
					// A missing manifest is valid. Reopening the same archive as a ZIP filesystem
					// cannot supply one and may interfere with a mod's shared filesystem.
					manifest = jar.getManifest();
					certificates = jar.getCertificates();
				}
			} catch (IOException e) {
				if (LOG_CLASS_LOAD_ERRORS) Log.warn("Failed to read metadata from {}", path, e);
			}
			try {
				return new Metadata(manifest, new CodeSource(UrlUtil.asUrl(path), certificates));
			} catch (MalformedURLException e) {
				throw new IllegalArgumentException("Invalid class source " + path, e);
			}
		}
	}
}
