package com.spacetraveler.tablet

import com.pico.spatial.core.math.Quat
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabHold
import com.spacetraveler.math.Vec3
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
        val grab =
            CabinPortholeGrab(
                records = { registry.snapshot() },
                surfaces = { listOf(HOST) },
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
    fun `外边框握满 3 秒才取下`() {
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
        assertNull("3 s 到了，窗应当已被取下", registry.snapshot().single().host)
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
        assertNull("离墙 50 cm 不该吸附", record.host)
        assertNotNull("悬浮窗必须留下空中坐标系，否则重建后会跳回默认墙", harness.grab.detachedFrames[record.id])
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
