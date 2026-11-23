# 修改报告：飞行模式贴地地板 100 m，5 m 只属于降落模式

- 日期：2026-11-19
- 触发：用户反馈（"当前飞船在星球地面穿模"）+ 用户 2026-11-19 产品口径
- 影响面：需求 · 设计 · 代码（`surface/`、`tablet/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 贴地只有一档：`最小离地 ≤ 5 m` 就刷回 5 m 并把前进速度归零 | **飞行模式**贴到 **100 m** 就重置回 100 m、**不锁存**，可以继续飞 | 用户 2026-11-19 |
| 2 | 新增设计 | 没有"模式"这个概念，5 m 是唯一的碰撞高度 | `SurfaceContactMode.FLIGHT`（100 m，不锁存）/ `SurfaceContactMode.LANDING`（5 m，锁存，**未实现**），组合根 `SURFACE_MODE` 一处选择 | 同上 |
| 3 | 缺陷修复 | `surface where` 读的"离地"用的是 T2 着色器那份方向（天球系"眼 → 球心"） | 改用**天体固定系外法线**（`outwardDirectionUnit`），与碰撞链 `SurfaceContact.sample` 严格同一个方向 | 实测见 [BUG-0138](../bugs/BUG-0138-surface-direction-frame-mix.md) |
| 4 | 缺陷修复 | T3 地形锚点、`SurfaceFrame`、`SurfaceGeo` 也吃同一个"眼 → 球心"方向 | 同样改用 `outwardDirectionUnit`；`centerDirection` 保持"天球系眼 → 球心"只给 T2 / `sunFacingText` | 同上 |

## 2. 每条变更的展开

### 2.1 飞行 100 m 地板 / 降落 5 m 锁存

- **原来的设计**：`SurfaceContact.HOVER_ALTITUDE_M = 5.0`（唯一常量），
  `applyProximity` 里 `最小离地 ≤ 5 m` → 刷到 5 m + `haltForwardSpeed()`，
  `LandingHold` 判定锁存。设计文档 §7.2 写的是"触地即停 5 m"。

- **新的设计**：

  | 模式 | 地板 | 贴到之后 | 现役 |
  | --- | --- | --- | --- |
  | `FLIGHT` | `FLIGHT_FLOOR_ALTITUDE_M = 100.0` | 沿船径向重置回 100 m、前进速度归零、**不锁存** | ✅ 唯一可用模式 |
  | `LANDING` | `LANDING_HOVER_ALTITUDE_M = TOUCHDOWN_ALTITUDE_M = 5.0` | 刷到 5 m 并 `LandingHold` 锁存，起飞需"背对天体 + 杆位 ≥ 0.60" | ❌ 未实现 |

  刷回距离取 `表面半径 + max(h(扫掠最低点方向), h(船正下方)) + 地板`：
  只按最低点方向取高度再沿船径向推出去，会在"船正下方是山"时仍埋在山里。

- **为什么改**：用户明确说"飞行模式下应该自动重置到 100 米，只有降落模式才固定到 5 米"。
  技术上也成立：地球上 `SurfaceDrawDistance.canUseTerrainBand` 的上限是 **h ≤ 87 m**
  （`1.2 × √(2Rh + h²) ≤ 40 km`），100 m 已经**进不了 T3**，玩家看到的是 T2 曲壳带；
  把飞行地板设在 5 m 等于让"巡航"去承担"落地"的精度要求。

- **影响**：`surface/SurfaceContactMode.kt`（新）、`surface/SurfaceContact.kt`、
  `surface/LandingHold.kt`、`surface/SurfaceBand.kt`（KDoc）、
  `tablet/PortholeEditorHost.kt`（`SURFACE_MODE` / `applyProximity` / `didSnap` 分支）、
  `SurfaceContactTest`。

- **没覆盖的**：降落模式本身（没有指令能切到 `LANDING`，`SURFACE_MODE` 是 `private val`）；
  T4 落地带、出舱、着陆演出都还没做。

### 2.2 "球心方向"拆成两个字段

- **原来的设计**：`SurfaceBandGeometry.centerDirection` 一个字段，注释里同时写着
  "球心 → 眼（外法线）"和"不要取反"，而它的值来自 `SkyBody.direction`
  （`localToStage(localPositionAu − shipLocalAu)` = **天球系"眼 → 球心"**）。

- **新的设计**：两个字段，各自只有一个含义（见 2.3 的表格）：

  | 字段 | 坐标系 | 指向 | 消费者 |
  | --- | --- | --- | --- |
  | `centerDirection` | 天球系 | 眼 → 球心 | T2 着色器 `centerDirectionUnit`、`sunFacingText` |
  | `outwardDirectionUnit` | **天体固定系** | 球心 → 眼（外法线） | `heightM`、`SurfaceFrame`、`SurfaceGeo.enuOf`、经纬度、`viewDirectionBody` |

- **为什么改**：同一帧实测两个方向在整 6.4 km 外（纬度 +0.029° vs −0.029°），
  地形高差 **271.8 m**，而碰撞按真外法线把船刷到离地 100 m ⇒ 读数 371.8 m、画面里仍在地面下。
  详见 [BUG-0138](../bugs/BUG-0138-surface-direction-frame-mix.md)。

- **影响**：`tablet/PortholeEditorHost.kt`（`SurfaceBandGeometry`、`surfaceBandGeometryOf`、
  `surfaceWhereLine`、`currentSurfaceNavigationSnapshot`、`advanceTerrainBand`）。

- **没覆盖的**：`surfaceSunDirectionOf` 仍把 `SkyBody.sunDirectionStage`（天球系）直接当
  天体固定系传给 T3 / T2（既有近似，`toBodyX/Y/Z` 是单位阵）。这一条**没动**，
  但它是同一个族的坐标系混用，下一次改地形光照时要一起处理。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` §7.2 / S6 | 5 m 一档 → 两种模式两套参数；补"为什么 100 m""为什么取两个方向的较大地形高" |
| `docs/glossary.md` §15 | 新增「飞行模式」「降落模式」，并注明离地读数的参考方向 |
| `docs/bugs/BUG-0138-surface-direction-frame-mix.md` | 新缺陷记录（方向混用 + 复测清单） |
| `docs/changes/README.md` | 本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `:app:testDebugUnitTest` | 全量通过 | `模拟器已验证`（JVM 侧） |
| 模拟器 `land 5 2`（起点 5 m） | 开局即被刷到 **离地 100.0 m**；`SURFACE-GATE: 贴到地板 … 地板=100.0m 模式=FLIGHT（已重置到地板高度，前进速度归零，可继续飞）`；`着陆=未着陆` | `模拟器已验证` |
| 模拟器 `surface where` | `离地=100.0m（离面=-3586.4m，地形高=-3686.4m）` —— 与碰撞刷的位置逐位一致（改前是 371.8 m） | `模拟器已验证` |
| 模拟器满杆俯冲（`surface attitude 180 -70` + `lever 1`，4 s） | 仍 `离地=100.0m`、`着陆=未着陆` ⇒ 每帧重置、不锁存 | `模拟器已验证` |
| 模拟器抬杆拉起（`surface attitude 0 45` + `lever 1`，5 s） | 离地 100 m → **584.7 km**，能自由飞离 | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

## 5. 未决问题

- **100 m 地板 + T2 的画法是否"看起来不穿模"**：离地 100 m 时 T3 必然不接管
  （地球上 T3 上限 h ≤ 87 m），窗外是 T2 曲壳带。数值上船与高度场相差 100 m，
  但 T2 光栅的绘制误差没有单独量过；截图人眼判读留给下一次真机 / 模拟器复核。
- **降落模式切进去之后 `LandingHold` 的锁存链路**从未在设备上跑过（现在 `latchesOnFloor = false`）。
- `surfaceSunDirectionOf` 的坐标系混用（见 2.2 「没覆盖的」）。
