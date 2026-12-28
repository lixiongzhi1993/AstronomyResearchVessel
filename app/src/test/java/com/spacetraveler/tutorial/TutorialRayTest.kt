package com.spacetraveler.tutorial

import com.spacetraveler.companion.ObjectQuestion
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.*
import org.junit.Test

class TutorialRayTest {
    @Test fun controlsStayInFrontOfTheCloseWindowAtTheSameApparentSize() {
        val plane = LessonPanelPose.DEPTH - LessonPanelPose.OFFSET
        assertTrue(plane < .58f && plane > .4f)
        assertEquals(.191f / .795f, LessonPanelPose.RISE / plane, 1e-6f)
        assertEquals(1.38f / .795f, LessonPanelPose.SCALE / plane, 1e-6f)
    }

    @Test fun pointedHelpCannotSwallowNamedAstronomyOrActions() {
        for (body in listOf("眼前的物体是什么", "眼前的东西是什么", "我眼前这个东西是什么呀",
            "请问我正在看的这个是什么", "这是什么", "这个怎么用", "面前这个设备有什么用",
            "这个小球是啥", "我看着的这块屏幕是什么", "能告诉我这块屏是干什么用的", "介绍一下我看到的东西", "我注视的物品如何使用")) {
            assertEquals(body, "seetablet", ObjectQuestion.answerId(body, "seetablet", true))
        }
        for (body in listOf("眼前的天体是什么", "我前方是哪颗星球", "怎么收起天体唱片", "收起这个",
            "别说说这个", "不要介绍眼前的东西", "它是哪个星系", "锁定目标是什么", "什么", "星图怎么用", "介绍一下木星")) {
            assertNull(body, ObjectQuestion.answerId(body, "seedisc", true))
        }
        assertNull(ObjectQuestion.answerId("这是什么", null, true))
        assertNull(ObjectQuestion.answerId("正前方是什么", null, false))
        assertEquals("seeposition", ObjectQuestion.answerId("正前方是什么", "seeposition", false))
        assertEquals("lookcloser", ObjectQuestion.answerId("眼前的东西是什么", null, true))
    }

    @Test fun nearerVisibleGeometryWinsInEitherOrder() {
        for (reversed in listOf(false, true)) {
            val p = TutorialRay(Vec3.ZERO, Vec3.FORWARD * 3f)
            fun tablet() = p.box("tablet", Vec3.FORWARD * .8f, Vec3(.32f, .22f, .006f))
            if (reversed) tablet()
            p.sphere("far", Vec3.FORWARD * 1.5f, .12f)
            p.sphere("behind", -Vec3.FORWARD * .3f, .07f)
            p.sphere("side", Vec3.RIGHT * .2f + Vec3.FORWARD * .2f, .1f)
            if (!reversed) tablet()
            assertEquals("tablet", p.id)
            assertEquals(.794f, p.distanceM, .001f)
            p.sphere("disc", Vec3.FORWARD * .55f, .1f)
            assertEquals("disc", p.id)
        }
    }

    @Test fun rotatedTabletSeenEdgeOnAndInsideImmersiveCube() {
        val p = TutorialRay(Vec3.ZERO, Vec3.FORWARD)
        p.box("chart", Vec3.ZERO, Vec3(1f, 1f, 1f))
        assertEquals("chart", p.id)
        p.box("tablet", Vec3(.26f, 0f, -.62f), Vec3(.31f, .22f, .006f),
            FlightQuat.fromAxisAngle(Vec3.UP, 1.5708f))
        assertEquals("chart", p.id)
        p.offer("hud", .83f)
        p.offer("invalid", Float.NaN)
        p.offer("negative", -.45f)
        assertEquals("hud", p.id)
    }
}
