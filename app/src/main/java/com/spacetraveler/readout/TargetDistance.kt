package com.spacetraveler.readout

import com.spacetraveler.flight.formatLightYearDistance
import com.spacetraveler.universe.LIGHT_YEARS_PER_AU
import com.spacetraveler.universe.WarpTarget

/**
 * 一个目标在 HUD / 驾驶台上那一格"距离"的**结构化读数**。
 *
 * ## 为什么不是一段字符串
 *
 * 同一个距离在中文与英文界面上的词与单位不同（`观测 0.12 AU` / `Observed 0.12 AU`），
 * 而"它是观测距离还是轨道半径"这件事**与语言无关**。把结构留在这里、把措辞交给
 * `readout.ReadoutTexts`，才能在不改领域代码的前提下换界面语言
 * （见 `docs/changes/2026-11-23-readout-localization.md`）。
 *
 * ## 星体两个层级为什么用不同的词
 *
 * - **行星 / 卫星**：显示的是它自己的**轨道半径**（到母天体的距离），不是"到飞船的距离"。
 *   系统内没有真实轨道相位与飞船位置（见 `SystemSkyLayout` 的类注释），
 *   把半长轴写成"距离"就是在编一个假数，所以单独一档 [Orbit]。
 * - **行星系中心天体**（恒星 / 黑洞 / 中子星）：显示的是飞船到它的距离，
 *   跃迁落点有真实值（0.05–0.3 AU，见 `WarpLanding.landingDistanceAu`），所以是 [Observed]。
 */
sealed interface TargetDistance {

    /** 观测距离（AU，飞船到中心天体）。 */
    data class Observed(val au: Double) : TargetDistance

    /** 轨道半径（AU，天体到母天体中心；距离大于 [SMALL_ORBIT_AU]）。 */
    data class Orbit(val au: Double) : TargetDistance

    /** 卫星轨道半径（千 km）：0.00257 AU 写成 `0.00 AU` 会被读成零，所以换单位。 */
    data class MoonOrbit(val thousandsOfKilometers: Double) : TargetDistance

    /** 结构目标（星系团 / 星系 / 行星系）的星表距离（光年）。 */
    data class LightYears(val lightYears: Double) : TargetDistance
}

/**
 * 从锁定目标推出距离读数。
 *
 * @param target 已锁定的目标（结构目标 / 星体）
 * @return 结构化距离；格式化交给 `readout.ReadoutTexts.targetDistance`
 */
fun targetDistanceOf(target: WarpTarget): TargetDistance =
    when {
        target.kind.isSystemCenter -> TargetDistance.Observed(target.distanceLightYears / LIGHT_YEARS_PER_AU)
        target.orbitalRadiusAu != null -> orbitDistanceOf(target.orbitalRadiusAu)
        else -> TargetDistance.LightYears(target.distanceLightYears)
    }

/**
 * 轨道半径 → 距离读数。
 *
 * 判据用 0.01 AU 而不是按类型：将来若给某颗矮行星加一颗很远的大卫星
 * （0.02 AU），AU 读数仍然可用，不必改代码。
 *
 * @param orbitRadiusAu 轨道半径（AU，到母天体中心）
 */
fun orbitDistanceOf(orbitRadiusAu: Double): TargetDistance =
    if (orbitRadiusAu >= SMALL_ORBIT_AU) {
        TargetDistance.Orbit(orbitRadiusAu)
    } else {
        TargetDistance.MoonOrbit(orbitRadiusAu * KM_PER_AU / 1_000.0)
    }

/** 轨道半径小于这个值（AU）就改用"千 km"读数。0.01 AU ≈ 150 万 km。 */
private const val SMALL_ORBIT_AU = 0.01

/**
 * 1 AU 的公里数，只用于显示换算。
 *
 * 别名到 [com.spacetraveler.math.AstronomicalUnit.KM_PER_AU]：这里曾自己写一份 `149_597_870.7`，
 * 与真值恰好相同，但"两处各写一次"就是下一次漂移的入口（缺口 #33）。
 */
private const val KM_PER_AU = com.spacetraveler.math.AstronomicalUnit.KM_PER_AU

/**
 * 目标距离的**中文**读数（日志、HUD、导航列表沿用旧口径）。
 *
 * 为什么不返回 [TargetDistance] 让调用方各自格式化：这些调用方（日志、导航列表、
 * HUD 的 extras）都是中文口径，再让它们各拿一份 `ReadoutTexts` 只会把文案依赖散开。
 * 需要英文的界面走 `ReadoutTexts.English.targetDistance(...)`。
 *
 * @param target 已锁定的目标（结构目标 / 星体）
 * @return 形如 `1.5 亿 ly` / `轨道 0.42 AU` / `观测 0.12 AU` / `绕母行星 384 千 km`
 */
fun targetDistanceTextOf(target: WarpTarget): String =
    ReadoutTexts.Chinese.targetDistance(targetDistanceOf(target))

/**
 * 轨道半径的中文读数：普通行星给 `轨道 0.42 AU`，卫星给 `绕母行星 384 千 km`。
 *
 * @param orbitRadiusAu 轨道半径（AU，到母天体中心）
 */
fun orbitRadiusTextOf(orbitRadiusAu: Double): String =
    ReadoutTexts.Chinese.targetDistance(orbitDistanceOf(orbitRadiusAu))

/**
 * 光年距离的中文文本：`1.2 千 ly` / `3.4 百万 ly` / `1.1 亿 ly`。
 *
 * 只做转调：量级词规则仍只有 [`formatLightYearDistance`] 一份。
 *
 * @param lightYears 距离（光年），负值按 0 处理
 */
fun formatWarpDistance(lightYears: Double): String =
    ReadoutTexts.Chinese.lightYearDistance(lightYears)
