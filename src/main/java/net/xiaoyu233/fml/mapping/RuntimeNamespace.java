package net.xiaoyu233.fml.mapping;

import net.fabricmc.loader.impl.util.SystemProperties;

/** MCP is the production namespace. Only explicit Loom development runs may use Yarn. */
public enum RuntimeNamespace {
    INTERMEDIARY("intermediary"), NAMED("named");

    private final String id;

    RuntimeNamespace(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static RuntimeNamespace current() {
        String value = System.getProperty("fish.runtimeNamespace", "intermediary");
        if ("intermediary".equals(value)) return INTERMEDIARY;
        if ("named".equals(value) && Boolean.getBoolean(SystemProperties.DEVELOPMENT)) return NAMED;
        throw new IllegalStateException("Unsupported fish.runtimeNamespace=" + value
                + ". Use intermediary in production or enable fabric.development=true for named.");
    }
}
