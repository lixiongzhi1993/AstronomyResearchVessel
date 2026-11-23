# 修改报告：行星描述数据归 `planet` 叶子包，`universe ↔ surface` 断环

- 日期：2026-11-21
- 触发：架构审查 P2 收尾（[`architecture-audit-2026-11-21.md`](../review/architecture-audit-2026-11-21.md) §14.2）
  + 交接要求「先写 ADR 定行星数据唯一所有者，再动代码」
- 影响面：设计（模块归属）· 代码（`planet` / `math` / `surface` / `universe` / `debug`）
- 文档：[ADR-0025](../architecture/ADR-0025-planet-data-owner.md)

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 模块归属 | `BodyScale` / `SurfaceClimate`(+`SurfaceClimateRules`) / `LandingVisualProfile`(+`LandingSurfaceKind` / `LandingVisualProfiles`) / `PlanetSurfaceKind` 住在 `surface` | 全部迁到新一级包 `planet`（零依赖叶子，只允许依赖 `math`） | 审查 §14.2：`universe` 依赖的这些类型全是描述性数据，不是渲染实现 |
| 2 | 模块归属 | `WindowViewport`（窗面平面位姿）住在 `surface/SurfaceView.kt` | 迁到 `math/WindowViewport.kt`（纯几何值对象） | `universe` 的天空投影为一个几何量付一条包间依赖 |
| 3 | 常量唯一来源 | `SurfaceProximity.KM_PER_AU = 149_597_870.7`；`universe` 引用 `SurfaceProximity.METERS_PER_AU` | 新增 `math/AstronomicalUnit`（`KM_PER_AU` / `METERS_PER_AU`）；`SurfaceProximity` 改为引用它，`universe` 直接引用它 | `universe` 不再为「1 AU 多少米」依赖 `surface` |
| 4 | 取证设施归位 | `surface/SurfaceSunPhase.kt` | `debug/probe/surface/SurfaceSunPhase.kt` | 只服务 `sun phase` 指令；与 P0/P2 探针归 `debug` 的先例一致 |
| 5 | 依赖方向 | `universe ↔ surface` 双向（12 / 1 个 import） | **两个方向都是 0** | 断环 |

## 2. 每条变更的展开

### 2.1 为什么是「抽叶子」而不是「选一个当所有者」

`universe` 需要的 5 个类型（`BodyScale` / `SurfaceClimate` / `SurfaceClimateRules` /
`LandingVisualProfile(s)` / `PlanetSurfaceKind`）全部是**描述性数据**：
半径、重力、种子、气候、表面类别、落地视觉配方。它们既不是星表身份，也不是渲染实现。

两个"选边站"的方案都不成立：

- 归 `surface`：`universe`（领域数据）继续依赖渲染包，星表无法脱离渲染单测；
- 归 `universe`：`surface` 的大量着色代码要依赖星表语义，渲染与内容强耦。

所以按 `drive` 的先例抽出**零依赖叶子** `planet`，两侧都向下依赖它。这也满足
`modular-decoupling.mdc` 的判据：删掉 `planet` 只需改两层各自的 import，不影响任何能力。

### 2.2 `SurfaceProximity` 为什么没有整体搬

它有 423 行、两类内容：纯几何（半角 / 间隙 / 锥判定）与需要
`navigation.SystemCruiseState` 的船位刷回。整体搬进 `planet` 会造出
`planet → navigation → universe → planet` 的新环。`universe` 实际只需要常量
`METERS_PER_AU`，因此只把换算常数抽到 `math/AstronomicalUnit`，本体留在 `surface`。

### 2.3 `SurfaceSunPhase` 为什么归 `debug`

它是**取证开关**（`sun phase 30` 把太阳仰角换掉），产品渲染路径不读它，唯一调用点是组合根。
按 P0（`surface/probe/*` → `debug/probe/surface/`）与 P2（`MaterialProbe` → `debug/probe/porthole/`）
的同一先例迁入 `debug/probe/surface`。这样 `surface` 不必为了一个调试工具 import `universe.SkyBody`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/ADR-0025-planet-data-owner.md` | 新增：决策、被否方案、验证、未覆盖 |
| `docs/index/modules.md` | 新增 `planet` 模块行；`surface` / `universe` / `math` / `debug` 行更新 |
| `docs/index/files.md` | 新增 `planet` 三行 + `math` 两行；`surface` 的四个旧行移除；`SurfaceSunPhase` 行移到 `debug/probe/surface` |
| `docs/design/landing-and-terrain.md` | 类型路径从 `surface.BodyScale` 等改指 `planet.*` |
| `docs/changes/README.md` | 加一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `rg "^import com\.spacetraveler\.surface\." .../universe` | 0 条 | 静态 |
| `rg "^import com\.spacetraveler\.universe\." .../surface` | 0 条 | 静态 |
| `rg "^import com\.spacetraveler\." .../planet` | 0 条 | 静态 |
| `.\gradlew.bat :app:compileDebugKotlin` | 通过 | 编译期 |
| `.\gradlew.bat :app:testDebugUnitTest` | 286 套件 / 2801 例 / 0 失败 | JVM |
| 强连通分量重算 | 仍是 7 包，但 `universe ↔ surface` 已不在环里；剩余三对为 `celestial ↔ universe`、`navigation ↔ surface`、`universe ↔ warp` | 静态 |

**未验证**：真机、画面 A/B（本轮无渲染逻辑改动，全部是移动 + import 改写）。

## 5. 未决问题

- 7 包 SCC 还剩三对领域数据互认（见 ADR §5.1），各自需要一次独立的归属决策，
  本轮按交接「不要混做」的要求不处理。
- `SurfaceProximity` 的「纯几何 vs 依赖 `SystemCruiseState`」进一步拆分未做：
  当前没有第二个使用方需要它进 `planet`。
