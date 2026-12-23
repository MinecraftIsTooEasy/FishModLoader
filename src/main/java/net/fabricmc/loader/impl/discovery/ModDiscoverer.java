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

package net.fabricmc.loader.impl.discovery;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.FormattedException;
import net.fabricmc.loader.impl.discovery.ModCandidateFinder.ModCandidateConsumer;
import net.fabricmc.loader.impl.metadata.*;
import net.fabricmc.loader.impl.util.ExceptionUtil;
import net.fabricmc.loader.impl.util.LoaderUtil;
import net.fabricmc.loader.impl.util.SystemProperties;
import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;
import net.xiaoyu233.fml.FishLoader;
import org.moddedmite.fishloader.builtin.BuiltinPlan;
import org.moddedmite.fishloader.builtin.DiscoveryPolicy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

public final class ModDiscoverer {
	private final BuiltinPlan plan;
	private final DiscoveryPolicy policy;
	private final VersionOverrides versionOverrides;
	private final DependencyOverrides depOverrides;
	private final List<ModCandidateFinder> candidateFinders = new ArrayList<>();
	private final EnvType envType;
	private final boolean development;
	private final List<ModCandidate.BuiltinMod> builtins;
	private final Map<Long, ModScanTask> jijDedupMap = new ConcurrentHashMap<>(); // avoids reading the same jar twice
	private final List<NestedModInitData> nestedModInitDatas = Collections.synchronizedList(new ArrayList<>()); // breaks potential cycles from deduplication

	public ModDiscoverer(VersionOverrides versionOverrides, DependencyOverrides depOverrides) {
		this(versionOverrides, depOverrides, FishLoader.getEnvironmentType(), FishLoader.isDevelopmentEnvironment(), FishLoader.getBuiltinMods());
	}

	public ModDiscoverer(VersionOverrides versionOverrides, DependencyOverrides depOverrides, EnvType envType,
			boolean development, List<ModCandidate.BuiltinMod> builtins) {
		this(versionOverrides, depOverrides, envType, development, builtins, BuiltinPlan.load(envType, builtins));
	}

	public ModDiscoverer(VersionOverrides versionOverrides, DependencyOverrides depOverrides, EnvType envType,
			boolean development, List<ModCandidate.BuiltinMod> builtins, BuiltinPlan plan) {
		this.plan = plan;
		this.policy = plan.discovery();
		this.envType = envType;
		this.development = development;
		this.builtins = plan.candidates(builtins);
		this.versionOverrides = versionOverrides;
		this.depOverrides = depOverrides;
	}

	private static boolean isValidNestedJarEntry(ZipEntry entry) {
		return entry != null && !entry.isDirectory() && entry.getName().endsWith(".jar");
	}

	static ByteBuffer readMod(InputStream is) throws IOException {
		int available = is.available();
		boolean availableGood = available > 1;
		byte[] buffer = new byte[availableGood ? available : 30_000];
		int offset = 0;
		int len;

		while ((len = is.read(buffer, offset, buffer.length - offset)) >= 0) {
			offset += len;

			if (offset == buffer.length) {
				if (availableGood) {
					int val = is.read();
					if (val < 0) break;

					availableGood = false;
					buffer = Arrays.copyOf(buffer, Math.max(buffer.length * 2, 30_000));
					buffer[offset++] = (byte) val;
				} else {
					buffer = Arrays.copyOf(buffer, buffer.length * 2);
				}
			}
		}

		return ByteBuffer.wrap(buffer, 0, offset);
	}

	public void addCandidateFinder(ModCandidateFinder f) {
		candidateFinders.add(f);
	}

	public List<ModCandidate> discoverMods(Map<String, Set<ModCandidate>> envDisabledModsOut) throws ModResolutionException {
		long startTime = System.nanoTime();
		for (String id : policy.modules()) {
			FishLoader.LOGGER.info("Builtin discovery {}: {}", id, policy.disabled(id) ? "disabled" : "active");
		}
		plan.decisions().forEach((id, state) -> FishLoader.LOGGER.info("Builtin mod {}: {}", id, state));
		List<ModCandidate> candidates = new ArrayList<>();

		// add builtin mods
		for (ModCandidate.BuiltinMod mod : builtins) {
			ModCandidate candidate = ModCandidate.createBuiltin(mod, versionOverrides, depOverrides);
			candidates.add(MetadataVerifier.verifyIndev(candidate, development));
		}

		// Add the current Java version
		candidates.add(MetadataVerifier.verifyIndev(createJavaMod(), development));

		ForkJoinPool pool = new ForkJoinPool();
		Set<Path> processedPaths = new HashSet<>(); // suppresses duplicate paths
		List<Future<ModCandidate>> futures = new ArrayList<>();

		ModCandidateConsumer taskSubmitter = (paths, requiresRemap) -> {
			if (paths.size() == 1) {
				Path path = LoaderUtil.normalizeExistingPath(paths.get(0));

				if (processedPaths.add(path)) {
					futures.add(pool.submit(new ModScanTask(Collections.singletonList(path), requiresRemap)));
				}
			} else {
				List<Path> normalizedPaths = new ArrayList<>(paths.size());

				for (Path path : paths) {
					normalizedPaths.add(LoaderUtil.normalizeExistingPath(path));
				}

				if (!processedPaths.containsAll(normalizedPaths)) {
					processedPaths.addAll(normalizedPaths);
					futures.add(pool.submit(new ModScanTask(normalizedPaths, requiresRemap)));
				}
			}
		};

		for (ModCandidateFinder finder : candidateFinders) {
			finder.findCandidates(taskSubmitter, policy);
		}

		ModResolutionException exception = null;

		int timeout = Integer.getInteger(SystemProperties.DEBUG_DISCOVERY_TIMEOUT, 60);
		if (timeout <= 0) timeout = Integer.MAX_VALUE;

		try {
			pool.shutdown();

			pool.awaitTermination(timeout, TimeUnit.SECONDS);

			for (Future<ModCandidate> future : futures) {
				if (!future.isDone()) {
					throw new TimeoutException();
				}

				try {
					ModCandidate candidate = future.get();
					if (candidate != null) candidates.add(candidate);
				} catch (ExecutionException e) {
					exception = ExceptionUtil.gatherExceptions(e, exception, exc -> new ModResolutionException("Mod discovery failed!", exc));
				}
			}

			for (NestedModInitData data : nestedModInitDatas) {
				for (Future<ModCandidate> future : data.futures) {
					if (!future.isDone()) {
						throw new TimeoutException();
					}

					try {
						ModCandidate candidate = future.get();
						if (candidate != null) data.target.add(candidate);
					} catch (ExecutionException e) {
						exception = ExceptionUtil.gatherExceptions(e, exception, exc -> new ModResolutionException("Mod discovery failed!", exc));
					}
				}
			}
		} catch (TimeoutException e) {
			throw new FormattedException("Mod discovery took too long!",
					"Analyzing the mod folder contents took longer than %d seconds. This may be caused by unusually slow hardware, pathological antivirus interference or other issues. The timeout can be changed with the system property %s (-D%<s=<desired timeout in seconds>).",
					timeout, SystemProperties.DEBUG_DISCOVERY_TIMEOUT);
		} catch (InterruptedException e) {
			throw new FormattedException("Mod discovery interrupted!", e);
		}

		if (exception != null) {
			throw exception;
		}

		// gather all mods (root+nested), initialize parent data

		Set<ModCandidate> ret = Collections.newSetFromMap(new IdentityHashMap<>(candidates.size() * 2));
		Queue<ModCandidate> queue = new ArrayDeque<>(candidates);
		ModCandidate mod;

		while ((mod = queue.poll()) != null) {
			if (mod.getMetadata().loadsInEnvironment(envType)) {
				if (!mod.isBuiltin() && policy.disabled(mod.getId())) {
					Log.info(LogCategory.DISCOVERY, "Skipping disabled mod %s", mod.getId());
					continue;
				}

				if (!ret.add(mod)) continue;

				for (ModCandidate child : mod.getNestedMods()) {
					if (child.addParent(mod)) {
						queue.add(child);
					}
				}
			} else {
				envDisabledModsOut.computeIfAbsent(mod.getId(), ignore -> Collections.newSetFromMap(new IdentityHashMap<>())).add(mod);
			}
		}

		long endTime = System.nanoTime();

		Log.debug(LogCategory.DISCOVERY, "Mod discovery time: %.1f ms", (endTime - startTime) * 1e-6);

		return new ArrayList<>(ret);
	}

	private ModCandidate createJavaMod() {
		BuiltinModMetadata metadata = new BuiltinModMetadata.Builder("java", System.getProperty("java.specification.version").replaceFirst("^1\\.", ""))
				.setName(System.getProperty("java.vm.name"))
				.build();
		ModCandidate.BuiltinMod builtinMod = new ModCandidate.BuiltinMod(Collections.singletonList(Paths.get(System.getProperty("java.home"))), metadata);

		return ModCandidate.createBuiltin(builtinMod, versionOverrides, depOverrides);
	}

	private interface ZipEntrySource {
		ZipEntry getNextEntry() throws IOException;
		RewindableInputStream getInputStream() throws IOException;
	}

	private static final class RewindableInputStream extends InputStream {
		private final ByteBuffer buffer;
		private int pos;

		RewindableInputStream(InputStream parent) throws IOException { // no parent.close()
			buffer = readMod(parent);

			assert buffer.hasArray() && buffer.arrayOffset() == 0 && buffer.position() == 0;
		}

		public ByteBuffer getBuffer() {
			return buffer;
		}

		public void rewind() {
			pos = 0;
		}

		@Override
		public int read() throws IOException {
			if (pos >= buffer.limit()) {
				return -1;
			} else {
				return buffer.get(pos++) & 0xff;
			}
		}

		@Override
		public int read(byte[] b, int off, int len) throws IOException {
			int rem = buffer.limit() - pos;

			if (rem <= 0) {
				return -1;
			} else {
				len = Math.min(len, rem);
				System.arraycopy(buffer.array(), pos, b, off, len);
				pos += len;

				return len;
			}
		}
	}

	private static class NestedModInitData {
		final List<? extends Future<ModCandidate>> futures;
		final List<ModCandidate> target;

		NestedModInitData(List<? extends Future<ModCandidate>> futures, List<ModCandidate> target) {
			this.futures = futures;
			this.target = target;
		}
	}

	@SuppressWarnings("serial")
	final class ModScanTask extends RecursiveTask<ModCandidate> {
		private final List<Path> paths;
		private final String localPath;
		private final RewindableInputStream is;
		private final long hash;
		private final boolean requiresRemap;
		private final List<String> parentPaths;

		ModScanTask(List<Path> paths, boolean requiresRemap) {
			this(paths, null, null, -1, requiresRemap, Collections.emptyList());
		}

		private ModScanTask(List<Path> paths, String localPath, RewindableInputStream is, long hash,
				boolean requiresRemap, List<String> parentPaths) {
			this.paths = paths;
			this.localPath = localPath != null ? localPath : paths.get(0).toString();
			this.is = is;
			this.hash = hash;
			this.requiresRemap = requiresRemap;
			this.parentPaths = parentPaths;
		}

		@Override
		protected ModCandidate compute() {
			if (is != null) { // nested jar
				try {
					return computeJarStream();
				} catch (ParseMetadataException e) { // already contains all context
					throw ExceptionUtil.wrap(e);
				} catch (Throwable t) {
					throw new RuntimeException(String.format("Error analyzing nested jar %s from %s: %s", localPath, parentPaths, t), t);
				}
			} else { // regular classes-dir or jar
				try {
					// A development classpath group can split metadata across several roots.
					if (paths.size() == 1) return scan(paths.getFirst(), policy.names());
					for (String name : policy.names()) {
						for (Path path : paths) {
							ModCandidate candidate = scan(path, List.of(name));
							if (candidate != null) return candidate;
						}
					}
				} catch (ParseMetadataException e) { // already contains all context
					throw ExceptionUtil.wrap(e);
				} catch (Throwable t) {
					throw new RuntimeException(String.format("Error analyzing %s: %s", paths, t), t);
				}

				return null;
			}
		}

		private ModCandidate scan(Path path, List<String> names) throws IOException, ParseMetadataException {
			if (!Files.isDirectory(path)) return computeJarFile(path, names);
			for (String dataFile : names) {
				Path modJson = path.resolve(dataFile);
				if (!Files.exists(modJson)) continue;

				LoaderModMetadata metadata;

				try (InputStream is = Files.newInputStream(modJson)) {
					metadata = parseMetadata(is, path.toString(), dataFile);
				}

				return ModCandidate.createPlain(paths, metadata, requiresRemap, Collections.emptyList());
			}
			return null;
		}

		private ModCandidate computeJarFile(Path path, List<String> names) throws IOException, ParseMetadataException {
			try (ZipFile zf = new ZipFile(path.toFile())) {
				for (String dataFile : names) {

					ZipEntry entry = zf.getEntry(dataFile);
					if (entry == null) continue;

					LoaderModMetadata metadata;

					try (InputStream is = zf.getInputStream(entry)) {
						metadata = parseMetadata(is, path.toString(), dataFile);
					}

					if (!metadata.loadsInEnvironment(envType)) {
						return ModCandidate.createPlain(paths, metadata, requiresRemap, Collections.emptyList());
					}

					List<ModScanTask> nestedModTasks;

					if (metadata.getJars().isEmpty()) {
						nestedModTasks = Collections.emptyList();
					} else {
						Set<NestedJarEntry> nestedJarPaths = new HashSet<>(metadata.getJars());

						nestedModTasks = computeNestedMods(new ZipEntrySource() {
							private final Iterator<NestedJarEntry> jarIt = nestedJarPaths.iterator();
							private ZipEntry currentEntry;

							@Override
							public ZipEntry getNextEntry() throws IOException {
								while (jarIt.hasNext()) {
									NestedJarEntry jar = jarIt.next();
									ZipEntry ret = zf.getEntry(jar.getFile());

									if (isValidNestedJarEntry(ret)) {
										currentEntry = ret;
										jarIt.remove();
										return ret;
									}
								}

								currentEntry = null;
								return null;
							}

							@Override
							public RewindableInputStream getInputStream() throws IOException {
								try (InputStream is = zf.getInputStream(currentEntry)) {
									return new RewindableInputStream(is);
								}
							}
						});

						if (!nestedJarPaths.isEmpty() && development) {
							Log.warn(LogCategory.METADATA, "Mod %s %s references missing nested jars: %s", metadata.getId(), metadata.getVersion(), nestedJarPaths);
						}
					}

					List<ModCandidate> nestedMods;

					if (nestedModTasks.isEmpty()) {
						nestedMods = Collections.emptyList();
					} else {
						nestedMods = new ArrayList<>();
						nestedModInitDatas.add(new NestedModInitData(nestedModTasks, nestedMods));
					}

					return ModCandidate.createPlain(paths, metadata, requiresRemap, nestedMods);
				}
			}
			return null;
		}

		private ModCandidate computeJarStream() throws IOException, ParseMetadataException {
			ModMetadataFiles.Nested selected;
			try (ZipInputStream zis = new ZipInputStream(is)) {
				selected = ModMetadataFiles.findNested(zis, policy.names());
			}
			if (selected == null) return null;
			LoaderModMetadata metadata = parseMetadata(new ByteArrayInputStream(selected.bytes()), localPath, selected.name());

			if (!metadata.loadsInEnvironment(envType)) {
				return ModCandidate.createNested(localPath, hash, metadata, requiresRemap, Collections.emptyList());
			}

			Collection<NestedJarEntry> nestedJars = metadata.getJars();
			List<ModScanTask> nestedModTasks;

			if (nestedJars.isEmpty()) {
				nestedModTasks = Collections.emptyList();
			} else {
				Set<String> nestedJarPaths = new HashSet<>(nestedJars.size());

				for (NestedJarEntry nestedJar : nestedJars) {
					nestedJarPaths.add(nestedJar.getFile());
				}

				is.rewind();

				try (ZipInputStream zis = new ZipInputStream(is)) {
					nestedModTasks = computeNestedMods(new ZipEntrySource() {
						private RewindableInputStream is;

						@Override
						public ZipEntry getNextEntry() throws IOException {
							if (nestedJarPaths.isEmpty()) return null;

							ZipEntry ret;

							while ((ret = zis.getNextEntry()) != null) {
								if (isValidNestedJarEntry(ret) && nestedJarPaths.remove(ret.getName())) {
									is = new RewindableInputStream(zis); // reads the entry, which completes the ZipEntry with any trailing header data
									return ret;
								}
							}

							return null;
						}

						@Override
						public RewindableInputStream getInputStream() throws IOException {
							return is;
						}
					});
				}

				if (!nestedJarPaths.isEmpty() && development) {
					Log.warn(LogCategory.METADATA, "Mod %s %s references missing nested jars: %s", metadata.getId(), metadata.getVersion(), nestedJarPaths);
				}
			}

			List<ModCandidate> nestedMods;

			if (nestedModTasks.isEmpty()) {
				nestedMods = Collections.emptyList();
			} else {
				nestedMods = new ArrayList<>();
				nestedModInitDatas.add(new NestedModInitData(nestedModTasks, nestedMods));
			}

			ModCandidate ret = ModCandidate.createNested(localPath, hash, metadata, requiresRemap, nestedMods);
			ret.setData(is.getBuffer());

			return ret;
		}

		private List<ModScanTask> computeNestedMods(ZipEntrySource entrySource) throws IOException {
			List<String> parentPaths = new ArrayList<>(this.parentPaths.size() + 1);
			parentPaths.addAll(this.parentPaths);
			parentPaths.add(localPath);

			List<ModScanTask> tasks = new ArrayList<>(5);
			ModScanTask localTask = null;
			ZipEntry entry;

			while ((entry = entrySource.getNextEntry()) != null) {
				long hash = ModCandidate.hash(entry);
				ModScanTask task = jijDedupMap.get(hash);

				if (task == null) {
					task = new ModScanTask(null, entry.getName(), entrySource.getInputStream(), hash, requiresRemap, parentPaths);
					ModScanTask prev = jijDedupMap.putIfAbsent(hash, task);

					if (prev != null) {
						task = prev;
					} else if (localTask == null) { // don't fork first task, leave it for this thread
						localTask = task;
					} else {
						task.fork();
					}
				}

				tasks.add(task);
			}

			if (tasks.isEmpty()) return Collections.emptyList();

			if (localTask != null) localTask.invoke();

			return tasks;
		}

		private LoaderModMetadata parseMetadata(InputStream input, String source, String name) throws ParseMetadataException {
			LoaderModMetadata metadata = ModMetadataParser.parseMetadata(input, source + "!/" + name, parentPaths,
					versionOverrides, depOverrides, development);
			// Check aliases and nested origins before side and debug filtering can hide a collision.
			for (String id : plan.reservedIds()) {
				if (id.equals(metadata.getId()) || metadata.getProvides().contains(id)) {
					var error = new ParseMetadataException("ID '" + id + "' is reserved by the loader, claimed by " + metadata.getId());
					error.setModPaths(source + "!/" + name, parentPaths);
					throw error;
				}
			}
			String status = policy.warning(name);
			if (status != null) {
				String origin = parentPaths.isEmpty() ? source : String.join(" -> ", parentPaths) + " -> " + source;
				FishLoader.LOGGER.warn("Mod {} at {} uses {} metadata {}. Please migrate to {}.",
						metadata.getId(), origin, status, name, DiscoveryPolicy.PRIMARY);
			}
			return metadata;
		}
	}
}
