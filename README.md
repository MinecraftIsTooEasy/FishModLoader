# FishLoader

FishLoader is a Mixin-based mod loader for Minecraft 1.6.4-MITE R196. Version 4 requires Java 25.

## Building

Use a JDK 25 toolchain and a local Minecraft 1.6.4 MITE R196 JAR. Run `bash gradlew build shadowJar` for a development build. The bundled loader is written to `build/libs/FishLoader-4.0.0-all.jar`. Set the loader version in `gradle.properties`. Gradle generates the compile-time constant used by `Constants.VERSION`.

`verifyMinecraft` selects the game in this order. The first explicit setting wins, even if it points to a missing or invalid file.

1. `-PmiteJar=/absolute/path/to/game.jar`
2. The `MITE_JAR` environment variable
3. `libs/1.6.4-MITE.jar`
4. An existing `caches/fml-loom/1.6.4-MITE/1.6.4-MITE.jar` under the Gradle user home

The build never downloads the game. It checks the file against known local SHA-256 values in [PrepareMinecraft](src/buildTools/java/PrepareMinecraft.java), verifies version constants and checks both entry points. For another trusted R196 build, pass its independently verified digest with `-PmiteSha256=<64 hex digits>`. A digest identifies the file and does not establish its provenance. Raw classes are mapped with the project's Tiny mappings. Named classes are copied directly. Both paths prepare the same input layout under `build/generated/` before access widening.

## Verification and release candidates

Run these commands on a trusted machine with the game available. No downstream mod checkout is needed.

```sh
bash gradlew clean ciCheck --continue
bash gradlew releaseCandidate
(cd build/candidates/4.0.0 && shasum -a 256 -c SHA256SUMS)
```

`ciCheck` runs the build and all checks below. `releaseCandidate` also runs `ciCheck`, so it can be run on its own. Only use the outputs of a successful run. The candidate directory contains the thin JAR, bundled JAR, sources JAR and `SHA256SUMS` for manual review. The task does not tag or publish a release.

| Task | Coverage |
| --- | --- |
| `smokeAll` | Discovery, registration, client, server, standalone server, storage, resources and Java compatibility. Benchmarks are separate. |
| `verifyMixins` | The packaged loader runs in separate client and server JVMs. Knot loads each built-in target without requesting static initialization. The probe checks the Mixin post-apply record and enables strict injector counts. |
| `checkApiCompatibility` | Compares public and protected JVM declarations to [the reviewed baseline](gradle/api/fishloader-4.txt). Additions are allowed. Changes to existing names, descriptors, visibility, selected modifiers or direct supertypes require review. |
| `checkDistribution` | Checks all three archives for game entries, duplicate files and nested JARs. Verifies entry points, version, services, resources and bundled dependencies. |

Read `build/reports/mixins/{client,server}.txt` for per-Mixin results and injector declarations. The audit applies the same built-in configuration on both sides. It checks the declared `expect` count (default 1) even for an optional `require = 0` injector. This stricter option applies only to the audit JVMs. Multi-target Mixins fail closed until the probe can track each application. Runtime behavior still needs functional tests.

The API snapshot at `build/reports/api/current.txt` covers FishLoader outside `reload.transform` and the Fabric API packages `net.fabricmc.api` and `net.fabricmc.loader.api`. The check does not compare generic signatures, constant values or semantics. Review the diff before updating the baseline.

Keep the game and intermediary files private. Do not upload the workspace, the whole build tree, Loom caches, game mappings generated during testing or Mixin dumps. Run full checks only for trusted code. For an external CI integration, return the status of the reviewed commit and select only the reviewed candidate files for delivery.

## Upgrading from FishModLoader

Use `net.xiaoyu233.fml.FishLoader` for new code. The deprecated `FishModLoader` class forwards to the same loader. Use `fishloader` in new dependency declarations. Existing dependencies on `fishmodloader` resolve to the same built-in mod. The configuration filename `fishmodloader.json` and login protocol are unchanged. **Resource packs must move loader overrides from `assets/fishmodloader/` to `assets/fishloader/`.** The old mod ID remains a dependency alias only and does not register an asset namespace.

## Mod discovery

Place `fish.mod.json` at the root of the mod. FishLoader checks these files in order and reads the first one it finds.

1. `fish.mod.json`
2. `fml.mod.json` (deprecated)
3. `fabric.mod.json` (compatibility fallback)

Only the selected file is parsed. The two fallbacks log a migration warning. An invalid selected file stops discovery even if another file is present. This order also applies to nested JARs and grouped development classpaths. Recognizing Fabric metadata does not provide Fabric game APIs.

Nested dependencies are cached in `.fml/nestedMods/` after resolution. FishLoader leaves existing JARs in `mods/` untouched, including any extracted by earlier versions.

## Initialization and registration

`FishLoader.getLifecyclePhase()` returns a read-only `LifecyclePhase`. A successful launch progresses through `NEW → DISCOVERED → PRE_LAUNCH → READY → MAIN → CLIENT/SERVER → INITIALIZED`. Each main initializer's configuration is registered and reloaded before its `onInitialize()` call. A failed built-in entrypoint stage sets `FAILED`. FishLoader rejects re-entry, retries and calls for the wrong side. Custom entrypoints such as RIC's `registry` remain under the caller's control.

`INITIALIZED` means the mod entrypoints have completed. Game classes can trigger registration earlier or later. Register Guava `@Subscribe` listeners on `MITEEvents.MITE_EVENT_BUS` before accessing the corresponding game classes. FishLoader does not replay events for late subscribers.

For registration events posted by FishLoader, ordinary subscriber exceptions are collected until the outer post finishes. The resulting exception lists each failure as a suppressed exception, including the handler, phase and mod ID when identifiable. Runtime events such as language reloads keep logging subscriber exceptions and continue delivery. Direct Guava posts and replay on third-party buses keep their existing error handling.

## Configuration

Define settings once and return the schema from your main initializer. FishLoader registers and loads it before calling `onInitialize()`.

```java
import java.util.Optional;
import net.fabricmc.api.ModInitializer;
import net.xiaoyu233.fml.config.*;

public final class Example implements ModInitializer {
    private static final ModConfig CONFIG = ModConfig.create("example.json", 1);
    private static final ConfigValue<Integer> LIMIT =
            CONFIG.define("server.limit", 10, ValueCodec.intRange(1, 100)).comment("Item limit");
    private static final ConfigValue<Boolean> PRELOAD =
            CONFIG.define("preload", true, ValueCodec.BOOLEAN).requiresRestart();

    @Override
    public Optional<ModConfig> createModConfig() {
        return Optional.of(CONFIG);
    }

    @Override
    public void onInitialize() {
        System.out.println(LIMIT.get());
    }
}
```

Paths are relative to `config/`. Dots in a key create nested groups. Use `ValueCodec.LONG`, `ValueCodec.STRINGS`, `ValueCodec.ofEnum(MyEnum.class)` or supply a decoder and encoder with `new ValueCodec<>(decoder, encoder)`. Object-valued codecs store their JSON under `value`. The editor accepts JSON for lists and objects.

- `CONFIG.reload()` returns a `ConfigLoadResult`. Failed reads keep the previous values (defaults on the first attempt), leave the file alone and skip `onReload` callbacks. Use JSON booleans and numbers without quotes. Missing settings get defaults. Newer file versions are read-only.
- `CONFIG.save(LIMIT, 20)` validates and writes the file before applying the change. Handle I/O and validation errors. For restart-only settings, `get()` returns the running value and `savedValue()` returns the next launch's value.
- Use `CONFIG.register()` for additional files. Each file has one schema. The editor saves each changed file separately.
- The deprecated `createConfig()` hook runs only when `createModConfig()` returns empty. The old `ConfigRegistry`, `ConfigRoot`, `ConfigEntry`, `Codec`, `FieldReference` and `Configs` APIs remain available. New code can read built-in settings through `LoaderConfig`.

## Client resources

FishLoader registers each loaded mod's primary ID before pre-launch. Use `ModResourceManager.addResourcePackDomain("extra")` for additional namespaces before resource reload. Every registered namespace supports both `assets/<namespace>/lang/en_US.lang` and `assets/<namespace>/lang/en_US.json`. The deprecated `ableToJsonLang` method still registers the domain.

Mod resources join the game's pack stack immediately after the default pack in resolved mod order. For each language the loader delivers `LanguageResourceReloadEvent` once, then applies packs in order. Within a pack JSON overrides legacy translations. Later packs can override earlier translations in either format. The selected language overrides the fallback language. A malformed translation file is skipped with a warning.

## Startup profiling

Set `Debug.profileStartup.value` to `true` in `config/fishmodloader.json` and restart, or pass `-Dfishloader.profileStartup=true` to the game JVM. The JVM flag overrides the configuration. Profiling is off by default.

The report covers loader startup through the common and side-specific mod entrypoints. It includes the mapping cache result, nested JAR cache hits, stage and per-mod entrypoint times, classes defined by Knot, Mixin calls and mod resource lookups during startup. Entrypoint and transformation times overlap with stage times. The report stops at `INITIALIZED` or a failed entrypoint and excludes later world loading.

The built-in Tiny mapping cache now keys on the game JAR and the original mapping bytes. The first launch after upgrading rebuilds the cache once. Subsequent hits skip parsing the mappings. Existing caches are left alone.

Run `bash gradlew benchmarkStartup` for three cold/warm pairs per side. Use `-PbenchmarkRuns=5` to change the sample count or `-PprofileStartup=true` to record detailed profiles. Each pair uses two fresh Java 25 processes in the same isolated directory under `build/benchmark/startup/`. Cold starts have empty loader caches and warm starts reuse the first run's files. Filesystem and OS caches are left intact. The benchmark measures from the bootstrap call through the lifecycle test mod's initialization, excluding JVM creation, shutdown, graphics and world loading. Each sample keeps a log and elapsed nanoseconds. Compare medians with profiling off and the same game JAR and machine.

## Java compatibility

Run `bash gradlew smokeJavaCompatibility` to verify the packaged Java 8 launcher bytecode and Java 25 implementation bytecode. Set `JAVA8_HOME`, `JAVA17_HOME` and `JAVA21_HOME` to additionally run the client, server, standalone server and manifest entry points on those JVMs. Each configured legacy JVM must print the Java 25 requirement and exit with code 1. Alternatively pass `-Pjava8Home=/path/to/java8`, `-Pjava17Home=...` or `-Pjava21Home=...`. A JRE is sufficient for these negative tests.

## Checking startup

Run `bash gradlew smokeResources` to check automatic and manual namespaces, loader assets, mixed language formats, repeated reloads, shared textures, metadata, MITE resource verification, pack priority and stream closure. A malformed translation fixture deliberately logs a warning.

Run `bash gradlew smokeDiscovery` to check metadata priority, aliases, environment filtering, dependency errors and nested JAR cache recovery.

Run `bash gradlew smokeRegistration` to exercise early registration, custom entrypoints, duplicate mappings and failed initialization with two test mods. The probe deliberately logs one language reload error to verify that runtime exceptions remain nonfatal.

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

The standalone loader's server probe also checks enchantments, recipe removal, replacement and the per-item recipe index. Run `bash gradlew smokeStorage` to test configuration migration, editor saves and cache invalidation with isolated fixtures. This test deliberately loads malformed settings and truncates a test JAR to verify recovery.
