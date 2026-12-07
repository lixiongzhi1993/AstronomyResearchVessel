package com.spacetraveler.atmosphere

import com.spacetraveler.planet.PlanetSurfaceKind
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * 气巨 / 冰巨的**深度轴**：以「流体层顶」为 0 m、向上为正的高程轴（米）。
 *
 * ## 它现在只回答一件事
 *
 * "玩家脚底下那个面在气压轴的哪里"——也就是接触面（流体层顶，约定 10 bar）之上，
 * 1 bar 在多少米。画面（光谱海 / 全云天空 / 贴身云团）由
 * [`GasGiantSeaSkin`] 负责，两件事不要混在一个类里：
 *
 * | 类 | 管什么 | 谁用 |
 * | --- | --- | --- |
 * | `DeepAtmosphereProfile` | 高程 ↔ 气压、标高、诊断读数 | 日志、调试读数、文档口径 |
 * | [`GasGiantSeaSkin`] | 光谱色、云墙、云团格子、涟漪 | T2 CPU 光栅、GPU 窗面（经色板端口） |
 *
 * ## 为什么这条轴不再是"可降落面 = 参考壳 × 1.02"
 *
 * 2026-11-22 之前气巨的可降落面是 `参考壳 × 1.02`：对木星是名义半径 **+1 430 km**，
 * 那是外层空间（约 25 个标高、气压 ~10⁻¹¹ bar），不是云。现在的接触面是**流体层顶**
 * （10 bar）：1 bar 在它上方 85 km（木星）/ 70 km（冰巨）。
 *
 * 依据：Galileo 探针 0.4 → 24 bar 共约 156 km，1 bar → 10 bar 约 80–90 km
 * （PDS `GP-J-ASI-3`）。本类的不追求等温模型的内部自洽，以实测高程为准。
 *
 * @param kind 气巨（暖色）/ 冰巨（青蓝）；只影响 1 bar 高程与诊断文本
 * @param oneBarAltitudeM 1 bar 相对流体层顶的高程（米，正数）
 */
class DeepAtmosphereProfile(
    val kind: AtmosphereKind,
    val oneBarAltitudeM: Double,
) {

    /**
     * 等温大气的标高（米）：由"流体层顶 10 bar → 1 bar 在 [oneBarAltitudeM]"反解。
     *
     * `p(h) = 10 · exp(−h/H)`，令 `p = 1` ⇒ `H = oneBarAltitude / ln 10`。
     * 木星得 36.9 km（公开值约 27 km；差别来自真实大气不是等温的）。
     */
    val scaleHeightM: Double = oneBarAltitudeM / ln(10.0)

    /**
     * 高程 [altitudeM] 处的气压（bar）。
     *
     * @param altitudeM 相对流体层顶的高程（米）；负值按 0 处理
     */
    fun pressureBarAt(altitudeM: Double): Double = 10.0 * exp(-max(altitudeM, 0.0) / scaleHeightM)

    /**
     * 高程 [altitudeM] 处的**垂直光学厚度倍数**（1 = 流体层顶，向高空指数衰减）。
     *
     * 正比于"眼睛上方还剩多少大气"。当前不进画面（云墙已经把天空挡住），
     * 只留给调试读数与后续的"下降时逐渐变暗"。
     *
     * @param altitudeM 相对流体层顶的高程（米）
     */
    fun columnFactorAt(altitudeM: Double): Double = exp(-max(altitudeM, 0.0) / scaleHeightM)

    /** 一行说明，用于日志与取证（"这颗天体按哪套深度轴画"）。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "%s 流体层顶=10bar 1bar@%.0fkm 标高=%.1fkm",
            kind,
            oneBarAltitudeM / 1_000.0,
            scaleHeightM / 1_000.0,
        )

    companion object {

        /** 木星级：1 bar 在流体层顶上方 85 km（Galileo：1 → 10 bar 约 80–90 km）。 */
        const val GAS_GIANT_ONE_BAR_ALTITUDE_M: Double = 85_000.0

        /** 冰巨：1 bar 在流体层顶上方 70 km（甲烷 / 硫化氢云层更薄、更集中）。 */
        const val ICE_GIANT_ONE_BAR_ALTITUDE_M: Double = 70_000.0

        /**
         * 由**表面类别**取深度轴。
         *
         * @param kind `PlanetSurfaceKind.GAS_GIANT` / `ICE_GIANT`；岩质调用方不该来问
         *   （这里退化为气巨剖面，避免 NPE）
         */
        fun forPlanet(kind: PlanetSurfaceKind): DeepAtmosphereProfile =
            when (kind) {
                PlanetSurfaceKind.ICE_GIANT -> DeepAtmosphereProfile(AtmosphereKind.ICE_GIANT, ICE_GIANT_ONE_BAR_ALTITUDE_M)
                else -> DeepAtmosphereProfile(AtmosphereKind.GAS_GIANT, GAS_GIANT_ONE_BAR_ALTITUDE_M)
            }
    }
}

/** 深度轴的类别：只影响 1 bar 高程与诊断文本。 */
enum class AtmosphereKind {
    /** 气巨（木星 / 土星）。 */
    GAS_GIANT,

    /** 冰巨（天王星 / 海王星）。 */
    ICE_GIANT,
}
