# P9 启动组件

启动组件由父加载器持有，随主 Jar 发布。启动器按固定时序调用这些组件，不为它们创建 Mod 容器、元数据或禁用开关。客户端的 LWJGL3 实现继续作为独立的分类产物发布。

[loader.gradle](../gradle/loader.gradle) 从根工程锁定的依赖中选择各组件需要的库。`bash gradlew checkStartupComponents --rerun-tasks` 单独编译启动组件及所需的公共库，排除 Loader 实现、旧版门面、内置 Mod、游戏和图形库。`checkLoaderCore` 包含此项检查。目录启动、发布 Jar、索引检查和源码包使用相同的项目清单。

## P9a 映射与缓存

`:mapping` 在 [src/mapping/java](../src/mapping/java) 编译。它使用公共映射接口、配置库的原子文件替换、ASM、Guava、Log4j API、mapping-io 和 TinyRemapper。

- [RuntimeMappings](../src/mapping/java/org/moddedmite/fishloader/mapping/RuntimeMappings.java) 在启动时确定命名空间，首次查询时才加载映射树。公开查询与旧入口使用同一份解析器。
- [MappedGame.prepare](../src/mapping/java/org/moddedmite/fishloader/mapping/MappedGame.java) 校验 Loom named 游戏包，直接使用匹配版本的输入。生产路径读取已打包的 Tiny 映射，沿用游戏内容、映射和工具版本共同决定的缓存键。命中结果随路径返回，由启动器记录到启动报告。
- 旧 `CachedMappedJar.ensureJarMapped()` 保持原签名。保留版本读取和旧 Mod 迁移命令的二进制名。Mixin 注解处理器依赖仓库内的 Sponge 工具实现，继续随核心编译。映射文件和工具版本清单仍由根工程生成。

`bash gradlew :test --tests MappedGameTest smokeStorage` 检查 named 包、映射或源内容变化、损坏缓存恢复。`bash gradlew benchmarkStartup -PbenchmarkRuns=1 -PprofileStartup=true` 在独立目录分别启动两端，检查首次重映射和第二次命中缓存的报告。
