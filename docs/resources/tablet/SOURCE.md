# 设置平板壳体（tablet_shell.glb）来源与许可

| 项 | 内容 |
| --- | --- |
| 生成方式 | **程序化生成**（本项目自研脚本），非第三方素材、非 AI 生成 |
| 生成脚本 | `tools/tablet/build_tablet_shell.py`（几何与材质）、`tools/tablet/tablet_emblem.py`（背面徽记贴图）、`tools/tablet/gltf_build.py`（GLB 写出） |
| 复现 | `python tools/tablet/build_tablet_shell.py` |
| 许可证 | 本项目自有资产，无第三方许可约束；徽记图案由上述脚本用几何图元绘制，未使用任何外部图形 |
| 生成日期 | 2026-11-08 |

## 尺寸依据

全部对齐 `app/src/main/java/com/spacetraveler/tablet/SettingsTablet.kt`：

| 量 | 值 | 出处 |
| --- | --- | --- |
| 板全尺寸 | 0.624 × 0.432 × 0.012 m | 屏幕 760 × 520 dp（1 dp = 0.8 mm）+ 每边 8 mm 边框 |
| 屏幕区 | 0.608 × 0.416 m | `SETTINGS_TABLET_WIDTH_DP / HEIGHT_DP` |
| 圆角 | 8 mm | `BACKPLATE_CORNER_RADIUS_M` |
| 棱边倒角 | 0.6 mm × 45° | 本脚本新增（原盒体没有倒角） |

`tools/tripo3d/validate_glb.py` 量得的 `size_m` 必须正好是 `[0.624, 0.432, 0.012]`。

## 为什么不是 Tripo 生成

Tripo 生成的平板候选（`tools/tripo3d/out/tablet/shell/`）实测存在三个无法局部修的问题：

1. **形状**：圆角枕头形，从距边缘 5 cm 处曲面就开始下陷，平板正面不是平面；
2. **UV**：被切成 572 个碎片岛（正面 2036 个三角面分布在 311 个岛里），
   按 UV 画徽记会被切成碎屑——实测红像素只占贴图 0.2%，肉眼完全看不出图案；
3. **材质**：只有 albedo，没有 metallic-roughness 贴图，金属感只能靠代码覆盖。

平板是纯矩形硬边体，AI 生成在这里没有优势，所以改为程序化生成。
`tools/tripo3d/refit_tablet_shell.py`（把 Tripo 产物归位到精确尺寸 + 画黑屏 / 徽记）
保留下来作为该路线的记录，不再用于产出正式资产。

## 审阅图

`docs/resources/tablet/views/`：正面、背面、背面 3/4、侧视、徽记特写、贴图预览、四图对照表。
