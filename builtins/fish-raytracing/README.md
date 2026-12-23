# FishLoader 光线追踪设计

**阶段 G 已在 R196 接入柔和太阳阴影、天空环境光、动态水面反射和时域降噪。** `quality` 在 `gi` 基础上使用 Vulkan 体素求交，无需 Metal 动态库或 KHR 扩展。

选 `native` 只测试太阳阴影，`native-water` 增加静水反射，`native-gi` 再增加一次反弹。对应的 Vulkan 体素模式依次是 `compute`、`water`、`gi`。光追默认关闭。M2 Pro 实测 Vulkan 体素路径更快，`auto` 保留原策略。Windows KHR 路径已编译，Windows 和 R195 仍待实机验证。

### 在客户端验证

在仓库根目录使用 Java 25 运行。macOS 使用以下命令。

```sh
sh gradlew -Dfish.renderer=vulkan -Dfish.rt.mode=quality runClient
```

Windows 命令如下。

```powershell
.\gradlew.bat "-Dfish.renderer=vulkan" "-Dfish.rt.mode=quality" runClient
```

把 `quality` 换成 `gi`，可以对照硬阴影和水平镜面反射。单独对比太阳阴影时将模式设为 `native` 或 `compute`。对比静水和间接光时，分别用 `native-water` 和 `native-gi`。macOS 的三种原生模式都需要 Xcode 命令行工具，Gradle 会编译桥接动态库。日志中的 `FishLoader native sun active via`（仅阴影）或 `FishLoader native terrain active via`（反射或 GI）后跟 `Metal` 或 `KHR Ray Query`，表示本次运行已实际派发。单独的 `compute shadows` 日志只能确认计算管线已建立。

在灰色石地上搭一堵砖墙，早晚让阳光照亮墙面，或在墙边放一根火把。观察贴墙地面是否略微偏暖，再拆掉砖墙。用 `-Dfish.rt.mode=water` 重启可以对照关闭 GI 的画面。

站在静水池边，贴近水面看对岸的砖墙或石柱。降低视角，观察倒影的纹理和轮廓。拆掉砖墙后倒影应随之消失。改用 `-Dfish.rt.mode=compute` 重启可以对照原版水面。

白天在平地上搭一根石柱，早晚观察投影。试着让柱子离开屏幕，再拆掉它。`native`、`compute` 和 `lighting` 都支持上下半砖、楼梯、栅栏和树叶。玻璃、雪层、实体和未识别的异形方块仍会漏光。接收半径和最大射程都是 24 格，最后 4 格淡出。正午太阳接近垂直，立柱的影子可能完全藏在柱底。夜间和满强度降雨停用太阳阴影。夜视、闪电和无天空维度保留原版照明。

夜间把火把放在平地，在两格外放几段相连的栅栏。观察立柱和横杆投影，依次拆掉栅栏和火把。切回 `voxel` 或 `auto` 可以对照阶段 C 的完整方块太阳阴影。

切换到 `grid` 会按着色器实际读到的体素调制地形颜色。完整遮挡方块按奇偶交替显示青色和绿色，每个区段局部 x、y 或 z 为 0 的方块显示蓝色。橙色表示所在体素已知且不遮挡，常见于雪层和树叶。未知页和窗口外保持原色。天空、手、菜单和 HUD 应保持原色。退出并移除 `fish.rt.mode` 或将它改为 `off` 后重启即可恢复。这个开关只影响本次进程。

- `quality`、`native-gi`、`native-water`、`gi`、`water`、`native`、`compute`、`lighting`、`voxel`、`auto`、`grid` 和阶段 A 的纯青色标记 `debug` 仅在请求 `vulkan` 或 `auto` 的客户端启用。即使 `auto` 在启动后回退 OpenGL，也不会标记地形。可以用 `-Dfish.debug.disableModIds=fish-raytracing` 单独禁用。
- [EntityRendererMixin](src/main/java/org/moddedmite/fishloader/builtin/raytracing/game/mixin/EntityRendererMixin.java) 在第 0 遍地形准备光照，`quality`、`water`、`gi` 及对应原生模式额外标记第 1 遍透明地形的颜色绘制。通过 [TerrainLightingScope](../../src/lwjgl3/java/org/lwjglx/graphics/TerrainLightingScope.java) 标记回放范围，复用原有颜色调制参数，保持原 alpha 和绘制顺序。`debug` 只使用原有管线。体素调试和太阳阴影共用独立缓冲和着色器变体。只有三种原生模式会尝试启用平台求交能力。
- `sh gradlew :builtins:fish-raytracing:test` 检查负坐标、位序、窗口移动和传送、预算、脏页合并、读写竞争、空闲校验、天体方向、射线与方块求交参考值及渐隐。
- `sh gradlew probeTerrainLighting` 会短暂打开窗口，在真实 GPU 上检查三帧九列绘制范围，再用 12 帧验证大负坐标处的区段边界、两帧槽轮换、占用与清空、卸载和同槽标签冲突。另外 21 帧检查跨区段射线、遮挡切换、轴向和斜向光线、非标准光照贴图、火把和边缘渐隐。另用 17 帧形状与透明度测试和 8 帧点光源测试，含独立 CPU 射线求交对照。测试直接调用渲染接口，无需游戏存档。加 `-Dfish.vulkan.terrainBatch=true` 检查合批，或加 `-Dfish.renderer=opengl` 检查无作用域路径。模块开关及注入由 `launchTest` 独立验证。
- 当前覆盖 R196 内置区块显示列表。第三方独立 VBO、额外相机和自定义渲染管线需要单独适配。R195 与 Windows 的真实窗口待验证。

**第一版要验证的画面**是在同一存档、同一太阳角度下，Mac 和 Windows 都能看到石柱投下方向一致的阴影。拆掉石柱，阴影消失。把柱子移出屏幕，仍能看到它投在屏幕内的阴影。火把、洞穴、天空、手持物和菜单保持原有亮度。

### 阶段 C 实测与复现

[ShadowScene](../../tests/benchmark/java/worldprobe/ShadowScene.java) 只在测试存档的客户端副本上搭建平台。选用主世界露天地形，出生点上方 24 格需要有足够空间。测试在预热阶段依次截取早晨石柱、拆柱、画外遮挡物、下午石柱和夜间火把。随后恢复早晨石柱，固定相机和插值时间采样。正式客户端不会搭建测试场景。

```sh
sh gradlew -PworldFixture=/path/to/save -PprofileRoute=shadow -PprofileWorld=capped \
  -PprofileFrames=3000 -Phidpi=true -PprofileResolution=960x540 \
  -Dfish.vulkan.terrainBatch=true -Dfish.rt.mode=voxel benchmarkVulkanTerrain
```

把 `voxel` 换成 `off` 做基线。`profileResolution` 指窗口尺寸，实际像素以报告的 `Framebuffer` 为准。上例用于 2 倍 Retina。Windows 建议使用 `gradlew.bat` 和 `-PprofileResolution=1920x1080`。测试报告和截图在 `build/reports/vulkan/benchmarkVulkanTerrain-shadow-*`。

R196、Apple M2 Pro、MoltenVK 1.4.350、Java 25、直接呈现、视距 2、合批开、上限 120 FPS、实际 1920 × 1080。每组预热 600 帧，各采样 3000 帧。表中时间为毫秒，GPU 数值覆盖整帧，VMA 为采样的总分配峰值。

| 模式 | GPU P50 | GPU P95 | CPU P95 | 帧时间 P50 | VMA 峰值 |
|---|---:|---:|---:|---:|---:|
| off | 1.410 | 2.078 | 10.170 | 8.358 | 51,785,920 B |
| voxel | 3.214 | 5.092 | 9.993 | 8.348 | 52,301,216 B |

这组固定场景的 GPU 中位数增加 1.804 ms，P95 增加 3.014 ms。CPU 的小幅差异受区块重建和调度影响。两个在途帧的体素缓冲共 540,896 字节，VMA 峰值差还受其他分配影响。本轮只有一组最终开关对照，不能外推到复杂地形、移动路线或其他平台。拆柱后的开关截图逐像素一致。夜间火把有原版随机闪烁，另用固定光照表的 GPU 测试验证零天空光时像素不变。

### 阶段 D 实测与复现

沿用上面的命令和设备配置，把 `-PprofileRoute=shadow` 换成 `-PprofileRoute=lighting` 或 `-PprofileRoute=torches`，每条路线分别运行 `-Dfish.rt.mode=voxel` 和 `-Dfish.rt.mode=lighting`。两个参数分别控制测试场景和渲染模式。每组预热 600 帧后采样 3000 帧，时间单位为毫秒。

| 路线与采样场景 | 模式 | GPU P50 | GPU P95 | CPU P95 | 帧时间 P50 |
|---|---|---:|---:|---:|---:|
| lighting 白天异形方块 | voxel | 3.010 | 4.097 | 10.028 | 8.341 |
| lighting 白天异形方块 | lighting | 4.289 | 5.428 | 9.835 | 8.341 |
| torches 夜间四盏火把 | voxel | 1.436 | 2.183 | 9.796 | 8.347 |
| torches 夜间四盏火把 | lighting | 5.361 | 6.689 | 9.997 | 8.340 |

两条路线在预热阶段依次截图，覆盖半砖和楼梯翻转、树叶镂空、栅栏挡光、拆栅栏和移除火把。`lighting` 随后恢复白天。`torches` 另截一张夜间四盏火把照射五段栅栏的图，并在该场景采样。报告在 `build/reports/vulkan/benchmarkVulkanTerrain-<路线>-*/`。

白天和夜间 GPU 中位耗时分别增加 1.279 ms 和 3.925 ms。夜间的 `voxel` 会跳过整个太阳阴影路径。120 FPS 上限使帧时间中位数都接近 8.33 ms。这里只测了固定平台，每个条件单次运行，不能代表森林、移动视点或其他设备。

### 阶段 E 实测与复现

在阶段 D 的两条路线中把模式改为 `-Dfish.rt.mode=compute`。启动日志出现 `FishLoader compute shadows 960x540` 表示在 1920 × 1080 的帧缓冲上创建了半分辨率管线。沿用 R196、M2 Pro、合批和 120 FPS 上限，每组预热 600 帧、采样 3000 帧，时间单位为毫秒。

| 采样场景 | lighting GPU P50 / P95 | compute GPU P50 / P95 | compute 帧时间 P50 | compute VMA 峰值 |
|---|---:|---:|---:|---:|
| 白天异形方块 | 4.289 / 5.428 | 3.754 / 4.600 | 8.340 | 123,705,760 B |
| 夜间四盏火把 | 5.361 / 6.689 | 4.967 / 6.060 | 8.339 | 123,735,968 B |

两次运行各记录 3593 次计算派发，分别有 3356 和 3373 次允许读取历史。计数包含预热，实际接受历史的像素还需通过表面检查。两个固定场景的 GPU 中位耗时分别减少 0.535 和 0.394 ms。代价是增加约 63.3 MiB 的图像资源，阴影边界更柔和，细叶纹理可能丢失。移除火把后的截图与阶段 D 逐像素一致。移动场景的稳定性和其他设备的性能仍需验证。

运行 `sh gradlew -Dfish.rt.mode=compute probeTerrainLighting` 检查真实派发、两帧混合、区段失效、重置、漏帧、调整窗口、保留和清除深度、拆分地形的回退。合批测试增加 `-Dfish.vulkan.terrainBatch=true`。有 Khronos 验证层的环境可另加 `-Dfish.vulkan.validation=true`。

### 阶段 E 静水反射实测与复现

将阶段 C 命令的路线改为 `-PprofileRoute=water`，分别使用 `-Dfish.rt.mode=compute` 和 `-Dfish.rt.mode=water`。预热期截取砖柱与石柱、拆除砖柱、恢复砖柱、下午和夜间五张图。可加 `-PprofileFancy=false` 检查快速画质。R196 在 M2 Pro 上验证了精细画质合批和快速画质不合批两条路径。

| 1920 × 1080 精细画质、合批 | GPU P50 | GPU P95 | CPU P95 | 帧时间 P50 |
|---|---:|---:|---:|---:|
| `compute` | 3.505 | 8.047 | 8.932 | 8.341 |
| `water` | 5.043 | 6.845 | 9.169 | 8.343 |

固定相机，120 FPS 上限，预热 600 帧后各采样 3000 帧，单位为毫秒。水面占画面一半以上，GPU 中位数增加 1.538 ms，CPU P95 增加 0.237 ms。每组只跑了一轮，区块更新量不同，GPU P95 的差异需要多轮复核。

`sh gradlew -Dfish.rt.mode=water probeTerrainLighting` 在阴影测试后追加 10 帧读回。只绘制接收面，跨区段命中未绘制的红色方块，移除后反射蓝天。未知页、非水方块、图集不匹配、竖直面、缺失材质表和不同相机应保留原色。

### 阶段 E 一次反弹实测与复现

将阶段 C 命令的路线改为 `-PprofileRoute=gi`。使用 `-Dfish.rt.mode=water` 和 `-Dfish.rt.mode=gi` 对照，保留相同的材质表与直接光照。固定视角看向两侧砖墙之间的石地。预热期依次截取早晨、拆墙、重建、下午和夜间火把。R196、M2 Pro、1920 × 1080、120 FPS 上限，每次预热 600 帧后采样 3000 帧。开启了地形合批选项，三次采样的实际合批绘制计数均为零。

| 模式 | GPU P50 / P95（ms） | CPU P95（ms） | 整帧 P50 / P99（ms） | 最长帧（ms） |
|---|---:|---:|---:|---:|
| `water` | 3.968 / 5.189 | 9.561 | 8.348 / 11.478 | 22.72 |
| `gi` 首轮 | 4.841 / 7.069 | 9.681 | 8.349 / 15.811 | 419.35 |
| `gi` 复测 | 5.100 / 6.888 | 10.307 | 8.341 / 11.658 | 22.79 |

相对于同场景的 `water`，两轮 GPU 中位数增加 0.873 和 1.132 ms。首轮第 1113 帧记录到 419.35 ms 的异常长帧，同一行 GPU 时间 4.52 ms，原因未定位。第二轮未复现。固定视点和单轮对照不足以评估移动时的卡顿。

首轮早晨截图中，灰色石地从左上角 (1105, 675) 起的 90 × 100 像素区域平均 RGB 从 (121.1, 121.1, 121.1) 变为 (128.8, 126.1, 125.3)。拆墙后两种模式的整张截图逐像素相同。`sh gradlew -Dfish.rt.mode=gi probeTerrainLighting` 追加 60 帧读回，用未绘制的红墙和蓝墙验证颜色传递、太阳及火把照明、遮光顶棚、背光、未知页、拆墙和历史失效。

## 1. 范围和选择

| 决策 | 理由 | 重新评估的条件 |
|---|---|---|
| 光追作为可关闭的客户端内置模块 | 隔离游戏接入、质量策略、场景和算法，沿用现有模块禁用机制 | 其他模块出现真实需求后再导出公共 API |
| 两个平台首版共用 Vulkan 片元着色器和体素 DDA | 首版每个接收光照的片元只需一条确定性的太阳可见性射线，能直接复用现有纹理和雾处理 | 过度绘制造成 GPU 预算超标，或开始做随机采样、反射和降噪 |
| 阶段 E 再增加 Compute 与精简 G-buffer | 先测出阴影的成本和视觉收益，避免首版改动深度、交换链及所有画面合成路径 | 需要半分辨率追踪、跨帧累积或独立光照输出时启用 |
| Windows 优先试 Vulkan Ray Query，Mac 单独评估 Metal | 两者可以保留同一套光照语义。硬件路径需要独立的场景构建、同步和计时 | 在同场景、同覆盖范围及近似画质下，端到端表现优于体素路径才纳入自动选择 |
| 保留原版模拟和联机协议 | MITE 亮度参与游戏逻辑。渲染器只读取客户端数据 | 不向世界回写光照，不改刷怪、作物、生存判定或服务器数据 |

全路径追踪、动态实体投影、玻璃折射、材质包兼容及超分辨率都属于后续独立工作。首版不会加载第三方光影包。

### 一帧如何流动

```mermaid
flowchart TD
  A[模块启用且已进入 Vulkan 世界] --> B[合并区块装卸和方块更新]
  B --> C[只读快照和体素页]
  D[世界渲染开始] --> E{当前会话可用且用户开启}
  E -->|否| F[原版绘制]
  E -->|是| G[捕获世界原点和相机矩阵]
  C --> H[提交本帧场景版本]
  G --> H
  H --> I[只标记第 0 遍地形中的合格绘制]
  I --> J[等待当前帧槽围栏后同步变化页]
  J --> K[地形片元追踪太阳可见性]
  K --> L[保留方块光和雾]
  L --> M[实体、透明层、手持物和界面按原有顺序绘制]
  F --> N[截图或呈现]
  M --> N
```

## 2. 模块和渲染器的边界

| 归属 | 持有的数据与职责 | 禁止跨越的边界 |
|---|---|---|
| `builtins/fish-raytracing` | 世界事件、材质与方块形状、区段快照、追踪参数、GLSL 算法、质量档位、诊断 | 不保存 Vulkan 设备、命令缓冲、呈现层或长期的游戏对象引用 |
| `org.lwjglx.graphics` | 只用 JDK 类型表达的场景提交接口、能力摘要和生命周期 | 不引用 Minecraft 类、内置模块实现、LWJGL Vulkan 类型 |
| `org.lwjglx.vulkan` | 管线变体、描述符、VMA 缓冲、命令记录、GPU 同步、资源回收 | 不访问世界、不识别 MITE 的具体方块 ID |
| 后续平台适配 | Windows 的加速结构和 Mac 的原生互操作由渲染器管理。模块提供几何内容及着色策略 | 平台扩展失败不能破坏普通 Vulkan 或 OpenGL 的启动 |

依赖方向为模块调用公开桥接接口，渲染器实现接口。模块无需依赖 `fish-terrain`、`fish-video` 或它们的私有实现。模块的 Java 入口和着色器算法都在这里，GPU 对象只能由创建它们的渲染会话管理。

### 现有约束与落点

1. [settings.gradle](../../settings.gradle) 和 [gradle/builtins.gradle](../../gradle/builtins.gradle) 只收录显式注册的子项目。本模块已注册为 `builtins:fish-raytracing`，声明见 [builtin.json](builtin.json)。
2. [BuiltinModule](../../src/main/java/org/moddedmite/fishloader/builtin/BuiltinModule.java) 对入口包和条件字段有校验。使用 `environment=client`、`required=false`，使用独立的 `rayTracingRequested` 条件。所有接触游戏类的实现都在 `org.moddedmite.fishloader.builtin.raytracing.game` 下，Mixin 在其 `mixin` 子包。无需声明旧类或导出 API。
3. [内置模块编译边界](../../gradle/builtin-access.gradle) 提供 LWJGL3 桥接类。[BuiltinPlugin](../../build-logic/src/main/java/org/moddedmite/fishloader/gradle/BuiltinPlugin.java) 检查额外编译依赖。保持现有限制，首版无需模块自己的 `build.gradle`，不把 Vulkan 或 VMA JAR 加进模块编译路径。
4. [GenerateBuiltinIndex](../../src/builtinIndex/java/org/moddedmite/fishloader/builtin/GenerateBuiltinIndex.java) 只允许已声明的 Mixin 配置进入模块 `src/main/resources`。可配置材质表以后放 `src/main/assets/fishrt/materials.json`，按现有内置资源规则打包。首版用代码分类，无需额外 JSON。
5. 模块的 GLSL 源码放在 `src/main/shaders`。由根工程 [tasks.gradle](../../tasks.gradle) 显式声明输入、编译变体并随 `lwjgl3Jar` 分发 SPIR-V。只编译已注册模块的变体。禁用时这些字节可以留在包里，但不得读取或创建相应 GPU 资源。

## 3. 首版文件清单

以下路径相对于本目录。生产 Java 文件以 `src/main/java/org/moddedmite/fishloader/builtin/raytracing/` 为根。首版只有一种实际后端，不预建空的多后端框架。

| 模块文件（含规划） | 具体任务 |
|---|---|
| `builtin.json`、`src/main/resources/fish.raytracing.mixins.json` | 声明客户端模块与 Mixin 集合 |
| `game/RayTracingSession.java` | 按世界和渲染会话管理开关、场景版本、上传预算和降级原因 |
| `game/mixin/EntityRendererMixin.java` | 标记世界地形范围，取得插值时间与视点，保证退出时恢复状态 |
| `game/mixin/MinecraftMixin.java`、`game/ReceivedSections.java` | 切换存档时丢弃旧队列，跟踪各区块已收到的区段 |
| `game/mixin/ChunkProviderClientMixin.java` | 记录客户端区块装卸，先作废旧槽位 |
| `game/mixin/ChunkMixin.java` | 在客户端批量填充或方块写入成功后记录变化，过滤非当前客户端世界 |
| `game/SectionReader.java`、`game/BlockClassifier.java` | 限时读取已加载区段，分类完整不透明方块和未知方块 |
| [scene/Sunlight.java](src/main/java/org/moddedmite/fishloader/builtin/raytracing/scene/Sunlight.java) | 复用 R196 天体角，计算太阳方向、地平线渐变和降雨衰减 |
| `scene/SectionKey.java`、`scene/DirtySections.java` | 不依赖游戏类的坐标、版本、脏区段去重和优先级 |
| `scene/VoxelWindow.java`、`scene/VoxelPage.java` | 环形寻址、有效性、位图编码、页版本和快照 |
| `scene/VoxelShape.java`、`scene/TorchLights.java`、`src/main/shaders/shapes.glsl` | 形状编码、邻接计算、最近光源和单格内求交 |
| `src/main/shaders/voxel.glsl`、`dda.glsl`、`sun_shadow.glsl` | 读取体素、格点遍历、太阳光遮挡和边缘渐隐 |
| `src/test/java/…/VoxelWindowTest.java`、`DirtySectionsTest.java`、`ShadowRayTest.java`、`VoxelShapeTest.java` | 纯 Java 数据测试、CPU 参考求交与边界用例 |

### 主工程需要配合的改动

| 文件 | 最小变化 |
|---|---|
| [Display.java](../../src/lwjgl3/java/org/lwjglx/opengl/Display.java) 和[TerrainLightingScope](../../src/lwjgl3/java/org/lwjglx/graphics/TerrainLightingScope.java) | 获取当前会话可选的地形光照接口，OpenGL 下返回不可用，公共签名不泄漏 Vulkan 类型 |
| [VulkanRenderer.java](../../src/lwjgl3/java/org/lwjglx/vulkan/VulkanRenderer.java)、[VulkanContext.java](../../src/lwjgl3/java/org/lwjglx/vulkan/VulkanContext.java) | 设备能力摘要、会话创建和销毁。首版不增加 RT 设备扩展要求 |
| [LegacyScene.java](../../src/lwjgl3/java/org/lwjglx/vulkan/LegacyScene.java)、[FrameGeometry.java](../../src/lwjgl3/java/org/lwjglx/vulkan/FrameGeometry.java) | 回放时为绘制记录附加光照批次编号，禁止跨编号合批 |
| [GraphicsPipeline.java](../../src/lwjgl3/java/org/lwjglx/vulkan/GraphicsPipeline.java)、[Swapchain.java](../../src/lwjgl3/java/org/lwjglx/vulkan/Swapchain.java) | 管线缓存键增加变体，按绘制绑定场景数据，保留清深度、纹理传输和截图顺序 |
| [Frame.java](../../src/lwjgl3/java/org/lwjglx/vulkan/Frame.java)、[UploadBuffer.java](../../src/lwjgl3/java/org/lwjglx/vulkan/UploadBuffer.java)、[TerrainLightingData.java](../../src/lwjgl3/java/org/lwjglx/vulkan/TerrainLightingData.java) 和 [TerrainLightingBuffer.java](../../src/lwjgl3/java/org/lwjglx/vulkan/TerrainLightingBuffer.java) | 每个在途帧槽维护独立映射缓冲、描述符和页版本，增加按范围刷新 |
| [legacy.vert](../../src/lwjgl3/shaders/org/lwjglx/vulkan/legacy.vert)、[legacy.frag](../../src/lwjgl3/shaders/org/lwjglx/vulkan/legacy.frag) | 保留默认变体，光照变体输出相对世界坐标并在雾前调用模块提供的函数 |
| [ShaderCompiler.java](../../src/shaderCompiler/java/ShaderCompiler.java)、[tasks.gradle](../../tasks.gradle)、[settings.gradle](../../settings.gradle) | 注册模块，显式建立源码依赖和变体输出，给客户端和基准任务转发配置 |
| `tests/graphics/lwjgl3/java/org/lwjglx/vulkan/TerrainLightingProbe.java` | 验证绘制范围、描述符布局、批处理及禁用路径 |

首版不会改动 [DepthTarget](../../src/lwjgl3/java/org/lwjglx/vulkan/DepthTarget.java) 或 [LayerPresenter](../../src/lwjgl3/java/org/lwjglx/vulkan/LayerPresenter.java)。前者目前只有深度附件用途，后者负责呈现，均可继续照常工作。

阶段 A 已更新 [MixinProbe](../../tests/probes/java/smoke/MixinProbe.java) 的客户端模块清单和 [mixins.tsv](../../tests/probes/resources/org/moddedmite/fishloader/smoke/mixins.tsv) 的注入基线。阶段 B 增加了三处客户端注入和模块单测，测试依赖见 [gradle.lockfile](gradle.lockfile)。

## 4. 游戏接入与帧时序

### 本地已确认的注入点

以下来自对本地 `build/generated/1.6.4-MITE-aw.jar` 的 `javap -p -c` 检查。最近的运行日志为 R196。R195 必须独立核对方法描述符、调用次数与事件顺序。

| 位置 | 已观察到的行为 | 设计 |
|---|---|---|
| `EntityRenderer.renderWorld(FJ)V` | 调用 `RenderGlobal.sortAndRender(EntityLivingBase,int,double)` 时有一次参数为 0、两处为 1 | 用 `@WrapOperation` 包裹这些调用，按实际 pass 参数判断。仅 pass 0 建立作用域，用 `finally` 恢复，保留原返回值 |
| `RenderGlobal.renderSortedRenderers` | 按视点实体上一 tick 和当前坐标插值 | 采用相同插值原点，在区块平移前保存基准视图矩阵。禁止把每个区块的局部顶点直接当绝对坐标 |
| `ChunkProviderClient.loadChunk/unloadChunk` | 负责客户端区块生命周期 | 入队加载、作废和卸载事件。装入时尚无完整数据，等待填充或有效快照 |
| `Chunk.fillChunk`、`setBlockIDWithMetadata`、`setBlockMetadata` | 存在批量填充与分散写入入口 | 成功返回后标脏。完整填充包括清空未提供的旧段，增量填充使用有效掩码。只处理当前客户端世界 |
| `ChunkProviderClient.chunkExists` 和 `getChunkIfItExists` | 前者在这一构建中恒为真，后者可能返回 `blankChunk`，构造类型为 `EmptyChunk` | 只查现有区块，排除空引用、占位对象和坐标不匹配。未知与已知全空气分开表示，不触发区块生成 |

进入既有世界、重载资源或重新打开功能时，主动扫描窗口内已加载区段。避免依赖已经错过的加载事件。用低频抽样校验发现绕开常规写入入口的模组变更。

### 场景提交接口

- `Display.beginTerrainLighting()` 在 Vulkan 渲染线程返回 [TerrainLightingScope](../../src/lwjgl3/java/org/lwjglx/graphics/TerrainLightingScope.java)。首个主视图通过 `scope.voxels(x, y, z)` 取得写入接口。后续视图、嵌套视图和矩阵不可逆的情况走普通绘制。作用域关闭后拒绝写入。[LegacyScene.finishFrame](../../src/lwjgl3/java/org/lwjglx/vulkan/LegacyScene.java) 清除本帧标记。
- [RayTracingSession](src/main/java/org/moddedmite/fishloader/builtin/raytracing/game/RayTracingSession.java) 只保留渲染会话 ID 和世界弱引用。更换世界、维度、渲染器或重载区块资源后创建独立窗口，旧通知只能访问旧窗口。退出世界时清空会话。游戏对象不会进入渲染器。
- [VoxelWindow](src/main/java/org/moddedmite/fishloader/builtin/raytracing/scene/VoxelWindow.java) 为 512 个槽位各保留最多一条请求。通知线程只标记坐标和版本。渲染线程先逐页失效，再按距离优先读取，编辑优先于普通装载。每第八次读取留给最早的请求。读完核对版本，队列空闲时每帧轮查一个槽。
- `Voxels.sun(x, y, z, strength)` 设置当前视图的归一化光源方向与阴影强度。未设置时使用调试图。每个作用域独立重置。渲染器按尺寸检查 16 × 16 光照贴图，同尺寸的自定义光照表尚不能识别。
- `Voxels.put(sx, sy, sz, words)` 当场复制 128 个整数到 CPU 镜像，`lighting` 追加 1024 个整数。`null` 表示无效，全零数组表示已确认没有遮挡。每个帧槽在围栏完成、获取图像成功之后合并相邻变化页并刷新映射区。退出世界后帧槽下次空闲时释放相应 GPU 缓冲。

### 选中地形绘制

[LegacyScene](../../src/lwjgl3/java/org/lwjglx/vulkan/LegacyScene.java) 在真正回放显示列表时才知道相机和绘制状态。首版需要光照作用域、区块网格、有效 lightmap、正常颜色写入、深度测试且写深度、混合模式为 `Blend.REPLACE` 或标准源 Alpha 混合（R196 第 0 遍实测）、无选中框和深度偏移等条件同时成立。未分类的绘制保持原样。遮挡盒、透明水面、天空和 GUI 不接收地形阴影。裁切材质保留 alpha discard，可通过体素查询限制为完整方块接收阴影。

`FrameGeometry.compatible` 必须比较光照编号。当前合批还会检查清深度和传输边界，应全部保留。管线键使用 `(Style, variant)`，不加入每帧变化的 ID。描述符随帧槽绑定，保留现有 `gl_InstanceIndex` 与间接命令的索引规则。

## 5. 场景与显存预算

**首版只存遮挡位。** 每个 16³ 区段共 4096 位，128 个 32 位整数，512 字节。通过 `getExtBlockID` 保留扩展 ID。R196 的 `isSolidOpaqueStandardFormCube(int)` 会报告游戏错误，因此用 `isAlwaysSolidOpaqueStandardFormCube()` 只接收所有状态都符合条件的方块。首版仅确认完整、不透光且形状稳定的方块能遮挡。台阶、树叶、玻璃、流体和未识别的模组方块先透过，接受由此产生的局部漏光。阶段 D 在 `lighting` 下另外读取形状和树叶材质。

| 参数 | 试验初值 | 说明 |
|---|---:|---|
| 窗口 | 8 × 8 × 8 区段 | 128³ 方块，沿各轴覆盖中心区段偏移 −4 至 +3 |
| 固定槽 | 512 | 每槽记录绝对区段坐标和有效位，按 16 字节计 |
| 单份数据 | 264 KiB | 位图 256 KiB，页表 8 KiB，未计矩阵和分配对齐 |
| CPU 镜像一份与两个 GPU 帧槽 | 792 KiB | 只计三份位图和页表，Java 对象、临时队列及驱动分配另计 |
| 接收范围与射线 | 接收半径 24 格，射线最长 24 格 | 最外 4 格渐隐。预算依据是窗口最近边界至少约 48 格，越界仍按未知处理 |
| 读取预算 | 每帧最多 8 段或 0.5 ms，先到者为准 | 每段后检查时间，单段可能超时。近处编辑优先。始终保证远处待办有机会完成 |

上述预算是试验参数。上限 8 段时，512 个有效区段的完全冷启动至少需要 64 帧。首帧先画原版，禁止等待整个窗口初始化。

### 寻址和变更一致性

- 世界方块坐标取 `floor`。区段坐标用 `floorDiv(block, 16)`，局部坐标用 `floorMod(block, 16)`。执行 DDA 时采用小范围浮点坐标，原点在 CPU 以双精度相减，绝对区段坐标单独传整数。
- 槽号为 `(sx & 7) + 8 * ((sz & 7) + 8 * (sy & 7))`。局部位号为 `x + 16 * (z + 16 * y)`。读页先检查窗口和页标签，再访问第 `bit >> 5` 个字。规定 x 变化最快，CPU 与 GLSL 共用一组测试向量。
- CPU 为每个槽位保留当前世界代号、绝对坐标和单调递增的变更序号。GPU 页标签存储绝对坐标和高度上界，保留零值表示未知。区段跨越、卸载或内容变脏时先发布无效状态，再分预算填充。旧计算结果必须同时匹配世界、坐标和版本才可发布。卸载也产生新序号。
- 连续更新同一区段合并。普通移动一格区段只替换一个切面，斜向移动取并集。传送距离达到窗口宽度时整体作废。待办溢出将窗口标记为待重扫，禁止静默丢弃卸载事件。
- 每个帧槽保存自己的已同步序号，与 CPU 当前页比较后更新。只清掉一个全局脏标记会让另一帧反复读到旧阴影。任何还没同步的新内容在该帧槽中必须标成无效。
- [Swapchain.draw](../../src/lwjgl3/java/org/lwjglx/vulkan/Swapchain.java) 等待对应帧围栏并成功获取图像后，再复制和按范围刷新。只有成功更新的页才推进帧槽版本。尺寸变化重建 GPU 副本，保留相同世界的 CPU 镜像。回收前等待最后使用它的提交完成。

## 6. 第一版光照计算

1. 用基准视图矩阵的逆乘当前绘制的 model-view 和局部顶点，得到相对插值原点的世界位置。首版先用方块坐标伪彩验证平移、视角晃动、第三人称、负坐标与大坐标。矩阵不可逆时跳过。
2. 在分支和 discard 前采样两次光照贴图，并用相对位置的屏幕导数计算几何法线，按面朝向校正。排除退化面。沿法线向内偏移一点验证接收方块，向外偏移约 0.002 格作为射线起点，结合整格平面测试防止误认植被。R196 先绕 X 轴旋转天体角，再绕 Y 轴旋转 −90°，太阳方向为 `(-sin(angle), cos(angle), 0)`。
3. 仅白天、有效天空、朝阳、在范围内且有天空光贡献的片元发射射线。[两层 DDA](src/main/shaders/dda.glsl) 沿单位向量先检查区段，再检查可能命中的区段内方块。24 格射程最多访问 7 个区段，任一区段内最多访问 46 个格子。遇到第一个遮挡物、未知页或射程终点立即返回。轴方向为零时单独处理，避免 `0 × ∞`。相同跨格距离的轴同时推进，角点仅接触不算穿入。
4. 返回命中、无遮挡或未知三态。未知保留原版。对命中距离接近上限和视点接收半径末端做淡出，避免边界硬切。阴影只影响 lightmap 中估算的天空贡献，不改 alpha、原版 AO、纹理或雾公式。

```glsl
// R196 以 (brightness + 8) / 256 采样。L0 在相同方块光下取最低天空光行。
vec3 L  = texture(lightmap, lightCoord).rgb;
vec3 L0 = texture(lightmap, vec2(lightCoord.x, 0.5 / 16.0)).rgb;
vec3 skyPart = max(L - L0, vec3(0.0));
vec3 shaded = L - skyPart * clamp(shadowWeight, 0.0, 0.6);
```

本地 `EntityRenderer.updateLightmap` 以 16 行、16 列构造光照表，行与天空亮度有关，列与火把亮度有关。表内还有非线性处理，上述差值仅是视觉近似。初始阴影限幅 60%，保留部分天空光。夜视、无天空维度、闪电、夜间和非 16 × 16 的光照贴图绕过。测试固定方块光并改变天空光，必须证明天空贡献为零时颜色保持不变。

### 阶段 D 的形状和局部光

- `scope.voxels(x, y, z, true)` 选用 240 字节的头部。`Voxels.details` 复制四组树叶图集矩形和四组火焰位置及亮度。每页保留原有标签和占用位，追加每格一个字节，共 4624 字节。单份缓冲 2,367,728 字节，两个在途帧合计 4,735,456 字节。普通 `grid` 和 `voxel` 继续使用下节的小布局。
- [VoxelShape](src/main/java/org/moddedmite/fishloader/builtin/raytracing/scene/VoxelShape.java) 用 0 表示已占用的完整立方体，1 至 4 表示树叶品种。16 至 31 的低四位记录栅栏向西、东、北、南的连接。32 和 48 分别表示下半砖和上半砖，低四位指出另一半被楼梯占用的四分格。编辑边界方块也会重读邻段，区块装卸会使相邻连接失效。
- [单格求交](src/main/shaders/shapes.glsl) 将子盒命中限制在格子进出口和射线终点之间。树叶只采样入射面一次，按当前图集的第 0 级透明度裁切。快速树叶贴图可能完全不透光。按 1/16 格对齐接收面，暂不处理任意模型。
- [TorchLights](src/main/java/org/moddedmite/fishloader/builtin/raytracing/scene/TorchLights.java) 随区段发布和失效更新。每帧选择距相机 24 格内最近的四个 `Block.torchWood`，包含墙上的火把。按火焰到接收面的距离分配权重，射程不超过 12 格或该方块发光等级。第三次光照表采样把方块光列置零，差值估算局部光。只有遮挡命中时才按权重扣除，最多扣 65%。不改世界亮度、刷怪条件或服务器数据。
- 原版光照表没有逐光源信息，附近的熔岩等其他发光体可能被一起压暗。超过四盏时选择集合会随视点切换。手持火把、移动实体、彩色透射和间接光尚未接入。

### 管线和编译约定

保留原有 set 0 基础纹理、set 1 光照贴图和 set 2 绘制状态。仅光照变体增加 set 3、binding 0 的只读 `std430` 存储缓冲，顶点和片元阶段可读。112 字节头部依次为逆视图矩阵、绝对区段坐标、区段内视点偏移和太阳参数。随后是 512 个连续的 528 字节页，每页为 16 字节标签和 512 字节位图。单个缓冲共 270448 字节。标签第四个整数为零时表示未知。其余情况包含八个 4 位高度上界，每个覆盖沿 Z 轴连续的两格。15 表示上界 16，已知空页写入 1，最多多检查一层空气。太阳方向的 Z 分量为零，射线高于对应上界后可跳过该区段。布局常量用测试核对。先检查设备描述符数量、缓冲范围和阶段限制。

根工程以 `legacy.vert/frag` 为模板，通过固定插入点和受控的模块源码清单生成光照版本。顶点包含普通和 `TERRAIN_BATCH` 两种，两者只访问头部公共字段。`lighting` 使用单独的 `legacy-lighting.frag.spv`。编译任务声明全部 GLSL 输入，输出稳定路径，禁止将开发机绝对路径写进发行包。普通管线继续使用原有 SPIR-V 和三个集合。光照变体创建失败时只禁用这项特效。

## 7. 运行模式和失败处理

沿用 `fish.renderer` 决定基础渲染器。支持 `off`、`debug`、`grid`、`voxel`、`lighting`、`compute`、`native`、`native-water`、`native-gi`、`water`、`gi`、`quality` 和 `auto`。Gradle 已向客户端与地形基准转发 `fish.rt.mode` 和 `fish.debug.disableModIds`。

| 请求或情况 | 执行结果 |
|---|---|
| 服务端，或通过现有 `-Dfish.debug.disableModIds=fish-raytracing` 禁用模块 | 不激活模块，不注入该模块的游戏 Mixin |
| `-Dfish.rt.mode=off` | 在模块规划时跳过注入，不读区块，不分配光追 GPU 资源 |
| 基础后端为 OpenGL，含自动回退 | 保持 OpenGL，不加载 Vulkan 或 Metal 类来探测光追 |
| `debug` | 在支持的客户端标记第 0 遍合格的区块网格 |
| `grid` | 读取当前客户端世界并在合格的第 0 遍地形上显示体素坐标图 |
| `voxel` 或 `auto` | 满足能力约束时使用体素阴影。否则保留基础 Vulkan，记录单次原因 |
| `lighting` | 阶段 D，增加形状与树叶透明度查询、最多四盏放置火把的遮挡 |
| `compute` | 半宽半高追踪并合成阶段 D 的太阳和火把阴影。管线不可用或地形范围不连续时使用 `lighting` |
| `native` | 与 `compute` 相同的光照范围。白天使用 Metal 或 KHR Ray Query。设备不支持、原生管线创建失败或场景超过预算时使用体素阴影 |
| `native-water` | 原生太阳阴影和静水反射。反射管线不可用时水面继续使用体素求交 |
| `native-gi` | 在 `native-water` 基础上为漫反射的第一段射线启用原生求交。二次命中点到光源的可见性仍用体素求交 |
| `water` | 在 `compute` 基础上为静水顶面增加一条反射射线。水面管线创建失败时保留原版水面 |
| `gi` | 在 `water` 基础上追踪一次漫反射。计算路径不可用时跳过 GI，保留片元阴影与可用的反射 |
| `quality` | 在 `gi` 基础上启用太阳圆盘采样、天空光、波动反射和更严格的历史筛选。只走 Vulkan 体素路径 |
| 后续 `query`、`metal`、`pipeline` | 仅显式请求或该设备已通过验证时尝试。初始化失败优先回到体素，再回原版 |
| 参数未知、必要注入点缺失或布局版本不符 | 提示请求值和实际模式，关闭效果。关键注入覆盖率由构建测试把关 |
| 运行时发生设备丢失 | 终止损坏的提交，沿宿主错误处理流程恢复或退出。不能继续在丢失的设备上重试 |

首版只在启动时切换模式。后续画质参数可以在帧边界改变。需要新设备特性的切换先提示重启。日志区分用户请求、实际基础后端、最终光照路径、缺失能力和被跳过的原因。现有 `fish.vulkan.macPresenter` 只控制呈现，不作为光追开关。

## 8. Mac 和 Windows 的演进路线

### 先把照明与相交解耦

首版 GLSL 函数返回到首个遮挡物的距离，未知与未命中各有独立返回值。阶段 D 起逐步加入统一的查询输入（原点、方向、最大距离、遮挡类别）和输出（状态、距离、法线、材质索引）。体素后端读取页，几何后端读取三角形与实例。它们共用区段版本和材质语义，保留各自适合 GPU 的物理布局。

完整方块继续走 DDA。楼梯、台阶、栅栏可用一组局部 AABB 测试射线在当前格内的区间。树叶和裁切纹理要补 UV 与 alpha 规则。连续流体、实体和模组自定义模型先排除，再通过实际网格接入。仅靠可见绘制列表会漏掉屏幕外遮挡物，应在区段构建或快照阶段获取覆盖范围内的几何。

### 阶段 E 的公共渲染路径

- [Swapchain](../../src/lwjgl3/java/org/lwjglx/vulkan/Swapchain.java) 先确认第 0 遍地形连续、全视口且共用一个图集，检查计算队列、独立混合及附件格式。段内有传输、清深度、异类绘制或第二图集时回到片元路径。预先创建所需的管线，防止同一段中途改变附件数。
- [TerrainTargets](../../src/lwjgl3/java/org/lwjglx/vulkan/TerrainTargets.java) 在原画面外增加三个全分辨率附件。RGBA32F 保存相对位置、面方向和形状标志，两个 RGBA8 保存经材质和雾衰减后的天空光与方块光贡献。相对位置可直接用于深度比较，原 D32 保持深度附件用途。两份半分辨率 RGBA32UI 交替保存接收点、标志、权重和累积次数。1920 × 1080 下这五张纹理共 66,355,200 字节，驱动分配另计。
- [shadow.comp](src/main/shaders/shadow.comp) 使用 8 × 8 工作组，在每个 2 × 2 区域内按四帧周期轮换采样位置。复用阶段 D 的 DDA 和子形状求交。按前一帧投影和区段偏移重投影，检查视锥、法线、形状、平面与位置距离。置信度最多按四个样本计算，此后新样本权重为 1/4。
- [ComputePipeline](../../src/lwjgl3/java/org/lwjglx/vulkan/ComputePipeline.java) 在队列提交成功后才推进历史。世界或资源切换、页修订、光源变化、相机沿任意轴跃迁至少四格、漏帧和交换链重建会拒绝旧历史。页变化暂按整个窗口失效，高频编辑时可能出现边缘噪点。
- [composite.frag](src/main/shaders/composite.frag) 按接收面筛选四个相邻样本，反向相减混合只扣除原画面中的遮挡贡献。用 synchronization2 在同一条图形队列上排序附件、计算和采样，合成后以 LOAD 接回颜色与深度。实体、透明层和界面继续按原顺序绘制。空闲一轮且已退出地形绘制后释放计算目标。

### 阶段 E 的反射路径

- [WaterMaterials](src/main/java/org/moddedmite/fishloader/builtin/raytracing/game/WaterMaterials.java) 每帧读取静水和 14 种常见方块的图集矩形以及当前天空色。只在请求反射时为每个在途帧追加 256 字节。水面使用形状码 5，遮挡位保持清零。带贴图的完整方块使用 64 加材质索引，写入阴影历史前恢复为完整形状码 0。
- 透明层只读本帧同一相机的体素。快速画质在排序绘制时生效，精细画质跳过颜色掩码为零的预写，在显示列表回放时生效。原有深度、透明度、混合和雾处理保持不变。
- [water.glsl](src/main/shaders/water.glsl) 同时检查法线、水体标记、静水贴图和观察方向。每个合格片元沿镜面方向追踪至多 24 格，最后 4 格渐隐。命中时按入射面采样方块图集，已知畅通时使用天空色，经过未知区段则保留原色。掠射角下倒影更强。反射直接在透明层计算，不读屏幕颜色或阴影历史。
- 当前按默认元数据的侧面贴图和水面处的光照估算倒影，未收录的完整方块、栅栏和台阶沿用石材或木材近似。树叶使用原有透明度测试和估计色调。暂不反射实体、玻璃、粒子或云，不处理斜流水面、水下视角、折射或多次反射。

### 阶段 E 的漫反射路径

- [indirect.glsl](src/main/shaders/indirect.glsl) 在半分辨率阴影派发内为每个合格采样点发射一条余弦加权的半球射线。接收半径 16 格，最后 4 格淡出。反弹距离 6 格，超过 3 格开始衰减。每个采样点使用不同的序列偏移，256 帧循环。
- 只从完整方块采集反弹光。沿命中面法线偏移后检查太阳可见性，并在四个候选火把中选预计贡献最大的一个检查遮挡。光源在背面、光路穿过未知页或遇到遮挡时不计该光源。子形状和树叶可遮挡，不提供反弹颜色。贴图和水面共用 [albedo.glsl](src/main/shaders/albedo.glsl)，未收录的方块用石材近似。
- 沿用两张半分辨率历史图。GI 接收点以标志位 11 标记，每轴使用 20 位定点位置（1/8192 格）和 12 位间接光分量，直接阴影权重仍各占 8 位。间接光时间权重最低为 1/15，直接阴影为 1/4。材质表 UV 变更也会拒绝旧历史。
- 两张光照附件的 alpha 通道共同保存 RGB565 接收面颜色，包含雾和透明度衰减。[bounce.frag](src/main/shaders/bounce.frag) 先在 3 × 3 邻域筛选同平面和形状的间接光，再乘全分辨率接收面颜色，通过加法混合叠加，不改动深度或输出 alpha。没有太阳和候选火把时跳过反弹。当前使用游戏颜色空间的近似值，快速移动或高频编辑导致历史失效时可能出现噪点。

### 阶段 F1 原生求交探针

在仓库根目录用 Java 25 运行。探针独立创建设备，不加载游戏、不打开窗口、不读取存档。macOS 需要本机的 Xcode 命令行工具和 Metal 框架。

| 平台 | 命令 | 本轮覆盖 |
|---|---|---|
| macOS | `sh gradlew probeNativeRays` | Apple M2 Pro 通过 Metal 求交、共享时间线、提前退出和离屏尺寸重建 |
| Windows | `.\gradlew.bat probeNativeRays` | Java 和 GLSL 已在 Mac 编译，未在支持 KHR 的设备上执行 |
| Mac 强制尝试 KHR | `sh gradlew -Dfish.probe.khr=true probeNativeRays` | M2 Pro 报告缺少 `VK_KHR_acceleration_structure` 和 `VK_KHR_ray_query`，跳过求交 |

[RayProbeDevice](../../tests/graphics/lwjgl3/java/org/lwjglx/vulkan/RayProbeDevice.java) 枚举每块 GPU，检查 Vulkan 1.4、图形兼计算队列、同步和平台特性。无可用设备时打印 `SKIP`。只有看到六组 `verified`（三组 `TRIANGLE` 和 `EDITS`、`SUN`、`DRAIN` 各一组） 且进程成功退出才算通过。若已选中设备但求交、导出或像素不符，测试失败。Gradle 为探针进程设置了 60 秒超时。探针着色器和 Metal 动态库输出到 `build/ray-probe`。macOS 客户端在手动启用任一原生模式时复用此动态库，动态库尚未打入客户端 JAR。

[NativeRayProbe](../../tests/graphics/lwjgl3/java/org/lwjglx/vulkan/NativeRayProbe.java) 先在 37 × 19 的目标上提交生产者并提前释放，随后按 64 × 32、129 × 67、64 × 32 重建离屏资源。每组 16 帧，两个帧槽轮流复用。[rays.comp](src/test/shaders/rays.comp) 将逐帧平移的射线起点写入 RGBA32F，方向固定为负 Z。三角形位于 Z = 0 的平面。另一遍 Vulkan 计算采样 R32F 距离，全部提交后按组读回。CPU 按三角形边界逐像素检查，命中距离应为帧号加 2，未命中为 −1，容差 0.0001。输入避开恰落在三角形边界的射线。

M2 Pro 共核对 203,824 条射线，其中命中 26,312 条，未命中 177,512 条。测试使用单个固定三角形，未测真实区段的加速结构构建开销、窗口交换链重建、实体或游戏帧时间。同一条命令还会运行下面的区段测试。

### 阶段 F2 区段表面与距离对照

[SectionSurface](src/main/java/org/moddedmite/fishloader/builtin/raytracing/scene/SectionSurface.java) 接收阶段 C 的 128 字占用页，拷贝临时数据。每个完整方块只输出外露面，每个面两个三角形。页变化时标记本页和六个邻页，按完整区段坐标检查槽位，复用未改变的局部网格。快照保存局部网格和相对相机区段的平移量。未知区段共享一个由 12 个三角形组成的包围盒，实例编号排在所有已知方块之后，先遇到未知页返回 −1。仅覆盖从已知空气中发射且位于窗口内的射线。

[RayTerrain](../../tests/graphics/lwjgl3/java/org/lwjglx/vulkan/RayTerrain.java) 在约 −2400 万格处构造两堵跨区段的墙。通过同一个 `VoxelWindow` 向网格与 `TerrainLightingData` 发布数据。GPU 上用原生求交与 [dda.glsl](src/main/shaders/dda.glsl) 分别追踪垂直于墙面和向左右倾斜的射线，CPU 独立计算射线和墙体包围盒的交点。三者两两距离误差必须小于 0.0001 格，畅通返回 24。每组 32 × 32 像素、16 帧。

| M2 Pro 场景 | 重建已知页 | 完整方块三角形 | 命中 | 畅通 | 未知 |
|---|---:|---:|---:|---:|---:|
| 前后墙 | 512 | 4,508 | 9,920 | 6,464 | 0 |
| 拆掉前墙 | 28 | 2,796 | 9,792 | 6,592 | 0 |
| 重建前墙，中心区段卸载 | 27 | 3,724 | 5,592 | 6,464 | 4,328 |
| 重新加载 | 28 | 4,508 | 9,920 | 6,464 | 0 |

首帧读取完整窗口，随后每次重读 6 页。上表保留 F2 的分组数据。F3 把四种状态按帧交替，连续循环 16 次，共核对 65,536 条射线。

### 阶段 F3 两帧之间复用加速结构

[RayStructures](../../src/lwjgl3/java/org/lwjglx/vulkan/RayStructures.java) 为每份非空区段网格创建底层加速结构（BLAS），顶层加速结构（TLAS）按实例记录相对平移。重读区段得到相同外露面时沿用原有顶点数组。若实例列表和位置也不变，可以复用整个 TLAS。两个帧槽各自保留正在使用的版本。只有某个槽的合成前采样命令完成后，才复用该槽的命令缓冲、描述符和体素数据。替换时先回收无人引用的 TLAS，再释放两个版本都不再需要的 BLAS。

探针先提交相邻两帧的射线，再提交两帧的 Vulkan 采样。每个槽在复用前等待自己的围栏，整组结束才读回距离。以下是 M2 Pro 的离屏结果，计数取自应用层缓存，驱动内部的实际显存占用尚未测量。BLAS 复用列只统计新建 TLAS 时复用的区段，整个 TLAS 直接复用单独计数。

| 测试 | 帧数 | BLAS 新建 / 复用 / 释放 | TLAS 新建 / 复用 | 距离验证 |
|---|---:|---:|---:|---|
| 静态三角形，每组 | 16 | 1 / 0 / 0 | 1 / 15 | 三组共 203,824 条 |
| 交替修改与卸载 | 64 | 175 / 464 / 156 | 49 / 15 | 35,224 命中，25,984 畅通，4,328 未知 |
| 太阳方向与相机跨区段 | 16 | 15 / 105 / 0 | 8 / 8 | 9,920 命中，6,464 畅通 |
| 清空并恢复 | 16 | 60 / 0 / 60 | 4 / 4 | 4,992 命中，11,392 畅通 |

- `SUN` 将两堵墙旋转成水平平台，向上发射固定 Z 的垂直和斜向射线。每两帧跨过一次 X 区段边界，同时平移射线起点。15 份局部网格只构建一次。
- `DRAIN` 在两帧有方块和两帧已知全空之间交替。8 个空帧跳过原生派发，Vulkan 直接返回畅通并推进时间线。两个槽都清空后，检查缓存中没有残留区段。未知页仍然参与求交。
- 以上均为合成区段，只覆盖完整方块。真实世界和复杂形状由 F4 对照。

### 阶段 F4 游戏地形阴影

[RayTracingSession](src/main/java/org/moddedmite/fishloader/builtin/raytracing/game/RayTracingSession.java) 从同一批体素更新生成区段外露面，只把顶点和相对平移数组传给渲染器，避免游戏和渲染器分别加载实例类型。太阳沿 XY 平面向上照射。根据接收半径和射程各 24 格剔除不可能命中的区段。未加载区段共享一个盒子，命中时保留原光照。场景超过 50 万个三角形或没有有效遮挡物时跳过原生派发。超预算后仅在区段发生变化或相机跨区段时重试。

[NativeSun](../../src/lwjgl3/java/org/lwjglx/vulkan/NativeSun.java) 复用地形接收点和每个 2 × 2 像素块的轮换采样。在 Mac 上，Vulkan 提交地形绘制后发信号，Metal 写入半宽半高的命中距离，Vulkan 等待完成并继续合成。Windows 在 [shadow.comp](src/main/shaders/shadow.comp) 内查询 TLAS。两条路径共用历史累积和边缘重建。射线从非空格出发或命中异形方块的外包面时，由 DDA 重新判断形状、叶片透明度和后方遮挡。火把始终用 DDA。此模式不含水面反射和 GI。

用 `sh gradlew -Dfish.rt.mode=native -Dfish.vulkan.terrainBatch=true probeTerrainLighting` 检查像素和实际派发。Vulkan 测试要求原生派发生效，覆盖完整方块、部分方块、树叶、历史拒绝和窗口重建。实机测试复用阶段 C 的命令，分别换成 `-Dfish.rt.mode=compute` 和 `-Dfish.rt.mode=native`。检查报告的 `native sun` 数量及日志中的平台，避免把全程回退的数据计入原生结果。

R196，Apple M2 Pro，Vulkan 1.4.350，Java 25，1920 × 1080，地形合批，直接呈现，限 120 FPS。每组单跑一次，预热 600 帧后统计 `shadow` 路线 3,000 帧，单位毫秒。GPU 时间覆盖帧内跨 API 等待。

| 模式 | 整帧 P50 / P95 | CPU P50 / P95 | GPU P50 / P95 | 循环至呈现 P50 / P95 |
|---|---|---|---|---|
| compute | 8.346 / 10.427 | 1.922 / 9.942 | 3.692 / 4.157 | 10.517 / 11.954 |
| native，裁剪前 | 8.343 / 10.600 | 1.995 / 10.405 | 4.661 / 5.058 | 10.573 / 11.917 |
| native，裁剪后 | 8.343 / 10.105 | 1.925 / 9.680 | 4.654 / 5.886 | 10.560 / 11.699 |

- 含预热共 3,593 次阴影计算，其中 3,533 次使用 Metal。裁剪后 BLAS 创建数由 1,431 降至 532，峰值存量由 380 降至 113。TLAS 构建 84 次，复用 3,449 次。两张 R32F 距离纹理共 4,147,200 字节。VMA 采样峰值从体素方案的 166.36 MB 到原生的 170.80 MB，不含 Metal 单独分配的加速结构和临时缓冲。
- 裁剪后的五张截图与 `compute` 逐像素比较。清晨、拆柱、屏外投影、午后分别有 63、0、336、1,428 个 RGB 像素不同，单通道最大绝对差为 2（8 位）。夜间有 629,582 个像素不同，最大差为 2。夜间两组都使用体素火把，独立进程的截图存在亮度差异。
- 另跑 `-PprofileRoute=lighting -PprofileFrames=300`，含预热共 893 次阴影计算，673 次使用 Metal。两张白天形状截图分别有 4,731 和 5,864 个像素不同，单通道最大差分别为 4 和 12。GPU 中位数为 4.581 毫秒，体素对照为 3.897 毫秒。
- 本机未启用 Vulkan 验证层，Windows KHR 和 R195 待实机验证。两条路线都未观察到原生路径的 GPU 时间收益，继续手动启用。

### 阶段 F5 静水和一次漫反射

- `native-water` 和 `native-gi` 使用完整的 8 × 8 × 8 区段窗口。水面射线可以沿任意水平方向传播，不能沿用太阳方向的裁剪。几何仍受 50 万三角形预算限制。两种模式都需要至少五个 Vulkan 描述符集合。缺少原生能力时分别沿用 `water` 和 `gi` 的体素管线。
- [native.glsl](src/main/shaders/native.glsl) 根据命中距离在原始体素页定位材质。贴近边界、经过非完整方块和起点不在已知空气内的射线可以退回 DDA。未知区段保持原色或不贡献间接光。Windows 直接在透明片元和计算着色器里查询同一份 TLAS。
- macOS 上，[NativeWater](../../src/lwjgl3/java/org/lwjglx/vulkan/NativeWater.java) 在原生派发前将静水顶面位置写入全分辨率纹理，不改动游戏深度。附近无水或没有合格的透明地形绘制时跳过。Metal 对每个有效水面像素追踪最多 24 格，在同一次提交中完成太阳和间接光求交。透明地形正式绘制仍执行原来的深度、雾和混合。若同一像素处有多个水面，仅位置匹配的层使用 Metal 距离。
- GI 使用半宽半高的采样点，追踪一条最长 6 格的余弦加权半球射线。Metal 将位移向量和太阳距离一起返回，保持命中方向一致。[indirect.glsl](src/main/shaders/indirect.glsl) 继续使用 DDA 计算命中点至太阳和火把的可见性，并复用原有材质采样、历史累积和合成。夜间有火把时也能反弹。
- 1080p 下，Metal 两种新模式比单独原生阴影多一对全分辨率纹理（RGBA32F 和 R32F，共 41,472,000 字节）。GI 将两个帧槽的半分辨率输出从 R32F 扩展到 RGBA32F，另加 12,441,600 字节。没有水的帧也保留已分配的纹理。VMA 报告不统计 Metal 加速结构和临时存储。

#### 测试与复现

使用 `sh gradlew -Dfish.rt.mode=native-gi -Dfish.vulkan.terrainBatch=true probeTerrainLighting`。原生测试要求进入相应的 GPU 路径。13 帧水面测试覆盖跨区段倒影、移除遮挡、未知页、上下半砖、叠层深度冲突和相机不匹配。60 帧 GI 测试检查红蓝墙、拆墙、遮光顶棚、单独火把、无光源和历史失效。可用 `native-water` 单测反射。

实机对照沿用阶段 C 的配置，分别选 `-PprofileRoute=water` 和 `-PprofileRoute=gi`，每条路线用下面两种模式各运行一次。R196、M2 Pro、1920 × 1080、直接呈现、120 FPS 上限，开启合批选项，预热 600 帧后采样 3,000 帧。帧时单位为毫秒。

| 路线 | 模式 | GPU P50 / P95 | CPU P50 / P95 | 整帧 P50 / P95 | VMA 峰值（MB） |
|---|---|---|---|---|---|
| 水面 | water | 5.168 / 6.666 | 1.365 / 9.070 | 8.339 / 9.505 | 160.57 |
| 水面 | native-water | 5.373 / 6.783 | 1.648 / 9.350 | 8.342 / 9.871 | 206.06 |
| 砖墙 | gi | 5.192 / 6.685 | 1.608 / 9.615 | 8.341 / 10.173 | 166.33 |
| 砖墙 | native-gi | 5.799 / 6.790 | 1.860 / 9.504 | 8.342 / 9.788 | 226.74 |

- 报告的 `native water` 和 `native GI` 统计启用相应路径的帧数，包含预热。水面路线有 3,590 帧原生水面处理，砖墙路线有 3,593 帧原生 GI。增加附近水体筛选后，砖墙路线的水面处理从 3,589 帧降到 140 帧。帧计数不能表明单帧实际命中多少条射线。
- 水面纹理有动画，两次运行的画面有差异。砖柱倒影范围取左上角 (775, 534) 起 120 × 170 像素。拆柱前原生与体素的平均 RGB 分别为 (78.95, 89.21, 120.71) 和 (78.94, 89.22, 120.74)，拆柱后分别为 (80.38, 105.71, 157.47) 和 (80.39, 105.73, 157.51)。
- 砖墙路线使用阶段 E 的石地区域。清晨原生与体素的平均 RGB 分别为 (128.53, 125.91, 125.14) 和 (128.72, 126.04, 125.26)。全图有 459 个像素的单通道差超过 10，最大差 42。拆墙后两张截图逐像素一致。不能据此推断所有采样帧或运动中的画面等价。
- M2 Pro 上两条路线的 GPU 中位数分别增加 0.205 和 0.607 毫秒。固定相机、单轮限帧结果不支持开启自动选择。Windows 已编译 KHR 着色器，实机验收和 Vulkan 验证层检查待完成。

### 阶段 G 画质模式

`quality` 沿用体素网格、半分辨率追踪和两张历史贴图。选择这个模式会同时打开下面四项效果。原生路径仍保留 F5 的采样和合成方式。

- **太阳半影**。[shadow.comp](src/main/shaders/shadow.comp) 每个有效采样点向太阳圆盘发出两条对称射线。圆盘角半径约 1.55°，用于强调远离接触面的柔和轮廓。只对地平线上方且朝向接收面的样本求平均。太阳高度和雨量仍由游戏端控制。
- **时域降噪**。优先使用同一投影位置的历史采样。偏移较大时在相邻四格里查找形状和面向相同、离当前世界坐标最近的样本。平面偏差须小于 0.003 格，距离小于 0.12 格。太阳阴影累积权重上限从 4 提到 12，火把保持 4。合成用 3 × 3 邻域，按屏幕距离和世界距离加权。网格、光源、相机和资源变化沿用原来的失效判断，天空单通道突变超过 0.06 也会清空历史。
- **天空环境光**。[indirect.glsl](src/main/shaders/indirect.glsl) 在有天空光照的接收面上复用向上的漫反射射线。24 格内全部已知且无遮挡时加入天空颜色，按方向、日照强度和距离衰减。材质反弹仍限制在 6 格。超出射程的遮挡无法判断。
- **水面波动**。[water.glsl](src/main/shaders/water.glsl) 用三组不同方向的波改变静水反射法线，保留原水面网格和透明排序。以世界坐标定位，空间周期 256 格，时间周期 800 个游戏刻。负坐标先对区段编号取模。掠射角和远端逐渐恢复水平法线。

使用 `sh gradlew -Dfish.rt.mode=quality -Dfish.vulkan.terrainBatch=true probeTerrainLighting` 做像素检查。合成场景在半影中心连续采样 16 帧，蓝通道为 187 至 188。移动到全影、删除遮挡、恢复遮挡和低太阳高度都检查第一帧颜色。天空测试检查已知空气、突变的天空颜色、未知区段和实心屋顶。水面测试检查相位变化、周期边界和负 2,400 万格位置的重复性。开启和关闭合批时结果一致。

#### R196 实机结果

复用阶段 C 的命令，分别选择 `-PprofileRoute=shadow`、`water`、`gi`，每条路线各用 `-Dfish.rt.mode=gi` 和 `-Dfish.rt.mode=quality`。M2 Pro，1920 × 1080，直接呈现，开启合批选项，120 FPS 上限，预热 600 帧后采样 3,000 帧。下表单位为毫秒，砖墙的 `gi` 基线沿用同机同参数的 F5 数据。

| 场景 | gi GPU P50 / P95 | quality GPU P50 / P95 | GPU P50 增量 | quality 整帧 P50 / P95 |
|---|---|---|---|---|
| 石柱投影 | 4.748 / 6.860 | 5.689 / 6.659 | +0.941 | 8.342 / 10.234 |
| 静水反射 | 5.552 / 6.705 | 5.843 / 6.447 | +0.291 | 8.343 / 9.933 |
| 砖墙间接光 | 5.192 / 6.685 | 5.685 / 6.664 | +0.493 | 8.343 / 10.360 |

清晨石柱截图中，在上侧阴影边缘的 X=910 和 X=1270 各取 16 像素宽的竖条，用 RGB 均值从明处到暗处变化的 10% 至 90% 估算过渡带宽度。近端和远端在 `gi` 下约为 2.4 和 2.3 像素，在 `quality` 下约为 5.4 和 9.8 像素。阶段 E 的砖墙石地区域平均 RGB 从 (128.7, 126.0, 125.3) 变为 (131.9, 130.2, 131.8)。

每组为单轮固定机位的地形采样，限帧会压低整帧时间差异。测试路线固定世界时间，水波随时间变化由单独的像素探针检查。快速转向、连续跨区段移动、Windows 和 R195 待实机复核。

### Windows

[KhrRayScene](../../src/lwjgl3/java/org/lwjglx/vulkan/KhrRayScene.java) 使用带设备地址的 VMA 缓冲，按设备上报的对齐要求分配临时存储。按需构建区段 BLAS，再使用相对平移构建多实例 TLAS。构建及后续计算读取通过同一队列上的屏障排序。槽位围栏完成后释放临时构建缓冲。[query.comp](src/test/shaders/query.comp) 使用内联 Ray Query。参见 [Khronos 加速结构构建规范](https://docs.vulkan.org/refpages/latest/refpages/source/vkCmdBuildAccelerationStructuresKHR.html)。

[KHR 光追指南](https://docs.vulkan.org/guide/latest/extensions/ray_tracing.html) 将射线查询和独立管线区分开来。第一步只在已有光照着色器中替换相交函数。Windows 实机目前未验证。

1. 在 `vkCreateDevice` 前确认模块激活、用户选择和平台策略。现有 [BuiltinPlan](../../src/main/java/org/moddedmite/fishloader/builtin/BuiltinPlan.java) 先于游戏渲染执行，硬件阶段需将有效请求传给渲染器，不能等到首个世界回调再启用扩展。多显卡记录全部候选及拒绝原因，保留基础设备回退。
2. Vulkan 1.4 基线下检查 `VK_KHR_acceleration_structure`、`VK_KHR_deferred_host_operations` 和 `VK_KHR_ray_query`，并核对 `bufferDeviceAddress`、`accelerationStructure`、`rayQuery` 特性及队列能力。设备地址同时配置 VMA 和对应缓冲用途。独立管线另查 `VK_KHR_ray_tracing_pipeline`、特性、着色器组步长和对齐。
3. 按区段生成局部几何和 BLAS，按相对世界原点构建 TLAS。只重建变化的区段，拓扑改变时重建。仅在更新标志和几何约束允许时更新。跟踪 scratch 峰值、上传成本以及构建到查询的同步。替换后延迟释放仍被旧 TLAS 使用的资源。
4. 优先在同一队列建立正确基线。实体、异步构建、压缩和独立光追管线分别验证。普通 KHR 路径无需 DLSS 或专有 SDK。

### macOS

本机 Apple M2 Pro 搭配项目的 LWJGL 3.4.3 / MoltenVK 报告 Vulkan 1.4.350，未暴露 KHR 加速结构、Ray Query 或 RT Pipeline。独立 [MetalProbe.m](../../docs/ray-tracing/MetalProbe.m) 以 Metal 构建一个三角形并发射两条射线，距离为 2 和 −1，分别对应命中和未命中。该结果仅验证原生 API 的基本可用性。M2 的 API 支持不能推断为专用硬件加速或游戏性能。[Apple Metal 射线求交](https://developer.apple.com/documentation/metal/ray-tracing-with-acceleration-structures) · [M3 GPU 说明](https://developer.apple.com/videos/play/tech-talks/111375/)

[MetalRayScene](../../src/lwjgl3/java/org/lwjglx/vulkan/MetalRayScene.java) 通过 [VK_EXT_metal_objects](https://docs.vulkan.org/refpages/latest/refpages/source/VK_EXT_metal_objects.html) 导出同一设备、两张纹理和每槽一个共享事件，使用 Java 25 FFM 调用 [MetalRays.m](../../src/lwjgl3/native/MetalRays.m)。桥接层核对纹理设备、尺寸、读写用途和格式，在同一条独立 Metal 队列中构建区段网格与 [Metal 实例加速结构](https://developer.apple.com/documentation/metal/mtlinstanceaccelerationstructuredescriptor)，探针执行 [trace.metal](src/test/shaders/trace.metal)，游戏执行 [shadow.metal](src/main/shaders/shadow.metal)。

Vulkan 写入后发出奇数值，Metal 等待该值，写完距离后发出下一偶数值。Vulkan 等待偶数值后再采样。每个槽独立推进时间线，整组结束后检查计数。每帧不做 CPU 读回或设备全局等待。退出时先清空 Vulkan 队列，再等 Metal 结束，最后销毁共享信号量和纹理。游戏沿用渲染器的 Vulkan 设备，现有 IOSurface 呈现路径保持原样。

后续需要验证客户端发布包和更多设备上的故障回退。M2 Pro 与具备硬件加速的 Mac 分别计时，将分段提交、跨 API 等待、额外纹理和加速结构构建纳入总成本。未证明净收益前继续使用 Vulkan 体素。

## 9. 开发顺序与验收

每个阶段单独交付、独立判断是否继续。阶段 A 至 G 已在 Mac 上验证 R196 的主要渲染路径，Windows 和 R195 实测待完成。

| 阶段 | 交付 | 通过条件 |
|---|---|---|
| A 模块接入 | 声明、接口、绘制范围调试色、开关 | 客户端激活正确。服务端、禁用、OpenGL 无新增 GPU 分配。调试色只覆盖目标地形 |
| B 世界数据 | 只读快照、位图、双帧槽同步和坐标调试图 | 放置、破坏、负坐标、卸载、传送及跨窗口无残影。近处单次修改在正常负载下目标两次成功提交内生效 |
| C 双平台阴影 | DDA、光照合成、基准数据 | 固定场景对照通过，两个平台分别记录帧时间和显存。未实测的平台继续标记待验证 |
| D 复杂形状与动态光 | 子方块 AABB、材质和发光体表 | 台阶空隙可透光，火把可遮挡。比较 CPU 参考结果。保留游戏光照逻辑 |
| E 独立光照阶段 | Compute、G-buffer、降噪 | 先用同一太阳阴影做等价对照，再分别增加水面反射和一次反弹 GI |
| F 平台加速 | Windows Ray Query、Mac 互操作原型 | 各平台单独决定是否采用。只为通过正确性和端到端预算的路径开放自动选择 |
| G 画质 | 柔和阴影、天空光、波动水面和时域降噪 | 近处投影清晰，远端逐渐变软。移动及拆建后无旧阴影，遮光处不引入天空能量，水波按世界时间循环 |

### 回归矩阵

| 场景 | 检查项 |
|---|---|
| 白天石柱、低角度阳光、屏幕外遮挡物 | 固定太阳方向，核对影子朝向、长度、边界淡出和轴向射线。防止自阴影及暗边 |
| 洞穴火把、夜视、无天空维度、下雨 | 天空贡献为零时颜色不变。特殊状态正确回退，火把照明不被整块乘暗 |
| 坐标 −1、0、15、16，大坐标，跨区段编辑 | 体素位号与 CPU 参考一致。连续两次回收同槽后旧页不能复活 |
| 快速移动、批量填充、传送、重进同维度、切换存档 | 旧版本不发布，队列有界，未知页保留原版，切换时不扫描未加载世界 |
| 地形批处理开关、第一与第三人称、F2、GUI、手持物、水面 | 两种批处理结果一致，透明层和界面不套用地形阴影，截图不重复提交 |
| 调整大小、最小化、恢复、资源重载、反复进入世界 | 无验证层错误，围栏顺序正确，显存回到稳定区间，旧会话引用清除 |
| 设备缺少能力、可选着色器缺失、关闭模块、OpenGL、专用服务器 | 降级原因清晰，基础后端可用，服务端不链接客户端图形类 |

### 性能测量和发布条件

- 复用 [已有地形基准](../../tasks.gradle) 的临时存档与固定路线。在同一设备、实际像素尺寸、视距、批设置、帧率上限与呈现模式下做 off / voxel 对照。Mac 记录 Retina 实际像素及 direct、copy、IOSurface，Windows 记录 GPU 与驱动。
- 每组建议预热 300 帧，静止和移动各采集 3000 帧，顺序交替，重复三轮。冷启动填充单列。基于 [FrameMetrics](../../src/lwjgl3/java/org/lwjglx/graphics/FrameMetrics.java) 的帧时间、GPU 时间和 VMA 数据，另记读取耗时、脏页积压、每帧上传字节、未知页比例及降级原因。原有整帧时间戳不能直接认作阴影耗时。
- 试验目标为 1920 × 1080 下 GPU 帧时间中位数增量不超过 2 ms，CPU 帧时间 P95 增量不超过 1 ms。禁用时新增光追 GPU 分配为零。这两个数值是评审目标。超预算先查过度绘制、读区段及内存访问，再决定缩小距离或切换半分辨率计算。
- 实施后先运行 `checkBuiltinIndex`、`checkBuiltinBaseline`、`checkRendererModes`、`smokeVulkanMenu`、`smokeAutoRenderer` 和模块单测，再做实际窗口测试。无 GPU 的链接测试无法证明阴影正确。R195 和 R196 各自保存注入覆盖记录，未验证版本不宣称支持。

## 10. 参考实现与复用范围

以下链接固定到本次阅读的源码提交。设计只借鉴方法，未引入第三方实现或二进制。若后续复制代码，须按文件核对许可及第三方来源。

| 项目 | 具体可参考的实现 |
|---|---|
| Prisma | [体素网格及三缓冲](https://github.com/ahlansantos/Prisma/blob/492ed67b28e3b0e4586cf10b55d53d87242ffdd4/src/main/java/com/prisma/voxel/VoxelGridManager.java#L197-L216) 与 [Metal 遍历](https://github.com/ahlansantos/Prisma/blob/492ed67b28e3b0e4586cf10b55d53d87242ffdd4/src/main/resources/assets/prisma/shaders/voxel_common.metal#L344-L422)。本设计改用区段脏页和首版单比特遮挡 |
| Minecraft-PTGI | [体素相交](https://github.com/MahoganyTown/Minecraft-PTGI/blob/bd88cdaf24c3491f14118180beec0ec3f8c60ef7/shaders/lib/tracing/raytrace.glsl) 与 [历史样本有效性](https://github.com/MahoganyTown/Minecraft-PTGI/blob/bd88cdaf24c3491f14118180beec0ec3f8c60ef7/shaders/lib/filtering/svgf.glsl#L1-L23)。直接读取客户端区段可省去阴影阶段重建体素 |
| Vulkanite Modified | [区段构建队列](https://github.com/sjrsjz/vulkanite-modified/blob/3075cb82230df50e9719b6882c652683d9c09f46/src/main/java/me/cortex/vulkanite/acceleration/AccelerationManager.java#L19-L54) 和 [BLAS 提交与临时资源回收](https://github.com/sjrsjz/vulkanite-modified/blob/3075cb82230df50e9719b6882c652683d9c09f46/src/main/java/me/cortex/vulkanite/acceleration/AccelerationBlasBuilder.java#L252-L311)。不引入 Iris 或 Sodium 依赖 |
| Radiance / MCVR | [TLAS 构建与更新判断](https://github.com/Minecraft-Radiance/MCVR/blob/6719d74e48e9073b5462a60b8779430150e36070/src/core/render/modules/world/main_render/submodules/world_prepare.cpp#L570-L611)。用于评估场景版本与更新策略 |
| Dirt RT | [光照与降噪数据流](https://github.com/sjrsjz/Dirt-RT/blob/234e9f16612874c6ae3eefe0029d744d2e49ce42/doc/shader_architecture.md)。用于后续漫反射、镜面反射分离及历史复用 |
| NVIDIA RTX Remix Minecraft | [地形资源分批回收](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft/blob/aca09afafe4e779d940c80fcac97d4b5daa51996/renderer-core/src/com/nvidia/rtxremix/minecraft/terrain/TerrainAssetRetirementQueue.java#L13-L35)。实际 Vulkan 资源释放仍由宿主提交完成信号决定 |
