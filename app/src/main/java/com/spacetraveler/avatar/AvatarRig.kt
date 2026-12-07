package com.spacetraveler.avatar

import kotlin.math.PI

/**
 * 虚拟形象的**交付口径**（唯一数值来源）：资产路径、朝向、缩放、骨名、片段名、预算。
 *
 * ## 为什么集中成一个纯 Kotlin 对象
 *
 * 这些数字同时被三处读：适配层（加载 / 摆放 / 播片段）、上传校验（`AvatarImport`）、
 * 单测（骨名单 / 片段名）。散在适配层会让 JVM 单测拿不到，也会让"改了一处忘了另一处"
 * 变成常态化 bug（本项目在飞船锚点上踩过：`HatchAnchor` 一处、`EgressPlacement` 一处）。
 *
 * ## 资产事实（2026-11-24，Tripo v3.0 绑骨 + 4 段预设动作）
 *
 * | 项 | 实测 |
 * | --- | --- |
 * | 面数 | 交付件 9 868 三角面 = 蒙皮 7 671（源件原样）+ 刚性手臂 1 941 + 关节球 256 |
 * | 关节 | 55（含 30 根指骨、2 只眼球） |
 * | 材质 / 贴图 | 1 材质 / 1 张 1024² |
 * | 包围盒 | `0.2096 × 1.0000 × 0.2653 m`，**原点在脚底**（`bbox_min.y = 0`） |
 * | 片段 | `idle` 15.37 s · `walk` 2.37 s · `run` 1.27 s · `jump` 2.23 s |
 * | 朝向 | 面朝本地 **+X**（与未绑骨版本同一朝向，绑骨不换轴） |
 *
 * 所以运行时**必须**乘 [DISPLAY_SCALE] 才得到 1.60 m 身高 —— 交付件本身是 1.00 m。
 * 不要把缩放烘进 GLB：`AnimationResource` 的通道只写骨骼局部 TRS，
 * 根节点缩放一旦被烘焙器或平台重算，骨骼位移会跟着变，得不偿失。
 */
object AvatarRig {

    /**
     * 形象整机在 APK assets 里的路径（来源与字数见 `app/src/main/assets/character/SOURCE.md`）。
     *
     * 由 `python tools/asset/build_avatar_fp_rig.py <初始件> <输出>` 从**初始未拆件**资产
     * `crew_member_rigged_v1.glb` 重烘：几何 / 蒙皮 / 贴图 / 片段逐字节沿用，只把网格按骨权重
     * 分成 `BodyCore` / `BodyHead` / `BodyArms` 三个蒙皮节点，并烘出"肩 → 肘 → 腕"
     * 三层刚性链（`AvatarFpUpperArm*` / `AvatarFpForearm*` / `AvatarFpHand*`）、
     * 四个堵缝关节球与头中心锚点 `AvatarHeadPivot`。
     *
     * 为什么必须是这一版：平台**写骨骼不出画**（KB 06 §7.5），蒙皮手臂做不了 IK。
     * 刚性链的枢轴落在关节点上，手跟 VR 手部数据走、胳膊被手带着走，三段之间不裂开。
     * 旧版（前臂 + 手烘成一块、原点在**手腕**）会让整条前臂绕腕摆 —— 用户看到的就是"手被切下来"。
     */
    const val ASSET_PATH: String = "asset://character/crew_member_fp_rig_v3.glb"

    /** 交付件自身高度（米，实测包围盒 Y）：原点在脚底，所以它就是"脚底到头顶"。 */
    const val MODEL_HEIGHT_M: Double = 1.0

    /** 目标身高（米）：与出舱口净空 2.2 m、眼高 1.62 m 同一套人体尺度。 */
    const val TARGET_HEIGHT_M: Double = 1.6

    /**
     * 头中心在交付件里的高度比例（无单位，0–1）。
     *
     * 0.861 = 构建脚本实测的头网格形心 y（`AvatarHeadPivot` 节点平移 0.8609 / 交付件高度 1.0）。
     * **只在资产缺 `AvatarHeadPivot` 节点时当降级常数用**（玩家上传的非本项目资产）：
     * 那时只能用"身高 × 这个比例"当头顶中心，误差约一个头的厚度，够 [AvatarHeadVisibility] 判距离。
     */
    const val HEAD_ANCHOR_HEIGHT_FRACTION: Float = 0.861f

    /** 运行时整机缩放（无单位）= 目标身高 / 交付件身高。 */
    val DISPLAY_SCALE: Float = (TARGET_HEIGHT_M / MODEL_HEIGHT_M).toFloat()

    /**
     * 模型朝向补偿（弧度，绕 +Y）。
     *
     * 模型面朝本地 **+X**，而 Stage 约定 **−Z 为正前方**：绕 Y 转 +90° 正好把 +X 转到 −Z。
     * 实体最终偏航 = `形象偏航 + MODEL_YAW_RADIANS`（`形象偏航` 用 `Holoport.yawOf` 的口径：
     * 朝 −Z 为 0、朝 −X 为 +90°，见 `locomotion/Holoport.kt`）。
     */
    const val MODEL_YAW_RADIANS: Float = (PI / 2.0).toFloat()

    /**
     * 骨骼表：**VRM 0.x 骨名**（Tripo `spec=vrm` 的产出）。
     *
     * 为什么不按设计稿里的 Mixamo 写法：交付件里就是这一套名字（`J_Bip_L_UpperArm`），
     * 而设计稿写的 `UpperArm.L` 在本资产里不存在。两个都收会让"缺骨"判定永远缺一根，
     * 所以规范口径改为 VRM，Mixamo 写法只作 [BONE_ALIASES] 里的别名（给将来上传用）。
     */
    object Bones {
        const val HIPS = "J_Bip_C_Hips"
        const val SPINE = "J_Bip_C_Spine"
        const val CHEST = "J_Bip_C_Chest"
        const val UPPER_CHEST = "J_Bip_C_UpperChest"
        const val NECK = "J_Bip_C_Neck"
        const val HEAD = "J_Bip_C_Head"

        /** 左手（V1 探针用它测"关节是否可写"，也是将来逐指手势的根）。 */
        const val HAND_L = "J_Bip_L_Hand"

        /** 21 根必需骨：躯干 6 + 肩臂 8 + 腿 8 −（UpperChest 可选，见 [REQUIRED]）。 */
        val REQUIRED: List<String> =
            listOf(
                HIPS,
                SPINE,
                CHEST,
                NECK,
                HEAD,
                "J_Bip_L_Shoulder",
                "J_Bip_L_UpperArm",
                "J_Bip_L_LowerArm",
                HAND_L,
                "J_Bip_R_Shoulder",
                "J_Bip_R_UpperArm",
                "J_Bip_R_LowerArm",
                "J_Bip_R_Hand",
                "J_Bip_L_UpperLeg",
                "J_Bip_L_LowerLeg",
                "J_Bip_L_Foot",
                "J_Bip_L_ToeBase",
                "J_Bip_R_UpperLeg",
                "J_Bip_R_LowerLeg",
                "J_Bip_R_Foot",
                "J_Bip_R_ToeBase",
            )

        /** 指骨（可选 30 根）：缺了只降级手势，不影响走跑跳。 */
        val FINGER_PREFIXES: List<String> = listOf("Thumb", "Index", "Middle", "Ring", "Little")

        /**
         * 外部写法 → VRM 写法（**21 根必需骨全覆盖**，玩家上传时用；本资产不需要换算）。
         *
         * 为什么只收 Mixamo 两套写法：Mixamo 是免费人形动捕 / 绑骨最常用的出口
         * （`design/avatar-and-locomotion.md` §4.1 对照的那套），而它在两代导出器里用了两套命名：
         * **点号写法**（`UpperArm.L`，Blender / Unity 导入后常见）与**原生写法**（`LeftArm`，
         * `mixamorig:` 前缀剥掉之后）。两套都列全，玩家不必改名；其它命名一律拒绝
         * （§4.3：不做通用重定向）。
         */
        val BONE_ALIASES: Map<String, String> =
            mapOf(
                // 躯干：Mixamo 的脊柱是三节（Spine / Spine1 / Spine2），对应本项目的 Spine / Chest / UpperChest。
                "Hips" to HIPS,
                "Spine" to SPINE,
                "Spine1" to CHEST,
                "Spine2" to UPPER_CHEST,
                "Chest" to CHEST,
                "UpperChest" to UPPER_CHEST,
                "Neck" to NECK,
                "Head" to HEAD,
                // 左臂
                "Shoulder.L" to "J_Bip_L_Shoulder",
                "LeftShoulder" to "J_Bip_L_Shoulder",
                "UpperArm.L" to "J_Bip_L_UpperArm",
                "LeftArm" to "J_Bip_L_UpperArm",
                "LowerArm.L" to "J_Bip_L_LowerArm",
                "LeftForeArm" to "J_Bip_L_LowerArm",
                "Hand.L" to "J_Bip_L_Hand",
                "LeftHand" to "J_Bip_L_Hand",
                // 右臂
                "Shoulder.R" to "J_Bip_R_Shoulder",
                "RightShoulder" to "J_Bip_R_Shoulder",
                "UpperArm.R" to "J_Bip_R_UpperArm",
                "RightArm" to "J_Bip_R_UpperArm",
                "LowerArm.R" to "J_Bip_R_LowerArm",
                "RightForeArm" to "J_Bip_R_LowerArm",
                "Hand.R" to "J_Bip_R_Hand",
                "RightHand" to "J_Bip_R_Hand",
                // 左腿：Mixamo 把大腿叫 UpLeg、小腿叫 Leg（与点号写法不同名，容易踩）。
                "UpperLeg.L" to "J_Bip_L_UpperLeg",
                "LeftUpLeg" to "J_Bip_L_UpperLeg",
                "LowerLeg.L" to "J_Bip_L_LowerLeg",
                "LeftLeg" to "J_Bip_L_LowerLeg",
                "Foot.L" to "J_Bip_L_Foot",
                "LeftFoot" to "J_Bip_L_Foot",
                "ToeBase.L" to "J_Bip_L_ToeBase",
                "LeftToeBase" to "J_Bip_L_ToeBase",
                // 右腿
                "UpperLeg.R" to "J_Bip_R_UpperLeg",
                "RightUpLeg" to "J_Bip_R_UpperLeg",
                "LowerLeg.R" to "J_Bip_R_LowerLeg",
                "RightLeg" to "J_Bip_R_LowerLeg",
                "Foot.R" to "J_Bip_R_Foot",
                "RightFoot" to "J_Bip_R_Foot",
                "ToeBase.R" to "J_Bip_R_ToeBase",
                "RightToeBase" to "J_Bip_R_ToeBase",
            )

        /**
         * Mixamo 导出常见的骨名前缀（`mixamorig:Hips` / `mixamorig1:Hips`）。
         *
         * 只在换算前剥掉，**不写进别名表**：前缀不是骨名的一部分，写进表里会让表里出现
         * "同一根骨的两份写法"，以后加新前缀又要加一列。
         */
        val BONE_NAME_PREFIXES: List<String> = listOf("mixamorig:", "mixamorig1:")

        /** 指骨是否是本项目的合法写法（不做逐根白名单：上传的指骨命名差异太大）。 */
        fun isFinger(name: String): Boolean = FINGER_PREFIXES.any { name.contains(it) }
    }

    /**
     * 动画片段。
     *
     * @param clipName GLB 里的片段名（**唯一标识**，不按下标，见 `egress.md` §1.3 的教训）
     * @param designName 设计文档里的名字（日志与回执用它，玩家看到的动作名）
     * @param cycleSeconds 交付件里片段本身的时长（秒，实测）
     * @param loopSeconds 本项目希望的循环时长（秒）；`null` = 一次性动作
     * @param baseSpeedMps 这一段动作对应的人体速度（米/秒）：`Walk`/`Run` 的速度基线
     */
    data class Clip(
        val clipName: String,
        val designName: String,
        val cycleSeconds: Double,
        val loopSeconds: Double?,
        val baseSpeedMps: Double,
    ) {
        /** 片段在基准速度下的播放速率倍数（无单位）：交付件片段比人走得慢，要拉快。 */
        val playbackRateAtBase: Float
            get() = if (loopSeconds == null || loopSeconds <= 0.0) 1f else (cycleSeconds / loopSeconds).toFloat()

        /** 是否循环（给播放回执与单测用）。 */
        val loops: Boolean get() = loopSeconds != null
    }

    /** 待机：15.37 s 的长循环，按原速播（慢慢晃，比拉快更像活人）。 */
    val IDLE = Clip(clipName = "idle", designName = "Idle", cycleSeconds = 15.37, loopSeconds = null, baseSpeedMps = 0.0)

    /**
     * 走：交付件 2.37 s 一圈，人体走一步约 0.5 s（两步一圈 ≈ 1.05 s），所以基准播放速率 ≈ 2.26。
     *
     * 这个倍数**是估的**（人眼判据未做：模拟器上远看步频够不够自然，见
     * `avatar-and-locomotion.md` §6 的"走跑跳在模拟器上播出来"）。
     */
    val WALK = Clip(clipName = "walk", designName = "Walk", cycleSeconds = 2.37, loopSeconds = 1.05, baseSpeedMps = 1.4)

    /** 跑：1.27 s 一圈 → 目标 0.75 s，基准播放速率 ≈ 1.69。 */
    val RUN = Clip(clipName = "run", designName = "Run", cycleSeconds = 1.27, loopSeconds = 0.75, baseSpeedMps = 3.2)

    /** 跳：2.23 s 一次性（预设自带大幅起跳与落地，比设计稿的 0.6 s 长，按实际播完）。 */
    val JUMP = Clip(clipName = "jump", designName = "Jump", cycleSeconds = 2.23, loopSeconds = null, baseSpeedMps = 0.0)

    /** 全部片段（按"站立 → 走 → 跑 → 跳"的常见顺序，日志按这个顺序打印）。 */
    val CLIPS: List<Clip> = listOf(IDLE, WALK, RUN, JUMP)

    /** 按片段名找；找不到返回 `null`（调用方负责降级到 [IDLE]）。 */
    fun clipOf(clipName: String): Clip? = CLIPS.firstOrNull { it.clipName == clipName }

    /**
     * 片段过渡时长（秒）。
     *
     * 0.15 s：设计稿定值（`avatar-and-locomotion.md` §3.2），也是 `skeletal` 默认
     * `CROSSFADE` 的常见档；更短会看到姿势跳变，更长会"走起来了但脚还在原地"。
     */
    const val CROSSFADE_SECONDS: Float = 0.15f

    /** 骨骼上限（根）：ADR-0014 §2.3 的有机形变例外，51 骨留 21 根余量。 */
    const val MAX_JOINTS: Int = 72

    /** 三角面上限：VRChat 移动端 Good 档（§3.3），本项目多一层地形采样负担，取 Good。 */
    const val MAX_TRIANGLES: Int = 10_000

    /** 材质上限（个）：单材质 = 单 draw call。 */
    const val MAX_MATERIALS: Int = 1

    /** 贴图边长上限（像素）：一体机显存。 */
    const val MAX_TEXTURE_PX: Int = 1024
}
