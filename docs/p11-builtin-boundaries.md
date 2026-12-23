# P11 内置模块编译边界

P11a 已抽出编译和测试约定。P11b 已限制正式模块与测试模块的生产源码对 Loader 的静态访问。P11c 已接入跨模块 API 导出和装配期字节码检查。P11d 已移除握手模块对 Fabric 实现类型的直接依赖。玩家安装方式、发布坐标、旧 Mod 二进制接口和启停规则保持原样。

## P11a 使用方式

- [BuiltinPlugin](../build-logic/src/main/java/org/moddedmite/fishloader/gradle/BuiltinPlugin.java) 设置 Java 25、UTF-8 和独立输出目录。[builtins.gradle](../gradle/builtins.gradle) 统一应用插件，通过 `fishBuiltin` 传入模块输出根目录、编译库与测试库。正式模块和 `fish-probe` 共用这套约定，`fish-legacy` 保持纯声明。
- [ModuleTestsPlugin](../build-logic/src/main/java/org/moddedmite/fishloader/gradle/ModuleTestsPlugin.java) 为有单元测试的内置模块和父加载器库配置 JUnit Jupiter、工作目录和过滤规则。[testing.gradle](../gradle/testing.gradle) 传入版本目录中的 JUnit 版本，统一接入依赖锁与回归任务。新增模块无需复制插件配置。
- 根工程 `check` 包含 `:build-logic:check`。两次独立构建分别在源码快照中运行仓库锁定的 Gradle Wrapper，以便各自加载 `build-logic`。快照只复制插件的构建脚本、源码和依赖锁，保留离线选项并禁用构建缓存。

以下命令分别检查独立编译、发现规则的任务列表和完整构建。第一条命令应能在没有根工程装配任务的情况下运行，第二条命令不应列出 `compileJava`。

```sh
bash gradlew :builtins:fish-handshake:test :builtinTests:fish-probe:compileJava
bash gradlew :builtins:fish-legacy:tasks --all
bash gradlew build checkLaunchClasspath checkReproducibility
```

## P11b 编译检查

修改内置模块时可直接运行 `bash gradlew :builtins:fish-menu:compileJava`。运行 `bash gradlew checkBuiltinBoundaries` 可编译两套索引并执行 [TestKit 回归](../tests/boundaries/java/org/moddedmite/fishloader/gradle/BuiltinPluginTest.java)。根工程 `check` 已包含该任务。

- [共享接口与授权清单](../gradle/builtin-access.gradle) 从各自的生产工程筛选 Loader API 和配置类型，放入 `build/builtin-api`。Mixin 注解及回调单独放在 `build/builtin-mixin-api`，只给实现使用。游戏、LWJGL3 桥和第三方编译库单独提供。模块的单元测试继续使用 P10 的独立测试类路径。
- `prepareBuiltinInternals` 将清单中该模块需要的类同步到 `build/modules/<id>/internal-api`。删掉授权后重新编译会移除旧文件。未提供的类型由 javac 报错。插件还会拒绝额外的生产编译依赖。
- [FishAccess](../src/builtinChecker/java/org/moddedmite/fishloader/checker/BuiltinAccess.java) 在 javac 类型分析后按声明类、成员名和擦除后的参数类型检查引用。例如 `fish-menu` 可读取 `Constants.VERSION`，读取 `Constants.LOGIN_SIGNATURE` 会报出模块、字段和源码位置。检查器只放在编译器的插件搜索路径。
- `#-` 标记仅用于解析类型签名的类。例如公开的 `net.fabricmc.loader.api.VersionParsingException` 继承了旧异常类。编译器可解析该父类，模块源码不能直接使用它。测试探针的黑板访问只在测试项目登记。

新增内部访问前先检查已有公共 API。如果确需临时授权，登记消费者、完整类名、精确成员和下表中的撤销条件，并增加反例。不要把根工程编译类路径或完整 Loader Jar 加回模块。

## P11a 时的依赖盘点

[builtins.gradle](../gradle/builtins.gradle) 原先给 12 个内置 Mod 和测试模块 `fish-probe` 提供相同的 `compileOnly`。它们能访问 `loaderCoreClasses`、根工程编译依赖、游戏和 LWJGL3 桥。旧门面工程 `:loader-compat` 和其他内置 Mod 的实现都不在这条类路径上。独立的 `fish-legacy` 通过 `discovery.json` 提供发现规则，没有 Java 编译任务。

九个模块声明依赖 `fish-mite`。对 P10d 的 13 份 main 编译输出执行 `jdeps -verbose:class -filter:none`，并按实际产出目录核对引用，未发现内置模块之间的直接字节码引用。现有依赖用于保证启用和排序。例如 `fish-menu` 需要游戏入口，但没有理由访问 `fish-mite` 的 Accessor。

## 约定插件负责什么

在 `build-logic/` 建立独立 Gradle 构建，通过 [settings.gradle](../settings.gradle) 的 `pluginManagement.includeBuild` 引入 `org.moddedmite.fishloader.builtin`。插件实现包使用 `org.moddedmite.fishloader.gradle`。只依赖 Gradle 自带 API，游戏和 Loader 都不进入插件类路径。

| 位置 | 职责 |
| --- | --- |
| 根工程 | 沿用显式项目登记，区分正式模块、测试模块和发现规则。提供编译输入、公共 API、例外清单和测试约定，负责索引、资源、Jar 与发布 |
| 约定插件 | 对每个可执行模块应用 Java 25、UTF-8、独立输出目录和受限编译类路径。暴露模块 API 输出，接入单模块检查和 P10 单元测试 |
| [builtinIndex](../src/builtinIndex/java/org/moddedmite/fishloader/builtin/GenerateBuiltinIndex.java) | 复用运行时解析器和 Mixin 归属检查，核对全部编译结果及实际类归属。构建期检查代码不进入发行物 |
| 运行时 | 继续由 `BuiltinCatalog`、`BuiltinPlan` 和求解器处理版本、条件、启停和排序。保留原有描述文件格式 |

插件通过显式传入的文件集合和任务提供者连接各项目。每个模块只需要自己的源码与声明。有测试专用依赖时可以像 [fish-handshake](../builtins/fish-handshake/build.gradle) 一样声明 `testRuntimeOnly`。单模块编译不得依赖根工程 `processResources`、`jar` 或 `shadowJar`。两次独立构建的快照只增加构建逻辑的源码、脚本和必要锁文件，排除 `.gradle` 和 `build`。

## 三种可见范围

1. **共享接口**。从 `:loader-api` 只提供 `net.fabricmc.api`、`net.fabricmc.loader.api`、`org.moddedmite.fishloader.api.Loader` 和 `LifecyclePhase`。从 `:config` 只提供该工程拥有的 `net.xiaoyu233.fml.config` 公开类型及必要的 `FieldReference`。排除 `api.internal`、`impl`、`ConfigRegistries`、`FileReplacement` 和旧兼容门面。按生产项目和类名共同筛选，防止同包的 `LoaderConfig` 或 `VideoOption` 被顺带放行。
2. **模块内部**。main 可以使用自身实现、自己的旧类、游戏、编译用第三方库和所需的渲染桥。Loader 仓库内提供的 Mixin 注解、注入器、回调和 Accessor 类型按用途开放。`com.chocohead.mm.api.ClassTinkerers` 和 `EnumAdder` 限于 `fish-mite` 的枚举扩展路径。一个模块声明的 `legacyClasses` 只决定其旧类归属和加载器，不会自动导出给其他模块。
3. **模块间接口**。`builtin.json` 的 `depends` 是唯一依赖声明。只有直接依赖的可执行模块允许提供接口，且仅提供显式导出的类型。平台 ID 不产生项目依赖。正式模块不能引用测试模块。禁止通过手写 `project(...)`、目录或聚合 Jar 扩大生产编译类路径。

## P11c 跨模块接口

提供方可在 `src/api/java/org/moddedmite/fishloader/builtin/<name>/api/` 放置父加载器可用的接口与数据类型。包名沿用 [BuiltinModule](../src/main/java/org/moddedmite/fishloader/builtin/BuiltinModule.java) 的模块名转换，例如 `fish-config-ui` 对应 `config_ui`。没有该目录的模块没有导出。P11 只用测试样例验证这条路径，现有正式模块保持零导出。

```text
共享接口 + JDK                  → B:compileApiJava
共享接口 + B 的 API + B 自身例外 → B:compileJava
共享接口 + A 自身例外 + B 的 API → A:compileJava  （A 直接依赖 B）
```

API 单独编译，禁止引用游戏、Mixin、任何模块实现或另一个模块的 API。这样 A → B → C 不会将 C 暴露给 A，也不会因元数据循环先触发 Gradle 任务环。B 的 API 不能借返回值、泛型或继承泄漏实现。游戏侧实现留在 `.game`，按现有入口机制提供实例，暂不增加服务注册框架。

Gradle 仅提取直接依赖 ID 用于接线。版本、未知依赖、环和禁用链沿用现有解析与排序诊断。API 与 main 的类目录分开传给归属检查，按同一模块合并核对。插件把 API 编译目录登记为 main 的附加输出，主 Jar 和解包启动沿用同一份文件，源码 Jar 收集两套源码。测试模块只能进入测试装配。

示例中，[fish-probe-support](../tests/mods/builtins/fish-probe-support/builtin.json) 只导出一个 `Phase` 枚举。[fish-probe](../tests/mods/builtins/fish-probe/builtin.json) 声明直接依赖，在 Knot 入口中读取该枚举并验证其加载器与 `ModInitializer` 一致。下面三条命令分别验证编译和索引、手工构造的越界字节码、两端启停。

```sh
bash gradlew checkBuiltinBoundaries
bash gradlew :test --tests BuiltinBoundariesTest
bash gradlew launchTest --tests BuiltinLaunchTest.lifecycle
```

## 如何执行检查

- **编译前**，生成共享接口和按消费模块筛选的内部类目录，使用独立的同步输出，删除过期文件。生成输入来自父工程的编译输出，避免把包含 bootstrap 的根工程完整编译类路径再次加回去。核对实际 `JavaCompile.classpath` 与约定输入，防止后来追加实现目录。编译器直接拦住未声明访问、静态导入和可被内联的常量。
- **编译中**，对必须保留的内部类，使用 JDK 编译器的 `Trees` 和 `TaskListener` 在类型分析完成后解析符号，按声明类型、成员名和签名核对权限。覆盖字段内联、静态导入、重载和方法引用。检查器放在独立的编译器插件路径，避免污染游戏类路径。用 `fish-menu` 验证读取 `Constants.VERSION` 成功、读取同类的 `LOGIN_SIGNATURE` 失败。
- **编译后**，[BuiltinBoundaries](../src/builtinIndex/java/org/moddedmite/fishloader/builtin/BuiltinBoundaries.java) 按实际 class 文件建立所有者表。复用项目锁定的 ASM 检查类、字段和方法签名、注解、泛型、数组、方法句柄及 lambda 引用，复用 [MixinOwnership](../src/builtinIndex/java/org/moddedmite/fishloader/builtin/MixinOwnership.java) 的注解判定。即使类在允许的包内，也不得跨模块使用 Mixin 或 Accessor。扫描只读字节码，不初始化游戏类，不把普通字符串算作引用。
- **装配时**，正式索引和测试索引分别校验。拒绝重复类、伪造包名、实现混入 API 和未登记的内部访问。授权指向的类或成员已不存在时构建失败。是否仍有调用需结合源码判断，因为 javac 会内联常量。按模块、调用类、目标类排序输出诊断。`checkBuiltinBoundaries` 已接到 `check`，直接构建发布 Jar 时也执行正式索引检查。

构建期限制覆盖静态依赖。反射、字符串拼接和运行时插桩仍遵循现有类加载规则。P11 不改 Knot 路由，不把编译限制当成运行时安全隔离。

## 内部访问迁移清单

以消费模块和目标类的组合登记例外，同时记录用途与删除条件。拒绝包通配符和全局放行。对于 `FishLoader`、`Launch` 等职责较多的类，额外限制可调用的成员，避免为读取日志开放整个启动流程。表中相同一行的模块分别登记。实现时清单使用全限定名，编译器解析签名所需的父类型单独标记，不授予直接调用权限。

| 消费方 | 现有入口 | 撤销条件 |
| --- | --- | --- |
| fish-handshake | `FishLoader.getModInfosForLoginCheck/getModsJson`、`RemoteModInfo` | 登录数据有独立接口，旧构造器、校验顺序和发包字节仍兼容 |
| fish-skin、fish-probe | `Launch.knotLoader`、`KnotClassLoaderInterface`，仅测试另用 `Launch.blackboard` | 皮肤线程拿到正确的上下文加载器，测试改用独立的调用记录。测试例外仅在测试装配生效 |
| fish-mite | `ModEntrypoints.initializeClient/initializeServer`、`FishLoader.getRuntimeNamespace/getMappingResolver`、`RuntimeNamespace` | 入口触发与枚举映射有专用接口，映射查询改走 `Loader` |
| fish-resource | `ModResourceManager`、`StartupProfiler`、`FishLoader.invokeEntrypoints` | 资源来源、查询计时与语言回调有窄接口，资源顺序和重载回归通过 |
| fish-config-ui | `FishLoader.getAllConfigRegistries/reloadAllConfigs` | 配置库提供读取和重载能力，旧注册表仍共享同一份状态 |
| fish-debug、fish-fixes、fish-handshake | `BuiltinSettings.flag` | 改用限定所属模块的配置句柄入口 |
| fish-debug | `LogProxy`、`LoaderConfig.DEBUG`、`FishLoader.isDevelopmentEnvironment` | 日志转发和调试开关有独立入口，环境查询改走 `Loader` |
| fish-config-ui、fish-debug、fish-id-extend、fish-resource、fish-video | `FishLoader.LOGGER` | 统一通过日志接口获取记录器 |
| fish-video、fish-terrain、fish-performance | `VideoSettings`，仅 fish-video 另用 `VideoOption` | 共享视频设置有稳定读接口，编辑和保存能力仍限于设置界面 |
| fish-handshake、fish-id-extend、fish-menu | `Constants` 中登录、存档及版本字段 | 各自通过协议定义、存档版本和 Loader 版本接口读取。常量内联需要结合源码检查 |
| fish-id-extend | `FishLoader.CONFIG_DIR`、`RangedIncrementNumber` | 改用配置目录接口及模块自有分配实现 |
| fish-fixes、fish-skin | `ReflectHelper.dyCast` | 消除对通用反射工具的依赖，并验证相应 Mixin |

这张表是迁移盘点。实施时先核对源码、编译器解析和实际字节码，只保留仍有调用的条目。共享接口的新增与旧调用的删除分开审查，不为了清空清单扩大对外 API。

## P11d 握手只读快照

[LoginModCheck](../builtins/fish-handshake/src/main/java/net/xiaoyu233/fml/network/LoginModCheck.java) 通过 [FishLoader.getModInfosForLoginCheck()](../src/main/java/net/xiaoyu233/fml/FishLoader.java) 获取只读的 `List<RemoteModInfo>`。父加载器侧每次按 `ModRegistry.loginSnapshot()` 的迭代顺序提取 ID、版本和环境。旧的 `FishLoader` 和 `FishModLoader` 仍返回独立可修改的 Map 副本，`RemoteModInfo(LoaderModMetadata)` 保留原签名。

发包仍由 `getModsJson()` 按求解顺序生成列表，`LoginPayload` 负责线上旧 ID 转换。校验快照额外限制为已登记且适用于客户端的模组。两条路径都排除内置模块。

[TestKit 回归](../tests/boundaries/java/org/moddedmite/fishloader/gradle/BuiltinPluginTest.java) 检查握手编译目录中没有 `ModContainerImpl`、旧 `ModContainer` 和两种 `LoaderModMetadata`，并拒绝握手代码回退到旧 Map 方法。正式索引检查实际字节码。[LoginProbe](../tests/probes/java/smoke/LoginProbe.java) 在双端对比旧门面和新快照的内容与顺序，验证只读约束，并用独立样本逐字节核对登录包。

```sh
bash gradlew :builtins:fish-handshake:test checkBuiltinBoundaries
bash gradlew launchTest --tests LaunchTest.client --tests LaunchTest.server --tests BuiltinLaunchTest.lifecycle
```

## 分阶段交付

| 阶段 | 改动 | 验收 |
| --- | --- | --- |
| P11a | 抽出插件和测试约定，保持现有可见范围 | 独立编译正式模块和 fish-probe，确认 fish-legacy 无编译任务。比较迁移前后的发布文件和可复现构建 |
| P11b | 收窄 Loader 类路径，落地例外清单与诊断 | 在最小工程中验证公开查询可用，内部类、错误消费方、未授权成员、直接追加类路径均失败 |
| P11c | 按直接依赖接入显式 API，整合索引与归属校验 | 用测试模块验证正向调用、缺依赖、传递依赖、跨模块 Mixin、旧类和 API 泄漏。验证删除导出后增量构建也失败 |
| P11d | 优先消除握手对 Fabric 实现类型的依赖，收紧例外 | 双端登录快照和旧协议回归，完整测试、发布检查、两次独立构建通过 |

每阶段单独提交。编译失败案例使用隔离的 Gradle TestKit 工程，断言失败原因和目标任务，避免将缺依赖下载等环境错误算作测试通过。字节码检查使用 JUnit 和 P10 的测试工具。正式回归沿用 `checkBuiltinBaseline`、`checkBuiltinIndex`、`checkLoaderCore`、`checkLaunchClasspath`、`checkPublication` 和 `checkReproducibility`，不引入 RIC。
