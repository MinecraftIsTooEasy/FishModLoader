package net.xiaoyu233.fml.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.impl.metadata.LoaderModMetadata;

import java.util.ArrayList;
import java.util.List;

public class RemoteModInfo {
    private final ModEnvironment dists;
    private final Version modVer;
    private final String modid;

    public RemoteModInfo(LoaderModMetadata mod) {
        this.modid = mod.getId();
        this.modVer = mod.getVersion();
        this.dists = mod.getEnvironment();
    }

    public RemoteModInfo(ModEnvironment dists, Version modVer, String modid) {
        this.dists = dists;
        this.modVer = modVer;
        this.modid = modid;
    }

    public static List<RemoteModInfo> readFromJson(JsonArray array) throws VersionParsingException {
        List<RemoteModInfo> mods = new ArrayList<>(array.size());
        for (int i = 0; i < array.size(); i++) {
            JsonElement entry = array.get(i);
            if (!entry.isJsonObject()) throw new VersionParsingException("Expected mod object at index " + i);
            JsonObject object = entry.getAsJsonObject();
            String id = readField(object, "modId", i);
            Version version = Version.parse(readField(object, "version", i));
            String environment = readField(object, "env", i);
            try {
                mods.add(new RemoteModInfo(ModEnvironment.valueOf(environment), version, id));
            } catch (IllegalArgumentException e) {
                throw new VersionParsingException("Invalid mod environment at index " + i, e);
            }
        }
        return mods;
    }

    private static String readField(JsonObject object, String name, int index) throws VersionParsingException {
        JsonElement value = object.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                || value.getAsString().isBlank()) {
            throw new VersionParsingException("Invalid " + name + " at mod index " + index);
        }
        return value.getAsString();
    }

    public static JsonElement writeToJson(List<RemoteModInfo> infos) {
        JsonArray array = new JsonArray();
        for (RemoteModInfo info : infos) {
            JsonObject object = new JsonObject();
            object.addProperty("modId", info.getModid());
            object.addProperty("version", info.getModVer().toString());
            object.addProperty("env", info.dists.name());
            array.add(object);
        }
        return array;
    }

    public boolean canBeUsedAt(EnvType dist) {
        return this.dists.matches(dist);
    }

    public Version getModVer() {
        return this.modVer;
    }

    public String getModid() {
        return this.modid;
    }
}
