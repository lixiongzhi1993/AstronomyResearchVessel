# 交接：出舱形象第一人称绑定 → 连续刚性手臂链 + 按距离藏头（2026-12-05）

> 接续本会话：2026-12-04 深夜 → 12-05 08:3x，两轮，同一主题（出舱形象的自我呈现）。
> 权威位置：
> 第一轮（拆件显隐 / 刚体手 / 挪步）→
> [`changes/2026-12-05-avatar-first-person-binding.md`](../changes/2026-12-05-avatar-first-person-binding.md)；
> 第二轮（刚性链 / 两骨 IK / 头距）→
> [`changes/2026-12-05-avatar-arm-chain-and-head-distance.md`](../changes/2026-12-05-avatar-arm-chain-and-head-distance.md)；
> 现行设计 →
> [`design/avatar-and-locomotion.md`](../design/avatar-and-locomotion.md) §2.2 / §3.3 / §3.4 / §6 / §7 V3；
> 资产来历 →
> [`assets/character/SOURCE.md`](../../app/src/main/assets/character/SOURCE.md)。
> 本文件只写过程与现状，不复制规格。

## 1. 变更内容

### 1.1 第一轮：按部件显隐 + 手部数据接口 + 无腿部追踪挪步

- 离线拆件脚本 `tools/asset/split_avatar_first_person.py` → `crew_member_rigged_v2_first_person.glb`
  （**第二轮已作废删除**，见 1.2）。
- 新增 `avatar/AvatarParts.kt`（节点名表 + `hiddenParts(viewpoint)` 唯一口径）、
  `avatar/HandPose.kt`（26 关节域数据，不 import SDK）、
  `avatar/adapter/HandPoseSource.kt`（手部追踪 / 手柄降级 + `HAND_TRACKING` 运行时申请）、
  `avatar/AvatarHandBinding.kt`（握持点退到手腕、坏数据丢弃）。
- 新增 `locomotion/HeadMotionSampler.kt`：头显水平位移 → 低通 + 死区 → 平滑步速，
  只在 `IDLE` 段喂既有 `AvatarMotion`。
- `AndroidManifest.xml` 声明 `com.picovr.permission.HAND_TRACKING`；`platform/ActivityLookup.kt`
  用于找 Activity 申请权限（模拟器无 Activity，日志记"申请不到"）。
- 调试口 `avatar hand [status]` / `avatar hand inject on|off`。

### 1.2 第二轮：从初始件重烘 v3，手臂改连续刚性链，头改按距离

- 新脚本 `tools/asset/build_avatar_fp_rig.py`：输入 **`crew_member_rigged_v1.glb`**（初始件），
  输出 `crew_member_fp_rig_v3.glb`。**注意 `split_avatar_first_person.py` 已不再使用**。
- 资产结构：3 段蒙皮（`BodyCore` / `BodyHead` / `BodyArms`）+ 6 块刚性链
  （`AvatarFpUpperArmL/R` → `AvatarFpForearmL/R` → `AvatarFpHandL/R`）+ 4 颗关节球
  （`AvatarFpJointShoulderL/R`、`AvatarFpJointElbowL/R`）+ 头锚点空节点 `AvatarHeadPivot`。
  9 868 三角面 / 1 材质 / 55 骨。
- 新增纯函数 `avatar/ArmChainSolver.kt`（两骨 IK：余弦定理 + pole 投影 + 夹取到 `reach × 0.999`）。
- 新增纯函数 `avatar/AvatarHeadVisibility.kt`（`|眼 − 头心| < 0.50 m` 才藏头）。
- `avatar/AvatarRigEntity.kt`：`buildArmChains(partNodes)` 回读几何、`applyHands(targets)` 每帧解算
  并写三段四元数、`tickHeadVisibility(eye)` 只在状态翻转时改子树显隐、`statusLine` 扩成
  `链=` / `可达=` / `夹取=` / `头=藏 距离=… 阈值=0.50m`。
- `surface/adapter/SurfaceWorldRig.kt`：`lastEyeStageForAvatar` 每帧带进 `applyAvatarPose`，
  供头距判据使用。

## 2. 开发总结

| 判据 | 结论 | 档位 |
| --- | --- | --- |
| `python tools/asset/build_avatar_fp_rig.py <v1> <v3> --verify` | 9 868 面 / 1 材质 / 节点齐全 / 刚性件静止姿势 **1 941 / 1 941** 三角形逐点对齐源件 / 4 颗关节球顶点全在节点原点 | `模拟器已验证`（离线构建） |
| `.\gradlew.bat :app:testDebugUnitTest` | 套件 **565** / 例 **5 355** / 失败 **0** / 跳过 1（重跑为 `UP-TO-DATE`，`BUILD SUCCESSFUL`） | `模拟器已验证`（JVM） |
| `.\gradlew.bat :app:assembleDebug` + 安装到 `emulator-5554` | 通过 | `模拟器已验证` |
| 模拟器 · 部件与显隐 | `avatar status` → `部件=14/16 隐藏=BodyArms 手=LEFT,RIGHT 链=LEFT,RIGHT 可达=1.00x 夹取=LEFT 头=藏 距离=0.10m 阈值=0.50m` | `模拟器已验证` |
| 模拟器 · 手部链路 | `avatar hand status` → `挂件目标=2`、`问题=HAND_TRACKING 权限未授予`；`avatar hand inject on` 可把假手摆到眼前 | `模拟器已验证` |
| 第一轮的手挂件出画 | 注入后画面下方中央出现手形亮块（分块均值 501.8 / 其余分块中位数 0）——**这一条是 v2 件的画面证据，v3 未重做** | `模拟器已验证`（v2 件，已作废） |
| `python tools/index/build_index.py --check` | 退出码 0 | `模拟器已验证`（脚本） |
| 人眼观感（弯折堵缝 / 手姿朝向 / 夹取手感 / 头显隐翻转的视觉） | 未取证 | `未验证` |
| 真机（腕位姿质量、手部追踪、帧开销） | 未测 | `未验证` |

补充读数解释（不要当成缺陷）：

- `夹取=LEFT`：模拟器左手柄位姿恒在原点 `(0,0,0)`，离肩 0.7 m > 可达 0.425 m ⇒ 解算按设计夹取。
  右手柄在胸口高度，所以右侧不夹取。
- `距离=0.10m`：模拟器眼高约 1.28 m（部署视口），头心 1.18 m ⇒ 距离 0.10 m。
  真机眼高 1.62 m 时约为 0.24 m，两者都远小于阈值 0.50 m。
- `部件=14/16`：本资产没有单独的 `Face` / `Hairs` 节点，头是单网格 `BodyHead`。

## 3. 未完成工作

- **人眼观感取证（第一优先）**：清场（`panel hide` / `tablet hide` / `hud hide`）→ 出舱 →
  `avatar hand inject on` → 把双手摆到眼前 0.4 m，看腕 / 肘接缝与手姿朝向。
  前置：模拟器已装本轮 APK；截图判据用 `emulator-screenshot` 技能（模拟器截图拿不到空间层时
  以分块求差为准，见 KB C20）。
- **头显隐翻转的画面证据**：目前只有读数（距离 / 阈值）。要取画面，需要让眼与头心拉开 ≥ 0.50 m
  （全息移动 `AIM` 段走远，或后续联机观察位）；前置：`avatar aim <米>` 可用。
- **真机验证**：腕位姿质量、夹取频率（手臂 0.425 m 偏短）、手部追踪 26 关节、帧开销。
  前置：真机 + Full Space + `HAND_TRACKING` 权限。
- **手臂比例**：交付件上臂 0.144 m + 前臂 0.122 m（模型空间）× 1.6 = 0.425 m，伸直易夹取。
  改比例会连带改身高与肩宽，属设计变更，**需先定口径**（目前未动）。
- **手臂是否挂到胸骨下**：现挂在模型根，`idle` 躯干前后晃不会带肩。
  挂到 `J_Bip_C_Chest` 下需先实测"骨骼被动画写时子节点是否跟着动"，没验过之前不改。
- **回舱恢复后直接 `egress` 被拒**（第一轮遗留，仍未修）：`landing` 从存档恢复成"已停靠 5 m"时
  `lastSurfaceHandover` 为空 ⇒ 必须先 `landing takeoff` 再 `landing start`。根因待查
  （怀疑恢复路径没重新产出交接单），建议一条单测锁住"恢复停靠后交接单应在场"。
- **`Sendagaya Shibu` 未接进 APK**：面数 / 骨数 / 材质数 / 体积四项超标，见
  [`changes/2026-12-04-avatar-shibu-retarget-and-toon.md`](../changes/2026-12-04-avatar-shibu-retarget-and-toon.md)。

## 4. 注意事项

- **不要回到 v2 拆件路线**：`crew_member_rigged_v2_first_person.glb` 与
  `tools/asset/split_avatar_first_person.py` 已被用户判为"切坏的模型"，文件已删。
  任何手臂相关工作都从 **`crew_member_rigged_v1.glb`** 重烘。
- **平台边界（KB 06 §7.5）**：写蒙皮骨骼关节的 `TransformComponent` 不影响渲染；
  只有 `skins = 0` 的普通节点写**旋转**验证过会出画。所以手臂只能是刚性链，
  且**只写旋转不写平移**（平移通道未验证）。
- **链的父子关系是连接性的唯一保证**：肘 / 腕重合靠 `parent → child` 嵌套，不靠"每帧把两段对齐"。
  不要为了省节点把三段合成一段。
- **两骨 IK 的几何必须从节点回读**：`ArmChainGeometry` 由 `buildArmChains` 读静止平移得到。
  写死常量会在换形象 / 改比例时与资产不一致（而且是静默不一致：手会浮空）。
- **头显隐只在状态翻转时遍历子树**（6–8 层），不要改成每帧 `setVisible` 全树。
- **`夹取` 是设计行为不是错误**：手够不着时停在链末端，永远不脱开。
  看到 `夹取=LEFT` 先看输入位姿是否退化（模拟器就是这样）。
- **资产构建脚本的坐标系口径**：刚性件顶点已烘在"相对枢轴"的局部系，节点平移 = 枢轴偏移；
  关节球顶点必须以节点原点为球心（§1.2 的双重平移 bug 就是这么来的）。
- **本会话期间有其他 agent 的未提交改动**：接线时按工作区现有代码核对，
  不要用 git 历史推断当前结构（用户明确要求）。
- `README.md` 第 6 节「本机环境事实」本轮无变化（模拟器 / adb / 端口沿用），无需更新。

## 5. 不要做

- ❌ 在 v2 拆件或任何"被切坏"的模型上继续加工
- ❌ 用 ECS 写蒙皮骨骼关节去实现手臂 IK（不出画，见 KB 06 §7.5）
- ❌ 给刚性链写 `translation` 动画（只验证过旋转）
- ❌ 把"够不着"处理成"手臂断开 / 手跳到目标"——必须夹取并保持连接
- ❌ 把头的显隐改回"按观察方式写死"（用户已明确要求按距离）
- ❌ 在图省事时把关节球做成"球心写绝对坐标 + 节点再平移"（会飘两倍）
