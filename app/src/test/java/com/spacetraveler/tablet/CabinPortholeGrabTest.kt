package com.spacetraveler.tablet

import com.pico.spatial.core.math.Quat
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabHold
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.StableRoom
import com.spacetraveler.room.WallPlane
import com.spacetraveler.window.render.aperturesOfPortholes
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.session.PortholeEditSession
import com.spacetraveler.window.session.PortholeRegistry
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.polygonCentroid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 舷窗抓握的**整段行为**用例（用户 2026-12-07 R5.4）。
 *
 * 与 `PortholeGrabGeometryTest`（纯几何）分工：这里跑状态机 + 注册表写入，
 * 断言的是"玩家握拳抓住 / 拖 / 松手之后，注册表里发生了什么"。
 *
 * 四个判据：
 * 1. 玻璃 = 即时抓握，且只沿当前墙面滑（法向位移不改变窗心到墙的距离）；
 * 2. 玻璃只在吸附态可用（悬浮窗摸玻璃 → 摸到的是外边框）；
 * 3. 外边框 = 自锁定，3 s 之前不取下、3 s 之后注册表 `host` 变 `null`；
 * 4. 松手：离墙 ≤ 20 cm 自动吸附回去，远离墙面则留在空中（写入空中坐标系）。
 */
class CabinPortholeGrabTest {

    /** 前墙坐标系：面心 (0, 1.5, −3)，法线 +Z，x 右、y 上。 */
    private val frame =
        PlaneFrame(
            originM = Vec3(0f, 1.5f, -3f),
            rightAxis = Vec3(1f, 0f, 0f),
            upAxis = Vec3(0f, 1f, 0f),
            normalAxis = Vec3(0f, 0f, 1f),
            halfWidthM = 1.5f,
            halfHeightM = 1.2f,
        )

    private val surface =
        HostSurface(SurfaceKind.FRONT, frame, HostPlane(PlaneId(11L), 1.5f, 1.2f))

    private val centerM: Vec3 = frame.toWorld(Point2(0f, 0f))

    @Test fun expiredWallKeepsPortalAndCarvingThroughStationaryGrabUntilMoved() {
        val registry = registryWithWindow()
        val harness = Harness(registry)
        val session = harness.session
        session.walls = harness.surfaces
        val original = registry.snapshot().single()
        fun apertures() = aperturesOfPortholes(registry.snapshot(), session.framesByPlane, frame)
        val opening = apertures().single()
        val inside = centerM + Vec3.UP * .2f
        val outside = centerM + Vec3.RIGHT
        val plane = WallPlane(centerM, frame.normalAxis, 1.5f, 1.2f, supportPoints = listOf(inside, outside))
        val room = StableRoom(RoomScan("test", listOf(plane)))
        val empty = RoomScan("test", emptyList())
        val mounted = null.mountedWindows(registry.snapshot(), session.framesByPlane)
        assertEquals(listOf(inside), room.update(empty, 0, true, mounted)!!.walls.single().supportPoints)
        assertNull(room.update(empty, 19999, true, mounted))
        assertTrue(room.update(empty, 20000, true, mounted)!!.walls.isEmpty())
        harness.surfaces = emptyList()
        session.walls = emptyList()
        assertEquals(opening, apertures().single())
        val hand = centerM + Vec3.RIGHT * .45f
        val grab = harness.grab
        grab.update(hand, null, true, 21.0)
        assertTrue(grab.update(hand, null, true, 24.1).justGrabbed)
        grab.update(hand + Vec3.UP * .003f, null, true, 24.2)
        assertEquals(opening, apertures().single())
        grab.release()
        assertEquals(original, registry.snapshot().single())
        assertTrue(grab.beginWallPinch(HandSide.RIGHT, eye, Vec3(.44f,0f,-3f).normalized(), 25.0))
        grab.update(remote, null, false, 25.0, pinching = true)
        assertTrue(grab.update(remote, null, false, 28.1, pinching = true).justGrabbed)
        assertEquals(opening, apertures().single())
        grab.update(remote + Vec3.UP * .10f, null, false, 28.2, pinching = true)
        assertTrue(apertures().isEmpty())
        grab.release()
        assertFalse(registry.snapshot().single().isAttachedToWall)
        assertNotNull(registry.snapshot().single().host?.spatialFrame)
    }

    @Test fun rescanOfRemainingFragmentDoesNotMoveMountedWindowOrOpening() {
        val registry = registryWithWindow()
        val session = PortholeEditSession(registry)
        session.walls = listOf(surface)
        val before = aperturesOfPortholes(registry.snapshot(), session.framesByPlane, frame)
        val shifted = frame.copy(originM = frame.originM + Vec3.RIGHT)
        session.walls = listOf(surface.copy(frame = shifted, supportPoints = listOf(shifted.originM)))
        assertEquals(before, aperturesOfPortholes(registry.snapshot(), session.framesByPlane, frame))
        assertEquals(frame, session.walls.single().frame)
        assertEquals(listOf(shifted.originM), session.walls.single().supportPoints)
    }

    @Test fun slidingGlassAwayFromAnExpiredWallEndsThePortal() {
        val registry = registryWithWindow()
        val harness = Harness(registry)
        harness.session.walls = harness.surfaces
        harness.surfaces = emptyList()
        harness.session.walls = emptyList()
        val hand = centerM + Vec3.RIGHT * .1f
        assertTrue(harness.grab.update(hand, null, true, 0.0).justGrabbed)
        harness.grab.update(hand + Vec3.UP * .002f, null, true, .1)
        assertTrue(registry.snapshot().single().isAttachedToWall)
        harness.grab.update(hand + Vec3.UP * .05f, null, true, .2)
        assertFalse(registry.snapshot().single().isAttachedToWall)
        assertNotNull(registry.snapshot().single().host?.spatialFrame)
    }

    private fun registryWithWindow(attached: Boolean = true): PortholeRegistry {
        val registry = PortholeRegistry()
        val outline =
            HullShape.fromPoints(
                listOf(
                    Point2(-0.4f, -0.4f),
                    Point2(0.4f, -0.4f),
                    Point2(0.4f, 0.4f),
                    Point2(-0.4f, 0.4f),
                ),
            )!!.points
        val id = registry.allocateId()
        registry.add(
            PortholeRecord(
                id = id,
                state = PortholeState.REAL,
                shapes = emptyList(),
                outline = outline,
                style = PortholeStyle(),
                host = if (attached) surface.hostPlane else null,
                anchor = polygonCentroid(outline),
            ),
        )
        return registry
    }

    /** 抓握层 + 位姿记录（位姿写入只记最后一个非空值，便于断言"跟手"）。 */
    private class Harness(registry: PortholeRegistry) {
        val session = PortholeEditSession(registry)
        var poseCenter: Vec3? = null
        var poseRotation: Quat? = null
        var poseCleared: Boolean = false
        var surfaces = listOf(HOST)
        val grab =
            CabinPortholeGrab(
                records = { registry.snapshot() },
                surfaces = { surfaces },
                session = session,
                applyPose = { _, position, rotation ->
                    if (position == null) {
                        poseCleared = true
                    } else {
                        poseCenter = position
                        poseRotation = rotation
                    }
                },
            )

        companion object {
            val PLANE =
                PlaneFrame(
                    originM = Vec3(0f, 1.5f, -3f),
                    rightAxis = Vec3(1f, 0f, 0f),
                    upAxis = Vec3(0f, 1f, 0f),
                    normalAxis = Vec3(0f, 0f, 1f),
                    halfWidthM = 1.5f,
                    halfHeightM = 1.2f,
                )
            val HOST = HostSurface(SurfaceKind.FRONT, PLANE, HostPlane(PlaneId(11L), 1.5f, 1.2f))
        }
    }

    private val eye = Vec3(0f, 1.5f, 0f)
    private val remote = Vec3(0f, 1.2f, -0.35f)

    @Test
    fun wristTurnKeepsCalibratedFramePointInHandThroughRelease() {
        val registry = registryWithWindow()
        val harness = Harness(registry)
        val grab = harness.grab
        val correction = Vec3.RIGHT * .08f
        grab.handAdjust = { _, point -> point - correction }
        val pivot = centerM + Vec3.RIGHT * .45f
        val hand = pivot + correction
        val start = FlightQuat.fromAxisAngle(Vec3.RIGHT, .6f)
        val turn = FlightQuat.fromAxisAngle(Vec3.UP, (Math.PI / 2).toFloat())
        grab.update(hand, start, true, 0.0)
        assertTrue(grab.update(hand, start, true, 3.1).justGrabbed)
        grab.update(hand, turn * start, true, 3.2)
        val expected = pivot - Vec3.FORWARD * .45f
        assertTrue(expected.distanceTo(harness.poseCenter!!) < 1e-5f)
        val shift = Vec3(.1f, .2f, .3f)
        grab.update(hand + shift, null, true, 3.3)
        assertTrue((expected + shift).distanceTo(harness.poseCenter!!) < 1e-5f)
        grab.release()
        val record = registry.snapshot().single()
        val saved = record.host!!.spatialFrame!!
        assertTrue((pivot + shift).distanceTo(saved.toWorld(record.anchor + Point2(.45f, 0f))) < 1e-5f)
    }

    @Test
    fun remoteTurnPivotsAroundGazeHitAndTranslatesByPinchDelta() {
        val harness = Harness(registryWithWindow())
        val grab = harness.grab
        val pivot = centerM + Vec3.RIGHT * .44f
        assertTrue(grab.beginWallPinch(HandSide.LEFT, eye, (pivot - eye).normalized(), 0.0))
        grab.update(remote, FlightQuat.IDENTITY, false, 0.0, pinching = true)
        grab.update(remote, FlightQuat.IDENTITY, false, 3.1, pinching = true)
        val shift = Vec3(-.1f, .2f, 0f)
        val turn = FlightQuat.fromAxisAngle(Vec3.UP, (Math.PI / 2).toFloat())
        grab.update(remote + shift, turn, false, 3.2, pinching = true)
        val expected = pivot + shift - Vec3.FORWARD * .44f
        assertTrue(expected.distanceTo(harness.poseCenter!!) < 1e-5f)
    }

    @Test
    fun wallAddedDuringGrabBecomesGuideAndReleaseTarget() {
        val registry = registryWithWindow()
        val harness = Harness(registry)
        val grab = harness.grab
        val hand = centerM + Vec3.RIGHT * .45f
        var nearby = emptyList<HostSurface>()
        var target: HostSurface? = null
        grab.showGuides = { walls, ready, _ -> nearby = walls; target = ready }
        grab.update(hand, null, true, 0.0)
        grab.update(hand, null, true, 3.1)
        val moved = hand - Vec3.FORWARD * 1.5f
        grab.update(moved, null, true, 3.2)
        assertTrue(nearby.isEmpty())
        val newFrame = frame.copy(originM = centerM - Vec3.FORWARD * 1.45f)
        val wall = HostSurface(SurfaceKind.FRONT, newFrame, newFrame.toHostPlane(PlaneId(42)))
        harness.surfaces = listOf(surface, wall)
        harness.session.walls = harness.surfaces
        grab.update(moved, null, true, 13.3)
        assertEquals(listOf(wall), nearby)
        assertEquals(wall, target)
        grab.release()
        assertEquals(wall.hostPlane, registry.snapshot().single().host)
        assertTrue(nearby.isEmpty())
    }

    @Test
    fun gazeAndPinchSlideGlassWithoutTouchingWallOrChangingDepth() {
        val registry = registryWithWindow()
        val grab = Harness(registry).grab
        assertTrue(grab.beginWallPinch(HandSide.LEFT, eye, Vec3.FORWARD, 0.0))
        assertTrue(!grab.beginWallPinch(HandSide.RIGHT, eye, Vec3.FORWARD, 0.1))
        assertEquals(HandSide.LEFT, grab.pinchSide)
        assertNull(grab.update(remote, null, false, 0.1, pinching = true).grabbedPartId)
        assertNull(grab.update(remote, null, false, 0.20, pinching = false).grabbedPartId)
        assertTrue(grab.beginWallPinch(HandSide.LEFT, eye, Vec3.FORWARD, 0.21))
        val step = grab.update(remote, null, false, 0.21, pinching = true)
        assertEquals(GrabCatalog.portholeGlass.id, step.grabbedPartId)
        assertEquals(0f, registry.snapshot().single().anchor.x, 1e-5f)
        val moved = remote + Vec3(0.10f, 0.05f, 0.30f)
        grab.update(moved, null, false, 0.4, pinching = true)
        assertTrue(grab.update(moved, null, false, 0.5, pinching = false).justReleased)
        assertNull(grab.pinchSide)
        val record = registry.snapshot().single()
        assertEquals(0.10f, record.anchor.x, 1e-4f)
        assertEquals(0.05f, record.anchor.y, 1e-4f)
        assertNotNull(record.host)
    }

    @Test
    fun firstPinchNeedsRealReleaseAndMatchingHandWindowAndDeadline() {
        fun trial(time: Double, side: HandSide = HandSide.RIGHT, release: Vec3? = remote, another: Boolean = false): Boolean {
            val registry = registryWithWindow()
            val first = registry.snapshot().single()
            registry.add(first.copy(id = registry.allocateId(), anchor = Point2(1f, 0f),
                outline = first.outline.map { Point2(it.x + 1f, it.y) }))
            val grab = Harness(registry).grab
            assertTrue(grab.beginWallPinch(HandSide.RIGHT, eye, Vec3.FORWARD, 0.0))
            assertNull(grab.update(remote, null, false, 0.6, pinching = true).grabbedPartId)
            grab.update(release, null, false, 0.7, pinching = false)
            val ray = if (another) Vec3(1f, 0f, -3f).normalized() else Vec3.FORWARD
            assertTrue(grab.beginWallPinch(side, eye, ray, time))
            return grab.update(remote, null, false, time, pinching = true).justGrabbed
        }
        assertTrue(trial(1.0))
        assertFalse(trial(1.001))
        assertFalse(trial(0.9, HandSide.LEFT))
        assertFalse(trial(0.9, release = null))
        assertFalse(trial(0.9, another = true))
        val grab = Harness(registryWithWindow()).grab
        grab.beginWallPinch(HandSide.RIGHT, eye, Vec3.FORWARD, 0.0)
        assertNull(grab.update(remote, null, false, 4.0, pinching = true).grabbedPartId)
    }

    @Test
    fun remoteFrameKeepsThreeSecondHoldAndDoesNotJumpToHand() {
        val registry = registryWithWindow()
        val harness = Harness(registry)
        val grab = harness.grab
        assertTrue(grab.beginWallPinch(HandSide.RIGHT, eye, Vec3(0.44f, 0f, -3f).normalized(), 0.0))
        grab.update(remote, null, false, 0.0, pinching = true)
        assertEquals(GrabHold.Charge(remote, 3), grab.charge)
        assertTrue(requireNotNull(grab.activeShell()).touches(centerM + Vec3.RIGHT * 0.44f))
        grab.update(remote, null, false, 2.9, pinching = true)
        assertEquals(1, grab.charge?.secondsLeft)
        assertNotNull(registry.snapshot().single().host)
        assertTrue(grab.update(remote, null, false, 3.1, pinching = true).justGrabbed)
        assertNull(grab.charge)
        assertNotNull(grab.activeShell())
        assertNull(harness.poseCenter)
        assertTrue(registry.snapshot().single().isAttachedToWall)
        val moved = remote + Vec3(0f, 0f, 0.50f)
        grab.update(moved, null, false, 3.2, pinching = true)
        assertEquals(-2.50f, requireNotNull(harness.poseCenter).z, 1e-5f)
        grab.update(moved, null, false, 3.3, pinching = false)
        val floating = registry.snapshot().single()
        assertFalse(floating.isAttachedToWall)
        assertEquals(-2.50f, floating.host!!.spatialFrame!!.toWorld(floating.anchor).z, 1e-5f)
        assertNull(grab.pinchSide)
        assertNull(grab.activeShell())
    }

    @Test
    fun movingToAnotherFrameRestartsTheCountdownAndLightsOnlyThatFrame() {
        val registry = registryWithWindow()
        val first = registry.snapshot().single()
        registry.add(first.copy(
            id = registry.allocateId(),
            outline = first.outline.map { Point2(it.x + 1f, it.y) },
            anchor = Point2(1f, 0f),
        ))
        val grab = Harness(registry).grab
        val left = centerM - Vec3.RIGHT * 0.45f
        val right = centerM + Vec3.RIGHT * 1.45f
        grab.update(left, null, true, 0.0)
        grab.update(left, null, true, 2.5)
        assertEquals(1, grab.charge?.secondsLeft)
        grab.update(right, null, true, 2.7, ownerPartId = grab.activePartId())
        assertEquals(GrabHold.Charge(right, 3), grab.charge)
        assertTrue(requireNotNull(grab.activeShell()).touches(right))
        assertFalse(requireNotNull(grab.activeShell()).touches(left))
        assertFalse(grab.update(right, null, true, 3.1).justGrabbed)
        grab.update(right, null, false, 3.2)
        assertNull(grab.charge)
        assertNull(grab.activeShell())
    }

    @Test
    fun shortTapLostTrackingAndFloatingWindowDoNotStartRemoteGrab() {
        val grab = Harness(registryWithWindow()).grab
        assertTrue(grab.beginWallPinch(HandSide.LEFT, eye, Vec3.FORWARD, 0.0))
        grab.update(remote, null, false, 0.1, pinching = false)
        assertNull(grab.pinchSide)
        assertTrue(grab.beginWallPinch(HandSide.RIGHT, eye, Vec3.FORWARD, 0.2))
        grab.update(null, null, false, 0.5, pinching = true)
        assertNull(grab.pinchSide)
        assertTrue(!grab.beginWallPinch(HandSide.RIGHT, eye, Vec3.UP, 0.6))
        val floating = Harness(registryWithWindow(attached = false)).grab
        assertTrue(!floating.beginWallPinch(HandSide.LEFT, eye, Vec3.FORWARD, 0.0))
    }

    @Test
    fun `玻璃是即时抓握且只沿当前墙面滑`() {
        val registry = registryWithWindow()
        val harness = Harness(registry)
        val hand = centerM.plus(Vec3(0f, 0f, 0.02f))
        val first = harness.grab.update(hand, null, fistHeld = true, nowSeconds = 0.0)
        assertEquals(GrabCatalog.portholeGlass.id, first.grabbedPartId)
        assertTrue(first.justGrabbed)

        // 手沿墙右移 10 cm、同时朝墙推进 30 cm：窗只该吃平面内那 10 cm
        val moved = hand.plus(Vec3(0.10f, 0f, -0.30f))
        harness.grab.update(moved, null, fistHeld = true, nowSeconds = 0.1)
        val record = registry.snapshot().single()
        assertEquals(0.10f, record.anchor.x, 1e-4f)
        assertEquals(0f, record.anchor.y, 1e-4f)
        assertNotNull("玻璃拖动不该把窗从墙上取下来", record.host)
    }

    @Test
    fun `悬浮窗摸不到玻璃`() {
        val registry = registryWithWindow(attached = false)
        val harness = Harness(registry)
        // 手压在窗心正前方 2 cm：吸附态下这是玻璃，悬浮态下只能是外边框
        val hand = centerM.plus(Vec3(0f, 0f, 0.02f))
        val step = harness.grab.update(hand, null, fistHeld = true, nowSeconds = 0.0)
        assertTrue("悬浮窗的玻璃不可抓（没有当前墙可沿），只能握外边框", !step.justGrabbed)
        assertNull("外边框是自锁定，0 s 还没抓住", step.grabbedPartId)
        // 自锁定要 3 s，此刻仍在计时
        assertEquals(0f, step.progress, 1e-4f)
    }

    @Test
    fun `外边框握满 3 秒后原位仍透视直到实际移动`() {
        val registry = registryWithWindow()
        val harness = Harness(registry)
        // 手搭在边框上（x 方向超出玻璃 5 cm）
        val hand = centerM.plus(Vec3(0.45f, 0f, 0f))
        harness.grab.update(hand, null, fistHeld = true, nowSeconds = 0.0)
        val charging = harness.grab.update(hand, null, fistHeld = true, nowSeconds = 1.5)
        assertNull("充能中还没抓住任何部位", charging.grabbedPartId)
        assertTrue("1.5 s 时进度应在一半附近：${charging.progress}", charging.progress in 0.4f..0.6f)
        assertTrue("只握住还没到 3 s 不许算抓住", !charging.justGrabbed)
        assertNotNull("3 s 之前不许把窗从墙上取下来", registry.snapshot().single().host)

        val grabbed = harness.grab.update(hand, null, fistHeld = true, nowSeconds = 3.05)
        assertEquals(GrabCatalog.porthole.id, grabbed.grabbedPartId)
        assertTrue(grabbed.justGrabbed)
        assertNotNull("原位抓住不关星空", registry.snapshot().single().host)
        harness.grab.update(hand + Vec3.UP * .01f, null, true, 3.1)
        assertNull("开始移动后才取下", registry.snapshot().single().host)
        assertNotNull("取下那一刻必须写一次位姿覆盖，窗不会跳位", harness.poseCenter)
    }

    @Test
    fun `松手时离墙 5 厘米自动吸附回墙上`() {
        val registry = registryWithWindow()
        val harness = Harness(registry)
        val hand = centerM.plus(Vec3(0.45f, 0f, 0f))
        harness.grab.update(hand, null, fistHeld = true, nowSeconds = 0.0)
        harness.grab.update(hand, null, fistHeld = true, nowSeconds = 3.05)
        // 拖到离墙 5 cm 的位置松手
        harness.grab.update(hand.plus(Vec3(0f, 0f, 0.05f)), null, fistHeld = true, nowSeconds = 3.1)
        val released = harness.grab.update(hand.plus(Vec3(0f, 0f, 0.05f)), null, fistHeld = false, nowSeconds = 3.2)
        assertTrue(released.justReleased)
        val record = registry.snapshot().single()
        assertNotNull("20 cm 内松手应当自动吸附", record.host)
        assertEquals(surface.planeId, record.host?.planeId)
        assertNull("吸附成功后不该再留空中坐标系", harness.grab.detachedFrames[record.id])
    }

    @Test
    fun `松手时离墙 50 厘米留在空中`() {
        val registry = registryWithWindow()
        val harness = Harness(registry)
        val hand = centerM.plus(Vec3(0.45f, 0f, 0f))
        harness.grab.update(hand, null, fistHeld = true, nowSeconds = 0.0)
        harness.grab.update(hand, null, fistHeld = true, nowSeconds = 3.05)
        val far = hand.plus(Vec3(0f, 0f, 0.50f))
        harness.grab.update(far, null, fistHeld = true, nowSeconds = 3.1)
        harness.grab.update(far, null, fistHeld = false, nowSeconds = 3.2)
        val record = registry.snapshot().single()
        assertFalse("离墙 50 cm 不该吸附", record.isAttachedToWall)
        val saved = com.spacetraveler.window.session.PortholeRegistryCodec.encode(listOf(record), registry.peekNextId())
        val restored = com.spacetraveler.window.session.PortholeRegistryCodec.decode(saved)!!.records.single()
        assertEquals(-2.5f, restored.host!!.spatialFrame!!.toWorld(restored.anchor).z, .001f)
        assertTrue("松手后要清掉位姿覆盖，让场景按空中坐标系重摆", harness.poseCleared)
    }

    @Test
    fun `悬浮窗松手后原地再抓仍是外边框`() {
        val registry = registryWithWindow()
        val harness = Harness(registry)
        val hand = centerM.plus(Vec3(0.45f, 0f, 0f))
        harness.grab.update(hand, null, fistHeld = true, nowSeconds = 0.0)
        harness.grab.update(hand, null, fistHeld = true, nowSeconds = 3.05)
        val far = hand.plus(Vec3(0f, 0f, 0.50f))
        harness.grab.update(far, null, fistHeld = true, nowSeconds = 3.1)
        harness.grab.update(far, null, fistHeld = false, nowSeconds = 3.2)
        // 再握一次：3 s 自锁定重新计时（GrabHold 的"松手即锁定"规则）
        val again = harness.grab.update(far, null, fistHeld = true, nowSeconds = 4.0)
        assertTrue("刚握上不该瞬间抓住（要重新计时 3 s）", !again.justGrabbed)
    }
}
