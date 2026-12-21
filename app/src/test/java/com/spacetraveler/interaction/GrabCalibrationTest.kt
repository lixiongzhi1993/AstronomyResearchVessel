package com.spacetraveler.interaction

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandJointPose
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 握持标点的锁：八角顺序、食指手势、不看距离、八点收拢、平移不跟偏航转、
 * 玩家名单里没有望远镜、有天体唱片机即时抓握。
 */
class GrabCalibrationTest {

    @Test
    fun `玩家标点名单去掉望远镜并保留天体唱片机即时抓握`() {
        val options = GrabCatalog.calibrationOptions()
        val ids = options.map { it.id }.toSet()
        assertFalse(ids.any { it.startsWith("telescope") })
        assertTrue(ids.contains(GrabCatalog.musicBox.id))
        assertEquals(GrabMode.INSTANT, GrabCatalog.musicBox.mode)
        assertEquals("中心乐器", GrabCatalog.musicBox.grabArea)
        assertTrue(GrabCatalog.all.any { it.id == "telescope.tube" })
        assertEquals(GrabCatalog.all.size - 3, options.size)
    }

    @Test
    fun `底面四角在顶面四角之下且转动物体时顶点跟着转`() {
        val rest =
            grabBoxCorners(
                centerLocalM = Vec3(0f, 1f, 0f),
                halfM = Vec3(0.5f, 0.25f, 0.5f),
                originM = Vec3.ZERO,
                rotation = FlightQuat.IDENTITY,
            )
        assertEquals(8, rest.size)
        val bottomY = rest.take(4).map { it.y }
        val topY = rest.drop(4).map { it.y }
        assertTrue(bottomY.all { it < 1f })
        assertTrue(topY.all { it > 1f })
        val yaw = FlightQuat.fromAxisAngle(Vec3.UP, (PI / 2.0).toFloat())
        val turned =
            grabBoxCorners(
                centerLocalM = Vec3.ZERO,
                halfM = Vec3(1f, 1f, 1f),
                originM = Vec3.ZERO,
                rotation = yaw,
            )
        val still =
            grabBoxCorners(
                centerLocalM = Vec3.ZERO,
                halfM = Vec3(1f, 1f, 1f),
                originM = Vec3.ZERO,
                rotation = FlightQuat.IDENTITY,
            )
        assertNotEquals(still[0], turned[0])
    }

    @Test
    fun `摇杆底座标点盒按网格高度而不是旧壳`() {
        val box = GrabCalibrationBoxes.of(GrabCatalog.joystick.id)!!
        assertEquals(0.043f, box.centerM.y, 0.0001f)
        assertEquals(0.043f, box.halfM.y, 0.0001f)
        val lever = GrabCalibrationBoxes.of(GrabCatalog.throttleLever.id)!!
        assertEquals(0.087f, lever.halfM.x, 0.0001f)
    }

    @Test
    fun `食指手势成立握拳不成立且确认不看离顶点多远`() {
        assertTrue(GrabCalibrationGesture.matches(indexUp()))
        assertFalse(GrabCalibrationGesture.matches(fist()))
        val session = GrabCalibrationSession()
        val farTip = Vec3(1f, 0f, 0f)
        repeat(2) {
            val early =
                session.advance(
                    deltaSeconds = 0.1f,
                    gestureHeld = true,
                    cornerM = Vec3.ZERO,
                    tipM = farTip,
                )
            assertFalse(early.justCaptured)
        }
        val confirmed =
            session.advance(
                deltaSeconds = 0.1f,
                gestureHeld = true,
                cornerM = Vec3.ZERO,
                tipM = farTip,
            )
        assertTrue(confirmed.justCaptured)
        assertEquals(1, session.captured)
        val held =
            session.advance(
                deltaSeconds = 0.4f,
                gestureHeld = true,
                cornerM = Vec3(1f, 0f, 0f),
                tipM = farTip,
            )
        assertFalse(held.justCaptured)
        assertEquals(1, session.captured)
    }

    @Test
    fun `八点收在两厘米内才采用且平移不随姿态改变`() {
        val tight = List(8) { Vec3(0.10f, 0.01f, -0.02f) }
        val applied = fitGrabCalibration(tight) as GrabCalibrationFit.Applied
        assertEquals(0.10f, applied.shiftM.x, 0.0001f)
        val loose = tight.toMutableList()
        loose[3] = Vec3(0.10f, 0.08f, -0.02f)
        assertTrue(fitGrabCalibration(loose) is GrabCalibrationFit.Rejected)
        val correction = GrabPointCorrection()
        correction.set(GrabCatalog.tablet.id, applied.shiftM)
        val adjusted = correction.adjusted(GrabCatalog.tablet.id, Vec3(1f, 1f, 1f))
        assertEquals(0.90f, adjusted.x, 0.0001f)
        assertEquals(0.99f, adjusted.y, 0.0001f)
        assertEquals(1.02f, adjusted.z, 0.0001f)
        assertEquals(applied.shiftM, correction.shiftOf(GrabCatalog.tablet.id))
        assertEquals(Vec3.ZERO, correction.shiftOf(GrabCatalog.joystick.id))
    }

    /**
     * 口径迁移：只有"老数据 + 真的标过"才作废。
     *
     * 干净安装不能被清（没有条目），当前版本当然不能清，将来抬版本要清。
     */
    @Test
    fun `旧口径的握持标定只在真有数据时作废`() {
        // 干净安装：偏好里什么都没有
        assertFalse(shouldDiscardGrabCalibration(savedVersion = null, hasEntries = false))
        // 带版本号之前标过：不知道那 8 个点是在哪个空间量出来的
        assertTrue(shouldDiscardGrabCalibration(savedVersion = null, hasEntries = true))
        // 当前口径
        assertFalse(
            shouldDiscardGrabCalibration(
                savedVersion = GRAB_CALIBRATION_SPACE_VERSION,
                hasEntries = true,
            ),
        )
        // 以后抬版本：不管有没有条目，旧数一律作废
        assertTrue(
            shouldDiscardGrabCalibration(
                savedVersion = GRAB_CALIBRATION_SPACE_VERSION - 1,
                hasEntries = true,
            ),
        )
        assertTrue(
            shouldDiscardGrabCalibration(
                savedVersion = GRAB_CALIBRATION_SPACE_VERSION - 1,
                hasEntries = false,
            ),
        )
    }

    /** 食指伸直、其余三指收拢、拇指张开。尺度取掌心到中指近节 9 cm。 */
    private fun indexUp(): HandFrame {
        val joints = HashMap<HandJointKind, HandJointPose>()
        fun put(kind: HandJointKind, point: Vec3) {
            joints[kind] = HandJointPose(point, FlightQuat.IDENTITY)
        }
        put(HandJointKind.PALM, Vec3.ZERO)
        put(HandJointKind.MIDDLE_PROXIMAL, Vec3(0f, 0f, -0.09f))
        put(HandJointKind.INDEX_PROXIMAL, Vec3(0.02f, 0f, -0.08f))
        put(HandJointKind.INDEX_TIP, Vec3(0f, 0.02f, -0.14f))
        put(HandJointKind.MIDDLE_TIP, Vec3(0f, 0.02f, -0.03f))
        put(HandJointKind.RING_TIP, Vec3(-0.015f, 0.02f, -0.03f))
        put(HandJointKind.LITTLE_TIP, Vec3(-0.03f, 0.02f, -0.025f))
        put(HandJointKind.THUMB_TIP, Vec3(0.08f, 0.02f, -0.02f))
        return HandFrame(HandSide.RIGHT, joints, HandSource.INJECTED)
    }

    /** 五指都收到掌心附近。 */
    private fun fist(): HandFrame {
        val joints = HashMap<HandJointKind, HandJointPose>()
        fun put(kind: HandJointKind, point: Vec3) {
            joints[kind] = HandJointPose(point, FlightQuat.IDENTITY)
        }
        put(HandJointKind.PALM, Vec3.ZERO)
        put(HandJointKind.MIDDLE_PROXIMAL, Vec3(0f, 0f, -0.09f))
        put(HandJointKind.INDEX_PROXIMAL, Vec3(0.02f, 0f, -0.04f))
        put(HandJointKind.INDEX_TIP, Vec3(0.01f, 0.01f, -0.03f))
        put(HandJointKind.MIDDLE_TIP, Vec3(0f, 0.01f, -0.03f))
        put(HandJointKind.RING_TIP, Vec3(-0.015f, 0.01f, -0.03f))
        put(HandJointKind.LITTLE_TIP, Vec3(-0.03f, 0.01f, -0.03f))
        put(HandJointKind.THUMB_TIP, Vec3(0.03f, 0.01f, -0.03f))
        return HandFrame(HandSide.RIGHT, joints, HandSource.INJECTED)
    }
}
