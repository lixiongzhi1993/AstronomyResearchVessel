# companion / 蜂鸟代理体：来源、许可与加工记录

> 状态：**已入包，未接线**（`HummingbirdCompanion` 领域代码还没有加载它的那一行）。
> 选型结论见 [`ADR-0033`](../../../docs/architecture/ADR-0033-hummingbird-companion.md) §2.1c，
> 加工计划与验收判据见 [`docs/plans/2026-12-08-hummingbird-asset-swap.md`](../../../docs/plans/2026-12-08-hummingbird-asset-swap.md)。

## 1. 许可（必须遵守）

| 项 | 值 |
| --- | --- |
| 原作品 | “Hummingbird – Rigged, 6 Animations (Open Bill)” by **Animal Animator** |
| 来源 | <https://sketchfab.com/3d-models/hummingbird-rigged-6-animations-open-bill-d9b448ac1025485e843d54bebf35390a> |
| 许可证 | **CC BY 4.0**（可商用，**必须署名**） |
| 署名文本（交付时须出现在应用内「关于」页与制作名单） | `"Hummingbird – Rigged, 6 Animations (Open Bill)" by Animal Animator (Sketchfab), CC BY 4.0, decimated & repacked` |
| 是否改过模型 | **是**：去掉 3 个道具网格、三角面 52,622 → 19,993、贴图降采样与重编码、整体旋转 90° 并缩放到 0.132 m；v2 另重画了喉部贴图（§6）；v3 另改了羽毛材质的粗糙度 / 金属度与贴图对比度（§7） |
| 获取日期 | 2026-12-08（负责人从 Sketchfab 下载，zip 存于 `docs/hummingbird-rigged-6-animations-open-bill.zip`） |
| 加工脚本（可复现） | `tools/asset/build_hummingbird_aa.py`（减面 / 归一化）、`tools/asset/repaint_hummingbird_gorget.py`（火喉贴图）、`tools/asset/gloss_hummingbird_plumage.py`（材质提亮 + 对比度）、`tools/asset/measure_hummingbird_gorget.py`（只读量差） |

## 2. 文件

| 文件 | 大小 | 内容 |
| --- | --- | --- |
| `hummingbird_aa_v3.glb` | 2,591,348 B（2.47 MiB） | **当前交付件**：v2 的几何 / 骨骼 / 片段逐字节不变，只把羽毛材质提亮一档（粗糙度 0.407 → 0.294、金属度 0 → 0.12）并把贴图对比度 +10%（§7） |
| `hummingbird_aa_v2.glb` | 2,548,552 B（2.43 MiB） | **上一版**：v1 的几何 / 骨骼 / 片段逐字节不变，只重画了 basecolor 与 roughness 两张贴图（火喉，§6） |
| `hummingbird_aa_v1.glb` | 2,602,996 B（2.48 MiB） | **回退基准**：未重绘的原样件，4 个网格、4 个材质、3 张贴图、58 骨、6 段片段 |

## 3. 实测读数（GLB JSON chunk 直读，2026-12-09）

| 项 | 读数 | 判据（计划里的编号） |
| --- | --- | --- |
| 三角面 | **19,993** | V3 ≤ 20,000 ✓ |
| 顶点 | 11,951 | — |
| 骨骼 | **58**（`skins[0].joints`） | V1 ≤ 72 ✓ |
| 每顶点权重 | 4（`JOINTS_0` / `WEIGHTS_0`） | 平台只取 top4 |
| 材质 | **4**：`HB_Plumage`（带 albedo+normal+MR）/ `HB_Keratin` / `HB_Mouth` / `HB_Tongue` | V4 ≤ 2 ✗（**已接受偏离**：3 个无贴图的常数材质，switch 成本低于做 UV 图集） |
| 贴图 | 3 张 JPEG：`basecolor 1024²`(438 KB) / `normal 1024²`(715 KB) / `metallicRoughness 512²`(92 KB) | V5 ≤ 2048²、总量 ≤ 8 MB ✓ |
| 片段 | 6 段：`01_Hover_Idle_Loop` / `02_Forward_Flight_Loop` / `03_Perched_Idle_Loop` / `04_Takeoff` / `05_Landing` / `06_Flower_Feeding` | V2 ✓ |
| 包围盒 | 翼展 **0.132 m**，底面 `y = 0` | V6 ✓ |
| 朝向 | 喙朝 **+Z**、+Y 向上 | 与 Stage 的 −Z 正前方差 180°：接线时按 yaw 180° 摆，**不要改资产** |
| 上下喙 | **两条独立网格**（`UpperBill_Mesh` / `LowerBill_Mesh`） | 能张嘴说话，不依赖任何一段片段 |

## 4. 与原件的差异（换装时动了什么）

| 动作 | 细节 | 为什么 |
| --- | --- | --- |
| 去掉道具 | 删掉 `Prop_Perch` / `Prop_TrumpetFlower` / `Prop_TrumpetFlower_Stem` 三个**网格节点** | 原件的花枝会跟着鸟一起入包，占面数与显存 |
| 减面 | `gltf-transform simplify --ratio 0.4444 --error 0.0015`（52,622 → 19,993） | 一体机预算；权重、顶点色、UV 接缝都保留 |
| 贴图降采样 | normal 2048²→1024²、basecolor 2048²→1024²、roughness 512²，JPEG q90–92 | 原件 2K PNG 光法线就 6.7 MB，直接进包不可接受 |
| 归一化 | 绕 Y 轴 −90°（喙朝 +Z）、最长轴缩到 0.132 m、底面抬到 `y = 0` | 与 `vinish_*` 同口径，运动学参数不用改 |
| 保留 | 58 骨全部、6 段片段全部、每顶点 4 权重 | 换装的全部意义就在这三样 |

## 5. 已知缺口

| 缺口 | 影响 | 现在怎么处理 |
| --- | --- | --- |
| **红喉（gorget）没有 `KHR_materials_iridescence`** | 喉部是贴图上的红，随角度变化的高光来自 roughness 贴图与法线，不是真正的结构色 | v2 已把喉部粗糙度从 0.51 压到 0.24，v3 再整体 ×0.70（喉部约 0.17）+ 金属度 0.12（§7），掠射角有稳定高光；真机上若仍"喉部不亮"再考虑加扩展（PICO 引擎是否支持该扩展**未验证**） |
| 4 个材质 vs 计划里的 ≤2 | 多 2 个 draw call（Keratin/Mouth/Tongue 都是常数材质） | 已评估：这三个材质没有贴图，合并收益小于做图集的代价 |
| 贴图 1024² 而非 2048² | 贴近看羽轴细节会略糊 | 13 cm 的鸟在 0.55 m 处只占约 13° 视野，实测 A/B 已拉开与原 512² 件的差距（见下） |

## 6. 火喉重绘（v2，2026-12-09）

负责人对 v1 的评价是「羽毛颜色光泽太差」，指定**本地 0 额度**方案：不动几何与动作，只把红喉推成火喉观感。

```powershell
python tools\asset\repaint_hummingbird_gorget.py   # 出 hummingbird_aa_v2.glb
python tools\asset\measure_hummingbird_gorget.py   # 只读量差，不写文件
```

**喉部区域怎么定**：不看贴图颜色，用 3D 位置 + 法线在 UV 空间栅格化出掩码
（`x ∈ [0.120, 0.672]`、`y ∈ [0.040, 0.375]`、`|z| ≤ 0.240`、`normal.y ≤ 0.45`、`normal.x ≥ −0.50`），
再乘一道**羽毛红色度软门**（`redness = (R − max(G,B)) / R` 过 `smoothstep(0.08, 0.34)`），
让改色严格贴在原有羽枝轮廓上，不出现几何矩形硬边。

| 指标（喉部掩码 19,230 像素） | v1 | v2 | 变化 |
| --- | --- | --- | --- |
| `R − G`（红喉感） | 62.45 | **106.53** | +44.08 |
| 彩度 `max − min` | 64.27 | **122.96** | +58.68 |
| 亮度（Rec.601） | 31.03 | **74.69** | +43.66 |
| 粗糙度（掩码均值） | 0.510 | **0.238** | −0.272 |

> HSV 饱和度是 0.886 → 0.817（**下降**）：原喉部像素接近黑，`S = (max−min)/max` 会被黑底放大。
> 判"红不红"看 `R−G` 与彩度，不要看 HSV 饱和度 —— 第一版按"深红"取值（`168,16,34`）
> 正是被这个指标骗了：彩度上去了，模型查看器里的喉部却更暗更闷（那一版已废弃，未入包）。

**只改了什么**：几何 / 骨骼 / 蒙皮 / 6 段片段 / 法线贴图**逐字节一致**（逐 `bufferView` 比对，
差异只有 basecolor 与 roughness 两个 view）。材质定义、节点、场景 JSON 全部相同。

**没做的**：`KHR_materials_iridescence`（引擎支持未验证）；贴图分辨率提升（v1 就是 1024²；
要更细得回原件 2048² 重新过一遍 `build_hummingbird_aa.py`）；喉部各角度虹彩流动（要真机着色器）。

## 7. 材质提亮 + 对比度 +10%（v3，2026-12-09）

负责人在查看器里看过 v2 后给了两条口径：「羽毛光泽度更高一点（带一点点金属反光的感觉即可）」
「颜色对比度也增加 10%」。仍然走**本地 0 额度**路线：不动几何与动作，只改材质。

```powershell
python tools\asset\gloss_hummingbird_plumage.py             # 出 hummingbird_aa_v3.glb
python tools\asset\gloss_hummingbird_plumage.py --dry-run   # 只报读数
```

| 项 | v2 | v3 | 做法 |
| --- | --- | --- | --- |
| 粗糙度（贴图均值 / p50） | 0.407 / 0.525 | **0.294 / 0.368** | G 通道 × 0.70，下限 0.05 |
| 金属度 | 0（`metallicFactor = 0`） | **0.12** | 写进贴图 **B 通道**，`metallicFactor` 改 1.0 |
| 基色亮度标准差（UV 覆盖区） | 57.31 | **62.85（+9.7%）** | 绕覆盖区亮度均值（133.7）旋转 ×1.10 |
| 基色 `R − G`（覆盖区均值） | 16.22 | **17.72（+9.2%）** | 同上，逐通道 ⇒ 彩色更彩 |
| 过曝像素（≥254） | — | **0.001%** | 旋转后几乎不裁顶 |

**三个必须记住的坑**：

1. **金属度不能只改 `metallicFactor`**。v2 的 roughness 贴图是灰度图（R = G = B = 粗糙度），
   金属度 = `metallicFactor × B`；只把 factor 改成 0.12，等于"亮面不金属、暗面更金属"。
   v3 因此把 B 通道单独写成 0.12，并把 R 写到 255（本材质没有 `occlusionTexture`，不参与着色）。
2. **这张贴图的 JPEG 必须关色度下采样**（`subsampling=0`）。G = 粗糙度、B = 金属度 是两个
   互不相关的通道，4:2:0 会把 B 糊到 2×2 块上，画面出现"光斑跟着羽枝跑"。这也是体积从
   50 KB 涨到 92 KB 的原因。
3. **对比度绕"覆盖区均值"而不是绕 0.5**。本件主体偏暗（覆盖区亮度均值 133.7/255），
   绕 0.5 旋转会把整只鸟压暗 —— 与上一轮"不要压暗"的结论冲突。

**渲染读数**（`tools/cockpit/render_preview.py`，yaw −110° / pitch −12°，1000 px，鸟体像素）：

| 指标 | v2 | v3 |
| --- | --- | --- |
| 亮度均值 | 125.41 | 121.32（−3.3%，金属度吃掉 12% 漫反射） |
| p99 − p50（高光对比） | 50.36 | **53.46（+6.2%）** |
| 高光像素 > 200 | 0.07% | **0.15%（翻倍）** |
| 饱和度均值 | 0.1565 | **0.1703（+8.8%）** |
| 饱和度 p95 | 0.4217 | **0.4527（+7.3%）** |

> 这个渲染器**不吃法线贴图**，也没有 IBL，所以它给的是"材质参数变了多少"的下界；
> PICO 引擎里低粗糙度 + 轻金属在环境光下的反射会更明显。真机效果**未验证**。

**A/B 图**：`tools/asset/out/hummingbird_ab/AB_v2_v3.png`（整只）、`AB_head_v2_v3.png`（头部特写）、
`AB_diff_v2_v3.png`（逐像素差 ×3.5，改动占 21.4% 像素）。

---

## 8. 机械蜂鸟候选 `hummingbird_robot_v1.glb`（2026-12-10）

负责人 2026-12-10 的判断是「当前翠鸟的模型可能不太符合游戏的飞船科幻设定」，
指定改用 robotanimator 的机械蜂鸟。本目录因此多了一件**机械版**候选：

| 项 | 值 |
| --- | --- |
| 文件 | `hummingbird_robot_v1.glb`，4,378,208 B（4.18 MB） |
| 三角面 | **18,336** |
| 网格 / 图元 | 10 / 10（draw call 10，原件 40 网格 / 160 图元） |
| 材质 / 贴图 | 9 / 23 张（编码后 1.87 MB） |
| 骨骼 | **80**（`HummingbirdRig`），每顶点 4 权重 |
| 片段 | 6 段，名字与 `CompanionClip` 逐字一致（无需改枚举） |
| morph | 4 个目标保留（`Pulse_0..3`，由片段驱动） |
| 包围盒 | 0.108 × 0.078 × **0.132** m（最长轴 = 喙→尾），底面 `y = 0` |
| 朝向 | 喙朝 **+Z** ⇒ `CompanionSpec.MODEL_YAW_OFFSET_RADIANS = π` **不用改** |
| 许可 | **CC BY 4.0（可商用，必须署名）**，2026-12-10 从 Sketchfab 公开 API 核实（`license.label = CC Attribution`、`slug = by`、`url = creativecommons.org/licenses/by/4.0/`）。打包界面前必须在「关于」页放上 §8.1 的四行署名 |
| 署名文本 | 见下 §8.1；作者另有 **No AI Training** 声明，本项目只做几何 / 材质加工，不用于训练 |

来源、许可核实取证、加工流水线（`tools/asset/build_hummingbird_robot.py`）、两处偏离
（9 材质 / 80 骨）与未验项全部记在
[`tools/asset/candidates/robotic_hummingbird_v4/SOURCE.md`](../../../tools/asset/candidates/robotic_hummingbird_v4/SOURCE.md)；
换装的设计口径见
[`docs/changes/2026-12-10-mechanical-companion-bird.md`](../../../docs/changes/2026-12-10-mechanical-companion-bird.md)。

### 8.1 署名文案（切 `ASSET_PATH` 时必须同步落到「关于」页）

```text
Companion bird: "Robotic Hummingbird V4 - Camera Eyes & Turbine"
by robotanimator — https://robotanimator.org/
Licensed under CC BY 4.0 — https://creativecommons.org/licenses/by/4.0/
Modified: decimated, materials consolidated, retextured, rescaled.
Rig & animation base: Animal Animator — https://animalanimator.com/
```

**上一件的三个 v1/v2/v3 文件继续保留**：许可已确认、画面已 A/B 过，是唯一的回退基准。
两件共用一套 `CompanionClip` 片段名，切换只需要改 `CompanionSpec.ASSET_PATH` 一行。

