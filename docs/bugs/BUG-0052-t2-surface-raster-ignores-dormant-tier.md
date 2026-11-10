# BUG-0052：全窗休眠时 T2 曲壳带仍在每 200 ms 光栅化（白烧约 30% 一个核）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-07 |
| 最后更新 | 2026-11-07 |
| 状态 | 已修复 · 待模拟器读数 |
| 复现次数 | 1（架构审查发现，尚未被用户报告） |
| 影响模块 | `universe`（`PortholeSpace.showSurfaceView`） |
| 回归锁 | `SurfaceRasterThrottleTest`（5 例：休眠跳过优先 / 首帧必画 / 外周双判据 / 注视抽帧） |
| 相关文档 | `docs/architecture/ADR-0017-tiered-activity-rendering.md` §6.5.1 / §6.5.3 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| 全休眠还在掉帧 | C 档窗仍参与曲壳带光栅化 |
| 曲壳带光栅化 / `surfaceRasterCount` | 读数里"画"的次数没因休眠下降 |
| 转头看 HUD 时 CPU 仍高 | 所有窗 C 档时的稳态占用 |
| `rig.peripheral` / `rig.dormant` | 判据漏了后者 |

**可观察的行为**：

- 在 T2 带里把 6 扇窗全部转到视锥之外（全部 C 档，Portal 已关、窗面是玻璃）；
- `render gaze` 的「曲壳带光栅化」读数仍按 200 ms 一次继续增长（每扇窗一次 15–20 ms）；
- 6 扇窗全休眠时每秒仍有 5 × 6 = 30 次光栅化 ≈ 450–600 ms/s ≈ **0.3–0.5 个核**。

**不成立的行为**：

- 不是星尘（星尘有独立的 C 档跳过，见 `StarDustRig` 的 `dormantWindows`）；
- 不是天球跟眼（`followEye` 也已跳过休眠窗）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（更明显，单次光栅化更慢）；真机同型 |
| 前置 | 处于 T2 带（窗外是行星地表），开注视分区 |
| 步骤 | 1. 进 T2 带 2. 把头转向背对全部舷窗，等 3 s 3. 读两次 `render gaze` 的曲壳带读数 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`showSurfaceView` 的逐窗判据只认外周（B 档），不认休眠（C 档）。

- 根因（`PortholeSpace.showSurfaceView`）：`val throttled = if (rig.peripheral) {...} else {...}`
  —— 二分只有"外周 / 非外周"，没有"休眠"。C 档窗走的是"非外周"分支（200 ms 抽帧），
  于是照常光栅化一张跟在已关闭 Portal 后面的图。
- 单条根因即成立，无需叠加。

**为什么以前没发现**：§6.5 落地时的验收读数全部是"外周 vs 注视"的对比
（`Δ画 = Δ省`），当时场景里**总有至少一扇注视窗**，C 档这一路从未被单独度量。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 抽出纯函数 `surfaceRasterDecision(dormant, peripheral, hasTexture, elapsedNanos, framesSinceLastRaster)`，四分支 | `universe/PortholeSpace.kt` |
| 2 | `showSurfaceView` 逐窗走该判据；`SKIP_DORMANT` 整扇跳过并计数 | 同上 |
| 3 | 新增累计读数 `surfaceDormantSkipCount`，并入 `surfaceRasterStatsOf` 与单帧日志 | 同上 |
| 4 | 顺手修掉 `nowNanos - Long.MIN_VALUE` 的整数溢出（"从未画过"的哨兵值改为 `Long.MAX_VALUE`） | 同上 |

**不变式**：

> `rig.dormant == true` 的窗在 `showSurfaceView` 里一次 `SurfaceViewRasterizer.render` 都不会执行；
> 判据顺序固定为「休眠 → 无贴图 → 外周双判据 → 注视最小间隔」。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `SurfaceRasterThrottleTest` | 5 例全绿（含"休眠窗即使没贴图也不画"） | `模拟器已验证`（JVM） |
| 全量单测 | 1412 例全绿 | `模拟器已验证`（JVM） |
| 模拟器读数（全休眠时 `Δ画` 应为 0） | **未跑** | `未验证` |

**未验证的部分**：

- 模拟器上"6 扇全 C 档"的读数：预期两次 `render gaze` 之间 `画` 不再增长、
  `休眠跳过` 按 5 Hz × 窗数增长；
- 真机 CPU 占用收益（模拟器数字不能当真机预算）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.SurfaceRasterThrottleTest"
```

人工 / 读数判据：

1. 进 T2 带、转头背对全部窗，等 3 s；
2. 两次 `render gaze`：`曲壳带光栅化：画 A1、…休眠跳过 K1` → 隔 5 s 再读；
3. 判据：`Δ画 ≈ 0`、`Δ休眠跳过 ≈ 5 Hz × 窗数 × 5 s`；
4. `render tier force auto` + 转头看窗：`Δ画` 立刻恢复，画面无空窗（首帧必画）。

## 7. 踩坑教训

1. **档位落地时最容易漏的是"最不显眼的那一档"**：B 档有专门读数和验收，C 档只有
   "省了哪些 ECS 写"的文字描述 —— 于是它没进光栅化判据。
2. **判据写进循环体就不可测**。抽成纯函数之后，四个分支各有一条断言，加档位的人
   会撞到 `when` 的穷尽检查（Kotlin `enum` + `when` 无 `else`）。

**如果只能留一句**：每加一档，先问"这一档在这条热路径上省了什么"，并把答案写成纯函数。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-07 | 代码审查 | 6 扇窗全 C 档 | —（首次） | — |

## 9. 未决 / 边界

- 休眠窗的窗面四边形仍然 `setEntityVisible(entity, true)`（未改动）。是否该一并隐藏
  （它挂在共享世界里，理论上可能被其它窗的 Portal 看到）留作独立议题，属 §2.2 的
  "共享世界里多份壳互相可见"风险项。
- 读数分母改为「画 + 外周节流 + 休眠跳过」，与旧读数不可直接对比。
