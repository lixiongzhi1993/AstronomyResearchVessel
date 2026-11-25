package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3
import kotlin.math.cos
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 背面落点绕行门的回归锁（`design/autopilot.md` §3.3）。
 *
 * 锁的是四件**几何事实**，不是实现细节：
 * 1. 分离角在安全锥内时**不许**生成绕行腿（同侧落点一次都不许绕）；
 * 2. 单段最多 78° ⇒ 门处剩余角一定 ≤ 80°（否则会再次落进夹取的极限环）；
 * 3. 末段（门 → 壳点）**在落点处才与壳相切**，不会提前擦壳 —— 否则交接残差又回到几千公里；
 * 4. 到门要求高度也到位（只按方位角判会在低空误触发，末段会钻进天体）。
 */
class DetourGatesTest {

    /** 经纬度度 → 天体固定系单位方向（与本项目 `SurfaceGeo` 的 `+Y` 极轴一致）。 */
    private fun dir(latitudeDeg: Double, longitudeDeg: Double): DoubleVec3 {
        val lat = Math.toRadians(latitudeDeg)
        val lon = Math.toRadians(longitudeDeg)
        val cosLat = cos(lat)
        return DoubleVec3(cosLat * cos(lon), kotlin.math.sin(lat), cosLat * kotlin.math.sin(lon))
    }

    private fun separation(a: DoubleVec3, b: DoubleVec3): Double =
        GroundTrackAlign.angularSeparationDegrees(a, b)

    /** 分离角在锥内：`nextLeg` 必须放弃（返回 `null`）。 */
    @Test
    fun `分离角在安全锥内不生成绕行腿`() {
        val ship = dir(0.0, 0.0)
        val target = dir(0.0, 79.9)
        assertNull(DetourGates.nextLeg(ship, target, 1))
    }

    /** 155° 背面落点：一段 78° 之后剩余 77°，已进安全锥（旧行为残留 75°）。 */
    @Test
    fun `一百五十五度背面落点一段就进安全锥`() {
        val ship = dir(0.0, 0.0)
        val target = dir(0.0, 155.0)
        val leg = DetourGates.nextLeg(ship, target, 1)
        assertNotNull(leg)
        leg!!
        assertEquals(1, leg.index)
        assertEquals(78.0, leg.stepDegrees, 1e-9)
        assertEquals(77.0, leg.remainingDegrees, 1e-9)

        // 门方向本身：与船 78°、与落点 77°（两侧相加 = 155°）
        assertEquals(78.0, separation(ship, leg.gateDirectionUnit), 1e-9)
        assertEquals(77.0, separation(leg.gateDirectionUnit, target), 1e-9)
        assertEquals(
            155.0,
            separation(ship, leg.gateDirectionUnit) + separation(leg.gateDirectionUnit, target),
            1e-9,
        )
    }

    /** 180°（正对背面）：两段收完，第二段之后剩余必须 ≤ 80°。 */
    @Test
    fun `正背面最多两段就进安全锥`() {
        val ship = dir(0.0, 0.0)
        val target = dir(0.0, 180.0)
        val first = DetourGates.nextLeg(ship, target, 1)
        assertNotNull(first)
        first!!
        assertTrue("第一段后仍应收不完", first.remainingDegrees > WaypointAim.MAX_OFFSET_DEGREES)

        // 到门之后从"门方向"继续算第二段（正背面时第一步的旋转轴由实现兜底选，只要求可继续）
        val second = DetourGates.nextLeg(first.gateDirectionUnit, target, 2)
        assertNotNull(second)
        second!!
        assertEquals(2, second.index)
        assertTrue("第二段后必须进安全锥", second.remainingDegrees <= WaypointAim.MAX_OFFSET_DEGREES)
        assertEquals(
            first.remainingDegrees - DetourGates.MAX_STEP_DEGREES,
            second.remainingDegrees,
            1e-9,
        )
    }

    /** 门半径 = 6 × 接近壳（末段陡度反推的下界）；非法壳半径返回 `NaN`。 */
    @Test
    fun `门半径是六倍接近壳`() {
        assertEquals(6.0, DetourGates.gateRadiusAu(1.0), 1e-12)
        assertEquals(12.0, DetourGates.gateRadiusAu(2.0), 1e-12)
        assertTrue(DetourGates.gateRadiusAu(0.0).isNaN())
        assertTrue(DetourGates.gateRadiusAu(Double.NaN).isNaN())
    }

    /** 到门判据：角度与高度**都**要成立；低空误触发必须被拦住。 */
    @Test
    fun `到门要求角度与高度同时成立`() {
        val gate = dir(0.0, 0.0)
        val gateRadius = 6.0
        // 高度在带内、方向也对
        assertTrue(DetourGates.isGateReached(gate, gate, 6.0, gateRadius))
        assertTrue(DetourGates.isGateReached(gate, gate, 5.5, gateRadius))
        // 方向差 20°：不算到门（防止远处凭方位角误触发）
        assertFalse(DetourGates.isGateReached(dir(0.0, 20.0), gate, 6.0, gateRadius))
        // 方向对但还在门外太远
        assertFalse(DetourGates.isGateReached(gate, gate, 6.0 * 1.05, gateRadius))
        // 方向对但**高度没爬够**：1.5×壳 处绝不许开始下降（末段会钻进天体）
        assertFalse(DetourGates.isGateReached(gate, gate, 1.5, gateRadius))
        // 退化半径
        assertFalse(DetourGates.isGateReached(gate, gate, 6.0, Double.NaN))
    }

    /** 退化输入不许产生门（`null` = 调用方退回瞄球心）。 */
    @Test
    fun `退化方向不生成绕行腿`() {
        assertNull(DetourGates.nextLeg(DoubleVec3(0.0, 0.0, 0.0), dir(0.0, 155.0), 1))
        assertNull(DetourGates.nextLeg(dir(0.0, 0.0), DoubleVec3(0.0, 0.0, 0.0), 1))
    }

    /**
     * 两门之间那段弦的最低球心距 = `G·cos(step/2)`，必须高于超巡分界（2×壳）。
     *
     * 这是"绕行段留在超巡"的唯一依据：掉进亚光速后每段要飞几分钟。
     */
    @Test
    fun `两门之间的弦不低于两倍接近壳`() {
        val shell = 1.0
        val gateRadius = DetourGates.gateRadiusAu(shell)
        val stepRad = Math.toRadians(DetourGates.MAX_STEP_DEGREES)
        val lowest = gateRadius * cos(stepRad / 2.0)
        assertTrue("最低球心距 $lowest 必须 > 2 × 壳", lowest > 2.0 * shell)
    }

    /**
     * 末段（门 → 落点正上方壳点）**只在落点处碰到壳**：沿线段采样，最近球心距 ≥ 壳。
     *
     * 覆盖最坏情形（门处剩余正好 80°）与两段收尾（剩余 ≤ 78°）。
     * 门半径取 3×壳 时这个用例会失败（最低 0.987 × 壳）—— 那正是门必须 ≥ 5.76×壳 的依据。
     */
    @Test
    fun `末段从门到壳点只在落点处碰到壳`() {
        val shell = 1.0
        val gateRadius = DetourGates.gateRadiusAu(shell)
        for (remainingDeg in listOf(80.0, 77.0, 40.0, 5.0)) {
            val gate = dir(0.0, remainingDeg)
            val shellPoint = dir(0.0, 0.0)
            var minimum = Double.POSITIVE_INFINITY
            // 弦上采样 2 000 点：t=0 在门、t=1 在壳点
            for (step in 0..2_000) {
                val t = step / 2_000.0
                val x = gate.x * gateRadius * (1.0 - t) + shellPoint.x * shell * t
                val y = gate.y * gateRadius * (1.0 - t) + shellPoint.y * shell * t
                val z = gate.z * gateRadius * (1.0 - t) + shellPoint.z * shell * t
                minimum = minOf(minimum, sqrt(x * x + y * y + z * z))
            }
            assertTrue("剩余 ${remainingDeg}° 的末段最近球心距 $minimum 穿壳", minimum >= shell * 0.999)
        }
    }

    /**
     * 从低空爬升到门：直线最近点就是起点，所以只要起点高于 1.5×壳 就不穿壳。
     *
     * 这是"允许船在门以内起飞去绕行"的判据（最低允许距离 1.5×壳）。
     */
    @Test
    fun `从低空爬升到门的直线不穿壳`() {
        val shell = 1.0
        val gateRadius = DetourGates.gateRadiusAu(shell)
        val startRadius = shell * DetourGates.MIN_CORRIDOR_DISTANCE_SHELL_MULTIPLE
        val start = dir(0.0, 0.0)
        val gate = dir(0.0, DetourGates.MAX_STEP_DEGREES)
        var minimum = Double.POSITIVE_INFINITY
        for (step in 0..2_000) {
            val t = step / 2_000.0
            val x = start.x * startRadius * (1.0 - t) + gate.x * gateRadius * t
            val y = start.y * startRadius * (1.0 - t) + gate.y * gateRadius * t
            val z = start.z * startRadius * (1.0 - t) + gate.z * gateRadius * t
            minimum = minOf(minimum, sqrt(x * x + y * y + z * z))
        }
        assertTrue("爬升段最近球心距 $minimum 穿壳", minimum >= shell)
    }

    // ---- DetourCourse 状态机（组合根只在"新段"时打日志，段数 / 门的生命周期全靠它） ----

    /** 同侧落点（未夹取）：一次都不许绕，段数保持 0。 */
    @Test
    fun `状态机同侧落点不绕`() {
        val course = DetourCourse()
        val ship = dir(0.0, 0.0)
        val target = dir(0.0, 40.0)
        repeat(3) {
            val decision = course.advance(ship, target, clamped = false, distanceAu = 10.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
            assertNull(decision.gateDirectionUnit)
            assertNull(decision.newLeg)
        }
        assertEquals(0, course.legsFlown)
    }

    /** 背面落点：第一帧生成一段；随后船没到门就**不许**重算（否则门又跟着船头转）。 */
    @Test
    fun `状态机背面只生成一段并保持门不动`() {
        val course = DetourCourse()
        val ship = dir(0.0, 0.0)
        val target = dir(0.0, 180.0)
        val first = course.advance(ship, target, clamped = true, distanceAu = 10.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        assertNotNull(first.newLeg)
        assertEquals(1, course.legsFlown)
        val gate = first.gateDirectionUnit!!
        // 船原地不动：门必须原样返回，且不再产生新段
        val second = course.advance(ship, target, clamped = true, distanceAu = 10.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        assertEquals(gate, second.gateDirectionUnit)
        assertNull(second.newLeg)
        assertEquals(1, course.legsFlown)
    }

    /** 到门（方位与高度都对）：换下一段；正背面第二段之后剩余进锥，随后清门。 */
    @Test
    fun `状态机到门换段并在进锥后清门`() {
        val course = DetourCourse()
        val target = dir(0.0, 180.0)
        val first = course.advance(dir(0.0, 0.0), target, clamped = true, distanceAu = 10.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        val gate1 = first.gateDirectionUnit!!
        // 船已到第一道门：方向 = 门、球心距 = 门半径
        val second = course.advance(gate1, target, clamped = true, distanceAu = 6.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        assertNotNull(second.newLeg)
        assertEquals(2, course.legsFlown)
        // 第二段之后剩余进锥（WaypointAim 不再夹取）：清门，但段数保留给读数 / 到达日志
        val third = course.advance(second.gateDirectionUnit!!, target, clamped = false, distanceAu = 6.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        assertNull(third.gateDirectionUnit)
        assertNull(third.newLeg)
        assertEquals(2, course.legsFlown)
    }

    /** 太靠近壳（≤1.5×壳）：不爬升去绕行，清门，交给地表接近段横向对准。 */
    @Test
    fun `状态机低空放弃绕行`() {
        val course = DetourCourse()
        val target = dir(0.0, 180.0)
        course.advance(dir(0.0, 0.0), target, clamped = true, distanceAu = 10.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        val low = course.advance(dir(0.0, 0.0), target, clamped = true, distanceAu = 1.2, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        assertNull(low.gateDirectionUnit)
        assertNull(course.gateDirectionUnit)
    }

    /** `reset`（换航点 / 取消 / 到达）把门与段数一起清掉。 */
    @Test
    fun `状态机reset清门与段数`() {
        val course = DetourCourse()
        course.advance(dir(0.0, 0.0), dir(0.0, 180.0), clamped = true, distanceAu = 10.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        assertEquals(1, course.legsFlown)
        course.reset()
        assertNull(course.gateDirectionUnit)
        assertEquals(0, course.legsFlown)
    }

    /**
     * 承诺：门一旦算出，船头转向门之后 `clamped` 必然变回 false（夹角从 155° 掉到 77°），
     * 这一帧**不许**撤销门。模拟器实测（2026-11-25）就是在这里失守的：
     * 门被清 → 船拉回直线 → 超巡一帧飞过 40 081 km 的门，3 s 后到了 0.40 AU。
     */
    @Test
    fun `状态机转向门之后不再夹取也继续飞门`() {
        val course = DetourCourse()
        val target = dir(0.0, 155.0)
        val first = course.advance(dir(0.0, 0.0), target, clamped = true, distanceAu = 10.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        val gate = first.gateDirectionUnit!!
        // 船已转到门方向：与落点的夹角 77° < 80°，`WaypointAim` 不再夹取
        val onGateHeading = course.advance(gate, target, clamped = false, distanceAu = 10.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        assertEquals("门必须保持", gate, onGateHeading.gateDirectionUnit)
        assertNull(onGateHeading.newLeg)
        assertEquals(1, course.legsFlown)
    }

    /** 到门之后剩余角已进安全锥：清门并交给直线瞄准（不再生成第三段）。 */
    @Test
    fun `状态机末段到门后清门`() {
        val course = DetourCourse()
        val target = dir(0.0, 155.0)
        val first = course.advance(dir(0.0, 0.0), target, clamped = true, distanceAu = 10.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        val gate = first.gateDirectionUnit!!
        // 分离已收到 77°：到门后直接下降，不生成第二段
        val arrived = course.advance(gate, target, clamped = false, distanceAu = 6.0, shellRadiusAu = 1.0, gateRadiusAu = 6.0)
        assertNull(arrived.gateDirectionUnit)
        assertNull(arrived.newLeg)
        assertEquals(1, course.legsFlown)
    }
}
