# 测试目录

先按运行环境选择测试位置。普通单元测试跟随对应模块，跨模块的组装检查放在根工程 `src/test/java`。

| 目录 | 用途 | 常用 Gradle 入口 |
| --- | --- | --- |
| fixtures | 只依赖 JDK 的共享构造工具，通过 `testFixtures(project(":test-fixtures"))` 引用 | 由使用方编译 |
| integration | JUnit 直接加载发行 Jar，按测试类隔离进程 | `integrationTest`、`smokeDiscovery`、`smokeStorage` |
| launch | JUnit 控制游戏子进程和检查输出 | `launchTest`、`checkMixins` |
| probes | 在游戏 JVM 中运行的探针及 Mixin 基准 | `smokeClient`、`smokeServer` |
| mods | 启动参数、测试 Mod、资源和内置模块示例 | `builtinTestJar`、`smokeResources` |
| compatibility | 仅依赖公开 API 的示例、Java 启动器和 LWJGL 链接检查 | `compileApiProbeJava`、`check` |
| graphics | LWJGL 渲染、窗口和视频设置 | `smokeLwjgl3`、`testOpenGLVideo` |
| world | 存档、区块和网格探针及测试 Mod | `testOpenGLWorld` |
| benchmark | 启动耗时采样 | `benchmarkStartup` |

在仓库根目录运行 `bash gradlew checkBuiltinBaseline`。桌面测试需要图形环境，性能基准单独运行。
游戏探针使用独立类路径，保留原有入口包名。JUnit、AssertJ 和 Pioneer 仅用于测试进程。
