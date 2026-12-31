package com.spacetraveler.content

/**
 * 舱内共用一张母星系全景。跨团时所有窗面都会解绑它，回程仍要用同一张。
 * 随舞台交给媒体回舱缓存时连同持有状态一起移交，不对同一张图重复 toGlobal。
 * 仅在主线程操作。最终释放由舞台拆除或媒体缓存清理负责。
 */
internal class HomePanorama<T : Any>(
    first: T,
    private val hold: (T) -> Boolean,
    private val retire: (T) -> Unit,
) {
    var current: T = first
        private set
    private var held = false

    fun retain(): Boolean {
        if (!held) held = hold(current)
        return held
    }

    /** 舷窗作为最后一个提交点。拒绝时保留原档位和原图，穹顶换回旧图。 */
    fun replace(candidate: T, bindDome: (T) -> Boolean, bindWindows: (T) -> Boolean): Boolean {
        if (candidate === current) return true
        if (!hold(candidate) || !bindDome(candidate)) {
            retire(candidate)
            return false
        }
        val previous = current
        if (!bindWindows(candidate)) {
            bindDome(previous)
            retire(candidate)
            return false
        }
        current = candidate
        held = true
        retire(previous)
        return true
    }
}
