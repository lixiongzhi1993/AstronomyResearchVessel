package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天体表面船体姿态（航向 / 俯仰 / 翻滚）读数与解算的回归锁（2026-11-18 负责人需求）。
 *
 * 两条主线：
 *
 * 1. [SurfaceAttitude.measure] 的符号约定（航向顺时针、抬头为正、右滚为正）；
 * 2. [SurfaceAttitude.measure] 与 [SurfaceAttitude.basisOf] **互为逆**（这是"解算并执行"指令的前提：
 *    解出来的姿态再读一遍必须回到指令值，否则测试者会看到"我让它朝东它朝西"）。
 */
class SurfaceAttitudeTest {
    private fun Vec3.asDouble() = DoubleVec3(x.toDouble(), y.toDouble(), z.toDouble())

    @Test fun automaticLevelKeepsTheHorizontalBearingAtEveryStep() {
        for (normal in listOf(DoubleVec3(0.85, 0.38, 0.17), DoubleVec3(0.0, -1.0, 0.0), DoubleVec3(0.02, 0.73, -0.62))) {
            val site = SurfaceGeo.enuOf(normal)!!
            for (bearing in listOf(0.0, 109.83, 245.0, 359.98)) {
                for ((pitch, roll) in listOf(0.0 to 0.0, -17.5 to 25.65, 72.0 to -170.0)) {
                    var q = SurfaceAttitude.toShipAttitude(SurfaceAttitude.basisOf(bearing, pitch, roll, site))!!
                    repeat(60) { step ->
                        q = SurfaceAttitude.levelStep(q, site.up, 0.25f)
                        val result = SurfaceAttitude.measure(q.rotate(Vec3.FORWARD).asDouble(), q.rotate(Vec3.RIGHT).asDouble(), site)
                        assertEquals(0.0, Math.IEEEremainder(result.headingDegrees - bearing, 360.0), 0.002)
                        if (step == 59) {
                            assertEquals(0.0, result.pitchDegrees, 0.001)
                            assertEquals(0.0, result.rollDegrees, 0.001)
                        }
                    }
                }
            }
        }
    }

    @Test fun verticalApproachUsesTheWingsAsTheReference() {
        for (nose in listOf(Vec3.UP, -Vec3.UP)) {
            val q = FlightQuat.facing(nose, Vec3.FORWARD)
            val leveled = SurfaceAttitude.levelStep(q, Vec3.UP.asDouble(), 1f)
            assertTrue((leveled.rotate(Vec3.UP) - Vec3.UP).length() < 1e-5f)
            assertTrue((leveled.rotate(Vec3.RIGHT) - q.rotate(Vec3.RIGHT)).length() < 1e-5f)
            assertEquals(q, SurfaceAttitude.levelStep(q, DoubleVec3.ZERO, 1f))
        }
    }


    /** 赤道本初子午线：东 = +X、北 = +Y、天顶 = +Z。 */
    private val enu = SurfaceGeo.enuOf(DoubleVec3(0.0, 0.0, 1.0))!!

    /** 由航向构造水平右翼（滚转为 0）。 */
    private fun levelRightOf(forward: DoubleVec3): DoubleVec3 =
        DoubleVec3.cross(forward, enu.up).normalized()

    @Test
    fun `朝北水平是零度零度零度`() {
        val readout = SurfaceAttitude.measure(enu.north, enu.east, enu)
        assertFalse(readout.degenerate)
        assertEquals(0.0, readout.headingDegrees, 1e-9)
        assertEquals(0.0, readout.pitchDegrees, 1e-9)
        assertEquals(0.0, readout.rollDegrees, 1e-9)
    }

    @Test
    fun `朝东航向九十度`() {
        val readout = SurfaceAttitude.measure(enu.east, DoubleVec3.cross(enu.east, enu.up).normalized(), enu)
        assertEquals(90.0, readout.headingDegrees, 1e-9)
    }

    @Test
    fun `抬头三十度是俯仰正三十`() {
        val forward = (enu.north * cos(Math.toRadians(30.0)) + enu.up * sin(Math.toRadians(30.0))).normalized()
        val readout = SurfaceAttitude.measure(forward, levelRightOf(forward), enu)
        assertEquals(30.0, readout.pitchDegrees, 1e-9)
        assertEquals(0.0, readout.headingDegrees, 1e-9)
    }

    @Test
    fun `右翼向下是正滚`() {
        // 水平朝北时右翼 = 东；把它绕船头（北）转到"低于水平"，按约定是右滚
        val forward = enu.north
        val rolledRight =
            (enu.east * cos(Math.toRadians(20.0)) - enu.up * sin(Math.toRadians(20.0))).normalized()
        val readout = SurfaceAttitude.measure(forward, rolledRight, enu)
        assertEquals(20.0, readout.rollDegrees, 1e-9)
    }

    @Test
    fun `船头近垂直时标退化`() {
        val readout = SurfaceAttitude.measure(enu.up, enu.east, enu)
        assertTrue("正对天顶时航向没有唯一解", readout.degenerate)
        assertEquals(90.0, readout.pitchDegrees, 1e-9)
    }

    @Test
    fun `零向量输入标退化而不是崩`() {
        val readout = SurfaceAttitude.measure(DoubleVec3.ZERO, DoubleVec3.ZERO, enu)
        assertTrue(readout.degenerate)
    }

    @Test
    fun `解算与读数是互逆的`() {
        // 覆盖四个象限、正负俯仰、正负滚转，以及 0/180/359 这类边界
        val headings = listOf(0.0, 15.0, 90.0, 172.5, 180.0, 270.0, 359.0)
        val pitches = listOf(-60.0, -10.0, 0.0, 25.0, 60.0)
        val rolls = listOf(-75.0, -30.0, 0.0, 45.0, 120.0)
        headings.forEach { heading ->
            pitches.forEach { pitch ->
                rolls.forEach { roll ->
                    val basis = SurfaceAttitude.basisOf(heading, pitch, roll, enu)
                    assertTrue(
                        "解出来的三轴必须是正交右手系：h=$heading p=$pitch r=$roll",
                        DoubleVec3.isOrthonormalRightHanded(basis.right, basis.up, -basis.forward),
                    )
                    val readout = SurfaceAttitude.measure(basis.forward, basis.right, enu)
                    assertFalse(readout.degenerate)
                    assertEquals("航向 h=$heading p=$pitch r=$roll", heading, readout.headingDegrees, 1e-6)
                    assertEquals("俯仰 h=$heading p=$pitch r=$roll", pitch, readout.pitchDegrees, 1e-6)
                    assertEquals("翻滚 h=$heading p=$pitch r=$roll", roll, readout.rollDegrees, 1e-6)
                }
            }
        }
    }

    @Test
    fun `俯仰九十度会被夹到八十九点九九`() {
        // 恰好 90° 时水平右翼退化；夹一下保证指令还能执行，而不是安静地给一个零姿态
        val basis = SurfaceAttitude.basisOf(0.0, 90.0, 0.0, enu)
        assertTrue(basis.forward.lengthSquared() > 0.5)
        val readout = SurfaceAttitude.measure(basis.forward, basis.right, enu)
        assertEquals(89.99, readout.pitchDegrees, 1e-6)
    }

    @Test
    fun `夹角解算`() {
        assertEquals(0.0, SurfaceAttitude.angleBetweenDegrees(enu.north, enu.north), 1e-9)
        assertEquals(90.0, SurfaceAttitude.angleBetweenDegrees(enu.north, enu.east), 1e-6)
        assertEquals(180.0, SurfaceAttitude.angleBetweenDegrees(enu.north, -enu.north), 1e-6)
        // 零向量 → NaN（调用方据此打印"无法解算"，而不是打印 0° 假装对准了）
        assertTrue(SurfaceAttitude.angleBetweenDegrees(enu.north, DoubleVec3.ZERO).isNaN())
    }

    @Test
    fun `摆平姿态必须把当地天顶送到Stage正上方`() {
        // BUG-0148 第 3 次复现的锁：`surface attitude 0 0 0` 之后画面上下颠倒，
        // 实测 `T3-DIAG 地法线Stage=(-0.00,-0.69,-0.72)`。
        // 判据与贴地摆位（`GroundSkyOrientation.leveledShipAttitude`）**同一条**：
        // `R = A⁻¹`，摆平时 `R·当地天顶` 必须逐分量等于 +Y。
        // 用非极区落点：极点附近两个方向退化，旧的锁看不出差别（BUG-0145 的教训）。
        val site = SurfaceGeo.enuOf(DoubleVec3(0.3, 0.4, -0.8660254037844386).normalized())!!
        for (heading in listOf(0.0, 37.0, 90.0, 180.0, 271.5)) {
            val basis = SurfaceAttitude.basisOf(heading, 0.0, 0.0, site)
            val attitude =
                SurfaceAttitude.toShipAttitude(basis)
                    ?: throw AssertionError("姿态解算返回 null")
            val groundNormal = attitude.conjugate().rotate(site.up.toVec3())
            assertEquals("航向 $heading 摆平时地法线必须朝 Stage +X", 0.0, groundNormal.x.toDouble(), 1e-6)
            assertEquals("航向 $heading 摆平时地法线必须朝 Stage +Y", 1.0, groundNormal.y.toDouble(), 1e-6)
            assertEquals("航向 $heading 摆平时地法线必须朝 Stage +Z", 0.0, groundNormal.z.toDouble(), 1e-6)
        }
    }

    @Test
    fun `船头始终落在Stage负Z且俯仰翻滚只让地面倾斜`() {
        // 姿态的另一个方向：船体固定、世界转。所以"船头看到的天体方向"必须恒在 Stage −Z，
        // 与航向无关；俯仰 p / 翻滚 r 只把当地天顶从 +Y 掰开，掰开的角度 = arccos(cos p·cos r)。
        // 没有这一条时，"转得对不对"只能靠看画面（2026-11-22 实测踩过）。
        val site = SurfaceGeo.enuOf(DoubleVec3(-0.5, 0.2, 0.84).normalized())!!
        val cases = listOf(Triple(0.0, 0.0, 0.0), Triple(90.0, 0.0, 0.0), Triple(210.0, 20.0, 0.0), Triple(45.0, 0.0, 35.0), Triple(300.0, -12.0, 8.0))
        for ((heading, pitch, roll) in cases) {
            val basis = SurfaceAttitude.basisOf(heading, pitch, roll, site)
            val attitude =
                SurfaceAttitude.toShipAttitude(basis)
                    ?: throw AssertionError("姿态解算返回 null")
            val rotation = attitude.conjugate()
            // 船头看到的方向（天体固定系）= 世界里的 −Z 反推到天体固定系
            val forwardInStage = rotation.rotate(basis.forward.toVec3())
            assertEquals("h=$heading p=$pitch r=$roll 船头必须仍在 Stage −X=0", 0.0, forwardInStage.x.toDouble(), 1e-6)
            assertEquals("h=$heading p=$pitch r=$roll 船头必须仍在 Stage −Y=0", 0.0, forwardInStage.y.toDouble(), 1e-6)
            assertEquals("h=$heading p=$pitch r=$roll 船头必须仍在 Stage −Z=−1", -1.0, forwardInStage.z.toDouble(), 1e-6)
            val normal = rotation.rotate(site.up.toVec3()).normalized()
            val tiltDeg = Math.toDegrees(kotlin.math.acos(normal.y.coerceIn(-1f, 1f).toDouble()))
            val expected = Math.toDegrees(
                kotlin.math.acos(
                    (cos(Math.toRadians(pitch)) * cos(Math.toRadians(roll))).coerceIn(-1.0, 1.0),
                ),
            )
            assertEquals("h=$heading p=$pitch r=$roll 地面倾斜角", expected, tiltDeg, 1e-4)
        }
    }
}
