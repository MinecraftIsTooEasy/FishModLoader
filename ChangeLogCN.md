# FishLoader

### v4.0.3-SNAPSHOT（开发中）

* 恢复旧版资源域和配置字段的别名，旧字段与现有配置共享状态。
* 恢复 AbstractMod、SystemProperties、ModRemapper 等历史类型。仅恢复旧声明不会自动发现缺少模组元数据的模组。
* RIC 1.7.0 提供旧版 Utils、Translations、事件 getter、注册方法和访问器。已发布的 FishLoader 4.0.2 也可以加载这部分 RIC 接口。

### v4.0.2

* 游戏内容 API 和事件 API 已迁移到 RustedIronCore 1.7.0，原包名不变。使用这些 API 的模组需要添加 RIC 编译依赖，并在 `fish.mod.json` 的 `depends` 中声明 `"rusted_iron_core": ">=1.7.0"`。
* 加载器可以独立启动。安装 RIC 后由 RIC 提供物品、方块、实体、配方等注册事件及相关 Mixin。

### v4.0.1

适用于 **MITE 196**，需要 **Java 25**。沿用 4.0.0 的配置文件、存档格式和联机登录协议。

* 客户端默认使用 **LWJGL 3.4.3 和 SDL3**。直接运行 `bash gradlew runClient` 即可，旧命令 `runClientLwjgl3` 仍可用。独立服务端无需安装图形库和原生库。
* 使用第三方启动器时，请移除 LWJGL 2、JInput 及其原生库，添加同版本的 `fishloader-4.0.1-lwjgl3.jar`、运行时清单中的 LWJGL 3 模块及对应平台的原生库。旧的 `-Dfish.lwjgl3=true` 参数可以省略。直接调用 LWJGL 2 API 的模组需要适配。
* 支持 Fish Loom 的 Yarn 开发环境。新增 `FishLoader.getRuntimeNamespace()` 和 `FishLoader.getMappingResolver()`。正式模组继续使用 MCP 名称，玩家无需安装 Yarn。
* 正式环境同时支持 `intermediary` 格式的 Access Widener 和旧版标记为 `named` 的 MCP 规则。新项目可通过 `fish.mod.json` 声明访问规则。
* 修复 Yarn 环境下的 OpenGL 类定位、独立服务端初始化客户端静态字段以及与 RustedIronCore 内置 Glacier 的物品攻击距离注入冲突。
* 在主包中提供 `META-INF/fishloader/runtime.json`，供开发工具和启动器读取版本、双端入口、运行库及原生库清单。

---

### v4.0.0

FishModLoader 更名为 **FishLoader**。本版适用于 **MITE 196**，客户端和服务端均需 **Java 25 或更高版本**。原有配置文件名和联机登录协议保持不变。
* 新增可选的 **LWJGL 3 实验客户端**，可在搭载 Apple 芯片的 Mac 上原生运行，画面和截图均支持 Retina 分辨率。
* 优化启动流程，重复启动时复用 `.fish/` 下的缓存。加载内嵌模组时不再向 `mods/` 写入额外文件。
* 修复打开语言列表时可能发生的崩溃，以及使用中文资源包时生成工具攻击距离参考表可能失败的问题。
* 修复联机时部分方块在批量更新后显示错误的问题。模组替换或删除合成配方后，物品的配方列表也会同步更新。
* 模组可自动分配并保存方块、物品等 ID，减少冲突。配置重载失败时保留上次有效的设置。
* 自动加载模组资源和翻译，支持资源包覆盖。若资源包自定义了加载器的贴图或翻译，请将 `assets/fishmodloader/` 改为 `assets/fishloader/`。
* 开发环境可用 `bash gradlew runClientLwjgl3` 启动实验客户端，首次联网运行会自动准备原版客户端、MITE 材质包和原版音频。

<details>
<summary>此前的开发计划</summary>

* 修复 MITE 网站相关问题，添加加载器图标。

</details>

---

### v3.4.2
* 现在只有英特尔GPU才能激活渲染修复
* 加入了ItemStack的Namespace
* 修复了部分情况下无法读取json语言文件的问题
* 修复了附魔重复注册的问题
* 修复了处于开发模式下，只能获取汤煲厌食的问题

---

### v3.4.1
* 加入了处于开发环境时自动开启MITE DEV模式的配置项(默认开)
* 重新内置guava-28.0-jre
* 将内置log4j版本升为2.24.3以避免漏洞和异常
* 重写了SoundsRegisterEvent, 允许注册音效, 唱片, 音乐
* 修复了无法读取.minecraft\assets\virtual\legacy\lang\下的语言文件的问题
* 修复了读取的json语言文件与当前选择语言不符的问题

---

### v3.4.0
* 完善了输出类加载信息,现在可输出class_tinker与access_widener
* 完善了Class Tinkerers,现在可在mod中向原有的enum添加内容
* 支持mod自定义assets,需要在init中写入`ModResourceManager.addResourcePackDomain("modid")`,方块物品需要在icon字符串最前面插入`modid:`
* 支持读取json格式的语言文件
* 注册物品/方块允许单独定义Unlocalized Name和不定义Resource Location & Unlocalized Name
* 移除了一些无用类与无用注释
* 修复了用户MITE版本错误的问题
* 修复了mixin out无效的问题
* 修复MITE自身的bug(来自Debris与黎明的曙光)
  * packet read string字符串长度解禁
  * tnt复制(可配置,默认开启)
  * 服务器掉入虚空崩溃
  * 丢失成就导致坏档与nbt的安全读取
  * 反作弊导致部分方块变为近似方块或实体消失
  * 掉落的沙子崩溃
  * LongHashMap导致的加载区块卡顿

---

### v3.3.3
* 配置文件目录修改为.minecraft/config
* MITE的modid修改为minecraft,版本修改为1.6.4-mite(可能导致部分mod不可用)
* 修复了进服务器无法触发PlayerLoggedInEvent的问题
* 为EnumExtends添加了EnumOptions
