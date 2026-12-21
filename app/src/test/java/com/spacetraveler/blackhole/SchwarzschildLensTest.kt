package com.spacetraveler.blackhole

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 黑洞引力透镜的**物理正确性锁**。
 *
 * 这一层是整个黑洞渲染的地基：贴图烘焙、将来的片元着色器都只是它的"搬运工"。
 * 所以这里不测"好不好看"，只测**能算出解析值的物理量**：
 *
 * | 量 | 解析值 | 为什么必须钉住 |
 * | --- | --- | --- |
 * | 临界碰撞参数 | `3√3/2 R_s ≈ 2.598` | 阴影大小 = 黑洞的可见轮廓。算错一点，球面遮挡与贴图就对不上 |
 * | 弱场偏折角 | `2 R_s / b` | 远处的星空看起来"被推开"多少。错一个量级就是"背景不弯"或"整片糊住" |
 * | 阴影内部 | 一律落视界 | 阴影里出现任何亮点都是"光从黑洞里出来了" |
 * | 盘面命中范围 | `[3, 8.5] R_s` | 命中半径越界说明遮挡 / 平面穿越判错，画面上是盘穿过阴影 |
 */
class SchwarzschildLensTest {

    @Test
    fun `临界碰撞参数与解析值一致`() {
        // 二分：b 小于临界值时落视界，大于时逃逸。
        var lower = 2.0
        var upper = 3.5
        repeat(50) {
            val middle = 0.5 * (lower + upper)
            if (capturedAt(middle)) lower = middle else upper = middle
        }
        assertEquals(
            "数值二分出的临界碰撞参数必须等于 3√3/2 R_s",
            SchwarzschildLens.CRITICAL_IMPACT_PARAMETER_RS,
            lower,
            1.0e-3,
        )
    }

    @Test
    fun `临界碰撞参数与光子球半径自洽`() {
        // 经典关系：b_crit = r_photon / √(1 − R_s/r_photon)，r_photon = 1.5 R_s。
        // 两条独立的公式给出同一个数，说明常量表没写错。
        val expected =
            SchwarzschildLens.PHOTON_SPHERE_RADIUS_RS /
                sqrt(1.0 - SchwarzschildLens.HORIZON_RADIUS_RS / SchwarzschildLens.PHOTON_SPHERE_RADIUS_RS)
        assertEquals(
            "b_crit 必须等于光子球半径对应的碰撞参数",
            expected,
            SchwarzschildLens.CRITICAL_IMPACT_PARAMETER_RS,
            1.0e-9,
        )
    }

    @Test
    fun `弱场偏折角收敛到二除以碰撞参数`() {
        // 远场：α ≈ 4GM/(c²b) = 2R_s/b。b = 100 / 200 R_s 时高阶项 < 1.5%。
        listOf(100.0 to 0.03, 200.0 to 0.015).forEach { (impact, tolerance) ->
            val measured = SchwarzschildLens.deflectionAngleRadians(impact, observerRadiusRs = 4000.0)
            val expected = 2.0 / impact
            assertEquals(
                "b = $impact R_s 的偏折角偏离 2/b 超过 ${tolerance * 100}%",
                expected,
                measured,
                expected * tolerance,
            )
        }
    }

    @Test
    fun `阴影内部的光线一律落进视界`() {
        // 沿极轴方向打（不与盘面相交），b < b_crit 必须全部被吞。
        listOf(0.2, 1.0, 2.0, 2.5, 2.55).forEach { impact ->
            assertTrue(
                "b = $impact R_s < b_crit 应该落视界",
                capturedAt(impact),
            )
        }
    }

    @Test
    fun `阴影外缘之外的光线能逃逸`() {
        listOf(2.7, 3.0, 5.0, 20.0).forEach { impact ->
            assertFalse(
                "b = $impact R_s > b_crit 应该逃逸（或打到盘上），不能落视界",
                capturedAt(impact),
            )
        }
    }

    @Test
    fun `盘面命中半径永远落在盘面内`() {
        // 扫一圈方向：要么没打到盘，要么半径在 [r_in, r_out]。越界就说明平面穿越判定写错了。
        val path = SchwarzschildLens.RayPath()
        var hitCount = 0
        for (impactStep in 1..40) {
            val impact = 2.0 + impactStep * 0.5
            for (angleStep in 0 until 12) {
                val angle = angleStep * Math.PI / 6.0
                trace(
                    impact = impact,
                    tangentAngle = angle,
                    path = path,
                )
                if (path.hitRadiusRs > 0.0) {
                    hitCount++
                    assertTrue(
                        "命中半径 ${path.hitRadiusRs} 越出盘面 " +
                            "[${AccretionDiskLight.INNER_RADIUS_RS}, ${AccretionDiskLight.OUTER_RADIUS_RS}]",
                        path.hitRadiusRs >= AccretionDiskLight.INNER_RADIUS_RS &&
                            path.hitRadiusRs <= AccretionDiskLight.OUTER_RADIUS_RS,
                    )
                }
            }
        }
        assertTrue("这组参数下应该能打出盘面命中（实得 $hitCount），否则测试没有覆盖到命中路径", hitCount > 100)
    }

    @Test
    fun `同一参数必得同一命中点`() {
        // 贴图可复现的前提：积分没有隐藏状态（不许有随机 / 上次残留）。
        val first = SchwarzschildLens.RayPath()
        val second = SchwarzschildLens.RayPath()
        trace(impact = 4.2, tangentAngle = 0.7, path = first)
        trace(impact = 4.2, tangentAngle = 0.7, path = second)
        assertEquals("命中半径必须可复算", first.hitRadiusRs, second.hitRadiusRs, 0.0)
        assertEquals("方位角必须可复算", first.hitAzimuthRadians, second.hitAzimuthRadians, 0.0)
        assertEquals("多普勒余弦必须可复算", first.hitOrbitalCosine, second.hitOrbitalCosine, 0.0)
    }

    @Test
    fun `方位角始终落在零到二派之间`() {
        val path = SchwarzschildLens.RayPath()
        for (angleStep in -6..6) {
            trace(impact = 5.0, tangentAngle = angleStep * 0.5, path = path)
            if (path.hitRadiusRs > 0.0) {
                assertTrue(
                    "方位角应该归一化到 [0, 2π)，实得 ${path.hitAzimuthRadians}",
                    path.hitAzimuthRadians >= 0.0 && path.hitAzimuthRadians < 2.0 * Math.PI,
                )
            }
        }
    }

    /** 沿极轴方向（不与盘面相交）打一条光线，返回是否落视界。 */
    private fun capturedAt(impact: Double): Boolean {
        val path = SchwarzschildLens.RayPath()
        SchwarzschildLens.traceRay(
            observerRadiusRs = OBSERVER_RADIUS_RS,
            e1x = 0.0,
            e1y = 0.0,
            e1z = 1.0,
            e2x = 0.0,
            e2y = 1.0,
            e2z = 0.0,
            normalX = 0.0,
            normalY = 0.0,
            normalZ = 1.0,
            impactParameterRs = impact,
            path = path,
        )
        return path.captured
    }

    /**
     * 打一条光线：观察者位于盘面之上 30°、半径 [OBSERVER_RADIUS_RS]，切向角 [tangentAngle]
     * 在光线的轨道平面内扫一圈。
     *
     * 观察者必须**离开盘面**，否则光线平面与盘面重合，高度函数恒为 0、永远不穿越盘面。
     */
    private fun trace(impact: Double, tangentAngle: Double, path: SchwarzschildLens.RayPath) {
        val e1x = SIN_BETA
        val e1y = 0.0
        val e1z = COS_BETA
        // e2 = 参考切向 (0,1,0) 与平面内垂向的线性组合
        val e2x = -COS_BETA * Math.sin(tangentAngle)
        val e2y = Math.cos(tangentAngle)
        val e2z = SIN_BETA * Math.sin(tangentAngle)
        SchwarzschildLens.traceRay(
            observerRadiusRs = OBSERVER_RADIUS_RS,
            e1x = e1x,
            e1y = e1y,
            e1z = e1z,
            e2x = e2x,
            e2y = e2y,
            e2z = e2z,
            normalX = 0.0,
            normalY = 0.0,
            normalZ = 1.0,
            impactParameterRs = impact,
            path = path,
        )
    }

    private companion object {
        /** 观察者距离（史瓦西半径的倍数）：与贴图烘焙同一个标准视角。 */
        const val OBSERVER_RADIUS_RS = 60.0

        /** 观察者相对盘面的仰角：30°（`sin 30° = 0.5`）。 */
        const val SIN_BETA = 0.5

        /** 观察者相对盘面的仰角：30°（`cos 30° = √3/2`）。 */
        val COS_BETA = sqrt(3.0) / 2.0
    }
}
