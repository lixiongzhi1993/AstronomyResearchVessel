# 修改报告：接近走廊、着陆保持、升档意图门槛

- 日期：2026-11-18
- 触发：用户在核心循环审查（[`core-loop-audit-2026-11-18.md`](../review/core-loop-audit-2026-11-18.md) §6.1）
  的 A1 / A2 / A3 三项上拍板「三条都做」，限速律选「按距离比例」
- 影响面：需求（登陆 / 离开的节奏口径）· 设计（新增一条限速律、两个状态闸）·
  代码（`navigation` / `flight` / `tablet`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增控制律（A1） | 系内超巡位移 = 档位满速 × 帧长；对"飞向某颗行星"没有任何距离约束 | 位移先过**接近走廊**：每帧闭合量 ≤ `d · (1 − e^(−Δt / 10 s))`，对船头行进锥内的每颗天体取最小 | 用户 2026-11-18 拍板 A1；缺陷见 [BUG-0130](../bugs/BUG-0130-approach-tunnels-through-planet.md) |
| 2 | 新增状态（A2） | 触地后只是"每帧钳制到 5 m"，杆位 > 0 时 0.2 s 就沿地表滑走 | 触地后**锁存**着陆：前进速度归零、本帧位移为 0；只有"背对天体（逃逸锥对齐）且杆位 ≥ 0.60"才解锁 | 用户 2026-11-18 拍板 A2 |
| 3 | 新增意图门槛（A3） | 满杆按住 0.5 s 即 `OVERDRIVE_UPSHIFT`，18 s 连升到河系际跃迁；跃迁目标还有"瞄准锥外兜底" | ①升档到**跃迁档**必须已有跃迁目标，否则原地停在原档并打一行拒绝日志；②无目标时的目标捕获锥从 60° 兜底收窄到 **8°** 船头 | 用户 2026-11-18 拍板 A3 |
| 4 | 调试读数 | `status` 只有档位 / 速度 / 船位 / 干扰 / 锥 | 增加 `离地=<天体>:<离面高度>`（最近干扰天体的真实离地，含地形高度场） | 验证"有没有落下去"需要过程量 |

## 2. 每条变更的展开

### 2.1 A1 接近走廊

- **原来的设计**：`advanceSystemCruise` 里 `requestedAu = distanceAuOf(forwardKmPerSecond, Δt)`，
  然后只过 `gravityWellCappedStepAu`（判据是**到主星**的距离）。行星本身不参与限速，
  唯一治理是"跨过退出壳那一帧收回到壳上"与"扫掠最小值 ≤ 5 m 就刷回"。
  实测：`planet 4 2` + `lever 1` 一帧穿到地表下 6138 km。
- **新的设计**：`ApproachCorridor.clampedStepAu(requestedAu, headingLocal, shipAu, bodyCentersAu, Δt)`
  - 限速律：`allowedClosing = d · (1 − e^(−Δt / T))`，`T = TIME_TO_IMPACT_SECONDS = 10 s`；
  - 只约束**径向闭合分量**：`cosθ = travelSign · (船头 · 指向天体) / d`，`cosθ ≤ 0` 直接跳过；
  - 倒车（`requestedAu < 0`）用 `travelSign = −1` 算闭合，结果保留负号；
  - 多天体取最小；输入非法（位移 0 / 非有限、`Δt` 非正、船头为零）原样返回；
  - 坐标系：全部**系内局部坐标**（主星中心原点，AU），船头用
    `SystemSkyFromCruise.localDirectionOf` 的产物（跨坐标系会翻符号，BUG-0018）。
- **为什么是"比例"而不是"固定速度上限"**：固定上限要么在远处太慢（1 AU 也要爬），
  要么在近处仍然太快。按距离比例同时满足"远处能走、近处能停"，且与帧率无关
  （30 fps 与 120 fps 的每秒闭合比例一致，有用例锁）。
- **为什么不用"离地高度"卡**：试过，已撤回（详见 `ApproachCorridor` 类注释与 BUG-0130 §7.3）。
  平均球面不是地表，地球海盆比它低 3.7 km，按平均球面卡 0 会把船钉在半空。
- **影响**：系内超巡在行星附近自动变慢；"瞬间跨越系内"不再可能 —— 这是刻意的取舍
  （用户选的就是"按距离比例"）。亚光速与跃迁档不受影响（跃迁档不走这条路径）。
- **没覆盖的**：系内"从 A 行星到 B 行星"的**中间速度档**仍未做（审查报告 §5.4）。
  走廊只保证"逼近不穿透"，不提供"0.1 AU 巡航速度"。

### 2.2 A2 着陆保持（`LandingHold`）

- **原来的设计**：`SurfaceContact.hasTouchedDown` → 刷回 5 m + `haltForwardSpeed()`（一次性）。
  下一帧 `FlightDynamics` 按杆位重新加速 → 实测 0.2 s 就沿地表滑走。
- **新的设计**：`LandingHold.nextLatched(latched, touchedDown, escapeConeAligned, leverPosition)` 纯函数
  - 触地即锁存（`landedLatched = true`）；
  - 锁存期间 `advanceSystemCruise` 的 `forwardKmPerSecond` 按 0 积分，速度读数仍是杆位对应值；
  - 解锁条件同时成立：`session.escapeConeAligned`（背对天体，逃逸锥内）**且** `lever ≥ TAKEOFF_LEVER = 0.60`；
  - 解锁后打 `SURFACE-GATE: 起飞 天体=… 杆位=…（背对天体，解除着陆锁存）`。
- **为什么必须"背对 + 杆位"两个条件**：只按杆位解除，玩家想悬停观察时一推杆就被顶出去；
  只按朝向解除，转头看一眼就会被自己推走。两个一起才算"想走"。
- **影响**：落地后满杆不动（唯一判据）；要离开必须先 `face escape` / 转头背对天体。
  HUD / `status` 有 `离地=…:离面 5 m` 可读。
- **没覆盖的**：出舱 / 采集未做（设计里排在后续）；"着陆后自动收起面板 / 换 HUD 内容"未做。

### 2.3 A3 升档意图门槛

- **原来的设计**：`TierController` 的 `OVERDRIVE_UPSHIFT` 只看"杆位在越界档 + 速度爬满 + 按住 ≥ 0.5 s"；
  进入跃迁档后 `WarpController` 会按 60° 兜底锥自动挑一个目标并充能。
  实测 18 s 从亚光速到 `JUMP_INTERGALACTIC`，自动锁定 3 亿 ly 的星系群。
- **新的设计**：
  - `FlightSession.advanceTier`：若 `transition.to.isJump && to.ordinal > from.ordinal && !warp.hasTarget`，
    拒绝升档（`tierController.force(from)`），置 `upshiftRejectedForNoTarget = true`（每帧清零）；
  - 拒绝日志由 `PortholeEditorHost` 按"一次推杆一行"节流（`reportedNoTargetUpshift`，
    杆位离开越界档或拿到目标时复位）；
  - `WarpTargeting.adoptTargetWhileTargetless` 的捕获锥从 60° 兜底收窄到
    `ACQUIRE_CONE_HALF_ANGLE_DEGREES = 8°`（船头），即"必须真的指着它"。
- **为什么保留"不锁定也能升到超巡"**：亚光速 → 超巡是"把船开起来"，不是跃迁；
  只有进入跃迁档（`isJump`）才要求目标。
- **影响**：满杆指着空白天区只停在 `SUPERCRUISE`（200 c），日志一行
  `FLIGHT-TIER: 升档被拒（无跃迁目标）`；想跃迁必须先锁定 / 指着目标。
- **没覆盖的**：仍然可以"先锁定、再满杆"一路升到最高档（这是合法操作）；
  升档节奏本身（每档 2 s）没有改。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/review/core-loop-audit-2026-11-18.md`](../review/core-loop-audit-2026-11-18.md) | §5.1–§5.4 的判定改为"已落地"，补本轮实测数字；§6.1 的 A1–A3 标为已实现；§8 未决项更新 |
| [`docs/bugs/BUG-0130-approach-tunnels-through-planet.md`](../bugs/BUG-0130-approach-tunnels-through-planet.md) | 新建：一帧穿透的根因 / 修复 / 复测清单 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表、索引表各加 BUG-0130 一行 |
| [`docs/changes/README.md`](README.md) | 本报告一行索引 |
| `docs/design/landing-and-terrain.md`（如已写"从外面飞进来"口径） | 待同步：走廊与着陆锁存属于新增控制律，设计文档尚未补章节（本轮未改设计文档文字，只改了实现与审查/缺陷记录） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `ApproachCorridorTest` | 13 例 0 失败（含 4° 一帧不跨退出壳、≥ 20 s 节拍、帧率无关、倒车保号） | JVM 已验证 |
| `FlightSessionTierTest` | 新增「没有目标时满杆只会停在超巡」；既有升降档用例全绿 | JVM 已验证 |
| `LandingHoldTest` | 锁存 / 解锁条件组合 | JVM 已验证 |
| 全量 JVM | `:app:testDebugUnitTest` 0 失败 | JVM 已验证 |
| 模拟器长程逼近 | `planet 0.05 2`（球心距 ≈ 0.049 AU / 1.28×10⁶ km）+ `lever 1`：逐段 733,921 → 395,098 → 211,406 → 111,763 → 57,180 → 27,817 → 12,145 → 3,658 km，约 66 s；72.50° 进壳 → 亚光速 → `触地悬停 最小离地=-767.04m 悬停=5.0m` → `已着陆` | 模拟器已验证 |
| 模拟器着陆保持 | 落地后 `lever 1` 面向行星：`status` 连续 4 次都是 `离地=地球:离面 5 m`、船位不变 | 模拟器已验证 |
| 模拟器起飞 | `face escape` + `lever 1`：`背对天体，进入逃逸锥` → `已离开表面间隙，恢复推进` → 5 s 内 `已飞出天体干扰范围` → `FLIGHT-TIER: SUBLIGHT → SUPERCRUISE` | 模拟器已验证 |
| 模拟器无目标升档 | 空白天区满杆：停在 `SUPERCRUISE`，日志恰 1 行 `升档被拒（无跃迁目标）` | 模拟器已验证 |

**未验证的部分**：

- 真机全部未验证（本轮只在模拟器 / JVM）。
- 倒车逼近只有 JVM 用例。
- 着陆锁存跨"换天体 / 切换行星系"的清理只在代码路径上调用（`dropSurfaceOwnership`），没有专门的模拟器用例。

## 5. 未决问题

1. **40 km 以下的下降手感**（B1）：25 km 悬停时 T3 不给地形（视距判据 40 km），窗外只有 T2 贴片。
   本轮没有做"垂直下降辅助"，玩家仍要靠抬头 / 纵向推进自己往下压。
2. **系内中间速度档**：走廊让"逼近"可用，但"从地球到火星"仍只有 200 c 或 200 km/s。
   要么加一档（例如 1% c 的"系内巡航"），要么给超巡加"距离相关的目标速度"。
3. **无目标时的目标捕获锥收窄到 8°** 是否足够顺手：目前只有模拟器日志判据，
   没有真人长时间飞行的体感结论。若 8° 太严，可调到 12–15°（单点常量）。
4. **设计文档尚未补章节**：`docs/design/landing-and-terrain.md` 里"从外面飞进来"的限速律
   与"已着陆 / 起飞"状态机仍是旧文字，需要在下一轮整理需求时补齐。
