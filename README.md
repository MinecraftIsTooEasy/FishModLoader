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

## Client renderer

OpenGL is the default. Set `-Dfish.renderer=auto` on the client JVM or run
`bash gradlew -Dfish.renderer=auto runClient` to exercise the fallback path.
This development build has the Vulkan 1.4 dependencies and startup policy only.
`auto` logs the fallback and uses OpenGL. Forcing `vulkan` fails explicitly.

The existing `lwjgl3` section of `META-INF/fishloader/runtime.json` remains sufficient
for OpenGL. The optional `vulkan` section lists additional client libraries and
per-platform natives for `auto` and `vulkan`. Resolve the listed coordinates
without transitive dependencies. Only macOS needs the MoltenVK native JAR.
Dedicated servers use neither section.

## License

FishLoader is licensed under the [GNU General Public License v3.0](LICENSE) (GPL-3.0-only). Third-party components retain their respective licenses.
