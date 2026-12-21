package com.spacetraveler.tablet

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.telescope.TelescopeInstallPlacement
import com.spacetraveler.telescope.TelescopeInstallation
import com.spacetraveler.telescope.TelescopeMountScale
import com.spacetraveler.telescope.TelescopeStandPort
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.SurfaceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 望远镜支架自锁定抓握的**整段行为**用例（用户 2026-12-07 R5.3）。
 *
 * 与 `TelescopeRelocationTest`（纯几何）分工：这里跑 3 s 状态机 + 预览 + 松手提交，
 * 断言的是"握住支架 / 拖 / 松手之后，安装数据发生了什么"。桩件只实现
 * [TelescopeStandPort] 的三条契约，不碰平台 ECS。
 */
class CabinTelescopeGrabTest {

    private val mountScale = TelescopeMountScale.forEyeHeight(1.6)

    private val frontFrame =
        PlaneFrame(
            originM = Vec3(0f, 0f, -3f),
            rightAxis = Vec3(1f, 0f, 0f),
            upAxis = Vec3(0f, 1f, 0f),
            normalAxis = Vec3(0f, 0f, 1f),
            halfWidthM = 2f,
            halfHeightM = 1.5f,
        )

    private val frontSurface = HostSurface(SurfaceKind.FRONT, frontFrame, HostPlane(PlaneId(1L), 2f, 1.5f))

    /** 首次安装结果（前墙正中）：测试里的"原位"。 */
    private val original: TelescopeInstallation =
        TelescopeInstallPlacement.solve(
            wallAnchorM = DoubleVec3(0.0, 0.0, -3.0),
            wallNormalIntoRoom = DoubleVec3(0.0, 0.0, 1.0),
            mountScale = mountScale,
        )

    /** 桩：只记预览 / 提交，不动 ECS。 */
    private class FakeStand(
        initial: TelescopeInstallation,
        private val scaleValue: TelescopeMountScale,
    ) : TelescopeStandPort {
        override var installation: TelescopeInstallation = initial
        override val mountScale: TelescopeMountScale = scaleValue
        var previewDelta: DoubleVec3? = null
        var previewCount: Int = 0
        var clearCount: Int = 0
        var committed: TelescopeInstallation? = null

        override fun previewOffset(deltaM: DoubleVec3) {
            previewDelta = deltaM
            previewCount += 1
        }

        override fun clearPreview() {
            clearCount += 1
            previewDelta = null
        }

        override fun commitRelocation(newInstallation: TelescopeInstallation): Boolean {
            committed = newInstallation
            installation = newInstallation
            return true
        }
    }

    /** 掌心贴在支架下半段（底座上方 0.2 m、轴心偏 0.05 m）。 */
    private fun handAtStand(offset: Vec3 = Vec3.ZERO): Vec3 =
        Vec3(
            (original.assemblyPositionM.x + 0.05).toFloat() + offset.x,
            (original.assemblyPositionM.y + 0.2).toFloat() + offset.y,
            original.assemblyPositionM.z.toFloat() + offset.z,
        )

    private fun harness(): Pair<FakeStand, CabinTelescopeGrab> {
        val stand = FakeStand(original, mountScale)
        val grab =
            CabinTelescopeGrab(
                port = { stand },
                surfaces = { listOf(frontSurface) },
                avoidPolygons = { emptyList() },
            )
        return stand to grab
    }

    @Test
    fun `握不满 3 秒不搬动`() {
        val (stand, grab) = harness()
        grab.update(handAtStand(), fistHeld = true, nowSeconds = 0.0)
        val charging = grab.update(handAtStand(), fistHeld = true, nowSeconds = 1.5)
        assertFalse("3 s 之前不许抓住整机", charging.grabbed)
        assertEquals(2, grab.charge?.secondsLeft)
        assertTrue(requireNotNull(grab.activeShell()).touches(handAtStand()))
        grab.cancel()
        assertNull(grab.charge)
        assertNull(grab.activeShell())
        assertTrue("1.5 s 时进度应在一半附近：${charging.progress}", charging.progress in 0.4f..0.6f)
        assertEquals("充能期间不该写任何预览位姿", 0, stand.previewCount)
        assertNull(stand.committed)
    }

    @Test
    fun `握满 3 秒后拖动只写预览偏移`() {
        val (stand, grab) = harness()
        grab.update(handAtStand(), fistHeld = true, nowSeconds = 0.0)
        val grabbed = grab.update(handAtStand(), fistHeld = true, nowSeconds = 3.05)
        assertTrue(grabbed.justGrabbed)
        assertEquals(0f, stand.previewDelta!!.x.toFloat(), 1e-4f)

        // 手沿墙右移 30 cm
        grab.update(handAtStand(Vec3(0.30f, 0f, 0f)), fistHeld = true, nowSeconds = 3.1)
        val delta = stand.previewDelta!!
        assertEquals("预览应跟手 0.30 m", 0.30, delta.x, 1e-3)
        assertEquals(0.0, delta.z, 1e-3)
        assertNull("拖动期间不许提交（重建窗内宇宙是松手才做的事）", stand.committed)
        assertEquals("拖动期间安装数据保持不变", 0.0, stand.installation.assemblyPositionM.x, 1e-6)
    }

    @Test
    fun `松手在墙前落墙并提交新安装`() {
        val stand = FakeStand(original, mountScale)
        var relocated: TelescopeInstallation? = null
        val grabWithCallback =
            CabinTelescopeGrab(
                port = { stand },
                surfaces = { listOf(frontSurface) },
                avoidPolygons = { emptyList() },
                onRelocated = { relocated = it },
            )
        grabWithCallback.update(handAtStand(), fistHeld = true, nowSeconds = 0.0)
        grabWithCallback.update(handAtStand(), fistHeld = true, nowSeconds = 3.05)
        grabWithCallback.update(handAtStand(Vec3(0.30f, 0f, 0f)), fistHeld = true, nowSeconds = 3.1)
        val released =
            grabWithCallback.update(handAtStand(Vec3(0.30f, 0f, 0f)), fistHeld = false, nowSeconds = 3.2)
        assertTrue(released.justReleased)
        assertEquals(true, released.settled)
        assertNotNull("松手应当提交一次重解结果", stand.committed)
        assertEquals("落墙后锚点跟手 0.30 m", 0.30, stand.committed!!.assemblyPositionM.x, 1e-3)
        assertNotNull("组合根要收到通知才能重算挖孔", relocated)
        assertEquals(0, stand.clearCount)
    }

    @Test
    fun `松手搬离墙面时写回原位`() {
        val (stand, grab) = harness()
        grab.update(handAtStand(), fistHeld = true, nowSeconds = 0.0)
        grab.update(handAtStand(), fistHeld = true, nowSeconds = 3.05)
        // 往房间里拖 2 m：离前墙 2.0 m，超出 0.60 m 落墙带
        grab.update(handAtStand(Vec3(0f, 0f, 2.0f)), fistHeld = true, nowSeconds = 3.1)
        val released = grab.update(handAtStand(Vec3(0f, 0f, 2.0f)), fistHeld = false, nowSeconds = 3.2)
        assertTrue(released.justReleased)
        assertEquals(false, released.settled)
        assertNull("解不出墙面就不许提交", stand.committed)
        assertTrue("必须把整机写回原位", stand.clearCount > 0)
        assertEquals("原安装数据不许被改", 0.0, stand.installation.assemblyPositionM.x, 1e-6)
    }

    @Test
    fun `握在镜筒高度不会被支架自锁定抢走`() {
        val (stand, grab) = harness()
        // 镜筒在俯仰轴 1.455·s 附近：这个高度应当是即时握筒，不是搬整机
        val tubeHeight =
            Vec3(
                original.assemblyPositionM.x.toFloat(),
                (original.assemblyPositionM.y + 1.455 * mountScale.scale).toFloat(),
                original.assemblyPositionM.z.toFloat(),
            )
        val step = grab.update(tubeHeight, fistHeld = true, nowSeconds = 0.0)
        assertFalse(step.grabbed)
        assertEquals(0f, step.progress, 1e-4f)
        assertFalse("没贴到支架就不该 busy（否则握筒会被压掉）", grab.isBusy())
        assertEquals(0, stand.previewCount)
    }
}
