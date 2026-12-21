package com.spacetraveler.musicbox.grab

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 中心乐器抓握（设计 §8.6）的纯函数判据。
 *
 * 覆盖四件事：命中半径、跟手偏移、1.2 m 球面夹取、松手保持姿态。
 * 全部不需要模拟器 —— 这就是把"抓握该在哪"与"读写实体"拆开的收益。
 */
class InstrumentGrabTest {

    /** 召唤原点：舱内正前方 1.6 m、高 1.2 m（与 `summon` 的常量一致）。 */
    private val origin = Vec3(0f, 1.2f, -1.6f)

    @Test
    fun `掌心贴到核心球算抓住`() {
        val grab = InstrumentGrab()
        val step = grab.update(
            instrument = InstrumentGrab.Pose(origin),
            summonOriginM = origin,
            handM = origin + Vec3(0.10f, 0f, 0f),
            handQuat = null,
            fistHeld = true,
        )
        assertTrue("0.10 m 在 0.13 m 命中半径内，应当抓住", step.holding)
        assertTrue(step.started)
        assertEquals(origin.x, step.centerM!!.x, 1e-4f)
    }

    @Test
    fun `掌心在命中半径外不抓`() {
        val grab = InstrumentGrab()
        val step = grab.update(
            instrument = InstrumentGrab.Pose(origin),
            summonOriginM = origin,
            handM = origin + Vec3(0.14f, 0f, 0f),
            handQuat = null,
            fistHeld = true,
        )
        assertFalse("0.14 m 超出 0.13 m 命中半径", step.holding)
        assertNull(step.centerM)
    }

    @Test
    fun `不握拳永远不抓`() {
        val grab = InstrumentGrab()
        val step = grab.update(
            instrument = InstrumentGrab.Pose(origin),
            summonOriginM = origin,
            handM = origin,
            handQuat = null,
            fistHeld = false,
        )
        assertFalse(step.holding)
        assertFalse(grab.isHolding)
    }

    @Test
    fun `抓住后整机跟手走且偏移不变`() {
        val grab = InstrumentGrab()
        val pickHand = origin + Vec3(0.05f, 0.02f, 0.03f)
        grab.update(InstrumentGrab.Pose(origin), origin, pickHand, null, fistHeld = true)
        val moved = pickHand + Vec3(0.30f, 0.10f, -0.20f)
        val step = grab.update(
            instrument = InstrumentGrab.Pose(origin),
            summonOriginM = origin,
            handM = moved,
            handQuat = null,
            fistHeld = true,
        )
        assertTrue(step.holding)
        // 偏移 = 原点 − 掌心，所以整机跟着掌心平移同样的向量
        assertEquals(0.30f, step.centerM!!.x - origin.x, 1e-4f)
        assertEquals(0.10f, step.centerM!!.y - origin.y, 1e-4f)
        assertEquals(-0.20f, step.centerM!!.z - origin.z, 1e-4f)
    }

    @Test
    fun `位移超过 1_2 米被球面夹住`() {
        val grab = InstrumentGrab()
        val pickHand = origin
        grab.update(InstrumentGrab.Pose(origin), origin, pickHand, null, fistHeld = true)
        // 手往前伸 3 m：整机只许走 1.2 m
        val step = grab.update(
            instrument = InstrumentGrab.Pose(origin),
            summonOriginM = origin,
            handM = origin + Vec3(0f, 0f, -3f),
            handQuat = null,
            fistHeld = true,
        )
        val center = step.centerM!!
        assertEquals(1.2f, center.distanceTo(origin), 1e-3f)
        // 方向没被改（不是逐轴夹）
        assertEquals(-1.2f, center.z - origin.z, 1e-3f)
        assertEquals(0f, center.x - origin.x, 1e-4f)
    }

    @Test
    fun `斜向超限时沿径向停住`() {
        val clamped = InstrumentGrab.clampToOrigin(
            targetM = Vec3(1f, 0f, 1f),
            originM = Vec3.ZERO,
            maxM = 1f,
        )
        assertEquals(1f, clamped.length(), 1e-4f)
        // 两个分量等长（径向），而不是某一轴先触顶
        assertEquals(clamped.x, clamped.z, 1e-5f)
    }

    @Test
    fun `松手后保持位置与旋转`() {
        val grab = InstrumentGrab()
        val pickHand = origin
        grab.update(InstrumentGrab.Pose(origin), origin, pickHand, null, fistHeld = true)
        val dragged = origin + Vec3(0.25f, 0f, 0f)
        grab.update(
            instrument = InstrumentGrab.Pose(origin),
            summonOriginM = origin,
            handM = dragged,
            handQuat = null,
            fistHeld = true,
        )
        val release = grab.update(
            instrument = InstrumentGrab.Pose(origin),
            summonOriginM = origin,
            handM = dragged,
            handQuat = null,
            fistHeld = false,
        )
        assertFalse(release.holding)
        assertFalse(grab.isHolding)
        // 下一帧（没握拳）不再给位置：整机停在松手处，不会弹回原点
        val idle = grab.update(
            instrument = InstrumentGrab.Pose(dragged),
            summonOriginM = origin,
            handM = null,
            handQuat = null,
            fistHeld = false,
        )
        assertNull(idle.centerM)
    }

    @Test
    fun `手腕转 90 度时乐器姿态按 1 度量化跟转`() {
        val grab = InstrumentGrab()
        val startHand = FlightQuat.IDENTITY
        grab.update(InstrumentGrab.Pose(origin), origin, origin, startHand, fistHeld = true)
        val turnedHand = yawQuat(PI.toFloat() / 2f)
        val step = grab.update(
            instrument = InstrumentGrab.Pose(origin),
            summonOriginM = origin,
            handM = origin,
            handQuat = turnedHand,
            fistHeld = true,
        )
        val rotation = step.rotation
        assertNotNull("有手腕姿态时必须给旋转", rotation)
        // 量化步长 1°，90° 恰好落在格点上
        val rotated = rotation!!.rotate(Vec3(1f, 0f, 0f))
        assertEquals(0f, rotated.x, 1e-3f)
        assertEquals(-1f, rotated.z, 1e-3f)
    }

    @Test
    fun `没有手腕姿态时只平移不旋转`() {
        val grab = InstrumentGrab()
        grab.update(InstrumentGrab.Pose(origin), origin, origin, null, fistHeld = true)
        val step = grab.update(
            instrument = InstrumentGrab.Pose(origin),
            summonOriginM = origin,
            handM = origin + Vec3(0.05f, 0f, 0f),
            handQuat = null,
            fistHeld = true,
        )
        assertTrue(step.holding)
        assertNull("没有手腕数据时不能凭空造旋转", step.rotation)
    }

    /** 绕 +Y 转 [radians] 的四元数（右手定则）。 */
    private fun yawQuat(radians: Float): FlightQuat =
        FlightQuat(0f, sin(radians * 0.5f), 0f, cos(radians * 0.5f)).normalized()
}
