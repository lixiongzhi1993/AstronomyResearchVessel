package com.spacetraveler.surface

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SystemCruiseState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 近域逼停 / 强制降档 / 刷回的行为锁。 */
class SurfaceProximityTest {

    @Test
    fun `干扰触发后非亚光速档都必须压下来`() {
        // BUG-0017：旧组合根只对 SUPERCRUISE 退档，JUMP_SYSTEM 近恒星时空转卡死。
        assertTrue(
            "被干扰且不在亚光速 → 要压档",
            SurfaceProximity.shouldApplyForcedSublight(
                interferenceActive = true,
                alreadySublight = false,
            ),
        )
        assertFalse(
            "已经是亚光速 → 不要同档空操作",
            SurfaceProximity.shouldApplyForcedSublight(
                interferenceActive = true,
                alreadySublight = true,
            ),
        )
        assertFalse(
            "没有干扰 → 不要乱降档",
            SurfaceProximity.shouldApplyForcedSublight(
                interferenceActive = false,
                alreadySublight = false,
            ),
        )
    }

    @Test
    fun `逃逸锥内的船头放行升档 锥外照旧锁住`() {
        // 产品要求 2026-11-03：干扰范围内背对星体 60° 全角（半角 30°）允许无限加速。
        assertTrue(
            "正背对天体（内积 1）当然在锥内",
            SurfaceProximity.isInEscapeCone(1.0),
        )
        assertTrue(
            "正好在 30° 边界上必须算锥内",
            SurfaceProximity.isInEscapeCone(kotlin.math.cos(Math.toRadians(30.0))),
        )
        assertFalse(
            "31° 就出锥",
            SurfaceProximity.isInEscapeCone(kotlin.math.cos(Math.toRadians(31.0))),
        )
        assertFalse(
            "非有限值一律不放行（宁可锁住）",
            SurfaceProximity.isInEscapeCone(Double.NaN),
        )
        assertFalse(
            "船头朝天体（内积 −1）绝不放行",
            SurfaceProximity.isInEscapeCone(-1.0),
        )
    }

    @Test
    fun `逃逸锥只放行升档 不改锁存回滞`() {
        val inside = Math.toRadians(80.0) // 已进入干扰
        assertTrue(
            "锥外：锁存成立 → 挡升档",
            SurfaceProximity.upshiftLockedThisFrame(inside, latched = true, escapeCone = false),
        )
        assertFalse(
            "锥内：放行升档",
            SurfaceProximity.upshiftLockedThisFrame(inside, latched = true, escapeCone = true),
        )
        assertTrue(
            "原始锁存不受朝向影响（回滞不能被转身重置）",
            SurfaceProximity.blocksUpshift(inside, latched = true),
        )
    }

    @Test
    fun `逃逸锥内不强制退超巡 触地仍另算`() {
        assertTrue(
            "干扰 + 锥外 → 压回亚光速",
            SurfaceProximity.shouldForceSublightInCone(
                interferenceActive = true,
                escapeCone = false,
            ),
        )
        assertFalse(
            "干扰 + 锥内 → 不压档（否则升档当帧被打回）",
            SurfaceProximity.shouldForceSublightInCone(
                interferenceActive = true,
                escapeCone = true,
            ),
        )
        assertFalse(
            "没有干扰 → 不压档",
            SurfaceProximity.shouldForceSublightInCone(
                interferenceActive = false,
                escapeCone = false,
            ),
        )
    }

    @Test
    fun `逃逸锥内积按船位减去天体中心算`() {
        // 船在天体 +X 方向 2 AU 处，船头 +X（背离天体）→ 内积 1
        val dotAway =
            SurfaceProximity.escapeConeDot(
                headingX = 1.0,
                headingY = 0.0,
                headingZ = 0.0,
                shipAu = com.spacetraveler.math.DoubleVec3(2.0, 0.0, 0.0),
                bodyCenterAu = com.spacetraveler.math.DoubleVec3(0.0, 0.0, 0.0),
            )
        assertEquals(1.0, dotAway, 1e-12)
        // 船头 −X（朝天体）→ 内积 −1
        val dotToward =
            SurfaceProximity.escapeConeDot(
                headingX = -1.0,
                headingY = 0.0,
                headingZ = 0.0,
                shipAu = com.spacetraveler.math.DoubleVec3(2.0, 0.0, 0.0),
                bodyCenterAu = com.spacetraveler.math.DoubleVec3(0.0, 0.0, 0.0),
            )
        assertEquals(-1.0, dotToward, 1e-12)
        // 船位与天体中心重合：没有"背离"方向 → 判不在锥内
        val degenerate =
            SurfaceProximity.escapeConeDot(
                headingX = 1.0,
                headingY = 0.0,
                headingZ = 0.0,
                shipAu = com.spacetraveler.math.DoubleVec3(0.0, 0.0, 0.0),
                bodyCenterAu = com.spacetraveler.math.DoubleVec3(0.0, 0.0, 0.0),
            )
        assertFalse(
            "重合时不能放行",
            SurfaceProximity.isInEscapeCone(degenerate),
        )
    }

    @Test
    fun `强制降档阈值等于145度全视野的一半`() {
        // 负责人给的判据原话：「天体占据 145 度视野」→ 半角 72.5°。
        assertEquals(72.5, SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG, 1e-9)
        assertEquals(
            Math.toRadians(72.5),
            SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_RAD,
            1e-12,
        )
        val threshold = SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_RAD
        assertTrue("恰好等于阈值就必须退超巡", SurfaceProximity.shouldForceSublight(threshold))
        assertTrue("更大当然也退", SurfaceProximity.shouldForceSublight(Math.toRadians(85.0)))
        assertFalse("差一点点不退", SurfaceProximity.shouldForceSublight(threshold * 0.999))
        assertFalse("无穷小的角不退", SurfaceProximity.shouldForceSublight(0.0))
        assertFalse("NaN 不退（宁可放过也不要卡死）", SurfaceProximity.shouldForceSublight(Double.NaN))
    }

    @Test
    fun `解锁角小于退出角 形成回滞`() {
        // 同一个角退出又立刻可升档 = 规则自相矛盾（推一次杆就抵消了干扰）。
        assertTrue(
            "解锁角必须严格小于退出角",
            SurfaceProximity.CRUISE_REARM_HALF_ANGLE_DEG < SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_DEG,
        )
        assertEquals("解锁角取 T1-T2 分带边界 60°", 60.0, SurfaceProximity.CRUISE_REARM_HALF_ANGLE_DEG, 1e-9)
    }

    @Test
    fun `退出壳半径等于半径除以sin阈值`() {
        // 壳距 d = R / sin(72.5°) ⇒ 那里的物理半角正好是 72.5°
        val radiusAu = 0.00465
        val inside = SystemCruiseState(0.0, 0.0, -radiusAu * 1.01)
        val clamped = SurfaceProximity.clampOutsideCruiseShell(inside, Vec3.ZERO, radiusAu)
        val shell = radiusAu / kotlin.math.sin(SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_RAD)
        assertEquals(shell, clamped.distanceToStarAu(), 1e-9)
        // 壳外不动
        val outside = SystemCruiseState(0.0, 0.0, -shell * 2.0)
        assertEquals(outside.zAu, SurfaceProximity.clampOutsideCruiseShell(outside, Vec3.ZERO, radiusAu).zAu, 0.0)
    }

    @Test
    fun `穿入主星后刷回到半径加间隙`() {
        val radius = 0.00465
        val inside = SystemCruiseState(0.0, 0.0, -radius * 0.5)
        val snapped = SurfaceProximity.snapOutsideStar(inside, radius)
        val minD = radius + SurfaceProximity.clearanceAu(radius)
        assertEquals(minD, snapped.distanceToStarAu(), 1e-9)
        assertTrue(snapped.zAu < 0.0)
    }

    @Test
    fun `已在间隙外不移动`() {
        val radius = 0.01
        val far = SystemCruiseState.dockedAt(0.05)
        val snapped = SurfaceProximity.snapOutsideStar(far, radius)
        assertEquals(far.xAu, snapped.xAu, 0.0)
        assertEquals(far.yAu, snapped.yAu, 0.0)
        assertEquals(far.zAu, snapped.zAu, 0.0)
    }

    @Test
    fun `相对行星中心刷回`() {
        val planet = Vec3(0.2f, 0f, 0f)
        val radius = 0.001
        val cruise = SystemCruiseState(0.2, 0.0, 0.0) // 正好在球心
        val snapped = SurfaceProximity.snapOutsideBody(cruise, planet, radius)
        val dx = snapped.xAu - planet.x
        val dy = snapped.yAu - planet.y
        val dz = snapped.zAu - planet.z
        val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        assertEquals(radius + SurfaceProximity.clearanceAu(radius), dist, 1e-9)
    }

    @Test
    fun `间隙判定在clearance内为真`() {
        val radius = 0.01
        val clearance = SurfaceProximity.clearanceAu(radius)
        assertTrue(SurfaceProximity.shouldSnapToSurface(clearance * 0.5, radius))
        assertFalse(SurfaceProximity.shouldSnapToSurface(clearance * 2.0, radius))
    }

    // ---- BUG-0201：无高度场天体的安全壳刷回必须"带位移" ----

    @Test
    fun `安全壳_停在壳面上不刷回_否则每帧卡住船`() {
        // 黑洞场景（2026-11-25 实测）：刷回到 R + clearance 之后，下一帧离面高度
        // **恰好等于** clearance。旧判据 `<=` 仍然成立 ⇒ 每帧刷回 + 每帧 haltForwardSpeed
        // ⇒ 速度钉在 2.6 km/s；13 s 内 241 行「贴到地板」。
        val radius = 1.0e-8
        val clearance = SurfaceProximity.clearanceAu(radius)
        assertFalse(
            "恰好在壳面上 = 没有可纠正的量",
            SurfaceProximity.shouldSnapToClearanceShell(clearance, radius),
        )
    }

    @Test
    fun `安全壳_本帧终点进壳内则刷回`() {
        val radius = 1.0e-8
        val clearance = SurfaceProximity.clearanceAu(radius)
        assertTrue(
            "终点严格低于壳面：真的撞进去了",
            SurfaceProximity.shouldSnapToClearanceShell(clearance * 0.5, radius),
        )
        assertTrue(
            "调试摆位把船摆在壳内（`bh` 就是这样进来的）",
            SurfaceProximity.shouldSnapToClearanceShell(clearance * 0.05, radius),
        )
    }

    @Test
    fun `安全壳_本帧已离开则不刷回_不要按住正在飞的船`() {
        val radius = 1.0e-8
        val clearance = SurfaceProximity.clearanceAu(radius)
        assertFalse(
            "终点在壳外",
            SurfaceProximity.shouldSnapToClearanceShell(clearance * 3.0, radius),
        )
        assertFalse(
            "终点刚过壳面 1 m 以内（容差内视为已在外）",
            SurfaceProximity.shouldSnapToClearanceShell(clearance + 1.0 / SurfaceProximity.METERS_PER_AU * 0.5, radius),
        )
        assertFalse(
            "非有限值不刷",
            SurfaceProximity.shouldSnapToClearanceShell(Double.NaN, radius),
        )
        assertFalse(
            "半径非法不刷",
            SurfaceProximity.shouldSnapToClearanceShell(0.0, 0.0),
        )
    }

    @Test
    fun `干扰范围内禁止升档_锁存到解锁角才恢复`() {
        val exit = SurfaceProximity.CRUISE_EXIT_HALF_ANGLE_RAD
        val rearm = SurfaceProximity.CRUISE_REARM_HALF_ANGLE_RAD
        // 未锁存：只有到了退出角才禁止（这一帧本来就会被踢出超巡）
        assertTrue("到达退出角就锁", SurfaceProximity.blocksUpshift(exit, latched = false))
        assertFalse("退出角以下不锁", SurfaceProximity.blocksUpshift(exit * 0.9, latched = false))
        // 已锁存：一路禁到解锁角
        val between = (exit + rearm) / 2.0
        assertTrue("退出角与解锁角之间仍然锁着", SurfaceProximity.blocksUpshift(between, latched = true))
        assertTrue("恰在退出角也锁", SurfaceProximity.blocksUpshift(exit, latched = true))
        assertTrue("刚过解锁角还锁", SurfaceProximity.blocksUpshift(rearm * 1.001, latched = true))
        assertFalse("到解锁角就恢复", SurfaceProximity.blocksUpshift(rearm, latched = true))
        assertFalse("更远当然恢复", SurfaceProximity.blocksUpshift(0.0, latched = true))
        // 非有限值保留原状态（不要因为一次 NaN 就把玩家永久锁住或永久放开）
        assertTrue("NaN 保持锁存", SurfaceProximity.blocksUpshift(Double.NaN, latched = true))
        assertFalse("NaN 且未锁存则放开（宁可放过也不要卡死）", SurfaceProximity.blocksUpshift(Double.NaN, latched = false))
    }

    @Test
    fun `最近高度取所有天体里的最小值`() {
        assertEquals(0.5, SurfaceProximity.nearestSurfaceAltitudeAu(listOf(3.0, 0.5, 2.0)), 1e-12)
        assertEquals(
            "空列表 = 不在任何系统旁，不锁",
            Double.POSITIVE_INFINITY,
            SurfaceProximity.nearestSurfaceAltitudeAu(emptyList()),
            0.0,
        )
    }
}
