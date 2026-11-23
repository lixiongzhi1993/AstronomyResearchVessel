# BUG-0128：离开地表后 `SURFACE-VIEW` 日志每帧刷屏

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-18 |
| 最后更新 | 2026-11-18 |
| 状态 | 已修复 · 模拟器已验证（日志计数） |
| 复现次数 | 1（本轮审查自查） |
| 影响模块 | `universe` |
| 回归锁 | 无 JVM 锁（要 `PortholeSpace` 与窗面实体）· 判据见 §6 |
| 相关文档 | [`BUG-0127`](BUG-0127-terrain-follows-warp.md)（同一轮审查发现） |

## 1. 现象（关键词优先，写用户原话）

| 关键词 | 说明 |
| --- | --- |
| `SURFACE-VIEW: 曲壳带窗面已隐藏` | 刷屏的日志串 |
| `10+ 行/秒` / `logcat 被淹` | 观测量 |
| `hideSurfaceView` / `surfaceViewActive` / `skyRigs` | 代码入口 |

**可观察的行为**：

- 从地表起飞、飞出曲壳带（T2）之后，`SURFACE-VIEW: 曲壳带窗面已隐藏（退回贴片 / 球面代理）`
  仍然每帧打一行；在 20 AU 外的系内超巡里依旧持续。
- 同一段窗口里 `SURFACE-EXIT` / `SURFACE-GATE` 完全被淹没，排查 BUG-0127 时必须先按时间戳切日志。
- 每帧还会执行一遍 `skyRigs.forEach { setVisible(false) }` 与四个 map 的 `clear()`（无效工作）。

**不成立的行为**：

- 不是画面错误：窗面确实已经隐藏，`hasSurfaceView()` 返回 `false`。
- 不是 `dropSurfaceOwnership` 被重复调用的问题：它本身就是幂等的，问题在它内部调用的
  `hideSurfaceView()` 没有"已经隐藏"的静默出口。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`Pico(AVD) - 16`） |
| 前置 | 贴过地（T2 曲壳带至少显示过一次，`skyRigs` 里已有 `surface` / `shaderSurface` 实体） |
| 步骤 | 1. `land 5 2`；2. `face escape` + `lever 1` 起飞；3. 飞出 T2 带；4. `status` 看 `干扰=否` 后继续观察 logcat |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`hideSurfaceView()` 的"已经隐藏"判据用了"实体在不在"，
而窗面实体是**刻意保留复用**的，于是判据永远为假，每次调用都走完整清理并打日志。

- 根因（`universe/PortholeSpace.kt:hideSurfaceView`）：

```kotlin
// 旧实现
if (!surfaceViewActive &&
    skyRigs.none { it.surface != null || it.shaderSurface != null }
) {
    return
}
```

  `surface` / `shaderSurface` 在隐藏时只是 `setVisible(false)`，**不会置 null**
  （贴图与材质要留给下一次进带复用，见该函数注释）。所以 `skyRigs.none { ... }` 恒为假。
  带外 `advanceSurfaceShellBand` 每帧走 `dropSurfaceOwnership` → `hideSurfaceView`，
  于是每帧一行日志、每帧一遍无效 `forEach` + `clear`。

**为什么以前没发现**：这条日志只在 BUG-0127 排查时大量出现；此前带外很少长时间停留观察 logcat。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 早退判据改成只看 `surfaceViewActive`（`showSurfaceView` 置 true，`hideSurfaceView` 置 false，世界重建置 false 并清实体） | `universe/PortholeSpace.kt:hideSurfaceView` |

**不变式**：

> 带外每帧调用 `dropSurfaceOwnership` 时，`SURFACE-VIEW: 曲壳带窗面已隐藏` 每次离开带
> **只出现一次**；`hasSurfaceView()` 为 `false` 时不再执行任何 `setVisible` / map 清理。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志计数（起飞后 10 s） | 修复前 10+ 行/秒；修复后仅离开带那一行 | `模拟器已验证` |
| `status` / `hasSurfaceView` | 带外 `窗面=无`，`SURFACE-BAND: 退出曲壳带` 正常 | `模拟器已验证` |

**未验证的部分**：

- 真机未验证（日志路径与实体可见性共用同一份代码，风险低）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据：

1. `land 5 2` → `face escape` → `lever 1`，等 `SURFACE-BAND: 退出曲壳带`。
2. 从退出那一刻起 10 s 内，`adb logcat -d -s SpaceTraveler | Select-String 'SURFACE-VIEW: 曲壳带窗面已隐藏'`
   的条数必须是 **1**（如果这段时间里反复进出带，允许每次进出各 1 条）。
3. 带外 30 s 不得再出现该串。

## 7. 踩坑教训

1. **幂等函数也要"无事可做时静默"**。只保证状态正确、不保证不刷日志，会把真正的证据淹掉。
2. **"实体存在" ≠ "正在显示"**。资源复用的池子里，存在性是生命周期判据，可见性才是画面判据。
3. 判据字段（`surfaceViewActive`）已经存在时，不要再从实体反推状态 —— 两处真相必然漂移。

**如果只能留一句**：隐藏函数用"当前是否在画"早退，不要用"实体还在不在"早退。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-18 | 模拟器 | 贴地后起飞、飞出 T2 带 | —（首次） | — |

## 9. 未决 / 边界

- ~~`T3-GATE 退：视距不够` 每帧打一行~~ **已修（同一轮）**：实测在 25 km 高度悬停 10 s 会刷出数百行
  （不是原先估计的"1–3 s 窗口"），已改成"原因签名变化时才打"（`logTerrainGateRejectOnce`）。
  修复后同一场景 10 s 内 **1 行**（`离地=25458.9m ... 需要视距=40000m`）。
- `SURFACE-BAND` / `T3-DIAG` 之外的其它逐帧日志未系统梳理；新增日志时请沿用
  "状态变化才打 / 首帧打一次"的口径。
