# ADR-0025：行星描述数据归 `planet` 叶子包——`universe` 与 `surface` 不再互引

- 状态：**已定（2026-11-21）· 已实施**
- 决策者：Agent（依赖取证 + 方案排序），按 [`.cursor/rules/modular-decoupling.mdc`](../../.cursor/rules/modular-decoupling.mdc)
  的「删掉一个模块只改组合根」判据落地
- 触发：[`docs/review/architecture-audit-2026-11-21.md`](../review/architecture-audit-2026-11-21.md) §14.2：
  P2 之后仍剩 7 包强连通分量（`celestial · flight · navigation · star · surface · universe · warp`），
  其中 `universe ↔ surface` 是**唯一实质环**；交接明确「先写 ADR 定行星数据唯一所有者，再动代码」
- 关联：[ADR-0008](ADR-0008-domain-sdk-boundary.md)（SDK 只在适配层）·
  [ADR-0003](ADR-0003-space-scale-and-coordinates.md)（长度 / 精度）·
  [ADR-0023](ADR-0023-planet-skin-single-source.md)（天体皮肤单一来源）·
  [`landing-and-terrain.md`](../design/landing-and-terrain.md) §3

---

## 0. 一句话

**「这颗天体是什么」与「这颗天体怎么画」分开**：气候 / 表面类别 / 真实尺度 / 落地视觉配方
这类**描述性数据**归新的零依赖叶子包 `planet`；星表与身份归 `universe`；地形与着色归 `surface`。
两侧都向下依赖 `planet`，于是 `universe ↔ surface` 这条环没有必要存在。

---

## 1. 现状取证（2026-11-21，`^import com.spacetraveler.<pkg>.` 逐文件统计）

| 方向 | 文件数 | 具体引用 |
| --- | --- | --- |
| `universe → surface` | 3 | `PlanetLanding.kt`（`BodyScale` / `SurfaceClimate` / `SurfaceClimateRules` / `LandingVisualProfile(s)` / `PlanetSurfaceKind` / `SurfaceProximity`）、`SystemSkyLayout.kt`（`BodyScale` / `SurfaceClimate` / `SurfaceClimateRules` / `SurfaceProximity`）、`SkyFrameGeometry.kt`（`WindowViewport`） |
| `surface → universe` | 1 | `SurfaceSunPhase.kt`（`universe.SkyBody`） |

判据观察：

1. `universe` 用到的 `surface` 类型**全都是描述性数据**（尺度、气候、表面类别、落地视觉配方）
   和两个纯几何量（`SurfaceProximity.METERS_PER_AU`、`WindowViewport`）——没有一个是
   「地表渲染实现」。也就是说 `universe` 依赖的其实是**行星数据**，只是它碰巧写在 `surface` 里。
2. `surface` 反向只要 `universe.SkyBody` 一个类型，且唯一使用者是 `SurfaceSunPhase`
   ——一个**取证用**的太阳相位覆盖工具（`sun phase` 调试指令），产品渲染路径不用它。
3. `SurfaceProximity` 的 423 行里，`universe` 只用到常量 `METERS_PER_AU`；
   其余函数要么是纯几何（角度 / 间隙 / 锥内判定），要么需要 `navigation.SystemCruiseState`。

---

## 2. 决策

### 2.1 谁拥有什么

| 包 | 拥有 | 判定理由 |
| --- | --- | --- |
| **`planet`（新，零依赖叶子）** | `BodyScale`、`SurfaceClimate` + `SurfaceClimateRules`、`LandingVisualProfile` + `LandingSurfaceKind` + `LandingVisualProfiles`、`PlanetSurfaceKind` | 「这颗天体是什么」：半径、重力、种子、气候、表面类别、落地视觉配方。纯数据 + 纯函数，只允许依赖 `math` |
| **`math`** | `WindowViewport`（从 `surface/SurfaceView.kt` 抽出）、`AstronomicalUnit`（新，`KM_PER_AU` / `METERS_PER_AU`） | 两轴正交的窗面坐标系 / 天文单位换算，是**几何与量纲**事实，与行星、渲染都无关 |
| **`universe`** | 星表、行星系、天体身份、天空布局 | 内容层：数据来源与编目 |
| **`surface`** | 地形、云、着色器、分带、窗面光栅 | 表现层：怎么把行星画出来 |
| **`debug/probe/surface`** | `SurfaceSunPhase`（从 `surface/` 移入） | 取证设施：只在 `sun phase` 指令路径与被测对象上使用，产品渲染不读它 |

### 2.2 依赖方向（实施后）

```
planet  ←  universe
   ↑
planet  ←  surface
   ↑
math    ←  planet · universe · surface · …
```

`planet` **不允许** `import com.spacetraveler.*`（与 `drive` 同一条硬约束）。
`universe → surface` 与 `surface → universe` 都归零。

### 2.3 `SurfaceProximity` 为什么留在 `surface`

它同时含「纯几何」（半角、间隙、锥判定）与「需要 `navigation.SystemCruiseState` 的船位刷回」。
把它整体搬进 `planet` 会造出 `planet → navigation → universe → planet` 的新环。
本轮只把 `universe` 真正需要的那个常量搬到 `math/AstronomicalUnit`，
让 `universe` 不再引用 `SurfaceProximity`；`SurfaceProximity` 本体留在 `surface`
（`surface → navigation` 是既有单向边，不新增环）。

---

## 3. 被否掉的方案

| 方案 | 否决理由 |
| --- | --- |
| 让 `surface` 当行星数据所有者，`universe` 反向依赖 | 违反分层：星表（领域数据）反过来依赖渲染包，`universe` 将无法脱离渲染单测 |
| 把描述性数据塞进 `universe` | `surface` 会大量依赖 `universe` 的星表语义，把「渲染 → 内容」变成强耦合；且 `universe` 已 2.7 万行 |
| 用接口把 `universe` 对 `surface` 的依赖倒置 | 这些都是**值类型**（data class / enum），用接口包一层只会增加装箱与转发，收益为零 |
| 保留 `SurfaceSunPhase` 在 `surface` 并给它一个最小接口 | 它只服务取证指令；产品路径不需要 `SkyBody` 的相位覆盖。按 P0/P2 先例归 `debug` 更简单 |

---

## 4. 影响

| 面 | 变化 |
| --- | --- |
| 代码 | 新一级包 `planet`（4 个文件）；`math` 新增 2 个文件；`surface` 少 4 个文件；`SurfaceSunPhase` 迁往 `debug/probe/surface`；约 25 个文件改 import |
| 行为 | **零变化**：全部是移动与 import 改写，无算法、无常量取值、无调用顺序变化 |
| 文档 | `docs/index/modules.md` 新增 `planet` 行、`surface` / `universe` / `debug` 行更新；`docs/index/files.md` 增删行；`landing-and-terrain.md` 的类型归属改成新路径 |
| 索引 | `files.md` / `symbols.md` 随源码重生成，`--check` 必须退出码 0 |

---

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `rg "^import com\.spacetraveler\.surface\." app/src/main/java/com/spacetraveler/universe` | 0 条 | 静态 |
| `rg "^import com\.spacetraveler\.universe\." app/src/main/java/com/spacetraveler/surface` | 0 条 | 静态 |
| `rg "^import com\.spacetraveler\." app/src/main/java/com/spacetraveler/planet` | 0 条（`planet` 是叶子） | 静态 |
| 强连通分量重算（口径同审查 §1，排除 `content / tablet / window / debug`） | **仍是 7 包**，但 `universe ↔ surface` 这一对已从环里消失 | 静态 |
| `.\gradlew.bat :app:compileDebugKotlin` | 通过 | 编译期 |
| `.\gradlew.bat :app:testDebugUnitTest` | 286 套件 / **2801 例 / 0 失败** | JVM |
| `python tools/index/build_index.py --check` | 退出码 0 | 静态 |

### 5.1 7 包 SCC 现在由哪三对互相依赖撑着（2026-11-21 实测）

| 互相依赖 | 文件数 | 性质 |
| --- | --- | --- |
| `celestial ↔ universe` | 2 / 1 | 外观配方（`celestial`）与星表（`universe`）互认 |
| `navigation ↔ surface` | 1 / 3 | 系内超巡状态 ↔ 地表接近判据 |
| `universe ↔ warp` | 3 / 6 | 星表 / 目标类型 ↔ 跃迁模型落位 |

这三对**不是**层间错位（都是领域数据之间互认值类型），要切需要另一次业务归属决策
（例如「跃迁目标表归谁」），不属于本 ADR 的范围。

---

## 6. 未覆盖

- 本轮**没有**处理 `celestial · navigation · surface · universe · warp` 之间剩下的三对互相依赖
  （`celestial ↔ universe`、`navigation ↔ surface`、`universe ↔ warp`）：它们都是领域数据之间
  互认值类型，不是层间错位（`universe ↔ surface` 才是），要切需要另一次业务归属决策
  （例如「跃迁目标表归谁」），本轮不动。
- 真机与画面 A/B 未参与：本轮无渲染路径改动，按「纯移动」处理。
- `SurfaceProximity` 里「纯几何」与「依赖 `SystemCruiseState`」的进一步拆分留待
  有人真正需要 `planet` 复用它时再做（当前 `universe` 只要一个常量）。

---

## 7. 2026-12-05 复核与再收口（R9）

2026-12-05 的全项目审查（[`docs/review/code-review-2026-12-05.md`](../review/code-review-2026-12-05.md) R9）
实测发现：§2.2 的依赖方向**回潮了**。

| 方向 | 2026-11-21（本 ADR 实施后） | 2026-12-05（审查实测） | 现在 |
| --- | --- | --- | --- |
| `universe → surface` | 0 文件 | **1 文件**（`BodyImpostorTexture` → `surface.CloudField` / `surface.CloudDeck`） | **0** |
| `surface → universe` | 0 文件 | **6 文件** | **0** |
| `celestial → universe` | 1 文件（§5.1 记的 `celestial ↔ universe` 一对） | 3 文件 | **0** |

### 7.1 为什么会回潮（这条比"改了哪几个文件"重要）

本 ADR 只写了"两个包不得互引"，**没写它们共用的量该放哪**。于是下面这些量每出现一次新用法，
最省事的做法都是"从 `universe` import 一下"：

| 共享量 | 曾经的归属 | 现在的归属 | 唯一性 |
| --- | --- | --- | --- |
| `fnv1a64` | `universe/PlanetarySystem.kt` | `math/Fnv1aHash.kt` | 唯一 |
| `smoothstep` | `surface` 一份 + 8 处私有副本 | `math/Smoothstep.kt` | 唯一（`Double` / `Float` 两重载） |
| `SunAngularSize` | `universe/SunAngularSize.kt` | `celestial/photometry/SunAngularSize.kt` | 唯一 |
| `CloudField` / `CloudDeck` | `surface/` | `celestial/appearance/` | 唯一 |
| `SUN_TEMPERATURE_K` | `universe/StellarModel` | `celestial/photometry/StellarConstants` | 唯一（`universe` 侧是别名） |
| `SUN_RADIUS_IN_AU` | `universe/PlanetModel` | `celestial/photometry/StellarConstants` | 唯一（`universe` 侧是别名） |

判断规则（以后新增共享量照这条走）：

> **一个量被两个领域包同时需要 ⇒ 它不属于任何一个，落到两者共同的、方向更低的层。**
> 纯算法 → `math`；天体外观与测光 → `celestial`；行星描述 → `planet`。
> **不允许**在某个包里"再写一份"，也不允许在两个包之间直接互引。

### 7.2 护栏：`LayeringContractTest` + 数据表

光靠本文档拦不住回潮，所以分层规则落成**数据表**（2026-12-05，审查 R13）：

| 文件 | 职责 |
| --- | --- |
| [`LayeringRules`](../../app/src/test/java/com/spacetraveler/architecture/LayeringRules.kt) | 10 条禁止边 / 8 条冻结边 / 5 个叶子包 / 1 个受限包 / 18 个零 SDK 包 / 16 个 adapter 例外包 / `universe` 的 20 个 SDK 债务文件；每条带理由 |
| [`LayeringAudit`](../../app/src/test/java/com/spacetraveler/architecture/LayeringAudit.kt) | 只读源码文本的扫描器（按路径推一级包、识别 `import ... as`、跳过 `adapter/`），零 SDK 依赖 |
| [`LayeringContractTest`](../../app/src/test/java/com/spacetraveler/architecture/LayeringContractTest.kt) | 消费规则表：禁止边出现即红；冻结边**只许减少**（修好不销账也红） |
| [`LayeringAuditTest`](../../app/src/test/java/com/spacetraveler/architecture/LayeringAuditTest.kt) | 护栏自测：子包归属、别名、`adapter/` 例外、规则表不许重复登记 |

§2.2 的 `universe ↔ surface` 与 `celestial → universe` 是**硬禁止边**（当前实测 0）；
`universe ↔ warp` 等未决业务归属的方向登记为**冻结债务**，只锁"不许变大"。
判断规则见 §7.1：一个量被两个领域包同时需要 ⇒ 落到两者共同的、方向更低的层。

### 7.3 效果与仍未清除的部分

- `universe` / `surface` / `celestial` 三者的互相 `import` 直边全为 0。
- 强连通分量（口径同审查 §1，排除 `debug / tablet`）：**21 包 → 19 包**；
  `celestial` 与 `atmosphere` 退出分量，§5.1 记的 `celestial ↔ universe` 这一对**已断**。
- **仍撑着的两对**（不在本 ADR 范围）：`universe ↔ warp`（跃迁目标表归谁未决）、
  `navigation ↔ surface`（系内超巡状态 ↔ 地表接近判据）。
- `surface` 的 12 条出边（`porthole` / `egress` / `tablet` / `portal` / `lighting` / `locomotion` …）
  是 R1 / R2 / R5 / R6 那一批要处理的，与"两个包互引"不是同一类问题。
- 细节与验证记录见
  [`docs/changes/2026-12-05-universe-surface-decoupling-and-angular-size.md`](../changes/2026-12-05-universe-surface-decoupling-and-angular-size.md)。
