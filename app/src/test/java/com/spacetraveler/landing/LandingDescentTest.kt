package com.spacetraveler.landing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LandingDescent] 的下沉剖面与"下沉下界"判据（纯函数，JVM 可测）。
 *
 * ## 为什么这一条必须锁（盆地落点停在半空那次）
 *
 * 第一版自动下降把下界写成**平均球面**，实现在宿主里、只有模拟器能跑，
 * 于是盆地落点（地球实测 `地形高 = −3686.4 m`）上"降了 150 m 就停住"这件事
 * 只能在装包之后才看得见。现在下界抽成 [LandingDescent.nextAltitudeM]：
 * **任何地形高度都不该影响"能不能降到 5 m"**，这条用纯函数就能锁死。
 */
class LandingDescentTest {

    @Test
    fun `下沉一步不会低于悬停高度`() {
        // 剩余 0.3 m、一帧却想下沉 0.32 m：结果必须是悬停高度本身，不能是负数
        assertEquals(5.0, LandingDescent.nextAltitudeM(5.3, 0.32, 5.0), HEIGHT_EPSILON_M)
        // 已经低于悬停高度（上一帧穿了一点）：只许被抬回悬停高度，不许继续往下
        assertEquals(5.0, LandingDescent.nextAltitudeM(4.6, 0.32, 5.0), HEIGHT_EPSILON_M)
    }

    @Test
    fun `盆地落点也能一路沉到悬停高度`() {
        // 盆地：地形高 −3686.4 m。离地高度与地形无关，所以这里只看"离地"这一列。
        var altitudeM = 150.0
        var steps = 0
        while (altitudeM > 5.0 && steps < MAX_STEPS) {
            val remainingM = altitudeM - 5.0
            val nextRemainingM = LandingDescent.nextHeightM(remainingM, FRAME_SECONDS)
            val dropM = remainingM - nextRemainingM
            altitudeM = LandingDescent.nextAltitudeM(altitudeM, dropM, 5.0)
            steps++
        }
        assertEquals("必须收敛到 5 m，而不是停在任意中途高度", 5.0, altitudeM, HEIGHT_EPSILON_M)
        assertTrue("收敛步数异常（$steps 步），剖面可能退化成每秒固定几米", steps < MAX_STEPS)
    }

    @Test
    fun `下沉速度随剩余高度单调且落在剖面区间`() {
        var previous = Double.NEGATIVE_INFINITY
        var heightM = 0.0
        while (heightM <= LandingDescent.PROFILE_HEIGHT_M) {
            val speed = LandingDescent.speedAtHeightM(heightM)
            assertTrue("速度 $speed 低于贴地速度", speed >= LandingDescent.TOUCHDOWN_SPEED_M_PER_SECOND)
            assertTrue("速度 $speed 高于起步速度", speed <= LandingDescent.TOP_SPEED_M_PER_SECOND)
            assertTrue("速度应随剩余高度单调不减（高度 ${heightM}m）", speed >= previous - 1e-9)
            previous = speed
            heightM += 10.0
        }
    }

    private companion object {
        /** 高度比较容差（米）：双精度逐步积分只该有 1e-9 量级的误差。 */
        const val HEIGHT_EPSILON_M = 1e-6

        /** 一帧的秒数（≈60 fps）：与实机同量级，太大会掩盖"每帧夹成 0"的错误。 */
        const val FRAME_SECONDS = 1.0 / 60.0

        /** 200 m → 5 m 按限速律约 23.4 s ⇒ 1400 帧；给 3 倍余量判"卡住"。 */
        const val MAX_STEPS = 4_800
    }
}
