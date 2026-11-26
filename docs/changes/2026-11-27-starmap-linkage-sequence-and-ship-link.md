# 修改报告：星图导航联动第二轮（缩小 · 四段序列 · 起点段 · 折叠阈值）

- 日期：2026-11-27
- 触发：用户要求"先制定方案、自审、再实施"，并限制耦合 / 阻塞（→
  [`ADR-0028`](../architecture/ADR-0028-starmap-linkage-sequence-and-feed.md)）
- 影响面：需求 · 设计 · 代码（`starmap/`、`starmap/adapter/`、`tablet/PortholeEditorHost`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 行为（G1/G2） | 锁定变化**只平移**；抵达只"平移 + 放大"一段 | 锁定变化播**四段序列**（缩小 → 平移 → 取景 → 锁定），段可跳过 / 合并；抵达播音"取景 → 锁定" | `design/starmap-linkage.md` §3–§4、§7.1；用户 2026-11-27 两轮口述 |
| 2 | 行为（G9） | 手势增量才取消当前段 | 任意手动操作取消**整条序列**；手柄**握持**（即使没有位移）即取消，并**吞掉**握持期间的触发；松手不续播 | 规格 R10 / §7.2 / §10 第 2 条 |
| 3 | 行为（G5/G10/G11） | 折线只连航点，不含飞船标志 | 新增**起点段** `[飞船标志] → 下一航点`，颜色与标志同源（途中红 / 停靠绿），**alpha = 1**；后续段恒绿 | 规格 R15 / §6.5 |
| 4 | 行为（G4） | 折叠用全局单一窗口（0.40 → 0.12 Mpc） | 三对阈值来自**链上结构自己的取景半径**（团 / 星系 / 行星系），链变化时算一次 | 规格 §6.2 |
| 5 | 视觉时机（由 4 引起） | 视半径 0.10 Mpc 时行星系航点已与星系分开 | 行星系航点要放大到**该星系自己的取景半径**（典型 0.03–0.07 Mpc）以下才开始张开；期间它与星系折在同一点 | 规格 §6.2 的阈值语义 |
| 6 | 架构 | `frame(5 个参数)` + 构造参数 `currentLock` | 单一只读快照 `StarMapFlightFeed`；序列编排放纯函数 `StarMapLinkagePlanner` | ADR-0028 D1/D2 |
| 7 | 读数 | `starmap status` 只有 `联动=` | 追加 `序列=缩小/平移/取景/待锁定/锁定`、`圈=黄/绿`、`起点段=TRANSIT/DOCKED` | 规格 §11.2 验收第 4 步 |

## 2. 每条变更的展开

### 2.1 缩小段与四段序列（G1 / G2）

- **原来的实现**：`StarMapSandboxHost.driveLinkage` 只有一个 `StarMapMotion`。锁定变化 →
  `panMotion`；抵达 → `frameMotion`。没有"先缩小"，也没有段的概念。
- **新的设计**：
  - `StarMapLinkagePlanner.commonParentOf` 判公共父结构（宇宙 / 团 / 行星系）；
  - `zoomOutRadiusMpc` 给 `r_out`（跨团 = `HOME_VIEW_RADIUS_MPC`；同团 = 该团取景半径；同系 = 该系取景半径），
    判据 `r_now < r_out × 0.98`；
  - `stagesOf` 给段列表：`ZOOM_OUT`（可跳过 / 可并进取景）→ `PAN` → `FRAME`（可跳过）→ `LOCK`；
  - 每段在**开始时**用当时的视角现算 `StarMapMotion`（取景半径依赖飞行中的飞船位置）。
- **为什么**：需求原文"当前尺度更细就先缩小"、§4 的三条实现约束；一次性预生成四段会把
  "飞船位置"和"上一段终点半径"固化成触发时刻的值（自审第 1 条）。
- **影响**：`StarMapLinkage`（新增 `zoomOutMotion`、`StarMapMotion.stage`）、
  `StarMapLinkagePlanner`（新增）、`StarMapSandboxHost`（序列游标）。
- **没覆盖的**：航线推进（T1/T2）仍是单目标链；同系不同天体（LCA = 行星系）要等天体级航点（G7）。

### 2.2 玩家优先：握持即让位 + 吞掉触发（G9）

- **原来的实现**：只有 `applyGesture(delta.isActive)` 与各手动入口调用 `cancelMotion`，
  且只清当前那段动画。
- **新的设计**：
  - `setPlayerHolding(holding)` 由组合根每帧告知（`ControllerRaySource.currentHandPoses()` 的 `gripHeld`）；
  - 握持为 true ⇒ 立即 `cancelMotion`（清整条序列），且 `driveLinkage` 在握持期间**不起段**；
  - 边沿状态（`lastLockedId` / `lastShipDepth`）**照常推进** —— 否则松手后会把握持期间的抵达补播一次。
- **为什么**：规格 R10 / §7.2 / §10 第 2 条"松手不续播"；验收 #9"圈保持黄"。
- **影响**：`StarMapSandboxHost`、`PortholeEditorHost.advanceStarMapGesture`。
- **没覆盖的**：真机手势方向符号（模拟器无握持事件，仍待真机）。

### 2.3 起点段（G5 / G10 / G11）

- **原来的实现**：布局只有航点之间的 `segments`；网格层一种线色。
- **新的设计**：
  - `StarMapShipLink(fromM, toM, clipped, tone)` + `StarMapWaypointLayout.shipLink`；
  - 起点段由 `shipMarkerOf(...)` 的**同一个** `visible` / `style` 派生（`shipOriginM` + `tone` 传进 `layout`）；
  - `StarMapShipLinkTone` 只有 RGB（纯层不认识 `Color4`）；网格层把它映射成
    `WAYPOINT_GREEN` 或 `WAYPOINT_SHIP_LINK_TRANSIT`（`TRANSIT_COLOR` 的 RGB + alpha 1）；
  - 终点在 `layout` 内部算（航点合并 / 折叠 / 边界裁剪的最终位置），没有下一站就**不画**。
- **为什么**：规格 R15 / §6.5；"判据同源"避免"标志红了、线还绿"的帧；加法混合下 alpha 0.55 会把线弄丢。
- **影响**：`StarMapWaypoints`（新类型 + layout 参数）、`StarMapSandboxMesh`（`shipLinkColor` + 抽出的
  `appendDashedLine`）、`StarMapRig`（颜色常量改为从 tone 派生）。
- **G11 的落法**：`tone` 进 layout 值域，换色会让 `layout != builtWaypointLayout` 成立，
  因此**没有**再加一条"标脏"通知链（自审第 5 条）。
- **没覆盖的**：飞船标志"推到结构边缘"（G6）未做，起点段起点仍是标志当前位置。

### 2.4 折叠阈值改用链上结构的取景半径（G4）

- **原来的实现**：`spreadAt(r)` 用两个全局常量（`GALAXY_VIEW_MPC` 与 ×0.30），所有链共用。
- **新的设计**：
  - `StarMapFoldRadii(clusterMpc, galaxyMpc, systemMpc)`，`foldRadiiOf(catalog, chain)` 在链变化时算一次；
  - `spreadAt(fold, tier, r)` 按 tier 选那一对；旧 `spreadAt(r)` 保留（= 旧口径，给旧测试 / 调试用）；
  - 阈值夹成严格递减，退化链条不会出现分母 0。
- **为什么**：规格 §6.2"阈值来自当前链上那几个结构自己的取景半径"；富团与矮星系差 6 倍。
- **影响**：`StarMapWaypoints.layout`（新增 `fold` 参数）、`StarMapSandboxHost`（缓存）。
- **视觉变化（要如实记一笔）**：旧口径下视半径 0.10 Mpc（星系档）时，行星系航点已经与星系分开；
  新口径下要放大到**该星系自己的取景半径**（典型 0.03–0.07 Mpc）以下才开始张开。
  旧测试 `星系档时行星系航点分开` 因此改写为 `放大到行星系取景半径时航点分开`。
- **没覆盖的**：天体 → 行星系那一对要等 G7 的 `BODY` 层级。

### 2.5 单一数据通道（架构，不改变画面）

- **原来的实现**：`frame(eye, shipWorldMpcIn, inTransit, shipLocation, routeInProgress)` +
  构造参数 `currentLock: () -> WarpTarget?`。
- **新的设计**：`StarMapFlightFeed`（不可变、5 个字段），`frame(eye, feed)`；删除 `currentLock`。
- **为什么**：ADR-0028 D1；下一阶段（航线链）只加快照字段，`frame` 签名不变。
- **影响**：`StarMapFlightFeed`（新增）、`StarMapSandboxHost`、`PortholeEditorHost`。
- **没覆盖的**：`routeWaypoints` 字段要等 G8（航线带星图 id）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`architecture/ADR-0028-starmap-linkage-sequence-and-feed.md`](../architecture/ADR-0028-starmap-linkage-sequence-and-feed.md) | 新增：数据通道、序列编排、零等待、分阶段交付、自审记录 |
| [`design/starmap-linkage.md`](../design/starmap-linkage.md) | 状态行改为"G1/G2/G4/G5/G9/G10/G11 已实现"；§9 补实施状态（G3/G6/G7/G8 未实现） |
| [`design/navigation.md`](../design/navigation.md) §2.6 | 实现状态、前置判断行、跨团取景行、手动接管行；把"行星系档已裁决"改成"已裁决但未实现" |
| [`requirements/index.md`](../requirements/index.md) | 星图联动那一行的状态与修改报告链接 |
| [`changes/README.md`](README.md) | 本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 编译 | `.\gradlew.bat :app:compileDebugKotlin` 通过 | JVM 已验证 |
| 单测（starmap 子集） | `:app:testDebugUnitTest --tests "com.spacetraveler.starmap.*"` = **263 例 / 0 失败**；新增 `StarMapLinkagePlannerTest` 15 例，`StarMapWaypointsTest` 14 → 24 例（起点段 4、折叠阈值 1、颜色常量 1） | JVM 已验证 |
| 模拟器（2026-11-27 03:04–03:07，debug 包） | 四段序列与跳过判据**实测成立**：① 锁定换目标（视半径 65 kly）→ 日志 `联动开始 缩小 → 平移 → 取景 → 锁定（锁定变化）`、`缩小 0% 4.5s → 56.65 Gly` → `联动完成一段（缩小）` → `联动跳过 平移（条件已满足）` → `联动开始 取景 1.72s → 536.1 Mly` → `联动完成（锁定）`；读数逐帧变化 `序列=缩小 27%→48%→68%→91%`、`视半径 2.7 Mpc→63→1,360→13,337 Mpc`，收尾 `序列=锁定 圈=绿（已锁定）`。② 起点段：锁定银河系群后 `飞船` 可见、`起点段=DOCKED`（= 绿，与标志同源）。③ 抵达触发的「取景 → 锁定」同样走通（`序列=取景 51% 3.95s` → `序列=锁定 圈=绿`）。④ `圈=黄（瞄准中）` 在序列进行中出现 | 模拟器已验证 |
| 模拟器**未覆盖** | `起点段=TRANSIT`（调试 `tier` 后门只改档位速度，warp 相位不进 `TRANSIT`，`inTransit` 恒假）；握持打断 / 吞触发沿（模拟器无握持事件） | 未验证 |
| 已知代价（不属本轮引入） | 一次跨档重建在模拟器上占主线程 **1061–1284 ms**（`明细：…ms@ST/starMap`）；控制实验 `starmap view 0.02 → 14000` **不涉及联动**同样 1061 ms ⇒ 归 `StarMapPointCloud` 单次建点成本，已记入 [BUG-0049](../bugs/BUG-0049-anr-startup-porthole-world-creation.md) 第 20 次 | 模拟器已验证 |
| 真机 | 握持吞事件、手势方向符号 | 未验证 |

## 5. 未决问题

1. **行星系判档**（规格 §10 第 1 条）仍未实现：`StarMapScale.level(r)` 仍是 80 AU 固定分界。
   本阶段 LCA 走不到"同系不同天体"，所以不会被触发；阶段 C 与 G7 一起做。
2. **起点段线宽 / 虚线密度**与航点段相同（同一函数），真机上是否需要更醒目**未验证**。
3. **序列总时长**：跨团从行星系尺度触发时 = 缩小 4.5 s + 平移 ≤3.6 s + 取景 ≤4.5 s，
   最坏约 12.6 s。规格没有给总时长上限；若观感太长，调 `ZOOM_SECONDS_PER_DECADE` 或合并阈值即可，
   不改结构。
4. **`aimPending` 在被玩家打断后保持"待锁定"**（圈黄）是规格拍板的代价；如果之后一直不触发，
   圈会一直是黄的。要不要加"玩家手动缩放后视为已确认"另行讨论（当前不做）。
