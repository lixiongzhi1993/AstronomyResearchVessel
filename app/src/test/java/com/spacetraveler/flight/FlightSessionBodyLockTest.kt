package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpTargeting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.FlightQuat

/**
 * "锁定目标按速度层级分类"的单测（负责人 2026-11-01 明确要求）。
 *
 * ## 规则（这条测试锁的就是它）
 *
 * | 档位 | 先锁什么 | 锥内没有时 |
 * | --- | --- | --- |
 * | 亚光速 / 行星系超巡 | **本系星体**（恒星 / 行星，8° 锥） | 退到上层结构（恒星系 / 星系 / 团） |
 * | 跃迁三档 | 只锁上层结构 | — |
 *
 * ## 为什么要专门守"跃迁档不吃星体"
 *
 * 星体只能锁定、不能跃迁（没有落点语义）。如果跃迁档还留着星体锁，
 * 推到底就会进入"跃迁到一颗行星"的分支 —— 到站后所在层级算不出来、
 * 倒计时按 AU 距离瞬间走完。这条路径用肉眼几乎测不到，只能靠单测。
 */
class FlightSessionBodyLockTest {

    private val frame = 1f / 60f
    private val forward = Vec3(0f, 0f, -1f)

    /** 当前所在层级：某个星系里的某个恒星系旁（决定"本系"是谁）。 */
    private val inSystem = WarpLocation(clusterId = "C1", galaxyId = "G1", systemId = "S1")

    /** 偏 [degrees] 度的方向（绕 +Y 旋转正前方）。 */
    private fun offAxis(degrees: Float): Vec3 =
        FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(degrees.toDouble()).toFloat()).rotate(forward)

    /** 本系恒星（正前方 0°）。 */
    private fun star(direction: Vec3 = forward): WarpTarget =
        WarpTarget(
            id = "S1 A",
            name = "S1 A",
            kind = WarpTargetKind.STAR,
            direction = direction,
            distanceLightYears = 1.0e-4,
            parentId = "S1",
        )

    /** 本系行星（默认偏 6°，在 8° 瞄准锥内）。 */
    private fun planet(degrees: Float = 6f): WarpTarget =
        WarpTarget(
            id = "S1 b",
            name = "S1 b",
            kind = WarpTargetKind.PLANET,
            direction = offAxis(degrees),
            distanceLightYears = 6.6e-6,
            parentId = "S1",
            orbitalRadiusAu = 0.42,
        )

    /** 同一星系里的另一个恒星系（正前方，是"上层结构"的候选）。 */
    private fun siblingSystem(direction: Vec3 = forward): WarpTarget =
        WarpTarget(
            id = "S2",
            name = "另一个恒星系",
            kind = WarpTargetKind.PLANETARY_SYSTEM,
            direction = direction,
            distanceLightYears = 3.0,
            parentId = "G1",
        )

    /** 把杆推到底并手动锁定候选，再推进到充能相位（与 `FlightSessionWarpTest` 同一手法）。 */
    private fun FlightSession.runUntilCharging(limitFrames: Int = 2_000): Int {
        if (warpTarget() == null) {
            advanceBy(frame)
            lockHeadingCandidate()
        }
        setThrottleLever(1f)
        var frames = 0
        while (warp.phase != WarpPhase.CHARGING && frames < limitFrames) {
            advanceBy(frame)
            frames++
        }
        return frames
    }

    /** 算一帧候选并手动锁定它（2026-11-08 起锁定全手动）。 */
    private fun FlightSession.lockHeading(): WarpTarget? {
        advanceBy(frame)
        return if (lockHeadingCandidate()) warpTarget() else null
    }

    @Test
    fun `低速档先候选本系恒星而不是上层结构`() {
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(siblingSystem())),
                initialLocation = inSystem,
            )
        session.setSystemBodies(listOf(star()))
        session.advanceBy(frame)
        assertEquals("正对着主星时候选应该是它", WarpTargetKind.STAR, session.headingCandidate?.target?.kind)
        assertNull("候选不等于锁定（导航球不再自动锁定）", session.warpTarget())
        assertEquals("点按钮锁到的就是候选", WarpTargetKind.STAR, session.lockHeading()?.kind)
    }

    @Test
    fun `行星在瞄准锥内时也能成为候选`() {
        // 恒星偏 30°（锥外）、行星偏 6°（锥内）：候选应该是行星
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(siblingSystem(offAxis(40f)))),
                initialLocation = inSystem,
            )
        session.setSystemBodies(listOf(star(offAxis(30f)), planet(6f)))
        session.advanceBy(frame)
        assertEquals("S1 b", session.headingCandidate?.target?.id)
        assertNull("没点锁定就不该锁上", session.warpTarget())
        assertEquals("S1 b", session.lockHeading()?.id)
    }

    @Test
    fun `星体全在瞄准锥外时候选退回上层结构`() {
        // 恒星 20°、行星 30°，都出了 8° 锥；上层结构在正前方
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(siblingSystem())),
                initialLocation = inSystem,
            )
        session.setSystemBodies(listOf(star(offAxis(20f)), planet(30f)))
        session.advanceBy(frame)
        assertEquals(
            "锥内没有星体时候选该是上层结构",
            WarpTargetKind.PLANETARY_SYSTEM,
            session.headingCandidate?.target?.kind,
        )
        assertEquals("S2", session.headingCandidate?.target?.id)
        assertEquals("点按钮锁到的是同一个", "S2", session.lockHeading()?.id)
    }

    @Test
    fun `星体没有兜底锥`() {
        // 星体偏 20°：结构目标的兜底锥（60°）能锁到，星体不行 ——
        // 否则"刚抵达、正对主星"时会永远锁着主星，想跃迁出本系必须先转 60°
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(siblingSystem(offAxis(15f)))),
                initialLocation = inSystem,
            )
        session.setSystemBodies(listOf(star(offAxis(20f))))
        session.advanceBy(frame)
        assertEquals(WarpTargetKind.PLANETARY_SYSTEM, session.headingCandidate?.target?.kind)
        assertTrue("上层结构这一条应标记为兜底捕获", session.headingCandidate?.viaFallback ?: false)
    }

    @Test
    fun `跃迁档的候选只有上层结构`() {
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(siblingSystem())),
                initialLocation = inSystem,
            )
        session.setSystemBodies(listOf(star()))
        // 直接落到跃迁档（产品代码里由档位状态机做，这里用调试入口）
        session.setTier(ThrottleTier.JUMP_STELLAR)
        session.advanceBy(frame)
        assertEquals(
            "跃迁档的候选必须只认上层结构",
            WarpTargetKind.PLANETARY_SYSTEM,
            session.headingCandidate?.target?.kind,
        )
        assertEquals("锁到的也是它", "S2", session.lockHeading()?.id)
    }

    @Test
    fun `锁着星体时推满油门不会跃迁`() {
        // 星体只能锁定、不能当跃迁落点。全手动锁定下**不替玩家换目标**：
        // 档位停在原处，HUD 那行"已锁定 X（星体，不参与跃迁）"就是原因说明。
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(siblingSystem())),
                initialLocation = inSystem,
            )
        session.setSystemBodies(listOf(star()))
        assertEquals("先锁主星", WarpTargetKind.STAR, session.lockHeading()?.kind)

        val frames = session.runUntilCharging(limitFrames = 600)
        assertEquals("星体锁不该进充能（跑了 $frames 帧）", WarpPhase.IDLE, session.warp.phase)
        assertEquals("档位应停在超巡", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("而且不替玩家换目标", WarpTargetKind.STAR, session.warpTarget()?.kind)
    }

    @Test
    fun `解锁后锁定上层结构才开始充能`() {
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(siblingSystem())),
                initialLocation = inSystem,
            )
        session.setSystemBodies(listOf(star()))
        assertEquals("先锁主星", WarpTargetKind.STAR, session.lockHeading()?.kind)
        assertTrue("玩家解除锁定", session.clearWarpTarget())

        // 转开一点不再对着主星：候选换成上层结构（这里直接用导航页那条路锁定）
        assertTrue("锁定同星系里的另一个恒星系", session.lockTarget(siblingSystem()))
        session.runUntilCharging()
        assertEquals("换锁后才有充能", WarpPhase.CHARGING, session.warp.phase)
        assertEquals("充能的目标是那个恒星系", "S2", session.warpTarget()?.id)
    }

    @Test
    fun `只有距离与方向刷新时不清掉玩家刚锁的星体`() {
        // BUG-0018：巡航 / 到站流程每帧都会调 setSystemBodies 刷新星体方向与距离。
        // 若按"整条记录变了就算换表"，玩家在导航页或 HUD 里锁上的行星下一帧就被清掉
        // （日志表现：注视锁定后 25 ms 出现"清空（所在=恒星系旁）"）。
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(siblingSystem(offAxis(40f)))),
                initialLocation = inSystem,
            )
        val locked = planet(6f)
        session.setSystemBodies(listOf(star(offAxis(30f)), locked))
        assertEquals("先点锁定锁住行星", "S1 b", session.lockHeading()?.id)

        // 下一帧：同一批 id，只有距离 / 方向随船位变了
        session.setSystemBodies(
            listOf(
                star(offAxis(30f)).copy(distanceLightYears = 1.1e-4),
                locked.copy(direction = offAxis(7f), distanceLightYears = 6.7e-6),
            ),
        )
        assertEquals("同一批星体刷新距离不能清掉锁定", "S1 b", session.warpTarget()?.id)

        // 空表 → 非空（刚抵达）：也算换表，允许清
        session.setSystemBodies(emptyList())
        assertNull("换层级（空表）要作废星体锁", session.warpTarget())
    }

    @Test
    fun `锁着的星体方向与距离必须跟着船位每帧刷新`() {
        // BUG-0063：星体表每帧刷新，但锁住的那份 `WarpTarget` 是锁定那一刻的快照 ——
        // 目标光点钉在球面上不再移动，HUD 的"偏 X°"也冻住
        // （实测船位从 352 AU 飞到 363 AU，读数一位没变）。
        // 这条锁守的是：同一 id 刷新时，**锁的几何**也要换成这一帧的。
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(siblingSystem(offAxis(45f)))),
                initialLocation = inSystem,
            )
        val locked = planet(6f)
        session.setSystemBodies(listOf(star(offAxis(30f)), locked))
        assertEquals("先锁住行星", "S1 b", session.lockHeading()?.id)

        // 船飞出去了：同一颗行星的相对方向与距离都变了
        val moved = locked.copy(direction = offAxis(40f), distanceLightYears = 9.9e-6)
        session.setSystemBodies(listOf(star(offAxis(30f)), moved))

        val refreshed = session.warpTarget()
        assertEquals("锁不能丢", "S1 b", refreshed?.id)
        val expected = offAxis(40f)
        val dot = Vec3.dot(refreshed!!.direction, expected).coerceIn(-1f, 1f)
        val offDegrees = Math.toDegrees(Math.acos(dot.toDouble())).toFloat()
        assertTrue(
            "锁定方向必须等于这一帧星体表里的方向，实际差 ${"%.2f".format(offDegrees)}°",
            offDegrees < 0.5f,
        )
        assertEquals(
            "锁定距离必须等于这一帧星体表里的距离",
            9.9e-6,
            refreshed.distanceLightYears,
            1e-12,
        )
    }

    @Test
    fun `列表直接锁定后下一帧不被候选顶掉`() {
        // 导航页 / HUD 的行锁定走 lockTarget（不靠瞄准锥）。
        // 候选每帧都会重算，但**只读**：锁住的目标不该被"船头对着的别的东西"顶掉。
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(siblingSystem())),
                initialLocation = inSystem,
            )
        session.setSystemBodies(listOf(star(offAxis(35f)), planet(30f)))
        assertTrue("列表锁定应该成功", session.lockTarget(planet(30f)))

        session.advanceBy(frame)
        assertEquals("列表锁定的目标不该被候选重算顶掉", "S1 b", session.warpTarget()?.id)
        assertEquals(
            "候选是船头正对着的那个结构目标（星体都在 8° 锥外），与锁定各行其是一点都不矛盾",
            WarpTargetKind.PLANETARY_SYSTEM,
            session.headingCandidate?.target?.kind,
        )
    }

    @Test
    fun `换系统会把旧的星体锁作废`() {
        val session =
            FlightSession(
                targeting = WarpTargeting(listOf(siblingSystem(offAxis(45f)))),
                initialLocation = inSystem,
            )
        session.setSystemBodies(listOf(star()))
        assertEquals(WarpTargetKind.STAR, session.lockHeading()?.kind)

        // 抵达别的系统：星体表换掉，旧锁必须立刻消失（下一帧会按新表重锁）
        session.setSystemBodies(listOf(star().copy(id = "S9 A", name = "S9 A", direction = offAxis(50f))))
        assertNotEquals(
            "旧系统的主星不能再挂在锁定里",
            "S1 A",
            session.warpTarget()?.id,
        )
        assertNull("新表里的星体都在锥外，这一帧应该没有目标", session.warpTarget())
    }
}
