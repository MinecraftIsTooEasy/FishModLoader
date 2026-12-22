# FishLoader

FishLoader is a Mixin-based mod loader for Minecraft 1.6.4-MITE R196. Version 4 requires Java 25.

## Fish Loom runtime metadata

`bash gradlew generateFishLoaderRuntimeMetadata` writes
`build/generated/resources/fishloaderRuntime/META-INF/fishloader/runtime.json`.
The build includes it in the loader JAR. Run `bash gradlew checkFishLoaderRuntimeMetadata`
to verify the packaged descriptor against the locked dependencies and native artifacts.

Schema 1 uses `MITE-196` as the game ID. The `named` column of the bundled
`mappings.tiny` contains MCP runtime names. Resolve the listed Maven coordinates
without transitive dependencies, since each list already includes the locked artifacts.

* `libraries` contains the base runtime. `legacyLibraries` adds optional compatibility libraries.
* `bundledLibraries` lists dependencies already inside the loader. Keep them off the external classpath.
* The Fish Loom client requires LWJGL 3 with SDL3. Add `lwjgl3.compatibility`,
  `lwjgl3.libraries` and exactly one entry from `lwjgl3.natives`. The keys are
  `linux`, `macos` and `windows` for x86-64, with an `-arm64` suffix for ARM64.
  Set `-Dfish.lwjgl3=true` for the client. Missing compatibility classes or
  natives should fail the launch without falling back to LWJGL 2.

## Named development classpath

Fish Loom supplies `-Dfabric.development=true -Dfish.runtimeNamespace=named`
for development runs together with the named loader, named MITE-196 game and
Loom's merged `mappings/mappings.tiny`. The launch path checks the release
and game class names before skipping the production game remap.
The default namespace is `intermediary` (MCP). Setting `named` without the
development flag is an error.

Fish Loom uses its own dev launch injector and passes the side-specific
entry point from the runtime descriptor. The legacy FML injector remains
available to older projects. The client transformer follows the mapped
OpenGlHelper class even when Yarn moves it to the Blaze3D package.
R196 initializes Minecraft client statics during dedicated server startup.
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

The publication attaches `org.moddedmite:FishLoader:<version>:lwjgl3` and
`org.moddedmite:FishLoader:<version>:lwjgl3-sources` to the same POM as the loader.
The bridge contains only `org.lwjglx` classes. The server can use the main artifact alone.
The original remote 4.0.0 release predates both classifiers and the runtime descriptor.

Run these commands from the repository root to test a local build in isolation.

```sh
bash gradlew -Dmaven.repo.local="$PWD/build/test-maven" publishToMavenLocal
bash gradlew -p integration-test/example-mod -PmiteAutoDownload=true check
```

The client probe reads the bridge coordinate from the loader, checks the sources
and links the LWJGL 3 and SDL3 classes without opening a window. The server probe
checks that the graphics dependencies stay off its classpath.
