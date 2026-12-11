package com.spacetraveler.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 饥饿值与花蜜池的口径锁（需求 2026-12-11 第 b / 8 条）。
 *
 * 锁的是**规则**而不是某次调参：衰减速率、上限、进食不溢出、花蜜抽干后不再可喂。
 * 数值改了必须同时改这里的常量引用（它们都直接读 [CompanionHunger] / [StarNectar]）。
 */
class CompanionHungerTest {

    @Test
    fun `吃饱状态是上限且分档为吃饱`() {
        val hunger = CompanionHunger()
        assertEquals(CompanionHunger.MAX, hunger.value, 0f)
        assertEquals(CompanionHunger.Tier.FULL, hunger.tier)
        assertFalse(hunger.seeksFood)
    }

    @Test
    fun `每分钟衰减三点`() {
        val afterOneMinute = CompanionHunger(50f).decay(60f)
        assertEquals(47f, afterOneMinute.value, 1e-4f)
        val afterFiveMinutes = CompanionHunger(50f).decay(300f)
        assertEquals(35f, afterFiveMinutes.value, 1e-4f)
    }

    @Test
    fun `饿到底不会变成负数`() {
        assertEquals(0f, CompanionHunger(1f).decay(3600f).value, 0f)
    }

    @Test
    fun `暂停帧不让它更饿`() {
        assertEquals(42f, CompanionHunger(42f).decay(0f).value, 0f)
        assertEquals(42f, CompanionHunger(42f).decay(-3f).value, 0f)
    }

    @Test
    fun `分档阈值`() {
        assertEquals(CompanionHunger.Tier.FULL, CompanionHunger(80f).tier)
        assertEquals(CompanionHunger.Tier.OK, CompanionHunger(79.9f).tier)
        assertEquals(CompanionHunger.Tier.OK, CompanionHunger(50f).tier)
        assertEquals(CompanionHunger.Tier.HUNGRY, CompanionHunger(49.9f).tier)
        assertEquals(CompanionHunger.Tier.HUNGRY, CompanionHunger(20f).tier)
        assertEquals(CompanionHunger.Tier.STARVING, CompanionHunger(19.9f).tier)
    }

    @Test
    fun `饿了才会主动找吃的`() {
        assertFalse(CompanionHunger(50f).seeksFood)
        assertTrue(CompanionHunger(49f).seeksFood)
    }

    @Test
    fun `进食补满不溢出且报告实际吃掉的量`() {
        val fed = CompanionHunger(30f).feed(200f)
        assertEquals(100f, fed.hunger.value, 0f)
        assertEquals(70f, fed.consumed, 1e-4f)
    }

    @Test
    fun `已经吃饱时进食不吃掉任何花蜜`() {
        val fed = CompanionHunger(100f).feed(50f)
        assertEquals(100f, fed.hunger.value, 0f)
        assertEquals(0f, fed.consumed, 0f)
    }

    @Test
    fun `一朵花够吃两次`() {
        val nectar = StarNectar()
        assertEquals(StarNectar.CAPACITY, nectar.value, 0f)

        val first = nectar.take(70f)
        assertEquals(70f, first.given, 0f)
        assertEquals(130f, first.nectar.value, 0f)
        assertFalse(first.nectar.depleted)

        val second = first.nectar.take(100f)
        assertEquals(100f, second.given, 0f)
        assertEquals(30f, second.nectar.value, 0f)

        val third = second.nectar.take(100f)
        assertEquals(30f, third.given, 0f)
        assertTrue(third.nectar.depleted)
        assertFalse(third.nectar.feedable)
    }

    @Test
    fun `抽干之后不会再给出花蜜`() {
        val empty = StarNectar(0f)
        assertTrue(empty.depleted)
        assertEquals(0f, empty.take(50f).given, 0f)
    }

    @Test
    fun `面包屑不产生花蜜`() {
        assertEquals(0f, StarNectar().take(0f).given, 0f)
        assertEquals(0f, StarNectar().take(-5f).given, 0f)
    }

    @Test
    fun `脏存档值被夹到合法区间`() {
        assertEquals(0f, CompanionHunger(-20f).value, 0f)
        assertEquals(100f, CompanionHunger(380f).value, 0f)
        assertEquals(200f, StarNectar(9999f).value, 0f)
    }

    @Test
    fun `命令解析只认带名字的四条指令`() {
        assertEquals(CompanionCommand.Intent.COME, CompanionCommand.parse("啾啾过来")?.intent)
        assertEquals(CompanionCommand.Intent.COME, CompanionCommand.parse("啾啾，过来")?.intent)
        assertEquals(CompanionCommand.Intent.EAT, CompanionCommand.parse("啾啾 吃饭啦")?.intent)
        assertEquals(CompanionCommand.Intent.EAT, CompanionCommand.parse("啾啾，来吃饭。")?.intent)
        assertEquals(CompanionCommand.Intent.GO_THERE, CompanionCommand.parse("啾啾去那边")?.intent)
        assertEquals(CompanionCommand.Intent.GO_THERE, CompanionCommand.parse("啾啾 去那里！")?.intent)
        assertEquals(CompanionCommand.Intent.QUIET, CompanionCommand.parse("啾啾别吵")?.intent)
        assertEquals(CompanionCommand.Intent.QUIET, CompanionCommand.parse("啾啾，小声点")?.intent)

        // 没叫名字：房间里的普通对话不该把它叫来
        assertNull(CompanionCommand.parse("过来"))
        assertNull(CompanionCommand.parse("我吃过了"))
        // 叫了名字但指令不在表里：交给上层（AI / 忽略），这里不猜
        assertNull(CompanionCommand.parse("啾啾你好"))
        assertNull(CompanionCommand.parse("啾啾"))
        assertNull(CompanionCommand.parse("   "))
    }

    @Test
    fun `解析保留原话给气泡回显`() {
        val parsed = CompanionCommand.parse("啾啾，过来吧。")
        assertEquals("啾啾，过来吧。", parsed?.rawText)
    }
}
