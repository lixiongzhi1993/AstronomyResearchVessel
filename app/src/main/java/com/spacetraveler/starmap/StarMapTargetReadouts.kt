package com.spacetraveler.starmap

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.flight.formatDuration
import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpTransit

/**
 * 一个星图目标的"距离 / ETA"读数（结构化，界面只负责画）。
 *
 * ## 为什么不再存拼好的中文串
 *
 * 2026-11-23（P3-C8b）：平板切到 English 后，这一行原本仍是 `1.2 亿 ly · 约 2 min 10 s`。
 * 距离与 ETA 都是**数值 + 规则**，没有理由把中文量级词（亿 / 约）烘进数据里 ——
 * 改成只存数值，由 `ReadoutTexts` 按界面语言渲染。
 *
 * ## 距离为什么复用 `formatLightYearDistance`
 *
 * HUD 的里程碑（米）与跃迁目标（光年）共用 `flight` 里那一份量级词规则。
 * 星图列表若自己写一套 `%.1f Mly`，同一个目标在 HUD 与平板上会出现两种写法 ——
 * 玩家对不上数，排查时也无法判断是谁错了。
 *
 * @param kind 目标层级（`星系团` / `恒星系` …），措辞由 `ReadoutTexts.kindLabel` 渲染
 * @param distanceLightYears 星表距离（光年），与导航球 / 窗外同一套方位
 * @param etaSeconds 最快到达时间（秒）；`null` = 没有跃迁航段（星体目标 / 不可达）
 * @param tier 按距离选中的档位，调试读数用
 */
data class StarMapTargetReading(
    val kind: WarpTargetKind,
    val distanceLightYears: Double,
    val etaSeconds: Double?,
    val tier: ThrottleTier,
) {

    /** 层级名：`星系团` / `cluster`。 */
    fun kindLabel(texts: ReadoutTexts = ReadoutTexts.Chinese): String = texts.kindLabel(kind)

    /** 距离：`1.2 亿 ly` / `120 Mly`。 */
    fun distanceText(texts: ReadoutTexts = ReadoutTexts.Chinese): String =
        texts.lightYearDistance(distanceLightYears)

    /** ETA：`约 2 min 10 s` / `~ 2 min 10 s`；没有跃迁航段时 `—`。 */
    fun etaText(texts: ReadoutTexts = ReadoutTexts.Chinese): String =
        texts.starMapEta(etaSeconds)

    /** 档位名：`星系团跃迁` / `Cluster jump`。 */
    fun tierLabel(texts: ReadoutTexts = ReadoutTexts.Chinese): String = texts.tierTitle(tier)

    /** 平板一行里的细节文本：`1.2 亿 ly · 约 2 min 10 s`。 */
    fun detailText(texts: ReadoutTexts = ReadoutTexts.Chinese): String =
        texts.starMapDetail(distanceLightYears, etaSeconds)
}

/**
 * 星图目标的距离 / ETA 读数（纯函数，零 SDK 依赖）。
 *
 * ## ETA 到底算的是什么（必须写清，否则就是一个编出来的数）
 *
 * ```
 * ETA = 对齐 0.6 s + 充能 3.0 s + 倒计时 10.0 s + 距离 ÷ 该档最高速
 * ```
 *
 * - **档位**由 `ThrottleTier.tierForDistance` 按距离选（与真实升档同一条规则）；
 * - **速度**取该档的**最高速**，即"满杆、不减速"的上界；
 * - **不含接近段**：`WarpDistanceDescent` 的自动降档与 `ApproachCorridor` 限速
 *   取决于玩家姿态与杆位，不是目标本身的属性。把那段也算进来，等于给每个目标
 *   编一个"假设玩家怎么飞"的时间。
 *
 * 所以这是**最快到达时间**（下界），不是承诺。文案用「约」并带档位，
 * 玩家能看出"再远也不会超过这一档的量级"。星表里没有红移 → 速度的换算，
 * 耗时只能由档位速度给（见 [StarMapTargets] 的类注释）。
 */
object StarMapTargetReadouts {

    /**
     * 起跳固定开销（秒）= 对齐 + 充能 + 倒计时。
     *
     * 直接读 `WarpTransit` 的常量，**不在这里抄一份数**：
     * 时间线一改（例如充能从 3 s 调到 2 s），ETA 必须跟着变。
     */
    val overheadSeconds: Double =
        WarpTransit.ALIGN_SECONDS.toDouble() +
            WarpTransit.CHARGE_SECONDS.toDouble() +
            WarpTransit.COUNTDOWN_SECONDS.toDouble()

    /**
     * 一个目标的读数。
     *
     * @param target 目标（星图搜索结果 / 书签 / 历史里的条目）
     */
    fun of(target: WarpTarget): StarMapTargetReading {
        val tier = ThrottleTier.tierForDistance(target.distanceLightYears)
        val seconds = etaSecondsOf(target.distanceLightYears)
        return StarMapTargetReading(
            kind = target.kind,
            distanceLightYears = target.distanceLightYears,
            // 星体目标没有"跃迁航段"：写 null 而不是给它算一个数
            etaSeconds = if (target.kind.isCelestialBody || seconds.isNaN()) null else seconds,
            tier = tier,
        )
    }

    /**
     * ETA 文本（中文口径；日志与旧单测用）。
     *
     * 星体目标（恒星 / 行星 / 卫星…）的 `distanceLightYears` 是轨道半径或观测距离，
     * 不是"跃迁航段"，**不给 ETA**：给它算一个跃迁时间会让玩家以为能直接跃迁过去。
     *
     * @param target 目标
     * @return `约 2 min 10 s` / `—`
     */
    fun etaTextOf(target: WarpTarget): String = ReadoutTexts.Chinese.starMapEta(of(target).etaSeconds)

    /**
     * ETA（秒）：起跳开销 + 距离 ÷ 该档最高速。
     *
     * @param distanceLightYears 航段距离（光年，必须 > 0）
     * @return 秒数；非有限值 / 非正距离 / 档位速度异常时返回 `NaN`
     */
    fun etaSecondsOf(distanceLightYears: Double): Double {
        if (!distanceLightYears.isFinite() || distanceLightYears <= 0.0) return Double.NaN
        val speedLyPerSecond = ThrottleTier.tierForDistance(distanceLightYears).maxLightYearsPerSecond
        if (!speedLyPerSecond.isFinite() || speedLyPerSecond <= 0.0) return Double.NaN
        return distanceLightYears / speedLyPerSecond + overheadSeconds
    }

    /** 秒数 → `2 min 10 s`（语言无关的时长写法，中英共用）。 */
    fun durationText(seconds: Double): String = formatDuration(seconds)
}
