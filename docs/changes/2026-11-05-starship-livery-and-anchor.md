# 修改报告：飞船整机升级为 `hull/v2`，新增起落架收起的锚点变体 `anchor/v1`

- 日期：2026-11-05
- 触发：用户反馈（本机模型查看器里看 `starship/hull/v1` 的三个观感问题）
- 影响面：资产（`starship`）· 工具链（`tools/tripo3d`、`tools/model-viewer`）· 不涉及 `app` 运行时代码

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 资产替换 | 整机 = `starship/hull/v1`（单图 `image-to-model` 一次成型，7,775 面，贴图带污渍、机腹暗） | 整机 = `starship/hull/v2`（素模四视图 `multiview-to-model` 重建 + 独立重新贴图，7,531 面） | 用户 2026-11-05 反馈「金纹模糊 / 像脏东西 / 陈旧」 |
| 2 | 资产新增 | 锚点模型复用整机 GLB（带机腹起落架） | 新增 `starship/anchor/v1`：同一几何、起落架收起，专用于舱内锚点模型（0.19 m） | 用户 2026-11-05「再生成一个底部起落架收起的对应模型，用作锚点模型」 |
| 3 | 涂装口径 | 预置里写 `cream white and burnt orange paint`（继承自参考图 `01.png`） | **对外观感按「米白机身 + 香槟金细线」**；`burnt orange` 只作为参考图的原始描述保留在预置 `subject` 中 | 用户三次使用「金色」一词（金纹 / 金色装饰纹路） |
| 4 | 贴图管线 | 几何与贴图同一次生成，无法单独约束涂装 | 几何与贴图拆成两段；贴图单独跑 `models/texture`（`v3.5-20260815`，`texture_alignment=geometry`，`delight=true`） | 需要「只修涂装不动形体」的能力 |
| 5 | 技术路线否决 | — | **不使用 `--pbr`**：实测金纹被拍平、背光面死黑、体积 5 倍 | 见 §2.4 |
| 6 | 资产形态 | — | 新增「派生变体」概念：本地顶点形变产物，`task_type=derived`、`derived_from`、`credits=0` | 需要零额度产出同形变体 |

## 2. 每条变更的展开

### 2.1 整机重建：`hull/v1` → `hull/v2`

- **原来的设计**：整机由一张绿幕参考图走 `image-to-model`（`P2-20260801`）一次成型，
  见 [`app/src/main/assets/starship/SOURCE.md`](../../app/src/main/assets/starship/SOURCE.md)
  旧版记录：7,775 面、`0.9995 × 0.3472 × 0.813 m`、`scale 12.006`。
- **新的设计**：两段式。
  1. 从 `hull/v1` 导出**素模**正投影四视图（`front/right/back/left`，中性灰底、光源挂相机、
     按内容裁到 6% 边距），落在 `docs/resources/starship/views/`；
  2. `multiview-to-model`（`v3.1-20260211`，`geometry_quality=detailed`，`face_limit=8000`，
     `texture=false`）重建几何，再 `models/texture`（`v3.5-20260815`，
     `texture_alignment=geometry`，`delight=true`）单独贴图。
  产物：7,531 面、`0.9802 × 0.3561 × 0.8362 m`、`scale 12.2424`（12 m）/ `0.1938`（0.19 m）。
- **为什么改**：用户三个观感问题（金纹糊 / 机腹暗淡无金纹 / 发动机口像 3D 扫描）都指向
  「几何与贴图同源于一张参考图」。素模四视图把贴图从几何输入里**摘出去**，几何只吃形体；
  贴图再用带面积约束的提示词重做，才可能只修观感不动形体。
- **影响**：`app/src/main/assets/starship/hull_v2.glb`（现行）、`manifest.json` 新增记录；
  `hull_v1.glb` 保留用于回退对比。`app` 代码**尚未引用**任何 starship GLB，所以本次无代码改动。
- **没覆盖的**：真机 / 模拟器内的实际观感（`app` 里还没接线）；贴图 2048² 仍未压到 1024 预算。

### 2.2 新增 `starship/anchor/v1`（起落架收起）

- **原来的设计**：舱内锚点模型与外部整机**共用同一份 GLB**，靠 `spatial_variants`
  取不同缩放（12 m / 0.19 m）。机腹起落架在两处都存在。
- **新的设计**：锚点模型用可飞行的构型（起落架收起）。
  - 输入：`hull/v2` 的顶点；
  - 变换：`--pivot-y -0.09`（米，本地坐标）以上不动，以下按 `--squash 0.15` 纵向压回。
    两处机腹凸起按 x 区间分别给：中后段 `x ∈ [-0.13, 0.11]`、前段 `x ∈ [0.23, 0.49]`，
    边界走 smoothstep（`fade 0.06`）；
  - 结果：最低点 `y -0.1774 → -0.1150 m`，机腹底线从「两处 6.2 cm 深的凸起」变成
    `-0.095 … -0.102 m` 的连续曲面；包围盒高度 `0.356 → 0.294 m`；
  - 几何 / UV / 贴图全部沿用母资产，`spatial[anchor_model]`：`scale 0.1938`、
    `pivot_bottom_offset_m 0.0223`。
- **为什么改**：用户要求锚点模型是「起落架收起」的形态（舱内在飞，不可能放下起落架）。
- **为什么不用裁切平面**：实测把机腹按 `y = -0.095` 裁平后，侧视轮廓底部变成一条硬直线
  （约 60% 长度被削平），且裁切会在机腹留开口。改用顶点压缩：闭合、无破面、比例与母资产一致。
- **为什么不用 Tripo 重做**：`multiview-to-model` 只能整机重算，机腹凸起要么留在轮廓里、
  要么被裁成平板；且会再花一次额度并丢失与整机的同形关系。
- **影响**：`app/src/main/assets/starship/anchor_v1.glb`（现行）、`manifest.json` 新增记录。
- **没覆盖的**：7,531 面 > 锚点模型 3,000 面预算（与 `hull_v1` 当年持平）；
  机腹那一小片贴图因顶点位移被轻微拉伸，未重新贴图。

### 2.3 涂装口径：`burnt orange` vs「金色」

- **原来的设计**：预置 `starship.json` 的 `subject` 写 `cream white and burnt orange paint with
  dark gray metal fittings`，忠实描述参考图 `01.png`。
- **新的设计**：外观目标按用户口径定为**米白 / 珍珠白大面积 + 香槟金细线**。
  `v2` 的贴图提示词明确写死：`thin narrow champagne-gold trim strips only along panel edges,
  gold lines about two centimetres wide, small gold accents, mostly white surface`。
- **为什么改**：用户在这一次反馈里三次用「金色」（金色纹路 / 金色装饰纹路），没有提橙色。
  实际产物也是金色系。预置 `subject` **未改**（它描述的是参考图，是 `image-to-model`
  的输入依据）；只在贴图提示词与本文里把「观感目标」记为金色。
- **影响**：`docs/resources` 无改动；`manifest` 里 `texture_params.texture_prompt` 已是金色口径。
- **没覆盖的**：如果项目其实要「橙色涂装」，那是另一套提示词，需重新贴图（另扣额度）。

### 2.4 `--pbr` 路线否决

| 指标（同一会话、同一光照） | `hull/v2`（standard） | `hull/v3`（PBR） |
| --- | --- | --- |
| 侧视 `goldRatio` | 0.0739 / 0.0752 | 0.0001 / 0.0000 |
| 背光 `p05V` | 0.161 / 0.157 | 0.035 / 0.043 |
| 贴图张数 / 体积 | 1 张 2048² / 0.95 MB | 3 张 2048² / 4.72 MB |

结论：PBR 把金纹拍平、暗部出死黑，体积涨 5 倍，**在当前查看器与目标预算下不可用**。
记录在此，避免下次又「因为更高级」再试一遍。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`app/src/main/assets/starship/SOURCE.md`](../../app/src/main/assets/starship/SOURCE.md) | 改成三份文件（`hull_v1` / `hull_v2` / `anchor_v1`）的来源、导入参数、已知偏差、为什么不用裁切 |
| [`docs/bugs/BUG-0043-starship-smudged-gold-and-dark-belly.md`](../bugs/BUG-0043-starship-smudged-gold-and-dark-belly.md) | 新建：现象 / 根因 / 修复 / 复测阈值（观感问题的取证方式） |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加一行 |
| [`.cursor/skills/model-generation/SKILL.md`](../../.cursor/skills/model-generation/SKILL.md) | 新增路径 C（四视图重建 + 重新贴图）、路径 D（派生变体）；旧路径 C 改为路径 E；补涂装提示词模板与 `view_stats` 判据 |
| [`tools/tripo3d/presets/starship.json`](../../tools/tripo3d/presets/starship.json) | 新增 `anchor` 条目（0.19 m、3,000 面、`target_axis=x`） |
| [`docs/requirements/index.md`](../requirements/index.md) | 登记两份资产「已生成，未接线」 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 同会话同光照重拍 `v1` / `v2` + `view_stats.py` | `meanV` 0.338–0.451 → 0.466–0.729；仰视 `p05V` 0.149 → 0.208；侧视 `goldRatio` 0.0020/0.0025 → 0.0739/0.0752 | `模拟器已验证`（本机查看器） |
| 同法对照 `v3`（PBR） | 金纹全丢、暗部死黑、体积 5 倍 → 弃用 | `模拟器已验证` |
| `anchor_v1` 几何核对 | 最低点 `-0.1774 → -0.1150 m`；侧视轮廓底部由两处凸起变为连续曲面；无破面（顶点数量不变、索引未动） | `模拟器已验证` |
| `tripo.py validate` | `hull/v2` 7,531 面 / 1 材质 / 1 贴图；`anchor/v1` 7,531 面 / 1 材质 / 1 贴图。两者贴图 2048² 超 1024 预算（已知偏差） | `模拟器已验证` |
| 资产落盘核对 | `app/src/main/assets/starship/hull_v2.glb` / `anchor_v1.glb` 的 sha256 与 `manifest.json` 一致 | `模拟器已验证` |

## 5. 未决问题

1. **锚点模型面数**：7,531 面 > 3,000 预算。压面只能走 Tripo `decimate`（另扣额度，且重生成 UV
   需二次贴图）。当前与 `hull_v1` 持平，先不处理，等真机内存/帧率实测。
2. **贴图分辨率**：2048² > 1,024 预算。接入时按 ASTC 压缩并实测内存。
3. **贴图拉伸**：`anchor/v1` 机腹因顶点位移有轻微 UV 拉伸，人眼未验收。
4. **橙色 or 金色**：若「米白 + 香槟金」不是最终涂装口径，需按新口径重新贴图。
5. **发动机口锐度**：缺客观判据，只能人眼；若仍判「糊」，下一步提高 `face_limit` 或对该局部单独建模。
