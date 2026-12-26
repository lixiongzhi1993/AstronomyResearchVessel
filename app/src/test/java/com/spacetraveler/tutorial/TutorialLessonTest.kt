package com.spacetraveler.tutorial

import com.spacetraveler.avatar.HandSide
import com.spacetraveler.content.LaunchScene
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.hud.HudPanelSlot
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
        for (expected in listOf(Cue.INSTANT, Cue.RELOCATE, Cue.MOVECONSOLE, Cue.INTRODUCE, Cue.HOLD, Cue.TURN)) {
            speak()
            assertEquals(expected, lesson.cue)
        }
        speak()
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
        for (next in listOf(Cue.INTERFACE, Cue.FINISH)) {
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
    }

    @Test fun nextSkipsAnEntireItemAndExitStopsAllProgression() {
        val lesson = TutorialLesson()
        lesson.nextChapter()
        assertEquals(Cue.NEAR, lesson.cue)
        lesson.nextChapter()
        assertEquals(Cue.INSTANT, lesson.cue)
        lesson.exit()
        lesson.advance(true, p, false)
        assertEquals(Cue.INSTANT, lesson.cue)
        assertTrue(lesson.skipped && lesson.finished)
    }

    @Test fun eachCueHasExactlyOneClipAndCaption() {
        val dir = File("src/main/assets/tutorial")
        val script = dir.resolve("script.json").readText()
        val extra = DiscoveryLesson.entries.flatMap { it.clips.asList() }
        val requested = File("src/main/assets/guide/answers.txt").readLines().flatMap { line ->
            val id = line.substringBefore('|')
            followUpClips(id, true) + followUpClips(id, false)
        }
        val keys = Cue.entries.map { it.key } + extra + requested
        assertEquals(keys.toSet(), dir.listFiles()!!.filter { it.extension == "wav" }
            .map { it.nameWithoutExtension }.toSet())
        keys.forEach { assertTrue(script.contains("\"$it\":")) }
    }

    @Test fun noInventorySimulationOrMapIsLoadedDuringStartup() {
        assertTrue(Cue.entries.none { cue -> DiscoveryLesson.entries.any { cue.key in it.clips } })
        assertEquals(5, Lesson.entries.size)
        assertEquals(listOf(DiscoveryLesson.LOCATION, DiscoveryLesson.CELESTIAL, DiscoveryLesson.FLIGHT,
            DiscoveryLesson.INVENTORY), HudPanelSlot.entries.map { it.lesson })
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
            assertEquals(TutorialAction.WATCH, cue.action)
            for (t in listOf(0.0, 4.0)) input.dispatch(cue, p, closed, viewer, t)
            assertFalse(p.held || p.green)
            assertEquals(0f, p.progress)
        }
        // 讲解时握紧的手跨越口令也不能直接拿起窗户。
        fun moveAt(t: Double, hands: List<PracticeHand>) =
            input.dispatch(Cue.MOVE, p, hands, viewer, t)
        moveAt(5.0, closed)
        moveAt(8.5, closed)
        assertFalse(p.held)
        moveAt(9.0, emptyList())
        moveAt(9.2, closed)
        moveAt(12.2, closed)
        assertTrue(p.held)
        moveAt(12.3, listOf(fist(edge + Vec3.UP * .1f)))
        assertTrue(p.green)
        input.dispatch(Cue.RELEASE, p, emptyList(), viewer, 12.4)
        assertTrue(p.snapped)
    }

    @Test fun demonstrationWaitsForRealLockAndMovesHandAndFixtureTogether() {
        val first = TutorialMotion(Cue.RELOCATE, p, .1f, false)
        val holding = TutorialMotion(Cue.RELOCATE, p, 3f, false)
        val moved = TutorialMotion(Cue.RELOCATE, p, 5.45f, false)
        assertEquals(first.stickAt, holding.stickAt)
        assertTrue(moved.stickAt.distanceTo(first.stickAt) > .1f)
        assertEquals(0f, (moved.stickAt - first.stickAt).distanceTo(moved.handAt - first.handAt), .0001f)
        assertTrue(TutorialMotion(Cue.INSTANT, p, .9f, false).slide != 0f)
        assertEquals(first.stickAt, TutorialMotion(Cue.RELOCATE, p, 4.3f, false).stickAt)
        assertFalse(p.snapped || p.turnedAndReleased)
    }

    @Test fun handTracksTheNearSideOfMovingHandlesAndNeverGripsThroughTheConsole() {
        fun local(world: Vec3) = p.rotation.conjugate().rotate(world)
        val left = TutorialMotion(Cue.INSTANT, p, 1.68f, false)
        assertTrue(left.leftHand)
        val grip = local(left.handAt - left.throttleAt)
        assertEquals(-.062f, grip.x, .001f)
        assertTrue(grip.y in .176f..0.2f)
        assertTrue(grip.z - left.slide in .04f..0.077f)
        val right = TutorialMotion(Cue.INSTANT, p, 5.23f, false)
        assertFalse(right.leftHand)
        assertNotEquals(FlightQuat.IDENTITY, right.wristTurn)
        val handle = right.wristTurn.conjugate().rotate(local(right.handAt - right.stickAt) - Vec3.UP * .086f)
        assertEquals(.15f, handle.y, .001f)
        assertTrue(handle.z in .02f..0.054f)
        for (t in listOf(.1f, 4.9f, 6f)) {
            val demo = TutorialMotion(Cue.MOVECONSOLE, p, t, false)
            val rim = local(demo.handAt - demo.consoleAt)
            assertTrue(rim.x in .205f..0.22f && rim.y in .035f..0.066f && rim.z in .15f..0.163f)
        }
    }

    @Test fun absentHandsSeeTheDemonstrationWithoutWritingPracticeState() {
        val lesson = TutorialLesson()
        val seen = mutableListOf<Cue>()
        repeat(20) {
            if (!lesson.finished) seen += lesson.cue
            lesson.advance(true, p, true)
        }
        assertTrue(lesson.finished)
        assertEquals(Cue.entries.toList(), seen)
        assertFalse(p.turnedAndReleased || p.snapped || lesson.skipped)
    }
}
