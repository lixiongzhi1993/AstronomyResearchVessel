package com.spacetraveler.windows

/** Remember only the first observed value, including for entities that finish loading during a pause. */
internal class VisibilitySnapshot<T : Any>(
    private val visible: (T) -> Boolean,
    private val change: (T, Boolean) -> Unit,
    private val valid: (T) -> Boolean = { true },
) {
    private val initial = linkedMapOf<T, Boolean>()
    val hiddenCount get() = initial.count { it.value }

    fun suppress(item: T) {
        if (!valid(item)) return
        val shown = visible(item)
        initial.putIfAbsent(item, shown)
        if (shown) change(item, false)
    }

    /** A removed entity cannot prevent restoration of the others. */
    fun restore(onFailure: (Throwable) -> Unit = {}) {
        initial.forEach { (item, enabled) ->
            runCatching {
                if (valid(item) && visible(item) != enabled) change(item, enabled)
            }.onFailure(onFailure)
        }
        initial.clear()
    }
}
