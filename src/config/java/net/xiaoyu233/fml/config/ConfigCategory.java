package net.xiaoyu233.fml.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

@Deprecated(since = "4.0.0")
public class ConfigCategory extends Config {
    protected String comment = null;
    private final List<Config> child = new ArrayList<>();
    public ConfigCategory(String name) {
        super(name);
    }

    public static ConfigCategory of(String name){
        return new ConfigCategory(name);
    }

    public ConfigCategory addEntry(Config entry){
        this.child.add(entry);
        return this;
    }

    public List<Config> getChild() {
        return child;
    }
    public ConfigCategory withComment(String comment) {
        this.comment = comment;
        return this;
    }

    public String getComment() {
        return comment;
    }

    @Nonnull
    @Override
    public ReadResult read(JsonElement json) {
        boolean changed = json == null || !json.isJsonObject();
        JsonObject object = changed ? new JsonObject() : json.getAsJsonObject();
        if (comment != null && !comment.isEmpty() && !new JsonPrimitive(comment).equals(object.get("_comment"))) {
            object.addProperty("_comment", comment);
            changed = true;
        }
        for (Config entry : child) {
            String key = entry.getName();
            ReadResult result = entry.read(object.get(key));
            if (result.isDirty()) {
                object.add(key, result.getChanged());
                changed = true;
            }
        }
        return changed ? ReadResult.ofChanged(object) : ReadResult.NO_CHANGE;
    }

    @Override
    public JsonObject writeDefault() {
        JsonObject result = new JsonObject();
        for (Config config : child) {
            result.add(config.getName(),config.writeDefault());
        }
        if (this.comment != null && !this.comment.isEmpty()){
            result.addProperty("_comment", this.getComment());
        }
        return result;
    }

    @Override
    public JsonObject write() {
        JsonObject result = new JsonObject();
        for (Config config : child) {
            result.add(config.getName(),config.write());
        }
        if (this.comment != null && !this.comment.isEmpty()){
            result.addProperty("_comment", this.getComment());
        }
        return result;
    }
}
