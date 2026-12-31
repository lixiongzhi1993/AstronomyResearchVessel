package com.spacetraveler.porthole

/**
 * 主线程持有原始网格和显示中的偏折层。后台每次只拿走已经脱离所有实体的备用层。
 * 清除时直接换回从未改写的原始网格。销毁时在途资源仍归领取它的任务。
 */
internal class LensBuffers<T : Any>(val source: T, private val release: (T) -> Unit) {
    var visible: T = source
        private set
    private var spare: T? = null

    fun takeSpare(): T? = spare.also { spare = null }

    /** 调用方先把所有实体指向 next，成功后才交出上一帧。 */
    fun committed(next: T) {
        require(next !== source && next !== visible && spare == null)
        if (visible !== source) spare = visible
        visible = next
    }

    fun restore(bind: (T, T) -> Unit) {
        if (visible === source) return
        bind(visible, source)
        spare?.let(release)
        spare = visible
        visible = source
    }

    /** 原件由场景释放。调用方需要先移除实体或解除网格绑定。 */
    fun dispose() {
        if (visible !== source) release(visible)
        visible = source
        takeSpare()?.let(release)
    }
}
