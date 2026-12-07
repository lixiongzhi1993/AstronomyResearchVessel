package com.spacetraveler.avatar

/**
 * 观察形象的方式：第一人称（玩家就在形象里面）与第三人称（全息移动时形象在别处走）。
 *
 * 只影响**用哪套手臂**（蒙皮的那套 / 刚性链的那套），**不决定头藏不藏**：
 * 头的显隐只由"眼睛离头中心的距离"决定，见 [AvatarHeadVisibility]。
 */
enum class AvatarViewpoint {
    /** 玩家与形象重合：看得见身体、腿与刚性手臂链；头按距离隐藏。 */
    FIRST_PERSON,

    /** 玩家在别处观察形象：整机可见（含头、头发、蒙皮手臂），刚性手臂链关闭。 */
    THIRD_PERSON,
}

/**
 * 形象部件的**节点名**与**可见性策略**（纯数据，唯一口径）。
 *
 * ## 名字从哪来
 *
 * 由 `tools/asset/build_avatar_fp_rig.py` 写进 GLB（从**初始未拆件**资产重烘）：
 * 身体网格按骨权重切成 `BodyCore` / `BodyHead` / `BodyArms`，另外烘出"肩 → 肘 → 腕"
 * 三层刚性链（`AvatarFpUpperArm*` / `AvatarFpForearm*` / `AvatarFpHand*`）、
 * 两个堵缝关节球与一个头中心锚点。`Face` / `Hairs` 是"脸 / 发本来就独立"的资产
 * （VRM 转 GLB）才有的节点，两种形态都要能藏。
 *
 * **改名必须两边一起改**（脚本的 `PART_*` / `upper_node()` 与本文件），否则运行时找不到节点，
 * 表现是"第一人称里没有手"或"头没被隐藏"，不会崩。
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

    /** 蒙皮手臂（肩 + 上臂 + 前臂 + 手），第三人称可见，第一人称隐藏（换成刚性链）。 */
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
     * 顺序无意义，调用方按集合处理；第三人称整体关掉（蒙皮手臂接管）。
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

    /** 全部会随观察方式切换的部件名（日志 / 体检用）。 */
    val ALL: List<String> = listOf(CORE, HEAD, ARMS, FACE, HAIRS, HEAD_PIVOT) + FIRST_PERSON_CHAIN

    /**
     * 某个观察方式下**隐藏**的部件（不含头：头由 [AvatarHeadVisibility] 按距离决定）。
     *
     * 只列需要隐藏的：调用方先把整机设为可见，再按这个集合关掉，
     * 这样"资产里多了个新部件"默认是可见的（宁可多看见，也不要悄悄丢一个部件）。
     */
    fun hiddenParts(viewpoint: AvatarViewpoint): Set<String> =
        when (viewpoint) {
            // 刚性链接管手臂；蒙皮手臂必须关掉，否则会出现两双手
            AvatarViewpoint.FIRST_PERSON -> setOf(ARMS)
            // 第三人称用蒙皮手臂（跟片段动）；刚性链与关节球全部关掉（球会从皮肤里鼓出来）
            AvatarViewpoint.THIRD_PERSON -> FIRST_PERSON_CHAIN.toSet()
        }
}
