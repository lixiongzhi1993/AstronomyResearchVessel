package com.spacetraveler.egress

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.surface.TerrainHeightField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SurfaceHandover] / [EgressHandoverLatch] / `EgressPlacement.shipWorldForLandingPoint`。
 *
 * 这三样是出舱交接的全部纯逻辑：一旦它们错了，出舱后地形会整体偏一段或换一座山，
 * 而画面上只表现为"看起来不太对"，所以必须在这里钉住。
 */
class SurfaceHandoverTest {

    private val earthBody =
        BodyScale(
            radiusM = 6_371_000.0,
            gravityG = 1.0,
            hasAtmosphere = true,
            seed = 20261124L,
            climate = SurfaceClimate.TEMPERATE,
        )

    private fun handover(
        field: TerrainHeightField = TerrainHeightField.flat(
            bodySeed = earthBody.seed,
            surfaceRadiusM = earthBody.radiusM,
        ),
        anchor: DoubleVec3 = DoubleVec3(0.0, 1.0, 0.0),
    ): SurfaceHandover {
        val groundHeightM = field.contactHeightM(anchor)
        return SurfaceHandover(
            bodyLabel = "地球",
            body = earthBody,
            surfaceKind = PlanetSurfaceKind.ROCKY,
            field = field,
            anchorDirection = anchor,
            groundHeightM = groundHeightM,
            sunDirectionBody = DoubleVec3(1.0, 0.0, 0.0),
            skyToStage = FlightQuat(0f, 0f, 0f, 1f),
            // 太阳（1 AU、5772 K）：地表太阳平行光的默认口径；本测试不关心光照
            starTemperatureK = 5_772.0,
            starLuminositySolar = 1.0,
            starDistanceAu = 1.0,
            shipYawRadians = 0f,
            playerCount = 1,
            capturedAtNanos = 1_000_000_000L,
        )
    }

    // ---- 交接单 ----

    @Test
    fun `平坦场上的交接单自洽且接触高度为零`() {
        val h = handover()
        assertEquals(0.0, h.groundHeightM, 1e-12)
        assertTrue(h.isSelfConsistent())
        assertEquals(earthBody.radiusM, h.surfaceRadiusM, 0.0)
    }

    @Test
    fun `落点方向与高度场不一致时自洽判定为假`() {
        val field =
            TerrainHeightField.flat(bodySeed = earthBody.seed, surfaceRadiusM = earthBody.radiusM)
        val h =
            handover(field = field).copy(
                // 人为把高度写错 1 m：这正是"采集点取错方向"的形态
                groundHeightM = field.contactHeightM(DoubleVec3(0.0, 1.0, 0.0)) + 1.0,
            )
        assertTrue(!h.isSelfConsistent())
    }

    @Test
    fun `交接单描述包含天体名与落点高度`() {
        val text = handover().describe()
        assertTrue(text.contains("地球"))
        assertTrue(text.contains("接触高度"))
        assertTrue(text.contains("种子=20261124"))
    }

    /**
     * 主星三个量必须出现在描述里。
     *
     * 它们是地表太阳平行光的**唯一**数据源：描述行缺了它们，出舱后一旦"机腹不亮"，
     * 就无从判断是交接没带上还是灯没写（T3-DIAG 逐项对照的前提）。
     */
    @Test
    fun `交接单描述包含主星温度光度与距离`() {
        val text = handover().describe()
        assertTrue(text, text.contains("主星=5772K"))
        assertTrue(text, text.contains("1.00×太阳"))
        assertTrue(text, text.contains("1.0000AU"))
    }

    /**
     * 退化方向**不抛异常**，而是让交接单自报不可用。
     *
     * 交接单在帧循环里每帧构造（T3 贴地带 / 气巨海面）；`require` 抛出的
     * `IllegalArgumentException` 会直接崩进程。调用方读到 `isUsable == false`
     * 必须撤回交接单（`lastSurfaceHandover = null`）并记 WARN。
     */
    @Test
    fun `零方向交接单不可用但不抛异常`() {
        val h = handover(anchor = DoubleVec3(0.0, 0.0, 0.0))
        assertTrue(!h.isUsable)
    }

    @Test
    fun `非有限落点高度让交接单不可用`() {
        assertTrue(!handover().copy(groundHeightM = Double.NaN).isUsable)
        assertTrue(!handover().copy(groundHeightM = Double.POSITIVE_INFINITY).isUsable)
    }

    @Test
    fun `退化太阳方向与非法玩家数让交接单不可用`() {
        assertTrue(!handover().copy(sunDirectionBody = DoubleVec3(0.0, 0.0, 0.1)).isUsable)
        assertTrue(!handover().copy(playerCount = 0).isUsable)
    }

    @Test
    fun `正常交接单可用`() {
        assertTrue(handover().isUsable)
    }

    @Test
    fun `交接单年龄按单调时钟计算`() {
        val h = handover()
        assertEquals(0.0, h.ageSeconds(999_000_000L), 0.0)
        assertEquals(1.5, h.ageSeconds(2_500_000_000L), 1e-9)
    }

    // ---- 交接槽 ----

    @Test
    fun `交接槽读一次就清空且代数递增`() {
        EgressHandoverLatch.clear()
        val before = EgressHandoverLatch.generation
        EgressHandoverLatch.publish(handover())
        assertEquals(before + 1, EgressHandoverLatch.generation)
        assertNotNull(EgressHandoverLatch.peek())
        assertNotNull(EgressHandoverLatch.consume())
        assertNull(EgressHandoverLatch.peek())
        assertNull(EgressHandoverLatch.consume())
        // 代数不清零：它记录"写过几次"，不是"当前有没有值"
        assertEquals(before + 1, EgressHandoverLatch.generation)
    }

    @Test
    fun `后写覆盖先写`() {
        EgressHandoverLatch.clear()
        EgressHandoverLatch.publish(handover().copy(bodyLabel = "第一次"))
        EgressHandoverLatch.publish(handover().copy(bodyLabel = "第二次"))
        assertEquals("第二次", EgressHandoverLatch.consume()?.bodyLabel)
    }

    /**
     * 地表 Stage 的组合树被平台重建时，槽已空但世界参数必须不变。
     *
     * 这条锁住的是"出舱后地形突然变成探针几何"这个现象：`consumeOrLast` 槽空时要
     * 退回上一份被消费的交接单（同一个高度场实例、同一个落点），而不是 `null`。
     */
    @Test
    fun `槽空时退回上次消费的交接单`() {
        EgressHandoverLatch.clear()
        EgressHandoverLatch.clearLastConsumed()
        EgressHandoverLatch.publish(handover().copy(bodyLabel = "留存"))
        assertEquals("留存", EgressHandoverLatch.consumeOrLast()?.bodyLabel)
        // 第二次（组合重建）：槽空，但仍要拿到同一份
        assertEquals("留存", EgressHandoverLatch.consumeOrLast()?.bodyLabel)
    }

    @Test
    fun `回舱后留存作废`() {
        EgressHandoverLatch.clear()
        EgressHandoverLatch.publish(handover())
        assertNotNull(EgressHandoverLatch.consumeOrLast())
        EgressHandoverLatch.clearLastConsumed()
        assertNull(EgressHandoverLatch.consumeOrLast())
    }

    @Test
    fun `从未写过时取不到交接单`() {
        EgressHandoverLatch.clear()
        EgressHandoverLatch.clearLastConsumed()
        assertNull(EgressHandoverLatch.consumeOrLast())
    }

    // ---- 飞船位置反解 ----

    @Test
    fun `反解出的飞船位置再正解正好回到落点`() {
        val landing = HorizontalPoint(xM = 1.2, zM = -0.7)
        for (yawDegrees in listOf(0.0, 17.0, 90.0, 180.0, -45.0)) {
            val yaw = Math.toRadians(yawDegrees).toFloat()
            for (anchor in HatchAnchors.all) {
                val ship = EgressPlacement.shipWorldForLandingPoint(anchor, landing, yaw)
                val roundTrip = EgressPlacement.landingPoint(anchor, ship, yaw)
                assertEquals("yaw=$yawDegrees slot=${anchor.slot} x", landing.xM, roundTrip.xM, 1e-9)
                assertEquals("yaw=$yawDegrees slot=${anchor.slot} z", landing.zM, roundTrip.zM, 1e-9)
            }
        }
    }

    @Test
    fun `偏航为零时中间口在机尾方向五米处`() {
        val ship =
            EgressPlacement.shipWorldForLandingPoint(
                anchor = HatchAnchors.middle,
                landing = HorizontalPoint(0.0, 0.0),
                yawRadians = 0f,
            )
        assertEquals(0.0, ship.xM, 1e-9)
        assertEquals(-5.0, ship.zM, 1e-9)
    }
}
