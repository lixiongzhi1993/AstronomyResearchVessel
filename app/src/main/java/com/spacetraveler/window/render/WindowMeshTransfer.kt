package com.spacetraveler.window.render

/**
 * 仅保存一次回舱所需的窗面与窗框。键为类型加舷窗编号，命中还要逐项核对局部三角形。
 * 不复用实体、材质、世界坐标或墙面。资源被取走后归新场景所有。
 */
class WindowMeshTransfer<T : Any> internal constructor(private val release: (T) -> Unit) {
    private val entries = mutableMapOf<String, Pair<List<*>, T>>()

    internal fun contains(name: String): Boolean = name in entries

    internal fun put(name: String, triangles: List<*>, resource: T) {
        val old = entries.put(name, triangles.toList() to resource)
        if (old != null && old.second !== resource) release(old.second)
    }

    internal fun take(name: String, triangles: List<*>, valid: (T) -> Boolean): T? {
        val (saved, resource) = entries.remove(name) ?: return null
        if (saved == triangles && valid(resource)) return resource
        release(resource)
        return null
    }

    internal fun clear() {
        for ((_, resource) in entries.values) release(resource)
        entries.clear()
    }
}
