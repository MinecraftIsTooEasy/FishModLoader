# 核心测试

在仓库根目录用 JDK 25 运行 `bash gradlew checkBuiltinBaseline`。全部用例可在无窗口环境执行。

| 单独运行 | 验证内容 |
| --- | --- |
| `bash gradlew :test` | 内置模块排序、依赖失败和必需模块的端限制 |
| `bash gradlew :config:test` | 独立注册配置，读写失败时保留原值 |
| `bash gradlew :builtins:fish-handshake:test` | 登录双方的 Mod、版本和旧 ID 匹配 |
| `bash gradlew checkBuiltinBoundaries` | 校验正式索引，用 Gradle TestKit 验证直接依赖和内部成员访问权限 |
| `bash gradlew launchTest` | 在独立 JVM 中用发布 Jar 启动双端，验证入口、类加载、登录包、旧格式发现和 Mixin |

按场景运行可加 `--tests`，例如 `bash gradlew launchTest --tests LaunchTest.jarServer`。JUnit 报告位于各工程的 `build/reports/tests/`，双端注入清单位于 `build/reports/mixins/`。

启动测试由 `launch/` 调度，`probes/` 和 `mods/` 提供游戏进程需要的代码与资源。传入 `-PricJar=/path/to/ric.jar` 可切换双端启动场景并启用 RIC 注册测试。

`bash gradlew check` 还会检查编译依赖、归档内容和旧版 LWJGL 链接。CI 另行验证发布物、示例 Mod 和无窗口渲染链接。`benchmark/` 只在手动运行性能基准时编译。
