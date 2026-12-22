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

## License

FishLoader is licensed under the [GNU General Public License v3.0](LICENSE) (GPL-3.0-only). Third-party components retain their respective licenses.
