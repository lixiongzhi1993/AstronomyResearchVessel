package com.spacetraveler.tutorial

import com.spacetraveler.hud.HudPanelSlot

/** 同一块实屏的自动课、眼追问答及插图共用一个映射。格位按示意图从左到右、从上到下。 */
internal enum class HudTopic(val lesson: DiscoveryLesson, val answer: String, val cell: Int) {
    LOCATION(DiscoveryLesson.LOCATION, "seeposition", 0),
    CELESTIAL(DiscoveryLesson.CELESTIAL, "seeorbits", 2),
    FLIGHT(DiscoveryLesson.FLIGHT, "seestatus", 1),
    INVENTORY(DiscoveryLesson.INVENTORY, "seeitems", 3);

    companion object {
        fun forKey(key: String) = entries.firstOrNull { key == it.answer || key == it.lesson.clips.first() }
    }
}

internal val HudPanelSlot.hudTopic get() = when (this) {
    HudPanelSlot.HUD_1 -> HudTopic.LOCATION
    HudPanelSlot.HUD_2 -> HudTopic.CELESTIAL
    HudPanelSlot.HUD_3 -> HudTopic.FLIGHT
    HudPanelSlot.HUD_4 -> HudTopic.INVENTORY
}

internal val HudPanelSlot.lesson get() = hudTopic.lesson

/** 开机四屏默认展开。只响应实际看向同一块已显示面板的停留，路过、展开动画都不算。 */
internal class TutorialHud {
    private var target: HudPanelSlot? = null
    private var seconds = 0f

    fun observe(slot: HudPanelSlot?, dt: Float): DiscoveryLesson? {
        if (target != slot) {
            target = slot
            seconds = 0f
        }
        if (slot == null || seconds >= DWELL) return null
        seconds += dt.coerceIn(0f, .1f)
        return slot.lesson.takeIf { seconds >= DWELL }
    }

    private companion object {
        const val DWELL = .8f
    }
}
