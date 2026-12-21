package com.spacetraveler.tablet

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * 平板本体"即时抓握"的纯函数锁（用户 2026-12-07 抓握规范）。
 *
 * 只测判据与位移算法：抓住条件（握拳 + 手与板面几何重叠）、跟手保持偏移、
 * 松手即放、朝向退化不抓。实体读写属于组合根，不在 JVM 里表达。
 */
class TabletGrabTest {

    /** 默认位姿：板心在 (0, 1.2, −0.8)，正面朝 +Z（玩家在 +Z 一侧）。 */
    private val plate =
        TabletGrab.Pose(
            positionM = Vec3(0f, 1.2f, -0.8f),
            facing = Vec3(0f, 0f, 1f),
        )

    /** 贴着板面外侧一个手掌厚度的手位姿（z 方向偏 4 cm）。 */
    private val handOnPlate = Vec3(0f, 1.2f, -0.76f)

    @Test
    fun `握拳贴到板上当帧抓住`() {
        val grab = TabletGrab()
        val step = grab.update(plate, handOnPlate, fistHeld = true)
        assertTrue("当帧就该抓住（即时抓握不是 3 s 自锁定）", step.holding)
        assertTrue(step.started)
        // 抓住那一帧不移动：位置仍是板心，否则玩家会看到平板"跳"到手上
        assertEquals(plate.positionM, step.positionM)
        assertTrue(grab.isHolding)
    }

    @Test
    fun `没握拳时贴到板上也不抓`() {
        val grab = TabletGrab()
        val step = grab.update(plate, handOnPlate, fistHeld = false)
        assertFalse(step.holding)
        assertNull(step.positionM)
        assertFalse(grab.isHolding)
    }

    @Test
    fun `抓住后平板按手的位移跟手`() {
        val grab = TabletGrab()
        grab.update(plate, handOnPlate, fistHeld = true)
        val moved = handOnPlate + Vec3(0.1f, 0.05f, 0f)
        val step = grab.update(plate, moved, fistHeld = true)
        assertTrue(step.holding)
        assertFalse("跟手不是新抓住", step.started)
        val expected = plate.positionM + Vec3(0.1f, 0.05f, 0f)
        val actual = requireNotNull(step.positionM) { "跟手那一帧必须给出位置" }
        assertEquals(expected.x, actual.x, 1e-6f)
        assertEquals(expected.y, actual.y, 1e-6f)
        assertEquals(expected.z, actual.z, 1e-6f)
    }

    @Test
    fun `松拳立刻放开并停在当前位置`() {
        val grab = TabletGrab()
        grab.update(plate, handOnPlate, fistHeld = true)
        val last = handOnPlate + Vec3(0.2f, 0f, 0f)
        grab.update(plate, last, fistHeld = true)
        val step = grab.update(plate, last, fistHeld = false)
        assertFalse(step.holding)
        assertNull("松手不写位置：平板留在它被放开的地方", step.positionM)
        assertFalse(grab.isHolding)
    }

    @Test
    fun `手离板太远不算重叠`() {
        val grab = TabletGrab()
        // 沿法线 20 cm：板厚 6 mm + 手半径 55 mm 远小于它
        val far = Vec3(0f, 1.2f, -0.6f)
        assertFalse(grab.overlaps(plate, far))
        assertFalse(grab.update(plate, far, fistHeld = true).holding)
    }

    @Test
    fun `手在板面外侧一个手半径之内算重叠`() {
        val grab = TabletGrab()
        // 有效可达 = 手半径 5.5 cm + 物体侧外扩 1 cm = 6.5 cm（距板面，不含板厚 6 mm）
        assertTrue("z 偏 4 cm（真机贴板抓握的实际距离）", grab.overlaps(plate, Vec3(0f, 1.2f, -0.76f)))
        assertTrue("z 偏 6.5 cm（腕关节在掌心后方的距离）", grab.overlaps(plate, Vec3(0f, 1.2f, -0.735f)))
        assertTrue("z 偏 7 cm 仍在可达内", grab.overlaps(plate, Vec3(0f, 1.2f, -0.73f)))
        assertFalse("z 偏 7.5 cm 就超出", grab.overlaps(plate, Vec3(0f, 1.2f, -0.725f)))
    }

    // ─────────── 2026-12-08：薄 OBB 整体外扩 1 cm（§2.1，正反两面 + 四边） ───────────
    //
    // 这一组锁的正是用户原话的缺陷形态："平板电脑前面一片区域（背面无法抓握）"。
    // 板心 (0, 1.2, −0.8)、正面朝 +Z，厚 12 mm ⇒ 背板在 z = −0.806、正面在 z = −0.794。

    @Test
    fun `掌心在板体内部也算贴住_内部不是空腔`() {
        // 用户 2026-12-08 复核：可抓握区 = 模型实体 ∪ 外扩 1 cm，板体内部同样算。
        // 板厚 12 mm（半厚 6 mm）；若实现成"表面外 1 cm 的薄壳"，
        // 掌心落在板心会读到 6 mm 的正距离，与"手贴在表面"完全不同。
        val grab = TabletGrab()
        assertEquals("板心（实体内部）距离 0", 0f, grab.surfaceGapM(plate, plate.positionM), 1e-6f)
        val step = grab.update(plate, handM = plate.positionM, fistHeld = true)
        assertTrue("掌心在板体内当帧抓住", step.started)
        assertTrue(grab.isHolding)
    }

    @Test
    fun `薄盒：手从背面贴上来也能抓`() {
        val grab = TabletGrab()
        // 背板外 3 cm（z = −0.836）
        val behind = Vec3(0f, 1.2f, -0.836f)
        assertTrue("背面必须能抓（旧实现只认正面那一片）", grab.overlaps(plate, behind))
        assertTrue(grab.update(plate, behind, fistHeld = true).holding)
    }

    @Test
    fun `薄盒：手贴住左侧边也能抓`() {
        val grab = TabletGrab()
        // 左边沿在 x = −0.312，手球心再往左 4 cm
        val leftSide = Vec3(-0.352f, 1.2f, -0.8f)
        assertTrue("四边必须能抓", grab.overlaps(plate, leftSide))
    }

    @Test
    fun `薄盒：贴近但不重叠的距离读数与空气抓分界`() {
        val grab = TabletGrab()
        // 板心在 z = −0.8，正面外 2 cm ⇒ 手 z = −0.78，距板面 0.02 − 半厚 0.006 = 0.014 m
        val near = Vec3(0f, 1.2f, -0.78f)
        assertEquals(0.014f, grab.surfaceGapM(plate, near), 1e-3f)
        assertTrue("2 cm 在 6.5 cm 门槛内，算贴着", grab.overlaps(plate, near))
        // 真正的"空气抓"是离板面 9 cm 以上（0.10 − 0.006 = 0.094 > 0.065）
        val air = Vec3(0f, 1.2f, -0.70f)
        assertEquals(0.094f, grab.surfaceGapM(plate, air), 1e-3f)
        assertFalse(grab.overlaps(plate, air))
    }

    @Test
    fun `薄盒：板竖着滚转 90 度后长边跟着走`() {
        val grab = TabletGrab()
        // 绕正面轴（+Z）转 90°：局部 +X 变成世界 +Y
        val rolled =
            plate.copy(
                rotation =
                    FlightQuat.fromAxisAngle(Vec3(0f, 0f, 1f), Math.toRadians(90.0).toFloat()),
            )
        // 板"宽"0.312 m 现在沿 +Y：竖直方向 0.30 m 处仍在板面外侧（宽边），而水平 x 0.30 m 已超出
        assertTrue("竖直方向是长边：0.30 m 处还算贴边", grab.overlaps(rolled, Vec3(0f, 1.5f, -0.8f)))
        assertFalse("水平方向已是短边：x 0.30 m 在板外", grab.overlaps(rolled, Vec3(0.30f, 1.2f, -0.8f)))
    }

    @Test
    fun `薄盒：壳半尺寸与资产一致`() {
        val grab = TabletGrab()
        val shell = requireNotNull(grab.shellOf(plate))
        assertEquals(0.312f, shell.halfExtentsM.x, 1e-5f)
        assertEquals(0.216f, shell.halfExtentsM.y, 1e-5f)
        assertEquals(0.006f, shell.halfExtentsM.z, 1e-5f)
        assertEquals(Vec3(0f, 0f, 1f), shell.forwardAxis)
    }

    @Test
    fun `掌心判据比腕关节更早抓住`() {
        // BUG-0304 的回归锁：腕关节在掌心后方 ~6 cm。压着板面握拳时，
        // 掌心离板 4 cm、腕离板 10 cm。**即使按最严的旧口径**（只给手半径 5.5 cm、
        // 不给贴脸余量），掌心也进得来、腕进不来 —— 这就是"改传掌心"本身的价值。
        val strict = TabletGrab(graspSlackM = 0f)
        val palm = Vec3(0f, 1.2f, -0.76f)
        val wrist = Vec3(0f, 1.2f, -0.70f)
        assertTrue("掌心 4 cm：严口径也必须抓住", strict.overlaps(plate, palm))
        assertFalse("同一只手的腕 10 cm：旧实现（传腕）抓不住", strict.overlaps(plate, wrist))
        assertTrue("传入掌心就抓住", strict.update(plate, palm, fistHeld = true).holding)
        strict.cancel()
        assertFalse("传入腕就抓不住（真机的形态）", strict.update(plate, wrist, fistHeld = true).holding)
    }

    @Test
    fun `握拳但差一点会留下限频诊断`() {
        val grab = TabletGrab()
        // 12 cm：够不到（9.5 cm），这正是真机最常见的形态
        val nearMiss = Vec3(0f, 1.2f, -0.68f)
        val step = grab.update(plate, nearMiss, fistHeld = true)
        assertFalse(step.holding)
        val first = grab.takeDiagnostic(nowSeconds = 10.0)
        assertTrue("必须能打出差多少", first != null && first.contains("未够到"))
        assertTrue("读数必须说明是哪个适配器打的", first!!.startsWith("TABLET-GRAB:"))
        assertNull("1 s 内不重复打", grab.takeDiagnostic(nowSeconds = 10.5))
        assertTrue("过了间隔再打", grab.takeDiagnostic(nowSeconds = 11.1) != null)
    }

    @Test
    fun `握拳但离得很远也要留读数（BUG-0305 取证）`() {
        val grab = TabletGrab()
        // 1.5 m：远超旧实现的 15.5 cm 诊断上限 —— 旧实现这里一行都不打，
        // 于是"坐标口径错"与"玩家没伸手"在日志上完全一样。
        val far = Vec3(0f, 1.6f, 0.9f)
        assertFalse(grab.update(plate, far, fistHeld = true).holding)
        val line = grab.takeDiagnostic(nowSeconds = 20.0)
        assertTrue("远处握拳必须能读出距离", line != null && line.contains("未够到"))
        assertTrue("读数要带手的位置", line!!.contains("手=("))
    }

    @Test
    fun `握拳但拿不到掌心时也要留读数`() {
        val grab = TabletGrab()
        assertFalse(grab.update(plate, null, fistHeld = true).holding)
        val line = grab.takeDiagnostic(nowSeconds = 30.0)
        assertTrue("不能静默：关节缺数据要能看出来", line != null && line.contains("手位置为空"))
    }

    @Test
    fun `没握拳时不留诊断噪音`() {
        val grab = TabletGrab()
        grab.update(plate, Vec3(0f, 1.2f, -0.68f), fistHeld = false)
        assertNull(grab.takeDiagnostic(nowSeconds = 10.0))
        assertTrue("没握拳时距离读数无效", grab.lastGapM.isNaN())
    }

    @Test
    fun `手在板面边角之外不算重叠`() {
        val grab = TabletGrab()
        // 半宽 0.312 m：横向 0.5 m 已经远在板外
        assertFalse(grab.overlaps(plate, Vec3(0.5f, 1.2f, -0.8f)))
        // 半高 0.216 m：竖直 0.5 m 同理
        assertFalse(grab.overlaps(plate, Vec3(0f, 1.7f, -0.8f)))
    }

    @Test
    fun `没有手部数据时放开`() {
        val grab = TabletGrab()
        grab.update(plate, handOnPlate, fistHeld = true)
        val step = grab.update(plate, null, fistHeld = true)
        assertFalse(step.holding)
        assertFalse(grab.isHolding)
    }

    @Test
    fun `朝向退化时不抓`() {
        val grab = TabletGrab()
        val broken = plate.copy(facing = Vec3.ZERO)
        assertFalse(grab.overlaps(broken, handOnPlate))
        assertFalse(grab.update(broken, handOnPlate, fistHeld = true).holding)
    }

    @Test
    fun `cancel 清掉抓握状态`() {
        val grab = TabletGrab()
        grab.update(plate, handOnPlate, fistHeld = true)
        grab.cancel()
        assertFalse(grab.isHolding)
        val step = grab.update(plate, handOnPlate, fistHeld = true)
        assertTrue("cancel 之后重新握拳是另一次抓住", step.started)
    }

    // ---- 跟手腕旋转（用户 2026-12-08：抓握要能转，步进 1°）----

    /** 绕 +Y 转 [degrees] 度（右手定则）。 */
    private fun yaw(degrees: Float): FlightQuat =
        FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), Math.toRadians(degrees.toDouble()).toFloat())

    /** 四元数的转角（度，统一到 `w >= 0`）。 */
    private fun yawDegrees(quat: FlightQuat): Float {
        val aligned = if (quat.w < 0f) FlightQuat(-quat.x, -quat.y, -quat.z, -quat.w) else quat
        val xyz = sqrt(aligned.x * aligned.x + aligned.y * aligned.y + aligned.z * aligned.z)
        return Math.toDegrees((2f * atan2(xyz, aligned.w)).toDouble()).toFloat()
    }

    @Test
    fun `抓住后平板跟手腕转并按 1 度步进`() {
        val grab = TabletGrab()
        val upright = plate.copy(rotation = FlightQuat.IDENTITY)
        grab.update(upright, handOnPlate, handQuat = FlightQuat.IDENTITY, fistHeld = true)
        val rotated =
            grab.update(
                upright,
                handOnPlate,
                handQuat = yaw(24.6f),
                fistHeld = true,
            )
        val actual = requireNotNull(rotated.rotation) { "抓住且有手腕数据时每帧都要给姿态" }
        assertEquals("24.6° 按 1° 量化成 25°", 25f, yawDegrees(actual), 1e-3f)
    }

    @Test
    fun `平板姿态作为起点叠加手腕增量`() {
        val grab = TabletGrab()
        val tilted = plate.copy(rotation = yaw(10f))
        grab.update(tilted, handOnPlate, handQuat = yaw(-5f), fistHeld = true)
        val step = grab.update(tilted, handOnPlate, handQuat = yaw(20f), fistHeld = true)
        val actual = requireNotNull(step.rotation)
        // 起点 10° + 增量 25°（20 − (−5)）= 35°
        assertEquals(35f, yawDegrees(actual), 1e-3f)
    }

    @Test
    fun `只有朝向没有完整姿态时不跟转`() {
        val grab = TabletGrab()
        grab.update(plate, handOnPlate, handQuat = FlightQuat.IDENTITY, fistHeld = true)
        val step = grab.update(plate, handOnPlate, handQuat = yaw(30f), fistHeld = true)
        assertNull("重建姿态会丢掉滚转，宁可只平移也不跳正", step.rotation)
        assertTrue("位置仍然跟手", step.holding)
    }

    @Test
    fun `抓住期间手腕数据丢失只平移不拧回去`() {
        val grab = TabletGrab()
        val upright = plate.copy(rotation = FlightQuat.IDENTITY)
        grab.update(upright, handOnPlate, handQuat = FlightQuat.IDENTITY, fistHeld = true)
        grab.update(upright, handOnPlate, handQuat = yaw(20f), fistHeld = true)
        val lost = grab.update(upright, handOnPlate, handQuat = null, fistHeld = true)
        assertNull("丢一帧不该把平板拧回起点", lost.rotation)
        assertNotNull(lost.positionM)
    }

    @Test
    fun `松手后清掉旋转起点`() {
        val grab = TabletGrab()
        val upright = plate.copy(rotation = FlightQuat.IDENTITY)
        grab.update(upright, handOnPlate, handQuat = FlightQuat.IDENTITY, fistHeld = true)
        grab.update(upright, handOnPlate, handQuat = yaw(20f), fistHeld = false)
        val again = grab.update(upright, handOnPlate, handQuat = yaw(40f), fistHeld = true)
        assertTrue("重新抓住", again.started)
        assertNull("新一次抓握不以旧手腕姿态为起点", again.rotation)
    }
}
