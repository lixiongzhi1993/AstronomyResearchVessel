# 本目录资产的来源与许可

本目录的两个文件都**不是原创素材**，必须保留本文件并履行署名义务。
详细加工/复现说明在各自的完整来源文件里（见下表最后一列）。

| 文件 | 来源 | 作者 / 维护者 | 许可证 | 获取日期 | 完整说明 |
| --- | --- | --- | --- | --- | --- |
| `milkyway_equirect_2048.jpg` | ESO `eso0932a` *The Milky Way panorama*，<https://www.eso.org/public/images/eso0932a/> | 摄影 Serge Brunier／发布 ESO | **CC BY 4.0** | 2026-10-31 | `tools/eso/SOURCE.md` |
| `star_catalog.bin` | HYG Database v4.1，<https://github.com/astronexus/HYG-Database> | David Nash（astronexus） | **CC BY-SA 4.0** | 2026-10-30 | `docs/astronomy/SOURCE.md` |

## 署名义务

- 银河全景：使用时须注明 **"ESO/S. Brunier"**（`Starfield.kt` 的致谢面板与 README 同样注明）。
- 星表：注明 **HYG v4.1 及其上游（Hipparcos / Yale BSC5 / Gliese）**；
  由星表生成的星空贴图与 `star_catalog.bin` 按 CC BY-SA 4.0 释出（**项目代码不受影响**）。

## 为什么放在这里

`asset-sourcing.mdc` 要求「与资产同目录放一行 `SOURCE.md`」——
单独拷走 `assets/` 目录时，署名义务不能留在 `tools/` 或 `docs/` 里丢掉。
加工脚本与重投影细节仍以 `tools/eso/SOURCE.md`、`docs/astronomy/SOURCE.md` 为准，不要在此复制正文。
