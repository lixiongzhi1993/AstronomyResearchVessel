package com.spacetraveler.musicbox.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 唱针 / 进度换算的回归锁（2026-12-12 需求 4）。
 *
 * 需求原话拆成的三条几何事实：
 * 1. 铃铛放在哪个经度，那个经度就是这首歌的**起点**；
 * 2. 自转一圈 = 整首播完，唱针（铃铛）**世界固定**，所以唱针在唱片本地经度上反向走 `2π·p`；
 * 3. 同一条带上重新放铃铛 = 按"落点相对起点"的角差算新进度（搓唱片）。
 *
 * 这里锁的是口径，不是当时的数值：换曲子时长、换吸附容差都不该让这些用例失败。
 */
class PlayheadMathTest {

    private val twoPi = PlayheadMath.TWO_PI

    /** 进度 0 时唱针就在起点上（填色弧扫角为 0）。 */
    @Test
    fun 进度为零时唱针压在起点() {
        val start = (35.0 * PI / 180.0).toFloat()
        assertEquals(start, PlayheadMath.needleLongitudeRad(start, 0f), 1e-4f)
        assertEquals(0f, PlayheadMath.fillSweepRad(0f), 1e-6f)
    }

    /** 进度 1/4 时唱针沿**反方向**退 90°，填色弧扫角 90°。 */
    @Test
    fun 四分之一进度时唱针反向退九十度() {
        val needle = PlayheadMath.needleLongitudeRad(0f, 0.25f)
        assertEquals(twoPi * 0.75f, needle, 1e-4f)
        assertEquals(twoPi * 0.25f, PlayheadMath.fillSweepRad(0.25f), 1e-4f)
    }

    /** 进度 1（整首播完）时唱针回到起点，填色覆盖整圈。 */
    @Test
    fun 播完一整圈时唱针回到起点() {
        val start = (200.0 * PI / 180.0).toFloat()
        assertEquals(start, PlayheadMath.needleLongitudeRad(start, 1f), 1e-4f)
        assertEquals(twoPi, PlayheadMath.fillSweepRad(1f), 1e-4f)
    }

    /** 落点正好在起点：新进度 0（不搓）。 */
    @Test
    fun 落点在起点时进度归零() {
        assertEquals(0f, PlayheadMath.progressAtDrop(1.0f, 1.0f), 1e-5f)
    }

    /**
     * 落点在起点**之后**（顺时针方向多走 90°）时，进度应为 3/4：
     * 唱针本地经度 = 起点 − 2π·p，要让唱针落在该点，p = (起点 − 落点) mod 2π / 2π。
     */
    @Test
    fun 落点在起点前方九十度时进度为四分之三() {
        val start = 1.0f
        val drop = PlayheadMath.wrapLongitude(start + twoPi * 0.25f)
        assertEquals(0.75f, PlayheadMath.progressAtDrop(start, drop), 1e-4f)
    }

    /** 落点在起点**之前** 90°：进度 1/4。 */
    @Test
    fun 落点在起点后方九十度时进度为四分之一() {
        val start = 1.0f
        val drop = PlayheadMath.wrapLongitude(start - twoPi * 0.25f)
        assertEquals(0.25f, PlayheadMath.progressAtDrop(start, drop), 1e-4f)
    }

    /** 环绕：起点 350°、落点 10° 不能算出负进度，而是 1/18 圈。 */
    @Test
    fun 跨零度落点不出现负进度() {
        val start = (350.0 * PI / 180.0).toFloat()
        val drop = (10.0 * PI / 180.0).toFloat()
        val fraction = PlayheadMath.progressAtDrop(start, drop)
        assertTrue("进度必须落在 [0,1)：$fraction", fraction >= 0f && fraction < 1f)
        assertEquals(340f / 360f, fraction, 1e-3f)
    }

    /** 世界 / 本地经度必须能往返（自转相位叠加不该吃角度）。 */
    @Test
    fun 世界本地经度往返一致() {
        val spin = (75.0 * PI / 180.0).toFloat()
        val local = (300.0 * PI / 180.0).toFloat()
        val roundTrip = PlayheadMath.toLocalLongitude(PlayheadMath.toWorldLongitude(local, spin), spin)
        assertEquals(local, roundTrip, 1e-4f)
    }

    /**
     * 播放中"唱针端压在铃铛底下"：自转 = 音频进度 × 2π 时，
     * 唱针折到世界上必须恒等于起点（铃铛世界固定，这是需求 4 的关键观感）。
     */
    @Test
    fun 播放中唱针在世界系保持不动() {
        val start = (120.0 * PI / 180.0).toFloat()
        listOf(0f, 0.1f, 0.37f, 0.5f, 0.99f).forEach { progress ->
            val spin = twoPi * progress
            val needleLocal = PlayheadMath.needleLongitudeRad(start, progress)
            val needleWorld = PlayheadMath.toWorldLongitude(needleLocal, spin)
            val delta = PlayheadMath.wrapLongitude(needleWorld - start)
            assertEquals("p=$progress 唱针偏了 ${delta}", 0f, delta, 1e-3f)
        }
    }

    /** 音频进度读不到 / 非法时按 0 处理，不许把 NaN 传进几何。 */
    @Test
    fun 非法音频进度按零处理() {
        assertEquals(0f, PlayheadMath.progressOf(null), 0f)
        assertEquals(0f, PlayheadMath.progressOf(Float.NaN), 0f)
        assertEquals(1f, PlayheadMath.progressOf(1.7f), 0f)
        assertEquals(0f, PlayheadMath.progressOf(-0.2f), 0f)
    }
}
