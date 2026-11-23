package com.spacetraveler.warp

import com.spacetraveler.math.Vec3
import kotlin.math.acos

/**
 * **停靠结构挡路闸门**：停在星系 / 星系团旁之后，不许再"朝着它"做无目标跃迁。
 *
 * ## 为什么需要这条闸门
 *
 * 关闭「开启虚拟天体」后，真实数据的终点是星系团（Cosmicflows-4 分组）与星系本身：
 * 你停在那团光前面，抬头看就是它。此时若允许"朝这个方向推杆做无目标跃迁"，
 * 飞船会以跃迁速度扎进一个**没有内部结构可去**的对象 —— 落点、天图、层级全都没有定义。
 * 设计上只有两条出路：转向 60° 锥外，或者在星图上锁一个**在结构后面**的目标。
 *
 * ## 判据
 *
 * 船头方向与"结构中心方向"的夹角 ≤ [CONE_HALF_ANGLE_DEG] ⇒ 挡住。
 * 放行角比挡住角大 [RELEASE_MARGIN_DEG]，形成**回滞**：船头正好卡在边界上时
 * 不会一帧挡一帧放（那种抖动会让推进器的充能反复起停，听感像发动机在咳嗽）。
 *
 * 纯函数：不读会话、不碰时钟，船头与结构方向都由调用方给（可单测）。
 */
object StructureApproachGate {

    /** 挡路锥的**全**角（度）。60° = 停靠构图的整幅张角，锥内就是"结构还占着视野"。 */
    const val CONE_FULL_ANGLE_DEG: Double = 60.0

    /** 挡路锥的**半**角（度）：与窗口期停靠构图收敛后的半角一致，见 `DockingSweep`。 */
    const val CONE_HALF_ANGLE_DEG: Float = (CONE_FULL_ANGLE_DEG / 2.0).toFloat()

    /**
     * 回滞宽度（度）。
     *
     * 3° 的来由：舱内视角下 3° 约等于"手腕再偏一点点"，玩家能明确感到自己已经转开；
     * 太小（<1°）会在边界上抖动，太大（>8°）会让"我明明已经转开了"仍然被挡。
     */
    const val RELEASE_MARGIN_DEG: Float = 3f

    /** 放行（解除锁存）的半角：**比挡路角大**，这样两个判据之间才有回滞带。 */
    const val RELEASE_HALF_ANGLE_DEG: Float = CONE_HALF_ANGLE_DEG + RELEASE_MARGIN_DEG

    /** 挡路时 HUD 上那一行提示的原文（负责人 2026-11-16 指定的措辞，不要改写）。 */
    const val BLOCKED_NOTE: String = "当前目标无法继续靠近"

    /**
     * 船头方向与结构中心方向的夹角（度，0–180）。
     *
     * 任一方向退化（零向量 / 含 NaN）时返回 180°：**判成"没对准"**是最保守的一侧 ——
     * 方向数据坏了的时候挡住升档会让玩家莫名其妙飞不动，而放行最多是撞上去一次。
     *
     * @param headingDirection 船头方向（不必归一化）
     * @param structureDirection 从飞船指向结构中心的方向（不必归一化）
     */
    fun angleDegrees(headingDirection: Vec3, structureDirection: Vec3): Float {
        val headingLength = headingDirection.length().toDouble()
        val structureLength = structureDirection.length().toDouble()
        if (!headingLength.isFinite() || !structureLength.isFinite()) return OPPOSITE_ANGLE_DEG
        if (headingLength < MINIMUM_DIRECTION_LENGTH || structureLength < MINIMUM_DIRECTION_LENGTH) {
            return OPPOSITE_ANGLE_DEG
        }
        // 先除长度再点积：直接点积在 1e23 米量级的位移上会溢出成 Inf
        val dot =
            (
                headingDirection.x.toDouble() / headingLength * (structureDirection.x.toDouble() / structureLength) +
                    headingDirection.y.toDouble() / headingLength * (structureDirection.y.toDouble() / structureLength) +
                    headingDirection.z.toDouble() / headingLength * (structureDirection.z.toDouble() / structureLength)
            ).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(dot)).toFloat()
    }

    /**
     * 本帧是否挡住"继续靠近"。
     *
     * @param headingDirection 船头方向（Stage 坐标）
     * @param structureDirection 从飞船指向停靠结构中心的方向（Stage 坐标）
     * @param latched 上一帧是否已经挡住（回滞用；首次进入传 `false`）
     * @param hasLockedTarget 是否已锁定跃迁目标。**锁了目标就放行**：结构是终点，
     *   任何可锁的目标都在它之外 / 背后，玩家已经明确说了"我要去那儿"
     * @return `true` = 本帧应当挡住升档并给出 [BLOCKED_NOTE]
     */
    fun blocks(
        headingDirection: Vec3,
        structureDirection: Vec3,
        latched: Boolean,
        hasLockedTarget: Boolean,
    ): Boolean {
        if (hasLockedTarget) return false
        val limit = if (latched) RELEASE_HALF_ANGLE_DEG else CONE_HALF_ANGLE_DEG
        return angleDegrees(headingDirection, structureDirection) <= limit
    }

    /** 方向退化时的夹角：与"背对"同值，见 [angleDegrees]。 */
    private const val OPPOSITE_ANGLE_DEG = 180f

    /** 归一化前的长度下限（米）：小于它就没有可信方向（与 `Vec3.normalized` 同量级）。 */
    private const val MINIMUM_DIRECTION_LENGTH = 1e-6
}
