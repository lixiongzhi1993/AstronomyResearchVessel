# BUG-0356：跃迁起步后 2.3 s 一次长帧（舷窗挖孔重算把主线程扫穿）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-10 |
| 最后更新 | 2026-12-10 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 2（2026-12-10 自查 ×2：跃迁窗口 2316.7 ms / `room carve on` 复现 1983.3 ms） |
| 影响模块 | `room`（`RoomMeshOccluder`）· `tablet`（`PortholeEditorHost`） |
| 回归锁 | `PortholeApertureTest.预设只拒绝确定碰不到柱体的包围盒`；日志判据 `预筛跳过=` / `总耗时` |
| 相关文档 | 设计 [`porthole-editor.md`](../design/porthole-editor.md) §6.4；KB `06-api-surface.md` §7.4；[修改报告](../changes/2026-12-10-room-carve-off-main-thread.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「之前我注意到跃迁时似乎有卡顿现象，建议第一段航线即星系团跃迁」

| 关键词 | 说明 |
| --- | --- |
| `本段最长间隔=2xxx ms` | `res status` 的读数（`res reset` 后一段窗口里的最大帧间隔） |
| `FRAME: 间隔=2317 ms 帧体=39 ms（在等引擎 / 渲染）` | 长帧自报，帧体只有几十毫秒 ⇒ 卡的时间不在帧体切片里 |
| `ROOM-OCC: 舷窗挖孔 吸附区=3 重建锚点=9 挖掉三角形=3758` | 挖孔重算入口 |
| `ROOM-OCC: 舷窗挖孔锚点 … 扫描=… 建网格=…` | 修复时补的分段读数 |
| `client_cpu_cost:1476.92ms` | 平台 jank 指标，证明是 CPU 而不是 GPU / 等渲染 |
| `room carve on` | 稳定复现用的调试开关（不改其它遮挡机制） |

**可观察的行为**：

- 冷启动后第一次把杆位推到 1.00，进入 `JUMP_STELLAR → … → JUMP_SUPERCLUSTER` 的那段窗口里，
  `res status` 报 `本段最长间隔=2316.7 ms`，而同一窗口 `帧体均=13.8 ms`、`p95=33.3 ms` ⇒ **一次**长帧。
- 之后稳态窗口最长间隔只有 66.7 ms ⇒ 不是持续掉帧。
- `room carve off → room carve on` 可**必现**同样形态：修复前 1475–1983 ms 单帧。

**不成立的行为**（用来排除误解）：

- 不是 GPU 或渲染线程瓶颈：长帧那一帧的 `帧体` 只有 39 ms，且所有 `perfTrace` 切片都 ≤ 6 ms。
- 不是跃迁幕布（BUG-0355）复发：同窗口 `redshiftCurtainBuild/Upload` 都只有几毫秒。
- 不是持续掉帧：稳态 `间隔均=23 ms`（约 43 fps），长帧只出现一次。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`，PICO Emulator 6.2.1） |
| 前置 | 冷启动 App、进 Stage、舷窗挖孔开着（默认）、`perf on` |
| 步骤 | A（真实路径）：1. `res reset`；2. `lever 1`；3. 等到 `JUMP_SUPERCLUSTER`；4. `res status`。<br>B（隔离复现）：1. `res reset`；2. `room carve off`；3. `res reset`；4. `room carve on`；5. `res status`。 |
| 触发概率 | 必现（B 每次都复现；A 在"首次进舱后第一次跃迁"必现） |

## 3. 根因

**一句话**：`RoomMeshOccluder.carvePortholes` 在**主线程**上把**全部 48 个锚点**的三角形逐个重扫一遍，
每次重算 1.9–2.2 s；真正被 3 扇窗切到的只有 9 个锚点。

三条根因，**各自独立**成立（任一条都够把一帧打穿）：

- 根因 A（`RoomMeshOccluder.kt:carvePortholes`，修复前）：循环 `for (node in nodes)` 对 48 个锚点
  全部调用 `rebuildNodeIfCarved`。该函数先做 O(顶点) 的顶点变换数组，再做 O(三角形 × 窗数) 的
  `shouldCarveTriangle` 判定，**没有任何预筛**。39 个离窗很远的锚点扫完发现 `carved == 0` 才返回，
  白花约 1.2 s。
- 根因 B（线程）：`PortholeEditorHost.refreshPortholeApertures` 用
  `CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)` 启动 `carvePortholes`，
  函数里只有 `restoreCarvedNodes` / `attach` 用了 `withContext(IO)`，**扫描与建网格都在主线程**。
  设计 [`porthole-editor.md`](../design/porthole-editor.md) §6.4 明确写的是
  「平台调用一律在 IO；主线程只做 ECS 实体装配与 `mesh` 赋值」，实现与设计不符。
- 根因 C（量纲假设过期）：设计 §6.4 写「重建锚点网格是**几十毫秒级**的操作」，
  那是 1–3 扇窗时代的口径；现在 48 个锚点 × 3 扇窗，一次全量重算是**秒级**。
  设计的成本口径没跟上锚点数量，实现也没给它加预算。

为什么 `FRAME` 只报 `帧体=39 ms`：扫描发生在**调试指令 / 协程续体**这条路径上，
不在帧体的 `perfTrace` 切片里；长帧记录只抓到了"帧之间被占掉的时间"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 建遮挡体时把每个锚点在**内容空间**的 AABB 算一次并缓存到 `OccluderNode.bounds`（带缩放） | `RoomMeshOccluder.attach` → `anchorContentBounds` |
| 2 | 每次重算先用 `PortholeAperture.mayTouchBox`（球形外包 O(1)）排除碰不到的锚点 | `RoomMeshOccluder.carvePortholes` |
| 3 | 把扫描拆成 `planCarve`（纯 Kotlin，跑 `Dispatchers.IO`）→ `applyCarve`（主线程，只 `createWithMeshModel` + `mesh` 赋值） | 同上 |
| 4 | 日志补分段读数：`扫描=` / `建网格=` / `预筛跳过=` / `总耗时=` | 同上 |

**不变式**：

> 预筛只拒绝"包围盒到窗心距离 > `carveRadiusM + halfThicknessM`"的锚点，
> 因此**挖孔结果逐字节不变**：同一场景下 `重建锚点=9 挖掉三角形=3758` 与修复前完全一致；
> 主线程每帧只做网格资源创建与赋值，扫描不再占用帧时间。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `PortholeApertureTest` | 新增 1 例锁预筛（窗心放行 / 球面放行 / 5 m 外拒绝 / 无形状不挖），通过 | `模拟器已验证`（JVM 纯函数） |
| 模拟器 `room carve off→on` A/B | **1983.3 ms → 233.3 ms**（该 233 ms 属 `ST/terrainPrewarm` 首次进舱，不是挖孔） | `模拟器已验证` |
| 模拟器首次跃迁 | `本段最长间隔` **2316.7 ms → 250.0 ms**；`帧体均=13.5 ms`、`p95=33.3 ms` | `模拟器已验证` |
| 语义一致性 | 修复前后 `预筛跳过` 后仍 `重建锚点=9 挖掉三角形=3758` | `模拟器已验证` |
| 日志对照 | `总耗时=1265–2493 ms`（IO 上）但 `建网格合计≈200 ms`（主线程） | `模拟器已验证` |

**未验证的部分**：

- 真机绝对耗时（模拟器 x86 + houdini，`createWithMeshModel` 的主线程 200 ms 在真机上可能不同）。
- 主线程残余 200 ms（9 次 `createWithMeshModel`）在真机上是否可见；若要再降，走
  `replaceWithMeshModel` 复用网格槽位（KB §7.4 实测快约 180 倍），见 §9。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.room.occlusion.PortholeApertureTest"
```

人工 / 日志判据（无法 JVM 化时）：

- `res reset` → `room carve off` → `res reset` → `room carve on` → `res status`：
  `本段最长间隔` 必须 < 300 ms（修复前 1400–2000 ms）。
- `舷窗挖孔 吸附区=… 重建锚点=9 挖掉三角形=3758 锚点总数=48 预筛跳过=…`：
  `重建锚点` 与 `挖掉三角形` 必须与修复前一致（挖孔结果没有变）。
- `舷窗挖孔锚点 … 扫描=… 建网格=…` 的日志线程必须是 `DefaultDispatch` / IO，
  不再是主线程（日志 pid/tid 与主线程不同）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **`FRAME: 帧体=39 ms` 不等于"这一帧很轻"**：帧体只统计 `perfTrace` 覆盖的切片，
   协程续体、调试指令路径里的重活根本不进切片。看到「间隔大 + 帧体小」要去查**未加探针的路径**，
   不要只看 perf 报告。
2. **"每个锚点几十毫秒"是线性直觉，锚点数是 48 不是 3**：设计的成本口径要随规模复核，
   否则一次批量重算就是 40–100 倍预算。
3. **`carveRadiusM` 早就写了"只用于快速排除"，但代码里没有任何地方用它排除**：
   设计写下的优化点不等于实现了；这类"注释里有、代码里没有"的条目要主动核对。
4. **搬线程前必须先量清钱花在哪一段**：本例 2.2 s 里约 1.2 s 是"扫了但没挖"的白扫，
   只搬线程只能让主线程不卡，白扫仍然要占 IO 2 s、挖孔生效被推迟。先拆探针（`扫描/建网格`），再决定搬什么。

**如果只能留一句**：**"扫了但没挖"的锚点必须先排除，再谈搬线程。**

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 | 模拟器 | 冷启动后首次 `lever 1` 进 `JUMP_SUPERCLUSTER`；`res status` 最长间隔 2316.7 ms | —（首次） | — |
| 2 | 2026-12-10 | 模拟器 | `room carve off → on` 隔离复现，1983.3 ms 单帧 | 首次记录时还没把长帧归因到挖孔；本次用 `FRAME` 明细 + `room carve` A/B 定位 | 加了 `扫描/建网格` 分段读数，确认 1.2 s 是白扫 |

## 9. 未决 / 边界

- **主线程残余 ~200 ms**：9 次 `createWithMeshModel` 仍在主线程（设计只要求"ECS 装配 + 赋值"，资源创建
  平台是否允许离开主线程未实测）。可选后续：给每个锚点预建一个 carved 网格槽位，改用
  `replaceWithMeshModel`（KB §7.4：快约 180 倍），把残余压到几十毫秒。
- **旧网格未 `close()`**：每次重算新建一个 `MeshResource`，旧的那份不释放（修复前后一致，未在本轮改动）。
  KB §7.4 说 `close()` 省内存不省时间，可单独排期。
- **预筛只跳过 21/48**：另外 27 个锚点仍落在某扇窗的球面外包内（床、灯、植物、窗帘等都在窗附近），
  所以仍要真扫。若要再降，可把球形外包换成"柱体外接盒"（沿法线方向的盒比球紧），
  或按窗分组只扫"吸附到同一面墙"的锚点。
