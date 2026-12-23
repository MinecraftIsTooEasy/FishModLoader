# FishLoader 内置模块拆分设计

P0 回归基线记录自 `133d7c4`。P1 已把旧格式发现移入默认启用的 `fish-legacy`。P2 已接入可执行内置 Mod 的运行时和测试装配。P3 已拆出 `fish-video` 和 `fish-terrain`。P4 已拆出游戏入口、资源与配置界面，并移除 Loader 自身的 Mixin 包扫描。P5 已迁移皮肤、修复、优化、菜单、调试、握手和 ID 存储。P6 已将核心编译移入 `:loader`，由 `fish-mite` 持有旧 Accessor 和枚举扩展。

[P7 配置归属](p7-builtin-config.md) 已将四个业务设置移到对应的模块声明，视频设置由客户端启动组件定义，旧字段继续共享配置值。

[P8 公共库与兼容门面](p8-loader-api.md) 已完成。公共配置库和 API 可独立编译和测试，旧版门面由独立工程提供，主 Jar 和 LWJGL3 分发方式保持不变。

[P9 启动组件](p9-startup.md) 已拆出运行时映射、缓存、LWJGL 转换和启动诊断。三个组件各自独立编译，随主 Jar 发布。

## 1. 要解决的问题

玩家继续安装同一套 FishLoader。开发者增加一项游戏功能时，应该只需提交该模块的源码、声明和测试，无需修改 `Launch`、`FishLoader` 或 `MixinBootstrapper`。关闭一个可选模块后，它的入口、Mixin 和资源都不应生效。移除一个模块的源码后，核心仍应能独立编译。

首版按**执行时机**拆成三种单元。只有第三种需要 Mod 身份。

| 单元 | 例子 | 如何接入 | 对外可见性 |
| --- | --- | --- | --- |
| 启动组件 | 映射、LWJGL3 桥、渲染后端选择、启动诊断 | 启动器按固定顺序调用，独立编译 | 不参加 Mod 求解 |
| 发现规则 | `fish-legacy` | 扫描前读声明，生成不可变规则表 | 在启动诊断中可见，无 Mod ID 依赖 |
| 内置 Mod | `fish-video`、`fish-terrain` | 作为现有 builtin 候选参加求解，复用 AW、Mixin、入口点 | 启用后可查询，可声明依赖 |

**第一条纵向迁移路径**是先用 `fish-legacy` 验证发现规则，再用 `fish-video` 验证可执行内置 Mod。前者无需加载任何 Java 插件，后者无需参与元数据发现。两个例子都通过后再批量迁移。

首版保持 RIC 独立可选。已交给 RIC 的内容注册、事件、配方和旧包名实现不回迁。保留现有外部 Mod 语义、存档格式和登录协议。暂不提供第三方早期插件、热卸载、独立更新内置 Mod 或任意脚本条件。

## 2. 代码与发布边界

```text
:                         现有根工程，负责装配、运行、测试和发布
  src/bootstrap/           保留最低 Java 版本检查和启动入口
  src/config/java/         :config 编译共享配置库
  src/loader-api/java/     :loader-api 编译公共接口及其独立实现
  src/mapping/java/        :mapping 编译运行时映射与缓存
  src/lwjgl-transform/java/ :lwjgl-transform 编译 LWJGL 调用转换和客户端库检查
  src/diagnostics/java/    :diagnostics 编译计时、日志和类导出
  src/main/java/           :loader 编译核心
  src/loader-compat/java/  :loader-compat 编译旧版门面
  src/main/resources/      根工程装配共享资源、AW 和生成的内置索引
  src/lwjgl3/              保留独立客户端产物
  tests/mods/builtins/       仅供启动回归使用的内置 Mod
  builtins/
    fish-legacy/           discovery.json，发现矩阵由根工程执行
    fish-video/            builtin.json + src/main/{java,resources}
    fish-terrain/          builtin.json + src/main/{java,resources}
    fish-mite/             双端游戏入口、旧 Accessor 和枚举扩展
    fish-resource/         资源包、语言和资源校验
    fish-config-ui/        配置编辑器和客户端命令
    fish-skin/             客户端皮肤下载和旧 Accessor
    fish-fixes/            游戏与界面修复
    fish-menu/             主菜单版本显示
    fish-performance/      纹理复用、帧率上限、区块哈希
    fish-debug/            游戏日志和调试
    fish-handshake/        登录包读写与模组校验
    fish-id-extend/        ID 分配、区块、网络更新和存档
  gradle/loader.gradle     父加载器工程及其编译依赖检查
  gradle/builtins.gradle   工程登记、生成索引、装配和边界检查
```

根工程在 `settings.gradle` 显式登记内置子项目。用统一的 Gradle 约定从项目生成索引，避免在 Java 代码里维护第二份模块名单。`:loader` 将 `src/main` 作为项目目录，只编译其中的 Java 源码以及生成的版本类。根工程沿用原有资源路径和发布坐标。

```text
启动组件 = :mapping + :lwjgl-transform + :diagnostics
:loader → :loader-api + :config + 启动组件 + bootstrap + shaded
:loader-compat → :loader + :loader-api + :config + 启动组件 + shaded
jar / shadowJar ← 所有父加载器工程 + 根资源 + bootstrap + 内置模块
loaderSourcesJar ← 对应 Java 源码
lwjgl3Jar ← 客户端桥和着色器
```

- 内置模块用 `compileOnly` 引用 `:config`、`:loader-api`、`:loader`、启动组件和 bootstrap 的编译输出、游戏与必要依赖。该输出仅依赖编译任务，禁止依赖根 `jar`、`shadowJar`、`processResources` 的聚合结果。根 `compileJava` 不依赖内置实现。游戏、Mixin、Loader 和 RIC 的类不得复制到子模块输出中。
- 约定插件校验模块只引用允许的 API、声明的依赖与自身实现。跨模块依赖以公开接口表达，禁止引用别人的 Mixin 类。保留旧静态门面时，门面和共享状态在父加载器，游戏实现通过接口接入。迁移中的例外要列出具体类和删除条件。
- 主 Jar 平铺内置类与独占路径资源。索引放在 `META-INF/fishloader/builtins/index.json`，模块声明放在相邻的 `<id>/` 下。Jar 根目录不生成 `fish.mod.json`。按 ID 稳定排序，合并时拒绝重复类、资源与声明，产物不含机器路径或时间戳。目录运行使用相同生成结果，测试需覆盖类目录和资源目录分离的情况。
- 继续发布 `org.moddedmite:fishloader` 的主 Jar、sources、lwjgl3、lwjgl3-sources。保持 POM、`META-INF/fishloader/runtime.json` 和安装器入口不变。同步扩展 `publishing.gradle` 的源码集合与分发检查，保留 `reproducibility.gradle` 的校验。
- 新代码使用 `org.moddedmite.fishloader`，内置模块放在 `org.moddedmite.fishloader.builtin.<name>`。保留旧公开签名和 Loom 特判的 `ModResourcePack`、`Launch`、`MITEReleaseReader`、`MITEReleaseAccess` 路径。
- P3 的 named 开发启动需要配套 Fish Loom。`FishLoaderRemapper` 必须同时重映射主 Jar 中的 `net/xiaoyu233/fml/` 和 `org/moddedmite/fishloader/`，并更新映射缓存键，避免复用旧结果。嵌套 Jar 仍原样复制。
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

索引是构建生成的文件清单。以下示例对应 P5 的发布模块，路径相对索引所在目录。

```json
{
  "schema": 1,
  "modules": [
    "fish-config-ui/builtin.json",
    "fish-debug/builtin.json",
    "fish-fixes/builtin.json",
    "fish-handshake/builtin.json",
    "fish-id-extend/builtin.json",
    "fish-legacy/discovery.json",
    "fish-menu/builtin.json",
    "fish-mite/builtin.json",
    "fish-performance/builtin.json",
    "fish-resource/builtin.json",
    "fish-skin/builtin.json",
    "fish-terrain/builtin.json",
    "fish-video/builtin.json"
  ]
}
```

构建约定限定每个项目有且只有一份声明。目录名等于声明 ID，文件名由 kind 决定。拒绝绝对路径、空段、上级目录、未知字段、未知 schema 和缺失文件。装配产物缺少索引时报告分发错误。核心单测可显式传入空目录清单。

当前实现见 [BuiltinCatalog](../src/main/java/org/moddedmite/fishloader/builtin/BuiltinCatalog.java) 和 [BuiltinPlan](../src/main/java/org/moddedmite/fishloader/builtin/BuiltinPlan.java)。计划在配置初始化后读取一次渲染请求和预算开关，冻结本次启动的选择。渲染后端仍可能在创建窗口时回退。

1. 只从 Loader 所属发布物读取索引。打包时按 Loader 的 CodeSource 定位 Jar；目录运行由构建任务提供明确的生成资源根。不能通过全 classpath 枚举同名资源加载额外规则。测试直接注入目录或内存 catalog。
2. 校验 schema、ID、所有权、重复声明、文件路径、条件及依赖图。规则表、集合及嵌套值全部复制为不可变值。按启动实例传递给扫描任务，禁止用静态可变列表注册。现有直接构造 `ModDiscoverer` 的入口也必须委托同一默认计划工厂。
3. 按端、版本、渲染请求判断是否适用，再应用开关。首版复用 `-Dfabric.debug.disableModIds=fish-legacy,fish-video`，统一解析一次，普通 Mod 仍按现有规则过滤。调试开关只作用于当前启动。必需模块在适用端被显式关闭时，在扫描前给出错误。无匹配环境记为跳过。
4. 内置模块只可硬依赖平台和同包发布的内置 Mod。先检查缺失、禁用和循环，输出完整依赖链。按依赖在前、同层 ID 排序生成稳定计划。版本约束仍交给现有求解器。启用的内置 Mod 必须全部出现在求解结果中。第三方 Mod 可依赖启用的内置 Mod，不能依赖发现规则。
5. 每个声明记录 `active / disabled / wrong-side / unsupported-release / condition-false` 和原因。启动日志单列内置模块，报错包含 ID、声明路径、所在阶段和原因。加载失败时保留原异常，禁止悄悄换用旧实现或继续半初始化的启动。

## 4. 发现规则与 fish-legacy

[fish-legacy](../builtins/fish-legacy/discovery.json) 声明两个后备文件名、优先级和告警类别。[DiscoveryPolicy](../src/main/java/org/moddedmite/fishloader/builtin/DiscoveryPolicy.java) 固定主文件名，按本次启动的开关生成只读规则。所有格式继续使用 `ModMetadataParser` 和原有 v0/v1 解析器。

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
  "depends": {"fishloader": "*"},
  "legacyClasses": {"net.xiaoyu233.fml.video.VideoScreen": "knot"},
  "mixins": ["fish.video.mixins.json"],
  "entrypoints": {}
}
```

- `required` 控制能否在启动前关闭。已启用模块的 Mixin 错误语义由原 Mixin JSON 决定，保留 `required`、`defaultRequire`、priority 等原值。可选字段 `miteReleases` 缺省表示全部支持版本。端使用 `*`、`client`、`server`。入口首版只接受默认语言适配器的类名数组，按键复用现有调用机制。
- 模块需要额外条件时，只增加有测试的固定条件。例如 `fish-terrain` 选择 `terrainBudgetRequested`，其输入为客户端、预算开关为真且请求 auto 或 vulkan。自动回退后由现有后端运行时检查保证 OpenGL 不执行 Vulkan 专属操作。索引不支持任意表达式。
- 扩展 `BuiltinModMetadata.Builder` 和 [BuiltinMetadataWrapper](../src/main/java/net/fabricmc/loader/impl/discovery/BuiltinMetadataWrapper.java)，透传按端过滤的 Mixin、入口键和入口列表，把恒真的 `loadsInEnvironment` 改为按声明匹配。无声明时保持原来的空集合和通用端。继续用 `ModCandidate.createBuiltin`，不伪造普通或嵌套 Jar 候选。
- `BuiltinMods.create` 保留 fishloader、minecraft、mite，java 仍由发现器创建。只追加计划内的活动 Mod，复用 Loader 代码源。按现有 `ModResolver` 预选逻辑处理冲突。在外部候选扫描后、环境及禁用过滤前，检查所有外部候选的 ID 和 provides，包含嵌套候选。所有已登记的运行时内置 ID 在关闭或跨端时仍保留，冲突列出来源。发现规则 ID 也保留为开关名称，避免误关同名外部 Mod。发布前检查已有生态重名。
- `ModDiscoverer` 的通用禁用分支跳过已由计划处理的内置项。平台项不能被禁用。对内置项拒绝会改变锁定版本或必需依赖的覆盖，外部覆盖行为保持不变。关闭的模块不提供依赖，也不放入会触发旧 schema 依赖降级的环境禁用表。
- 计划顺序只约束内置模块间的显式顺序。按计划注册内置 Mixin，再按原顺序处理外部配置。入口注册保留外部相对顺序，内置入口按计划在前。依赖求解只执行一次。所有来源共用配置名归属表，重复时在注册前报告双方。若外部 Mod 要求特定注入顺序，应显式声明 Mixin priority。

## 6. 运行时边界与兼容契约

### 类加载、Mixin 与 AW

[LaunchClassBlocker](../src/main/java/net/xiaoyu233/fml/relaunch/LaunchClassBlocker.java) 当前将旧 FML 包交给父加载器。引入新实现时，将 `org.moddedmite.fishloader.` 下的核心类交给父加载器，为游戏实现子包配置 Knot 路由，例如 `org.moddedmite.fishloader.builtin.video.game.`。用生成的包清单代替逐类编辑白名单。类加载路由和模块是否启用是两个不同的判断。

| 所属加载器 | 可放置的代码 | 约束 |
| --- | --- | --- |
| 父加载器 | 计划、发现规则、元数据、配置门面、公共接口 | 不解析游戏类型，不引用任何模块实现类字面量 |
| Knot | 游戏入口、GUI、游戏工具、可调用的 Accessor 与 Invoker | 和已转换游戏类型共享类身份，禁止在 Mixin 就绪前初始化 |
| Mixin 服务 | 普通注入类的字节码 | 通过配置加载，不当普通入口类实例化 |

保留 RIC 的旧包白名单和已公开 Accessor 的类名。专服读取声明时只处理字符串，不加载视频 UI 或 LWJGL 类。主 Jar 已由 `LaunchDelegate` 加入 Knot，`FishLoader.freeze()` 继续跳过 builtin 代码源，避免重复注入。目录运行检查全部编译输出和资源根都已加入开发类路径。

必需模块 [fish-mite](../builtins/fish-mite/builtin.json) 首先注册 [fishloader.mixins.json](../builtins/fish-mite/src/main/resources/fishloader.mixins.json)，保留 7 个公开 Accessor 和 Invoker 的二进制名。核心不再声明 Mixin。公开的 `registerModloaderMixin` 兼容方法将同一配置交给 Mixin 按名去重。旧的 `InjectionConfig` 和 `PackageLoader` 仍供外部调用。构建时 [MixinOwnership](../src/builtinIndex/java/org/moddedmite/fishloader/builtin/MixinOwnership.java) 读取每个项目的类文件，对照该项目配置中的 `mixins`、`client` 和 `server` 清单，拒绝漏报、重报和跨项目引用。

首版 AW 继续使用 `fishmodloader.accesswidener`。只将强制启用的公共规则汇入该文件，禁止可选模块引入关闭后仍生效的专属扩权。若后续确需条件 AW，先让 Loom 和运行时基于同一规则集合完成双命名空间验证。

### 注册表、资源和联机

同一个内置模块在不同调用方的可见性不同。根据计划里的来源分类生成视图，禁止按 `fish-` 字符串前缀过滤第三方 Mod。

| 消费者 | 处理新增内置 Mod 的方式 |
| --- | --- |
| `hasMod`、`getModContainer`、`getModsMap`、求解器、启动日志 | 包含活动内置 Mod，每个 ID 仅一个容器，别名仅供查询 |
| `getModsJson`、`LoginPayload.local`、`getModsMapForLoginCheck`、`getModInfosForLoginCheck` | 排除新增内置 ID，保留原平台项、外部 Mod 及原有端过滤 |
| `ModResourceManager` | Loader 的共享根只枚举一次，外部包优先级不变 |
| 故障报告 | 按阶段列出全部声明、开关、跳过原因和生效的 Mixin 配置 |

[ModRegistry](../src/main/java/net/xiaoyu233/fml/ModRegistry.java) 的 `toJson()` 按求解顺序生成发包列表，`registerForLogin()` 另外登记适用于客户端的模组。握手模块从[只读快照](p11-builtin-boundaries.md#p11d-握手只读快照)获取校验列表，沿用旧 Map 副本的迭代顺序。保留 `FishModLoader` 签名及线上 `fishmodloader` 转换。用固定旧包样本验证字节和列表顺序，禁止只用新注册表反推期望结果。

与存档或线上协议相关的模块必须随 Loader 同版本且强制启用。允许独立开关的模块不得产生对端必需的新数据。将来若允许双方自由组合协议功能，要先引入能力协商。首版保持区块、NBT、ID 表、`fml_version` 及包布局原样。

共享 Jar 根的 `assets/` 只能放始终可用的公共资源。可选模块私有资源放在 `META-INF/fishloader/builtins/<id>/assets/`，由资源模块只挂载活动模块的子根，按计划顺序插入 Loader 公共包之后、外部 Mod 之前。启用前禁止向全局命名空间表写入。仅当资源目录存在时注册模块命名空间。

### 配置与公共 API

- `ModConfig`、`ConfigRegistry` 和兼容字段参与启动及 `ModInitializer` 公共签名，先作为共享库维护。只迁出编辑器与游戏命令。保持旧配置键、文件名、默认值、迁移顺序，配置值只有一个持有者。
- `VideoOption.initialize()` 在后端选择前读配置并迁移旧帧率上限，留在启动组件。`fish-video` 首批仅接管设置页面。关闭页面后已保存帧率继续生效，可编辑配置文件。客户端帧率注入由 `fish-performance` 提供。
- 保留 `FishLoader`、`FishModLoader`、旧 `IdUtil`、`ModResourceManager` 等公开签名。对旧方法和静态字段做二进制链接测试。需要游戏类型的旧实现可保留原包名、仅改变源码归属。共享状态不可在两个加载器中各初始化一份。

## 7. 迁移清单

以下是目标归属。每一行可以先形成源码边界，只有独立的适用条件、依赖或开关才需要新的 Mod ID。

| 当前代码 | 目标 | 首次迁移限制 |
| --- | --- | --- |
| 元数据后备名、旧文件告警 | fish-legacy | 默认开，覆盖所有发现入口 |
| video、terrain | fish-video、fish-terrain | 分别按客户端和预算请求筛选 |
| entrypoint、必要 MITE 启动适配 | fish-mite | 必需，保证 main 与对应端入口各一次 |
| network、LoginPayload、LoginModCheck | fish-handshake | 必需，包读写和校验同批迁移 |
| id_extend、MultiBlockChanges、save_version | fish-id-extend | 必需，将区块存储和网络编解码一起迁移 |
| reload/utils/id、IdUtil | fish-id-extend 内的 ID 分配库 | 保留配置路径和旧门面，与存储一起强制启用 |
| 资源包、语言、资源校验 Mixin | fish-resource | 客户端必需，保留 languageReload 入口 |
| ConfigEditor、ClientPlayerMixin | fish-config-ui | 客户端，配置读取能力独立可用 |
| 皮肤下载、皮肤 Accessor | fish-skin | 客户端，关闭时不启动下载 |
| 修复、优化、主菜单 | fish-fixes、fish-performance、fish-menu | 按共同目标类复核覆盖顺序，先拆主菜单纹理复用与版本显示 |
| DebugAttackTrans、MinecraftTrans、LogTransform | fish-debug | 启动日志、类导出和 profiler 仍由启动组件管理 |
| 旧 Accessor、EnumExtends | 由调用模块持有，公共桥保留 | 枚举收尾仍在 preLaunch 之后，核对 RIC 调用方 |
| SDL3、LWJGL3、Vulkan、映射 | 独立启动组件 | 保留客户端 classifier 和专服隔离 |

## 8. 分批交付与验收

每批保持可发布。先记录同一版本、相同游戏输入下的启动日志、两端 Mixin 目标、登录字节、资源顺序和存档回读结果。变更预期只允许增加声明中列出的差异。比较产物时排除非确定的时间、临时路径和耗时字段。

| 批次 | 最小提交范围 | 放行条件 |
| --- | --- | --- |
| P0 基线 | 增加固定登录样本、类身份、目标清单和发现矩阵 | 旧实现先通过，能检测删掉一个 Mixin 或多发一个内置 ID |
| P1 发现 | Gradle 索引、只读规则、fish-legacy、三个发现入口 | 默认结果与告警一致，禁用后只读主文件，跳过旧格式目录里的子 Jar，同 JVM 多次不同计划互不污染 |
| P2 运行时 | 计划、元数据透传、注册表视图、包路由、测试专用 Mod | 两端入口各一次，依赖冲突和失效声明可诊断，无额外登录项和资源包 |
| P3 客户端 | 移交视频和地形配置，删掉 MixinBootstrapper 中两个业务分支 | 客户端、专服、OpenGL、Vulkan、自动回退、单独禁用均有断言 |
| P4 适配层 | 显式 Mixin 归属、fish-mite、资源和配置 UI | 目录与 Jar 结果相同，RIC 有无均可启动，旧 Mod 可链接 |
| P5 功能 | 皮肤、修复、优化、调试，最后迁移握手与 ID 存储 | 每个批次做双端回归，旧档副本保存并重进，跨区块扩展 ID 一致 |
| P6 收口 | 核心独立编译、删除剩余业务扫描和临时反向引用 | 核心卸掉游戏编译依赖后通过编译，装配和 Loom named 启动通过 |
| [P7 配置](p7-builtin-config.md) | 声明模块设置、独立视频设置、保留旧字段 | 禁用后保留配置、重载同步、启动诊断独立、帧率迁移失败不丢旧值 |
| [P8 公共库与兼容门面](p8-loader-api.md) | 独立编译配置库、公共 API 和旧版门面 | 新入口脱离核心编译，旧 Mod 无需重编译，关闭旧格式发现后兼容类仍可用 |
| [P9 启动组件](p9-startup.md) | 映射与缓存、LWJGL 转换、启动诊断 | 三个组件脱离核心编译，冷启动与缓存命中报告、双端映射、渲染和类导出通过回归 |
| [P10 测试基础设施](../tests/README.md) | 按职责组织测试与探针，共用 Jar 构造工具，单元测试跟随模块 | 回归基线包含各模块测试，双端游戏类路径和发行物均隔离测试依赖 |

### P0 回归基线

用 JDK 25 运行 `bash gradlew checkBuiltinBaseline`，也可用 `check` 一并执行兼容性检查。三个 Gradle JVM 测试套件使用 JUnit Jupiter，配置见 [testing.gradle](../gradle/testing.gradle)。

- `test` 运行根工程及各模块的单元测试。根工程 `src/test/java` 保留内置模块组装、元数据和类加载检查。配置值、映射、图形库检测和登录匹配分别由 `:config`、`:mapping`、`:lwjgl-transform`、`:builtins:fish-handshake` 验证。目录和任务见[测试说明](../tests/README.md)。
- `integrationTest` 在 `tests/integration/java` 中直接使用打包后的 Loader，验证发现、存储和映射缓存。保留原包的 [DiscoveryProbe](../tests/integration/java/net/xiaoyu233/fml/DiscoveryProbe.java) 访问包内实现，避免为测试扩大公共 API。
- `launchTest` 在 `tests/launch/java` 中为每个场景启动独立 JVM。子进程只加载游戏侧依赖与 `tests/probes` 中所需的探针。默认双端使用生命周期测试 Mod，注册测试跳过。另跑 `bash gradlew launchTest -PricJar=/path/to/ric.jar` 验证 RIC 双端启动与注册。

使用 `--tests` 按类或方法筛选。旧的 `smokeDiscovery`、`smokeClient`、`checkMixins` 等命令复用同一组测试。报告位于 `build/reports/tests/<任务名>/index.html` 和 `build/test-results/<任务名>/`。

| 检查 | 固定预期 |
| --- | --- |
| [DiscoveryTest](../tests/integration/java/org/moddedmite/fishloader/DiscoveryTest.java) | 显式目录、普通 Jar、分组 classpath、嵌套 Jar 各测三种胜出文件的有效和损坏输入，共 24 例。校验旧别名依赖、迁移告警、父路径和错误文件名。 |
| [Mixin 清单](../tests/probes/resources/org/moddedmite/fishloader/smoke/mixins.tsv) | P0 记录 77 对注入关系。P5 把主菜单拆成两对，清单共有 78 对，根据端和模块启停筛选。核对编译目录与 Jar、字节码声明、实际应用及 Accessor 代理。报告位于 `build/reports/mixins/`。变更清单要逐项审查，不从当前扫描结果自动更新。 |
| [LaunchProbe](../tests/probes/java/smoke/LaunchProbe.java) | 两端的门面、配置和协议接口共享父加载器身份。游戏类型、Accessor、游戏实现使用 Knot。旧 `net.xiaoyu233.fml.util.IdUtil` 由 RIC 提供。 |
| [LoginProbe](../tests/probes/java/smoke/LoginProbe.java) | 独立列出登录校验 ID、JSON 顺序、旧线上 ID 及包字段，逐字节比较并验证客户端专用 Mod 的两种策略。仅 Loader、Java 和外部 RIC 的版本随输入变化。 |
| [ResourceProbe](../tests/probes/java/smoke/ResourceProbe.java) | 每次重载先挂默认包，再依次挂载 fishloader、test_assets、test_override，玩家包最后覆盖。 |
| [SaveBaseline](../tests/probes/java/org/moddedmite/fishloader/smoke/SaveBaseline.java) | 在内存中压缩并回读世界元数据。新档及缺少 `fml_version` 的旧档写入 1，已有非默认值保持原样。完整世界重进见 P5 的桌面验证。 |

### P1 发现规则

在 [settings.gradle](../settings.gradle) 登记 `:builtins:<id>`，在 `builtins/<id>/` 下放置唯一的 `discovery.json`。[builtins.gradle](../gradle/builtins.gradle) 按项目名排序，运行 `generateBuiltinIndex` 生成索引。生成器和运行时共用 [BuiltinCatalog](../src/main/java/org/moddedmite/fishloader/builtin/BuiltinCatalog.java) 校验声明。生成器只参与构建。运行 `bash gradlew checkBuiltinIndex` 可以核对普通 Jar 和发布 Jar 中所有内置文件的路径、数量和内容。

打包运行只读取 Loader 自身代码源。使用分离的类目录和资源目录时，在 JVM 参数中指定 `-Dfishloader.builtinResources=/path/to/build/resources/main`。资源根应包含 `META-INF/fishloader/builtins/index.json`。Gradle 的 `test` 任务自动设置该路径。目录或 Jar 缺少索引时启动失败。

`ModDiscovery.resolve` 每次生成一份规则，按实例传给发现器和扫描任务。运行 `bash gradlew runServer -Dfabric.debug.disableModIds=fish-legacy` 可临时停用两种后备格式，客户端同理。日志中显示 `Builtin discovery fish-legacy: disabled`。该规则不注册 Mod 容器，不改动别名、登录协议、AW 和游戏代码。

`DiscoveryTest.disablesFallbacks` 对四类来源分别检查三种文件的正常和损坏输入。`isolatesSuccessivePlansAndPrivateJars` 验证同一 JVM 中切换开关、旧目录和旧 Jar 的子项隔离，以及普通 Mod 禁用逻辑。另有测试覆盖外部同名索引、声明冲突、缺失索引和目录运行。

### P2 可执行内置 Mod

[fish-probe](../tests/mods/builtins/fish-probe/builtin.json) 通过 `depends` 直接引用 [fish-probe-support](../tests/mods/builtins/fish-probe-support/builtin.json) 的 `src/api/java` 导出。两个示例在 `:builtinTests` 下分别编译，只有 `builtinTestJar` 将它们与发布 Jar 合并到 `build/builtinTests/loader-with-builtins.jar`。普通 Jar 和发布 Jar 都检查测试文件泄漏。测试模块启停不需要安装 RIC。接口包名、可见范围和验证命令见 [P11 编译边界](p11-builtin-boundaries.md)。

接入正式模块时，在 `settings.gradle` 登记 `:builtins:<id>`，在 `builtins/<id>/` 放置 `builtin.json`、Java 源码和声明列出的 Mixin 配置。声明按第 5 节填写。包名以 `org.moddedmite.fishloader.builtin.<name>` 开头，`<name>` 取 ID 去掉开头的 `fish-` 后将连字符替换成下划线。入口类位于该包的 `game.` 子包，随同其他游戏侧实现交给 Knot。构建检查类归属、入口类文件、Mixin 配置和依赖图。Mixin 配置放在 `src/main/resources/`，私有资源按 P4 约定单独存放。

启动时先按端、版本和开关确定活动模块，再按依赖深度和 ID 排序。所有内置 ID 在关闭和跨端时仍保留。解析外部元数据时校验 ID 和别名，预选阶段校验已选中模块之间的版本约束。入口和 Mixin 采用计划顺序，登录数据保留原求解顺序并过滤新增内置容器。客户端只枚举一次 Loader 共享资源根。

- `bash gradlew test --tests BuiltinPlanTest` 检查依赖、条件、保留名称、版本、覆盖和元数据透传。
- `bash gradlew integrationTest --tests DiscoveryTest` 检查嵌套别名冲突及 Mixin 配置重名诊断。
- `bash gradlew launchTest --tests BuiltinLaunchTest` 分别在客户端和专服执行启用、禁用两种场景。启用时外部测试 Mod 硬依赖 `fish-probe`，验证三个生命周期回调各一次、Knot 类身份和实际注入结果。禁用时验证入口、容器和注入都消失。四个场景都对照原始登录包和资源顺序。

### P3 客户端模块

| 模块 | 启用条件 | 禁用效果 |
| --- | --- | --- |
| [fish-video](../builtins/fish-video/builtin.json) | 默认在客户端启用 | 恢复原视频设置页面。启动配置、帧率上限和共享翻译仍由 Loader 提供 |
| [fish-terrain](../builtins/fish-terrain/builtin.json) | 客户端请求 `auto` 或 `vulkan`，且 `fish.vulkan.terrainBudget=true` | 不注入地形预算逻辑 |

两个模块分别拥有自己的 Mixin 配置，按启动计划注册。自动回退到 OpenGL 时，已注册的地形注入通过 `Display.isVulkan()` 走原逻辑。可通过 `-Dfabric.debug.disableModIds=fish-video,fish-terrain` 同时禁用，或只列出其中一个 ID。专服跳过两者。两者都不增加登录条目或资源包。

为兼容已编译的调用方，`net.xiaoyu233.fml.video.VideoScreen` 和 `net.xiaoyu233.fml.terrain.TerrainBudget` 及其内部类保留原名，源码随模块编译。构建按所属项目对这些类族放行旧包名，待允许破坏二进制兼容时再迁移。新 Mixin 均在各自的 `org.moddedmite.fishloader.builtin.<name>.game.mixin` 下。

`bash gradlew launchTest --tests MixinTest` 覆盖客户端、专服、自动模式开启预算、OpenGL、Vulkan、单独关闭视频、地形或配置界面，同时关闭视频与地形，以及 P5 的各项独立开关。各场景的注入清单在 `build/reports/mixins/`。桌面验证运行 `bash gradlew testVulkanVideo testFallbackVideo`，同时覆盖 OpenGL 和 Vulkan 不可用时的回退。

### P4 游戏入口、资源与配置界面

| 模块 | 适用端 | 归属和验证 |
| --- | --- | --- |
| [fish-mite](../builtins/fish-mite/builtin.json) | 双端必需 | 按端向游戏主方法注入启动入口。`ModEntrypoints` 继续管理生命周期并防止重复调用 |
| [fish-resource](../builtins/fish-resource/builtin.json) | 客户端必需 | 管理资源包、语言重载和 MITE 资源校验。保留 `languageReload` 和旧资源包优先级 |
| [fish-config-ui](../builtins/fish-config-ui/builtin.json) | 客户端可选 | 用 `-Dfabric.debug.disableModIds=fish-config-ui` 关闭客户端对 `/configs edit` 和 `/configs reload` 的拦截。Mod 配置仍会加载 |

资源和编辑器模块依赖 `fish-mite`。在适用端关闭必需模块会在扫描外部 Mod 前失败。为兼容旧调用方，`ModResourcePack`、`LanguageLoader`、`ConfigEditor` 及内部类保留原包名。共享配置和 `ModResourceManager` 由父加载器持有，游戏资源实现由 Knot 加载。

模块可将游戏资源放在 `src/main/assets/<namespace>/`。根工程将其放入模块声明旁的 `assets/`。只有已启用且带资源的模块会挂载私有包。[测试资源](../tests/mods/builtins/fish-probe/src/main/assets/fish-probe/marker.txt) 在 `BuiltinLaunchTest` 中验证启停、包顺序及文件内容，普通发布物不包含它。

运行 `bash gradlew checkMixins smokeResources`，在打包与目录启动中分别加载分离的游戏类和资源，逐字节比较两端注入报告。目录模式由 Gradle 设置 `fishloader.builtinResources`，索引、AW 和共享资源均从生成的资源目录读取。通过 `fabric.systemLibraries` 将各模块的类目录加入父加载器可见范围，确保握手接口只有一个类身份。打包模式始终使用 Loader 自身的 Jar。

### P5 功能、握手与存档

| 模块 | 适用端 | 边界 |
| --- | --- | --- |
| [fish-skin](../builtins/fish-skin/builtin.json) | 客户端可选 | 皮肤下载线程与旧 Accessor 一起启停。关闭后保留游戏原始下载逻辑 |
| [fish-menu](../builtins/fish-menu/builtin.json) | 客户端可选 | 仅显示主菜单版本号 |
| [fish-performance](../builtins/fish-performance/builtin.json) | 双端可选 | 保持区块哈希和查找函数一致。纹理复用与帧率控制只注入客户端 |
| [fish-fixes](../builtins/fish-fixes/builtin.json) | 双端可选 | 游戏修复与客户端界面修复分组注册 |
| [fish-debug](../builtins/fish-debug/builtin.json) | 双端可选 | 游戏日志、开发模式和攻击诊断。启动期日志及类导出仍在 Loader |
| [fish-handshake](../builtins/fish-handshake/builtin.json) | 双端必需 | 登录签名、字符串读取、模组列表与版本校验。保留旧包名和线上的 `fishmodloader` |
| [fish-id-extend](../builtins/fish-id-extend/builtin.json) | 双端必需 | ID 分配、NBT、区块与方块更新包、`fml_version` 一起迁移。客户端解码器和渲染注入只在客户端生效 |

P5 结束时核心配置只保留 7 个公开 Accessor 或 Invoker。启用全部可选功能和地形预算时，客户端应用 77 项，默认专服应用 52 项。客户端手持物品渲染的两个注入使用可重映射的方法引用限定查找范围。named 和 intermediary 下都应命中一次。

`bash gradlew testOpenGLWorld testVulkanWorld -PworldFixture=/path/to/save -PextendedIds` 分别复制测试世界，在区块边界两侧写入 513 和 770，检查客户端收到的更新。切换维度并保存退出，重启集成服务端，在写入新方块之前读取原区块，并核对客户端重进后的结果。仅测试 Mod 注册这两个方块，测试产物保存在 `build/world/` 下。性能基准不启用此选项。

### P6 核心独立编译

`bash gradlew :loader:compileJava` 只需要共享配置库、公共 API、启动组件、bootstrap、版本类和锁定的 shaded 依赖。`checkLoaderCore` 同时检查额外的编译依赖以及传递依赖中的游戏和图形类，已接入 `check`。游戏 Jar、LWJGL 2 签名、JInput 和 FastUtil 由 `gameCompile` 提供给内置模块及启动探针。生成索引时对核心按空 Mixin 清单校验。

需要保留旧二进制名的模块在 `builtin.json` 的可选字段 `legacyClasses` 中逐个声明顶层类。`parent` 保留父加载器身份，`knot` 放行该类和它的内部类。计划从全部声明计算加载路径，模块开关只影响运行时激活。构建会拒绝未声明的旧类、缺少对应字节码的声明和跨模块重复归属。

`fish-mite` 在内部入口 `fishloader:finishTransformers` 调用 `EnumExtends.buildEnumExtending()`。该入口只执行内置提供者，位于全部 `preLaunch` 回调返回后和 ASM 转换器构建前。[LoaderProbe](../tests/probes/java/smoke/LoaderProbe.java) 在外部 Mod 的 `preLaunch` 添加枚举值，双端启动时从转换后的游戏枚举读回。测试还声明一个同名外部入口，确保它不会被加载。

### P8a 公共配置库

`bash gradlew :config:test` 在无核心类、无内置索引的环境中运行。新老注册入口共享父加载器中的注册表。`bash gradlew launchTest --tests BuiltinLaunchTest.firstConfigAccess` 覆盖外部配置先注册、旧入口重复注册和批量重载。

### P8b 公共 API

`bash gradlew :loader-api:test compileApiProbeJava` 验证版本、默认适配器和 API 消费方编译。[ApiProbe](../tests/compatibility/api/java/smoke/ApiProbe.java) 仅依赖 `:loader-api` 及其公开依赖。`BuiltinLaunchTest.lifecycle` 将同一份字节码加入外部测试 Mod，在双端检查配置回调、别名与映射查询。

### P8c 旧版兼容门面

`bash gradlew checkLoaderCore --rerun-tasks` 不会编译 `:loader-compat`。内置模块和索引生成器的编译类路径都排除该工程。装配时将旧类加入主 Jar 和目录启动类路径。`bash gradlew smokeJarServer` 使用三种描述文件分别启动同一份 Mod，验证关闭 `fish-legacy` 时新格式 Mod 仍能调用旧接口。

### 验证入口

下列是仓库已有任务，按迁移批次选择，新增断言需跟随对应实现提交。

```sh
bash gradlew checkLoaderCore --rerun-tasks
bash gradlew check
bash gradlew checkBuiltinIndex
bash gradlew integrationTest --tests DiscoveryTest.rejectsBrokenWinner
bash gradlew integrationTest --tests DiscoveryTest.disablesFallbacks
bash gradlew launchTest --tests MixinTest.server
bash gradlew checkRendererModes smokeAutoRenderer smokeVulkanMenu
bash gradlew checkLaunchClasspath checkDistribution checkPublication checkFishLoaderRuntimeMetadata
bash gradlew checkReproducibility
```

- 桌面验证使用 `testVulkanVideo`、`testFallbackVideo` 和世界测试。外部 Fish Loom 示例要分别验证 named 开发和 intermediary 发布路径。没有相应游戏版本、RIC 或图形环境时单列未测项。
- 新增构建检查覆盖索引和输出一致性、资源路径冲突、核心反向引用、未知条件、ID 与 provides 冲突、循环依赖、必需模块禁用和相同优先级。用测试专用声明证明加载器不会执行外部 Jar 提供的早期规则。
- 更新 `MixinProbe` 和 `LaunchProbe`，用独立字节码清单核对实际应用目标，检查禁用模块无残留注入，保留对 Accessor 代理的验证。更新 `LoginProbe` 覆盖允许和禁止客户端 Mod 两种情况。验证不同端启用不同客户端内置项时能正常联机。
- 回退以批次为单位。可选模块可用启动开关诊断，但关闭模块不会恢复已删除的实现。若迁移破坏兼容，回退该批的声明、源码归属和注册删除，使用上一个完整发布物重测。存档回归始终用副本，禁止同时启用新旧两套注入。
