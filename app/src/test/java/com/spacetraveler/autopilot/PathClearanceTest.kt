package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 直线路径遮挡与跃迁出航绕行的纯几何锁（需求 2026-11-30）。
 *
 * 两件事必须能在 JVM 上钉死，不能只靠模拟器看：
 * 1. **谁真的挡在航线上**（而不是"谁看起来最大"）；
 * 2. 绕行状态机**什么时候进、什么时候才肯放行**（滞回）。
 */
class PathClearanceTest {

    /** 太阳半径（AU），与项目里同一个数。 */
    private val sunRadiusAu = 0.004650467

    /** 在 `x` 轴上距离 [distanceAu] 处造一颗天体。 */
    private fun body(label: String, distanceAu: Double, radiusAu: Double): SkyBodyDatum =
        SkyBodyDatum(label = label, centerAu = DoubleVec3(distanceAu, 0.0, 0.0), radiusAu = radiusAu)

    // ---- 线段判定 ----

    @Test
    fun `正前方的天体算遮挡_且余量为负`() {
        val hits =
            PathClearance.blockersAlongSegment(
                shipAu = DoubleVec3.ZERO,
                targetAu = DoubleVec3(10.0, 0.0, 0.0),
                bodies = listOf(body("地球", 5.0, 1.0)),
            )
        assertEquals("必须命中一颗", 1, hits.size)
        val hit = hits.single()
        assertEquals("地球", hit.label)
        assertEquals("最近点就在球心 ⇒ 余量 = −半径", -1.0, hit.clearanceAu, 1e-12)
        assertEquals("最近点在正中间", 0.5, hit.nearestFraction, 1e-12)
        // asin(1 / 5) ≈ 11.54°
        assertEquals(11.5370, Math.toDegrees(hit.halfAngleRad), 1e-3)
    }

    @Test
    fun `侧偏超过半径就不算遮挡`() {
        val hits =
            PathClearance.blockersAlongSegment(
                shipAu = DoubleVec3.ZERO,
                targetAu = DoubleVec3(10.0, 0.0, 0.0),
                bodies =
                    listOf(
                        SkyBodyDatum("擦肩", DoubleVec3(5.0, 3.0, 0.0), 1.0),
                    ),
            )
        assertTrue("航线离球心 3 AU 而半径 1 AU，不该命中", hits.isEmpty())
    }

    @Test
    fun `船后方的天体不算遮挡`() {
        val hits =
            PathClearance.blockersAlongSegment(
                shipAu = DoubleVec3.ZERO,
                targetAu = DoubleVec3(10.0, 0.0, 0.0),
                bodies = listOf(body("身后的太阳", -5.0, 1.0)),
            )
        assertTrue("射线朝 +x，−x 侧的天体不会被路过", hits.isEmpty())
    }

    @Test
    fun `船在天体内部时算遮挡且半角按铺满处理`() {
        val hits =
            PathClearance.blockersAlongSegment(
                shipAu = DoubleVec3.ZERO,
                targetAu = DoubleVec3(10.0, 0.0, 0.0),
                bodies = listOf(SkyBodyDatum("太阳", DoubleVec3(0.001, 0.0, 0.0), sunRadiusAu)),
            )
        assertEquals(1, hits.size)
        assertEquals(Math.PI / 2.0, hits.single().halfAngleRad, 1e-12)
        assertTrue("在球内余量必然为负", hits.single().clearanceAu < 0.0)
    }

    @Test
    fun `多个天体取余量最小的那个`() {
        val hits =
            PathClearance.blockersAlongSegment(
                shipAu = DoubleVec3.ZERO,
                targetAu = DoubleVec3(20.0, 0.0, 0.0),
                bodies =
                    listOf(
                        SkyBodyDatum("边缘擦过", DoubleVec3(6.0, 0.9, 0.0), 1.0),
                        SkyBodyDatum("正中穿过", DoubleVec3(12.0, 0.0, 0.0), 2.0),
                    ),
            )
        assertEquals(2, hits.size)
        assertEquals("正中穿过", PathClearance.worstOf(hits)?.label)
    }

    @Test
    fun `退化输入返回空表而不是异常`() {
        val bodies = listOf(body("坏", 5.0, 0.0))
        assertTrue(
            "零长度线段没有路径",
            PathClearance.blockersAlongSegment(DoubleVec3.ZERO, DoubleVec3.ZERO, bodies).isEmpty(),
        )
        assertTrue(
            "零方向射线没有路径",
            PathClearance.blockersAlongRay(
                DoubleVec3.ZERO,
                DoubleVec3.ZERO,
                bodies,
                maxDistanceAu = 10.0,
            ).isEmpty(),
        )
        assertTrue(
            "半径为 0 的天体不参与遮挡",
            PathClearance.blockersAlongSegment(
                DoubleVec3.ZERO,
                DoubleVec3(10.0, 0.0, 0.0),
                listOf(body("零半径", 5.0, 0.0)),
            ).isEmpty(),
        )
    }

    // ---- 射线判定（跃迁出航） ----

    @Test
    fun `射线只看到视距上限_更远的天体不算遮挡`() {
        val bodies = listOf(body("远处的行星", 50.0, 1.0))
        val direction = DoubleVec3(1.0, 0.0, 0.0)
        assertEquals(
            1,
            PathClearance.blockersAlongRay(DoubleVec3.ZERO, direction, bodies, 60.0).size,
        )
        assertTrue(
            "视距 10 AU 之外的遮挡与本次出航无关",
            PathClearance.blockersAlongRay(DoubleVec3.ZERO, direction, bodies, 10.0).isEmpty(),
        )
    }

    @Test
    fun `规避方向与遮挡天体保持半角加余量`() {
        val blocker =
            PathClearance.blockerFor(
                shipAu = DoubleVec3.ZERO,
                directionUnit = DoubleVec3(1.0, 0.0, 0.0),
                maxDistanceAu = 10.0,
                body = SkyBodyDatum("行星", DoubleVec3(5.0, 0.3, 0.0), 1.0),
            )
        assertNotNull(blocker)
        val aim =
            PathClearance.detourDirectionUnit(
                shipAu = DoubleVec3.ZERO,
                towardTargetUnit = DoubleVec3(1.0, 0.0, 0.0),
                blocker = blocker!!,
                marginDegrees = 3.0,
            )
        assertNotNull("必须给得出规避方向", aim)
        // 背离方向 = 船相对球心 = (−5, −0.3, 0) 的反向... 实际是 (ship − center)
        val away = DoubleVec3(-5.0, -0.3, 0.0).normalized()
        val separation = WaypointClearance.angleDegreesBetween(aim!!, away)
        assertTrue(
            "规避方向与天体方向的夹角必须 ≥ 半角+3°，实测 $separation°",
            separation >= Math.toDegrees(blocker.halfAngleRad) + 3.0 - 1e-6,
        )
    }

    // ---- 出航绕行状态机 ----

    @Test
    fun `射线被挡时进入绕行_清空后放行`() {
        val course = DepartureCourse()
        val bodies = listOf(body("行星", 5.0, 1.0))
        val direction = DoubleVec3(1.0, 0.0, 0.0)
        val first =
            course.advance(
                shipAu = DoubleVec3.ZERO,
                departureDirectionUnit = direction,
                bodies = bodies,
                maxDistanceAu = 10.0,
            )
        assertTrue("正对着行星必须进入绕行", first.active)
        assertTrue(first.justStarted)
        assertNotNull("要给出朝哪飞", first.aimDirectionUnit)
        assertEquals("行星", course.activeBlockerLabel)

        // 侧移到"离球心 1.05 R"处：仍在滞回带内，不许放行
        val stillBlocked =
            course.advance(
                shipAu = DoubleVec3(0.0, 1.05, 0.0),
                departureDirectionUnit = direction,
                bodies = bodies,
                maxDistanceAu = 10.0,
            )
        assertTrue("余量 5% 半径仍在滞回带里，必须继续绕", stillBlocked.active)
        assertFalse(stillBlocked.justStarted)

        // 侧移到 1.5 R：余量 50% 半径 > 退出阈值 10%，放行
        val cleared =
            course.advance(
                shipAu = DoubleVec3(0.0, 1.5, 0.0),
                departureDirectionUnit = direction,
                bodies = bodies,
                maxDistanceAu = 10.0,
            )
        assertFalse("余量回到安全值必须放行", cleared.active)
        assertTrue(cleared.justCleared)
        assertNull(course.activeBlockerLabel)
    }

    @Test
    fun `锁定同一颗天体不受第二颗出现的影响`() {
        val course = DepartureCourse()
        val direction = DoubleVec3(1.0, 0.0, 0.0)
        val first = body("行星", 5.0, 1.0)
        course.advance(DoubleVec3.ZERO, direction, listOf(first), 10.0)
        assertEquals("行星", course.activeBlockerLabel)
        // 第二颗"更挡路"的天体出现在别处：仍应绕"行星"，不换目标（换目标会让规避方向来回翻）
        val other = SkyBodyDatum("卫星", DoubleVec3(3.0, 0.0, 0.0), 2.0)
        val decision = course.advance(DoubleVec3.ZERO, direction, listOf(other, first), 10.0)
        assertEquals("行星", decision.blocker?.label)
        assertEquals("必须仍然在绕", true, decision.active)
    }

    @Test
    fun `重置之后从头判定`() {
        val course = DepartureCourse()
        val bodies = listOf(body("行星", 5.0, 1.0))
        course.advance(DoubleVec3.ZERO, DoubleVec3(1.0, 0.0, 0.0), bodies, 10.0)
        course.reset()
        assertNull(course.activeBlockerLabel)
        val again =
            course.advance(
                shipAu = DoubleVec3(0.0, 3.0, 0.0),
                departureDirectionUnit = DoubleVec3(1.0, 0.0, 0.0),
                bodies = bodies,
                maxDistanceAu = 10.0,
            )
        assertFalse("已经不挡路了，重置后不该重新进入绕行", again.active)
    }

    // ---- 两段式：离场（径向背离）→ 规避（贴盘面边缘）----

    @Test
    fun `挡路天体半角超过解锁角时径向背离_不是贴盘面`() {
        val course = DepartureCourse()
        // 船在恒星内部（离球心 0.003 AU < 半径 0.00465 AU）⇒ 半角 = π/2 > 60° 解锁角
        val sun = SkyBodyDatum("恒星", DoubleVec3(0.003, 0.0, 0.0), sunRadiusAu)
        val decision =
            course.advance(
                shipAu = DoubleVec3.ZERO,
                departureDirectionUnit = DoubleVec3(1.0, 0.0, 0.0),
                bodies = listOf(sun),
                maxDistanceAu = 10.0,
            )
        assertTrue(decision.active)
        assertTrue("半角铺满视野必须判为离场段", decision.isEscape)
        assertNotNull(decision.aimDirectionUnit)
        // 径向背离 = 船相对球心 = (0 − 0.003, 0, 0) 归一化 = (−1, 0, 0)：远离恒星，不朝目标
        assertEquals(-1.0, decision.aimDirectionUnit!!.x, 1e-9)
        assertEquals(0.0, decision.aimDirectionUnit!!.y, 1e-9)
    }

    @Test
    fun `挡路天体半角在解锁角内时贴盘面规避_不是离场`() {
        val course = DepartureCourse()
        // 半角 = asin(1/5) ≈ 11.5° < 60°：已出干扰带，但仍穿盘面 ⇒ 规避段
        val decision =
            course.advance(
                shipAu = DoubleVec3.ZERO,
                departureDirectionUnit = DoubleVec3(1.0, 0.0, 0.0),
                bodies = listOf(body("行星", 5.0, 1.0)),
                maxDistanceAu = 10.0,
            )
        assertTrue(decision.active)
        assertFalse("半角小于解锁角必须走规避段而不是离场段", decision.isEscape)
    }

    @Test
    fun `锁定同一颗天体_半角收进解锁角后从离场切到规避`() {
        val course = DepartureCourse()
        // 第一帧：船在恒星内部，离场段（径向背离 −x）
        val sun = SkyBodyDatum("恒星", DoubleVec3(0.003, 0.0, 0.0), sunRadiusAu)
        val first =
            course.advance(
                shipAu = DoubleVec3.ZERO,
                departureDirectionUnit = DoubleVec3(1.0, 0.0, 0.0),
                bodies = listOf(sun),
                maxDistanceAu = 10.0,
            )
        assertTrue(first.isEscape)
        // 船沿径向背离飞到 0.02 AU 外（半角 = asin(0.00465/0.02) ≈ 13.4° < 60°），
        // 但仍没绕出余量退出带（恒星在 +x 前方，射线仍穿盘面）⇒ 切规避段
        val second =
            course.advance(
                shipAu = DoubleVec3(-0.02, 0.0, 0.0),
                departureDirectionUnit = DoubleVec3(1.0, 0.0, 0.0),
                bodies = listOf(sun),
                maxDistanceAu = 10.0,
            )
        assertTrue(second.active)
        assertFalse("半角收进解锁角后应切到规避段", second.isEscape)
        assertEquals("恒星", course.activeBlockerLabel)
    }
}
