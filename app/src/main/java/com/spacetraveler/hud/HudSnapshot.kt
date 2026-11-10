package com.spacetraveler.hud

import com.spacetraveler.flight.ThrottleTier
import com.spacetraveler.navigation.FlightTelemetry
import java.util.Locale

/**
 * 虚拟信息面板上的一行：一个两字标签 + 一段主读数 + 一段可选次读数。
 *
 * ## 为什么把"数值 → 文本"固化在这里
 *
 * 面板每 0.25 s 最多重画一次，而它同时被四处消费（贴图光栅化、注视命中、logcat 判读、单测）。
 * 如果各写一份格式化，排查"面板上写的是 3 行还是 4 行"时就会对不上。
 * 所以与 [`FlightTelemetry`] 一样：这里只产出**已经能直接画 / 直接打印的字符串**。
 *
 * @param label 左侧两字标签（`锁定` / `档位` / `天体` / `干扰` / `本系`）
 * @param value 主读数（第一优先级、最亮的字）
 * @param note 次读数（同一行右侧，亮度低一档）；`null` = 这一行没有次读数
 */
data class HudRow(
    val label: String,
    val value: String,
    val note: String? = null,
)

/**
 * 「本系行星」分区的一行（面板第 6 区，设计稿 §5.2）。
 *
 * 与基础读数行（[HudRow]）刻意分开：这一区的行**可以被注视锁定**，
 * 所以必须带上稳定的目标 id；而基础读数行是纯展示，不该混进可点判据里。
 *
 * @param id 目标的稳定标识（注视锁定用它；不要用下标 —— 换系统后下标会重排）
 * @param name 显示名（`岩石行星 I`）
 * @param detailText 已格式化的轨道文本（`轨道 0.42 AU`）
 * @param locked 是否是当前锁定目标（画 `●` 并提高亮度）
 */
data class HudPlanetRow(
    val id: String,
    val name: String,
    val detailText: String,
    val locked: Boolean,
)

/**
 * 面板内容的一份快照（不可变，可比较）。
 *
 * ## 结构与设计稿的对应关系
 *
 * 见 `docs/design/navigation-hud.md` §5.2：
 * 标题 + 层级副标题 + **恒 5 行基础读数**（① 目标 / ② 飞行 / ③ 天体 / ④ 干扰 / ⑤ 导航）
 * + 方位滑块 + **本系行星（0..3 行）**。
 *
 * 基础读数**永远 5 行**：缺数据写 `—`，不删行 —— 行数一变，面板的视觉节奏就会跳一下。
 * 行星区是例外：它按实际行星数出 0..3 行，因为"没有行星"写三行 `—` 反而更难读。
 *
 * @param title 标题栏（`导航 · NAV`）
 * @param subtitle 第二行小字：所在层级链（`星系团 / 星系 / 行星系 / 星体`，缺级写 `-`）
 * @param rows 五个基础分区的读数行（恒 5）
 * @param planetRows 本系行星（最多 [HudPanelSpec.MAX_PLANET_ROWS] 行；空 = 不在行星系内或没有行星）
 * @param azimuthDegrees 面板方位角（度）。滑块拇指位置与读数都由它算，**不进** `equals` 之外的判定
 * @param isAlert `true` = 正处在天体干扰范围内（面板主色转橙，见 [HudPanelSpec.ALERT_COLOR_ARGB]）
 */
data class HudSnapshot(
    val title: String,
    val subtitle: String,
    val rows: List<HudRow>,
    val planetRows: List<HudPlanetRow> = emptyList(),
    val azimuthDegrees: Float = HudPanelSpec.DEFAULT_AZIMUTH_DEGREES,
    val isAlert: Boolean,
) {

    /**
     * 一行式读数（logcat / 调试指令用）。
     *
     * 模拟器截图拿不到空间层（KB C20），所以"面板到底有没有内容、写的是什么"
     * 必须有一条**不依赖截图**的证据。这条就是它。
     */
    fun readout(): String =
        buildString {
            append(title)
            rows.forEach { row ->
                append(" | ")
                append(row.label)
                append("=")
                append(row.value)
                row.note?.let {
                    append("（")
                    append(it)
                    append("）")
                }
            }
            append(" | 方位=")
            append(String.format(Locale.US, "%+.0f°", azimuthDegrees))
            append(" | 行星=")
            if (planetRows.isEmpty()) {
                append("—")
            } else {
                append(planetRows.size)
                append("[")
                planetRows.forEachIndexed { index, planet ->
                    if (index > 0) append(" ")
                    if (planet.locked) append("*")
                    append(planet.name)
                }
                append("]")
            }
        }

    companion object {

        /** 标题：界面语言中文，后面跟一个英文缩写便于对照设计稿。 */
        const val TITLE = "导航 · NAV"

        /** 没有任何数据时的空快照（面板刚建出来、飞行会话还没起来）。 */
        val IDLE =
            HudSnapshot(
                title = TITLE,
                subtitle = "—",
                rows =
                    listOf(
                        HudRow("锁定", "未锁定目标"),
                        HudRow("档位", "—"),
                        HudRow("天体", "—"),
                        HudRow("干扰", "否", "—"),
                        HudRow("本系", "—"),
                    ),
                planetRows = emptyList(),
                azimuthDegrees = HudPanelSpec.DEFAULT_AZIMUTH_DEGREES,
                isAlert = false,
            )

        /**
         * 由飞行遥测 + 表面接触读数拼出一份面板快照。
         *
         * @param telemetry 驾驶 HUD 的遥测快照（已格式化）
         * @param extras 面板独有的读数（遥测里有不少是"平板驾驶页"专用，放不进面板）
         */
        fun of(telemetry: FlightTelemetry, extras: HudPanelExtras = HudPanelExtras()): HudSnapshot {
            // ① 目标：名称与类型来自遥测；距离 / 角距是它的 `warpDetail`（同一份实现，
            //    面板与驾驶页不会出现两种说法）
            val targetValue = telemetry.warpTargetName ?: "未锁定目标"
            val targetNote =
                if (telemetry.warpTargetName == null) {
                    "转动船头对准目标"
                } else {
                    telemetry.warpDetail
                }

            // ② 飞行：档位 + 速度。速度用 `speedReadout`（倒退时为负，负责人 2026-11-01 明确要求）
            val tierValue = "${hudTierLabel(telemetry.tier)} · ${telemetry.speedReadout}"
            val tierNote = telemetry.overdriveHoldReadout ?: telemetry.throttleReadout

            // ③ 天体：最近挡住视野的那颗。没有时写 `—`，不留空（空白会被读成"界面坏了"）
            val contactValue = extras.contactBodyLabel ?: "—"
            val contactNote =
                if (extras.contactBodyLabel == null) {
                    "视野内没有贴近的天体"
                } else {
                    buildString {
                        append("半角 ")
                        append(String.format(Locale.US, "%.1f°", extras.contactHalfAngleDegrees))
                        extras.contactAltitudeText?.let {
                            append(" · ")
                            append(it)
                        }
                    }
                }

            // ④ 干扰：只有两态；逃逸锥是"能不能升档"的唯一提示，必须写出来
            val interferenceValue = if (extras.interference) "是" else "否"
            val interferenceNote =
                when {
                    !extras.interference -> "可正常升档"
                    extras.escapeConeAligned -> "逃逸锥 已对准"
                    else -> "逃逸锥 未对准"
                }

            // ⑤ 导航：本系行星数 + 锁定行星的轨道。不在行星系时整行是 `—`
            val systemValue =
                extras.planetCount?.let { "$it 行星" } ?: if (extras.systemLabel != null) "无行星" else "—"
            val systemNote =
                extras.lockedOrbitText
                    ?: extras.systemLabel
                    ?: "不在行星系内"

            return HudSnapshot(
                title = TITLE,
                subtitle = extras.layerChain ?: telemetry.locationChain.readout,
                rows =
                    listOf(
                        HudRow("锁定", targetValue, targetNote),
                        HudRow("档位", tierValue, tierNote),
                        HudRow("天体", contactValue, contactNote),
                        HudRow("干扰", interferenceValue, interferenceNote),
                        HudRow("本系", systemValue, systemNote),
                    ),
                planetRows = extras.planetRows.take(HudPanelSpec.MAX_PLANET_ROWS),
                azimuthDegrees = extras.azimuthDegrees,
                isAlert = extras.interference,
            )
        }
    }
}

/**
 * 面板独有的读数：遥测快照里没有、但面板要显示的那些量。
 *
 * 这些值由组合根在**同一帧**里算好（表面接触、干扰、层级链、行星表、方位），
 * 面板只读不判 —— 任何"面板自己再判一次"的写法都会与飞行状态脱节。
 *
 * @param contactBodyLabel 最近挡住视野的天体名；`null` = 视野内没有贴近的天体
 * @param contactHalfAngleDegrees 该天体的物理半角（度，`asin(R/d)`）
 * @param contactAltitudeText 离表面距离的已格式化文本（`离面 0.03 AU` / `离地 120 m`）
 * @param interference `true` = 正处在天体干扰范围内（`FlightSession.surfaceInterference`）
 * @param escapeConeAligned `true` = 船头已背对天体（`FlightSession.escapeConeAligned`）
 * @param planetCount 所在行星系的行星数；`null` = 不在任何行星系旁
 * @param lockedOrbitText 已锁定行星的轨道半长轴文本（`轨道 0.42 AU`）；`null` = 没锁定行星
 * @param systemLabel 所在行星系的名字（没有行星时用来显示"无行星"而不是"—"）
 * @param layerChain 所在层级链的读数；`null` 时用遥测自带的那一份
 * @param planetRows 本系行星（已按"锁定优先、轨道由近到远"排好，最多 3 条）
 * @param azimuthDegrees 面板当前方位角（度），由方位滑块决定
 */
data class HudPanelExtras(
    val contactBodyLabel: String? = null,
    val contactHalfAngleDegrees: Float = 0f,
    val contactAltitudeText: String? = null,
    val interference: Boolean = false,
    val escapeConeAligned: Boolean = false,
    val planetCount: Int? = null,
    val lockedOrbitText: String? = null,
    val systemLabel: String? = null,
    val layerChain: String? = null,
    val planetRows: List<HudPlanetRow> = emptyList(),
    val azimuthDegrees: Float = HudPanelSpec.DEFAULT_AZIMUTH_DEGREES,
) {

    /**
     * 与另一个快照相比"值得重画面板"吗。
     *
     * 半角按 0.1° 量化后再比：物理半角每帧都在变第 4 位小数，
     * 逐位比较会让面板每 0.25 s 都重画一次（白白上传一张贴图）。
     * 方位按整度量化：拖滑块时画 thumb 需要跟手，但 1° 以内的抖动看不出来。
     */
    fun differsFrom(other: HudPanelExtras): Boolean =
        contactBodyLabel != other.contactBodyLabel ||
            quantizedHalfAngle() != other.quantizedHalfAngle() ||
            contactAltitudeText != other.contactAltitudeText ||
            interference != other.interference ||
            escapeConeAligned != other.escapeConeAligned ||
            planetCount != other.planetCount ||
            lockedOrbitText != other.lockedOrbitText ||
            systemLabel != other.systemLabel ||
            layerChain != other.layerChain ||
            planetRows != other.planetRows ||
            kotlin.math.round(azimuthDegrees) != kotlin.math.round(other.azimuthDegrees)

    private fun quantizedHalfAngle(): Int =
        kotlin.math.round(contactHalfAngleDegrees * HALF_ANGLE_QUANTIZATION_STEPS).toInt()
}

/** 半角量化步长：0.1°（2K 舷窗上远小于 1 px，肉眼看不出差别）。 */
private const val HALF_ANGLE_QUANTIZATION_STEPS = 10f

/**
 * 面板上"干扰 / 逃逸锥"两态的紧凑表示（日志与单测用）。
 *
 * @param interference 是否在干扰范围内
 * @param escapeConeAligned 是否背对天体
 */
fun hudGateReadout(interference: Boolean, escapeConeAligned: Boolean): String =
    when {
        !interference -> "干扰=否"
        escapeConeAligned -> "干扰=是 逃逸锥=已对准"
        else -> "干扰=是 逃逸锥=未对准"
    }

/**
 * 档位的短标签（面板宽度只有 22°，`行星系跃迁` 这种长名会把整行挤掉）。
 *
 * @param tier 当前档位
 */
fun hudTierLabel(tier: ThrottleTier): String =
    when (tier) {
        ThrottleTier.SUBLIGHT -> "亚光速"
        ThrottleTier.SUPERCRUISE -> "超巡"
        ThrottleTier.JUMP_SYSTEM -> "行星系跃迁"
        ThrottleTier.JUMP_GALAXY -> "星系跃迁"
        ThrottleTier.JUMP_CLUSTER -> "团跃迁"
    }
