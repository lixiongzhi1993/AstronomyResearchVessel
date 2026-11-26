# 修改报告：`LOW` 档（2°–12°）改画低模球，不再画圆面贴片

- 日期：2026-11-26
- 触发：负责人 2026-11-26 选定下一项未完成工作「按层建件器：LOW 低模球 + 逐天体拆档」
- 影响面：设计（`render-target-tiers-and-leg-pacing.md` §4 / §15.2 / §15.3 / §15.5.2）· 代码（`porthole/PortholeSpace.kt` 一处判据）· 画面（2°–12° 天体的画法）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 实现对齐设计 §4 | 2°–12° 的天体一律由 **T0 圆面**（ADR-0026 Phase B，`MIN_DISC_HALF_ANGLE_DEG` 起）画成贴片，分级计划只影响"中心天体真球 or 纸板" | 分级计划给到 `LOW` 及以上的**行星**跳过关面，走 `SphereProxy` 低模球（θ<40° ⇒ icosphere L4 / 5 120 面），并放开 `T0_T1_BOUNDARY_DEG` 的球面代理下限 | `render-target-tiers-and-leg-pacing.md` §4：`LOW` = 「低模球（icosphere L4）」 |
| 2 | 可回退 | — | `render tiers off` 时计划为空 ⇒ 逐字退回圆面；命令已在，无需新增开关 | 方案 §13 R18 |

## 2. 展开

### 2.1 为什么这一处只改一行判据

`PortholeSpace.updatePlanetSphereProxies` 里本来就有两条画法：

- **T0 圆面**（`ensureSkyDisc` + `planetSurface.glsl`）：1.2° 起接管，覆盖到 12°；
- **T1 球面代理**（`SphereProxy.build`）：12° 起接管。

分级方案 §4 说 `LOW`（2°–12°）应画低模球，而实现在这一段被圆面抢走了。两者是**同一颗天体的互斥画法**，
所以改动只能是"在圆面之前加一条分级判据"，不是新增建件器：

```kotlin
// PortholeSpace.updatePlanetSphereProxies 的圆面分支之前
val wantsLowSphere =
    plannedTierOf(sky)?.let { it.ordinal >= RenderTier.LOW.ordinal } == true
val discRecipe =
    if (SKY_DISC_PLANETS_ENABLED && !wantsLowSphere &&
        sky.halfAngleDegrees >= MIN_DISC_HALF_ANGLE_DEG) { ... } else { null }
```

球面代理那一侧的门同步放宽（否则 5° 的天体既不走圆面、也进不了代理 ⇒ 窗外空着）：

```kotlin
if (sky.halfAngleDegrees < SurfaceBandSpec.T0_T1_BOUNDARY_DEG && !wantsLowSphere) return@forEach
```

读数也随之可辨：圆面被分级挡下时打 `SURFACE-DISC: 未接管 … 原因=分级计划要求低模球（半角=5.06°）`，
而不是含糊的"参数不可用"。

### 2.2 为什么没有同时打开「分级装载」

`RenderTierPump.buildsPerTier` 仍为 `false`。原因见方案 §15.3 S7：按层建件器还没有回调
`reportDrawn` / `reportFailed`，队列一旦前进就永久停在 `BUILDING`，`isPrimaryArrivalReady()` 恒 `false`
⇒ 抵达门被永久判"未就位"（P1 回归）。本轮只改"画到哪一档"，不改"什么时候算就位"。

### 2.3 没覆盖的

- **逐天体拆档**：impostor 层仍是"一份实体装全部天体"，`PLATE` 与 `BLOB` 共用一次绘制；
  要按天体分别报告就位，必须重写这一层的生命周期（下一步）。
- **0.5°–2° 的 `PLATE` 段**（圆面 vs 远距烘焙贴片）与 **`POINT` / `BLOB` 星点层接管**：都没动。
- **2°–6° 的观感**：低模球在 5° 处的顶点间距 4.3°，面片感比圆面着色器明显；是否要把
  `PLATE`/`LOW` 边界下移、或在最小区间保留圆面，需要人眼 A/B 拍板（见 §4）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/render-target-tiers-and-leg-pacing.md` | §15.2 的 `PLATE` / `LOW` 两行改为"已接线"；§15.3 S3 改为"低模球已接一半（缺逐天体拆档）"；新增 §15.5.2 实测表 |
| `docs/changes/README.md` | 追加本报告一行 |
| `docs/handover/handoff-2026-11-26.md` | 追加 §12：本轮改动、证据、下一步 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` | 421 套件 / 4 011 例 / 0 失败 | JVM 已验证 |
| `planet 5` + `render tiers auto` | `SURFACE-DISC: 未接管 … 原因=分级计划要求低模球（半角=5.06°）`；`球面代理建网格 天体=阋神星 细分=4`；`行星球面代理 激活=1 … 物理角径=5.08° 渲染角径=5.08° 眼距=900.00m 半径=79.73m` | 模拟器已验证 |
| `render tiers off` | `SURFACE-DISC: 圆面已接管 天体=阋神星 着色器=模拟器版 渲染半角=5.08°` ⇒ 逐字退回旧行为 | 模拟器已验证 |
| 角径跨 40° 换细分 | `细分=4` → 逼近后 `细分=5`（`FINE_SUBDIVISION_HALF_ANGLE_RAD`） | 模拟器已验证 |
| `res`（帧率） | 29.0 fps、p95 间隔 50 ms，与改动前同档 | 模拟器已验证 |
| 5° 处「低模球 vs 圆面」人眼判据 | 两帧已留档但**未拍板**（[ab-compare.png](../art/render-tier-low/ab-compare.png)） | 未验证 |

## 5. 未决问题

1. **2°–6° 该画低模球还是圆面**：低模球的优势是"球是圆的、有真实昼夜与自转"，劣势是 4.3° 顶点间距的面片感；
   圆面的优势是云与临边细节，劣势是 12° 附近边缘是直的。需要一组同机位截图定边界（候选：把 `LOW` 下界抬到 6°，
   或把 `SphereProxy` 在这一段提到 L5）。
2. **逐天体拆档**：`buildsPerTier` 改回 `true` 的唯一前置；要先定"一份实体装全部天体"怎么拆（每个天体一个实体 + 各自网格，
   还是保留合批但按档分两个 mesh）。
