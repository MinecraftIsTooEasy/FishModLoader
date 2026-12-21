package net.xiaoyu233.fml.config;

import java.util.function.Supplier;

/** A typed handle. Restart-only changes are persisted but do not replace the running value. */
public final class ConfigValue<T> implements Supplier<T> {
    final ModConfig owner;
    final ConfigEntry<T> entry;

    ConfigValue(ModConfig owner, ConfigEntry<T> entry) {
        this.owner = owner;
        this.entry = entry;
    }

    public T get() { return entry.getCurrentValue(); }
    public T savedValue() { return entry.storedValue(); }
    public T defaultValue() { return entry.getDefaultValue(); }

    public ConfigValue<T> comment(String text) {
        entry.withComment(text);
        return this;
    }

    public ConfigValue<T> requiresRestart() {
        entry.restartOnly = true;
        return this;
    }
}
