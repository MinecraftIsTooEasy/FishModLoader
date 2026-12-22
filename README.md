# FishLoader

FishLoader is a Mixin-based mod loader for Minecraft 1.6.4 with MITE R195 or R196. It requires **Java 25** and supports both the LWJGL 3 / SDL3 client and headless dedicated servers.

## Build and run FishLoader

Use **JDK 25** and run these commands from the repository root. On Windows, replace `bash gradlew` with `gradlew.bat`.

| Command | Purpose |
| --- | --- |
| `bash gradlew shadowJar lwjgl3Jar` | Build the loader and client bridge in `build/libs/` |
| `bash gradlew runClient` | Launch the MITE client |
| `bash gradlew runServer` | Launch a dedicated server |
| `bash gradlew checkFishLoaderRuntimeMetadata` | Verify the packaged runtime descriptor |
| `bash gradlew checkRendererModes smokeLwjgl3` | Check renderer selection, legacy GL calls and LWJGL linkage without a window |
| `bash gradlew testLwjgl3Window` | Exercise window creation, fullscreen, framebuffer, input, audio and recreation on a desktop |
| `bash gradlew runVulkanPreview` | Show a standalone Vulkan 1.4 triangle until the window closes |
| `bash gradlew testVulkanWindow` | Verify GPU pixels, resizing, fullscreen, VSync changes and window recreation on a Vulkan 1.4 desktop |
| `bash gradlew testVulkanGeometry` | Verify MITE-style vertex arrays, matrix transforms, indexed quads and GPU display-list reuse |
| `bash gradlew testVulkanFallback testVulkanPartialFallback` | Check OpenGL fallback with missing Vulkan bindings and missing VMA on a Vulkan-capable desktop |

## Client renderer

The standalone preview requires Vulkan 1.4 and uses SDL3, dynamic rendering and
two frames in flight. The build compiles GLSL to SPIR-V with shaderc. The test
also requires transfer-source support on the swapchain and saves a GPU capture
to `build/reports/vulkan/triangle.png`.

MITE still issues direct OpenGL calls. For `runClient`, `-Dfish.renderer=opengl`
is the default, `auto` selects OpenGL, and forcing `vulkan` reports that game
rendering is not ready. Use `runVulkanPreview` to exercise the Vulkan backend.

The existing `lwjgl3` section of `META-INF/fishloader/runtime.json` remains sufficient
for OpenGL. The optional `vulkan` section lists additional client libraries and
per-platform natives for `auto` and `vulkan`. Resolve the listed coordinates
without transitive dependencies. Only macOS needs the MoltenVK native JAR.
Dedicated servers use neither section.

## License

FishLoader is licensed under the [GNU General Public License v3.0](LICENSE) (GPL-3.0-only). Third-party components retain their respective licenses.
