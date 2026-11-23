# ADR-0021：把 pre_dev_celestial_lab 的程序化天体并入父项目

- 日期：2026-11-16
- 状态：**已拍板（2026-11-16）· 分期实施中**（**阶段 A 已完成**：`celestial/` 纯函数落地 + 33 条确定性锁；
  **阶段 B 已落地直接替换**：气巨 / 岩质外观全部改由 `celestial` 配方给出，旧外观管线已删除。本 ADR 只给方案与分期，实施记录见
  [`docs/changes/2026-11-16-celestial-lab-phase-a.md`](../changes/2026-11-16-celestial-lab-phase-a.md) 与
  [`docs/changes/2026-11-16-celestial-lab-phase-b-replacement.md`](../changes/2026-11-16-celestial-lab-phase-b-replacement.md)）
- 相关：[ADR-0002 宇宙生成](ADR-0002-universe-generation.md) · [ADR-0008 领域 / SDK 边界](ADR-0008-domain-sdk-boundary.md) · [ADR-0018 种子化天体数据源](ADR-0018-seeded-celestial-sources.md) · [`gpu-dual-path.mdc`](../../.cursor/rules/gpu-dual-path.mdc) · [`modular-decoupling.mdc`](../../.cursor/rules/modular-decoupling.mdc)
- 子项目：[`E:\pico\labs\pre_dev_celestial_lab`](../../../../labs/pre_dev_celestial_lab/README.md)（**已移出父仓库**，自带 Gradle wrapper）

## 1. 背景

父项目现在的行星外观只有三档"能看"程度：`surface/`（T2 曲壳光栅化 + 行星球面代理顶点色）、
`star/`（光球 / 日冕 / 日珥）、`universe/GasGiantSurfacePainter` 与 `PhotosphereSurfacePainter`。
负责人对观感不满意的地方是明确的：气态行星像贴了噪声球、岩石行星缺大气与地貌层次、
地表世界没有美术方向。

`pre_dev_celestial_lab` 用**离屏 CPU 渲染**把这件事单独推进了 9 天，产出：

| 能力 | 关键文件（子项目） | 说明 |
| --- | --- | --- |
| 外观配方 | `planet/PlanetAppearance.kt` | `SurfaceKind`（岩 / 气 / 冰）+ 参数化预设，含 `AtmosphereSpec` / `LightSpec` |
| 与几何无关的表面着色 | `planet/PlanetSurfaceShader.kt` | 单行星与太阳系共用同一套公式 |
| 噪声 | `noise/ValueNoise3.kt` | 值噪声 / fbm / ridged / 域扭曲，全确定性 |
| 黑体色 | `color/Blackbody.kt` | 恒星 / 星点颜色 |
| 太阳系 | `system/SolarSystemCatalog.kt`、`OrbitalElements.kt`、`RingSystem.kt` | JPL Table 1 轨道根数 + NASA 半径 / 环 |
| 星环 | `ring/RingOptics.kt`、`RingParticles.kt`、`RingSystem.kt` | 解析区间求交 + 体积积分 + 三档 LOD |
| 地表世界 | `surface/SurfaceWorld.kt` | 高程场 + 生物群系 + 俯视图 / 地平线 |
| 连续推近 | `descent/*`（约 500 KB） | 从 14 016 km 到站到地面，九类天体，含贴地渲染 |

子项目是**纯 JVM**（`kotlin("jvm")` + JUnit，无 Android / 无 SDK 依赖），数值全确定性
（同 seed 同像素，单测锁住）。这是它与父项目之间唯一的"接口"：**公式与参数**。

## 2. 决策（2026-11-16 已由负责人拍板）

**只搬"公式与参数"，不搬 CPU 光栅器。**

补充两条已定口径（2026-11-16 负责人答复）：

1. **阶段范围 = A–D 全做**（纯函数落地 → 行星外观 → 恒星/黑洞 → 太阳系轨道表与星环）。
   `descent/`（贴地世界）仍不在本轮，按 §3 阶段 E 另立 ADR。
2. **子项目不接入父仓库**：它有独立仓库，**禁止**在 `settings.gradle.kts` 里 `include`
   或复制成模块。集成方式只能是"外置仓库 + 手工拷纯函数到 `celestial/`"。
   ⇒ 父项目里的 `celestial/` 是**一次性拷贝 + 本仓库自己的单测锁**，
   子项目侧继续作为参考实现与出图工具；两边漂移由"拷贝时带来源注释（仓库 + 提交）"约束。
3. **集成 = 直接替换，不保留旧外观生成**（2026-11-16 负责人补充）：
   父项目现有的"天体表面世界生成"（`GasGiantSurfacePainter` 的基色 / 条带 / 涡旋 / 云层，
   `SurfaceColorizer` 的 `BIOME_*` 色带常量）**直接删掉**，不是加开关并行保留。
   理由：两套管线同存必然漂移（历史上已经踩过"远处条带、近处条纹"），
   而且没人会去维护一条"默认不走"的分支。阶段 B 的实际替换范围见下表。

| 搬 | 不搬 |
| --- | --- |
| `noise/`、`color/`、`math/SplitMix64.kt`（若父项目没有等价物） | `render/ImageBuffer.kt`（浮点帧缓冲 + PNG） |
| `planet/PlanetAppearance.kt`、`PlanetSurfaceShader.kt` | `planet/PlanetRenderer.kt`（球面光线求交） |
| `system/OrbitalElements.kt`、`SolarSystemCatalog.kt` 的数据与公式 | `system/SystemRenderer.kt`、`SolarSystemScene.kt` 的成像 |
| `ring/RingOptics.kt`、`RingParticles.kt` 的分布模型 | `ring/RingSceneRenderer.kt` |
| `surface/SurfaceWorld.kt` 的高程 / 群系场 | `descent/` 的整条贴地光栅链（另议，见 §5 阶段 D） |

理由：

1. **父项目的渲染通道是 SDK 材质**（`UnlitMaterial` / 顶点色 / 程序化贴图），
   子项目是 CPU 逐像素。把光栅器搬过来既跑不动（一体机预算）也不符合
   `gpu-dual-path.mdc` 的"模拟器版优先网格 + 无光照"。
2. 父项目已经在做同一件事的两条通路：`GasGiantSurfacePainter` / `PhotosphereSurfacePainter`
   （CPU 烘贴图 → SDK 材质）与 `SphereProxy`（CPU 烘顶点色）。子项目的公式正好喂这两条。
3. 子项目自己就是按这个约定写的：`PlanetAppearance` 的文件头写着"集成到父项目时只乘半径，
   不要改这里的比例参数"。

### 落位（按 `modular-decoupling.mdc`）

```
app/src/main/java/com/spacetraveler/celestial/     ← 新一级包（纯 Kotlin，禁止 import com.pico.spatial.*）
├── appearance/   外观配方（SurfaceKind / 参数 / 预设）—— 从 PlanetAppearance 迁
├── shading/      表面着色纯函数 —— 从 PlanetSurfaceShader 迁
├── noise/        ValueNoise3（与父项目 `math.SeededNoise` 是两套实现，见 §4）
├── color/        LinearColor + Blackbody —— 从 color/ 迁（原树漏列，实施时补）
├── orbit/        OrbitalElements + 太阳系数据表 + SolarRingTable（原名 system/RingSystem）
└── ring/         RingDistribution / RingOptics / RingParticles
```

> **阶段 A 已落地**（2026-11-16）：11 个文件、逐字拷贝 + 包名/类型改写，文件头写明来源仓库与提交

> **修订（2026-11-22，P1-A8-②）**：阶段 A 里的 **开普勒求解与太阳系轨道数据表已从本仓库移除**
> —— `celestial/orbit/OrbitalElements.kt`、`celestial/orbit/SolarSystemCatalog.kt` 及对应的
> `OrbitalMechanicsCatalogTest`。原因：产品路径 0 调用、只被测试引用，而天体运动口径已拍为
> **轨道与相位恒定**（[`planetary-orbit-model.md`](../design/planetary-orbit-model.md) §5）。
> 原件仍在子项目 `E:\pico\labs\pre_dev_celestial_lab`（提交 `e56fa02`）；将来接时间轴时从那里迁回。
> `celestial/orbit/SolarRingTable.kt`（环带数据）不在本次移除范围内。
> `e56fa02`。具体清单、去重决定与 33 条锁见
> [`changes/2026-11-16-celestial-lab-phase-a.md`](../changes/2026-11-16-celestial-lab-phase-a.md)。

渲染侧只在**适配层**出现：`universe/adapter`（顶点色 / 贴图烘焙）与 `surface/`（T2 光栅化）
各加一个"读 `celestial` 配方"的分支；组合根只改一处选择"用哪套外观配方"。

### 阶段 B 的替换范围（直接替换，2026-11-16）

| 旧实现（已删除） | 现在 | 入口 |
| --- | --- | --- |
| `GasGiantSurfacePainter` 的 `BASE_COLOR` / `BASE_COLOR_AIRLESS` / `bandBrightness` / 云层 fBm / `octavesForTexel` | `PlanetSurfaceShader.sampleInto` 的 `GAS` 分支（色板 / 带频 / 湍流 / 涡旋全来自配方），细节按纹素放大噪声频率 | `surface/PlanetAppearanceSource.kt`（唯一映射点） |
| `SurfaceColorizer` 的 `BIOME_WATER` / `BIOME_PLAIN` / `BIOME_ROCK` / `BIOME_SNOW` / `BIOME_BASALT` 与固定阈值 | `PlanetAppearance.palette` + `seaLevel` 的色带插值（水域 0→1 段；陆地 2 段起到末段） | 同上 |
| `SphereProxy.buildBandedShell` / `bandedShellColorAt` 的纬度 sin 条带 + 固定基色 | 同一个 `PlanetSurfaceShader`（`detailFrequencyScale = 1.0`，整球尺度） | 同上 |

**保留但不再配色**：`TerrainHeightField`（地形几何 / 碰撞 / 地平线）与
`NearSurfaceDetail`（近景反照率细节，纹素 < 1 m 才生效）。它们决定"地形长多高"，
颜色仍然跟着几何走（雪在高处、水在海平面）—— 色板来源已经换成 `celestial`，公式没换。
`celestial` 自带的岩石分支算的是**另一套高程**，直接拿来会给"山上是海色"。

> **2026-11-16 补充（阶段 E 提前落地）**：负责人要求"直接替换天体表面世界生成"后，
> 高程场也已替换 —— `TerrainHeightField` 的三层 `SeededNoise` 公式删除，
> 形状改由 `celestial.terrain.SurfaceTerrain`（迁自子项目 `descent/DescentTerrain`）给出。
> 记录见 [`changes/2026-11-16-celestial-lab-terrain-replacement.md`](../changes/2026-11-16-celestial-lab-terrain-replacement.md)。
> 上面这句"色板来源已换、公式没换"只对 2026-11-16 17:45 之前成立。

## 3. 分期

| 阶段 | 做什么 | 验收 | 风险 |
| --- | --- | --- | --- |
| A. 纯函数落地 + 锁 | 迁 `noise` / `appearance` / `shading` / `orbit` / `ring` 到 `celestial/`，把子项目的确定性单测一并迁过来（同 seed 同输出） | `:app:testDebugUnitTest` 全绿 + 新增若干"同 seed 同结果"锁 | 包名 / 命名冲突；父项目已有噪声实现，需二选一 |
| B. 行星外观接上（模拟器可验） | **直接替换**：`GasGiantSurfacePainter` / `SphereProxy.buildBandedShell` 改调 `celestial.shading.PlanetSurfaceShader`，`SurfaceColorizer` 的色带改读 `PlanetAppearance.palette` / `seaLevel`，旧的基色常量与条带 / 涡旋 / 云层公式**删除**；岩 / 气 / 冰三档各出一张模拟器截图 | 模拟器截图 A/B（旧配方 vs 新配方）+ 帧率不退化 + "颜色必须等于 celestial 配方"的接线锁 | 顶点数 / 贴图尺寸要按一体机预算裁剪（子项目不为性能让步）；`celestial` 返回对象会破坏零分配预算 ⇒ 已加 `sampleInto` |
| C. 恒星与黑洞 | `star/` 的三层用 `Blackbody` 给色，吸积盘用子项目的黑洞外观（**盘已按负责人要求去掉**，见子项目 `docs/changes/2026-11-12-black-hole-far-and-no-disk.md`） | 三种中央天体各一张截图 | 与 BUG-0112 / BUG-0115 的资源生命周期交互（贴图烘焙要算进 1 s 级预算） |
| D. 太阳系与星环 | `system/` 的 JPL 轨道根数 + NASA 半径；星环按 `ring/RingOptics` 的分布模型上几何 | 有环行星窗口截图 + 轨道方向与 `SystemSkyFromCruise` 同源 | 两套轨道来源（必须共用一个换算入口，见 §5 第 2 条） |
| E. 地表高度场（**2026-11-16 已落地**，原定"另立 ADR"，被负责人"直接替换"口径提前） | `TerrainHeightField` 的形状改由迁入的 `celestial.terrain.SurfaceTerrain` 给出（15 段自仿射频带，绝对米）；几何/碰撞固定 1 m 足迹保持"位置纯函数"，只有 T2 画色用真实纹素地距 | JVM：海陆比 0.19–0.39、亚米级坡度 ≤ 12.5°、逐位确定；离线 T2 预览重烘 | `heightM` 单次采样约 45 层噪声（旧公式 9 层）⇒ 块建件成本待实测；子项目的贴地光栅链（材质 + 分块几何）仍未迁 |

**开工顺序（已定）**：A → B → C → D，每期结束都在模拟器上取一次画面并跑全量单测。

## 4. 与领域 / SDK 边界的冲突点

| 冲突 | 处理 |
| --- | --- |
| 子项目 `math/Vec3.kt` 与父项目 `math/Vec3.kt` 重名同义 | **不要**双份：迁入时统一用父项目的 `DoubleVec3`（双精度），子项目那份只作参考。父项目 `Vec3` 是单精度，天体公式在 10⁶ km 量级以上不能用 |
| 子项目 `math/SplitMix64.kt` 与父项目 `universe.SplitMix64` 可能不同实现 | **实测：算法相同**（同一组黄金分割常数与混淆乘数）。迁入文件里只有 `fnv1a64` 被用到，已改用父项目 `universe.fnv1a64`（逐字比对相同），不再自带 |
| 子项目 `math.fnv1a64` 与父项目 `universe.fnv1a64` | 同上一行：用父项目那份，环模型里两处调用点改为 import |
| 子项目 `system/RingSystem.kt` 与 `ring/RingSystem.kt` 两个同名类 | **已迁入并改名**：太阳系侧 `SolarRingArc` / `SolarRingBand` / `SolarRingSpec`（文件 `orbit/SolarRingTable.kt`）；环模型侧保留 `RingBand` / `RingSystemSpec` / `RingSampler` / `RingPresets`（文件 `ring/RingDistribution.kt`） |
| 父项目已有 `math.SeededNoise`（地形用），与迁入的 `noise.ValueNoise3` 同名能力 | **保留两份**：哈希、值域（±1 vs 0–1）、插值曲线（smoothstep vs smootherstep）、fBm 归一化都不同 ⇒ 互相替换会让既有地形与子项目参考出图同时失效。各自的确定性锁已分开（`SeededNoiseTest` / `CelestialNoiseAndColorTest`） |
| 子项目单位是"半径归一化 = 1" | 迁入后在**唯一入口**乘真实半径；`appearance` 的阈值保持归一化 |

## 5. 未决问题

| # | 问题 | 状态 |
| --- | --- | --- |
| 1 | 要不要把 `descent/`（贴地世界）算进这一轮？ | **已定：不算**。本轮只做 A–D；贴地世界按阶段 E 另立 ADR（它是一整个功能面，与 A–D 不同批） |
| 2 | 太阳系轨道表是否要进父项目？ | **已定：进**（阶段 D）。风险仍在"两套轨道来源"（BUG-0057 那类），实施时必须让 `SystemSkyFromCruise` 与 JPL 表**共用一次换算入口**，不允许各算一遍 |
| 3 | 子项目是否作为 Gradle 模块并进父仓库？ | **已定：不并**。子项目有独立仓库，**禁止** `include` / 复制成模块；只能外置 + 手工拷纯函数（见 §2） |
| 4 | 性能预算谁定？ | 照旧：每档迁入都在模拟器量一次（KB C67 / C30 既有约束），不为观感牺牲帧预算 |

## 6. 交付物

- 本 ADR（方案与分期）
- 阶段 A / B 实施时：`docs/changes/` 写设计变更，`docs/bugs/` 记回归，
  `docs/handover/` 记当轮进度
- 子项目侧不改（它继续作为**参考实现与出图工具**）
