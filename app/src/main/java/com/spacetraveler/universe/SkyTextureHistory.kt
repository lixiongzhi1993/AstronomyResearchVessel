package com.spacetraveler.universe

/** 主线程独占。换出后最多保留两张，取用即移走，当前图由窗口持有。 */
internal class SkyTextureHistory<T : Any>(private val release: (T) -> Unit) {
    private val slots = LinkedHashMap<String, T>()

    operator fun contains(key: String) = slots.containsKey(key)

    fun take(key: String): T? = slots.remove(key)

    fun remember(key: String, texture: T) {
        slots.remove(key)?.takeUnless { it === texture }?.let(release)
        slots[key] = texture
        if (slots.size > 2) slots.remove(slots.keys.first())?.let(release)
    }

    fun clear() {
        slots.values.forEach(release)
        slots.clear()
    }
}
