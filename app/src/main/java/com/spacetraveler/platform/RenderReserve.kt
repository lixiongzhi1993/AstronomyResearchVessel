package com.spacetraveler.platform

import java.lang.ref.WeakReference

/**
 * 只管理可丢弃的预热资源。注册、回收都在主线程，工作线程只查询是否可以继续预取。
 * 使用弱引用，应用进程不延长舞台的寿命。收到压力信号后留出一分钟，避免下一帧又填满。
 */
internal object RenderReserve {
    private val listeners = mutableListOf<WeakReference<() -> Unit>>()
    @Volatile private var pausedAt: Long? = null

    val enabled: Boolean
        get() = pausedAt?.let { System.nanoTime() - it >= 60_000_000_000L } ?: true

    /** 返回值由资源持有者保留。 */
    fun onTrim(listener: () -> Unit): () -> Unit {
        listeners.removeAll { it.get() == null }
        listeners.add(WeakReference(listener))
        return listener
    }

    fun trim() {
        pausedAt = System.nanoTime()
        listeners.mapNotNull { it.get() }.forEach { it() }
    }
}
