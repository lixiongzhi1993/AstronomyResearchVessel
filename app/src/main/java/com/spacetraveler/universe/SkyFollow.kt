package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalacticFrame
import com.spacetraveler.galaxy.GalacticObserver
import com.spacetraveler.galaxy.GalacticOdometry
import com.spacetraveler.math.DoubleVec3

/**
 * 本帧天球跟随的结论（组合根拿它做两件事：转天球、排烘焙）。
 *
 * @param bandYawRadians 银河带相对模型零方位的偏航（弧度，归一化到 `(-π, π]`）；
 *   不在星系内时恒为 `0`
 * @param bakeOrder 本帧**新排入**的一次烘焙；没有新排入时为 `null`
 */
data class SkyFollowTick(
    val bandYawRadians: Float,
    val bakeOrder: GalaxySkyBakeOrder?,
)

/**
 * 只保留一个请求。飞行中允许提交更接近当前位置的中间图，下一帧继续追赶。
 * 折返时撤销不再合适的请求。只有成功提交的订单能推进采样基线。
 */
class SkyFollow {
    val odometry = GalacticOdometry()
    private var lastTravelledLightYears = 0.0
    private var requested: GalaxySkyBakeOrder? = null
    private var applied: GalaxySkyBakeOrder? = null
    private var framesSinceRequest = 0
    private var home: GalaxySkyBakeOrder? = null

    val isTracking get() = odometry.isTracking
    val galaxyId get() = odometry.galaxyId
    val observer get() = odometry.observer
    val poleAxisSky get() = odometry.frame?.poleSky
    val appliedSkyKey get() = applied?.key
    val pendingSkyKey get() = requested?.key
    val pendingOrder get() = requested
    val usesHomePanorama get() = home != null && requested == home

    fun enter(
        galaxyId: String,
        diskRadiusKpc: Double,
        frame: GalacticFrame,
        travelledLightYears: Double,
        start: GalacticObserver? = null,
        spiral: Boolean = false,
        boundaryKpc: Double? = null,
    ): GalaxySkyBakeOrder {
        lastTravelledLightYears = travelledLightYears.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        if (this.galaxyId == galaxyId && start == null) return requireNotNull(requested)
        val point = start ?: GalacticObserver(galaxyId, ENTRY_OBSERVER_RADIUS_KPC, 0.0, 0.0)
        require(point.galaxyId == galaxyId)
        odometry.enter(point, diskRadiusKpc, frame, spiral, boundaryKpc)
        home = if (galaxyId == HomeGalaxy.ID) GalaxySkyBakeOrder.entry(galaxyId) else null
        applied = null
        return request(currentOrder())
    }

    fun leave() {
        odometry.leave()
        lastTravelledLightYears = 0.0
        requested = null
        applied = null
        home = null
        framesSinceRequest = 0
    }

    /** 跨星系航段只消费里程，不把星系间距离加入盘内位移。 */
    fun advance(travelledLightYears: Double, heading: DoubleVec3, integrate: Boolean = true) {
        if (!travelledLightYears.isFinite() || travelledLightYears < 0.0) return
        val step = travelledLightYears - lastTravelledLightYears
        lastTravelledLightYears = travelledLightYears
        if (integrate && step > 0.0) odometry.advance(step, heading)
    }

    /** T-TEST：合并物理推进与取单，便于纯函数回放 · SkyFollowTest · 测试分开驱动后可删 */
    fun tick(galaxyId: String?, travelledLightYears: Double, heading: DoubleVec3): SkyFollowTick {
        if (galaxyId == null || this.galaxyId != galaxyId) {
            leave()
            return SkyFollowTick(0f, null)
        }
        advance(travelledLightYears, heading)
        return poll()
    }

    fun poll(isOutstanding: (String) -> Boolean = { false }): SkyFollowTick {
        val point = observer ?: return SkyFollowTick(0f, null)
        val old = applied
        val pending = requested
        val localHome = home
        val next = when {
            // 回家用半个阈值的滞回带，防止在高清入口和动态天空之间来回切换。
            localHome != null && odometry.distanceTo(localHome.observer) <= 0.5 -> localHome
            old != null && !odometry.rebakeDue() -> old
            pending == null || pending === old -> currentOrder()
            ++framesSinceRequest < PENDING_TIMEOUT_FRAMES -> pending
            // 慢设备一张图可能超过 900 帧。只在证实丢单后重排，不能让飞行中的新键饿死旧任务。
            isOutstanding(pending.key) -> {
                framesSinceRequest = 0
                pending
            }
            else -> currentOrder()
        }
        val order = when {
            next === old -> { requested = old; null }
            next === pending && framesSinceRequest < PENDING_TIMEOUT_FRAMES -> null
            else -> request(next)
        }
        val yaw = -Math.toRadians(Math.IEEEremainder(point.azimuthDegrees, 360.0))
        return SkyFollowTick(yaw.toFloat(), order)
    }

    fun takeApplicableOrder(isReady: (String) -> Boolean): GalaxySkyBakeOrder? {
        val order = requested ?: return null
        val old = applied
        if (order.key == old?.key || !isReady(order.key)) return null
        if (old != null && order !== home &&
            odometry.distanceTo(order.observer) >= odometry.distanceTo(old.observer)
        ) {
            // 就绪时已飞到另一侧。下帧按最新位置补单，不为更远的图注册 GPU 资源。
            requested = old
            return null
        }
        return order
    }

    fun onBound(key: String) {
        val order = requested?.takeIf { it.key == key } ?: return
        applied = order
        odometry.markBaked(order.observer)
    }

    fun onDropped() {
        applied = null
    }

    fun statusText() = odometry.statusText() + " 窗外键=${appliedSkyKey ?: "-"} 待烘键=${pendingSkyKey ?: "-"}"

    private fun currentOrder(): GalaxySkyBakeOrder {
        home?.let { if (applied == null && odometry.distanceTo(it.observer) < 1.0 - 1e-9) return it }
        val point = requireNotNull(observer)
        return GalaxySkyBakeOrder.following(point.galaxyId, point.radiusKpc, point.heightKpc, point.azimuthDegrees)
    }

    private fun request(order: GalaxySkyBakeOrder): GalaxySkyBakeOrder {
        requested = order
        framesSinceRequest = 0
        return order
    }

    companion object {
        const val PENDING_TIMEOUT_FRAMES = 900
        const val ENTRY_OBSERVER_RADIUS_KPC = 8.15
    }
}
