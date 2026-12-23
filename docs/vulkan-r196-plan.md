# R196 Vulkan 性能优化计划

**先用一个 Mixin 改善移动时的慢帧，再根据实测决定是否加入另外两个。** 整个方案最多新增 3 个生产 Mixin 类，最多 2 处行为注入，新增 `@Overwrite` 和 `@Redirect` 均为 0。呈现与批绘制在渲染器内部完成。

本文是实施计划。基线为 `master` 的 `eb09b6c`（P5），参考 [PR #5](https://github.com/FishMITE/FishLoader/pull/5) 的 `62e87ea`。下文为设计目标，各阶段实现状态与已测数据见[实测记录](vulkan-r196-results.md)。

## 范围与取舍

- **只开发和验收 R196。** R195 继续走现有路径，保留启动、映射和安装支持。遇到具体兼容问题再处理，不安排双版本适配、跑分或发布门槛。
- 保留 SDL3、默认 OpenGL、显式 Vulkan 和 `auto` 初始化回退。新功能分项试验，初始全部关闭。服务端不注册新配置，不加载图形类。
- 保留 MITE 的区块选择、队列清理、显示列表编号和模组绘制顺序。不移植 PR 整套 GUI、实体、粒子、输入、网络或音频改造。不给 ASM 转换器添加游戏调度钩子来规避 Mixin 数量限制。
- 两个目标分开测。跑图看 1% Low、P99、地形追上玩家所需时间。静止与转向看取消帧末等待后的帧吞吐、提交时间和实际交给窗口系统的帧数。

### 决策依据

| 已有证据 | 设计影响 |
|---|---|
| [P5 固定视角](vulkan-p5.md) 的 R196 两后端整帧 P50 都接近 8.5 ms。当前 `Client.fpsLimit` 默认 120，两个 FPS Mixin 共用它 | 保持用户配置。基准仅跳过游戏循环末尾的等待，保留地形更新截止时间 |
| [历史预算实验](https://github.com/FishMITE/FishLoader/blob/5880ddf/docs/vulkan-p61.md) 的 R196 移动测试中，7 ms 加小批量收尾让 P99 从 16.32 降到 11.92 ms，但最老任务等待 P99 从 27.64 增至 37.00 ms | 先做可独立发布的批次预算，同时限制积压和首次加载损失 |
| 本地 P6 历史移动样本中，按整帧排序的最慢 30 帧有 29 帧区块更新超过 5 ms，29 帧调用了多次 `updateRenderers`，26 帧的上一轮末队列为空 | 限制同帧重复批次。预构建必须能看到本轮新增任务，不能只看上一帧剩余队列 |
| 同一份样本里，提交调用累计 7.02 s，整帧累计 13.55 s。[历史 P6.4](https://github.com/FishMITE/FishLoader/blob/5880ddf/docs/vulkan-p64.md) 减少重复状态命令后，1% Low 仍接近原值 | 单独对照 macOS 呈现。提交耗时只能提示等待位置，不能确定驱动内部原因 |

本地样本来自 M2 Pro、R196、854×480、关闭 VSync、跳过帧末等待的 3,000 帧相机移动记录。文件为 `build/world/benchmarkVulkanTerrain/frames.csv`，SHA-256 为 `7c7d7ebf6c0b8eb7b32fe69605c1e551a6fcab8b15570ba6c22b715290010e92`。该文件可能被后续测试覆盖，未标记精确提交。以上历史结果不能替代当前版本的复测。

## 三个 Mixin 的职责

R196 的 `EntityRenderer.renderWorld(float,long)` 有一处调用 `RenderGlobal.updateRenderers(EntityLivingBase,boolean)`，返回 false 且时间充足时会再调。后者有两处调用 `WorldRenderer.updateRenderer()`，分别处理近处或强制更新、远处重建。原版随后清理选中的队列项。**直接取消重建再把任务扔给线程池会丢失更新。**

| 编号 | 目标与手段 | 行为边界 |
|---|---|---|
| M1 | `EntityRenderer`，在 `renderWorld(FJ)V` 用一次 `@WrapOperation` 包住上述批次调用 | 每次先调用原方法一次。在这个调用方决定是否结束本轮循环。保留其他调用方看到的真实返回值 |
| M2 | `RenderGlobal`，用 `@Shadow` 读取 `worldRenderersToUpdate`，在 `updateRenderers` 里用一次 `@WrapOperation` 包住远处的 `updateRenderer()V` | 通过窄接口向 M1 提供只读候选。只有已就绪、通过复验且无冲突的结果能替代一次远处构建。其余情况调用原操作一次 |
| M3 | `WorldRenderer`，用 `@Shadow` 实现区段数据接口 | 只读位置、列表基址等必要字段，在渲染线程提交结果时同步必要状态。不拦截任何方法，不改 `markDirty`、`setPosition` 或 `stopRendering` |

**注册与检查。** 新配置放在 [地形模块](../builtins/fish-terrain/builtin.json) 的 Mixin 清单中。只在 R196 客户端请求 Vulkan 或 auto、且功能已开启时显式注册。实际执行还要检查当前后端。auto 回退 OpenGL 后原样调用，不能触发 Vulkan 类初始化。沿用 [项目的 MixinExtras](../builtins/fish-terrain/src/main/java/org/moddedmite/fishloader/builtin/terrain/game/mixin/TerrainLoopMixin.java)。

- M1 可单独启用。M2 可提前只提供队列读数，此时远处操作无条件交还原版。异步试验需要 M1 的批次上下文和 M2、M3 的配合。用 `try/finally` 清理上下文，重入直接走原路径。
- 用完整方法描述符与 `rebuild` 区段限定 M2，验证恰好命中一处。检查两种运行命名空间。遇到未知渲染修改、调用链被替换或目标形状不符时禁用对应优化。避免仅凭调用序号猜测远近。
- 扩展 [MixinProbe](../src/test/smokeTest/java/smoke/MixinProbe.java) 单独核对可选配置、实际命中及关闭时零应用。新增生产类、注入位置、字段访问和测试钩子分开列账。测试探针只打进测试包。

## 实施顺序

### 0　先建立可比较的基线 · 0 个新增 Mixin

1. 复现 `87c21f7` 覆盖的图集写错纹理问题。先加像素回归，若 P5 可复现，单独修复显示列表绑定与纹理写入顺序。将修复后的同一版本作为所有对照组。画面异常的跑分作废。
2. 从历史提交 `07f2b76`、`27943c5`、`5880ddf` 选择性恢复测试能力。保留 [现有 P5 命令](../README.md#desktop-verification)，扩展测试模组支持静止、转向、移动、停车和真实玩家跑图。按提交、参数和轮次归档，避免下次运行覆写。
3. 记录实际后端、帧缓冲尺寸、VSync、帧率上限、呈现模式、主线程 CPU、GPU 时间、区块批次数、重建数、等待队列、录制、上传、栅栏、获取图像、提交和呈现耗时。区分游戏循环、场景构建、GPU 提交和窗口发布编号。嵌套时间不相加。
4. 正常限帧与仅跳过帧末 `Display.sync` 分组测试。[两个 FPS 入口](../builtins/fish-performance/src/main/java/org/moddedmite/fishloader/builtin/performance/game/mixin/FpsUnlimit2.java) 共用配置，不能用直接填 0 模拟。基准开关不改变普通客户端。

交付物为 R196 基线、图像对照、原始逐帧数据和可重复的汇总脚本。若慢帧主要落在单次近处重建，先报告该比例，不能指望批次预算切断单次调用。

### 1　分配区块更新时间 · 累计 1 个 Mixin

M1 只负责调用边界。计时、队列观察和策略放进普通 Java 类。先用测试探针复跑历史的原版、7 ms、7 ms 加收尾三组，再决定生产候选值。

- 以渲染帧为单位累计所有批次耗时，不能每次调用重置。用独立帧序号，避免依赖仅在分析模式增长的 `FrameMetrics.frame`。强制截图标志在进入原方法前读取，因为方法内部会清除它。
- 第一批必做。首次加载稳定前、强制更新、截图、切换世界期间不缩减工作量。普通帧只在完整批次结束后决定是否再做一批，原版的更早截止时间仍有效。
- 首先测试初始队列连续 12 帧为空后启用。最老任务等待超过约 33/67 ms 时尝试分别增加 2/4 ms，剩余不超过 8 项时尝试增加 3 ms，两种补偿取较大值。**队列细节先由测试探针观测**。若生产只启用 M1，就用连续未完成帧数和批次耗时控制，不能假定它能看到私有队列。需要精确队列策略时提前引入 M2 的只读接口，仍计入总数。
- 在 60、120 FPS 和不限帧下分别验证。7 ms 是对照参数。生产候选需依据帧目标及上一帧非区块工作时间留出余量，连续积压时优先保证进度。

若单个 Mixin 已满足移动验收且异步收益空间很小，就保留这一版，跳过第 2 阶段。第 3、4 阶段均可独立评估。

### 2　远处区块预构建 · 最多 3 个 Mixin

参考 [SectionScheduler](https://github.com/FishMITE/FishLoader/blob/62e87ea/src/main/java/net/xiaoyu233/fml/vulkan/render/terrain/SectionScheduler.java) 和 [SectionSnapshot](https://github.com/FishMITE/FishLoader/blob/62e87ea/src/main/java/net/xiaoyu233/fml/vulkan/render/mesh/SectionSnapshot.java)。保留原版队列所有权，分两步验证。

**先旁路计算。** M1 在第一批开始前及后续批次之间，经 M2 限量查看当帧队列。只选远处、邻域已加载且可安全处理的候选，保留第一批同步工作的时间供后台并行。测试阶段仍由原版完成所有重建。记录原版选中前的就绪率、重复计算量、输入复验成本及网格差异。若预构建加复验的主线程成本抵消收益，则停止，不接管绘制。

**再按需采用。** 任务按下列顺序流转。

1. 渲染线程抓取 16³ 区段和两格边界，包含完整扩展方块 ID、元数据、光照、生物群系、纹理坐标与渲染选项。任务键包含世界和资源代次、网格代次、区段坐标、槽位与请求序号。只向后台传不可变值。捕获不得触发加载新区块。
2. 首版只处理可精确复现的原版不透明标准方块。每个工作线程使用独立顶点缓冲和纯数据生成器。禁止访问实时世界、全局 `Tessellator.instance`、`Chunk.isLit`、GL/Vulkan 或未知模组回调。遇到特殊方块、方块实体、液体、透明层、未验证的光照或邻域依赖，整段走同步路径。
3. 从 1–2 个线程、每线程最多 2 个在途任务开始试验。固定快照及结果内存上限，重复请求合并。请求过期、队列满、工作线程失败或结果未到时立即放弃优化。渲染线程不等待后台任务。
4. M2 在原版选中远处区段时重新核对世界、槽位、坐标、资源、最新请求和所有输入。R196 在 `needsUpdate` 已置位时可能合并后续变更，单看 `markDirty` 次数会漏更新。首版逐项复验快照及边界，无法证明一致就执行原操作。
5. 命中时先准备完整替换数据，再一次提交。保持两层列表编号、局部坐标变换、光照、`skipRenderPass`、`isInitialized`、`needsUpdate`、统计与旧方块实体移除语义。无法处理旧方块实体时也走原版。保留遮挡盒列表。提交前失败可回原操作，禁止在部分写入后重复执行。
6. 使用 [现有世界释放入口](../src/lwjgl-transform/java/net/xiaoyu233/fml/classloading/Lwjgl3Transformer.java) 和渲染器关闭入口使旧任务失效。检测网格数组替换、图集重建及资源重载，无法可靠判断代次时关闭预构建。迟到结果只回收内存。旧 GPU 缓冲等最后使用它的帧栅栏完成后释放。

`main` 与 `lwjgl3` 是独立源码集。游戏对象、候选筛选和字段操作留在游戏侧，网格安装和 GPU 生命周期留在客户端桥。使用只传基本类型和顶点数据的窄接口，启动时解析一次，校验 Knot 类加载边界。服务端和缺 Vulkan 库的客户端不得链接可选实现。

### 3　macOS 呈现对照 · 不增加 Mixin

仅当第 0 阶段复现提交或获取图像长时间等待时开展。参考 [LayerPresenter](https://github.com/FishMITE/FishLoader/blob/62e87ea/src/main/java/net/xiaoyu233/fml/vulkan/core/LayerPresenter.java)，保持 SDL3。

1. 在 [VulkanRenderer](../src/lwjgl3/java/org/lwjglx/vulkan/VulkanRenderer.java) 和 [Swapchain](../src/lwjgl3/java/org/lwjglx/vulkan/Swapchain.java) 之间分离绘制目标与呈现逻辑。先保证旧交换链行为一致。增加离屏绘制后仍走原交换链的对照组，分离额外复制成本。
2. 仅在 macOS、VSync 关闭、SDL3 原生视图和所需 Metal 扩展均可用时，试验离屏目标复制到 IOSurface，再由 CALayer 发布。GPU 完成且合成器不再占用后才复用表面。表面池设容量与内存上限，明确记录耗尽、等待和跳过发布。
3. 同样的在途帧数下比较直接交换链、离屏加交换链、离屏加 IOSurface。分开记录渲染、提交、发布、丢弃及输入到发布延迟。不得以游戏循环次数代替发布帧数，发布也不等于屏幕刷新。
4. 测窗口缩放、HiDPI、最小化恢复、全屏、F2、开关 VSync 和反复销毁。切换时先排空旧资源。初始化或重建失败则回到 Vulkan 交换链，保留既有后端选择规则。

### 4　地形批绘制 · 不增加 Mixin

仅在较远视距下确认逐条回放或录制占用明显时开展。当前 [LegacyScene](../src/lwjgl3/java/org/lwjglx/vulkan/LegacyScene.java) 已在首次回放时上传静态网格，后续仍为每次绘制生成状态，[GraphicsPipeline](../src/lwjgl3/java/org/lwjglx/vulkan/GraphicsPipeline.java) 再逐条绑定并绘制。

- 先在现有 `beginChunkList` 路径识别可证明等价的地形四边形，按页分配静态顶点，沿用帧栅栏延迟回收。遮挡盒、特殊状态、动态几何和未知列表保留原路径。
- 第一版只合并连续、同缓冲页、同管线及兼容状态的不透明绘制。纹理写入、深度清除、视口变化、透明层和模组绘制都是批次边界。保持原顺序，禁止跨边界排序。
- 当前着色器用 push constants 传矩阵和状态索引。先把逐绘制数据移到独立的地形状态表，核对单绘制画面，再用间接命令的 `firstInstance` 索引。检查 `multiDrawIndirect`、`drawIndirectFirstInstance` 和设备上限，不支持时继续逐条绘制。
- 记录可合并比例、实际命令数、主线程录制时间、GPU 时间及显存峰值。只有可见性仍占显著成本时才考虑 BFS 空间连通剔除。若必须扩展游戏注入才能获得可靠数据，保留原版剔除。

## 验收和退出条件

以下为首轮试验目标，按同一机器、同一版本和相同路线比较。每项都与关闭该项的版本做独立对照。固定存档副本、资源包、图形设置和帧缓冲尺寸。每组独立启动至少三次，交错顺序，预热至少 600 帧。静止每轮至少 3,000 帧，移动按相同 tick 区间截取完整往返，另测真实跑图。报告每轮数据、组间中位数及范围。波动覆盖收益时追加轮次。

| 阶段 | 建议通过条件 | 未达标的处理 |
|---|---|---|
| 批次预算 | 限帧移动 P99 下降至少 15%，1% Low 提升至少 10%。每秒重建数下降不超过 5%，首次加载和停车恢复时间增加不超过 10%，最老任务等待 P99 增幅不超过一帧目标时长 | 调整收尾和积压补偿，仍不满足则仅保留试验数据 |
| 异步预构建 | 相对最佳同步方案，移动 P99 再降至少 10%，沿用队列约束。报告可用区段比例、就绪命中、过期丢弃、同步回退、主线程净耗时和内存峰值 | 未取得净收益或出现网格差异，关闭预构建并移除多余入口 |
| macOS 呈现 | 不限帧时有效发布吞吐提高至少 15%，输入到发布 P95 增幅不超过 1 ms，整帧 P99 不恶化超过 5% | 继续使用原交换链 |
| 地形批绘制 | 较远视距下命令录制 P50 降低至少 20%，同时整帧 P95 降低至少 5%，P99 不恶化超过 5% | 退回逐条绘制，不单凭命令数减少启用 |

**正确性优先。** 检查原有六场景截图，另外做局部像素与几何对照。覆盖区块边缘放置与破坏、切换光源、玻璃和水、负坐标、扩展 ID、含方块实体的区段、传送与快速折返、资源重载、维度切换、五次进退世界、工作线程异常和结果乱序。模组覆盖自定义方块、改写地形构建与普通 GL 绘制三类。任何缺块、陈旧网格覆盖、图集损坏、资源持续增长或验证层错误都阻止启用。

**开关和回退。** 拟通过 JVM 属性 `fish.vulkan.terrainBudget`、`fish.vulkan.meshPrefetch`、`fish.vulkan.macPresenter`、`fish.vulkan.terrainBatch` 独立管理。启动时打印运行版本、实际后端、各项生效状态及禁用原因。预构建依赖批次上下文，关闭预构建不影响同步预算。所有新开关关闭并重启即可恢复兼容路径。每阶段独立提交并附基准报告，不整批恢复已回退的 P6。

### 现有验证入口

以 JDK 25 在仓库根目录运行。世界对照使用同一份 R196 存档目录。以下命令用于现有回归检查，长路线、预构建命中和窗口发布统计由第 0 阶段及对应功能阶段补充。

```sh
bash gradlew checkMixins checkRendererModes smokeLwjgl3 smokeAutoRenderer
bash gradlew testVulkanFallback testVulkanPartialFallback testAutoMenu testAutoFallbackMenu
bash gradlew compareWorldFrames -PworldFixture=/path/to/save -PprofileWorld
bash gradlew compareWorldFrames -PworldFixture=/path/to/save -PautoWorld
bash gradlew testVulkanWindow testVulkanGeometry testVulkanMenu testVulkanWorld -PvulkanValidation
```

验证层与性能采样分开运行。macOS 验证层环境见 [桌面验证说明](../README.md#desktop-verification)。每轮保留帧表、截图和运行参数，避免同名测试覆盖证据。
