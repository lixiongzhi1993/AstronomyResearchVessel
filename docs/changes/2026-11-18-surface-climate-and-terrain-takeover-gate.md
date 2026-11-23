# 修改报告：外观按气候档选，不再按「有没有大气」

- 日期：2026-11-18
- 触发：用户回看 `v2-landing.mp4` 的录屏反馈（第 1、2、5 条）
- 影响面：需求 · 设计 · 代码（`surface` / `celestial.appearance` / `universe` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 天体外观只有「有大气 → 类地 / 无大气 → 荒漠」二元选择 | 新增**气候档** `SurfaceClimate`（`TEMPERATE` / `ARID` / `CLOUDED` / `AIRLESS`），由「有大气 + 反照率 + 平衡温度」三个已有物理量判定；`ARID` 走新增的 `PlanetPreset.MARTIAN` | 用户录屏 0:22 / 0:31：火星被画成蓝海绿地 |
| 2 | 设计新增 | 预置表没有火星档；`DESERT` 的 `seaLevel = 0.30`（会画出"浅盆湿地"） | 新增 `MARTIAN`：锈红三段色板 + `seaLevel = 0.0` + `cloudCoverage = 0.07` + 暖尘埃云 + 细暖大气边缘光 | 同上；子项目 `pre_dev_celestial_lab` 的火星参考出图 |
| 3 | 设计修正 | T0 贴片色调对类地行星一律中性灰白 | 按气候档给色调：`ARID` 暖赭 `(0.78, 0.56, 0.42)`、`CLOUDED` 暖白 `(0.88, 0.84, 0.70)` | 用户录屏 0:02 / 0:20：远景是半透明白斑 |
| 4 | 实现约束 | 进 T3 当帧即交权（隐藏 T1/T2） | 新增 `TerrainTakeoverGate`：已上屏块数 ≥ min(9, 计划) 才交权，否则本帧继续画 T2 / 球面代理 | 用户录屏 0:39–0:55：抵达地面看见黑色深空（缺陷记录 [BUG-0133](../bugs/BUG-0133-t3-takeover-before-chunks-ready.md)） |

## 2. 每条变更的展开

### 2.1 气候档（`surface/SurfaceClimate.kt`）

- **原来的设计**：`PlanetAppearanceSource.appearanceOf(kind, body)` 只读
  `body.hasAtmosphere`（`landing-and-terrain.md` §5.2 的"大气 / 无大气两档"）。
  `hasAtmosphere` 是物理事实：火星有稀薄大气 ⇒ 判为类地 ⇒ 拿到地球的深海蓝
  与植被绿（`srgb(42, 92, 52)`）。
- **新的设计**：

  | 档 | 判据（按顺序） | 外观预置 |
  | --- | --- | --- |
  | `AIRLESS` | `!hasAtmosphere` | `DESERT` |
  | `CLOUDED` | `albedo ≥ 0.55` | `DESERT` |
  | `ARID` | 平衡温度 ≥ **360 K** 或 < **245 K** | `MARTIAN` |
  | `TEMPERATE` | 其余 | `EARTHLIKE` |

  阈值取"液态水窗口"：245 K / 360 K 是 1 atm 下水的**宽容**上下限（真实 273–373 K
  在低压 / 高盐环境会漂），`SurfaceClimateRules` 顶部注释写了取宽容值的理由。
  `BodyScale` 新增 `climate` 字段，是领域层唯一的气候载体；
  `PlanetLanding.bodyScaleOf` 是唯一写入点（卫星恒为 `AIRLESS`）。
- **为什么改**：用户明确指出火星"像地球"。判据必须是**气候**，不是**有无大气**；
  否则金星（有大气、更热）会拿到类地配色、火星会拿到类地配色，两者都错。
- **影响**：`surface/BodyScale.kt`（新增字段）、`surface/PlanetAppearanceSource.kt`、
  `celestial/appearance/PlanetAppearance.kt`（新增 `MARTIAN`）、
  `universe/PlanetLanding.kt`、`universe/SystemSkyLayout.kt`（色调）、
  既有 `PlanetAppearanceTest` 期望值不变。
- **没覆盖的**：火星**天空**仍是地球蓝（着色器常量，需 bundle 重建回合），
  见 §5。

### 2.2 `PlanetPreset.MARTIAN`

- **原来的设计**：`EARTHLIKE` / `DESERT` / `GAS_GIANT` / `ICE_GIANT` / `ICE` 五档，
  没有"冷而干、有稀薄大气"这一档。
- **新的设计**：五段锈红色板（深盆 `srgb(44,22,14)` / 低地 `srgb(92,42,22)` /
  沙原 `srgb(150,72,38)` / 岩地 `srgb(190,116,74)` / 高台 `srgb(226,200,176)`，
  取色自 `SolarSystemCatalog.mars()`），`seaLevel = 0.0` ⇒ 不存在液态水
  （`seaLevel` 以上从第 3 段起，所以前两段只作色带连续性，正常不会出现）；
  `continentScale = 1.9`、`continentWarp = 1.25`、`ridgeStrength = 0.7`（地貌更硬更碎）；
  云量 `0.07`、云色暖灰 `srgb(238,228,214)`、`cloudScale = 3.4`；
  大气 `strength = 0.30`（地球 0.95）、暖尘色 `srgb(255,170,120)`、`rimPower = 4.2`。
- **为什么改**：`DESERT` 的 `seaLevel = 0.30` 会把低洼处涂成"浅盆"，
  球面上读起来是一块块湿地；直接改 `DESERT` 会推翻预研阶段调好的荒漠观感。
- **影响**：只新增枚举值与分支，不改既有预置的任何参数 ⇒ 与子项目参考出图仍可对照。
- **没覆盖的**：`MARTIAN` 的色板未与子项目逐像素对齐（只对齐了色值来源）。

### 2.3 T0 色调按气候档

- **原来的设计**：`SystemSkyLayout.tintOf` 判 `kind`，类地行星给中性灰白。
  那一组数的物理含义是"蓝海 + 白云的整体平均色"，对火星就是白点。
- **新的设计**：先判气候档；`ARID` 给暖赭、`CLOUDED` 给暖白，其余保持原值。
- **为什么改**：用户第 1 条"半透明白色斑点"。远景只有十几像素，
  色调是这个尺度上唯一的识别信息。
- **影响**：`universe/SystemSkyLayout.kt` 一处；不改变 ANY 天体的几何或可见性。
- **没覆盖的**：`ICE` / 气态巨行星的远景色调未复核。

### 2.4 地形接管闸门（`surface/TerrainTakeoverGate.kt`）

- **原来的设计**：`advanceTerrainBand` 一旦通过视距判据就声明地形归属并隐藏兜底图层。
- **新的设计**：交权前要求 `residentChunkCount ≥ min(9, wantedChunkCount)`。
  不通过时**不写** `terrainOwnedBody`、**不隐藏** T1/T2，并打一次性日志
  `T3-GATE 退：地形未就绪 …（本帧继续画 T2 / 球面代理，避免黑窗）`。
- **为什么改**：缺陷性的（见 [BUG-0133](../bugs/BUG-0133-t3-takeover-before-chunks-ready.md)），
  但它改的是一条**对外可见的过渡语义**（"什么时候算进入地表"），所以在这里登记。
- **影响**：`tablet/PortholeEditorHost.kt`；T3 接管推迟到内环画满（模拟器冷缓存约 4 s）。
- **没覆盖的**：T2 → T3 的跨带混合（消除"模型突变一次"）不在本次范围。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/glossary.md`](../glossary.md) | §7 增「气候档」；§8 增「地形接管闸门」 |
| [`docs/bugs/BUG-0132`](../bugs/BUG-0132-mars-rendered-with-earth-template.md) | 新建：火星套用类地模板 |
| [`docs/bugs/BUG-0133`](../bugs/BUG-0133-t3-takeover-before-chunks-ready.md) | 新建：T3 接管早于就绪 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各两行 |
| [`docs/changes/README.md`](README.md) | 本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM：`SurfaceClimateTest` | 四个档的判定、火星预置、色板无绿、T0 色调方向 | `模拟器已验证`（JVM 层） |
| JVM：`TerrainTakeoverGateTest` | 交权门槛四个边界 | `模拟器已验证`（JVM 层） |
| 模拟器：`planet 8 3` | 火星圆面变赤红（R 通道最大像素 1,066,690 vs G 最大 34,678） | `模拟器已验证` |
| 模拟器：`land 20 3` + `sun phase 45` | T3 暖赭地面；接管前有闸门日志、无黑窗帧 | `模拟器已验证` |
| 真机 | 全部 | `未验证` |

## 5. 未决问题

- **火星的天空仍是地球蓝。** `terrainChunk.glsl` 的 `TC_SKY_DAY` 与
  `AtmosphereSky.DAY_SKY` 是镜像常量（`AtmosphereSkyGlslConstantsTest` 守着）。
  要按天体给天空色，得给 `TerrainChunkMaterial` 加一个颜色端口 ——
  那是一次 asset bundle 重建回合（`spatialbundle pack`），成本和风险都要先评估。
  在这之前只做"远景与近景的地表/球面颜色对"，不做天空。
- **体积云与云层分层**（用户第 3 条）需要新的表现层能力，若要真体积云还要真机 GPU 路径；
  模拟器版按 `gpu-dual-path.mdc` 只能给 2D 程序化云。属于独立切片。
- **跨带混合**（用户"逐级加载、不要突变"）：需要在同帧共画两层并做透明度渐变，
  与 2.4 的闸门是同一段过渡语义的两半，建议一起做。
