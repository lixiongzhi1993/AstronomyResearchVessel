# 修改报告：舱内门摆放改按门框足迹（含"放不下就不摆"）

- 日期：2026-12-02
- 触发：自查（矩形门改完后，摆放夹取仍按旧圆盘外径）
- 影响面：设计（舱内门的**落脚约束**与**失败分支**）· 代码（`egress`、`portal`、`tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正（摆放约束） | 门中心到地板边缘留 `0.60 m`（旧圆盘外径）+ `0.05 m` | 门框**足迹**（按朝向算的轴对齐半尺寸）+ `0.05 m`，四个底角都在地板内 | [BUG-0241](../bugs/BUG-0241-cabin-door-footprint-borrowed-round-radius.md) |
| 2 | 设计修正（夹取语义） | 把落点**坐标**夹进矩形的内缩区 | 沿玩家前向**射线求可走距离**，`advance = min(1.2, t_max)` | 夹点会在极端位置把门夹到玩家身后，偏航随之掉头 180° |
| 3 | 新增失败分支 | 放不下也硬摆（门贴脸 / 越界） | 可走距离 `< 0.6 m` **或** 门中心落不进内缩矩形（侧墙）⇒ `fitted=false`，**不摆门**，日志给拒绝回执 | `first-principles.mdc` §四（允许诚实失败，不许伪造"已经摆好"） |
| 4 | 删除死常量 | `EgressPlacement.PORTAL_OUTER_RADIUS_M` / `PORTAL_INNER_RADIUS_M` | 删除；`PORTAL_STAND_RADIUS_M` 标注为**遗留口径** | 圆盘实现已于 2026-12-02 删除，常量已无产品读点 |
| 5 | 新增纯函数 | — | `PairedPortalModel.footprintHalfExtents(facing)` + `DoorFootprint` | 门几何留在门模块（`portal`），摆放模块只消费 |

## 2. 每条变更的展开

### 2.1 约束对象从"中心点"改成"足迹"

- **原来的设计**：`PortalPlacement.defaultSpot` 用 `EgressPlacement.PORTAL_OUTER_RADIUS_M = 0.60` 做内缩，
  把**期望点**夹进内缩矩形。圆盘时代半径 = 形状，成立。
- **新的设计**：内缩量 = `PairedPortalModel.footprintHalfExtents(facing)` 给出的轴对齐半尺寸
  （`1.700 × 0.300 m` 的矩形按偏航投影：面向 −Z 时沿 X `0.85 m`、沿 Z `0.15 m`）。
  偏航恒等于"门 → 玩家"方向，所以**沿整条前向射线是常量**，不需要迭代求解。
- **为什么改**：`0.60` 比门半宽 `0.85` 小 `0.25 m` ⇒ 夹取后底角最多悬出 `0.20 m`，在墙边直接穿墙。
  同时旧写法把"门宽"也施加到纵深方向（圆对称近似），会把门从 `1.2 m` 挤到 `~1.09 m` 且误报"夹进地板"。
- **影响**：`egress/PortalPlacement.kt`（主改）、`portal/PairedPortalModel.kt`（新增纯函数）、
  `PortalPlacementTest`（重写夹取三条用例）。正常位（房间够大、站得靠中间）**结果不变**：
  模拟器 `board` / `door face front` 仍是 `离人=1.20m 夹进地板=false`。
- **没覆盖的**：贴墙拒绝的现场观感；小房间策略（见 §5）。

### 2.2 夹取改成沿射线求可走距离

- **原来的设计**：`x = clamp(desired.x, ±usableHalf)`、`z = clamp(desired.z, ±usableHalf)`。
- **新的设计**：`t_max = min(两轴射线出口参数)`，`advance = min(DEFAULT_DISTANCE_FROM_PLAYER_M, max(t_max, 0))`，
  落点 `= 玩家脚下 + 单位前向 × advance`。
- **为什么改**：坐标夹取会改变"玩家 → 门"的方向（极端时方向反了），而偏航由该方向反算，
  于是门掉头朝里、`配对=成立` 却拿不到门 —— 这类错误在日志里几乎看不出来。
- **影响**：同上；新增 `axisExitDistanceM` 私有纯函数与 `AXIS_DIRECTION_EPS`。
- **没覆盖的**：绕弧走动时的门位置抖动（每帧按当前位置重摆，只有"换房间 / 停靠 / 强制复位"才重摆，
  产品路径不会每帧重算）。

### 2.3 放不下就不摆（新的诚实失败）

- **原来的设计**：没有失败分支 —— 摆不出来也要摆。
- **新的设计**：`PortalSpot.fitted` 要求两件事**同时**成立：
  ① `advance ≥ MIN_DISTANCE_FROM_PLAYER_M = 0.6 m`；
  ② 门中心落在"地板内缩足迹后的矩形"里（侧墙判据）。
  `PortholeEditorHost.placeCabinDoor` 见到 `fitted=false` 就打一条 W 级回执并**不摆**；
  由于 `rig.pose == null` 仍为真，下一帧会重算，玩家退到房间中间就会摆上。
- **为什么改**：门厚 `0.3 m`，`advance` 再小就是门贴在脸上；越界摆放又会穿墙。两者都伪造观感。
  ② 单独必要：射线截短只约束"走的那条线"两端的墙，而门宽是**横向**的 ——
  玩家站在可用带边上朝纵深走时射线一路无阻，门框一侧底角却已越界。
  R1 要求横向偏移恒 `0`（不许侧移让位），所以这条只能判"放不下"。
- **影响**：`tablet/PortholeEditorHost.kt`（新增 `cabinDoorRefusedScanToken`，只为防刷屏）。
- **没覆盖的**：是否要改成"提示玩家后退"的 UI（U4 产品手势的一部分，`P3`，未排期）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`bugs/BUG-0241`](../bugs/BUG-0241-cabin-door-footprint-borrowed-round-radius.md)（新） | 现象 / 根因 / 修复 / 不变式 / 验证 / 复测清单 / 教训 |
| [`bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加一行 |
| [`design/egress.md`](../design/egress.md) §4.2（新） | 舱内门摆放的现行口径（默认距离 / 足迹约束 / 射线截短 / 拒绝分支 / 横向恒 0） |
| [`plans/2026-12-01-paired-portal-completion-plan.md`](../plans/2026-12-01-paired-portal-completion-plan.md) §19.7 | 去掉"夹取半径仍按圆盘"这条未完成项 |
| [`handover/handoff-2026-12-02-paired-portal.md`](../handover/handoff-2026-12-02-paired-portal.md) | 「未完成工作」第 4 项改为已完成，并写进 §2.1 修正表 |
| [`index/files.md`](../index/files.md) | `PortalPlacement.kt` / `PairedPortalModel.kt` 的探针补足迹、fitted、拒绝摆放 |
| [`index/modules.md`](../index/modules.md) | `portal` / `egress` 的语义段补"门框足迹" |

> `design/egress.md` §3.2「圆盘摆放」保留为**历史记录**（该节已标作废），现行口径在 §4.2。

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests "com.spacetraveler.egress.*" --tests "com.spacetraveler.portal.*"` | 全过（`PortalPlacementTest` 14 例：含"站在侧墙边朝纵深走 ⇒ 放不下"与"在可用带内朝纵深走 ⇒ 仍按 1.2 m"） | JVM 已验证 |
| 全量单测 | 4 663 例 / 0 失败 / 1 skipped（2026-12-02 复跑） | JVM 已验证 |
| 模拟器 `board` 回舱 | `CABIN-DOOR: 已摆位 … 离人=1.20m 夹进地板=false 配对代数=1` → `配对=成立` | `模拟器已验证` |
| 模拟器 `door face front` | 同上，无拒绝回执 | `模拟器已验证` |
| 模拟器双向穿行（最终 APK） | `door walk 1.6` ⇒ `SURFACE-WORLD: 舱外门 … 有符号=+2.000/应2.000m … 配对=成立`；`door walk 2.6` ⇒ `STAGE-SWITCH[穿门]: 回舱` ⇒ 舱内门重建；紫幕 `窗内内容就绪（等了 14.19s）→ 可见=false` | `模拟器已验证` |
| 模拟器全套回归（2026-12-02 最终 APK，同一 pid） | `CABIN-DOOR 已摆位 离人=1.20m 夹进地板=false`（新判据下正常位不变）→ 紫幕 `等了 22.02s` 淡出（< `30.0 s` 兜底）→ `door walk 1.6` 出舱 → 舱外门 `有符号=+2.000/应2.000m 配对=成立` → `door place 3.0 0` 被拒（水面）→ `door walk 2.6` 回舱 → 舱内门重建 | `模拟器已验证` |
| 贴墙 / 侧墙拒绝的现场 | 未构造（模拟器头姿固定；实测房间 `10.37 × 8.37 m`，站不到"离墙 < 门半宽"的位置） | `未验证` |

## 5. 未决问题

- 小房间（可用宽度 < 门宽）当前是**拒绝**：会挡住"必须放门"的场景。若真机上频繁发生，
  需要决定是否允许横向侧移（会与 R1 的"横向 = 0"冲突，必须同时改配对容差与判据）。
- `EgressPlacement.isStandingInPortal` 仍是圆盘口径（产品路径已不用，只被 JVM 用例钉着）；
  删除它属于清理项，不在本轮。
