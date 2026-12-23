# FishLoader

FishLoader is a Mixin-based mod loader for Minecraft 1.6.4 with MITE R195 or R196. It requires **Java 25** and supports both the LWJGL 3 / SDL3 client and headless dedicated servers.

## Build and run FishLoader

Use **JDK 25** and run these commands from the repository root. On Windows, replace `bash gradlew` with `gradlew.bat`.

| Command | Purpose |
| --- | --- |
| `bash gradlew :config:test` | Test configuration storage and registration in isolation from the loader |
| `bash gradlew :loader-api:test compileApiProbeJava` | Test the public API and compile an external entrypoint without the loader implementation |
| `bash gradlew checkStartupComponents` | Compile [startup components](docs/p9-startup.md) without the loader implementation or game libraries |
| `bash gradlew checkLoaderCore` | Compile `:loader` independently and verify its classpath excludes game and graphics APIs |
| `bash gradlew shadowJar lwjgl3Jar` | Build the loader and client bridge in `build/libs/` |
| `bash gradlew runClient` | Launch the MITE client |
| `bash gradlew runServer` | Launch a dedicated server |
| `bash gradlew check` | Run the JUnit suites and headless compatibility checks |
| `bash gradlew test` | Run unit tests for builtin declarations, configuration and login rules |
| `bash gradlew integrationTest` | Test discovery, storage and remapping with the packaged loader |
| `bash gradlew launchTest` | Launch isolated client, server, resource and Mixin probes without a display |
| `bash gradlew smokeJarServer` | Check legacy Java APIs under all three descriptor names, including native metadata with legacy discovery disabled |
| `bash gradlew checkFishLoaderRuntimeMetadata` | Verify the runtime descriptor and 32 native binaries for x64 and ARM64 on Windows, Linux and macOS |
| `bash gradlew checkRendererModes smokeLwjgl3 smokeAutoRenderer` | Check renderer selection, legacy GL calls and LWJGL linkage without a window |
| `bash gradlew testLwjgl3Window` | Exercise window creation, fullscreen, framebuffer, input, audio and recreation on a desktop |
| `bash gradlew testVulkanWindow` | Verify GPU pixels, resizing, fullscreen, VSync changes and window recreation on a Vulkan 1.4 desktop |
| `bash gradlew testVulkanGeometry` | Verify MITE-style vertex arrays, matrix transforms, indexed quads and GPU display-list reuse |
| `bash gradlew smokeVulkanMenu` | Check R196 linkage and detect direct OpenGL calls in Vulkan mode without a window |
| `bash gradlew testVulkanVideo testFallbackVideo` | Open all five R196 video tabs, compare the 14 MITE controls, save a preset on OpenGL, and relaunch with and without Vulkan libraries |
| `bash gradlew testVulkanMenu testOpenGLMenu` | Reload resources and verify mixed Chinese and English text, panorama orientation and F2 screenshots on both backends |
| `bash gradlew testVulkanWorld` | Verify terrain, a cross-chunk scene, dimension changes, saving and re-entry on a desktop |
| `bash gradlew testOpenGLWorld testVulkanWorld -PworldFixture=/path/to/save -PextendedIds` | Check extended block IDs across chunk boundaries and after re-opening separate copies of a save |
| `bash gradlew compareWorldFrames -PworldFixture=/path/to/save` | Compare six screenshots from Vulkan and OpenGL using copies of the same save |
| `bash gradlew testAutoMenu testAutoFallbackMenu` | Verify the actual menu on Vulkan and after automatic OpenGL fallback |
| `bash gradlew compareWorldFrames -PworldFixture=/path/to/save -PautoWorld` | Exercise both paths of automatic selection with and without the Vulkan libraries |
| `bash gradlew testVulkanFallback testVulkanPartialFallback` | Check OpenGL fallback with missing Vulkan bindings and missing VMA on a Vulkan-capable desktop |

Use `bash gradlew integrationTest --tests DiscoveryTest.rejectsBrokenWinner` to run only the malformed metadata cases.
Use `bash gradlew launchTest --tests BuiltinLaunchTest` to exercise the test-only builtin on both sides with and without its entrypoints and Mixin enabled.
For RustedIronCore, run `bash gradlew launchTest -PricJar=/path/to/ric.jar` to switch the client and server probes to RIC and enable the registration test.
Each root suite writes HTML to `build/reports/tests/<task>/index.html` and JUnit XML to `build/test-results/<task>/`.

## Mod entrypoints

From any mod entrypoint, use [Loader.getInstance()](src/loader-api/java/org/moddedmite/fishloader/api/Loader.java) to query the environment, lifecycle phase, loaded mods and mappings. [ApiProbe](tests/compatibility/api/java/smoke/ApiProbe.java) shows how to register a configuration before initialization. The API ships in the existing FishLoader JAR. The `:loader-api` and `:config` projects are internal build boundaries.

## Mod discovery

FishLoader reads `fish.mod.json` first. The bundled [fish-legacy](builtins/fish-legacy/discovery.json)
rules then allow `fml.mod.json` and `fabric.mod.json`, in that order. A malformed higher-priority file
stops discovery. Only a successfully selected legacy file produces a migration warning.

Pass `-Dfabric.debug.disableModIds=fish-legacy` to the game JVM to accept only `fish.mod.json`.
For Gradle launches, use `bash gradlew runServer -Dfabric.debug.disableModIds=fish-legacy` or the
same option with `runClient`. The `fishmodloader` dependency alias and login protocol remain available.
See [builtin modules](docs/builtin-modules.md) for packaging and tests.

## Built-in game modules

`fish-mite` starts the mod entrypoints on both sides. Both sides require `fish-handshake`
for login compatibility and `fish-id-extend` for ID allocation, block updates and save data.
Clients also require `fish-resource` for mod resource packs, language reloads and asset checks.
Disabling a required module
on its applicable side stops startup before external mod discovery.

Pass `-Dfabric.debug.disableModIds=fish-config-ui` to disable local handling of
`/configs edit` and `/configs reload`. Saved settings and mod configuration still load.
Use `bash gradlew checkMixins smokeResources` to check injection targets and resource
priority with both the packaged loader and separate class and resource directories.

The client-only `fish-skin` module replaces the game’s skin download thread.
Use `-Dfabric.debug.disableModIds=fish-skin` to keep the original game behavior.

The optional `fish-menu` module displays the loader version on the client.
`fish-performance` owns menu texture reuse, FPS control and the matching chunk hash functions.
`fish-fixes` groups gameplay and interface fixes. `fish-debug` handles game logging,
development mode and attack diagnostics. Disable any of these by ID for troubleshooting.

The [builtin settings](docs/p7-builtin-config.md) for fixes, login policy and game diagnostics
share `config/fishmodloader.json` with the loader. Disabling a module preserves its settings.
Video settings remain in `config/fish-video.json` and load before the client selects a renderer.

## Client renderer

Two built-in client mods can be disabled independently with the game JVM option
`-Dfabric.debug.disableModIds=fish-video,fish-terrain`. List only the IDs you want to disable.
`fish-video` replaces the video settings screen. Saved renderer preferences and the FPS cap
still apply when it is disabled. `fish-terrain` applies the terrain budget only when requested
with `auto` or `vulkan` and Vulkan is actually running. Neither mod loads on a dedicated server.
Named development requires a Fish Loom version that remaps `org/moddedmite/fishloader/`.

The standalone `testVulkanWindow` test requires Vulkan 1.4 and uses SDL3, dynamic rendering and
two frames in flight. The build compiles GLSL to SPIR-V with shaderc. The test
also requires transfer-source support on the swapchain and saves a GPU capture
to `build/reports/vulkan/triangle.png`.

The Vulkan panorama requires a swapchain that supports transfer reads and
blits into BGRA8 textures. The menu tests use separate directories under
`build/menu/` and save their F2 captures in each directory's `screenshots/` folder.
Only the tests replace a button label with a bilingual sample.

The automated world tests use separate directories under `build/world/` and
standard resolution by default. Add `-Phidpi=true` for Retina. Each run
resets its own WorldProbe save and screenshots. Supply a save directory containing
`level.dat` via `-PworldFixture` or let the test generate a world with seed 7837.
The test mod places a platform across chunk boundaries, aims at glass in front of
water and gold, checks a portal, switches to the Nether and back, then reloads the
world. The comparison samples the middle of each frame to exclude the HUD.
Use a fixed save for comparable camera positions. For R195, also supply
`-PworldGameJar=/path/to/195.jar` and `-PworldPackDir=/path/to/resourcepacks`
with the matching MITE resource pack. The default game is R196.

R196 defaults to **Auto**. Run `bash gradlew runClient` with no renderer argument
to try Vulkan 1.4 and fall back to OpenGL if initialization fails. Existing
OpenGL preferences are preserved. Select **Auto** in **Video Settings → Performance**
to enable automatic selection on the next launch. R195 still defaults to OpenGL.

For a single launch, `-Dfish.renderer=auto` overrides a saved OpenGL preference,
`-Dfish.renderer=vulkan` forces Vulkan and reports any startup failure, and
`-Dfish.renderer=opengl` forces OpenGL. Auto mode advertises the same conservative
capabilities on both paths. Mods using GL calls outside the MITE compatibility
set may require OpenGL.

Client installers should include both the `lwjgl3` and `vulkan` sections of
`META-INF/fishloader/runtime.json` for R196. Resolve libraries and per-platform natives
without transitive dependencies. Only macOS needs the MoltenVK native JAR.
Dedicated servers use neither section.

### R196 video settings

Open **Options → Video Settings**. General, Quality and Advanced use MITE's
original controls and live settings in `options.txt`, including the locked
brightness slider. **Advanced → Classic MITE settings** opens the full original
layout. R195 keeps its original screen.

**Max FPS** on General is the only frame cap control on R196. Click to cycle
through the limits, including Unlimited, or Shift-click to go back. Apply
changes the cap immediately. MITE's original Performance mode on Advanced still
affects terrain scheduling but cannot cap FPS. VSync is independent.

The first R196 client launch moves the previous `Client.fpsLimit` from
`config/fishmodloader.json` into `config/fish-video.json` unless the video
file already has a limit. Video preferences are managed in-game.

On **Performance**, choose a preset or change individual options.

| Preset | Renderer and optional features |
|---|---|
| Compatible | OpenGL with the optional Vulkan features off |
| Balanced | Prefer Vulkan with automatic OpenGL fallback and terrain batching where supported |
| Performance | Balanced plus a terrain update budget and Metal output on supported Macs with VSync off |

Presets leave MITE options and the FPS cap unchanged. **Reset Loader** restores
Auto, disables optional features and resets the FPS cap. **Apply** and **Done** save renderer
preferences to `config/fish-video.json` for the next launch. Escape discards
unapplied FishLoader edits. Explicit JVM arguments take priority and lock the
corresponding controls for that launch.

**Details** shows the running renderer, device, presentation path, terrain
batch state, menu frame time and any Vulkan startup failure. If a launcher
omits the Vulkan libraries, Auto falls back to OpenGL.

### R196 Vulkan experiments

These switches default to off. Add them individually to the client JVM or the
Gradle command, for example
`bash gradlew runClient -Dfish.renderer=vulkan -Dfish.vulkan.terrainBudget=true`.
Restart without the switches to use the saved preferences.

| JVM property | Effect |
|---|---|
| `-Dfish.vulkan.terrainBudget=true` | Limit repeated terrain work within a frame. May increase the age of queued updates. |
| `-Dfish.vulkan.terrainBatch=true` | Batch consecutive compatible terrain draws on GPUs supporting multi-draw indirect with first-instance offsets. |
| `-Dfish.vulkan.macPresenter=true` | Try an SDL Metal overlay with a bounded IOSurface pool on macOS with VSync off. |
| `-Dfish.vulkan.offscreen=true` | Copy an offscreen target into the macOS swapchain for comparison. Use separately from the overlay. |

## Desktop verification

`bash gradlew testVulkanVideo testFallbackVideo -PworldFixture=/path/to/save`
opens the Vulkan video screen inside a disposable copy of the save. Without
the fixture it runs from the main menu. The probes check every MITE performance
mode with a finite and unlimited FPS setting. Screenshots are saved in
`build/menu/testVulkanVideo/screenshots`.

Run `bash gradlew testVulkanWindow testVulkanGeometry testVulkanMenu testVulkanWorld -PvulkanValidation`
with a Vulkan loader, ICD and `VK_LAYER_KHRONOS_validation` available. On macOS
pass `-PvulkanLoader=/path/to/libvulkan.1.dylib` and configure `VK_DRIVER_FILES`
and `VK_LAYER_PATH` for the MoltenVK ICD and layer manifests. The bundled
MoltenVK library alone cannot load external validation layers.

Run `bash gradlew compareWorldFrames -PworldFixture=/path/to/save -PprofileWorld`
separately. Each backend warms up for 600 frames, measures three consecutive
180-frame terrain samples and checks five departures from the world. VSync is
off, the view distance setting is 2 and the client uses clear skies at tick 6000
during the terrain test. Each test writes `frames.csv` and `profile.txt` under
`build/world/testOpenGLWorld/` or `build/world/testVulkanWorld/`. Independent archives including screenshots and traces
are created under `build/reports/vulkan/`. See the [P5 results](docs/vulkan-p5.md)
and [R196 experiments and limitations](docs/vulkan-r196-results.md).

## License

FishLoader is licensed under the [GNU General Public License v3.0](LICENSE) (GPL-3.0-only). Third-party components retain their respective licenses.
