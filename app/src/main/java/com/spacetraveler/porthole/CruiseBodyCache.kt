package com.spacetraveler.porthole

import com.spacetraveler.planet.BodyScale
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.adapter.DiscCloudInput

/** 主线程只保留当前行星系。中心、尺度和云量不随视角变化，光照、相位与分级仍按帧更新。 */
internal class CruiseBodyCache(
    private val buildSources: (PlanetarySystem) -> List<ProxyBodySource>,
    private val buildCloud: (PlanetarySystem) -> DiscCloudInput?,
    private val prefetch: ((BodyScale) -> Boolean)?,
) {
    internal val preparation = CruiseResourcePlan()
    var system: PlanetarySystem? = null
        private set
    var displayed: List<com.spacetraveler.universe.SkyBody> = emptyList()
    private var targetId: String? = null
    private var nearby: String? = null
    private var lockedAt = 0L
    private var pending: BodyScale? = null
    var sources: List<ProxyBodySource> = emptyList()
        private set
    var earthCloud: DiscCloudInput? = null
        private set

    fun update(current: PlanetarySystem) {
        // 与 SystemGeometryCache 相同，按不可变实例失效。同名系统重建也需要重新取资料。
        if (system === current) return
        displayed = emptyList()
        sources = buildSources(current)
        earthCloud = buildCloud(current)
        system = current
        nearby = null
        targetId = null
        pending = null
    }

    /** 恢复近轨存档时，转头前就可以解码大行星。只占用已有的一个预取槽，锁定优先。 */
    fun warmNearby(label: String) {
        if (targetId != null || nearby == label) return
        val body = sources.firstOrNull { it.label == label }?.body ?: return
        if (prefetch?.invoke(body) == true) nearby = label
    }

    /** 稳定锁定一秒后才尝试预取。返回 false 表示当前有可见资源需要处理，稍后再试。 */
    fun updateLock(id: String?, nowNanos: Long) {
        val request = prefetch ?: return
        if (targetId != id) {
            targetId = id
            lockedAt = nowNanos
            pending = if (id == null) null else sources.firstOrNull { it.label == id }?.body
        }
        val body = pending ?: return
        if (nowNanos - lockedAt >= 1_000_000_000L && request(body)) pending = null
    }
}
