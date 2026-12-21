package net.xiaoyu233.fml.config;

import com.google.gson.JsonElement;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/** @deprecated Use {@link ValueCodec}. */
@Deprecated(since = "4.0.0")
public abstract class Codec<T> {
    private static final Map<Class<?>, Codec<?>> types = new HashMap<>();
    public static final Codec<Boolean> BOOLEAN = register(Boolean.class, ValueCodec.BOOLEAN);
    public static final Codec<Double> DOUBLE = register(Double.class, ValueCodec.DOUBLE);
    public static final Codec<Float> FLOAT = register(Float.class, ValueCodec.FLOAT);
    public static final Codec<File> FILE = register(File.class, ValueCodec.FILE);
    public static final Codec<Integer> INTEGER = register(Integer.class, ValueCodec.INT);
    public static final Codec<String> STRING = register(String.class, ValueCodec.STRING);

    private final Class<T> typeClass;

    private Codec(Class<T> typeClass) {
        this.typeClass = typeClass;
    }

    private static <T> Codec<T> register(Class<T> type, ValueCodec<T> codec) {
        Codec<T> result = adapt(type, codec);
        types.put(type, result);
        return result;
    }

    static <T> Codec<T> adapt(Class<T> type, ValueCodec<T> codec) {
        return new Codec<>(type) {
            public T read(JsonElement json) { return codec.decode(json); }
            public JsonElement write(T value) { return codec.encode(value); }
        };
    }

    public Class<T> getTypeClass() { return typeClass; }

    @SuppressWarnings("unchecked")
    public static <T> Codec<T> getFromClass(Class<T> clazz) {
        return (Codec<T>) types.get(clazz);
    }

    public abstract T read(JsonElement json);
    public abstract JsonElement write(T value);
}
