# 本目录资产的来源与许可

2026-11-13 起，银河全景**不再是照片**，改为本项目自己的程序化渲染（见
[ADR-0019](../../../../docs/architecture/ADR-0019-star-map-as-universe.md) 与
[修改报告](../../../../docs/changes/2026-11-13-star-map-integration.md) §5）。
因此本目录**不再有需要署名的图片资产**，只剩一张星表。

| 文件 | 来源 | 作者 / 维护者 | 许可证 | 获取日期 | 完整说明 |
| --- | --- | --- | --- | --- | --- |
| `home_galaxy_equirect_2048.jpg`<br>`home_galaxy_equirect_4096.jpg`<br>`home_galaxy_equirect_8192.jpg` | **本项目自研**：`E:\pico\labs\pre_dev_sky_lab` 的程序化银河渲染 + `tools/sky/bake_home_sky.py` 重投影导出 | 本项目 | 项目自有（无第三方义务） | 2026-11-13（无星重烤 2026-12-15） | `tools/sky/README.md` |
| `nebula_home_equirect_1024.png` | **本项目自研**：`universe/SkyNebula` + `universe/SkyNebulaBand` + `universe/SkyNebulaOverlay` 按产品同一份算法经 `HomeNebulaOverlayAssetTest` 烘出（`$env:HOME_NEBULA_BAKE=1` 时重写） | 本项目 | 项目自有（无第三方义务） | 2026-12-15 | [`design/sky-backdrop-and-approach.md`](../../../../docs/design/sky-backdrop-and-approach.md) §1.5.1、[`design/sky-generation-research.md`](../../../../docs/design/sky-generation-research.md) §5.4 |
| `star_catalog.bin` | HYG Database v4.1，<https://github.com/astronexus/HYG-Database> | David Nash（astronexus） | **CC BY-SA 4.0** | 2026-10-30 | `docs/astronomy/SOURCE.md` |

## 署名义务

- 母星系全景与星云叠加层均由本项目生成。2026-12-15 的三档全景由 `tools/sky/bake_home_sky.py` 在无星积分图上生成弥散光、云丝与尘带，未引入额外图像素材。
- 星云叠加层与天图**同一套等距柱面口径**，只是黑底 + 星云颜色，运行时用 `BlendMode.PLUS` 叠到全景上；
  **改了星云参数就必须重烘这张图**（同名 `.txt` 指纹锁会拦住忘重烘）。
- 星表：注明 **HYG v4.1 及其上游（Hipparcos / Yale BSC5 / Gliese）**；
  由星表生成的星空贴图与 `star_catalog.bin` 按 CC BY-SA 4.0 释出（**项目代码不受影响**）。

## 被删掉的三张照片（历史）

`milkyway_equirect_{2048,4096,8192}.jpg`（ESO `eso0932a`，摄影 Serge Brunier，**CC BY 4.0**）
于 2026-11-13 移除：工程里已没有任何代码加载它们，留着只会让 APK 多背 14 MB，
而且会让后来的人以为窗外那张图仍是照片。需要时可以从 git 历史取回，或用
`tools/eso/build_milkyway_panorama.py` 重新生成。

其中 **2048 那张保留在 `tools/sky/reference/milkyway_equirect_2048.jpg`**：
`bake_home_sky.py` 拿它当**朝向参考**（换天前后同一个方向要看同一段银河），
它不随包发布，只服务可复现。它仍是 CC BY 4.0，署名见
`tools/sky/reference/SOURCE.md`。

## 为什么放在这里

`asset-sourcing.mdc` 要求「与资产同目录放一行 `SOURCE.md`」——
单独拷走 `assets/` 目录时，署名义务不能留在 `tools/` 或 `docs/` 里丢掉。
加工脚本与重投影细节仍以 `tools/sky/README.md`、`docs/astronomy/SOURCE.md` 为准，不要在此复制正文。
