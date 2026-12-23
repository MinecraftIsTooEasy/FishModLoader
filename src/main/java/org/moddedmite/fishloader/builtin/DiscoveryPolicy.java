package org.moddedmite.fishloader.builtin;

import net.fabricmc.loader.impl.util.SystemProperties;
import org.moddedmite.fishloader.builtin.BuiltinCatalog.Fallback;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** A single immutable snapshot for all finders and parallel scans in one resolution. */
public final class DiscoveryPolicy {
    public static final String PRIMARY = "fish.mod.json";

    private final List<String> names;
    private final Set<String> knownNames;
    private final Map<String, String> warnings;
    private final Set<String> disabledIds;
    private final List<String> modules;

    public static DiscoveryPolicy load() {
        return new DiscoveryPolicy(BuiltinCatalog.load().rules(), disabledIds());
    }

    static Set<String> disabledIds() {
        return Arrays.stream(System.getProperty(SystemProperties.DISABLE_MOD_IDS, "").split(","))
                .map(String::trim).filter(id -> !id.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    DiscoveryPolicy(List<Fallback> rules, Set<String> disabled) {
        disabledIds = Set.copyOf(disabled);
        var active = new ArrayList<>(List.of(PRIMARY));
        var known = new HashSet<>(active);
        var statuses = new HashMap<String, String>();
        modules = rules.stream().map(Fallback::module).distinct().toList();
        for (var rule : rules.stream().sorted(Comparator.comparingInt(Fallback::priority).reversed()).toList()) {
            known.add(rule.name());
            if (disabledIds.contains(rule.module())) continue;
            active.add(rule.name());
            statuses.put(rule.name(), rule.warning());
        }
        names = List.copyOf(active);
        knownNames = Set.copyOf(known);
        warnings = Map.copyOf(statuses);
    }

    public List<String> names() { return names; }
    public Set<String> knownNames() { return knownNames; }
    public String warning(String name) { return warnings.get(name); }
    public boolean disabled(String id) { return disabledIds.contains(id); }
    public List<String> modules() { return modules; }
}
