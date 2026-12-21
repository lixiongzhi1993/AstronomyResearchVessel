# 星图数据来源与许可

三个文件都是 `pre_dev_sky_lab` 子项目 `data/universe/` 的原样副本（2026-11-13），
没有重新生成、没有改动一个字节。

| 文件 | 内容 | 来源 | 许可 / 署名 |
| --- | --- | --- | --- |
| `cosmicflows4-groups.tsv` | Cosmicflows-4 星系群表，38 053 行（PGC / Ngal / 超星系经纬度 / Dist / DMav） | Tully, Kourkchi, Courtois et al. 2023, ApJ 944, 94；VizieR `J/ApJ/944/94/groups` | **CC BY 4.0，必须署名，可商用**（2026-11-24 复核，见下「许可复核」）。本仓库只保留 7 列、未改数值 |
| `observable-tracers.bin` | Quaia 类星体（G < 20.0，共动距离）+ 160³ 统计延续格子，24.28 MB | Quaia（Gaia DR3 类星体表）；延续由子项目 `tools/prepare_observable_tracers.py` 冻结生成 | Quaia 数据集 CC BY 4.0（**必须署名**）。延续是统计量，不是实测天体 |
| `cmb-planck2013.jpg` | Planck 2013 微波背景全天等距圆柱图 | ESA / Planck Collaboration（NASA Planck Science Center 分发） | Public Domain（NASA/ESA 图像使用政策），可商用 |

## 使用约定（与代码一致）

- 星图坐标 = 超星系直角坐标，原点在银河系：`X = SGX, Y = SGZ, Z = -SGY`（右手系）。
- 微波背景贴图是**银道**等距圆柱；取样前必须过 `ChartDirection.worldToGalactic`，
  否则星图上的银河位置会与窗外星空对不上。
- `observable-tracers.bin` 的格子必须与 `StructureFog.RESOLUTION = 160`、
  `HALF_EXTENT_MPC = 14600` 一致，换成别的分辨率要重跑子项目的准备脚本。

## 许可复核（2026-11-24，缺口 #21a / `P4-D5`）

2026-11-11 打开的是 CDS 的**许可总页**（返回 404），而这批数据的权利人不是 CDS。
随包 TSV 头部就写着权利指向：

```
#INFO	cites=bibcode:2023ApJ...944...94T
#INFO	journal=ApJ
#INFO	citation=doi:10.26093/cds/vizier.19440094
#INFO	rights_uri=https://cds.unistra.fr/vizier-org/licences_vizier.html
```

VizieR 规则页把商用条款推回原刊（"commercial usage … subject to rules depending of the origin"），
原刊是 ApJ：Cosmicflows-4 **2022-08-29 录用**，AAS 自 2021-10-11 起对录用稿件一律 **CC BY 4.0**
（允许分发、改编、**商用**，条件是署名）。结论：**可随包分发、可商用，必须署名。**

署名行（发布必须能查到；CC BY 还要求指出修改，本项目做了列裁剪）：

```
Cosmicflows-4: R. B. Tully et al. 2023, ApJ 944, 94 (DOI 10.3847/1538-4357/ac94d8),
via VizieR J/ApJ/944/94 (DOI 10.26093/cds/vizier.19440094), CC BY 4.0.
本仓库只保留 1PGC / Ngal / SGL / SGB / Dist / DMav / Vcmb 七列，未改动数值。
```

> 产品内目前**没有**「关于 / 制作名单」页，四处 CC BY 署名（本表、Quaia、地球贴图、HYG 星表）
> 都只在各自目录的 `SOURCE.md` 里。对"整包搬走 `assets/`"够用，对"只看界面"不够 —— 属 `P3` 欠账。

## 真实数据到哪一层（2026-11-24 复核，替代 2026-11-16 的"只到群"）

同一份 VizieR 目录有第二张表：`J/ApJ/944/94/table2`，**55 877 颗单个星系**，
带 `1PGC`（所属群的主导星系，就是本文件的 PGC 键）、八种方法的距离模数与
赤道 / 银道 / 超星系三套坐标。`table3` 的 `Ngal` 列在 VizieR 的原始说明就是
"Number of galaxies in this group (**link to Table 2**)" —— 成员身份一直都在。

因此口径要分两层说清：

| 层 | 真实数据 | 出处 | 本项目现状 |
| --- | --- | --- | --- |
| 群 / 团（位置、距离、成员数） | 38 053 | 本文件（`table3`） | ✅ 随包，可当观测值引用 |
| 单个星系（群成员的方向 / 距离 / 归属） | 55 877 | `table2`（**未接入**） | ⬜ 可取得，当前仍按 `Ngal` 生成 |
| 星系形态 / 颜色 / 光度 / 光谱 | 无 | — | ❌ 生成（PGC 哈希），不是观测 |
| 恒星 / 行星 | 无 | — | ❌ 生成（`SystemRecipe`） |

随包群表的成员数分布（脚本统计）：`Ngal = 1` 的群 **32 549（85.5%）**、`Ngal = 0` 的 30 个、
`Ngal ≥ 2` 的 5 474（合计 23 315 颗星系）、最大 278。所以"每群 1 个中心星系"对六分之五的群是站得住的，
`table2` 只对多成员群有增量；`Ngal` 现在已经参与光点亮度与团直径，接入它不会改变"多大、多亮"。

为什么不接、以及为什么不把外圈也补上：见
[`docs/changes/2026-11-24-star-catalog-license-and-depth.md`](../../../../../docs/changes/2026-11-24-star-catalog-license-and-depth.md)。

## 覆盖范围

群表最远 **772.7 Mpc（2.52 Gly）**；`observable-tracers.bin` 的类星体最远约
**7 250 Mpc（23.6 Gly）**；之外到 CMB 壳（13 930 Mpc / 45.4 Gly）只有统计延续雾，
**没有任何可锁定的真实结构**。

**2.52 Gly 以外不扩（2026-11-24 定）**：不存在第二份全天、距离完备的群级星表；
星系团表都是巡天局部天区且各有许可；星系**名称**（M31 / M87）也不在本目录里（`NED`/`Simbad`
只是 CDS 加的链接标记），要真名必须另找名称表并另核许可。


## 复现

```powershell
Copy-Item -Path (Join-Path $exportDir "*") -Destination app/src/main/assets/starmap/
```

子项目侧的生成/校验命令见 `pre_dev_sky_lab/README.md` 的 `render chart` / `render sky` 两节。

---

# 星图桌模型（`hologram_table_v1.glb`）

## 是什么

舱内全息星图沙盘的桌子：白色金属机身 + 圆形桌面 + 一块上仰约 12° 的侧屏。
桌面上的**绿色雷达屏（同心圆 + 十字轴）不是这个模型的贴图**，而是代码程序化画的
（`StarMapRadarFace.kt` + `StarMapSandboxMesh.buildRadarDiscMeshModel`），叠在桌面上方 1 mm。

## 来源与许可

| 项 | 值 |
| --- | --- |
| 生成方式 | Tripo3D API（`tools/tripo3d`，预设 `presets/starmap.json`，prompt 关键字 `hologram_table`） |
| 生成日期 | 2026-11-13 |
| 候选 | `tools/tripo3d/out/starmap/hologram_table/v1.glb`、`v2.glb`、`v3.glb`，取 v1 |
| 许可 | Tripo 付费额度生成，本项目可商用；不含第三方扫描 / 版权素材 |
| 人工改动 | 内嵌 albedo 2048² → 1024²（`replace_texture.py`，几何逐字节校验未变） |

## 准入校验（`tools/tripo3d/validate_glb.py`）

| 指标 | 实测 | 上限 |
| --- | --- | --- |
| 三角面 | 7463 | 8000 |
| 材质 | 1 | 1 |
| 贴图 | 1024 × 1024 JPEG | 1024 |
| 骨骼 | 0 | 0 |
| 包围盒 | 0.822 × 1.000 × 0.818 m | — |

## 几何量测（代码依赖这些数，换模型必须重量）

模型坐标系：原点在几何中心，y ∈ [−0.500, +0.500]，**模型顶部就是侧屏上缘**。

| 量 | 模型米 | 说明 |
| --- | --- | --- |
| 桌面半径 | 0.411 | 桌面圆盘外缘（y ≈ 0.30–0.36 那一层） |
| 桌面上表面 | 0.339（距桌底 0.839） | 雷达屏贴在这个高度 +1 mm |
| 侧屏面心 | (−0.028, +0.430, −0.096) | 352 个朝 +Z 面片的包围盒中心 |
| 侧屏法线 | (0.10, 0.16, 0.78) 归一化 | 朝玩家、上仰约 11.5° |
| 侧屏尺度 | 0.289 宽 × 0.138 高（模型米） | 桌面半径 0.34 m 时约 0.24 × 0.11 m |

**注意**：侧屏的水平半径只有 ≈ 0.10 m，位于桌面内圈；星图球与桌面同直径
（球壳半径 0.309 m），所以侧屏在球壳**内部**。虚拟操作面板因此挂在桌沿外，
理由见 `StarMapSandboxHost.panelPositionM` 的注释。

