package com.spacetraveler.tutorial

import com.spacetraveler.hud.HudInventoryLayout
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudSceneContext
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.hud.hudInventoryItemsOf
import com.spacetraveler.hud.hudPanelGazePoint
import com.spacetraveler.math.Vec3

/** 只管练习物能接收的动作，不接触系统输入开关。新台词默认只能看。 */
internal enum class TutorialAction { WATCH, WINDOW, ANCHOR, INVENTORY }

internal fun Cue.action(spoken: Boolean): TutorialAction = when (this) {
    Cue.MOVE, Cue.RELEASE -> TutorialAction.WINDOW
    Cue.TURN -> TutorialAction.ANCHOR
    Cue.GETTABLET, Cue.GETCHART, Cue.GEAR ->
        if (spoken) TutorialAction.INVENTORY else TutorialAction.WATCH
    else -> TutorialAction.WATCH
}

internal const val SCREEN_WIDTH = .47f
internal const val SCREEN_HEIGHT = .376f

internal fun TutorialPractice.screenCenter(cue: Cue): Vec3 {
    val left = cue == Cue.LOCATION || cue == Cue.CELESTIAL
    val upper = cue == Cue.LOCATION || cue == Cue.FLIGHT
    return at(if (left) -.075f else .075f, if (upper) -.035f else -.15f, .93f)
}

/** 物品栏的命中和画面共用同一位姿、同一套格位。只有亮框中的物品可以被取出。 */
internal class TutorialInteraction {
    private var last = TutorialAction.WATCH
    var armed = false
        private set
    private var pinching = false
    private var elapsed = 0f
    var aimed = false
        private set

    fun reset() {
        last = TutorialAction.WATCH
        armed = false
        pinching = false
        aimed = false
        elapsed = 0f
    }

    /** 回传是否结束本句。玩家不做物品栏练习时，六秒后继续演示。 */
    fun dispatch(cue: Cue, spoken: Boolean, pose: TutorialPractice, hands: List<PracticeHand>,
        gaze: HudViewerPose, seconds: Double, dt: Float): Boolean {
        val action = cue.action(spoken)
        if (last != action) {
            reset()
            last = action
        }
        if (action == TutorialAction.WATCH) return spoken
        // 从讲解切到实操时，旧握拳 / 捏合不能直接变成新指令。MOVE → RELEASE 保持原握持。
        val pinch = hands.any { it.pinch != null }
        if (!pinch && hands.none { it.fist }) armed = true
        when (action) {
            TutorialAction.WINDOW -> if (armed) pose.moveWindow(hands, gaze.eyeM, gaze.forward, seconds)
            TutorialAction.ANCHOR -> if (armed) pose.turnAnchor(hands, seconds)
            TutorialAction.INVENTORY -> {
                val page = HudPanelPose(pose.screenCenter(cue), -pose.front, Vec3.UP)
                val hit = hudPanelGazePoint(page, gaze, SCREEN_WIDTH, SCREEN_HEIGHT)
                val items = hudInventoryItemsOf(HudSceneContext.SHIP_CABIN)
                val index = hit?.let { HudInventoryLayout.cellAt(it, items.size) }
                aimed = index != null && items.getOrNull(index) == cue.inventoryChoice
                val accepted = armed && aimed && pinch && !pinching
                pinching = pinch
                elapsed += dt
                return accepted || elapsed >= 6f
            }
            TutorialAction.WATCH -> Unit
        }
        return spoken
    }
}
