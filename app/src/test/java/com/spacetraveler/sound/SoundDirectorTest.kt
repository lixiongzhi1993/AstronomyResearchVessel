package com.spacetraveler.sound

import com.spacetraveler.autopilot.SurfacePhase
import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **飞行音效状态机**的回归锁（需求 2026-12-09 第 1–6、8 条）。
 *
 * 每条用例对应需求里的一句话，命名直接用需求编号：
 * 这样"第 4 条口径改了"时改哪条用例是一眼可见的，而不是靠回忆。
 *
 * 全部用例都只喂纯数据，不需要 `Stage`、不需要出声 —— 这是把"判定"与"播放"
 * 拆开之后换来的测试面（`modular-decoupling.mdc` §四）。
 */
class SoundDirectorTest {

    /**
     * 造一帧"安静的亚光速巡航"快照，用例只改自己关心的那几项。
     *
     * @param now 帧时钟（秒）
     */
    private fun frame(
        now: Double = 100.0,
        phase: SurfacePhase = SurfacePhase.IDLE,
        tier: ThrottleTier = ThrottleTier.SUBLIGHT,
        speed: Double = 50.0,
        systemId: String? = "sys-a",
    ) = SoundFrame(
        nowSeconds = now,
        surfacePhase = phase,
        tier = tier,
        forwardSpeedKmPerSecond = speed,
        systemId = systemId,
    )

    /** 首帧只建立基线：任何音效都不许"因为刚打开 app 就响一次"。 */
    @Test
    fun firstFramePlaysNothing() {
        val director = SoundDirector()
        assertTrue(director.update(frame()).isEmpty())
    }

    /** 需求第 1 条前半句：停靠 → 起飞，起播循环。 */
    @Test
    fun takeoffStartsLoopOnPhaseEnter() {
        val director = SoundDirector()
        director.update(frame(phase = SurfacePhase.DOCKED))
        val actions = director.update(frame(now = 101.0, phase = SurfacePhase.TAKEOFF, speed = 0.0))
        assertEquals(listOf(SoundAction.Play(SoundCue.TAKEOFF_LOOP)), actions)
    }

    /** 需求第 1 条后半句：起飞结束（回到 IDLE）先停循环、再补"起飞完成"。 */
    @Test
    fun takeoffEndStopsLoopAndPlaysFinishCue() {
        val director = SoundDirector()
        director.update(frame(phase = SurfacePhase.DOCKED))
        director.update(frame(now = 101.0, phase = SurfacePhase.TAKEOFF, speed = 5.0))
        val actions = director.update(frame(now = 120.0, phase = SurfacePhase.IDLE, speed = 30.0))
        assertEquals(
            listOf(
                SoundAction.Stop(SoundCue.TAKEOFF_LOOP),
                SoundAction.Play(SoundCue.TAKEOFF_END),
            ),
            actions,
        )
    }

    /** 起飞被打断（回到 DOCKED）只收循环，不播"起飞完成"。 */
    @Test
    fun interruptedTakeoffDoesNotPlayFinishCue() {
        val director = SoundDirector()
        director.update(frame(phase = SurfacePhase.DOCKED))
        director.update(frame(now = 101.0, phase = SurfacePhase.TAKEOFF, speed = 0.0))
        val actions = director.update(frame(now = 104.0, phase = SurfacePhase.DOCKED, speed = 0.0))
        assertEquals(listOf(SoundAction.Stop(SoundCue.TAKEOFF_LOOP)), actions)
    }

    /** 需求第 2 条：降落到停靠到位时播一次。 */
    @Test
    fun landingPlaysOnDockedEntry() {
        val director = SoundDirector()
        director.update(frame(phase = SurfacePhase.DESCENT))
        val actions = director.update(frame(now = 102.0, phase = SurfacePhase.DOCKED, speed = 0.0))
        assertEquals(listOf(SoundAction.Play(SoundCue.LANDING)), actions)
    }

    /** 需求第 4 条（开发人员 2026-12-09 钉的口径）：亚光速 → 行星系超巡 播巡航。 */
    @Test
    fun cruisePlaysOnEnteringSupercruise() {
        val director = SoundDirector()
        director.update(frame(tier = ThrottleTier.SUBLIGHT))
        val actions = director.update(frame(now = 101.0, tier = ThrottleTier.SUPERCRUISE))
        assertEquals(listOf(SoundAction.Play(SoundCue.CRUISE)), actions)
    }

    /** 需求第 5 条：升进跃迁档播"跃迁升挡"。 */
    @Test
    fun warpUpshiftPlaysOnEnteringJumpTier() {
        val director = SoundDirector()
        director.update(frame(tier = ThrottleTier.SUPERCRUISE))
        val actions = director.update(frame(now = 101.0, tier = ThrottleTier.JUMP_STELLAR))
        assertEquals(listOf(SoundAction.Play(SoundCue.WARP_UPSHIFT)), actions)
    }

    /** 需求第 6 条：回落档位播"降档"。 */
    @Test
    fun downshiftPlaysOnLowerTier() {
        val director = SoundDirector()
        director.update(frame(tier = ThrottleTier.SUPERCRUISE))
        val actions = director.update(frame(now = 101.0, tier = ThrottleTier.SUBLIGHT))
        assertEquals(listOf(SoundAction.Play(SoundCue.DOWNSHIFT)), actions)
    }

    /** 需求第 8 条：进入新行星系播"跃迁抵达急停"，**并且**同一帧不再叠一条降档。 */
    @Test
    fun arrivalPlaysArrivalCueAndSuppressesDownshift() {
        val director = SoundDirector()
        director.update(frame(tier = ThrottleTier.JUMP_STELLAR, systemId = "sys-a"))
        val actions =
            director.update(
                frame(now = 102.0, tier = ThrottleTier.SUPERCRUISE, systemId = "sys-b"),
            )
        assertEquals(listOf(SoundAction.Play(SoundCue.WARP_ARRIVAL)), actions)
        assertFalse(actions.any { it == SoundAction.Play(SoundCue.DOWNSHIFT) })
    }

    /** 需求第 3 条：飞行态下速度从 0 起速播"飞船启动"一次。 */
    @Test
    fun shipStartPlaysWhenLeavingZeroSpeed() {
        val director = SoundDirector()
        director.update(frame(speed = 0.0))
        val actions = director.update(frame(now = 101.0, speed = 2.0))
        assertEquals(listOf(SoundAction.Play(SoundCue.SHIP_START)), actions)
    }

    /** 需求第 3 条括号里的"不含起飞 / 降落"：地表相位不是 IDLE 时不播启动音。 */
    @Test
    fun shipStartSuppressedDuringSurfaceFlow() {
        val director = SoundDirector()
        director.update(frame(speed = 0.0, phase = SurfacePhase.APPROACH))
        assertTrue(director.update(frame(now = 101.0, speed = 2.0, phase = SurfacePhase.APPROACH)).isEmpty())
    }

    /**
     * 需求 2026-12-10 第 1 条：启动音与 `CA` 抖动**同一个窗口** —— 起播 2.0 s 后必须停。
     *
     * `sfx_ship_start.ogg` 素材 4.0 s，不停就会比震动多响一倍时长。
     */
    @Test
    fun shipStartStopsWhenShakeWindowEnds() {
        val director = SoundDirector()
        director.update(frame(speed = 0.0))
        assertEquals(
            listOf(SoundAction.Play(SoundCue.SHIP_START)),
            director.update(frame(now = 101.0, speed = 2.0)),
        )
        assertTrue("窗口内不许提前停", director.update(frame(now = 102.0, speed = 10.0)).isEmpty())
        assertEquals(
            "2.0 s 到点必须停",
            listOf(SoundAction.Stop(SoundCue.SHIP_START)),
            director.update(frame(now = 103.0, speed = 10.0)),
        )
        assertTrue("停止只产出一次", director.update(frame(now = 103.1, speed = 10.0)).isEmpty())
    }

    /**
     * 推杆在 0 附近来回晃：**每一次**跨越都与抖动同帧起播。
     *
     * 旧实现有 2 s 冷却，会把第二次起播压掉 —— 那正是"船在震、没有声音"的形态（需求第 1 条）。
     */
    @Test
    fun shipStartFollowsEveryZeroCrossing() {
        val director = SoundDirector()
        director.update(frame(speed = 0.0))
        assertEquals(
            listOf(SoundAction.Play(SoundCue.SHIP_START)),
            director.update(frame(now = 101.0, speed = 2.0)),
        )
        assertEquals(
            "0.2 s 后停回 0 也必须再响一次",
            listOf(SoundAction.Play(SoundCue.SHIP_START)),
            director.update(frame(now = 101.2, speed = 0.0)),
        )
    }

    /** 起飞循环是唯一循环素材：清单里的 `loop` 标记不许被后加的音效顺手改掉。 */
    @Test
    fun onlyTakeoffLoopIsLooping() {
        assertEquals(listOf(SoundCue.TAKEOFF_LOOP), SoundCue.entries.filter { it.loop })
    }

    /** `key` 写进日志，改名等于让历史日志与脚本判据失效。 */
    @Test
    fun cueKeysAreStable() {
        assertEquals(
            listOf(
                "takeoffLoop",
                "takeoffEnd",
                "landing",
                "shipStart",
                "cruise",
                "warpUpshift",
                "downshift",
                "warpArrival",
            ),
            SoundCue.entries.map { it.key },
        )
        assertEquals(SoundCue.DOWNSHIFT, SoundCue.byKey("downshift"))
        assertEquals(null, SoundCue.byKey("nope"))
    }
}
