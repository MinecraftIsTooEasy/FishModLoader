package org.moddedmite.fishloader.mapping;

import net.fabricmc.loader.api.MappingResolver;
import net.xiaoyu233.fml.mapping.FishMappingResolver;
import net.xiaoyu233.fml.mapping.RuntimeNamespace;

/** Freeze the namespace at startup, but only read the mapping tree on the first query. */
public final class RuntimeMappings {
    private static final RuntimeNamespace NAMESPACE = RuntimeNamespace.current();

    private RuntimeMappings() {}

    public static RuntimeNamespace namespace() {
        return NAMESPACE;
    }

    private static final class Holder {
        static final MappingResolver RESOLVER = new FishMappingResolver(NAMESPACE);
    }

    public static MappingResolver resolver() {
        return Holder.RESOLVER;
    }
}
