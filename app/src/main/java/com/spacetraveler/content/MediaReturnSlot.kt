package com.spacetraveler.content

/**
 * 从座舱进入沉浸播放时交给下一次回舱的一份资源。只在主线程调用。
 * 新宿主成功接收后由它负责释放，交接失败、替换或内存回收时由本槽释放。
 * 不保存场景、坐标、宿主或视图。
 */
internal class MediaReturnSlot<T : Any>(private val release: (T) -> Unit) {
    private var parked: T? = null

    val occupied: Boolean get() = parked != null

    fun park(value: T) {
        if (parked === value) return
        clear()
        parked = value
    }

    fun take(accept: (T) -> Boolean): T? {
        val value = parked ?: return null
        parked = null
        if (accept(value)) return value
        release(value)
        return null
    }

    fun clear() {
        val value = parked ?: return
        parked = null
        release(value)
    }
}
