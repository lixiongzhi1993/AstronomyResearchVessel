package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.centerDesignationOf
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2

/**
 * 一个天体"在行星系里的位置是否落在它自己的轨道上"的**体检读数**（纯数据）。
 *
 * ## 为什么要这么一个探针（2026-11-26）
 *
 * 窗外那颗行星 / 卫星 / 伴星的位置由 [SystemSkyFromCruise] 的确定性方位角算出，
 * 轨道线由 `SystemOrbitRings` 按**同一个半长轴**画。二者是两段独立代码，
 * 一旦哪天改了其中一边（换方位角来源、给卫星加倾角、把位置改成 Float 投影），
 * 症状会是"轨道线从行星旁边空过去"—— 只看画面很难说是线错了还是点错了。
 *
 * 本探针把**画面用的那一份位置**取出来，与**轨道定义给出的半径**当场对账：
 * `|position|` 必须等于轨道半径、且必须落在黄道面（`y = 0`）上。
 * 对不上就打印残差（AU / 米），不需要截图猜。
 *
 * ## 坐标与单位
 *
 * - 系内局部坐标：原点 = 主星中心，单位 **AU**，黄道面 = `y = 0`
 * - 方位角：从局部 `+X` 量向 `+Z`，单位**度**，范围 `[0, 360)`
 *
 * ## 多星系统为什么要跳过判定
 *
 * 质量相近的双星 / 多星系统里，两个成员都绕**质心**转，而本项目的系内坐标把原点钉在
 * "主星中心"、行星轨道半径也按 `semiMajorAxisAu` 记（`PlanetarySystem` 的已知近似）。
 * 在这种系统里要求"位置严格落在以主星为圆心的圆上"是对的（代码就是那么算的），
 * 但把残差当成**几何错误**去追就不对了 —— 它只是"没按质心摆"的既定近似。
 * 负责人 2026-11-26 明确：这种系统**可以不画轨道**，本探针也就只报 `ORBIT_SKIPPED`。
 */
data class BodyOrbitProbe(
    /** 天体身份键（与 `WarpTarget.id` 同规则：中心天体是恒星级代号，其余是 `Planet.name` 等）。 */
    val bodyId: String,
    /** 显示名（窗外那一帧的 `SkyBody.label`；与 [bodyId] 不一定是同一个串）。 */
    val label: String,
    /** 类型的中文标签（恒星 / 岩石行星 / 卫星 / 中子星…）。 */
    val kindLabel: String,
    /** 系内局部位置（AU，双精度；原点 = 主星中心，黄道面 `y = 0`）。 */
    val positionAu: DoubleVec3,
    /** 到原点的距离（AU）。 */
    val radiusAu: Double,
    /** 轨道定义给出的半径（AU）：行星 = 半长轴，卫星 = 绕母行星的轨道半径，伴星 = 半长轴。 */
    val orbitRadiusAu: Double,
    /** `实际半径 − 轨道半径`（AU）。落在轨道上时应为 0（浮点量级）；卫星按相对母行星算。 */
    val radialResidualAu: Double,
    /** 出黄道面的偏移（AU，= `|position.y|`）。本项目的系内轨道全在黄道面内。 */
    val planeOffsetAu: Double,
    /** 方位角（度，从局部 `+X` 量向 `+Z`）。 */
    val azimuthDegrees: Double,
    /** 船到该天体的距离（AU）；调用方没给船位时为 `null`。 */
    val shipDistanceAu: Double?,
    /** 判定结果。 */
    val verdict: BodyOrbitVerdict,
    /** 判定说明（人读；跳过判定时必须说明为什么）。 */
    val note: String?,
) {

    /** 一行给人看 / 日志用的读数（ASCII 键名，便于 `adb logcat | findstr NAV-ORBIT` 检索）。 */
    fun readout(): String {
        val position = String.format(
            Locale.US,
            "(%.6f, %.6f, %.6f)",
            positionAu.x,
            positionAu.y,
            positionAu.z,
        )
        val ship =
            shipDistanceAu?.let { String.format(Locale.US, " 船距=%.6f AU", it) } ?: ""
        val noteText = note?.let { " | $it" } ?: ""
        return String.format(
            Locale.US,
            "NAV-ORBIT: %s(%s) 位置AU=%s r=%.6f 轨道a=%.6f 残差=%.6f AU(%.1f m) " +
                "黄纬偏移=%.1f m 方位=%.3f°%s → %s%s",
            label,
            kindLabel,
            position,
            radiusAu,
            orbitRadiusAu,
            radialResidualAu,
            radialResidualAu * SystemBodyOrbitProbe.METERS_PER_AU,
            planeOffsetAu * SystemBodyOrbitProbe.METERS_PER_AU,
            azimuthDegrees,
            ship,
            verdict.label,
            noteText,
        )
    }
}

/** 轨道体检的三种结论。 */
enum class BodyOrbitVerdict(val label: String) {

    /** 位置与轨道定义一致（残差在 [SystemBodyOrbitProbe.ORBIT_TOLERANCE_AU] 以内）。 */
    ON_ORBIT("在轨道上"),

    /** 位置与轨道定义对不上 —— 这是缺陷，读数里有残差。 */
    OFF_ORBIT("▲偏离轨道"),

    /** 本版不判定（质量相近的多星系统 / 中心天体自身没有轨道）。 */
    ORBIT_SKIPPED("跳过判定"),
    ;

    /** 是否是"需要处理"的结论（只有偏离轨道算）。 */
    val isFailure: Boolean get() = this == OFF_ORBIT
}

/**
 * 系内天体位置的**轨道对账**（纯函数，可 JVM 单测）。
 *
 * 位置一律取自 [SystemSkyFromCruise]（= 窗外真正画出来的那一份），
 * 轨道半径取自 [PlanetarySystem] 的字段（= 轨道线真正画的那一份），
 * 中间不重新推一遍方位角 —— 重推就是在验自己。
 */
object SystemBodyOrbitProbe {

    /**
     * 残差容差（AU）。
     *
     * `1e-9 AU ≈ 150 m`：位置与轨道半径都由同一批 `Double` 乘除得到，理论残差是 0；
     * 这个容差只用来吸收表示误差，不放过任何真实错位（"线摆错一棵树"级别的缺陷都在 1e-3 AU 以上）。
     */
    const val ORBIT_TOLERANCE_AU = 1e-9

    /** 1 AU = 多少米（IAU 2012：149 597 870 700 m）。只用于把残差换算成人能读的米。 */
    const val METERS_PER_AU = 149_597_870_700.0

    /**
     * 伴星质量 / 主星质量 **达到这个比值**就算"质量近似"，轨道判定跳过。
     *
     * 0.25（1:4）：开普勒二体里伴星质量占 1/4 时主星绕质心的位移可达系统尺度的 20%，
     * "以主星为圆心"就不再是可用近似；1:10 以下（白矮星伴红矮星这类常见组合）仍按单星处理。
     */
    const val COMPARABLE_MASS_RATIO = 0.25

    /**
     * 这个行星系是不是"质量近似"的多星系统（双星 / 三星…）。
     *
     * 判据：存在一颗伴星，其质量 ≥ 主星质量 × [COMPARABLE_MASS_RATIO]。
     * 中子星 / 白矮星伴星与低质量主星正好落在这个区间里；而"红矮星 + 0.05 M☉ 褐矮星"
     * 这类明显的主从系统仍按单星处理。
     *
     * @param system 行星系
     * @return 质量相近的伴星存在时为 `true`
     */
    fun isComparableMassMultipleStar(system: PlanetarySystem): Boolean {
        val centerMass = system.centerMassSolar
        if (!(centerMass > 0.0) || system.companions.isEmpty()) return false
        return system.companions.any { companion ->
            companion.massSolar >= centerMass * COMPARABLE_MASS_RATIO
        }
    }

    /**
     * 对账一个天体。
     *
     * @param system 行星系
     * @param bodyId 天体身份键（与 `WarpTarget.id` 同规则）。认不出时返回 `null`
     * @param shipPositionAu 船在系内局部坐标的位置（AU，双精度）；`null` = 不报船距
     * @return 体检读数；[system] 里没有这个 id 时为 `null`
     */
    fun probeOf(
        system: PlanetarySystem,
        bodyId: String,
        shipPositionAu: DoubleVec3? = null,
    ): BodyOrbitProbe? {
        val multipleStar = isComparableMassMultipleStar(system)
        val note = multipleStarNote(multipleStar)

        if (bodyId == centerDesignationOf(system.id)) {
            return reading(
                bodyId = bodyId,
                label = system.centerKind.label,
                kindLabel = system.centerKind.label,
                position = DoubleVec3.ZERO,
                orbitRadiusAu = 0.0,
                residualAu = 0.0,
                shipPositionAu = shipPositionAu,
                verdict = BodyOrbitVerdict.ORBIT_SKIPPED,
                note = "中心天体（系内坐标原点，无轨道）",
            )
        }

        val planetCenters = SystemSkyFromCruise.planetCentersLocalAuDouble(system)
        system.planets.forEachIndexed { index, planet ->
            if (planet.name != bodyId) return@forEachIndexed
            val position = planetCenters.getOrNull(index) ?: return@forEachIndexed
            val residualAu = position.length() - planet.semiMajorAxisAu
            return reading(
                bodyId = bodyId,
                label = planet.name,
                kindLabel = planet.kind.label,
                position = position,
                orbitRadiusAu = planet.semiMajorAxisAu,
                residualAu = residualAu,
                shipPositionAu = shipPositionAu,
                verdict = verdictOf(multipleStar, residualAu, abs(position.y)),
                note = note,
            )
        }

        SystemSkyFromCruise.moonsWithCentersLocalAu(system).forEach { (moon, center) ->
            if (moon.name != bodyId) return@forEach
            val parentIndex = system.planets.indexOfFirst { it.name == moon.parentName }
            val parent = planetCenters.getOrNull(parentIndex)
            // 卫星的"轨道半径"从**母行星**量起：残差必须按相对母行星的偏移算，
            // 不能拿 |position|（那是到主星的距离，含母行星的半长轴）
            val residualAu =
                if (parent == null) {
                    Double.NaN
                } else {
                    (center - parent).length() - moon.orbitRadiusAu
                }
            return reading(
                bodyId = bodyId,
                label = moon.name,
                kindLabel = MOON_KIND_LABEL,
                position = center,
                orbitRadiusAu = moon.orbitRadiusAu,
                residualAu = residualAu,
                shipPositionAu = shipPositionAu,
                verdict = verdictOf(multipleStar, residualAu, abs(center.y)),
                note = note,
            )
        }

        SystemSkyFromCruise.companionCentersLocalAuDouble(system).forEachIndexed { index, center ->
            val companion = system.companions.getOrNull(index) ?: return@forEachIndexed
            if (companion.name != bodyId) return@forEachIndexed
            val residualAu = center.length() - companion.semiMajorAxisAu
            return reading(
                bodyId = bodyId,
                label = companion.name,
                kindLabel = companion.kind.label,
                position = center,
                orbitRadiusAu = companion.semiMajorAxisAu,
                residualAu = residualAu,
                shipPositionAu = shipPositionAu,
                verdict = verdictOf(multipleStar, residualAu, abs(center.y)),
                note = note,
            )
        }
        return null
    }

    /**
     * 按残差判定结论。
     *
     * @param multipleStar 是否多星系统（是 ⇒ 一律 [BodyOrbitVerdict.ORBIT_SKIPPED]）
     * @param residualAu 径向残差（AU）
     * @param planeOffsetAu 出黄道面的偏移（AU）
     * @return 结论；残差是 NaN（例如卫星找不到母行星）时判 `OFF_ORBIT`，让缺陷可见
     */
    internal fun verdictOf(
        multipleStar: Boolean,
        residualAu: Double,
        planeOffsetAu: Double,
    ): BodyOrbitVerdict {
        if (multipleStar) return BodyOrbitVerdict.ORBIT_SKIPPED
        if (!residualAu.isFinite() || !planeOffsetAu.isFinite()) return BodyOrbitVerdict.OFF_ORBIT
        return if (abs(residualAu) <= ORBIT_TOLERANCE_AU && planeOffsetAu <= ORBIT_TOLERANCE_AU) {
            BodyOrbitVerdict.ON_ORBIT
        } else {
            BodyOrbitVerdict.OFF_ORBIT
        }
    }

    /** 多星系统的说明文字（不是多星时为 `null`）。 */
    private fun multipleStarNote(multipleStar: Boolean): String? =
        if (!multipleStar) {
            null
        } else {
            String.format(
                Locale.US,
                "多星系统（伴星/主星质量比 ≥ %.2f），轨道以质心为中心，本版不画也不判定",
                COMPARABLE_MASS_RATIO,
            )
        }

    /**
     * 组装一条读数（半径 / 方位 / 船距都在这里算，避免调用方各算一遍）。
     *
     * @param residualAu 调用方已经算好的径向残差（AU）；判定与读数共用同一个值，
     *   避免"判定按相对母行星、读数按到主星"这种两套口径
     */
    private fun reading(
        bodyId: String,
        label: String,
        kindLabel: String,
        position: DoubleVec3,
        orbitRadiusAu: Double,
        residualAu: Double,
        shipPositionAu: DoubleVec3?,
        verdict: BodyOrbitVerdict,
        note: String?,
    ): BodyOrbitProbe {
        val radiusAu = position.length()
        val azimuth =
            Math.toDegrees(atan2(position.z, position.x)).let { if (it < 0.0) it + 360.0 else it }
        val shipDistance = shipPositionAu?.let { ship -> (position - ship).length() }
        return BodyOrbitProbe(
            bodyId = bodyId,
            label = label,
            kindLabel = kindLabel,
            positionAu = position,
            radiusAu = radiusAu,
            orbitRadiusAu = orbitRadiusAu,
            radialResidualAu = residualAu,
            planeOffsetAu = abs(position.y),
            azimuthDegrees = azimuth,
            shipDistanceAu = shipDistance,
            verdict = verdict,
            note = note,
        )
    }

    /** 卫星在读数里的类型标签（`Moon` 没有 `label` 字段）。 */
    private const val MOON_KIND_LABEL = "卫星"
}
