# FishLoader

### 当前开发版本 4.0.0
* 版本号从 4.1.1 调回 4.0.0，保留此前的功能和修复。
* 新增实验性 LWJGL 3 客户端，支持 Apple Silicon 和 Retina。使用 JDK 25 运行 `bash gradlew runClientLwjgl3`，首次联网启动会自动准备原版客户端、MITE R196 材质包及原版音频。
* 修复使用中文等翻译时生成物品攻击距离参考文件可能失败的问题。
* 修复打开语言选择界面时因字符宽度数组越界导致的崩溃。恢复原版字体映射，保留中文输入和 Unicode 字符显示。
* 缓存目录从 `.fml/` 改为 `.fish/`。更新后首次启动会重新生成游戏缓存，保留旧目录。仅在需要解压内嵌模组时创建 `.fish/nestedMods/`。
* `.fish/remappedJars/` 下的游戏 JAR 改用实际 MITE 版本号和缓存哈希的前 12 位命名，例如 `MITE-R196-2760f11216bd.jar`。

### v4.1.1
* 新增 `checkMixins`，分别检查客户端和服务端的内置 Mixin 转换、注入次数、访问器和静态代理。CI 汇总成功、失败和未覆盖数量。
* 修复按目标类查询已应用 Mixin 时记录缺失的问题，让 Knot 加载全部内置访问器接口。
* 清理开发启动环境中的重复依赖，新增 `checkLaunchClasspath` 检查重复类和 Authlib 离线纹理元数据解码。
* 保留 Authlib 1.5.21，更新 Commons Codec 至 1.23.0。使用 Patchy、OSHI、Text2Speech、Objective-C 桥接库、JNA 或 JNA Platform 的模组可在 Gradle 启动时添加 `-PlegacyLaunchLibs=true`。
* 修复完整 JAR 缺少 `Multi-Release` 标记导致 Java 25 下 Log4j 无法识别调用类、Authlib 初始化失败的问题。

### v4.1.0
* 内置 Mixin 同步至 Fabric 0.17.5+mixin.0.8.7，保留 FishLoader 动态注册配置和旧版同名 `@Intrinsic` 调用器的兼容处理。
* MixinExtras 更新至 0.5.5，改由 Maven 解析并打入完整 JAR。Knot 加载动态生成的 LocalRef 实现，确保与游戏端接口使用同一个类加载器。
* 修复配方调用器的类加载冲突，开放牲畜食物和水量设置方法。客户端和服务端启动测试会检查这两组接口及其目标方法。
* `@ModifyArg`、`@ModifyArgs`、`@ModifyVariable`、`@Redirect` 的 `at()` 和 `slice()` 改为返回数组。直接读取这些注解属性的工具需要适配并重新编译。

### v4.0.1
* 开发环境更新 JNA 和 JNA Platform 至 5.19.1、Bouncy Castle 至 1.87、ICU4J 至 79.1，排除 OSHI 引入的旧版 platform。
* 客户端和服务端启动检查新增游戏加密流与 Java 标准实现的互操作测试。
* 开发环境将 LWJGL 更新至 2.9.3、JInput 更新至 2.0.10，提取 Windows、Linux 和 macOS 的对应原生库。Apple Silicon 上的图形客户端仍需通过 Rosetta 使用 x86_64 Java 25。
* 更新 Gson 至 2.15.0、Guava 至 33.8.0-jre、Log4j 至 2.25.6、Commons Lang 至 3.22.0，移除未使用的 Fastutil 编译依赖。
* 统一 ASM 各模块至 9.11.1，更新 Tiny Remapper 至 0.15.0、Mapping IO 至 0.9.2。
* 映射缓存纳入打包时解析到的工具版本。升级工具后首次启动重新映射，后续启动复用缓存。
* Gradle 项目组名改为 `org.moddedmite`，Java 包名保持不变。

### v4.0.0
* 修复旧版 Java 直接运行 JAR 时提前抛出字节码版本异常的问题。客户端、服务端、独立服务端和 JAR 入口均先检查 Java 25 要求。
* 新增启动耗时报告，默认关闭。可在配置中启用 `Debug.profileStartup`，也可使用 JVM 参数 `-Dfishloader.profileStartup=true`。新增 `benchmarkStartup` 和 `smokeJavaCompatibility` 验证任务。
* 内置映射缓存改用游戏 JAR 与 Tiny 原始内容作为依据。升级后首次启动重建一次缓存，后续命中时跳过映射解析。复用 Mod 索引和类文件来源，减少逐类启动日志，延迟初始化配置编辑器主题。
* 新增 `ModConfig`、`ConfigValue`、`ValueCodec` 和 `ModInitializer.createModConfig()`。旧配置接口保留并标记弃用，内置配置迁移到 `LoaderConfig`，原文件名和键名不变。
* 配置支持自定义编解码、枚举、长整数、字符串列表和重启生效选项。读取失败时保留上一次有效值，首次失败使用默认值，跳过重载回调。布尔值和数字请使用对应的 JSON 类型。
* **资源包迁移** 请将 `assets/fishmodloader/` 下的内容移至 `assets/fishloader/`。旧 ID 仍可用于依赖声明。
* 客户端自动注册模组主 ID，保留手动注册。资源按模组解析顺序接入游戏的资源包列表，支持独立 JSON 翻译、语言回退及资源包覆盖。
* 新增 `FishLoader.getLifecyclePhase()`，可查询内置入口的初始化进度。重复调用、重入和错误端的初始化会被拒绝。
* FishLoader 分发注册事件时会汇总监听器异常，在本轮分发结束后抛出。语言重载等运行时事件仍记录异常并继续分发。
* 修复 `BlockRegistryEvent.registerBlock` 忽略自定义名称的问题，补充实体和数据包注册冲突的诊断信息。
* 项目和主类更名为 `FishLoader`，旧入口 `FishModLoader` 已弃用。旧模组 ID 作为别名保留，配置文件名和联机协议不变。
* 加入了`IdAllocator`类
  + 可运用于方块、物品、实体、附魔、状态效果、成就、生物群系、维度、世界类型、数据包、村民职业
    - 其余id暂不考虑修改(待商榷)
  + 根据modId的哈希值自动配置id范围
  + 自动生成id配置文件
  + 自动解决id范围冲突
    -IdUtil.getNextItemID()与IdUtil.getNextBlockID()改为弃用状态

```java
    public static IdAllocator EXAMPLE_ALLOCATOR = new IdAllocator("modid").setCount(IdType.BLOCK, 16).setCount(IdType.ITEM, 64);
    public static Block EXAMPLE_BLOCK = new BlockOreStorage(allocator.getBlockId("example"), Material.example);
```

* Gradle 添加 applyAccessWidener 任务
* 修改构建系统为Gradle 9.5.1
* 升级Mixin版本为0.8.7
* 升级ASM全家桶版本为9.9.1
* 最低java支持版本改为java25
  * 加入了不支持的java版本提示
* 加入了Fabric模组支持，但能正常加载的仅限不依赖于Minecraft本体的极少数模组
* 修复了`类文件输出目录`的默认配置在非Windows系统路径错误的问题
* 修复了找不到json格式语言文件报错的问题
  + 所有已注册的命名空间默认支持 JSON 语言文件，`ModResourceManager.ableToJsonLang(namespace)` 已弃用。
* MITE可被识别为一个单独的mod，版本为版本号去除“R” ~~~什么vR196~~~
* 清理部分历史残留

#### **_NYI or Plans_**

* 菜单界面加入与主界面一致的fml版本显示
  + 点击进入Credits界面
* 修改混淆映射表为分包的MCP
* 将大多数依赖库改为外置
* 多语言支持（包括安装器，配置文件等）
* 集成字符长度修复
* 集成mite网站修复
* 添加FishModLoader的图标
* 重置namespace系统，使用ResourceLocation
* lwjgl3支持
* 加入了Forge模组支持
  + Forge事件系统
  + 矿物词典
  + Forge配置系统
* 重置安装器，支持安装任意版本fml
  + 安装fml改为新建一个版本实例，不占用原先的实例
* fml-loom
* 改名FishLoader避免歧义(待商榷)
* 软件包修改，代码优化
  * 外部可用类移至net.xiaoyu233.fml.api(或org.moddedmite.fishloader.api)包下
* 自动注册资源域名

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
