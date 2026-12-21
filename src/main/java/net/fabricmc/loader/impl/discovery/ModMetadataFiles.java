package net.fabricmc.loader.impl.discovery;

import java.io.IOException;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** One priority order for classpath entries, directories, root JARs and nested JARs. */
final class ModMetadataFiles {
	static final String PRIMARY = "fish.mod.json";
	static final String LEGACY = "fml.mod.json";
	static final List<String> NAMES = List.of(PRIMARY, LEGACY, "fabric.mod.json");

	private ModMetadataFiles() {}

	record Nested(String name, byte[] bytes) {}

	// ZIP entry order is arbitrary. Defer parsing (and warning) until the winner is known.
	static Nested findNested(ZipInputStream zip) throws IOException {
		Nested best = null;
		int priority = NAMES.size();
		ZipEntry entry;
		while ((entry = zip.getNextEntry()) != null) {
			int index = NAMES.indexOf(entry.getName());
			if (index < 0 || index >= priority) continue;
			best = new Nested(entry.getName(), zip.readAllBytes());
			if (index == 0) break;
			priority = index;
		}
		return best;
	}
}
