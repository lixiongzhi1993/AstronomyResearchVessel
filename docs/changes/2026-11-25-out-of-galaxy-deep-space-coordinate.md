# 修改报告：团外深空没有星图坐标（存档跳过 + 返航目标不登记）

- 日期：2026-11-25
- 触发：交接事项 2（上一轮端到端返航卡住：`FLIGHT-SAVE: 跳过写盘（星图无坐标）` ⇒ `target find 太阳 / Sol` 查不到）
- 影响面：设计（"飞船在哪"的表达）· 代码（若是后者要改 `starmap/StarMapTargets.positionOfLocation` 的输入口径、`tablet/PortholeEditorHost` 的存档与返航目标登记）
- 当前状态：**判定完成：玩家可达；修复未实现（待拍口径）**

## 1. 判定结论（本报告的核心产出）

**这是玩家可达的停留态，不是"调试强制越界"特有。**

| 证据 | 内容 |
| --- | --- |
| 产品路径 | `PortholeEditorHost.advanceGalaxyBoundary` 每帧用 `GalacticOdometry.hasLeftDisk()` 判"飞出星系盘"，越界即调 `FlightSession.crossGalaxyBoundary()`；玩家只要一直往外飞就触发，**不需要任何调试指令** |
| 产物层级 | `crossGalaxyBoundary()` 写 `WarpLocation(clusterId = location.clusterId)` —— 只掉"星系"这一级。默认开局的 `clusterId` 就是 `null`（`FLIGHT-SAVE … 地址=- / galaxy:Milky Way / Sol`），所以结果是**三级全空** = 团外深空 |
| 另一条入口 | 团跃迁半路退出：`WarpLanding.voidLocationFor(origin, GALAXY_CLUSTER)` 返回 `WarpLocation()`（真·星系际深空） |
| 后果链 | `StarMapTargets.positionOfLocation(location)` 在 `galaxyId == null` 时返回 `null` ⇒ ① `writeFlightSave` 走 `skipSave("星图无坐标")`（且 `galaxyId == HomeGalaxy.ID` 的 `ORIGIN` 兜底不成立）⇒ 存档停在**上次可解析的位置**；② `refreshReturnTargetsAfterTargetingBuild` 首行 `?: return` ⇒ `HomeReturnTargets` 既不换成"指向原点"的动态对，也不保留"静态那一份"（星图目标表里本来就没有 `Sol` / `Milky Way`）⇒ 返航目标为空 |
| 模拟器观测 | 2026-11-25 22:53:06.148 默认开局（`cluster=-` / `galaxy:Milky Way` / `Sol`）→ `galaxy boundary cross`：`GALAXY-BOUNDARY: 调试强制越界 星系=galaxy:Milky Way → 层级=团外深空` + `SKY-PROFILE: … 所在=团外深空 团成员星系=0`；0.26 s 后 `FLIGHT-SAVE: 跳过写盘（星图无坐标）—— 层级 - / - / -` |
| 目标搜索实测 | 越界后 `target find Sol` / `target find Milky` 均"未找到"（星图目标 **8 000**，比团内虚空的 8 002 少的就是返航那一对）；`target find 太阳` **仍能命中"本系天体=15"里的太阳** —— 因为 `crossGalaxyBoundary` 只清层级、没有拆系统层实体（根因 D）。那颗太阳不是返航目标，不能据此认为"回家可用" |
| 重启实测 | 越界后以 `SUPERCRUISE` 推进 12 s，再 `force-stop` + 带 `OPEN_STAGE` 重开：写盘行回到 `地址=- / galaxy:Milky Way / Sol 全局=(0,0,0) 系内=(0, 70, −70)AU` —— 越界后的位移全部丢失 |

**最坏的玩家路径**：从母星系出发（`baseHomeTargets` 在星图目标表下为空）→ 一直往外飞 → 越盘 ⇒ 存档不再更新、返航目标不登记 ⇒ 既**回不了家**、重启也**回到上一次可解析的位置**（可能是几十分钟前的出发点）。这不是"观感问题"，是存档与导航的可用性缺口。

> **根因 D（附带发现，不是返航缺失的原因）**：`crossGalaxyBoundary` 只改 `WarpLocation`、没有触发系统层拆场，
> 所以越界后 `status` 仍是 `天体=15`、`target find 太阳` 仍能找到本系恒星。
> 它让现象看起来像"太阳明明在、怎么回不了家"。方案 B 落地时要把"越界 = 离开星系级"与
> §10 的世界尺度拆场接上，否则坐标修好了、场景仍是上一级的。

## 2. 可选方案（未实现，等拍板）

| 方案 | 内容 | 代价 | 适用条件 |
| --- | --- | --- | --- |
| A | 只修导航：`galaxyId == null` 时用"最后一次可解析坐标 + 反向"登记返航目标 | 改动最小；但存档仍然跳过（重启回到旧位置），且"反向"在团外深空未必是家 | 只想先能回家 |
| B（建议） | 给"团外深空"一个**可算的全局坐标**：`UniversalPosition` 已经是 Mpc 全局坐标，缺的只是"从层级 + 里程积分 → 坐标"的换算。越界那一帧保留出发点的坐标，之后按位移积分（`GalacticOdometry` 已有里程）累计 | 需要把 `positionOfLocation` 的入参从 `WarpLocation` 扩成"层级 + 全局位移"，并定义 `travelledLightYears` 在越界后不被清零（当前 `crossGalaxyBoundary` 会 reset 它） | 存档、返航目标、星图标记三处同时要正确 |
| C | 越界即"不离开星系"：把 `hasLeftDisk` 的越界半径外扩，或者越界后自动把层级补成"团"（`clusterId` 必有值） | 改动小但改变设计语义：`clusterId` 默认就是 `null`，扩半径只是把问题往后推 | 产品上不打算让玩家飞出盘面很远 |

**建议 B**：它一次解决存档 / 返航 / 星图三处，且不需要新增"团外深空"这种特殊层级；A 只是把失败延后到重启，C 是掩盖。B 的前置改动是 `crossGalaxyBoundary` 不再无条件清 `travelledLightYears`（要改成"清零的是盘内里程，盘外另记一段"），这条会动到 `GalacticOdometry` 的口径，需要单独一轮。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`bugs/BUG-0198`](../bugs/BUG-0198-out-of-galaxy-deep-space-no-chart-coordinate.md) | 新建：现象 / 根因 / 未修状态 / 复测清单 |
| [`bugs/README.md`](../bugs/README.md) | 症状表与索引表各加一行 |
| `docs/design/*` | **未改**：现行设计里"只有在一个星系里才有全局坐标"没有被写过，本轮只登记缺口；拍板后随方案改 `docs/design/` |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器（2026-11-25 22:53，默认开局 → `galaxy boundary cross`） | 盘外边界后进入团外深空（`层级 - / - / -`）、存档跳过写盘（`星图无坐标`） | `模拟器已验证` |
| 模拟器（目标搜索） | `target find Sol` / `Milky` 查不到；`target find 太阳` 仍命中本系天体（根因 D） | `模拟器已验证` |
| 模拟器（重启） | 越界后推进 12 s → `force-stop` + 重开：写盘行回到越界那一刻的 `galaxy:Milky Way / Sol (0,70,−70)AU` | `模拟器已验证` |
| 真机 | — | `未验证` |

**未验证**：纯手飞越盘（本轮用调试入口，但走同一个 `crossGalaxyBoundary`）；方案 B 落地后的坐标连续性。

## 5. 未决问题

1. 方案 A / B / C 需要产品口径：**团外深空是不是一个允许长期停留的状态**。若允许，必须给全局坐标；若不允许（例如产品上要求"越界即掉层级到团"），则应选 C 并把 `clusterId` 补全。
2. 即使修好坐标，`HomeReturnTargets` 的登记时机（"写盘成功"或"目标表重建"）依然偏晚：从母星系越盘后的头几秒里返航目标仍为空。方案落地时要把登记时机提前到**层级变化那一帧**。
3. `baseHomeTargets` 在星图目标表下为空（静态表里没有 `Sol` / `Milky Way`），所以"在母星系内"时也锁不到返航目标 —— 这条本身不是缺陷（在母星系里不需要返航），但会放大越盘后的空窗。
