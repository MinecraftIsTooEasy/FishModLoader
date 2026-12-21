# FishLoader

FishLoader is a Mixin-based mod loader for Minecraft 1.6.4-MITE R196. Version 4 requires Java 25.

## Building

Put the game JAR at `libs/1.6.4-MITE.jar` and run `bash gradlew build shadowJar`.
The bundled loader is written to `build/libs/FishLoader-4.0.0-all.jar`.

## Upgrading from FishModLoader

Use `net.xiaoyu233.fml.FishLoader` for new code. The deprecated `FishModLoader` class forwards to the same loader. Use `fishloader` in new dependency declarations. Existing dependencies on `fishmodloader` resolve to the same built-in mod. The configuration filename, resource namespace and login protocol are unchanged.

## Mod discovery

Place `fish.mod.json` at the root of the mod. FishLoader checks these files in order and reads the first one it finds.

1. `fish.mod.json`
2. `fml.mod.json` (deprecated)
3. `fabric.mod.json` (compatibility fallback)

Only the selected file is parsed. The two fallbacks log a migration warning. An invalid selected file stops discovery even if another file is present. This order also applies to nested JARs and grouped development classpaths. Recognizing Fabric metadata does not provide Fabric game APIs.

Nested dependencies are cached in `.fml/nestedMods/` after resolution. FishLoader leaves existing JARs in `mods/` untouched, including any extracted by earlier versions.

## Checking startup

Run `bash gradlew smokeDiscovery` to check metadata priority, aliases, environment filtering, dependency errors and nested JAR cache recovery.

Run `bash gradlew smokeClient smokeServer` to check both sides without opening a window or starting a world.
Without RIC, a test mod checks config loading and the common and side-specific entrypoints.

Both probes serialize and read the game's login packet in memory. They compare the bytes against the original MITE and FishModLoader format and check version mismatches, missing and extra mods, the `allowClientMods` setting and malformed data. These checks do not open a multiplayer connection.

To test RustedIronCore, build its JAR first and run both initialization modes.

```sh
bash gradlew smokeClient smokeServer -PricJar=/path/to/ric.jar
bash gradlew smokeClient smokeServer -PricJar=/path/to/ric.jar -PricPreload=false
```

The probes call RIC's startup hooks around the loader's entrypoints. They check registration order, client resources, the enchantment book list and recipe indexes. With preloading enabled, the probes access the registries early to verify event replay for late listeners. With preloading disabled, listeners receive events during game initialization. Each mode has its own configuration under `build/smoke`.

Only the optional tests in `src/smokeTest/ric` compile against the supplied RIC JAR. One test replaces a FishLoader recipe through RIC's crafting event and checks that the crafting list and the output item point to the same replacement. If an older RIC build reports `15 feathers: recipes=1, indexed=2` with preloading disabled, its item index still contains the removed recipe.

Run `bash gradlew smokeJarServer` to exercise the standalone `JarMain` path using a copy of the local game JAR. A test mod stops that JVM at pre-launch. All probes use separate directories under `build/smoke`.

The standalone loader's server probe also checks enchantments, recipe removal, replacement and the per-item recipe index. Run `bash gradlew smokeStorage` to test configuration migration, editor saves and cache invalidation with isolated fixtures. This test deliberately truncates a test JAR to verify recovery.
