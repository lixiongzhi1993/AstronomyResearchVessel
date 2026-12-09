# 修改报告：自适应帧调度与三条上下文降级策略

- 日期：2026-12-07
- 触发：用户反馈「浏览器用起来卡顿」→ 逐模块性能分析 → 用户提出三条取舍建议并要求 Agent 主持调度器设计
- 影响面：**需求**（新增"画面按可见性取舍"的口径）· **设计**（新增调度器、望远镜观察距离放大）· **代码**（新包 `frame`、`navigation/SystemGeometryCache`、`telescope`、`tablet` 组合根）
- 依据：[`docs/perf/2026-12-07-frame-budget-and-ablation.md`](../perf/2026-12-07-frame-budget-and-ablation.md)

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增机制 | 7 个闸门各自为政（舷窗 A/B/C、世界内容档、装载泵、星图固定 2.5 s、望远镜 cooldown、星尘脏窗），互不相通 | 统一的三层放行：上下文 → 压力 → 节拍；压力计四档 + 迟滞 | 用户「有没没有更合适的调度方案」 |
| 2 | 行为 | 望远镜像面淡出上限 1.20 m，玩家隔一步就看不见 | `FADED_OUT_M` 2.20 m；`FREEZE_M` 1.20 m 起停止采样、换静态色板 | 用户第 2 条建议 |
| 3 | 行为 | 浏览器开着与窗外渲染无关，全精度照画 | 浏览器占住视野且无注视窗时，窗外重活全不开工（`backdropFullFidelity = false`） | 用户第 1 条建议 |
| 4 | 行为 | 星图沙盘每帧重投影（固定 2.5 s 只用于建件） | 跃迁途中重投影硬下限 1 Hz；**抵达那一帧强制刷新**，且不消耗节拍额度 | 用户第 3 条建议 |
| 5 | 缺陷修复（接线缺失） | `RenderTierFrameInput.overBudget` 从未被赋值（恒 `false`），天体七档分级对真实帧时间无感 | 接到 `FrameScheduler.overBudget`（TIGHT 起为真），`BudgetCeilingLatch` 真正生效 | 自查 |
| 6 | 性能 | `planetCentersLocalAuDouble` / `moonsWithCentersLocalAu` 每帧被调 8–12 次，每次重算 FNV-1a 哈希 + 字符串插值 + O(n²) 查找 | 按 `PlanetarySystem` 实例引用缓存，一实例只算一次；卫星路径复用行星表 | 自查（`ST/skyProxy` 0.6–0.8 ms） |
| 7 | 结构调整 | 组合根直调 `FrameScheduler` 的四处（+4 import / +1 `var`） | 收进 `tablet/AdaptiveFrameHost`（+1 `val`，import 与可变字段零上涨） | `HostBudgetTest` 拦下 |
| 8 | 调试 | 无 | `perf degrade [on\|off\|status]`：读数 + 关掉自动降级做对照 | 需要 A/B 判据 |
| 9 | 缺陷修复 | 帧循环把**绝对时刻** `frameNanos` 当帧间隔喂给压力计（开机 72 min ⇒ 间隔 4314 s） | 改喂 `intervalNanos`；`plausibleIntervalMs` 丢弃 >2 s、截断 200 ms–2 s | [BUG-0295](../bugs/BUG-0295-frame-scheduler-pressure-stuck.md) |
| 10 | 缺陷修复 | "间隔不可用"的帧被当成升档，每出现一次就把 0.4 s 降档计时清零 ⇒ 档位永不回落 | 无效间隔不参与分档、不动降档计时；持平也不清零 | [BUG-0295](../bugs/BUG-0295-frame-scheduler-pressure-stuck.md) |
| 11 | 调试 | 压力统计只能靠重启清 | `perf degrade reset`：只清压力统计与时间戳，不动开关（A/B 换臂、换机位用） | 实测发现跨臂 EMA 污染 |
| 12 | 调试（可观测性） | 只能看到"各任务间隔"，看不出闸门**实际放行了几次、被谁拦的** ⇒ 无法判断"抽帧真的发生了吗" | 每任务一本放行台账（`FrameTaskAdmission`）；`perf degrade status` 末段打印 放行/上下文/节拍/健康/强制 | 二轮 A/B 无法解释收益 ≈ 0 |

## 2. 逐条展开

### 2.1 调度器：三层放行（第 1 条）

- **原来的设计**：没有统一判据。每个子系统自己决定"隔多久做一次"，而它们之间不共享任何信号 ——
  最典型的是"浏览器全屏盖住视野"这件事传不到任何一处，窗外地形照样每帧建块。
- **新的设计**：`admit = 上下文允许 && 节拍到了`；`admitHeavy` 额外要求"最近 3 帧健康"。
  上下文优先于压力。压力用帧间隔与帧体的双 EMA 定四档（RELAXED / NORMAL / TIGHT / CRITICAL），
  升档立刻、降档停留 0.4 s。细节与任务表见 [`design/frame-scheduling.md`](../design/frame-scheduling.md)。
- **为什么改**：实测主线程只用 6.8–16 ms、整机 CPU 16%，帧间隔却是 25 ms。
  并行化不是答案（30 段写同一个 ECS 世界），"少做没人看的事"才是。
- **影响**：新增 `frame` 包；`UniverseStage` 帧循环调 `beginFrame`；三处调用点接闸。
- **没覆盖的**：`HEAVY` 类四个任务的调用点未接线（各自的拆函数前提写在 `FrameTask` 文件头）。

### 2.2 望远镜观察距离 1.20 → 2.20 m（第 2 条）

- **原来的设计**：`TelescopeEyepieceView.FADED_OUT_M = 1.20`，且 `FREEZE_M` 未独立存在。
- **新的设计**：三档距离（0.75 m 全不透明 / 1.20 m 停采样 / 2.20 m 全透明）+
  `TelescopeVisibilityGate`（走远 0.3 s 迟滞、走近立刻恢复、无眼位一律 ACTIVE）。
- **为什么改**：用户要求"隔一步仍能看见发光视场，超出即静态色板"。
  放大到 2.20 m 之后，"站在观测位置旁边"也能看见像面；而 1.20 m 起停止采样，
  省下的是星表采样与支架屏缩略图（`TELESCOPE_SAMPLE` / `TELESCOPE_PANEL`）。
- **影响**：`TelescopeEyepieceViewTest` 两条断言随阈值更新（`远距离完全透明` 的测点从 1.5 m 改到 2.5 m；
  `可见带…` 改为断言 1.5 m 落在淡出带**内部**，即连续过渡而不是硬消失）。
- **没覆盖的**：2.20 m 的人眼判据未在真机验证（单测锁住了数值关系）。

### 2.3 浏览器盖视野降级（第 1 条）

- **原来的设计**：无。浏览器窗口与窗外渲染完全解耦。
- **新的设计**：`FrameContext.browserWindowOpen` + `gazeWindowCount` 两个字段合成
  `backdropFullFidelity`；为 false 时 `TERRAIN_BAND` / `SKY_LAYER_REPAIR` / `STAR_DUST_BAKE` /
  `STAR_MAP_BUILD` 一律不开工，`SKY_PROXY` 降到 10 Hz。
- **为什么改**：用户第 1 条建议。平台不给窗口位姿，所以只能判"开着 + 没有注视窗"这个组合。
- **影响**：`BrowserWindowOwner.occupiesView`；`FrameScheduler.contextAllows`。
- **没覆盖的**：真正"撤云穹顶 / 撤大气穹顶"属于降级 2 级，未接线（见 §5）。

### 2.4 跃迁途中星图错峰（第 3 条）

- **原来的设计**：星图沙盘每帧重投影。
- **新的设计**：`STAR_MAP_REFRESH` 在 `warpInTransit` 时硬下限 1 s；
  **换层级那一帧**（抵达 / 读档 / 传送）强制刷新，且不消耗节拍额度。
- **为什么改**：用户第 3 条建议。跃迁途中窗外全是疾驰光束，沙盘标记位置玩家读不了。
- **影响**：`AdaptiveFrameHost.starMapRefreshDue`（原本在组合根内联，已抽出并加单测）。
- **没覆盖的**：星图**建件**（`STAR_MAP_BUILD`，0.5–2.2 s）的重活门未接线。

### 2.5 `overBudget` 接线（第 5 条，缺陷修复）

- **原来的设计**：`RenderTierFrameInput.overBudget` 有字段、有 `BudgetCeilingLatch` 消费者，
  但组合根从未传值 ⇒ 恒 `false` ⇒ 掉帧不会让天体降档。
- **新的设计**：接 `FrameScheduler.overBudget`（零分配访问器）。
- **为什么改**：这是"七档分级"这条链唯一没接上的一环，属于自查发现的实现缺失。
- **影响**：`PortholeEditorHost` 的一处参数；`FrameSchedulingCore.overBudgetNow`。
- **没覆盖的**：滞回时长（3 s）在真机上未实测。

### 2.6 压力计的两次纠错与 A/B 复位（第 9–11 条）

- **原来的设计**：`beginFrame(intervalNanos, …)` 的第一个参数被传成 `frameNanos`（绝对时刻）；
  压力计把"间隔不可用"的帧按 `raw = level` 处理，再被 `raw.ordinal >= level.ordinal`
  当成升档清零降档计时。
- **新的设计**：

  | 项 | 现在 |
  | --- | --- |
  | 帧循环 | 喂 `intervalNanos`（相邻两帧之差） |
  | 参数合法性 | `> 2 s` 视为暂停（不参与统计）；`200 ms–2 s` 截到 200 ms |
  | 迟滞 | 只有**严格升档**清零降档计时；持平不动计时 |
  | 读数 | 多一个 `原始=…`（未迟滞档位），一眼分清"真卡"与"档位卡住" |
  | 复位 | `perf degrade reset`（只清统计，不动开关） |

- **为什么改**：A/B 测量时读到 `间隔=4314360.5ms 比=258344.92 压力=CRITICAL`，而同一时刻
  `res` 报 52 fps / 帧体 8 ms；且 `原始=NORMAL` 却 `压力=TIGHT` 长期不变。两条都让调度器
  **永久降级**（抽帧常开、`overBudget` 恒真、重活永不开工）。根因与实测读数见
  [BUG-0295](../bugs/BUG-0295-frame-scheduler-pressure-stuck.md)。
- **影响**：`UniverseStage` 一处实参；`FrameScheduler.plausibleIntervalMs`；`FramePressure.applyHysteresis`；
  `FramePressureReading.rawLevel`；`DebugCommand.ResetAdaptiveScheduling`。
- **没覆盖的**：单次长帧仍会把档位顶到 CRITICAL（要连续 0.4 s 低档才回落）。这条模型本身没改，
  解法（重活放行改判帧体）记在
  [`perf/2026-12-07-scheduler-ab-measurement.md`](../perf/2026-12-07-scheduler-ab-measurement.md) §5.5。

### 2.7 系统几何缓存（第 6 条）

- **原来的设计**：两个查询函数每次调用都重算，且卫星路径内部又调行星路径。
- **新的设计**：`SystemGeometryCache` 按实例引用缓存三份表（双精度行星中心 / 单精度 / 卫星 + 中心）。
- **为什么改**：每帧 8–12 次调用 × 64 位 FNV-1a + 字符串插值 + O(n²) 名字查找，纯浪费。
- **影响**：`SystemSkyFromCruise` 的四个入口改走缓存；新增 9 条单测。
- **没覆盖的**：缓存只缓存"最后一个系统"，跨系统来回切会重算（实测切系统本身就是低频事件）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/frame-scheduling.md`](../design/frame-scheduling.md) | 新增：调度器完整设计、任务表接线状态、三层判据、降级阶梯、边界 |
| [`design/README.md`](../design/README.md) | 新增一行指针 |
| [`changes/README.md`](README.md) | 新增本报告一行 |
| [`perf/2026-12-07-frame-budget-and-ablation.md`](../perf/2026-12-07-frame-budget-and-ablation.md) | 未改（它是本报告的数据来源，结论不因实现而变） |
| [`perf/2026-12-07-scheduler-ab-measurement.md`](../perf/2026-12-07-scheduler-ab-measurement.md) | 新增：`on/off` 四组实测、收益接近 0 的三条原因、剩余六个可调度方向与排期 |
| [`bugs/BUG-0295-frame-scheduler-pressure-stuck.md`](../bugs/BUG-0295-frame-scheduler-pressure-stuck.md) | 新增：绝对时刻当间隔 + 迟滞被无效帧清零的缺陷记录 |
| [`bugs/README.md`](../bugs/README.md) | 症状表与索引表各加一行（BUG-0295） |
| [`design/multimedia-browser.md`](../design/multimedia-browser.md) | 未改（浏览器行为未变；变的是窗外渲染的取舍） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest`（622 类 / 5774 条） | 全绿 | `模拟器已验证` |
| `FramePressureTrackerTest`（11） | 升档不停留、降档要停留、帧率自适应 | `模拟器已验证` |
| `FrameSchedulingCoreTest`（23） | 倍数翻间隔、健康帧门、上下文优先、放行台账分列计数 | `模拟器已验证` |
| `TelescopeVisibilityGateTest`（11） | 三档距离 + 迟滞 + 无眼位不冻 | `模拟器已验证` |
| `AdaptiveFrameHostTest`（6） | 抵达帧必刷且不消耗节拍额度 | `模拟器已验证` |
| `SystemGeometryCacheTest`（9） | 一实例一算、卫星与行星同源、空表不泄漏 | `模拟器已验证` |
| `HostBudgetTest` | 组合根 import / 可变字段零上涨 | `模拟器已验证` |
| `perf degrade` 读数 | 四档与各任务间隔可读；台账逐任务列 放行/上下文/节拍/健康 | `模拟器已验证` |
| 二轮 A/B（`perf degrade on/off`，近地 / 远带 / 进带，四组） | 近地帧体差 −1.0 ± 1.5 ms（落在噪声里）；远带 −0.4 ms；进带两条臂都是 240 ms/帧 | `模拟器已验证`（见 [`perf/2026-12-07-scheduler-ab-measurement.md`](../perf/2026-12-07-scheduler-ab-measurement.md)） |
| 真机帧间隔 / 阈值 / 观感 | 未测 | `未验证` |

## 5. 未决问题

1. **降级 2 / 3 级的动作**（撤穹顶、地形降档、代理球封顶）未接线。
   前提是先把 `updatePlanetSphereProxies` 拆成"摆位置 / 建网格"两段 ——
   它的返回值参与 impostor 账本，抽一帧就会错画。
2. **倍数表（1.5 / 2 / 3 / 4）**只有单测与读数支持，没有逐项 A/B 的"画面差多少"证据。
   判据：`perf degrade off` 与 `on` 同机位对比帧体与连拍。
3. **真机 25 ms 区间是否成立**：模拟器的 10–15 ms 交接在真机上可能不同，
   真机若交接更短，则抽帧阈值（0.85 / 1.0 / 1.5）需要重标定。
4. **望远镜 2.20 m**：数值关系已锁，人眼判据（"隔一步还能看见发光视场"）待真机确认。
5. **调度器当前的可调度面太小**：二轮 A/B 证明收益 ≈ 0，因为接了线的三个任务合计 < 1 ms，
   而 `systemCruise`（12.5 ms）/ `cruiseSurfaceBand`（7.1 ms）都不是 `FrameTask`；
   进带那一帧的 240 ms 全在 `systemCruise → cruiseSurfaceBand → t2Raster` 的同步链里。
   下一步（可见性闸 / 重活接线 / 切分重活 / `systemCruise` 缓存）与排期见
   [`perf/2026-12-07-scheduler-ab-measurement.md`](../perf/2026-12-07-scheduler-ab-measurement.md) §5–§6。
6. **重活放行用间隔判据会在低帧率设备上饿死重活**：`level >= TIGHT` 时 `healthyFrames` 恒 0，
   而近地稳态 `余量` 还有 8.8 ms。模拟器（30 Hz present）必现；真机若在 40–45 fps 抖动也会周期性触发。
   解法同上 §5.5（重活改判帧体），尚未实施。
