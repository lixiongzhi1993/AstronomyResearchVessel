package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalacticFrame
import com.spacetraveler.galaxy.GalacticObserver
import com.spacetraveler.galaxy.GalacticOdometry
import com.spacetraveler.math.DoubleVec3
import kotlin.math.PI

/**
 * 本帧天球跟随的结论（组合根拿它做两件事：转天球、排烘焙）。
 *
 * @param bandYawRadians 银河带相对进入点的累计偏航（弧度，归一化到 `(-π, π]`）；
 *   不在星系内时恒为 `0`
 * @param bakeOrder 本帧**新排入**的一次烘焙；没有新排入时为 `null`
 */
data class SkyFollowTick(
    val bandYawRadians: Float,
    val bakeOrder: GalaxySkyBakeOrder?,
)

/**
 * **天球跟随**的决策层：把"这一帧飞了多远 + 朝天上哪个方向"变成"天球该转多少、该不该重烘"。
 *
 * ## 它做什么、不做什么
 *
 * | 层 | 职责 |
 * | --- | --- |
 * | 本类 | 持有 [GalacticOdometry]、记上一帧里程、决定偏航角与要烘的桶 |
 * | 组合根（`PortholeEditorHost`） | 每帧喂里程与航向；拿结果去 `setGalaxyBandYaw` / `GalaxySkyTextureCache.request` / 换贴图 |
 * | 平台层 | 转实体、建 `TextureResource` |
 *
 * 本类**不 import 任何平台 SDK、不碰线程、不碰贴图**，所以可以直接在 JVM 上测
 * （[SkyFollowTest]）：这也是 `modular-decoupling.mdc` 的验金石。
 *
 * ## 为什么里程要由外面喂，而不在这里读速度
 *
 * `FlightSession` 已经有一份**被夹到目标距离、并在换段时归零**的里程读数
 * （`warpTravelledLightYears`）。在这里用"速度 × dt"另算一遍会与它漂：
 * 降档会当场把前进分量归零、逼近调度会直接改写速度指令，两种情况下速度在帧间是跳变的。
 *
 * ## 为什么只对程序化档生效
 *
 * 母星系（`SkyProfile.HOME`）窗外是离线烘好的全景贴图，跟随要靠另一套离线观察者网格
 * （方案 §3.4 / Q1=B），本轮还没有。所以调用方只在程序化档调用 [enter]；
 * 本类本身与剖面无关，网格做好了接进来即可。
 *
 * ## 线程约定
 *
 * 非线程安全，只在组合根（UI 线程）调用。烘焙线程只收到 [GalaxySkyBakeOrder] 的**值**。
 */
class SkyFollow {

    /** 星系内位置积分器（唯一写者就是本类）。 */
    private val odometry = GalacticOdometry()

    /** 上一帧的里程读数（光年）：与 [FlightSession.warpTravelledLightYears] 同一把尺子。 */
    private var lastTravelledLightYears: Double = 0.0

    /** 已经排入烘焙、还没被换上的那张订单；同一桶只排一次队。 */
    private var requestedOrder: GalaxySkyBakeOrder? = null

    /** 当前窗外的天图对应哪个键；`null` = 还没换上（用的仍是抵达那张或上一张）。 */
    private var appliedKey: String? = null

    /**
     * 距上次排烘焙过了多少帧（`tick` 每帧 +1，排新单时清零）。
     *
     * 只用于兜底超时（见 [isPendingStale]），不参与任何视觉判断。
     */
    private var framesSinceRequest: Int = 0

    /** 是否正在跟踪（在某个星系内）。 */
    val isTracking: Boolean get() = odometry.isTracking

    /** 正在跟踪的星系 id；不在星系内时为 `null`。 */
    val galaxyId: String? get() = odometry.galaxyId

    /** 当前观察者（只读快照）；不在星系内时为 `null`。 */
    val observer: GalacticObserver? get() = odometry.observer

    /** 盘面银极在天球里的方向；用它当方位角的旋转轴（倾斜盘也转对轴）。不在跟踪时为 `null`。 */
    val poleAxisSky: DoubleVec3? get() = odometry.frame?.poleSky

    /** 当前窗外的天图键；还没换过时为 `null`。 */
    val appliedSkyKey: String? get() = appliedKey

    /** 已排入烘焙、等着换上的天图键；没有待换时为 `null`。 */
    val pendingSkyKey: String? get() = requestedOrder?.key

    /**
     * 进入一个星系：把"现在的位置"设为跟随基线。
     *
     * 幂等：已经在同一颗星系里时只把里程读数对齐（不重置基线），
     * 否则每次重进程序化档都会把天图打回进入点那一张。
     *
     * @param galaxyId 星系稳定 id
     * @param diskRadiusKpc 该星系的盘半径（kpc）：半径读数夹紧的基准
     * @param frame 盘面在天球里的姿态（`GalacticFrame`）
     * @param travelledLightYears 当前航段已飞里程（光年）：`enter` 之后的第一帧不会算出一大段位移
     * @return 进入点对应的烘焙订单（调用方拿它去 `GalaxySkyTextureCache.request`）
     */
    fun enter(
        galaxyId: String,
        diskRadiusKpc: Double,
        frame: GalacticFrame,
        travelledLightYears: Double,
    ): GalaxySkyBakeOrder {
        val travelled = sanitizeTravelled(travelledLightYears)
        if (odometry.isTracking && odometry.galaxyId == galaxyId) {
            lastTravelledLightYears = travelled
            return existingEntryOrder(galaxyId)
        }
        odometry.leave()
        odometry.enter(
            observer =
                GalacticObserver(
                    galaxyId = galaxyId,
                    radiusKpc = ENTRY_OBSERVER_RADIUS_KPC,
                    heightKpc = 0.0,
                    azimuthDegrees = 0.0,
                ),
            diskRadiusKpc = diskRadiusKpc,
            frame = frame,
        )
        lastTravelledLightYears = travelled
        requestedOrder = null
        appliedKey = null
        val observer = requireNotNull(odometry.observer) { "enter 之后观察者不该为空" }
        val order = GalaxySkyBakeOrder.following(galaxyId, observer.radiusKpc, observer.heightKpc)
        requestedOrder = order
        return order
    }

    /** 离开星系：清空跟踪与里程基线（组合根据此把偏航角复位到 0）。 */
    fun leave() {
        odometry.leave()
        lastTravelledLightYears = 0.0
        requestedOrder = null
        appliedKey = null
        framesSinceRequest = 0
    }

    /**
     * 推进一帧。
     *
     * @param galaxyId 本帧所在星系的 id（**窗外那颗**，来自 `appliedProceduralGalaxyId`）；`null` = 已不在星系内
     * @param travelledLightYears 本会话累计飞行里程（光年，取 `FlightSession.travelledLightYearsTotal`：
     *   含巡航与跃迁，单调递增 —— 航段里程 `warpTravelledLightYears` 在巡航段不涨，不能当位移尺子）
     * @param heading 本帧前进方向的**天球**单位向量（取 `FlightState.headingDirection()`：船头方向，
     *   与前进分量同向；锁定目标方向在自动对准完成前与真实位移有夹角，不能当位移方向）
     * @return 本帧结论（偏航角 + 要不要重烘）
     */
    fun tick(galaxyId: String?, travelledLightYears: Double, heading: DoubleVec3): SkyFollowTick {
        val travelled = sanitizeTravelled(travelledLightYears)
        val step = travelled - lastTravelledLightYears
        lastTravelledLightYears = travelled
        if (galaxyId == null || !odometry.isTracking || odometry.galaxyId != galaxyId) {
            if (odometry.isTracking) leave()
            return SkyFollowTick(bandYawRadians = 0f, bakeOrder = null)
        }
        if (step > 0.0) odometry.advance(step, heading)
        framesSinceRequest++
        val observer = odometry.observer ?: return SkyFollowTick(bandYawRadians = 0f, bakeOrder = null)
        var order: GalaxySkyBakeOrder? = null
        if (odometry.rebakeDue()) {
            val candidate = GalaxySkyBakeOrder.following(observer.galaxyId, observer.radiusKpc, observer.heightKpc)
            if (candidate.key != requestedOrder?.key && isPendingStale(candidate)) {
                requestedOrder = candidate
                framesSinceRequest = 0
                order = candidate
            }
        }
        return SkyFollowTick(bandYawRadians = bandYawRadiansOf(observer), bakeOrder = order)
    }

    /**
     * 本帧该换上的天图订单：已经烘好、且与当前窗外那张不同。
     *
     * 返回**订单**而不是裸键：`TextureResource.create` 失败时要按同一份观察者参数
     * 重新排烘焙，只有键是排不出这一次烘焙的。
     *
     * @param isReady 查询缓存是否就绪（组合根传 `GalaxySkyTextureCache::isReady`，测试传假实现）
     * @return 该换的订单；没有可换的时候为 `null`
     */
    fun takeApplicableOrder(isReady: (String) -> Boolean): GalaxySkyBakeOrder? {
        val order = requestedOrder ?: return null
        if (order.key == appliedKey) return null
        return if (isReady(order.key)) order else null
    }

    /**
     * 报告"这张天图已经绑到窗外了"：记下键，并把当前读数标成已烘。
     *
     * 必须在**换图成功之后**调用。提前调用会让下一次 [tick] 不再要求重烘，
     * 表现是"飞过了阈值，天图却停在旧位置"。
     *
     * @param key 已绑上的天图键
     */
    fun onBound(key: String) {
        appliedKey = key
        odometry.markBaked()
    }

    /**
     * 报告"窗外已经改黑底了"：原来那张天图不再挂在窗外，读数必须跟着变。
     *
     * 为什么不能只是不管它：`statusText` 的「窗外键」就是给取证用的，
     * 失败后还报着那张键会让人以为"天图还在窗外"，A/B 截图与日志就无法互相印证。
     * **待烘槽故意保留**：那张图已经判为烘不出来，清掉槽位会让 [tick] 每帧都想重排同一个键。
     */
    fun onDropped() {
        appliedKey = null
    }

    /** 一行状态（日志 `SKY-FOLLOW` 用）。 */
    fun statusText(): String {
        val suffix = " 窗外键=${appliedKey ?: "-"} 待烘键=${requestedOrder?.key ?: "-"}"
        return odometry.statusText() + suffix
    }

    /**
     * 待烘的那张订单是不是**卡住了**（可以覆盖）。
     *
     * ## 为什么要有这一层
     *
     * 实测 2026-11-15（模拟器，星系档）：一帧位移几百 kpc，桶号帧帧都变，于是每帧都排
     * 一次新烘焙（`越过阈值` 一帧十条），而一张图要 4.6 s —— 队列永远清不空、缓存反复淘汰。
     * 正常路径的节流靠"上一张换上"（[onBound] 之后待烘槽才空出来），
     * 这一层只是兜底：烘失败 / 缓存被挤掉时待烘槽会一直占着，超时后允许重排。
     *
     * 900 帧 ≈ 15 s（60 fps）= 4.6 s 烘焙耗时留三倍余量。纯 JVM 拿不到真实时间，
     * 所以用帧数而不是秒；模拟器 1 fps 时这条超时会被拉长，但那时更不该重排。
     *
     * @param candidate 本帧想排的订单
     * @return `true` = 可以覆盖待烘订单
     */
    private fun isPendingStale(candidate: GalaxySkyBakeOrder): Boolean {
        if (requestedOrder == null) return true
        if (requestedOrder!!.key == candidate.key) return false
        // 已换上 = 待烘槽空着，可以排下一张
        if (requestedOrder!!.key == appliedKey) return true
        return framesSinceRequest >= PENDING_TIMEOUT_FRAMES
    }

    /** 幂等 [enter] 时复用同一份进入点订单（不重建基线）。 */
    private fun existingEntryOrder(galaxyId: String): GalaxySkyBakeOrder {
        val observer = requireNotNull(odometry.observer) { "跟踪中观察者不该为空" }
        return GalaxySkyBakeOrder.following(galaxyId, observer.radiusKpc, observer.heightKpc)
    }

    /** 非有限的里程读数按"没动"处理：一帧坏数不该把几十兆光年灌进位移。 */
    private fun sanitizeTravelled(value: Double): Double = if (value.isFinite()) value.coerceAtLeast(0.0) else 0.0

    companion object {

        /**
         * 待烘订单的兜底超时（帧，60 fps 下 ≈15 s）。
         *
         * 一张天图实测烘焙 4.6 s，留三倍余量。**只在"上一张一直没换上"时才生效**：
         * 正常路径的节流是 [onBound] —— 换上之前不再排新单。
         */
        const val PENDING_TIMEOUT_FRAMES: Int = 900

        /**
         * 进入点的半径（kpc）。
         *
         * 与 `InteriorSkyParameters.DEFAULT_OBSERVER_RADIUS_KPC`（8.15）是同一个数：
         * 抵达那张天图就是按它烘的，跟随必须从同一个点起步，否则第一张跟随图
         * 会与抵达图差出好几个桶，表现为"刚进星系天就跳一下"。
         */
        const val ENTRY_OBSERVER_RADIUS_KPC: Double = 8.15

        /**
         * 偏航角：**负的**累计方位角，归一化到 `(-π, π]`。
         *
         * ## 为什么带负号
         *
         * 方位角是"观察者往 `l = 90°` 方向移动了 θ"。观察者前进时，盘内结构在视野里
         * **反向**扫过：取一个与观察者同半径的环元素（`l = 135°`），观察者移动 θ 后，
         * 它出现在更小的 `l` 上 —— 即整张天图要绕银极转 `-θ`。
         * 推导见 `SkyFollowTest.切向飞行只改偏航不重烘`（那里断言的是正方位角 → 负偏航）。
         *
         * ## 为什么要归一
         *
         * 长时间绕星系飞，累计弧度可以到几十弧度，`Float` 在这个量级仍有精度但比较会变得迟钝；
         * 而且 `+π` 与 `-π` 是同一个朝向，留着不归一会在 `setGalaxyBandYaw` 的阈值比较里
         * 来回抖动一帧。
         */
        private fun bandYawRadiansOf(observer: GalacticObserver): Float {
            val radians = -Math.toRadians(observer.azimuthDegrees)
            val wrapped = radians - 2.0 * PI * kotlin.math.floor((radians + PI) / (2.0 * PI))
            return wrapped.toFloat()
        }
    }
}
