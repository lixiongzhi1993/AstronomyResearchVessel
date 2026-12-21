package com.spacetraveler.warp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星系离别时间线的锁（需求 1b：远离 → 缩小 → 像素点大小消失）。
 *
 * 为什么必须在这里钉：模拟器帧循环在头姿静止时只有约 1 Hz（KB C31），
 * 5 s 的表演只来得及出 5 帧 —— 截图能看到"变小了"，但看不出曲线对不对。
 * 曲线（每秒等比、末点正好 1 px）是设计值，只能在 JVM 里验。
 */
class GalaxyDepartureTimelineTest {

    // ---- ① 起止判据 ----

    @Test
    fun `起点是一整颗星系 终点正好一像素`() {
        val start = GalaxyDepartureTimeline.visualAt(0.0, modelReady = true)
        // 3 m 盘半径在 14 m 处全角 = 2·atan(3/14) ≈ 24.2°
        assertEquals(24.2f, start.angularDiameterDeg, 0.2f)
        assertEquals(GalaxyDepartureTimeline.START_DISTANCE_M, start.modelDistanceM, 1e-4f)
        assertTrue("起点必须看得见（实际 ${start.modelVisible}）", start.modelVisible)
        assertFalse(start.finished)

        val end = GalaxyDepartureTimeline.visualAt(GalaxyDepartureTimeline.DEPARTURE_SECONDS, modelReady = true)
        // 终点的角径必须正好落在"一像素"的折算值上
        assertEquals(
            GalaxyDepartureTimeline.PIXEL_ANGULAR_DIAMETER_DEGREES,
            end.angularDiameterDeg,
            1e-3f,
        )
        assertEquals(1f, end.angularDiameterPixels, 1e-3f)
        assertTrue("缩到亚像素就该结束", end.finished)
        assertFalse("结束后必须隐藏", end.modelVisible)
    }

    @Test
    fun `终点距离与像素常数自洽`() {
        // endDistanceM 与 angularDiameterDeg 是同一个换算的两向，不能各算各的
        val distance = GalaxyDepartureTimeline.endDistanceM()
        assertEquals(GalaxyDepartureTimeline.END_DISTANCE_M, distance, 1e-3f)
        assertEquals(
            GalaxyDepartureTimeline.PIXEL_ANGULAR_DIAMETER_DEGREES,
            GalaxyDepartureTimeline.angularDiameterDeg(distance),
            1e-4f,
        )
        // 终点 10.1 km 量级（0.034°/px 折算）；改动超过 10% 说明常数被改飞了
        assertTrue("终点距离应在 9.5–11 km（实际 $distance m）", distance in 9_500f..11_000f)
    }

    @Test
    fun `没有模型时读数照样有效 只是不可见`() {
        val visual = GalaxyDepartureTimeline.visualAt(2.0, modelReady = false)
        assertFalse(visual.modelVisible)
        assertTrue("距离读数不该因为没模型就退化", visual.modelDistanceM > GalaxyDepartureTimeline.START_DISTANCE_M)
        assertTrue(visual.angularDiameterPixels < 100f)
    }

    // ---- ② 曲线形状 ----

    @Test
    fun `距离与角径随时间是等比缩小 不是线性`() {
        val halfway = GalaxyDepartureTimeline.distanceAt(GalaxyDepartureTimeline.DEPARTURE_SECONDS * 0.5)
        // 等比中点 = 几何平均：线性插值会在中点给 (14+5729)/2 ≈ 2871 m，差了 4 倍
        val geometric = kotlin.math.sqrt(
            GalaxyDepartureTimeline.START_DISTANCE_M * GalaxyDepartureTimeline.END_DISTANCE_M,
        )
        assertEquals(geometric, halfway, geometric * 0.01f)

        // 相邻两秒的距离比必须相同（等比），角径比也相同
        val d0 = GalaxyDepartureTimeline.distanceAt(0.0)
        val d1 = GalaxyDepartureTimeline.distanceAt(1.0)
        val d2 = GalaxyDepartureTimeline.distanceAt(2.0)
        assertEquals((d2 / d1), (d1 / d0), 0.02f * (d1 / d0))
    }

    @Test
    fun `距离与像素读数全程单调且不会倒退`() {
        var previousDistance = 0f
        var previousPixels = Float.MAX_VALUE
        var seconds = 0.0
        while (seconds <= GalaxyDepartureTimeline.DEPARTURE_SECONDS + 1e-9) {
            val visual = GalaxyDepartureTimeline.visualAt(seconds, modelReady = true)
            assertTrue("${seconds}s 距离必须递增（${previousDistance} → ${visual.modelDistanceM}）",
                visual.modelDistanceM >= previousDistance)
            assertTrue("${seconds}s 像素数必须递减（${previousPixels} → ${visual.angularDiameterPixels}）",
                visual.angularDiameterPixels <= previousPixels)
            assertTrue("${seconds}s 读数必须是有限值", visual.angularDiameterDeg.isFinite())
            previousDistance = visual.modelDistanceM
            previousPixels = visual.angularDiameterPixels
            seconds += 0.05
        }
    }

    @Test
    fun `最后一帧之前仍然可见 结束之后立刻隐藏`() {
        val justBefore = GalaxyDepartureTimeline.visualAt(
            GalaxyDepartureTimeline.DEPARTURE_SECONDS - 0.01,
            modelReady = true,
        )
        assertFalse(justBefore.finished)
        assertTrue(justBefore.modelVisible)
        assertTrue("结束前一瞬间应已是亚像素边缘（实际 ${justBefore.angularDiameterPixels}）",
            justBefore.angularDiameterPixels in 1.0f..1.2f)
    }

    // ---- ③ 输入健壮性 ----

    @Test
    fun `负时钟与非有限值都退回起点`() {
        val start = GalaxyDepartureTimeline.START_DISTANCE_M
        assertEquals(start, GalaxyDepartureTimeline.distanceAt(-3.0), 1e-4f)
        assertEquals(start, GalaxyDepartureTimeline.distanceAt(Double.NaN), 1e-4f)
        assertEquals(start, GalaxyDepartureTimeline.distanceAt(Double.NEGATIVE_INFINITY), 1e-4f)
        assertEquals(0.0, GalaxyDepartureTimeline.clampSeconds(Double.POSITIVE_INFINITY), 0.0)
    }

    @Test
    fun `超过终点时长不会继续往外飘`() {
        val end = GalaxyDepartureTimeline.distanceAt(999.0)
        assertEquals(GalaxyDepartureTimeline.END_DISTANCE_M, end, 1e-3f)
        val visual = GalaxyDepartureTimeline.visualAt(999.0, modelReady = true)
        assertEquals(GalaxyDepartureTimeline.DEPARTURE_SECONDS, visual.elapsedSeconds, 0.0)
        assertTrue(visual.finished)
    }

    @Test
    fun `同输入逐位相同`() {
        repeat(5) {
            val a = GalaxyDepartureTimeline.visualAt(1.7, modelReady = true)
            val b = GalaxyDepartureTimeline.visualAt(1.7, modelReady = true)
            assertEquals(a, b)
        }
    }

    @Test
    fun `像素常数取实测与名义推导中更严的一侧`() {
        // 来源 A（名义舷窗）：1.2 m 宽、眼距约 0.9 m ⇒ 水平全角 2·atan(0.6/0.9) ≈ 67°，
        // 2K 窗在这 67° 上宽约 1100 px ⇒ 约 0.061°/px（16.7 px/度）
        val windowDegrees = Math.toDegrees(2.0 * kotlin.math.atan(0.6 / 0.9))
        val nominalDegreesPerPixel = windowDegrees / 1100.0
        // 来源 B（模拟器实测两帧）：t = 0.2 s 时全角 18.75°、bbox 498 px；t = 2 s 时 1.885°、49 px
        // ⇒ 26.6 / 26.0 px/度，取整 26 px/度（两帧互差 2.3%，见 GalaxyDepartureTimeline 类注释）
        val measuredDegreesPerPixel = 1.0 / 26.0

        val constant = GalaxyDepartureTimeline.PIXEL_ANGULAR_DIAMETER_DEGREES
        // 不能比名义值更松（否则宽窗上会 > 1 px），也不能比实测更松（否则实测窗上就不止 1 px）
        assertTrue(
            "常数 $constant 比名义 ${"%.4f".format(nominalDegreesPerPixel)}°/px 更松",
            constant <= nominalDegreesPerPixel + 1e-4f,
        )
        assertTrue(
            "常数 $constant 比实测 ${"%.4f".format(measuredDegreesPerPixel)}°/px 更松，实测窗上会超过 1 px",
            constant <= measuredDegreesPerPixel + 1e-4f,
        )
        // 反向核对：1 px 对应的实际距离（用 tan 而不是小角近似）
        val halfAngle = constant / 2.0
        val expected = WarpApproachTimeline.MODEL_DISK_RADIUS_M / Math.tan(Math.toRadians(halfAngle.toDouble()))
        assertEquals(expected.toFloat(), GalaxyDepartureTimeline.END_DISTANCE_M, 1f)
    }
}
