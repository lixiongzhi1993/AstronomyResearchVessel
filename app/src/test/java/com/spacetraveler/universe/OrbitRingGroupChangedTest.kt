package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyTint
import com.spacetraveler.universe.adapter.ORBIT_LINE_HALF_WIDTH_DEG
import com.spacetraveler.universe.adapter.ORBIT_LINE_LOCKED_HALF_WIDTH_DEG
import com.spacetraveler.universe.adapter.OrbitRingPath
import com.spacetraveler.universe.adapter.orbitRingGroupChanged
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `orbitRingGroupChanged` 的回归锁（BUG-0065 §13）。
 *
 * ## 锁的是什么
 *
 * 轨道线按半长轴拆成多组以后，每次只重传"真的变了"的那一组。这个判据一旦写松，
 * 三/六组会一起重建，拆组白做（超巡帧体回到 90 ms 量级）；写太紧则线会明显滞后于行星。
 *
 * 判据本身是纯函数，所以这里能**脱离模拟器**把边界钉死：
 *
 * | 场景 | 期望 |
 * | --- | --- |
 * | 从没画过 | 必须重建 |
 * | 方向偏移小于半个线宽（0.05° < 0.1° 容差） | 不重建 |
 * | 方向偏移明显（0.3°） | 必须重建 |
 * | 锁定 / 解锁换了线宽 | 必须重建（哪怕方向一模一样） |
 * | 线数或采样数变了 | 必须重建 |
 */
class OrbitRingGroupChangedTest {

    /** 一条"沿赤道均匀铺开"的假轨道线；[phaseDeg] 让整条线绕 Y 轴转一个角度。 */
    private fun path(
        phaseDeg: Float = 0f,
        samples: Int = 16,
        halfWidthDegrees: Float = ORBIT_LINE_HALF_WIDTH_DEG,
        tint: SkyTint = SkyTint(0.45f, 0.55f, 0.85f),
    ): OrbitRingPath {
        val phase = Math.toRadians(phaseDeg.toDouble())
        val directions = (0 until samples).map { index ->
            val theta = index.toDouble() / samples * Math.PI * 2.0 + phase
            // 方向向量的 Y 分量固定，保证"绕 Y 轴转 phase"就是单纯的方向旋转。
            Vec3(
                Math.cos(theta).toFloat(),
                0.35f,
                Math.sin(theta).toFloat(),
            ).normalized()
        }
        return OrbitRingPath(
            directions = directions,
            fades = List(samples) { 1f },
            tint = tint,
            halfWidthDegrees = halfWidthDegrees,
        )
    }

    @Test
    fun `没画过的那一组必须重建`() {
        assertTrue(
            "第一次收到这一组时没有旧网格可比，必须重建",
            orbitRingGroupChanged(before = null, after = listOf(path())),
        )
    }

    @Test
    fun `方向偏移小于半个线宽时不重建`() {
        // 0.05° < 容差 0.1° < 线宽 0.12°：屏幕上新旧网格完全重合
        assertFalse(
            "偏移 0.05° 时重建纯属浪费（线宽半角就有 0.06°）",
            orbitRingGroupChanged(before = listOf(path()), after = listOf(path(phaseDeg = 0.05f))),
        )
    }

    @Test
    fun `方向偏移超过容差时必须重建`() {
        assertTrue(
            "偏移 0.3° 已经把整条线推出半个线宽，必须换成新网格",
            orbitRingGroupChanged(before = listOf(path()), after = listOf(path(phaseDeg = 0.3f))),
        )
    }

    @Test
    fun `锁定导致线宽变化时必须重建`() {
        // 锁定 / 解锁的方向完全不变，只有线宽从 0.06° 变 0.09°；
        // 如果判据只看方向，锁定就会"点了没反应"（线不变粗）。
        assertTrue(
            "线宽变了必须重建，否则锁定看不出来",
            orbitRingGroupChanged(
                before = listOf(path()),
                after = listOf(path(halfWidthDegrees = ORBIT_LINE_LOCKED_HALF_WIDTH_DEG)),
            ),
        )
    }

    @Test
    fun `线数变化时必须重建`() {
        assertTrue(
            "行星表刷新导致这一组多了 / 少了一条线，网格必须重烘",
            orbitRingGroupChanged(before = listOf(path()), after = listOf(path(), path())),
        )
    }

    @Test
    fun `采样数变化时必须重建`() {
        assertTrue(
            "近弧细分开关会让采样数变化，旧顶点数与新几何对不上，必须重建",
            orbitRingGroupChanged(
                before = listOf(path(samples = 16)),
                after = listOf(path(samples = 24)),
            ),
        )
    }
}
