package com.spacetraveler.universe

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.universe.adapter.EarthDiscRefreshPolicy
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地球圆面重烘时机判据（[EarthDiscRefreshPolicy]）的自检。
 *
 * ## 为什么把它抽成纯函数
 *
 * 阈值是"观感 vs 卡顿"的取舍（BUG-0149 §9 方案 A）：重烘一次要
 * `填充约 150 ms + 上传约 158 ms`，而太不常重烘就会看到"大洲停在旧半球"。
 * 这种取舍必须能被直接断言，而不是靠"装到模拟器转一圈看看"。
 *
 * 这里锁的是**边界**：9° 不重烘、11° 重烘。边界写反或写成弧度都会立刻被抓住。
 */
class EarthDiscRefreshPolicyTest {

    /** 把 0°E / 0°N（`+Z`）绕 +Y 轴转 [degrees] 度得到的方向。 */
    private fun rotatedLongitude(degrees: Double): DoubleVec3 {
        val radians = Math.toRadians(degrees)
        return DoubleVec3(sin(radians), 0.0, cos(radians))
    }

    /** 默认视图：+Z（非洲 / 欧洲上空）。 */
    private val applied: DoubleVec3 = DoubleVec3(0.0, 0.0, 1.0)

    @Test
    fun `偏九度不重烘`() {
        assertFalse(
            "9° 的位移在 12° 圆面上只有一两个纹素级的错位，不值得付 300 ms",
            EarthDiscRefreshPolicy.shouldRebake(applied, rotatedLongitude(9.0)),
        )
    }

    @Test
    fun `偏十一度就重烘`() {
        assertTrue(
            "11° 已经超过阈值 10°：大洲位移在圆面上超过 40 个纹素",
            EarthDiscRefreshPolicy.shouldRebake(applied, rotatedLongitude(11.0)),
        )
    }

    @Test
    fun `绕到地球背面一定重烘`() {
        assertTrue(EarthDiscRefreshPolicy.shouldRebake(applied, -applied))
    }

    @Test
    fun `从未烘过时必须烘`() {
        assertTrue(EarthDiscRefreshPolicy.shouldRebake(null, applied))
    }

    @Test
    fun `退化方向不重烘`() {
        // 零向量说明本帧没有可信的观察方向（天体被剔除 / 未定位），烘出来只会是噪声
        assertFalse(EarthDiscRefreshPolicy.shouldRebake(applied, DoubleVec3.ZERO))
    }

    @Test
    fun `方向不要求单位长度`() {
        // 生产侧直接传 `-direction`，不保证已经归一化；放大三倍不该改变判据
        assertFalse(EarthDiscRefreshPolicy.shouldRebake(applied * 3.0, applied))
        assertTrue(EarthDiscRefreshPolicy.shouldRebake(applied, rotatedLongitude(30.0) * 5.0))
    }

    @Test
    fun `自定义阈值按同一口径生效`() {
        assertFalse(EarthDiscRefreshPolicy.shouldRebake(applied, rotatedLongitude(20.0), minAngleDeg = 45.0))
        assertTrue(EarthDiscRefreshPolicy.shouldRebake(applied, rotatedLongitude(50.0), minAngleDeg = 45.0))
    }

    @Test
    fun `阈值常量的量级是十度`() {
        // 写死成弧度（0.1745）会变成"每 0.17° 重烘一次"—— 每帧都烘，直接卡死。
        assertTrue(
            "重烘阈值 ${EarthDiscRefreshPolicy.REBAKE_MIN_ANGLE_DEG} 不在 5–20 度之间",
            EarthDiscRefreshPolicy.REBAKE_MIN_ANGLE_DEG in 5.0..20.0,
        )
    }
}
