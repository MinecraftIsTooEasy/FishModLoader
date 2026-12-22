# FishLoader

FishLoader is a Mixin-based mod loader for Minecraft 1.6.4 with MITE R196. It requires **Java 25** and supports both the LWJGL 3 / SDL3 client and headless dedicated servers.

**MITE R196 is the only target for new development and routine testing.** Existing R195 compatibility remains in place. We investigate R195 issues as they are reported.

## Build and run FishLoader

Use **JDK 25** and run these commands from the repository root. On Windows, replace `bash gradlew` with `gradlew.bat`.

| Command | Purpose |
| --- | --- |
| `bash gradlew shadowJar lwjgl3Jar` | Build the loader and client bridge in `build/libs/` |
| `bash gradlew runClient` | Launch the MITE client |
| `bash gradlew runServer` | Launch a dedicated server |
| `bash gradlew checkFishLoaderRuntimeMetadata` | Verify the runtime descriptor and 32 native binaries for x64 and ARM64 on Windows, Linux and macOS |
| `bash gradlew checkRendererModes smokeLwjgl3 smokeAutoRenderer` | Check renderer selection, legacy GL calls and LWJGL linkage without a window |
| `bash gradlew testLwjgl3Window` | Exercise window creation, fullscreen, framebuffer, input, audio and recreation on a desktop |
| `bash gradlew runVulkanPreview` | Show a standalone Vulkan 1.4 triangle until the window closes |
| `bash gradlew testVulkanWindow` | Verify GPU pixels, resizing, fullscreen, VSync changes and window recreation on a Vulkan 1.4 desktop |
| `bash gradlew testVulkanGeometry` | Verify MITE-style vertex arrays, matrix transforms, indexed quads and GPU display-list reuse |
| `bash gradlew runVulkanMenu` | Open the R196 menu in an isolated Vulkan 1.4 client |
| `bash gradlew smokeVulkanMenu` | Check R196 linkage and detect direct OpenGL calls in Vulkan mode without a window |
| `bash gradlew testVulkanMenu testOpenGLMenu` | Reload resources and verify mixed Chinese and English text, panorama orientation and F2 screenshots on both backends |
| `bash gradlew runVulkanWorld` | Try single-player world rendering in an isolated Vulkan 1.4 client |
| `bash gradlew testVulkanWorld` | Verify terrain, a cross-chunk scene, dimension changes, saving and re-entry on a desktop |
| `bash gradlew compareWorldFrames -PworldFixture=/path/to/save` | Compare six screenshots from Vulkan and OpenGL using copies of the same save |
| `bash gradlew testAutoMenu testAutoFallbackMenu` | Verify the actual menu on Vulkan and after automatic OpenGL fallback |
| `bash gradlew compareWorldFrames -PworldFixture=/path/to/save -PautoWorld` | Exercise both paths of automatic selection with and without the Vulkan libraries |
| `bash gradlew testVulkanFallback testVulkanPartialFallback` | Check OpenGL fallback with missing Vulkan bindings and missing VMA on a Vulkan-capable desktop |

## Client renderer

The standalone preview requires Vulkan 1.4 and uses SDL3, dynamic rendering and
two frames in flight. The build compiles GLSL to SPIR-V with shaderc. The test
also requires transfer-source support on the swapchain and saves a GPU capture
to `build/reports/vulkan/triangle.png`.

Use `runVulkanMenu` to try the actual MITE menu. It uses `build/menu/runVulkanMenu`
as the game directory. World entry buttons stay disabled in this menu-only task. The panorama requires a swapchain that supports transfer reads and
blits into BGRA8 textures. The two menu tests use separate directories under
`build/menu/` and save their F2 captures in each directory's `screenshots/` folder.
Only the tests replace a button label with a bilingual sample.

Use `runVulkanWorld` for the experimental world renderer. Its saves live under
`build/world/runVulkanWorld/`. **Gradle clean deletes these saves.** The world
preview uses standard resolution by default. Add `-Phidpi=true` for Retina.

The automated world tests use separate directories under `build/world/`. Each run
resets its own WorldProbe save and screenshots. Supply a save directory containing
`level.dat` via `-PworldFixture` or let the test generate a world with seed 7837.
The test mod places a platform across chunk boundaries, aims at glass in front of
water and gold, checks a portal, switches to the Nether and back, then reloads the
world. The comparison samples the middle of each frame to exclude the HUD.
Use a fixed save for comparable camera positions. World tests default to R196.
To reproduce a reported R195 issue, supply
`-PworldGameJar=/path/to/195.jar` and `-PworldPackDir=/path/to/resourcepacks`
with the matching MITE resource pack.

The regular client defaults to OpenGL. To opt in, use
`bash gradlew runClient -Dfish.renderer=vulkan` for Vulkan 1.4 or
`bash gradlew runClient -Dfish.renderer=auto` to retry with OpenGL if Vulkan
initialization fails. Forced Vulkan reports a startup failure. Once rendering
begins, changing backends requires a restart. Auto mode advertises the same
conservative capabilities on both paths. Mods using GL calls outside the
MITE compatibility set may require `-Dfish.renderer=opengl`.

The existing `lwjgl3` section of `META-INF/fishloader/runtime.json` remains sufficient
for OpenGL. The optional `vulkan` section lists additional client libraries and
per-platform natives for `auto` and `vulkan`. Resolve the listed coordinates
without transitive dependencies. Only macOS needs the MoltenVK native JAR.
Dedicated servers use neither section.

## Desktop verification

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
`build/world/testOpenGLWorld/` or `build/world/testVulkanWorld/`. Copy the reports
before the next world test. See the [desktop results](docs/vulkan-p5.md).

For longer runs use `bash gradlew benchmarkVulkanTerrain -PworldFixture=/path/to/save`
or `benchmarkOpenGLTerrain`. The default records 3,000 frames per group with
the normal 120 FPS cap, then 3,000 with only the final `Display.sync` skipped.
Use `-PprofileWorld=reverse` to swap the order, or `capped` or `bypass` to test
one group per launch. The same options work with `compareWorldFrames`.
The terrain tasks exit after one world and write `frames.csv`, `trace.csv`
and `profile.txt` under `build/world/<taskName>/`. See the
[P6 measurements](docs/vulkan-p6.md) for camera routes and timing boundaries.

To compare chunk scheduling use `benchmarkVulkanTerrain` with a fixed save
and `-PchunkBudgetUs=0` for the control, then repeat with
`-PchunkBudgetUs=7000 -PchunkTail`. Each run measures travel at the normal
frame cap and checks the pending update queue after the camera stops.
These [experiments](docs/vulkan-p61.md) only affect the isolated benchmark.

Vulkan world profiles also count state commands before and after reuse.
Add `-PprofileRebind` to a detailed Vulkan profile to force all bindings for
each draw. See [P6.2 results](docs/vulkan-p62.md) for the comparison.

Detailed Vulkan profiles also record texture writes, buffer allocations, flushes
and CPU time spent staging pixels. Add `-PprofileDedicatedStaging` to allocate
a separate buffer for each write. See [P6.3 results](docs/vulkan-p63.md) for
the upload measurements and pipeline reuse during swapchain recreation.

For a paired R196 comparison, run
`python3 tools/benchmark_renderers.py --save /path/to/save` with Python 3.9+
and JDK 25. This runs three independent pairs of 3,000 travel frames, alternating
which backend runs first. A screenshot comparison checks the initial terrain
before accepting each pair. Each session keeps the captures, profiles and
`summary.csv` under `build/reports/vulkan/terrain-*`. Recheck a session with
`--summarize /path/to/session` in place of `--save`. See the
[P6.4 comparison](docs/vulkan-p64.md) for matched camera intervals and limits.

## License

FishLoader is licensed under the [GNU General Public License v3.0](LICENSE) (GPL-3.0-only). Third-party components retain their respective licenses.
