# 修改报告：骨架关节可写性（V1）判定为"写了不出画"，手势走预烘焙片段

- 日期：2026-11-24
- 触发：自查发现（`avatar-and-locomotion.md` §7 V1 一直挂着"未验证"，而它决定手势走 IK 还是片段）
- 影响面：设计（`design/avatar-and-locomotion.md`）· 代码（`avatar/adapter`、`surface/adapter`、`content`、`debug/command`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计结论 | 「手部 IK **必须先验证**骨架子实体是否可写」；两条分支都留着 | **V1 判定为不可用** ⇒ 手势只有**预烘焙片段**一条路（张开 / 握持 / 指向，交叉淡入 0.15 s） | 模拟器实测（本轮）：同帧写→读 0.00°，跨 150 帧偏差 0.00°，但第三人称 A/B 看不出任何姿态变化 |
| 2 | 平台事实 | 「没有骨骼写入口」 | 「关节 ECS 变换**可写、不被动画回写**，但**写了不改变渲染姿态**」 | `avatar probe` / `avatar probe report` + `shot.py --diff` |
| 3 | 调试面 | 只有 `avatar probe`（同帧写→读） | 增加跨帧保持探针（`avatar probe report`）与换骨换角度（`avatar probe hold <骨> [度]`） | 同帧写→读只能证明"平台不拒绝写入"，证明不了"出画" |

## 2. 每条变更的展开

### 2.1 V1 的判定与依据

- **原来的设计**：`docs/design/avatar-and-locomotion.md` §2.2 手那一行写「**V1 通过** ⇒ 两骨 IK + 每指 3 骨弯曲；**V1 失败** ⇒ 预烘焙手势三档」；§7 V1 行写「`findSkeletonRootEntity()` 返回的 skeleton root，其 `getChildren()` 是否就是关节实体、`TransformComponent` 是否可写」。
- **新的设计**：V1 = **不可用**。关节实体确实可写（节点名就是 VRM 骨名），但写进去的旋转**不改变渲染姿态**，所以程序化 IK / 逐指弯曲这条路在 SDK 6.1.9 上不成立。手势按预烘焙三档走。
- **为什么改**（三组实测，全部在模拟器 `emulator-5554`，地表 Stage `egress` 之后）：
  1. **同帧写→读**：`avatar probe` ⇒ `骨=J_Bip_L_Hand 偏差=0.00° 还原=true`（写入被接受，读回同一个值）。
  2. **跨帧保持**：`avatar probe report` ⇒ `骨=J_Bip_C_Head 采样=150帧 保持=150帧 首次偏离=无 最大偏差=0.00°`。说明**动画系统不回写**关节的 `TransformComponent`（否则下一帧就会被盖回原值）。
  3. **是否出画**（决定性）：让形象可见（`avatar stick 0.35` ⇒ `阶段=AIM 可见=是`），第三人称 A/B 逐块求差：
     | 对照组 | 差异 > 8 的像素占比 | 8×8 分块里形象区（行 4–7 / 列 3–4） |
     | --- | --- | --- |
     | `avatar body off` vs `on`（正控：方法能看见形象） | **4.35%** | 行 5 = 63.4 / 57.6 |
     | 同一姿势连续两帧（基线：空闲摆动） | 2.22% | 行 4 = 7.3 / 5.8 |
     | 头 90° 保持 vs 基线 | **1.20%** | 行 4 = **4.8 / 4.5** |
     | 脊椎 90° 保持 vs 基线 | **1.18%** | 行 4 = **5.3 / 4.9** |

     脊椎转 90° 会把整个上半身搬走，画面里却比"同样站着的两帧"还不像变过 ⇒ 写入没有进入渲染。
- **影响**：
  - 设计：§1 平台约束表该行、§2.2 手那一行、§3.2 手势说明、§7 V1 行；计划文档 `P4-D6f` 与 W4 汇总行。
  - 代码：`AvatarRigEntity.probeJointWritability` 的回执措辞（"关节可写（同一帧可读回）"，不再暗示 IK 可走）；
    新增 `startJointHoldProbe` / `tickJointHoldProbe` / `jointHoldReportLine`；
    `SurfaceWorldRig.probeAvatarJoint` 顺带布下保持探针、新增 `probeAvatarJointReport` / `holdAvatarJoint`；
    `DebugCommand.AvatarJointProbeReport` / `AvatarJointHold`；解析器 `avatar probe report` / `avatar probe hold`。
  - 行为：**没有任何产品行为变化** —— 探针只写一根骨、窗口结束还原，形象可见性 / 移动 / 动画都不受影响。
- **没覆盖的**：
  - 真机未验（模拟器与真机的 ECS 实现是否一致，未核实）；
  - "没有片段在播时写关节是否出画"未测（手势一定在 idle/walk 片段播放期间触发，该分支对产品无意义）；
  - 预烘焙手势三档**尚未制作**（Tripo 预设动作里没有手势，需要在 Blender 里绑完再做三段再导出）。

### 2.2 为什么保留探针（而不是一次性删掉）

V1 的结论依赖"写入是否改变了渲染"，而这条以后再出问题（换 SDK 版本、换模型、开机型）只能用同一套 A/B 复查。
所以探针留成**可复跑的调试入口**，而不是一次性脚本：`avatar probe`（数值）→ `avatar probe hold 脊椎 90`（视觉）→ `avatar probe report`（跨帧结论）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/avatar-and-locomotion.md`](../design/avatar-and-locomotion.md) | §1 平台约束行改为「关节可写；写了不出画」；§2.2 手改为预烘焙；§3.2 手势说明；§7 V1 标为已验并写判据 |
| [`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) | `P4-D6f` 的"未实现"改成"V1 已判，只能预烘焙"；W4 汇总行从"未验证"里划掉 SDK 写关节 |
| [`knowledge-base/pico-emulator/06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) | 新增「关节 ECS 变换可写但不影响渲染」这一条平台事实（含实测方法与数字） |
| [`knowledge-base/CHANGELOG.md`](../knowledge-base/CHANGELOG.md) | 追加本次结论一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 `avatar probe` | `骨=J_Bip_L_Hand 偏差=0.00° 还原=true`（同帧写→读） | `模拟器已验证` |
| 模拟器 `avatar probe report`（头 90°，150 帧） | `保持=150帧 首次偏离=无 最大偏差=0.00°`（动画不回写） | `模拟器已验证` |
| 模拟器 A/B（`shot.py --diff`，正控 + 基线 + 两组大角度） | 脊椎 / 头 90° 均低于空闲摆动基线 ⇒ 写入不出画 | `模拟器已验证` |
| JVM `DebugCommandAvatarParseTest` | `avatar probe` / `report` / `hold` 的解析与拒绝用例全绿 | `JVM 已验证` |
| JVM 全量 `:app:testDebugUnitTest` | **371 类 / 3585 例 / 0 失败 / 1 skipped** | `JVM 已验证` |
| 真机 | 未跑 | `未验证` |

## 5. 未决问题

1. **手势三档怎么出**：需要在 Blender 里给 `crew_member_rigged_v1` 做 `GestureOpen` / `GestureGrip` / `GesturePoint` 三段再导出（Tripo 预设动作没有手势）。
2. **真机是否与模拟器一致**：真机的 ECS 关节是否也"可写但不出画"，`未验证`；若真机出画，则 V1 结论要按真机改。
3. **V1 的第二问**：`findSkeletonRootEntity()` 只给根，关节名只能按 `getName()` 遍历（本探针用的就是这条路）；将来若要按骨名索引，可以把这个遍历抽成公共工具，本轮没有抽（只有一个调用点）。
