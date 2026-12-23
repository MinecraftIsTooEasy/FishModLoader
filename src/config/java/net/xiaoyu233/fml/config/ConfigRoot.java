package net.xiaoyu233.fml.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.logging.log4j.LogManager;

import javax.annotation.Nonnull;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Deprecated(since = "4.0.0")
public class ConfigRoot extends ConfigCategory{
    static final String CONFIG_VERSION_NAME = "config_version";
    private final int configVersion;
    private boolean attempted;

    public ConfigRoot(int configVersion) {
        super("root");
        this.configVersion = configVersion;
    }

    public static ConfigRoot create(int configVersion){
        return new ConfigRoot(configVersion);
    }

    public ConfigRoot addEntry(Config entry){
        super.addEntry(entry);
        return this;
    }

    public ConfigRoot withComment(String comment) {
        this.comment = comment;
        return this;
    }

    @Override
    public JsonObject writeDefault() {
        JsonObject object = super.writeDefault();
        object.addProperty(CONFIG_VERSION_NAME,configVersion);
        return object;
    }

    @Override
    public JsonObject write() {
        JsonObject object = super.write();
        object.addProperty(CONFIG_VERSION_NAME, configVersion);
        return object;
    }

    public void readFromFile(File cfgFile) {
        load(new File(ModConfig.DIRECTORY.toFile(), cfgFile.toString()).toPath());
    }

    synchronized ConfigLoadResult load(Path path) {
        try {
            return apply(path, Map.of(), false);
        } catch (IOException | RuntimeException e) {
            if (!attempted) useDefaults(this);
            LogManager.getLogger("fishloader").error("Cannot load config {}. Keeping previous values", path, e);
            return new ConfigLoadResult(path, false, restartPending(this), e);
        } finally {
            attempted = true;
        }
    }

    // Build a complete candidate first. No standard setting changes until the disk write succeeds.
    synchronized ConfigLoadResult apply(Path path, Map<? extends Config, JsonElement> edits, boolean saving) throws IOException {
        JsonObject previous = ConfigFile.read(path);
        int version = version(previous);
        boolean newer = version > configVersion;
        if (newer && saving) throw new IOException("Cannot overwrite a newer configuration in " + path);
        JsonObject data = previous.deepCopy();
        List<Runnable> changes = new ArrayList<>();
        prepare(this, data, "", edits, changes, !attempted);
        data.addProperty(CONFIG_VERSION_NAME, configVersion);
        // Gson compares some parsed numbers as doubles, losing differences above 2^53.
        boolean changed = !newer && !data.toString().equals(previous.toString());
        if (changed) ConfigFile.write(path, data);
        changes.forEach(Runnable::run);
        attempted = true;
        return new ConfigLoadResult(path, changed, restartPending(this), null);
    }

    private static int version(JsonObject data) {
        JsonElement version = data.get(CONFIG_VERSION_NAME);
        return version == null ? -1 : ValueCodec.INT.decode(version);
    }

    private static void useDefaults(ConfigCategory group) {
        for (Config child : group.getChild()) {
            if (child instanceof ConfigEntry<?> entry) entry.resetDefault();
            else if (child instanceof ConfigCategory category) useDefaults(category);
        }
    }

    private static boolean restartPending(ConfigCategory group) {
        for (Config child : group.getChild()) {
            if (child instanceof ConfigEntry<?> e && e.requiresRestart()
                    && !Objects.equals(e.storedValue(), e.getCurrentValue())) return true;
            if (child instanceof ConfigCategory category && restartPending(category)) return true;
        }
        return false;
    }

    private static void prepare(ConfigCategory group, JsonObject data, String prefix,
                                Map<? extends Config, JsonElement> edits, List<Runnable> changes, boolean first) {
        if (group.comment != null && !group.comment.isEmpty()) data.addProperty("_comment", group.comment);
        for (Config child : group.getChild()) {
            String key = child.getName();
            JsonElement json = data.get(key);
            if (child instanceof ConfigCategory category) {
                if (json != null && !json.isJsonObject()) throw new IllegalArgumentException(prefix + key + " must be an object");
                JsonObject nested = json == null ? new JsonObject() : json.getAsJsonObject();
                prepare(category, nested, prefix + key + ".", edits, changes, first);
                data.add(key, nested);
            } else {
                try {
                    if (child instanceof ConfigEntry<?> entry) {
                        data.add(key, entry.prepare(json, edits.get(entry), first, changes));
                    } else if (edits.containsKey(child)) {
                        data.add(key, edits.get(child));
                    } else {
                        // Third-party Config implementations own their read/write behavior.
                        ReadResult result = child.read(json);
                        if (result.isDirty()) data.add(key, result.getChanged());
                    }
                } catch (RuntimeException e) {
                    throw new IllegalArgumentException("Invalid setting " + prefix + key + ": " + e.getMessage(), e);
                }
            }
        }
    }

    @Nonnull
    @Override
    public synchronized ReadResult read(JsonElement json) {
        JsonObject data = json == null ? new JsonObject() : json.getAsJsonObject().deepCopy();
        int version = version(data);
        List<Runnable> changes = new ArrayList<>();
        prepare(this, data, "", Map.of(), changes, !attempted);
        changes.forEach(Runnable::run);
        attempted = true;
        data.addProperty(CONFIG_VERSION_NAME, configVersion);
        return version > configVersion || (json != null && data.toString().equals(json.toString())) ? ReadResult.NO_CHANGE : ReadResult.ofChanged(data);
    }
}
