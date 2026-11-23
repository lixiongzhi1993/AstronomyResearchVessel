# 修改报告：行星表面云层改成双壳体积近似 + 地面/天空统一个气候雾色

- 日期：2026-11-18
- 触发：用户回看 `.tmp-record/v2-landing.mp4` 后的五条反馈（远看白斑 / 靠近变绿球 / 球体突变且云地无层次 / 陆地无海岸线与立体感 / 落地穿模）
- 影响面：设计（行星表面观感与云层做法）· 代码（`celestial/appearance`、`celestial/shading`、着色器 `planetSurface*.glsl`、`surface/gpu`、`tablet` 调试读数）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 云层 = 一层 2D 噪声混色（`mix(shaded, cloudColor, clouds)`），只画在陆地分支 | 云层 = **两张同心球壳**（低云 +6 000 m 积云 / 高云 +13 000 m 卷云），逐像素做**射线-球求交**后按方向取噪声，海面与陆地都覆盖 | 用户「云层没有层次感」「要体积云」；平台无 `sampler3D`、无后处理深度（KB 06 §4.0.2）⇒ 用视差近似体积 |
| 2 | 设计 | 云只受"是否被太阳照亮"影响，与地表无交互 | 低云覆盖额外压暗正下方地表（`PS_CLOUD_SHADOW_STRENGTH = 0.34`） | 同上：没有云影时"云-地"永远像两层贴纸 |
| 3 | 设计 | 临边大气色写死地球蓝（`(0.28,0.45,0.85)` 一类常量） | 临边雾色按**气候档**取 `GroundSkyPalette.daySkyOf(climate)`，经新端口 `CustomFunction_Default_32` 传入；与地面雾、天空穹顶同源 | 火星整圈临边发蓝（与「不要两个天空」的设计冲突） |
| 4 | 修正 | `cloudCoverage`（云量，0 = 无云）被三条渲染路径直接当"晴空阈值" | 收敛成 `PlanetAppearance.cloudClearThreshold = clamp(1 − cloudCoverage, 0, 0.98)`，CPU / GPU 同一口径 | 见 [BUG-0134](../bugs/BUG-0134-cloud-decks-invisible-and-inverted-amount.md) |
| 5 | 修正 | 云壳求交把「眼 → 球心」向量当成"眼睛相对球心"的位置 | 取负（`camBody = −centerStage` 的天体坐标投影） | 同上 |
| 6 | 调试读数 | `surface where` 把"离平均球面的高度"印成 `离地` | 印 `离地=（离面 − 该点地形高）`，并把 `离面` / `地形高` 一起列出 | `land 6` 落进 −1668 m 的盆地时读数 `离地=-1661.9m`，看着像穿模 1.6 km |

## 2. 每条变更的展开

### 2.1 双壳体积云近似

- **原来的设计**：`shading` 里一层 fBm，`smoothstep` 出云量后与地表色线性混合，云层完全贴在球面上，
  没有厚度、没有视差、没有自阴影。`docs/design/landing-and-terrain.md` 里"体积云"一节原本只有真机
  raymarch 方案（需要 `sampler3D`）。
- **新的设计**：
  - 两张球壳：低云 `R + 6 000 m`（频率 8.5、alpha ≤ 0.92、底色亮度 0.55），高云 `R + 13 000 m`
    （频率 20、alpha ≤ 0.55、底色亮度 0.78）。
  - 每个片元对两张壳各做一次球求交，命中点方向取 fBm 得密度；
    视点高度与视线变化时两层壳与地表产生**视差**，低云覆盖再压暗正下方地表 34%。
  - 云色 = 白色与 `hazeColor × 1.5 + 0.25` 按 0.35 混合，于是火星尘云偏暖白、地球云偏冷白。
  - 光照 = 方向性单次散射 `smoothstep(-0.25, 0.75, dot(cloudDir, sunDirBody))`，
    背光侧落到天空色附近。
- **为什么改**：用户要求"体积云 / 层次感"，而平台能力（KB 06 §4.0.2）拿不到 3D 纹理与深度缓冲。
  双壳是最小可行的"有厚度"近似：它需要的信息只有"视线方向 + 眼睛高度 + 球半径"，
  全部是 `planetSurface.glsl` 已有的输入，不新增平台依赖。
- **影响**：`planetSurface.glsl`（真机版，4 阶 fBm）与 `planetSurfaceLite.glsl`（模拟器版，2 阶）
  必须保持几何与常数一致，否则 T1↔T2 之间会再出现一次"云量突变"；两者的常数由
  `PlanetSurfaceShaderParityTest` 对齐。
- **没覆盖的**：贴地（T3 地形块）不画云；云的自我遮挡只有一层近似；云影不区分高度（按低云覆盖算）。

### 2.2 临边雾色与地面雾色同源

- **原来的设计**：`planetSurface.glsl` 的 `psApplyLimbHaze` 用写死的蓝色向量。
- **新的设计**：新增端口 `CustomFunction_Default_32`（`float3 hazeColor`），Kotlin 侧
  `PlanetSurfaceRecipe.hazeColor = GroundSkyPalette.daySkyOf(body.climate)`。
- **为什么改**：火星的临边是暖尘色；写死蓝色会让整圈边缘与地面雾（已经按气候取色）分家，
  在 T2/T3 交界处出现"天上暖、边上蓝"的错位。
- **影响**：端口从 32 扩到 33（`outputs:Default_33`），`.usda` 的 `reorder properties` 同步；
  端口顺序仍与 GLSL 形参严格一致（KB 06 §4.0.4 第 2 条）。
- **没覆盖的**：真机上 HDR / 色调映射后的雾色是否仍与穹顶一致，未验。

### 2.3 云量语义与云壳符号（缺陷修复）

见 [BUG-0134](../bugs/BUG-0134-cloud-decks-invisible-and-inverted-amount.md)。设计层面的结论只有两条：

1. **云量集中成一个属性**：`PlanetAppearance.cloudClearThreshold`，两侧渲染器都读它，
   GLSL 侧用正则锁住 `1.0 - coverage` 的写法。
2. **"云量"与"晴空阈值"是两个量**，不要共用同一个名字。

### 2.4 `surface where` 的离地读数

- **原来的设计**：`SurfaceNavigationSnapshot.altitudeM` 是"离平均球面"，但打印成 `离地`。
- **新的设计**：打印三个数：`离地`（减去该点地形高度）、`离面`、`地形高`。
- **为什么改**：验证登陆时 `land 6` 会读到 `离地=-1661.9m`（落点是 −1668 m 的盆地），
  被误判成"穿进地里 1.6 km"，实际离地 6 m。这类"读数说谎"会直接导致错误结论。
- **影响**：只影响调试输出一行；`SurfaceBandGeometry` / 碰撞链路不变。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/landing-and-terrain.md`](../design/landing-and-terrain.md) | 云层一节改为"双壳近似（模拟器与真机同一条路径）+ 真机 raymarch 仍是未开发项" |
| [`docs/bugs/BUG-0134-cloud-decks-invisible-and-inverted-amount.md`](../bugs/BUG-0134-cloud-decks-invisible-and-inverted-amount.md) | 新建：云层消失 + 云量反向 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表与索引表各加一行 |
| [`docs/changes/README.md`](README.md) | 本报告加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测（`PlanetSurfaceShaderParityTest` / `PlanetSurfaceShaderDeterminismTest` / 全量 2 534 例） | 全绿 | `JVM 已验证` |
| 模拟器截图，火星 `planet 80 3` + `sun phase -55` | 云量 0.07 下以赭色地表为主、无成片白云 | `模拟器已验证` |
| 模拟器截图，地球 `planet 80 2` + `sun phase -55` | 窗心 (241,250,255) 成片白云 ⇒ 云壳求交确实求到交点 | `模拟器已验证` |
| `surface gpu status` | `GPU=已建 … GPU参数=有`，足迹 673.954 m | `模拟器已验证` |
| 全带截图（2°/14°/30°/52°/66°/80°）与录像 `.tmp-record/v5-landing-clouds.mp4` | 已产出，供人工观看 | `模拟器已验证（截图）` · 视频仅供人工 |
| 真机 | 未跑 | `未验证` |

## 5. 未决问题

1. **云层频率没跟 `PlanetAppearance.cloudScale`**：GLSL 里写死 8.5 / 20，T1 球面代理用的是
   `cloudScale`（火星 3.4、地球 2.35）。要统一必须再加一个端口（`Default_33`），
   本轮为控制"端口一多材质就可能静默丢"的风险没有做。
2. **贴地看不到云**：T3 地形块着色器不含云，贴地视角的"抬头有云"仍是空缺；
   真机 raymarch 体积云也需要先解决 `sampler3D` 缺失。
3. **云影强度 0.34 是手调值**，没有实测依据；需要在真机上按"云下地面压暗多少"复核。
4. **`land` 落点固定在 −Z 且默认地形是盆地**：验证时总落在 −1668 m 的洼地，
   日面 / 高地机位要靠 `sun phase` 与其它指数绕开，建议后续给 `land` 一个"按纬度经度取点"的参数。
