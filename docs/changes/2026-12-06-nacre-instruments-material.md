# 修改报告：两件乐器的材质从「透明水晶」改为「贝母 / 珍珠」

> **⚠️ 已推翻（2026-12-06 同日）**：用户随后改回透明，并要求补「光线折射」，见
> [`2026-12-06-crystal-refraction-instruments.md`](2026-12-06-crystal-refraction-instruments.md)。
> 本文的「贝母 / 珍珠」结论只作历史记录，**不是现行设计**；现行资产是
> `crystal_piano_v2.glb` / `crystal_pipa_v2.glb`（透明 + 透射 + 体积吸收 + 清漆）。

- 日期：2026-12-06
- 触发：用户反馈（否掉第一版的透明材质）
- 影响面：需求 · 设计 · 代码（`tools/asset/`，无 Kotlin 改动）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 材质 = 晶莹剔透的水晶 / 钻石（**半透明**，靠折射与透光） | 材质 = **像贝壳内壁（贝母）或珍珠**：不透明、高光泽、带柔和晕彩 | 用户 2026-12-06 原话：「不是要透明材质，而是像贝壳内壁，或者珍珠一样闪亮反光的材质」 |
| 2 | 设计（材质参数） | `alphaMode=BLEND`、`baseColorFactor.a=0.55`、`roughness=0.06`、自发光贴图 | **不写 `alphaMode`**（缺省 `OPAQUE`）、`baseColorFactor=[1,1,1,1]`、`roughness=0.08`、`metallic=0`、`doubleSided=true`，**取消自发光贴图** | 同上；贝母是介质不是玻璃，没有透射项 |
| 3 | 设计（贴图） | 10 格冰蓝色板图集 | **12 格连续晕彩带**（蜜桃粉 → 薄荷青 → 蓝紫）+ 阴影腔 + 白键 + 黑键 + 香槟金属；每格内沿对角线继续走色相，并叠 ±1% 生长纹 / 片层带 | 贝母的干涉色是连续过渡；纯色板会读成"彩色塑料拼贴" |
| 4 | 设计（晕彩分格依据） | 无（透明材质不需要） | 每个顶点按**法线高度 → 晕彩带位置**取格（`retint_to_nacre`），再叠 ±0.35 格由面心位置算的确定性微扰 | glTF 标准 PBR 没有角度相关色相；法线分带是静态近似，见 §2.3 |
| 5 | 代码 / 资产命名 | `tools/asset/build_crystal_instruments.py`、`crystal_piano_v1.glb`、`crystal_pipa_v1.glb` | `tools/asset/build_nacre_instruments.py`、`nacre_piano_v1.glb`、`nacre_pipa_v1.glb` | 名字必须说清是什么（`coding-standards`）；旧名会让人以为还是水晶 |
| 6 | 预览渲染 | 逐面 alpha 混合（半透明叠色） | **不透明**着色：漫反射 + 菲涅耳环境反射 + 窄高光 + Reinhard 压缩 | 透明混合会掩盖"不透明材质"的实际观感，预览失真 |

## 2. 每条变更的展开

### 2.1 材质口径：从"透明"到"实体光泽"

- **原来的设计**（本脚本 2026-12-06 第一版，文件头 §水晶材质怎么给）：
  `alphaMode = BLEND`、`baseColorFactor` 的 alpha ≈ 0.55、`roughness = 0.06`，
  设计意图写的是"切割过的水晶"，靠半透明与低粗糙度表现折射感。
- **新的设计**：`OPAQUE` 实体材质。
  - `roughness = 0.08`：贝母内壁几乎能照出人影，反射必须是**锐利亮带**而不是雾面；
    0.08 配合 1024² 的 ±1% 生长纹，亮带里会"闪"出细纹，这是"珍珠感"的主要来源。
  - `metallic = 0.0`：贝母是碳酸钙 + 蛋白质的介质，给金属度会丢掉底色并让它在没有环境贴图时发黑。
  - `doubleSided = true`：琴盖 / 音板 / 音箱壳都是薄片，单面剔除会从背面看穿。
- **为什么改**：用户看到第一版后明确否掉透明，指出要"像贝壳内壁或珍珠一样闪亮反光"。
  这两类参考物都是**不透明**的：光泽来自 Fresnel 反射与细密层状纹理，不是透射。
- **影响**：`tools/asset/build_nacre_instruments.py` 的 `apply_nacre_material`；
  资产里的 `images` 从 2 张（底色 + 自发光）降为 1 张。
- **没覆盖的**：真机 / 模拟器的实际 PBR 观感（见 §4）。

### 2.2 贴图：12 格连续晕彩带

- **原来的设计**：10 格冰蓝常数色（`ICE_BRIGHT / MID / DEEP / EDGE / WARM`），
  每格一色，靠半透明叠加显得通透。
- **新的设计**：
  - 0–11 格是**同一条连续曲线**的 12 段：`position = (tile + 0.65·u + 0.35·v) / 12`
    → `nacre_color_at(position)`，相邻格边界颜色相等，所以面上不会出现色块接缝；
  - 曲线：蜜桃粉 `(1.000, 0.815, 0.775)` → 薄荷青 `(0.790, 0.980, 0.900)` → 蓝紫 `(0.800, 0.845, 1.000)`，
    再与象牙白 `NACRE_BASE` 按 0.62 : 0.38 混合（保持高明度）；
  - 每格叠 **生长纹**（对角高频，±1.2%）与 **片层带**（低频横向，±0.8%），
    这两项就是"贝壳片层"的视觉特征；
  - 12 阴影腔、13 白键（瓷白）、14 黑键（黑曜石般深色亮面）、15 香槟金属（弦 / 琴马 / 踏板）。
- **为什么改**：常数色板在低模壳片上会读成"塑料拼贴"；连续色相才能读出"同一块贝壳在不同起伏上的干涉色"。
- **影响**：`paint_nacre_atlas` / `nacre_color_at` / `_nacre_band_tile` / `_nacre_tile`；
  几何里的旧槽位常量（`TILE_ICE_*` / `TILE_GOLD` / `TILE_STRING`）全部替换为
  `TILE_BODY_SHELL`（待重分配）、`TILE_SHADOW`、`TILE_METAL`。
- **没覆盖的**：真实薄膜干涉的角度色相流动（见 §2.3）。

### 2.3 晕彩分格：法线近似，不是真干涉

- **新的设计**：`retint_to_nacre` 为每个顶点算
  `position = 0.5·(n.y + 1) + 0.12·n.x − 0.08·n.z + 0.35·sin(p · (31.7, 47.3, 23.9))`
  → 落到 12 格之一。朝上的面偏蓝紫、侧壁偏青、朝下的面偏蜜桃粉。
- **为什么这么做**：真正随视角变化的干涉色要么 `KHR_materials_iridescence`，要么自写着色器
  （按 `gpu-dual-path` 要另做真机版）。**同日晚些时候已确认引擎的 glTF 导入器认识该扩展并补上**
  （见 [`2026-12-06-nacre-true-iridescence.md`](2026-12-06-nacre-true-iridescence.md)）；
  本节这条"法线分带"继续保留，充当**不支持扩展时的兜底底妆**。
- **不变式**：晕彩只作用于壳体面。琴键（13 / 14）、金属（15）、阴影腔（12）不参与重分配，
  否则黑白键会被染成彩色。
- **没覆盖的**：视角相关的颜色流动（真干涉）；若要做，属新任务，不是本次的修补。

### 2.4 命名与输出目录

- **原来的设计**：`build_crystal_instruments.py`，输出 `tools/asset/out/crystal_instruments/`。
- **新的设计**：`build_nacre_instruments.py`，输出 `tools/asset/out/nacre_instruments/`；
  资产名 `nacre_piano_v1` / `nacre_pipa_v1`，预览 `nacre_*_preview.png` / `nacre_*_views.png`。
- **为什么改**：材质换了，名字必须跟着换，否则接入时会把"贝母"当"水晶"用。
- **影响**：旧目录 `tools/asset/out/crystal_instruments/` 已删除（`out/` 在 `.gitignore` 里，
  不是仓库内容，不入库）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `tools/asset/build_nacre_instruments.py` 文件头 | 需求口径、材质说明、坐标表、诚实边界（法线近似）全部按贝母重写 |
| `docs/changes/README.md` | 本报告加一行索引 |
| `docs/changes/2026-12-06-nacre-instruments-material.md` | 本文件（新建） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `python tools/asset/build_nacre_instruments.py` | 两件重建成功：钢琴 1 744 面 / 1.524×1.778×2.075 m / 869.6 KB；琵琶 872 面 / 0.320×1.024×0.126 m / 803.4 KB | 离线工具已验证 |
| `tools/tripo3d/validate_glb.py` 的 `check()` | 两件均 0 个问题：1 材质 / 1×1024² / ≤8 000 面 / `skins=0` / 无非 1.0 节点缩放 | 离线工具已验证 |
| 读回 GLB 的 `materials[*]` | `{"baseColorTexture":0,"baseColorFactor":[1,1,1,1],"roughnessFactor":0.08,"metallicFactor":0}` + `doubleSided:true`，**无 `alphaMode` 字段** | 离线工具已验证 |
| 模型查看器（three.js + PMREM 环境 + ACES） | 钢琴 / 琵琶都读成高光泽浅彩（粉→青→紫）实体，键区保持黑白；截图见 `tools/asset/out/nacre_instruments/` 的软光栅版本与查看器截图 | 桌面查看器已验证 |
| 模拟器 / 真机 | 未接进工程，未渲染 | 未验证 |

## 5. 未决问题

1. **真干涉要不要做**：**已做**（用户 2026-12-06 选定）。GLB 已补 `KHR_materials_iridescence`，
   引擎导入器认识该扩展（二进制证据），桌面查看器已看到色相变化；设备出画仍 `未验证`。
   详见 [`2026-12-06-nacre-true-iridescence.md`](2026-12-06-nacre-true-iridescence.md)。
2. **是否需要环境贴图**：`roughness=0.08` 在只有一盏平行光、又没有 IBL 的场景里，反射会偏弱。
   接入舱内时若观感"不够亮"，优先补环境光照而不是继续调 albedo。
3. **是否入库**：用户本轮选定"先只在查看器里看"，所以资产仍在 `tools/asset/out/`（被 `.gitignore` 忽略）。
   后续若要进 `app/src/main/assets/`，需同时补 `SOURCE.md`（来源档位：第 1 档自建）。
