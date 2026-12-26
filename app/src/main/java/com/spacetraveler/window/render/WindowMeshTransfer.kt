package com.spacetraveler.window.render

/**
 * 保存一次冷启或回舱所需的窗面与窗框。键为类型加舷窗编号，命中还要逐项核对局部三角形。
 * 不复用实体、材质、世界坐标或墙面。资源被取走后归新场景所有。
 */
class WindowMeshTransfer<T : Any> internal constructor(
    internal val coldStart: Boolean = false,
    private val release: (T) -> Unit,
) {
    private val entries = mutableMapOf<String, Pair<List<*>, T>>()

    // 冷启备用槽没有任何已显示的几何，不能作为命中返回。工作线程只投递独占资源。
    private val unused = mutableListOf<Pair<Boolean, T>>()
    @Volatile internal var stopped = false
        private set
    private var onPressure: (() -> Unit)? = null

    internal fun watchPressure() {
        onPressure = com.spacetraveler.platform.RenderReserve.onTrim(::stopPreparing)
    }

    internal fun offerUnused(solid: Boolean, resource: T) {
        val accepted = synchronized(unused) {
            if (stopped || unused.count { it.first == solid } >= (if (solid) 3 else 1)) false
            else unused.add(solid to resource)
        }
        if (!accepted) release(resource)
    }

    internal fun takeUnused(solid: Boolean, write: (T) -> Boolean): T? {
        val mesh = synchronized(unused) {
            val index = unused.indexOfFirst { it.first == solid }
            if (index < 0) return null
            unused.removeAt(index).second
        }
        // SDK 写入和释放都可能阻塞，绝不持锁调用。失败必须回到原来的完整创建路径。
        if (runCatching { write(mesh) }.getOrDefault(false)) return mesh
        release(mesh)
        return null
    }

    internal fun stopPreparing() {
        onPressure = null
        val stale = synchronized(unused) {
            stopped = true
            unused.toList().also { unused.clear() }
        }
        stale.forEach { release(it.second) }
    }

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
        stopPreparing()
        for ((_, resource) in entries.values) release(resource)
        entries.clear()
    }
}
