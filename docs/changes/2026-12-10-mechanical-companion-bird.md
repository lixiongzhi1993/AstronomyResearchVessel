# 修改报告：伴飞体从「生物蜂鸟」换成「机械蜂鸟」

- 日期：2026-12-10
- 触发：负责人 2026-12-10 提出「有没有科幻的机械小鸟模型？当前翠鸟的模型可能不太符合游戏的飞船科幻设定」，随后指定采用 robotanimator 的 *Robotic Hummingbird V4*
- 影响面：资产（新增 1 件交付候选 + 1 件道具备份）· 设计（伴飞体的造型口径）· 代码（**无改动**，`ASSET_PATH` 切线与署名同批做）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 资产 | 只有生物蜂鸟 `hummingbird_aa_v1/v2/v3.glb` | 多一件机械蜂鸟 `hummingbird_robot_v1.glb`（18,336 面 / 9 材质 / 80 骨 / 6 段） | 负责人指定采用 |
| 2 | 设计 | 伴飞体是「真实蜂鸟」体量与材质（羽色、火喉） | 伴飞体可以是「机械体」：金属 / 碳纤 / 玻璃罩 + LED 自发光；体型口径不变（最长轴 0.132 m） | 负责人对「飞船科幻设定」的判断 |
| 3 | 资产 | 源件里的栖木 / 火星花随鸟一起被丢弃 | 单独烘成 `props_perch_flower_v1.glb`（36,036 面 / 16 材质）留作栖停与采蜜场景 | 负责人明确要求：「这两个附属模型如果存在，不要删除，需要留着备用」 |
| 4 | 运行时 | `CompanionSpec.ASSET_PATH = hummingbird_aa_v3.glb` | **暂不改**（许可已确认为 CC BY 4.0，切换要与「关于」页署名同批做） | 见 §2.4 |

## 2. 展开

### 2.1 造型口径：生物 → 机械

- **原来的设计**：[`docs/design/hummingbird-companion.md`](../design/hummingbird-companion.md) §1 把伴飞体定成「翼展 0.132 m 的真实蜂鸟」，材质口径见
  [`app/src/main/assets/companion/SOURCE.md`](../../app/src/main/assets/companion/SOURCE.md) §6–§7（火喉重绘、羽毛提亮）。
  那条线的前提是舞台在**舱内**、世界观偏写实自然史。
- **新的设计**：伴飞体仍是同一只「小蜂」、同一套 6 段动作语义（悬停 / 前飞 / 栖停 / 起飞 / 降落 / 采蜜），
  但外观改成**机械体**：钛 / 黄铜 / 铬 / 碳纤 + 玻璃心罩 + LED 灯带，胸口有心跳式脉动（morph）。
  体型口径**不变**：最长轴 0.132 m（新件是「喙→尾」= 0.132 m，翼展 0.108 m；上一件是翼展 0.132 m）。
- **为什么改**：负责人的原话是造型与「飞船科幻设定」不搭。这是**观感口径**的调整（原则 2 的
  「画面状态」不变：材质真进包、图层真在画；换的只是它长什么样），不触碰模拟正确性（原则 1）。
- **影响**：`CompanionSpec` 里与体型相关的常量（悬停距离 0.55 m、禁飞球 0.30 m 等）**不需要改**
  —— 两件的最长轴都是 0.132 m，视野占比一致。`MODEL_YAW_OFFSET_RADIANS = π` 也不需要改（新件喙同样朝 +Z）。
- **没覆盖的**：AI 对话文本里「火喉 / 羽毛」这类措辞（`docs/design/hummingbird-companion.md` §6 发声、
  唤醒词台词）没有跟着改；等接线、确认采用机械版之后再统一措辞，避免这轮白改两次。

### 2.2 资产加工（可复现）

`tools/asset/build_hummingbird_robot.py`，六步流水线：删道具 → `weld` + `simplify`（必须
`--lock-border false`）→ 常数色并图集 → 并图元（160 → 10）→ 贴图重编码 → 归位。
每一步都带断言（骨骼 80 / 6 段片段 / 4 个 morph 目标 / 面数上限 / 底面 `y=0`），不通过直接抛。
完整读数与两处偏离（9 材质、80 骨）记在
[`tools/asset/candidates/robotic_hummingbird_v4/SOURCE.md`](../../tools/asset/candidates/robotic_hummingbird_v4/SOURCE.md)。

> **归位必须套一层静止包裹节点**（2026-12-10 打开模型查看器时发现并修正）：本件 6 段片段
> 全都带 `HummingbirdRig` 的 TRS 通道，把归位 TRS 写在它身上会被播放第一帧覆盖回源件值，
> 画面按 2 m 渲染（统计仍写着 13.2 cm）。现在 TRS 写在不会被动画驱动的 `CompanionRoot` 上，
> 并在构建期加了「场景根不得是动画通道目标」的断言。详见
> [BUG-0346](../bugs/BUG-0346-animated-root-overwrites-baked-placement.md)。

### 2.3 附属件保留

源件是一个**场景**（鸟 + 栖木 + 火星花 + 花液舱 + 花芯）。加工时只删鸟以外五个网格**节点**，
父骨骼留在 `skin.joints` 里（删骨会打乱 `JOINTS_0` 下标）。道具另出一件静态 GLB：
`tools/asset/candidates/robotic_hummingbird_v4/props_perch_flower_v1.glb`（36,036 面 / 5.28 MB）。

### 2.4 为什么这轮还没切 `ASSET_PATH`

**许可已经解决**：2026-12-10 从 Sketchfab 公开 API 取到权威字段 —— `license.label = CC Attribution`、
`slug = by`、`url = creativecommons.org/licenses/by/4.0/`、
`requirements = "Author must be credited. Commercial use is allowed."`。
下载包（`docs/robotic-hummingbird-v4-camera-eyes-turbine.zip`，41 个条目）里确实没有 LICENSE 文件，
**Sketchfab 的许可从来不在下载包里**，只挂在模型页面的 License 栏与 API 上，所以第一轮按
「无声明」从严处理是对的。

剩下的只是**切换动作本身还没做**（不是许可阻塞）：切 `ASSET_PATH` 那一行必须同时把
§8.1 的四行署名落到应用内「关于」页 —— CC BY 4.0 要求署名 + 标明修改 + 许可链接，
缺一条就不合规。这两件事放在同一次改动里做。

另外作者在描述里写了 **No AI Training**：本项目对该资产只做几何 / 材质加工（减面、并图集、
重编码贴图），不用于任何模型训练，与这条声明不冲突。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`app/src/main/assets/companion/SOURCE.md`](../../app/src/main/assets/companion/SOURCE.md) | 新增 §8：机械版候选的读数、许可（CC BY 4.0 + 取证位置）、§8.1 署名文案、回退基准说明 |
| [`tools/asset/candidates/robotic_hummingbird_v4/SOURCE.md`](../../tools/asset/candidates/robotic_hummingbird_v4/SOURCE.md) | **新建**：来源 / 许可（API 取证原文）/ 署名链 / 加工流水线 / 读数 / 偏离 / 未验项 |
| 本文件 | 新建 |
| [`docs/changes/README.md`](README.md) | 追加一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `python tools/asset/build_hummingbird_robot.py` 自检断言 | 18,336 面 / 10 图元 / 9 材质 / 80 骨 / 6 段 / 4 morph / 底面 `y≈0` / 尺寸 0.108×0.078×0.132 m 全过 | `模拟器已验证`（构建期读数） |
| `npx @gltf-transform/cli inspect` | 场景根、包围盒、顶点数都能正常解析，无扩展依赖 | `模拟器已验证`（结构级） |
| 蒙皮健康度（权重和 / 法线长度） | 权重和恒为 1.0000、法线长度恒为 1.0000、关节下标 ≤ 76 | `模拟器已验证`（JVM 级） |
| 模型查看器（three.js r160，`tools/model-viewer`） | 18,336 面 / 19,760 顶点 / 10 网格 / 9 材质 / **80 骨 / 10 个 SkinnedMesh / 4 个 morph 目标 / 6 段片段各 244 条通道**全部解析成功；`CompanionRoot.scale = 0.0635`、`Box3` 0.082 × 0.0707 × 0.1274 m（姿态帧）、主体占画面 4.7% | 离线本机（引擎内 `未验证`） |
| 归位 TRS 是否被动画覆盖 | 修复前 `HummingbirdRig.scale = 1`、纯红材质占满 100% 像素；修复后 0.0635 / 4.7% | 离线本机（见 [BUG-0346](../bugs/BUG-0346-animated-root-overwrites-baked-placement.md)） |
| 减面形变 | 表面积 6.25 → 5.24（−16%，源单位）：羽毛卡片随边界塌缩变薄 | `未验证`（需要人眼） |
| 在 PICO 引擎里加载 / 播 6 段动作 | **没做**：伴飞体还没接线，模拟器里召唤不出来 | `未验证` |

## 5. 未决问题

| # | 问题 | 需要谁定 |
| --- | --- | --- |
| 1 | 机械蜂鸟的**许可** | **已定：CC BY 4.0（可商用，须署名）**。2026-12-10 从 Sketchfab 公开 API 核实：`license.label = CC Attribution`、`slug = by`、`url = creativecommons.org/licenses/by/4.0/`、`requirements = "Author must be credited. Commercial use is allowed."`。模型页 <https://sketchfab.com/3d-models/robotic-hummingbird-v4-camera-eyes-turbine-bd0fbfd4494146b184fd44ae304f5bad>；下载包里不含 LICENSE 文件，许可只在页面 / API 上。法律全文已存本地副本 `tools/asset/candidates/robotic_hummingbird_v4/LICENSE-CC-BY-4.0.txt`，署名文案写进两处 SOURCE.md | **已解决** |
| 1a | 什么时候换装 | **2026-12-10 负责人定：本轮只保留记录，`ASSET_PATH` 切换与「关于」页署名留到下一轮一起做**。切换时两项必须同批：改 `CompanionSpec.ASSET_PATH` 一行 + 把 §1.1 四行署名落到应用内「关于」页（CC BY 4.0 要求署名 + 标明修改 + 许可链接） | 下一轮开工即可做 |
| 2 | 18,336 面 / −16% 表面积的减面强度能不能接受；不能接受就把上限抬到 30 k 重跑（脚本一个常量） | 负责人看 `tools/asset/out/hummingbird_robot_build/preview_*.png` 后定 |
| 3 | 采用机械版之后，「小蜂」的台词与设计文档里「火喉 / 羽毛」措辞怎么改 | 下一轮（接线时一起做） |
