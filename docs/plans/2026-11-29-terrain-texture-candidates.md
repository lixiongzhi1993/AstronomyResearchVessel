# 地形近景贴图候选调研（选型用）

- 日期：2026-11-29
- 触发：负责人「之前那个更细的石子贴图效果可以，去网上查各类地形贴图的生成方法，拿效果图给我挑，每类至少两种」
- 性质：**调研 + 选型清单**，不含代码改动。选定之后才写修改报告。
- 预览图：`.tmp-shots/survey/sheet-01…06.png`
- 可重跑：`python tools/asset/fetch_texture_candidates.py` + `python tools/asset/make_texture_sheets.py`

---

## 0. 三条先要记住的事实

1. **现用的 `Gravel022` 不是扫描件**。ambientCG 的 API 字段 `creationMethod` 明确写着
   `PBRProcedural`（同目录 `Gravel023` / `Gravel024` 也是，说明里写「photoscanned pebbles by
   rubberduck」= 扫描砾石被**重新合成**过）。真正的扫描件是 `Ground103` / `Ground068` /
   `Ground082L`（`PBRPhotogrammetry`）与 Poly Haven 全系。
   ⇒ 这解释了「贴图在跑、但不像土/岩」：合成材质的石缝与颗粒是重采样出来的，连通结构被抹平过。
2. **贴图必须按「物理边长」平铺**。`TILE_M` 现在是 **1.5 m**；候选里有 1.3 / 1.83 / 2.0 / 2.25 /
   2.1 / 3.0 m 六种。换图不改 `TILE_M` 就会把石子拉成 2 倍长或压成 0.5 倍。
   改法是一处常量 + `.usda` 兜底值 + `detail.txt`，很便宜。
3. **单张贴图再真也救不了重复**。同一张图平铺 1.5 m，走出 30 m 必然看得出网格。
   行业里靠的是「宏观变异 + 距离分级」把重复打散（见 §4），这属于用法层，与选哪张图正交。

---

## 1. 生成方法分类（5 类）

| # | 方法 | 怎么产出 | 代表 | 许可 | 一次落地成本 | 主要风险 |
| --- | --- | --- | --- | --- | --- | --- |
| M1 | **实拍扫描（photogrammetry）** | 实景多张照片 → 反照率 / 法线 / 高度 / 粗糙度 | Poly Haven、ambientCG 的 `PBRPhotogrammetry` 系 | CC0 | 半天（换图 + 改平铺边长 + 重打 bundle + A/B） | 物理边长固定；风格偏地球（苔、草、湿土） |
| M2 | **扫描件重制的合成材质** | 扫描砾石重新拼贴、去色、归一 | ambientCG `Gravel022/023/024` | CC0 | 已落地 | **连通结构被抹平**，近看像"重采样的石头" |
| M3 | **程序化节点材质** | 节点图算噪声 / Voronoi / 侵蚀，顺带出高度图与法线 | [Material Maker](https://www.materialmaker.org/)（MIT，Godot 写的） | 材质 CC0 / CC-BY | 1–2 天（要人调图，或直接下现成材质） | 高频结构仍是噪声族，容易回到「豹纹」那条老路 |
| M4 | **AI 生成 PBR** | 文本/参考图 → basecolor+normal+height+rough+metal，可无缝 | [StableMaterials](https://huggingface.co/gvecchio/StableMaterials)（CVPR 2026） | 权重 `openrail`（可商用但受使用限制条款约束） | 1–2 天（要 GPU + 调提示词 + 手工修接缝） | 可控性差、批次间不一致；需要人工筛 |
| M5 | **多尺度 / 位移（用法层，不是新图）** | 宏观变异、距离分级、视差遮挡 | UE 官方 macro/micro、我们的 R1 | 无 | 半天–1 天 | 每多一层 = +1~2 次采样，一体机帧预算吃紧 |

> **M3 的一个真实优势**：节点图能顺手导出 height / normal，正好喂给已经落地的 R1 视差遮挡；
> M1 / M4 拿到的高度图往往与反照率对不齐。

---

## 2. 候选清单（按地形类型，每类 ≥2）

见 `.tmp-shots/survey/sheet-01-scan.png`。

| 地形 | 候选 | 来源 | 物理边长 | 生成方式 | 判断 |
| --- | --- | --- | --- | --- | --- |
| 细砾石 | **Gravel022**（现用） | ambientCG | 1.5 m | 合成 | 已用；过渡平滑、缺石缝 |
| | **gravel_floor** | Poly Haven | 2.25 m | 扫描 | 颗粒真实、明暗落差大 |
| | **clean_pebbles** | Poly Haven | 2.0 m | 扫描 | 干净卵石，适合河床/海岸 |
| 砾石（颗粒更大） | **Gravel023** | ambientCG | 1.5 m | 扫描件重制（亮） | 亮、对比强，近景有破口 |
| | **Gravel024** | ambientCG | 1.5 m | 扫描件重制（暗） | 暗砾石，适合阴影侧 |
| | **bicolour_gravel** | Poly Haven | 1.9 m | 扫描 | 双色砾石，重复感弱 |
| 沙 / 沙砾 | **coast_sand_03** | Poly Haven | 3.0 m | 扫描 | 沙纹细、有风成方向性 |
| | **sandy_gravel** | Poly Haven | 2.1 m | 扫描 | 沙夹砾石，火星/荒漠更贴 |
| 干土 / 土夹石 | **Ground103** | ambientCG | ~3 m | **扫描** | 纯棕土，颗粒细 |
| | **Ground068** | ambientCG | ~3 m | **扫描** | 土 + 苔 + 石，地球感强 |
| | **brown_mud** | Poly Haven | 1.3 m | 扫描 | 干泥，偏湿冷 |
| 岩石 / 坡积 | **Rocks011** | ambientCG | ~3 m | 合成 | 碎岩坡 |
| | **cliff_side** | Poly Haven | 1.83 m | 扫描 | 岩壁，适合陡坡（要三平面投影） |
| 远景（30–300 m） | **aerial_rocks_01** | Poly Haven | 80 m | 扫描 | 大尺度岩地，治"远处网格感" |
| | **aerial_grass_rock** | Poly Haven | 15 m | 扫描 | 草石混合远景 |

程序化（Material Maker，全部 CC0）：`#82 Dirt 01`、`#228 Rocky ground`、`#74 Forest Ground`、
`#153 Desert Sand`、`#73 Interesting Rock`、`#107 Simple Red Rock`、`#127 Hydraulic Erosion`（节点本身）。
见 `.tmp-shots/survey/sheet-02-procedural.png`。

AI（StableMaterials）：teaser + batch 045/093/046 的渲染结果。
见 `.tmp-shots/survey/sheet-03-ai.png`。**许可提醒**：权重是 `openrail`，可商用但带使用限制条款，
落地前要逐条核对；生成结果的著作权与再分发需在 `SOURCE.md` 写明。

---

## 3. 用法层（决定「像不像」，比换图更关键）

见 `.tmp-shots/survey/sheet-04-usage.png`。

| 技巧 | 机制 | 成本 | 我们现在 |
| --- | --- | --- | --- |
| **宏观变异（macro variation）** | 同一张图按 1× / 3.7× / 13× 三个尺度各采一次，相乘后乘进反照率 | +2 次采样（可只用 2 个尺度） | **没有**，所以 30 m 外就能看出网格 |
| **距离分级（distance tiling）** | 近处小尺度、远处大尺度，按相机距离 lerp | +1 次采样 | 只有"淡出"，没有"换尺度" |
| **高度混合（height blend）** | 两种地形按高度图取 max/soft-max 混，而不是线性 lerp | +1 次采样 | 没有（单材质） |
| **视差遮挡（POM）** | 按高度图沿视线步进偏移 UV，掠射角也有厚度 | 5–8 次采样 | **已有 R1**（5 步 + 自阴影），不必重做 |
| **三平面投影** | 陡壁按三个轴投影取权重，治拉伸 | +2 次采样 | 没有（陡坡 UV 会拉伸） |

---

## 4. 三档推荐（按「改动量 / 收益」）

| 档 | 做什么 | 收益 | 代价 | 我的建议 |
| --- | --- | --- | --- | --- |
| **A 最小** | 换 `Ground103`（或 `sandy_gravel`）+ `TILE_M` 改到 3.0 / 2.1 + 加**两尺度宏观变异** | 质感从"重采样石头"变"真土"；重复感显著下降 | 半天；+2 次采样 | **先做这个** |
| **B 中等** | A + 双材质高度混合（砾石 0.6 m 尺 + 细土 2.4 m 尺），按坡度/噪声掩膜 | 近景有"石缝里塞土"的层次 | 2–3 天；再 +1 次采样 | 值得做，但要先量帧 |
| **C 激进** | B + 陡壁三平面 + AI 生成专属火星尘材质 | 全场景一致 | 1 周；帧预算风险 | 暂缓 |

---

## 5. 验证口径（沿用 T4 那套）

1. `surface texture <0–1>` 同机位 A/B，`cloud freeze on` 后先拍一对控制帧，差必须为 0；
2. `python tools/debug/nearfield_texture_stats.py <关> <开>`：
   3×3 拉普拉斯能量与 5×5 局部 σ 必须显著上升，全幅均值变化 ≤ ±8 级；
3. 人眼：**不得**再出现「大小相近、方向对称的圆斑」；30 m 外不得看出网格；
4. 新资产必须写 `SOURCE.md`（URL、作者、许可、物理边长、处理脚本）。

---

## 6. 待拍板（**2026-11-29 已拍板，见 §7**）

1. 近景主材质选哪一张（`Gravel022` 保留 / `Ground103` / `gravel_floor` / `sandy_gravel` / 其它）；
2. 是否同时做「两尺度宏观变异」（§3 第一行）——不做的话换图只解决"近处 5 m"，远处依旧网格；
3. 程序化 / AI 两条路是否要试（M3 / M4），还是先把 M1 + M5 做到位。

---

## 7. 拍板结果与落地（2026-11-29）

| 问题 | 选择 | 理由 |
| --- | --- | --- |
| 近景主材质 | **`Ground103`**（ambientCG，CC0 1.0，3.0 m） | 唯一**真摄影测量**（`PBRPhotogrammetry`）的土体候选；`Gravel022` 是 `PBRProcedural`（扫描件重新拼贴），土体的连贯起伏被抹掉 ⇒ 近景读成"浮着一层石子" |
| 宏观变异 | **做**，与换图一起落地 | 3.0 m 图在 30 m 外每一格都是同一块石子；不做的活只解决了"近处 5 m" |
| 程序化 / AI（M3 / M4） | **暂不做** | 先把"实拍扫描 + 用法层"做到位；Material Maker / StableMaterials 两条路留档在 §2，需要时再回来 |

**落地记录**见 [`changes/2026-11-29-terrain-ground103-macro-variation.md`](../changes/2026-11-29-terrain-ground103-macro-variation.md) 与
设计文档 §6.6.4。实测读数（地球落地、45° 太阳、同机位）：

| 判据 | 读数 |
| --- | --- |
| 漂移基线（宏观层都为 0 的两次连拍） | 逐像素均差 **0.00**（`>2` 级 0.0%） |
| 宏观层 0 → 0.55 | 地面带均差 **6.85** 级、相对亮度中位 **3.45%**、64 px 块均差 2.57 |
| 宏观层 0 → 1.00 | 均差 **12.35** 级、相对亮度中位 **6.25%**（随强度单调 ⇒ 不是噪声） |
| 全幅明暗 | **+0.61%**（乘性归一，不应整体提亮） |

**仍待人工判读**：近景是否真读成土、30 m 外网格是否真的消失。
对照图：`.tmp-shots/t5/ab-macro-far.png`（macro 0 与 0.55 上下两幅）与 `.tmp-shots/t5/ab-macro-full.png`。

---

## 8. 盘点：到底收集了什么、在哪、怎么复用（2026-11-29 收尾）

> 负责人问「当前地形似乎是贴图？其他类型的地形贴图是否也收集了」——本节是这份清单的**资产账**，
> 与 §2 的候选表配套。**结论：只落地了土体一张；其余是候选 + 预览，不入库。**

| 类别 | 已收集的候选 | 形态 | 位置 | 是否入库 |
| --- | --- | --- | --- | --- |
| **土 / 干土（现用）** | `Ground103` | **PBR 完整套**（albedo + normal + 处理脚本） | `app/src/main/assets/ground/` | ✅ 入库（512² 两张 + `SOURCE.md`） |
| 土 + 苔 / 干泥 | `Ground068`、`brown_mud` | 预览图 + 元数据 | `.tmp-shots/survey/` | ❌ 未下载 PBR 套 |
| 砾石（细 / 大颗粒 / 双色） | `Gravel022`（旧主材质）、`Gravel023`、`Gravel024`、`gravel_floor`、`clean_pebbles`、`bicolour_gravel` | 预览图 + 元数据 | 同上 | ❌（`Gravel022` 曾转成 512² 灰度资产落在 `assets/ground/`，T5 换图时被 Ground103 覆盖，旧文件未保留） |
| 沙 / 沙砾 | `coast_sand_03`、`sandy_gravel` | 预览图 + 元数据 | 同上 | ❌ |
| 岩石 / 坡积 / 陡壁 | `Rocks011`、`cliff_side` | 预览图 + 元数据 | 同上 | ❌ |
| 远景（30–300 m） | `aerial_rocks_01`（80 m）、`aerial_grass_rock`（15 m） | 预览图 + 元数据 | 同上 | ❌ |
| 程序化（Material Maker） | `#82 Dirt 01`、`#228 Rocky ground`、`#74 Forest Ground`、`#153 Desert Sand`、`#73 Interesting Rock`、`#107 Simple Red Rock`、`#127 Hydraulic Erosion` | 预览图 | `.tmp-shots/survey/mm-*.png` | ❌ |
| AI（StableMaterials） | teaser + batch 045/093/046 | 预览图 | `.tmp-shots/survey/sm-*.png` | ❌（许可 `openrail`，落地前须逐条核对） |
| 用法参考 | UE macro/micro、视差遮挡、三平面 | 拼版图 | `.tmp-shots/survey/sheet-04-usage.png` | ❌ |

**为什么预览不入库**：`.tmp-shots/` 在 `.gitignore`（第 40 行），预览图合计 **16.63 MB**，
且都是**缩略对比图**而不是可用的 PBR 套；真正要落地时应下载原套并写 `SOURCE.md`，
按 `asset-sourcing.mdc` 的"来源可追溯"要求归档，不把缩略图当资产。

**怎么重取**（脚本已入库，环境变量/网络自备）：

```powershell
python tools/asset/fetch_texture_candidates.py   # 抓 ambientCG / Poly Haven 候选 + meta.json
python tools/asset/make_texture_sheets.py        # 生成 sheet-01…06 对比拼版
```

**多地形落地的最小路径**（与 §4 的 B 档一致，尚未做）：

1. 选定第二、第三张（建议先 **沙**（`sandy_gravel` 或 `coast_sand_03`）+ **岩**（`Rocks011` 或 `cliff_side`）），
   下载 PBR 套 → `assets/ground/` 各自子目录 + `SOURCE.md`；
2. 用**地貌省**（1–10 km 尺度，已有 `TerrainProvinceShader`）当选择器，不要按坡度硬切；
3. 两张图按高度 / 噪声掩膜做 **height blend**（+1 次采样），不要线性 lerp（会糊）；
4. 判据沿用 T4 那套：同机位 A/B、拉普拉斯与局部 σ、全幅均值 ≤ ±8 级、人眼无"大小相近的圆斑"；
5. 先在真机量 +1 采样的帧成本再决定是否叠第三张。

