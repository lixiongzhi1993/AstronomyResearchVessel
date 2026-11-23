# 修改报告：系内真实巡航接进航线（A2）

- 日期：2026-11-22
- 触发：执行缺口补全计划 `P1-A2`（审查缺口 #5「航段是传送」的主体）
- 影响面：需求（航段语义）· 设计（自动驾驶 / 接近走廊）· 代码（`autopilot` / `tablet`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 航线航段靠调试摆位到达（A1 后改为"只受理不推进，超时跳过"） | 航段由**系内巡航控制器**逐帧推进：转向意图 + 档位请求 + 杆位，位置由飞控积分 | [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc) §四；计划 §4 P1-A2 |
| 2 | 设计 | 「到站」没有系统内判据 | 到站 = 球心距 ≤ 接近壳半径 `shellAu = radiusAu / sin(72.5°)`（`SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG`），交回地表接近 | 与 `SURFACE-GATE` 的强制退巡航角同源 |
| 3 | 设计 | 档位由调试指令手动设 | 控制器按**距离**请求档位：壳外 2 倍 `SUPERCRUISE`、壳内 `SUBLIGHT`；`upshiftLocked` 期间恒 `SUBLIGHT` | 模拟器实测：壳内请求超巡会被 `SURFACE-GATE` 打回并吸到地面 |
| 4 | 设计 | 等到达用"一段总时长"超时（180 s） | 改成**无进展**超时：球心距再缩 1% 就清零计时，只有卡住才跳过 | 仿真器实测单段 159 s、31 AU 段 > 400 s |
| 5 | 设计 | 产品拒绝降落 → 无条件受理 | 有导航目标时，候选天体必须**就是导航目标**，否则 `Rejected(TARGET_HAS_NO_TERRAIN)` | [BUG-0172](../bugs/BUG-0172-route-landing-picked-other-body.md) |
| 6 | 设计 | 航点天体不可降落时"受理 → 被拖过去" | 到站 → 拒绝 → 记 `LANDING_REJECTED` → 重试一次 → 跳过该航点，船位不动 | 同上 |

## 2. 每条变更的展开

### 2.1 航段 = 真实系内巡航（不再有"到达摆位"）

- **原来的设计**：`RouteRunner` 的 `NEED_PLACE` 阶段调 `installDebugLand` 把船摆到下一颗天体
  150 m 上空，再走产品的地表接近。A1 把摆位从航线路径上删掉之后，导航消费者只受理不推进，
  于是**正确结果是"跑不完"**（超时跳过）。
- **新的设计**：`PortholeEditorHost.advanceWaypointApproach` 每帧：
  1. 解出目标天体的球心 / 半径（`waypointBodyGeometryOf`）；
  2. 用 `ApproachSteering` 把"目标方向（船体系）"转成偏航 / 俯仰轴（死区 1.0°、满舵 28.6°）；
  3. 按距离请求档位（见 2.2）与杆位（超巡 `0.95`，亚光速 `1.0`）；
  4. 位移由飞控的 `advanceSystemCruise` 推进，受 `ApproachCorridor.clampedStepAu`（闭合速度 ≤ 距离 ÷ 10 s）、
     `SystemCruiseState.gravityWellCappedStepAu`、`SurfaceProximity.clampOutsideCruiseShellDouble` 三重夹取；
  5. 球心距 ≤ 壳半径时清轴、杆位回零速位置、写 `waypointArrivedLabel`，交回 `SurfaceApproach`。
- **为什么改**：原则 1「模拟效果最佳」——摆位是伪造到达，中间没有过程。
- **影响**：`autopilot/RouteDirector` 的 `SEEKING` 从"等超时"变成"等到达"；
  `ShipTelemetry` 新增 `targetDistanceAu`。
- **没覆盖的**：跨行星系的跃迁段（锁定 → 充能 → 下潜）仍走原有 `warp` 通道，未由航线驱动；
  那是 `P1-A5` 的范围。

### 2.2 档位与杆位调度

- **原来的设计**：无（航段不飞）。
- **新的设计**：
  - 壳外 2 倍（`WAYPOINT_SUPERCRUISE_SHELL_MULTIPLE = 2.0`）→ 请求 `SUPERCRUISE`，杆位 `0.95`
    （低于 0.96 的跳变区）；
  - 壳内 2 倍以内 → 请求 `SUBLIGHT`，**早于** 72.5° 强制退巡航角，避免"被系统打回"的那一帧；
  - `FlightSession.upshiftLocked`（天体干扰壳内）→ 恒 `SUBLIGHT`，否则会出现
    "升档 → 冲击加速度 → 被 `SURFACE-GATE` 吸回地面"的一帧。
- **为什么改**：模拟器实测起飞后立刻请求超巡 ⇒ `SURFACE-GATE: 受到天体干扰，强制退出`，船被拉回地面。
- **影响**：`PortholeEditorHost.advanceWaypointApproach`；无接口变化。

### 2.3 到站判据与交接

- **新的设计**：`shellAu = radiusAu / sin(72.5°)`；到达时
  `waypointArrivedLabel = label`、`waypointApproachLabel = null`，
  `ShipTelemetry.arrivedBodyLabel` 供 `RouteDirector` 进 `WAITING_SITE`。
  随后 `SurfaceApproach`（APPROACH → LEVEL → SCAN → DESCENT → DOCKED）接管垂直与横向细动。
- **为什么是 72.5°**：与 `SurfaceProximity` 的强制退巡航角同一个常量，
  两处各写一个数必然漂移（A6 的教训）。

### 2.4 等到达超时改成"无进展"

- **原来的设计**：`DEFAULT_SEEK_TIMEOUT_SECONDS = 180` 是**这一段总共**允许多久。
- **新的设计**：每帧比较 `targetDistanceAu`，比"上次清零时的值"再缩
  `SEEK_PROGRESS_FRACTION = 0.01` 就清零计时；只有连续 180 s 没有进展才判 `UNREACHABLE`。
- **为什么改**：模拟器实测 `谷神星 → 地球` 单段 159 s（余量 21 s），
  `谷神星 → 海王星`（31 AU）飞行 > 400 s 从未超时；旧判据在远航点上必然假超时。
- **没覆盖的**：`siteTimeout` / `descentTimeout` 仍是总时长（它们的区间是秒级，不需要进度判据）。

### 2.5 降落必须落在导航目标上（BUG-0172）

- **原来的设计**：`requestLanding` 只要求"有评估 + 有下降目标"。
- **新的设计**：`LandingTargetGuard.rejectionFor(导航目标, 候选天体)` —— 有导航目标时必须同名；
  不一致返回 `Rejected(TARGET_HAS_NO_TERRAIN)`（下一帧不会好的确定性原因）。
- **为什么改**：模拟器实测抵达海王星后评估挑中冥王星，受理后船被一帧拖 9.5 AU。
  详见 [BUG-0172](../bugs/BUG-0172-route-landing-picked-other-body.md)。
- **影响**：`ShipOperations` 新增一个 `LandingRejectReason` 值（无穷举 `when`，编译面无扩散）；
  航线日志的"离地"改为"判定天体与航点同源才印数字"。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/autopilot.md`](../design/autopilot.md) | 新增 §1.2「A2：航线驱动的系内巡航」：到站判据、档位调度、进度超时、降落目标校验 |
| [`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | §9 状态表 `A2` 改「已完成」；§10 缺口 #5 标注修复 |
| [`bugs/BUG-0172`](../bugs/BUG-0172-route-landing-picked-other-body.md) | 新建 |
| [`bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加一行 |
| [`changes/README.md`](README.md) | 本报告加一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `ApproachSteeringTest`（7 例：正前 / 左右 / 上 / 180° / 死区 / 零向量）、`RouteDirectorTest`（进度超时 3 例 + 到达交接 2 例）、`LandingTargetGuardTest` 4 例 | JVM 已验证 |
| 模拟器 · 岩质双站 | `land 200000 2` → `route start LAND\|地球\|0\|0;LAND\|火星\|0\|0`：地球 `APPROACH`→`DESCENT`→停靠 5 m → 起飞 → 火星 `SEEKING` 135 s → 停靠 5 m，`航线完成 天体=火星 跳过=0` | `模拟器已验证` |
| 模拟器 · 长航段 | `谷神星 → 地球` 单段 >150 s 不超时；`谷神星 → 海王星` 31 AU 连续飞 >400 s 不超时 | `模拟器已验证` |
| 模拟器 · 不可降落目标 | `land 200000 8` → `route start LAND\|海王星\|0\|0` → `跳过=1`，船位逐位不变 | `模拟器已验证` |
| 录像 | 中间帧可看出船在飞（供人工观看；AI 未读帧） | 人工 |

**未验证的部分**：

- 真机（无设备）：转向手感 / 帧率 / 冲击加速度的观感。
- `upshiftLocked` 之外还有没有别的"请求超巡被拒"路径（例如视界限速同时生效）——未造数。
- 跨行星系航段（跃迁）仍不在航线驱动范围内，属 `P1-A5`。

## 5. 未决问题

1. **气巨 / 恒星怎么"到站"**：现在是"到站 → 拒绝降落 → 跳过"。是否改成"到站即完成该航点"，
   归 `P2-B7 非岩质天体接触面语义`，未拍板。
2. **`SEEK_PROGRESS_FRACTION = 0.01` 是否够敏感**：31 AU 段上 1% = 0.31 AU，
   接近走廊在最后几十 AU 的收缩速率远大于它；但若目标几何抖动导致距离来回 1%，
   计时会被反复清零（当前未观测到）。真机/更长航段再复核。
