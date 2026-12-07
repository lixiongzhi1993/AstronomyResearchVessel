package com.spacetraveler.math

/**
 * **星际 / 团外深空的位移向量**：自某一点起"飞了多远"，每个分量单位光年。
 *
 * ## 为什么是向量而不是标量航程
 *
 * 标量 × "当前船头"会把轨迹折成一条直线：飞出去、拐个弯、再飞回来，位置会落在
 * 一条射线上。逐帧沿**当帧**船头累加向量才能保住轨迹形状（团外深空没有"轨道"可依附，
 * 这是唯一表达位置的方式）。
 *
 * ## 为什么每个分量都是 Double
 *
 * 与 [UniversalPosition] 同一个理由：1e9 ly 量级上 Float 的相邻间隔约 60 ly，
 * 而一帧的位移远小于它 —— 用 Float 会让船"每次跳几十光年"（ADR-0003 §4）。
 *
 * ## 放在 math 包的原因
 *
 * 它是纯几何量（不依赖星系模型、不依赖飞行状态），飞控与星图两侧都要用。
 * 放在任何一侧都会逼另一侧反向依赖。
 *
 * @param xLy 位移 X（光年，星图坐标系）
 * @param yLy 位移 Y（光年，星图坐标系）
 * @param zLy 位移 Z（光年，星图坐标系）
 */
data class IntergalacticOffset(
    val xLy: Double,
    val yLy: Double,
    val zLy: Double,
) {

    /** 总量（光年）；分量非有限时返回 `NaN`，由调用方判掉。 */
    val lengthLy: Double
        get() = kotlin.math.sqrt(xLy * xLy + yLy * yLy + zLy * zLy)

    /**
     * 沿 [direction]（天球单位向量）前进 [lightYears] 之后的新位移。
     *
     * @param direction 船头方向（天球，单位向量；调用方保证已归一化）
     * @param lightYears 本帧前进的光年数（≥ 0；负值 / 非有限视为 0 —— 不允许把船"拉回去"）
     * @return 新位移（不可变，调用方整体替换）
     */
    fun advancedBy(direction: Vec3, lightYears: Double): IntergalacticOffset {
        if (!lightYears.isFinite() || lightYears <= 0.0) return this
        return IntergalacticOffset(
            xLy + direction.x * lightYears,
            yLy + direction.y * lightYears,
            zLy + direction.z * lightYears,
        )
    }

    /**
     * 把位移加到锚点上，得到当前全局位置。
     *
     * @param anchor 起点（光年，原点 = 银河系中心）
     * @return 当前全局位置
     */
    fun from(anchor: UniversalPosition): UniversalPosition =
        UniversalPosition(anchor.xLy + xLy, anchor.yLy + yLy, anchor.zLy + zLy)

    companion object {
        /** 起点本身：还没飞出去。 */
        val ZERO: IntergalacticOffset = IntergalacticOffset(0.0, 0.0, 0.0)
    }
}
