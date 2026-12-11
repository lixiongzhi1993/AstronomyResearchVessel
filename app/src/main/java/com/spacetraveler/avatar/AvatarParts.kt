package com.spacetraveler.avatar

/**
 * 形象部件的**节点名**与**可见性策略**（纯数据，唯一口径）。
 *
 * ## 名字从哪来
 *
 * 由 `tools/asset/build_avatar_fp_rig.py` 写进 GLB（从**初始未拆件**资产重烘）：
 * 身体网格按骨权重切成 `BodyCore` / `BodyHead` / `BodyArms`，另外烘出"肩 → 肘 → 腕"
 * 三层刚性链（`AvatarFpUpperArm*` / `AvatarFpForearm*` / `AvatarFpHand*`）、
 * 两个堵缝关节球与一个头中心锚点。`Face` / `Hairs` 是"脸 / 发本来就独立"的资产
 * （VRM 转 GLB）才有的节点，两种资产形态都要能藏。
 *
 * **改名必须两边一起改**（脚本的 `PART_*` / `upper_node()` 与本文件），否则运行时找不到节点，
 * 表现是"第一人称里没有手"或"头没被隐藏"，不会崩。
 *
 * ## 只有第一人称（2026-12-10 起）
 *
 * 形象只在"玩家就在形象里面"时出现；**全息移动（`AIM`）段整机不画**（见
 * `locomotion/Holoport.kt` 的阶段与 `SurfaceWorldRig.applyAvatarPose`）。
 * 原因：第三人称整机在瞄准时正好挡在正中视线上，且当前资产观感不达标
 * （负责人 2026-12-10 判定"效果不佳且遮挡视线"）。设计改动见
 * [`docs/changes/2026-12-10-remove-third-person-avatar.md`](../../../../../../docs/changes/2026-12-10-remove-third-person-avatar.md)。
 *
 * 因此本表只有一档：**藏蒙皮手臂**（刚性链接管双臂），头另由距离判据决定。
 *
 * ## 为什么第一人称换成刚性链
 *
 * 平台**写骨骼不出画**（KB 06 §7.5），蒙皮手臂做不了 IK：蒙皮手臂由片段驱动、手由手柄驱动，
 * 两者会各走各的。刚性链的枢轴在关节点上（普通节点写旋转会出画，KB 06 §7.5.1），
 * 所以"手跟数据走、胳膊被手带着走"能同时成立，且三块之间不裂开。
 * 边界与代价写在 `docs/design/avatar-and-locomotion.md` §3.4。
 *
 * ## 缺失节点的口径
 *
 * 没拆过的旧资产（七个名字一个都没有）会退化成"整机可见"：
 * [hiddenParts] 只列"要隐藏谁"，调用方按名字找节点，找不到就跳过 ——
 * 不会因为少一个节点就把身体一起藏掉。
 */
object AvatarParts {

    /** 躯干 + 腿 + 鞋 + 裙 + 脖子（一直可见）。 */
    const val CORE = "BodyCore"

    /** 头 + 脸 + 头发（**按眼距隐藏**，见 [AvatarHeadVisibility]；不由观察方式决定）。 */
    const val HEAD = "BodyHead"

    /** 蒙皮手臂（肩 + 上臂 + 前臂 + 手）：形象出现时**恒隐藏**，双臂由刚性链承担。 */
    const val ARMS = "BodyArms"

    /** 脸 / 眼 / 睫毛（只有"脸独立成网格"的资产才有；与 [HEAD] 同一套显隐）。 */
    const val FACE = "Face"

    /** 头发（只有"发独立成网格"的资产才有；子节点才挂网格，所以隐藏必须走整棵子树）。 */
    const val HAIRS = "Hairs"

    /** 头中心锚点（无网格节点）：运行时读它的平移算"眼睛离头多远"。 */
    const val HEAD_PIVOT = "AvatarHeadPivot"

    /** 左上臂（枢轴 = 肩，第一人称可见）。 */
    const val UPPER_ARM_LEFT = "AvatarFpUpperArmL"

    /** 右上臂（枢轴 = 肩）。 */
    const val UPPER_ARM_RIGHT = "AvatarFpUpperArmR"

    /** 左前臂（枢轴 = 肘，父节点是左上臂）。 */
    const val FOREARM_LEFT = "AvatarFpForearmL"

    /** 右前臂（枢轴 = 肘）。 */
    const val FOREARM_RIGHT = "AvatarFpForearmR"

    /** 左手（枢轴 = 腕，父节点是左前臂）。 */
    const val HAND_LEFT = "AvatarFpHandL"

    /** 右手（枢轴 = 腕）。 */
    const val HAND_RIGHT = "AvatarFpHandR"

    /** 左肩球（堵躯干侧的上臂开口）。 */
    const val SHOULDER_BALL_LEFT = "AvatarFpJointShoulderL"

    /** 右肩球。 */
    const val SHOULDER_BALL_RIGHT = "AvatarFpJointShoulderR"

    /** 左肘球（堵上臂 / 前臂之间的楔形缺口）。 */
    const val ELBOW_BALL_LEFT = "AvatarFpJointElbowL"

    /** 右肘球。 */
    const val ELBOW_BALL_RIGHT = "AvatarFpJointElbowR"

    /** 头中心的部件名（三种资产形态都列上：实际存在的那个才会被藏）。 */
    val HEAD_PARTS: List<String> = listOf(HEAD, FACE, HAIRS)

    /**
     * 第一人称刚性手臂链的全部节点（一层 3 块 × 2 侧 + 4 个关节球）。
     *
     * 顺序无意义，调用方按集合处理。
     */
    val FIRST_PERSON_CHAIN: List<String> =
        listOf(
            UPPER_ARM_LEFT,
            UPPER_ARM_RIGHT,
            FOREARM_LEFT,
            FOREARM_RIGHT,
            HAND_LEFT,
            HAND_RIGHT,
            SHOULDER_BALL_LEFT,
            SHOULDER_BALL_RIGHT,
            ELBOW_BALL_LEFT,
            ELBOW_BALL_RIGHT,
        )

    /** 全部部件名（日志 / 体检用）。 */
    val ALL: List<String> = listOf(CORE, HEAD, ARMS, FACE, HAIRS, HEAD_PIVOT) + FIRST_PERSON_CHAIN

    /**
     * 形象出现时**隐藏**的部件（不含头：头由 [AvatarHeadVisibility] 按距离决定）。
     *
     * 只列需要隐藏的：调用方先把整机设为可见，再按这个集合关掉，
     * 这样"资产里多了个新部件"默认是可见的（宁可多看见，也不要悄悄丢一个部件）。
     *
     * 恒定返回 [ARMS]：刚性链接管手臂，蒙皮手臂必须关掉，否则会出现两双手。
     * 没有参数是刻意的 —— 形象只有第一人称一档，"整机是否可见"由
     * [com.spacetraveler.avatar.adapter.AvatarRigEntity.setVisible] 单独管。
     */
    fun hiddenParts(): Set<String> = setOf(ARMS)
}
