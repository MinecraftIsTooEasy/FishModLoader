package net.xiaoyu233.fml.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.xiaoyu233.fml.FishLoader;

import javax.annotation.Nonnull;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

public class ConfigRoot extends ConfigCategory{
    static final String CONFIG_VERSION_NAME = "config_version";
    private final int configVersion;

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
        Path path = new File(FishLoader.CONFIG_DIR, cfgFile.toString()).toPath();
        try {
            JsonObject data = ConfigFile.read(path);
            ReadResult result = read(data);
            if (result.isDirty()) ConfigFile.write(path, result.getChanged());
        } catch (IOException | RuntimeException e) {
            FishLoader.LOGGER.error("Cannot load config " + path, e);
        }
    }

    @Nonnull
    @Override
    public ReadResult read(JsonElement json) {
        JsonObject data = json != null && json.isJsonObject() ? json.getAsJsonObject() : new JsonObject();
        JsonElement version = data.get(CONFIG_VERSION_NAME);
        if (version != null && version.getAsInt() > configVersion) {
            // Load compatible values, but leave a newer on-disk format untouched.
            super.read(data.deepCopy());
            return ReadResult.NO_CHANGE;
        }
        // Validate known fields individually. Preserve valid values and unknown keys across upgrades.
        ReadResult result = super.read(data);
        if (version != null && version.getAsInt() == configVersion) return result;
        data.addProperty(CONFIG_VERSION_NAME, configVersion);
        return ReadResult.ofChanged(data);
    }
}
