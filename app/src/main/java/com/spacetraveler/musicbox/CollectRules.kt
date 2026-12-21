package com.spacetraveler.musicbox

import kotlin.math.max

/**
 * 「可收藏」判据（`docs/design/celestial-music-box.md` §3.1）—— 全项目**唯一**的一处定义。
 *
 * ```text
 * 可收藏 ⇔ 离地高度 ≤ max(20 × 天体半径, 0.0005 AU)
 * ```
 *
 * ## 为什么必须收成一个纯函数
 *
 * 这条判据有三个消费者（宿主每帧挑「附近天体」、平板横幅决定显不显示、调试读数），
 * 而它同时写在设计文档与验收清单里。任何一处把它抄成字面量，改一次就要全项目搜一遍；
 * 更糟的是"两边阈值差一层"这类缺陷（飞到边界上能收 / 差 1 m 就不能收）只有贴到边界
 * 才会暴露，平时完全看不见。
 *
 * 两个系数的量级依据（设计原文）：
 * - **20 R**：远带 T1 球面代理在这个距离内还能看清天体轮廓，再远"收藏"就没有画面依据；
 * - **0.0005 AU（≈ 7.5 万 km）**：给小天体兜底 —— 半径越小 `20 R` 越苛刻
 *   （月球的 `20 R` ≈ 3.5 万 km 已经比兜底还近，这一档主要是给更小的天体）。
 *
 * 档位：判据本身是纯 JVM 判定；它参与的画面流程在模拟器上验证过（见任务表 O1）。
 */
object CollectRules {

    /** 按档案类别判定，和显示名、半径、是否已经放上轨道无关。 */
    fun canMakeRecord(bodyClass: String): Boolean =
        bodyClass != "NEUTRON_STAR" && bodyClass != "BLACK_HOLE"


    /** 可收藏距离的天体半径倍数（设计 §3.1 的 `20 R`）。 */
    const val RADIUS_MULTIPLE: Double = 20.0

    /** 可收藏距离的绝对下限（AU）：给小天体兜底（设计 §3.1 的 `0.0005 AU`）。 */
    const val MIN_ALTITUDE_AU: Double = 0.0005

    /**
     * 这颗天体「附近」的最远离地高度。
     *
     * @param radiusAu 天体**最低带**半径（AU，与 `PlanetLanding.surfaceRadiusAuOf` 同源：
     *   气巨取云顶、岩质取固体半径 —— 用平均半径会让"贴着云顶"与"贴着地面"差一个阈值）
     * @return 可收藏判据里的上限（AU）
     */
    fun maxAltitudeAu(radiusAu: Double): Double = max(RADIUS_MULTIPLE * radiusAu, MIN_ALTITUDE_AU)

    /**
     * 当前高度能不能收藏。
     *
     * `altitudeAu` 允许为负：穿进地形时玩家显然"就在附近"，这种情况只会在调试摆位里出现，
     * 判成不可收藏反而会让调试通道给出"太远"的假结论。
     * `NaN` / `±∞` / 半径非法一律判**不可**收藏 —— 把"读数没算出来"当成"就在手边"，
     * 会在世界还没装载的那几帧里造出一颗不存在的天体。
     *
     * @param altitudeAu 离地高度（AU，`|船位 − 天体中心| − 天体半径`）
     * @param radiusAu 天体最低带半径（AU）
     * @return `true` = 可以收藏
     */
    fun isCollectable(altitudeAu: Double, radiusAu: Double): Boolean {
        if (!radiusAu.isFinite() || radiusAu <= 0.0) return false
        if (!altitudeAu.isFinite()) return false
        return altitudeAu <= maxAltitudeAu(radiusAu)
    }
}
