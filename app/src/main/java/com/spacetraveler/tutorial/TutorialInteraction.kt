package com.spacetraveler.tutorial

import com.spacetraveler.hud.HudViewerPose

/** 开场只触碰练习件，物品栏等操作直接在正式座舱内发现。 */
internal enum class TutorialAction { WATCH, WINDOW, ANCHOR }

internal val Cue.action: TutorialAction
    get() = when (this) {
        Cue.MOVE, Cue.RELEASE -> TutorialAction.WINDOW
        Cue.TURN -> TutorialAction.ANCHOR
        else -> TutorialAction.WATCH
    }

internal class TutorialInteraction {
    private var last = TutorialAction.WATCH
    var armed = false
        private set

    fun reset() {
        last = TutorialAction.WATCH
        armed = false
    }

    fun dispatch(cue: Cue, pose: TutorialPractice, hands: List<PracticeHand>, gaze: HudViewerPose, seconds: Double) {
        val action = cue.action
        if (last != action) {
            reset()
            last = action
        }
        if (action == TutorialAction.WATCH) return
        if (hands.none { it.fist || it.pinch != null }) armed = true
        if (!armed) return
        when (action) {
            TutorialAction.WINDOW -> pose.moveWindow(hands, gaze.eyeM, gaze.forward, seconds)
            TutorialAction.ANCHOR -> pose.turnAnchor(hands, seconds)
            TutorialAction.WATCH -> Unit
        }
    }
}
