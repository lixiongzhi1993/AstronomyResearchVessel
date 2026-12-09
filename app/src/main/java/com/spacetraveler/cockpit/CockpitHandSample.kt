package com.spacetraveler.cockpit

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 抓握层的一只手样本（不含 SDK / 关节类型，纯数据）。
 *
 * ## 为什么不用 `avatar.HandFrame`
 *
 * 座舱抓握只需要"哪只手、掌心在哪、腕往哪转、有没有握拳"这四样。
 * 直接把 `HandFrame`（手部关节树）带进来会让座舱适配层认识 avatar 模块的内部结构，
 * 而且 JVM 用例要构造一整棵假关节。组合根在采样处做一次转换即可。
 *
 * @param side 左手 / 右手
 * @param positionM 抓握判定点（米，Stage 坐标；一般是掌心）；`null` = 这只手这帧没有位姿
 * @param rotation 手腕姿态（局部 → 世界）；`null` = 不能旋转整件
 * @param fist 这只手这帧是否稳定握拳（抓握键）
 */
data class CockpitHandSample(
    val side: Side,
    val positionM: Vec3? = null,
    val rotation: FlightQuat? = null,
    val fist: Boolean = false,
) {

    /** 手别。 */
    enum class Side {
        LEFT,
        RIGHT,
        ;

        /** 另一只手。 */
        fun other(): Side = if (this == LEFT) RIGHT else LEFT
    }
}
