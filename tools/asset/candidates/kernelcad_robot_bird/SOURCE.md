# kernelCAD「Robot Bird」候选：来源、许可与实测读数

> 状态：**候选，未采用、未接线**（没有一行 Kotlin 加载它）。2026-12-09 用户提出
> 「有没有科幻的机械小鸟模型？当前翠鸟的模型可能不太符合游戏的飞船科幻设定」时为调研下载。
> 放在 `candidates/` 只是为了量规格与看结构，**它不是交付件**。

## 1. 许可（必须遵守）

| 项 | 值 |
| --- | --- |
| 原作品 | “Robot bird” by kernelCAD |
| 来源 | <https://kernelcad.com/catalog/characters/robot-bird/> |
| 许可证 | **CC0 / Public Domain**（可商用，**无需署名**） |
| 是否改过模型 | **否**（下载原件，未改一个字节） |
| 获取日期 | 2026-12-09 |
| 下载地址（GLB） | `https://mesh.kernelcad.com/catalog-downloads/43db20afc58ede6799092d9efcbfd24eb232a55bc557853029a3a1688b878f18/characters/robot-bird/robot-bird.glb` |

同页另有 `robot-bird-parrot.glb` / `robot-bird-crow.glb`（同几何、不同配色预置）与 `.step` 源文件，
本目录只留默认配色的那一个。

## 2. 实测读数（`asset.extras.kernelcad` 直读 + 本机解析）

| 项 | 读数 | 含义 |
| --- | --- | --- |
| 三角面 | **324** | 极轻，进包不是问题 |
| 部件数 / draw call | **11 / 11** | 每个部件一个 mesh、共用 1 个材质 |
| 材质 / 贴图 | **1 个 `kernelcad-palette` / 0 张** | 纯顶点色（4 组 palettes：body / beak / eyes / wings） |
| 骨骼 / 蒙皮 | **0** | 不是蒙皮件 |
| 动画 | **0 段** | 姿态要靠写 pivot 节点驱动 |
| 可转 pivot | **8 个**：`neck`（±90°）、`left/right-shoulder`、`left/right-wrist`（±40°）、`tail-lift`、`left/right-hip` | 每个都是 `skins = 0` 的普通节点 ⇒ 可按 KB 06 §7.5.1 写 `setQuaternion` |
| 包围盒 | **0.15 × 0.43 × 0.435 m** | 是「**站着**的两足机械鸟」，高 43 cm；不是 13 cm 的飞行体 |
| 轴向 | Y 上、米 | 与项目口径一致 |

## 3. 为什么它没被直接采用

| 判据 | 结论 |
| --- | --- |
| 造型 | 低模玩具风（纯色块、无面板线 / 无锈迹 / 无发光缝），与飞船的工业细节落差大 |
| 姿态 | 两条腿站着，没有飞行 / 悬停姿态；我们需要的伙伴是悬停、前飞、栖停、起降、采蜜 |
| 「科幻感」 | 靠配色与轮廓给，不靠结构；细节量只有 324 面，近看（0.55 m）读不出机械结构 |
| 动画契约 | 0 段动画 ⇒ 三选一的成本都落在我们这边（写 pivot 驱动、或本地绑骨重做片段） |

**可用的部分**：它的 `rig` 元数据（8 个 pivot 的角度范围）与「刚性部件 + pivot」的分件方式，
正是 [ADR-0014](../../../docs/architecture/ADR-0014-3d-asset-format-and-skeleton.md) §2.3 要求机械件
采用的做法 —— 自建机械鸟时可以照这个结构设计，而不是照抄它的造型。
