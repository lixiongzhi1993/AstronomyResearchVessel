package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightState
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.flight.formatSpeedKmPerSecondReadout
import com.spacetraveler.flight.formatTwoSignificantDigits
import com.spacetraveler.drive.SpeedBand
import com.spacetraveler.flight.isStationary
import com.spacetraveler.universe.DeepSkyTargetFinder
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.readout.TargetDistance
import com.spacetraveler.readout.targetDistanceOf
import com.spacetraveler.warp.WarpAim
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpStatus
import com.spacetraveler.warp.WarpTargeting
import com.spacetraveler.warp.WarpTransit

/**
 * 驾驶 HUD 的**一份快照**（只装数值与状态，措辞在 `readout` 层）。
 *
 * ## 为什么不再预烘焙中文串
 *
 * 旧实现把"数值 → 中文文本"固化在数据类里，于是换界面语言必须改领域类，
 * 而且同一个量在 HUD / 驾驶台 / 日志里会出现三份拼法。现在这里只留：
 *
 * - **语言无关的量**：km/s、百分比、[TargetDistance]、[WarpStatus]、层级链；
 * - 措辞由 `readout.FlightReadouts` 里的扩展函数按 `ReadoutTexts` 渲染。
 *
 * 数值没变时 `equals` 相同，Compose 仍可跳过重组（理由没变：HUD 每秒更新约 10 次）。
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
 * @param targetDescription 船头附近的深空天体描述（仅日志用；`null` = 前方没有显著目标）
 * @param isStationary 是否已基本停住（HUD 用来显示"已悬停"）
 * @param warpPhase 跃迁时间线相位
 * @param warpTargetName 已锁定目标的显示名；`null` = 没锁定
 * @param warpTargetKind 已锁定目标的层级（枚举；界面按语言渲染 `恒星系` / `system`）
 * @param warpDistance 目标距离读数（结构化；`null` = 没有距离可报）
 * @param warpAngleDegrees 目标偏离船头的角距（度）；`null` = 没有目标
 * @param warpChargeProgress 充能进度 0..1
 * @param warpCountdownSeconds 抵达倒计时（秒）；`null` = 还没进 10 s 窗口
 * @param warpStatus 跃迁状态（结构化；由 [WarpTransit.status] 给出；`null` = 没接跃迁）
 * @param locationText 飞船所在层级（`星系内 / 团内虚空 / 团外深空`，日志口径）
 * @param locationChain 所在层级链（星系团 / 星系 / 行星系 / 星体）；缺哪层该层为 `-`
 * @param overdriveHoldFraction 越界档"按住升档"的进度 `0..1`（见 `TierController`）。
 *   为 0 表示没有在升档；大于 0 时界面才画进度，避免常驻一栏空条
 * @param arrivalHeadline 抵达的一行摘要（行星系的星型与行星数 / 星系与星系团的成员数）；`null` = 还没抵达过
 * @param arrivalMemberLines 抵达目标里各成员的短描述（行星一行一颗）；空 = 没有可列的成员
 * @param headingCandidateName 船头正对着的可锁定目标名；`null` = 视野内没有可锁定目标
 * @param headingCandidateKind 候选目标的层级（枚举）
 * @param headingCandidateDistance 候选目标的距离读数
 * @param canLockHeadingCandidate 锁定按钮是否可用（有候选、且跃迁相位允许改主意）
 * @param isHeadingCandidateLocked 候选是否**已经**是当前锁定目标（按钮显示"已锁定"并禁用）
 * @param dockedStructureName 停靠中的结构名（星系 / 星系团；`null` = 没有停靠结构）
 * @param dockedStructureKind 停靠结构的层级（枚举，同 [warpTargetKind] 的口径）
 * @param dockedStructureDistance 停靠结构的**星表距离**读数（见 [targetDistanceOf]）
 * @param supercruiseBand 当前生效的行星系超巡区间（按所在行星系尺度定标，见 `SystemCruiseBand`）。
 *   界面用它画"本档上限"与"行程百分比"：小系里上限远低于 200c，若界面仍写 200c，
 *   玩家会以为速度卡住了、杆位也读成 2%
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
    val warpTargetKind: WarpTargetKind? = null,
    val warpDistance: TargetDistance? = null,
    val warpAngleDegrees: Float? = null,
    val warpChargeProgress: Float = 0f,
    val warpCountdownSeconds: Double? = null,
    val warpStatus: WarpStatus? = null,
    val locationText: String = WarpLocation().describe(),
    val locationChain: LocationChain = LocationChain.UNKNOWN,
    val overdriveHoldFraction: Float = 0f,
    val arrivalHeadline: String? = null,
    val arrivalMemberLines: List<ArrivalBodyLine> = emptyList(),
    val headingCandidateName: String? = null,
    val headingCandidateKind: WarpTargetKind? = null,
    val headingCandidateDistance: TargetDistance? = null,
    val canLockHeadingCandidate: Boolean = false,
    val isHeadingCandidateLocked: Boolean = false,
    val dockedStructureName: String? = null,
    val dockedStructureKind: WarpTargetKind? = null,
    val dockedStructureDistance: TargetDistance? = null,
    val supercruiseBand: SpeedBand = ThrottleTier.SUPERCRUISE.speedBandKmPerSecond(),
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

    /**
     * 速度读数，例如 `42.0 km/s` / `-12 km/s`（后退）。见 [displaySpeedKmPerSecond]。
     *
     * 单位 `km/s` 中英共用，所以这一条留在数据类里 —— 它不是"要翻译的措辞"。
     *
     * 数值 > 10000 km/s 时切指数记法（`3.4e7 km/s`），否则 HUD / 驾驶台 / 座舱屏上
     * 会是一串被零撑满的裸数字（负责人 2026-12-14 需求 3）。口径在
     * [formatSpeedKmPerSecondReadout]，三块显示屏共用这一份。
     */
    val speedReadout: String
        get() = "${formatSpeedKmPerSecondReadout(displaySpeedKmPerSecond)} km/s"

    /**
     * 跃迁档是否"只能向前"（无转向 / 无平移 / 无后退）。
     *
     * 负责人 2026-11-01：低速与行星系内巡航可以转向、倒退、平移，**跃迁状态只能向前**。
     * 界面据此在跃迁面板里挂一行提示 —— 否则玩家在跃迁中拨轮盘毫无反应，
     * 会以为控件坏了（输入在 `FlightInputState.snapshot` 里就被归零了）。
     */
    val isForwardOnly: Boolean
        get() = tier.isJump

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
 * @param dockedStructure 停靠中的团 / 星系（`FlightSession.dockedStructureId` 对应的目标）；
 *   `null` = 没有停靠结构。抵达后锁定会被清空，所以这是"我在谁旁边"的唯一来源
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
    dockedStructure: WarpTarget? = null,
    supercruiseBand: SpeedBand = ThrottleTier.SUPERCRUISE.speedBandKmPerSecond(),
): FlightTelemetry {
    val sighting = targetFinder?.sightingToward(state.headingDirection())
    val heading = state.headingDirection()
    val warpTarget: WarpTarget? = warp?.target
    // 名字报"玩家锁的那座结构"，距离报"当前航段"（2026-11-15）：
    // 分级下潜会把飞行目标换成子结构，若名字跟着换，HUD 会在途中把
    // "星系团 A" 改成"星系 B"；而显示目标的日心距离在下降途中是冻结的假数，
    // 真正在飞的是航段（`WarpDescent.legDistanceLightYears`）。
    val displayTarget: WarpTarget? = warp?.navigationTarget ?: warpTarget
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
        warpTargetName = displayTarget?.name,
        warpTargetKind = displayTarget?.kind,
        warpDistance = warpTarget?.let { targetDistanceOf(it) },
        warpAngleDegrees = angle,
        warpChargeProgress = warp?.chargeProgress ?: 0f,
        warpCountdownSeconds = warp?.countdownSeconds,
        warpStatus = warp?.status(),
        locationText = location.describe(),
        locationChain = locationChain,
        overdriveHoldFraction = overdriveHoldFraction,
        arrivalHeadline = arrivalHeadline ?: arrivedSystem?.summary(),
        arrivalMemberLines = arrivedSystem?.let { system -> bodyLinesOf(system) }.orEmpty(),
        headingCandidateName = candidate?.name,
        headingCandidateKind = candidate?.kind,
        headingCandidateDistance = candidate?.let { targetDistanceOf(it) },
        canLockHeadingCandidate = canLockHeadingCandidate,
        // 同一 id 才算"已经锁上候选"：星体表的每帧刷新会换掉对象实例，比引用永远不相等
        isHeadingCandidateLocked = candidate != null && candidate.id == warpTarget?.id,
        dockedStructureName = dockedStructure?.name,
        dockedStructureKind = dockedStructure?.kind,
        dockedStructureDistance = dockedStructure?.let { targetDistanceOf(it) },
        supercruiseBand = supercruiseBand,
    )
}

/**
 * 跃迁面板里那条**唯一**进度条的进度类型。
 *
 * 用户 2026-11-16 要求："把 10 秒跳出跃迁的进度条与跃迁计时进度条合成同一个，
 * 用不同颜色区分类型"。两种读数的量纲不同（一个是 3 s 充能的完成度，一个是 10 s 窗口的
 * 流逝度），但玩家关心的是同一件事 —— **还要等多久** —— 所以共用一条，靠颜色 + 标签区分。
 */
enum class WarpProgressKind {
    /** 升档充能（3 s 计时）：条越满越接近充能完成。 */
    CHARGE,

    /** 10 s 跳出窗口（抵达倒计时）：条越满越接近窗口结束，拉回油门即抵达。 */
    EXIT_WINDOW,
}

/**
 * 跃迁进度条的读数：进度值 + 类型。
 *
 * 只装结构与数值，不装标签：`充能 45%` / `跳出窗口 6.4 s` 由
 * `readout.ReadoutTexts` 按界面语言给出（日志仍取中文那一份）。
 *
 * @param fraction 进度 `0..1`
 * @param kind 进度类型（决定颜色）
 * @param secondsLeft 跳出窗口剩余秒数；[WarpProgressKind.CHARGE] 时为 `null`
 */
data class WarpProgressReadout(
    val fraction: Float,
    val kind: WarpProgressKind,
    val secondsLeft: Double? = null,
)

/**
 * 当前该画哪条跃迁进度（`null` = 这一段没有进度可画，槽位留空）。
 *
 * 优先级：**跳出窗口优先于充能**。两者在状态机里互斥（窗口只在 `TRANSIT` 打开），
 * 写死优先级是为了将来加"边跃迁边充能"时不至于出现两条条同时画。
 */
val FlightTelemetry.warpProgressReadout: WarpProgressReadout?
    get() {
        warpCountdownSeconds?.let { secondsLeft ->
            return WarpProgressReadout(
                fraction =
                    (1.0 - secondsLeft / WarpTransit.COUNTDOWN_SECONDS).toFloat().coerceIn(0f, 1f),
                kind = WarpProgressKind.EXIT_WINDOW,
                secondsLeft = secondsLeft,
            )
        }
        if (warpPhase != WarpPhase.CHARGING) return null
        val clamped = warpChargeProgress.coerceIn(0f, 1f)
        return WarpProgressReadout(fraction = clamped, kind = WarpProgressKind.CHARGE)
    }

/**
 * 抵达系统里的一行成员描述（**结构化**：序号 + 类型 + 轨道 + 温度）。
 *
 * 为什么不直接用 [Planet.describe]：那一行带 `1.1 R⊕` 与周期，在驾驶台那一列
 * （不到 200 dp 宽）会换行成三行，8 颗行星直接把跃迁面板撑出可视区。
 * 这里只保留"序号 + 类型 + 轨道 + 温度"四个驾驶时真正会读的量。
 *
 * 类型留成枚举而不是中文名：同一行在英文界面要写 `b rocky · 0.42 AU · 288 K`。
 *
 * @param letter 序号字母（`b` 起，与天体名 `<系统 id> b` 的约定一致）
 * @param kind 行星类型
 * @param orbitAu 轨道半长轴（AU）
 * @param equilibriumTemperatureK 平衡温度（K）
 */
data class ArrivalBodyLine(
    val letter: Char,
    val kind: PlanetKind,
    val orbitAu: Double,
    val equilibriumTemperatureK: Double,
)

/**
 * 抵达系统里各行星的短描述，一行一颗。
 *
 * @param system 行星系
 * @return 每颗行星一行，按半长轴升序；空系统返回空列表
 */
fun bodyLinesOf(system: PlanetarySystem): List<ArrivalBodyLine> =
    system.planets.mapIndexed { index, planet ->
        ArrivalBodyLine(
            letter = 'b' + index,
            kind = planet.kind,
            orbitAu = planet.semiMajorAxisAu,
            equilibriumTemperatureK = planet.equilibriumTemperatureK,
        )
    }


