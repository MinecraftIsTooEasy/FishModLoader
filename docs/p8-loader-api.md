# P8 公共库与兼容门面设计

P8a、P8b、P8c 均已完成。P6 让核心脱离游戏编译，P7 让模块声明自己的设置。P8 让一个只用初始化、配置和 Mod 查询的入口，**在编译类路径上没有 Loader 实现、游戏和内置模块时也能通过编译**。同一份入口字节码随后在正式 Loader 上运行，已编译的旧 Mod 继续使用原有类和方法。

## 边界

箭头表示项目编译依赖。图中省略第三方库和现有 bootstrap。

```text
:config
:loader-api     → :config
:loader         → :loader-api + :config
:loader-compat  → :loader + :loader-api + :config

根工程装配四个项目、bootstrap、共享资源和内置模块。
```

| 工程与源码目录 | 职责 | 依赖限制 |
| --- | --- | --- |
| `:config` · `src/config/java` | 配置定义、编解码、文件读写、注册与重载，保留原有配置类型 | 只引入实际使用的基础库，不读内置索引，不初始化 Loader |
| `:loader-api` · `src/loader-api/java` | 初始化接口、环境、版本、元数据、入口、映射查询接口和 Fish 只读查询 | 允许配置类型。不能引用启动器、发现器、Knot 或 Mixin |
| `:loader` · `src/main/java` | 启动、发现、求解、变换、生命周期、共享运行状态和启动配置 | 独立编译时没有兼容工程、游戏、图形库或内置 Mod |
| `:loader-compat` · `src/loader-compat/java` | `FishModLoader`、`Configs`、`AbstractMod`、`InjectionConfig` 和旧扫描工具 `PackageLoader` | 只转发或实现旧契约。核心不回调这里，也不在这里创建第二份状态 |

三个新增工程均随 Loader 常驻父加载器，无 Mod ID、入口和开关。保留原有二进制类名和包内访问关系。新代码用 `org.moddedmite.fishloader`。仍发布同一坐标、主 Jar、源码和现有 LWJGL3 产物，不新增安装步骤或 Maven 依赖。先用工程隔离验证边界，独立发布留待有实际消费者需求时再决定。

## P8a 配置库（已完成）

[ModConfig.register()](../src/config/java/net/xiaoyu233/fml/config/ModConfig.java) 和 [FishLoader.addConfigRegistry()](../src/main/java/net/xiaoyu233/fml/FishLoader.java) 都使用 [ConfigRegistries](../src/config/java/org/moddedmite/fishloader/config/ConfigRegistries.java) 中的同一份注册表。相同注册重复调用时列表只出现一次，`register()` 仍立即加载。不同配置定义指向同一个规范化路径时保持报错。取得快照后再执行重载回调。

- 连同 `ModConfig` 迁出 `ConfigValue`、`ValueCodec`、`ConfigLoadResult`、`ConfigFile`、`ConfigRegistry`、旧配置树、编解码器和 `FieldReference`。`ConfigRegistry` 同时出现在旧初始化方法和配置编辑器中，必须随配置库提供。
- [ConfigRoot](../src/config/java/net/xiaoyu233/fml/config/ConfigRoot.java) 使用 `ModConfig.DIRECTORY` 和独立日志入口，移除对 `FishLoader.CONFIG_DIR` 与 `LOGGER` 的反向引用。把 `FileSystemUtil.replaceFile` 的原子替换逻辑下移，原方法委托调用，Jar 文件系统工具留在核心。
- `LoaderConfig`、`BuiltinSettings`、`VideoSettings`、`VideoOption` 和 `DumpStage` 留在核心。沿用 [P7](p7-builtin-config.md) 的定义、加载顺序、文件名与迁移规则。配置库不负责识别任何 Fish 业务键。

单独运行配置库测试时不提供 Loader 类和内置资源。覆盖先注册外部配置再访问 Loader、重复注册、路径冲突、重载回调、损坏文件和保存失败。组装后验证配置界面、旧字段和新接口观察到同一个值。

## P8b 公共 API（已完成）

[ModInitializer](../src/loader-api/java/net/fabricmc/api/ModInitializer.java) 的两个默认方法分别返回 `Optional<ModConfig>` 和 `Optional<ConfigRegistry>`。因此 API 公开依赖配置库。两种方法保持原签名，仍优先执行 `createModConfig()`，缺省时才调用 `createConfig()`。

将 `net.fabricmc.api`、`net.fabricmc.loader.api` 和 `LifecyclePhase` 迁入 API 工程。需要一并处理两处实现依赖。

1. `Version.parse`、版本区间和谓词在构建索引时就需要工作。随 API 编译现有纯 Java 版本实现，以及继承链上的旧 `SemanticVersionImpl` 和 `VersionParsingException`。保留包名，内部实现不列入推荐接口。独立测试不启动 Loader。
2. [DefaultLanguageAdapter](../src/loader-api/java/net/fabricmc/loader/impl/util/DefaultLanguageAdapter.java) 通过 [LoaderAccess](../src/loader-api/java/org/moddedmite/fishloader/api/internal/LoaderAccess.java) 取得游戏类加载器。保留 `LanguageAdapter.getDefault()` 的单例和现有反射逻辑。在 [Launch.launch](../src/main/java/net/xiaoyu233/fml/relaunch/Launch.java) 确定 Knot 后、任何 Mod 代码运行前，通过内部接口提供游戏类加载器。禁止回退到线程上下文加载器。验证类、静态字段和方法引用都从同一个 Knot 实例解析。

### 新入口能用什么

[org.moddedmite.fishloader.api.Loader](../src/loader-api/java/org/moddedmite/fishloader/api/Loader.java) 只提供已有使用场景需要的查询。示例入口以 `:loader-api` 及其公开依赖为唯一编译输入。

```java
public final class Example implements ModInitializer {
    private static final ModConfig CONFIG = ModConfig.create("example.json", 1);

    @Override
    public Optional<ModConfig> createModConfig() {
        return Optional.of(CONFIG);
    }

    @Override
    public void onInitialize() {
        Loader loader = Loader.getInstance();
        ModContainer self = loader.getModContainer("example").orElseThrow();
    }
}
```

首批接口提供 `getEnvironmentType()`、`isDevelopmentEnvironment()`、`getLifecyclePhase()`、`hasMod(id)`、`getModContainer(id)` 和 `getMappingResolver()`。`fish-resource` 通过新接口查询游戏容器。只有查询转发给核心，映射仍按需初始化。别名与主 ID 返回相同的 `ModContainer` 对象。

核心在确定启动端和 Knot 后一次绑定查询实现和默认适配器所需的类加载器。绑定接口放入 API 工程的内部包，父加载器统一持有。未绑定时允许版本解析、配置定义和获取默认适配器，调用运行时查询或创建入口时给出明确错误。拒绝用不同实例重绑。将新 API 包加入 [LaunchClassBlocker](../src/main/java/net/xiaoyu233/fml/relaunch/LaunchClassBlocker.java) 的父加载器规则，测试目录与 Jar 两种启动方式。

现有 `net.xiaoyu233.fml.FishLoader` 留在核心，保持可用。其公开方法中包含 `ModContainerImpl`、`ModCandidate.BuiltinMod`、Mixin、AW 和启动控制，这些签名整体搬入 API 会导致循环依赖。新查询接口不暴露这些类型，也不接管握手过滤和资源顺序。

## P8c 旧版门面（已完成）

[FishModLoader](../src/loader-compat/java/net/xiaoyu233/fml/FishModLoader.java) 和 [Configs](../src/loader-compat/java/net/xiaoyu233/fml/config/Configs.java) 只改变编译归属。保留字段描述符、嵌套类、方法、异常和原来的静态初始化语义。验证 `CONFIG_REGISTRY`、`FieldReference`、容器与日志对象身份，覆盖旧门面先访问的情况。旧 Mixin 构造与扫描辅助类一起迁移，保留外部调用能力。

`fish-legacy` 继续只决定是否依次尝试 `fml.mod.json` 和 `fabric.mod.json`。[LaunchTest.jarServer](../src/launchTest/java/org/moddedmite/fishloader/LaunchTest.java) 分别使用两种旧描述文件启动独立服务端，还会在关闭发现规则后使用 `fish.mod.json` 加载同一份字节码，验证旧门面和 `fishmodloader` 别名仍可用。`DiscoveryTest.disablesFallbacks` 覆盖关闭规则后只有旧描述文件的 Mod。P8 不调整旧 AW 头、登录协议、`modfixer` 或 RIC。

## 构建与验收

[loader.gradle](../gradle/loader.gradle) 分别配置父加载器各工程的编译依赖和装配输出。[builtins.gradle](../gradle/builtins.gradle) 将多个输出目录交给索引生成器逐个校验 Mixin，并对照两个 Jar 检测重复、缺失或内容不一致的类。构建索引只带核心、API、配置和必要基础库，不能依赖兼容门面或启动游戏。内置模块的默认编译类路径排除兼容工程。

同步更新目录模式的 `fabric.systemLibraries`、测试探针、Jar、shadowJar 和 [源码发布检查](../publishing.gradle)。每个类和源文件只装配一次。新目录在现有 `src/**` 可复现构建快照内。扩展 `checkLoaderCore` 逐项目校验实际编译类路径，不能通过根工程的总输出绕开依赖方向。

| 单独提交 | 最低验收 |
| --- | --- |
| P8a | `:config:test` 独立通过，存储回归、内置索引和 P7 首次访问测试通过 |
| P8b | `:loader-api:test` 独立通过。示例入口仅凭 API 及其公开依赖编译，同一份字节码在客户端和专服执行，校验配置先于初始化、查询结果和类身份 |
| P8c | `checkLoaderCore` 无需编译兼容工程。已有 4.0.1 二进制直接链接，新旧描述文件与发现开关交叉验证。正式包、源码、目录启动和 Loom named 双端通过 |

复用 Gradle JVM 测试套件，保留现有完整消费者示例。阶段结束运行 `build`、`checkPublication`、`checkLaunchClasspath` 和 `checkReproducibility`。启动组件分离和内置模块全面限制内部依赖留在后续阶段。
