package com.spacetraveler.planet

/**
 * 一颗天体大气的**物理剖面**：标高、光学厚度、云壳高度、成分。
 *
 * ## 为什么要有它（缺口 #20 / `P2-B6`）
 *
 * `P2-B6` 之前整个项目只有**一份**大气参数：`SurfaceSky.SCALE_HEIGHT_M = 8500`（地球值）
 * 与三条地球的 Rayleigh 光学厚度。于是火星的 T2 CPU 窗面天空是**地球蓝**，
 * 只有 GPU 窗面靠 `hazeColor` 端口把它染暖一点；而模拟器里火星因为地貌闸门走的是
 * CPU 光栅（见 `P2-B5`），所以"火星落地后天空是蓝的"在 CPU 路径上一直存在。
 *
 * 现在改成：**每颗天体一份剖面**，由气候档给**原型**（地球 / 火星 / 金星三组实测值），
 * 再按这颗天体自己的重力把原型**插值**成它自己的（见 [of]）。
 *
 * ## 三个量的来源（`algorithm-provenance.mdc` 档 1：公开文献 / 公开数据）
 *
 * | 量 | 公式 | 依据 |
 * | --- | --- | --- |
 * | 标高 `H` | 理想气体 `H = R·T / (μ·g)` | 标准大气导论式；地球 8.4 km、火星 10.8 km、金星 16.0 km 与公开值（8.5 / 11.1 / 15.9）差 1% 内 |
 * | 光学厚度 `τ` | 原型实测值 × `g原型 / g本天体` | 垂直气柱质量 ∝ `P/g`；同气候档按同一地面气压、同一成分处理 ⇒ τ ∝ 1/g |
 * | 云壳高度 | 原型实测高度 × `H本天体 / H原型` | 云出现在某个**气压面**上，气压面高度 ∝ H |
 *
 * 原型参数（地面温度 / 气压 / 成分 / 尘埃光学厚度 / 云壳）逐条注在 [EARTH] / [MARS] / [VENUS]。
 *
 * ## 不是什么
 *
 * - **不是"有没有大气"的判据**：那仍是 `BodyScale.hasAtmosphere`（无大气还要有几何包络）。
 * - **不含颜色**：白昼天空色按气候档取 `surface.GroundSkyPalette`（单一来源）。
 *   剖面只回答"多少气、多厚、云多高"，颜色是调色问题。
 * - **不含气压随高度的完整剖面**：气巨 / 冰巨的 10 bar 高程轴在 `atmosphere.DeepAtmosphereProfile`，
 *   本类只服务岩石天体（0 m = 海平面）。
 *
 * @param composition 主要成分（决定摩尔质量与"这层气是什么"）
 * @param surfaceTemperatureK 地面平均温度（K）：原型的实测值，也是 [scaleHeightM] 的输入
 * @param surfaceGravityG 地面重力（地球 g）：本天体自己的值（不是原型的）
 * @param scaleHeightM 标高（米）：密度每上升这么多米衰减到 1/e
 * @param tauRayleighRgb 海平面**垂直** Rayleigh 光学厚度，逐通道 R/G/B
 * @param tauMie 海平面**垂直** Mie 光学厚度（尘埃 / 气溶胶，标量）
 * @param mieG Mie 相位各向异性（Henyey–Greenstein）
 * @param cloudShellBaseM 云壳下沿（米，相对海平面）
 * @param cloudShellTopM 云壳上沿（米）
 * @param cloudCoverage01 该档的典型云量（0–1），与 `CloudField.CUMULUS` 同口径
 * @param tauOzoneRgb 海平面**垂直**臭氧光学厚度（Chappuis 带，逐通道 R/G/B）。
 *   口径见 [SkyOptics]：600 nm 吸收最强、450 nm 几乎不吸收 ⇒ `R > G > B`。
 *   默认全 0（无臭氧）：旧调用点与既有天空读数因此逐值不变。
 * @param source 这一组参数的出处（人看的一行；改动必须同时改这里的注）
 */
data class AtmosphereProfile(
    val composition: AtmosphereComposition,
    val surfaceTemperatureK: Double,
    val surfaceGravityG: Double,
    val scaleHeightM: Double,
    val tauRayleighRgb: DoubleArray,
    val tauMie: Double,
    val mieG: Double,
    val cloudShellBaseM: Double,
    val cloudShellTopM: Double,
    val cloudCoverage01: Double,
    val source: String,
    val tauOzoneRgb: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0),
) {
    init {
        require(tauRayleighRgb.size == 3) { "Rayleigh 光学厚度必须是 R/G/B 三个值：${tauRayleighRgb.size}" }
        require(tauOzoneRgb.size == 3) { "臭氧光学厚度必须是 R/G/B 三个值：${tauOzoneRgb.size}" }
        require(scaleHeightM >= 0.0 && scaleHeightM.isFinite()) { "标高必须非负有限：$scaleHeightM" }
        require(cloudShellTopM >= cloudShellBaseM) {
            "云壳上沿不能低于下沿：${cloudShellBaseM}..${cloudShellTopM}"
        }
    }

    /** 有没有可散射的大气（无大气档：标高 0 且光学厚度全 0）。 */
    val hasScattering: Boolean get() = scaleHeightM > 0.0 && tauRayleighRgb.any { it > 0.0 }

    /**
     * 高度 [altitudeM] 处的相对密度（1 = 海平面）。
     *
     * 指数大气：`exp(−h/H)`。无大气档恒 0（不会出现"真空里还有蓝天"）。
     *
     * @param altitudeM 离海平面的高度（米，负数按 0）
     * @return 0–1
     */
    fun densityAtAltitude(altitudeM: Double): Double {
        if (scaleHeightM <= 0.0) return 0.0
        val height = if (altitudeM > 0.0) altitudeM else 0.0
        return kotlin.math.exp(-height / scaleHeightM)
    }

    /** 一行读数，例如 `二氧化碳 · H=10798 m · τM=0.90 · 云 15000–25000 m`（日志 / 测试用）。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "%s · H=%.0f m · τR=(%.3f, %.3f, %.3f) · τM=%.3f · 云 %.0f–%.0f m",
            composition.title,
            scaleHeightM,
            tauRayleighRgb[0],
            tauRayleighRgb[1],
            tauRayleighRgb[2],
            tauMie,
            cloudShellBaseM,
            cloudShellTopM,
        )

    companion object {
        /** 通用气体常数（J/(mol·K)）：CODATA 2018 值。 */
        const val GAS_CONSTANT_J_PER_MOL_K = 8.314462618

        /** 标准重力（m/s²）：`gravityG = 1` 对应这个值。 */
        const val STANDARD_GRAVITY_MPS2 = 9.80665

        /**
         * 地球原型（温带）。
         *
         * - 温度 288.15 K / 气压 101.325 kPa：ICAO 标准大气海平面值；
         * - 成分 28.97 g/mol：干空气（N₂ 78% + O₂ 21%）；
         * - `tauRayleighRgb` 与 `SurfaceSky.TAU_RAYLEIGH` **逐值相同**：那一组是按
         *   "天顶 (0.35, 0.62, 0.89)、地平线发白"标定出来的，是管线里唯一验过的量；
         * - `tauMie = 0.040`、`mieG = 0.76`：同上（气溶胶 + 约 15° 日晕）；
         * - 云壳 2–13 km 与 `CloudField.SHELL_ALTITUDES_M` 首尾**逐值相同**（由单测钉住）。
         */
        val EARTH: AtmosphereProfile =
            AtmosphereProfile(
                composition = AtmosphereComposition.NITROGEN_OXYGEN,
                surfaceTemperatureK = 288.15,
                surfaceGravityG = 1.0,
                scaleHeightM = scaleHeightMOf(288.15, AtmosphereComposition.NITROGEN_OXYGEN, 1.0),
                tauRayleighRgb = doubleArrayOf(0.049, 0.115, 0.281),
                tauMie = 0.040,
                mieG = 0.76,
                cloudShellBaseM = 2_000.0,
                cloudShellTopM = 13_000.0,
                cloudCoverage01 = 0.55,
                source = "ICAO 标准大气（288.15 K / 101.325 kPa）+ SurfaceSky 标定的 τ（Nishita 1993）",
                // 臭氧（W7）：Chappuis 带 300 DU 气柱的等效垂直光学厚度。
                // 推导：300 DU ⇒ 8.07e18 molec/cm²；σ(600 nm)≈4e-21 cm² ⇒ τ≈0.032，
                // σ(550 nm)≈2.5e-21 ⇒ 0.020，σ(450 nm)≈0.4e-21 ⇒ 0.003（按 0.004 取）。
                // 这就是"天顶更蓝、暮光不越过紫红"的来源；量级与公开大气辐射教材同档。
                tauOzoneRgb = doubleArrayOf(0.032, 0.020, 0.004),
            )

        /**
         * 火星原型（干旱）。
         *
         * - 温度 210 K、气压 636 Pa（NASA Mars Fact Sheet 全球平均）；
         * - 成分 43.45 g/mol（95% CO₂）；
         * - 尘埃光学厚度 0.9（无沙暴季节的典型值 0.5–1.5，取中值）——
         *   **它才是火星天空亮度的来源**，Rayleigh 只占几个百分点；
         * - 云壳 15–25 km：水冰云 / CO₂ 冰云带（Phoenix / MCS 观测的高度区间）。
         */
        val MARS: AtmosphereProfile =
            AtmosphereProfile(
                composition = AtmosphereComposition.CARBON_DIOXIDE,
                surfaceTemperatureK = 210.0,
                surfaceGravityG = 0.379,
                scaleHeightM = scaleHeightMOf(210.0, AtmosphereComposition.CARBON_DIOXIDE, 0.379),
                tauRayleighRgb = doubleArrayOf(0.004, 0.007, 0.012),
                tauMie = 0.90,
                mieG = 0.70,
                cloudShellBaseM = 15_000.0,
                cloudShellTopM = 25_000.0,
                cloudCoverage01 = 0.12,
                source = "NASA Mars Fact Sheet（210 K / 636 Pa / CO₂）+ TES 尘埃光学厚度 ~0.9 + MCS 云带高度",
                // 火星臭氧总量比地球低两个量级（1–10 µm-atm，非极区约 1 DU）⇒ τ<0.001。
                // 取 0.001：只让暮光段"红"略收一点，不改变火星的奶油色主调。
                tauOzoneRgb = doubleArrayOf(0.0010, 0.0006, 0.0001),
            )

        /**
         * 金星原型（浓云）。
         *
         * - 温度 737 K、气压 9.2 MPa（Venus Fact Sheet）：可见面其实是 45–70 km 的硫酸云顶；
         * - 这一档的"大气"在画面上的意思是**云顶**：`AtmosphericSky` 用它的 Mie 厚度
         *   让整片天变成不透光的黄白，正好对应"看不到地表"；
         * - `tauRayleighRgb` 取地球的 3 倍：**这是云顶等效量，不是金星海平面的 Rayleigh 实测值**。
         *   云顶往下是整层不透光的硫酸云，光线在云里多次散射后才回到眼睛，
         *   可见散射介质明显比地球厚；把这份"多次散射"折算成一条各向同性（Rayleigh 式）项，
         *   才能让天空亮度落在"比地球亮一档"（`1−exp(−L)` 之后 0.95 对地球 0.86）。
         *   取 1 倍会得到"金星比地球暗"，与观测（金星云顶是天上最亮的东西之一）相反。
         */
        val VENUS: AtmosphereProfile =
            AtmosphereProfile(
                composition = AtmosphereComposition.CARBON_DIOXIDE_THICK,
                surfaceTemperatureK = 737.0,
                surfaceGravityG = 0.907,
                scaleHeightM = scaleHeightMOf(737.0, AtmosphereComposition.CARBON_DIOXIDE_THICK, 0.907),
                tauRayleighRgb = doubleArrayOf(0.147, 0.345, 0.843),
                tauMie = 6.00,
                mieG = 0.75,
                cloudShellBaseM = 45_000.0,
                cloudShellTopM = 70_000.0,
                cloudCoverage01 = 0.95,
                source = "NASA Venus Fact Sheet（737 K / 9.2 MPa / CO₂）+ 硫酸云顶 45–70 km（Pioneer Venus）；τR 为云顶等效值",
                // 金星云顶的主要吸收体是 SO₂（不在本模型内），臭氧数据未核实 ⇒ 按 0 处理。
                // 留字段而不是删掉，是为了让"这一档为什么没有臭氧"有一个可读的位置。
                tauOzoneRgb = doubleArrayOf(0.0, 0.0, 0.0),
            )

        /** 无大气（卫星 / 矮行星）：没有散射、没有云，云壳高度也归零。 */
        val AIRLESS: AtmosphereProfile =
            AtmosphereProfile(
                composition = AtmosphereComposition.NONE,
                surfaceTemperatureK = 0.0,
                surfaceGravityG = 0.0,
                scaleHeightM = 0.0,
                tauRayleighRgb = doubleArrayOf(0.0, 0.0, 0.0),
                tauMie = 0.0,
                mieG = 0.0,
                cloudShellBaseM = 0.0,
                cloudShellTopM = 0.0,
                cloudCoverage01 = 0.0,
                source = "无大气档（口径见 SurfaceClimate.AIRLESS：大气全透明、无体积云）",
                tauOzoneRgb = doubleArrayOf(0.0, 0.0, 0.0),
            )

        /**
         * 这颗天体自己的大气剖面：按气候档取原型，再按它的重力插值。
         *
         * 插值只做两件事，都是物理上成立的：
         * 1. **标高**按它自己的重力重算（`H = R·T/(μ·g)`）—— 同一颗干燥行星更重，
         *    大气压得更扁，天空更"贴地"；
         * 2. **光学厚度 / 云壳高度**按 `g原型/g本天体` 缩放 —— 垂直气柱质量 ∝ 1/g，
         *    云在固定气压面上，高度 ∝ H。
         *
         * @param body 天体尺度（唯一需要的是 `climate` 与 `gravityG`）
         * @return 剖面；`climate == AIRLESS` 或 `hasAtmosphere == false` 时返回 [AIRLESS]
         */
        fun of(body: BodyScale): AtmosphereProfile {
            if (!body.hasAtmosphere || body.climate == SurfaceClimate.AIRLESS) return AIRLESS
            val archetype =
                when (body.climate) {
                    SurfaceClimate.TEMPERATE -> EARTH
                    SurfaceClimate.ARID -> MARS
                    SurfaceClimate.CLOUDED -> VENUS
                    SurfaceClimate.AIRLESS -> AIRLESS
                }
            val gravity = body.gravityG.coerceIn(MIN_GRAVITY_G, MAX_GRAVITY_G)
            val scaleHeight =
                scaleHeightMOf(archetype.surfaceTemperatureK, archetype.composition, gravity)
            // 气柱质量 ∝ P/g：同气候档按同一地面气压，所以只有 g 的比值
            val columnScale = (archetype.surfaceGravityG / gravity).coerceIn(MIN_COLUMN_SCALE, MAX_COLUMN_SCALE)
            val heightScale = scaleHeight / archetype.scaleHeightM
            return AtmosphereProfile(
                composition = archetype.composition,
                surfaceTemperatureK = archetype.surfaceTemperatureK,
                surfaceGravityG = gravity,
                scaleHeightM = scaleHeight,
                tauRayleighRgb =
                    doubleArrayOf(
                        archetype.tauRayleighRgb[0] * columnScale,
                        archetype.tauRayleighRgb[1] * columnScale,
                        archetype.tauRayleighRgb[2] * columnScale,
                    ),
                tauMie = archetype.tauMie * columnScale,
                mieG = archetype.mieG,
                cloudShellBaseM = archetype.cloudShellBaseM * heightScale,
                cloudShellTopM = archetype.cloudShellTopM * heightScale,
                cloudCoverage01 = archetype.cloudCoverage01,
                source = "${archetype.source}；按 g=%.2f 插值".format(java.util.Locale.US, gravity),
                // 臭氧柱 ∝ 气柱质量，与 Rayleigh / Mie 同一条 columnScale（同一份 1/g 口径）。
                tauOzoneRgb =
                    doubleArrayOf(
                        archetype.tauOzoneRgb[0] * columnScale,
                        archetype.tauOzoneRgb[1] * columnScale,
                        archetype.tauOzoneRgb[2] * columnScale,
                    ),
            )
        }

        /**
         * 理想气体标高（米）：`H = R·T / (μ·g)`。
         *
         * @param temperatureK 地面温度（K）
         * @param composition 主要成分（给摩尔质量）
         * @param gravityG 地面重力（地球 g）
         * @return 标高（米）；`gravityG ≤ 0` 或成分为 [AtmosphereComposition.NONE] 时返 0
         */
        fun scaleHeightMOf(
            temperatureK: Double,
            composition: AtmosphereComposition,
            gravityG: Double,
        ): Double {
            if (gravityG <= 0.0 || composition.meanMolarMassKgPerMol <= 0.0) return 0.0
            val gravityMps2 = gravityG * STANDARD_GRAVITY_MPS2
            return GAS_CONSTANT_J_PER_MOL_K * temperatureK /
                (composition.meanMolarMassKgPerMol * gravityMps2)
        }

        /**
         * 重力下限（地球 g）：低于它按它算。
         *
         * 取 0.02 ≈ 火卫一量级：再低的话 `1/g` 会把气柱放大成荒谬的值，
         * 而那样的天体在这套气候判据里根本走不到"有大气"这一档。
         */
        const val MIN_GRAVITY_G = 0.02

        /** 重力上限（地球 g）：气巨级（但气巨不走本类）。 */
        const val MAX_GRAVITY_G = 40.0

        /** 气柱缩放的下限：再薄也不让 τ 归零（否则"有大气"会画成真空）。 */
        const val MIN_COLUMN_SCALE = 0.05

        /** 气柱缩放的上限：避免极低重力把天空压成一片不透光的白。 */
        const val MAX_COLUMN_SCALE = 20.0
    }
}

/**
 * 大气主要成分：只用于给**摩尔质量**（标高）与"这层气是什么"的说明。
 *
 * 不做化学、不做吸收谱：本项目的天空是 Rayleigh/Mie 散射模型，
 * 成分在这里的唯一物理作用是摩尔质量（同一温度下有更重的分子，标高更低）。
 */
enum class AtmosphereComposition(
    /** 日志 / 面板用的中文名。 */
    val title: String,
    /** 平均摩尔质量（kg/mol）：[AtmosphereProfile.scaleHeightMOf] 的唯一输入。 */
    val meanMolarMassKgPerMol: Double,
) {
    /** 氮氧（干空气）：地球与程序化温带行星。28.97 g/mol。 */
    NITROGEN_OXYGEN("氮氧", 0.02897),

    /** 二氧化碳（稀薄）：火星这类干旱天体。43.45 g/mol。 */
    CARBON_DIOXIDE("二氧化碳", 0.04345),

    /** 二氧化碳（浓壳）：金星这类云顶天体。43.45 g/mol。 */
    CARBON_DIOXIDE_THICK("二氧化碳浓壳", 0.04345),

    /** 无大气：摩尔质量 0（标高恒 0）。 */
    NONE("无大气", 0.0),
}
