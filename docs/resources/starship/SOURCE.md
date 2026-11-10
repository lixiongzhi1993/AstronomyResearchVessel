# SOURCE — 飞船参考视图与取证图

| 文件 | 来源 | 说明 |
| --- | --- | --- |
| `01.png` · `02.png` | 项目负责人提供（PNG 内嵌 AIGC 元数据，`ContentProducer=codebuddy`） | 同一飞船的两次绿幕渲染，机位接近；`02` 的分舱线更细。`v1` 的 `image-to-model` 输入 |
| `generated_hull_v1_preview.png` | Tripo3D 任务 `8b09593d-…` 的 `rendered_image_url` | `v1` 生成结果预览（512×512），供评审对照 |
| `views/` | 本机模型查看器导出（`v1` 素模 + 贴图两套正投影图） | 曾作为 `v2` 重建的输入（**该重建 2026-11-06 已不采用**）；sha256 记在 `manifest.json` 的 `views` 字段，保留备查 |
| `views-v1check/` · `views-v2check/` · `views-anchor/` | 本机模型查看器导出（同一会话、同一光照、中性灰底 `0x8f8f8f`） | 观感问题的**取证图**，`view_stats.py` 的指标由它们算出 |
| `compare-v1-v2.png` · `compare-anchor.png` | 上面三组取证图的拼版 | 人工对照用（左旧右新） |
| `hull_v1_albedo.jpg` | 从现役 `hull_v1.glb` 用 `tools/tripo3d/extract_texture.py` 导出的内嵌贴图（2048²，JPEG） | **手工修贴图的起点**；改完用 `replace_texture.py` 装回 |

- 参考图不是本项目的最终资产，只作生成输入；仓库内没有外部商用素材。
- 生成结果与许可、导入参数见 [`app/src/main/assets/starship/SOURCE.md`](../../../app/src/main/assets/starship/SOURCE.md)。
- `views*` 全部来自**同一台机器、同一次会话**的离屏渲染：背景色、光照、裁切规则一致，指标才可比。
  换设备或换查看器版本后重拍，旧图要用 `view_stats.py --background <旧底色>` 才能正确抠图。
