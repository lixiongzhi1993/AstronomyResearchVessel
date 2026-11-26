# BUG-0214 行星系拆场后干扰读数与降落评估停在上一个天体

- 状态：**已修复 · 模拟器已验证**
- 复现次数：**2**（① 拆场后干扰/降落读数冻结；② 同一路径复查发现逃逸圈仍画 —— 首次修复只清了 session，未清圈）
- 影响模块：`tablet`（`PortholeEditorHost` 每帧聚合）、`session`（`surfaceInterference` 读数）、
  `surface`（`SurfaceApproach` 评估读数）、`cockpit`（座舱 HUD 与逃逸圈渲染）
- 首次报告：2026-11-27（Loop 2 全量测试）

## 一、现象

| 关键词 | 可观察行为 | 不成立的行为 |
| --- | --- | --- |
| `干扰=是`, `锥=否`, `离地=100.000m 天体=地球`, 拆场, `SYSTEM-DETACH`, 深空跃迁 | 从行星系起飞后直接跃迁到深空（日距 > 拆场门槛），`status` 一直报 **干扰=是**，`landing status` 一直报 **离地=100.000m 天体=地球**；座舱里还画着一颗**已经销毁**的天体的逃逸圈 | 不是"读数刷新慢"——等 10 s 仍不变；不是"目标锁还在"——`nav status` 目标为空 |

复现前置：在行星系内（地球附近）升空 → `warp body <其它恒星的行星>` 或 `nav target` 跃迁到
日距超过 `departureDetachDistanceAu()` 的位置。

## 二、根因

`PortholeEditorHost.advanceSystemCruise()` 在判定 `liveDistanceAu > departureDetachDistanceAu(system)`
后执行拆场，并在同一个 `if (detachedSystemId != system.id)` 分支末尾 **`return`**。

拆场分支只清了天体列表、`contactBodyLabel`、`contactAltitudeM`、逃逸圈锁等字段，
**没有**走到分支之后的每帧聚合：

- `applyProximity()` —— 不会再用空天体表重算 `session.setSurfaceInterference`
- `updateLandingAssessment(...)` —— 不会再用 `bodyCenterAu = null` 重算 `landingReading`

结果两个读数停在拆场前最后一帧（地球、100 m 接触高度、干扰=是），
且座舱逃逸圈读的是同一份旧状态，于是给一颗已销毁的天体继续画圈。

**不变式（修复后可断言）**：行星系拆场后同一帧内，
`session.surfaceInterference.interfering == false`、`landingReading.status == NO_TERRAIN`
（`bodyLabel == null`、`contactAltitudeM` 非有限），且 `lastEscapeAxisStageDirection == null`
（`nav status` 报 `逃逸圈=无`、`ring status` 报 `逃逸圈 轴=无`）。

**第 2 次复现（2026-11-27 Loop 3）**：只清 session 不够 —— 逃逸圈是**两份状态**：
`lastEscapeAxisStageDirection`（轴）与 `space.show/clearEscapeRing()`（画不画），
两者都在 `applyProximity` 里更新，早退后都不动 ⇒ `status` 已报 `干扰=否`，
`nav status` 仍报 `逃逸圈=有（半角 30°）`，窗内照旧画圈。

## 三、修复

`PortholeEditorHost.kt` 的 `SYSTEM-DETACH` 分支内，`return` 之前显式归零：

```kotlin
session.setSurfaceInterference(false, false)
updateLandingAssessment(
    bodyCenterAu = null,
    terrain = null,
    surfaceRadiusM = 0.0,
    upUnit = null,
    altitudeM = Double.NaN,
    label = null,
)
// 第 2 次修复：圈是独立状态，必须一起清
lastEscapeAxisStageDirection = null
space?.clearEscapeRing()
```

注释写清"本帧到此 return，走不到下面的天体聚合 ⇒ 必须在这里归零"，防止以后有人
在 return 前后加聚合时又把这段删掉。

## 四、验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器复现 | 拆场后 `status` 从 `干扰=是 锥=否` → `干扰=否 锥=否`；`landing status` 从 `离地=100.000m 天体=地球` → `判定=NO_TERRAIN 离地=NaNm 天体=—` | 模拟器已验证 |
| 全量单测 | `:app:testDebugUnitTest` 432 类 / 4152 例 / 0 失败 | 模拟器已验证（JVM） |
| 模拟器 · 第 2 次（圈） | 拆场后 `nav status` → `逃逸圈=无（不在干扰范围）`、`ring status` → `逃逸圈 轴=无`；4 s 后再读仍为无 | 模拟器已验证 |

## 五、复测清单

1. `land`（地球）→ `landing takeoff` → `landing status` 应为 `TAKEOFF`、`下降中=false`。
2. 立刻 `tier jump_group` + `lever 1.0`，2 s 后：
   - `status` 必须 `干扰=否 锥=否`，`离地=无`；
   - `landing status` 必须 `判定=NO_TERRAIN`、`天体=—`；
   - `nav status` 必须 `逃逸圈=无`；`ring status` 必须 `逃逸圈 轴=无`；
   - 座舱视野里不得再有逃逸圈。
3. 再等 4 s 重读上面四项，必须保持（不能只是"清了一帧"）。
4. `nav status` 目标为空且在拆场后保持为空。

## 六、教训

- **一帧里的早退分支必须自己把"本帧该更新的读数"补齐**。凡是 `return` 之前的
  `if (...) { ...; return }` 分支，都要问一句"它跳过了哪些每帧聚合"。
- 拆场不只是销毁实体，还要把**派生读数**一起清掉；实体没了但读数还在，
  比实体还在更难查（读数看起来"正常"，只是永远不变）。
- 同一个读数可能分散在**两处状态**（session 的干扰位 + 圈的轴 / 可见性），
  只清一处就是"修了一半"——这是本条第 2 次复现的直接原因。
- 逃逸圈这类座舱渲染读的是 session 状态，不读天体实体，所以实体销毁不会自动让它消失。

**如果只能留一句**：早退分支要显式归零它跳过的**每一份**派生状态，不只 session。

## 七、复现历史

| 日期 | 环境 | 触发条件 | 为什么上次没拦住 | 本次差异 |
| --- | --- | --- | --- | --- |
| 2026-11-27 | 模拟器 | 起飞后从行星系直接跃迁到深空 | 新缺陷（首次记录） | — |
| 2026-11-27 | 模拟器 | 同上（Loop 3 复查） | 首次验证只查了 `status` 的 `锥=否` 与 `landing status`，**没查 `nav status` / `ring status`**；圈的状态与 session 分开存 | `nav status` 仍报 `逃逸圈=有（半角 30°）`、`ring status` 轴仍有效 |
