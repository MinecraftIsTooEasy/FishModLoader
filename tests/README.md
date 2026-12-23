# 测试目录

先按运行环境选择测试位置。普通单元测试跟随对应模块，跨模块的组装检查放在根工程 `src/test/java`。

| 目录 | 用途 | 常用 Gradle 入口 |
| --- | --- | --- |
| fixtures | 只依赖 JDK 的共享构造工具，通过 `testFixtures(project(":test-fixtures"))` 引用 | 由使用方编译 |
| boundaries | 在离线 Gradle TestKit 工程检查模块可见性、成员授权和增量编译 | `builtinPluginTest`、`checkBuiltinBoundaries` |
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

## 运行单个模块

```sh
bash gradlew :test --tests BuiltinPlanTest
bash gradlew :config:test --tests ValueCodecTest
bash gradlew :loader-api:test
bash gradlew :mapping:test --tests MappedGameTest
bash gradlew :lwjgl-transform:test --tests ClientLibrariesTest
bash gradlew :builtins:fish-handshake:test --tests LoginModCheckTest
```

库的单元测试放在 `src/<模块>/test/java`。内置 Mod 在 `builtins/<模块>/src/test/java` 添加测试后自动接入 `checkBuiltinBaseline`，额外依赖写在该模块的 `build.gradle` 中。新增依赖后运行 `bash gradlew resolveLockedDependencies --write-locks --write-verification-metadata sha256`，审查并提交依赖锁和校验值。

构造临时 Jar 使用 `JarBuilder`。集成测试的 `ModBuilder` 使用发行包中的 Gson 构造描述文件。启动用例通过 `GameFixture` 准备目录和文件，使用 `GameProcess` 启动 JVM，调用返回结果的 `expect` 校验日志。
