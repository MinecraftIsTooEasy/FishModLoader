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
