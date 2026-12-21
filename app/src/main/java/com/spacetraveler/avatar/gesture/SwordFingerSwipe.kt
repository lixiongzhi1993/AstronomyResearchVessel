package com.spacetraveler.avatar.gesture

import com.spacetraveler.math.Vec3

/**
 * 剑指竖直滑动的**触发事件**（纯 Kotlin，无 SDK）。
 *
 * 语义是「模式切换」的离散事件：一次滑动只产生一次展开或收起，不是持续指向
 * （用户 2026-12-07 手势规范 §一）。[originM] 是**滑动起点**（窗口内最早那一点的手心位置），
 * 下滑展开时菜单以它为锚。
 */
sealed interface SwordSwipeEvent {

    /** 滑动起点的手心位置（米，Stage 坐标）。 */
    val originM: Vec3

    /** 窗口内最早一点的 y（米）。 */
    val fromY: Float

    /** 当前（触发那一刻）手心的 y（米）。 */
    val toY: Float

    /** 竖直位移的绝对值（米）。 */
    val distanceM: Float

    /** 窗口覆盖时长（秒）。 */
    val elapsedSeconds: Float

    /** 触发后的累计触发次数（含本次）。 */
    val fires: Int

    /** 下滑：召唤 / 展开菜单。 */
    data class Down(
        override val originM: Vec3,
        override val fromY: Float,
        override val toY: Float,
        override val distanceM: Float,
        override val elapsedSeconds: Float,
        override val fires: Int,
    ) : SwordSwipeEvent

    /** 上滑：收起菜单。 */
    data class Up(
        override val originM: Vec3,
        override val fromY: Float,
        override val toY: Float,
        override val distanceM: Float,
        override val elapsedSeconds: Float,
        override val fires: Int,
    ) : SwordSwipeEvent

    /**
     * 一行触发日志。
     *
     * 验收要求（手势规范 §七）必须能读到 `distance≈0.12 elapsed≈0.3 fires=1`，
     * 所以这里把四个量都写全，不写"识别成功"这种看不出依据的话。
     */
    fun describe(): String {
        val direction = if (this is Down) "down" else "up"
        return "swipe $direction from y=${"%.3f".format(fromY)} to y=${"%.3f".format(toY)} " +
            "distance=${"%.3f".format(distanceM)} elapsed=${"%.2f".format(elapsedSeconds)} fires=$fires"
    }
}

/**
 * 一帧掌心读数（供 [SwordFingerSwipeDetector.update] 与 replay 用）。
 *
 * @param timeSeconds 单调递增秒（由调用方传入，内部不读墙钟 / 帧号）
 * @param palmM 掌心位置（米，Stage 坐标）；`null` = 本帧没有掌心关节
 * @param isSword 本帧是否被判为剑指（[HandGesture.SWORD]）
 */
data class SwordSwipeSample(
    val timeSeconds: Float,
    val palmM: Vec3?,
    val isSword: Boolean,
)

/**
 * 一帧判定结果。
 *
 * @param event 本帧触发的事件；`null` = 没触发
 * @param isSword 本帧是否处于剑指（含 0.12 s 宽限内的短暂丢失）
 * @param suppressPointer `true` = 本帧的点击 / 抓取必须被吞掉（同一次手势只允许一个语义）
 * @param trackPoints 当前轨迹点数（诊断用）
 */
data class SwordSwipeFeedback(
    val event: SwordSwipeEvent? = null,
    val isSword: Boolean = false,
    val suppressPointer: Boolean = false,
    val trackPoints: Int = 0,
)

/**
 * **剑指竖直滑动判定器**（纯逻辑、无场景依赖、时间轴可注入）。
 *
 * 规范来源：用户 2026-12-07 的《手势规范：剑指竖直滑动》与 `xr-hand-gesture-playbook(2).md`。
 * 这里只做三件事：维护最近 0.9 s 的掌心轨迹、按窗口位移判滑动、给出互斥信号。
 * 手形判定在 [HandGestureClassifier]（本类只接收 `isSword` 布尔）。
 *
 * ## 为什么是"滑动窗口"而不是"手势成形后计时"
 *
 * 用户看清菜单再滑是正常行为（规范 §六「不要从剑指成形那一刻开始计时」）：
 * 从成形时刻计时必然超时。这里每帧只看**最近 0.9 s 的轨迹**，与剑指保持了多久无关。
 *
 * ## 为什么起点是"窗口内最早一点"而不是滚动刷新的起点
 *
 * 单帧位移可能大于刷新阈值，滚动刷新起点会让累计位移永远到不了触发阈值
 * （规范 §六「不要用起点前移 / 刷新起点的方式累计位移」）。
 *
 * ## 时间
 *
 * 所有时间由调用方传入（单调递增秒）。内部不读 `System.nanoTime()`、不读帧号，
 * 因此可以对同一段合成轨迹逐帧重放（无头可复现）。
 *
 * ## 参数（全部有依据，不是随手写的）
 *
 * @param maxWindowSeconds 轨迹窗口 0.9 s：覆盖 120 Hz 的 108 帧，留出"停顿后起划"的余量
 * @param minWindowSeconds 窗口至少覆盖 0.15 s，更短算抖动
 * @param minTravelMeters 向上的竖直位移下限 0.12 m（约一拳）：更小会被日常说话手势误触。
 *   下滑另有系数 [downTravelScale]（用户 2026-12-07：下滑要比上滑更灵敏）
 * @param downTravelScale 下滑方向的行程系数：`阈值 = minTravelMeters × 本系数`
 * @param maxHorizontalTangent 水平分量上限 `tan(35°) × |Δy|`：允许斜划，不接受横向挥手
 * @param cooldownSeconds 触发后 0.25 s 冷却：防止一次下滑展开后又被反向手势收起
 * @param lostGraceSeconds 剑指分类短暂丢失 0.12 s 内不清轨迹（一两帧判不成剑指不算结束）
 */
class SwordFingerSwipeDetector(
    private val maxWindowSeconds: Float = MAX_WINDOW_SECONDS,
    private val minWindowSeconds: Float = MIN_WINDOW_SECONDS,
    private val minTravelMeters: Float = MIN_TRAVEL_METERS,
    private val downTravelScale: Float = DOWN_TRAVEL_SCALE,
    private val maxHorizontalTangent: Float = MAX_HORIZONTAL_TANGENT,
    private val cooldownSeconds: Float = COOLDOWN_SECONDS,
    private val lostGraceSeconds: Float = LOST_GRACE_SECONDS,
) {

    /** 轨迹时间戳（环形缓冲）。 */
    private val sampleTimes = FloatArray(CAPACITY)

    /** 轨迹 x / y / z（米，Stage 坐标；与 [sampleTimes] 同下标）。 */
    private val sampleX = FloatArray(CAPACITY)
    private val sampleY = FloatArray(CAPACITY)
    private val sampleZ = FloatArray(CAPACITY)

    /** 环形缓冲里最旧一点的下标。 */
    private var headIndex = 0

    /** 当前有效点数（`0..CAPACITY`）。 */
    private var pointCount = 0

    /** 上一次收到的时间（检测时间倒流 / 换时钟，用）。 */
    private var lastTimeSeconds = Float.NEGATIVE_INFINITY

    /** 最近一次"是剑指"的时间（宽限判据）。 */
    private var lastSwordSeconds = Float.NEGATIVE_INFINITY

    /** 冷却结束时间。 */
    private var cooldownUntilSeconds = Float.NEGATIVE_INFINITY

    /** 累计触发次数（诊断 / 验收日志）。 */
    var fires: Int = 0
        private set

    /** 当前轨迹点数（测试与诊断用）。 */
    val trackPoints: Int
        get() = pointCount

    /**
     * 喂一帧。
     *
     * @param sample 本帧掌心读数（时间必须单调递增）
     * @return 本帧事件 + 互斥信号
     */
    fun update(sample: SwordSwipeSample): SwordSwipeFeedback {
        val now = sample.timeSeconds
        // 时间倒流：换了一次时钟（或调试重放），旧轨迹不能混着用
        if (now < lastTimeSeconds) {
            clearTrack()
            lastSwordSeconds = Float.NEGATIVE_INFINITY
            cooldownUntilSeconds = Float.NEGATIVE_INFINITY
        }
        lastTimeSeconds = now
        prune(now - maxWindowSeconds)

        val coolingDown = now < cooldownUntilSeconds
        val withinGrace = now - lastSwordSeconds <= lostGraceSeconds

        // 剑指：记轨迹；冷却期内不记（否则冷却一结束就可能拿冷却期里的反向动作立即触发）
        val appended = sample.isSword && sample.palmM != null && !coolingDown
        if (appended) {
            lastSwordSeconds = now
            append(now, sample.palmM!!)
        } else if (!sample.isSword && !withinGrace) {
            // 超过宽限仍不是剑指：这次手势结束，轨迹作废
            clearTrack()
        }

        val isSwordNow = sample.isSword || withinGrace
        val suppressPointer = isSwordNow || coolingDown

        // 只有本帧真的记了轨迹才判滑动：掌心缺失时拿旧轨迹 + 新时间戳会算出假位移
        val event = if (appended) evaluate(now) else null
        if (event != null) {
            // 触发后立刻清空：一次滑动只产生一次事件
            clearTrack()
            cooldownUntilSeconds = now + cooldownSeconds
        }
        return SwordSwipeFeedback(
            event = event,
            isSword = isSwordNow,
            suppressPointer = suppressPointer,
            trackPoints = pointCount,
        )
    }

    /** 便捷重载（宿主每帧调用）。 */
    fun update(nowSeconds: Float, palmM: Vec3?, isSword: Boolean): SwordSwipeFeedback =
        update(SwordSwipeSample(timeSeconds = nowSeconds, palmM = palmM, isSword = isSword))

    /**
     * 逐帧重放一段合成轨迹（调试注入 / 单测同一入口）。
     *
     * 重放前会清空内部状态，因此同一个检测器可以反复重放同一段轨迹。
     *
     * @param samples 轨迹（时间必须单调递增）
     * @return 本次重放触发的事件（按发生顺序）
     */
    fun replay(samples: List<SwordSwipeSample>): List<SwordSwipeEvent> {
        reset()
        val events = ArrayList<SwordSwipeEvent>(2)
        for (sample in samples) {
            update(sample).event?.let { events += it }
        }
        return events
    }

    /** 清空轨迹与时间状态（**不清** [fires]：它是"这个进程触发过几次"的累计量）。 */
    fun reset() {
        clearTrack()
        lastTimeSeconds = Float.NEGATIVE_INFINITY
        lastSwordSeconds = Float.NEGATIVE_INFINITY
        cooldownUntilSeconds = Float.NEGATIVE_INFINITY
    }

    /**
     * 按窗口位移判一次滑动。
     *
     * @param now 当前时间（秒）
     * @return 触发的事件；不满足任一条件返回 `null`
     */
    private fun evaluate(now: Float): SwordSwipeEvent? {
        if (pointCount < 2) return null
        val elapsed = now - sampleTimes[headIndex]
        if (elapsed < minWindowSeconds) return null
        val fromY = sampleY[headIndex]
        val toY = sampleY[lastIndex()]
        val deltaY = toY - fromY
        val travel = kotlin.math.abs(deltaY)
        // 浮点容差 0.1 mm：验收要求"恰好阈值触发"，而 float 相减会得到 0.1199999。
        // 阈值分方向：下滑 0.105 m、上滑 0.12 m（用户 2026-12-07 要求下滑灵敏 10%–15%）
        if (travel + TRAVEL_EPSILON_M < travelThresholdMeters(deltaY)) return null
        val deltaX = sampleX[lastIndex()] - sampleX[headIndex]
        val deltaZ = sampleZ[lastIndex()] - sampleZ[headIndex]
        val horizontal = kotlin.math.sqrt(deltaX * deltaX + deltaZ * deltaZ)
        // 水平容差随竖直位移放大（允许斜划），但横向挥手一定超限
        if (horizontal > maxHorizontalTangent * travel) return null
        fires += 1
        val origin = Vec3(sampleX[headIndex], fromY, sampleZ[headIndex])
        return if (deltaY < 0f) {
            SwordSwipeEvent.Down(
                originM = origin,
                fromY = fromY,
                toY = toY,
                distanceM = travel,
                elapsedSeconds = elapsed,
                fires = fires,
            )
        } else {
            SwordSwipeEvent.Up(
                originM = origin,
                fromY = fromY,
                toY = toY,
                distanceM = travel,
                elapsedSeconds = elapsed,
                fires = fires,
            )
        }
    }

    /**
     * 这个方向要滑多远才算一次手势（米，正数）。
     *
     * 不对称是刻意的（用户 2026-12-07 需求）：下滑是"显示 HUD"，是玩家把界面找回来的方向，
     * 宁可略灵敏；上滑是"隐藏 HUD"，误触会直接吞掉正在读的界面，所以保持基准行程。
     *
     * @param deltaY 窗口内竖直位移（米，正 = 上滑）
     * @return 下滑 `minTravelMeters × downTravelScale`，上滑 `minTravelMeters`
     */
    private fun travelThresholdMeters(deltaY: Float): Float =
        if (deltaY < 0f) minTravelMeters * downTravelScale else minTravelMeters

    /** 追加一点；缓冲满时丢最旧一点。 */
    private fun append(timeSeconds: Float, palmM: Vec3) {
        if (pointCount == CAPACITY) {
            headIndex = (headIndex + 1) % CAPACITY
            pointCount -= 1
        }
        val index = (headIndex + pointCount) % CAPACITY
        sampleTimes[index] = timeSeconds
        sampleX[index] = palmM.x
        sampleY[index] = palmM.y
        sampleZ[index] = palmM.z
        pointCount += 1
    }

    /** 丢掉早于 [cutoffSeconds] 的点。 */
    private fun prune(cutoffSeconds: Float) {
        while (pointCount > 0 && sampleTimes[headIndex] < cutoffSeconds) {
            headIndex = (headIndex + 1) % CAPACITY
            pointCount -= 1
        }
    }

    /** 最新一点的下标。 */
    private fun lastIndex(): Int = (headIndex + pointCount - 1) % CAPACITY

    /** 清空轨迹（保留累计触发次数）。 */
    private fun clearTrack() {
        headIndex = 0
        pointCount = 0
    }

    companion object {

        /** 轨迹环形缓冲容量：0.9 s × 120 Hz ≈ 108，取 128 留余量。 */
        const val CAPACITY: Int = 128

        /** 轨迹窗口（秒）。 */
        const val MAX_WINDOW_SECONDS: Float = 0.9f

        /** 窗口最短覆盖时长（秒）：更短算抖动。 */
        const val MIN_WINDOW_SECONDS: Float = 0.15f

        /** 竖直位移下限（米，约一拳）。这是**上滑**（隐藏 HUD）的阈值。 */
        const val MIN_TRAVEL_METERS: Float = 0.12f

        /**
         * 下滑（显示 HUD）相对上滑的行程系数 `0.875`。
         *
         * `0.12 m × 0.875 = 0.105 m`：下滑少滑 12.5% 就触发 —— 灵敏度比上滑高约 12.5%，
         * 落在用户 2026-12-07 要求的「高 10%～15%」区间内（取中点）。
         * 方向为什么不对称：下滑是恢复界面、上滑是吞掉界面，误触代价不同。
         */
        const val DOWN_TRAVEL_SCALE: Float = 0.875f

        /**
         * 水平分量上限的斜率：`tan(35°) ≈ 0.700`。
         *
         * 35° 是规范给的：允许明显斜划，但横向挥手（≈90°）一定超限。
         */
        const val MAX_HORIZONTAL_TANGENT: Float = 0.7002f

        /** 触发后的冷却（秒）。 */
        const val COOLDOWN_SECONDS: Float = 0.25f

        /** 剑指丢失宽限（秒）。 */
        const val LOST_GRACE_SECONDS: Float = 0.12f

        /**
         * 位移比较的浮点容差（米，0.1 mm）。
         *
         * 只吸收 float 相减误差：验收要求"0.12 m 触发"，而 `1.30f − 1.18f` 在 float 下是
         * 0.1199999，没有这条容差会把边界值判成"不够一拳"。
         */
        const val TRAVEL_EPSILON_M: Float = 1e-4f
    }
}
