package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpTargeting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.FlightQuat

/**
 * "推满油门但没锁目标"时的**自动锁定**（2026-11-13 负责人决定恢复）。
 *
 * ## 为什么单独一份测试
 *
 * 这段逻辑只改了一行（`advanceTier` 里 `!warp.hasTarget` 时补一次 `lockHeadingCandidate`），
 * 但它同时压在三条既有规则上，任何一条被碰坏都只在**手感**上体现、单测发现不了：
 *
 * | 规则 | 被破坏后的症状 |
 * | --- | --- |
 * | 候选只读、锁定才写 | 玩家一转头目标就变，平板"锁定"按钮形同虚设 |
 * | 手动锁优先 | 玩家锁的星系在推杆瞬间被换成船头那颗行星 |
 * | 只在 `IDLE` 可换锁 | 充能 / 跃迁途中再推一次杆就换目标，飞到别处 |
 */
class FlightSessionAutoLockTest {

    /** 模拟 60 fps 的一帧。 */
    private val frame = 1f / 60f

    /** 船头正前方（−Z）的一个星系团目标：远到不会"一入档就到站"。 */
    private fun clusterAhead(distanceLightYears: Double = 1.0e8): WarpTarget =
        WarpTarget(
            id = "cluster:ahead",
            name = "正前方团",
            kind = WarpTargetKind.GALAXY_CLUSTER,
            direction = Vec3(0f, 0f, -1f),
            distanceLightYears = distanceLightYears,
        )

    /** 偏 20° 的另一个团：用来验"手动锁的不会被船头候选顶掉"。 */
    private fun clusterSide(degrees: Float): WarpTarget =
        WarpTarget(
            id = "cluster:side$degrees",
            name = "偏 ${degrees}° 团",
            kind = WarpTargetKind.GALAXY_CLUSTER,
            direction = FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(degrees.toDouble()).toFloat())
                .rotate(Vec3(0f, 0f, -1f)),
            distanceLightYears = 1.0e8,
        )

    /** 推进到相位变成 [phase]（或到帧上限）。 */
    private fun FlightSession.runUntilPhase(phase: WarpPhase, limitFrames: Int = 2_000): Int {
        var frames = 0
        while (warp.phase != phase && frames < limitFrames) {
            advanceBy(frame)
            frames++
        }
        return frames
    }

    @Test
    fun `推满油门而没锁目标时会自动锁定船头候选`() {
        val session = FlightSession(targeting = WarpTargeting(listOf(clusterAhead())), initialLocation = WarpLocation())
        // 前提：一帧之后只有候选，没有锁定
        session.advanceBy(frame)
        assertNull("推杆之前不该自己锁上", session.warpTarget())
        assertEquals("正前方的团应是候选", "cluster:ahead", session.headingCandidate?.target?.id)

        session.setThrottleLever(1f)
        val frames = session.runUntilPhase(WarpPhase.CHARGING)
        assertEquals("应该自动锁定并进入充能，实际 ${session.warp.phase}（$frames 帧）", WarpPhase.CHARGING, session.warp.phase)
        assertNotNull("锁定必须有目标", session.warpTarget())
        assertEquals(
            "自动锁定的就是船头候选（与平板按钮同一份判据）",
            session.headingCandidate?.target?.id,
            session.warpTarget()?.id,
        )
    }

    @Test
    fun `手动锁定的目标不会被自动锁定顶掉`() {
        // 船头正前方是 A，手动锁的是偏 20° 的 B。推杆时必须继续飞 B
        val ahead = clusterAhead()
        val side = clusterSide(20f)
        val session = FlightSession(targeting = WarpTargeting(listOf(ahead, side)), initialLocation = WarpLocation())
        session.advanceBy(frame)
        assertEquals("前提：船头候选是 A", ahead.id, session.headingCandidate?.target?.id)
        assertEquals("手动锁 B", side.id, session.lockHeadingOf(side)?.id)

        session.setThrottleLever(1f)
        session.runUntilPhase(WarpPhase.CHARGING)
        assertEquals("锁定目标必须仍是手动锁的那个", side.id, session.warpTarget()?.id)
    }

    @Test
    fun `船头没有候选时推满油门只停在超巡`() {
        // 90° 外：连 60° 兜底锥都不在，所以既没有候选也没有可锁的
        val session = FlightSession(targeting = WarpTargeting(listOf(clusterSide(90f))), initialLocation = WarpLocation())
        session.setThrottleLever(1f)
        // 亚光速 → 超巡需要几秒；给 5 s 足够越过任何一次充能尝试
        repeat(300) { session.advanceBy(frame) }
        assertNull("没有候选就不该凭空锁一个", session.warpTarget())
        assertEquals("档位只能停在超巡（充能需要目标）", ThrottleTier.SUPERCRUISE, session.tier())
        assertEquals("相位必须仍是 IDLE", WarpPhase.IDLE, session.warp.phase)
    }

    /**
     * 直接锁一个**指定**目标（绕开候选）：本测试要验的是"手动锁优先"，
     * 而候选只能从船头算出来，锁不到别的方向。
     *
     * @return 锁上的目标；被拒时 `null`
     */
    private fun FlightSession.lockHeadingOf(target: WarpTarget): WarpTarget? =
        if (lockTarget(target)) warpTarget() else null
}
