# 修改报告：彻底删除虚拟形象模型 + 地表移动改为「指点瞬移」

- 日期：2026-12-12
- 触发：开发人员原话
  - 「清理掉当前的玩家第三人称模型，当前模型破损不可用，并且影响舱外地表截图」
  - 「删除模型，出舱后用于移动位置的手势不变，改为"指点瞬移"，玩家指向抛物线的位置出现光圈，手势结束时直接瞬移过去；」
- 影响面：设计（形象契约 / 地表移动语义 / 随身光源）· 需求（`AIM` 段看什么、移动怎么发生）· 代码（`avatar`、`locomotion`、`content`、`frame`、`debug`）

这是对 [`2026-12-10-remove-third-person-avatar.md`](2026-12-10-remove-third-person-avatar.md) 的**进一步**：
那天只把形象在 `AIM`（第三人称）段**藏起来**、第一人称仍保留刚性链与头。本轮按开发人员要求
把**整具形象模型**（网格 / 蒙皮 / 动画 / 随身光源 / 光池）连同其运行时与资产一并删除，
并把手势移动从"形象走过去"改成"指点瞬移"（只画落点弧与光圈，松手 / 确认那一帧世界平移）。

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计删除 | 出舱后有一具虚拟形象（`crew_member_fp_rig_v3.glb`，55 骨 / 3 蒙皮 + 6 刚性链 + 头锚点），`IDLE`/`SETTLE` 可见、`AIM` 藏 | **形象整体删除**：无网格、无蒙皮、无动画、无头部显隐、无 IK 刚性链 | 开发人员「模型破损不可用，且影响舱外地表截图」 |
| 2 | 设计删除 | 随身隐形光源（`AvatarLamp` 点光源 + `AvatarGroundGlow` 贴地光池）照亮玩家四周 | **删除**：夜面可读性只保留环境光地板 + 载具照明灯（`ShipLamp`） | 光源挂在形象根上，形象没了光源也失去载体 |
| 3 | 设计修正 | 移动 = 形象沿地表走向落点（`1.4/3.2 m/s`、`6 m/s²` 加速），到点后世界平移对齐 | **指点瞬移**：`AIM` 段形象（= 玩家）原地不动、只记落点；松杆 / 确认那一帧一次性世界平移 `Δ = 玩家脚下 − 落点`（`isTeleport = true`） | 开发人员「手势结束时直接瞬移过去」 |
| 4 | 设计保留 | 出舱移动的手势（`GUN_AIM` / `GUN_CONFIRM` / 握拳 / 捏合 / 剑指）不变 | 不变；手部追踪与手势分类**独立于形象**继续工作（HUD 捏合点击 / 剑指 / 指向移动） | 开发人员「用于移动位置的手势不变」 |
| 5 | 代码删除 | `avatar/` 下一整套形象运行时（见 §2.1 表） | 全部删除 | 不留死代码 |
| 6 | 调试删除 | `avatar lamp` / `avatar jump` / `avatar body` / `avatar probe` 一族指令 | 全部删除 | 被删类的调试入口没有存在意义 |

---

## 2. 展开

### 2.1 删除的代码与资产

**主源码**（`app/src/main/java/com/spacetraveler/avatar/` 及其它包）：

| 文件 | 原来职责 |
| --- | --- |
| `avatar/AvatarRig.kt` | 55 骨表 / 片段名 / 预算常量 / `ASSET_PATH` |
| `avatar/AvatarParts.kt` | 部件节点名 + 显隐表 |
| `avatar/AvatarHeadVisibility.kt` | 按眼-头距离藏头的判据 |
| `avatar/ArmChainSolver.kt` | 两骨 IK 纯函数 |
| `avatar/AvatarHandBinding.kt` | 关节 / 腕位姿 → 手部目标 |
| `avatar/AvatarMotion.kt` | 动画状态机（Idle/Walk/Run/Jump） |
| `avatar/AvatarImport.kt` | 上传校验纯函数（骨名 / 预算 / 缩放） |
| `avatar/AvatarLamp.kt` / `AvatarLampGlow.kt` | 随身点光源 / 光池几何 |
| `avatar/adapter/AvatarRigEntity.kt` | 加载 GLB、播片段、写刚性链、按距离藏头 |
| `avatar/adapter/AvatarLampRig.kt` / `AvatarGroundGlow.kt` | 光源 / 光池的 SDK 适配 |
| `locomotion/HeadMotionSampler.kt` | HMD 水平位移 → 步速（旧"身体走"的步速源） |

**保留**（手势与手部数据不依赖形象模型）：

| 文件 | 为什么保留 |
| --- | --- |
| `avatar/HandPose.kt` | 手部数据契约（`HandFrame` / `HandJointSource`），HUD 捏合点击与手势判定仍用它 |
| `avatar/adapter/HandPoseSource.kt` | 手部追踪 / 手柄位姿的适配层 |
| `avatar/gesture/*` | 握拳 / 捏合 / 手枪瞄准 / 剑指的分类与状态机 |

**资产**：删除 `app/src/main/assets/character/` 下全部文件
（`crew_member_v1.glb`、`crew_member_rigged_v1.glb`、`crew_member_fp_rig_v3.glb`、`SOURCE.md`）。

**测试**：删除 `AvatarRigTest` / `AvatarPartsTest` / `AvatarHeadVisibilityTest` /
`ArmChainSolverTest` / `AvatarHandBindingTest` / `AvatarMotionTest` / `AvatarImportTest` /
`AvatarLampTest` / `AvatarLampGlowTest` / `HeadMotionSamplerTest`。

### 2.2 指点瞬移（`HoloportDriver`）

**原来的语义**（`docs/design/avatar-and-locomotion.md` §2.3.3）：`AIM` 段形象以
`1.4 m/s`（走）/ `3.2 m/s`（跑）、`6 m/s²` 加速度朝落点走，到点 0.05 m 内停住；`SETTLE`
帧世界平移 `Δ = 玩家脚下 − 形象位置`。

**新的语义**：

- `AIM` 段：只画落点弧 + 落点圈（`HoloportIndicator`），`teleportTarget` 记下落点，
  `avatarGround` 停在起推位置（= 玩家脚下），`avatarSpeedMps` 恒为 `0.0`。
- `SETTLE`（松杆 / `GUN_CONFIRM`）：世界平移 `Δ = input.headGround − teleportTarget`，
  落点搬到玩家脚下；`avatarGround = teleportTarget`，锚点跟落点（下次瞄准从新位置量）。
- 拒绝条件不变：`enforceRoomCenterLimit && |玩家 − 房间中心| > 1.2 m`（只对舱内成立，
  地表 Stage 传 `false`）。
- 世界平移走 `applyWorldShift(..., isTeleport = true)`，一帧跨几米 ⇒ 舱外门穿门锚点作废
  （沿用 BUG-0284 的口径），防止瞬移跨过门平面触发假回舱。

**为什么瞬移必须 `isTeleport = true`**：平台的全景护界把玩家物理头钉在约 1.5 m 安全球内
（KB 实测），出舱态一切远距离移动都只能是"世界动、人不动"。一次跨 8 m 的世界平移
若按"走过去"处理，门锚点会判成玩家穿越了舱门。

### 2.3 帧阶段表收窄

`frame/SurfaceFrameStage.kt` 删除 `AVATAR_POSE`（形象摆位）与 `GROUND_GLOW`（随身光池）
两段；`SurfaceFrameStageOrderTest` 同步删两行锚点。形象与光池的"每帧顺序"契约随之不存在。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/avatar-and-locomotion.md` | 头部标注 2026-12-12 起形象整体删除、移动改指点瞬移；§2/§3/§4 里"形象 / 刚性链 / 上传校验"相关章节标为历史（不再现行） |
| `docs/glossary.md` | 「虚拟形象」条目标为已移除 |
| `docs/changes/README.md` | 新增本报告索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:compileDebugKotlin :app:compileDebugUnitTestKotlin` | 通过（`BUILD SUCCESSFUL`） | — |
| `.\gradlew.bat :app:testDebugUnitTest` | 全量 7031 例通过（1 跳过、0 失败） | — |
| `HoloportDriverTest` | 重写为指点瞬移口径：原地不动 / 速度恒 0 / 松杆一次性世界平移 / 拒绝条件 | JVM ✅ |
| 出舱手势 / HUD 捏合点击 / 剑指 | 手部追踪独立于形象启动（`SurfaceWorldRig.attach` 里 `startHandSource()`）；未落机复测 | `未验证` |
| 舱外地表截图不再有破损形象 | 代码判据：形象实体不再创建；未截图 | `未验证` |

## 5. 未决问题

1. **指点瞬移的"落点光圈"观感**：光圈由 `HoloportIndicator` 画，与旧"形象走过去"的
   指示弧形态是否够用，需真机 / 截图人眼复核（本轮未落机）。
2. **`AIM` 段"我在哪"的可读性**：形象删除后，瞄准阶段只剩落点弧与光圈。若玩家觉得
   没有本体参照，可加一个纯几何的"当前点"标记（不恢复模型）。
3. **自定义形象上传通道**（`AvatarImport` / 骨名白名单 / 预算校验）随模型一起删除。
   若将来重新引入形象资产，应作为**新设计**（观察方式 / 相机 / 遮挡都要重新定），
   不要直接复活这版（与 2026-12-10 报告 §5 第 4 条一致）。
