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

import com.google.common.io.ByteSource;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.impl.metadata.*;
import net.xiaoyu233.fml.util.FileSystemUtil;
import net.xiaoyu233.fml.relaunch.StartupProfiler;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

public class ModCandidate implements DomainObject.Mod {
	static final Comparator<ModCandidate> ID_VERSION_COMPARATOR = new Comparator<ModCandidate>() {
		@Override
		public int compare(ModCandidate a, ModCandidate b) {
			int cmp = a.getId().compareTo(b.getId());

			return cmp != 0 ? cmp : a.getVersion().compareTo(b.getVersion());
		}
	};
	private static final Pattern FILE_NAME_SANITIZING_PATTERN = Pattern.compile("[^\\w\\.\\-\\+]+");
	private final List<Path> originPaths;
	private final String localPath;
	private final long hash;
	private final LoaderModMetadata metadata;
	private final boolean requiresRemap;
	private final Collection<ModCandidate> nestedMods;
	private final Collection<ModCandidate> parentMods;
	private List<Path> paths;
	private int minNestLevel;
	private SoftReference<ByteBuffer> dataRef;

	protected ModCandidate(List<Path> paths, String localPath, long hash, LoaderModMetadata metadata, boolean requiresRemap, Collection<ModCandidate> nestedMods) {
		this.originPaths = paths;
		this.paths = paths;
		this.localPath = localPath;
		this.metadata = metadata;
		this.hash = hash;
		this.requiresRemap = requiresRemap;
		this.nestedMods = nestedMods;
		this.parentMods = paths == null ? new ArrayList<>() : Collections.emptyList();
		this.minNestLevel = paths != null ? 0 : Integer.MAX_VALUE;
	}

	static ModCandidate createBuiltin(BuiltinMod mod, VersionOverrides versionOverrides, DependencyOverrides depOverrides) {
		LoaderModMetadata metadata = new BuiltinMetadataWrapper(mod.metadata);
		versionOverrides.apply(metadata);
		depOverrides.apply(metadata);
		if (!metadata.getVersion().getFriendlyString().equals(mod.metadata.getVersion().getFriendlyString())
				|| !hardDependencies(metadata.getDependencies()).equals(hardDependencies(mod.metadata.getDependencies()))) {
			throw new IllegalArgumentException("Cannot override locked version or hard dependencies of builtin " + metadata.getId());
		}

		return new ModCandidate(mod.paths, null, -1, metadata, false, Collections.emptyList());
	}

	private static List<ModDependency> hardDependencies(Collection<ModDependency> dependencies) {
		return dependencies.stream().filter(dep -> !dep.getKind().isSoft()).toList();
	}

	static ModCandidate createPlain(List<Path> paths, LoaderModMetadata metadata, boolean requiresRemap, Collection<ModCandidate> nestedMods) {
		return new ModCandidate(paths, null, -1, metadata, requiresRemap, nestedMods);
	}

	static ModCandidate createNested(String localPath, long hash, LoaderModMetadata metadata, boolean requiresRemap, Collection<ModCandidate> nestedMods) {
		return new ModCandidate(null, localPath, hash, metadata, requiresRemap, nestedMods);
	}

	static long hash(ZipEntry entry) {
		if (entry.getSize() < 0 || entry.getCrc() < 0) throw new IllegalArgumentException("uninitialized entry: "+entry);

		return entry.getCrc() << 32 | entry.getSize();
	}

	private static long mixHash(long hash) {
		hash ^= (hash >>> 33);
		hash *= 0xff51afd7ed558ccdL;
		hash ^= (hash >>> 33);
		hash *= 0xc4ceb9fe1a85ec53L;
		hash ^= (hash >>> 33);

		return hash;
	}

	public List<Path> getOriginPaths() {
		return originPaths;
	}

	public boolean hasPath() {
		return paths != null;
	}

	public List<Path> getPaths() {
		if (paths == null) throw new IllegalStateException("no path set");

		return paths;
	}

	public void setPaths(List<Path> paths) {
		if (paths == null) throw new NullPointerException("null paths");

		this.paths = paths;
		clearCachedData();
	}

	public String getLocalPath() {
		if (localPath != null) {
			return localPath;
		} else if (paths.size() == 1) {
			return paths.get(0).toString();
		} else {
			return paths.toString();
		}
	}

	public LoaderModMetadata getMetadata() {
		return metadata;
	}

	@Override
	public String getId() {
		return metadata.getId();
	}

	@Override
	public Version getVersion() {
		return metadata.getVersion();
	}

	public Collection<String> getProvides() {
		return metadata.getProvides();
	}

	public boolean isBuiltin() {
		return metadata.getType().equals(AbstractModMetadata.TYPE_BUILTIN);
	}

	public ModLoadCondition getLoadCondition() {
		return minNestLevel == 0 ? ModLoadCondition.ALWAYS : ModLoadCondition.IF_POSSIBLE;
	}

	public Collection<ModDependency> getDependencies() {
		return metadata.getDependencies();
	}

	public boolean getRequiresRemap() {
		return requiresRemap;
	}

	public Collection<ModCandidate> getNestedMods() {
		return nestedMods;
	}

	public Collection<ModCandidate> getParentMods() {
		return parentMods;
	}

	boolean addParent(ModCandidate parent) {
		if (minNestLevel == 0) return false;
		if (parentMods.contains(parent)) return false;

		parentMods.add(parent);
		updateMinNestLevel(parent);

		return true;
	}

	public int getMinNestLevel() {
		return minNestLevel;
	}

	boolean resetMinNestLevel() {
		if (minNestLevel > 0) {
			minNestLevel = Integer.MAX_VALUE;
			return true;
		} else {
			return false;
		}
	}

	boolean updateMinNestLevel(ModCandidate parent) {
		if (minNestLevel <= parent.minNestLevel) return false;

		this.minNestLevel = parent.minNestLevel + 1;

		return true;
	}

	public boolean isRoot() {
		return minNestLevel == 0;
	}

	void clearCachedData() {
		this.dataRef = null;
	}

	public Path copyToDir(Path outputDir, boolean temp) throws IOException {
		Files.createDirectories(outputDir);
		ByteBuffer data = getData();
		ByteSource source = ByteSource.wrap(data.array()).slice(data.arrayOffset() + data.position(), data.remaining());
		Path target = outputDir.resolve(getDefaultFileName());
		if (!temp && Files.isRegularFile(target) && Files.size(target) == data.remaining()
				&& source.contentEquals(com.google.common.io.Files.asByteSource(target.toFile()))) {
			StartupProfiler.nestedCache(true);
			return target;
		}

		Path staging = Files.createTempFile(outputDir, getId(), temp ? ".jar" : ".tmp");
		try {
			source.copyTo(com.google.common.io.Files.asByteSink(staging.toFile()));
			if (temp) return staging;
			FileSystemUtil.replaceFile(staging, target);
			StartupProfiler.nestedCache(false);
			return target;
		} catch (Throwable t) {
			Files.deleteIfExists(staging);
			throw t;
		}
	}

	String getDefaultFileName() {
		String ret = String.format("%s-%s-%s.jar",
				getId(),
				FILE_NAME_SANITIZING_PATTERN.matcher(getVersion().getFriendlyString()).replaceAll("_"),
				Long.toHexString(mixHash(hash)));

		if (ret.length() > 64) {
			ret = ret.substring(0, 32).concat(ret.substring(ret.length() - 32));
		}

		return ret;
	}

	private ByteBuffer getData() throws IOException {
		SoftReference<ByteBuffer> dataRef = this.dataRef;

		if (dataRef != null) {
			ByteBuffer ret = dataRef.get();
			if (ret != null) return ret;
		}

		ByteBuffer ret;

		if (paths != null) {
			if (paths.size() != 1) throw new UnsupportedOperationException("multiple paths for "+this);

			ret = ByteBuffer.wrap(Files.readAllBytes(paths.get(0)));
		} else {
			ModCandidate parent = getBestSourcingParent();

			if (parent.paths != null) {
				if (parent.paths.size() != 1) throw new UnsupportedOperationException("multiple parent paths for "+this);

				try (ZipFile zf = new ZipFile(parent.paths.get(0).toFile())) {
					ZipEntry entry = zf.getEntry(localPath);
					if (entry == null) throw new IOException(String.format("can't find nested mod %s in its parent mod %s", this, parent));

					ret = ModDiscoverer.readMod(zf.getInputStream(entry));
				}
			} else {
				ByteBuffer data = parent.getData();
				ret = null;

				try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data.array(), data.arrayOffset() + data.position(), data.remaining()))) {
					ZipEntry entry = null;

					while ((entry = zis.getNextEntry()) != null) {
						if (entry.getName().equals(localPath)) {
							ret = ModDiscoverer.readMod(zis);
							break;
						}
					}
				}

				if (ret == null) throw new IOException(String.format("can't find nested mod %s in its parent mods %s", this, parent));
			}
		}

		this.dataRef = new SoftReference<>(ret);

		return ret;
	}

	void setData(ByteBuffer data) {
		this.dataRef = new SoftReference<>(data);
	}

	private ModCandidate getBestSourcingParent() {
		if (parentMods.isEmpty()) return null;

		ModCandidate ret = null;

		for (ModCandidate parent : parentMods) {
			if (parent.minNestLevel >= minNestLevel) continue;

			if (parent.paths != null && parent.paths.size() == 1
					|| parent.dataRef != null && parent.dataRef.get() != null) {
				return parent;
			}

			if (ret == null) ret = parent;
		}

		if (ret == null) throw new IllegalStateException("invalid nesting?");

		return ret;
	}

	@Override
	public String toString() {
		return String.format("%s %s", getId(), getVersion());
	}

	public static class BuiltinMod {
		public final List<Path> paths;
		public final BuiltinModMetadata metadata;
		public BuiltinMod(List<Path> paths, BuiltinModMetadata metadata) {
			Objects.requireNonNull(paths, "null paths");
			Objects.requireNonNull(metadata, "null metadata");

			this.paths = paths;
			this.metadata = metadata;
		}
	}
}
