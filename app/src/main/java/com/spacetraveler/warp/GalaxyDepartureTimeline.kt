package com.spacetraveler.warp

import kotlin.math.atan
import kotlin.math.pow
import kotlin.math.tan

/**
 * 星系离别的某一帧（纯数据，渲染层照着摆）。
 *
 * 所有距离是**米**、角度是**度**、`距离` 从眼睛量到模型中心。
 * 本类不知道模型在天上哪个方向 —— 方位由调用方另给（见 `GalaxyDepartureRig.advance`）。
 *
 * @param elapsedSeconds 离别表演已走过的秒数（0 → [GalaxyDepartureTimeline.DEPARTURE_SECONDS]）
 * @param modelReady 模型建好了没有（`false` 时下面几个距离 / 角径读数仍然有效，只是没东西可画）
 * @param modelVisible 这一帧该不该显示模型（= 建好了 **且** 还没缩到亚像素）
 * @param modelDistanceM 模型中心到眼睛的距离（米，沿视线；从 14 m 涨到约 5.7 km）
 * @param angularDiameterDeg 模型的**全角**直径（度）：盘半径 3 m 在 14 m 处 ≈ 24°
 * @param angularDiameterPixels 同一角径按 [GalaxyDepartureTimeline.PIXEL_ANGULAR_DIAMETER_DEGREES]
 *   折算的像素数；`<= 1` 就是"缩成一颗像素"
 * @param finished 表演是否结束（结束 = 缩到亚像素，之后模型必须隐藏）
 */
data class GalaxyDepartureVisual(
    val elapsedSeconds: Double,
    val modelReady: Boolean,
    val modelVisible: Boolean,
    val modelDistanceM: Float,
    val angularDiameterDeg: Float,
    val angularDiameterPixels: Float,
    val finished: Boolean,
)

/**
 * 星系离别的**纯函数时间线**：把"已经离别了几秒"换算成"模型该摆多远、该多大、还看不看得见"。
 *
 * ## 它实现的是需求 1b 的后半句
 *
 * 需求原话：「飞离星系时星系远离 → 缩小 → 像素点大小消失」。
 * 2026-11-15 负责人拍板 **Q2=B**：离别保留**真 3D 点云模型**（不是 2D 贴片），
 * 把它放到 10 m 天球**外面**，靠**距离**拉开实现"远离 → 缩小 → 消失"。
 * P0 探针已实测该前提成立（天球不遮挡、远平面到 1e12 m 都不裁，见
 * `docs/changes/2026-11-15-portal-far-plane-and-outside-sky-visibility.md`）。
 *
 * ## 为什么距离按等比涨（指数），而不是按速度线性涨
 *
 * 真实的"远离"是 `d = d0 + v·t`，角径按 `1/t` 掉。在 5 s 的表演里那意味着
 * 第 1 秒就已经只剩几个像素 —— 玩家看不到"缩小"，只看到"一闪没"。
 * 等比曲线每秒把距离乘同一个倍率（本设计 ×3.73），角径每秒掉到约 1/3.7，
 * 于是 24° → 6.5° → 1.7° → 0.47° → 0.13° → 0.034° 逐秒可辨。
 * **这是表演曲线，不是物理曲线**，所以只写在时间线里、不进飞行状态。
 *
 * ## "1 像素"是怎么折算的
 *
 * SDK 不给窗孔相机的视场（KB 06），所以只能反推。三条独立来源：
 *
 * | 来源 | 换算 | 结论 |
 * | --- | --- | --- |
 * | 名义舷窗：1.2 × 0.8 m 窗、眼距约 0.9 m ⇒ 水平全角约 67°，2K 窗宽约 1100 px | `67 / 1100` | **0.060°/px**（16.7 px/度） |
 * | 模拟器实测，`galaxy leave hold 0.2`：全角 18.70°、bbox 494 px | `494 / 18.70` | **26.4 px/度** |
 * | 模拟器实测，`galaxy leave hold 2`：全角 1.76°、bbox 46 px | `46 / 1.76` | **26.1 px/度** |
 *
 * 两帧实测相互吻合（差 1.3%），取整为 **26 px/度**。再按"比实测更锐 15%"折算成常数
 * （30 px/度 ⇒ 0.034°/px）：窗口越锐，同一个角径占的像素越多，所以这个更严的常数
 * 保证在任何不比模拟器模糊的窗上终帧都真的 < 1 px。代价是终点距离涨到 10.1 km ——
 * P0 已验证远平面到 1e12 m 都不裁，这个代价是零。
 */
object GalaxyDepartureTimeline {

    /**
     * 整段离别的时长（秒）。
     *
     * 5.0 来自判据本身（`approach-pacing-and-sky-follow.md` §1 需求 1b：
     * 「离别后 5 s 内模型角径 < 1 px 并隐藏」）。拉长没有好处：途中玩家已经在
     * 往下一个目标飞，窗外停着一颗慢慢缩小的星系会显得"卡住了"。
     */
    const val DEPARTURE_SECONDS = 5.0

    /**
     * 离别起点：模型中心到眼睛的距离（米）。
     *
     * 3 m 盘半径在 14 m 处全角约 **24°** —— 窗外是一整颗**看得出旋臂**的星系。
     * 再近（< 10 m）就进了天球，被"天球跟随"那张内部天图叠在同一片天里，
     * 读起来像两重合成的假图；再远（> 20 m）则一开场就已经很小，"缩小"没有过程。
     */
    const val START_DISTANCE_M = 14.0f

    /**
     * 一像素对应的角直径（度）。三条来源见类注释：名义舷窗 0.060、模拟器两帧实测约 0.038。
     *
     * 取 0.034（比实测更严，相当于 30 px/度的窗），使判定在任何不比模拟器模糊的窗上
     * 都是真的 < 1 px。判据用的是**直径**：一颗星系"占 1 px"说的是它在窗里覆盖的宽度。
     */
    const val PIXEL_ANGULAR_DIAMETER_DEGREES = 0.034f

    /** 缩到 1 px 需要的距离（米）：盘半径 3 m ⇒ 约 10.1 km。 */
    val END_DISTANCE_M: Float = endDistanceM()

    /**
     * 想要"角直径 = 一像素"要站多远（米）。
     *
     * `d = r / tan(半角)`，半角 = 像素角直径的一半。
     *
     * @param diskRadiusM 盘半径（米，`> 0`）；默认与逼近同一个模型尺寸
     * @param pixelAngularDiameterDeg 一像素对应的角直径（度，`> 0`）
     */
    fun endDistanceM(
        diskRadiusM: Float = WarpApproachTimeline.MODEL_DISK_RADIUS_M,
        pixelAngularDiameterDeg: Float = PIXEL_ANGULAR_DIAMETER_DEGREES,
    ): Float {
        val radius = diskRadiusM.coerceAtLeast(MINIMUM_DISK_RADIUS_M)
        val halfAngleDeg = (pixelAngularDiameterDeg * 0.5f).coerceIn(MINIMUM_HALF_ANGLE_DEG, 89f)
        val distance = radius / tan(Math.toRadians(halfAngleDeg.toDouble()))
        return distance.toFloat()
    }

    /**
     * 某一时刻的距离（米）：从 [START_DISTANCE_M] 按**等比**涨到 [endDistanceM]。
     *
     * @param elapsedSeconds 已走过的秒数（负数 / 非有限值按 0 处理）
     * @param endDistanceM 终点距离（米，`> START_DISTANCE_M`；否则退化成常量）
     * @param startDistanceM 起点距离（米）
     */
    fun distanceAt(
        elapsedSeconds: Double,
        endDistanceM: Float = END_DISTANCE_M,
        startDistanceM: Float = START_DISTANCE_M,
    ): Float {
        val start = startDistanceM.coerceAtLeast(MINIMUM_DISTANCE_M)
        val end = endDistanceM.coerceAtLeast(start)
        val progress = progressOf(elapsedSeconds)
        if (progress <= 0.0) return start
        if (progress >= 1.0) return end
        val ratio = (end / start).toDouble()
        return (start * ratio.pow(progress)).toFloat()
    }

    /**
     * 盘半径与距离 → **全角**直径（度）。
     *
     * @param distanceM 模型中心到眼睛的距离（米，`> 0`）
     * @param diskRadiusM 盘半径（米，`> 0`）
     */
    fun angularDiameterDeg(
        distanceM: Float,
        diskRadiusM: Float = WarpApproachTimeline.MODEL_DISK_RADIUS_M,
    ): Float {
        val distance = distanceM.coerceAtLeast(MINIMUM_DISTANCE_M)
        val radius = diskRadiusM.coerceAtLeast(MINIMUM_DISK_RADIUS_M)
        return Math.toDegrees(2.0 * atan((radius / distance).toDouble())).toFloat()
    }

    /**
     * 本帧该画成什么样。
     *
     * @param elapsedSeconds 已走过的秒数（调用方累加 `deltaSeconds`）
     * @param modelReady 模型建好没有；`false` 时给"未就绪"读数（不隐藏任何东西，因为没东西可藏）
     * @param diskRadiusM 盘半径（米），与建件时同一个值
     * @param endDistanceM 终点距离（米），见 [endDistanceM]
     */
    fun visualAt(
        elapsedSeconds: Double,
        modelReady: Boolean,
        diskRadiusM: Float = WarpApproachTimeline.MODEL_DISK_RADIUS_M,
        endDistanceM: Float = END_DISTANCE_M,
    ): GalaxyDepartureVisual {
        val seconds = clampSeconds(elapsedSeconds)
        val distance = distanceAt(seconds, endDistanceM)
        val angular = angularDiameterDeg(distance, diskRadiusM)
        val pixels = angular / PIXEL_ANGULAR_DIAMETER_DEGREES
        val finished = seconds >= DEPARTURE_SECONDS || angular <= PIXEL_ANGULAR_DIAMETER_DEGREES
        return GalaxyDepartureVisual(
            elapsedSeconds = seconds,
            modelReady = modelReady,
            modelVisible = modelReady && !finished,
            modelDistanceM = distance,
            angularDiameterDeg = angular,
            angularDiameterPixels = pixels,
            finished = finished,
        )
    }

    /**
     * 已走秒数夹到 `0..DEPARTURE_SECONDS`；`NaN` / 无穷按 0 处理。
     *
     * 负值给 0（不是给末尾）：时钟倒着走只会让模型"越长越大"，那是错误状态，
     * 让它退回起点比让它跳到终点安全。
     *
     * @param elapsedSeconds 已走过的秒数
     */
    fun clampSeconds(elapsedSeconds: Double): Double {
        if (!elapsedSeconds.isFinite()) return 0.0
        return elapsedSeconds.coerceIn(0.0, DEPARTURE_SECONDS)
    }

    /** 归一化进度 `0..1`（`DEPARTURE_SECONDS` 时分母恒正，不需要额外保护）。 */
    private fun progressOf(elapsedSeconds: Double): Double = clampSeconds(elapsedSeconds) / DEPARTURE_SECONDS

    /** 距离下限（米）：`atan(∞)` 要避免除零，1 mm 已经远超需要的精度。 */
    private const val MINIMUM_DISTANCE_M = 1e-3f

    /** 盘半径下限（米）：同上，纯防除零。 */
    private const val MINIMUM_DISK_RADIUS_M = 1e-3f

    /** 半角下限（度）：0.001° 对应 34 km 外的一颗 3 m 盘，已超出"可见"范围。 */
    private const val MINIMUM_HALF_ANGLE_DEG = 0.001f
}
