# 修改报告：跃迁逼近六段视觉（P3）与逼近模型挂进 Portal 世界

- 日期：2026-11-15
- 触发：用户 2026-11-15 需求（「靠近星系时从光点加载出 3D 模型 → 贴脸 → 拉线 → 白闪换天」＋「抵达下级结构自动降档」）
- 影响面：设计（`docs/design/galaxy-model-and-approach.md` §3 / §4 / §7）· 代码（`warp/`、`universe/adapter/`、`tablet/`、`debug/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计新增 | 10 s 窗口只有「光斑从远到近 → 白光 → 换天」 | 六段时间线 `光点 10–6 / 光斑 6–3 / 模型显现 3–2.4 / 贴脸 2.4–0.6 / 拉线闪白 0.6–0.05 / 换天 0.05–0` | 用户 2026-11-15 需求 |
| 2 | 设计修正 | 换天在「窗口一开」提交 | 换天只在 `skySwapDue`（白闪峰值那一帧）提交 | 同上（「闪白光，切换背景天空球」） |
| 3 | 设计新增 | 「抵达即落点」 | 星系团 / 星系 = **航点**（降档 + 震动 + 转向下一级，不停），行星系 = **终点**（10 s 窗口 + 落地生成） | 用户 2026-11-15 需求 |
| 4 | 缺陷修复 | 逼近模型挂在房间 `SpatialViewContent` 上 | 挂进**共享宇宙世界根**（`PortholeSpace.universeWorldRoot`） | 舷窗是 Portal，窗外只显示那座世界（见 §2.4） |
| 5 | 调试新增 | 无 | `galaxy approach [星系id] [倍率]` / `galaxy approach off`：用**同一套**时间线与 rig 放一遍，时钟换墙钟 | 模拟器拖不动空间面板（KB C13），不然进不了窗口期 |
| 6 | 性能修复 | 逼近期每帧 `showVoidGalaxies` | 指纹（id·角径·亮度）不变就不重发 | 每帧重建网格 + 每帧一行 `VOID-SKY` 日志 |
| 7 | 调试收尾 | `DEBUG_WARP_DRILL` / `DEBUG_WARP_AIM_TARGET` = true | 回 `false` | 演示改由 `galaxy approach` 驱动，不再需要开局自动钻取 |

## 2. 每条变更的展开

### 2.1 六段时间线（纯函数）

`warp/WarpApproachTimeline.visualAt(secondsLeft, modelReady, haloHalfAngleDeg)` 给每帧一份
`WarpApproachVisual`（段 / 角径 / 亮度 / 距离 / 曝光 / 拉伸 / 可见 / 白闪覆盖）。
判定只用「剩余秒」，所以能在 JVM 里逐段断言（`WarpApproachTimelineTest`）。

- **距离而不是缩放**：盘半径固定 3.0 m，距离 9.2 m（半角 ≈ 18°）→ 2.4 m（半角 ≈ 51°）。
  真空间平移才有视差，缩放没有。
- **曝光**：显形段基色 2.5 → 1.0（`UnlitMaterial.setBaseColor`），零重建。
- **拉线 A 档**：局部 +Z（指向观察者）缩放到 8×（`setScaleVector`），星点四边形被拉成亮条，零重建。
- **降级**：`modelReady == false` 时第 ③ 段退回「光斑顶替模型」，画面不留空洞。

### 2.2 换天改到白闪峰值

`WarpSkyHandoff.decide(..., skySwapDue, ...)` 增加 `skySwapDue`；`commitProceduralGalaxyId`
只在它为真时给出。调用方把 `approach.skySwapDue` 传进来（第 ⑥ 段，剩余 0.05 → 0 s）。
窗口刚开（剩余 10 s）**不再**换天 —— 旧行为会让玩家「还没贴近就已经换了星空」。

### 2.3 航点 vs 终点

`FlightSession` 分出两条队列：`drainWaypoints()`（星系团 / 星系）与 `drainArrivals()`（行星系）。
航点只做三件事：按下一级重标速度、降一档（`TIER_SHIFT` 震动）、把锁定换到下一级子结构。
终点才走「10 s 窗口 → 落地生成 → 降到行星系超巡」。错过目标（`overshot`）放锁、进无目标跃迁；
越界档时自动捕获前方最近目标并逐级拉档。

### 2.4 逼近模型挂进 Portal 世界（本轮唯一的行为缺陷）

- **原来的实现**：`GalaxyModelRig` 统一 `content.addEntity(entity)`。
- **症状**（模拟器实测）：时间线六段全部按时触发、模型建件成功（24 004 顶点 / 242 ms）、
  `placeAt` 也写进去了，但**画面上一个像素都没变**（截图与基线逐像素相同）。
- **根因**：舷窗窗面是 **Portal**，玩家透过窗只看到 `PortholeSpace` 建的
  `UniverseWorld@shared` 这棵树；`content.addEntity` 的实体属于房间世界，摆在窗外 9.2 m
  处时任何一扇窗都框不到它。
- **修复**：`PortholeSpace` 暴露 `universeWorldRoot`；`GalaxyModelRig(content, universeWorld)`
  优先 `world.addChild(entity)`，世界没建时退回房间并在下一帧自动迁移
  （`ensureUniverseHosted()`）；`close()` 按当前宿主决定 `removeChild` / `removeEntity`。
- **不变式**：`hostedWorld != null` ⇒ 实体是 `universeWorldRoot` 的子节点，`positionM` = Stage 坐标。

### 2.5 `galaxy approach` 演示

真实逼近要「船头转进 2° 锥 → 对齐 → 充能 → 逐档跃迁 → 10 s 窗口」，模拟器的空间面板与头姿
都拖不动（KB C13 / C34）。演示只换**时钟来源**（墙钟 × 倍率），其余走同一条时间线与同一个 rig：

- 方向取「眼睛 → 最大那扇窗的窗心」（`demoApproachDirection`）。**不能用头姿正前方**：
  头略上仰、窗在侧前方时，模型会落在窗外世界的视野之外（本轮实测过这一次弯路）。
- 不提交换天（演示用的 id 没有对应天图；提交会启动一次 24 s 的 1024² 烘焙）。
- 白闪峰值多停 0.35 s 再淡出 0.30 s（真实路径的硬切被换天盖住，演示没有换天）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/galaxy-model-and-approach.md` §3 | 六段表补「时钟来源」「降级」「演示开关」 |
| 同上 §5.1 | 补「逼近模型挂宇宙世界根」这条依赖 |
| 同上 §7 | 新增 §7.3 P3 模拟器验证记录（含未验证项） |
| `docs/changes/README.md` | 新增本行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `WarpApproachTimelineTest` / `WarpApproachRigTest` / `WarpSkyHandoffTest` / `FlightSessionWarpTest` | 六段边界、角度↔距离互逆、航点降档链、`skySwapDue` 才提交 —— 全绿（`.\gradlew.bat :app:testDebugUnitTest`） | JVM 已验证 |
| 模拟器 logcat（`galaxy approach galaxy:approach-demo 0.25`） | 六段按序触发：`光点 10.00 / 光斑 5.99 / 模型显现 2.99 / 贴脸 2.40 / 拉线 0.59 / 换天 0.04`；烘焙 1.2–1.9 s、建件 238–268 ms 落在光斑段内；模型中心 (0.17, 3.57, −8.90) → (0.04, 1.87, −2.35)，即 9.2 → 2.4 m；`天空=false→true`（挂进宇宙世界）；换天段**不再**出现 `WARP-SKY: 窗口期提交程序化天` | 模拟器已验证 |
| 模拟器截图 | 白闪段全白（t≈39–41 s，全屏 max 255）能拍到；**模型透过舷窗的画面拍不到**：同一段里 `screencap` 与基线逐像素相同，连光斑 impostor 也没有（KB C20 / C59 / C63：空间层不一定进截图）。另：`pico-cli capture camera get` 显示模拟器相机在 (−2.20, −0.39, −1.25)、朝向 −Z，与应用按眼位摆放的窗外内容不是同一个观察点 | **未验证** |
| `.\gradlew.bat :app:testDebugUnitTest` | 全量单测通过（5 min 3 s） | JVM 已验证 |

## 5. 未覆盖的 / 未决

- **没覆盖**：拉线 A 档在真机上的"一根根"观感（R5 原样保留）；`VRR` 与后处理（无入口）。
- **没覆盖**：逼近模型的**画面**验收。要补的话三条路：① 真机；② 先把模拟器相机转向那扇窗
  （`pico-cli capture camera move --intent-json '{"version":1,"intent":{"kind":"in-place",...}}'`，KB C61 已证注入生效）；
  ③ 用 `Entity.renderMaterialToTexture` 把模型渲到贴图再贴到正前方对照（KB 06 §4.0.3 已验证该通道）。
- **未决**：真机上的模型是否**也不**透过 Portal 可见 —— 若真机同样不可见，说明"挂宇宙世界根"还不够，
  要查 Portal 是否只渲染建世界时已存在的子树。这一条决定 ② / ③ 哪条是主验收路径。
