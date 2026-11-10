# BUG-0057：船明明在地球旁边，导航候选却是 8000 光年外的星系团

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-08 |
| 最后更新 | 2026-11-08 |
| 状态 | 已修复 |
| 复现次数 | 1 |
| 影响模块 | `universe` / `flight` / `navigation` |
| 回归锁 | `SystemBodyTargetsTest.太阳系开局船头对着地球时能锁到地球`、`SystemBodyTargetsTest.太阳系地球的物理方向与显示约定方向不同` |
| 相关文档 | [`docs/changes/2026-11-08-orbit-rings-and-solar-opening.md`](../changes/2026-11-08-orbit-rings-and-solar-opening.md) · [`docs/design/navigation.md`](../design/navigation.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「测试app编译并安装了吗？当前飞船似乎不在太阳系地球的上空」

| 关键词 | 说明 |
| --- | --- |
| `不在太阳系` / `地球上空` | 玩家对"开局位置"的两句说法 |
| `WARP-CANDIDATE` | 日志里候选目标那一行 |
| `systemBodyTargetsOf` | 星体目标表的唯一构造入口 |
| `SystemSkyLayout` / `SystemSkyFromCruise` | 两套摊开天体的函数，本 bug 的核心 |

**可观察的行为**：

- 开局落在太阳系地球旁 12.3 万 km（日志 `OPENING: 地球附近 … 地距=123362km`、地球半角 2.96°）；
- 船头正对地球（`status` 的 `船头=(-0.97,-0.24,-0.05)` 与地球方向逐位相同）；
- 但平板的船头候选一直是 `WARP-CANDIDATE: Abell 3560（星系团）`，"锁定"按钮锁到的是星系团；
- 把船头转向别处再转回地球，候选仍不出现地球。

**不成立的行为**（用来排除误解）：

- 不是"船不在太阳系"：`status` 的 `船位=(-0.04834,0.00020,0.99883)AU`、`到主星=1.00000AU`、`天体=9` 全对；
- 不是"窗外没画地球"：截图 A/B 里，正前方那颗约 100 px 的灰蓝圆面在 `face star` 后消失；
- 不是"候选检索器坏了"：把船头对准金星，候选立刻变成 `金星（行星）`（`face body 2`）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（PICO Emulator，`adb install -r` 后冷启动） |
| 前置 | 产品默认开局（`installOpeningSolarSystem`），无任何调试开关 |
| 步骤 | 1. `adb shell am start … --ez com.spacetraveler.extra.OPEN_STAGE true` 2. 等 HUD 出现 3. 看 `WARP-CANDIDATE` 日志或平板导航页的"船头朝向" |
| 触发概率 | 必现（只要船头指向行星、且该行星的物理方向与显示约定角距相差 > 8°） |

## 3. 根因

**一句话**：星体锁定用的方向来自 `SystemSkyLayout`（显示约定：行星在 1.6°–34° 均分），
而窗外画的却是 `SystemSkyFromCruise`（按船位与半长轴算的**物理**位置）——
两套方向不同源，差 10° 以上，8° 瞄准锥必然落空。

- 根因 A（`universe/SystemBodyTargets.kt:systemBodyTargetsOf`）：函数内部**自己重算**
  一遍天体（`SystemSkyLayout.bodiesOf`），只借用调用方的 `starDirection` 与观测距离。
  调用方手上其实已经有一份"这一帧要画的天体"，但没被用上。
- 根因 B（`tablet/PortholeEditorHost.kt:advanceSystemCruise`）：超巡每帧用
  `SystemSkyFromCruise.bodiesOf` 刷窗外天体，却把 `systemBodyTargetsOf(system, starDir, …)`
  拿去填锁定表 —— 两行紧邻，方向来源不同。
- 根因 C（为什么"以前从来没炸"）：跃迁抵达路径与调试摆位路径里
  `Δ = A = I ⇒ R = I`，天球系与房间系重合，"显示约定"与"物理位置"的差异
  **不体现在锥判据上就没人注意**；而 2026-11-08 的开局第一次给了非单位姿态
  `A₀ = facing(地球方向)`，于是同一份错配第一次变成了"锁不到就在眼前的地球"。

**为什么以前没发现**：`WARP-CANDIDATE` 日志只在候选**变化**时打，而它一直是
"某个星系团"，看起来像"视野里确实没有行星"，不像错误。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `systemBodyTargetsOf` 改为**接收这一帧真正要画的 `bodies`**，不再自己重算方向 | `universe/SystemBodyTargets.kt` |
| 2 | 9 个调用点统一改成"把 `showSkyBodies` 的同一份 `bodies` 传进去" | `tablet/PortholeEditorHost.kt` |
| 3 | 场景重建路径（`rebuildScene`）用刚重新挂上去的 `arrivedBodies`，不再自算 | `tablet/PortholeEditorHost.kt:rebuildScene` |
| 4 | `refreshOrbitRings(force = true)` 补一次 `markDrawn`：`force` 跳过 `shouldRefresh` 也跳过了记账，导致状态日志的 `轨道线=0` 且下一帧又整片重建 | `tablet/PortholeEditorHost.kt:refreshOrbitRings` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> 对任意 `i`：`systemBodyTargetsOf(system, bodies, d)[i].direction == bodies[i].direction`
> —— 锁定方向与窗外那一帧画出来的方向**逐位相同**，因为它们是同一个对象。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `SystemBodyTargetsTest` 8 项全绿；新增两项回归锁（开局能锁到地球 / 两套摊开必须不同） | `未验证`（JVM） |
| 日志 | 修复后 `OPENING: … 天体=9 轨道线=8 地球半角=2.96°`（`轨道线` 由 0 → 8） | `模拟器已验证` |
| 日志 | 修复后 `WARP-CANDIDATE: 地球（行星） 可锁=true`；`face body 2` → `金星（行星）`；`face star` → 星系团回退 | `模拟器已验证` |
| 截图 A/B | 正前方约 100 px 灰蓝圆面（bbox 1132,505–1233,613，fill 0.57）在 `face star` 后消失 | `模拟器已验证` |
| 全量单测 | `:app:testDebugUnitTest` 通过 | `未验证`（JVM） |

**未验证的部分**：

- 真机未跑（本轮只在模拟器上验证）；
- "锁定按钮按下后轨道线加粗+换色"仍然只按日志判（`orbitRingStyleOf` 的分支没变）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.SystemBodyTargetsTest"
```

人工 / 日志判据（无法 JVM 化时）：

- 冷启动进 Stage，`adb logcat -s SpaceTraveler:V` 里应出现
  `WARP-CANDIDATE: 地球（行星） 可锁=true`（若出现"星系团"即为回归）；
- `status` 的 `船头` 应与 `OPENING` 那行的地球方向一致；
- `OPENING` 行里的 `轨道线=` 必须是行星条数（8），不是 0。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"两处各算一遍同一个方向"必然漂**。项目里已经有 `planetAzimuthRadians` 这种
   "唯一相位来源"的正确做法，但"锁定方向"这一层又退回了各算一遍 ——
   正确的做法是把**已经算好的结果**（这一帧要画的 `bodies`）传下去，而不是传"配方"。
2. **单位姿态（`R = I`）会把坐标系错配藏起来**。任何"天球系 vs 房间系"的点积判据，
   都要在 `R ≠ I` 的路径上验一次；调试入口全用 `resetShipAttitude(IDENTITY)` 是有代价的。
3. **候选日志只有"变化"行**：一直错成同一个值时会显得像"正常"。这类日志要能一眼看出
   "它错得离谱"（把角距也打出来就够了）。
4. `force` 参数容易绕过记账。凡是"跳过判据直接做"的分支，都要检查它有没有跳过
   **状态写入**（这里是 `drawnRingCount`）。

**如果只能留一句**：锁定方向必须取"这一帧画出来的那一份"，不能按名称重算。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-08 | 模拟器 | 默认开局（太阳系地球旁），船头对地球 | —（首次） | — |

## 9. 未决 / 边界

- `WarpTarget.distanceLightYears`（行星）取的仍是**半长轴**而不是"船到该行星的距离"，
  HUD 的"轨道 X AU"文案是对的，但如果将来要在候选列表里显示"距离"就得改口径。
- 卫星（月亮）尚未生成，`systemBodyTargetsOf` 目前只摊到行星一级；
  将来加卫星时"取 `bodies` 的同序约定"这条不变式必须一起扩展。
