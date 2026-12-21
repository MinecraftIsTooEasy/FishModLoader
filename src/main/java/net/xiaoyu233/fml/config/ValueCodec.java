package net.xiaoyu233.fml.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** A JSON conversion local to a setting. Throw IllegalArgumentException for invalid input. */
public record ValueCodec<T>(Function<JsonElement, T> decoder, Function<T, JsonElement> encoder) {
    public ValueCodec {
        Objects.requireNonNull(decoder);
        Objects.requireNonNull(encoder);
    }

    public T decode(JsonElement json) {
        return Objects.requireNonNull(decoder.apply(json), "Null setting");
    }

    public JsonElement encode(T value) {
        return Objects.requireNonNull(encoder.apply(value), "Null encoding");
    }

    public static final ValueCodec<Boolean> BOOLEAN = new ValueCodec<>(json -> {
        if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isBoolean()) throw expected("boolean");
        return json.getAsBoolean();
    }, JsonPrimitive::new);

    public static final ValueCodec<String> STRING = new ValueCodec<>(json -> {
        if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) throw expected("string");
        return json.getAsString();
    }, JsonPrimitive::new);

    public static final ValueCodec<File> FILE = new ValueCodec<>(json -> new File(STRING.decode(json)),
            file -> STRING.encode(file.toString()));
    public static final ValueCodec<Integer> INT = new ValueCodec<>(json -> number(json).getAsBigDecimal().intValueExact(), JsonPrimitive::new);
    public static final ValueCodec<Long> LONG = new ValueCodec<>(json -> number(json).getAsBigDecimal().longValueExact(), JsonPrimitive::new);
    public static final ValueCodec<Double> DOUBLE = new ValueCodec<>(json -> {
        double value = number(json).getAsDouble();
        if (!Double.isFinite(value)) throw expected("finite double");
        return value;
    }, JsonPrimitive::new);
    public static final ValueCodec<Float> FLOAT = new ValueCodec<>(json -> {
        float value = number(json).getAsFloat();
        if (!Float.isFinite(value)) throw expected("finite float");
        return value;
    }, JsonPrimitive::new);

    public static final ValueCodec<List<String>> STRINGS = new ValueCodec<>(json -> {
        if (!json.isJsonArray()) throw expected("string array");
        List<String> result = new ArrayList<>();
        for (JsonElement item : json.getAsJsonArray()) result.add(STRING.decode(item));
        return List.copyOf(result);
    }, strings -> {
        JsonArray array = new JsonArray();
        strings.forEach(array::add);
        return array;
    });

    /** Clamp numeric settings to the same inclusive bounds used by legacy ranged entries. */
    public static ValueCodec<Integer> intRange(int min, int max) {
        if (min > max) throw new IllegalArgumentException("Invalid range");
        return new ValueCodec<>(json -> Math.clamp(INT.decode(json), min, max), INT::encode);
    }

    public static <E extends Enum<E>> ValueCodec<E> ofEnum(Class<E> type) {
        return new ValueCodec<>(json -> Enum.valueOf(type, STRING.decode(json)), value -> STRING.encode(value.name()));
    }

    private static JsonElement number(JsonElement json) {
        if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isNumber()) throw expected("number");
        return json;
    }

    private static IllegalArgumentException expected(String type) {
        return new IllegalArgumentException("Expected " + type);
    }
}
