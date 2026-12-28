package com.spacetraveler.readout

import com.spacetraveler.autopilot.RouteAction
import com.spacetraveler.autopilot.RouteRowState
import com.spacetraveler.autopilot.RouteSkipReason
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.flight.formatLightYearDistance
import com.spacetraveler.flight.formatDuration
import com.spacetraveler.flight.formatOdometerDistance
import com.spacetraveler.flight.formatTwoSignificantDigits
import com.spacetraveler.landing.LandingReadout
import com.spacetraveler.landing.LandingSite
import com.spacetraveler.math.AstronomicalScale
import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.StarClass
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.WarpStatus
import com.spacetraveler.warp.WarpTransit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 界面语言：读数文案只用这两种（与 `settings.AppLanguage` 一一对应，但不依赖 Android）。
 *
 * 为什么本包不直接用 `AppLanguage`：那是 Android + Compose 的设置类，
 * 而这一层是纯 Kotlin 文案（JVM 单测直接比两句话），中间由组合根做一次映射即可。
 */
enum class ReadoutLanguage {

    /** 简体中文（默认）。 */
    CHINESE,

    /** English。 */
    ENGLISH,
}

/**
 * **玩家可见读数**的文案包：同一个数 / 同一个状态在两种界面语言下的措辞。
 *
 * ## 这一层为什么存在
 *
 * 领域对象（`FlightTelemetry` / `WarpTransit` / `LandingReadout`）只保留数值与状态，
 * 不保留已经拼好的中文串。否则"换界面语言"就必须改领域类，而"中英文各写一份判定"
 * 会让两边慢慢长出不同的分支（哪一句该出现、按什么优先，只该写一次）。
 *
 * ## 翻译为什么写在同一个函数里
 *
 * 同一个读数的中英文紧挨着（`pick("航程", "Dist")`），改一处就能看到另一处，
 * 比两份实现分居两个 `object` 更不容易漂移。加第三种语言时也只有一个地方要动。
 *
 * ## 日志仍然走中文
 *
 * 日志 / 调试回执按 `ReadoutTexts.Chinese` 渲染（见 `WarpTransit.statusText()`），
 * 不随界面语言漂移 —— 排查时不能因为玩家切了英文就 grep 不到同一条串。
 */
class ReadoutTexts(val language: ReadoutLanguage) {

    /** 中文那一份（默认；日志与旧单测都用它）。 */
    companion object {

        /** 简体中文文案。 */
        val Chinese = ReadoutTexts(ReadoutLanguage.CHINESE)

        /** English 文案。 */
        val English = ReadoutTexts(ReadoutLanguage.ENGLISH)
    }

    private val isChinese: Boolean
        get() = language == ReadoutLanguage.CHINESE

    /** 选一句：中文在前、英文在后（相邻写便于校对）。 */
    private fun pick(chinese: String, english: String): String = if (isChinese) chinese else english

    // ─────────────────────────── 数量与单位 ───────────────────────────

    /** 油门读数：`油门 45%` / `Throttle 45%`。 */
    fun throttle(percent: Int): String = "${pick("油门", "Throttle")} $percent%"

    /**
     * 航程读数：中文沿用 `formatOdometerDistance`（量级词 千/万/亿）；
     * 英文改用 SI 前缀（km / Mm / Gm / ly / kly / Mly / Gly），零歧义且短。
     */
    fun odometer(meters: Double): String =
        "${pick("航程", "Dist")} ${if (isChinese) formatOdometerDistance(meters) else englishOdometer(meters)}"

    /** 运动状态：`已悬停` / `航行中`。 */
    fun motion(isStationary: Boolean): String =
        if (isStationary) pick("已悬停", "Hovering") else pick("航行中", "In flight")

    /** 所在层级链：`所在 A / B / C / D`（名字本身是数据，不翻译）。 */
    fun locationChain(chain: String): String = "${pick("所在", "At")} $chain"

    /** 升档按住进度：`升档按住 45%` / `Hold to shift 45%`。 */
    fun overdriveHold(percent: Int): String =
        pick("升档按住 $percent%", "Hold to shift $percent%")

    /** 光年距离：`1.2 亿 ly` / `120 Mly`。 */
    fun lightYearDistance(lightYears: Double): String =
        if (isChinese) formatLightYearDistance(lightYears) else englishLightYearDistance(lightYears)

    /**
     * 目标距离读数（结构化 → 措辞）。
     *
     * 中文逐字复刻旧实现（`观测 0.12 AU` / `轨道 0.42 AU` / `绕母行星 384 千 km` / `1.5 亿 ly`），
     * 因为 HUD 与驾驶台的既有截图与单测按这些串判读。
     */
    fun targetDistance(distance: TargetDistance): String =
        when (distance) {
            is TargetDistance.Observed -> solarDistance(pick("观测", "Observed"), distance.au * AstronomicalUnit.KM_PER_AU)
            is TargetDistance.Orbit -> solarDistance(pick("轨道", "Orbit"), distance.au * AstronomicalUnit.KM_PER_AU)
            is TargetDistance.MoonOrbit ->
                solarDistance(pick("绕母行星", "Moon orbit"), distance.thousandsOfKilometers * 1_000.0)
            is TargetDistance.LightYears -> lightYearDistance(distance.lightYears)
        }

    /** 目标层级名：`行星` / `planet`。 */
    fun kindLabel(kind: WarpTargetKind): String =
        if (isChinese) {
            kind.label
        } else {
            when (kind) {
                WarpTargetKind.PLANETARY_SYSTEM -> "system"
                WarpTargetKind.GALAXY -> "galaxy"
                WarpTargetKind.GALAXY_CLUSTER -> "cluster"
                WarpTargetKind.STAR -> "star"
                WarpTargetKind.BLACK_HOLE -> "black hole"
                WarpTargetKind.NEUTRON_STAR -> "neutron star"
                WarpTargetKind.WHITE_DWARF -> "white dwarf"
                WarpTargetKind.PLANET -> "planet"
                WarpTargetKind.DWARF_PLANET -> "dwarf planet"
                WarpTargetKind.MOON -> "moon"
            }
        }

    /** 行星类型名：`岩石行星` / `rocky planet`（抵达成员行用）。 */
    fun planetKindLabel(kind: PlanetKind): String =
        if (isChinese) {
            kind.label
        } else {
            when (kind) {
                PlanetKind.TERRESTRIAL -> "rocky"
                PlanetKind.SUPER_EARTH -> "super-Earth"
                PlanetKind.ICE_GIANT -> "ice giant"
                PlanetKind.GAS_GIANT -> "gas giant"
                PlanetKind.DWARF_PLANET -> "dwarf planet"
            }
        }

    /**
     * 专名的**显示名**：中文界面原样返回，英文界面按固定表 / 命名规则映射。
     *
     * ## 为什么不是"把 `name` 字段换成英文"
     *
     * `Planet.name` / `Moon.name` 同时是 `WarpTarget.id`（见 `Moon` 的注释），
     * 也是存档、航线草稿、锁定目标、`StarMapSearch` 输入格式的一部分。
     * 换掉就会让"同一颗天体在两种语言里变成两个目标"。所以**数据不动，只在渲染时映射**
     * （2026-11-23 定的口径，见 `docs/changes/2026-11-23-hud-deck-localization.md` §2.4
     * 与词汇表 §15「界面文案 ↔ 专名」）。
     *
     * ## 映射规则（两个来源）
     *
     * 1. **真实天体**：太阳系 13 颗行星 + 月球 + 太阳，用天文学通用英文名（`水星` → `Mercury`）。
     * 2. **生成天体 / 星表名**：按**前缀词**替换（`(虚拟)未知行星系-…` → `(virtual) unknown planetary system-…`、
     *    `星系群 PGC 1014` → `cluster PGC 1014`、`PGC 12345 星 #3` → `PGC 12345 star #3`）。
     *    前缀词是命名规则的一部分（`VirtualDesignation` / `StarMapTargets`），不是自由文本。
     *
     * 表里没有、规则也匹配不上的名字**原样返回**：宁可露出一个未翻译的专名，
     * 也不要把它替换成空串或 `???`（那会让"锁定的是谁"彻底不可读）。
     *
     * @param raw 数据名（中文；可能带 `(虚拟)` 前缀或星表编号）
     * @return 当前界面语言的显示名
     */
    fun displayName(raw: String): String {
        if (isChinese || raw.isEmpty()) return raw
        realBodyName(raw)?.let { return it }
        var translated = raw
        NAME_PREFIX_REPLACEMENTS.forEach { (from, to) -> translated = translated.replace(from, to) }
        return translated
    }

    /** 真实天体的英文名（表中没有返回 `null`，交给前缀规则）。 */
    private fun realBodyName(raw: String): String? = REAL_BODY_NAMES[raw]

    /**
     * 档位的短标签（HUD / 驾驶台一行内）：`超巡` / `Supercruise`。
     *
     * 中文与 `hudTierLabel` 逐字一致；英文用单数尺度词而不是 `titleEn` 的整句，
     * 因为面板一行只有 22° 宽。
     */
    fun tierShort(tier: ThrottleTier): String =
        if (isChinese) {
            when (tier) {
                ThrottleTier.SUBLIGHT -> "亚光速"
                ThrottleTier.SUPERCRUISE -> "超巡"
                ThrottleTier.JUMP_STELLAR -> "恒星际"
                ThrottleTier.JUMP_SECTOR -> "星区"
                ThrottleTier.JUMP_GALACTIC -> "星系内"
                ThrottleTier.JUMP_INTERGALACTIC -> "星系际"
                ThrottleTier.JUMP_GROUP -> "星系群"
                ThrottleTier.JUMP_CLUSTER -> "星系团"
                ThrottleTier.JUMP_SUPERCLUSTER -> "超星系团"
                ThrottleTier.JUMP_OBSERVABLE -> "宇宙"
            }
        } else {
            when (tier) {
                ThrottleTier.SUBLIGHT -> "Sub-light"
                ThrottleTier.SUPERCRUISE -> "Supercruise"
                ThrottleTier.JUMP_STELLAR -> "Stellar"
                ThrottleTier.JUMP_SECTOR -> "Sector"
                ThrottleTier.JUMP_GALACTIC -> "Interstellar"
                ThrottleTier.JUMP_INTERGALACTIC -> "Intergalactic"
                ThrottleTier.JUMP_GROUP -> "Group"
                ThrottleTier.JUMP_CLUSTER -> "Cluster"
                ThrottleTier.JUMP_SUPERCLUSTER -> "Supercluster"
                ThrottleTier.JUMP_OBSERVABLE -> "Cosmic"
            }
        }

    // ─────────────────────────── 跃迁面板 ───────────────────────────

    /**
     * 跃迁面板第一行：锁的是谁。
     *
     * 没有目标时明确写"未锁定"，而不是留空 —— 空白会被读成"界面坏了"。
     * 停靠团 / 星系之后锁定被清空，这一行改报停靠结构（否则玩家看不出自己停在哪）。
     */
    fun warpHeadline(
        targetName: String?,
        targetKindLabel: String?,
        dockedName: String?,
        dockedKindLabel: String?,
    ): String {
        val name = targetName ?: dockedName ?: return pick("未锁定目标", "No target locked")
        val shownName = displayName(name)
        val kind = (targetName?.let { targetKindLabel } ?: dockedKindLabel) ?: "?"
        return if (isChinese) "$shownName（$kind）" else "$shownName ($kind)"
    }

    /**
     * 跃迁面板第二行：距离 + 角距。
     *
     * @param hasTarget 是否锁了目标；`false` 时整行是提示语或停靠读数
     * @param behind 角距超出确认锥（在视野外）
     *
     * ## 为什么不再写"需自行转向"（2026-11-25）
     *
     * 自动朝向取代了旧的 60° 锥规则：推到底之后船会自己转过去，让玩家"自己转"是错的。
     * 这里只保留事实（在视野外），转向交给 `跃迁准备` 流程。
     */
    fun warpDetail(
        distanceText: String?,
        angleDegrees: Float?,
        behind: Boolean,
        hasTarget: Boolean,
        dockedDetail: String?,
    ): String {
        if (!hasTarget) {
            return dockedDetail ?: pick("点「锁定」锁定船头朝向的目标", "Tap Lock to lock the target ahead")
        }
        val distance = distanceText ?: "—"
        val angleText = angleDegrees?.let { "${pick("偏", "Off")} ${formatTwoSignificantDigits(it.toDouble())}°" } ?: ""
        return if (behind) {
            if (isChinese) {
                "$distance · $angleText（在视野外）"
            } else {
                "$distance · $angleText (out of view)"
            }
        } else {
            "$distance · $angleText"
        }
    }

    /** 停靠结构那一行的次读数：`观测 1.6 亿 ly · 已停靠`。 */
    fun dockedDetail(distanceText: String): String =
        pick("观测 $distanceText · 已停靠", "Observed $distanceText · docked")

    /** 锁定按钮文案：`锁定` / `已锁定`。 */
    fun lockButton(locked: Boolean): String =
        if (locked) pick("已锁定", "Locked") else pick("锁定", "Lock")

    /** 船头候选那一行：`船头朝向：X（行星）· 0.42 AU`。 */
    fun headingCandidate(name: String?, kindLabel: String?, distanceText: String?): String {
        if (name == null) {
            return pick("船头朝向：视野内没有可锁定目标", "Ahead: no lockable target in view")
        }
        val distance = distanceText?.let { " · $it" } ?: ""
        val shownName = displayName(name)
        return if (isChinese) {
            "船头朝向：$shownName（${kindLabel ?: "?"}）$distance"
        } else {
            "Ahead: $shownName (${kindLabel ?: "?"})$distance"
        }
    }

    /** 跃迁状态一行（HUD / 驾驶台 / 日志共用同一份判定）。 */
    fun warpStatus(status: WarpStatus): String {
        val name = status.targetName?.let(::displayName) ?: ""
        return when (status.phase) {
            WarpPhase.IDLE ->
                when {
                    status.targetName == null -> pick("未锁定目标", "No target locked")
                    // 星体只能锁定、不能跃迁：写成"推到底升档"会让玩家推杆后以为控件失灵
                    status.targetIsCelestialBody ->
                        pick("已锁定 $name（星体，不参与跃迁）", "Locked $name (celestial body, no warp)")
                    else -> pick("已锁定 $name（推到底升档）", "Locked $name (push stick to shift up)")
                }
            WarpPhase.ALIGNING ->
                pick(
                    "正在对准 $name · ${seconds(status.secondsLeft)}",
                    "Aligning $name · ${seconds(status.secondsLeft)}",
                )
            WarpPhase.CHARGING ->
                pick(
                    "对齐充能 ${WarpTransit.formatSeconds(status.elapsedSeconds)} / " +
                        WarpTransit.formatSeconds(status.totalSeconds),
                    "Charging ${WarpTransit.formatSeconds(status.elapsedSeconds)} / " +
                        WarpTransit.formatSeconds(status.totalSeconds),
                )
            WarpPhase.TRANSIT ->
                when {
                    status.overshot ->
                        pick("已越过 $name · 拉回油门退出（将停在虚空）", "Overshot $name · pull back to exit (will stop in void)")
                    status.awaitingTargetLoad ->
                        pick("抵达 $name · 正在加载目标天体…", "Arrived $name · loading body…")
                    status.secondsLeft != null ->
                        pick(
                            "抵达窗口 ${WarpTransit.formatSeconds(status.secondsLeft)} · 拉回油门即抵达",
                            "Arrival window ${WarpTransit.formatSeconds(status.secondsLeft)} · pull back to arrive",
                        )
                    status.awaitingDistanceMatch ->
                        pick(
                            "匹配速度与距离… ${seconds(status.matchingSecondsLeft, fallback = "-")}",
                            "Matching speed and distance… ${seconds(status.matchingSecondsLeft, fallback = "-")}",
                        )
                    // 航点下潜之后 `target` 变成下一级子结构，但导航只报最初锁定的结构名
                    else -> pick("跃迁中 · $name", "In transit · $name")
                }
            WarpPhase.ARRIVED -> pick("已抵达 $name", "Arrived $name")
            WarpPhase.MISSED ->
                pick("已越过 ${name.ifEmpty { "目标" }}", "Overshot ${name.ifEmpty { "target" }}")
        }
    }

    /** 充能进度条右侧标签：`充能 45%`。 */
    fun chargeLabel(percent: Int): String = pick("充能 $percent%", "Charge $percent%")

    /**
     * 准星下方两态提示之一：`跃迁准备`（`nav-sphere.md` §14）。
     *
     * 出现条件由 `navsphere.navWarpHintOf` 判定；本函数只给措辞。
     */
    fun warpHintReady(): String = pick("跃迁准备", "Warp ready")

    /**
     * 准星下方两态提示之二：`跃迁升级 x 秒`。
     *
     * `x` = **充能剩余**秒数（负责人 2026-11-25 拍板口径，不是"距下一档总量"）。
     *
     * @param secondsLeft 充能剩余秒数（已向上取整、`≥ 0`）
     */
    fun warpHintTierUp(secondsLeft: Int): String =
        pick("跃迁升级 $secondsLeft 秒", "Warp tier-up ${secondsLeft}s")

    /** 自锁定抓握的手边提示，解锁当帧直接收起。 */
    fun grabUnlock(secondsLeft: Int): String = pick("解锁:${secondsLeft}秒", "Unlock: ${secondsLeft}s")

    /** 退出窗口进度条右侧标签：`跳出窗口 6.4 s`。 */
    fun exitWindowLabel(secondsText: String): String =
        pick("跳出窗口 $secondsText", "Exit window $secondsText")

    /** 结构挡路的说明（HUD 锁定行）。 */
    val blockedNote: String
        get() = pick("当前目标无法继续靠近", "Cannot approach target further")

    // ─────────────────────────── 降落块 ───────────────────────────

    /** 降落 / 起飞按钮文案（同一格按钮的四种状态）。 */
    fun landingButton(readout: LandingReadout): String =
        when {
            readout.takingOff -> pick("起飞中…", "Taking off…")
            readout.docked -> pick("起飞", "Take off")
            readout.descending -> pick("降落中…", "Landing…")
            else -> pick("降落", "Land")
        }

    /** 降落按钮下的说明（HUD 与按钮下方共用同一条）。 */
    fun landingStatus(readout: LandingReadout): String {
        val body = readout.bodyName
        val altitude = altitudeText(readout.altitudeM)
        return when {
            readout.takingOff -> pick("起飞中 · $body 离地 $altitude", "Taking off · $body $altitude above ground")
            readout.docked -> pick("已停靠 $body 离地 $altitude · 点「起飞」离地", "Docked at $body · tap Take off to lift")
            readout.descending -> pick("自动降落中 · $body 离地 $altitude", "Auto landing · $body $altitude above ground")
            readout.verdict == LandingSite.Verdict.TOO_HIGH ->
                pick(
                    "离地 $altitude · 降到 ${LandingSite.MAX_ALTITUDE_M.toInt()} m 以下可降落",
                    "$altitude above ground · descend below ${LandingSite.MAX_ALTITUDE_M.toInt()} m to land",
                )
            readout.verdict == LandingSite.Verdict.TOO_STEEP ->
                pick(
                    "$body 地面倾角 ${readout.slopeDegrees.toInt()}° · 超过 ${LandingSite.MAX_SLOPE_DEGREES.toInt()}°",
                    "$body slope ${readout.slopeDegrees.toInt()}° · above ${LandingSite.MAX_SLOPE_DEGREES.toInt()}°",
                )
            readout.verdict == LandingSite.Verdict.TOO_ROUGH ->
                pick(
                    "$body 地面起伏 ${oneDecimal(readout.roughnessM)} m · " +
                        "超过 ${oneDecimal(LandingSite.MAX_ROUGHNESS_M)} m",
                    "$body roughness ${oneDecimal(readout.roughnessM)} m · " +
                        "above ${oneDecimal(LandingSite.MAX_ROUGHNESS_M)} m",
                )
            readout.verdict == LandingSite.Verdict.READY ->
                pick(
                    "$body 地面倾角 ${readout.slopeDegrees.toInt()}° · 起伏 ${oneDecimal(readout.roughnessM)} m",
                    "$body slope ${readout.slopeDegrees.toInt()}° · roughness ${oneDecimal(readout.roughnessM)} m",
                )
            else -> pick("下方没有可降落的陆地", "No landable ground below")
        }
    }

    // ─────────────────────────── HUD 面板 ───────────────────────────

    /** HUD 标题（中文后面跟一个英文缩写便于对照设计稿）。 */
    val hudTitle: String
        get() = pick("导航 · NAV", "NAV")

    /** HUD 五行标签：锁定 / 档位 / 天体 / 干扰 / 本系。 */
    val hudTargetLabel: String get() = pick("锁定", "LOCK")

    /** 停在团 / 星系旁时目标行改叫「停靠」。 */
    val hudDockedLabel: String get() = pick("停靠", "DOCK")

    /** ② 飞行行的标签。 */
    val hudTierLabel: String get() = pick("档位", "TIER")

    /** ③ 天体行的标签。 */
    val hudBodyLabel: String get() = pick("天体", "BODY")

    /** ④ 干扰行的标签。 */
    val hudInterferenceLabel: String get() = pick("干扰", "INTF")

    /** ⑤ 导航行的标签。 */
    val hudSystemLabel: String get() = pick("本系", "SYS")

    /** 目标行没有锁定时的值。 */
    val hudNoTarget: String get() = pick("未锁定目标", "No target locked")

    /** 目标行没有锁定时的说明（按钮 / 操作提示）。 */
    val hudTurnToTarget: String get() = pick("转动船头对准目标", "Turn to face target")

    /** 目标行报停靠结构、但没有星表距离时的兜底。 */
    val hudDocked: String get() = pick("已停靠", "Docked")

    /** 天体行没有贴近天体时的说明。 */
    val hudNoContactBody: String get() = pick("视野内没有贴近的天体", "No body close in view")

    /** 天体行的半角读数：`半角 21.4°`。 */
    fun hudHalfAngle(degrees: Float): String =
        "${pick("半角", "Half-angle")} ${String.format(Locale.US, "%.1f°", degrees)}"

    /**
     * 天体行的离表面距离：`离面 120 m` / `Alt 120 m`。
     *
     * 三档单位（m / km / AU）与旧 `formatContactAltitude` 完全一致：
     * 贴地时 `120 m` 是玩家要的精度，1 万公里外写 `10000000 m` 既难读也放不进面板那一行。
     * 英文用 `Alt`（3 字符）而不是 `Altitude`：HUD 一行只有约 420 px，
     * `半角 21.4° · 离面 100 m` 这一串换成英文后必须仍留得下。
     *
     * @param altitudeM 离地高度（米，可为负 = 已在地形内部）
     */
    fun hudContactAltitude(altitudeM: Double): String {
        val prefix = pick("离面", "Alt")
        return when {
            altitudeM >= AstronomicalUnit.METERS_PER_AU * 0.01 ->
                "$prefix ${String.format(Locale.US, "%.3f AU", altitudeM / AstronomicalUnit.METERS_PER_AU)}"
            altitudeM >= 1_000.0 ->
                "$prefix ${String.format(Locale.US, "%.1f km", altitudeM / 1_000.0)}"
            else -> "$prefix ${String.format(Locale.US, "%.0f m", altitudeM)}"
        }
    }

    /** 干扰行：有 / 没有。 */
    fun hudInterferenceFlag(interference: Boolean): String =
        if (interference) pick("是", "YES") else pick("否", "NO")

    /** 干扰行说明：没在干扰范围内。 */
    val hudCanShiftUp: String get() = pick("可正常升档", "Shift up available")

    /** 干扰行说明：逃逸锥已对准。 */
    val hudEscapeAligned: String get() = pick("逃逸锥 已对准", "Escape cone aligned")

    /** 干扰行说明：逃逸锥未对准。 */
    val hudEscapeNotAligned: String get() = pick("逃逸锥 未对准", "Escape cone not aligned")

    /** 本系行：`4 行星 + 1 矮行星 + 1 卫星`。 */
    fun hudSystemCounts(planetCount: Int, dwarfPlanetCount: Int, moonCount: Int): String =
        if (isChinese) {
            buildString {
                append("$planetCount 行星")
                if (dwarfPlanetCount > 0) append(" + $dwarfPlanetCount 矮行星")
                if (moonCount > 0) append(" + $moonCount 卫星")
            }
        } else {
            buildString {
                append("$planetCount planet${plural(planetCount)}")
                if (dwarfPlanetCount > 0) append(" + $dwarfPlanetCount dwarf")
                if (moonCount > 0) append(" + $moonCount moon${plural(moonCount)}")
            }
        }

    /** 本系行：星系里没有行星。 */
    val hudNoPlanets: String get() = pick("无行星", "No planets")

    /** 本系行说明：不在任何行星系内。 */
    val hudNotInSystem: String get() = pick("不在行星系内", "Not in a system")

    /**
     * 本系行的次读数：中心天体类型（`G 型黄星` / `G-type yellow star`）。
     *
     * 为什么不直接读 `PlanetarySystem.centerLabel`：那是**中文数据标签**
     * （`StarClass.label` / `SystemCenterKind.label`），日志与层级链要用它；
     * 界面要换语言就必须在这里重新拼一次。类型标签属于"界面拼的文案"，
     * 与天体专名（`水星` / `PGC 1014`）不同 —— 后者是数据，不随语言变。
     *
     * @param system 所在行星系（读 `centerKind` 与母星 `star`）
     */
    fun hudSystemCenterLabel(system: PlanetarySystem): String =
        if (system.centerKind == SystemCenterKind.STAR) {
            starClassLabel(system.star)
        } else {
            centerKindLabel(system.centerKind)
        }

    /**
     * 恒星光谱型 → 界面文案（中英相邻；`O 型蓝巨星` ↔ `O-type blue giant`）。
     *
     * 公开是因为 HUD 之外还会有消费方（星图 / 导航列表）需要同一份映射，
     * 而不是各自再写一遍 `when`。
     */
    fun starClassLabel(star: StarClass): String =
        when (star) {
            StarClass.O -> pick("O 型蓝巨星", "O-type blue giant")
            StarClass.B -> pick("B 型蓝白星", "B-type blue-white star")
            StarClass.A -> pick("A 型白星", "A-type white star")
            StarClass.F -> pick("F 型黄白星", "F-type yellow-white star")
            StarClass.G -> pick("G 型黄星", "G-type yellow star")
            StarClass.K -> pick("K 型橙星", "K-type orange star")
            StarClass.M -> pick("M 型红星", "M-type red star")
        }

    /** 中心天体类型 → 界面文案（不含恒星：恒星走 [starClassLabel]）。 */
    fun centerKindLabel(kind: SystemCenterKind): String =
        when (kind) {
            SystemCenterKind.STAR -> pick("恒星", "Star")
            SystemCenterKind.NEUTRON_STAR -> pick("中子星", "Neutron star")
            SystemCenterKind.BLACK_HOLE -> pick("黑洞", "Black hole")
            SystemCenterKind.WHITE_DWARF -> pick("白矮星", "White dwarf")
        }

    // ────────────────── HUD 四面板（标题 / 行标签 / 航线行） ──────────────────

    /** 左上块标题：中文带英文缩写对照设计稿，英文只留缩写（行宽固定）。 */
    val hudDeckNavigationTitle: String get() = pick("导航 · NAV", "NAV")

    /** 左下块标题。 */
    val hudDeckFlightTitle: String get() = pick("飞行 · FLY", "FLY")

    /** 右上块标题。 */
    val hudDeckCelestialTitle: String get() = pick("天体 · SKY", "SKY")

    /** 右下块标题。 */
    val hudDeckAuxiliaryTitle: String get() = pick("辅助 · AUX", "AUX")

    /** 左上块没有行星行时的行标签（与基础读数第 ⑤ 行同名）。 */
    val hudDeckSystemLabel: String get() = hudSystemLabel

    /** 左上块没有行星行时的主读数。 */
    val hudDeckNoSystemValue: String get() = pick("不在行星系内", "Not in a system")

    /** 左上块没有行星行时的次读数（告诉玩家下一步做什么）。 */
    val hudDeckNoSystemNote: String get() = pick("锁定目标后朝它飞", "Lock a target and fly to it")

    /** 左下块航线行的标签。 */
    val hudDeckRouteLabel: String get() = pick("航线", "ROUTE")

    /** 右下块跳过行的标签。 */
    val hudDeckSkipLabel: String get() = pick("跳过", "SKIP")

    /** 右下块提前结束行的标签。 */
    val hudDeckAbortLabel: String get() = pick("结束", "END")

    /** 右下块提前结束行的次读数。 */
    val hudDeckAbortNote: String get() = pick("航线提前结束", "Route ended early")

    /** 航线主读数：在跑（`1/2 站` / `wp 1/2`）。 */
    fun hudRouteProgressRunning(waypointNumber: Int, waypointCount: Int): String =
        pick("$waypointNumber/$waypointCount 站", "wp $waypointNumber/$waypointCount")

    /** 航线主读数：已结束。 */
    val hudRouteProgressFinished: String get() = pick("已结束", "Finished")

    /** 航线主读数：未运行。 */
    val hudRouteProgressIdle: String get() = pick("未运行", "Idle")

    /** 航线次读数：在跑（`阶段=SEEKING · 跳过=1`）。 */
    fun hudRouteNoteRunning(phaseLabel: String, skippedCount: Int): String =
        if (isChinese) {
            buildString {
                append("阶段=")
                append(phaseLabel)
                if (skippedCount > 0) {
                    append(" · 跳过=")
                    append(skippedCount)
                }
            }
        } else {
            buildString {
                append("phase=")
                append(phaseLabel)
                if (skippedCount > 0) {
                    append(" · skipped=")
                    append(skippedCount)
                }
            }
        }

    /** 航线次读数：提前结束。 */
    fun hudRouteNoteAborted(skippedCount: Int): String =
        pick("提前结束 · 跳过=$skippedCount", "Ended early · skipped=$skippedCount")

    /** 航线次读数：每一站都被跳过。 */
    fun hudRouteNoteAllSkipped(waypointCount: Int): String =
        pick(
            "全部 $waypointCount 站都被跳过",
            "All $waypointCount waypoint${plural(waypointCount)} skipped",
        )

    /** 航线次读数：正常走完。 */
    fun hudRouteNoteCompleted(waypointCount: Int, skippedCount: Int): String =
        pick(
            "走完 $waypointCount 站 · 跳过=$skippedCount",
            "Completed $waypointCount waypoint${plural(waypointCount)} · skipped=$skippedCount",
        )

    /** 航线次读数：有草稿但没启动（解释"加了航点为什么船不动"）。 */
    fun hudRouteNoteDraft(draftWaypointCount: Int): String =
        pick(
            "草稿 $draftWaypointCount 站 · 导航页可开始",
            "Draft $draftWaypointCount waypoint${plural(draftWaypointCount)} · start from the nav page",
        )

    /** 航线次读数：连草稿都没有。 */
    val hudRouteNoteNoDraft: String get() = pick("导航页加入航点", "Add waypoints on the nav page")

    /** 跳过主读数：跳过几站。 */
    fun hudSkipValue(skippedCount: Int): String =
        pick("$skippedCount 站", "$skippedCount waypoint${plural(skippedCount)}")

    /** 跳过主读数：跑过但一站没跳。 */
    val hudSkipNone: String get() = pick("无", "None")

    /** 跳过主读数：从未运行。 */
    val hudSkipIdle: String get() = pick("未运行", "Idle")

    /** 跳过次读数：在跑且一站没跳。 */
    val hudSkipNoteAllVisitedRunning: String get() = pick("航点都走到了", "All waypoints reached")

    /** 跳过次读数：结束且一站没跳。 */
    val hudSkipNoteAllVisitedFinished: String get() = pick("全部航点都走到了", "All waypoints reached")

    /** 跳过次读数：从未运行。 */
    val hudSkipNoteNoRoute: String get() = pick("还没有航线", "No route yet")

    // ─────────────────────────── 航线区 ───────────────────────────

    /** 航点动作：`降落` / `飞越`。 */
    fun routeAction(action: RouteAction): String =
        when (action) {
            RouteAction.LAND -> pick("降落", "Land")
            RouteAction.FLYBY -> pick("飞越", "Flyby")
        }

    /** 航点行状态：`当前` / `已跳过`。 */
    fun routeRowState(state: RouteRowState): String =
        when (state) {
            RouteRowState.CURRENT -> pick("当前", "Current")
            RouteRowState.SKIPPED -> pick("已跳过", "Skipped")
        }

    /**
     * 跳过原因。
     *
     * 中文直接复用 [RouteSkipReason.label]（日志用的就是它，两处必须逐字一致）；
     * 英文另写一份 —— 这些词会出现在航线区的「上次跳过」里。
     */
    fun routeSkipReason(reason: RouteSkipReason): String =
        if (isChinese) {
            reason.label
        } else {
            when (reason) {
                RouteSkipReason.NOT_LANDABLE -> "target not landable"
                RouteSkipReason.CLOUD_DECK_BLOCKED -> "blocked by cloud deck"
                RouteSkipReason.ESCAPE_CONE -> "escape cone interference"
                RouteSkipReason.SCAN_TIMEOUT -> "scan timed out"
                RouteSkipReason.UNREACHABLE -> "waypoint unreachable"
                RouteSkipReason.APPROACH_ABORTED -> "approach cancelled"
                RouteSkipReason.MANUAL -> "skipped by player"
                RouteSkipReason.DESCENT_TIMEOUT -> "descent timed out"
                RouteSkipReason.TAKEOFF_TIMEOUT -> "takeoff timed out"
                RouteSkipReason.LANDING_REJECTED -> "landing rejected"
            }
        }

    /** 一次跳过记录：`谷神星:扫描超时`（HUD 的「跳过」行就是这个形状）。 */
    fun skipRecord(bodyLabel: String, reason: RouteSkipReason): String =
        "${displayName(bodyLabel)}:${routeSkipReason(reason)}"

    /** 航线读数尾部：`上次跳过=谷神星:扫描超时`。 */
    fun routeLastSkip(bodyLabel: String, reason: RouteSkipReason): String =
        "${pick("上次跳过", "Last skip")}=${skipRecord(bodyLabel, reason)}"

    /** 航线读数尾部：`提前结束=起飞超时`。 */
    fun routeAborted(reason: RouteSkipReason): String =
        "${pick("提前结束", "Ended early")}=${routeSkipReason(reason)}"

    /** 运行中的读数：`运行中 · 阶段=SEEKING 航点=2/3 跳过=1`。 */
    fun routeRunning(phaseLabel: String, waypointNumber: Int, waypointCount: Int, skippedCount: Int): String =
        pick(
            "运行中 · 阶段=$phaseLabel 航点=$waypointNumber/$waypointCount 跳过=$skippedCount",
            "Running · phase=$phaseLabel wp=$waypointNumber/$waypointCount skipped=$skippedCount",
        )

    /** 已结束的读数：`已结束 · 航点=2/2 跳过=1`。 */
    fun routeFinished(waypointCount: Int, skippedCount: Int): String =
        pick(
            "已结束 · 航点=$waypointCount/$waypointCount 跳过=$skippedCount",
            "Finished · wp=$waypointCount/$waypointCount skipped=$skippedCount",
        )

    /** 空草稿的读数（明确告诉玩家"不会自己起飞"）。 */
    val routeEmptyDraft: String
        get() = pick(
            "未运行 · 航线为空。瞄准目标即可开始，也可锁定首站后追加航点",
            "Aim at a target to start, or lock your first stop and append more.",
        )

    /** 有草稿未启动的读数：`未运行 · 草稿 2 个航点（不会自动起飞…）`。 */
    fun routeDraftIdle(waypointCount: Int): String =
        pick(
            "未运行 · 草稿 $waypointCount 个航点（不会自动起飞，点「开始航线」才出发）",
            "Idle · draft $waypointCount waypoint(s) (nothing starts until you tap Start route)",
        )

    // ─────────────────────────── 导航页锁定读数 ───────────────────────────

    /** 导航页顶部：`已锁定 G 型黄星 · 恒星` / `Locked G-type star · star`。 */
    fun navigationLocked(name: String, kind: WarpTargetKind): String {
        val shownName = displayName(name)
        return pick("已锁定 $shownName · ${kindLabel(kind)}", "Locked $shownName · ${kindLabel(kind)}")
    }

    /** 导航页顶部：`已停靠 星系群 PGC 41220 · 观测 1.6 亿 ly` / `Docked … · 1.6 Gly`。 */
    fun navigationDocked(name: String, distance: TargetDistance): String {
        val shownName = displayName(name)
        return pick(
            "已停靠 $shownName · 观测 ${targetDistance(distance)}",
            "Docked $shownName · ${targetDistance(distance)}",
        )
    }

    /** 导航页顶部：没有锁定目标。 */
    val navigationNoLock: String get() = pick("未锁定目标", "No target locked")

    // ─────────────────────────── 星图列表 ───────────────────────────
    /**
     * 星图目标的 ETA：`约 2 min 10 s` / `~ 2 min 10 s`。
     *
     * @param seconds 最快到达时间（秒）；`null` = 没有跃迁航段（星体目标 / 不可达）
     */
    fun starMapEta(seconds: Double?): String {
        if (seconds == null || !seconds.isFinite()) return "—"
        val duration = formatDuration(seconds)
        return pick("约 $duration", "~ $duration")
    }

    /**
     * 星图一行的细节：`1.2 亿 ly · 约 2 min 10 s`。
     *
     * @param lightYears 星表距离（光年）
     * @param etaSeconds 最快到达时间（秒）；`null` → `—`
     */
    fun starMapDetail(lightYears: Double, etaSeconds: Double?): String =
        "${lightYearDistance(lightYears)} · ${starMapEta(etaSeconds)}"

    /**
     * 档位的完整名（星图 / 读数里用）：`星系团跃迁` / `Cluster jump`。
     *
     * 与 [tierShort] 的分工：短名给一行内（HUD），完整名给列表与说明。
     */
    fun tierTitle(tier: ThrottleTier): String = if (isChinese) tier.titleZh else tier.titleEn

    // ─────────────────────── 星图沙盘面板（触摸面板） ───────────────────────
    //
    // 这块面板**不在平板 Compose 树里**：它登记在 `attachments` 作用域，由平台单独组合
    // （见 `StarMapPanelRegistration`），所以拿不到 `TabletShell` 注入的 `LocalContext`。
    // 与其再造一份 `LocalContext` 注入，不如让它的文案与状态共用一个入口（读数文案表），
    // 于是"面板说不说英文"与"读数说不说英文"永远是同一个开关。

    /** 面板标题：`全息宇宙星图` / `Holographic star map`。 */
    val starMapPanelTitle: String get() = pick("全息宇宙星图", "Holographic star map")

    /**
     * 标题右侧的锁定状态：`已锁定` / `未锁定`。
     *
     * @param locked 是否已锁定目标
     */
    fun starMapLockState(locked: Boolean): String = pick(
        if (locked) "已锁定" else "未锁定",
        if (locked) "Locked" else "Unlocked",
    )

    /**
     * 锁定按钮的标题：锁着时是「解锁」，没锁时是「锁定」。
     *
     * @param locked 是否已锁定目标
     */
    fun starMapLockAction(locked: Boolean): String =
        pick(if (locked) "解锁" else "锁定", if (locked) "Unlock" else "Lock")

    /** 「定位飞船」按钮：`定位` / `Locate`。 */
    val starMapLocate: String get() = pick("定位", "Locate")

    /** 「一键复位」按钮：`复位` / `Reset`。 */
    val starMapReset: String get() = pick("复位", "Reset")

    /** 平移盘空闲时的提示：`移动` / `Pan`。 */
    val starMapPadIdle: String get() = pick("移动", "Pan")

    /** 平移盘在锁定态的提示：`已锁定` / `Locked`。 */
    val starMapPadBlocked: String get() = pick("已锁定", "Locked")

    /** 旋转轮上的提示：`拖拽旋转星图` / `Drag to rotate`。 */
    val starMapOrbitHint: String get() = pick("拖拽旋转星图", "Drag to rotate")

    /**
     * 面板那一行状态 / 提示的措辞。
     *
     * 状态机只产出 [StarMapMessage]（"发生了什么"），句子全在这里；
     * 日志与调试回执固定走 [ReadoutTexts.Chinese] 那一份。
     */
    fun starMapMessage(message: StarMapMessage): String =
        when (message) {
            StarMapMessage.LoadingCatalog ->
                pick("正在载入星系群表…", "Loading the galaxy-group catalog…")
            StarMapMessage.CatalogUnavailable ->
                pick("星系群表不可用（星图不显示）", "Catalog unavailable (the star map stays hidden)")
            is StarMapMessage.AimRing -> {
                val name = message.lockedName
                if (name == null) {
                    pick("瞄准圈 ${message.radiusText} · 未锁定", "Aim ring ${message.radiusText} · Unlocked")
                } else {
                    pick(
                        "瞄准圈 ${message.radiusText} · 已锁定 ${displayName(name)}",
                        "Aim ring ${message.radiusText} · Locked ${displayName(name)}",
                    )
                }
            }
            is StarMapMessage.Focus ->
                pick(
                    "焦点 (${message.xText}, ${message.yText}, ${message.zText})",
                    "Focus (${message.xText}, ${message.yText}, ${message.zText})",
                )
            StarMapMessage.CabinRefusedUnlock ->
                pick(
                    "座舱拒绝了这次解锁（跃迁相位=非空闲）",
                    "Cockpit refused the unlock (warp phase is not idle)",
                )
            is StarMapMessage.CabinRefusedLock ->
                pick(
                    "座舱拒绝了锁定 ${displayName(message.targetName)}（对齐 / 充能 / 跃迁中不能改目标）",
                    "Cockpit refused the lock on ${displayName(message.targetName)} " +
                        "(cannot retarget while aligning, charging or in transit)",
                )
            is StarMapMessage.MovedTo ->
                pick(
                    String.format(Locale.US, "沙盘搬到 (%.2f, %.2f, %.2f)", message.xM, message.yM, message.zM),
                    String.format(Locale.US, "Console moved to (%.2f, %.2f, %.2f)", message.xM, message.yM, message.zM),
                )
            is StarMapMessage.Orbit ->
                pick(
                    String.format(Locale.US, "朝向 偏航 %.1f° 俯仰 %.1f°", message.yawDegrees, message.pitchDegrees),
                    String.format(Locale.US, "Facing yaw %.1f° pitch %.1f°", message.yawDegrees, message.pitchDegrees),
                )
            is StarMapMessage.ViewRadius -> pick("视半径 ${message.radiusText}", "View radius ${message.radiusText}")
            is StarMapMessage.ZoomBlocked ->
                pick(
                    "已锁定 ${lockName(message.lockedName)}，先解锁才能缩放",
                    "Locked ${lockName(message.lockedName)} — unlock to zoom",
                )
            is StarMapMessage.PanBlocked ->
                pick(
                    "已锁定 ${lockName(message.lockedName)}，先解锁才能移动星图",
                    "Locked ${lockName(message.lockedName)} — unlock to pan",
                )
            is StarMapMessage.LocateBlocked ->
                pick(
                    "已锁定 ${lockName(message.lockedName)}，先解锁才能定位飞船",
                    "Locked ${lockName(message.lockedName)} — unlock to locate the ship",
                )
            is StarMapMessage.ResetBlocked ->
                pick(
                    "已锁定 ${lockName(message.lockedName)}，先解锁才能复位",
                    "Locked ${lockName(message.lockedName)} — unlock to reset",
                )
            StarMapMessage.ZoomAtNearest -> pick("已经放到最近", "Already at the closest view")
            StarMapMessage.ZoomAtFarthest -> pick("已经是最远", "Already at the farthest view")
            StarMapMessage.NothingToLock -> pick("瞄准圈里没有可锁定的目标", "No lockable target in the aim ring")
            StarMapMessage.NoWarpTargetHere -> pick("这个位置没有可跃迁目标", "No warp target at this position")
            is StarMapMessage.Locked ->
                pick(
                    "已锁定 ${displayName(message.targetName)}",
                    "Locked ${displayName(message.targetName)}",
                )
            StarMapMessage.Unlocked -> pick("已解锁", "Unlocked")
            StarMapMessage.MirrorUnlocked -> pick("已解锁（可缩放 / 复位）", "Unlocked (zoom and reset available)")
            StarMapMessage.ShipLocated -> pick("已把飞船位置移到瞄准圈", "Moved the ship position into the aim ring")
            StarMapMessage.ShipUnknown ->
                pick(
                    "不知道飞船在哪（当前目标不在星图上）",
                    "Ship position unknown (the current target is not on the chart)",
                )
            StarMapMessage.ResetDone -> pick("已复位到可观测宇宙", "Reset to the observable universe")
        }



    // ─────────────────────────── 内部数字格式 ───────────────────────────

    /**
     * 锁定目标的显示名兜底：外部锁定可能没带名字（`lockedName == null`）。
     *
     * 同时走 [displayName]：目标名在数据层是中文专名（`星系群 PGC 1014`），
     * 英文界面要显示 `cluster PGC 1014`。宁可显示 `?`，也不能让读数里出现 `已锁定 null`。
     */
    private fun lockName(name: String?): String = displayName(name ?: "?")

    /** 英文数量后缀（1 个不加 s）。 */
    private fun plural(count: Int): String = if (count == 1) "" else "s"

    /** 秒数（`null` → fallback）：`1.2 s`。 */
    private fun seconds(value: Double?, fallback: String = "—"): String =
        value?.let { WarpTransit.formatSeconds(it) } ?: fallback

    /** 离地高度短读法：`860 m` / `1.2 km`（中英共用单位）。 */
    private fun altitudeText(meters: Double): String =
        if (!meters.isFinite() || meters < 0.0) {
            "—"
        } else if (meters >= 1_000.0) {
            String.format(Locale.US, "%.1f km", meters / 1_000.0)
        } else {
            "${meters.roundToInt()} m"
        }

    /** 保留一位小数（中英共用）。 */
    /** 近场改用公里或米。轨道归属由调用处按目标类型指定。 */
    private fun solarDistance(prefix: String, km: Double): String {
        if (!km.isFinite() || km < 0.0) return "$prefix —"
        val distance = when {
            km >= 0.01 * AstronomicalUnit.KM_PER_AU -> String.format(Locale.US, "%.2f AU", km / AstronomicalUnit.KM_PER_AU)
            km < 1.0 -> String.format(Locale.US, "%.0f m", km * 1_000.0)
            km < 1_000.0 -> String.format(Locale.US, "%.1f km", km)
            km < 10_000.0 -> String.format(Locale.US, "%.0f km", km)
            isChinese -> String.format(Locale.US, "%.0f 千 km", km / 1_000.0)
            else -> String.format(Locale.US, "%,.0f km", km)
        }
        return "$prefix $distance"
    }

    private fun oneDecimal(value: Double): String =
        if (value.isFinite()) String.format(Locale.US, "%.1f", value) else "—"

    /**
     * 英文里程：SI 前缀，避免中文量级词（千 / 万 / 亿）在英文界面里出现。
     *
     * 与 `formatOdometerDistance` 的分界点刻意不同：英文用 `km → Mm → Gm → ly`，
     * 每级 1000 倍，读数长度与中文那一份相当（HUD / 驾驶台的行宽是固定的）。
     */
    private fun englishOdometer(meters: Double): String {
        if (!meters.isFinite()) return "—"
        val value = meters.coerceAtLeast(0.0)
        val lightYearMeters = AstronomicalScale.METERS_PER_LY
        return when {
            value < 1_000.0 -> "${formatTwoSignificantDigits(value)} m"
            value < 1_000_000.0 -> "${formatTwoSignificantDigits(value / 1_000.0)} km"
            value < 1_000_000_000.0 -> "${formatTwoSignificantDigits(value / 1_000_000.0)} Mm"
            value < lightYearMeters * 0.1 -> "${formatTwoSignificantDigits(value / 1_000_000_000.0)} Gm"
            else -> englishLightYearDistance(value / lightYearMeters)
        }
    }

    /** 英文光年距离：`1.2 亿 ly` → `120 Mly`（短、单位可预测）。 */
    private fun englishLightYearDistance(lightYears: Double): String {
        if (!lightYears.isFinite()) return "—"
        val value = lightYears.coerceAtLeast(0.0)
        return when {
            value < 1_000.0 -> "${formatTwoSignificantDigits(value)} ly"
            value < 1_000_000.0 -> "${formatTwoSignificantDigits(value / 1_000.0)} kly"
            value < 1_000_000_000.0 -> "${formatTwoSignificantDigits(value / 1_000_000.0)} Mly"
            else -> "${formatTwoSignificantDigits(value / 1_000_000_000.0)} Gly"
        }
    }
}

/**
 * 真实天体（太阳系）的英文名。
 *
 * ## 为什么是手写表而不是"翻译服务 / 拼音"
 *
 * 太阳系只有 14 个名字（1 恒星 + 8 行星 + 5 矮行星 + 1 卫星），且**必须**是
 * 天文学通用英文名：`水星` → `Mercury` 而不是 `Shuixing`。表小、稳定、可审阅，
 * 比任何运行时翻译都可靠，也不会在离线设备上失效。
 *
 * 键是**数据名**（`Planet.name` / `SolarSystem.CENTER_NAME` / `Moon.name`），
 * 不是显示名；值只用于显示，不写回模型（见 [ReadoutTexts.displayName]）。
 */
private val REAL_BODY_NAMES: Map<String, String> =
    mapOf(
        // 中心恒星
        "太阳" to "The Sun",
        // 八大行星
        "水星" to "Mercury",
        "金星" to "Venus",
        "地球" to "Earth",
        "火星" to "Mars",
        "木星" to "Jupiter",
        "土星" to "Saturn",
        "天王星" to "Uranus",
        "海王星" to "Neptune",
        // 矮行星
        "谷神星" to "Ceres",
        "冥王星" to "Pluto",
        "妊神星" to "Haumea",
        "鸟神星" to "Makemake",
        "阋神星" to "Eris",
        // 卫星
        "月球" to "The Moon",
    )

/**
 * 生成天体 / 星表名的**前缀词**替换表（按顺序替换，长词在前）。
 *
 * ## 这些词是什么
 *
 * 它们不是自由文本，而是命名规则的组成部分：
 * - `VirtualDesignation`：`(虚拟)未知<类型>-<分区>-<坐标>-<校验>`
 * - `StarMapTargets`：`星系群 PGC <数字>`
 *
 * 所以按前缀替换是**可判定**的，不会误伤真实专名（`Mercury` / `LHS 283` / `M31` 都不含这些词）。
 *
 * ## 顺序敏感
 *
 * `行星系` 必须先于 `行星`、`星系团` / `星系群` 必须先于 `星系`，否则会拆出
 * `planet系` / `galaxy团` 这种半截英文。表按"长词在前"排列，改动时不要打乱。
 *
 * ## 输出形态的取舍
 *
 * 英文里虚拟名保留原有的连字符分段（`(virtual) unknown planet-IV-J183742+422911-A9F2K-b`）：
 * 玩家一眼能看出"这是同一颗行星的第 b 个"，与中文那串结构一致。
 */
private val NAME_PREFIX_REPLACEMENTS: List<Pair<String, String>> =
    listOf(
        "(虚拟)" to "(virtual) ",
        "未知" to "unknown ",
        // 长词在前：行星系 / 矮行星 / 行星，星系团 / 星系群 / 星系
        "行星系" to "planetary system",
        "岩石行星" to "rocky planet",
        "超级地球" to "super-Earth",
        "气态巨行星" to "gas giant",
        "冰巨星" to "ice giant",
        "矮行星" to "dwarf planet",
        "行星" to "planet",
        "卫星" to "moon",
        "中子星" to "neutron star",
        "白矮星" to "white dwarf",
        "黑洞" to "black hole",
        "恒星" to "star",
        "星系团" to "cluster",
        "星系群" to "cluster",
        "星系" to "galaxy",
        "无宿主结构" to "no host structure",
    )


