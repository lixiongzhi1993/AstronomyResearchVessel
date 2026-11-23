# 修改报告：地表接近完备（A4，审查 #12 / #13 / #14）

- 日期：2026-11-22
- 触发：审查 [`module-gap-audit-2026-11-22.md`](../review/module-gap-audit-2026-11-22.md) 缺口 #12 / #13 / #14；
  计划 [`2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) P1-A4
- 影响面：设计（接近入口判据、航线失败分支）· 代码（`autopilot` / `tablet`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 行为 | `requestLanding()` 要求足迹判定 `READY`（`canLand`）才生效 | 只要求"有落点评估 + 目标天体已记下"；`SLOPE` / `ROUGH` 也进入接近，由 `SCAN` 找点 | 审查 #12：要求先 READY 才能进 ⇒ `SCAN` 永远不可达 |
| 2 | 接口 | `ShipSurfaceControl.requestLanding(): Boolean` | `requestLanding(): LandingAttempt`（受理 / 可重试 / 拒绝 + `LandingRejectReason`） | 审查 #14：布尔无法区分"下一帧再试"与"这一趟落不下去" |
| 3 | 行为 | 产品拒绝后阶段不前进但也不重试，等待超时后记 `NOT_LANDABLE` | 拒绝时**重试一次**；仍拒绝就带产品给的原因跳过（`LANDING_REJECTED`） | 审查 #14：原因被错记成 `SCAN_TIMEOUT` |
| 4 | 行为 | `DESCENDING` 无超时 | 120 s 超时 → `abortLanding()` → 跳过该航点（`DESCENT_TIMEOUT`） | 审查 #13：产品卡住时航线永久挂起 |
| 5 | 行为 | `TAKING_OFF` 无超时 | 45 s 超时 → 结束航线并记 `abortReason = TAKEOFF_TIMEOUT`（**不**跳过该航点） | 审查 #13；那一站已成功停靠，记成"跳过"与事实相反 |
| 6 | 事件 | `RouteEventKind` 无"提前结束" | 新增 `ROUTE_ABORTED`；`RouteEvent` 新增 `detail`（产品给的具体原因） | 让"到了但离不开"与"没去成"在日志里可区分 |
| 7 | 行为 | 扫描超时在组合根里被取消接近，航线只看到 `IDLE` ⇒ 记 `APPROACH_ABORTED` | 产品原因经 `pendingApproachAbortReason` 转交 `RouteDirector.noteProductAbort`，原样记 `SCAN_TIMEOUT` | 审查 #14 的同一条：原因不许在中途丢 |

## 2. 每条变更的展开

### 2.1 入口判据：请求接近 ≠ 已经可落

- **原来的设计**：`PortholeEditorHost.requestLanding()` 开头 `if (!reading.canLand) return`；
  设计文档 §2 的前提写成"只有 `READY` 才会生效"。
- **新的设计**：前置只剩三条——有飞行会话、有落点评估、下降目标（天体中心 + 高度场）已记下。
  判定不是 `READY` 时照样 `surfaceApproach.begin(...)`：`LEVEL` 摆平 → `SCAN` 以 20 m/s 沿东向找点
  → 找到才 `DESCENT`；60 s 找不到按既有口径跳过该航点。
  另加一条守卫：**已停靠**时返回 `Rejected(ALREADY_DOCKED)`，不能把停靠态报成"已经在接近中"。
- **为什么改**：`SCAN` 段的存在意义就是"落点还没 READY 时横向搜索"，入口要求 `READY`
  使这段成为死代码（审查 #12）。
- **影响**：`PortholeEditorHost.requestLanding`、`hostShipOperations`、`landing start` 文案；
  设计文档 §2 / §4 与本节。
- **没覆盖的**：真机上"非 READY 落点"的实际观感（扫描位移是否看得出来）未验证；模拟器上
  150 m 高度随机采样 5 个经纬度全是 `READY`，没能造出非 READY 场景（见 §4）。

### 2.2 三态回答与原因保真

- **原来的设计**：布尔。航线只能靠"超时 + 猜"决定下一步，原因枚举也不存在。
- **新的设计**：
  ```kotlin
  sealed interface LandingAttempt {
      data object Accepted
      data class Retryable(val reason: LandingRejectReason)  // 保持阶段继续等
      data class Rejected(val reason: LandingRejectReason)   // 重试一次后跳过
  }
  ```
  `LandingRejectReason` 的 `label` 直接进日志与 `RouteEvent.detail`。
- **为什么改**：审查 #14 的复盘痛点就是"日志说 `SCAN_TIMEOUT`，但扫描根本没开始"。
- **影响**：`ShipOperations` / `DockedShipOperations` / `RouteDirector` / `PortholeEditorHost`；
  测试 `RouteDirectorTest` / `DockedShipOperationsTest`。
- **没覆盖的**：`Retryable` 与 `Rejected` 的边界由组合根自己判（评估缺失 = 可重试，
  已停靠 / 无会话 = 拒绝），没有平台侧判据可依据。

### 2.3 两个超时与"提前结束"

- **原来的设计**：只有 `SEEKING`（15 s）与 `WAITING_SITE`（30 s）有上限。
- **新的设计**：
  | 阶段 | 上限 | 超时动作 |
  | --- | --- | --- |
  | `DESCENDING` | 120 s | `abortLanding()` → 跳过该航点（`DESCENT_TIMEOUT`） |
  | `TAKING_OFF` | 45 s | 结束航线，`abortReason = TAKEOFF_TIMEOUT`，**不写跳过记录** |
- **为什么是这两个数**：产品 `SurfaceApproach` 自己 扫描 ≤ 60 s + 下降 ≤ 45 s，120 s 留一倍余量；
  起飞按模拟器实测 19.8 s 取约 2.3 倍余量（改前草案写 20 s，只比实测多 0.2 s，已按实测改正）。
- **影响**：`RouteRunner.noteTakeoffTimeout`、`RouteDirector.waitForDock` / `waitForTakeoff`、
  `RouteProgress.RouteSkipReason`（新增 `DESCENT_TIMEOUT` / `TAKEOFF_TIMEOUT` / `LANDING_REJECTED`）。
- **没覆盖的**：`FLYBY` 航点没有超时（该动作本身还未实现）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/autopilot.md`](../design/autopilot.md) | §2 跳过语义补"请求 ≠ READY"；§4 新增 A4 行与 §4.1 模拟器读数表 |
| [`docs/plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | W1 状态表 A4 行改为已完成 + 缺口 #12/#13/#14 标注已修 |
| [`docs/handover/handoff-2026-11-22.md`](../handover/handoff-2026-11-22.md) | 追加 A4 段落与复测清单 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` | 全量通过（新增 6 例：非 READY 可请求 / 拒绝重试后跳过 / 下降超时 / 起飞超时 / 非起飞阶段忽略 / 产品放弃原因原样） | JVM 已验证 |
| 模拟器：`land 150 2` → `landing start` | `LEVEL` → `DESCENT`（150 → 5.1 m，22 s）→ `DOCKED 5.000 m` | 模拟器已验证 |
| 模拟器：停靠态 `landing start` | `被拒绝（已停靠，离开停靠只有起飞）` | 模拟器已验证 |
| 模拟器：两航点航线 | 地球停靠 → 自动起飞（19.8 s）→ 谷神星 `SEEKING` 15 s → `跳过 原因=航点不可达`；终态 `FINISHED 跳过=1` | 模拟器已验证 |
| 模拟器：非 READY 落点的 `SCAN` | **未造出**：地球 150 m 的 5 组经纬度全是 `READY`（倾角 5.1° / 起伏 0.13 m 仍判 READY） | 未验证（模拟器侧） |
| 模拟器：`DESCEND` / `TAKEOFF` 超时真实触发 | 未触发（产品正常完成）。超时路径只有 JVM 用例覆盖 | 未验证（模拟器侧） |

## 5. 未决问题

1. **非 READY 落点怎么造**：需要一个"陡坡 / 碎石地"测试点，或给调试指令加"强制判定"入口
   （属于调试后门，需单独拍板），否则 `SCAN` 的横向位移永远只能在 JVM 里验。
2. **`SCAN` 期间 T3 未接管**（200 m 高于 87 m 门槛）：扫描看到的是 T2/T1 表征，
   真机上"漂移后地形换脸"是否可接受未验证。
3. **起飞超时后的处置**：现在只结束航线并保留 `abortReason`，玩家侧（HUD）还没有任何提示。
