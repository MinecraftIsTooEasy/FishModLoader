# P9 启动组件

启动组件由父加载器持有，随主 Jar 发布。启动器按固定时序调用这些组件，不为它们创建 Mod 容器、元数据或禁用开关。客户端的 LWJGL3 实现继续作为独立的分类产物发布。

[loader.gradle](../gradle/loader.gradle) 从根工程锁定的依赖中选择各组件需要的库。`bash gradlew checkStartupComponents --rerun-tasks` 单独编译启动组件及所需的公共库，排除 Loader 实现、旧版门面、内置 Mod、游戏和图形库。`checkLoaderCore` 包含此项检查。目录启动、发布 Jar、索引检查和源码包使用相同的项目清单。

## P9a 映射与缓存

`:mapping` 在 [src/mapping/java](../src/mapping/java) 编译。它使用公共映射接口、配置库的原子文件替换、ASM、Guava、Log4j API、mapping-io 和 TinyRemapper。

- [RuntimeMappings](../src/mapping/java/org/moddedmite/fishloader/mapping/RuntimeMappings.java) 在启动时确定命名空间，首次查询时才加载映射树。公开查询与旧入口使用同一份解析器。
- [MappedGame.prepare](../src/mapping/java/org/moddedmite/fishloader/mapping/MappedGame.java) 校验 Loom named 游戏包，直接使用匹配版本的输入。生产路径读取已打包的 Tiny 映射，沿用游戏内容、映射和工具版本共同决定的缓存键。命中结果随路径返回，由启动器记录到启动报告。
- 旧 `CachedMappedJar.ensureJarMapped()` 保持原签名。保留版本读取和旧 Mod 迁移命令的二进制名。Mixin 注解处理器依赖仓库内的 Sponge 工具实现，继续随核心编译。映射文件和工具版本清单仍由根工程生成。

`bash gradlew :mapping:test --tests MappedGameTest smokeStorage` 检查 named 包、映射或源内容变化、损坏缓存恢复。`bash gradlew benchmarkStartup -PbenchmarkRuns=1 -PprofileStartup=true` 在独立目录分别启动两端，检查首次重映射和第二次命中缓存的报告。

## P9b LWJGL 转换

`:lwjgl-transform` 在 [src/lwjgl-transform/java](../src/lwjgl-transform/java) 编译。只使用公共 API、运行时映射和 ASM。客户端库检查只查询资源，后端选择仍在视频设置加载之后、Mod 发现之前完成。选择类保持独立初始化，生产环境下转换器无需加载映射树。

Knot 在 Mixin 之后才把字节码交给 [Lwjgl3Transformer](../src/lwjgl-transform/java/net/xiaoyu233/fml/classloading/Lwjgl3Transformer.java)。转换器负责按端筛选。客户端跳过 LWJGL、ASM 和类加载器自身，专服只改写游戏主类中的显示尺寸和异常引用。专服不会检查或加载客户端图形库。

`bash gradlew smokeLwjgl3 smokeAutoRenderer smokeVulkanMenu checkMixins smokeJarServer` 覆盖客户端链接、渲染分支、专服和目录启动。

## P9c 启动诊断

`:diagnostics` 在 [src/diagnostics/java](../src/diagnostics/java) 编译。它只使用配置库、ASM 和 Log4j API，不依赖启动器、发现器、Knot 或 Mixin 实现。

- [StartupProfiler](../src/diagnostics/java/net/xiaoyu233/fml/relaunch/StartupProfiler.java) 在定位游戏前启用计时，主配置加载后决定是否保留早期记录。缓存、入口、资源查询和转换事件仍由调用方上报。配置和 JVM 覆盖保持原优先级。
- 启动期日志缓冲与回放、标准输出代理和旧日志工具随诊断工程编译。旧 `FishLoader.LOGGER`、`FishModLoader.LOGGER` 和启动报告使用同一个 Log4j 记录器。原有 `fabric.log.file` 和 `fabric.log.level` 保持有效。
- [ClassDumpWriter](../src/diagnostics/java/org/moddedmite/fishloader/diagnostics/ClassDumpWriter.java) 负责筛选阶段和前缀、序列化字节码并写入目标目录。[ClassDumper](../src/main/java/net/xiaoyu233/fml/classloading/dump/ClassDumper.java) 保留原静态入口，传入共享配置句柄。重载和旧字段写入立即影响下一次导出。依赖 Mixin 实现的 `DumpClassExtension` 和 `MixinLogger` 留在核心。

`bash gradlew launchTest --tests BuiltinLaunchTest.firstConfigAccess` 包含以类导出入口为首次访问点的独立进程。测试通过两次配置读取切换阶段及输出目录，检查字节数组和 ASM 树两条路径，并验证旧调试字段能关闭导出。`benchmarkStartup` 会根据 `-PprofileStartup` 验证启动报告是否生成。
