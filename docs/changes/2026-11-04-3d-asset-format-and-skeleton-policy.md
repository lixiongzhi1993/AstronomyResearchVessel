# 修改报告：3D 资产格式与骨骼政策从「绝对禁止」改为「默认禁止 + 有机形变例外」

- 日期：2026-11-04
- 触发：用户提问「当前项目技术栈使用 3D 模型文件，需要哪种格式？骨骼绑定如何处理？」
- 影响面：需求 / 设计（资产管线）· 架构（新增 [ADR-0014](../architecture/ADR-0014-3d-asset-format-and-skeleton.md)）·
  **无代码改动**

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求补充 | 格式从未被正式定过（只在技能里散写"GLB 不转格式"） | 五种受支持格式里，**静态件用 GLB**、编辑器资产用 USD、**多动画角色用 glTF** | 官方《骨骼动画》格式限制 + USD 单 `skel:animationSource` 限制 |
| 2 | 设计修正 | `model-generation` 技能写死「骨骼 / 动画：**不允许**」 | **默认不允许**；**只有有机形变**（生物 / 角色 / 软管束）可按预算例外，且需显式 `--allow-skin` | 用户提问暴露"绝对禁止"缺少例外口径；平台明确支持骨骼动画 |
| 3 | 新增约束 | 无 | 骨骼预算：单模型 **≤72**（建议）/ 硬上限 1024 设备 · **512 编辑器** / 每顶点 **4** 权重 / 蒙皮网格 **≤15** | 官方《骨骼动画》限制表 + KB `03-performance-budget.md` §1.1–1.2 |
| 4 | 新增约束 | 加载路径未定 | **当前选 A**：`app/src/main/assets` + `Entity.load`；**B**（`editor-asset` + Spatial Tools → `.bundle`）只在需要编辑器摆位 / Timelines 时切 | 现状无 `editor-asset` 模块、无 Spatial Tools 插件（改 B 等于同时改构建链） |
| 5 | 新增约束 | 机械部件怎么动没写 | 机械刚性关节**禁止**用骨骼，用 `TransformComponent` + tween/orbit | 骨骼做刚性关节多付权重/采样成本，且无法 JVM 单测 |

## 2. 每条变更的展开

### 2.1 格式：从"散写"到"矩阵"

- **原来的设计**：`model-generation/SKILL.md` 只写"保持 GLB 不转格式（glTF 与 USD 都以米为单位）"，
  没有写"什么资产该用哪种格式"，也没有写多动画角色的选型。
- **新的设计**：见 [ADR-0014](../architecture/ADR-0014-3d-asset-format-and-skeleton.md) §2.1。
  关键依据是官方《骨骼动画》写明的 **USD 每套骨骼只能绑一个 `rel skel:animationSource`**，
  所以"运行时切多套动画"必须走 glTF。
- **为什么改**：用户直接问格式；在此之前没有任何文档能回答"多动画怎么办"。
- **影响**：`model-generation` 技能、ADR-0014；代码无影响。
- **没覆盖的**：`fbx` 的转换路径（USD Converter 不列 fbx，只能先在 DCC 里另存）。

### 2.2 骨骼：从"绝对禁止"到"默认禁止 + 例外"

- **原来的设计**：`model-generation/SKILL.md`「尺度与预算」表最后一行：`骨骼 / 动画 | 不允许`。
- **新的设计**：默认仍然禁止；**只有有机形变**允许，且必须同时满足：
  ① 先证明程序化 / tween / orbit 做不出来；② 按 §2.4 预算；③ `validate_glb.py --allow-skin` 显式放行。
  机械刚性关节（门、旋钮、机械臂）**仍然禁止**用骨骼。
- **为什么改**：平台明确支持骨骼动画（`findSkinnedMeshEntity` / `getAnimationResources` /
  `playAnimation`），把"不支持"和"我们不允许"混在一句话里，会让人误判技术边界。
  但放开不等于推荐——本项目没有真机，蒙皮缺陷（权重不一致撕裂）只能人眼发现。
- **影响**：`model-generation` 技能那一行、ADR-0014 §2.3；`validate_glb.py` 默认仍 `allow_skin=False`，
  **代码没动**（默认值本来就与"默认禁止"一致）。
- **没覆盖的**：`--allow-skin` 目前只有库函数参数、没有 CLI 开关透传；真要用例外时补。

### 2.3 加载路径：明确选 A

- **原来的设计**：技能写"模型放 `editor-asset/src/main/res3d/`，构建期编成 `.bundle`"，
  但仓库里 `editor-asset/` 根本不存在，`settings.gradle.kts` 只 `include(":app")`。
  → 文档描述了一条**当前走不通**的路径。
- **新的设计**：当前走 A（`assets/` + `Entity.load`）；B 的触发条件写清（需要在编辑器摆位 / 用 Timelines）。
- **为什么改**：文档与仓库事实不一致，是最容易让人白干一天的坑。
- **影响**：ADR-0014 §2.2；技能里那段"放 `editor-asset`"要改成"结构就位后再走 B"。
- **没覆盖的**：A 路径的加载耗时与内存峰值未测（ADR §5 第 1 条）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`architecture/ADR-0014-…`](../architecture/ADR-0014-3d-asset-format-and-skeleton.md)（新） | 完整取舍：格式矩阵 / 加载路径 / 骨骼政策 / 预算 / 单位与轴向 / 制作规范 / 运行时约定 / 未验证 |
| [`changes/README.md`](../changes/README.md) | 索引加一行 |
| [`requirements/index.md`](../requirements/index.md) | 「已定」表加一行（3D 资产格式与骨骼管线） |
| [`.cursor/skills/model-generation/SKILL.md`](../../.cursor/skills/model-generation/SKILL.md) | 「骨骼 / 动画」行改为默认禁止 + 例外条件；「Spatial Editor 侧」段注明当前走 A、B 为将来路径 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 仓库事实核对 | `editor-asset` 不存在、`settings.gradle.kts` 只有 `:app`、`assets/` 无模型文件 | 已核实（本机） |
| 官方格式表 / 骨骼限制表 | 本机语料 `PICO\sdk\6.1\agent-vault\spatial\documentation\` 原文 | 官方文档（**未实测**） |
| 运行时 API 调用顺序 | 同一份官方文档的示例代码 | 官方文档（**未实测**） |
| 骨骼例外路径 | 未跑过任何带 skin 的 GLB | `未验证` |

## 5. 未决问题

1. **`--allow-skin` 的 CLI 透传**：现在只有 `check(allow_skin=...)` 形参；出现第一个例外资产时补开关与记录字段。
2. **是否要统一强制 `CullingMode.BACK`**：KB 只记了 USD 导入后可能变 `NONE`，GLB 未验；
   在拿到第一个模型并跑过之后决定，别提前加"一刀切"。
3. **美术风格未定**：`model-generation` 的 `style_suffix` 仍是占位；骨骼例外要等风格定了才有意义
   （现在生成的角色也会被重做）。
