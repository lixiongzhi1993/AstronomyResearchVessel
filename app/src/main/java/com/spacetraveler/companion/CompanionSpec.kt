package com.spacetraveler.companion

import kotlin.math.PI

/**
 * 蜂鸟代理体「小蜂」的全部定值（**唯一来源**）。
 *
 * 设计口径见 [`docs/design/hummingbird-companion.md`]，本文件只是把散落在文档里的数字
 * 收成可引用的常量：改手感只改这里，不要在适配层写魔法数。
 *
 * 坐标系一律 **Stage**：原点在玩家脚下、Y 向上、−Z 为正前方，长度单位米。
 */
object CompanionSpec {

    /**
     * 资产路径（`asset://` 根 = `app/src/main/assets/`）。
     *
     * 用 v3（火喉 + 材质提亮件）；v2 / v1 留在同目录作回退基准，**不要**在这里都写。
     */
    const val ASSET_PATH: String = "asset://companion/hummingbird_aa_v3.glb"

    /**
     * 资产自带朝向与 Stage 的夹角（弧度）。
     *
     * 交付件的喙朝 **+Z**，而 Stage 的正前方是 **−Z** ⇒ 补 180°。
     * 这个补偿写在这里、写进容器四元数，**不烘进 GLB**（改了就得重跑减面与蒙皮）。
     */
    val MODEL_YAW_OFFSET_RADIANS: Float = PI.toFloat()

    // ---- 悬停点（相对眼睛，米） ---------------------------------------------

    /** 悬停点在眼前的距离：0.55 m —— 13 cm 的鸟在这里占约 13° 视野，不挡中央球（0.95 m）。 */
    const val HOVER_FORWARD_M: Float = 0.55f

    /** 悬停点相对眼高上移量：略高于视线，抬头说话时不至于挡住视线中心。 */
    const val HOVER_UP_M: Float = 0.02f

    /** 悬停点向右偏：避开视野中心，右手持握与中央球都不挡。 */
    const val HOVER_RIGHT_M: Float = 0.12f

    /** 悬停点跟头的滞后（秒，指数平滑的时间常数）。0.25 s 在转头时"跟随但不粘头"。 */
    const val HOVER_LAG_SECONDS: Float = 0.25f

    /** `FOLLOW` 模式的跟头滞后更长：玩家走动时鸟要靠后一点，不贴着脸。 */
    const val FOLLOW_LAG_SECONDS: Float = 0.40f

    /** 待机栖位（`OFF` 模式）：眼前偏下偏右，让玩家不召唤时也能看到它停在半空。 */
    const val PARK_FORWARD_M: Float = 0.62f
    const val PARK_UP_M: Float = -0.14f
    const val PARK_RIGHT_M: Float = 0.34f

    // ---- 运动学（临界阻尼弹簧，纯函数见 [CompanionFlight]） ----------------

    /**
     * 弹簧角频率（rad/s）。6 rad/s 在 0.55 m 距离下约 0.5 s 到位：
     * 再低像"被吸过去"，再高像"瞬移"，都不像一只鸟。
     */
    const val SPRING_OMEGA_RAD_PER_S: Float = 6f

    /** 阻尼比：1.0 = 临界阻尼，不过冲。过冲在 0.55 m 的近距离上等于撞玩家脸。 */
    const val SPRING_DAMPING_RATIO: Float = 1f

    /** 限速（m/s）：舱内 3–4 m 空间够快，又不至于看不清翅膀。 */
    const val MAX_SPEED_MPS: Float = 1.8f

    /** 限加速度（m/s²）：蜂鸟本来就能急停，8 这个量级不晕。 */
    const val MAX_ACCEL_MPS2: Float = 8f

    /** 到位判据的距离（米）与速度（m/s）：两个都满足才算停稳（停稳才切 `Idle`）。 */
    const val ARRIVE_DISTANCE_M: Float = 0.015f
    const val ARRIVE_SPEED_MPS: Float = 0.05f

    /**
     * 玩家头部禁飞球半径（米）。
     *
     * 目标点落进球里就沿球面推出去：鸟可以绕着你的头飞，但不会穿过你的脸
     * （真机上穿脸会同时出现遮挡与视差两种不适）。
     */
    const val HEAD_KEEPOUT_RADIUS_M: Float = 0.30f

    // ---- 朝向 ---------------------------------------------------------------

    /** 转向玩家 / 目标的角速度上限（度/秒）。180°/s 转头一口气约 0.5 s 到位。 */
    const val YAW_RATE_DEG_PER_S: Float = 180f

    // ---- 悬停微动（让"静止"不僵） ------------------------------------------

    /** 上下微动幅值（米）与频率（Hz）。 */
    const val BOB_UP_AMPLITUDE_M: Float = 0.015f
    const val BOB_UP_HZ: Float = 0.12f

    /** 左右微动幅值（米）与频率（Hz）。 */
    const val BOB_RIGHT_AMPLITUDE_M: Float = 0.004f
    const val BOB_RIGHT_HZ: Float = 3.7f

    /** 偏航微动幅值（弧度）与频率（Hz）。0.05 rad ≈ 2.9°。 */
    const val BOB_YAW_AMPLITUDE_RAD: Float = 0.05f
    const val BOB_YAW_HZ: Float = 0.21f

    // ---- 片段 ---------------------------------------------------------------

    /** 换片段的交叉淡入时长（秒）。太长会在振翅 10 Hz 的节奏上糊成两对翅膀。 */
    const val CROSSFADE_SECONDS: Float = 0.18f

    /** 判定"在原地悬停"的速度门槛（m/s）：低于它播悬停片段，高于它播前飞片段。 */
    const val HOVER_SPEED_THRESHOLD_MPS: Float = 0.15f

    // ---- 模式与唤醒 ---------------------------------------------------------

    /**
     * 唤醒 / 收起时的显隐淡入淡出时长（秒）。
     *
     * 0.45 s 的依据：比蜂鸟从 0.62 m 外振翅滑到眼前（约 0.5 s）略短，
     * 所以"淡入完成"与"到位"几乎同时发生 —— 不会出现"已经看得见但还在飘"的半截状态。
     */
    const val FADE_SECONDS: Float = 0.45f

    /**
     * `LEAD`（引导）模式在悬停点之外再往前带多少米。
     *
     * 引导是"它先飞过去、你跟着走"，所以比悬停点更靠前 0.45 m（约 1.0 m 处），
     * 又**不能**超过 1.2 m：再远就贴到舱壁与星图面板上，而且玩家会觉得它跑掉了。
     */
    const val LEAD_EXTRA_FORWARD_M: Float = 0.45f

    /**
     * 收起后多久真正销毁显隐（秒）。
     *
     * 与 [FADE_SECONDS] 之和是"说完再见 → 看不见"的总时长；
     * 收起期间它先淡出、再飞回待机位，**不会**在玩家脸前原地消失。
     */
    const val HIDE_DELAY_SECONDS: Float = 0.6f
}
