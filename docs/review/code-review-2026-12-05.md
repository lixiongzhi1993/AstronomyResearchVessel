# 全项目架构与数据流审查（2026-12-05）

- 日期：2026-12-05
- 范围：`app/src/main/java` 全量 802 个 `.kt` / 242 985 行；对照 562 个测试文件 / 94 841 行
- 方法：import 图全量解析（脚本口径见附录 A）+ 关键文件逐段通读 + 与
  [`architecture-audit-2026-11-21`](architecture-audit-2026-11-21.md) 基线对比
- 档位：**全部为静态阅读结论（`未验证`）**。本文只负责"说清在哪一行、为什么会这样"，
  动手修之前必须按 [`bug-knowledge-base.mdc`](../../.cursor/rules/bug-knowledge-base.mdc)
  先查库、再判新旧、并复现一次。

> **本文不评价画面好坏**。判据按 [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc)：
> 违反原则 1（模拟）的条目不得低于 P1；结构调整一律以"删掉一个模块还编不编得过"为准。

---

## 零、结论速览

18 条，其中 **P0 2 条 / P1 7 条 / P2 4 条 / P3 5 条**。

> **修复进度（2026-12-05 追加）**：R4 / R8 / R14 / R15 四条已修复并各自建档、跑完回归与模拟器验证：
> [BUG-0280](../bugs/BUG-0280-immersive-chart-mode-setting-ignored.md)（R4）、
> [BUG-0281](../bugs/BUG-0281-surface-handover-require-crash.md)（R8）、
> [BUG-0282](../bugs/BUG-0282-clamp-outside-eye-atan-vs-asin.md)（R14）、
> [BUG-0283](../bugs/BUG-0283-hud-pointer-elevation-asin-nan.md)（R15）。
> **2026-12-05 第二批**：R9（`universe ↔ surface` 环再收口）、R12（角径公式收敛）、
> R13（分层契约自动锁，**部分完成**）、R5（帧阶段顺序契约，**部分完成**：顺序已锁、调用未搬）
> 已处理，见
> [`docs/changes/2026-12-05-universe-surface-decoupling-and-angular-size.md`](../changes/2026-12-05-universe-surface-decoupling-and-angular-size.md)、
> [`docs/changes/2026-12-05-frame-stage-order-contract.md`](../changes/2026-12-05-frame-stage-order-contract.md)
> 与 ADR-0025 §7。SCC 由 21 包降到 **19 包**（`celestial` / `atmosphere` 退出），R2 仍成立。
> **2026-12-05 第三批**：R10（调试端口改为进程内单一所有者 + 地表帧阶段表）已修复，见
> [`docs/changes/2026-12-05-debug-port-single-owner-and-surface-frame-stages.md`](../changes/2026-12-05-debug-port-single-owner-and-surface-frame-stages.md)。
> **2026-12-05 第四批**：R11（星图呈现单源）与 R13（分层契约落成数据表）已修复，见
> [`docs/changes/2026-12-05-chart-presentation-single-source.md`](../changes/2026-12-05-chart-presentation-single-source.md)
> 与 [`docs/changes/2026-12-05-layering-contract-as-data.md`](../changes/2026-12-05-layering-contract-as-data.md)。
> **2026-12-05 第五批**：R6（`surface ↔ porthole` 环）已拆，见
> [`docs/changes/2026-12-05-surface-world-rig-moved-to-content.md`](../changes/2026-12-05-surface-world-rig-moved-to-content.md)。
> **2026-12-05 第六批**：R7（`platform` 分层倒置）已拆，见
> [`docs/changes/2026-12-05-store-adapters-follow-their-domain.md`](../changes/2026-12-05-store-adapters-follow-their-domain.md)；
> R16（出舱形态文档与代码不符，实际扫出 11 处，非报告说的 2 处）与 R18（4 处
> `!!` 改成类型可证的空安全）已处理，两者都是"只改注释 / 只改写法"的口径，无设计变更，
> 记录在本文 §5.4 / §5.7；R16 附带新增 `EgressStageStyleContractTest` 结构锁。
> **2026-12-05 第七批**：R17（`universe` 的 20 个 SDK 文件搬进 `adapter/`，`frozenSdk`
> 债务表删除、进硬规则）已修复，见
> [`docs/changes/2026-12-05-universe-sdk-files-into-adapter.md`](../changes/2026-12-05-universe-sdk-files-into-adapter.md)。
> 其余条目（R1 / R2 / R3）**未动**，仍是本轮审查的结论。
>
> **2026-12-05 晚补记（R1 第一刀）**：`R1` / `R3` 已**上闸**并完成第一次机械缩减 ——
> `tablet/PortholeEditorHost.kt` 26 062 → **25 242** 行（105 个文件级常量迁到同包
> `PortholeEditorHostTuning.kt`），新增 `HostBudgetRules` + `HostBudgetTest` 棘轮
> （涨也红、跌也红，只锁 import 行 / 可变字段 / 函数 / 一级包四个**结构**指标）。
> 结构面未动，**R1 / R2 仍是 P0**；口径见
> [`docs/changes/2026-12-05-composition-root-budget-and-tuning.md`](../changes/2026-12-05-composition-root-budget-and-tuning.md)。

一句话结论：**领域逻辑本身（飞行、档位、星表、编解码）比 11-21 更好，但"装它们的容器"
在持续膨胀——组合根涨了 74%，强连通分量从 7 个包涨到 21 个包。架构层面的欠账在
以每次功能开发 +N 的速度复利。**

| ID | 结论 | 级 | 位置 |
| --- | --- | --- | --- |
| R1 | 组合根 `PortholeEditorHost` 24 767 行 / 496 函数 / 355 可变字段 / 630 import / 33 个一级包；比 11-21 的 14 268 行涨 73.6%。**2026-12-05 晚：结构规模已上闸（`HostBudgetRules`），常量块迁出后 25 242 行；审查后新增的函数/字段也一并锁进预算（507 函数 / 356 字段 / 633 import / 34 包），结构面未动，仍 P0** | **P0** | `tablet/PortholeEditorHost.kt` |
| R2 | **19 个一级包仍在同一个强连通分量**（11-21 是 7 包，本审查首测 21 包）；删掉 `debug` + `tablet` 之后依然成立 → "删掉一个模块只改组合根"对 19 个包都不成立 | **P0** | 全项目 import 图 |
| R3 | 第二条巨类 `PortholeSpace` 10 037 行 / 237 函数，同时持有窗内宇宙、天空层、球面代理、T2 光栅、环、黑洞。**2026-12-05 晚：已上闸（实测 10 501 行 / 239 函数 / 136 字段 / 212 import / 14 包），结构未动** | P1 | `porthole/PortholeSpace.kt` |
| R4 | ✅ **已修复（[BUG-0280](../bugs/BUG-0280-immersive-chart-mode-setting-ignored.md)）** · 星图"表盘 / 沉浸"两套实现并存，切换靠**编译期常量** `DEBUG_IMMERSIVE_STAR_MAP` 在 10 处分派；设置页的 `mode` 写了没人读，`fallBackToTabletop()` 零调用 | P1 | `debug/DebugSwitches.kt:955`、`settings/ImmersiveChartSettings.kt:77` |
| R5 | ✅ **已修复（2026-12-05）** · 帧循环 35 个 `advance*` 之间有 30 条硬性顺序约束注释；顺序错了不会编译失败，只会画面错。已新增 `frame/FrameStage`（35 阶段 + 违反后果）与 `FrameStageOrderTest`（读源码锁顺序），地表侧另有 `SurfaceFrameStage`（16 段）+ `SurfaceFrameStageOrderTest`；**调用尚未搬进列表**（需要先抽帧上下文，属 R1） | P1 | `tablet/PortholeEditorHost.kt` |
| R6 | ✅ **已修复（2026-12-05，见 [修改报告](../changes/2026-12-05-surface-world-rig-moved-to-content.md)）** · `surface` 直接 import `porthole` 的渲染实现，`porthole` 又 import `surface` 51 条（其中 14 条是 `surface.adapter` 的工厂）→ 两个表现层互相依赖实现。根因是 `surface/adapter/SurfaceWorldRig.kt`（3 591 行）**是 T3 世界的装配者**（同时认识 avatar / egress / portal / tablet / porthole），不是"地表渲染能力"，却住在 `surface` 里，**同一个文件**同时造成 `surface → porthole` 与 `surface → tablet` 两条越界。已移到 `content/SurfaceWorldRig.kt`（Stage 层组合根），两条冻结边**销账**，并改为三条硬禁止边（`surface → porthole / tablet / content`）；`porthole → surface`（舷窗消费地表渲染）是正向，退出债务表 | P1 | 见 §4.6 |
| R7 | ✅ **已修复（2026-12-05，见 [修改报告](../changes/2026-12-05-store-adapters-follow-their-domain.md)）** · `platform`（最低层）反向 import 3 个领域包（`autopilot` / `flight` / `window`）= 分层倒置。根因是三个 `*Store.kt` 把**存档格式**（`RouteDraft.decode` / `FlightSaveCodec` / `PortholeRegistryCodec`）钉在最低层。口径定为**适配器跟着被存的数据走**（与既有 `starmap/StarMapNavStore` 同一做法）：`RoutePlanStore`→`autopilot`、`FlightSaveStore`→`flight`、`PortholeStore`→`window/session`；三条冻结边销账并改成硬禁止边（`platform → autopilot / flight / window`），注入验证会红。`platform` 现只剩 SDK 桥（`VectorBridge`/`QuatMath`/`TextureBinding`）、观测（`PerfTrace`/`DeviceStatusMonitor`）与入口（`SpatialApplication`）；"工具抽屉"的拆分（`SpatialApplication → mainApp`）留给 R1/R2 | P1 | 见 §3.3 末尾 |
| R8 | ✅ **已修复（[BUG-0281](../bugs/BUG-0281-surface-handover-require-crash.md)）** · `surface` 构造函数带 4 条 `require(...)`，而它在**停靠每帧**被构造；一个退化向量直接 FATAL 崩进程 | P1 | `egress/SurfaceHandover.kt:85-94` |
| R9 | ✅ **已修复（2026-12-05，见 [修改报告](../changes/2026-12-05-universe-surface-decoupling-and-angular-size.md) / ADR-0025 §7）** · ADR-0025 写明"已实施"，但 `universe ↔ surface` 环**回潮**（`universe`→`surface` 1 文件，`surface`→`universe` 6 文件）。根因是"跨域共享量该放哪"没写进规则：`fnv1a64`→`math`、`smoothstep`→`math`、`SunAngularSize`→`celestial.photometry`、`CloudField`/`CloudDeck`→`celestial.appearance`、两个太阳常量→`celestial.photometry.StellarConstants`；两个方向直边现为 **0**，`celestial → universe` 也归零 | P1 | 见 §3.4 |
| R10 | ✅ **已修复（2026-12-05，见 [修改报告](../changes/2026-12-05-debug-port-single-owner-and-surface-frame-stages.md)）** · 两个组合根各建一个 `DebugCommandServer` 抢同一个端口，靠"重试"绕 EADDRINUSE；交接瞬间的指令会打到错的 Stage。现在 `DebugCommandChannel` 进程内只绑一次套接字，`DebugChannelOwnership` 裁定消费者（最多一个活跃 / 其余排队 / 自动晋升），空窗期回 503；同轮把地表帧阶段纳入契约（`SurfaceFrameStage` + 源码顺序锁） | P2 | `debug/command/DebugCommandChannel.kt`、`frame/SurfaceFrameStage.kt` |
| R11 | ✅ **已修复（2026-12-05，见 [修改报告](../changes/2026-12-05-chart-presentation-single-source.md)）** · 三处跨模块"隐式契约"（初始 HUD 集合 = 沉浸星图可见集 = 星图沙盘可见集）只写在注释里。现在由 `ChartPresentationPolicy.resolve` 一次派生（含"装配了但实体层没建起来 ⇒ 不算已放出 + 降级"），组合根改为一个 `applyChartPresentation()`；锁测试 = `ChartPresentationPolicyTest`（组合）+ `ChartPresentationWiringTest`（源码结构） | P2 | 见 §4.3 |
| R12 | ✅ **已修复（2026-12-05）** · 角径公式曾有 5 份并行实现（3 处 `atan`，上限 45°，贴地必错），`math/AngularSize` 自称"唯一算法"却没人调它。现在 `math/AngularSize.asin(ratio.coerceAtMost(1.0))` 是唯一公式源，`SunAngularSize` 与 `CelestialDepthCompression` 改为一行委托 | P2 | 见 §5.5 |
| R13 | ✅ **已修复（2026-12-05，见 [修改报告](../changes/2026-12-05-layering-contract-as-data.md)）** · 分层方向原来只有 `LayeringContractTest` 的 6 个硬编码方法，`surface ↔ porthole`、`platform → autopilot / flight / window` 这些环无人管。现在规则落成数据表（`LayeringRules`：**13 条禁止边 / 6 条冻结边** / 5 个叶子包 / 1 个受限包 / 18 个零 SDK 包 / 16 个 adapter 例外包 / 20 个 universe SDK 债务文件；R6 拆环后冻结边再少 2 条），扫描器 `LayeringAudit` 只读源码文本，冻结项"只许减少、修好必须销账"，另有 `LayeringAuditTest` 用临时源码树自测护栏本身。**仍未引入** detekt / ktlint 的 IDE 期提示（只在 `testDebugUnitTest` 拦） | P2 | 见 §4.5 |
| R14 | ✅ **已修复（[BUG-0282](../bugs/BUG-0282-clamp-outside-eye-atan-vs-asin.md)）** · `CelestialDepthCompression.clampOutsideEye` 用 `atan` 算渲染角径，而**同文件** `placementOf` 注释明写"这里不能再改用 atan"；当前无产品调用，测试也没锁角径 | P3 | `universe/CelestialDepthCompression.kt:194` |
| R15 | ✅ **已修复（[BUG-0283](../bugs/BUG-0283-hud-pointer-elevation-asin-nan.md)）** · `hudPointerElevationDegrees` 对 `normalized().y` 直接 `asin`，未 clamp；同文件相邻函数已 clamp，口径不一致 | P3 | `hud/HudDeckInput.kt:214` |
| R16 | ✅ **已修复（2026-12-05）** · 出舱形态的 KDoc 写 `Full`、代码是 `Mixed`。审查只报了 2 处，按同一形态扫全仓实际是 **11 处**（`EgressStageTransition` 2、`EgressScenePolicy`、`DebugCommandParser` 帮助文本、`DebugCommand` 2、`SurfaceWorldRig`、`SurfaceStage` 探针说明、`Main` 2、`UniverseStage`、`EgressPhase`、`PortholeEditorHost` 2，另加 `docs/design/egress.md` 的状态机图）。新增 `EgressStageStyleContractTest`（结构锁：产品形态必须 `Mixed` + 旧句式正则，命中即红），写完后它当场又抓出 4 处漏改 | P3 | 见 §5.4 |
| R17 | ✅ **已修复（2026-12-05）** · `universe` 93 个根文件里 20 个直接 import `com.pico.spatial.*`，只有 10 个放 `adapter/` → "领域包"实为"领域+渲染"。20 个文件已全部搬进 `universe/adapter/`，根目录现在 **0 条 `com.pico.*`**；`frozenSdk` 债务表随之删除，`universe` 进 `sdkFreeOutsideAdapter` 硬规则 | P3 | 见 §3.5 |
| R18 | ✅ **已处理（2026-12-05）** · 50 处 `!!` 抽查未发现会在运行时空指针的用法（都是 `x != null` 后紧跟的智能转换限制）。按 §5.7 的结论只改"注释级保证、类型证不出来"的 4 处（全在 `content/SurfaceWorldRig.kt`：气态海面日志、`shadowLine` 两条、`applyBeacon` 的 `origin`），该文件代码里现在 0 处 `!!`；其余 47 处不动（改它们属重构） | P3 | 见 §5.7 |

---

## 一、规模基线（与 11-21 对比）

| 指标 | 2026-11-21 | 2026-12-05 | 变化 |
| --- | --- | --- | --- |
| 主源码 | 约 640 文件 | **802 文件 / 242 985 行** | — |
| 一级包 | 24 | **41** | +17 |
| `PortholeEditorHost` 行数 | 14 268 | **24 767** | **+73.6%** |
| 同上 · 函数数 | 308 | **496** | **+61.0%** |
| 同上 · 可变字段 | 218 | **355** | **+62.8%** |
| 同上 · import | 374 | **630** | **+68.4%** |
| 一级包双向依赖 | 15 组（5 组领域反向） | **16 组**（不含 `debug` 为 11 组） | +1 组 |
| 强连通分量（**剔除**组合根） | **7 包** | **21 包** → 收口后 **19 包** | **2.7× 恶化** |
| 测试 | 约 300 文件 | 562 文件 / 94 841 行 | — |

`tablet` 一个包 37 文件 32 601 行，其中 76% 是 `PortholeEditorHost` 这一个文件。
`universe` 93 文件 21 193 行 + `surface` 61 文件 17 025 行，两者合计占主源码 15.7%，
且互为依赖（R6 / R9）。

**读法**：11-21 那次审查给出的 P0 是"组合根越界"，两个月后同一个文件又长了 10 499 行。
这不是"当初没修"，是"每天都在继续加"。

---

## 二、数据流：真实长什么样

### 2.1 唯一推进点

除了 `SurfaceStage` 的自有 tick，全项目只有一条帧循环：

```text
ContentStage / PortholeEditorHost.advanceFlight(deltaSeconds)
├─ drainDebugCommands()                        ← debug（宿主脚本注入）
├─ scene.pumpPendingBuilds()                   ← porthole 网格构建（异步 IO 的落地点）
├─ applyGazePartitionIfNeeded()                ← hud 分屏
├─ flightSession.advance(dt)                   ← flight（唯一状态所有者）→ drive（档位）→ warp
├─ advanceSystemCruise(...)                    ← navigation（几何）+ universe（星表）
├─ advanceWarpSkyHandoff(...)                  ← warp → universe（天空层交接）
├─ advanceStructureDock / ApproachGate(...)    ← landing / egress
├─ advanceSkyFollow(...)                       ← universe 天空跟眼
├─ advanceWarpShear(...)                       ← universe 剪切
├─ surfaceBands.update(...)                    ← surface（天文几何）→ porthole（球面代理）
├─ publishSurfaceHandover(...)                 ← egress.SurfaceHandover → SurfaceStage
├─ hudDeck.advance(...)                        ← hud / readout / navsphere
└─ starMapHost.advance(...) / immersiveChart   ← starmap（两套，见 R4）
```

这条链**方向是对的**：`FlightSession` 是唯一写者（`private val mutableState`，
对外只发 `StateFlow`，见 [`FlightSession.kt:504`](../../app/src/main/java/com/spacetraveler/flight/FlightSession.kt)），
`drive` 是无出边的纯领域包（fan-out 0），`math` 是 fan-in 64 的纯工具包。
**这三处是 11-21 之后真正做得更稳的部分。**

### 2.2 三条跨模块隐式链

| 链 | 路径 | 契约写在哪 |
| --- | --- | --- |
| **出舱** | `flight` → `surface`（band 几何） → `egress.SurfaceHandover` → `content.SurfaceStage` → `surface.adapter.SurfaceWorldRig` → `universe`（天空）+ `room`（房间透传） | 结构体字段（好） |
| **回舱** | `surface.onDoorTraversal` → `EgressStageTransition` → `PortholeEditorHost`（`docked`） | 回调 + Stage 切换（好） |
| **存档** | `flight` / `window` / `porthole` → `platform.*Store` → `*Codec` | 字符串编解码（有边界校验，好） |

出舱 / 回舱这两条是**唯一带显式数据契约**的跨模块链路，其余全是"组合根里的一个函数调用"。

### 2.3 数据流里最危险的一段

`publishSurfaceHandover`（`PortholeEditorHost` 附近）在**停靠状态下每帧**构造
`SurfaceHandover`。它是个 `data class`，构造函数带 4 条 `require`：

```text
egress/SurfaceHandover.kt:85-94
init {
    require(groundHeightM.isFinite())      { ... }
    require(anchorDirection.length() > MIN_DIRECTION_LENGTH) { ... }
    require(sunDirectionBody.length() > MIN_DIRECTION_LENGTH) { ... }
    require(playerCount >= 1) { ... }
}
```

`require` 抛的是 `IllegalArgumentException`。在帧循环里抛 = 未捕获 = 进程崩。
`anchorDirection` 来自 `geometry.outwardDirectionUnit`，`sunDirectionBody` 来自
`surfaceBands.sunDirectionOf(...)` —— 两者都是天体几何算出来的，天体退化（半径 0、
相机与球心重合、双精度累积误差）时**恰好会给出近零向量**。
设计上这里应该是"拒绝出舱 + 记一条 WARN"，而不是让整个应用死掉。

---

## 三、架构违例

### 3.1 R1 组合根：24 767 行不是"大文件"，是"没有边界"

`PortholeEditorHost` 现在同时承担 8 个角色：

| 角色 | 证据 |
| --- | --- |
| DI 容器 | 355 个 `private var` |
| 帧调度器 | 35 个 `advance*` |
| 平台 ECS 适配 | 630 import / 33 个一级包 |
| 存档迁移 | 直接读 `platform.*Store` |
| 手势/输入分派 | immersive 手势、pointer、keyboard |
| 调试通道宿主 | `DebugCommandServer` |
| 日志节流 | 自带一套节流规则 |
| Stage 生命周期 | `closeStage` / `openStage` |

`modular-decoupling.mdc` §二 给出的验金石是"**删掉某个功能模块时，除了组合根，其他模块不需要改**"。
R2 说明这条验金石现在对 21 个包**全部不成立**。

#### 3.1.1 2026-12-05 晚：先上闸，再拆（本轮只做了第一刀）

本文 §6 的结论是"**不建议**先拆组合根"（R2 的 SCC 还没解）。但同一份审查也记着它
11-21 → 12-05 长了 73.6%，而**审查写完当天又长了 1 295 行**——这段时间里"加功能"
与"再加一块责任"是同一件事，且没有任何信号。所以本轮补的是"让增长变成一次可见的决定"：

| 动作 | 结果 |
| --- | --- |
| 类体之后 105 个文件级 `val` / `const val` 迁到同包 `PortholeEditorHostTuning.kt` | 26 062 → **25 242** 行（-820），零 import 新增、零行为变更 |
| 新增 `HostBudgetRules`（数据表）+ `HostBudgetTest`（棘轮） | 锁 `import 行` / `可变字段` / `函数` / `一级包` 四个**结构**指标，涨也红、跌也红 |
| 行数**不锁** | 补注释不该逼人改预算数字（否则训练成"红了一次性改大"） |
| `porthole/PortholeSpace.kt`（R3）同时登记 | 10 501 行 / 239 函数 / 136 可变字段 / 212 import / 14 包 |

下一刀（已写进预算表的 `nextSlice`）：按 36 个 `advance*` 抽 `FrameContext`，
再把调用序列交给 `frame/FrameStage` 列表——`R5` 的调用迁移依赖这一步。

**注意**：这一刀只降行数，**结构面（8 个角色、19 包 SCC）一点没动**，所以 R1 / R2 仍是 P0。

### 3.2 R2 强连通分量：21 个包

import 图（一级包粒度）跑出来的强连通分量，剔除 `debug` 与 `tablet`（组合根）之后：

```text
21 包 SCC:
  atmosphere autopilot avatar blackhole celestial egress flight landing lighting
  locomotion navigation platform portal porthole readout room star surface universe warp window
```

单独剩 2 包：`settings ↔ starmap`（`ImmersiveChartSettings` 与沉浸星图宿主互引）。

> **2026-12-05 收口后重算（同口径）**：**19 包**，`celestial` 与 `atmosphere` 已退出
> （R9 把 `celestial → universe` 直边清零）。下表里的
> `surface → celestial → universe → surface` 这条环因此不存在；其余环路不变。

SCC 内部的环（每条都能指到具体 import）：

| 环 | 形态 |
| --- | --- |
| `surface → porthole → surface` | 地表世界 import 舷窗渲染；舷窗 import 地表工厂 |
| `surface → universe → surface` | 6 文件 ↔ 1 文件（R9） |
| `surface → celestial → universe → surface` | 天体外观 ↔ 星表 ↔ 地表 |
| `surface → landing → surface` | 地形 ↔ 降落剖面 |
| `surface → locomotion → surface` | 地表 ↔ 行走 |
| `surface → navigation → surface` | 地表 ↔ 轨道环 |
| `surface → egress → surface` | 地表 ↔ 出舱交接 |
| `warp → universe → warp` | 跃迁 ↔ 星表 |
| `platform → window → platform` | 平台 ↔ 舷窗存档格式 |
| `universe → autopilot → flight → universe` | 星表 ↔ 自动驾驶 ↔ 飞行 |

`surface` 在这个 SCC 里有 **12 条出边**、`universe` 有 **7 条**。二者是分量的"中枢"，
所以任何一次"把 surface 拆出去"的尝试都会牵到 12 个包——这就是过去两次重构没做成的原因。

### 3.3 R7 分层倒置：`platform` 被当成 `utils/`

`modular-decoupling.mdc` §一 的依赖方向是：

```text
表现层  →  领域能力  →  平台适配
```

实际是：

```text
platform/RoutePlanStore.kt:5   import com.spacetraveler.autopilot.RouteDraft
platform/RoutePlanStore.kt:6   import com.spacetraveler.autopilot.RoutePlan
platform/PortholeStore.kt:5    import com.spacetraveler.window.session.PortholeRegistryCodec
platform/PortholeStore.kt:6    import com.spacetraveler.window.session.PortholeSnapshot
platform/FlightSaveStore.kt:5  import com.spacetraveler.flight.FlightSave
platform/FlightSaveStore.kt:6  import com.spacetraveler.flight.FlightSaveCodec
```

平台层知道了**存档格式**，等于把 `window` 的编码器和 `flight` 的序列化契约钉死在最低层。
同时 `platform` 的 fan-in 是 23（仅次于 `math` 64、`universe` 30），说明它已经是"什么都往里放"
的抽屉：`VectorBridge` / `QuatMath` / `TextureBinding`（SDK 桥）与
`PerfTrace` / `DeviceStatusMonitor`（观测）与 4 个 `*Store`（持久化）与 `SpatialApplication`（入口）
共处一包。这**正是** `modular-decoupling.mdc` §一 明令禁止的"按技术层切包"。

**2026-12-05 已修复（倒置部分）**：口径是**适配器跟着被存的数据走** ——
存档格式（`RouteDraft.decode` / `FlightSaveCodec` / `PortholeRegistryCodec`）属于领域，
所以 IO 类也归领域，而不是归最低层。仓库里本来就有这个先例（`starmap/StarMapNavStore`）。

| 原路径 | 现路径 | 为什么归这里 |
| --- | --- | --- |
| `platform/RoutePlanStore.kt` | `autopilot/RoutePlanStore.kt` | 航线模型与它的编解码都在 `autopilot` |
| `platform/FlightSaveStore.kt` | `flight/FlightSaveStore.kt` | `FlightSaveCodec` 是存档契约本身 |
| `platform/PortholeStore.kt` | `window/session/PortholeStore.kt` | `PortholeRegistryCodec` / `PortholeSnapshot` 的邻居 |

结果是 `platform` 对项目内领域的直边**归零**（只剩 `math` 这个叶子），三条冻结边销账、
改为硬禁止边（`platform → autopilot / flight / window`），注入一条 import 会立刻红
（实测：`platform/VectorBridge.kt` 加 `import com.spacetraveler.flight.FlightSave` ⇒
`LayeringContractTest` 报 `platform → flight：platform/VectorBridge.kt`）。
细节见 [修改报告](../changes/2026-12-05-store-adapters-follow-their-domain.md)。

**仍未做的部分**：`platform` 作为"技术层抽屉"本身没拆 —— `SpatialApplication.kt` 仍
`import com.spacetraveler.mainApp` 与 `debug.perf`，那是**入口**在最低层的问题，
归属 R1/R2（组合根与入口），不在 R7 的口径里。`QuatMath` / `VectorBridge` / `TextureBinding`
是 SDK 桥，留在这里是对的。

### 3.4 R9 ADR-0025 回潮

`docs/architecture/ADR-0025-*.md` 已标"已实施"，结论是 `universe` 与 `surface` 之间
不再互相 import。实测：

| 方向 | 文件数 | 例子 |
| --- | --- | --- |
| `universe` → `surface` | 1 | `BodyImpostorTexture.kt` import `surface.CloudField`、`surface.smoothstep` |
| `surface` → `universe` | 6 | `SurfaceWorldRig.kt`、`SunDisk.kt`、`PlanetSurfaceView.kt`、`PlanetSurfaceShaderRequest.kt`、`PlanetSurfaceRecipe.kt` … import `universe.SunAngularSize`、`universe.fnv1a64` |

**为什么回潮**：`SunAngularSize` 与 `fnv1a64` 是"既像天文又像渲染"的量。按 ADR 它们该住在
`math` 或 `celestial`（`celestial` 已有 `SunAngularSize` 的兄弟实现），但被放在了 `universe`，
于是 `surface` 只能反向依赖。ADR 文本没有规定"跨域共享量放哪"，所以每次都被顺手放回 `universe`。

> 这条正是 `algorithm-provenance` / ADR 类文档的通用失效模式：**只写"不许 A→B"，
> 不写"原本想共享的 X 该放哪"，规则就会被绕过。**

**2026-12-05 已修复**：按上面这条诊断补了"共享量归属"规则（纯算法 → `math`、天体外观与测光
→ `celestial`、行星描述 → `planet`），把 `fnv1a64` / `smoothstep` / `SunAngularSize` /
`CloudField` / `CloudDeck` / 两个太阳常量全部迁到更低层，并新增 `LayeringContractTest` 让回潮
变成构建期红灯。三个方向的直边现在都是 0；`celestial` 随之退出 SCC。
细节见 [ADR-0025 §7](../architecture/ADR-0025-planet-data-owner.md#7-2026-12-05-复核与再收口r9)
与[修改报告](../changes/2026-12-05-universe-surface-decoupling-and-angular-size.md)。

### 3.5 R17 ADR-0008：领域包里的渲染

`universe` 93 个根文件、只有 10 个在 `adapter/`。20 个根文件直接 import `com.pico.spatial.*`：

```text
BodyImpostorMesh BodyImpostorTexture DeepSkyAtlas DeepSkyMesh EarthDiscRefresher
MeshProbe PlaneProbe PortalMaterialProbe ResourcePoolProbe SkyBackdropCover SkyDome
Starfield StarGlareTexture StarPointMesh SunDiskMesh UniverseWorldDecorator
VoidGalaxyImpostor VoidGalaxyMesh VoidSkyBackdrop
```

其中 4 个是 `*Probe`（调试探针）住在领域包里。对比 `surface`（61 根 / 24 adapter）、
`telescope`、`cockpit` 都做了 adapter 分离，`universe` 是唯一没做的。
后果：`universe` 根目录 339 条 import 里有 **120 条是 `com.pico.*` / `android.*`**，
这也是它 fan-out 18 的原因之一。

**2026-12-05 已修复**：上列 20 个文件全部 `git mv` 进 `universe/adapter/`（包名同步为
`com.spacetraveler.universe.adapter`），全仓 35 个文件的 import 一并改写；随后按"顶层声明表"
补齐两个方向缺的 import（47 + 461 条，其中 461 条在测试里 —— 测试原本靠同包可见性）。

收口动作：

| 项 | 改法 |
| --- | --- |
| `LayeringRules.frozenSdk`（20 个文件的冻结债务表） | **删除**。债务清零后这张表只剩"空表"，留着会让人以为还能再欠 |
| `LayeringRules.sdkFreeOutsideAdapter` | 加入 `universe` → 与 `surface` / `telescope` / `cockpit` 同一硬规则 |
| `LayeringContractTest` | `冻结的 SDK 债务只许减少` 换成 `universe 的非 adapter 文件不得 import 平台 SDK` |
| 负向验证 | 往 `universe/SkySpherical.kt` 注入 `import com.pico.spatial.core.math.Vector3` ⇒ 两条规则同时红（`渲染包的非 adapter 文件不得 import 平台 SDK` + `universe 的非 adapter 文件…`），移除后 0 失败 |

工具：`tools/refactor/move_universe_sdk_files.py`（搬移 + 改包名 + 改 import，`--dry-run` 默认）、
`add_universe_imports.py`（补 `universe` 家族内部缺的 import）、`add_test_imports.py`（补测试）。
三个脚本都留档，因为它们记录了本轮踩到的两个坑：① 补 import 必须排除 **private 顶层声明**
（`DeepSkyMesh.kt` 里的 `private fun dot` 补了会 `Cannot access`）；② 顶层符号抽取必须包含
`suspend fun`（否则 `probeMeshAnchors` / `runMeshPoolProbe` 四条漏网）。

详见 [修改报告](../changes/2026-12-05-universe-sdk-files-into-adapter.md)。

### 3.6 R4 两套星图 + 编译期开关

```text
debug/DebugSwitches.kt:955   const val DEBUG_IMMERSIVE_STAR_MAP = true
```

10 处分派点：

| 行 | 作用 |
| --- | --- |
| 3146 | 建/不建沉浸星图宿主 |
| 5085 | 星图面板绑定（沉浸时提前 return） |
| 5115 | `bindStarMapPanel` 提前 return |
| 13946 | 手势是否归沉浸图 |
| 14161 | 指针命中分派 |
| 14337 | 帧推进分派 |
| 14766 | HUD 命中分派 |
| 16843 | 锚点放置 |
| 16858 | 初始化 |

而设置页 `SettingsAppScreen.kt:217-234` 写的是 `immersiveChart.mode`（持久化到 SharedPreferences），
`ImmersiveChartSettings.kt:77` 的 `fallBackToTabletop()` **零调用者**。

三处后果：

1. **设置页在骗用户**：开关能记住、能显示，但运行时不读（设计文档
   `docs/design/immersive-star-map.md` §392 写明"禁止在渲染循环里写 `if (immersive)`"）。
2. **表盘模式在运行时不可达**：`DEBUG_IMMERSIVE_STAR_MAP = true` 写死在源码里，
   只能重编译才能回表盘。
3. **降级路径是死代码**：沉浸宿主装配失败时没有 fallback，星图直接不出现，
   且因为 `bindStarMapPanel` 提前 return，表盘那套也不会被绑上——**两条路都断**。

**修复（2026-12-05）**：删除 `DEBUG_IMMERSIVE_STAR_MAP`，改为装配期读一次
`immersiveChartActive = immersiveChartSettings.mode == IMMERSIVE`；10 处分派点全部改写；
`HudInventoryItem.STAR_MAP` 打开时若沉浸模式且 `rigReady == false`，拒绝部署、
`fallBackToTabletop()` 落盘并记 WARN；`chart` / `DEBUG immersive` 在表盘模式下不再初始化惰性宿主。
模拟器 A/B/A 验证（表盘 → 只有旧沙盘与 `StarMapRigRoot`；沉浸 → 13 件实体齐建）。
详见 [BUG-0280](../bugs/BUG-0280-immersive-chart-mode-setting-ignored.md)。

---

## 四、耦合度量化

### 4.1 fan-in / fan-out（一级包）

| 包 | fan-in | fan-out | 文件 | 行数 | 判读 |
| --- | --- | --- | --- | --- | --- |
| `math` | **64** | **0** | 22 | 2 349 | 纯工具，健康 |
| `universe` | 30 | **18** | 93 | 21 193 | 最大且最耦合 |
| `platform` | 23 | 5 | 15 | 1 316 | 抽屉（R7） |
| `surface` | 19 | **16** | 61 | 17 025 | 与 universe 互为环 |
| `warp` | 12 | 3 | 20 | 5 820 | 可接受 |
| `drive` | 11 | **0** | 3 | 980 | 纯领域，健康 |
| `planet` | 11 | 1 | 7 | 1 106 | 纯领域，健康 |
| `flight` | 10 | 4 | 18 | 6 050 | 状态所有者，边界正确 |
| `landing` | 9 | 2 | 7 | 1 189 | 健康 |
| `hud` | 8 | 6 | 21 | 6 079 | 中 |
| `navigation` | 8 | 8 | 21 | 5 948 | 中 |
| `readout` | 8 | 7 | 5 | 1 355 | 中 |
| `autopilot` | 7 | 5 | 23 | 4 733 | 中 |

"健康"的判据：`drive` / `planet` / `math` 三个包 fan-out ≤1，且都是纯 Kotlin，
可以独立删除、独立测试。它们是本项目**应该被复制**的形态，而不是 `universe`。

### 4.2 双向依赖（领域层）

| 对 | 含义 | 是否可用"抽接口"解开 |
| --- | --- | --- |
| `universe ↔ surface` | 天文量与地表渲染互用 | ✅ 把 `SunAngularSize` / `fnv1a64` 移到 `math` 或 `celestial` |
| `surface ↔ porthole` | 地表世界 vs 舷窗渲染 | ✅ **已解开（2026-12-05，§4.6）**：不是"谁负责天空"，而是装配者放错了层——`SurfaceWorldRig` 移到 `content/`，反方向改为硬禁止 |
| `surface ↔ landing` | 地形 vs 降落剖面 | ✅ 剖面吃高度场接口即可 |
| `surface ↔ locomotion` | 地表 vs 行走 | ✅ 行走只吃高度采样器 |
| `surface ↔ navigation` | 地表 vs 轨道环 | ✅ 环只吃相机位姿 |
| `warp ↔ universe` | 跃迁 vs 星表 | ✅ 跃迁只吃目标坐标 |
| `platform ↔ window` | 平台 vs 存档格式 | ✅ 把 Codec 移到 `window`，`Store` 只做 IO |
| `settings ↔ starmap` | 设置 vs 沉浸星图 | ✅ 设置应只被读，不应反向 import |

### 4.3 R11 三处隐式契约

| 位置 | 契约 | 违约后果 |
| --- | --- | --- |
| `hudDeployedItems` 初始集合 | 必须等于 `ImmersiveStarMapHost.visible` | HUD 有图标但点不出图 / 图在但 HUD 没入口 |
| 同上 | 必须等于 `StarMapSandboxHost.playerVisible` | 表盘模式下同样的错位 |
| `DEBUG_IMMERSIVE_STAR_MAP` | 与 `ImmersiveChartSettings.mode` **必须一致** | 设置里切表盘，运行时不切（R4） |

三处都只写在注释里。2026-12-05 那次"传送门假状态"就是第二行的后果。

**可执行的修法**：把三处收敛成一个 `ChartPresentation` 值对象（`mode` + `hudVisible` +
`playerVisible` 三者由**同一个纯函数**派生），HUD 与两套星图都只读它。

**修复（2026-12-05）**：新增 `starmap/ChartPresentation.kt`
（`ChartPresentation` + `ChartPresentationPolicy.resolve`），组合根的
`hudDeployedItems` 改为从 `HudInitialDeployment.cabin()` 派生，星图那一路的全部显隐写进
一个 `applyChartPresentation()`；装配时也重放一次，初始集合不再是"三处注释刚好对上"。
锁测试 `ChartPresentationPolicyTest`（组合）+ `ChartPresentationWiringTest`（源码结构）。
模拟器实测：`hud item star_map` 放出 / 收起都走 `CHART-PRESENTATION ... → 显示=沉浸 / 无`，
与 `IMMERSIVE-CHART: 放出 / 收起整块星图（hud-4）` 一一对应。
改动报告：[`docs/changes/2026-12-05-chart-presentation-single-source.md`](../changes/2026-12-05-chart-presentation-single-source.md)。

### 4.4 R5 顺序耦合：30 条硬性顺序约束

`PortholeEditorHost` 里有 30 条注释明确写"必须排在…之后 / 顺序不能反 / 必须先…"，
`PortholeSpace` 里另有 7 条。例如：

```text
bindStarMapPanel 的 KDoc：必须排在 bindContent 之后：面板要挂到背板下，而背板要进场景容器。
advanceStructureDock 与 advanceStructureApproachGate 写在同一个 perfTrace 块里，顺序靠相邻行保证。
```

问题不是"顺序约束存在"（帧管线天然有顺序），而是：

1. 约束只写在注释里，**改错顺序编译通过、测试通过、只是画面错**；
2. 35 个 `advance*` 都在同一个函数体里顺序调用，没有任何"阶段"结构（`Phase` 枚举 / 有序列表）；
3. 想插一个新阶段时，只能读完整段 200 行注释判断插哪。

**建议（不改行为）**：把这 35 个调用收敛成 `val phases: List<FramePhase>`，每个 phase 自带
`dependsOn` 声明并在 `init` 里校验拓扑序；组合根只留一行 `phases.forEach { it.advance(dt) }`。
这一步能把 R1 的"帧调度器"角色从 24 767 行里摘出来，且**不触碰任何模拟逻辑**。

### 4.5 R13 分层契约落成可执行的数据表

修前只有 6 个 `@Test`，每条硬编码一个方向，"该锁哪些方向"靠人记。现在拆成两层：

| 组件 | 职责 |
| --- | --- |
| `LayeringRules`（纯数据） | 13 条禁止边 / 6 条冻结边 / 5 个叶子包 / 1 个受限包 / 18 个零 SDK 包 / 16 个 adapter 例外包 / 1 组 SDK 债务（20 文件）；每条都带理由与依据文档 |
| `LayeringAudit`（纯扫描） | 按路径推一级包、解析 `import com.spacetraveler.<pkg>.`（含 `as` 别名）、识别 `adapter/` 例外；零 SDK、零编译 |
| `LayeringAuditTest` | 用临时源码树自测护栏本身（子包归属、别名、`adapter/` 跳过、规则表不许重复登记） |

三种力度对应三种现实：

1. **硬规则**（实测已为 0）：分层倒置与 ADR 已拍板的解耦，出现即红；
2. **冻结债务**（R7 / `universe ↔ warp`）：登记当前越界文件，**新增会红、修好不销账也会红**
   —— 债务表一旦能悄悄过期，下次就有人照着过期的表判断"这里本来就允许越界"；
3. **包级约束**：叶子包零项目依赖、`planet` 只许依赖 `math`、18 个领域 / 纯逻辑包零 SDK、
   16 个渲染包只有 `adapter/` 能碰 SDK。

**负向验证**（2026-12-05）：临时给 `math/Vec3.kt` 加一条 `import com.spacetraveler.universe.SkyBody`，
`叶子包不得 import 任何项目包` 立刻红并打印"文件 + import 行 + 依据"；还原后全绿。
（`Vec3.kt` 已用 `git checkout` 还原，工作区无残留改动。）

**未覆盖**：规则只在 `testDebugUnitTest` 拦（没有 detekt / ktlint 的 IDE 期提示）；
扫描的是静态 `import`，同包内的"事实依赖"不在这套规则里；`universe ↔ warp` 仍是债务，
不是"已修好"；R6 的 `surface ↔ porthole` 已在同轮拆掉（见 §4.6），反方向现在是硬禁止边。

---

### 4.6 R6 拆 `surface ↔ porthole` 环：把世界装配者放回 Stage 层

**怎么判定的**：先在规则表里数越界文件，`surface → porthole` 只有 1 个，
`surface → tablet` 也只有 1 个，而且是**同一个文件**：

```text
surface/adapter/SurfaceWorldRig.kt（3 591 行）
  import com.spacetraveler.porthole.PortholeSpace        ← 只为拿地面天空 API（穹顶 / 云 / 太阳盘）
  import com.spacetraveler.tablet.TERRAIN_CHUNK_SHADER_PATH
  import com.spacetraveler.tablet.surface.SurfaceBandAssembly
```

它的 import 表同时还认识 `avatar` / `egress` / `landing` / `lighting` / `locomotion` / `portal` /
`planet` / `celestial` / `surface` / `debug` —— 这是**装配者**的形状，不是"地表渲染能力"的形状。
唯一的构造方也只有 `content/SurfaceStage.kt`。

**结论**：环不是"该抽接口"的问题，而是**归属选错了**。组合根本来就允许依赖一切，
把它放在顶层（`content/`，与 `SurfaceStage` / `UniverseStage` / `EgressStageTransition` 同层）
之后：

| 方向 | 修前 | 修后 |
| --- | --- | --- |
| `surface → porthole` | 冻结债务（1 文件） | **硬禁止边**（0 文件） |
| `surface → tablet` | 冻结债务（1 文件） | **硬禁止边**（0 文件） |
| `surface → content` | — | **新增硬禁止边**（防 `content ↔ surface` 新环） |
| `porthole → surface` | 冻结债务（6 文件，原因是"与上一行构成环"） | **正向依赖，退出债务表**（舷窗消费地表渲染配方） |

**为什么不做"抽端口接口"**：`PortholeSpace` 只有一个实现，为单一实现抽 18 方法接口
属于"为了解耦而解耦"；真正的欠账是 `PortholeSpace` 同时持有窗内宇宙与天空层（R3），
那要拆实体归属，不是加一层接口。

**验证**（2026-12-05，模拟器）：

| 判据 | 结果 |
| --- | --- |
| 全量单测 | 579 套 / 5 464 例 / 0 失败；架构子集 12 例全绿（禁止边 13 条逐条为 0） |
| 负向验证 | 临时给 `surface/CloudLayer.kt` 加 `import com.spacetraveler.porthole.PortholeSpace` → `禁止方向一条都不许出现` 立刻红，打印文件 + import + 依据；还原后全绿 |
| T3 装配（日志） | `SURFACE-STAGE: 地表世界已装配` → `SURFACE-WORLD: 锚点已钉` / `太阳平行光 仰角=45.0° 强度=1999.9 可见=true` / `环境光已挂` / `形象已装配` / `飞船已落地` / `舱外门 配对=成立` |
| T3 图层读数 | `surface world` → 地形=on 块=63/63 穹顶=on 云=on 空气=on 飞船=on 光=on 环境光=on 指示器=on 遮罩=HIDDEN 就绪=true 太阳盘=开 |
| T3 地形 A/B | `surface world terrain off` → 逐像素平均差 **58.74**，差异 > 8 占 **81.76%**（8×8 块最大 126.9，集中在中下部地面）⇒ 画面里的地面确实由移动后的装配者驱动 |
| 回舱 | `board` → `STAGE-OPEN[调试指令 → 舱内]: 平台接受`，无异常 |

**没覆盖的**：`SurfaceWorldRig` 只是**搬家**，没有拆它 3 591 行的内部分段（那是 R1/R5）；
`PortholeSpace` 仍持有天空层（R3）；`porthole → surface` 现在不再有数量上限约束，
若将来出现"舷窗反向要求地表配合"仍是新环，得靠代码审查。

---

## 五、逻辑缺陷与边界条件

### 5.1 R8 `require` 在帧热路径（P1）

见 §2.3。修法：把 `init` 里的 `require` 换成"工厂返回 `null` + 一条 WARN"，
调用方 `publishSurfaceHandover` 在拿到 `null` 时撤回 handover（现有代码已有
`lastSurfaceHandover = null` 的撤回分支，直接复用即可）。

**修复（2026-12-05，[BUG-0281](../bugs/BUG-0281-surface-handover-require-crash.md)）**：
实际采用"非抛出的 `isUsable` 属性"而不是 `null` 工厂——因为它已经是 `data class`，
调用方既有 `lastSurfaceHandover` 的撤回分支，判据与旧 `require` 一一对应。
两处帧内发布点（`publishGasGiantSeaHandover` / `advanceTerrainBand`）为假时 WARN + 撤回。

### 5.2 R14 `clampOutsideEye` 的 `atan`（P3，潜在 P1）

```text
universe/CelestialDepthCompression.kt:141-144   placementOf：
    // 渲染角径 = asin(R_c/d_c)（视锥与球相切的定义式）。
    // 这里**不能**再用 atan：radius 是按 sin 算出来的，用 atan 读回去会把角径算小
    halfAngleDegrees = Math.toDegrees(asin((radius / distance).coerceIn(0.0, 1.0)))

universe/CelestialDepthCompression.kt:194       clampOutsideEye：
    halfAngleDegrees = Math.toDegrees(atan(r / d)),
    physicalHalfAngleDegrees = Math.toDegrees(asin((r / d).coerceIn(0.0, 1.0))),
```

同一个返回对象里，`halfAngleDegrees`（渲染）与 `physicalHalfAngleDegrees`（物理）
用了两套口径。文件头 §34 专门写了一整节"为什么角径必须是 asin 而不是 atan"，
第 46 行还写明"用 atan 的后果是角径天花板 45°，会让 T1→T2 的 60° 永远到不了"。

**严重度当前是 P3**：全项目只有
[`CelestialDepthCompressionTest.kt:305`](../../app/src/test/java/com/spacetraveler/universe/CelestialDepthCompressionTest.kt)
调它，且只断言半径缩小、**没断言角径**。所以它现在不产生线上缺陷，但只要有人把它当
"壳深兜底"接回产品路径，立刻变成 R-class P1（角径回收被误算）。

修法两条，缺一不可：`atan` → `asin`；测试补一条"`clampOutsideEye` 的 `halfAngleDegrees`
必须等于 `physicalHalfAngleDegrees`"。

**修复（2026-12-05，[BUG-0282](../bugs/BUG-0282-clamp-outside-eye-atan-vs-asin.md)）**：两条都做了，
两字段共用同一个 `sinHalf`，测试同时断言相等（1e-9）与 `clampOutsideEye(10, 10) = 74.80°`（`atan` 会得 43.98°）。

### 5.3 R15 `asin` 未 clamp（P3）

```text
hud/HudDeckInput.kt:157   val cosine = Vec3.dot(toHub, direction).coerceIn(-1f, 1f)   ← 已 clamp
hud/HudDeckInput.kt:214   return Math.toDegrees(kotlin.math.asin(direction.y.toDouble())).toFloat()
```

`direction` 是 `HudPointer.direction.normalized()`，浮点归一化后 `|y|` 可能略大于 1（1e-7 量级），
`asin` 返回 `NaN`，然后这个 `NaN` 会进 `hudPointerElevationDegrees` 的所有下游
（面板命中、读数、光标高程）。同一文件相邻 57 行已经证明"这里需要 clamp"，214 行漏了。

修法：`asin(direction.y.coerceIn(-1.0, 1.0))`。

**修复（2026-12-05，[BUG-0283](../bugs/BUG-0283-hud-pointer-elevation-asin-nan.md)）**：抽出
`elevationDegreesOfUnitY`，非有限值兜 0、其余 `coerceIn(-1, 1)`；单测覆盖 `±1.0000001` 与 `NaN`。

### 5.4 R16 文档与代码不符（P3）

```text
content/EgressStageTransition.kt:77    * 出舱：closeStage() → openStage(SURFACE_STAGE_ID, Full)。
content/EgressStageTransition.kt:184   * @param style 容器形态（出舱 = Full，回舱 = Mixed；形态打开后不可改）

content/EgressStageTransition.kt:74    private val SURFACE_STAGE_STYLE = StageStyle.Mixed
content/EgressStageTransition.kt:104   // 形态固定 Mixed：Full 会关掉透传，B2 面就看不见真实房间了
```

代码是对的（有 11-28 实测依据：`Full` 下 `PortalBackgroundMode.PASSTHROUGH` 被关），
KDoc 是错的。**这种错会诱导下一个人"修文档"改成 `Full`，然后透传出问题再查三天。**

**2026-12-05 已修复**。按"同一形态全仓扫"而不是只改报告点名的两行，实际漂移 11 处：

| 文件 | 原句 |
| --- | --- |
| `content/EgressStageTransition.kt` | 出舱头注释 / `@param style`（各 1 处） |
| `egress/EgressScenePolicy.kt` | `[SURFACE]：行星地表（StageStyle.Full）` |
| `debug/command/DebugCommandParser.kt` | 帮助文本：`egress … 交给地表 Stage（Full）` |
| `debug/command/DebugCommand.kt` | `egress` 命令 KDoc 2 处 |
| `content/SurfaceWorldRig.kt` | `在 StageStyle.Full 里重挂一遍` |
| `content/SurfaceStage.kt` | 探针 KDoc：`出舱方案要求地表是 Full` |
| `Main.kt` | 容器 id 注释 / `OPEN_SURFACE_STAGE` extra 说明 |
| `content/UniverseStage.kt`、`egress/EgressPhase.kt` | `closeStage() → openStage(Full)` |
| `tablet/PortholeEditorHost.kt` | 出舱回调 KDoc 2 处 |
| `docs/design/egress.md` | §4 状态机图 `openStage(Full)` |

回归锁：`EgressStageStyleContractTest`（2 例）——① 产品形态必须 `StageStyle.Mixed` 且
`requestSurface` 真的用它；② main 源码不许出现 [7 条旧句式正则]（`出舱 = Full`、
`地表 Stage（Full）`、`openStage(SURFACE_STAGE_ID, Full)`、`openStage(Full)`、
`要求地表是 Full` …），命中即打印"文件:行 + 原句"。

**故意不锁的**：V1 探针路径（`HomePage.openSurfaceStage` 默认值 `Full`、
`SurfaceProbeScene`）确实用 `Full` —— 它验的是"`Full` 能不能画纯虚拟内容"，与产品形态
是两个问题；粗略地"含 `Full` 且含出舱"会把正确的解释句一起判红，所以用逐条正则。

### 5.5 R12 角径公式 5 份实现

| 位置 | 口径 | 是否被调用 |
| --- | --- | --- |
| `math/AngularSize.kt` | 自称"唯一算法" | 被 `telescope` / `hud` 用 |
| `universe/SunAngularSize.kt` | 又一份 | 被 `surface` / `universe` 用 |
| `universe/CelestialDepthCompression.halfAngleRadOf` | `asin` | 内部 |
| `universe/CelestialDepthCompression.clampOutsideEye` | `atan`（错） | 无 |
| `surface` 内联角径 | 又一份 | 见 `bodyScaleOf` 附近 |

一份公式五处实现，其中一处口径错、两处没人用。这类"数学量重复实现"是数值边界缺陷的高发区，
且 `math` 包的 fan-in 64 说明项目本来就想收口——只是没执行。

**2026-12-05 已修复**：`math/AngularSize` 是唯一公式源（`asin(ratio.coerceAtMost(1.0))`，
可到 90°）；`SunAngularSize` 迁到 `celestial.photometry` 并改为委托；`CelestialDepthCompression`
的 `halfAngleRadOf` / `clampOutsideEye` 同样委托。`AngularSizeTest` 7 例锁住 90° 上限、
NaN 退化与三处一致性。仍有 3 处**签名不同**的 `smoothstep` 局部实现（见修改报告 §5 未决 3）。

### 5.6 R10 两个组合根抢一个端口（P2）✅ 2026-12-05 已修复

`PortholeEditorHost.kt:6213` 与 `SurfaceStage.kt:366` 各建一个
`DebugCommandServer(默认端口 8765)`。`SurfaceStage.startDebugServer()` 的 KDoc 已经把
失败形态写清了（"实测 2026-11-24：本 Stage 05:21:48.105 首次绑定报 EADDRINUSE"），
解法是**重试 5 次 × 200 ms**。

这是典型的"用重试掩盖所有权缺失"：调试通道应该**有一个**所有者（进程级），
Stage 切换只换"谁来消费指令"，不换"谁在监听"。现在的形态导致的实际后果：

- 出舱瞬间（旧服务器未释放、新服务器未绑上）宿主脚本发什么都进不去；
- 若重试全失败，出舱后 `board` 指令发不进来（回不了舱，只能重启）；
- 指令进了错的 inbox 时会回一句"不支持"，看起来像"指令写错了"。

**修复（2026-12-05）**：`debug/command/DebugCommandChannel`（object）进程内只绑一次套接字，
`DebugChannelOwnership` 纯状态机裁定消费者（最多一个活跃、其余排队、`release` 时自动晋升、
同一性比较），`DebugCommandServer` 每次请求现取活跃队列、空窗期回 503；两个 Stage 删掉
自建监听与 8×200 ms 重试，只每帧 `claim`。回归锁：`DebugChannelOwnershipTest`（9 例）+
`DebugCommandChannelSingleOwnerTest`（源码扫描：只许 Channel 构造监听器）。实测两轮
`egress → board` 四段切换 `EADDRINUSE` **0 次**、交接间隔 168 ms、套接字全程不断。
同轮把地表 Stage 的帧阶段也纳入同一套契约（`SurfaceFrameStage` 16 段 +
`SurfaceFrameStageOrderTest`）。详见
[修改报告](../changes/2026-12-05-debug-port-single-owner-and-surface-frame-stages.md)。

### 5.7 R18 50 处 `!!` 的清点结论

`grep -c '!!'` 命中 23 个文件 50 处。抽查全部 23 个文件，**没有**发现"可能为空但直接断言"
的用法：绝大多数是 `if (x != null) { f(x!!) }` 形态（Kotlin 对 `var` 属性不做智能转换）。
`PortholeSpace.kt:9546 / 10378` 属于这一形态。

唯一值得改的是 `SurfaceWorldRig.kt:948-950`：`surfaceAppearance!!.palette.first()` 连用 3 次，
出现在日志字符串里。该分支只在 `surfaceKind` 是气态天体时走到，此时 `surfaceAppearance`
理论上已算好——但"理论上"是注释级的保证，不是类型级的。改成
`surfaceAppearance?.palette?.firstOrNull()?.let { ... } ?: "(色板未就绪)"` 即可，不改行为。

**2026-12-05 已按此改，顺手把同文件另外 3 处也清了**（`content/SurfaceWorldRig.kt` 现在
**代码里 0 处 `!!`**，只剩 3 行注释在说明"这里原来是什么"）：

| 位置 | 原来 | 现在 |
| --- | --- | --- |
| `seaFloor` 日志 | `surfaceAppearance!!.palette.first()` × 3 | `surfaceAppearance?.palette?.firstOrNull()` + `(色板未就绪)` 兜底 |
| `shadowLine()` | 模板里连写 `avatarShadow!!.isVisible` / `shipShadow!!.isVisible` | 局部 `stateOf(present, visible)`，三态文案不变 |
| `applyBeacon()` | `beamXZ ?: HorizontalPoint(origin!!.x, origin.z)` | `beamXZ ?: origin?.let { … }` + 显式 null 兜底 |

三处都是"复合条件级保证、Kotlin 证不出来"的形态，改后行为逐字不变（就绪路径走同一句日志 /
同一条文案 / 同一个半径）。其余 47 处按上面结论**不动** —— 要么是智能转换限制（改了反而
更绕），要么需要把 `var` 改成局部不可变才干净，那是重构而不是修缺陷。

### 5.8 做对了的边界（不要一起改坏）

| 位置 | 正确做法 |
| --- | --- |
| `FlightSession.kt:504` | `private val mutableState`，对外只发 `StateFlow` —— 单写者真正落实了 |
| `drive` | fan-out 0，纯函数档位，可独立删除 |
| `planet` | fan-out 1，纯领域 |
| `flight/FlightSaveCodec` / `window/PortholeRegistryCodec` | 都有字段计数/版本号/越界校验 |
| `platform/TextureBinding` | 延迟关闭（`retire`），避免"先关后供"（BUG-0084 的教训） |
| `acos` / `asin` 调用点 | 绝大多数已 `coerceIn(-1,1)`（50 处里抽查 20 处，只有 R14/R15 两处例外） |
| 全项目 | `runBlocking` 0 处、`TODO(` 0 处、`println` 0 处 |

---

## 六、按第一性原理的整改顺序

原则 1 优先，且**结构调整不得为了"好看"推迟模拟修复**；反过来，模拟缺陷也不能用
"等重构完再说"当理由。

| 序 | 条目 | 服务哪条原则 | 为什么这个顺序 |
| --- | --- | --- | --- |
| 1 | ~~R8 `require` → 降级（热路径崩溃）~~ ✅ 2026-12-05 | P1 模拟 | 崩溃会让所有模拟判定失效，且改动小、可当晚验证 |
| 2 | ~~R4 设置读 `mode` + 恢复 `fallBackToTabletop()`~~ ✅ 2026-12-05 | P1 交互/画面 | 现在是"用户设置了不生效"，属于伪造状态 |
| 3 | ~~R14/R15 两处三角函数口径~~ ✅ 2026-12-05 | P1 模拟 | 角径是观测与导航的核心量，锁住不变式成本极低 |
| 4 | ~~R9 / R12 共享量收口到 `math` / `celestial`~~ ✅ 2026-12-05 | P1 模拟 | 一次性解开 `universe ↔ surface` 与"5 份角径" |
| 5 | ~~R5 帧阶段列表化（只搬调用，不改逻辑）~~ ✅ 2026-12-05 顺序契约已锁（`frame/FrameStage` + 地表 `SurfaceFrameStage` + 两份源码顺序测试），调用待 R1 抽上下文后再搬 | — 结构 | 把 R1 的"帧调度"角色先摘掉，后续拆分才有立足点 |
| 6 | ~~R6 `surface ↔ porthole` 环~~ ✅ 2026-12-05 / ~~R7 `platform` 倒置~~ ✅ 2026-12-05 | — 结构 | R6 已拆（§4.6）；R7 的口径定为"适配器跟着被存的数据走"（§3.3 末），三个 `*Store` 各回领域包 |
| 7 | R1 / R2 组合根拆分 —— **已开工（2026-12-05 晚）**：先上闸（`HostBudgetRules` 棘轮，涨跌双向红）+ 摘掉 105 个文件级常量（-820 行）；下一刀抽 `FrameContext` | — 结构 | 最后做；前六步做完它才不是"拆一半又长回去"。上闸是本条的前置：否则"等 R2 解开"的这段时间会继续无闸膨胀（审查当天 +1 295 行） |
| 8 | ~~R10~~ ✅ 2026-12-05 / ~~R11~~ ✅ 2026-12-05 / ~~R13~~ ✅ 2026-12-05 / ~~R16~~ ✅ 2026-12-05 / ~~R17~~ ✅ 2026-12-05 / ~~R18~~ ✅ 2026-12-05 | — 工程 | 防回归：端口单一所有者、星图呈现单源、分层 import 规则脚本、出舱形态文档锁都已做；`!!` 只清"类型证不出"的 4 处；`universe` 已收进 adapter 硬规则 |

**不建议**：先拆 `PortholeEditorHost`。R2 说明 21 个包互相缠着，此刻拆只会把
24 767 行变成 30 个 800 行的文件，环仍然在，只是从"一个文件里能看见"变成"看不见"。

---

## 七、未覆盖 / 未验证

| 项 | 状态 | 说明 |
| --- | --- | --- |
| 所有结论的"是否在真机上真的这样" | **未验证** | 本文纯静态阅读；R8/R14/R15 都能用 JVM 单测锁 |
| 帧耗时热点 | 未测 | `perfTrace` 有埋点，但没跑过 profiler |
| `star` / `blackhole` / `atmosphere` 三包内部 | 只看了依赖边 | 它们的 fan-out 都是 1~2，风险低，未逐行读 |
| 线程安全 | 未审 | 只确认了"单写者 + 帧循环单线程"这一层，协程作用域未逐一核对 |
| 内存 / GPU 资源生命周期 | 未审 | 11-14 的 GPU 审查已覆盖，本文不重复 |
| `content` / `Main.kt` 的 Stage 装配 | 只读入口 | 装配顺序与 `Mixed`/`Full` 已核对到行 |

---

## 附录 A：统计口径

全部数据由仓库内脚本生成，可复算：

| 指标 | 口径 |
| --- | --- |
| 文件数 / 行数 | `Get-ChildItem -Recurse -Filter *.kt` + `Measure-Object -Line`（含空行与注释） |
| import 图 | 正则 `^\s*import\s+(com\.spacetraveler\.[\w.]+)`，解析到**最长已知包前缀**（所以 `surface.gpu`、`window.shape` 是独立节点） |
| 一级包 | `com.spacetraveler.<x>` 的第一段 |
| SCC | Tarjan（`.tmp_audit/scc.py`），分别跑全图、剔除 `debug`、剔除 `debug+tablet`、剔除 `content+debug+tablet` |
| 顺序注释 | `必须排在\|顺序不能反\|必须最后\|必须先\|早于\|晚于` |
| `!!` | 字面量 `!!`（不排除字符串内） |

复算命令：

```powershell
python .tmp_audit\dep_graph2.py
python .tmp_audit\scc.py
python .tmp_audit\scc_edges.py
python .tmp_audit\metrics.py
```

> `.tmp_audit/` 是临时脚本目录，未入库；如需长期保留，应在下一次审查时移到 `tools/audit/`。
