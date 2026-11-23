# SOURCE — 角色参考素材

| 文件 | 内容 | 来源 / 许可 |
| --- | --- | --- |
| `front.jpg` | 正面全身设定图（白底，1024×1024） | 项目负责人 2026-11-15 提供；作为 `character/crew_member/v1` 的图生模型输入。仓库内无第三方来源声明，按项目自建素材处理 |
| `crew_member_albedo.jpg` | 生成模型的内嵌底色贴图母版（4096×4096） | Tripo3D 生成产物（任务 `04446116-54bd-4be1-9574-55e0f3f66efe`），按 Tripo 服务条款用于本项目 |
| `views/` | 正交四视图，`texture` 与 `clay` 两套 | 本机模型查看器导出（`tools/model-viewer`），用于人眼验收与将来重建的输入 |

同一角色的另外 4 张设定图（背面全身、正面近景、正面中景、侧面半身）**没有入库**：
它们景别互不一致，不能当正交视图组使用，也没有参与生成。判定依据见
[`docs/changes/2026-11-15-character-crew-member-asset.md`](../../changes/2026-11-15-character-crew-member-asset.md) §2.1。

资产本体与生成记录：[`app/src/main/assets/character/SOURCE.md`](../../../app/src/main/assets/character/SOURCE.md)。
