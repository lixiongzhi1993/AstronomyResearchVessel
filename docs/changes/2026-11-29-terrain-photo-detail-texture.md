# 修改报告：地形近景改照片细节贴图层（T4），去程序化「豹纹」

- 日期：2026-11-29
- 触发：负责人反馈「地面没有真实的土质或岩质贴图，而是类似『豹纹』的纹路」+「去除地形『豹纹』贴图，查相关资料和开源项目，生成更好的地形贴图」
- 影响面：需求 · 设计 · 代码（`surface/adapter`、`surface/gpu`、`debug/command`、`editor-asset` 的 `.usda` / `.glsl`、打包资产）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 近景质感靠片元程序化值噪声（多个八度叠加） | 新增**照片细节贴图层**：1.5 m 平铺 ACES 砾石 albedo + 切线空间法线，运行期可 A/B | 负责人 2026-11-29 反馈「豹纹」 |
| 2 | 缺陷根因 | 值噪声 `tcCellNoise` 在格心梯度恒为 0，多八度叠出各向同性圆斑 | 贴图层替代它承担 1–15 cm 颗粒；程序化噪声降为辅助 | 见 §2.1 |
| 3 | 设计新增 | 无世界空间贴图取样框架 | `DetailTextureFrame`：落地点固定东/北切线轴 + 逐块小数偏置 | 见 §2.2 |
| 4 | 资产 | 无地表照片贴图 | `assets/ground/detail_*_512.png`（CC0，ambientCG Gravel022）+ `SOURCE.md` | `asset-sourcing.mdc` 第 2 档 |
| 5 | 代码 | `terrainChunk` 主函数 31 端口（R1 后） | 36 端口：31 `detailTexMix` / 32 `detailTexAlbedo` / 33 `detailTexNormal` / 34 `detailTexMean` / 35 `colorOut` | 节点图采样值必须以 `color3f` 入参 |
| 6 | 接口 | 无细节层开关 | `surface texture <0–1>\|on\|off\|status` + `DebugSwitches.terrainDetailTextureMix`（默认 1.0） | 同机位 A/B 取证 |

## 2. 每条变更的展开

### 2.1 为什么值噪声会画成「豹纹」

- **原来的设计**：`tcCellNoise` 用三线性插值的格点值噪声，`tcDetailAt` 叠两个八度（2 m / 8 m）、`tcDetailMultiplier` 做 ±0.35 的反照率调制，另加 0.5 m 微法线。数值上它确实在起伏。
- **根因**：格心处 `∂n/∂x = ∂n/∂y = 0`（三线性插值在格心的偏导恒为 0），所以每个格子内部形成一块**中心无梯度、边缘最陡**的斑。把几个八度叠起来，斑与斑在方向上也对称 ⇒ 观感是各向同性的圆斑，即「豹纹」。这批斑的振幅摊到像素上只有 ≤1 级 / 255，所以既不像土、也不像岩，只是一张均匀的暖灰纸（实测见 [`plans/2026-11-29-terrain-nearfield-contrast.md`](../plans/2026-11-29-terrain-nearfield-contrast.md)）。
- **新的设计**：把「1–15 cm 的颗粒」交给**照片**（真实砾石 + 土，自带各向异性与连通结构），程序化噪声只保留大尺度地貌带与低频起伏。照片贴图以**乘法相对亮度**参与，不改底色相（见 §2.3）。
- **为什么不是继续调值噪声**：调幅度只得到更软或更硬的斑，不改变「中心无梯度」这一形态成因。B4（足迹门）实测把近景梯度从 0.72 压到 0.25，画面更平 ⇒ 已回退。

### 2.2 世界空间取样框架（`DetailTextureFrame`）

- **原来的设计**：没有贴图，不存在取样框架。
- **新的设计**：
  - 贴图在世界里的物理边长 `TILE_M = 1.5 m`（ambientCG `Gravel022.dimensionX = 150 cm`）。
  - 片元里 `u = dot(块内相对坐标, east / 1.5) + biasU`，`v` 同理用 `north`。`块内相对坐标` 由网格给（`bodyPos − 块锚点`），**轴与偏置由 CPU 算**。
  - 轴 = 落地点局部切平面的东西/北向，**落地时算一次**，之后不随玩家移动更新。
  - 偏置 = `fract(dot(块锚点, 轴) / 1.5)`，逐块写，保证相邻块对同一物理点得到同一 UV。
- **为什么不写死在 `.usda`**：块内坐标的轴就是天体轴；若把轴写死成 `(1,0,0)` / `(0,0,1)`，在天体 ±X / ±Z 附近 `dot(位置, 轴)` 沿地表方向导数为 0 ⇒ 贴图被拉成无限长条纹。写死常数只能当兜底。
- **为什么不跟着地平线图**：地平线图 UV 相对图中心，每 512 m 重烘一次；贴图若跟着它，重烘一次会让整体偏置跳 `512/1.5 ≈ 341` 格 ⇒ 整片地面重新掷一次；且轴线随玩家位置转动，6.4e6 处转 0.0006 rad 就是 4 km 的点积变化。固定框架走 5 km 的投影拉伸仅 `5/6371 ≈ 0.08%`，可忽略。
- **影响**：新增 `DetailTextureFrame`；`TerrainSurfaceRig` 在落地时建框架，上传每块时写轴与偏置；`TerrainMeshPool.setDetailUv` 逐槽位写 4 个端口。
- **没覆盖的**：极区（`|up.y| > 0.9` 时换参考轴）只做了退化保护，没做极区实测。

### 2.3 乘法相对亮度：保住天体底色

- **原来的设计**：无贴图。
- **新的设计**：
  - 贴图先转灰度、压成「相对亮度」：`texRel = clamp(texLum / MEAN_LUMINANCE, 0.30, 2.20)`，`MEAN_LUMINANCE = 0.1979`（线性空间，离线量）。
  - 反照率：`albedo *= mix(1.0, texRel, texWeight × 1.0)`。
  - 法线：`nTex = detailTexNormal × 2 − 1`（OpenGL 约定），`nTex.xy × 1.0`，再用 `tcTerrainTangent` 的切/副切重新组装，最后 `n = normalize(mix(n, texNormal, texWeight))`。
  - `texWeight = clamp(detailTexMix) × texFade × detailFade`，`texFade` 在 10 m 起淡、160 m 淡完；`texWeight ≤ 0.002` 直接跳过（权重 0 时逐位等于旧帧）。
- **为什么压灰度**：T3 地表底色由天体决定（生物群系 / 顶点色 / 地貌省）。带色相的原图会把火星染成灰地球；乘法相对亮度只贡献起伏，不改省市县级的色相。
- **为什么必须 mipmap**：512² / 1.5 m ⇒ 2.9 mm/纹素；屏幕 1137 px/rad，10 m 处一个纹素只占 0.33 px。没有 mip 就是满屏摩尔纹（比豹纹更糟）。
- **影响**：`GroundDetailTextures`（贴图加载 + 两个常量）、`terrainChunk.glsl` 的贴图混合段、`.usda` 的 `DetailAlbedo` / `DetailNormal` 两个 `ND_image_color3` 节点。
- **没覆盖的**：贴图不做视差/位移，只做 albedo × normal；三平面投影（陡壁 UV 拉伸）未做。

### 2.4 端口与调试开关

- **原来的设计**：`terrainChunk` 31 端口（R1 后 `reliefDepthScale` 在 30）。
- **新的设计**：36 端口 —— 31 `detailTexMix`（float）、32 `detailTexAlbedo`（color3f，连 `DetailAlbedo.outputs:out`）、33 `detailTexNormal`（color3f，连 `DetailNormal.outputs:out`）、34 `detailTexMean`（float，默认 0.5，运行期写 0.1979）、35 `colorOut`。
  - `DetailAlbedo` / `DetailNormal` 的 `uaddressmode` / `vaddressmode` **必须 `periodic`**（`wrap` 平台编译器不认，会静默回退）。
  - 贴图 `file` 由运行期 `material.setParameter("DetailAlbedo_file", textureResource)` 绑定（KB 06 §4.0.10）。
- **调试开关**：`surface texture <0–1>` / `on` / `off` / `status`，写 `DebugSwitches.terrainDetailTextureMix` 并重写全部槽位的 `Default_31`，**只改一个 uniform**，下一帧生效。
- **影响**：`DebugCommand` / `DebugCommandParser` / `DebugSwitches` / `TerrainMeshPool` / `TerrainSurfaceRig` / `SurfaceWorldRig` / `PortholeEditorHost` / `SurfaceStage`。
- **没覆盖的**：开关只在地表 Stage 生效；舱内 Stage 没有地形。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/t3-terrain-implementation-plan.md` §6.6.3（新增） | 照片细节贴图层 T4 的取样框架、乘法归一、端口、验收 |
| `docs/design/t3-terrain-implementation-plan.md` §7 | 近景质感来源从「只有程序化噪声」补上「照片细节层」，并写明豹纹根因 |
| `docs/index/files.md` | 新增 4 个文件行的人写探针 |
| `app/src/main/assets/ground/SOURCE.md` | 新增（资产来源、许可、处理方式） |
| `docs/changes/README.md` | 新增一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | BUILD SUCCESSFUL；新增 `TerrainDetailTextureShaderTest`、`DetailTextureFrameTest` 全绿 | JVM 已验证 |
| `spatialbundle` 重打 | `editor-asset.bundle` 1 706 490 B（R1 时 1 687 889 B） | 模拟器已验证 |
| 同机位 A/B（`surface texture 1` vs `0`，`cloud freeze on` 后拍控制帧） | 逐像素均差 **3.24**、最大 **31**、`>8` 级占 **8.93%**；天空带差 0 | 模拟器已验证 |
| 高频统计（近景带，`tools/debug/nearfield_texture_stats.py`） | 3×3 拉普拉斯能量 `0.234 → 1.399`（**+498.7%**）；5×5 局部 σ `0.183 → 1.639`（**+794.0%**）；全幅均值 **+0.45 级**（在 ±8 内） | 模拟器已验证 |
| 人眼 A/B（`.tmp-shots/t4-11-on.png` / `t4-12-off.png`） | 豹纹消失、出现真实砾石与砂粒；未人工判读的细节见 §5 | 未验证 |

## 5. 未决问题

| # | 问题 | 为什么现在不决 |
| --- | --- | --- |
| 1 | 观感是否真的「像土/像岩」 | 需要负责人人眼判 `.tmp-shots/t4-11-on.png`；AI 只能给统计 |
| 2 | 真机帧成本（每像素 +2 次贴图采样） | 模拟器帧时不能当真机读数 |
| 3 | 陡壁（掠射角）的 UV 拉伸 | 三平面投影未做；本机位坡度 9.7°，看不出 |
| 4 | 与 `land 5 2 23 10` 之外其它天体（火星赭红 / 冰原）的组合 | 只验了地球落点；乘法归一理论上跨天体成立，未实测 |
| 5 | `MEAN_LUMINANCE` 的取值对整体明暗的残留偏差 | 均值 +0.45 级已远小于阈值，但贴图暗部/亮部非线性仍可能偏 |
