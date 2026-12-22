# FishLoader 更新日志

## v4.1.0（开发中）

- 将 OpenGL 上下文管理与 SDL3 窗口管理分离，默认继续使用 OpenGL。
- 新增独立的 Vulkan 1.4 三角形演示，运行 `bash gradlew runVulkanPreview` 可查看。支持窗口缩放、全屏和垂直同步切换。
- Vulkan 兼容层支持矩阵栈、MITE 分段顶点数组、四边形索引、显示列表录制和 GPU 缓冲复用。运行 `bash gradlew testVulkanGeometry` 可验证。
- 普通客户端支持 `-Dfish.renderer=vulkan` 强制启用 Vulkan 1.4。选择 `auto` 会先尝试 Vulkan，初始化失败时清理窗口并回退到 OpenGL。进入游戏后切换后端需重启。
- 新功能开发和常规测试只针对 MITE R196。保留 R195 现有兼容路径，遇到具体问题再修复。
- Vulkan 支持主菜单、字体、全景背景、截图、区块和跨维度渲染。区块显示列表首次绘制时才上传，离开世界后等待在途帧完成再释放缓冲区。
- 增加桌面验证层检查、双后端性能采样和原生库架构检查。详见 [P5 验证记录](docs/vulkan-p5.md)。
- 增加独立的地形性能测试，可对照限帧策略，按帧追踪区块更新、网格上传和 GPU 提交。详见 [P6 性能基线](docs/vulkan-p6.md)。
- Vulkan 在同一渲染段复用未变化的图形状态，减少重复绑定和渲染状态装箱。详见 [P6.2 对照测试](docs/vulkan-p62.md)。
- Vulkan 合并小纹理更新并复用上传缓冲。窗口缩放或切换垂直同步时，交换链颜色格式不变即可复用图形管线。详见 [P6.3 对照测试](docs/vulkan-p63.md)。
- 修复 Vulkan 显示列表录制时新纹理覆盖已绑定图集、导致地形异常透明的问题。
- 新增 R196 双后端性能对比工具，可交替启动 OpenGL 和 Vulkan，按相同相机路线复核帧时间。详见 [P6.4 验收记录](docs/vulkan-p64.md)。
- 运行时清单新增可选的 `vulkan` 依赖列表。原有 OpenGL 客户端和独立服务端的运行库保持不变。

## v4.0.2

- 游戏内容和事件 API 已移至 RustedIronCore 1.7.0，原包名保持不变。
- 恢复旧版资源域和配置字段别名。新旧字段共享同一份配置。
- 恢复 `AbstractMod`、`SystemProperties` 和 `ModRemapper` 等历史类型。模组仍需提供元数据才能被发现。
- 添加icon

## v4.0.1

- 客户端默认使用 **LWJGL 3.4.3 和 SDL3**。直接运行 `bash gradlew runClient` 即可，旧命令 `runClientLwjgl3` 仍可用。独立服务端无需安装图形库和原生库。
- 使用第三方启动器时，请移除 LWJGL 2、JInput 及其原生库，添加同版本的 `fishloader-4.0.1-lwjgl3.jar`、运行时清单中的 LWJGL 3 模块及对应平台的原生库。旧的 `-Dfish.lwjgl3=true` 参数可以省略。直接调用 LWJGL 2 API 的模组需要适配。
- 在主包中提供 `META-INF/fishloader/runtime.json`，供开发工具和启动器读取版本、双端入口、运行库及原生库清单。
- 支持 Fish Loom 的 Yarn 开发环境。新增 `FishLoader.getRuntimeNamespace()` 和 `FishLoader.getMappingResolver()`。正式模组继续使用 MCP 名称，玩家无需安装 Yarn。
- 正式环境同时支持 `intermediary` 格式的 Access Widener 和旧版标记为 `named` 的 MCP 规则。新项目可通过 `fish.mod.json` 声明访问规则。
- 修复 Yarn 环境下 OpenGL 类定位错误的问题。
- 避免独立服务端初始化客户端静态字段。
- 解决物品攻击距离注入与 RustedIronCore 内置 Glacier 的冲突。

## v4.0.0

FishModLoader 更名为 **FishLoader**。本版适用于 **MITE 196**，客户端和服务端均需 **Java 25 或更高版本**。原有配置文件名和联机登录协议保持不变。

### 客户端与启动

- 新增可选的 **LWJGL 3 实验客户端**，可在搭载 Apple 芯片的 Mac 上原生运行，画面和截图均支持 Retina 分辨率。
- 开发环境可用 `bash gradlew runClientLwjgl3` 启动实验客户端，首次联网运行会自动准备原版客户端、MITE 材质包和原版音频。
- 优化启动流程，重复启动时复用 `.fish/` 下的缓存。加载内嵌模组时不再向 `mods/` 写入额外文件。

### 模组与资源包

- 模组可自动分配并保存方块、物品等 ID，减少冲突。配置重载失败时保留上次有效的设置。
- 自动加载模组资源和翻译，支持资源包覆盖。若资源包自定义了加载器的贴图或翻译，请将 `assets/fishmodloader/` 改为 `assets/fishloader/`。

### 修复

- 修复打开语言列表时可能发生的崩溃，以及使用中文资源包时生成工具攻击距离参考表可能失败的问题。
- 修复联机时部分方块在批量更新后显示错误的问题。模组替换或删除合成配方后，物品的配方列表也会同步更新。

<details>
<summary>当时的开发计划（未列为已发布功能）</summary>

修复 MITE 网站相关问题

</details>

## v3.4.2

### 变更

- 仅在 Intel GPU 上启用渲染修复。
- 为 `ItemStack` 添加命名空间。

### 修复

- 修复部分 JSON 语言文件无法读取的问题。
- 修复附魔重复注册的问题。
- 修复开发模式下只能获取汤煲厌食的问题。

## v3.4.1

### 变更

- 新增配置项，默认在开发环境中自动启用 MITE DEV 模式。
- 恢复内置 Guava 28.0-jre，将内置 Log4j 升级至 2.24.3。
- 重写 `SoundsRegisterEvent`，支持注册音效、唱片和音乐。

### 修复

- 恢复读取 `.minecraft/assets/virtual/legacy/lang/` 下的语言文件。
- 修复加载的 JSON 语言文件与当前所选语言不匹配的问题。

## v3.4.0

### 模组开发

- 类加载日志新增 `class_tinker` 和 `access_widener` 信息。
- 模组可通过 Class Tinkerers 向已有枚举添加成员。
- 支持自定义资源。在 `init` 中调用 `ModResourceManager.addResourcePackDomain("modid")`，并为方块和物品的图标名称添加 `modid:` 前缀。
- 支持 JSON 语言文件。
- 注册物品和方块时，可单独指定未本地化名称，也可同时省略资源位置和未本地化名称。
- 移除无用的类和注释。

### 加载器修复

- 修复用户端 MITE 版本错误和 `mixin out` 不生效的问题。

### MITE 修复（贡献者为 Debris 与黎明的曙光）

- 解除数据包读取字符串时的长度限制。
- 新增 TNT 复制修复选项，默认启用。
- 修复掉入虚空或沙子下落时可能引发的崩溃。
- 改进 NBT 安全读取，修复成就丢失导致的存档损坏。
- 修复反作弊机制导致方块变为相似方块或实体消失的问题。
- 缓解 `LongHashMap` 导致的区块加载卡顿。

## v3.3.3

### 兼容性

- 配置目录移至 `.minecraft/config/`。
- MITE 的模组 ID 改为 `minecraft`，版本号改为 `1.6.4-mite`。部分模组可能需要适配。

### 模组开发

- 修复进入服务器时未触发 `PlayerLoggedInEvent` 的问题。
- 为 `EnumExtends` 添加 `EnumOptions` 支持。
