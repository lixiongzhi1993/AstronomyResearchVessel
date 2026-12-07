package com.spacetraveler.surface

import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * **行星飞行器的召唤落点**（纯函数）：玩家脚下一米坐标 + 头部前向 → 载具放在哪、车头朝哪。
 *
 * ## 为什么抽成纯函数
 *
 * 落点与朝向是"看不见的错误"重灾区：载具差 180° 会背对玩家（看起来像没有召唤），
 * 偏移方向搞反会直接叠在玩家身上。这两条一旦写错，只能靠戴设备看画面才发现。
 * 抽出来之后 JVM 测试可以直接钉死四个正方向与"抬头看天"的退化分支。
 *
 * ## 口径
 *
 * - Stage 坐标：原点在玩家脚下、`+Y` 向上、**`−Z` 为正前方**；
 * - `forwardX` / `forwardZ` 是头部前向的水平分量（不必单位化，竖直分量由调用方丢掉）；
 * - 载具资产机头朝本地 `−Z`，绕 `+Y` 转 `yaw` 后机头方向 = `(−sin yaw, 0, −cos yaw)`。
 */
object VehicleSummonPlacement {

    /**
     * 召唤落点离玩家多远（米）。
     *
     * 资产机长 4.6 m：离 6 m 时它占据约 40° 视场，一眼能看清整机，也不会顶到脸前。
     * 太近（<4 m）会与玩家站位重叠，太远（>10 m）看不清细节也不好对接"上车"。
     */
    const val DISTANCE_M: Double = 6.0

    /** 头部前向水平分量的退化判据：低于它按"抬头看天"处理（退回 −Z）。 */
    private const val MIN_FORWARD_LENGTH: Float = 1e-3f

    /**
     * 一个召唤落点。
     *
     * @param offsetXM 相对玩家脚下的水平偏移 X（米，Stage）
     * @param offsetZM 相对玩家脚下的水平偏移 Z（米，Stage）
     * @param yawRadians 载具机头偏航（弧度，绕 +Y，0 = 机头朝 −Z）：车头对着玩家
     */
    data class Spot(
        val offsetXM: Double,
        val offsetZM: Double,
        val yawRadians: Float,
    )

    /**
     * 按头部前向算落点。
     *
     * 前向水平分量退化（抬头 / 低头看天）时退回 `−Z`：宁可让它出现在"玩家默认正前方"，
     * 也不要把载具挂到天上或原地叠在玩家脚下。
     *
     * @param forwardX 头部前向的 X 分量（Stage，不必单位化）
     * @param forwardZ 头部前向的 Z 分量（Stage，不必单位化）
     * @param distanceM 离玩家的水平距离（米）；非有限或 ≤ 0 时用 [DISTANCE_M]
     * @return 落点（偏移 + 朝向）
     */
    fun spotFor(
        forwardX: Float,
        forwardZ: Float,
        distanceM: Double = DISTANCE_M,
    ): Spot {
        val length = sqrt(forwardX * forwardX + forwardZ * forwardZ)
        val dx = if (length < MIN_FORWARD_LENGTH) 0f else forwardX / length
        val dz = if (length < MIN_FORWARD_LENGTH) -1f else forwardZ / length
        val distance = if (distanceM.isFinite() && distanceM > 0.0) distanceM else DISTANCE_M
        return Spot(
            offsetXM = dx * distance,
            offsetZM = dz * distance,
            // 机头指向玩家：机身方向 = −前向 ⇒ yaw = atan2(前向x, 前向z)
            yawRadians = if (length < MIN_FORWARD_LENGTH) 0f else atan2(forwardX, forwardZ),
        )
    }
}
