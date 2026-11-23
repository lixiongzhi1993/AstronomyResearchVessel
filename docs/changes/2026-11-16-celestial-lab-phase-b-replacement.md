# 修改报告：阶段 B —— 用 celestial 公式**直接替换**旧的天体外观生成

- 日期：2026-11-16
- 触发：用户明确要求（"子项目集成，是直接替换当前项目的天体生成（天体表面世界生成），
  不需要保留当前项目的旧天体生成"）
- 影响面：需求 · 设计 · 代码（`surface/`、`celestial/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 阶段 B 的写法容易被读成"新增一套配方，与旧管线共存 / 可切换" | **直接替换**：旧外观生成整段删除，不留开关、不留回退路径 | 用户 2026-11-16 原话 |
| 2 | 设计变更 | 气巨外观 = `BASE_COLOR` × 纬度 sin 条带 × 自研 fBm 涡旋 + 多层带限云层 | 气巨外观 = `PlanetSurfaceShader` 的 `GAS` 分支（`PlanetAppearance` 色板 / 带频 / 湍流 / 涡旋） | ADR-0021 §2 第 3 条 |
| 3 | 设计变更 | 岩质色带 = `SurfaceColorizer` 的 5 个 `BIOME_*` 常量 + 固定阈值（-0.35 / -0.10 / 0.30 / 0.62） | 岩质色带 = `PlanetAppearance.palette` + `seaLevel` 的等分色带插值；无大气天体跳过水体段 | 同上 |
| 4 | 设计变更 | T1 条带壳顶点色复用 `bandBrightness` / `baseColor` | T1 条带壳直接调 `PlanetSurfaceShader`（`detailFrequencyScale = 1.0`） | 同上 |
| 5 | 新增契约 | — | `surface/PlanetAppearanceSource.kt`：天体 → 外观配方的**唯一映射点**（类型映射 + 双精度/单精度转换） | 单一来源原则 |
| 6 | 新增契约 | — | `celestial.shading.PlanetSurfaceShader.sampleInto` + `celestial.color.MutableLinearColor` + `SurfaceScratch`：零分配入口 | 实测气巨 1.1 MB/帧 → 38 KB/帧，见 §4 |
| 7 | 新增契约 | — | `PlanetSurfaceShader.sample` 增加 `detailFrequencyScale` 参数（默认 1.0 = 子项目参考出图） | 近景平涂（旧实测 R 通道 0 级差） |

## 2. 每条变更的展开

### 2.1 直接替换，不保留旧管线

- **原来的设计**：ADR-0021 §2 只写了"渲染侧在适配层加一个'读 `celestial` 配方'的分支"
  （[`docs/architecture/ADR-0021-celestial-lab-integration.md`](../architecture/ADR-0021-celestial-lab-integration.md) 原文），
  读起来像"两套共存、按开关选"。阶段 A 期间 `GasGiantSurfacePainter` 与
  `SurfaceColorizer` 的旧常量都还在。
- **新的设计**：旧外观生成**删掉**，不是默认关闭。
  - 删除：`GasGiantSurfacePainter` 的 `BASE_COLOR` / `BASE_COLOR_AIRLESS` / `bandBrightness` /
    `baseColor` / `SWIRL_FREQUENCY` / `MAX_OCTAVES` / `TEXELS_PER_FEATURE` / `SWIRL_AMPLITUDE` /
    `CLOUD_FEATURE_WIDTH_M` / `MAX_CLOUD_OCTAVES` / `CLOUD_AMPLITUDE` / `cloudBrightness` /
    `cloudFrequency`，以及根据它写的那套测试；
  - 删除：`SurfaceColorizer` 的 `BIOME_WATER` / `BIOME_PLAIN` / `BIOME_ROCK` / `BIOME_SNOW` /
    `BIOME_BASALT` / `copyInto` / `lerpInto`；
  - 删除：`SphereProxy.bandBrightness` 依赖的纬度 sin 条带与固定基色、`bandCount` 参数。
- **为什么改**：两套管线同存必然漂移（2026-11-03 已经踩过"远处条带、近处条纹"）；
  并且"默认不走"的分支没人维护，等于持续的负资产。
- **影响**：`GasGiantSurfacePainter` 的构造参数少了 `seed` / `bandCount`（种子改由
  `BodyScale.seed` 决定）；`SurfaceColorizer.biomeColor*` 多一个 `appearance` 参数；
  `SphereProxy.buildBandedShell` / `bandedShellColorAt` 少了 `bandCount`。
- **没覆盖的**：`celestial` 自带的 `ROCKY` 分支（自己算高程）**没有**接管地形上色，
  因为它的高程与 `TerrainHeightField` 的几何不一致（会画出"山上是海色"）。
  要等阶段 E（`descent/` 的高程场）统一之后再切。
  同理 `NearSurfaceDetail`（MIT 移植的近景 albedo 细节，纹素 < 1 m 才生效）保留：
  它是纹理级细节，不是"天体长什么样"的配方；阶段 E 统一高程时一并评估去留。

### 2.2 岩质色带改读 `PlanetAppearance.palette`

- **原来的设计**（旧 `SurfaceColorizer.biomeColorInto`）：固定 5 段常量 + 固定阈值，
  与天体类型无关；只有"有无大气"一个分支。
- **新的设计**：
  - `h01 = (h/amp + 1) / 2`；`h01 < seaLevel` → 色板第 0→1 段插值（深海 → 浅海）；
  - `h01 ≥ seaLevel` → **色板第 2 段起**到末段等分插值（低地 → 高地 → 峰顶）；
  - 第 1 段只给水域用：它在类地色板里是"浅海"、在荒漠色板里是"浅盆"，
    陆地从第 1 段起会让**站在地面上的画面上半是海蓝色**
    （2026-11-16 离线预览实测：5 m 视场整片 RGB(12..19, 50..68, 82..110)）。
- **为什么改**：色板只能有一个来源，否则"同一颗星在 T1 / T2 / 地形块三处颜色不同"。
- **影响**：`TerrainSurfacePainter`、`TerrainChunkMesh`、`SphereProxy.vertexColorAt` 传
  `appearance`；`biomeColor*` 不再收 `hasAtmosphere`（色带与大气无关，大气只影响光照）。
- **没覆盖的**：无大气的岩质天体统一用 `DESERT` 色板（棕色系），没有"月海灰"独立预设；
  需要的话在 `celestial` 加预设，而不是在父项目加常量。

### 2.3 气巨细节频率按纹素放大

- **原来的设计**：多层带限 fBm（3,000 km 粗层细分到 366 m），按纹素地距决定层数。
- **新的设计**：保留"近景要有结构"这个**目标**，但实现改成
  `PlanetSurfaceShader.sample(detailFrequencyScale = 3,000 km / (4 × 纹素地距))`，
  夹在 `[1, 16384]`。公式仍是 celestial 那一份，只放大细节噪声的采样坐标。
- **为什么改**：`celestial` 的参考出图看的是整颗球；直接贴到 12 km 视场会平涂
  （旧实现离线预览实测 R 通道 0 级差）。放大采样坐标是**同一个公式的尺度适配**，
  不是第二套配色。
- **影响**：`PlanetSurfaceShader` 三个分支各多一个 `detailFrequencyScale` 参数（默认 1.0）；
  `ValueNoise3` 增加 `warpInto`（零分配），`warp` 转发到它。
- **没覆盖的**：`detailFrequencyScale` 是父项目侧扩展，**尚未上推回子项目**；
  上推前两边 `sample` 在默认参数下逐位一致，上推后应删除本报告的这条差异说明。

### 2.4 零分配着色入口

- **原来的设计**：`PlanetSurfaceShader.sample` 返回 `SurfaceSample`（含 `LinearColor`）。
- **新的设计**：新增 `sampleInto(..., scratch)`，公式与 `sample` 共用同一份实现
  （`sample` 内部就是建一个 `SurfaceScratch` 再转发）。
- **为什么改**：实测气巨 T2 一帧 7,552 纹素、每纹素分配约 150 B ⇒ **1,125,731 B/帧**，
  超过 `SurfaceViewAllocationTest` 的 65,536 B 预算 17 倍。改走 `sampleInto` 后回到 38,252 B/帧
  （与岩质同级）。
- **影响**：`GasGiantSurfacePainter` 持有 `SurfaceScratch` 与 `MutableLinearColor`；
  `MutableLinearColor.mixToward` 取代 `LinearColor.mix` 的链式调用（数值定义与钳位一致）。
- **没覆盖的**：`SphereProxy` 建网格时仍用 `sample`（每顶点一次分配，建一次网格，不在帧循环里）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`ADR-0021`](../architecture/ADR-0021-celestial-lab-integration.md) | 状态改为阶段 B 已落地；§2 增加第 3 条"直接替换"；新增"阶段 B 的替换范围"表；阶段 B 行改写 |
| [`design/landing-and-terrain.md`](../design/landing-and-terrain.md) | §5.5 配色式标注色板来源；§10.1 条带壳改为调 celestial；§10.2 着色器与分配数字更新 |
| [`design/landing-next-implementation-plan.md`](../design/landing-next-implementation-plan.md) | L0 行去掉 `bandBrightness` |
| 本报告 + [`docs/changes/README.md`](README.md) | 新增一行索引 |

历史文档（`docs/changes/2026-11-03-*`、`docs/handover/handoff-2026-11-03.md`、ADR-0013）
提到 `bandBrightness` 的部分**保留原样**：它们记录的是当时的事实。

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | 2,140 个用例全绿（含新增的接线锁 / 近景锁 / 零分配锁） | JVM 已验证 |
| `SurfaceViewAllocationTest` | 气巨 1,125,731 B/帧 → 38,252 B/帧（预算 65,536 B） | JVM 已验证 |
| `GasGiantSurfacePainterTest.远处颜色完全来自 celestial 气巨配方` | 粗纹素下逐通道等于 `PlanetSurfaceShader.sample(GAS)` + Lambert（1e-6） | JVM 已验证 |
| `SurfaceViewPreviewTest` 生成的 `artifacts/t2/gas-giant-*.png` / `terrestrial-*.png` | 气巨 R 通道 86..225（不再是平涂），红通道标准差 2 Mm 34.2 → 20 km 37.7（越近结构越多）；岩质各高度仍有级差 | JVM 已验证（图片） |
| `SurfaceViewPreviewTest.单帧光栅化成本` | 单独跑 37.2 ms；全量并行时曾测到 66.5 ms（同一断言上限 50 ms）—— 环境抖动，不是本次改动引起（本次在岩质路径上只换了取色） | JVM 已验证（有抖动） |
| 模拟器实机截图 | **本轮未取**（等下一轮在模拟器上做三档截图 A/B） | 未验证 |

## 5. 未决问题

1. **冰巨没有独立色板**：`ICE_GIANT` 目前映射到 `GAS_GIANT` 预设（与 `PlanetLanding` 的
   `GAS_GIANT` 表面类别一致）。要不要给冰巨单独预设（偏蓝）需要在 `celestial` 侧加，
   本报告不擅自在父项目加常量。
2. **`ROCKY` 分支何时接管地形上色**：取决于阶段 E 的高程场统一。
3. **`detailFrequencyScale` 上推子项目**：上推后本报告的 §2.3 差异说明应删除。
