# 修改报告：把 pre_dev_celestial_lab 的纯函数并入父项目（阶段 A）

- 日期：2026-11-16
- 触发：负责人 2026-11-16 拍板 ADR-0021（范围 A–D；子项目**禁止**接入父仓库，只能手工拷纯函数）
- 影响面：架构（新增一级包 `celestial/`）· 代码（`celestial/` 11 个文件 + `math/DoubleVec3` 扩了两个实例方法）· 测试（新增 33 条锁）
- 依据：[ADR-0021](../architecture/ADR-0021-celestial-lab-integration.md) · [`algorithm-provenance.mdc`](../../.cursor/rules/algorithm-provenance.mdc) · [`modular-decoupling.mdc`](../../.cursor/rules/modular-decoupling.mdc)

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增模块 | 父项目没有天体外观 / 轨道 / 环光学的纯函数层；这些能力只在 `E:\pico\labs\pre_dev_celestial_lab` 里 | 新增一级包 `com.spacetraveler.celestial/`（`color` / `noise` / `appearance` / `shading` / `orbit` / `ring`），11 个文件 | ADR-0021 §2/§3 阶段 A |
| 2 | 类型复用 | 子项目自带双精度 `Vec3`（含实例 `dot` / `cross`） | 迁入文件统一用父项目 `com.spacetraveler.math.DoubleVec3`；**不**再引入第二份向量类型 | ADR-0021 §4 第 1 条 |
| 3 | 能力扩展 | `DoubleVec3` 只有伴生对象形式的 `dot(a, b)` / `cross(a, b)` | 增加实例重载 `dot(other)` / `cross(other)`（与伴生版本同一表达式），让迁入的函数体不用改写 | 同上（避免为迁入而批量改调用点） |
| 4 | 去重 | 子项目 `math.fnv1a64` 与父项目 `universe.fnv1a64` 是同一个算法 | 环模型改用父项目那份（逐字比对后确认相同），不再自带 | ADR-0021 §4 第 2 条 |
| 5 | 命名 | 子项目有两个同名 `RingBand` / `RingSystemSpec`（`system/` 与 `ring/` 各一套） | 太阳系侧改名 `SolarRingArc` / `SolarRingBand` / `SolarRingSpec`（文件 `orbit/SolarRingTable.kt`）；环模型侧保持原名 | ADR-0021 §4 第 3 条（`symbols.md` 不得撞名） |
| 6 | 新增测试 | 子项目的确定性用例锁"整图指纹"，依赖不迁入的光栅器 | 新增 4 个用例类共 33 条，锁公式层：噪声/黑体色、表面着色、开普勒轨道与目录、环光学 | ADR-0021 §3 阶段 A 验收 |

## 2. 每条变更的展开

### 2.1 新增一级包 `celestial/`（纯 Kotlin，零 SDK 依赖）

- **原来的设计**：父项目的行星外观分散在 `surface/`（T2 光栅化）、`star/`（光球/日冕）、
  `universe/GasGiantSurfacePainter` 与 `PhotosphereSurfacePainter`。三处各有一套噪声与配色，
  没有"外观配方"这层抽象。
- **新的设计**：一个只放**纯函数与参数**的一级包：

  ```
  com.spacetraveler.celestial/
  ├── color/       LinearColor（线性色 + 色调映射）、Blackbody（普朗克谱 × CIE 1931）
  ├── noise/       ValueNoise3（值噪声 / fBm / 脊状 / 域扭曲）
  ├── appearance/  PlanetAppearance（SurfaceKind + 预设 + 大气/光照参数）
  ├── shading/     PlanetSurfaceShader（与几何无关的表面着色）
  ├── orbit/       OrbitalElements（开普勒求解）、SolarSystemCatalog（JPL 表）、SolarRingTable
  └── ring/        RingDistribution（环带分布 + 采样器）、RingOptics、RingParticles
  ```

  约定（写在每个文件头的迁入注释里）：**不得** `import com.pico.spatial.*`；
  外观参数与公式不得在本仓库内随手调，否则与子项目的参考出图失去对照价值。
- **为什么改**：观感是负责人明确不满的一项（气巨像噪声球、岩石缺地貌层次）。
  子项目已经用 9 天把公式调到可用，父项目只需要"接上渲染通道"，不需要重推公式。
- **影响**：新增包，**不改**任何既有类的行为（阶段 B 才会真正接到渲染）。
- **没覆盖的**：`descent/`（贴地世界）、光栅器、`system/SystemRenderer` 均未迁入（ADR-0021 §5 第 1 条）。

### 2.2 `DoubleVec3` 增加实例 `dot` / `cross`

- **原来的设计**：点积/叉积只有伴生对象形式 `DoubleVec3.dot(a, b)`。
- **新的设计**：补两个实例重载，内部转发到伴生版本（同一表达式，结果逐位相同）。
- **为什么改**：迁入的天体公式（环光学、轨道）通篇是 `direction.dot(axis)` 写法。
  若强制改写调用点，几百处 diff 会让"函数体与参考实现一致"这条审计变得不可信。
- **影响**：只增不减，无既有调用点受影响；`FlightQuat` / 地形管线仍用原形式。
- **没覆盖的**：`lerp` / `distanceTo` 等子项目用到而父项目缺的成员未逐一对齐（迁入文件里没有用到）。

### 2.3 太阳系侧环表改名

- **原来的设计**：子项目 `system/RingSystem.kt` 与 `ring/RingSystem.kt` 各定义一套
  `RingBand` / `RingSystemSpec`，包名不同所以能编译，但索引里两个同名符号会互相覆盖。
- **新的设计**：太阳系侧（只描述真实行星环的内外半径与光学厚度，没有粒子/积分）
  改名为 `SolarRingArc` / `SolarRingBand` / `SolarRingSpec`，文件为 `orbit/SolarRingTable.kt`；
  环模型侧（含 `RingSampler` / `RingPresets` / 光学积分）保持原名。
- **为什么改**：ADR-0021 §4 第 3 条的约定；同时两条用途在命名上分开（"NASA 数据表" vs "渲染模型"）。
- **影响**：仅迁移代码内部引用（`SolarSystemCatalog` 的土星/天王星环表）。
- **没覆盖的**：阶段 D 接线时才会真正读这两套表。

### 2.4 确定性锁（33 条）

| 用例类 | 锁什么 | 为什么是这个粒度 |
| --- | --- | --- |
| `CelestialNoiseAndColorTest` | 同 seed 同噪声、值域、fBm/脊状稳定、色调映射单调、黑体色相方向 | 从子项目逐字迁入，只把 `Vec3` 换成 `DoubleVec3` |
| `PlanetSurfaceShaderDeterminismTest` | 斐波那契球上逐点同 seed 同色、换 seed 变色、四种预置都有细节、气巨比冰质暖、海洋出现 | 替代子项目的"整图指纹"（光栅器不迁入） |
| `OrbitalMechanicsCatalogTest` | 圆轨道 90° 定位、高偏心率收敛、采样半径落在 a(1±e)、地球 J2000 日心距、**顺行**、目录量级、土星有环、同 seed 同表 | 阶段 D 要接 `SystemSkyFromCruise`，先把"量级 + 方向"钉住 |
| `RingOpticsTest` | 穿 B 环必须遮挡且两次积分逐位相同、内圈/背向必须 CLEAR、卡西尼缝密度更低、预置表半径递增、法线决定高度/半径、LOD 分档 | 拦住"法线取反 / 内外半径写反"这类让整条环消失的错误 |

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`ADR-0021`](../architecture/ADR-0021-celestial-lab-integration.md) | 状态改为"分期实施中（阶段 A 已完成）"；落位树补 `color/`；记录实际迁入文件名与两处去重决定 |
| [`docs/changes/README.md`](README.md) | 追加本报告一行 |
| [`docs/bugs/BUG-0084`](../bugs/BUG-0084-sky-texture-closed-then-resupplied.md) | 第 2 次复现补了入口守卫（与本报告同轮，但不属设计变更，见该记录） |
| `docs/index/` | 新增一级包 `celestial` 与 11 个文件、33 条用例的符号，按 `maintain-index` 结账 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:compileDebugKotlin` | 通过（11 个迁入文件 + `DoubleVec3` 扩展） | `模拟器已验证`（构建） |
| `.\gradlew.bat :app:testDebugUnitTest` | **2 139 条 / 0 失败**（新增 33 条全绿） | `模拟器已验证`（JVM） |
| `celestial/` 内 `import com.pico.spatial` 计数 | 0（符合 ADR-0008 / `modular-decoupling.mdc`） | `模拟器已验证`（静态检查） |
| `celestial/` 内 `predev` 残留 | 11 处，全部在第 4 行迁入注释里（记录来源仓库与提交） | `模拟器已验证`（静态检查） |

**未验证的**：画面（阶段 B 才接渲染通道，本轮没有改动任何绘制路径）；真机完全未测。

## 5. 未决问题

| # | 问题 | 说明 |
| --- | --- | --- |
| 1 | 父项目已有 `math.SeededNoise`，与迁入的 `ValueNoise3` 是两套不同的噪声（哈希、值域、插值曲线都不同） | 本轮**保留两份**：`SeededNoise` 给地形（已有种子与单测锁），`ValueNoise3` 给天体外观（子项目调参时用的就是它）。若哪天真要合并，必须重跑地形确定性用例，不能静默替换 |
| 2 | 阶段 B 的顶点/贴图预算 | 子项目是离线渲染，不为一体机让步。接 `SphereProxy` / `GasGiantSurfacePainter` 时按 KB C67 在模拟器量一次，再决定贴图尺寸与顶点数 |
| 3 | 阶段 D 的两套轨道来源 | 必须让 `SystemSkyFromCruise` 与 `SolarSystemCatalog` 共用一个换算入口（ADR-0021 §5 第 2 条），不允许各算一遍 |
