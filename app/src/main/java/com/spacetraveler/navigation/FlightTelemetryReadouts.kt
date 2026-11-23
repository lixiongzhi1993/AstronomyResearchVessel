package com.spacetraveler.navigation

import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.warp.WarpTargeting
import com.spacetraveler.warp.WarpTransit
import java.util.Locale

/**
 * 驾驶台 / HUD 上那些"由 [FlightTelemetry] 派生的一句话"。
 *
 * ## 为什么是扩展函数而不是数据类属性
 *
 * 读数要按界面语言变，而 [FlightTelemetry] 是**领域快照**（没有也不该有语言概念）。
 * 放在这一层的好处：
 *
 * - 判定（哪一句该出现、按什么优先）只有这一份，中英文共用；
 * - 领域类不需要 `import` 文案包，单测可以只断言数值与状态。
 *
 * 日志需要的"中文口径"也走同一份函数，传 [ReadoutTexts.Chinese] —— 于是
 * "玩家看到的"和"日志里记的"不会是两套判定。
 */

/** 油门读数：`油门 45%`。 */
fun FlightTelemetry.throttleReadout(texts: ReadoutTexts): String = texts.throttle((throttle * 100f).toInt())

/**
 * 航程读数：`航程 1.2 万 km`。
 *
 * 用两位有效数字 + 量级词，而不是 `%.2f 千 km`：后者在跃迁距离上会变成
 * `1234567.89 千 km` 这种长串，直接把 HUD 撑开。
 */
fun FlightTelemetry.odometerReadout(texts: ReadoutTexts): String = texts.odometer(odometerMeters)

/** 运动状态：静止时显示"已悬停"，否则显示"航行中"。 */
fun FlightTelemetry.motionReadout(texts: ReadoutTexts): String = texts.motion(isStationary)

/**
 * 所在层级读数，例如 `所在 Abell 3560 / Abell 3560 G1 / …`。
 *
 * 前缀"所在 "也走文案包：日志与 HUD 用同一份文本，排查"到站了但 HUD 还是团外深空"
 * 时能直接对比两边。
 */
fun FlightTelemetry.locationChainReadout(texts: ReadoutTexts): String = texts.locationChain(locationChain.readout)

/**
 * 升档按住进度读数，例如 `升档按住 45%`；没在升档时是 `null`。
 *
 * 为什么必须给玩家看：升档要速度爬满之后再按住
 * [com.spacetraveler.drive.TierController.OVERDRIVE_DWELL_SECONDS]，
 * 这段时间内速度读数不再变化，没有任何反馈就会被读成"杆推到底没反应"。
 */
fun FlightTelemetry.overdriveHoldReadout(texts: ReadoutTexts): String? =
    if (overdriveHoldFraction <= 0f) {
        null
    } else {
        texts.overdriveHold((overdriveHoldFraction.coerceIn(0f, 1f) * 100f).toInt())
    }

/**
 * 跃迁面板的第一行：目标是"谁"。
 *
 * 停靠团 / 星系之后锁定已被清空（抵达即解除锁定），这一行改报停靠结构：
 * 否则玩家停在结构旁却读到"未锁定目标"，既看不出停在哪，也读不到它的距离。
 */
fun FlightTelemetry.warpHeadline(texts: ReadoutTexts): String =
    texts.warpHeadline(
        targetName = warpTargetName,
        targetKindLabel = warpTargetKind?.let(texts::kindLabel),
        dockedName = dockedStructureName,
        dockedKindLabel = dockedStructureKind?.let(texts::kindLabel),
    )

/**
 * 跃迁面板的第二行：距离 + 角距。
 *
 * 角距放在这里而不是单独一行，是因为它决定"能不能自动对准"：
 * 超过 60° 时提示玩家自己转过来（方案 §6.3），所以必须和距离一起看得见。
 */
fun FlightTelemetry.warpDetail(texts: ReadoutTexts): String {
    val distanceText = warpDistance?.let { texts.targetDistance(it) }
    val angle = warpAngleDegrees
    // 有距离但没角距（例如还没算出来）时不提示转向：没有依据的提示比没有提示更糟
    val behind = angle != null && angle > WarpTargeting.CONFIRM_CONE_HALF_ANGLE_DEGREES
    return texts.warpDetail(
        distanceText = distanceText,
        angleDegrees = angle,
        behind = behind,
        hasTarget = warpTargetName != null,
        dockedDetail = dockedStructureDetail(texts),
    )
}

/**
 * 停靠结构那一行的次读数，例如 `观测 1.6 亿 ly · 已停靠`；`null` = 没停靠结构。
 *
 * ## 为什么这里必须是**星表距离**
 *
 * 停在团 / 星系旁时窗外那 60° 构图是按"目标角径"反推的**渲染距离**
 * （星系模型盘半径 3 m ÷ tan 30° ≈ 5.2 m）。那个数没有天文学意义，
 * 写进 HUD 会变成"距星系 5 m"。星表距离（`WarpTarget.distanceLightYears`）
 * 是这一层唯一真实可报的量。
 */
fun FlightTelemetry.dockedStructureDetail(texts: ReadoutTexts): String? =
    dockedStructureDistance?.let { texts.dockedDetail(texts.targetDistance(it)) }

/**
 * 船头候选那一行："船头朝向的目标：X（层级）"。
 *
 * 没有候选时写"视野内没有可锁定目标"：这一行同时是**锁定按钮的说明**
 * （按钮禁用总得有个理由），所以不能留空。
 */
fun FlightTelemetry.headingCandidateReadout(texts: ReadoutTexts): String =
    texts.headingCandidate(
        name = headingCandidateName,
        kindLabel = headingCandidateKind?.let(texts::kindLabel),
        distanceText = headingCandidateDistance?.let { texts.targetDistance(it) },
    )

/**
 * 锁定按钮的文案。
 *
 * 已锁上候选本身时写"已锁定"并禁用（点它没有意义）；
 * 锁着别的目标时仍写"锁定"，表示"点一下换成船头这个"。
 */
fun FlightTelemetry.lockButtonLabel(texts: ReadoutTexts): String = texts.lockButton(isHeadingCandidateLocked)

/** 跃迁状态那一行（没有接跃迁导航时是空串）。 */
fun FlightTelemetry.warpStatusLine(texts: ReadoutTexts): String =
    warpStatus?.let { texts.warpStatus(it) } ?: ""

/**
 * 唯一那条跃迁进度条右侧的标签（`充能 45%` / `跳出窗口 6.4 s`）；没有进度时 `null`。
 *
 * 为什么标签不放在 [WarpProgressReadout] 里：那是数值 + 类型，日志与界面
 * 可以各用各的语言渲染同一份读数。
 */
fun FlightTelemetry.warpProgressLabel(texts: ReadoutTexts): String? {
    val readout = warpProgressReadout ?: return null
    return when (readout.kind) {
        WarpProgressKind.CHARGE -> texts.chargeLabel((readout.fraction * 100f).toInt())
        WarpProgressKind.EXIT_WINDOW -> texts.exitWindowLabel(WarpTransit.formatSeconds(readout.secondsLeft ?: 0.0))
    }
}

/**
 * 抵达成员行：`b 岩石行星 · 0.42 AU · 288 K`。
 *
 * 一行只留"序号 + 类型 + 轨道 + 温度"四个量，理由见 [ArrivalBodyLine]。
 */
fun FlightTelemetry.arrivalMemberReadouts(texts: ReadoutTexts): List<String> =
    arrivalMemberLines.map { line ->
        String.format(
            Locale.US,
            "%c %s · %.2f AU · %.0f K",
            line.letter,
            texts.planetKindLabel(line.kind),
            line.orbitAu,
            line.equilibriumTemperatureK,
        )
    }

