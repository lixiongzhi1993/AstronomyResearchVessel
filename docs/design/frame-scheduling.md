# 自适应帧调度（2026-12-07）

- 状态：**已实现**（`frame/` 包 + 三处组合根接线），模拟器判定为 `模拟器已验证`（单测 + 读数），
  真机数字 `未验证`
- 依据：[`docs/perf/2026-12-07-frame-budget-and-ablation.md`](../perf/2026-12-07-frame-budget-and-ablation.md)
- 代码权威：`app/src/main/java/com/spacetraveler/frame/`（`FramePressure.kt` / `FrameTask.kt` /
  `FrameScheduler.kt`）与 `tablet/AdaptiveFrameHost.kt`

---

## 0. 一句话结论

**卡顿不是"算不过来"，是"做了现在没人看的事"。**

帧预算报告的实测：主线程每帧只用 **6.8–16 ms**，四核整机只用 **16%**，而帧间隔是 **25 ms**。
把 35 段并行化只会把"等平台 present"的比例做大；真正有效的是**少做现在没人看的事**，
并把省下来的时间还给"看得见的那一段"。

所以调度器只回答一个问题：**这件事现在做了有没有意义？** 它不调度线程、不改画面、
不猜时序。画面改什么由组合根按它的读数决定（`modular-decoupling.mdc`：领域层只给判据）。

---

## 1. 三层放行

```
① 上下文  FrameContext      这件事现在做了有没有意义（浏览器盖视野 / 望远镜远 / 跃迁中）
② 压力    FramePressure     这一帧有没有余量（帧间隔 + 帧体的双 EMA，四档）
③ 节拍    effectivePeriod   距上次放行够不够久（每个任务自己的时间戳）
```

**优先级：① > ② > ③。** 上下文说"不需要"时不管压力多低都不做；反过来不成立 ——
压力再大也不能把"玩家正贴着目镜看"的取样停掉（那是他唯一在看的东西）。

`admit = 上下文允许 && 节拍到了`，`admitHeavy = 上下文允许 && 最近 3 帧健康 && 节拍到了`。

### 为什么压力必须是"帧间隔 + 帧体"两条

| 只看帧间隔 | 只看帧体 |
| --- | --- |
| 把平台的 present / 合成（10–15 ms）算成我们的债，永远"超预算" | 帧体 9 ms 而间隔 33 ms 时看不出问题，因为债在交接上 |

两条各取 EMA（α 间隔 0.15 / 帧体 0.10），比值 `interval / budget` 定档。
`budget` 不是写死的 16.7 ms：跟踪**实测最小帧间隔**（`floorMs`）来适配 60 / 72 / 90 Hz 屏幕，
所以 72 Hz 设备上"达标"是 13.9 ms 而不是 16.7 ms。

---

## 2. 四档压力与迟滞

| 档 | 判据（比值） | 含义 |
| --- | --- | --- |
| `RELAXED` | ≤ 1.10 | 有余量，可以开重活 |
| `NORMAL` | ≤ 1.35 | 贴着预算跑（**正常状态**，倍数一律 1） |
| `TIGHT` | ≤ 1.70 | 开始抽帧 |
| `CRITICAL` | > 1.70 | 抽到最狠 |

（数值权威是 `FramePressureConfig` 的 `relaxedRatio / normalRatio / tightRatio`；
在 16.7 ms 预算下分别是 18.4 / 22.5 / 28.4 ms。）

**升档立刻、降档要停留 0.4 s**：卡顿必须一帧就反应，恢复不能因为一两帧好转就跳回全速
（否则会在两档之间来回抖，表现为"抽帧抽得一顿一顿"）。

> 为什么 `NORMAL` 档倍数全是 1：NORMAL 是常态。在常态下抽帧等于**无条件降级**，
> 与"默认不降观感"直接冲突。抽帧只在 TIGHT 起发生。

---

## 3. 任务表：两类成本形态

| 类 | 单价 | 能不能中途放弃 | 闸门判什么 |
| --- | --- | --- | --- |
| `CADENCE` | 0.1–1.9 ms | 能（跳一帧，状态不坏） | 每 N 帧跑一次 |
| `HEAVY` | 0.5–2200 ms | **不能** | 现在这一刻适不适合**开新工** |

`HEAVY` 的判据不是"值不值这些毫秒"（伪命题：2 s 的建件不因为账上只有 6 ms 就不需要 2 s），
而是"在已经掉帧的时候开工，等于把它按在地上"。

### 3.1 接线状态（**读这张表，不要以为全接通了**）

| 任务 | 倍数（RELAXED→CRITICAL） | 调用点 | 状态 |
| --- | --- | --- | --- |
| `TELESCOPE_SAMPLE` | 1 / 1 / 1.5 / 3 | `TelescopeAssemblyRig.sampleAndPaint` | 已接线 |
| `TELESCOPE_PANEL` | 1 / 1 / 2 / 4 | 同上，`setPreview` 前 | 已接线 |
| `STAR_MAP_REFRESH` | 1 / 1 / 2 / 4，跃迁中另有 1 s 硬下限 | `AdaptiveFrameHost.starMapRefreshDue` | 已接线 |
| `HUD_READOUT` | 1 / 1 / 1.5 / 2 | — | 预留 |
| `SKY_PROXY` | 1 / 1 / 1.5 / 3；窗外不值得全精度时 10 Hz | — | 预留 |
| `STAR_MAP_BUILD` / `TERRAIN_BAND` / `SKY_LAYER_REPAIR` / `STAR_DUST_BAKE` | 健康帧门 | — | 预留 |

**预留不是装饰，也不是忘了接。** 三个调用点各有硬理由：

- `ST/updateHud` 里"握持 / 指向"与"读数"在同一个切片：整段抽帧会把指向点卡住
  （违反 `pointer-cursor.mdc`：落点必须每帧跟手）；
- `updatePlanetSphereProxies` 的**返回值**被下游用来决定"哪些行星要留 impostor"，
  跳过一帧就会把在画的天体标成没画，窗外多出一张不属于这里的纸板（原则 2 硬受伤）；
- 建块 / 补层 / 重烘已有各自的分帧节拍，硬接 `admitHeavy` 要先把"开新工"与"续做"拆成两段。

接线前提与顺序写在 `FrameTask` 的文件头注释里。

---

## 4. 三条上下文策略（用户提出，本轮落地）

| 策略 | 判据 | 动作 | 判据档位 |
| --- | --- | --- | --- |
| 浏览器占住视野 | `BrowserWindowOwner.occupiesView` 且本帧 A 档舷窗数 = 0 | 窗外不值得全精度：重活全不开工（`backdropFullFidelity = false`） | `模拟器已验证`（读数） |
| 望远镜离得远 | 眼到眼杯 > `FREEZE_M` = 1.20 m 持续 0.3 s | 停止取样，像面换成静态色板；> 2.20 m 整个视场淡出 | 单测 + `模拟器已验证` |
| 跃迁途中星图 | `warp == isInTransit` | 沙盘重投影硬下限 1 Hz；**抵达那一帧强制刷新** | 单测 + `模拟器已验证` |

三条都是**上下文**而不是压力：它们与"帧率好不好"无关。
浏览器盖住视野时哪怕 90 fps 也该省；跃迁途中星图刷得再快玩家也读不了。

### 4.1 为什么"浏览器开着"不能直接降档

平台不给窗口位姿（`WindowContainerParamsUpdater` 只有 4 个 setter），判不出"它是否盖住视野"。
所以判据只能到"开着"这一级，**必须**再用注视窗计数兜底：玩家一转头看舷窗，那一扇进 A 档，
`backdropFullFidelity` 立刻回到 true。只看浏览器就降档 → "浏览器开着但我在看窗外"会被误降；
只看注视窗不降 → "浏览器全屏盖住视野"白占满预算。

### 4.2 望远镜的 2.20 m 与 1.20 m 是两个判据

| 量 | 值 | 管什么 |
| --- | --- | --- |
| `FULLY_VISIBLE_M` | 0.75 m | 全不透明（站位到目镜 0.7 m 仍要看得到） |
| `FREEZE_M` | 1.20 m | **停止采样**，像面换静态色板 |
| `FADED_OUT_M` | 2.20 m | 完全透明（隔一步还能看见发光视场，再远就没了） |

冻结点必须落在"还能看见"的带内，否则会出现"已经看不见但还在算"。
距离未知（模拟器 / 取证截图无眼位）时一律按 ACTIVE 处理 —— 取证优先，不许因为拿不到眼位就隐藏画面。

---

## 5. 降级阶梯 0..3

| 级 | 触发 | 该做什么 | 接线状态 |
| --- | --- | --- | --- |
| 0 | RELAXED / NORMAL 且窗外要全精度 | 不降 | — |
| 1 | TIGHT | 撤晕圈 / 重活全停 | `overBudget` → `RenderTierPump.budgetCeiling`；`admit` 系列已抽帧 |
| 2 | 浏览器盖视野 / CRITICAL | 撤云穹顶 / 大气穹顶、地形降档 | **未接线** |
| 3 | CRITICAL 且浏览器盖视野 | 天体封顶 `PROXY`、星图 1 Hz | 1 Hz 已由上下文下限承担；封顶未接线 |

**为什么浏览器盖视野直接从 2 起**：那不是"来不及"，而是"没必要"。

**为什么 2 / 3 级宁可先不接**：这两级的动作都落在同一次绘制里，而当前实现没有把
"每帧位置更新"与"跨档建网格"分开（见 §3.1）。为了省 0.6 ms 造出一次错画，
违反原则 2 的"该在的在"，得不偿失 —— 判据是先拆函数，再接闸。

### 5.1 `overBudget` 这一路此前从未被赋值

`RenderTierFrameInput.overBudget` 一直是默认 `false`，所以"天体七档分级"对真实帧时间完全无感，
`BudgetCeilingLatch` 从未生效。本轮把它接到 `FrameScheduler.overBudget`（TIGHT 起为真），
这才是"掉帧 → 天体降档"这条链真正接通的地方。

---

## 6. 不做什么（边界）

| 不做 | 原因 |
| --- | --- |
| 线程池调度 / 并行化 35 段 | 30 段写同一个 ECS 世界，并行换来的是同步争用；实测本就不是瓶颈 |
| 读 `FrameBudgetMeter` 进帧循环 | 它每次快照要排序 240 项 |
| 直接改渲染状态 | 调度器只回答"放不放行"，改画面是组合根的事 |
| 用 `delay()` 对齐时序 | 时间不是同步机制（`modular-decoupling.mdc` §三） |
| 在 `NORMAL` 档抽帧 | 那等于无条件降级 |

---

## 7. 怎么写、怎么读（单一写者）

| 角色 | 谁 | 频率 |
| --- | --- | --- |
| 推进一帧（唯一写入口） | `UniverseStage` 的 `withFrameNanos` 循环 → `beginFrame` | 每帧 1 次 |
| 写上下文 | `AdaptiveFrameHost.publishContext`（组合根，望远镜之后） | 每帧 1 次 |
| 读放行 | `admit` / `admitHeavy` | 各调用点 |
| 读快照 | `perf degrade` / 日志 | 调试线程，加锁读 |

进程级单例的理由与 `PerfModuleSwitches` / `FrameBudgetMeter` 同形：35 段散在一万行以上的两个文件里，
把调度器做成参数会让它们各多一个字段，而它们**只读**。

### 7.1 与 `PerfModule` 是两道独立的闸

`perf module <key> off` 是**人**关的（做消融测量），`FrameTask` 是**系统**关的（做自适应）。
键用字符串而不是引用 `PerfModule`：否则 `frame` 包会反向依赖 `debug/perf`（那是调试设施）。

### 7.2 调试开关

```
perf degrade            # 读数（含每个任务的当前间隔）
perf degrade off        # 关掉系统自动降级，做"全开不降"的对照测量
perf degrade on
```

关掉时**全部闸门放行**（包括上下文闸），这样 A/B 才是干净的对照。

---

## 8. 顺带做的两处系统性优化

| 优化 | 做了什么 | 为什么值得 |
| --- | --- | --- |
| 系统几何缓存（`navigation/SystemGeometryCache`） | 按 `PlanetarySystem` **实例引用**缓存行星中心与卫星中心；同一个实例只算一次 | `planetCentersLocalAuDouble` / `moonsWithCentersLocalAu` 每帧被调 8–12 次，每次都重算 64 位 FNV-1a 哈希 + 字符串插值 + O(n²) 名字查找。`ST/skyProxy` 的 0.6–0.8 ms 里有它一份 |
| 零分配读数 | `FrameScheduler.overBudget` 直接算布尔，不构造 `FrameSchedulingSnapshot` | 这路信号每帧被渲染分级读，构造对象会让优化本身变成新的分配源 |

缓存的三条纪律写在类的文件头：单写者（主线程）、按**引用**而非相等判失效（系统对象是不可变的）、
卫星路径必须先经过行星路径（否则会命中一份空表 —— 这条真的踩到过，见单测
`先算卫星再取行星不会拿到空表`）。

---

## 9. 判据与测试

| 锁 | 位置 | 锁住什么 |
| --- | --- | --- |
| 压力计 | `frame/FramePressureTrackerTest`（11） | 升档不停留、降档要停留、帧率自适应、无样本时不误判 |
| 仲裁器 | `frame/FrameSchedulingCoreTest`（18） | 倍数翻间隔、健康帧门、上下文优先、强制放行、可花预算 |
| 望远镜档 | `telescope/TelescopeVisibilityGateTest`（11） | 近距离不冻、走远要迟滞、走近立刻恢复、无眼位不冻 |
| 几何缓存 | `navigation/SystemGeometryCacheTest`（9） | 一实例一算、换实例即失效、卫星与行星同源、孤儿卫星跳过 |
| 组合根句柄 | `tablet/AdaptiveFrameHostTest`（6） | 抵达帧必刷且不消耗节拍额度、无会话按要刷、reset 后必刷 |
| 巨类预算 | `architecture/HostBudgetTest` | 组合根 import / 可变字段不因这次接线上涨 |

---

## 10. 未做 / 未验证

| 项 | 状态 | 下一步 |
| --- | --- | --- |
| 2 / 3 级降级动作 | 未接线 | 先把 `updatePlanetSphereProxies` 拆成"摆位置 / 建网格" |
| `HUD_READOUT` / `SKY_PROXY` 抽帧 | 未接线 | 先把 `updateHud` 的握持与读数、代理球的账本与位置拆开 |
| 真机帧间隔与四档阈值 | `未验证` | 真机上跑 `perf degrade`，确认 25 ms 这个区间在真机是否同样成立 |
| 倍数表（1.5 / 2 / 3 / 4） | 模拟器读数支持，未做逐项 A/B | 用 `perf degrade off` 做对照，量"省了多少帧体"与"画面差多少" |
| 望远镜 2.20 m 的人眼判据 | 单测锁住，人眼未验 | 真机上隔一步看是否仍能看见发光视场 |

---

## 11. 二轮实测（2026-12-07，`perf degrade on/off` 四组对照）

完整数据与排期见 [`perf/2026-12-07-scheduler-ab-measurement.md`](../perf/2026-12-07-scheduler-ab-measurement.md)。
这里只记三条会改变后续设计的结论：

| 结论 | 读数 | 对设计的含义 |
| --- | --- | --- |
| **当前可调度面太小** | 近地帧体差 **−1.0 ± 1.5 ms**（噪声）；远带 −0.4 ms | 接了线的只有 3 个任务，合计 < 1 ms。要有效果必须扩大**接线面**，不是调倍数 |
| **压力恒 CRITICAL 的副作用** | `帧体 18–26 ms（1.1–1.6×）` 而 `间隔 31–41 ms（1.8–2.5×）`；`余量 8.8 ms` 却 `重活=等待` | 间隔里 11–13 ms 是 present。**重活放行应改判帧体 + 余量桶**，间隔只用来选降级级数 |
| **重活是"块内不可中断"** | 进带一帧 **240 ms**（`t2Raster` 单次 114 ms、p95 552 ms），两条臂相同 | `HEAVY` 闸只管"下一块开不开"，不管"这块多大"。必须**切片 / 下沉工作线程**，并双缓冲 |

因此本文 §3.1 的"预留"清单优先级调整为：可见性闸（`skyProxy` / `telescopeView` / `starMap` / HUD 分屏）
→ 四个 `HEAVY` 接线 + 放行判据 → 切分 `t2Raster` / 轨道环 → `systemCruise` 记忆化与分频。
`HUD_READOUT` / `SKY_PROXY` 的"拆函数再接闸"前提不变。

---

## 12. 优化途径调研（2026-12-07，只调研未实施）

外部资料与开源实现对照后的完整目录见
[`perf/2026-12-07-optimization-avenues-research.md`](../perf/2026-12-07-optimization-avenues-research.md)。
它回答的是"**除了调度器，还能从哪些维度优化**"，本轮按用户要求不动代码。三条会影响本设计的结论：

| 结论 | 依据 | 对调度的含义 |
| --- | --- | --- |
| 90 Hz 才是真机预算（11.1 ms），当前阈值按 16.7 ms 标定 | PICO Spatial Profiler：空间引擎目标 90 fps | 四档阈值真机要重标；`SURFACE_VIEW_FRAME_BUDGET_NANOS`（25 ms）同理 |
| 毫秒预算只适用于**纯表现**的活；影响模拟的活要用工作量单位 + 固定延迟 | [Deadlines and async work](https://nomicon.app/engine/deadlines-and-async-work/) | `HEAVY` 的排队决策应是"块数"；降落/接管判据仍按每帧 |
| 小块活并行化会亏（开销大于计算） | Filament `View.cpp`：剔除 4000 个图元 ~100 µs，故意不走 JobSystem | 我们的 35 段里只有 `t2Raster` / 轨道环 / 地形块值得跨线程；其余应"少做"而不是"并行做" |

---

## 13. 放行台账（2026-12-07，`perf degrade` 的读数补充）

A/B 报告里「调度器只拿回 1–2 ms」有两种完全不同的解释：**闸门没拦住** 还是
**拦住的那段本来就不贵**。以前只能靠猜，现在 `FrameSchedulingCore` 给每个任务记一本账：

| 字段 | 含义 | 用来回答 |
| --- | --- | --- |
| `admitCalls` / `heavyCalls` | 闸门被问了几次 | **调用点接线了没有**（0 = 没接） |
| `admitAllowed` / `heavyAllowed` | 放行了几次 | 抽帧/开工的真实频率 |
| `blockedByContext` | "现在做了也没意义" | 浏览器盖视野 / 望远镜冻结生效了多少 |
| `blockedByCadence` | "还没到下一次" | **压力抽帧的唯一来源**；`cadenceBlockRatio` 就是抽帧率 |
| `heavyBlockedByHealth` | 缺连续健康帧 | 重活被压力饿住的真实次数（真机低帧率下的主要形态） |
| `heavyBlockedByCadence` | 该任务自己的基础节拍（如星图 2.5 s） | 节拍闸，与压力无关 |
| `forcedAdmits` | 事件驱动强制放行 | 抵达帧 / 玩家刚凑到目镜前 |

读数：`perf degrade status` 的末段每任务一行：

```
FRAME-SCHED: 台账 帧数=919（`perf degrade reset` 清零；0 帧=闸门还没被问过）
FRAME-SCHED: 台账 teleSample       抽帧 放行=310/919 上下文=0 节拍=609 强制=0 抽帧率=66%
FRAME-SCHED: 台账 terrainBand      重活 开工=3/919 上下文=0 健康=916 节拍=0
```

实现纪律：台账用**一维 `IntArray`**（下标 `task.ordinal * 10 + 槽位`），`admit` 里只做一次
整数自增 —— 这条路径每帧要被问十几次，不能为了可读性给它加对象分配。
`reset()`（切场景 / `perf degrade reset`）把台账与帧数一起清零。

### 13.1 低帧率验收

2026-12-17，按项目负责人的全功能回归与低帧分析要求补充。调度器继续使用 §1 的自适应预算。下列是对照测试的统计规则。

1. **按场景分开统计。** 冷启动、巡航、跃迁到站、停靠分别报告。冷启同时看系统焦点事件、最长帧体和交互就绪时间。既要记录 ANR 和崩溃，也要保留没有触发 ANR 的长停顿。普通包与逐帧插桩包分开列，场景相同才作对照。
2. **按连续间隔计算 Low。** [逐帧统计工具](../../tools/perf/qa_frame_stats.py)只保留同进程、相邻回调、完全处于窗口内的正间隔。用 1000 除以最慢 1% 或 0.1% 间隔的平均毫秒数，取样数向上取整，分别少于 100 或 1000 个间隔时留空。另列平均 FPS、P95、P99、最坏间隔及超过 20、50、100 ms 的次数。50 FPS 对应的 20 ms 是本次对照门槛。
3. **对齐前一回调。** 长间隔对照前一次执行耗时与切片。相邻回调起点之差扣除前一回调执行耗时，记为回调外时间。切片可嵌套，等待原因需要调度与渲染跟踪确认。模拟器应用回调频率不能代表头显实际显示帧率。

[全功能基线](../testing/emulator-1217/report.md)与[优化后专项复测](../testing/streaming-1217/report.md)分别保留。后者覆盖受改动影响的路径，未重跑全部交互。最坏停顿缩短，50 FPS 仍未达标。

### 13.2 诊断包的滚动低帧读数

2026-12-17，针对开发人员提出的发布后低帧回归检查，已实现在线采样。[FrameBudgetMeter](../../app/src/main/java/com/spacetraveler/debug/perf/FrameBudgetMeter.kt) 另存最近 4,096 个正回调间隔，调度仍用原 240 帧窗口。[ProcessResourceMonitor](../../app/src/main/java/com/spacetraveler/debug/perf/ProcessResourceMonitor.kt) 在诊断线程取副本，锁外排序。可用诊断通道时，`res` 显示样本数、两档 Low 和超过 50/100 ms 的次数，样本不足显示 N/A。见[窗口测试](../../app/src/test/java/com/spacetraveler/debug/perf/FrameBudgetTailTest.kt)。

切换场景前用 `res reset` 清空历史并记录采样范围，避免将预热或 HUD 展开混入稳态。跨场景比较沿用 §13.1 的逐帧窗口。两次真机星系离场长帧的耗时归属与未验证项见[发布实测](../testing/release-081.md#性能与覆盖范围)。

## 14. 相关

- [`perf/2026-12-07-optimization-avenues-research.md`](../perf/2026-12-07-optimization-avenues-research.md)：外部资料对照与优化途径目录（A–H）
