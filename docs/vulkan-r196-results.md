# R196 Vulkan 实测与复现

## 0　基线

基于 P5 与 `5a6a6cc`。新增像素用例在原始 P5 的左侧图集区域失败，修复后通过。客户端使用 JDK 25、Apple M2 Pro、MoltenVK 1.4.350、854×480、视距设置 2、关闭垂直同步、120 FPS 上限。固定同一份本地 R196 存档副本，预热 600 帧，每组独立启动一次，采 1550 帧，取相同的 [125,325) tick 完整往返。测试模组记录队列，全部三组都启用同一观察器。每组最慢 1% 的 12 帧中都有 11 帧执行了多批更新。

| 试验组 | 帧 P99 ms | 1% Low FPS | 更新/s | 最老等待 P99 ms | 停车至连续 12 帧空队列 ms |
|---|---:|---:|---:|---:|---:|
| 原调度 | 16.06 | 58.00 | 214.20 | 11.28 | 100.28 |
| 7 ms | 11.41 | 80.18 | 200.69 | 31.64 | 109.77 |
| 7 ms 加收尾 | 11.46 | 80.08 | 206.83 | 29.84 | 100.54 |

两种固定预算均未通过等待门槛。这些数据用于选择下一步试验，单轮不能说明稳定收益。计时区间有嵌套，不能相加。窗口发布统计接受的交换请求，无法测量屏幕刷新。

### 复现

```sh
bash gradlew benchmarkVulkanTerrain -PworldFixture=/path/to/save -PprofileFrames=1550 -PchunkBudgetUs=0
bash gradlew benchmarkVulkanTerrain -PworldFixture=/path/to/save -PprofileFrames=1550 -PchunkBudgetUs=7000
bash gradlew benchmarkVulkanTerrain -PworldFixture=/path/to/save -PprofileFrames=1550 -PchunkBudgetUs=7000 -PchunkTail
python3 tools/terrain_report.py <归档目录1> <归档目录2> --ticks 125 325
python3 tools/benchmark_renderers.py --save /path/to/save --route travel --runs 3 --frames 3000 --ticks 150 350
python3 -B -m unittest discover -s tools
```

每次采样自动在 `build/reports/vulkan` 下建立独立目录，日志的 Archived 行给出路径。包含提交标识、参数、逐帧表、含预热和恢复的完整表、截图及日志。源存档须位于测试目录外。运行中切勿手动操作测试窗口。逐帧表按 GPU 提交编号关联时间戳，同时记录游戏循环、场景来源、窗口发布编号。首轮清空队列时间包含世界加载波动。

单组用 `-PprofileWorld=capped` 或 `bypass`，后者仅跳过帧末等待。可选 `-PprofileCap=60`、`-PprofileDistance=1`。路线 `-PprofileRoute=static|turn|travel|player` 分别固定视角、旋转、移动临时相机、在测试服逐 tick 移动实际玩家。最后一项包含分块追踪、网络和位置同步，属于压力测试。基准专用 `chunkBudgetUs` 和 `chunkTail` 只对限帧 travel 有效。原 P5 的 `compareWorldFrames -PprofileWorld` 仍使用三组 180 帧和五次进退世界。

## 1　按帧调度

增加一个客户端 Mixin，只有 R196 显式请求 Vulkan 或 auto 且设置 `-Dfish.vulkan.terrainBudget=true` 才注册。实际后端为 OpenGL 时直接调用原方法。原版选择、重建与清理仍在同一线程执行。每帧累计完整批次，用上一帧扣除限帧等待和地形后的时间预留余量。第一版第二个积压帧之后直接恢复原调度，第三帧出现 13–14 ms 的集中重建。调整为每个积压帧增加 0.7 ms，连续四帧后恢复原调度。截图和首次加载不节流。

在阶段 0 条件下，原调度三轮与调整后三轮的 [125,325) tick 对照如下。各列按独立启动顺序排列，前期对照与调整组分批运行，尚未完成随机交错验收。

| 指标 | 原调度 | 调整后 |
|---|---|---|
| P99 ms | 16.06 / 16.34 / 15.74 | 12.31 / 12.07 / 11.82 |
| 1% Low FPS | 58.00 / 59.58 / 59.34 | 72.29 / 76.03 / 78.37 |
| 更新/s | 214.20 / 204.74 / 203.74 | 213.49 / 205.69 / 209.27 |
| 最老等待 P99 ms | 11.28 / 26.15 / 13.36 | 33.13 / 32.00 / 22.06 |
| 首次稳定 ms | 4544 / 4467 / 4470 | 4480 / 4492 / 4643 |
| 停车恢复 ms | 100 / 111 / 100 | 100 / 109 / 100 |

中位数 P99 下降约 25%，1% Low 提升约 28%，最老任务等待增加 18.64 ms，超过 8.33 ms 的目标。默认关闭，只供显式试验。复现时在阶段 0 原调度命令后加上述 JVM 属性，`-PchunkBudgetUs=0` 保留测试观察器，其报告的 Budget yields 只统计测试调度。实际调度看 Production terrain calls 和 yields。60 FPS 下连续 12 帧需要 200 ms，跨过周期性更新导致停车超时，改用连续 6 帧，维持约 100 ms 的判断窗口。

## 2　预构建可行性

`-PmeshCoverage` 仅在独立地形测试模组中安装远处调用探针，限定在 R196 的 rebuild 到 cleanup 之间。原方法仍执行一次。每批最多预测一个候选，提前两次选择，用两个线程、最多四个候选。快照含两格边界、完整 ID、元数据、方块光、天空光和生物群系。每个快照的数组为 32,000 字节。后台只读数组做面计数，无游戏引用、等待或 GPU 写入。选择前逐项比对数组，给每次就绪且相符的候选记入原重建全部耗时作为理论节省上限。这个估计省略了 UV、着色、模组适配、资源代次检查与网格安装的成本。

| 测试 | 提交 | 及时且相符 | 输入改变 | 迟到 | 捕获与选择 ms | 复验 ms | 最多可省 ms |
|---|---:|---:|---:|---:|---:|---:|---:|
| 相机往返 | 4184 | 4181 | 2 | 1 | 325.65 | 169.79 | 382.78 |
| 服务端移动玩家 | 9786 | 9773 | 0 | 13 | 952.27 | 621.98 | 1357.73 |

数据覆盖一次完整启动至退出，含预热。相机路线仅采样段的 3643 次远处选择中，1558 次通过宽松的不透明筛选。即使完全省掉就绪任务的同步重建，主线程仍多花约 113 ms 和 217 ms。按退出条件停止，未安装生产 M2/M3，未交付后台网格替换，也没有 `meshPrefetch` 生产开关。可用以下命令重测。

```sh
bash gradlew benchmarkVulkanTerrain -PworldFixture=/path/to/save -PprofileFrames=1550 -PchunkBudgetUs=0 -Dfish.vulkan.terrainBudget=true -PmeshCoverage
bash gradlew benchmarkVulkanTerrain -PworldFixture=/path/to/save -PprofileFrames=1550 -PprofileWorld=capped -PprofileRoute=player -Dfish.vulkan.terrainBudget=true -PmeshCoverage
```

60 FPS 补测发现连续 6 帧空队列依然无法保证。停车后 600 帧中 156 帧队列为空，第一轮清空在第 2 帧，随后周期性出现新工作。生产预算未触发，不能宣称有收益。60 FPS 记录首次排空与稳定超时两种结果，可加 `-PrequireRecovery` 强制超时失败。120 FPS 仍要求稳定排空。另一次跳过帧末等待的 3000 帧移动试验中，生产调度让出 83 次，P99 为 12.39 ms，1% Low 为 75.61 FPS。

## 3　macOS 呈现

视距设置 1、854×480、VSync 关闭、跳过帧末等待、静止场景、两帧在途。初次较远视距样本的提交 P50 为 1.17 ms，命令录制 P50 为 1.10 ms，值得分别试验。每轮预热 600 帧，采 3000 帧。前三组轮换启动顺序。每列按独立启动顺序列出三次结果。发布指成功的 KHR 呈现请求或设置 CALayer 内容并提交事务，无法据此推断物理刷新。延迟从输入所在游戏循环开始计至该场景发布，包含游戏逻辑，不含外设、桌面合成与显示器延迟。

| 路径 | 发布次数/s | 帧 P99 ms | 循环到发布 P95 ms |
|---|---|---|---|
| 原交换链 | 215.57 / 216.94 / 217.33 | 14.88 / 15.31 / 15.45 | 13.14 / 13.33 / 13.39 |
| 离屏再复制到交换链 | 220.77 / 223.55 / 218.64 | 15.57 / 15.83 / 15.98 | 13.29 / 12.73 / 13.60 |
| IOSurface，只在交换时发布 | 291.91 / 283.64 / 285.27 | 13.53 / 14.58 / 13.65 | 15.73 / 16.13 / 15.97 |
| IOSurface，区块构建和回放中也检查完成 | 281.14 / 282.33 / 281.17 | 12.98 / 13.88 / 14.31 | 14.45 / 14.18 / 14.47 |

初版延迟中位数增加 2.64 ms。最后一组为随后独立启动的三轮，发布吞吐中位数比直接交换链提高 29.6%，延迟增加 1.12 ms，稍超 1 ms 目标，默认仍用交换链。最后三轮均无表面池耗尽或丢弃。SDL3 单独创建 Metal 视图，池内 8 个表面加 2 个在途颜色目标，按保守行宽估算超过 384 MiB 则回退。使用栅栏和 IOSurfaceIsInUse 双重判断，窗口重建前等待设备空闲。图像回读覆盖渲染目标，无法验证显示器最终合成的每个像素。

```sh
bash gradlew benchmarkVulkanTerrain -PworldFixture=/path/to/save -PprofileWorld=bypass -PprofileDistance=1 -PprofileFrames=3000
bash gradlew testVulkanWindow -Dfish.vulkan.macPresenter=true -PprobeMinimize
```

基准命令分别不加开关、加 `-Dfish.vulkan.offscreen=true`、加 `-Dfish.vulkan.macPresenter=true`。检查 profile.txt 的 Presenter 与实际路径一致。窗口用例覆盖 HiDPI、缩放、最小化恢复、全屏、VSync 和销毁后重建。两种离屏路径都单独跑过同步验证。Khronos 层 1.4.363.0 需要相匹配的 SPIRV-Tools 动态库。

## 4　跨平台地形批绘制

在已有 beginChunkList 入口识别带顶点色和亮度的静态四边形，8 MiB 一页，最多 32 页。按设备的非一致内存粒度对齐，等到原有帧栅栏完成再回收区间。设备不支持 multiDrawIndirect、drawIndirectFirstInstance 或批量上限不足时保留逐条绘制。仅在实验生效时选择附加 MVP 的顶点着色器，首实例索引读取逐绘制状态。不同页、管线、纹理、调制色、透明度阈值或视口，以及中间的纹理传输、深度清除、动态几何均截断批次。保留原顺序和原版剔除。

测试沿用阶段 3 的较远视距与原交换链，按开关交错顺序各运行三次。单独的几何回读测试覆盖非零索引、两种平移、反向列表顺序、深度清除边界和提交前删除列表。初始地形截图中部的每通道平均绝对差，前两对均为 0.022 / 255。

| 指标 | 逐条绘制 | 批绘制 |
|---|---|---|
| 命令录制 P50 ms | 1.105 / 1.070 / 1.092 | 0.624 / 0.629 / 0.637 |
| 帧 P95 ms | 10.72 / 10.76 / 10.68 | 10.24 / 10.77 / 10.30 |
| 帧 P99 ms | 15.02 / 14.70 / 15.85 | 14.94 / 16.05 / 15.71 |
| 1% Low FPS | 61.30 / 62.19 / 58.70 | 60.56 / 57.83 / 57.96 |
| 每帧绘制命令 | 3640 / 3640 / 3639 | 1521 / 1516 / 1549 |
| 发布次数/s | 217.88 / 219.31 / 216.73 | 228.93 / 226.61 / 228.02 |
| GPU P50 ms | 2.22 / 2.17 / 2.22 | 2.02 / 2.04 / 2.07 |
| 采样 VMA 分配峰值 MB | 51.2 / 52.7 / 59.0 | 60.0 / 68.4 / 60.0 |

中位数录制时间下降 42.4%，约 66.5% 的绘制进入批次。帧 P95 仅下降 3.9%，P99 增加 4.6%，1% Low 下降。未达到整帧目标，默认逐条绘制。要复现批绘制，给阶段 3 的直接交换链命令加 `-Dfish.vulkan.terrainBatch=true`。这里的 VMA 数字只计受其管理的分配。三组结果无法推算 Windows 或 Linux 上的帧率。

## 5　组合验证

提交 `1a4fd15`，M2 Pro，R196，854×480，视距 1，关闭 VSync，跳过游戏循环末尾的等待，保留区块调度使用的 120 FPS 目标。以下三组均使用 Vulkan 和同一份存档。每组独立启动三次，交错运行，静止预热 600 帧，每轮采 3,000 帧。表内为各指标的三轮中位数。[逐轮 CSV](vulkan-r196-integrated.csv) 附参数、计时、发布、队列和命令统计。仅 60 FPS 测试打开了最老任务观察器，其余样本的对应字段留空。

| 开关 | 新增生产 Mixin | 发布次数/s | 帧 P95 ms | 帧 P99 ms | 1% Low FPS | 循环到发布 P95 ms |
|---|---:|---:|---:|---:|---:|---:|
| 全关 | 0 | 215.44 | 11.16 | 15.89 | 59.00 | 13.53 |
| macPresenter + terrainBatch | 0 | 390.22 | 5.35 | 12.74 | 67.42 | 9.57 |
| 再开 terrainBudget | 1 | 389.98 | 6.58 | 11.00 | 85.55 | 10.10 |

**在这台 Mac 上建议先试双开。** 静止场景窗口发布吞吐提高约 81%，1% Low 提高约 14%，循环到发布的 P95 降低 3.96 ms。三开时发布吞吐与双开接近，1% Low 比全关提高约 45%，但 P95 比双开慢 1.23 ms，另有阶段 1 观察到的区块等待风险。各项单测收益无法直接相加。九次采样的发布丢弃计数均为零，六次与同轮全关组对比的初始截图中部平均绝对差最大为 0.021 / 255。另做了一次三开旋转测试，发布 391.97 次/s，帧 P99 为 11.10 ms，无同路线对照。

这里的发布速率衡量应用向窗口系统提交的吞吐，不能推算显示器刷新率、正常限帧下的实际 FPS 或其他平台的提升。组合测试只覆盖单机、单一分辨率和默认资源，单项试验也有未达标的指标，因此默认保留兼容路径。试用双开的客户端命令如下，需关闭游戏内垂直同步。

```sh
bash gradlew runClient -Dfish.renderer=vulkan -Dfish.vulkan.macPresenter=true -Dfish.vulkan.terrainBatch=true
```

### 60 FPS 与兼容路径

在视距 2 的相机移动路线用 `-PprofileCap=60 -PprofileFrames=750 -PchunkBudgetUs=0` 做一轮对照。原调度和开启预算的帧 P99 分别为 18.50 / 18.52 ms。生产调度被调用 15,476 次，提前结束循环 0 次。两组停车后第一次见到空队列分别在第 12 帧、第 3 帧，随后均未在 600 帧内连续 6 帧排空。不能把等待时间波动归因于优化。

- `check`、`checkMixins`、渲染模式、LWJGL3、自动选择、运行时元数据和分发检查通过。常规客户端和服务端各应用 75 个生产 Mixin，启用预算的客户端为 76 个。新增 1 个 `@WrapOperation`，未增加 `@Overwrite` 或 `@Redirect`。测试模组单独加载。
- Khronos 同步验证覆盖窗口、几何、菜单与世界。窗口实测 IOSurface 和直接交换链切换，几何实测间接绘制，菜单走原路径。世界测试同时启用三项，验证跨区块光源和方块实体增删、维度切换、重载与退出，没有报告验证层错误。
- 分别移除 Vulkan 绑定和 VMA 后，自动选择回退 OpenGL。带 `-PautoWorld -PprofileWorld -PstressWorld` 的对照中，两条路径各进退世界五次。OpenGL 回退路径的生产预算计数为 0。地形、传送门、区块边界、下界、返回、重载六张截图的中部区域每通道平均绝对差依次为 0.299、0.198、2.827、4.322、4.846、2.974，均低于 12 / 255 的门槛。
- 实机验证使用 R196。另一套 Yarn 命名只静态核对了方法签名和调用位置。未对外部地形模组、Windows 或 Linux 做实机验收。R195 保留原路径，未单独测试。显示列表纹理修复位于共用 Vulkan 渲染器。

### 跨平台复测

Windows 使用 `gradlew.bat`，Linux 和 macOS 使用 `bash gradlew`。在同一台机器上交替运行以下每对命令，各至少三次。每次保留日志中的 Archived 目录，用 `python3 tools/terrain_report.py` 汇总同一场景。移动对照追加 `--ticks 125 325`。先检查实际后端和采样参数，批绘制组还应看到 `batched_draws/frame` 大于 0。若驱动缺少所需特性，日志会提示使用逐条绘制。

```sh
bash gradlew benchmarkVulkanTerrain -PworldFixture=/path/to/save -PprofileFrames=1550 -PchunkBudgetUs=0
bash gradlew benchmarkVulkanTerrain -PworldFixture=/path/to/save -PprofileFrames=1550 -PchunkBudgetUs=0 -Dfish.vulkan.terrainBudget=true

bash gradlew benchmarkVulkanTerrain -PworldFixture=/path/to/save -PprofileWorld=bypass -PprofileDistance=1 -PprofileFrames=3000
bash gradlew benchmarkVulkanTerrain -PworldFixture=/path/to/save -PprofileWorld=bypass -PprofileDistance=1 -PprofileFrames=3000 -Dfish.vulkan.terrainBatch=true
```

在 macOS 上可给最后一条追加 `-Dfish.vulkan.macPresenter=true` 测试双开，再追加 `-Dfish.vulkan.terrainBudget=true` 测试三开。正常客户端保留原帧率上限，移除实验参数并重启即可恢复默认路径。
