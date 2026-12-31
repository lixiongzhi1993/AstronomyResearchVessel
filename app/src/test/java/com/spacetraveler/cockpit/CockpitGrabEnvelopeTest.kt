package com.spacetraveler.cockpit

import com.spacetraveler.interaction.GRAB_HAND_RADIUS_M
import com.spacetraveler.interaction.GRAB_SHELL_SLACK_M
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 座舱三件套**可抓握近似壳**的 JVM 锁（`docs/design/grab-interaction.md` §2.1，R6）。
 *
 * 锁三件事：
 *
 * 1. **形状对得上**：杆是胶囊、底座与仪表台是长方体，尺寸能对到 `cockpit/SOURCE.md` 实测；
 * 2. **旧球判据的两种错都被修正**：宽件的两端现在抓得到（仪表台）、细杆周围的空气不再算贴住；
 * 3. **跟着根走**：三件套被 hud-4 搬到别处、或被自锁定抓握"跟手腕转"转过之后，
 *    壳必须跟着平移与旋转（否则抓握区留在旧位置 / 旧朝向）；
 *
 * 真机手感（1 cm 外扩够不够）不在这里判，档位写 `模拟器已验证`（JVM）。
 */
class CockpitGrabEnvelopeTest {

    private val origin = Vec3(0f, 0f, 0f)

    @Test fun hintAnchorsAreOnTheCurrentArticulatedGripShellsAfterBaseRotation() {
        val base = Vec3(-.31f, .86f, -1.04f)
        val rotation = FlightQuat.fromAxisAngle(Vec3.UP, .74f)
        for (amount in listOf(-1f, 0f, 1f)) {
            val motion = LeverShellMotion(.07f * amount, Vec3(0f, .086f, 0f),
                FlightQuat.fromLocalEuler(0f, amount * .21f, -amount * .21f))
            for (throttle in listOf(true, false)) {
                val id = if (throttle) GrabCatalog.throttleLever.id else GrabCatalog.joystickLever.id
                val grip = CockpitGrabEnvelope.gripLocalM(throttle, motion)
                if (throttle) assertTrue(grip.x > 0f)
                val center = base + rotation.rotate(grip)
                val expected = CockpitGrabEnvelope.shellsOf(id, base, rotation, motion)
                    .filterIsInstance<GrabShell.Box>().last().centerM
                assertTrue(expected.distanceTo(center) < 1e-5f)
            }
        }
    }

    /**
     * 仪表台装配根的**静止姿态**：`CockpitLayout.CONSOLE_YAW_RADIANS`（−90°）。
     *
     * 表里登记的是装配根**局部**壳，世界朝向由根姿态给；仪表台建立时就转了 −90°，
     * 所以它的用例必须传这个姿态，否则测的是一台"没转过"的仪表台。
     */
    private val consoleRest = FlightQuat.fromAxisAngle(Vec3.UP, CockpitLayout.CONSOLE_YAW_RADIANS.toFloat())

    /** 手球表面贴到壳的距离上限（米）：手半径 + 物体侧外扩。 */
    private val reachM = GRAB_HAND_RADIUS_M + GRAB_SHELL_SLACK_M

    @Test
    fun `每件部位都有且只有一种形状_杆按实物分段_底座与仪表台是长方体`() {
        // 杆身按实物登记多段壳（BUG-0331）：摇杆 = 轴杆胶囊 + 握把盒，推杆 = 两条握把盒
        val joystickLever = CockpitGrabEnvelope.shellsOf(GrabCatalog.joystickLever.id, origin)
        assertEquals("摇杆 = 轴杆 + 握把", 2, joystickLever.size)
        assertTrue("摇杆轴杆是胶囊", joystickLever[0] is GrabShell.Capsule)
        assertTrue("摇杆握把是长方体", joystickLever[1] is GrabShell.Box)

        val throttleLever = CockpitGrabEnvelope.shellsOf(GrabCatalog.throttleLever.id, origin)
        assertEquals("推杆有两条并排握把", 2, throttleLever.size)
        assertTrue("推杆握把是长方体", throttleLever.all { it is GrabShell.Box })
        for (id in listOf(GrabCatalog.joystick.id, GrabCatalog.throttle.id, GrabCatalog.console.id)) {
            val shells = CockpitGrabEnvelope.shellsOf(id, origin)
            assertEquals("$id 应是单壳", 1, shells.size)
            assertTrue("$id 应为长方体（有明确长宽厚）", shells.single() is GrabShell.Box)
        }
        assertTrue("未登记的部位返回空表", CockpitGrabEnvelope.shellsOf("nope", origin).isEmpty())
        assertNull("未登记的部位没有包络", CockpitGrabEnvelope.envelopeHalfExtentsM("nope"))
    }

    @Test
    fun `仪表台两端抓得到_旧球判据抓不到`() {
        val shells = CockpitGrabEnvelope.shellsOf(GrabCatalog.console.id, origin, consoleRest)
        val envelope = requireNotNull(CockpitGrabEnvelope.envelopeHalfExtentsM(GrabCatalog.console.id))
        // 包络是**装配根局部**：x = 模型宽 0.552（缩放后 0.403 的一半）、
        // z = 模型长 1.000（缩放后 0.730 的一半）。−90° 后长边落到世界 X 上。
        assertEquals("仪表台局部半宽（米）", 0.2014f, envelope.x, 1e-3f)
        assertEquals("仪表台局部高的一半（米）", 0.1167f, envelope.y, 1e-3f)
        assertEquals("仪表台局部半长（米）", 0.3648f, envelope.z, 1e-3f)

        // 玩家手放在台面右端前方（世界 X 离中心 0.35 m，仍在半宽 0.365 之内）
        val handAtEndM = Vec3(0.35f, 0.1167f, 0f)
        assertTrue("壳判据：台面端点抓得到", shells.any { it.touches(handAtEndM) })

        // 旧判据：以抓握点 (0, 0.17, 0) 为心、半径 0.26 + 手半径 0.055 = 0.315 m
        val legacySphere = GrabShell.Sphere(centerM = Vec3(0f, 0.17f, 0f), radiusM = 0.26f)
        assertFalse(
            "旧球判据：两端 0.23 m 完全抓不到（这就是要改的原因）",
            legacySphere.touches(handAtEndM),
        )

        // 壳也不是无边界：离台面 20 cm 的空气不抓
        assertFalse("超出壳 + 手半径 20 cm 不抓", shells.any { it.touches(Vec3(0.35f, 0.1167f + reachM + 0.20f, 0f)) })
    }

    @Test
    fun `推杆底座前角抓得到_旧球判据差五厘米`() {
        val shells = CockpitGrabEnvelope.shellsOf(GrabCatalog.throttle.id, origin)
        // 底座 0.327 × 0.268 m ⇒ 前角在 (±0.1635, y, ±0.134)
        val cornerM = Vec3(0.1635f, 0.055f, 0.134f)
        assertTrue("壳判据：底座前角抓得到", shells.any { it.touches(cornerM) })

        val legacySphere = GrabShell.Sphere(centerM = Vec3(0f, 0.04f, 0f), radiusM = 0.10f)
        assertFalse(
            "旧球判据：前角离抓握点 0.21 m > 可及 0.155 m",
            legacySphere.touches(cornerM),
        )
    }

    @Test
    fun `杆身周围的空气不再算贴住_旧球判据会抓`() {
        val shells = CockpitGrabEnvelope.shellsOf(GrabCatalog.joystickLever.id, origin)
        // 杆身中段旁边 10 cm：手没碰到杆
        val handInAirM = Vec3(0.10f, 0.18f, 0f)
        assertFalse("胶囊判据：10 cm 外没贴到就不抓", shells.any { it.touches(handInAirM) })
        val legacySphere = GrabShell.Sphere(centerM = Vec3(0f, 0.19f, 0f), radiusM = 0.06f)
        assertTrue("旧球判据：杆周围一圈空气都算贴住", legacySphere.touches(handInAirM))

        assertTrue("贴到杆表面（差 4 cm）应该抓得到", shells.any { it.touches(Vec3(0.07f, 0.18f, 0f)) })
    }

    @Test
    fun `底座面上只命中底座壳_即时抓握不再向下溢出`() {
        // 用户 2026-12-09 第 4 条：即时抓握（杆 / 握把）范围向下溢出到甲板，
        // 而 `GrabPartPriority` 让即时**无条件**压过自锁定 ⇒ 底座只剩一条窄边能抓。
        // 判据：底座面上任一点必须**不进**即时壳、且**进**底座壳（两条同时成立才算修好）。
        val joystickBase = CockpitGrabEnvelope.shellsOf(GrabCatalog.joystick.id, origin)
        val joystickLever = CockpitGrabEnvelope.shellsOf(GrabCatalog.joystickLever.id, origin)
        val joystickProbes =
            listOf(
                // 壳座外缘（资产 STICK_HOUSING_RADIUS_M = 0.062，顶面 0.050）
                Vec3(0.062f, 0.040f, 0f),
                Vec3(0.055f, 0.050f, 0f),
                // 底板边角与底板上表面
                Vec3(0.09f, 0.020f, 0.08f),
                Vec3(0f, 0.008f, 0.098f),
            )
        for (probe in joystickProbes) {
            assertFalse("摇杆底座面 $probe 不得被即时杆壳抢走", joystickLever.any { it.touches(probe) })
            assertTrue("摇杆底座面 $probe 必须落在底座壳里", joystickBase.any { it.touches(probe) })
        }

        val throttleBase = CockpitGrabEnvelope.shellsOf(GrabCatalog.throttle.id, origin)
        val throttleLever = CockpitGrabEnvelope.shellsOf(GrabCatalog.throttleLever.id, origin)
        val throttleProbes =
            listOf(
                // 甲板中段 / 槽内（槽心 ±0.062、槽底 0.026）/ 前后端
                Vec3(0.120f, 0.046f, 0f),
                Vec3(0.062f, 0.046f, 0f),
                Vec3(-0.062f, 0.030f, 0f),
                Vec3(0f, 0.046f, 0.120f),
                Vec3(0f, 0.046f, -0.120f),
            )
        for (probe in throttleProbes) {
            assertFalse("推杆甲板面 $probe 不得被即时握把壳抢走", throttleLever.any { it.touches(probe) })
            assertTrue("推杆甲板面 $probe 必须落在底座壳里", throttleBase.any { it.touches(probe) })
        }

        // 抬高的只是"甲板那一层"：握把本体、杆身中段、顶上横梁必须仍然是即时抓握
        assertTrue("摇杆握把仍是即时抓握", joystickLever.any { it.touches(Vec3(0f, 0.236f, 0f)) })
        assertTrue("摇杆杆身上段仍是即时抓握", joystickLever.any { it.touches(Vec3(0.02f, 0.190f, 0f)) })
        assertTrue("推杆握把中部仍是即时抓握", throttleLever.any { it.touches(Vec3(0.062f, 0.117f, 0f)) })
        assertTrue("推杆横梁中部仍是即时抓握", throttleLever.any { it.touches(Vec3(0f, 0.190f, 0f)) })
    }

    @Test
    fun `壳高度不越出资产整体包络`() {
        // 摇杆整体 0.290 m、推杆整体 0.200 m：最高壳的顶面不能超过。
        // 用"垂直探针"量顶面：把手的球心从高往低扫，第一次贴住的位置减掉手半径 + 外扩，
        // 就是壳的顶面（斜对角会多算 sqrt(dx²+dy²)，所以探针 x 取该壳的轴线）
        fun topOf(partId: String, xM: Float): Float {
            var probe = 0.40f
            while (probe > 0f) {
                val hand = Vec3(xM, probe, 0f)
                if (CockpitGrabEnvelope.shellsOf(partId, origin).any { it.touches(hand) }) {
                    return probe - reachM
                }
                probe -= 0.0005f
            }
            return 0f
        }

        // 摇杆握把顶面 0.274（资产包络 0.290 是顶帽，不抓）
        val joystickTop = topOf(GrabCatalog.joystickLever.id, 0f)
        assertEquals("摇杆握把顶端 = 0.274 m", 0.274f, joystickTop, 5e-3f)
        assertTrue("绝不能越过资产整体高度 0.290 m", joystickTop < 0.290f)

        // 推杆握把（含喉箍）顶面 0.176，探针站在右侧握把轴线上
        val throttleTop = topOf(GrabCatalog.throttleLever.id, 0.062f)
        assertEquals("推杆握把顶端 = 0.176 m", 0.176f, throttleTop, 5e-3f)
        assertTrue("绝不能越过资产整体高度 0.200 m", throttleTop < 0.200f)

        // 底座盒不越过整体包络（宽 / 深取实测整体值的一半）
        val joystickBase = CockpitGrabEnvelope.shellsOf(GrabCatalog.joystick.id, origin).filterIsInstance<GrabShell.Box>().single()
        assertEquals(0.102f, joystickBase.halfExtentsM.x, 1e-4f)
        assertEquals(0.098f, joystickBase.halfExtentsM.z, 1e-4f)

        val throttleBase = CockpitGrabEnvelope.shellsOf(GrabCatalog.throttle.id, origin).filterIsInstance<GrabShell.Box>().single()
        assertEquals(0.1635f, throttleBase.halfExtentsM.x, 1e-4f)
        assertEquals(0.134f, throttleBase.halfExtentsM.z, 1e-4f)
    }

    @Test
    fun `掌心在仪表台与底座的实体内部也算贴住`() {
        // 可抓握区 = 实体 ∪ 外扩 1 cm（2026-12-08 复核口径）：长方体内部距离恒为 0。
        // 玩家探身把掌心压进台面 / 底座内部，不能因为"只在表面外一层壳"而漏判。
        val console = CockpitGrabEnvelope.shellsOf(GrabCatalog.console.id, origin, consoleRest)
        val insideConsole = Vec3(0f, CockpitLayout.CONSOLE_LIFT_M, 0f)
        assertEquals("仪表台体内距离 0", 0f, console.minOf { it.gapM(insideConsole) }, 1e-4f)
        assertTrue("仪表台体内算贴住", console.any { it.touches(insideConsole) })

        val joystickBase = CockpitGrabEnvelope.shellsOf(GrabCatalog.joystick.id, origin)
        assertTrue("摇杆底座体内算贴住", joystickBase.any { it.touches(Vec3(0f, 0.060f, 0f)) })

        val lever = CockpitGrabEnvelope.shellsOf(GrabCatalog.joystickLever.id, origin)
        assertTrue("杆身胶囊轴内算贴住", lever.any { it.touches(Vec3(0f, 0.190f, 0f)) })
    }

    @Test
    fun `三件套被搬走后壳跟着走`() {
        val moved = Vec3(0.01f, 0.95f, 0.14f)
        for (id in GrabCatalog.all.map { it.id }) {
            val before = CockpitGrabEnvelope.shellsOf(id, origin)
            val after = CockpitGrabEnvelope.shellsOf(id, moved)
            assertEquals("$id 壳数量不变", before.size, after.size)
            for ((index, shell) in after.withIndex()) {
                val center = centerOf(shell)
                val expected = centerOf(before[index]) + moved
                assertEquals("$id 壳心随根平移 x", expected.x, center.x, 1e-5f)
                assertEquals("$id 壳心随根平移 y", expected.y, center.y, 1e-5f)
                assertEquals("$id 壳心随根平移 z", expected.z, center.z, 1e-5f)
            }
        }
    }

    @Test
    fun `根转过之后壳跟着转_旧朝向不再命中`() {
        val atRest = CockpitGrabEnvelope.shellsOf(GrabCatalog.console.id, origin, consoleRest)
        // 静止时（−90°）长边在世界 X 上：世界 X 0.50 m 处贴得住
        assertTrue("静止：长边沿世界 X", atRest.any { it.touches(Vec3(0.35f, 0.1167f, 0f)) })

        // 抓着它再绕 Y 转 +90°（自锁定抓握的"跟手腕转"）：长边从世界 X 转到世界 Z
        val turned = FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(90.0).toFloat()) * consoleRest
        val afterTurn = CockpitGrabEnvelope.shellsOf(GrabCatalog.console.id, origin, turned)
        assertFalse(
            "转过 90° 后世界 X 0.50 m 已在台面外（壳必须跟着转，只平移会让这里继续命中）",
            afterTurn.any { it.touches(Vec3(0.35f, 0.1167f, 0f)) },
        )
        assertTrue("转过 90° 后长边在世界 Z 上", afterTurn.any { it.touches(Vec3(0f, 0.1167f, 0.35f)) })
    }

    @Test
    fun `仪表台包络给调试射线用的半径盖住两端`() {
        val envelope = CockpitGrabEnvelope.envelopeHalfExtentsM(GrabCatalog.console.id)
        assertNotNull("仪表台应有包络", envelope)
        val radius = requireNotNull(envelope).length()
        assertTrue("外接半径（$radius m）必须盖住半宽 0.365 m", radius > 0.365f)
        assertTrue("外接半径不必超过对角 + 余量", radius < 0.47f)
    }

    /** 壳的参考点：球 / 盒取中心，胶囊取线段中点（三处平移量相同，比较它们等价）。 */
    private fun centerOf(shell: GrabShell): Vec3 =
        when (shell) {
            is GrabShell.Sphere -> shell.centerM
            is GrabShell.Box -> shell.centerM
            is GrabShell.Capsule -> (shell.aM + shell.bM) * 0.5f
            is GrabShell.Cylinder -> shell.centerM
            is GrabShell.Compound -> centerOf(shell.shells.first())
        }
}