# FishLoader 内置模块拆分设计

状态为提案，基线为 `cf06dda`。文中的新目录、接口、配置和任务都待实现。

## 1. 要解决的问题

玩家继续安装同一套 FishLoader。开发者增加一项游戏功能时，应该只需提交该模块的源码、声明和测试，无需修改 `Launch`、`FishLoader` 或 `MixinBootstrapper`。关闭一个可选模块后，它的入口、Mixin 和资源都不应生效。移除一个模块的源码后，核心仍应能独立编译。

首版按**执行时机**拆成三种单元。只有第三种需要 Mod 身份。

| 单元 | 例子 | 如何接入 | 对外可见性 |
| --- | --- | --- | --- |
| 启动组件 | 映射、LWJGL3 桥、渲染后端选择、启动诊断 | 启动器按固定顺序调用，独立编译 | 不参加 Mod 求解 |
| 发现规则 | `fish-legacy` | 扫描前读声明，生成不可变规则表 | 在启动诊断中可见，无 Mod ID 依赖 |
| 内置 Mod | `fish-mite`、`fish-video`、`fish-resource` | 作为现有 builtin 候选参加求解，复用 AW、Mixin、入口点 | 启用后可查询，可声明依赖 |

**第一条纵向迁移路径**是先用 `fish-legacy` 验证发现规则，再用 `fish-video` 验证可执行内置 Mod。前者无需加载任何 Java 插件，后者无需参与元数据发现。两个例子都通过后再批量迁移。

首版保持 RIC 独立可选。已交给 RIC 的内容注册、事件、配方和旧包名实现不回迁。保留现有外部 Mod 语义、存档格式和登录协议。暂不提供第三方早期插件、热卸载、独立更新内置 Mod 或任意脚本条件。

## 2. 代码与发布边界

```text
:                         现有根工程，负责装配、运行、测试和发布
  src/bootstrap/           保留最低 Java 版本检查和启动入口
  src/main/                迁移期间承载核心、兼容门面及尚未拆出的代码
  src/lwjgl3/              保留独立客户端产物
  builtins/
    fish-legacy/           discovery.json + 测试
    fish-video/            builtin.json + src/main/{java,resources}
    fish-mite/             同上，按迁移批次加入
  gradle/builtins.gradle   工程登记、生成索引、装配和边界检查
```

根工程在 `settings.gradle` 显式登记内置子项目。用统一的 Gradle 约定从项目生成索引，避免在 Java 代码里维护第二份模块名单。初期保留现有 source set，待反向引用清零再把核心移入 `:loader`。

```text
编译依赖                            装配关系
builtin → loader API、游戏编译类路径    root jar / shadowJar ← main + bootstrap + builtin outputs
loader main → bootstrap、现有编译依赖   loaderSourcesJar ← 对应 Java 源码
discovery → 仅声明文件                 lwjgl3Jar ← 客户端桥和着色器
```

- 子工程用 `compileOnly` 引用根工程导出的 main/bootstrap 编译输出及必要依赖。该输出仅依赖编译任务，禁止依赖根 `jar`、`shadowJar`、`processResources` 的聚合结果。根 `compileJava` 不依赖内置实现。游戏、Mixin、Loader 和 RIC 的类不得复制到子模块输出中。
- 约定插件校验模块只引用允许的 API、声明的依赖与自身实现。跨模块依赖以公开接口表达，禁止引用别人的 Mixin 类。保留旧静态门面时，门面和共享状态在父加载器，游戏实现通过接口接入。迁移中的例外要列出具体类和删除条件。
- 主 Jar 平铺内置类与独占路径资源。索引放在 `META-INF/fishloader/builtins/index.json`，模块声明放在相邻的 `<id>/` 下。Jar 根目录不生成 `fish.mod.json`。按 ID 稳定排序，合并时拒绝重复类、资源与声明，产物不含机器路径或时间戳。目录运行使用相同生成结果，测试需覆盖类目录和资源目录分离的情况。
- 继续发布 `org.moddedmite:fishloader` 的主 Jar、sources、lwjgl3、lwjgl3-sources。保持 POM、`META-INF/fishloader/runtime.json` 和安装器入口不变。同步扩展 `publishing.gradle` 的源码集合与分发检查，保留 `reproducibility.gradle` 的校验。
- 选用平铺的依据是相邻 Fish Loom 工程的 `FishLoaderRemapper` 目前只处理主 Jar 下的 `net/xiaoyu233/fml/` 类及指定 AW 文件。嵌套 Jar 会原样复制，开发环境可能混入 intermediary 引用。新游戏类统一放在 `net.xiaoyu233.fml.builtin.<name>.` 下。保留 Loom 特判的 `ModResourcePack`、`Launch`、`MITEReleaseReader`、`MITEReleaseAccess` 路径。待 Loom 支持递归重映射、开发类路径和 AW 后再评估 Jar-in-Jar。
- 平铺只提供启用隔离。禁用模块的字节码仍在 Jar 内，其他代码可能通过反射看到它。检测功能可用性查模块状态，禁止用类是否存在判断。

## 3. 一次启动生成一份计划

```text
LaunchDelegate 创建 Knot、配置父加载器边界
  → Launch 确定端、游戏目录、映射、MITE 版本
  → 客户端读取 VideoOption 并选择渲染路径
  → FishLoader.setup 加载 LoaderConfig
  → BuiltinCatalog + 启动参数 → BuiltinPlan（冻结）
  → 生成发现规则和内置候选，扫描外部 Mod
  → ModResolver 一次求解 → ModRegistry → 客户端资源源 → MixinBootstrap.prepare
  → discovered → freeze（代码源、语言适配器、入口、登录列表）
  → Access Widener → Mixin 配置 → Transformer → preLaunch
  → Enum 扩展收尾 → 游戏 main → main 入口 → client 或 server 入口
```

沿用现有 [Launch](../src/main/java/net/xiaoyu233/fml/relaunch/Launch.java) 和 [ModEntrypoints](../src/main/java/net/xiaoyu233/fml/relaunch/ModEntrypoints.java) 的顺序及公开生命周期。早期读取的渲染参数由启动组件拥有，关闭视频设置界面不会更改渲染后端。启动组件没有通过普通 Mod 回调更改发现结果的机会。

索引是构建生成的文件清单。以下示例对应前两批模块，路径相对索引所在目录。

```json
{
  "schema": 1,
  "modules": [
    "fish-legacy/discovery.json",
    "fish-video/builtin.json"
  ]
}
```

构建约定限定每个项目有且只有一份声明。目录名等于声明 ID，文件名由 kind 决定。拒绝绝对路径、空段、上级目录、未知字段、未知 schema 和缺失文件。装配产物缺少索引时报告分发错误。核心单测可显式传入空目录清单。

建议的内部接口如下，具体包名可随实现调整。

```java
record BootContext(EnvType side, int miteRelease, RuntimeNamespace namespace,
                   boolean development, RendererRequest renderer) {}

record BuiltinPlan(DiscoveryPolicy discovery, List<PlannedMod> active,
                   Map<String, Decision> decisions, Set<String> reservedIds) {}

interface BuiltinCatalog {
    BuiltinPlan plan(BootContext context, Set<String> disabled);
}
```

1. 只从 Loader 所属发布物读取索引。打包时按 Loader 的 CodeSource 定位 Jar；目录运行由构建任务提供明确的生成资源根。不能通过全 classpath 枚举同名资源加载额外规则。测试直接注入目录或内存 catalog。
2. 校验 schema、ID、所有权、重复声明、文件路径、条件及依赖图。规则表、集合及嵌套值全部复制为不可变值。按启动实例传递给扫描任务，禁止用静态可变列表注册。现有直接构造 `ModDiscoverer` 的入口也必须委托同一默认计划工厂。
3. 按端、版本、渲染请求判断是否适用，再应用开关。首版复用 `-Dfabric.debug.disableModIds=fish-legacy,fish-video`，统一解析一次，普通 Mod 仍按现有规则过滤。调试开关只作用于当前启动。必需模块在适用端被显式关闭时，在扫描前给出错误。无匹配环境记为跳过。
4. 内置模块只可硬依赖平台和同包发布的内置 Mod。先检查缺失、禁用和循环，输出完整依赖链。按依赖在前、同层 ID 排序生成稳定计划。版本约束仍交给现有求解器。启用的内置 Mod 必须全部出现在求解结果中。第三方 Mod 可依赖启用的内置 Mod，不能依赖发现规则。
5. 每个声明记录 `active / disabled / wrong-side / unsupported-release / condition-false` 和原因。启动日志单列内置模块，报错包含 ID、声明路径、所在阶段和原因。加载失败时保留原异常，禁止悄悄换用旧实现或继续半初始化的启动。

## 4. 发现规则与 fish-legacy

[ModMetadataFiles](../src/main/java/net/fabricmc/loader/impl/discovery/ModMetadataFiles.java) 当前集中定义三种文件名。[ModDiscoverer](../src/main/java/net/fabricmc/loader/impl/discovery/ModDiscoverer.java) 按文件名选择告警。把文件名和告警类别移入规则声明，复用 `ModMetadataParser`，保留 v0/v1 解析器。

```json
{
  "schema": 1,
  "id": "fish-legacy",
  "kind": "discovery",
  "defaultEnabled": true,
  "fallbacks": [
    {"name": "fml.mod.json", "priority": 80, "warning": "deprecated"},
    {"name": "fabric.mod.json", "priority": 60, "warning": "compatibility"}
  ]
}
```

核心固定优先匹配 `fish.mod.json`。后备项只能是根目录文件名，优先级为 1–99，降序排列，重复名称或优先级在生成索引时失败。首版所有可选模块默认启用，声明若指定其他默认值则报错。无需引入 Java SPI 或提前执行 mods 目录中的代码。

| 输入 | 默认行为 | 关闭 fish-legacy |
| --- | --- | --- |
| 三种文件并存 | 只读 fish，无告警 | 同左 |
| fml 和 fabric 并存 | 只读 fml，告警一次 | 不生成候选 |
| 只有 fabric | 读取并告警一次 | 不生成候选 |
| fish 损坏且 fml 有效 | 报 fish 解析错误 | 同左 |
| fml 损坏且 fabric 有效 | 报 fml 解析错误 | 不生成候选 |
| 合法 fish 声明依赖 fishmodloader | 解析为同一 Loader | 同左 |

- `ClasspathModCandidateFinder`、`ArgumentModCandidateFinder` 和 `ModDiscoverer.ModScanTask` 共用同一 `DiscoveryPolicy`。目录、普通 Jar、分组 classpath、嵌套 Jar 均先选文件再解析。分组时先比文件优先级，再比组内路径顺序。流式 ZIP 暂存当前最高优先级内容，见到主文件即可停止。不得根据 ZIP 条目顺序降级。
- 规则表区分所有已知文件名和本次允许选择的文件名。对显式目录，若仅存在已禁用的声明文件，则跳过整个 Mod 目录，不能让 `ArgumentModCandidateFinder` 把它当普通目录递归扫描并将其子 Jar 提升为根 Mod。只有完全不含已知元数据的目录才沿用递归查找。普通 Jar 未选中声明时同样不处理其子 Jar。
- 仅对成功解析的胜出旧格式告警，保留 Mod ID、完整父 Jar 链、文件名和现有迁移提示。外部依赖缺失按原求解错误处理。读取 Fabric 元数据不保证 Fabric API 或游戏版本兼容。
- **兼容开关只控制发现。** `fishmodloader` 是 `fishloader` 的 `provides` 别名。新格式也可能依赖它，且旧对端使用该 ID。保留 [BuiltinMods](../src/main/java/net/xiaoyu233/fml/BuiltinMods.java) 的别名、`FishModLoader` 公共门面、旧 AW 头兼容和线上 ID 转换。它们各自按依赖、二进制接口和协议管理，不能随同一个开关消失。

## 5. 可执行内置 Mod

下面用现有视频配置名演示。目录内声明为构建输入，版本统一取 Loader 构建版本；首版不允许模块独立更新。

```json
{
  "schema": 1,
  "id": "fish-video",
  "kind": "mod",
  "required": false,
  "environment": "client",
  "miteReleases": [196],
  "depends": {"fishloader": "*"},
  "mixins": ["fish.video.mixins.json"],
  "entrypoints": {}
}
```

- `required` 控制能否在启动前关闭。已启用模块的 Mixin 错误语义由原 Mixin JSON 决定，保留 `required`、`defaultRequire`、priority 等原值。可选字段 `miteReleases` 缺省表示全部支持版本。端使用 `*`、`client`、`server`。入口首版只接受默认语言适配器的类名数组，按键复用现有调用机制。
- 模块需要额外条件时，只增加有测试的固定条件。例如 `fish-terrain` 选择 `terrainBudgetRequested`，其输入为 R196 客户端、预算开关为真且请求 auto 或 vulkan。自动回退后由现有后端运行时检查保证 OpenGL 不执行 Vulkan 专属操作。索引不支持任意表达式。
- 扩展 `BuiltinModMetadata.Builder` 和 [BuiltinMetadataWrapper](../src/main/java/net/fabricmc/loader/impl/discovery/BuiltinMetadataWrapper.java)，透传按端过滤的 Mixin、入口键和入口列表，把恒真的 `loadsInEnvironment` 改为按声明匹配。无声明时保持原来的空集合和通用端。继续用 `ModCandidate.createBuiltin`，不伪造普通或嵌套 Jar 候选。
- `BuiltinMods.create` 保留 fishloader、minecraft、mite，java 仍由发现器创建。只追加计划内的活动 Mod，复用 Loader 代码源。按现有 `ModResolver` 预选逻辑处理冲突。在外部候选扫描后、环境及禁用过滤前，检查所有外部候选的 ID 和 provides，包含嵌套候选。所有已登记的运行时内置 ID 在关闭或跨端时仍保留，冲突列出来源。发现规则 ID 也保留为开关名称，避免误关同名外部 Mod。发布前检查已有生态重名。
- `ModDiscoverer` 的通用禁用分支跳过已由计划处理的内置项。平台项不能被禁用。对内置项拒绝会改变锁定版本或必需依赖的覆盖，外部覆盖行为保持不变。关闭的模块不提供依赖，也不放入会触发旧 schema 依赖降级的环境禁用表。
- 计划顺序只约束内置模块间的显式顺序。注册 Mixin 时，平台遗留配置先行，随后按计划处理内置配置，再按原顺序处理外部配置。入口注册保留外部相对顺序，内置入口按计划在前。依赖求解只执行一次。所有来源共用配置名归属表，重复时在注册前报告双方。若外部 Mod 要求特定注入顺序，应显式声明 Mixin priority。

## 6. 运行时边界与兼容契约

### 类加载、Mixin 与 AW

[LaunchClassBlocker](../src/main/java/net/xiaoyu233/fml/relaunch/LaunchClassBlocker.java) 默认将整个 FML 包交给父加载器。由启动器一次性为新模块的游戏实现子包配置 Knot 路由，例如 `net.xiaoyu233.fml.builtin.video.game.`。用生成的包清单代替逐类编辑白名单。类加载路由和模块是否启用是两个不同的判断。

| 所属加载器 | 可放置的代码 | 约束 |
| --- | --- | --- |
| 父加载器 | 计划、发现规则、元数据、配置门面、公共接口 | 不解析游戏类型，不引用任何模块实现类字面量 |
| Knot | 游戏入口、GUI、游戏工具、可调用的 Accessor 与 Invoker | 和已转换游戏类型共享类身份，禁止在 Mixin 就绪前初始化 |
| Mixin 服务 | 普通注入类的字节码 | 通过配置加载，不当普通入口类实例化 |

保留 RIC 的旧包白名单和已公开 Accessor 的类名。专服读取声明时只处理字符串，不加载视频 UI 或 LWJGL 类。主 Jar 已由 `LaunchDelegate` 加入 Knot，`FishLoader.freeze()` 继续跳过 builtin 代码源，避免重复注入。目录运行检查全部编译输出和资源根都已加入开发类路径。

当前 `InjectionConfig` 会扫描整个 `reload.transform`。先把旧集合固化为显式清单并核对每个端的实际目标，再逐项转交模块。每次移动在同一个提交中删除原注册。保留旧包名的公开 Accessor 也只能有一个归属。最后移除 Loader 自身的包扫描和 `MinecraftServerTrans.class` 锚点，保留现有公开方法作为幂等兼容入口。构建扫描字节码，将每个内置 `@Mixin` 与唯一声明核对，防止移走文件后测试覆盖一起消失。

首版 AW 继续使用 `fishmodloader.accesswidener`。只将强制启用的公共规则汇入该文件，禁止可选模块引入关闭后仍生效的专属扩权。若后续确需条件 AW，先让 Loom 和运行时基于同一规则集合完成双命名空间验证。

### 注册表、资源和联机

同一个内置模块在不同调用方的可见性不同。根据计划里的来源分类生成视图，禁止按 `fish-` 字符串前缀过滤第三方 Mod。

| 消费者 | 处理新增内置 Mod 的方式 |
| --- | --- |
| `hasMod`、`getModContainer`、`getModsMap`、求解器、启动日志 | 包含活动内置 Mod，每个 ID 仅一个容器，别名仅供查询 |
| `getModsJson`、`LoginPayload.local`、`getModsMapForLoginCheck` | 排除新增内置 ID，保留原平台项、外部 Mod 及原有端过滤 |
| `ModResourceManager` | Loader 的共享根只枚举一次，外部包优先级不变 |
| 故障报告 | 按阶段列出全部声明、开关、跳过原因和生效的 Mixin 配置 |

[ModRegistry](../src/main/java/net/xiaoyu233/fml/ModRegistry.java) 中 `toJson()` 从全量列表生成，`registerForLogin()` 另外维护一张表。两处复用同一个来源谓词，保留两边原有端判断差异。保留 `FishModLoader` 签名及线上 `fishmodloader` 转换。不能只在服务端过滤。用固定旧包样本验证字节和列表顺序，禁止只用新注册表反推期望结果。

与存档或线上协议相关的模块必须随 Loader 同版本且强制启用。允许独立开关的模块不得产生对端必需的新数据。将来若允许双方自由组合协议功能，要先引入能力协商。首版保持区块、NBT、ID 表、`fml_version` 及包布局原样。

共享 Jar 根的 `assets/` 只能放始终可用的公共资源。可选模块私有资源放在 `META-INF/fishloader/builtins/<id>/assets/`，由资源模块只挂载活动模块的子根，按计划顺序插入 Loader 公共包之后、外部 Mod 之前。启用前禁止向全局命名空间表写入。若该挂载机制尚未实现，首批可选模块不得携带游戏资源。

### 配置与公共 API

- `ModConfig`、`ConfigRegistry` 和兼容字段参与启动及 `ModInitializer` 公共签名，先作为共享库维护。只迁出编辑器与游戏命令。保持旧配置键、文件名、默认值、迁移顺序，配置值只有一个持有者。
- R196 的 `VideoOption.initialize()` 在后端选择前读配置并迁移旧帧率上限，留在启动组件。`fish-video` 首批仅接管设置页面。关闭页面后已保存帧率继续生效，可编辑配置文件。FPS Mixin 暂留原适用范围，不能随 R196 页面条件一起从 R195 消失。
- 保留 `FishLoader`、`FishModLoader`、旧 `IdUtil`、`ModResourceManager` 等公开签名。对旧方法和静态字段做二进制链接测试。需要游戏类型的旧实现可保留原包名、仅改变源码归属。共享状态不可在两个加载器中各初始化一份。

## 7. 迁移清单

以下是目标归属。每一行可以先形成源码边界，只有独立的适用条件、依赖或开关才需要新的 Mod ID。

| 当前代码 | 目标 | 首次迁移限制 |
| --- | --- | --- |
| 元数据后备名、旧文件告警 | fish-legacy | 默认开，覆盖所有发现入口 |
| video、terrain | fish-video、fish-terrain | 分别按 R196 客户端和预算请求筛选 |
| entrypoint、必要 MITE 启动适配 | fish-mite | 必需，保证 main 与对应端入口各一次 |
| network、LoginPayload、LoginModCheck | fish-handshake | 必需，包读写和校验同批迁移 |
| id_extend、MultiBlockChanges、save_version | fish-id-extend | 必需，将区块存储和网络编解码一起迁移 |
| reload/utils/id、IdUtil | ID 分配库 | 保留配置路径和旧门面，先不增加开关 |
| 资源包、语言、资源校验 Mixin | fish-resource | 客户端必需，保留 languageReload 入口 |
| ConfigEditor、ClientPlayerMixin | fish-config-ui | 客户端，配置读取能力独立可用 |
| 皮肤下载、皮肤 Accessor | fish-skin | 客户端，关闭时不启动下载 |
| 修复、优化、主菜单 | fish-fixes、fish-performance、界面功能 | 按共同目标类复核覆盖顺序，先拆主菜单纹理复用与版本显示 |
| DebugAttackTrans、MinecraftTrans、LogTransform | 游戏调试和日志适配 | 启动日志、类导出和 profiler 仍由启动组件管理 |
| 旧 Accessor、EnumExtends | 由调用模块持有，公共桥保留 | 枚举收尾仍在 preLaunch 之后，核对 RIC 调用方 |
| SDL3、LWJGL3、Vulkan、映射 | 独立启动组件 | 保留客户端 classifier 和专服隔离 |

## 8. 分批交付与验收

每批保持可发布。先记录同一版本、相同游戏输入下的启动日志、两端 Mixin 目标、登录字节、资源顺序和存档回读结果。变更预期只允许增加声明中列出的差异。比较产物时排除非确定的时间、临时路径和耗时字段。

| 批次 | 最小提交范围 | 放行条件 |
| --- | --- | --- |
| P0 基线 | 增加固定登录样本、类身份、目标清单和发现矩阵 | 旧实现先通过，能检测删掉一个 Mixin 或多发一个内置 ID |
| P1 发现 | Gradle 索引、只读规则、fish-legacy、三个发现入口 | 默认结果与告警一致，禁用后只读主文件，跳过旧格式目录里的子 Jar，同 JVM 多次不同计划互不污染 |
| P2 运行时 | 计划、元数据透传、注册表视图、包路由、测试专用 Mod | 两端入口各一次，依赖冲突和失效声明可诊断，无额外登录项和资源包 |
| P3 客户端 | 移交视频和地形配置，删掉 MixinBootstrapper 中两个业务分支 | R195、R196、专服、OpenGL、Vulkan、自动回退、单独禁用均有断言 |
| P4 适配层 | 显式 Mixin 归属、fish-mite、资源和配置 UI | 目录与 Jar 结果相同，RIC 有无均可启动，旧 Mod 可链接 |
| P5 功能 | 皮肤、修复、优化、调试，最后迁移握手与 ID 存储 | 每个批次做双端回归，旧档副本保存并重进，跨区块扩展 ID 一致 |
| P6 收口 | 核心独立编译、删除剩余业务扫描和临时反向引用 | 核心卸掉游戏编译依赖后通过编译，装配和 Loom named 启动通过 |

**首个 PR 的具体边界**为 P0 的发现基线和 P1。新增声明、目录读取及 `DiscoveryPolicy`，替换 `ModMetadataFiles.NAMES`、`LEGACY` 和告警分支，将规则从 `ModDiscovery.resolve` 传到 finder 和扫描任务。扩展 [DiscoveryProbe](../src/test/smokeTest/java/net/xiaoyu233/fml/DiscoveryProbe.java) 的关停、混合嵌套、无效主文件和 alias 用例。保持 `BuiltinMetadataWrapper`、线上协议、渲染和其他游戏源码不变。P2 开始前补齐其余 P0 基线。

### 验证入口

下列是仓库已有任务，按迁移批次选择，新增断言需跟随对应实现提交。

```sh
bash gradlew smokeDiscovery smokeJarServer
bash gradlew smokeClient smokeServer smokeResources smokeStorage checkMixins
bash gradlew checkRendererModes smokeAutoRenderer smokeVulkanMenu
bash gradlew checkLaunchClasspath checkDistribution checkPublication checkFishLoaderRuntimeMetadata
bash gradlew checkReproducibility
```

- 另跑带 `-PricJar=<本地 RIC Jar>` 的注册和两端启动测试。桌面验证使用 `testVulkanVideo`、`testFallbackVideo` 和世界测试。外部 Fish Loom 示例要分别验证 named 开发和 intermediary 发布路径。没有相应游戏版本、RIC 或图形环境时单列未测项。
- 新增构建检查覆盖索引和输出一致性、资源路径冲突、核心反向引用、未知条件、ID 与 provides 冲突、循环依赖、必需模块禁用和相同优先级。用测试专用声明证明加载器不会执行外部 Jar 提供的早期规则。
- 更新 `MixinProbe` 和 `LaunchProbe`，用独立字节码清单核对实际应用目标，检查禁用模块无残留注入，保留对 Accessor 代理的验证。更新 `LoginProbe` 覆盖允许和禁止客户端 Mod 两种情况。验证不同端启用不同客户端内置项时能正常联机。
- 回退以批次为单位。可选模块可用启动开关诊断，但关闭模块不会恢复已删除的实现。若迁移破坏兼容，回退该批的声明、源码归属和注册删除，使用上一个完整发布物重测。存档回归始终用副本，禁止同时启用新旧两套注入。
