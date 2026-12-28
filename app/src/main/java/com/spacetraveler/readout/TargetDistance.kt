package com.spacetraveler.readout

import com.spacetraveler.flight.formatLightYearDistance
import com.spacetraveler.universe.LIGHT_YEARS_PER_AU
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.math.AstronomicalUnit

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
 *   用 [Orbit] 或 [MoonOrbit] 标记轨道归属，数值大小只影响显示单位。
 * - **行星系中心天体**（恒星、黑洞、中子星）用 [Observed] 标明飞船到球心的观测距离。
 */
sealed interface TargetDistance {

    /** 观测距离（AU，飞船到中心天体）。 */
    data class Observed(val au: Double) : TargetDistance

    /** 行星轨道半径（AU）。 */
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
        target.orbitalRadiusAu != null -> orbitDistanceOf(target.orbitalRadiusAu, target.kind)
        else -> TargetDistance.LightYears(target.distanceLightYears)
    }

/** 近轨行星和远轨卫星都存在，轨道半径不能决定天体类型。 */
fun orbitDistanceOf(orbitRadiusAu: Double, kind: WarpTargetKind): TargetDistance =
    if (kind == WarpTargetKind.MOON) {
        TargetDistance.MoonOrbit(orbitRadiusAu * AstronomicalUnit.KM_PER_AU / 1_000.0)
    } else {
        TargetDistance.Orbit(orbitRadiusAu)
    }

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
fun orbitRadiusTextOf(orbitRadiusAu: Double, kind: WarpTargetKind = WarpTargetKind.PLANET): String =
    ReadoutTexts.Chinese.targetDistance(orbitDistanceOf(orbitRadiusAu, kind))

/**
 * 光年距离的中文文本：`1.2 千 ly` / `3.4 百万 ly` / `1.1 亿 ly`。
 *
 * 只做转调：量级词规则仍只有 [`formatLightYearDistance`] 一份。
 *
 * @param lightYears 距离（光年），负值按 0 处理
 */
fun formatWarpDistance(lightYears: Double): String =
    ReadoutTexts.Chinese.lightYearDistance(lightYears)
