package com.spacetraveler.tablet

import com.spacetraveler.room.RoomScanPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 房间扫描「无墙态自愈」节拍器的纯函数测试（BUG-0313）。
 *
 * 这里钉的是**时序**，不是几何：什么时候该自动再扫一次、退避有没有生效、用完次数会不会停手。
 * 会失败的形态都很贵 ——
 * - 从不发起：玩家开局只扫到门扇时整舱停摆（HUD / 手部 / 平板抓握），要手动点「重新扫描」；
 * - 发起太急：启动期网格与平面还在初始化，每一轮都扫出同一份残缺结果，等于白烧电；
 * - 用完不停手：这间屋真的没有可装窗的墙时，每 6 s 一次扫描永远不停。
 */
class RoomScanSelfHealTest {

    private companion object {
        /** 第一档间隔（毫秒），与 `ROOM_SELF_HEAL_FIRST_DELAY_NANOS` 同值。 */
        const val FIRST_MS = 6_000L

        /** 退避上限（毫秒），与 `ROOM_SELF_HEAL_MAX_DELAY_NANOS` 同值。 */
        const val MAX_MS = 30_000L

        const val MS = 1_000_000L

        fun ms(milliseconds: Long): Long = milliseconds * MS
    }

    private fun healer(maxAttempts: Int = 3) =
        RoomScanSelfHeal(
            firstDelayNanos = ms(FIRST_MS),
            maxDelayNanos = ms(MAX_MS),
            maxAttempts = maxAttempts,
        )

    @Test
    fun `first tick only schedules without retrying`() {
        val heal = healer()

        // 刚进入无墙态：只排期。立刻重扫会撞上还在初始化的网格 / 平面，扫出来还是同一份。
        assertFalse(heal.tick(RoomScanPhase.NO_WALL, 0L))
        assertFalse(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS) - 1))
        assertTrue(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS)))
        assertEquals(1, heal.attemptsUsed())
    }

    @Test
    fun `ready resets the backoff`() {
        val heal = healer()
        heal.tick(RoomScanPhase.NO_WALL, 0L)
        assertTrue(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS)))
        assertEquals(1, heal.attemptsUsed())

        // 扫到墙了：计数与排期都清零，下次再失败时重新从第一档开始
        assertFalse(heal.tick(RoomScanPhase.READY, ms(FIRST_MS) + 1))
        assertEquals(0, heal.attemptsUsed())
        assertFalse(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS) + 2))
        assertFalse(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS * 2)))
        assertTrue(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS * 2) + ms(FIRST_MS) + 1))
    }

    @Test
    fun `scanning own retry does not reset the attempt counter`() {
        // 自己发起重扫后相位会变成 SCANNING；若在此期间清零，退避永远停在最短间隔
        val heal = healer()
        heal.tick(RoomScanPhase.NO_WALL, 0L)
        assertTrue(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS)))
        assertEquals(1, heal.attemptsUsed())

        assertFalse(heal.tick(RoomScanPhase.SCANNING, ms(FIRST_MS) + 1))
        assertEquals(1, heal.attemptsUsed())

        // 第二轮失败：上一次重扫在 6 s，间隔按 6 s × 1 排到 12 s
        assertFalse(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS * 2) - 1))
        assertTrue(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS * 2)))
        assertEquals(2, heal.attemptsUsed())
    }

    @Test
    fun `stops after the attempt budget and leaves the manual exits`() {
        val heal = healer(maxAttempts = 3)
        heal.tick(RoomScanPhase.NO_WALL, 0L)

        // 三次自动重扫：6 s（间隔 6 s）→ 12 s（间隔 12 s）→ 24 s
        assertTrue(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS)))
        assertTrue(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS * 2)))
        assertTrue(heal.tick(RoomScanPhase.NO_WALL, ms(FIRST_MS * 4)))
        assertEquals(3, heal.attemptsUsed())

        // 用完就停手：这间屋真的没有能装窗的墙，再扫一万次也一样
        assertFalse(heal.tick(RoomScanPhase.NO_WALL, ms(10 * 60 * 1000)))
        assertEquals(3, heal.attemptsUsed())
    }

    @Test
    fun `no_permission never triggers a rescan`() {
        // 没授权时重扫一定还是失败：自愈只会把玩家卡在"正在扫描"
        val heal = healer()
        assertFalse(heal.tick(RoomScanPhase.NO_PERMISSION, 0L))
        assertFalse(heal.tick(RoomScanPhase.NO_PERMISSION, ms(60_000)))
        assertEquals(0, heal.attemptsUsed())
    }

    @Test
    fun `backoff grows then stays capped`() {
        val heal = healer(maxAttempts = 10)
        assertFalse(heal.tick(RoomScanPhase.NO_WALL, 0L))

        val intervalsMs = mutableListOf<Long>()
        repeat(6) {
            val fireAt = heal.nextAttemptAtNanosOrZero()
            assertTrue("第 ${it + 1} 次应在排期时刻触发", heal.tick(RoomScanPhase.NO_WALL, fireAt))
            val after = heal.nextAttemptAtNanosOrZero()
            intervalsMs += (after - fireAt) / MS
        }

        // 6 / 12 / 18 / 24 秒递增，之后压在上限 30 s（第 5、6 档本该 30 / 36）
        assertEquals(listOf(6_000L, 12_000L, 18_000L, 24_000L, 30_000L, 30_000L), intervalsMs)
    }
}
