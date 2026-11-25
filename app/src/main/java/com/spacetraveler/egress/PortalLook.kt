package com.spacetraveler.egress

import kotlin.math.PI
import kotlin.math.sin

/** 圆盘上那圈「纹路 / 边线」的颜色档（只有三档，不做任意取色：这是状态提示，不是美术调色盘）。 */
enum class PortalAccent {
    /** 白瓷：默认 / 可出舱。 */
    WHITE,

    /** 金色纹路：人已站在门里（`ARMED`）。 */
    GOLD,

    /** 琥珀：已降落但落点站不住（`BLOCKED_TERRAIN`），按下去会被拒绝。 */
    AMBER,
}

/**
 * 传送门在某一帧的**外观读数**（纯数据，零 SDK）。
 *
 * ## 为什么把"画成什么样"从可用性里分出来
 *
 * `EgressAvailability` 回答"能不能出舱"，是**规则**；同一档规则在"灰环 / 发光 / 更亮"
 * 三档外观上怎么落地是**表现**。混在一起之后，改一次脉动幅度就要动领域枚举，
 * 而且 JVM 单测没法验"灰环到底暗到什么程度"。
 *
 * 这里只给强度（0…1 的相对量），具体颜色 / 材质由适配层换算 —— 换渲染路径时这里不用改。
 *
 * @param visible 是否画出来（`UNAVAILABLE` 时为 false）
 * @param borderStrength 外圈白瓷边框的亮度（0…1）
 * @param accentStrength 金色纹路的亮度（0…1）
 * @param discStrength 内盘加法发光的强度（0…1；0 表示"不发光"，不是"不画"）
 * @param pulseAmplitude 内盘脉动的相对幅度（0…1）；0 = 不脉动
 * @param pulsePeriodSeconds 脉动周期（秒）；只有 `pulseAmplitude > 0` 时有意义
 * @param accent 纹路色调
 */
data class PortalLook(
    val visible: Boolean,
    val borderStrength: Float,
    val accentStrength: Float,
    val discStrength: Float,
    val pulseAmplitude: Float,
    val pulsePeriodSeconds: Float,
    val accent: PortalAccent,
)

/**
 * 可用性 → 外观（`design/egress.md` §3.4 的表，逐行对应）。
 *
 * | 可用性 | 表现 |
 * | --- | --- |
 * | `NOT_DOCKED` | 灰环、内盘不发光 |
 * | `READY_TO_EGRESS` | 内盘发光、缓慢脉动 |
 * | `ARMED` | 内盘更亮 + 边框亮一圈（金色纹路） |
 * | `BLOCKED_TERRAIN` | 正常发光，但纹路转琥珀（提示"按下去会被拒"） |
 * | `UNAVAILABLE` | 不画 |
 */
object PortalLooks {

    /** 灰环亮度：能看到"这里有个门"，但一眼就知道没通电。 */
    private const val GREY_BORDER_STRENGTH = 0.35f

    /** 灰环纹路：几乎不亮（不发光的内盘更暗，见 [NOT_DOCKED_DISC_STRENGTH]）。 */
    private const val GREY_ACCENT_STRENGTH = 0.12f

    /**
     * 未降落时内盘残留的强度。
     *
     * 取 0.02 而不是 0：完全为 0 时加法混合的实体仍是"黑片"，在暗房间里会看到一圈比地板更黑的洞；
     * 留一点让它读成"玻璃盖着"。
     */
    private const val NOT_DOCKED_DISC_STRENGTH = 0.02f

    /** 可出舱的内盘强度：亮到在暗地表 / 暗房间里能当指示灯，又不至于刺眼（加法混合下 0.35 已经很亮）。 */
    private const val READY_DISC_STRENGTH = 0.35f

    /** 站进门里再亮一档：与"人还没进去"要有可分辨的差别（0.35 → 0.55）。 */
    private const val ARMED_DISC_STRENGTH = 0.55f

    /** READY 的脉动幅度：±18%（0.29…0.41），4 s 一个来回，肉眼是"呼吸"不是"闪"。 */
    private const val READY_PULSE_AMPLITUDE = 0.18f

    /** ARMED 的脉动幅度：更明显一点（±28%），提示"现在按就出去了"。 */
    private const val ARMED_PULSE_AMPLITUDE = 0.28f

    /**
     * 脉动周期（秒）。
     *
     * 4 s：比呼吸略慢。2 s 以下在余光里会像故障灯，8 s 以上又看不出在动。
     */
    private const val PULSE_PERIOD_SECONDS = 4.0f

    /** 可用性 → 外观。 */
    fun of(availability: EgressAvailability): PortalLook =
        when (availability) {
            EgressAvailability.UNAVAILABLE ->
                PortalLook(
                    visible = false,
                    borderStrength = 0f,
                    accentStrength = 0f,
                    discStrength = 0f,
                    pulseAmplitude = 0f,
                    pulsePeriodSeconds = PULSE_PERIOD_SECONDS,
                    accent = PortalAccent.WHITE,
                )
            EgressAvailability.NOT_DOCKED ->
                PortalLook(
                    visible = true,
                    borderStrength = GREY_BORDER_STRENGTH,
                    accentStrength = GREY_ACCENT_STRENGTH,
                    discStrength = NOT_DOCKED_DISC_STRENGTH,
                    pulseAmplitude = 0f,
                    pulsePeriodSeconds = PULSE_PERIOD_SECONDS,
                    accent = PortalAccent.WHITE,
                )
            EgressAvailability.READY_TO_EGRESS ->
                PortalLook(
                    visible = true,
                    borderStrength = 1f,
                    accentStrength = 0.55f,
                    discStrength = READY_DISC_STRENGTH,
                    pulseAmplitude = READY_PULSE_AMPLITUDE,
                    pulsePeriodSeconds = PULSE_PERIOD_SECONDS,
                    accent = PortalAccent.WHITE,
                )
            EgressAvailability.ARMED ->
                PortalLook(
                    visible = true,
                    borderStrength = 1f,
                    accentStrength = 1f,
                    discStrength = ARMED_DISC_STRENGTH,
                    pulseAmplitude = ARMED_PULSE_AMPLITUDE,
                    pulsePeriodSeconds = PULSE_PERIOD_SECONDS,
                    accent = PortalAccent.GOLD,
                )
            EgressAvailability.BLOCKED_TERRAIN ->
                PortalLook(
                    visible = true,
                    borderStrength = 1f,
                    accentStrength = 0.9f,
                    discStrength = READY_DISC_STRENGTH,
                    pulseAmplitude = READY_PULSE_AMPLITUDE,
                    pulsePeriodSeconds = PULSE_PERIOD_SECONDS,
                    accent = PortalAccent.AMBER,
                )
        }

    /**
     * 内盘在这一刻的**乘法系数**（1.0 = 基准强度）。
     *
     * 返回乘数而不是绝对值：调用方拿 `look.discStrength * 本函数` 就是该写进材质的强度，
     * 这样"基准强度"只有 [PortalLook.discStrength] 一处口径。
     *
     * @param elapsedSeconds 从摆放（或从进场景）算起的秒数
     */
    fun pulseFactor(look: PortalLook, elapsedSeconds: Double): Float {
        if (look.pulseAmplitude <= 0f || look.pulsePeriodSeconds <= 0f) return 1f
        if (!elapsedSeconds.isFinite()) return 1f
        val phase = 2.0 * PI * elapsedSeconds / look.pulsePeriodSeconds
        val wave = sin(phase).toFloat() // −1…1
        return 1f + look.pulseAmplitude * wave
    }
}
