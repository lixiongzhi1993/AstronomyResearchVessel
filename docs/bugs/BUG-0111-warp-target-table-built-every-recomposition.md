# BUG-0111：主线程重建跃迁目标表（800 群 × 6500 颗光点）触发「无响应」ANR

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-16 |
| 最后更新 | 2026-11-16 |
| 状态 | 已修复 · 模拟器已验证（单次建表 870–1042 ms、强迫重组后仍 1 行、修复后 `am_anr` 0） |
| 复现次数 | 1 |
| 影响模块 | `starmap`（星场）· `universe`（目标表）· `tablet`（编辑器宿主 / 场景装配） |
| 回归锁 | `ChartStarFieldTest`（前缀与整张星场逐位一致）· 日志 `WARP: 目标表 … 建表耗时 … ms · 来源 …` |
| 相关文档 | [BUG-0049](BUG-0049-anr-startup-porthole-world-creation.md)（同症状的**另一条**根因） |

> 现象与 BUG-0049 同为「无响应」弹窗，但**栈与根因完全不同**：0049 是 `PortholeScene.sync()`
> 同步建 6 扇窗的几何；本记录是 `ChartUniverse.expand()` 在主线程造目标表。
> 2026-11-16 14:31 的 `/data/anr` 记录里，主线程停在 `ChartStarField.build → nextGaussian`。

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前app频繁报没有响应，分析原因并解决」

| 关键词 | 说明 |
| --- | --- |
| `没有响应` / `ANR` / `not responding` | 系统弹窗（`SpatialStubActivity is not responding`） |
| `Input dispatching timed out` / `Waited 5000ms` | `/data/anr` 的 subject 行 |
| `ChartStarField.build` / `ChartRandom.nextGaussian` / `ChartUniverse.targetsOf` | ANR 栈上的三帧 |
| `buildWarpTargeting` / `supplyAssets` / `UniverseStage$lambda` | 调用链 |
| `WARP: 目标表 8000 个` | 目标表规模 |
| `建表耗时 … ms` / `来源 …` | 修复后新增的日志字段（复测判据） |

**可观察的行为**：

- 应用在 Stage 里跑着（有时已驻留十几分钟），偶发弹出「没有响应」；点「关闭」直接杀掉进程。
- 触发时刻与用户操作无明显对应关系：回到前台 / 场景重组 / 停留不动都可能。
- 同一时刻日志里帧循环停摆（调试指令回「已排队，下一帧执行」，但迟迟不执行）。

**不成立的行为**：

- 不是内存不足（`am_kill` 里没有 `LowMemory`，RSS 745 MB / HWM 808 MB，见 ANR 头）。
- 不是渲染线程 / GPU 卡住（主线程栈是明确的 Java 计算）。
- 不是 BUG-0049 的建窗链（本次栈上没有 `PortholeScene.sync`）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（x86_64，Android 16 / SpaceOS 模拟器镜像） |
| 前置 | 已加载星图星表（38 053 群）；进入 Stage；虚拟天体**开**（默认） |
| 步骤 | 1. 冷启进 Stage；2. 让场景发生一次重组（例如 Activity 退到后台再回前台）；3. 期间向窗口派发任意输入（悬停 / 触摸） |
| 触发概率 | 必现（只要发生重组就会重跑一次 5 s 级建表；输入 5 s 未处理即 ANR） |

## 3. 根因

**一句话**：`UniverseStage` 的 `content` lambda **每次重组**都调用 `PortholeEditorHost.supplyAssets`，
而它**无条件**重建跃迁目标表；建表要为 800 个星系群各生成一个完整星场（每群 6 500 颗光点），
合计 **520 万颗**光点只为取每群前 8 颗 —— 主线程一次性越过 5 s 输入派发超时。

- 根因 A（`universe/ChartUniverse.kt:targetsOf`）：用 `ChartStarField.of(pgc)`（整张 6 500 颗星场）
  取前 `SYSTEMS_PER_GROUP = 8` 颗；`expand()` 对 800 群逐个这样做。
- 根因 B（`tablet/PortholeEditorHost.kt:supplyAssets`）：无条件
  `warpTargeting = buildWarpTargeting(...)`，没有任何"输入没变就别重建"的判据；
  而调用方是 Compose 的 `content` lambda（每次重组都跑）。
- 根因 C（`starmap/ChartStarField.kt`）：只有"整张星场"一个入口，
  "只要前 N 颗"这件事没有表达方式，于是调用方只能整张建。

A 与 B **必须同时成立**才会触发 ANR（只 A 不 B：一次 5 s；只 B 不 A：一次几十毫秒）。
C 是把"浪费 99.9%"固化成 API 的原因。

**证据**（`/data/anr/anr_2026-11-16-14-31-40-741` 的 `main` 线程栈）：

```
at com.spacetraveler.starmap.ChartRandom.nextGaussian(ChartStarField.kt:320)
at com.spacetraveler.starmap.ChartStarField$Companion.build(ChartStarField.kt:166)
at com.spacetraveler.starmap.ChartStarField$Companion.of(ChartStarField.kt:101)
at com.spacetraveler.universe.ChartUniverse.targetsOf(ChartUniverse.kt:98)
at com.spacetraveler.universe.ChartUniverse.expand(ChartUniverse.kt:123)
at com.spacetraveler.tablet.PortholeEditorHost.buildWarpTargeting(PortholeEditorHost.kt:1650)
at com.spacetraveler.tablet.PortholeEditorHost.supplyAssets(PortholeEditorHost.kt:1625)
at com.spacetraveler.content.UniverseStageKt.UniverseStage$lambda$7(UniverseStage.kt:375)
```

**为什么以前没发现**：目标表本身（8 000 条纯数据）不算贵；贵的是此前没被算进去的
"为取 8 颗而建 6 500 颗"。旧实现只在启动 / 换星表时跑，耗时被归到"启动慢"，没人量过单次。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `ChartStarField.headStars(pgc, count)`：只采样盘面前缀，结果与整张星场**逐位相同**（盘面循环先跑、序号按加入顺序递增）；带 6 条 LRU 缓存 | `starmap/ChartStarField.kt` |
| 2 | `build(pgc, starLimit)` 支持限量：盘 / 核球 / 亮臂三段都按剩余额度截断 | 同上 |
| 3 | `ChartUniverse.targetsOf` 改用 `headStars(pgc, SYSTEMS_PER_GROUP)` | `universe/ChartUniverse.kt` |
| 4 | `StarMapTargets.targetOf` / `positionOf` 同样改用 `headStars(pgc, ordinal + 1)`（星图点选路径） | `starmap/StarMapTargets.kt` |
| 5 | `supplyAssets` 加建表判据：`warpTargeting == null` / 是否星图表 / 建表用的星表引用 / 虚拟天体开关，四者都不变就**跳过**；判据取自 `chartTargetingBuiltFrom` + `chartTargetingVirtualBodies`（谁建的都算数，避免 `ensureChartTargeting` 之后又白建一遍） | `tablet/PortholeEditorHost.kt` |
| 6 | 建表日志加 `建表耗时 … ms · 来源 <supplyAssets / 按需补建 / 建会话前换星图表>` | 同上 |

**不变式**：

> 任一 PGC 的 `headStars(pgc, n)` 必须与 `of(pgc).stars.take(n)` 逐位相同；
> 并且同一份星表 + 同一个虚拟天体开关下，`supplyAssets` 不再触发第二次建表。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `ChartStarFieldTest` 3 例：前缀逐位一致（序号 / 坐标 / 颜色 / 光度）、确定性 + 缓存、夹取到盘面颗数 | `模拟器已验证`（JVM 侧） |
| 日志（修复前） | `建表耗时 1151 ms` + `750 ms`（同类输入**建了两次**，合计约 1.9 s） | `模拟器已验证` |
| 日志（修复后） | 两次冷启各**只有一条**建表日志：`1042 ms`（14:5x）、`870 ms`（15:11，全新进程）；紧接着用 `tablet show / flight / home / flight` **强迫四次重组**，`建表耗时` 仍只有 **1 行** | `模拟器已验证` |
| ANR | 事件缓冲里只有 11:33:15 与 14:31:40 两条 `am_anr`（**都在修复前**）；15:0x 装新包之后的冷启、进 Stage、平板切页、~4 min 飞行航段期间**新增 0 条** | `模拟器已验证` |
| 真机 | 未测（模拟器是 x86_64，真机 ARM 的单次建表耗时需重新量） | `未验证` |

**未验证的部分**：

- 真机（ARM）上单次建表耗时未知：模拟器 870–1042 ms 含冷 JIT，真机需要一条读数。
- 极端情况仍未覆盖：星表解析完成与 `ensureChartTargeting` 的建表紧接其后，
  这段时间窗口内的输入仍会等待约 1 s（在 BUG-0049 的 1 200 ms 单帧预算之内）。
- 「重组不再重建」只验了平板换页这一种重组来源；其他来源（窗口变化 / 画质切换）未逐一试。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.starmap.ChartStarFieldTest"
```

日志判据（无法 JVM 化）：

- 冷启后 `adb logcat -s SpaceTraveler | Select-String "WARP: 目标表"`：
  **只允许一行**，且带 `建表耗时 < 1500 ms`、`来源 建会话前换星图表`（或 `supplyAssets`）。
- 让场景重组一次（`panel hide` → `panel show` / 切平板页面），确认没有出现第二行建表日志。
- `adb logcat -b events -d | Select-String "am_anr"` 在 10 min 驻留内应为空。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"只取前 N 个元素"要先看造一个元素多贵**。`stars.getOrNull(index)` 看起来是 O(1)，
   但拿到那个列表本身是 6 500 次采样 —— 取 8 个和取 6 500 个一样贵。
2. **Compose 的 `content` lambda 不是"一次"**。凡是里面有 IO / 建表 / 大循环的代码，
   第二行就得写"输入没变就跳过"，否则重组次数就是执行次数。
3. 判据要用"当前结果是谁建的"，不要另存一份"上次的输入指纹"：多条建表入口
   （`supplyAssets` / `ensureChartTargeting` / 按需补建）会让指纹与真实状态各说各话，
   实测因此白建了两次。
4. 建表日志要带**耗时 + 来源**。没有这两项时，"启动慢"和"每帧重建"在日志里长得一样。

**如果只能留一句**：在重组回调里，任何非 O(1) 的准备工作都必须先问"输入变了吗"。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-16 | 模拟器 | 星表就绪后的首次建表 1.0–1.2 s × 2 + 任意一次重组 | —（首次） | 与 BUG-0049 同症状、不同栈；0049 的"建窗分帧 / 单帧预算"对它无效 |

## 9. 未决 / 边界

- 建表仍在主线程（约 1 s）：没有搬到后台协程，因为飞行会话创建前必须拿到表；
  若要彻底消除，需要把"建表"改成可挂起的后台任务 + 会话延迟装配，属于架构改动。
- `ChartStarField.of`（整张 6 500 颗）仍被星图沙盘使用，单次耗时不低但只发生在放大到星系层时；
  本轮**没有**动它。
