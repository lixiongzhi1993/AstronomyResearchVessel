# BUG-0223：地面没有土质/岩质贴图，只有「豹纹」纹路

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-29 |
| 最后更新 | 2026-11-29 |
| 状态 | 已修复 · 待人工目视观感 |
| 复现次数 | 1 |
| 影响模块 | `surface`（`tiled` / `adapter` / `gpu`）、`editor-asset`（`terrainChunk.glsl` / `TerrainChunkScene.usda`） |
| 回归锁 | `TerrainDetailTextureShaderTest`（7 例）、`DetailTextureFrameTest`（5 例）、`TerrainChunkShaderParamsTest` |
| 相关文档 | [修改报告](../changes/2026-11-29-terrain-photo-detail-texture.md)、[近场探针](../plans/2026-11-29-terrain-nearfield-contrast.md)、[设计 §6.6.3](../design/t3-terrain-implementation-plan.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「如图所示，地面没有真实的土质或者岩质贴图，而是类似"豹纹"的纹路，说明地形贴图和材质有问题」
> 后续指令：「去除地形"豹纹"贴图，查相关资料和开源项目，生成更好的地形贴图」

| 关键词 | 说明 |
| --- | --- |
| `豹纹` / `leopard` / `圆斑` / `斑点` | 用户对近景地面的直接描述 |
| `没有土质` / `没有岩质` / `像一张纸` / `粗糙` | 同义抱怨，说明质感缺失 |
| `tcCellNoise` / `tcDetailAt` / `tcDetailMultiplier` | 程序化细节的代码入口 |
| `格心梯度` / `三线性插值` | 根因关键词 |

**可观察的行为**：

- 地球落地（`land 5 2 23 10` → 出舱 → `avatar travel 25 0` → `ship off`，眼高 1.65 m）后，
  近景地面是一片均匀暖灰，上面布满大小相近、方向对称的圆 / 椭圆斑。
- 同一机位把近景细节振幅调大，斑只是变软或变硬，形态不变；调小则整片更平。

**不成立的行为**（用来排除误解）：

- 不是「细节分支没进」：探针 `detailFade = 1.00`、`grainFade = 1.00`（0–90 m 区带）。
- 不是「带宽 / 距离淡出」：`haze = 0.00`（脚边），`detailMul` 在 0.75–0.91 之间真实起伏。
- 不是「画面下半部不是地形」：`surface world terrain off` 前后下部行带差 118 / 255。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（PICO Emulator） |
| 前置 | 地球、T3 地表带、`terrain path tiled` 默认、太阳相位 45°、坡度 9.7° |
| 步骤 | 1. `land 5 2 23 10`；2. 出舱；3. `avatar travel 25 0`；4. `surface world ship off`；5. 相机下俯 14–18° |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：近景颗粒全靠标量值噪声，而三线性插值的值噪声**在格心处偏导恒为 0**，
多八度叠加后每个格子是一块「中心平、边缘陡」的各向同性圆斑，即「豹纹」；照片级的土/岩结构从未进入着色。

- 根因 A（`terrainChunk.glsl` → `tcCellNoise` / `tcDetailAt`）：值噪声在格心的 `∂n/∂x = ∂n/∂y = 0`，
  斑的形态由插值核决定、与振幅无关。振幅摊到像素上只有 ≤1 级 / 255（实测原始反照率水平梯度 0.03–0.69 / 255）。
- 根因 B（材质体系缺失）：没有引入任何照片贴图，1–15 cm 的颗粒只能由噪声伪造 ⇒ 既不像土也不像岩。

两条根因**同时成立**：只修 A（换噪声核）仍得不到真实土质；只修 B（加贴图）若不抑制噪声，
两种斑会叠加。所以修复必须同时「引入照片层」与「把噪声降为低频」。

**为什么以前没发现**：判据只有「细节分支是否开启」与「细分阈值是否合理」，没有**形态判据**
（近景高频能量、各向异性、真实的明暗连通结构）；截图机位平视、近景只占底部一条，圆斑不易辨认。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 引入照片细节贴图层：CC0 `Gravel022` albedo + 切线法线，1.5 m 平铺 | `GroundDetailTextures.kt`、`assets/ground/*`、`tools/asset/make-ground-detail.py` |
| 2 | 世界空间取样框架：落地点固定东/北切线轴 + 逐块小数偏置，跨块同 UV | `surface/gpu/DetailTextureFrame.kt`、`TerrainMeshPool.setDetailUv` |
| 3 | 乘法相对亮度：只贡献起伏、不改天体底色相；切线法线扰动 | `terrainChunk.glsl`（`TC_TEX_*`）、`.usda` 的 `DetailAlbedo` / `DetailNormal` |
| 4 | 端口 31→36；地址模式 `periodic`；运行期绑贴图 | `TerrainChunkScene.usda`、`TerrainMeshPool.bindDetailTextures` |
| 5 | 同机位 A/B 开关 | `surface texture <0–1>\|on\|off\|status`、`DebugSwitches.terrainDetailTextureMix` |
| 6 | 结构锁 + 性质锁 | `TerrainDetailTextureShaderTest`、`DetailTextureFrameTest` |

**不变式**（修复后必须一直成立）：

> 1.5 m 见方的世界里，任意相邻两块地形对**同一物理点**必须得到同一贴图 UV（误差 < 1 纹素）；
> 贴图层权重组为 0 时，输出必须逐位等于未引入贴图层的旧帧；
> 贴图层对全幅亮度均值的改变必须 ≤ ±8 级 / 255。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 全量单测 | BUILD SUCCESSFUL；`TerrainDetailTextureShaderTest` 7 例、`DetailTextureFrameTest` 5 例 | JVM 已验证 |
| bundle 重打 | `editor-asset.bundle` 1 706 490 B | 模拟器已验证 |
| 同机位 A/B（贴图 1 vs 0） | 逐像素均差 3.24、最大 31、`>8` 级 8.93%；天空带 0.00 | 模拟器已验证 |
| 高频能量 | 3×3 拉普拉斯 `0.234 → 1.399`（+498.7%）；5×5 局部 σ `0.183 → 1.639`（+794.0%） | 模拟器已验证 |
| 明暗不偏 | 全幅均值 +0.45 级（阈值 ±8） | 模拟器已验证 |

**未验证的部分**：

- 人眼观感（是否真的读成「土 / 岩」）—— 需负责人判 `.tmp-shots/t4-11-on.png`；
- 真机帧成本（每像素 +2 次贴图采样）；
- 陡壁掠射角的三平面投影（未做）；
- 火星赭红 / 冰原等其它天体的组合（乘法归一理论上成立，未实测）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.TerrainDetailTextureShaderTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.gpu.DetailTextureFrameTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.gpu.TerrainChunkShaderParamsTest"
```

人工 / 日志判据（无法 JVM 化时）：

- `surface texture 1` 与 `0` 在同机位连拍，用 `tools/debug/nearfield_texture_stats.py`
  量：拉普拉斯能量与局部 σ 必须显著上升，亮度均值变化在 ±8 级内；
- 人眼：近景不得再出现「大小相近、方向对称的圆斑」。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **「程序化噪声看起来像噪点」不等于「像土」**。噪声的形态由插值核决定，
   标量值噪声在格心的零梯度是它的固有结构，不是参数没调好。
2. **只有「有没有生效」的判据会漏掉「形态对不对」**。必须补**统计判据**
   （拉普拉斯能量 / 局部 σ / 明暗连通结构），否则分支全开、画面依旧错。
3. **贴图不能带色相**。天体底色由模拟决定，贴图带色相会把火星染成灰地球；
   乘法相对亮度是保住底色相、又拿到高频的唯一简单解。
4. **贴图地址模式在平台上只能是 `periodic`**，`wrap` 会让编译器静默回退整张材质（KB 06 §4.0.10）。

**如果只能留一句**：值噪声的圆斑是**结构性的**（格心梯度恒 0），换参数永远修不掉；要真实土质只能引入照片层。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-29 | 模拟器 | 地球落地、近景 0–90 m | —（首次） | — |

## 9. 未决 / 边界

- 陡壁的三平面投影未做，掠射角下 UV 仍会拉伸；
- 贴图层不做位移 / 视差，只做 albedo × 切线法线；
- 与 R1 视差遮挡（[`2026-11-29-nearfield-parallax-relief.md`](../changes/2026-11-29-nearfield-parallax-relief.md)）
  是两条独立机制，同时生效时的叠加观感未做 A/B。
