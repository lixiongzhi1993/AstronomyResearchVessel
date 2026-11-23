# 修改报告：地形**生成途径**可插拔（新增真实高程途径）

- 日期：2026-11-20
- 触发：负责人需求 + 明确的范围约束
- 影响面：设计 · 代码（`surface` / `skin` / `universe` / `tablet` · `debug`）

## 0. 触发与范围约束（原话）

> 「研究如何根据天体表面贴图生成真实地形……需要确保降落后地形边界与太空中看到的近似，
> 因此需要研究天体表面贴图随飞船靠近逐级生成真实地形」

以及紧随其后的修正：

> 「注意，本条需求**不是**让你将天体地形生成全部推倒重来，而是**增加一条根据天体表面贴图
> 做地形生成的新增途径**。后续需要多条生成途径效果做交叉对比，甚至混合使用。」

`dem_scope` 选择 **`base`**：DEM 当基座 + 噪声当细节，振幅要扩到 ±11 km，
碰撞与地平线都得重测。

本轮据此只做**"加一条途径"**这件事，不改 §5.2 的程序化公式、不改 T2 着色器里的高度算法、
不删任何既有路径。

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增扩展点 | `TerrainHeightField` 内部直接 `new SurfaceTerrain(seed)`，形状来源写死 | 形状来源改为注入的 `TerrainRelief`；默认值 `ProceduralTerrainRelief(seed)`（行为不变） | 负责人「增加一条新增途径」 |
| 2 | 新增途径 | 无 | `ElevationDemTerrainRelief`：`EarthSkin` 高程当基座 + 程序化补 `< 30 km` 细节 | `dem_scope = base` |
| 3 | 新增途径 | 无 | `BlendedTerrainRelief`：多条途径按权重线性叠加（`blend:60:40`） | 「甚至混合使用」 |
| 4 | 新约定 | 振幅固定由 `forBody(baseAmplitudeM)` 决定 | 途径可声明 `preferredAmplitudeM`（真实高程 = 11.5 km） | 珠峰 8.8 km 装不进 6 km |
| 5 | 新约定 | 海平面 = `PlanetAppearance.seaLevel`（0.46） | 途径可覆盖（真实高程 = 0.5） | DEM 零高程就是海平面，否则沿海平原判成海 |
| 6 | 新约束 | GPU 着色器路径不看地形来源 | `usesRealElevation` 时 `supportsGpuPath` 恒 `false` | GLSL 里是程序化公式，与 DEM 对不上 |
| 7 | 新增开关 | — | `DEBUG_TERRAIN_RELIEF` + `DEBUG_TERRAIN_RELIEF_BODIES` | A/B 取证的唯一手段 |
| 8 | 新增可零分配的标量 API | `EarthSkin.elevationMetersAt(DoubleVec3)` 会建向量 | 增加 `elevationMetersAt(x, y, z)`；`uvOf` 与它共用同一个 `withUv` | 热循环不能每次都分配 |

## 2. 展开

### 2.1 为什么抽接口而不是加 if

`TerrainHeightField` 是网格（T3）、碰撞、地平线阴影、T1 顶点起伏、T2 逐纹素画色
**五条路径的共同入口**。在它里面加 `if (useDem) …` 会让"哪条途径"这个判断散到五处，
而且每加一条途径就要再改一遍 —— 正是 `modular-decoupling.mdc` 禁止的形态。

抽成接口之后：

- 加一条途径 = 加一个类 + `terrainReliefOf` 一行；
- 五条路径**不需要知道**途径的存在（`heightM` / `heightForTexelM` / `continentHeightM`
  签名与语义都没变）；
- 既有调用点全部不用改：默认参数兜底。

### 2.2 真实高程途径的形状公式

```
demMeters      = EarthSkin.elevationMetersAt(dir)                 // 米，real
detailMeters   = (h(dir, footprint) − h(dir, 30 000 m)) × 3σ      // 只剩 < 30 km 的频带
normalized     = (demMeters + detailMeters) / 11 500              // ∈ [−1, 1]
```

三个决定的理由：

| 决定 | 理由 |
| --- | --- |
| 细节项用"两个足迹相减" | `SurfaceTerrain` 会按足迹淡出细频带，相减天然只留短波，不需要给它加"频带白名单"API |
| 截止尺度 30 km | 与 `CONTINENT_FOOTPRINT_M` 同量级；再小会把 DEM 已经画出来的山再叠一遍 |
| 基准 11 500 m | 高程图的编码量程下界（`−EarthSkin.ELEVATION_MIN_M`），所以 `× amplitudeM` 之后就是真实米 |

### 2.3 海平面必须能覆盖（这一条是坑）

`TerrainHeightField` 的高度以"海平面"为零，画色方用
`height01 = (h/amp + 1) / 2` 再按 `PlanetAppearance.seaLevel` 分海陆。
程序化把水位调在 0.46（比几何零面低 0.04，即约 −240 m，为了海陆比好看）。

真实 DEM 的零高程**就是**海平面，对应 `height01 = 0.5`。如果沿用 0.46，
判定水位落在 −440 m：长江中下游、恒河平原、湄公河三角洲整片判成海洋。

所以接口增加 `seaLevel01Override`，`TerrainSurfacePainter` 与
`PlanetSurfaceRecipe` 在构造外观时用 `copy(seaLevel = override)`。
**只影响颜色分类，不影响高度数值** —— 让海平面去改高度会同时改掉碰撞与地平线。

### 2.4 GPU 路径为什么必须关

`planetSurface.glsl` 里 9 段 fBm 的高度是程序化公式（真机版还与碰撞同源）。
真实 DEM 接进来之后，T2 的 60°–贴地这一段仍在画程序化的山，T3 画真实的：
跨带时会"换一张脸"——与 [BUG-0149](../bugs/BUG-0149-t0-earth-disc-hemisphere-fixed.md)
同一类缺陷。所以 `usesRealElevation = true` 时强制走 CPU 光栅。
代价是这一段变慢（逐像素 CPU），这也是开关默认 `procedural` 的原因之一。

真正的解法是 ADR-0023 的 E1/E2（着色器采样真实贴图），本轮不做。

### 2.5 没覆盖的

- **颜色不走反照率**：T2/T3 的底色仍按 `heightRatio` 查程序化色板。
  于是"海岸线对了，山的颜色还不对"。补法已写明（§5.2.1 末段），本轮不做。
- **运行时切换**：现在只有编译期开关，A/B 要重装。加一条调试指令
  （`terrain relief <id>`）是下一轮的自然增量。
- **别的天体没有真实数据**：`DEBUG_TERRAIN_RELIEF_BODIES` 只有"地球"一项。
  火星 / 月球的高程图不在本轮范围（许可与体积都要单独核）。
- **T2 的 CPU 光栅性能未测**：地球在 60°–贴地段从 GPU 退回 CPU 之后的帧率没量。
- **DEM 峰值被平滑**：10 km/纹素下珠峰读到 4 852 m（真实 8 848 m）。要更尖的山，
  得提高高程图分辨率（2048→8192 是 16 倍内存），本轮不做。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) §5.2.1 | 新增"生成途径"小节：三条途径表、三条契约、两条配套约定、组合根唯一开关、已知缺口 |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) §5.2.2 | 新增模拟器量测：途径日志 + 三点采样与 Python 独立采样对照 |
| [`docs/changes/README.md`](README.md) | 加一行索引 |
| `surface/TerrainRelief.kt` / `surface/TerrainHeightField.kt` / `skin/EarthSkin.kt` | 契约写在代码注释里（单位、坐标系、为什么） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `TerrainReliefContractTest`（14 例） | 程序化途径 == `SurfaceTerrain` 归一化值；真实高程途径在截止足迹下只剩 DEM；细节项 < 振幅 25%；混合权重归一化；非法 `blend:` 标识降级不抛异常；`forBody` 仍受 `0.004 R` 上界 | JVM 已验证 |
| `.\gradlew.bat :app:testDebugUnitTest` 全量 | 通过 | JVM 已验证 |
| 模拟器冷启动 + `[地形途径]` 日志 | 地球 `earth-dem` / 11 500 m / 海平面 0.5 / 真实高程=true；其余 14 颗仍 `procedural` | 模拟器已验证 |
| 模拟器 `[地形采样]` vs Python 独立采样同一份 `height_2048.png` | 撒哈拉 −151（DEM 739）、太平洋 −3 681（−4 294）、珠峰 +4 852（5 550）；差值即细节项（±900 m 内） | 模拟器已验证 |
| 模拟器 `land 9 2`（地球贴地 9 m） | `地形高=-4394.1m`、`SURFACE-GATE` 正常夹地板、无闪退 | 模拟器已验证 |
| 模拟器置回 `procedural` 后重装 | 15 颗天体（含地球）全部 `途径=procedural`、6 000 m、无海平面覆盖、真实高程=false | 模拟器已验证 |
| 观感（山的形状像不像） | **未验证** —— 需要人眼看 A/B 截图 | 未验证 |
| 60°–贴地段退回 CPU 光栅后的帧率 | **未验证** | 未验证 |

## 5. 未决问题

1. **颜色是否一起切到反照率**：几何已经真实了，颜色还按高度分带。
   两种做法：（甲）只换底色来源、保留程序化明暗；（乙）整条 T3 着色器改采样贴图。
   甲便宜且立刻对齐太空观感，乙要 ADR-0023 E1/E2。**建议下一轮做甲**。
2. **混合比例怎么定**：`blend:60:40` 只是入口，没有推荐的默认比例，
   需要人眼看 A/B 才能定（本轮只保证机制可用）。
3. **默认是否保持 `procedural`**：本轮验证完**已置回** `procedural`（不在产品构建里默认开真实数据，
   模拟器已复核 15 颗天体全部回到程序化）。如果负责人希望开局就看见真实地球，需要同时接受
   "T2 走 CPU 光栅"的性能代价 —— 这条要拍板。
4. **其他天体的真实数据**：火星 MOLA、月球 LOLA 都是公有领域，但体积（全球 1 km ≈ 数百 MB）
   与许可留痕要单独决策。
