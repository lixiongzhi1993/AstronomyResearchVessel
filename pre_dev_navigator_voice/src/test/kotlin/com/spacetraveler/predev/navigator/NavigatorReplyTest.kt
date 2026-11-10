package com.spacetraveler.predev.navigator

import com.spacetraveler.predev.navigator.context.UniverseContext
import com.spacetraveler.predev.navigator.intent.NavigatorIntent
import com.spacetraveler.predev.navigator.reply.GroundingValidator
import com.spacetraveler.predev.navigator.reply.NavigatorResponder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回复与事实校验的锁。
 *
 * 最重要的一条：**规则回复必须永远自洽**（能通过 GroundingValidator），
 * 否则导航员的第一条路径就不可信，小模型改写更没有意义。
 */
class NavigatorReplyTest {

    private val responder = NavigatorResponder()
    private val context = UniverseContext.sample()

    private fun replyFor(intent: NavigatorIntent) = responder.respond(intent, context)

    @Test
    fun `所有意图的规则回复都通过事实校验`() {
        val intents = listOf(
            NavigatorIntent.DistanceToTarget,
            NavigatorIntent.EtaToTarget,
            NavigatorIntent.CurrentLocation,
            NavigatorIntent.TargetBriefing,
            NavigatorIntent.SystemScan,
            NavigatorIntent.ShipStatus,
            NavigatorIntent.Help,
            NavigatorIntent.Unknown("随便说说"),
        )
        intents.forEach { intent ->
            val reply = replyFor(intent)
            val violations = GroundingValidator.ungroundedNumbers(reply.text, reply.factsUsed, context)
            assertEquals("意图 ${intent.tag()} 的回复含无出处数字：${reply.text}", emptyList<String>(), violations)
        }
    }

    @Test
    fun `距离回复引用快照里的距离且换算成万公里`() {
        val reply = replyFor(NavigatorIntent.DistanceToTarget)
        assertTrue(reply.text, reply.text.contains("1.2 万公里"))
        assertTrue(reply.factsUsed.any { it.contains("万公里") })
    }

    @Test
    fun `没有目标时不会编一个距离`() {
        val noTarget = context.copy(targetName = null, distanceMeters = null)
        val reply = responder.respond(NavigatorIntent.DistanceToTarget, noTarget)
        assertTrue(reply.text, reply.text.contains("没有锁定目标"))
        assertTrue("不该出现数字：${reply.text}", reply.factsUsed.isEmpty())
        assertTrue(GroundingValidator.isGrounded(reply.text, reply.factsUsed, noTarget))
    }

    @Test
    fun `距离存在但未知时明说不知道`() {
        val pending = context.copy(distanceMeters = null)
        val reply = responder.respond(NavigatorIntent.DistanceToTarget, pending)
        assertTrue(reply.text, reply.text.contains("还没同步"))
        assertTrue(GroundingValidator.isGrounded(reply.text, reply.factsUsed, pending))
    }

    @Test
    fun `目标名里的数字不算编造`() {
        val reply = replyFor(NavigatorIntent.TargetBriefing)
        assertTrue(reply.text, reply.text.contains("开普勒-186f"))
        assertTrue(GroundingValidator.isGrounded(reply.text, reply.factsUsed, context))
    }

    @Test
    fun `校验器能抓到凭空出现的数字`() {
        val fake = "距离目标还有 999 公里。"
        val violations = GroundingValidator.ungroundedNumbers(fake, emptyList(), context)
        assertEquals(listOf("999"), violations)
        assertFalse(GroundingValidator.isGrounded(fake, emptyList(), context))
    }

    @Test
    fun `船况回复只包含燃料船体与速度`() {
        val reply = replyFor(NavigatorIntent.ShipStatus)
        assertTrue(reply.text, reply.text.contains("63%"))
        assertTrue(reply.text, reply.text.contains("92%"))
        assertTrue(reply.text, reply.text.contains("68.0 公里每秒"))
        assertTrue(GroundingValidator.isGrounded(reply.text, reply.factsUsed, context))
    }

    @Test
    fun `高威胁时距离回复会追加警告`() {
        val dangerous = context.copy(hazard = com.spacetraveler.predev.navigator.context.HazardLevel.CRITICAL)
        val reply = responder.respond(NavigatorIntent.DistanceToTarget, dangerous)
        assertTrue(reply.text, reply.text.contains("极高"))
        assertTrue(GroundingValidator.isGrounded(reply.text, reply.factsUsed, dangerous))
    }

    @Test
    fun `介绍目标时最多引用两条值得说的事实`() {
        val chatty = context.copy(notableFacts = listOf("一。", "二。", "三。", "四。"))
        val reply = responder.respond(NavigatorIntent.TargetBriefing, chatty)
        assertTrue(reply.text, reply.text.contains("一"))
        assertTrue(reply.text, reply.text.contains("二"))
        assertFalse("不该念第三条：${reply.text}", reply.text.contains("三"))
    }
}
