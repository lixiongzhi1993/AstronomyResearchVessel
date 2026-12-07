# 修改报告：出舱形象的第一人称绑定（拆件显隐 / 刚体手挂件 / 无腿部追踪的挪步）

- 日期：2026-12-05
- 触发：用户反馈 —— ①「玩家没有使用第三视角移动的时候，玩家和模型位置重合，此时模型头部和手的骨骼应该与玩家的视角（VR 头显）、以及手部（手势操作时）/手柄（手柄操作时）对应绑定，手部绑定应该有读取手关节动作数据的接口」；
  ②「做双手挂件，并且第一人称视角下头对玩家自己隐藏（外部视角可以看到头，为后续游戏联机做准备），但是身体和四肢都显示，无腿部追踪的时候，头移动位置则身体跟随位移，脚需要有对应的挪动动作。这一需求完全参考游戏 VRChat 中常用人物模型的设计」
- 影响面：设计（§2.2 / §3.3 / §3.4 新增 3.4.1 / §7 V3）· 代码（`avatar`、`locomotion`、`platform`、`surface/adapter`、`debug/command`）· 资产（新增 `crew_member_rigged_v2_first_person.glb`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 · 第一人称 | 交付件是单网格 ⇒ **整体隐藏**形象；第一人称看不见自己的身体 | 离线按主导蒙皮骨拆成 4 段蒙皮 + 2 只**无蒙皮刚体手**；第一人称藏 `BodyForearms` / `BodyHead`（或 `Face` + `Hairs`），保留躯干、上臂与刚体手 | 用户「身体和四肢都显示」+ V1 结论（骨骼写不进渲染） |
| 2 | 设计 · 手部 | 无手部绑定；手只能靠动画片段摆动 | 新增 **26 关节手部数据接口**（`HandPose`）→ 手柄腕位姿降级 → 换算成挂件目标 → 每帧写刚体手 transform | 用户「手部绑定应该有读取手关节动作数据的接口」 |
| 3 | 设计 · 无腿追踪 | 摇杆走时有步速；**物理走动时速度恒 0** ⇒ 脚永远不迈 | `HeadMotionSampler`：头显水平位移 → 低通 + 死区 → 平滑步速，只在 `IDLE` 段喂 `AvatarMotion` | 用户「头移动位置则身体跟随位移，脚需要有对应的挪动动作」 |
| 4 | 资产 | `crew_member_rigged_v1.glb`（单网格 / 55 骨 / 4 片段） | 新增 `crew_member_rigged_v2_first_person.glb`：同几何同材质同片段，节点拆成 6 个 | 见 `assets/character/SOURCE.md` |
| 5 | 代码 · 手部换算 | 无 | `AvatarHandBinding`：握持点后退到手腕（`WRIST_BACK_M`）、挂件局部轴对齐、坏数据返回 `null` | 模拟器上刚体手不能靠 IK，只能按腕位姿摆放 |
| 6 | 调试 | 无 | `avatar hand [status]` / `avatar hand inject on\|off` | 模拟器手柄位姿是静态占位（KB C37），否则"手跟不跟"只能读代码 |

## 2. 每条变更的展开

### 2.1 第一人称按部件显隐（替代"整体隐藏"）

**原来的设计**：`docs/design/avatar-and-locomotion.md` §3.4 —— 交付件只有一个整体网格，
所以第一人称 `setVisible(false)` 整体隐藏，第三视角（`AIM`）才显示。

**新的设计**：

| 节点 | 蒙皮 | 第一人称 | 第三人称 |
| --- | --- | --- | --- |
| `BodyCore` | 有 | 可见 | 可见 |
| `BodyUpperArms` | 有 | 可见 | 可见 |
| `BodyForearms` | 有 | 隐藏 | 可见 |
| `BodyHead` / `Face` + `Hairs` | 有 | 隐藏 | 可见 |
| `AvatarFpHandL` / `AvatarFpHandR` | **无** | 可见（每帧写 transform） | 隐藏 |

口径只有一处：`avatar/AvatarParts.kt` 的 `hiddenParts(viewpoint)`。

**为什么必须同时藏蒙皮前臂**：刚体手是从前臂 + 手那段三角形**复制**出来的（原点在手腕），
两者在同一位置。第一人称如果只藏头，前臂会与刚体手重叠 —— 手臂穿模 + 双份描边。

**为什么手必须是 `skins = 0`**：§7 V1 已判"ECS 关节写变换不改变渲染姿态"（写了能读回、不出画），
所以蒙皮网格的手永远停在片段姿势上。要让它跟手柄 / 手部追踪，只能是**刚体节点**由我们每帧写 transform。

**为什么第三人称要藏刚体手**：否则头与前臂（蒙皮）与手（刚体）会同时在画里，看起来四只手。

**影响**：`avatar/AvatarParts.kt`（新）、`avatar/adapter/AvatarRigEntity.kt`（按表显隐、写手）、
`surface/adapter/SurfaceWorldRig.kt`（`IDLE` 切第一人称、`AIM` 切第三人称）、
`tools/asset/split_avatar_first_person.py`（离线拆分）。

### 2.2 手部数据接口（26 关节 → 挂件目标）

| 层 | 类 | 说明 |
| --- | --- | --- |
| 域数据 | `avatar/HandPose.kt` | `HandFrame` / `HandJointPose` / `HandJointKind`（26）/ `HandSource`；**不 import SDK** |
| 适配 | `avatar/adapter/HandPoseSource.kt` | 唯一 `import com.pico.spatial.tracking.hand.*`；手部追踪可用给 26 关节，否则手柄只给 `WRIST` |
| 换算 | `avatar/AvatarHandBinding.kt` | 纯函数：握持点 → 手腕（`WRIST_BACK_M = 0.06 m`，只对手柄来源后退）；NaN / 超距（> 1.2 m）/ 退化四元数一律丢弃 |
| 实体 | `avatar/adapter/AvatarRigEntity.kt` | 形象本地系 = 逆旋转 × (目标 − 根位置) / `DISPLAY_SCALE`，再乘 `PROP_ORIENTATION`（绕 Y 90°，把挂件局部 +X 转成指尖朝前） |

**权限**：`AndroidManifest.xml` 声明 `com.picovr.permission.HAND_TRACKING`，运行时经
`platform/ActivityLookup.findActivity()` 找到 Activity 申请一次；拿不到就降级手柄并打一行日志。

**明确的边界**：接口读得到 26 个关节，但**当前资产没有可驱动的指骨**（V1），
所以手指不会动。26 关节留给将来的每指道具 / 手势判定，**不得**对外承诺"手指会动"。

### 2.3 无腿部追踪时的挪步（`HeadMotionSampler`）

- 输入：头显水平位置（Stage 米）。输出：平滑步速（m/s）。
- 一阶低通 `τ = 0.12 s`；死区 `0.12 m/s`（站立呼吸 / 转头晃动 ≈ 0.06 m/s 被压回 0）。
- **瞬移重锚**：单帧位移折算速度 > `6.0 m/s`（世界平移 / `avatar travel` / 调试摆位）时，
  只更新位置、输出 0 —— 否则一次摆位会被读成"一步迈出 5 米"，脚会抽搐一次。
- 只在 `IDLE` 段生效：`AIM` 段速度由落点与档位给（摇杆走时头部晃动不能混进去）。
- 喂给既有的 `AvatarMotion` 分档（`WALK` ≥ 0.15、`RUN` ≥ 2.2 m/s），**不新增第二套动画状态机**。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/avatar-and-locomotion.md` §3.4 | 整体隐藏 → 按部件显隐表 + 拆分/刚体手的三条理由 |
| 同上 §3.4.1（新） | 手部数据四层接口表 + "关节读得到但指骨驱动不了"的边界 |
| 同上 §3.3 | 蒙皮网格预算：1 → 4 段蒙皮 + 2 只刚体挂件 |
| 同上 §2.2 | 步速来源改为 `HeadMotionSampler`（低通 / 死区 / 重锚 / 只在 IDLE） |
| 同上 §7 V3 | 从"待验"改为"已验（部件按表显隐 + 挂件被写入）"，并写明未验的部分 |
| `app/src/main/assets/character/SOURCE.md` | 新增 v2_first_person 的来历、节点表、复现命令 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 全量 | `5340` 例 / `0` 失败（新增 `AvatarPartsTest` 3 例、`HeadMotionSamplerTest` 7 例、`AvatarHandBindingTest`、`HoloportDriverTest` 补 2 例） | 已验证（JVM） |
| `assembleDebug` | 通过 | 已验证（编译） |
| 模拟器 · 部件与显隐 | `avatar status` → `观察=第一人称 可见=true 部件=6/8 隐藏=BodyForearms,BodyHead,Face,Hairs 手=LEFT,RIGHT` | 模拟器已验证 |
| 模拟器 · 手部链路 | `avatar hand status` → `来源=手部追踪/手柄 注入=on 挂件目标=2 本帧手=[LEFT=INJECTED … LEFT/RIGHT]`；`scene objects` 里 `AvatarFpHandL/R` 与 `BodyCore` 同时在场 | 模拟器已验证 |
| 模拟器 · 手挂件出画 | `avatar hand inject on` 后画面下方中央（x ≈ 0.39–0.46 屏宽、y ≈ 0.68–0.78 屏高）出现一块被随身光照亮的手形；以 `avatar body off` 做对照逐 16×16 分块求差，该块的均值 **501.8** 而**其余分块中位数为 0**，即"只在那个位置多出来一个硬边物体"（关灯导致的软差异是全场低值，不构成尖峰） | 模拟器已验证（**只判"画了没有、画在哪"**；朝向 / 比例未判） |
| 真机 | 未测 | 未验证 |

## 5. 未覆盖的

- **手挂件在画面里的朝向 / 比例是否观感正确**：模拟器手柄位姿是静态占位，只能用 `avatar hand inject` 摆假手；
  真机的腕位姿质量、手指朝向、与蒙皮前臂的接缝都需要真机确认。
- **真机手部追踪**：模拟器没有 Full Space 手部追踪权限（日志 `没有 Activity，无法申请 HAND_TRACKING`）；
  26 关节通道只在 JVM 用假数据测过。
- **`Sendagaya Shibu`（更精细的二次元模型）未接进 APK**：面数 / 骨数 / 材质数 / 体积四项超标，
  见 `2026-12-04-avatar-shibu-retarget-and-toon.md`；本轮先把**机制**接通在 crew_member 拆件上。

## 6. 未决问题

- **回舱重启后直接 `egress` 会被拒**：`landing` 从存档恢复成"已停靠 5 m"时 `lastSurfaceHandover` 为空，
  `egress` 回「需要先在 T3 贴地带」，必须先 `landing takeoff` 再 `landing start` 走一次接近流程
  （2026-12-05 模拟器复现；本次取证就被它挡了一次）。**本文不修**，留给飞行域：根因待查
  （怀疑恢复路径没有重新产出交接单），需要一条单测锁住"恢复停靠后交接单应在场"。
- 手指关节数据目前**没有消费者**（挂件是刚体）。要不要先做"手指捏合 → 手势档位"，
  等有人机交互需求再定。
