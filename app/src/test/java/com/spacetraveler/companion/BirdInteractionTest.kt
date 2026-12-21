package com.spacetraveler.companion

import com.spacetraveler.companion.CompanionCommand.Intent
import com.spacetraveler.companion.CompanionCommand.Request
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class BirdInteractionTest {
    @Test fun switchesAndGapsShareOneTwentySecondWindow() {
        val clock = CompanionTaskClock()
        clock.enter(CompanionTask.COME_WAIT)
        fun step(dt: Float, kind: CompanionHandKind?): Boolean {
            clock.advance(dt)
            return clock.followHand(kind, dt)
        }
        assertTrue(step(2f, CompanionHandKind.INDEX_POINT))
        assertEquals(CompanionTask.FINGER_ORBIT, clock.phase)
        assertTrue(step(.1f, CompanionHandKind.BACK_UP))
        assertEquals(CompanionTask.HAND_PERCH, clock.phase)
        assertTrue(step(.1f, null))
        assertEquals(CompanionTask.HAND_PERCH, clock.phase)
        assertTrue(step(3f, null))
        assertEquals(CompanionTask.COME_WAIT, clock.phase)
        assertTrue(step(14.7f, CompanionHandKind.INDEX_POINT))
        assertEquals(CompanionTask.FINGER_ORBIT, clock.phase)
        assertEquals(.1f, clock.handRemaining, .001f)
        assertFalse(step(.11f, CompanionHandKind.PALM_UP))
        assertTrue(clock.renew(Intent.COME))
        assertEquals(20f, clock.handRemaining, 0f)
        clock.enter(CompanionTask.PERCH_FLY)
        assertFalse(step(.1f, CompanionHandKind.INDEX_POINT))
    }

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

    @Test fun defaultWakeNameAcceptsFullNameAndShortForm() {
        fun route(text: String, present: Boolean = true) =
            CompanionCommand.route(text, present, present, "啾啾老师")
        for (prefix in CompanionCommand.PET_NAME_VARIANTS) {
            assertEquals(Request.NameOnly, route("${prefix}老师！"))
            assertEquals(Request.Question("你在吗"), route("$prefix，老师，你在吗？", false))
            assertEquals(Intent.COME, (route("${prefix}老师过来") as Request.Action).parsed.intent)
            assertEquals(Intent.COME, CompanionCommand.parse("${prefix}过来")?.intent)
            assertEquals(Request.Ignore, CompanionCommand.route("${prefix}过来", true, true, "啾啾同学"))
        }
        assertEquals(Request.Inactive, route("九九老师", false))
        assertEquals(Request.Ignore, route("我叫啾啾老师过来"))
        assertEquals(Request.Question("同学过来"), route("舅舅同学过来"))
        assertEquals(Request.Ignore, route("老师过来"))
    }

    @Test fun customNamesMatchFullMandarinSyllablesOnlyAtTheStart() {
        for ((name, heard) in listOf("小羽" to "小雨", "星星老师" to "猩猩老诗",
            "啾啾老师" to "秋秋老石", "小月亮" to "晓月亮", "小A" to "晓a")) {
            assertEquals(Request.NameOnly, CompanionCommand.route(heard, true, true, name))
            assertEquals(Intent.COME, CompanionCommand.parse("$heard，过来", name)?.intent)
            assertEquals(Request.Question("你在吗"), CompanionCommand.route("$heard，你在吗", false, false, name))
            assertEquals(Request.Ignore, CompanionCommand.route("我叫${heard}过来", true, true, name))
            assertEquals(Request.Inactive, CompanionCommand.route("${heard}过来", false, false, name))
        }
        for ((name, heard) in listOf("小羽" to "小云", "小星" to "小心", "小绿" to "小鹿",
            "星星老师" to "猩猩", "小A" to "晓B", "小羽" to "xiaoyu", "西安" to "先")) {
            assertEquals(Request.Ignore, CompanionCommand.route("${heard}过来", true, true, name))
        }
    }

    @Test fun newNamesAllowTwoToFourCharactersAndOldNamesStillWake() {
        for (name in listOf("小羽", "小星星", "星空老师", "啾啾老师", "Luna", "星A")) {
            assertTrue(CompanionCommand.isValidName(name))
            assertEquals(Request.Question("你在吗"), CompanionCommand.route("$name，你在吗", true, true, name))
        }
        for (name in listOf("小星星老师", "Lucky", "一二三四五六七八")) {
            assertFalse(CompanionCommand.isValidName(name))
            assertEquals(Request.NameOnly, CompanionCommand.route(name, true, true, name))
        }
        assertFalse(CompanionCommand.isSavedName("一二三四五六七八九"))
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
        assertEquals("啾啾老师", CompanionCommand.PET_NAME)
        assertTrue(original.text.contains(CompanionCommand.PET_NAME))
        assertEquals(original, guide.personalize(original, CompanionCommand.PET_NAME))
        val custom = guide.personalize(original, "小羽")
        assertTrue(custom.text.contains("小羽"))
        assertEquals("chatrename", custom.id)
        assertFalse(guide.byId(custom.id)!!.text.contains("啾啾"))
        assertEquals("chatrename", guide.lookup("怎么给你改名")?.id)
    }
}
