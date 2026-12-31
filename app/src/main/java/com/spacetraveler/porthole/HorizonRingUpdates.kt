package com.spacetraveler.porthole

import com.spacetraveler.math.Vec3
import kotlin.math.abs

/**
 * 视界圈与轨道线共用顶点布局，每张网格有自己的写入器和索引缓存。
 * 仅成功提交的圈参与后续比较。隐藏不释放网格，拆场后必须同时丢弃写入器。
 */
internal class HorizonRingUpdates {
    var axis: Vec3? = null
        private set
    var halfAngleDegrees = -1f
        private set

    private var cachedWriter: OrbitMeshWriter? = null

    fun writer(): OrbitMeshWriter =
        cachedWriter ?: OrbitMeshWriter("WorldHorizonRing").also { cachedWriter = it }

    fun changed(normalized: Vec3, angle: Float): Boolean {
        val previous = axis ?: return true
        return Vec3.dot(previous, normalized) < WORLD_HORIZON_REBUILD_DOT ||
            abs(halfAngleDegrees - angle) > 0.05f
    }

    fun commit(normalized: Vec3, angle: Float) {
        axis = normalized
        halfAngleDegrees = angle
    }

    fun hide() {
        axis = null
        halfAngleDegrees = -1f
    }

    fun release() {
        hide()
        cachedWriter = null
    }
}
