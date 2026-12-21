package net.xiaoyu233.fml.config;

import com.google.common.base.Objects;
import com.google.gson.JsonElement;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

@Deprecated(since = "4.0.0")
public class ConfigRegistry {
    private final File pathToConfigFile;
    private final ConfigRoot root;
    private Runnable reloadRun = () -> {};

    public ConfigRegistry(ConfigRoot root, File pathToConfigFile) {
        this.root = root;
        this.pathToConfigFile = new File(ModConfig.DIRECTORY.toFile(), pathToConfigFile.toString());
    }

    public ConfigRegistry setReloadRun(Runnable reloadRun) {
        this.reloadRun = reloadRun;
        return this;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ConfigRegistry that = (ConfigRegistry) o;
        return Objects.equal(root, that.root);
    }

    public File getPathToConfigFile() {
        return pathToConfigFile;
    }

    public ConfigRoot getRoot() {
        return root;
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(root);
    }

    public void saveConfig() throws IOException {
        var edits = new LinkedHashMap<Config, JsonElement>();
        collect(root, edits);
        root.apply(pathToConfigFile.toPath(), edits, true);
    }

    private static void collect(ConfigCategory category, Map<Config, JsonElement> edits) {
        for (Config child : category.getChild()) {
            if (child instanceof ConfigCategory group) collect(group, edits);
            else if (child instanceof ConfigEntry<?> entry) {
                JsonElement encoded = entry.write();
                edits.put(entry, encoded.isJsonObject() ? encoded.getAsJsonObject().get("value") : encoded);
            } else {
                edits.put(child, child.write());
            }
        }
    }

    public ConfigLoadResult saveEdits(Map<ConfigEntry<?>, JsonElement> edits) throws IOException {
        ConfigLoadResult result = root.apply(pathToConfigFile.toPath(), edits, true);
        reloadRun.run();
        return result;
    }

    ConfigLoadResult load() {
        ConfigLoadResult result = root.load(pathToConfigFile.toPath());
        if (result.successful()) reloadRun.run();
        return result;
    }

    public void reloadConfig() { load(); }
}
