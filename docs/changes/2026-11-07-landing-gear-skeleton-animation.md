# 修改报告：飞船起落架绑骨与「收起 / 伸出」两段动画（不走 Tripo）

- 日期：2026-11-07
- 触发：负责人指令 —— 「`docs/resources/shipland.glb` 是当前项目的飞船模型，需要为此模型绑定骨架并做 2 组动画：①骨架绑在 3 个起落架上；②动画 1 起落架收起；③动画 2 起落架伸出展开（动画 1 的反向）。调用模型生成 skill，用 Tripo 生成」
- 影响面：需求（新增「起落架收放」资产项）· 设计（ADR-0014 §2.3 骨骼例外）· 代码（新增 `tools/tripo3d/rig_landing_gear.py`，**未改 Kotlin**）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 实现路径修正 | 计划用 Tripo `/animations/rig` + `/animations/retarget` 生成骨架与动画 | **Tripo 不可用**，改本机 Blender 5.4 无头脚本烘焙 | Tripo `rig-check` 对 `shipland.glb` 返回 `riggable=false`（task `a9ed0208-411e-4c3c-befb-ded66b319f63`，0 credits）；`rig` 只支持生物拓扑、没有 `prompt` 字段；`retarget` 只有预设动作 |
| 2 | 资产新增 | 无 | `docs/resources/shipland_rigged.glb`：4 骨 / 硬权重 / 两段 2.0 s 动画 | 负责人指令；`manifest` 登记 `starship/shipland_rig/v1`（`task_type=derived`、`credits=0`） |
| 3 | 设计（骨架政策） | ADR-0014 §2.3：机械刚性关节**一律**用 `TransformComponent` + tween，不许骨骼 | 追加一条**例外**：随模型一起交付的飞船起落架收放，允许 4 骨硬权重的烘焙片段 | 本次交付物是「一个 GLB 里带两段动画」，运行时 tween 需要先拆成 4 个实体、再由代码逐件写轨迹，无法随资产分发 |
| 4 | 工具新增 | 无 | `tools/tripo3d/rig_landing_gear.py`：分组 → 建骨 → 硬权重 → 两段动画 → 校验渲染 → 导出/登记 | 与 `retract_gear.py` 同属「已有模型的派生变体」，0 额度、可复跑 |
| 5 | 坐标系约定 | — | Blender 导入后顶点是 `(gltf.x, −gltf.z, gltf.y)`，脚本内所有阈值/枢轴按 glTF 原始坐标写、读写时换算 | 实测（Blender 5.4 + glTF I/O v5.4.11）LOCAL_BBOX=`[-0.5,-0.4067,-0.1737]…[0.5,0.4067,0.1737]` |

## 2. 每条变更的展开

### 2.1 为什么没有照指令走 Tripo

**Tripo 的绑骨链路没有「让人指定骨架长在哪」的入口**（官方文档原文，2026-11-07 核对）：

| 接口 | 能力 | 对本需求的缺口 |
| --- | --- | --- |
| `POST /animations/rig-check` | 返回 `riggable` 与推荐 `rig_type` | 实测本资产 `riggable=false`，推荐值还是 `quadruped`（把飞船当成四足动物） |
| `POST /animations/rig` | 按生物拓扑自动出骨架；v3.0 另支持 `others` 与 actorcore / unity / unreal / vrm 规范 | **请求体没有 `prompt`**，只能选拓扑；不支持「三条腿各一根骨 + 指定枢轴」 |
| `POST /animations/retarget` | 套预设动作：biped 11 个（idle / walk / run / …）、`others` 仅 hexapod:walk、octopod:walk、serpentine:march、aquatic:march | **没有自定义关键帧 / 上传动作**，无法表达「起落架收起」 |

「编写专业提示词」在绑骨链路上无处可写，硬走只会得到一副穿在船体里的生物骨架 + 一段走路动作。
所以**额度一分没花**（`rig-check` 本身免费，`credits_consumed=0.00`），改走本机 Blender。

### 2.2 骨架与权重

- **4 根骨**：`hull_root`（船体）、`gear_nose`、`gear_main_L`、`gear_main_R`；后三者挂在 `hull_root` 下。
- **枢轴**取各自腿件的「最高点 + x/z 均值」（腿根中心），实测值：

| 骨 | 枢轴（m，glTF 坐标） |
| --- | --- |
| `gear_nose` | `(+0.3478, −0.0408, −0.0011)` |
| `gear_main_L` | `(−0.0045, −0.0335, +0.1561)` |
| `gear_main_R` | `(−0.0057, −0.0335, −0.1557)` |

- **分组**：按连通分量整块分配，判据 = 紧凑（`ext_x ≤ 0.10 m`、`ext_z ≤ 0.085 m`）+ 整体在机腹以下 + 落在腿柱体内。
  实测顶点数 `hull_root 5996 / gear_nose 1501 / gear_main_L 895 / gear_main_R 904`（左右差 9 个顶点，来自 UV 拆点，不是漏件）。
  这条判据是**修正过的**：只按包围盒会把机腹整流罩（`ext_x=0.309 m`）当腿，只按中心会把左右腿判到同一侧。
- **硬权重**：每个顶点权重 1.0 只属于一根骨。机械件不需要过渡带，硬权重同时保证不会撕裂。
- 预算：4 骨 ≤ 72；蒙皮网格 1 个 ≤ 15；每顶点 1 骨 ≤ 4。三角面 7,515、材质 1、贴图 3 张 2048²。

### 2.3 两段动画

- 24 fps，帧 1–49 = **2.0 s**；9 个关键帧/骨，缓动为 smoothstep（首尾速度为 0）。
- `gear_retract`：放下 → 收起。前起落架绕 **glTF Z** 转 −95°（向后收），左右主起落架绕 **glTF X** 转 ±95°（朝机身中线收），同时沿 glTF +Y 抬 **0.06 m**。
- `gear_deploy`：同一套关键帧逐帧取反向（时长、缓动、路径完全对称）。
- 导出后每段 animation 时间轴 `0 … 2.0 s`，49 个采样点；`primitive` 带 `JOINTS_0` / `WEIGHTS_0`，`TANGENT` 保留。

### 2.4 Blender 坐标换算（写代码时的坑）

glTF 的 Y-up 进 Blender 后变成 Z-up，顶点实际是 `blender = (gltf.x, −gltf.z, gltf.y)`。
第一次实现直接拿 Blender 坐标去比「z 在 ±0.10 以内」，结果 `gear_main_L` 分到 0 个顶点、
右腿 805 个——**左右写反**。修法是分类与枢轴都在换算回 glTF 坐标后做，建骨时再换回去。

### 2.5 不是「Tripo 生成失败」

本资产**没有消耗任何 Tripo 额度**，`manifest` 记 `task_type=derived`、`credits=0.0`、`task_id=null`。
与 `starship/anchor/v1`（`retract_gear.py` 的纵向压缩）同一类：都是「已有几何的派生」，
差别只在这次动的是**枢轴层级与关键帧**，不是顶点位置。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`ADR-0014`](../architecture/ADR-0014-3d-asset-format-and-skeleton.md) §2.3 / §2.6 | 追加起落架例外与「硬权重」制作规则；原「机械关节一律不许骨骼」保留为默认，例外要写明理由 |
| [`docs/requirements/index.md`](../requirements/index.md) | 「待建」加一行「飞船起落架骨骼动画（资产已生成，未接线）」 |
| [`docs/resources/SOURCE.md`](../resources/SOURCE.md) | 新增 `shipland.glb` / `shipland_rigged.glb` 的来源、许可、朝向、骨架与动画清单 |
| [`tools/tripo3d/README.md`](../../tools/tripo3d/README.md) | 工具结构补 `rig_landing_gear.py`；命令清单补一条无头调用示例 |
| [`model-generation/SKILL.md`](../../.cursor/skills/model-generation/SKILL.md) | 骨骼预算那段加一句「绑骨/动画不要走 Tripo」，指向本工具 |
| [`docs/changes/README.md`](README.md) | 本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| Tripo `rig-check`（免费） | `riggable=false`，`rig_type=quadruped`，0 credits | 模拟器/本机已验证（真实 API 调用） |
| 逐帧顶点位移（Blender 求值网格） | 帧 1/25/49：`hull_root` 最大位移 **0.0000 m**；三条腿末帧位移 0.26–0.31 m | 本地已验证 |
| 收起后遮挡测试（从下方射线打船体面） | 帧 1：`nose 5.6% / L 2.3% / R 2.0%` 在机腹内；帧 49：**98.8% / 99.8% / 100%** | 本地已验证 |
| `tripo.py validate --allow-skin --max-triangles 8000 --max-texture 2048` | **PASS**：7,515 tris / 1.000×0.347×0.813 m / 1 材质 / 3×2048² 贴图 | 本地已验证 |
| 导出结构 | 1 skin / 4 joints / 2 animations（`gear_retract`、`gear_deploy`），各 49 帧、0–2.0 s | 本地已验证 |
| 反向对称性（逐通道比对 GLB 采样值） | `deploy[i] == retract[48−i]`，最大误差 **2.31e-07**（浮点精度）；时间轴对称误差 5.96e-08 | 本地已验证 |
| 渲染图（收放过程 5 张） | 产物在 `tools/tripo3d/out/landing_gear/verify/`，供人眼验收 | **未验证（观感）** |
| PICO 运行时播放 | 未接入、未在模拟器/真机播过 | **未验证** |

## 5. 未决问题

1. **观感未人眼验收**：收放过程是否「像真起落架」、腿件之间是否穿插、收起后有没有从侧面露出——需要负责人看渲染图或模型查看器。
2. **贴图 2048×3 超项目预算（1024）**：这份源资产本来就是这样；进 `assets/` 前要么接受，要么降到 1024（`convert` 扣额度，或本地重采样）。本次没有动。
3. **是否改回运行时 tween**：若后续要单个零件独立控制（例如单条腿故障、起落架被撞），烘焙片段不如 `TransformComponent` 灵活；届时按 ADR-0014 §2.3 的默认规则改。
4. **接入位置**：`shipland_rigged.glb` 还没进 `app/src/main/assets/`，也没写播放代码。接线时要确认用 `findSkinnedMeshEntity()` + `getAnimationResources()` 按名字取 `gear_retract` / `gear_deploy`（ADR-0014 §2.7）。
