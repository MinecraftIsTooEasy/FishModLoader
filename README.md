# FishLoader

FishLoader is a Mixin-based mod loader for Minecraft 1.6.4-MITE R196. Version 4 requires Java 25.

## Building

Put the game JAR at `libs/1.6.4-MITE.jar` and run `bash gradlew build shadowJar`.
The bundled loader is written to `build/libs/FishLoader-4.0.0-all.jar`.

## Upgrading from FishModLoader

Use `net.xiaoyu233.fml.FishLoader` for new code. The deprecated `FishModLoader` class forwards to the same loader. Keep `fishmodloader` in mod dependency declarations. The configuration filename, resource namespace and login protocol are unchanged.

## Checking startup

Run `bash gradlew smokeClient smokeServer` to check both sides without opening a window or starting a world.
To include RustedIronCore, build its JAR first and pass `-PricJar=/path/to/ric.jar` to the same tasks. The probes check discovery, pre-launch registration and selected Mixin interfaces. They use separate working directories under `build/smoke`.
