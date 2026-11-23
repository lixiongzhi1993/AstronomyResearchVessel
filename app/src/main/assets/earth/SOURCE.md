# 真实地球皮肤资产：来源与许可

生成脚本：[`tools/earth/bake_earth.py`](../../../tools/earth/bake_earth.py)
生成日期：2026-11-20
采样约定：等距圆柱（equirectangular），第 0 行 = 北极，第 0 列 = 西经 180°。

| 文件 | 尺寸 | 来源 | 许可 | 获取方式 |
| --- | --- | --- | --- | --- |
| `albedo_4096.png` | 4096×2048 RGB | **Solar System Scope — 8K Earth Daymap**（NASA Blue Marble 衍生素材） | **CC BY 4.0**（必须署名） | `https://www.solarsystemscope.com/textures/download/8k_earth_daymap.jpg` |
| `height_2048.png` | 2048×1024 灰度 | **AWS Open Data「Terrain Tiles」**（Mapzen / joerd），只取 **z ≤ 4** 的全球粗档 | 见下节；z ≤ 4 的内容为 ETOPO1 / SRTM / GMTED2010，**均为公有领域** | `https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png` |

## 署名义务（CC BY 4.0）

`albedo_4096.png` 要求署名。产品内需要能查到下面这行的位置（关于页 / 制作名单）：

```
地球表面影像：Solar System Scope (solarsystemscope.com), CC BY 4.0
基于 NASA Visible Earth / Blue Marble（公有领域）
```

## 为什么不用 NASA 的原始下载地址

2026-11-20 在本机实测：

| 源 | 结果 |
| --- | --- |
| `eoimages.gsfc.nasa.gov`（Blue Marble 原始文件） | **超时**（HTTP HEAD 与 GET 都不通） |
| `upload.wikimedia.org` 的 Blue Marble 镜像 | **429 Too Many Requests**（共享出口被限流） |
| `ngdc.noaa.gov` 的 ETOPO 2022 / ETOPO1 GeoTIFF | **超时**（HEAD 偶尔返回 200，GET 连不上） |
| `naciscdn.org`（Natural Earth） | 可达。但 `NE1_HR_LC` 是**制图淡彩**栅格（海洋近白、整体去饱和），从太空看像水彩地图，已弃用为备用 |
| `solarsystemscope.com` | 可达，8K，有明确许可 |
| `s3.amazonaws.com/elevation-tiles-prod` | 可达 |

## 高程瓦片的许可边界（重要）

joerd 的 `attribution.md` 里列了**所有**数据源，其中包括若干 **CC BY**（挪威 Kartverket、奥地利 DGM）
与 **"All rights reserved"**（新西兰 LINZ）的国家级 LiDAR。这些只在**高倍层级**出现。

因此脚本**硬性只用 `z ≤ 4`**（全球约 10 km/纹素）。这一档的内容只有：

- ETOPO1（NOAA，公有领域）
- SRTM（NASA/NGA，公有领域）
- GMTED2010（USGS，公有领域）

`TERRARIUM_ZOOM` **不允许**调到 10 以上 —— 那会把许可不统一的数据混进仓库
（`asset-sourcing.mdc`：拿不准就按不可商用处理）。改这个常量前先读
[`tilezen/joerd` 的 attribution](https://github.com/tilezen/joerd/blob/master/docs/attribution.md)。

## 重新生成

```powershell
python tools\earth\bake_earth.py            # 有缓存则跳过下载（约 700 MB 在高程 + 134 MB 反照率源）
python tools\earth\bake_earth.py --force    # 强制重下
```

脚本跑完必须看到：

```
✓ 珠峰 (27.99N 86.93E) = ... m
✓ 马里亚纳 (11.35N 142.2E) = ... m
✓ 撒哈拉 (23N 10E) = ... m
✓ 太平洋 (0N 160W) = ... m
反照率 撒哈拉 RGB [...]; 南大洋 RGB [...]
```

任何一条 `✗` 都会让脚本退出码非 0，且**不会写盘** —— 一张整盘错位的高程图比没有更糟。
