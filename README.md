# FishLoader

FishLoader is a Mixin-based mod loader for Minecraft 1.6.4-MITE 195 and 196. Version 4 requires Java 25.

## Loader mappings

`prepareLoaderMappings` extracts `mappings/mcp.tiny` from
`org.moddedmite:intermediary:196:v2` and verifies the MCP snapshot before use.
Both game preparation and the loader JAR use that file as `mappings.tiny`.
Players need no external mapping download. The normalized intermediary layer
is for Loom and omits some original MCP rows.

Use `-PfishMappingsRepo=/path/to/repository` to select a Maven repository.
The default uses a staged sibling `../mite-mappings/build/distributions`
when available, otherwise ModdedMITE public. Until numeric mappings are
published, follow the bootstrap steps in the mite-mappings README.

## Game APIs in 4.0.2

Mods using `net.xiaoyu233.fml.api` or `net.xiaoyu233.fml.reload.event` need
RustedIronCore 1.7.0 or later at compile time and runtime. Keep the existing
imports and add `"rusted_iron_core": ">=1.7.0"` to `depends` in `fish.mod.json`.
Run the integration tests with `bash gradlew smokeClient smokeServer smokeRegistration -PricJar=/path/to/ric.jar`.

## Launching 4.0.2

This checkout builds `org.moddedmite:fishloader:4.0.3-SNAPSHOT`. The published release is `org.moddedmite:fishloader:4.0.2`. The original public
release uses `org.moddedmite:FishLoader:4.0.1`. Keep the two file repositories
separate on case-insensitive filesystems and use the matching client bridge.

Use JDK 25. Run `bash gradlew runClient` for the LWJGL 3 / SDL3 client or
`bash gradlew runServer` for a headless server. The old `runClientLwjgl3`
task delegates to `runClient`. The old JVM switch is optional and setting
it to false does not enable LWJGL 2.

Third-party launchers should remove LWJGL 2, JInput and their natives.
Install the matching `fishloader-4.0.2-lwjgl3.jar` on the client together
with the graphics modules and host natives below. Supply
`--enable-native-access=ALL-UNNAMED` and, on macOS, `-XstartOnFirstThread`
and `-Djava.awt.headless=true`. The loader transforms the original game
and Paulscode calls. Mods calling LWJGL 2 directly may need porting.
The dedicated server needs only the base libraries, game and main loader.

## Fish Loom runtime metadata

`bash gradlew generateFishLoaderRuntimeMetadata` writes
`build/generated/resources/fishloaderRuntime/META-INF/fishloader/runtime.json`.
The build includes it in the loader JAR. Run `bash gradlew checkFishLoaderRuntimeMetadata`
to verify the packaged descriptor against the locked dependencies and native artifacts.

Run `sh gradlew stageMiteInstaller` to stage the original verified installer
under `build/installer-maven/org/moddedmite/mite-installer/196/`. This local
copy keeps the upstream ZIP bytes and is excluded from the loader publication.

Schema 1 keeps `196` as the primary game ID and declares `195` in `compatibleGames`. Both use the same MCP rules. The `named` column of the bundled
`mappings.tiny` contains MCP runtime names. Resolve the listed Maven coordinates
without transitive dependencies, since each list already includes the locked artifacts.

* `libraries` contains the base runtime. `legacyLibraries` adds optional compatibility libraries.
* `bundledLibraries` lists dependencies already inside the loader. Keep them off the external classpath.
* The Fish Loom client requires LWJGL 3 with SDL3. Add `lwjgl3.compatibility`,
  `lwjgl3.libraries` and exactly one entry from `lwjgl3.natives`. The keys are
  `linux`, `macos` and `windows` for x86-64, with an `-arm64` suffix for ARM64.
  The client fails on a missing bridge or incompatible graphics classpath.
* The optional schema 1 fields added in 4.0.1 declare `capabilities.namedDevelopment`,
  `capabilities.intermediaryAccessWidener`, `capabilities.headlessServer`,
  the `graphics` backend and window system, and the embedded `mixin` group and version.
  Older builds without these fields still need their legacy compatibility checks.

## Named development classpath

Fish Loom supplies `-Dfabric.development=true -Dfish.runtimeNamespace=named`
for development runs together with the named loader, named MITE 196 game and
Loom's merged `mappings/mappings.tiny`. The launch path checks the release
and game class names before skipping the production game remap.
The default namespace is `intermediary` (MCP). Setting `named` without the
development flag is an error.

Fish Loom uses its own dev launch injector and passes the side-specific
entry point from the runtime descriptor. The legacy FML injector remains
available to older projects. The client transformer follows the mapped
OpenGlHelper class even when Yarn moves it to the Blaze3D package.
MITE 196 initializes Minecraft client statics during dedicated server startup.
Knot adapts the display size values and the unused display exception handler
in that class so the server needs no graphics JARs.

With a local publication, run `./gradlew :verifyFishServer :verifyFishClient`
in the sibling Fish Loom checkout to exercise both real game entry points
in isolated directories. The client test opens an SDL3 window.

Use `FishLoader.getMappingResolver()` for class and member names stored as
strings. For example, `mapClassName("intermediary", "net.minecraft.EnumChatFormatting")`
returns `net.minecraft.util.Formatting` in a Yarn development run. Method and
field descriptors must use the source namespace. Production uses the embedded
MCP mappings and does not require a separate Yarn artifact.

## Access wideners

In development, Fish Loom remaps the built-in and dependency wideners to
Yarn and FishLoader accepts `named` rules. In production the loader combines
`intermediary` rules with legacy Fish rules labeled `named`. Both production
formats must already contain MCP names. The loader normalizes the header
before merging the rules. The original published 4.0.0 release requires
the legacy header.

## Testing the Maven publication

The publication attaches `org.moddedmite:fishloader:<version>:lwjgl3` and
`org.moddedmite:fishloader:<version>:lwjgl3-sources` to the same POM as the loader.
The bridge contains only `org.lwjglx` classes. The server skips the bridge.
The original remote 4.0.0 release predates both classifiers and the runtime descriptor.

Run these commands from the repository root to test a local build in isolation.

```sh
bash gradlew -Dmaven.repo.local="$PWD/build/test-maven-lowercase" publishToMavenLocal
bash gradlew -p integration-test/example-mod -PmiteAutoDownload=true check
```

The client probe reads the bridge coordinate from the loader, checks the sources
and links the LWJGL 3 and SDL3 classes without opening a window. The server probe
checks that the graphics dependencies stay off its classpath.

### Rehearse and publish FishLoader 4.0.2

Use JDK 25, Python 3 and Maven 3.9 for a local rehearsal. The first command
stages the main JAR, client bridge, both source JARs and POM. The second tests
a file repository, including repeat uploads and conflicting or missing files.
The last command leaves a Maven repository for a consumer build.

```sh
sh gradlew verifyChecksums
python3 -B .github/scripts/test_publication.py 4.0.2
python3 -B .github/scripts/publish.py 4.0.2 --local-repository build/rehearsal
```

For a release, configure the GitHub environment `maven-release` with required
reviewers and the environment secrets `MAVEN_USERNAME` and `MAVEN_PASSWORD`.
Create tag `v4.0.2` on a commit merged into `master`. Manually run
[Publish FishLoader to Maven](.github/workflows/release.yml) on that tag.
CI verifies the Linux candidate and passes its manifest digest to the publish
job. After approval the job checks the tag and digest, deploys the tested files
to ModdedMITE releases and reads back all five files. Matching files are
skipped. If the version is incomplete or differs, inspect the repository
before retrying. Keep released versions immutable.

For the MITE 196 toolchain, publish the mappings and loader before Fish Loom
so its release test can use the public versions. The original 4.0.0 release
must stay available for legacy consumers.
