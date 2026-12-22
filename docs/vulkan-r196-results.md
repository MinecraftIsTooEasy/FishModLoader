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
