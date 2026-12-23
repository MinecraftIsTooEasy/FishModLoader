# P7 内置模块配置归属

[BuiltinSettings](../src/main/java/org/moddedmite/fishloader/builtin/BuiltinSettings.java) 绑定主配置和兼容字段。[VideoSettings](../src/main/java/org/moddedmite/fishloader/config/VideoSettings.java) 集中定义视频配置，渲染选择和旧文件迁移仍由 `VideoOption` 执行。

**模块声明自己有哪些设置，父加载器只创建一份配置对象。** 玩家继续使用原来的两个文件。关闭可选模块只停止它的功能，已有设置仍可读、可编辑，重新启用后沿用原值。

## 先确定归属

| 定义归属 | 文件中的键 | 默认值 | 兼容字段或使用方 |
| --- | --- | --- | --- |
| `fish-fixes` | `Fix.TNTFix` | `true` | `LoaderConfig.TNT_FIX` |
| `fish-handshake` | `Server.allowClientMods` | `true` | `LoaderConfig.ALLOW_CLIENT_MODS` 和 `FishModLoader.isAllowsClientMods()` |
| `fish-debug` | `Debug.dev_env` | `true` | `LoaderConfig.DEV_ENV` |
| `fish-debug` | `Debug.print_entity_damage_info` | `true` | `LoaderConfig.PRINT_ENTITY_DAMAGE_INFO` |
| 客户端启动设置 | `fpsLimit` | `120` | `LoaderConfig.FPS_LIMIT`，视频界面、地形预算和帧率注入共享 |
| 客户端启动设置 | `preferVulkan`、`terrainBatch`、`terrainBudget`、`macPresenter` | 依次为 `true`、`false`、`false`、`false` | `VideoOption` 与渲染后端选择 |
| Loader 启动诊断 | `Debug.debug`、`Debug.profileStartup`、`Debug.printClassloadInfo`、`Debug.DumpClass.*` | 沿用现值 | 启动计时、Mixin、类加载和类导出 |

视频设置继续使用 `config/fish-video.json`，其他项继续使用 `config/fishmodloader.json`。两份文件版本均保持 1。即使关闭 `fish-debug`，启动诊断仍应工作。即使关闭 `fish-video`，后端选择与其他模块读取的帧率值仍应有效。

## 模块如何声明

在各模块现有的 `builtin.json` 增加可选的 `settings` 数组。下面是 `fish-fixes` 的局部示例。

```json
{
  "settings": [
    {
      "key": "Fix.TNTFix",
      "default": true,
      "comment": "修复TNT刷物品漏洞"
    }
  ]
}
```

第一批四项都是可即时更新的布尔值，直接用 `ValueCodec.BOOLEAN` 校验默认值。模块 ID 取自所属声明。文件、版本和分组注释由共享配置维护。声明不接受文件路径、回调、类名、脚本或外部 Mod 提交的配置片段。外部 Mod 继续使用 `ModConfig`。

扩展 [BuiltinModule](../src/main/java/org/moddedmite/fishloader/builtin/BuiltinModule.java) 和 [BuiltinCatalog](../src/main/java/org/moddedmite/fishloader/builtin/BuiltinCatalog.java) 的纯数据解析。生成索引和运行时使用同一套验证。校验覆盖全部声明，包括被禁用或不匹配当前端的模块。

- 拒绝空路径段、保留名、未知字段、非布尔默认值、重复键以及 `A` 与 `A.B` 这类叶子和分组冲突。复用 `ModConfig` 的路径规则。
- 允许模块与核心共用 `Debug` 分组。禁止覆盖已有核心项或占用 `Debug.DumpClass` 子树。兼容字段对应的键必须存在且归属正确。冲突信息包含文件、键和双方所有者。
- 构建时在内存中组装完整配置树，检查与启动项的冲突，不读写玩家配置。对缺少必要声明的发布物直接报错，避免默默生成另一套默认值。

## 初始化与兼容

[FishLoader.CONFIG_REGISTRY](../src/main/java/net/xiaoyu233/fml/FishLoader.java) 在类初始化期间就会访问 [LoaderConfig](../src/main/java/net/xiaoyu233/fml/config/LoaderConfig.java)。客户端还会在 `FishLoader.setup()` 之前执行 [VideoOption.initialize()](../src/main/java/net/xiaoyu233/fml/config/VideoOption.java)。等到 `preLaunch` 或 `main` 再定义设置会错过首次读取。

1. **组装定义。** 首次访问配置时，从 Loader 自身代码源读取内置声明。目录模式沿用 `fishloader.builtinResources`。只解析不可变数据，不求解依赖，不查询当前端或渲染状态，不加载模块实现，也不访问玩家文件。
2. **绑定旧字段。** 在父加载器中用同一个 `ModConfig` 定义主配置。保留旧项的插入顺序，四个旧字段在原位置按所有者和键绑定，默认值与注释取自声明。其余新增项按模块 ID 和声明顺序追加。每个键只调用一次 `define`。绑定逻辑接收配置对象和声明作为参数，不反向调用 `FishLoader`，避免静态初始化循环。
3. **客户端读取视频设置。** 将视频文件与帧率定义放入独立的启动设置类，保留 `LoaderConfig.FPS_LIMIT` 引用。该类的初始化不访问 `LoaderConfig` 或 `VideoOption.values()`。仍由 `VideoOption.initialize()` 迁移旧键、加载设置并处理 JVM 覆盖，然后选择后端。专服不读写视频文件。
4. **加载主配置并生成计划。** 保留 `FishLoader.loadConfig()` 的注册与读取时机。配置准备好后再计算 `BuiltinPlan`。允许复用解析后的声明，每次启动重新计算端、禁用列表和渲染条件。禁用模块仍保留配置定义，入口、Mixin 与资源按原计划过滤。
5. **运行与重载。** 各模块通过自己的配置访问类持有共享的 `ConfigValue<Boolean>`，游戏逻辑按需调用 `get()`。按键查询只发生在绑定阶段。保留 `Configs.*` 对同一条目中 `FieldReference` 的引用，禁止缓存布尔值副本。主文件只注册一次，视频文件仍由专用页面保存。

新代码放在 `org.moddedmite.fishloader` 下。共享绑定逻辑归核心，模块访问类位于对应的 `builtin.<name>` 父加载器包内，不依赖游戏类型。核心只保留旧字段绑定和通用查询能力。引入一个无历史兼容要求的新布尔项时，应只需更改所属模块及其测试。

[fish-fixes](../builtins/fish-fixes/builtin.json) 通过 [FixSettings](../builtins/fish-fixes/src/main/java/org/moddedmite/fishloader/builtin/fixes/FixSettings.java) 读取 TNT 配置。

```java
public final class FixSettings {
    private static final ConfigValue<Boolean> TNT =
            BuiltinSettings.flag("fish-fixes", "Fix.TNTFix");

    public static boolean fixTnt() {
        return TNT.get();
    }
}
```

`flag` 只查询已绑定的条目，所有者不匹配或键不存在时报告错误。若模块先访问 `flag`，由查询触发主配置定义初始化。定义阶段直接绑定到当前实例，禁止调用静态查询方法 `flag`。验收时断言查询返回的对象与 `LoaderConfig.TNT_FIX` 相同，并通过 `Configs.Fix.TNTFix.set(false)` 验证旧接口写入后 `fixTnt()` 立即可见。

## 交付顺序

每批单独提交。针对配置的回归可用 `bash gradlew test smokeStorage launchTest --tests BuiltinLaunchTest`，完整验收还需运行双端启动和桌面测试。

| 批次 | 改动 | 验收 |
| --- | --- | --- |
| P7a | 增加配置声明、验证和共享绑定，先迁移 `fish-fixes` | 拒绝错误声明。启停模块和重载均保留自定义 TNT 值。旧 `TNTFix`、`TNT_FIX` 与新读取路径同步 |
| P7b | 迁移握手与游戏调试设置 | 服务端开关影响登录校验。关闭 `fish-debug` 后启动日志与类导出开关仍生效。旧 `DEVENV` 与 `DEV_ENV` 共享状态 |
| P7c | 收拢视频启动设置，完成双端兼容回归 | 旧 `Client.fpsLimit` 只在目标写入或校验成功后移除。已存在的新值优先。验证 JVM 覆盖、关闭视频界面、重启生效和专服无视频文件 |

复用 Gradle JVM 测试套件。单元测试覆盖声明冲突与无磁盘组装，`integrationTest` 扩展 [StorageTest](../src/integrationTest/java/org/moddedmite/fishloader/StorageTest.java) 覆盖未知字段保留、损坏文件、较新版本防覆盖、重复注册和保存失败后的内存值。启动测试分别以 `Configs`、`LoaderConfig` 和 `FishLoader` 为首次访问点，在独立 JVM 验证初始化顺序。测试专用模块增加一个无旧字段的新键，确认无需改动核心且正式产物不含该键。

完成条件包括 `checkLoaderCore` 独立编译、`check`、`checkPublication`、目录与 Jar 启动、Loom named 双端、旧版 Mod 链接和视频回退测试。保持现有通用任务名。RIC、配置库独立发布和按模块拆分磁盘文件不在本阶段范围内。
