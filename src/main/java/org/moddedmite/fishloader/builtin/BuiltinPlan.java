package org.moddedmite.fishloader.builtin;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.discovery.ModCandidate.BuiltinMod;
import net.fabricmc.loader.impl.util.UrlUtil;
import net.xiaoyu233.fml.util.Constants;

import java.nio.file.Path;
import java.util.*;

/** Frozen before external discovery. Only active modules become solver candidates. */
public final class BuiltinPlan {
    static final Set<String> PLATFORM = Set.of(Constants.MOD_ID, Constants.LEGACY_MOD_ID, "minecraft", "mite", "java");

    private final DiscoveryPolicy discovery;
    private final List<BuiltinModule> active;
    private final Map<String, String> decisions;
    private final Set<String> reserved;
    private final List<String> gamePackages;
    private final List<String> legacyGameClasses;

    private static boolean nativeMode(String mode) {
        return "native".equalsIgnoreCase(mode) || "native-water".equalsIgnoreCase(mode) || "native-gi".equalsIgnoreCase(mode);
    }

    public static BuiltinPlan load(EnvType side, List<BuiltinMod> platform) {
        int release = platform.stream().map(mod -> mod.metadata).filter(mod -> mod.getId().equals("mite"))
                .mapToInt(mod -> Integer.parseInt(mod.getVersion().getFriendlyString())).findFirst().orElse(0);
        var plan = new BuiltinPlan(BuiltinCatalog.load(), side, release, DiscoveryPolicy.disabledIds());
        if (side == EnvType.CLIENT && nativeMode(System.getProperty("fish.rt.mode", "").strip()))
            System.setProperty("fish.rt.nativeActive", Boolean.toString("active".equals(plan.decisions.get("fish-raytracing"))));
        return plan;
    }

    BuiltinPlan(BuiltinCatalog catalog, EnvType side, int release, Set<String> disabled) {
        discovery = new DiscoveryPolicy(catalog.rules(), disabled);
        for (String id : PLATFORM) {
            if (disabled.contains(id)) throw new IllegalArgumentException("Cannot disable platform mod " + id);
        }
        // VideoOption has applied saved preferences. Auto can still fall back after Mixin setup.
        String renderer = System.getProperty("fish.renderer", "opengl").strip();
        boolean vulkanRequested = side == EnvType.CLIENT
                && ("auto".equalsIgnoreCase(renderer) || "vulkan".equalsIgnoreCase(renderer));
        boolean terrainBudgetRequested = vulkanRequested && Boolean.getBoolean("fish.vulkan.terrainBudget");
        String mode = System.getProperty("fish.rt.mode", "off").strip();
        boolean rayTracingRequested = vulkanRequested && ("debug".equalsIgnoreCase(mode) || "grid".equalsIgnoreCase(mode)
                || "voxel".equalsIgnoreCase(mode) || "auto".equalsIgnoreCase(mode) || "lighting".equalsIgnoreCase(mode)
                || "quality".equalsIgnoreCase(mode) || nativeMode(mode) || "compute".equalsIgnoreCase(mode) || "water".equalsIgnoreCase(mode) || "gi".equalsIgnoreCase(mode));
        if (vulkanRequested && !rayTracingRequested && !"off".equalsIgnoreCase(mode))
            System.err.println("FishLoader: unsupported fish.rt.mode=" + mode + ", using off (expected off, debug, grid, voxel, lighting, compute, water, gi, quality, native, native-water, native-gi or auto)");
        var states = new TreeMap<String, String>();
        for (var mod : catalog.modules()) {
            String state;
            if (!mod.environment().matches(side)) state = "wrong-side";
            else if (!mod.releases().isEmpty() && !mod.releases().contains(release)) state = "unsupported-release";
            else if (mod.condition() == BuiltinModule.Condition.TERRAIN_BUDGET_REQUESTED && !terrainBudgetRequested) state = "condition-false";
            else if (mod.condition() == BuiltinModule.Condition.RAY_TRACING_REQUESTED && !rayTracingRequested) state = "condition-false";
            else if (!disabled.contains(mod.id())) state = "active";
            else if (mod.required()) throw new IllegalArgumentException("Cannot disable required module " + mod.id() + "/builtin.json");
            else state = "disabled";
            states.put(mod.id(), state);
        }
        decisions = Collections.unmodifiableMap(states);
        var ids = new HashSet<>(PLATFORM);
        ids.addAll(discovery.modules());
        ids.addAll(states.keySet());
        reserved = Set.copyOf(ids);
        active = order(catalog.modules(), states);
        gamePackages = active.stream().map(BuiltinModule::gamePackage).toList();
        legacyGameClasses = active.stream().flatMap(mod -> mod.legacyClasses().entrySet().stream())
                .filter(entry -> entry.getValue() == BuiltinModule.ClassOwner.KNOT).map(Map.Entry::getKey).toList();
    }

    // Compute dependency depth before sorting so independent modules at the same depth stay in ID order.
    static List<BuiltinModule> order(List<BuiltinModule> modules, Map<String, String> states) {
        var byId = new TreeMap<String, BuiltinModule>();
        modules.forEach(mod -> byId.put(mod.id(), mod));
        var levels = new HashMap<String, Integer>();
        for (String id : byId.keySet()) {
            if ("active".equals(states.get(id))) depth(id, byId, states, levels, new LinkedHashSet<>());
        }
        return levels.keySet().stream().sorted(Comparator.<String>comparingInt(levels::get).thenComparing(id -> id))
                .map(byId::get).toList();
    }

    private static int depth(String id, Map<String, BuiltinModule> modules, Map<String, String> states,
                             Map<String, Integer> levels, Set<String> path) {
        if (PLATFORM.contains(id)) return -1;
        if (levels.containsKey(id)) return levels.get(id);
        String state = states.getOrDefault(id, "missing");
        if (!"active".equals(state) || !path.add(id)) {
            String reason = "active".equals(state) ? "cycle" : state;
            throw new IllegalArgumentException("Builtin dependency " + reason + " in " + path.iterator().next()
                    + "/builtin.json: " + String.join(" -> ", path) + " -> " + id);
        }
        int level = 0;
        for (String target : modules.get(id).depends().keySet()) {
            level = Math.max(level, 1 + depth(target, modules, states, levels, path));
        }
        path.remove(id);
        levels.put(id, level);
        return level;
    }

    /** In an unpacked build, the index, access widener and assets share a separate resource root. */
    public static List<Path> loaderPaths() {
        Path source = UrlUtil.LOADER_CODE_SOURCE;
        Path root = BuiltinCatalog.resourceRoot();
        return source.equals(root) ? List.of(source) : List.of(source, root);
    }

    public List<BuiltinMod> candidates(List<BuiltinMod> platform) {
        var result = new ArrayList<BuiltinMod>();
        // A public getBuiltinMods() snapshot may already contain a previous plan's modules.
        for (var mod : platform) if (!decisions.containsKey(mod.metadata.getId())) result.add(mod);
        var paths = loaderPaths();
        for (var mod : active) result.add(new BuiltinMod(paths, mod.metadata()));
        return List.copyOf(result);
    }

    public DiscoveryPolicy discovery() { return discovery; }
    public List<String> activeIds() { return active.stream().map(BuiltinModule::id).toList(); }
    public Map<String, String> decisions() { return decisions; }
    public Set<String> reservedIds() { return reserved; }
    public List<String> legacyGameClasses() { return legacyGameClasses; }
    public List<String> gamePackages() { return gamePackages; }
}
