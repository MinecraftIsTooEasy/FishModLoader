# FishLoader

FishLoader is a Mixin-based mod loader for Minecraft 1.6.4-MITE R196. Version 4 requires Java 25.

## Building

Use JDK 25. Gradle resolves the `dev.mite.patcher` plugin (1.1.0) and the R196 installer from the ModdedMITE releases repository. For a fresh checkout or CI runner, use this command to download the vanilla 1.6.4 client from Mojang, verify R196, build the loader and run both headless launch checks.

```sh
bash gradlew verifyMite build shadowJar smokeClient smokeServer
```

The main build downloads the vanilla client by default. Use `-PmiteAutoDownload=false` to use the local launcher cache. For a build without launch checks, run `bash gradlew verifyMite build shadowJar`. The bundled loader is written to `build/libs/FishLoader-<version>-all.jar`.

Gradle downloads `org.moddedmite:mite-installer:1.6.4-R196@zip` directly without an installer POM. The plugin checks the complete Maven ZIP against SHA-256 `fb7ad265d05749e0cd1e54938f6c36ecbe9ea1d4d90d4a04c519615e1e0218c3`, then reads and verifies the 1,186 patch classes. It never runs the installer or adds it to the runtime classpath.

Use `MITE_PATCH_DIR` or `-PmitePatchDir` for a local ZIP or class directory. Alternatively, use `-PmitePatchedJar=/path/to/r196.jar` to import an existing raw Patcher output. Both options skip installer resolution. For a specific vanilla client, use `-PvanillaJar=/path/to/1.6.4.jar`. Specifying either JAR or running with `--offline` disables the default download. Offline builds need a local client or patched JAR and cached dependencies.

The plugin provides all four game preparation tasks. FishLoader supplies the Tiny mappings, access rules and tool dependencies.

| Task | Output or check |
| --- | --- |
| `patchMite` | Assemble or import the original R196 JAR at `build/mite-patcher/1.6.4-MITE.jar`. |
| `verifyMite` | Verify every class and resource in the raw game. |
| `prepareMite` | Map the game into `build/generated/mite/1.6.4-MITE.jar` for development launches. |
| `applyAccessWidener` | Prepare `build/generated/1.6.4-MITE-aw.jar` for compilation. |

Keep patches, generated game files and working directories private. Only the loader archives in `build/libs/` are intended for distribution.

## Dependency updates

The main build strictly locks the installer, transformation tools, shaded dependencies, compile and runtime classpaths, both launch modes and native libraries. `launchLibs` contains the default libraries. `legacyRuntime` extends that configuration for `-PlegacyLaunchLibs=true`. Run `bash gradlew resolveLockedDependencies` to check all locked configurations, including optional libraries and native classifiers. This task always resolves the Maven installer.

After an intentional version change in `gradle/libs.versions.toml`, regenerate the locks and SHA-256 metadata with network access to include parent POMs and platform metadata.

```sh
bash gradlew --refresh-dependencies --write-locks --write-verification-metadata sha256 resolveLockedDependencies
```

Review the lockfile and `gradle/verification-metadata.xml` changes against the intended artifacts before committing. Investigate any new hash for an unchanged version. Test a fresh Gradle user home without the write flags. When updating the patcher or installer, update the corresponding entries in `integration-test/example-mod/gradle/verification-metadata.xml` too. The example trusts only the locally built FishLoader coordinate from its exclusive file repository and verifies the external plugin and installer.

## Maven publication

Set the loader version in `gradle.properties`. Gradle generates the compile-time value used by `Constants.VERSION`. Manage dependency and patcher plugin versions in `gradle/libs.versions.toml`.

Run `bash gradlew checkPublication` to verify the distribution, Maven coordinates, packaged version, POM and Java sources without uploading anything. To test publication in an isolated local repository, run

```sh
bash gradlew -Dmaven.repo.local="$PWD/build/test-maven" publishToMavenLocal
```

The main artifact at `org.moddedmite:FishLoader:<version>` contains the bundled loader without an `all` classifier. The `sources` artifact includes loader and bootstrap sources. The POM declares no transitive dependencies. Mod projects supply their own game and launch libraries.

For an authorized release, set `MAVEN_USERNAME` and `MAVEN_PASSWORD` in the environment and run `bash gradlew publish`. This uploads to the ModdedMITE releases repository. Both local and remote publication require `checkPublication`, which includes `checkDistribution`.

For IDE publishing, set `moddedMiteUsername` and `moddedMitePassword` in your personal `~/.gradle/gradle.properties` and reload the Gradle project. Keep credentials out of the repository. The environment variables take precedence as a pair. Unset both to use the properties file. Local installation with `publishToMavenLocal` needs no credentials.

## Reproducible builds

`build`, `publishToMavenLocal` and `publish` run `generateChecksums` and `verifyChecksums`. The generated directory `build/distributions/` contains the Maven bundle, sources, POM, individual SHA-256 files and a combined `SHA256SUMS`. The unclassified JAR in this directory is the full loader. The similarly named JAR in `build/libs/` is the thin JAR. Use `(cd build/distributions && shasum -a 256 -c SHA256SUMS)` to verify existing files without regenerating them.

Run `bash gradlew checkReproducibility` to compile two fresh copies of the current build inputs with Gradle build caching disabled. Both copies import the same verified R196 game and run mapping and access widening independently. The task compares the thin JAR, bundled JAR, Java sources JAR and POM byte for byte. See `build/reports/reproducibility/` for hashes and differing archive entries. The two private work directories under `build/reproducibility/` contain game files and must stay local.

The Actions summary compares SHA-256 values for the thin JAR, Maven bundle, sources JAR and POM across Linux, Windows and macOS. The comparison job receives only digests through matrix job outputs. Expand **Full SHA-256 values** to inspect the complete hashes. Cross-platform differences produce warnings. Missing or malformed results fail the comparison. Linux also runs both isolated builds and requires byte-for-byte agreement with the original CI build.

## Manual Maven publication with GitHub Actions

The [Maven workflow](.github/workflows/release.yml) runs only on manual dispatch. Pushing a branch or tag never starts Maven publication. Select a stable tag such as `v4.0.0`. The tag must match `version` in `gradle.properties` and point to a commit reachable from `master`. Use a fresh version for every release.

Before the first manual GitHub Actions deployment, configure the repository on GitHub.

1. Create the `maven-release` environment under Settings → Environments. Enable **Required reviewers** and select a maintainer or team. The workflow checks for at least one configured reviewer.
2. Add `MAVEN_USERNAME` and `MAVEN_PASSWORD` as environment secrets with deployment access to the ModdedMITE releases repository.
3. Restrict deployments to release tags matching `v*` and use a tag ruleset to limit who can create, move or delete release tags.

After the release commit reaches `master`, push the matching tag. To start publication, manually dispatch **Publish FishLoader to Maven** on that tag. For example, run `gh workflow run release.yml --ref v4.0.0` from this repository. The workflow runs the full CI suite and tests the local Maven publication with the example mod. Review the commit and SHA-256 checksums in the run summary before approving the deployment. The candidate expires after seven days.

After approval, Maven deploys the verified JAR, sources and POM without rebuilding. The workflow ends after Maven deployment. Use either this workflow or the manual Gradle command for each version. If Maven fails partway through, check the remote repository for partial uploads before retrying.

## Continuous integration

[FishLoader CI](.github/workflows/ci.yml) runs on pushes and pull requests to `master`, and on manual dispatch. Ubuntu 24.04, Windows Server 2025 and macOS 15 (Apple Silicon) each run the Java 25 build, MITE verification, packaging checks, Mixin checks, headless launches and example mod. Linux also runs the launchers on Java 8, 17 and 21 to check rejection messages. These headless tests do not exercise LWJGL graphics or native audio.

To reproduce the checks on JDK 25, run the following commands from the repository root. In Git Bash on Windows, replace `$PWD` with `$(pwd -W)` for the Maven directory.

```sh
bash gradlew --no-daemon --stacktrace --continue \
  -Dmaven.repo.local="$PWD/build/test-maven" publishToMavenLocal \
  verifyMite build shadowJar checkPublication checkLaunchClasspath checkMixins \
  smokeClient smokeServer smokeJarServer smokeDiscovery \
  smokeRegistration smokeResources smokeStorage smokeJavaCompatibility
bash gradlew --no-daemon --stacktrace --continue -p integration-test/example-mod -PmiteAutoDownload=true check
```

The [example mod](integration-test/example-mod) is a separate Gradle build. It shares the version catalog and loader version with this checkout. Only `build/test-maven` can supply FishLoader. The example extracts mappings and access rules from the published JAR and runs MITE Patcher in its own build directory. Its headless client and server load the packaged mod through `fish.mod.json`, check the legacy loader alias and execute a Mixin that redirects a resource lookup to a bundled asset. The client also checks automatic namespace registration. Run the local publication command again after changing the loader.

`checkDistribution` inspects the bundle and sources for nested archives, game files, unexpected native libraries, IDE files, temporary files and paths to the current workspace or home directory. The bundle preserves dependency LICENSE and NOTICE files from META-INF in `META-INF/THIRD-PARTY.txt`. `checkPublication` compares the source archive with every main and bootstrap Java source. The distribution check also compares file contents with all three generated game JARs to catch renamed files. The smoke tests cover both headless launches and selected Mixin transformations. The Java compatibility check inspects bytecode on JDK 25. Legacy JVM probes require separately configured runtimes.

`checkLaunchClasspath` rejects duplicate classes across the bundled loader, the named game and the libraries used by `runClient` and `runServer`. It also checks Authlib texture metadata decoding offline using the bundled Log4j and external Commons Codec.

Each platform runs independently without a shared Gradle cache. Pull requests do not upload artifacts. Only Linux uploads the verified `FishLoader-*-all.jar` for pushes and manual CI runs, with seven days of retention. Manual Maven deployment requires all three platforms to pass and uses the Linux candidate.

## Upgrading from FishModLoader

Use `net.xiaoyu233.fml.FishLoader` for new code. The deprecated `FishModLoader` class forwards to the same loader. Use `fishloader` in new dependency declarations. Existing dependencies on `fishmodloader` resolve to the same built-in mod. The configuration filename `fishmodloader.json` and login protocol are unchanged. **Resource packs must move loader overrides from `assets/fishmodloader/` to `assets/fishloader/`.** The old mod ID remains a dependency alias only and does not register an asset namespace.

## Mod discovery

Place `fish.mod.json` at the root of the mod. FishLoader checks these files in order and reads the first one it finds.

1. `fish.mod.json`
2. `fml.mod.json` (deprecated)
3. `fabric.mod.json` (compatibility fallback)

Only the selected file is parsed. The two fallbacks log a migration warning. An invalid selected file stops discovery even if another file is present. This order also applies to nested JARs and grouped development classpaths. Recognizing Fabric metadata does not provide Fabric game APIs.

FishLoader caches remapped game JARs in `.fish/remappedJars/` (for example, `MITE-R196-2760f11216bd.jar`) and nested dependencies in `.fish/nestedMods/`. FishLoader leaves existing JARs in `mods/` untouched, including any extracted by earlier versions.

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

On the client, FishLoader registers each loaded mod's primary ID before pre-launch. Use `ModResourceManager.addResourcePackDomain("extra")` for additional namespaces before resource reload. Every registered namespace supports both `assets/<namespace>/lang/en_US.lang` and `assets/<namespace>/lang/en_US.json`. The deprecated `ableToJsonLang` method still registers the domain.

Mod resources join the game's pack stack immediately after the default pack in resolved mod order. For each language the loader delivers `LanguageResourceReloadEvent` once, then applies packs in order. Within a pack JSON overrides legacy translations. Later packs can override earlier translations in either format. The selected language overrides the fallback language. A malformed translation file is skipped with a warning.

## Startup profiling

Set `Debug.profileStartup.value` to `true` in `config/fishmodloader.json` and restart, or pass `-Dfishloader.profileStartup=true` to the game JVM. The JVM flag overrides the configuration. Profiling is off by default.

The report covers loader startup through the common and side-specific mod entrypoints. It includes the mapping cache result, nested JAR cache hits, stage and per-mod entrypoint times, classes defined by Knot, Mixin calls and mod resource lookups during startup. Entrypoint and transformation times overlap with stage times. The report stops at `INITIALIZED` or a failed entrypoint and excludes later world loading.

The built-in Tiny mapping cache now keys on the game JAR and the original mapping bytes. The first launch after upgrading rebuilds the cache once. Subsequent hits skip parsing the mappings. Existing caches are left alone.

Run `bash gradlew benchmarkStartup` for three cold/warm pairs per side. Use `-PbenchmarkRuns=5` to change the sample count or `-PprofileStartup=true` to record detailed profiles. Each pair uses two fresh Java 25 processes in the same isolated directory under `build/benchmark/startup/`. Cold starts have empty loader caches and warm starts reuse the first run's files. Filesystem and OS caches are left intact. The benchmark measures from the bootstrap call through the lifecycle test mod's initialization, excluding JVM creation, shutdown, graphics and world loading. Each sample keeps a log and elapsed nanoseconds. Compare medians with profiling off and the same game JAR and machine.

## Java compatibility

Run `bash gradlew smokeJavaCompatibility` to verify the packaged Java 8 launcher bytecode and Java 25 implementation bytecode. Set `JAVA8_HOME`, `JAVA17_HOME` and `JAVA21_HOME` to additionally run the client, server, standalone server and manifest entry points on those JVMs. Each configured legacy JVM must print the Java 25 requirement and exit with code 1. Alternatively pass `-Pjava8Home=/path/to/java8`, `-Pjava17Home=...` or `-Pjava21Home=...`. A JRE is sufficient for these negative tests.

## Mixin compatibility

FishLoader bundles `io.github.llamalad7:mixinextras-common:0.5.5`. Knot defines generated local references using the bytecode supplied by MixinExtras. The vendored Mixin sources track `net.fabricmc:sponge-mixin:0.17.5+mixin.0.8.7`. Keep the public access to `MixinConfig`, `MixinConfig.onLoad` and `Mixins.registerConfiguration` when updating them. The method proxy generator also preserves the synthetic flag for same-signature instance invokers annotated with `@Intrinsic`.

Tools that call `at()` or `slice()` on `@ModifyArg`, `@ModifyArgs`, `@ModifyVariable` or `@Redirect` must handle arrays and recompile against the new signatures.

## Optional development libraries

Add `-PlegacyLaunchLibs=true` to Gradle launch or verification tasks if a mod or logging configuration needs Patchy, OSHI, Text2Speech, the Objective-C bridge, JNA or JNA Platform. For example, run `bash gradlew -PlegacyLaunchLibs=true checkLaunchClasspath runClient`. This option affects the Gradle launch classpath only. External launchers manage their own libraries.

## Client native libraries

Both client tasks read Minecraft 1.6.4 assets from `run/assets/virtual/legacy`. To use an existing installation instead, pass `-PlegacyAssetsDir=/path/to/.minecraft/assets/virtual/legacy`. This leaves the specified directory untouched. R196 uses the `sound`, `music` and `records` directories separately from the MITE resource pack.

`runClient` runs `extractNatives` to refresh `run/natives` with LWJGL 2.9.3, OpenAL and JInput 2.0.10. On Apple Silicon this legacy client requires x86_64 Java 25 under Rosetta.

### Experimental LWJGL 3 client

Run `bash gradlew runClientLwjgl3` with Java 25. Apple Silicon can use an arm64 JVM directly. The task uses the same `run/` game directory as `runClient`. It copies the R196 resource pack from the verified Maven installer only if neither the ZIP nor its unpacked directory exists in `run/resourcepacks/`.

The LWJGL 3 task automatically runs `prepareLegacyAudio` to fetch about 40 MiB of original audio from Mojang. It verifies the pinned [1.6.4 asset index](https://launchermeta.mojang.com/v1/packages/770572e819335b6c0a053f8378ad88eda189fc14/legacy.json) and checks each file's size and SHA-1. Subsequent runs download only missing or mismatched files. Use `bash gradlew prepareLegacyAudio` to prefetch audio without starting the game. Use `-PdownloadLegacyAudio=false` to keep custom audio in the default directory. The download also skips automatically with `--offline` or `-PlegacyAssetsDir`.

The task selects LWJGL 3.4.3 core, SDL3, OpenGL and OpenAL with matching x86_64 or arm64 native JARs for macOS, Windows or Linux. It adds `--enable-native-access=ALL-UNNAMED`. On macOS it also sets `-XstartOnFirstThread` and `-Djava.awt.headless=true` so SDL owns the Cocoa event loop. The game still requires legacy OpenGL features such as display lists.

On macOS the SDL3 client enables Retina rendering by default. GUI layout and mouse input use window coordinates. Rendering and screenshots use the framebuffer resolution, so an 854×480 window on a 2× screen produces a 1708×960 screenshot. Use `bash gradlew runClientLwjgl3 -Phidpi=false` to reduce GPU load. For a direct Java launch use `-Dfish.lwjgl3.hidpi=false`. F11 uses desktop fullscreen and restores the previous window size.

`lwjgl3Jar` builds the separate `build/libs/FishLoader-<version>-lwjgl3.jar` adapter. The Gradle launch task supplies this JAR and sets `-Dfish.lwjgl3=true`. Knot then adapts Minecraft and Paulscode references after Mixin. This experimental path covers the R196 client and FishLoader's own injections. Third-party mods that call LWJGL 2 directly may fail. The default Maven publication and server classpath remain unchanged.

* `bash gradlew smokeLwjgl3` checks method and field linkage without creating a window.
* `bash gradlew testLwjgl3Window` needs a graphical desktop and an audio device. It opens a temporary window, reads back a pixel, checks synthetic keyboard and mouse events, and opens and closes OpenAL.

## Checking built-in Mixins

Run `bash gradlew --continue checkMixins` to run `smokeMixinClient` and `smokeMixinServer` in separate headless JVMs. Both sides use the same R196 game JAR and register the full built-in Mixin package. The probes read class and string targets from the packaged annotations, load each target through Knot without initializing it, and compare the declared pairs with the Mixin post-application records. They enable injection count checks and verify accessor interfaces and static invoker proxies.

Each row in `build/reports/mixins/client.tsv` or `build/reports/mixins/server.tsv` represents one Mixin and target pair. A failed transformation or linkage check produces `FAIL`. A loaded target missing an expected application produces `UNCOVERED`. Either fails the task. CI summarizes both reports even on failure. These checks cover transformation and linkage. They do not execute every injected handler or load third-party mods.

## Checking startup

Run `bash gradlew smokeResources` to check automatic and manual namespaces, loader assets, mixed language formats, repeated reloads, shared textures, metadata, MITE resource verification, pack priority and stream closure. A malformed translation fixture deliberately logs a warning.

Run `bash gradlew smokeDiscovery` to check metadata priority, aliases, environment filtering, dependency errors and nested JAR cache recovery.

Run `bash gradlew smokeRegistration` to exercise early registration, custom entrypoints, duplicate mappings and failed initialization with two test mods. The probe deliberately logs one language reload error to verify that runtime exceptions remain nonfatal.

Run `bash gradlew smokeClient smokeServer` to check both sides without opening a window or starting a world.
Without RIC, a test mod checks config loading and the common and side-specific entrypoints.

Both probes serialize and read the game's login packet in memory. They compare the bytes against the original MITE and FishModLoader format and check version mismatches, missing and extra mods, the `allowClientMods` setting and malformed data. They also use the packet as sample data to check the game's encrypted input and output streams against Java's AES/CFB8 implementation. These checks do not open a multiplayer connection.

To test RustedIronCore, build its JAR first and run both initialization modes.

```sh
bash gradlew smokeClient smokeServer -PricJar=/path/to/ric.jar
bash gradlew smokeClient smokeServer -PricJar=/path/to/ric.jar -PricPreload=false
```

The probes call RIC's startup hooks around the loader's entrypoints. They check registration order, client resources, the enchantment book list and recipe indexes. With preloading enabled, the probes access the registries early to verify event replay for late listeners. With preloading disabled, listeners receive events during game initialization. Each mode has its own configuration under `build/smoke`.

Only the optional tests in `src/smokeTest/ric` compile against the supplied RIC JAR. One test replaces a FishLoader recipe through RIC's crafting event and checks that the crafting list and the output item point to the same replacement. If an older RIC build reports `15 feathers: recipes=1, indexed=2` with preloading disabled, its item index still contains the removed recipe.

Run `bash gradlew smokeJarServer` to exercise the standalone `JarMain` path using a copy of the local game JAR. A test mod stops that JVM at pre-launch. All probes use separate directories under `build/smoke`.

The standalone loader's server probe also checks enchantments, recipe removal, replacement and the per-item recipe index. Run `bash gradlew smokeStorage` to test configuration migration, editor saves and cache invalidation with isolated fixtures. This test deliberately loads malformed settings and truncates a test JAR to verify recovery.
