package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.systemBodyTargetsOf

/**
 * 单个驾驶会话的最后一次投影，只在场景线程使用。复用静态天球坐标，不缓存头部、
 * 船体旋转、目标锁定或光照覆盖。行星系沿用 SystemGeometryCache 的不可变实例约定。
 */
internal class CruiseProjectionCache {
    private var last: Projection? = null

    fun project(system: PlanetarySystem, ship: SystemCruiseState, forward: Vec3): Projection {
        // 比较完整 Double 船位，不能将贴地时的微小位移舍入为相同位置。
        val previous = last
        if (previous != null && previous.system === system && previous.ship == ship && previous.forward == forward) {
            return previous
        }
        return Projection(system, ship, forward).also { last = it }
    }

    class Projection(val system: PlanetarySystem, val ship: SystemCruiseState, val forward: Vec3) {
        val bodies = SystemSkyFromCruise.bodiesOf(system, ship, forward)
        private var targets: List<WarpTarget>? = null

        /** 光照探针可能提供另一份天体列表。始终以当帧实际传给渲染器的列表生成目标。 */
        fun targetsFor(visible: List<SkyBody>): List<WarpTarget> {
            if (visible !== bodies) return systemBodyTargetsOf(system, visible, ship.distanceToStarAu())
            return targets ?: systemBodyTargetsOf(system, bodies, ship.distanceToStarAu()).also { targets = it }
        }
    }
}
