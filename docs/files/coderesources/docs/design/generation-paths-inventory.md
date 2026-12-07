# 天体外观 / 天体表面世界：生成路径清单

- 建档：2026-11-28
- 用途：给"这个天体 / 这块地表现在由谁画"一个**唯一索引**。新增路径、换路径、删路径都先改这张表。
- 档位：`模拟器已验证` 只标在**有日志或截图证据**的行上；其余一律不标。
- 相关：[`../glossary.md`](../glossary.md)（名词口径）、[`tellux-reference-analysis.md`](tellux-reference-analysis.md)（对标调研）、
  [`tiled-terrain-path.md`](tiled-terrain-path.md)（本轮新方案）、
  [`tellux-visual-alignment.md`](tellux-visual-alignment.md)（参数与对齐判据）

---

## 0. 先把三个词分开（混用会导致"路径"越记越乱）

| 词 | 是什么 | 由谁决定 | 例子 |
| --- | --- | --- | --- |
| **分带**（band） | 玩家现在"离天体多远"的产品分档 | 张角 `θ_phys` 与离地高度（`SurfaceBandSelector`，带回滞） | `T0_IMPOSTOR` / `T1_SPHERE_PROXY` / `T2_SHELL_BAND` / `T3_TERRAIN` / `T4_TOUCHDOWN` |
| **路径**（path） | 这一带（或这一类天体）的内容**由谁生产** | 组合根 + 天体类型 + 能力闸门 | 圆面图集、球面代理、窗面着色器、环带地形、瓦片流地形 |
| **载体**（carrier） | 画在什么几何上 | 路径内部 | 公告板四边形、窗面矩形、单位球、立方球分块、整球穹顶 |

三条硬关系：

1. **一带可以有多条路径**：`T3_TERRAIN` 现在只有环带地形，本轮要加瓦片流地形，二者互斥可选。
2. **一条路径可以跨带**：窗面着色器同时服务 `T2` 与 `T3` 的恒星/气巨（`SurfaceCarrier.WINDOW_QUAD`）与 `T0/T1` 的圆面（`SKY_DISC`）。
3. **分带永远不因为路径而变**：换路径不改 `SurfaceBand`，只改这一带里画什么 —— 这是"路径可实验、分带不能乱"的前提。

> **不要**给路径编 `T5` / `T6`：`T0–T4` 已经是分带编号，再拿 T 编号给路径会让
> "T3 里的 T5 路径"这种句子没法读。本文路径一律用 `APP-` / `SURF-` 前缀。

---

## 1. 天体外观生成路径（`APP-`）

"外观"= 玩家在**窗外 / 圆面上**看到的这颗天体长什么样。它不承担碰撞、不承担地表细节。

### 1.1 总表

| id | 路径 | 载体 | 服务的分带 | 服务的天体类型 | 代码入口 | 档位 |
| --- | --- | --- | --- | --- | --- | --- |
| `APP-1` | **圆面图集贴片** | 公告板四边形（一次 draw call） | `T0` | 岩质 / 气巨 / 冰巨 / 荒漠 / 冰质 / 真实地球 | `universe/BodyImpostorTexture` + `BodyImpostorMesh` + `BodyDiscSkinRules` | 模拟器已验证（KB C20 / BUG-0149） |
| `APP-2` | **球面代理顶点色** | 单位球（缩放成正球） | `T1` | 同上 | `surface/SphereProxy` + `SphereProxyAdapter` + `SurfaceColorizer` | 模拟器已验证 |
| `APP-2b` | **真实地球皮肤**（`APP-2` 的换皮分支） | 同上 | `T1`（以及 `T2/T3` 的底色源） | 只有地球 | `skin/EarthSkin` + `surface/EarthSkinSurfacePainter` | 未验证（皮肤数据已接入，观感未 A/B） |
| `APP-3` | **窗面着色器**（逐像素现画） | `WINDOW_QUAD`（窗外 1 m 的窗面）/ `SKY_DISC`（天球圆面，预留） | `T2`（窗面）；`T0/T1` 的圆面载体预留 | 岩质 / 气巨 / 冰巨 | `celestial/PlanetSurfaceShader` + `surface/adapter/PlanetSurfaceShaderSurface`（`planetSurface.glsl` / Lite，42 端口） | 模拟器已验证（端口与读数；部分形态未取画面） |
| `APP-3c` | **CPU 光栅窗面**（`APP-3` 的退路） | 同上（贴一张位图） | `T2` | 同上 | `surface/SurfaceView`（`SurfaceViewImage`）+ `PlanetSurfaceView`（`SurfaceViewPainter`）+ `adapter/SurfaceViewAdapter` | 模拟器已验证（火星走这条，见 `AtmosphereProfile` 头注） |
| `APP-4` | **恒星表面烘盘** | 圆面贴图 | `T0/T1` | 恒星 | `star/StarSurfaceDisc` + `StarSurfaceBakeJob` + `StarPhotosphere` | 模拟器已验证（V7 太阳盘） |
| `APP-4b` | **光球表面着色**（近距） | 窗面四边形 | `T2` | 恒星 | `star/PhotosphereSurfacePainter` | 未验证（逐纹素 `μ` 已实现） |
| `APP-5` | **黑洞透镜成像** | 烘好的贴图 / 圆面 | `T0/T1`（上限 `LOW`） | 黑洞 | `blackhole/BlackHoleImage` + `SchwarzschildLens` + `BlackHoleLensBakeJob` | 未验证（算法为两版共用定义） |
| `APP-6` | **致密星结构**（本体 + 两极射流） | 圆面 + 射流网格 | `T0/T1` | 中子星 / 白矮星 / 脉冲星 | `compact/CompactStructure` + `star/JetMesh` + `AccretionRing` | 未验证（结构尺度纯函数已落地） |
| `APP-7` | **星系模型 / 贴片 / 点云** | 低模底盘 + 粒子 + 贴片 | `T0`–`LOW` | 星系 / 星系团 | `galaxy/GalaxyModel` / `GalaxyPlate` / `VoidGalaxyMesh` / `GalaxyDiskShader` | 模拟器已验证（KB C67 / C69） |
| `APP-8` | **深空图集光斑** | 共享图集格公告板 | `BLOB` 级（< 0.5°） | 星系 / 星云 / 星团 | `universe/DeepSkyAppearance` + `DeepSkyAtlas` + `DeepSkyMesh` | 未验证（形态规则已落地） |
| `APP-9` | **行星环** | 粒子分档（`ParticleLod`） | 各带（跟着行星本体） | 有环天体 | `celestial/ring/RingDistribution` + `RingOptics` + `RingParticles` | 未验证 |

### 1.2 逐条要点（只写"选它 / 不选它"的判断依据）

**`APP-1` 圆面图集贴片**

- 输入：`SkyBody`（含角径、相位）+ `BodyDiscSkin`（图集槽）。
- 槽位判定唯一入口 `BodyDiscSkinRules.of`：真实地球 → `EARTH`；气巨 / 冰巨按类型；矮行星按**平衡温度**分冰质 / 荒漠；岩质按气候档。
- 上限 **12°**：超过 12° 四边形的直边一眼可见（`SphereProxy` 头注）。
- **不适用**：恒星（走 `APP-4`）、黑洞（`APP-5`）、星系（`APP-7/8`）。

**`APP-2` 球面代理顶点色**

- 单位球 + 缩放，只保**角径与相位**，不保真实半径。
- 底色来自 `SurfaceColorizer`（程序化）或 `EarthSkin`（真实反照率）。
- 上限 **60°**：再大就该由 `T2` 接手（`CelestialDepthCompression` 实测 27.7° 后角径开始回收）。
- **已知缺口**：顶点间距约 4.3°，采不到山脉层（`TerrainSurfacePainter` 头注）。

**`APP-3` 窗面着色器**

- 同一份 `planetSurface.glsl` 的两个载体：`WINDOW_QUAD`（T2 曲壳带）与 `SKY_DISC`（T0/T1 的外部观察圆面，预留）。两者的着色器与**42 个端口完全相同**，所以同一颗天体在圆面与窗面上是同一套公式。
- **`T3` 地形不复用这套端口**：它走另一份 `terrainChunk.glsl`（30+ 个自己的端口）。改 T2 的公式不会自动改 T3 —— 这是"舷窗内外不一致"的已知来源之一。
- 端口表里有 ~30 个 `Default_*`，每加一个都要同步 USDA（构建回合成本高，见 `gpu-dual-path.mdc`）。
- **`APP-3c` 是它的退路**：CPU 光栅逐纹素出位图再上传；火星在模拟器走这条（地貌闸门）。
- **口径债**：两份 GLSL 与 Kotlin 的云 / 天空参数尚未全量镜像（2026-11-28 交接已记）。

**`APP-4` / `APP-4b` 恒星**

- T0/T1 用**烘盘**：顶点网格分辨率决定"看得到几颗米粒"，米粒级细节只能靠贴图（`StarSurfaceDisc` 头注已写）。
- T2 用**逐纹素**：`μ = dot(法线, 指向眼睛)` 逐像素精确，走到侧面也正确。
- 太阳盘角径三带统一由 `universe/SunAngularSize` 给（物理值，`asin(R/d)`）。

**`APP-5` / `APP-6` 黑洞与致密星**

- 两者都**不受 T2/T3 地形支持**（`typeCeiling = LOW`，`render-target-tiers-and-leg-pacing.md` §4.1）。
- 黑洞的算法定义在 `BlackHoleImage`，烘焙与将来 GPU 片元必须逐句对应（两版路径，`gpu-dual-path.mdc`）。
- 致密星的可辨识结构是**射流**而不是光球半径（`CompactStructure` 头注），所以构图尺度另给。

**`APP-7` / `APP-8` 星系与深空**

- `APP-7` 是"能飞进去"的星系（低模底盘 + 粒子 + 贴片三档）；`APP-8` 是"只能看"的深空天体（图集光斑）。
- 同一颗星系在不同距离**可能同时命中两条路径**：远景走 `APP-8` 光斑，近景走 `APP-7` 模型 —— 交接判据见 `render-target-tiers-and-leg-pacing.md` §4。

**`APP-9` 行星环**

- 按**投影半径**分档（`ParticleLod`），不是按相机距离 —— 同一帧里近处是陨石模型、远处是一粒光点。
- 光学（`RingOptics`）与分布（`RingDistribution`）是纯函数，与载体无关。

### 1.3 天体类型 × 路径矩阵

| 天体类型 | `APP-1` | `APP-2` | `APP-3` | `APP-4` | `APP-5` | `APP-6` | `APP-7` | `APP-8` | `APP-9` |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 岩质行星 / 卫星 | ✅ | ✅ | ✅ | — | — | — | — | — | ✅ |
| 气巨 / 冰巨 | ✅ | ✅ | ✅ | — | — | — | — | — | ✅ |
| 恒星 | — | — | ✅（近距） | ✅ | — | — | — | — | — |
| 黑洞 | — | — | — | — | ✅ | — | — | — | ✅ |
| 中子星 / 白矮星 | — | — | — | — | — | ✅ | — | — | ✅ |
| 星系 | — | — | — | — | — | — | ✅ | ✅ | — |
| 星云 / 星团（不可达） | — | — | — | — | — | — | — | ✅ | — |

> 表中"✅"= 该类型**可以**走这条路径；具体走哪条由 `render-target-tiers-and-leg-pacing.md` §4.1 的
> `min(tierFromAngle, typeCeiling, roleCeiling, budgetCeiling)` 决定，**不由天体类型直接决定**。

---

## 2. 天体表面世界生成路径（`SURF-`）

"表面世界"= 玩家**站在这颗天体上**（或贴着它飞）时看到的一切。

### 2.1 先澄清：T0–T4 是分带，不是路径

| 分带 | 判据 | 有没有真地形 | 有没有碰撞 |
| --- | --- | --- | --- |
| `T0_IMPOSTOR` | `θ < 12°` | ❌ | ❌ |
| `T1_SPHERE_PROXY` | `12° ≤ θ < 60°` | ❌ | ❌ |
| `T2_SHELL_BAND` | `60° ≤ θ < 85°` | ❌（有 3D 地形块贴片） | ❌ |
| `T3_TERRAIN` | `θ ≥ 85°` | ✅ | ✅ |
| `T4_TOUCHDOWN` | `h ≤ 5 m` | ✅ | ✅ |

`T3` / `T4` 内部现在有**两条**路径：环带地形（`SURF-2`，默认保留作对照）与瓦片流地表世界（`SURF-12`，**当前默认**）。
`T2` 内部只有一条（曲壳带）。

### 2.2 总表

| id | 路径 | 服务的分带 | 服务的天体类型 | 代码入口 | 档位 |
| --- | --- | --- | --- | --- | --- |
| `SURF-1` | **曲壳带**（低频球壳 + 3D 地形块贴片） | `T2` | 岩质 / 冰质 / 气巨 / 恒星 | `tablet/surface/SurfaceBandAssembly` + `surface/SurfaceQuadCoverage` + `SurfaceViewPainter` | 模拟器已验证 |
| `SURF-2` | **环带地形**（4 环 × 3×3 = 36 块） | `T3/T4` | 岩质 / 冰质 | `surface/TerrainStreamer` + `TerrainLodPolicy` + `adapter/TerrainMeshPool` + `TerrainChunkMesh` | 模拟器已验证 |
| `SURF-3` | **地形材质**（片元着色器，30+ 端口） | `T3/T4` | 岩质 / 冰质 | `adapter/TerrainMeshPool` 的 `ShaderGraphMaterial` 分支 | 模拟器已验证（端口生效） |
| `SURF-3b` | **地形材质退路**（顶点色 `UnlitMaterial`） | `T3/T4` | 同上 | 同上（bundle 未就绪时逐槽降级） | 未验证 |
| `SURF-4` | **气巨流体层顶**（光谱海 + 全云天空 + 云团 + 天气演化） | `T2` | 气巨 / 冰巨 | `surface/GasGiantSurfacePainter` + `atmosphere/GasGiantSeaSkin` + `atmosphere/GasGiantWeather` | 模拟器已验证（CPU 光栅 100 m；2026-11-23 / 11-30）；GPU 档 `未验证` |
| `SURF-5` | **恒星光球表面** | `T2` | 恒星 | `star/PhotosphereSurfacePainter` | 未验证 |
| `SURF-6` | **大气穹顶**（逐通道份额，`ADD`） | `T3` | 有大气天体 | `adapter/AtmosphereDomeMesh` + `AtmosphereSky` | 模拟器已验证（V3 逐通道） |
| `SURF-7` | **空气透视层**（云前面的空气） | `T3` | 有大气天体 | `adapter/AirDomeMesh` + `AerialPerspective` | 模拟器已验证（恒等 A/B 均差 0.008） |
| `SURF-8` | **云穹顶**（CPU 体积步进烘进顶点色；**现降级为兜底**） | `T3` | 有大气天体 | `surface/adapter/CloudDomeMesh` + `CloudDomeShading` | 模拟器已验证（通道与幅度） |
| `SURF-8b` | **云团粒子** | `T3` | 同上 | `adapter/CloudPuffMesh` + `CloudField` | 模拟器已验证（顶点数 / 开方差） |
| `SURF-9` | **近景细节**（albedo 噪声 + 毫米档深度契约） | `T3/T4` | 岩质 / 冰质 | `surface/NearSurfaceDetail` + `MillimeterTier` | 未验证（毫米档为口径，不是画面） |
| `SURF-10` | **地平线阴影**（烘焙地平线图） | `T3` | 岩质 / 冰质 | `surface/HorizonGrid` + `HorizonMap` + `BakedHorizonShadowSource` | 未验证 |
| `SURF-11` | **地表世界装配**（世界平移、天空层半径、遮罩、出舱） | `T3/T4` | 全部可降落天体 | `adapter/SurfaceWorldRig` + `content/SurfaceStage` | 模拟器已验证（部分） |
| `SURF-12` | **瓦片流地表世界**（立方球四叉树 + 屏幕空间误差 + 父级兜底） | `T3` | 有大气岩质 / 冰质 | `surface/tiled/TiledTerrainPlanner` + `TileBudget` + `TileResidency` + `adapter/TerrainSurfaceRig`（组合根 `TerrainPath.TILED`，**默认**） | 模拟器已验证（覆盖 0.98–1.00 × 几何地平；**`ε` 未达 1 px、真机未验证**） |
| `SURF-13` | **云光栅步进**（GPU 逐像素 16/12/4 步 + IGN 抖动，`cloud gpu on` 默认） | `T3` | 有大气天体 | `surface/adapter/CloudDomeMesh` 的 `ShaderGraphMaterial` 分支 + `CloudDomeGpuSteps` + `cloudDome.glsl`（`SURF-8` 烘焙穹顶=兜底） | 模拟器已验证（通道 / 面积 / 光照；**真机帧预算未验证**） |

### 2.3 逐条要点

**`SURF-1` 曲壳带（T2）**

- 窗外 1 m 的四边形，内容按命中点调色（`TerrainSurfacePainter` / `GasGiantSurfacePainter` / `PhotosphereSurfacePainter` 三选一）。
- 纹素地距可到几十米 ⇒ 山脉与山脊层放回来；`T1` 的 4.3° 顶点间距只能取大陆层。
- **不是真几何**：没有碰撞、没有视差，不能出舱。

**`SURF-2` 环带地形（T3/T4）**

- 键：`TerrainChunkKey(bodySeed, face, level, x, y)` —— **已经是立方球四叉树键**（6 面，`level 0..23`，level 0 = 整个面）。
- 调度：以脚下为中心取 4 环，每环 3×3，向外每环粗 2 级（块边长 ×4）。
- 级别由半径反算：`块边长 = R·(π/2)/2^level`，所以同一张级别表对所有天体成立。
- 网格：24×24 格（625 顶点 / 1152 三角形），不同级相邻加**裙边**（边界下拉 `0.05 × 块边长`）。
- **实测覆盖半径只有 1948 m**（5 m 眼高），而真实地平距是 **11.6 km** ⇒ 地平线附近的地面靠雾吃掉（`TerrainLodPolicy` 头注）。
- 槽位 36（4 环 × 9）；`create` 均 30.1 ms / 最坏 40.3 ms、含上传 90 ms/槽 ⇒ 24 槽合计 2167.6 ms。
- 每帧预算：最多 2 次建、1 次上传、新建 8 块/秒（令牌桶 + 2 s 突发）。

**`SURF-3` / `SURF-3b` 地形材质**

- 片元路径：每槽各 load 一份 `ShaderGraphMaterial`，30+ 端口（太阳方向、锚点、视距、色板 5 档、海平面、振幅、细节基频……）。
- 顶点色路径：共享一份 `UnlitMaterial`，光照烘在顶点色里。
- **同一帧内可以两条路径并存**（槽位不够时部分槽降级），所以颜色会不一致 —— 这是已知缺陷面。

**`SURF-4` 气巨流体层顶**

- 口径：**液面 + 全云 + 云团 + 时间演化**（不是"超临界流体无液面"，也不是"云顶悬停"）。
- 纯函数配方在 `GasGiantSeaSkin`，本类只做换基与调用。

**`SURF-6` / `SURF-7` / `SURF-8` 天空三件套**

- 穹顶（`ADD`，逐通道份额）× 空气透视（`TRANSPARENT`，恒等性质）× 云（`TRANSPARENT`，烘焙顶点色）。
- 三者的半径都由 `SurfaceSkyDistance` 统一给（`clamp(1.5 × 地形视距, 10 m, 40 km)`，T3 实测 2748.7 m）；空气透视层的**半径份额固定 0.25**，插在"云团粒子"与"地形"之间 —— 这是它与云层的耦合口径，不是可调风格。
- 空气层有一条**恒等性质**：`天空·(1−α)+天空·α = 天空`，所以"白昼晴空"逐像素不变，A/B 才有意义（实测均差 0.008）。

**`SURF-9` 近景细节**

- `NearSurfaceDetail` **只改 albedo，不改高度场**（高度进碰撞与地平线，改它会破坏 `|h| ≤ amp` 上界）。
- 毫米档是**深度契约**（"前后差 1 mm 的两层不闪"），不是"看得见 1 mm 起伏"。

**`SURF-10` 地平线阴影**

- 重烘判据与栅格行列 → 世界方向映射是纯函数（`HorizonGrid`），可 JVM 测。
- 烘焙本身要 `Bitmap` / `TextureResource`，在适配层。

**`SURF-12` 瓦片流地表世界（已实现，默认）**

- 换的是**调度**：脚下 4 环 3×3 → 立方球四叉树按**屏幕空间误差**细化，`ε_target` 目标 1 px。
- 数据源仍是自己的程序化高度场（不接 Cesium / 天地图 / 影像服务；见对齐规格 §4.6 的授权结论）。
- 材质沿用 `SURF-3`（片元程序化 + 单张全局细节贴图 + 解析法线），M1 带宽限制已实现（`min(|dFdx|,|dFdy|)`，
  不是 `fwidth`）；M2 曲率 AO 挂起（贴地起伏太小 + 裙边假曲率）。
- 关键不变式：父级兜底（子块未就绪时父块不撤），细化过程中**不出现空洞**。
- 实测：5 m 眼高 `叶=63 覆盖=7822m 地平=7982m ε=23.9…135.9px 失衡=45 兜底=0`；1.65 m 眼高覆盖 = 地平。
- 详见 [`tiled-terrain-path.md`](tiled-terrain-path.md)、经验总结 [`tellux-surface-path-lessons.md`](tellux-surface-path-lessons.md)。

**`SURF-13` 云光栅步进（已实现，默认 on）**

- 换的是**载体**：128×96 顶点烘焙（方位 2.8°、仰角近地平 0.45° / 12° 以上 3.6°，云边是直线段）→ GPU 逐像素 16/12/4 步（步数由 `CloudDomeGpuSteps` 单一来源，调试档 9/10/11 可分层关闭）。
- 形态/光照参数按 tellux 对齐后**按本项目实测重标**（覆盖度、`C¹` 高光肩部、太阳方向透过率），不照抄常数。
- `SURF-8` 保留为 bundle 未就绪 / 真机性能不过门时的兜底；`SURF-8b` 粒子保留（近场体积感）。
- 详见 [`tellux-visual-alignment.md`](tellux-visual-alignment.md)。

---

## 3. 路径选择发生在哪（组合根，唯一装配处）

| 位置 | 决定什么 |
| --- | --- |
| `tablet/surface/SurfaceBandAssembly` | `T2` 走哪个 painter（岩质 / 气巨 / 恒星），以及云 / 空气 / 穹顶几何的建件 |
| `surface/adapter/SurfaceWorldRig` | `T3` 的三件套装配、世界平移、天空层半径、遮罩 |
| `surface/PlanetSurfaceView` | `T1` 与 `T2` 的色板同源（"同一颗星不换脸"） |
| `content/SurfaceStage` | 整条地表 Stage 的入口（`Full` 沉浸度） |
| `universe/RenderTierPump` | 外观层的档位推进（`min(tierFromAngle, typeCeiling, roleCeiling, budgetCeiling)`） |

**规矩**：新增一条路径 = 新增模块 + 在**以上某一处**加一行选择，不在渲染循环里散落 `if`。

---

## 4. 从这张表看出来的缺口（按本项目三条原则排）

| # | 缺口 | 现有路径 | 影响 | 归属 |
| --- | --- | --- | --- | --- |
| 1 | `T3` 地形只覆盖 1948 m，地平线（11.6 km）以外没有地面 | `SURF-2` 环带 | **原则 2**：地平线附近有可见接缝（环带路径仍靠雾盖） | **已实现**：`SURF-12`（覆盖 0.98–1.00 × 几何地平） |
| 2 | 细化只发生在**脚下 3×3 环**里，不看视向 | `SURF-2` 环带 | **原则 2**：平视时远处粗、低头时脚边细，细化与"看得清"不对齐 | **已实现**：`SURF-12`（四叉树按 ε + 视锥） |
| 3 | 没有瓦片缓存 / 父级兜底，槽位一满就 `DEGRADED` 冻结最外环 | `SURF-2` 环带 | **原则 2**：快速移动时最外环突然停更 | **已实现**：`SURF-12`（`TileResidency` 父级兜底） |
| 4 | 云背光面发黑（无多次散射） | `SURF-8` | 原则 2 | 方案已定：`SURF-13`（3 阶多散射） |
| 5 | 云与大气按**单一深度**耦合 | `SURF-7` + `SURF-8` | 原则 2 | 方案已定：`SURF-13` 步进内累计 |
| 6 | `T2` 与 `T3` 的云 / 天空参数未全量镜像 | `SURF-1` vs `SURF-6/8` | 原则 2（舷窗内外不一致） | 待办 |
| 7 | 气巨 / 恒星表面只有 `T2` 一条路径，没有 `T3` 真几何 | `SURF-4/5` | 原则 1（气巨**流体层顶**目前是伪高度场） | 设计已定（可接受） |

---

## 5. 维护约定

1. 新增路径：在上表加一行，写清**服务的天体类型**与**不服务的类型**（"谁能走"比"能干什么"更容易漏）。
2. 删路径：不要删行，标 `已废弃（日期 / 原因）`。删掉的行会让旧文档里的引用变成悬空。
3. 路径改名：在 `../glossary.md` 补「旧名 → 新名」，本文同步。
4. 改了某条路径的**判据**（阈值、覆盖半径、槽位数），必须同时改本文该行的数字与出处 —— 数字散落在两处必然漂移。
