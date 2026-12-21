package net.xiaoyu233.fml.config;

import net.xiaoyu233.fml.util.FieldReference;
import org.apache.commons.lang3.Range;

import java.util.Objects;

@Deprecated(since = "4.0.0")
public class RangedConfigEntry<T extends Comparable<T>> extends ConfigEntry<T> {
    private final Range<T> valueRange;
    RangedConfigEntry(String name, Codec<T> codec, T defaultValue, FieldReference<T> configRef, Range<T> valueRange) {
        super(name, codec, defaultValue, configRef);
        this.valueRange = valueRange;
        if (!valueRange.contains(defaultValue)) throw new IllegalArgumentException("Default value " + defaultValue + "is out of range " + valueRange + " for config entry " + name);
    }

    RangedConfigEntry(String name, FieldReference<T> configRef, Range<T> valueRange) {
        //noinspection unchecked
        this(name, (Codec<T>) Codec.getFromClass(configRef.getValueClass()), configRef.get(), configRef, valueRange);
    }

    RangedConfigEntry(String name, Codec<T> codec, FieldReference<T> configRef, Range<T> valueRange) {
        this(name, codec, configRef.get(), configRef, valueRange);
    }

    @Override
    public void setCurrentValue(T value) {
        super.setCurrentValue(normalize(value));
    }

    @Override
    public ConfigEntry<T> withComment(String comment) {
        return super.withComment(comment + "∈" + this.valueRange.toString());
    }

    @Override
    T normalize(T element) {
        Objects.requireNonNull(element, "element");
        if (valueRange.isAfter(element)) {
            return valueRange.getMinimum();
        } else {
            return valueRange.isBefore(element) ? valueRange.getMaximum() : element;
        }
    }
}
