# 修改报告：与 tellux 的视觉对齐 + 两项对外视觉决策拍板

- 日期：2026-11-28
- 触发：用户反馈（"开发方案要求视觉效果尽量和tellux对齐，两项决策由你选取视觉效果最好的"）
- 影响面：设计（`docs/design/tellux-visual-alignment.md` 新增、`tiled-terrain-path.md` 第 7/8/11/12/13 节改判、`generation-paths-inventory.md` 新增 `SURF-12`/`SURF-13`）· 需求（云的观感口径、地形细节来源）· 交接（新增本轮交接单）· 代码（**零改动**）

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增调研 | 无 | [`tellux-visual-alignment.md`](../design/tellux-visual-alignment.md)：从 tellux / three-geospatial 源码取出的全部云、大气、地形、影调参数与"No-Go 清单" | 本地克隆 `tmp/ref/tellux-repo@858bda3`、`tmp/ref/geospatial-repo@b012ad0`（两者均 MIT） |
| 2 | **决策：云的载体** | "先做 C-A（粒子层），C-B 只做最小探针，等拍板" | **C-B GPU 逐像素（8+2 步）为产品路径 `SURF-13`；C-A 降为兜底** | 顶点烘焙角分辨率 2.8°×0.45°（128×96）⇒ 云边物理上只能是直线段；用户要求"视觉最好" |
| 3 | **决策：地形细节来源** | "未来若要贴图化：可以接本地预烘瓦片图集" | **不引影像贴图；选片元程序化 + 解析法线 + 平滑裙边** | 三条平台事实（无 sampler 端口 / Unlit 无光照 / 无逐像素 alpha），见下文 §2.2 |
| 4 | 决策：路径是否同屏 | "建议不允许（未决问题 #6）" | **定：不允许 `tiled` 与 `SURF-2` 同屏** | 两套 `ε` 判定抢同一份上传预算，裙边与级别语义不同 |
| 5 | 判据 | `ε_target` 只有"2 px 起" | **2 px 起、目标 1 px**（对齐 tellux `errorTarget = 1`）；槽位 64 → 目标 96（受 P3 探针门控） | `tmp/ref/tellux-repo/src/types/terrain.ts` |
| 6 | 新增路径编号 | `SURF-12` 一条 | `SURF-12`（瓦片流地表）+ **`SURF-13`（云光栅步进）** | 云换了载体，已经不是同一条生成路径（按能力切，不按技术层切） |
| 7 | 影调 | 未讨论 | 平台**无后处理入口** ⇒ 不做 AgX / Bloom；改用**预补偿 LUT**（C56 六点实测曲线反解） | KB `05-observed-limits.md` C56、C79；KB `06-api-surface.md` §4.0.4 |

---

## 2. 每条变更的展开

### 2.1 决策 1：云的载体选 GPU 逐像素（C-B）

- **原来的设计**：`tiled-terrain-path.md` §7.3 原文——"**建议**：先做 C-A（低风险、可量），C-B 只做**最小可行性探针**，不排进本轮实施。理由：原则 2 要的是'云真的在动'，C-A 已经能给；C-B 是画质上限，不是通路前提。"
- **现在的设计**：
  - `SURF-13`（云穹顶换 `ShaderGraphMaterial` + `Custom Function`）为产品路径；
  - 形态与光照参数**逐项**照抄 tellux（见 §3 表）；
  - 载体参数：主步进 **8 步**（`perspectiveStepScale 1.05`）、向阳光学厚度 **2 步**、多散射 **3 阶**、`BlendingMode.ADD`；
  - `SURF-8`（烘焙穹顶）保留为 bundle 未就绪 / 真机性能不过门 / `cloud gpu off` 时的兜底，**必须自动退回且日志写明**。
- **为什么改**：
  1. 顶点烘焙的角分辨率是 **2.8° × 0.45°**（128×96 格，V10 实测），格间线性插值 ⇒ 云边恒为直线段。用户已在上一轮明确要求"天边云影的边缘是平直方正的，需要做柔边抗锯齿"——C-A 无法从根上解决，只能把直线段变细。
  2. tellux 的近景观感来自"逐像素 + 每帧演化"，这正是用户点名的两点（"近景效果非常好，根据视距逐级加载""体积云的粒子变化效果也很好"）。
  3. 用户本轮指令："两项决策由你选取视觉效果最好的"。
- **影响**：
  - `SURF-8` 的地位从"产品路径"降为"兜底"；
  - 新增组合根开关 `cloud gpu on|off`；
  - 云的外观接口需要一个"与载体无关"的契约（层参数 + 光照参数 + 时间），由两个实现共享；
  - 色调映射预补偿需要先探针确认 `ShaderGraphMaterial` 是否与 `UnlitMaterial` 同曲线（否则 T3 云会被带偏）。

### 2.2 决策 2：地形细节用程序化，不引影像贴图

> **2026-11-29 后续修正**：本小节的第 1 条依据（"没有 sampler 入口"）当时自己标了 `未核实`，
> 后被 `ADR-0024` P0（2026-11-20 实测：`ND_image_color3` → Custom Function 端口可逐像素取贴图）
> 与 T4/T5 的落地推翻。**现行口径**：允许**单张全局细节贴图**（只贡献相对亮度），
> 仍不做**逐瓦片影像 / 外部影像源**。见
> [`2026-11-29-detail-texture-channel-correction.md`](2026-11-29-detail-texture-channel-correction.md)
> 与现行设计 [`tiled-terrain-path.md`](../design/tiled-terrain-path.md) §8.1 / §8.1.1。
> 本节其余内容保留为当时的决策记录，不回改。

- **原来的设计**：`tiled-terrain-path.md` §8 原文——"未来若要贴图化：瓦片 ID 已经和 Cesium 的四叉树同构，**可以直接接本地预烘的瓦片图集**（不需要网络）。"
- **现在的设计**：明确**不做**贴图化。近景对齐点改为三项：**几何密度（`ε_target` 1 px）+ 解析法线 + 平滑裙边法线**。
- **为什么改**（三条平台事实，任一都足以否掉）：
  1. `Custom Function` 的端口只有 `float` / `float3` / `color3f`，没有 sampler 入口（KB 06 §4.0.4；**标 `未核实`，按不能设计**）；
  2. `UnlitMaterial.setBaseColorTexture` 能挂贴图，但 Unlit **无光照** ⇒ 晨昏线消失（KB 06 §4.0.10.1）——这会让原则 1 的欠账变成画面缺陷；
  3. `ShaderGraphMaterial` 拿不到逐像素 alpha（KB 06 §4.0.4.0），贴图混合层做不了。
- **影响**：
  - 与 tellux 近景的差距被**限定在"反照率细节"一项**，LOD 平滑度、法线明暗、地平线接缝都可以对齐；
  - 验收清单里"反照率细节不如 tellux"**不作为失败判据**（写进对齐规格 §6）。

### 2.3 决策 3：`tiled` 与 `SURF-2` 不同屏

- **原来的设计**：未决问题 #6，我给的只是"建议不允许"。
- **现在的设计**：**定死不允许**。切换是整条换（调试开关），不做"近处 tiled / 远处 ring"的空间混合。
- **为什么**：两条路径的 `ε` 判定口径不同（一个是屏幕空间误差、一个是环半径），同屏会争同一份"每帧 2 建 1 传"预算，且裙边高度基准不同 ⇒ 交界处必然出现缝或双份几何。这类问题排查成本远高于收益。

### 2.4 对齐规格本身（新增文档）

`tellux-visual-alignment.md` 把"尽量对齐"拆成六张可执行表：云的六步链路、层参数表、光照参数表、
与现状的逐项差、地形四要素、影调与曝光。核心可复用数值（原文出处见该文档 §9）：

| 类别 | 值 |
| --- | --- |
| 云层 | 低云 750 m / 650 m / 密度 0.2；中云 1000 / 1200 / 0.2；高云 7500 / 500 / **0.003**（且不投影、无细节） |
| 剖面 | `linear 0.75 + const 0.25`；形状 `1 − (2h^0.35 − 1)²`；覆盖 `factor = 1 − coverage·shape` |
| 尺度 | 天气图 1/100 球面 UV（≈700 km）、形状 3.3 km、细节 167 m、湍流 20 次重复 + **350 m 位移** |
| 光照 | 双瓣 HG `(0.7, −0.2)` mix 0.5；Powder 0.8 / 150；天空光 1；地面反弹 1（albedo 0.3）；多散射 8 阶（我们 3 阶） |
| 地形 | `errorTarget 1`；`generateNormals`；`toCreasedNormals(30°)`；`smoothSkirtNormals`；裙边 = 瓦片误差 |
| 影调 | AgX；曝光 5；Bloom 阈值/强度 1/半径 0.85；夜间月光 0.18 / 环境 0.08 / `#9bbcff` / 过渡 `[-0.08, 0.05]` |

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/tellux-visual-alignment.md`](../design/tellux-visual-alignment.md) | **新增**：参数、公式、No-Go 清单、三项前置探针、可量验收 |
| [`design/tiled-terrain-path.md`](../design/tiled-terrain-path.md) | 状态改"两项决策已定"；§7.2/§7.3 从"可行性门"改为"决策 + 兜底"；§8 拆成 8.1 决策与三条平台事实；§11 P3 加 1 px 目标；§12 未决 5/6 结案并补三项探针 |
| [`design/generation-paths-inventory.md`](../design/generation-paths-inventory.md) | 总表加 `SURF-12` / `SURF-13`；`SURF-8` 标"降级为兜底"；§2.3 加两条要点；缺口表 4/5 改为"方案已定" |
| [`design/README.md`](../design/README.md) | 新增对齐规格条目；`SURF-1`…`SURF-11` 更新为 `…SURF-13` |
| [`changes/README.md`](README.md) | 本报告索引一行（并去掉同一条重复的两行） |
| [`glossary.md`](../glossary.md) | 新增 5 个词：云层组、形状腐蚀、覆盖度映射、云影级联图、预补偿 LUT |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 源码核对 | 全部数值逐文件核对（`CloudLayers.ts` / `CloudsMaterial.ts` / `CloudsEffect.ts` / `qualityPresets.ts` / `clouds.glsl` / `clouds.frag` / `types/terrain.ts` / `TileCreasedNormalsPlugin.ts` / `toneMapping.ts` / `invertToneMapping.ts` / `photometric.ts` / `atmosphere-example.ts`），文件与提交号见对齐规格 §9 | 已在源码中确认 |
| 代码改动 | **零**（本轮只收集资料 + 写方案） | — |
| 能否编译 / 能否出图 | 未验证（`SURF-13` 还没写） | 未验证 |
| 真机帧时间 | 未验证，且**模拟器测不出来**（KB C70：模拟器 GPU 0%、帧间隔被 CPU 打满） | 未验证 |

---

## 5. 未决问题

1. **`Custom Function` 能否采样贴图**（探针 P1）。失败不阻塞：方案已按"纯程序化噪声"设计。
2. **`ShaderGraphMaterial` 是否与 `UnlitMaterial` 走同一条色调映射曲线**（探针 P2）。这条决定预补偿 LUT 能不能用到 T2/T3 上。
3. **1 px 误差下的叶块数与建块耗时**（探针 P3）。不过门就回 2 px。
4. **真机性能**：8 步 × 2 次程序化噪声在 XR2 Gen 2 上是否站得住 —— 模拟器无法回答（KB C70），必须真机。
5. 云量的**映射语义**变了（tellux 的 `coverage` 只移动 remap 窗口，我们的 `coverage` 是"云量"）：
   不能照搬 0.3/0.35，要先用"云面积占天空比例"标定一档，并截图确认观感方向。

---

## 6. 收尾补录（同日，第二轮）：Cesium 放弃 + 近景材质/贴图方案吃透

### 6.1 Cesium 路径正式放弃

| 项 | 结论 |
| --- | --- |
| 能否用 Cesium ion token 下载地球数据商用 | **不能**。ion 资产按订阅授权，免费档不含商用再分发；OSM Buildings 之类还叠加 ODbL（署名 + 相同方式共享） |
| 技术上是否可行 | 即使授权谈下来也不可行：`Custom Function` 无贴图采样入口，`ShaderGraphMaterial` 无逐像素 alpha（KB 06 §4.0.4） |
| 决定 | **不做**。`SURF-12` 的数据源只有程序化高度场 + 程序化反照率 |

写入位置：[`tellux-visual-alignment.md`](../design/tellux-visual-alignment.md) §4.6、
[`tiled-terrain-path.md`](../design/tiled-terrain-path.md) §12（已定项）与 §13（禁止项）。

### 6.2 tellux 近景地形材质 / 贴图方案：拆解结论

新增 [`tellux-visual-alignment.md`](../design/tellux-visual-alignment.md) §4.3–§4.5，五步数据流 + 五个此前忽略的事实：

| # | 事实 | 出处 |
| --- | --- | --- |
| T1 | 地表**几乎是纯漫反射**：`roughness 1` / `metalness 0` / `roughnessMap` 默认关 | `SurfaceSettings.ts`、`materialMode.ts`、`ViewerOptionsResolver.ts` |
| T2 | 反照率是**逐瓦片独立**的 256² 合成图（`imageryResolution: 256`），最多 10 层 | `ImageryOverlayFactory.ts`、`overlayDayNight.ts` |
| T3 | **影像分辨率参与 LOD**：`影像 ε = max(宽,高)/resolution ÷ (距离·sseDenominator)` | `WebGPUTerrainOverlayPlugin.ts` |
| T4 | 每层影像按**昼夜**改透明度，`sunDot` 过渡 `[-0.08, 0.05]` | `overlayDayNight.ts` |
| T5 | 单层影像走**快路径**直接赋 `material.map`，并修 ImageBitmap 的 `flipY` | `WebGPUTerrainOverlayPlugin.ts` |

**最重要的一条**：tellux 近景的优势是**真实影像的信息量 + 几何法线 + 空气透视**，不是材质模型高级。
因此下一轮**不要**为了"对齐 tellux"去上 PBR —— 那是无效工作。

### 6.3 由此新增的两项实施内容（M1 / M2）

| # | 内容 | 为什么 |
| --- | --- | --- |
| **M1** | 细节八度的 `fwidth` 带宽限制（= 抗锯齿 + "细节 ε" 判据二合一） | 替代纹理 mip；同时把 tellux 的 T3 翻译成我们的口径 |
| **M2** | 曲率 AO（`∇²h` 二阶差分，钳到 `[0.55, 1.12]`） | 补影像里天然存在的沟谷阴影 |

两者**不加端口、不新增分片**，挂在 `SURF-3` 的片元上，随地形 P3/P4 验收；
判据见 [`tiled-terrain-path.md`](../design/tiled-terrain-path.md) §8.2。

### 6.4 文档同步（第二轮）

| 文档 | 改了什么 |
| --- | --- |
| [`design/tellux-visual-alignment.md`](../design/tellux-visual-alignment.md) | 新增 §4.3（五步数据流 + T1–T5）、§4.4（我们的等价物 + 不做的四项）、§4.5（细节 ε）、§4.6（数据源决策）；§0 结论表加"地形材质"行；§9 源码索引加材质/贴图一行；§10 范围加外部数据源与 M1/M2 归属 |
| [`design/tiled-terrain-path.md`](../design/tiled-terrain-path.md) | §8.1 表格与结论改写（`roughness 1` 事实、细节 ε）；新增 §8.2 材质契约 + M1/M2 判据 + 明确不做；§11 P4 并入 M1/M2；§12 加两条已定项；§13 加 Cesium 禁令 |
| [`changes/README.md`](README.md) | 本报告行更新为"含 Cesium 放弃 / 材质方案" |
| 全库历史文档 | 修 44 条坏链（相对深度、模块改名、报告改名、仓外路径），见 §6.5 |
| 交接 | 新增 [`handover/handoff-2026-11-28.md`](../handover/handoff-2026-11-28.md)（含下一轮分片实施顺序与验收判据） |

### 6.5 验证（第二轮）

| 手段 | 结论 |
| --- | --- |
| 源码核对 | `ImageryOverlayFactory.ts` / `overlayDayNight.ts` / `TilesetModelPlugins.ts` / `WebGPUTerrainOverlayPlugin.ts` / `materialMode.ts` / `SurfaceSettings.ts` / `ViewerOptionsResolver.ts` 全读 |
| 现状对照 | `terrainChunk.glsl` 的 T3 常量（细节 2/8 m、颗粒 0.5 m、伪 AO 0.80/1.12、细节淡出 4–14 km）逐条对照写入 §4.4 |
| 代码改动 | **零** |
| 索引 / 链接 | `tools/index/build_index.py --check` 通过；`tools/env/check-doc-links.py` **坏链 44 → 0**（顺手修了历史坏链：相对深度多退一层、`universe→porthole` / `flight→drive` 模块改名、`BUG-0121/0204/0156/0127/0005` 与 `2026-11-08` 报告改名、`hud-deck→navigation-hud`、仓外 `labs/` 改纯文本） |
