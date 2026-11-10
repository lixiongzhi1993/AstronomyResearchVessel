# BUG-0018：锁上行星后立刻被清空（目标"闪一下就没了"）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-03 |
| 最后更新 | 2026-11-03 |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 1 |
| 影响模块 | `flight`（`FlightSession.setSystemBodies`）、`tablet`（组合根每帧刷新星体表）、`hud` / `navigation`（锁定的两个入口） |
| 回归锁 | `FlightSessionBodyLockTest`（`只有距离与方向刷新时不清掉玩家刚锁的星体` / `列表直接锁定后下一帧不被自动换锁`） |
| 相关文档 | [`changes/2026-11-03-hud-fixed-attitude-and-planet-region.md`](../changes/2026-11-03-hud-fixed-attitude-and-planet-region.md) · [`design/navigation-hud.md`](../design/navigation-hud.md) §5.3 |

## 1. 现象（关键词优先）

> **日志原话**（模拟器，注视面板行星行锁定后 25 ms 内）：
> `HUD: 注视锁定 → 导航：已锁定 debug-star-ahead-0 b（行星）`
> `WARP-TARGET: 清空（所在=恒星系旁）`

| 关键词 | 说明 |
| --- | --- |
| `锁定后马上清空` | 玩家口语 |
| `目标闪一下` / `锁不上` | 面板 / 平板行显示的高亮立刻消失 |
| `WARP-TARGET: 清空` | 日志串（`tablet/PortholeEditorHost.kt:logWarpState`） |
| `setSystemBodies` | 出问题的入口 |
| `所在=恒星系旁` | 清空发生时的层级；与"真的飞出系统"区分开 |

**可观察的行为**：

- 在**巡航 / 到站流程**中（`所在=恒星系旁`），无论从平板「导航」页点一行、还是从 HUD 面板注视行星行，
  锁定成立**一帧**之后就被清掉；`hud status` 里 `锁定=` 回到上层的恒星系 / 星系团，
  面板上行星行的 `●` 标记不出现。
- 在**静止且没有巡航流程跑**的状态下锁定，能正常保持（这条差异是定位关键）。

**不成立的行为**（排除误解）：

- 不是"锁定入口失效"：`HUD: 注视锁定 → …已锁定` 与 `WARP-TARGET: 锁定 …层级=行星` 都打出来了，
  说明 `lockTarget()` 成功了。
- 不是"玩家又转了头 / 瞄准锥重扫"：`acquireTargetIfNeeded()` 在 `warp.hasTarget` 时**直接 return**。
- 不是跃迁档释放：当时档位是 `SUPERCRUISE`，`releaseCelestialTargetOnJumpTier()` 不触发。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（应用内调试通道），`arrival` + `hud azimuth 0` + `hud elevation 11` |
| 前置 | 已在某行星系旁（`所在=恒星系旁`），系统里有至少 1 颗行星 |
| 步骤 | 1. 展开面板；2. 注视第 6 区行星行 0.6 s；3. 看 logcat 的 `WARP-TARGET` 两行间隔 |
| 触发概率 | 必现（只要巡航 / 到站流程在跑） |

## 3. 根因

**一句话**：组合根在巡航 / 到站流程里**每帧**调 `FlightSession.setSystemBodies()` 刷新星体的方向与距离，
而该方法**无条件**作废星体锁 —— 于是玩家锁上的行星在下一帧就被"换表"逻辑清掉。

- 根因 A（路径：`tablet/PortholeEditorHost.kt` 的巡航更新，每帧一次
  `flight?.setSystemBodies(systemBodyTargetsOf(system, starDir, liveDistance))`）：
  星体的 `direction` / `distanceLightYears` 必须跟着船位刷新，所以这个调用**每帧都会发生**。
- 根因 B（路径：`flight/FlightSession.kt:setSystemBodies`）：
  旧实现只做两件事 —— 换表、**只要当前锁着星体就 `warp.setTarget(null)`**。
  它假设调用者是"抵达新系统时调一次"，而 A 是每帧调。
- 两条**必须同时成立**才出这个现象：没有 A 就没有第二帧的"换表"，没有 B 就不会清锁。

**为什么以前没发现**：平板导航页的锁定有**完全一样的**问题（同一条路径），但此前只在
"静止 / 到站完成后"点过；而"巡航中锁行星"这条链路是本轮 HUD 第 6 区才第一次被真的走到。
日志里两行相隔 25 ms，看起来像"锁定失败"，很容易被误判成命中判定或面板刷新的问题。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `setSystemBodies()` 只在**星体 id 集合变化**时作废星体锁；只是距离 / 方向刷新时保留 | `flight/FlightSession.kt`（新增字段 `systemBodyIds`） |
| 2 | 组合根的行缓存键从"星体表**引用**"改成"**id 列表 + 锁定目标 id**" | `tablet/PortholeEditorHost.kt`（`hudCachedBodyIds`） |

**不变式**：

> 同一批星体（id 集合相同）刷新方向 / 距离时，**当前锁定的星体不会被清掉**；
> 只有 id 集合变了（换系统 / 换层级 / 清空星体表）才作废。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `FlightSessionBodyLockTest`（+2 例） | 同 id 集合刷新距离 → 锁定保持；`lockTarget()` 后 `advanceBy` 不被瞄准锥重扫；空表 / 换 id 仍作废 | `模拟器已验证`（JVM） |
| `:app:testDebugUnitTest` | 116 套件 / 1117 例 / 0 失败 | `模拟器已验证`（JVM） |
| 模拟器端到端 | `arrival` → `hud azimuth 0` → `hud elevation 11` → 注视行星行 0.6 s：日志只有 `WARP-TARGET: 锁定 debug-star-ahead-0 b 层级=行星`，**没有**后续的 `清空`；`hud status` 在 3 s 与 8 s 后仍是同一锁定，面板行出现 `●` | `模拟器已验证` |

**未验证的部分**：

- 真机（同一逻辑，风险低；但真机的头动注视会持续命中同一行，属另一条路径）。
- "换系统后旧的星体锁立刻作废"在模拟器上的人眼观感（单测已锁行为，日志未逐条核对）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.flight.FlightSessionBodyLockTest"
```

人工 / 日志判据：

- 巡航中锁定本系行星后，logcat 里 `WARP-TARGET: 锁定 <行星>` 之后**不应出现**紧随其后的 `清空`。
- 跃迁离开该星系后，`WARP-TARGET` 必须出现一次 `清空`（或换成上层结构目标）—— 作废逻辑不能被修没了。

## 7. 踩坑教训

1. **"换表时作废"这种语义，必须和调用频率一起写**。同一句注释在"抵达时调一次"下是对的，
   在"每帧调一次"下就是 bug。写 `setSystemBodies` 时没写"允许多频次调用、重复同表必须无副作用"。
2. **用"整条记录相等"判"换表"同样错**：星体方向每帧都在变，记录永远不等。
   唯一稳定的判据是 **id 集合**（或显式的"系统 id"），必须有意识地挑这个字段。
3. **两个入口（平板 / HUD）共用一个 bug 时，先查共用路径**：HUD 第 6 区只是把旧 bug 走到明面上。
4. **"锁上了又没了"不要先去怀疑命中判定**：日志里 `WARP-TARGET: 锁定` 已经出现，
   就说明锁定成功，接下来该查的是"谁在下一帧清它"。

**如果只能留一句**：**每帧调用的 setter 必须是幂等的 —— 只在语义真的变了（id 集合变了）时才产生副作用。**

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-03 | 模拟器 | 巡航中注视面板行星行 0.6 s 锁定，下一帧被清 | —（首次登记；平板导航页有同样问题但此前未在巡航中验过） | — |

## 9. 未决 / 边界

- 现在"同 id 集合"是判据。若将来出现**同名但不同系统**的天体（例如两个系统都有 `b`），
  id 里必须带上父系统（当前 `systemBodyTargetsOf()` 的 `id` 已含 `parentId` 语义，行星 id 用 `planet.name`，
  含系统编号前缀，暂无冲突）。
- `setSystemBodies()` 每次调用仍会重建 `systemBodies` 列表引用（每帧一次小分配）。这在当前预算内，
  但若以后帧预算吃紧，可以改成"只更新距离字段"的显式接口。
