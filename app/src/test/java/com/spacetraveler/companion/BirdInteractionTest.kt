package com.spacetraveler.companion

import com.spacetraveler.companion.CompanionCommand.Intent
import com.spacetraveler.companion.CompanionCommand.Request
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class BirdInteractionTest {
    @Test fun repeatExtendsCurrentPhaseOnly() {
        val clock = CompanionTaskClock()
        for ((intent, phases) in mapOf(
            Intent.COME to listOf(CompanionTask.COME_WAIT, CompanionTask.HAND_PERCH, CompanionTask.FINGER_ORBIT),
            Intent.GO_BACK to listOf(CompanionTask.PERCH_FLY, CompanionTask.PERCH_REST),
            Intent.GO_THERE to listOf(CompanionTask.GO_THERE, CompanionTask.GO_HOLD),
            Intent.EAT to listOf(CompanionTask.EAT_FLY),
        )) for (phase in phases) {
            clock.enter(phase)
            clock.advance(3f)
            assertFalse(clock.renew(if (intent == Intent.COME) Intent.GO_BACK else Intent.COME))
            assertEquals(3f, clock.seconds, 0f)
            assertTrue(clock.renew(intent))
            assertEquals(phase, clock.phase)
            assertEquals(0f, clock.seconds, 0f)
        }
    }

    @Test fun comeAgainDuringApproachOrOnHand() {
        val clock = CompanionTaskClock()
        clock.enter(CompanionTask.COME_WAIT)
        clock.advance(CompanionSpec.HAND_SEEK_TIMEOUT_SECONDS - 0.1f)
        val repeat = CompanionCommand.parse("啾啾，过来")!!.intent
        assertTrue(clock.renew(repeat))
        clock.advance(0.2f)
        assertTrue(clock.seconds < CompanionSpec.HAND_SEEK_TIMEOUT_SECONDS)
        clock.enter(CompanionTask.HAND_PERCH)
        clock.advance(2f)
        assertTrue(clock.renew(CompanionCommand.parse("舅舅，飞到我这里来")!!.intent))
        assertEquals(CompanionTask.HAND_PERCH, clock.phase)
        assertEquals(0f, clock.seconds, 0f)
        clock.enter(CompanionTask.ROAM_HOLD)
        assertFalse(clock.renew(Intent.GO_THERE))
        assertFalse(clock.renew(Intent.COME))
    }

    @Test fun quietAndFeedingHaveIndependentProgress() {
        val clock = CompanionTaskClock()
        clock.enter(CompanionTask.EATING)
        clock.advance(1f)
        clock.quietSeconds = 5f
        assertTrue(clock.renew(Intent.QUIET))
        assertEquals(CompanionCommand.QUIET_SECONDS, clock.quietSeconds, 0f)
        assertTrue(clock.renew(Intent.EAT))
        assertEquals(1f, clock.seconds, 0f)
        assertEquals(0f, clock.quietSeconds, 0f)
    }

    @Test fun customNameReplacesOnlyTheWakeWord() {
        fun route(text: String, present: Boolean = true) = CompanionCommand.route(text, present, present, "小羽")
        for (name in listOf("", "小", "一二三四五六七八九", "小 羽", "小，羽", "小1")) {
            assertFalse(CompanionCommand.isValidName(name))
        }
        for (prefix in CompanionCommand.PET_NAME_VARIANTS + listOf("我叫小羽", "")) {
            assertEquals(Request.Ignore, route(prefix + "过来"))
        }
        assertEquals(Request.NameOnly, route("小羽！"))
        assertEquals(Request.Question("你在吗"), route("小羽，你在吗？", false))
        assertEquals(Request.Inactive, route("小羽过来", false))
        assertEquals(Intent.COME, (route("小羽，你过来一下") as Request.Action).parsed.intent)
        assertEquals(Intent.COME, CompanionCommand.parse("luna，过来", "Luna")?.intent)
        assertEquals(Intent.COME, CompanionCommand.parse("舅舅过来")?.intent)
    }

    @Test fun nameAnswerDoesNotPlayDefaultNameAfterRename() {
        val guide = CompanionGuide(File("src/main/assets/guide/answers.txt").readLines())
        val original = guide.lookup("你叫什么名字")!!
        assertEquals(original, guide.personalize(original, "啾啾"))
        val custom = guide.personalize(original, "小羽")
        assertTrue(custom.text.contains("小羽"))
        assertEquals("chatrename", custom.id)
        assertFalse(guide.byId(custom.id)!!.text.contains("啾啾"))
        assertEquals("chatrename", guide.lookup("怎么给你改名")?.id)
    }
}
