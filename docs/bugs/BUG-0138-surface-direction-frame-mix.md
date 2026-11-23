# BUG-0138：贴地读数与碰撞刷回的高度对不上（`surface where` 报 371.8 m，实际刷到 100 m）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-19 |
| 最后更新 | 2026-11-19 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 2（2026-11-18 排查登陆穿模时一次、2026-11-19 飞行 100 m 地板验收时一次；两次都当成"高度场算错"绕过去了） |
| 影响模块 | `surface` / `tablet` |
| 回归锁 | 无纯函数锁（`SurfaceBandGeometry` 在 `PortholeEditorHost` 私有作用域）；复测判据见 §6 |
| 相关文档 | [修改报告](../changes/2026-11-19-flight-floor-and-landing-mode-split.md) · `design/landing-and-terrain.md` §7.2 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前飞船在星球地面穿模」；「飞行模式下，应该自动将飞船重置到100米高度」

| 关键词 | 说明 |
| --- | --- |
| 穿模 / 穿地 / 地面在头顶 | 用户口径 |
| `surface where` / 离地 / 离面 / 地形高 | 读数 |
| `SURFACE-WHERE-DIAG` / `局部外法线` / `body方向` | 排查时加的临时日志（已删） |
| `anchorDirection` / `centerDirection` / `outwardDirectionUnit` | 代码符号 |
| `T3-GATE` / `锚点方向` | 地形建带日志 |

**可观察的行为**：

- `land 5 2` 之后，碰撞链已经把船刷到 `表面半径 + 高度场(船正下方) + 100 m`，
  日志 `SURFACE-GATE: 贴到地板 … 最小离地=5.00m 地板=100.0m` 也出现了，
  但 `surface where` 读 `离地=371.8m`。
- 同一帧两个方向的 `heightM` 读数不同：`高度场(天球系眼→球心) = -4123.6 m`，
  `高度场(天体固定系外法线) = -3851.8 m`。
- T3 地形锚点（`SurfaceFrame.anchorDirection`）用的是**同一个错方向**：
  `T3-GATE` 里 `离地=100.0m` 与碰撞一致纯属巧合（当时船刚好在那一对镜像点的分界附近），
  换一个落点就会差几公里。

**不成立的行为**（排除误解）：

- ❌ 不是高度场算错：同一个方向分别喂给 `TerrainHeightField.heightM` 得到的是稳定值。
- ❌ 不是 `holdDistanceM` 取错方向：它用的是 `船位 − 球心`，与刷新后的 `surface where` 一致。
- ❌ 不是 float/double 精度：双精度链上三个量（`planetCentersLocalAuDouble`、
  `snapToDistanceAu`、`DoubleVec3`）已对齐，误差在 0.1 m 级，不是 271.8 m。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（PICO Emulator，`com.spacetraveler`） |
| 前置 | 已抵达行星系、船贴近一颗岩质行星（地球）；`arrivedBodies` 非空 |
| 步骤 | 1. `land 5 2`（把船摆到地球 5 m）<br>2. 等一帧（碰撞把它刷到 100 m）<br>3. `surface where` |
| 触发概率 | 必现（任何落点都会偏，偏差大小取决于镜像点之间的地形差） |

## 3. 根因

**一句话**：同一个"球心方向"被两种消费者要成相反的两件事，代码里只存了一个字段，
而它的值是"天球系 + 眼 → 球心"，被地形 / ENU / 经纬度当成了"天体固定系 + 球心 → 眼"。

- 根因 A（`SystemSkyFromCruise.bodyAt`）：`SkyBody.direction = localToStage(localPositionAu − shipLocalAu)`，
  即 **天球系、眼 → 球心**。这是给渲染用的正确值（"天体在天空的哪一边"）。
- 根因 B（`PortholeEditorHost.surfaceBandGeometryOf`）：直接 `centerDirection = body.direction.normalized()`
  塞进 `SurfaceBandGeometry`，注释却写"球心 → 眼的外法线"。
- 根因 C（消费者）：`surfaceWhereLine` / `currentSurfaceNavigationSnapshot` /
  `advanceTerrainBand` 把它当**天体固定系外法线**用（`heightM`、`SurfaceGeo.enuOf`、
  `SurfaceFrame`），于是：
  1. 符号反了（眼 → 球心 vs 球心 → 眼）；
  2. 坐标系也反了（天球系 vs 天体固定系，差一个 `localBasisOf(starForward)` 的旋转）。

  2026-11-19 实测 `starForward = (0,0,-1)`，该旋转是 `(−x, y, −z)`：
  真外法线 `(0,−0.000506,−1)` 被换成 `(0,+0.000506,−1)`，两点相距 **6.4 km**。

三条根因**必须同时成立**才会看到"读数与刷回不一致"：只错符号（不改坐标系）时，
两者都落在对跖点附近、差得更远；只错坐标系（符号对）时差的是旋转。

**为什么以前没发现**：`centerDirection` 的 KDoc 在 2026-11-17 被改成"实测是外法线，
`外法线·centerDirection = +1.000`"，那次探针拿 `body.direction` 与另一个同样取错的量对点积，
自己证自己（+1.000 恒成立）；而 `surface where` 的旧读数本来就带"离面/离地"两层语义的坑
（2026-11-18 刚修过一层），于是 271.8 m 的偏差被当成地形差。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `SurfaceBandGeometry` 拆成 `centerDirection`（天球系眼 → 球心）与 `outwardDirectionUnit`（天体固定系球心 → 眼，双精度算） | `tablet/PortholeEditorHost.kt` |
| 2 | `surfaceBandGeometryOf` 用 `(船位 − 球心)` 在 `DoubleVec3` 里算外法线 | 同上 |
| 3 | `surfaceWhereLine` / `currentSurfaceNavigationSnapshot` / `advanceTerrainBand`（锚点、`viewDirectionBody`）改用 `outwardDirectionUnit` | 同上 |
| 4 | 删掉排查用的 `SURFACE-WHERE-DIAG` / `SURFACE-FLOOR-DIAG` 与 `ScratchFrameProbeTest` | 同上 |

**不变式**：

> 同一帧、同一颗天体：`surface where` 的「离地」==`SurfaceContact.holdDistanceM` 刷回后的
> 离地高度 == 地板高度（飞行模式 100.0 m），误差 < 0.1 m。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 `land 5 2` + `surface where` | `离地=100.0m（离面=-3586.4m，地形高=-3686.4m）`，与 `SURFACE-GATE` 的 100.0 m 逐位一致 | `模拟器已验证` |
| 改前同一步骤 | `离地=371.8m`、`地形高=-4123.6m`、`局部地形高=-3851.8m` | `模拟器已验证` |
| JVM `:app:testDebugUnitTest` | 全量通过 | `模拟器已验证`（JVM 侧） |

**未验证的部分**：

- T3 地形锚点改对之后，贴地画面（h ≤ 87 m 才进 T3）是否**看起来**也对了 —— 只有人眼判据，
  本次没有在 T3 生效高度下截图复核（飞行模式 100 m 进不了 T3）。
- 真机。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化）：

1. `land 5 2` → `surface where` 必须 `离地=100.0m`（±0.2 m），且与 `SURFACE-GATE: 贴到地板` 行的 `地板=100.0m` 一致。
2. `surface attitude 180 -70` + `lever 1` 持续 3 s → 仍 `离地=100.0m`、`着陆=未着陆`。
3. `surface attitude 0 45` + `lever 1` 5 s → 离地单调增大（能飞离，不锁死）。
4. 若以后做降落模式：进 T3 后 `T3-GATE` 的 `离地` 必须与该点 `heightM` 的读数一致。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **一个字段只能有一个坐标系 + 一个指向**。注释里写"实测是外法线"救不了代码——
   消费者各按各的理解用，就一定会各错各的。
2. **"自己证自己"的探针不算证据**：`外法线·centerDirection = +1.000` 之所以恒成立，
   是因为两边取的是同一个量。坐标系探针必须从**另一个独立来源**取一半（这里是 `(船位 − 球心)`）。
3. **碰撞与读数是同一条链的两次实现**时，必须让它们**共用同一个方向**，而不是各算一遍。

**如果只能留一句**：看起来"高度场算错了"时，先打印两个方向的 `heightM` 读数——
不一样就说明喂进去的方向不是同一个。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-18 | 模拟器 | `land 6` 落进 −1668 m 盆地，`surface where` 读"离地 −1661.9 m" | 当时按"离面/离地两层语义"修（把地形高减掉），方向本身没查 | 只修了语义层，方向错留着 |
| 2 | 2026-11-19 | 模拟器 | 飞行 100 m 地板验收：碰撞刷到 100 m，读数 371.8 m | 上一次的修复让读数"看起来有地形高"，掩盖了方向错 | 加了 `局部外法线` 对照日志才暴露 |

## 9. 未决 / 边界

- `surfaceSunDirectionOf` 把 `SkyBody.sunDirectionStage`（天球系）当天体固定系传给 T2/T3，
  是同一族的混用，**未修**（`toBodyX/Y/Z` 是单位阵时近似成立）。
- `SurfaceBandGeometry` 仍在 `PortholeEditorHost` 私有作用域，无法写纯函数锁；
  要锁得先把"两个方向的推导"抽成 `surface` 包的纯函数。
