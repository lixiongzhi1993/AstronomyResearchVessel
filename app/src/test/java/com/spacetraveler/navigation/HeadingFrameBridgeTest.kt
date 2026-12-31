package com.spacetraveler.navigation

import com.spacetraveler.flight.AttitudeFrame
import com.spacetraveler.flight.FlightState
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.tablet.SurfaceHeadingFrameHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `HeadingFrameBridge` 的口径锁（BUG-0375）。
 *
 * 两种口径下，**锚点模型与地形的相对方向必须等于积分船头与天体的相对方向**。
 * 2026-12-11 实测的错误形态是"多做了一次星向局部旋转"，于是低头压向地面时
 * `船头·外法线` 从 −0.866 变成 +0.921（船往上爬）。所以这里锁的是"做了没有"，
 * 不是某个数值。
 */
class HeadingFrameBridgeTest {

    @Test
    fun observedCenterAndAppliedRotationAreIndependentOfTheFixedBodyBasis() {
        var visible: FlightQuat? = null
        var observed: Vec3? = null
        val bridge = SurfaceHeadingFrameHost({ visible }, { observed }) { starDirection }
        val state = FlightState().withShipAttitude(FlightQuat.IDENTITY, AttitudeFrame.BODY)
        val sky = bridge.inSky(state)
        assertEquals(starDirection, bridge.currentCenterDirection())
        assertEquals(sky.skyRotation, bridge.visibleSkyRotation(state))

        visible = FlightQuat.facing(Vec3.RIGHT, Vec3.UP)
        observed = Vec3.RIGHT
        assertEquals(Vec3.RIGHT, bridge.currentCenterDirection())
        assertEquals(visible, bridge.visibleSkyRotation(state))
        assertEquals(sky.skyRotation, bridge.inSky(state).skyRotation)

        visible = null
        assertEquals(sky.skyRotation, bridge.visibleSkyRotation(sky))
        assertEquals(null, SurfaceHeadingFrameHost { null }.currentCenterDirection())
    }

    /** 到站船头（主星方向）。刻意取非 `−Z`，否则"做没做旋转"会被巧合掩盖。 */
    private val starDirection = Vec3(0.6f, 0f, -0.8f)

    /** BUG-0148：地面在 +Z，旧停靠档直接保存了 BODY 轴，按 SKY 解释会把地面翻到头顶。 */
    @Test
    fun `given a docked save when only BODY is level then restore once and keep the next SKY save upright`() {
        val bridge = SurfaceHeadingFrameHost { Vec3.FORWARD }
        val attitude = FlightQuat.facing(Vec3.RIGHT, Vec3(0f, 0f, 1f))
        val legacy = FlightState().withShipAttitude(attitude)
        assertTrue(bridge.isLegacyDockedBody(legacy, DoubleVec3.AXIS_Z))
        val restored = legacy.withShipAttitude(legacy.shipAttitude, AttitudeFrame.BODY)
        val saved = bridge.inSky(restored)
        assertFalse(bridge.isLegacyDockedBody(saved, DoubleVec3.AXIS_Z))
        assertTrue(bridge.inBody(saved).upDirection().distanceTo(Vec3(0f, 0f, 1f)) < 1e-5f)
        assertTrue(bridge.inBody(saved).headingDirection().distanceTo(Vec3.RIGHT) < 1e-5f)
    }

    /** 没有唯一解时不能把现行 SKY 存档当作旧档，尤其是绕天顶转了航向的情形。 */
    @Test
    fun `given an ambiguous docked attitude when loading then preserve SKY`() {
        val bridge = SurfaceHeadingFrameHost { Vec3.FORWARD }
        assertFalse(bridge.isLegacyDockedBody(FlightState(), DoubleVec3(0.0, 1.0, 0.0)))
        assertFalse(bridge.isLegacyDockedBody(FlightState(), DoubleVec3.AXIS_Z))
    }

    /** BUG-0375 第三次：复用 02:36:18 的姿态和外法线，−Z 基下旧画面把背离显示成接近。 */
    @Test
    fun `given device heading in SKY when flying away then the rendered Earth is behind the nose`() {
        // 真机 NAV-FRAME 的两个原始单位向量（日志保留三位小数）。
        val nose = Vec3(-0.109f, 0.165f, -0.980f).normalized()
        val outward = Vec3(0.061f, 0.095f, 0.994f).normalized()
        val state = FlightState().withShipAttitude(FlightQuat.facing(nose))
        val bridge = SurfaceHeadingFrameHost { Vec3.FORWARD }
        val local = bridge.localHeading(state, Vec3.FORWARD)
        val radial = Vec3.dot(local, outward)
        assertTrue("前进时确实远离，不能颠倒位移来迎合旧画面", radial > 0.99f)
        val renderedOutward = bridge.inBody(state).skyRotation.rotate(outward)
        assertEquals("画面船头与积分船头必须给出相同径向分量", radial, Vec3.dot(state.headingInRoom(), renderedOutward), 1e-5f)
    }

    /** 不用调试摆位：从天球中可见的球心瞄准，在两种姿态参考系里走带符号的位移积分。 */
    @Test
    fun `given a centered planet when thrust reverses then distance changes sign without turning CDLOD`() {
        // 以地心为相对原点，船位单位 AU，模拟任意纬度下的接近。
        val ship = SystemCruiseState(0.00002, -0.00001, 0.00006)
        val outward = Vec3(2f, -1f, 6f).normalized()
        val towardCenter = outward * -1f
        // 非零房间标定和滚转可拦下错误的乘法顺序。
        val model = FlightQuat.fromLocalEuler(0.43f, -0.28f, 0.61f)
        for (star in listOf(Vec3.FORWARD, starDirection, Vec3.UP, Vec3(1f, 2f, 3f).normalized())) {
            val bridge = SurfaceHeadingFrameHost { star }
            val visibleCenter = SystemSkyFromCruise.stageDirectionOf(towardCenter, star)
            val sky = FlightState(modelAttitude = model).withShipAttitude(FlightQuat.facing(visibleCenter))
            val body = bridge.inBody(sky)
            val returned = bridge.inSky(body)
            for (state in listOf(sky, body, returned)) {
                val renderedCenter = bridge.inBody(state).skyRotation.rotate(towardCenter)
                assertTrue("球心应在船头方向", renderedCenter.distanceTo(state.headingInRoom()) < 1e-5f)
                val local = bridge.localHeading(state, star)
                assertTrue("局部船头应朝地心", local.distanceTo(towardCenter) < 1e-5f)
                for (speed in listOf(200.0, -50.0)) {
                    val step = SystemCruiseState.distanceAuOf(speed, 1.0)
                    val moved = ship.advance(local, step)
                    assertEquals("正推接近、反推远离", -step, moved.distanceToStarAu() - ship.distanceToStarAu(), 1e-12)
                }
            }
        }
    }

    /** 摆平首帧 / 出带 / 按天球存档再恢复：只换参考系时三轴和船位不能跳。 */
    @Test
    fun `given a rolled ship when switching frames and restoring then room axes and motion are continuous`() {
        val bridge = SurfaceHeadingFrameHost { starDirection }
        val sky = FlightState(
            modelAttitude = FlightQuat.fromLocalEuler(0.63f, -0.12f, 0.27f),
            positionMeters = Vec3(12f, 34f, -56f),
        ).withShipAttitude(FlightQuat.fromLocalEuler(-0.43f, 0.91f, -0.83f))
        val body = bridge.inBody(sky)
        assertEquals(AttitudeFrame.BODY, body.attitudeFrame)
        assertTrue("BODY 不能再转一次", body === bridge.inBody(body))
        val saved = bridge.inSky(body)
        val restored = sky.withShipAttitude(FlightQuat.facing(saved.headingDirection(), saved.upDirection()))
        for (state in listOf(body, saved, restored)) {
            assertEquals(sky.positionMeters, state.positionMeters)
            assertEquals(sky.velocity, state.velocity)
            assertEquals(sky.modelAttitude, state.modelAttitude)
            for (axis in listOf(Vec3.RIGHT, Vec3.UP, Vec3.FORWARD)) {
                val expected = sky.skyRotation.rotate(SystemSkyFromCruise.stageDirectionOf(axis, starDirection))
                val actual = bridge.inBody(state).skyRotation.rotate(axis)
                assertTrue("体固三轴在房间里应连续：$axis", expected.distanceTo(actual) < 1e-5f)
            }
        }
    }

    @Test
    fun `地形态下船头原样返回不多转一层`() {
        // 贴地实测里那个把船推上天的船头：与外法线点积应为 +0.92（错误值），
        // 这里只验"地形态不做旋转"这一条不变式。
        val nose = Vec3(-0.173f, 0.061f, -0.983f).normalized()
        val local = HeadingFrameBridge.localHeadingOf(
            noseStage = nose,
            starStageDirection = starDirection,
            attitudeInBodyFrame = true,
        )
        assertEquals(nose.x, local.x, 1e-6f)
        assertEquals(nose.y, local.y, 1e-6f)
        assertEquals(nose.z, local.z, 1e-6f)
    }

    @Test
    fun `地形态与飞行态在同一船头下给出不同结果`() {
        // 只要有差别，就说明"姿态口径"这一步真的生效了；两条结果相同则判据失效。
        val nose = Vec3(-0.173f, 0.061f, -0.983f).normalized()
        val ground = HeadingFrameBridge.localHeadingOf(nose, starDirection, attitudeInBodyFrame = true)
        val flight = HeadingFrameBridge.localHeadingOf(nose, starDirection, attitudeInBodyFrame = false)
        val diff = (ground - flight).length()
        assertTrue("地形态与飞行态应当给出不同的系内局部方向（实测差 $diff）", diff > 0.5f)
    }

    @Test
    fun `飞行态与星向局部映射逐位一致`() {
        val nose = Vec3(0.2f, 0.4f, -0.9f).normalized()
        val expected = SystemSkyFromCruise.localDirectionOf(nose, starDirection)
        val actual = HeadingFrameBridge.localHeadingOf(nose, starDirection, attitudeInBodyFrame = false)
        assertEquals(expected.x, actual.x, 1e-6f)
        assertEquals(expected.y, actual.y, 1e-6f)
        assertEquals(expected.z, actual.z, 1e-6f)
    }

    @Test
    fun `两种口径下往返都回到原方向`() {
        val local = Vec3(0.31f, -0.62f, 0.72f).normalized()
        for (groundMode in listOf(true, false)) {
            val back = HeadingFrameBridge.stageDirectionOfLocal(local, starDirection, groundMode)
            val roundTrip = HeadingFrameBridge.localHeadingOf(back, starDirection, groundMode)
            assertEquals("地形态=$groundMode x", local.x, roundTrip.x, 1e-5f)
            assertEquals("地形态=$groundMode y", local.y, roundTrip.y, 1e-5f)
            assertEquals("地形态=$groundMode z", local.z, roundTrip.z, 1e-5f)
        }
    }

    @Test
    fun `零向量输入退回前向而不是NaN`() {
        for (groundMode in listOf(true, false)) {
            val resolved = HeadingFrameBridge.localHeadingOf(Vec3.ZERO, starDirection, groundMode)
            assertTrue("地形态=$groundMode 必须是单位向量", resolved.lengthSquared() > 0.5f)
        }
    }
}
