# BUG-0295：调度器的压力档永远停在 CRITICAL／TIGHT，重活永不开工

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-07 |
| 最后更新 | 2026-12-07 |
| 状态 | 已修复 · 模拟器已验证（读数）；「档位仍会被单次长帧顶上去」记在 §9 |
| 复现次数 | 1（2026-12-07 自查，做调度器 A/B 测量时发现） |
| 影响模块 | `frame`（压力判定 / 调度仲裁）、`content`（帧循环喂值）、`tablet`（组合根） |
| 回归锁 | `FrameSchedulingCoreTest`（3 例）、`FramePressureRecoveryTest`（4 例） |
| 相关文档 | [`docs/design/frame-scheduling.md`](../design/frame-scheduling.md) / [`docs/perf/2026-12-07-scheduler-ab-measurement.md`](../perf/2026-12-07-scheduler-ab-measurement.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「在模拟器上测试调度器带来的收益」（测量时发现收益恒为 0，顺着读数查出来的）

| 关键词 | 说明 |
| --- | --- |
| `间隔=4314360.5ms` | 压力读数里的帧间隔，等于模拟器**开机时长**（72 分钟） |
| `比=258344.92` | 间隔 ÷ 预算，比阈值大 25 万倍 |
| `压力=CRITICAL` / `压力=TIGHT` + `原始=NORMAL` | 压力档与未迟滞的原始档不一致 |
| `重活=等待` + `余量=40.0ms` | 余量攒满却永远不开重活 |
| `降级=1` / `降级=2` | 长期停在中高档降级 |
| `样本=341`（22 s 后） | 有效样本数远低于帧数 |

**可观察的行为**：

- `perf degrade` 长期报 `压力=CRITICAL`（或 TIGHT），但同一时刻 `res` 的帧间隔只有 18–30 ms。
- 抽帧任务（望远镜取样 / 支架屏 / 星图重投影）从启动起就一直按最大倍数抽帧。
- 天体七档分级因为 `overBudget` 恒为真而永久封顶（画面比该有的样子粗）。
- 健康帧计数永远是 0 ⇒ 四类重活（星图建件 / 地形带 / 天空层补建 / 星尘重烘）永远不排队。

**不成立的行为**（用来排除误解）：

- 不是"模拟器太慢"：同一时刻 `res` 报 52–54 fps、帧体 8 ms。
- 不是显示问题：`perf degrade` 的两行是同一份 `FramePressureReading` 打印出来的，读数自相矛盾（`比=1.04` 却 `压力=TIGHT`）本身就是证据。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（PICO Emulator，`emulator-5554`） |
| 前置 | debug 包 + `--ez com.spacetraveler.extra.OPEN_STAGE true` 进舱内 Stage |
| 步骤 | 1. `perf degrade` 读一次；2. 换机位（`planet 14 3` / `land 166 3`）再读；3. 看 `间隔` 与 `比` |
| 触发概率 | 必现（开机越久越明显，`间隔` 直接等于开机秒数 × 1000） |

## 3. 根因

**一句话**：帧循环把**绝对时刻**当成了帧间隔喂给压力计，压力计又把"间隔不可用"的帧当成压力，
两者叠加让档位永远停在 CRITICAL／TIGHT。

- **根因 A（`content/UniverseStage.kt` → `FrameScheduler.beginFrame`）**：
  `beginFrame(frameNanos, bodyNanos, frameNanos / 1e9)` —— 第一个参数要的是
  `intervalNanos`（相邻两帧之差），实际传的是 `frameNanos`（**开机以来的绝对纳秒数**）。
  开机 72 分钟后第一帧就喂进 `4.31e12 ns` ⇒ 平滑值 `intervalEmaMs = 4314360 ms`，
  比值 258344，永远 CRITICAL。三条后果同时成立：抽帧常开、`overBudget` 恒真（天体永久封顶）、
  健康帧恒 0（重活永不开工）。
- **根因 B（`frame/FramePressure.kt` → `applyHysteresis`）**：
  间隔不可用的帧（首帧 / 应用暂停后恢复 / 离群值）在旧实现里走 `raw = level`，
  再被 `if (raw.ordinal >= level.ordinal)` 当成"升档或持平"**把降档计时清零**。
  只要这类帧出现得比 `fallDwellSeconds`（0.4 s）更频繁，档位就再也降不下来 ——
  这正是设备上 `原始=NORMAL` 却长期 `压力=TIGHT` 的形态。
- **根因 C（同一函数）**：`>=` 让"持平于当前档"也清零降档计时。严格说这条在真实序列里
  很难单独触发（EMA 是连续的，raw 不会逐帧跳档），但它和 B 是同一类错误，一并改掉。

**为什么以前没发现**：没有断言，也没有能自证的读数。`perf degrade` 只打 EMA 与档位，
看不出"原始档是什么"，所以"档位卡住"和"真的卡"长得一模一样；单元测试只覆盖
"喂 25 ms 会判 TIGHT"，没有覆盖"喂完尖峰之后必须降回来"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 帧循环改喂 `intervalNanos` | `content/UniverseStage.kt` |
| 2 | `plausibleIntervalMs`：`> 2 s` 视为暂停（不参与统计），`200 ms–2 s` 截到 200 ms 再喂 | `frame/FrameScheduler.kt` |
| 3 | 间隔不可用的帧**不参与分档、不清零降档计时** | `frame/FramePressure.kt` |
| 4 | 迟滞：只有**严格升档**才清零降档计时；持平不动计时 | `frame/FramePressure.kt` |
| 5 | 读数增加 `原始=…`（未迟滞档位），一眼区分"真卡"与"档位卡住" | `frame/FramePressure.kt` |
| 6 | 新增 `perf degrade reset`：只清压力统计（换机位 / A/B 换臂用），不动开关 | `debug/command/*`、`tablet/AdaptiveFrameHost.kt` |

**不变式**：

> 相邻两帧的间隔喂进压力计后，若此后 0.4 s 内所有帧的间隔都低于"吃紧"阈值，
> 压力档必须回到 NORMAL 或更低；任何"间隔不可用"的帧都不得阻止这次回落。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `FramePressureRecoveryTest` | 「尖峰后回落」「无效间隔不阻断降档」「持平不清零」（**已确认对旧实现失败**：把 3/4 号改动回退后该用例 FAILED） | 已验证（JVM） |
| JVM 单测 `FrameSchedulingCoreTest` | 绝对时间戳不再产生样本 / 不报超预算；`>2 s` 忽略；`200 ms–2 s` 截断 | 已验证（JVM） |
| 模拟器读数 | 修复前 `间隔=4314360ms 比=258344`；修复后 `间隔=18–30ms 比=1.0–2.0`，且出现 `原始=RELAXED → 重活=可开` | `模拟器已验证` |

**未验证的部分**：

- 真机（PICO Space Pro）上的帧间隔分布与四档阈值是否仍成立：`未验证`。
- 「一次长帧就把档位顶到 CRITICAL、需要连续 0.4 s 低档才回落」这条模型本身没有改
  （见 §9），只保证它不再被"不可用帧"无限延长。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.frame.*"
```

人工 / 日志判据：

- `perf degrade` 的 `间隔` 必须与 `res` 的"间隔均"同量级（差一个数量级以上 = 这条回来了）。
- 稳定机位（`tier sublight` + `lever 0.5`，速度 0）静置 20 s 后：
  `压力` 与 `原始` 必须一致，且 `重活=可开`（余量攒满时）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **同一个名字的三种纳秒量**：`intervalNanos` / `frameNanos` / `System.nanoTime()`。
   传错不会编译失败，只会让一个"只会变粗"的降级悄悄常开 —— 而画面变粗不会有人报 bug。
2. **降级系统的失效形态是"不恢复"，不是"判错一帧"**。所有迟滞逻辑都要有一条
   "尖峰之后必须回到低档"的断言；只测"会不会升档"等于没测。
3. **读数要能自证**。`压力=TIGHT` + `比=1.04` 这种自相矛盾的输出，是因为只打了结果没打输入；
   加了 `原始=` 之后一眼就能分"真卡"与"档位卡住"。

**如果只能留一句**：凡是"看起来会自动变好"的机制，必须有一条断言证明它真的会变好。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-07 | 模拟器 | 进 Stage 后 `perf degrade` | —（首次） | — |

## 9. 未决 / 边界

- **单次长帧仍会把档位顶到 CRITICAL**：`riseImmediately = true` + 0.4 s 连续低档才回落，
  在模拟器上 present 抖动（33 / 50 / 200 ms）频繁时，档位实际是"最近 0.4 s 的最大值"，
  仍会长期停在 TIGHT。要不要改成"窗口均值 / 单样本限幅"是**设计取舍**，
  见 [`docs/perf/2026-12-07-scheduler-ab-measurement.md`](../perf/2026-12-07-scheduler-ab-measurement.md) §5 的方向 A。
- 压力统计仍然不随"换场景"自动清零（换了天体 / 层级不会重置 EMA）；目前靠
  `perf degrade reset` 手工清。是否在 `publishContext` 里按"层级变化"清一次，待定。
