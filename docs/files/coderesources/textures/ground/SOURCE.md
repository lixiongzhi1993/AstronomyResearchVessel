# 地表细节贴图来源

## 原始资产

| 项 | 值 |
| --- | --- |
| 资产 | **Ground 103**（`Ground103`），实拍扫描（`creationMethod = PBRPhotogrammetry`） |
| 站点 | ambientCG |
| 资产页 | https://ambientcg.com/a/Ground103 |
| 作者 | Lennart Demes（ambientCG） |
| 许可证 | **CC0 1.0 Universal**（公有领域奉献，可商用、可修改、可再分发，无需署名） |
| 许可核实 | 2026-11-29 读 https://docs.ambientcg.com/license/ ："All ambientCG assets are provided under the Creative Commons CC0 1.0 Universal License ... even for commercial purposes, all without asking permission." |
| 物理边长 | **3.0 m（约）**。ambientCG API 对 Ground 系列不返回 `dimensionX`（Gravel 系列才返回），3.0 m 取自其 Ground 分类的惯例尺寸，误差 ±10% 量级；`TILE_M` 若与它不一致，石子会被拉伸 |
| 下载文件 | `Ground103_1K-JPG.zip`（9 596 711 B），2026-11-29 |
| 用到的图 | `Ground103_1K-JPG_Color.jpg`、`Ground103_1K-JPG_NormalGL.jpg`（OpenGL 约定） |

## 为什么从 Gravel022 换成 Ground103

`Gravel022` 的 API 字段是 `creationMethod = PBRProcedural`——**不是扫描件**，它是把扫描砾石
重新拼贴合成出来的：石缝的连通结构在重采样时被抹平，于是近看像"重采样的石头"而不是土/岩。
`Ground103` 是由多张实景照片重建的 `PBRPhotogrammetry`，颗粒与石缝是同一块地表的连续结构。
对比依据见 `docs/plans/2026-11-29-terrain-texture-candidates.md`。

## 处理方式（可复现）

```powershell
python tools/asset/make-ground-detail.py .tmp-assets/Ground103_1K-JPG.zip app/src/main/assets/ground --size 512 --tile-m 3.0 --contrast 1.7
```

- 颜色图 → 灰度 → 围绕均值拉 **1.7** 倍对比度 → 均值落在 **0.4213**（sRGB 编码空间）/
  **0.1483**（线性空间），亮度标准差 **0.0919**。
  为什么要压成灰度：T3 地表底色由天体决定（生物群系 / 顶点色 / 地貌省），贴图只能贡献
  **相对起伏**，带色相会把火星染成灰色地球。
  为什么增益是 1.7：Ground103 原图的亮度标准差只有 0.062，若原样使用会比旧砾石层（0.106）
  平一截；1.7 倍把它抬到 0.092，先对齐"起伏强度"再比较"结构差异"，否则 A/B 会把
  「换了材质」和「顺手调了对比度」混在一起。
- 法线图 → 直接缩到 512，保留 OpenGL 约定（+Y = V 增大方向）。
- 输出：`detail_albedo_512.png`（322 KB）、`detail_normal_512.png`（557 KB）、`detail.txt`（均值与标准差读数）。

## 宏观层（同一张图的第二次取样）

`TerrainChunkScene.usda` 里 `DetailMacro` 节点用**同一个文件**、按 `3.7×` 尺度再采一次
（波长 ≈ 11 m），在片元里与细节层相乘。它不需要第二份资产：宏观变异要的是"同一材质在更大
尺度上的明暗变化"，换一张图反而会引入两种统计特性。

## 为什么不用 Tripo / 不自己画

`asset-sourcing.mdc` 的第 2 档（公开可商用素材）直接满足：CC0、风格一致（细土 + 碎石）、
512² 两张合计不到 1 MB，远低于预算。行星尺度的**大结构**仍由程序化生成，
这里引入的只是 3 m 见方的**细节层**。
