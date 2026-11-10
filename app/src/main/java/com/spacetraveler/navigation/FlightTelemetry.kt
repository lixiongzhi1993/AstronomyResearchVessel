package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightState
import com.spacetraveler.flight.ThrottleLever
import com.spacetraveler.flight.ThrottleTier
import com.spacetraveler.flight.formatLightYearDistance
import com.spacetraveler.flight.formatOdometerDistance
import com.spacetraveler.flight.formatTwoSignificantDigits
import com.spacetraveler.flight.isStationary
import com.spacetraveler.universe.DeepSkyTargetFinder
import com.spacetraveler.universe.LIGHT_YEARS_PER_AU
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.warp.WarpAim
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpTargeting
import com.spacetraveler.warp.WarpTransit

/**
 * 驾驶 HUD 的**一份快照**（已格式化好，界面只负责画）。
 *
 * ## 为什么先算成字符串
 *
 * HUD 每秒更新约 10 次；如果每次都让 Compose 去格式化浮点数，
 * 会产生大量短命字符串与不必要的重组。这里把"数值 → 文本"固化成一个不可变对象，
 * 数值没变时 `equals` 相同，Compose 可以直接跳过重组。
 *
 * ## 速度为什么用 `Double`
 *
 * 一次跃迁档的速度到 `10¹⁸ km/s` 量级。`Float` 只有 7 位有效数字，
 * 在这个量级上连小数点前的位数都不够，格式化出来会是一串没有意义的数字
 * （实测 HUD 因此被撑到占满面板）。**所有"给玩家看的物理量"一律 Double。**
 *
 * @param speedKmPerSecond 合速度（km/s）
 * @param forwardSpeedKmPerSecond 前进分量（km/s，正值 = 前进）
 * @param throttle 油门 0..1
 * @param throttleLeverPosition 推力杆位置 0..1（**不回弹**，所以界面的滑块必须由它驱动）
 * @param tier 当前速度档位
 * @param odometerMeters 累计位移（米）
 * @param targetDescription 船头附近的深空天体描述；`null` = 前方没有显著目标
 * @param isStationary 是否已基本停住（HUD 用来显示"已悬停"）
 * @param warpPhase 跃迁时间线相位
 * @param warpTargetName 已锁定目标的显示名；`null` = 没锁定
 * @param warpTargetKind 已锁定目标的层级（`恒星系 / 星系 / 星系团`）
 * @param warpDistanceText 目标距离文本（`3.2 亿 ly`）
 * @param warpAngleDegrees 目标偏离船头的角距（度）；`null` = 没有目标
 * @param warpChargeProgress 充能进度 0..1
 * @param warpCountdownSeconds 抵达倒计时（秒）；`null` = 还没进 10 s 窗口
 * @param warpStatusText 跃迁状态一行文本（由 [WarpTransit] 给出）
 * @param locationText 飞船所在层级（`星系内 / 团内虚空 / 团外深空`）
 * @param locationChain 所在层级链（星系团 / 星系 / 行星系 / 星体）；缺哪层该层为 `-`
 * @param overdriveHoldFraction 越界档"按住升档"的进度 `0..1`（见 `TierController`）。
 *   为 0 表示没有在升档；大于 0 时界面才画进度，避免常驻一栏空条
 * @param arrivalHeadline 抵达的一行摘要（行星系的星型与行星数 / 星系与星系团的成员数）；`null` = 还没抵达过
 * @param arrivalMemberLines 抵达目标里各成员的短描述（行星一行一颗）；空 = 没有可列的成员
 * @param headingCandidateName 船头正对着的可锁定目标名；`null` = 视野内没有可锁定目标
 * @param headingCandidateKind 候选目标的层级标签（`行星 / 恒星 / 恒星系 / 星系 / 星系团`）
 * @param headingCandidateDistanceText 候选目标的距离文本（同 [warpDistanceText] 的规则）
 * @param canLockHeadingCandidate 锁定按钮是否可用（有候选、且跃迁相位允许改主意）
 * @param isHeadingCandidateLocked 候选是否**已经**是当前锁定目标（按钮显示"已锁定"并禁用）
 */
data class FlightTelemetry(
    val speedKmPerSecond: Double,
    val forwardSpeedKmPerSecond: Double,
    val throttle: Float,
    val throttleLeverPosition: Float,
    val tier: ThrottleTier,
    val odometerMeters: Double,
    val targetDescription: String?,
    val isStationary: Boolean,
    val warpPhase: WarpPhase = WarpPhase.IDLE,
    val warpTargetName: String? = null,
    val warpTargetKind: String? = null,
    val warpDistanceText: String? = null,
    val warpAngleDegrees: Float? = null,
    val warpChargeProgress: Float = 0f,
    val warpCountdownSeconds: Double? = null,
    val warpStatusText: String = "",
    val locationText: String = WarpLocation().describe(),
    val locationChain: LocationChain = LocationChain.UNKNOWN,
    val overdriveHoldFraction: Float = 0f,
    val arrivalHeadline: String? = null,
    val arrivalMemberLines: List<String> = emptyList(),
    val headingCandidateName: String? = null,
    val headingCandidateKind: String? = null,
    val headingCandidateDistanceText: String? = null,
    val canLockHeadingCandidate: Boolean = false,
    val isHeadingCandidateLocked: Boolean = false,
) {

    /**
     * 显示用速度（km/s）：**前进时是合速度，后退时是负的前进分量**。
     *
     * 为什么不能直接用 [speedKmPerSecond]：它是合速度（模长），永远非负，
     * 所以"挂倒车"在 HUD 上读数是正的 —— 玩家会以为自己在往前冲。
     * 负责人 2026-11-01 明确：**倒退时速度必须显示为负值**。
     *
     * 前进时仍用合速度，是因为平移（侧推）也算在"这艘船现在多快"里；
     * 后退时只取前进分量，因为倒退只可能来自主推力反向。
     */
    val displaySpeedKmPerSecond: Double
        get() = if (forwardSpeedKmPerSecond < 0.0) forwardSpeedKmPerSecond else speedKmPerSecond

    /** 速度读数，例如 `42.0 km/s` / `-12 km/s`（后退）。见 [displaySpeedKmPerSecond]。 */
    val speedReadout: String
        get() = "${formatTwoSignificantDigits(displaySpeedKmPerSecond)} km/s"

    /** 油门读数，例如 `油门 100%`。 */
    val throttleReadout: String
        get() = "油门 ${(throttle * 100f).toInt()}%"

    /**
     * 航程读数，例如 `航程 1.2 万 km`。
     *
     * 用两位有效数字 + 量级词，而不是 `%.2f 千 km`：
     * 后者在跃迁距离上会变成 `1234567.89 千 km` 这种长串，直接把 HUD 撑开。
     */
    val odometerReadout: String
        get() = "航程 ${formatOdometerDistance(odometerMeters)}"

    /** 运动状态：静止时显示"已悬停"，否则显示"航行中"。 */
    val motionReadout: String
        get() = if (isStationary) "已悬停" else "航行中"

    /**
     * 跃迁档是否"只能向前"（无转向 / 无平移 / 无后退）。
     *
     * 负责人 2026-11-01：低速与行星系内巡航可以转向、倒退、平移，**跃迁状态只能向前**。
     * 界面据此在跃迁面板里挂一行提示 —— 否则玩家在跃迁中拨轮盘毫无反应，
     * 会以为控件坏了（输入在 `FlightInputState.snapshot` 里就被归零了）。
     */
    val isForwardOnly: Boolean
        get() = tier.isJump

    /**
     * 所在层级读数，例如 `所在 Abell 3560 / Abell 3560 G1 / Abell 3560 G1-S3 / Abell 3560 G1-S3 A`。
     *
     * 前缀"所在 "写在这里而不是界面里：日志与 HUD 用同一份文本，
     * 排查"到站了但 HUD 还是团外深空"时能直接对比两边。
     */
    val locationChainReadout: String
        get() = "所在 ${locationChain.readout}"

    /**
     * 升档按住进度读数，例如 `升档按住 45%`；没在升档时是 `null`。
     *
     * 为什么必须给玩家看：升档要速度爬满之后再按住
     * [com.spacetraveler.flight.TierController.OVERDRIVE_DWELL_SECONDS]，
     * 这段时间内速度读数不再变化，没有任何反馈就会被读成"杆推到底没反应"。
     */
    val overdriveHoldReadout: String?
        get() =
            if (overdriveHoldFraction <= 0f) {
                null
            } else {
                "升档按住 ${(overdriveHoldFraction.coerceIn(0f, 1f) * 100f).toInt()}%"
            }

    /**
     * 跃迁面板的第一行：目标是"谁"。
     *
     * 没有目标时明确写"视野内没有目标"，而不是留空 —— 空白会被读成"界面坏了"。
     */
    val warpHeadline: String
        get() =
            if (warpTargetName == null) {
                "未锁定目标"
            } else {
                "$warpTargetName（${warpTargetKind ?: "?"}）"
            }

    /**
     * 船头候选那一行："船头朝向的目标：X（层级）"。
     *
     * 没有候选时写"视野内没有可锁定目标"：这一行同时是**锁定按钮的说明**
     * （按钮禁用总得有个理由），所以不能留空。
     */
    val headingCandidateReadout: String
        get() {
            val name = headingCandidateName ?: return "船头朝向：视野内没有可锁定目标"
            val distance = headingCandidateDistanceText?.let { " · $it" } ?: ""
            return "船头朝向：$name（${headingCandidateKind ?: "?"}）$distance"
        }

    /**
     * 锁定按钮的文案。
     *
     * 已锁上候选本身时写"已锁定"并禁用（点它没有意义）；
     * 锁着别的目标时仍写"锁定"，表示"点一下换成船头这个"。
     */
    val lockButtonLabel: String
        get() = if (isHeadingCandidateLocked) "已锁定" else "锁定"

    /**
     * 跃迁面板的第二行：距离 + 角距。
     *
     * 角距放在这里而不是单独一行，是因为它决定"能不能自动对准"：
     * 超过 60° 时提示玩家自己转过来（方案 §6.3），所以必须和距离一起看得见。
     */
    val warpDetail: String
        get() {
            if (warpTargetName == null) return "点「锁定」锁定船头朝向的目标"
            val distance = warpDistanceText ?: "—"
            val angle = warpAngleDegrees
            val behind = angle != null && angle > WarpTargeting.CONFIRM_CONE_HALF_ANGLE_DEGREES
            val angleText = angle?.let { "偏 ${formatTwoSignificantDigits(it.toDouble())}°" } ?: ""
            return if (behind) "$distance · $angleText（在视野外，需自行转向）" else "$distance · $angleText"
        }

    companion object {
        /** 还没有飞行会话时的空快照（界面用它画初始状态，避免 null 判断散落各处）。 */
        val IDLE =
            FlightTelemetry(
                speedKmPerSecond = 0.0,
                forwardSpeedKmPerSecond = 0.0,
                throttle = 0f,
                throttleLeverPosition = ThrottleLever.ZERO_SPEED_POSITION,
                tier = ThrottleTier.SUBLIGHT,
                odometerMeters = 0.0,
                targetDescription = null,
                isStationary = true,
            )
    }
}

/**
 * 从飞行状态生成 HUD 快照。
 *
 * @param state 当前飞行状态
 * @param targetFinder 深空星表检索器；为 `null`（星表没加载）时不显示目标
 * @param throttleLeverPosition 推力杆位置 0..1
 * @param tier 当前档位
 * @param warp 跃迁时间线；`null` = 没有接跃迁导航（HUD 不显示跃迁面板内容）
 * @param location 飞船所在层级
 * @param overdriveHoldFraction 越界档按住升档的进度 `0..1`；不接档位状态机时给 0
 * @param arrivedSystem 抵达的行星系；`null` = 当前抵达的不是行星系（或还没抵达过）
 * @param arrivalHeadline 非行星系目标（星系 / 星系团）的摘要一行；
 *   `null` 时由 [arrivedSystem] 自己给出，两者都给时以本参数为准
 * @param locationChain 所在层级链；不给时按 [location] 推出"只有第 4 级（恒星）"的版本
 * @param headingCandidate 船头正对着的可锁定目标（[com.spacetraveler.flight.FlightSession.headingCandidate]）；
 *   `null` = 视野内没有可锁定目标
 * @param canLockHeadingCandidate 锁定按钮是否可用（来自会话）
 */
fun buildFlightTelemetry(
    state: FlightState,
    targetFinder: DeepSkyTargetFinder?,
    throttleLeverPosition: Float,
    tier: ThrottleTier,
    warp: WarpTransit? = null,
    location: WarpLocation = WarpLocation(),
    overdriveHoldFraction: Float = 0f,
    arrivedSystem: PlanetarySystem? = null,
    arrivalHeadline: String? = null,
    locationChain: LocationChain = locationChainOf(location, nameOf = { null }, arrivedSystem = arrivedSystem),
    headingCandidate: WarpAim? = null,
    canLockHeadingCandidate: Boolean = false,
): FlightTelemetry {
    val sighting = targetFinder?.sightingToward(state.headingDirection())
    val heading = state.headingDirection()
    val warpTarget: WarpTarget? = warp?.target
    val angle = warpTarget?.let { angularDistanceDegrees(heading, it.direction) }
    val candidate = headingCandidate?.target
    return FlightTelemetry(
        speedKmPerSecond = state.velocity.magnitude().toDouble(),
        forwardSpeedKmPerSecond = state.velocity.forwardKmPerSecond.toDouble(),
        throttle = state.throttle,
        throttleLeverPosition = throttleLeverPosition,
        tier = tier,
        odometerMeters = state.positionMeters.length().toDouble(),
        targetDescription = sighting?.describe(),
        isStationary = state.isStationary(),
        warpPhase = warp?.phase ?: WarpPhase.IDLE,
        warpTargetName = warpTarget?.name,
        warpTargetKind = warpTarget?.kind?.label,
        warpDistanceText = warpTarget?.let { targetDistanceTextOf(it) },
        warpAngleDegrees = angle,
        warpChargeProgress = warp?.chargeProgress ?: 0f,
        warpCountdownSeconds = warp?.countdownSeconds,
        warpStatusText = warpStatusTextOf(warp),
        locationText = location.describe(),
        locationChain = locationChain,
        overdriveHoldFraction = overdriveHoldFraction,
        arrivalHeadline = arrivalHeadline ?: arrivedSystem?.summary(),
        arrivalMemberLines = arrivedSystem?.let { system -> bodyLinesOf(system) }.orEmpty(),
        headingCandidateName = candidate?.name,
        headingCandidateKind = candidate?.kind?.label,
        headingCandidateDistanceText = candidate?.let { targetDistanceTextOf(it) },
        canLockHeadingCandidate = canLockHeadingCandidate,
        // 同一 id 才算"已经锁上候选"：星体表的每帧刷新会换掉对象实例，比引用永远不相等
        isHeadingCandidateLocked = candidate != null && candidate.id == warpTarget?.id,
    )
}

/**
 * 跃迁状态那一行：直接交给 [WarpTransit.statusText]。
 *
 * 2026-11-08 之后不再有"越过目标后自动转向更大一级结构"的动作（全手动锁定），
 * 所以这里不再需要覆盖时间线的文案。
 *
 * @param warp 跃迁时间线；`null` 时返回空串
 */
fun warpStatusTextOf(warp: WarpTransit?): String = warp?.statusText() ?: ""

/**
 * 抵达系统里各行星的短描述，一行一颗。
 *
 * 为什么不直接用 [Planet.describe]：那一行带 `1.1 R⊕` 与周期，在驾驶台那一列
 * （不到 200 dp 宽）会换行成三行，8 颗行星直接把跃迁面板撑出可视区。
 * 这里只保留"序号 + 类型 + 轨道 + 温度"四个驾驶时真正会读的量。
 *
 * @param system 行星系
 * @return 每颗行星一行，按半长轴升序；空系统返回空列表
 */
fun bodyLinesOf(system: PlanetarySystem): List<String> =
    system.planets.mapIndexed { index, planet ->
        String.format(
            java.util.Locale.US,
            "%c %s · %.2f AU · %.0f K",
            'b' + index,
            planet.kind.label,
            planet.semiMajorAxisAu,
            planet.equilibriumTemperatureK,
        )
    }

/**
 * 距离文本：`1.2 千 ly` / `3.4 百万 ly` / `1.1 亿 ly`。
 *
 * 只做转调：真正的量级词规则在 [`formatLightYearDistance`]，
 * 里程表（米）与跃迁距离（光年）必须用同一份实现，否则 HUD 里会出现两种风格。
 *
 * @param lightYears 距离（光年），负值按 0 处理
 */
fun formatWarpDistance(lightYears: Double): String = formatLightYearDistance(lightYears)

/**
 * 目标在 HUD 上那一格"距离"文本：结构目标给光年，星体给 AU。
 *
 * ## 为什么星体的两个层级要用不同的词
 *
 * - **行星**：显示的是它自己的**轨道半长轴**（到中心天体的距离），不是"到飞船的距离"。
 *   系统内没有真实轨道相位与飞船位置（见 `SystemSkyLayout` 的类注释），
 *   把半长轴写成"距离"就是在编一个假数。所以标 `轨道`。
 * - **中心天体**（恒星 / 黑洞 / 中子星）：显示的是飞船到它的距离，
 *   跃迁落点有真实值（0.05–0.3 AU，见 `WarpLanding.landingDistanceAu`）。所以标 `观测`。
 *
 * @param target 已锁定的目标（结构目标 / 星体）
 * @return 形如 `1.5 亿 ly` / `轨道 0.42 AU` / `观测 0.12 AU`
 */
fun targetDistanceTextOf(target: WarpTarget): String =
    when {
        target.kind.isSystemCenter ->
            String.format(java.util.Locale.US, "观测 %.2f AU", target.distanceLightYears / LIGHT_YEARS_PER_AU)
        target.orbitalRadiusAu != null ->
            String.format(java.util.Locale.US, "轨道 %.2f AU", target.orbitalRadiusAu)
        else -> formatWarpDistance(target.distanceLightYears)
    }
