# 修改报告：虚拟形象交付口径（绑骨 / 片段 / 第一人称）按实测修正

- 日期：2026-11-24
- 触发：自查发现（实现 `P4-D6f` 时用 Tripo `rig-check` / `rig` / `retarget` 实测出与设计稿不同的骨名、骨数、片段时长）
- 影响面：设计 · 代码（`avatar/**`、`surface/adapter`）· 资产（`app/src/main/assets/character/`）
- 相关报告：[`2026-11-24-egress-portal-and-avatar.md`](2026-11-24-egress-portal-and-avatar.md)（第 8 条"虚拟形象"的方案定稿）

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 骨名用 Mixamo / VRM 兼容写法（`UpperArm.L` / `Hand.R`） | 交付件实际是 **VRM 0.x 命名**（`J_Bip_L_UpperArm`）；代码口径以交付件为准，Mixamo 写法只作别名 | Tripo `spec=vrm` 产出；`AvatarRig.Bones.REQUIRED` 21 根全部 `J_Bip_` 前缀，实测"缺必需骨=无" |
| 2 | 设计修正 | 骨骼 51 根（躯干 5 + 肩臂 8 + 指 30 + 腿 8） | 交付件 **55 关节** = 躯干 6（含 `UpperChest`）+ 肩臂 8 + 指 30 + 腿 8 + 2 眼球；**必需骨仍 21**，上限 72 不变 | `POST /animations/rig` 回执与 GLB 节点实测 |
| 3 | 设计修正 | 6 段动作（`Idle` / `Walk` / `Run` / `Jump` / `GestureOpen` / `GestureGrip` + `GesturePoint`） | 交付 **4 段**：`idle` 15.37 s · `walk` 2.37 s · `run` 1.27 s · `jump` 2.23 s；手势三档**未交付**，缺片段按设计降级到 `idle` | Tripo `retarget` 只接受预设动作，预设里没有手势 |
| 4 | 新增 | — | 片段时长与"本项目目标循环时长"分离：走 2.37 s → 1.05 s（**2.257×**）、跑 1.27 s → 0.75 s（**1.693×**），速率公式 `clamp(v/v_base, 0.6, 1.6) × 资产补偿`，最终夹在 0.3–3.2 | 模拟器实测：走速率 1.35、跑速率 1.22（加速段），步频肉眼不拖脚 |
| 5 | 设计修正 | 跳跃 = 0.6 s 片段 + 0.35 s / 0.6 m 垂直位移 | v1 **只播 2.23 s 片段，不做垂直位移**（片段自带大幅起跳与落地）；`JUMP` 一次性、播完按速度回落 | 预设 `jump` 实测 2.23 s；不做位移是为了不引入"船与地面高度"第二套口径 |
| 6 | 设计修正 | 第一人称"尽量把头部拆独立蒙皮网格，只隐头" | 交付件是**单个蒙皮网格**（头部未拆）⇒ 第一人称**整体隐藏**，全息移动（`AIM`）显示整体 | 设计稿 §3.4 已预置这条降级分支，本轮按它落地 |
| 7 | 新增 | — | 交付件身高 **1.00 m**、原点在脚底；运行时乘 `DISPLAY_SCALE = 1.6` 显示，**不烘进 GLB**（避免骨骼位移被缩放重算） | GLB 包围盒 `0.2096 × 1.0000 × 0.2653 m`，`bbox_min.y = 0` |
| 8 | 新增（调试） | 形象只能靠产品输入驱动 | `avatar jump` / `avatar body on\|off` 两条调试指令（只伪造输入与显隐，不摆位） | 模拟器没有手柄摇杆轴与跳跃键（KB C15） |

---

## 2. 每条变更的展开

### 2.1 骨名以交付件为准（第 1 条）

- **原来的设计**：`docs/design/avatar-and-locomotion.md` §3.1 —— "名称用 Mixamo / VRM 兼容写法（后缀 `.L` / `.R`）"，
  表格写 `Hips` / `UpperArm.L/R` / `Thigh` 之类。
- **新的设计**：唯一权威是交付件里的节点名（VRM 0.x）：

  | 组 | 骨名（交付件） | 数量 |
  | --- | --- | --- |
  | 躯干 | `J_Bip_C_Hips` `J_Bip_C_Spine` `J_Bip_C_Chest` `J_Bip_C_UpperChest` `J_Bip_C_Neck` `J_Bip_C_Head` | 6 |
  | 肩臂 | `J_Bip_L/R_Shoulder` `_UpperArm` `_LowerArm` `_Hand` | 8 |
  | 腿 | `J_Bip_L/R_UpperLeg` `_LowerLeg` `_Foot` `_ToeBase` | 8 |
  | 手指 | `J_Bip_L/R_<Thumb\|Index\|Middle\|Ring\|Little><1..3>` | 30 |
  | 眼 | `J_Adj_L/R_Eye` | 2 |

  必需骨 21 根（躯干 5 + 肩臂 8 + 腿 8，`UpperChest` 可选），写进 `AvatarRig.Bones.REQUIRED`；
  Mixamo → VRM 的换算放 `AvatarRig.Bones.BONE_ALIASES`，只在将来接玩家上传时用。
- **为什么改**：设计稿的写法在交付件里**一个都不存在**；两个都收会让"缺骨"判定永远缺一根。
- **影响**：`avatar/AvatarRig.kt`、`avatar/adapter/AvatarRigEntity.kt`、`design/avatar-and-locomotion.md` §3.1、
  `AvatarRigTest`（骨名与数量）。
- **没覆盖的**：`AvatarImport.validate`（D6g）还没写，别名表目前无调用方。

### 2.2 片段集合从 6 段降到 4 段（第 3、4 条）

- **原来的设计**：§3.2 的六段表，时长是"设计目标"（Idle 2.0 / Walk 1.0 / Run 0.7 / Jump 0.6）。
- **新的设计**：

  | 片段名（GLB） | 设计名 | 原长 | 目标循环 | 基准速度 | 补偿倍数 |
  | --- | --- | --- | --- | --- | --- |
  | `idle` | `Idle` | 15.37 s | —（按原速） | 0 | 1.0 |
  | `walk` | `Walk` | 2.37 s | 1.05 s | 1.4 m/s | 2.257 |
  | `run` | `Run` | 1.27 s | 0.75 s | 3.2 m/s | 1.693 |
  | `jump` | `Jump` | 2.23 s | 一次性 | 0 | 1.0 |

  档位由**实测速度**反推（0.15 / 2.2 m/s 两个阈值），不按键选档；缺片段降级到 `idle` 并打警告。
- **为什么改**：Tripo 的 `preset:*` 只有 4 段；段长是交付件的实测值，不是可设计值。
  补偿倍数解决"演示节奏（2.37 s 一圈）与真人步频（1.05 s）不一致"的问题。
- **影响**：`AvatarRig` / `AvatarMotion` / `AvatarRigEntity`、`design/avatar-and-locomotion.md` §3.2。
- **没覆盖的**：手势（`GestureOpen/Grip/Point`）没有交付件，D6f 的手势部分**未实现**；
  逐指弯曲依赖"骨架关节可写"，仍未验证（§7 V1 保持"未验证"）。

### 2.3 跳跃不做垂直位移（第 5 条）

- **原来的设计**：§2.4 —— "播 `Jump` 片段 + 0.35 s / 0.6 m 垂直位移（纯运动学）"。
- **新的设计**：v1 只播片段，**不改形象高度**；`JUMP` 从按键上升沿起算，剩余时长按片段长 2.23 s 递减，
  播完回落到"速度判定"的那一档。空中再按不重播（避免抽帧）。
- **为什么改**：片段自带大幅起跳与落地，叠加程序化位移会出现"跳两次"；
  且形象高度与 `StageGroundSampler` 的地面贴合是两套口径，v1 不引入第三套。
- **影响**：`AvatarMotion`（`jumpRemainingS`）、`AvatarMotionTest`、`design/avatar-and-locomotion.md` §2.4。
- **没覆盖的**：跳跃与地形（斜坡 / 台阶）的交互；将来要位移时在 `applyAvatarPose` 叠加，不改状态机。

### 2.4 第一人称整体隐藏（第 6 条）

- **原来的设计**：§3.4 首选"隐头、留身体"，把拆头写进交付要求。
- **新的设计**：交付件单网格 ⇒ 第一人称（`IDLE` / `SETTLE`）`setVisible(false)`；
  全息移动 `AIM`（含走 / 跑 / 跳）`setVisible(true)`。`avatar body on|off` 只做 A/B 取证的旁路开关。
- **为什么改**：模型已交付，改不了网格分组；设计稿本来就写了这条降级分支。
- **影响**：`surface/adapter/SurfaceWorldRig.applyAvatarPose`、`AvatarRigEntity.setVisible`。
- **没覆盖的**：手势提示（第一人称只留提示）没做。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/avatar-and-locomotion.md`](../design/avatar-and-locomotion.md) | §2.4 跳跃改为"只播片段"；§3.1 骨表换成交付件 VRM 名（21 必需 / 55 关节）；§3.2 片段表换成 4 段实测时长与补偿倍数；状态行改为"已实现（D6f 资产 + 运行时）" |
| [`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | `P4-D6e` / `P4-D6f` 状态与验证结论 |
| [`docs/changes/README.md`](README.md) | 一行索引 |
| [`docs/handover/handoff-2026-11-24.md`](../handover/handoff-2026-11-24.md) | 本轮进展与未完成项 |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| Tripo `rig-check` → `rig(spec=vrm)` → `retarget(4 段, animate_in_place)` | 55 关节、30 指骨、4 段片段；交付件 7 671 面 / 1 材质 / 1024² / 1.00 m 高 | 未验证（工具链回执，未在头显上复测） |
| JVM：`AvatarMotionTest`（10 例）+ `AvatarRigTest`（9 例）+ `DebugCommandAvatarParseTest`（+2 例） | 速度→档位、速率夹取、跳跃上升沿、缺片段降级、骨表与片段名、资产存在性全通过；全量 **370 类 / 3566 例 / 0 失败 / 1 skipped** | 模拟器已验证（JVM 单测） |
| 模拟器：`egress` → `avatar status` | `AVATAR: 形象已加载 骨架根=1 片段=[idle, jump, run, walk] 缺必需骨=[无] 缩放=1.6` | 模拟器已验证 |
| 模拟器：`avatar stick 0.5` / `1` / `jump` / `0` | 走 `WALK/walk 速率1.35` → 跑 `RUN/run 速率1.22` → `JUMP/jump 速率1.00` → 松杆 `SETTLE` 世界平移 8.00 m、脚下地面 0.00 m、形象回玩家脚下、可见=否 | 模拟器已验证 |
| 模拟器：`avatar body on/off` 截图差分 | 中央下方一块竖直区域差 43.1 / 17.4（最大 238），其余 0.0 ⇒ 形象网格真的在画 | 模拟器已验证 |
| 真机 | 未跑（模拟器无手柄摇杆轴与跳跃键，帧开销也未量） | 未验证 |

---

## 5. 未决问题

- 手势 6 段里的 3 段（`GestureOpen` / `Grip` / `Point`）无交付件；`§7 V1`（骨架关节可写）仍未验证，
  所以"逐指弯曲"与"预烘焙手势"两条路都还没落地。
- 形象每帧骨骼播放 + 地形采样的帧开销（`§7 V4`）未在一体机上量。
- 走 / 跑的步频补偿倍数（2.257 / 1.693）只有肉眼判据"不拖脚"，没有逐帧足底接触的量化判据。
- `AvatarImport` 上传校验（D6g）尚未实现，别名表暂无调用方。
