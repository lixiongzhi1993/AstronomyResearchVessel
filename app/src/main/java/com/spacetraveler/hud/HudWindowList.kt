package com.spacetraveler.hud

/** Display names are not identifiers. The hit carries the token of this launch, never an array index. */
data class HudMinimizedWindow(val token: String, val title: String)

data class HudWindowButton(val label: String, val bounds: HudPanelRect, val hit: HudPageHit)

/** Shared geometry for rasterization, platform pinch and controller trigger. Keep Exit away from app buttons. */
data class HudWindowList(val entries: List<HudMinimizedWindow> = emptyList(), val page: Int = 0) {
    val lastPage get() = (entries.size - 1).coerceAtLeast(0) / PAGE_SIZE

    internal fun buttons(exit: String): List<HudWindowButton> = buildList {
        val current = page.coerceIn(0, lastPage)
        val items = entries.drop(current * PAGE_SIZE).take(PAGE_SIZE)
        items.forEachIndexed { index, item ->
            val top = .20f + (index / 2) * .18f
            val left = if (index % 2 == 0) .055f else .52f
            val bounds = if (items.size == 1) HudPanelRect(.14f, .32f, .86f, .49f)
                else HudPanelRect(left, top, left + .425f, top + .14f)
            add(HudWindowButton(item.title, bounds, HudPageHit.RestoreWindow(item.token)))
        }
        if (current > 0) add(HudWindowButton("‹", HudPanelRect(.055f, .78f, .20f, .925f), HudPageHit.WindowPage(-1)))
        if (current < lastPage) add(HudWindowButton("›", HudPanelRect(.80f, .78f, .945f, .925f), HudPageHit.WindowPage(1)))
        add(HudWindowButton(exit, HudPanelRect(.245f, .78f, .755f, .925f), HudPageHit.ExitWindows))
    }

    companion object { const val PAGE_SIZE = 6 }
}
