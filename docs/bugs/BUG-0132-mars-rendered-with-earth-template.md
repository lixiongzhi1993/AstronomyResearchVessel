# BUG-0132：火星被套用类地模板（远景半透明白斑 / 近景绿色球）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-18 |
| 最后更新 | 2026-11-18 |
| 状态 | 已修复 · 待真机人眼 |
| 复现次数 | 1（首次报告） |
| 影响模块 | `celestial.appearance`（`PlanetAppearance` / `PlanetAppearanceSource`）、`surface`（`BodyScale` / 新增 `SurfaceClimate`）、`universe`（`SystemSkyLayout` / `PlanetLanding`） |
| 回归锁 | `SurfaceClimateTest`（5 例：火星 = `ARID` / 火星预置 = `MARTIAN` / `seaLevel = 0` / 色板无绿色陆地 / T0 色调红通道最大）、既有 `PlanetAppearanceTest` |
| 相关文档 | 修改报告 [`docs/changes/2026-11-18-surface-climate-and-terrain-takeover-gate.md`](../changes/2026-11-18-surface-climate-and-terrain-takeover-gate.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「1.距离较远时，天体看起是半透明白色斑点；2.靠近时突然切换成绿色低特效球体模型」

| 关键词 | 说明 |
| --- | --- |
| `半透明白色斑点` / `白点` / `灰白` | T0 阶段火星是一颗发白的圆点，混在星点里认不出来 |
| `绿色球体` / `绿色低特效` / `像地球` | T1 球面代理上的火星是蓝海 + 绿色陆地，整套地球配色 |
| `不像火星` / `锈红` / `红色`（缺失） | 任何距离上都没有火星的赤铁色 |

**可观察的行为**：

- 0:02 / 0:20 的火星远景是一颗**灰白**圆点，与周围星点只有大小差别。
- 0:22 / 0:31 火星进入 T1 后被画成**蓝绿相间**的球：蓝色海洋 + 绿色陆地，
  色板与地球完全一致。
- 同一套配色在 T2 曲壳带继续沿用，直到 T3 才被地形色板盖住。

**不成立的行为**（用来排除误解）：

- 不是「远景贴片半透明」即 [BUG-0014](BUG-0014-body-impostor-semi-transparent-jagged.md)：
  那条的判据是能透出银河带与星点；本次圆面是实体（alpha 恒 1），
  **颜色本身**发白，所以读起来像"雾点"。
- 不是色带调得太亮 / 曝光问题：地球在同样的距离、同样的光照下颜色正常。
- 不是贴图缺失：`PlanetAppearanceSource` 明确返回了一个预置，只是返回错了那一个。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机（与平台无关：配色是 Kotlin 侧的外观配方） |
| 前置 | 太阳系，目标是**火星**（有大气、冷、干燥）；任意档位，只要窗外能看到火星 |
| 步骤 | 1. `planet 8 3` 把火星摆到 8° 半角；2. 看圆面颜色；3. `planet 2 3` 同样看地球作对照 |
| 触发概率 | 必现（所有"有大气但不湿润"的天体，例如火星） |

## 3. 根因

**一句话**：外观配方只有一个"有没有大气"的二元开关，火星被归进了类地那一支。

- 根因 A（`surface/PlanetAppearanceSource.kt:appearanceOf`）：
  ```kotlin
  if (body.hasAtmosphere) PlanetPreset.EARTHLIKE else PlanetPreset.DESERT
  ```
  `hasAtmosphere` 是**物理事实**（火星有稀薄大气），不是**气候**。于是火星拿到
  `EARTHLIKE` 的色板：第 0–1 段是深海 / 浅海蓝，第 2 段起是植被绿
  （`srgb(42, 92, 52)`）。
- 根因 B（`universe/SystemSkyLayout.kt:tintOf`）：T0 贴片的色调对类地行星给的是
  中性灰白 `SkyTint(0.62, 0.66, 0.72)` —— 那是"从远处看蓝海 + 白云的整体平均色"，
  对火星就是一颗**灰白点**。
- 根因 C（`celestial/appearance/PlanetAppearance.kt`）：预置表里**没有**火星这一档。
  有 `DESERT`（荒漠）但它的 `seaLevel = 0.30`，低洼处会被涂成"浅盆"，
  球面上读起来是"一块块湿地"，所以也不能直接拿来当火星。

**三条各自都能单独造成现象**：A 决定球面配色，B 决定远景色调，C 决定"想改也没得改"。
所以必须一起改。

**为什么以前没发现**：外观配方是照着"地球 / 气态巨行星 / 荒漠"三类做的，
太阳系里当时只有地球被走近看过；火星一路走到 T2 都还是类地配色，
而 T2 之前没有人判过"这颗球像不像它自己"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增**气候档** `SurfaceClimate`（`TEMPERATE` / `ARID` / `CLOUDED` / `AIRLESS`）与纯函数 `SurfaceClimateRules.of(hasAtmosphere, albedo, equilibriumTemperatureK)` | `surface/SurfaceClimate.kt` |
| 2 | `BodyScale` 增加 `climate` 字段（由 `PlanetLanding.bodyScaleOf` 计算；卫星恒为 `AIRLESS`） | `surface/BodyScale.kt`、`universe/PlanetLanding.kt` |
| 3 | 新增 `PlanetPreset.MARTIAN`：五段锈红色板 + `seaLevel = 0.0`（无液态水）+ `cloudCoverage = 0.07` + 暖尘埃云色 + 细暖大气边缘光 | `celestial/appearance/PlanetAppearance.kt` |
| 4 | `appearanceOf` 改按气候档分支：无大气 → `DESERT`；`ARID` → `MARTIAN`；`CLOUDED` → `DESERT`；其余 → `EARTHLIKE` | `surface/PlanetAppearanceSource.kt` |
| 5 | T0 色调按气候档给：`ARID` → `SkyTint(0.78, 0.56, 0.42)`（暖赭）、`CLOUDED` → `SkyTint(0.88, 0.84, 0.70)` | `universe/SystemSkyLayout.kt` |

**不变式**（写成可断言的形式）：

> 任何一颗 `climate == ARID` 的行星，其外观配方必须是 `MARTIAN`
> （`seaLevel` 为 0、色板每一段的 R 通道 ≥ G 通道）；它的 T0 色调必须 R > G > B。

`SurfaceClimateTest` 就是按这几句话写的。判据只用 `hasAtmosphere / albedo / 平衡温度`
三个已有物理量，不引入新的生成参数，所以同一颗行星在任何会话里都得到同一档。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM：`SurfaceClimateTest` | 火星判 `ARID`、地球 `TEMPERATE`、金星 `CLOUDED`、卫星 `AIRLESS`；火星色板无绿色陆地；火星 T0 色调 R > G > B | `模拟器已验证`（JVM 层） |
| 模拟器：`planet 8 3` 截图 | 圆面 1,066,690 个像素以 R 通道最大，G 通道最大的只有 34,678 个 ⇒ 蓝海 / 绿地占比可忽略 | `模拟器已验证` |
| 模拟器：`land 20 3` + `sun phase 45` | T3 地面为暖赭 / 赤红色，不再是绿色块 | `模拟器已验证` |
| 真机：人眼 | 火星从 T0 到 T3 是否一路保持"红" | `未验证` |

**未验证的部分**：

- 火星**天空**仍是地球蓝：片元着色器把天空色写成 GLSL 常量（`TC_SKY_DAY`），
  要按天体给色必须给材质**加一个颜色端口**，那是一次 asset bundle 重建回合。
  见 §9。
- `MARTIAN` 的色板是按 `SolarSystemCatalog.mars()` 手工对齐的（该函数已于 2026-11-22 A8-② 移除，
  色值保留在 `PlanetAppearance`；原件在 `pre_dev_celestial_lab@e56fa02`），与子项目参考出图
  尚未逐像素比对。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.SurfaceClimateTest"
```

人工 / 日志判据（无法 JVM 化时）：

- `planet <半角> 3` 后截图，火星圆面**不允许**出现蓝海 / 绿地；
- `status` 里的外观预置名应为 `martian`，不应是 `earthlike` / `desert`。

## 7. 踩坑教训

1. **"有大气" ≠ "像地球"**。大气是物理事实，配色要的是气候（温度 + 反照率 + 液态水）。
   拿一个布尔量去选整套色板，必然把火星画成地球。
2. **远景的"白"往往不是透明度，是色调**。同一条用户描述（"半透明白点"）可能指向
   混合模式（BUG-0014）也可能指向色调；先量像素通道大小关系再判定，不要先改 blending。
3. **预置不是越多越好，但缺一档就会借隔壁的**。`DESERT` 的 `seaLevel = 0.30` 是
   为"有浅盆的荒漠"调的，直接给火星用会画出湿地；缺的那一档要显式建，不要改旧档。

**如果只能留一句**：选外观要按气候，不按"有没有大气"。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-18 | 用户录屏 `v2-landing.mp4`（模拟器） | 逼近火星（0:02 / 0:22 / 0:31） | —（首次；此前没有"外观与天体是否匹配"的判据） | — |

## 9. 未决 / 边界

- **火星天空仍是蓝的**。`editor-asset/.../terrainChunk.glsl` 的 `TC_SKY_DAY` 与
  `AtmosphereSky.DAY_SKY` 是镜像常量，逐天体变色需要给 `TerrainChunkMaterial`
  加颜色端口 + 重建 asset bundle。在这之前，`ARID` 天体的地平线雾会收敛到地球蓝。
- 体积云 / 云层分层（用户第 3 条诉求）不属于本条，见 §9 的计划与
  `docs/design/landing-and-terrain.md` 的后续切片。
