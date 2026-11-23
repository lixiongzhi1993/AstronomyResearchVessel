package com.spacetraveler.landing

/**
 * 驾驶台上**降落那一块**的读数（只装数值与判定，措辞在 `readout.ReadoutTexts`）。
 *
 * ## 为什么先算成一次快照
 *
 * 与 `FlightTelemetry` 同一条理由：HUD 每秒刷新约 10 次，界面里每次格式化浮点数
 * 会产生大量短命字符串；而这块内容绝大多数时间不变（船停着的时候读数完全一致），
 * 先固化可以让 Compose 直接跳过重组。
 *
 * ## 措辞别在这里拼
 *
 * 「降落 / 起飞 / 降落中…」与三句"为什么不能降"（太高 / 太陡 / 太崎岖）
 * 都由 `readout.ReadoutTexts` 按界面语言渲染；本类只回答"是哪种状态、
 * 数值多少"。判定只有一份，措辞有两份（中 / 英）。
 *
 * @param verdict 判定结果（见 [LandingSite.Verdict]）
 * @param altitudeM 船正下方离地高度（米）
 * @param slopeDegrees 足迹整体倾角（度）；[LandingSite.Verdict.TOO_HIGH] 时为 NaN
 * @param roughnessM 平整度残差（米）；同上
 * @param bodyName 下方天体名
 * @param descending 是否正在自动下降（已按下"降落"，含摆平 / 扫描 / 下降 / 停靠）
 * @param docked 是否已停在 5 m 地表停靠（输入全锁，按钮换成"起飞"）
 * @param takingOff 是否正在起飞爬升（5 m → 100 m；按钮显示"起飞中…"，不可点）
 */
data class LandingReadout(
    val verdict: LandingSite.Verdict,
    val altitudeM: Double,
    val slopeDegrees: Double,
    val roughnessM: Double,
    val bodyName: String,
    val descending: Boolean = false,
    val docked: Boolean = false,
    val takingOff: Boolean = false,
) {

    /** "降落"按钮是否可点：地形达标、还没在下降、也没停靠。 */
    val canRequest: Boolean
        get() = verdict == LandingSite.Verdict.READY && !descending && !docked

    /** "起飞"按钮是否可点：只有地表停靠时才亮 —— 这是解锁停靠的唯一入口。 */
    val canTakeoff: Boolean
        get() = docked && !takingOff

    /** 是否该画全息盘：有地形且已进入 200 m（停靠时保留，玩家还看得见落点）。 */
    val showsDisk: Boolean
        get() = verdict != LandingSite.Verdict.NO_TERRAIN && verdict != LandingSite.Verdict.TOO_HIGH
}
