package com.spacetraveler.tutorial

import com.spacetraveler.avatar.HandSide
import com.spacetraveler.content.LaunchScene
import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.hud.HudInventoryLayout
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.hud.HudInventoryPage
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.hud.HudSceneContext
import com.spacetraveler.hud.hudInventoryItemsOf
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.room.HorizontalKind
import com.spacetraveler.room.HorizontalSurface
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.WallPlane
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TutorialLessonTest {
    private val eye = Vec3(.25f, 1.35f, -.3f)
    private val p = TutorialPractice(eye, Vec3.RIGHT)
    private val edge = p.window + p.right * TutorialPractice.HALF_WIDTH
    private fun fist(at: Vec3, rot: FlightQuat = FlightQuat.IDENTITY) =
        PracticeHand(HandSide.RIGHT, at, rot, true, null)
    private fun move(t: Double, hand: PracticeHand?, aim: Vec3 = edge) =
        p.moveWindow(listOfNotNull(hand), eye, (aim - eye).normalized(), t)

    @Test fun tutorialChoiceSurvivesReopeningInBothDirections() {
        val writes = mutableListOf<Boolean>()
        fun reopen() = LaunchScene(writes.lastOrNull() ?: true) { writes += it }
        val first = reopen()
        first.toggleTutorial()
        assertTrue(writes.isEmpty())
        repeat(50) { first.timeline.step(.1f, 0f, false) }
        first.toggleTutorial()
        first.enter()
        first.toggleTutorial()
        val second = reopen()
        assertFalse(second.startTutorial)
        repeat(50) { second.timeline.step(.1f, 0f, false) }
        second.toggleTutorial()
        assertTrue(reopen().startTutorial)
        assertEquals(listOf(false, true), writes)
    }

    @Test fun launchDefaultsArePerInstanceAndFreezeOnEntry() {
        val scene = LaunchScene()
        assertTrue(scene.startTutorial)
        repeat(50) { scene.timeline.step(.1f, 0f, false) }
        scene.toggleTutorial()
        assertFalse(scene.startTutorial)
        scene.enter()
        scene.toggleTutorial()
        assertFalse(scene.startTutorial)
        assertTrue(LaunchScene().startTutorial)
    }

    @Test fun fistNeedsSameHandAndBorderForThreeSecondsThenAnyDirectionWorks() {
        move(0.0, fist(p.window))
        move(3.0, fist(p.window))
        assertFalse(p.held)
        move(3.1, fist(edge))
        move(5.1, fist(edge))
        assertEquals(.667f, p.progress, .001f)
        move(5.2, fist(edge).copy(side = HandSide.LEFT))
        assertEquals(0f, p.progress)
        move(6.0, fist(edge))
        move(8.99, fist(edge))
        assertFalse(p.held)
        move(9.0, fist(edge))
        assertTrue(p.held)
        assertFalse(p.green)
        move(9.1, fist(edge + Vec3.UP * .002f))
        assertFalse(p.green)
        move(9.2, fist(edge - p.front * .18f))
        assertTrue(p.green)
        assertFalse(p.snapped)
        move(9.3, null)
        assertEquals(p.target, p.window)
        assertTrue(p.snapped)
        assertFalse(p.held)
    }

    @Test fun remotePinchNeedsBorderAndStaysLockedWhenGazeMoves() {
        val pinch = PracticeHand(HandSide.LEFT, null, null, false, eye - Vec3.UP * .25f)
        move(0.0, pinch, p.window)
        move(4.0, pinch, p.window)
        assertFalse(p.held)
        move(5.0, pinch)
        move(8.0, pinch, p.window)
        assertTrue(p.held)
        move(8.2, pinch.copy(pinch = eye - Vec3.UP * .19f), p.window)
        assertTrue(p.green)
        move(8.4, null)
        assertTrue(p.snapped)
    }

    @Test fun lettingGoBeforeMovingDoesNotCompleteTheLesson() {
        move(0.0, fist(edge))
        move(3.0, fist(edge))
        move(3.1, null)
        assertFalse(p.green)
        assertFalse(p.snapped)
        assertFalse(p.held)
    }

    @Test fun narrationWaitsForPracticeAndNeverRequiresARealWall() {
        val lesson = TutorialLesson()
        fun speak() = lesson.advance(true, p, false)
        lesson.advance(false, p, false)
        assertEquals(Cue.WELCOME, lesson.cue)
        repeat(6) { speak() }
        assertEquals(Cue.MOVE, lesson.cue)
        move(0.0, fist(edge))
        move(3.0, fist(edge))
        move(3.1, fist(edge + Vec3.UP * .04f))
        lesson.advance(false, p, false)
        speak()
        assertEquals(Cue.RELEASE, lesson.cue)
        move(3.3, null)
        speak()
        assertEquals(Cue.WALL, lesson.cue)
        speak()
        speak()
        assertEquals(Cue.EMPTY, lesson.cue)
        speak()
        assertEquals(Cue.NEWWINDOW, lesson.cue)
        speak()
        assertEquals(Cue.INTRODUCE, lesson.cue)
        speak()
        assertEquals(Cue.ANCHOR, lesson.cue)
        repeat(6) { speak() }
        assertEquals(Cue.TURN, lesson.cue)
        val hand = fist(p.anchor.positionM)
        p.turnAnchor(listOf(hand), 4.0)
        p.turnAnchor(listOf(hand), 7.0)
        p.turnAnchor(listOf(hand.copy(grip = p.anchor.positionM + Vec3.UP * .05f)), 7.1)
        p.turnAnchor(emptyList(), 7.2)
        assertFalse(p.turnedAndReleased)
        p.turnAnchor(listOf(hand), 8.0)
        p.turnAnchor(listOf(hand), 11.0)
        p.turnAnchor(listOf(hand.copy(wrist = FlightQuat.fromAxisAngle(Vec3.UP, .4f))), 11.1)
        assertFalse(p.turnedAndReleased)
        p.turnAnchor(emptyList(), 11.2)
        assertTrue(p.turnedAndReleased)
        for (next in listOf(Cue.HUDOPEN, Cue.LOCATION, Cue.CELESTIAL, Cue.FLIGHT, Cue.INVENTORY,
            Cue.GETTABLET, Cue.TABLET, Cue.GETCHART, Cue.PLACECHART, Cue.CHART, Cue.GEAR,
            Cue.THROTTLE, Cue.STICK, Cue.CONSOLE, Cue.FINISH)) {
            speak()
            assertEquals(next, lesson.cue)
        }
        speak()
        assertTrue(lesson.finished)
        assertFalse(lesson.skipped)
    }

    @Test fun allScannedWallsFloorAndCeilingAreShownEvenWhenSmall() {
        val room = RoomScan("scan", listOf(
            WallPlane(Vec3.FORWARD, -Vec3.FORWARD, .09f, .09f),
            WallPlane(Vec3.RIGHT, -Vec3.RIGHT, 1f, 1f)),
            listOf(HorizontalSurface(HorizontalKind.FLOOR, Vec3.ZERO, 1f, 1f, "FLOOR"),
                HorizontalSurface(HorizontalKind.CEILING, Vec3.UP * 3f, 1f, 1f, "CEILING")))
        assertEquals(4, scanSurfaces(room).map { it.planeId }.toSet().size)
        val lesson = TutorialLesson()
        p.placeOnGrid()
        repeat(7) { lesson.advance(true, p, true) }
        assertEquals(Cue.SCAN, lesson.cue)
        lesson.advance(true, p, true)
        assertEquals(Cue.NEWWINDOW, lesson.cue)
    }

    @Test fun nextSkipsAnEntireItemAndExitStopsAllProgression() {
        val lesson = TutorialLesson()
        lesson.nextChapter()
        assertEquals(Cue.NEAR, lesson.cue)
        lesson.nextChapter()
        assertEquals(Cue.ANCHOR, lesson.cue)
        lesson.exit()
        lesson.advance(true, p, false)
        assertEquals(Cue.ANCHOR, lesson.cue)
        assertTrue(lesson.skipped && lesson.finished)
    }

    @Test fun eachCueHasExactlyOneClipAndCaption() {
        val dir = File("src/main/assets/tutorial")
        val script = dir.resolve("script.json").readText()
        assertEquals(Cue.entries.map { it.key }.toSet(), dir.listFiles()!!.filter { it.extension == "wav" }
            .map { it.nameWithoutExtension }.toSet())
        Cue.entries.forEach { assertTrue(script.contains("\"${it.key}\":")) }
    }

    @Test fun everyCabinInventoryEntryIsIntroducedOnItsOwnScreenBeforeItsModel() {
        val screens = listOf(Cue.LOCATION, Cue.CELESTIAL, Cue.FLIGHT, Cue.INVENTORY)
        assertEquals(HudPanelSlot.entries.toList(), screens.map { it.previewPage()!!.slot })
        val origins = Cue.entries.filter { it.inventoryChoice != null }
        assertEquals(hudInventoryItemsOf(HudSceneContext.SHIP_CABIN), origins.map { it.inventoryChoice })
        for (cue in origins) {
            val page = cue.previewPage()!!.page as HudInventoryPage
            assertTrue(page.entries.any { it.item == cue.inventoryChoice })
            val model = when (cue.inventoryChoice) {
                HudInventoryItem.TABLET -> Cue.TABLET
                HudInventoryItem.STAR_MAP -> Cue.PLACECHART
                HudInventoryItem.COCKPIT_GEAR -> Cue.THROTTLE
                else -> error("未定义取出后的物体")
            }
            assertEquals(model, Cue.entries[cue.ordinal + 1])
            assertNull(model.previewPage())
        }
    }

    @Test fun interruptedHoldRestartsAtMovementInsteadOfAskingToReleaseNothing() {
        val lesson = TutorialLesson()
        lesson.nextChapter()
        repeat(2) { lesson.advance(true, p, false) }
        move(0.0, fist(edge))
        move(3.0, fist(edge))
        move(3.2, fist(edge + Vec3.UP * .03f))
        lesson.advance(false, p, false)
        assertEquals(Cue.RELEASE, lesson.cue)
        lesson.resetGrip()
        assertEquals(Cue.MOVE, lesson.cue)
    }

    @Test fun narrationAndOverviewRejectGesturesEvenWhenTheHandIsOnTheObject() {
        val input = TutorialInteraction()
        val viewer = HudViewerPose(eye, p.front)
        val closed = listOf(fist(edge), fist(p.anchor.positionM).copy(side = HandSide.LEFT))
        for (cue in Cue.entries - setOf(Cue.MOVE, Cue.RELEASE, Cue.TURN)) {
            assertEquals(TutorialAction.WATCH, cue.action(false))
            for (t in listOf(0.0, 4.0)) input.dispatch(cue, false, p, closed, viewer, t, .1f)
            assertFalse(p.held || p.green)
            assertEquals(0f, p.progress)
        }
        // 讲解时握紧的手跨越口令也不能直接拿起窗户。
        fun moveAt(t: Double, hands: List<PracticeHand>) =
            input.dispatch(Cue.MOVE, true, p, hands, viewer, t, .02f)
        moveAt(5.0, closed)
        moveAt(8.5, closed)
        assertFalse(p.held)
        moveAt(9.0, emptyList())
        moveAt(9.2, closed)
        moveAt(12.2, closed)
        assertTrue(p.held)
        moveAt(12.3, listOf(fist(edge + Vec3.UP * .1f)))
        assertTrue(p.green)
        input.dispatch(Cue.RELEASE, false, p, emptyList(), viewer, 12.4, .02f)
        assertTrue(p.snapped)
    }

    @Test fun onlyNewPinchesOnTheAnnouncedInventoryItemAreAccepted() {
        val input = TutorialInteraction()
        fun pick(row: Int, pinched: Boolean, spoken: Boolean = true): Boolean {
            val rect = HudInventoryLayout.cellRect(row)
            val target = p.screenCenter(Cue.GETCHART) + p.right * ((rect.u0 + rect.u1 - 1) * SCREEN_WIDTH / 2) +
                Vec3.UP * ((1 - rect.v0 - rect.v1) * SCREEN_HEIGHT / 2)
            val hands = if (pinched) listOf(PracticeHand(HandSide.LEFT, null, null, false, edge)) else emptyList()
            return input.dispatch(Cue.GETCHART, spoken, p, hands, HudViewerPose(eye, target - eye), 1.0, .1f)
        }
        assertFalse(pick(1, true, spoken = false))
        assertFalse(pick(1, true))
        assertFalse(pick(0, false))
        assertFalse(pick(0, true))
        assertFalse(pick(1, true))
        assertFalse(pick(1, false))
        assertTrue(pick(1, true))
        input.reset()
        repeat(61) { pick(1, false) }
        assertTrue(pick(1, false))
    }
}
