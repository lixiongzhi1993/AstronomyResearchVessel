package com.spacetraveler.windows

import com.spacetraveler.hud.HudMinimizedWindow
import com.spacetraveler.hud.HudWindowList

/** One entry and one HUD wake per transition to hidden. A failed restore leaves the entry intact. */
internal class MinimizedWindows(private val changed: (HudWindowList, Boolean) -> Unit) {
    private val hidden = linkedMapOf<String, HudMinimizedWindow>()
    private var page = 0
    val size get() = hidden.size
    operator fun contains(token: String) = token in hidden

    fun hide(token: String, title: String) {
        if (token in hidden) return
        hidden[token] = HudMinimizedWindow(token, title)
        page = lastPage
        publish(wake = true)
    }

    /** A visible callback or a close event, even while a restore is pending. */
    fun remove(token: String) {
        if (hidden.remove(token) == null) return
        page = page.coerceAtMost(lastPage)
        publish(wake = false)
    }

    fun turn(delta: Int) {
        if (delta != -1 && delta != 1 || page + delta !in 0..lastPage) return
        page += delta
        publish(wake = false)
    }

    private val lastPage get() = (size - 1).coerceAtLeast(0) / HudWindowList.PAGE_SIZE
    private fun publish(wake: Boolean) = changed(HudWindowList(hidden.values.toList(), page), wake)
}
