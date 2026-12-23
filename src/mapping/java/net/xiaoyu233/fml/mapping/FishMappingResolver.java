package net.xiaoyu233.fml.mapping;

import net.fabricmc.loader.api.MappingResolver;
import net.fabricmc.mappingio.format.tiny.Tiny2FileReader;
import net.fabricmc.mappingio.tree.MappingTreeView;
import net.fabricmc.mappingio.tree.MemoryMappingTree;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;

/** Use Loom's merged Tiny file in development and FishLoader's original MCP table in production. */
public final class FishMappingResolver implements MappingResolver {
    private final MemoryMappingTree tree = new MemoryMappingTree();
    private final RuntimeNamespace runtime;
    private final int target;

    public FishMappingResolver(RuntimeNamespace runtime) {
        this.runtime = runtime;
        boolean named = runtime == RuntimeNamespace.NAMED;
        String path = named ? "/mappings/mappings.tiny" : "/mappings.tiny";
        try (var in = FishMappingResolver.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("Missing " + path);
            Tiny2FileReader.read(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)), tree);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load " + path, e);
        }
        var expected = named ? List.of("intermediary", "named") : List.of("named");
        if (!"official".equals(tree.getSrcNamespace()) || !expected.equals(tree.getDstNamespaces())) {
            throw new IllegalStateException("Unexpected namespaces in " + path);
        }
        // The original FishLoader mapping file calls its MCP destination "named".
        if (!named) tree.setDstNamespaces(List.of("intermediary"));
        tree.setIndexByDstNames(true);
        target = tree.getNamespaceId(runtime.id());
    }

    @Override
    public String getCurrentRuntimeNamespace() {
        return runtime.id();
    }

    @Override
    public Collection<String> getNamespaces() {
        return runtime == RuntimeNamespace.NAMED ? List.of("official", "intermediary", "named")
                : List.of("official", "intermediary");
    }

    private int namespace(String name) {
        if (!getNamespaces().contains(name)) throw new IllegalArgumentException("Unknown namespace: " + name);
        return tree.getNamespaceId(name);
    }

    @Override
    public String mapClassName(String namespace, String className) {
        return tree.mapClassName(className.replace('.', '/'), namespace(namespace), target).replace('/', '.');
    }

    @Override
    public String unmapClassName(String namespace, String className) {
        return tree.mapClassName(className.replace('.', '/'), target, namespace(namespace)).replace('/', '.');
    }

    @Override
    public String mapFieldName(String namespace, String owner, String name, String descriptor) {
        return mapped(tree.getField(owner.replace('.', '/'), name, descriptor, namespace(namespace)), name);
    }

    @Override
    public String mapMethodName(String namespace, String owner, String name, String descriptor) {
        return mapped(tree.getMethod(owner.replace('.', '/'), name, descriptor, namespace(namespace)), name);
    }

    private String mapped(MappingTreeView.MemberMappingView member, String fallback) {
        return member == null || member.getName(target) == null ? fallback : member.getName(target);
    }
}
