package com.spacetraveler.surface

import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.SunPathOptics
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 贴地天空：太阳盘 + Rayleigh/Mie 方向性散射 + 卷云/积云。
 *
 * ## 算法来源
 *
 * | 部分 | 出处 | 许可 |
 * | --- | --- | --- |
 * | Rayleigh 相位 `3/16π · (1+μ²)`、Mie 各向异性相位 | Nishita et al. 1993 / 教科书标准式 | 公开文献（档 1） |
 * | 消光拟合、卷云/积云 fBm 层叠 | [shff/opengl_sky](https://github.com/shff/opengl_sky) `main.c` 片元着色器 | **MIT**（Silvio Henrique Ferreira, 2019） |
 * | 太阳盘角半径 | 天文常数 ≈ 0.267°（日地距离处） | 公开常数 |
 *
 * Kotlin 移植保留 opengl_sky 的常数（`Br`/`Bm`/`g`/`nitrogen`）与云层 `smoothstep` 结构；
 * 坐标系改为"天顶 = 远离行星中心"，太阳方向由调用方传入（本项目没有全局 time 动画太阳）。
 *
 * ## 不做的
 *
 * - 不引入 GLSL / 自定义着色器（平台没有）
 * - 不拷贝 Celestia / SpaceEngine
 * - 云只改天空颜色，不改地表高度
 */
object AtmosphericSky {

    /** Rayleigh 散射系数标度（opengl_sky）。 */
    private const val BR = 0.0025

    /** Mie 散射系数标度（opengl_sky）。 */
    private const val BM = 0.0003

    /** Mie 各向异性因子（越接近 1 日晕越尖）。 */
    private const val G = 0.98

    /** 氮波长代理（opengl_sky `nitrogen`）。 */
    private const val NITROGEN_R = 0.650
    private const val NITROGEN_G = 0.570
    private const val NITROGEN_B = 0.475

    /** 太阳角半径（弧度）：0.267°。 */
    private val SUN_ANGULAR_RADIUS_RAD = Math.toRadians(0.267)

    /** 太阳盘核心线性色（略偏暖，透过大气后再乘 extinction）。 */
    private const val SUN_CORE_R = 12f
    private const val SUN_CORE_G = 11f
    private const val SUN_CORE_B = 10f

    /** 卷云覆盖（0–1），opengl_sky 默认 0.4。 */
    private const val CIRRUS = 0.45f

    /** 积云覆盖（0–1），opengl_sky 默认 0.8；贴地窗里略降以免糊满。 */
    private const val CUMULUS = 0.55f

    /** 云层相位（无风动画时固定；留接口给日后推进）。 */
    private const val CLOUD_PHASE = 0.0

    /**
     * 曝光（opengl_sky 等价于对 color 做 `1-exp(-c)` 前的增益）。
     * 1.0 保留源项目观感；偏小会压暗整片天。
     */
    private const val EXPOSURE = 1.0

    /**
     * 尘霾偏色的**最大混比**（0–1）：额外尘埃光学厚度足够大时天空被染成该天体天光色的比例。
     *
     * 取 0.55：再高火星地平线会整片变成一块纯色板（丢掉 Rayleigh 的层次），
     * 再低火星仍是蓝的（实测 0.45 时 `R−B` 只到 −12，见修改报告 §2.2）。
     */
    private const val HAZE_MAX_MIX = 0.55

    /**
     * 尘埃散射的**亮度上限**（HDR 线性值，`1−exp(−L)` 之后约 0.63）。
     *
     * 为什么需要这一项：opengl_sky 的 Rayleigh 项按行星重力缩放之后，火星的散射只剩地球的
     * 9 %（实测 0.07/0.06/0.06 对 0.69），比真实火星（约为地球天空的 1/3）暗一个量级。
     * 丢掉的亮度就是尘埃本身散射的阳光，所以这里单独加一条**饱和型**散射源：
     * 光学厚度乘斜程趋大时亮度趋近 1.0，不再随 τ 增长（再增长也只会过曝）。
     *
     * 取 1.0 的判据：火星 `1−exp(−0.86·斜程)≈1` ⇒ 0.064+1.0=1.06 ⇒ 曝光后 0.65
     * （地球同日 0.86，火星更暗但看得清，符合真机观感）；金星配合更厚的 Rayleigh 项到 0.96。
     */
    private const val HAZE_SCATTER_GAIN = 1.0

    /**
     * 光学厚度 → 混比 / 散射的斜率：`1 − exp(−τ·斜程·k)`。
     *
     * 取 0.6 的判据：地平线斜程约 12 ⇒ 地球多出 0.04×12×0.6=0.29（混比 0.15）；
     * 火星 0.86×12×0.6=6.2（已饱和）。这一条就是"两颗行星天空不同"的开关。
     */
    private const val HAZE_OD_SCALE = 0.6

    /**
     * 地球基准尘埃光学厚度（`AtmosphereProfile.EARTH.tauMie`）。
     *
     * 口径：地球的 Mie 已经含在 `KR/KM` 的标定里（opengl_sky 的拟合就是照地球调的），
     * 所以尘霾项只用**超出这份基准的部分**。这样地球逐值不变，火星/金星才有增量。
     */
    private val EARTH_TAU_MIE = AtmosphereProfile.EARTH.tauMie

    /** 斜程仰角下限：与 `SurfaceSky.MIN_COS` 同量级，避免平视时尘霾权重发散。 */
    private const val MIN_DUST_ELEVATION = 0.03

    /** 深空底（无大气 / 大气之上）红：与 `SurfaceSky` 的 AIRLESS 色同值。 */
    private const val SPACE_RED = 0.02f

    /** 深空底（无大气 / 大气之上）绿。 */
    private const val SPACE_GREEN = 0.02f

    /** 深空底（无大气 / 大气之上）蓝。 */
    private const val SPACE_BLUE = 0.03f

    /**
     * 两个光学厚度的比值（`value / reference`）；参考值为 0 时按 1（不改行为）。
     *
     * 单独抽出来是因为三条 Rayleigh 通道 + Mie 一共要算四次，
     * 而"分母为 0 时别产生 NaN"这件事必须只有一处判断。
     */
    private fun ratioOrOne(value: Double, reference: Double): Double =
        if (reference > 1e-9) value / reference else 1.0

    private val KR_R = BR / NITROGEN_R.pow(4.0)
    private val KR_G = BR / NITROGEN_G.pow(4.0)
    private val KR_B = BR / NITROGEN_B.pow(4.0)
    private val KM_R = BM / NITROGEN_R.pow(0.84)
    private val KM_G = BM / NITROGEN_G.pow(0.84)
    private val KM_B = BM / NITROGEN_B.pow(0.84)

    /**
     * 采样一缕贴地天空色（线性 RGB，可能 >1，调用方再钳位编码）。
     *
     * ## 逐天体（`P2-B6`，2026-11-23）
     *
     * 三个输入决定"这是哪颗天体的天"：
     *
     * | 输入 | 作用 |
     * | --- | --- |
     * | [profile] | 标高（决定随高度的衰减）、Rayleigh / Mie 光学厚度、云量 |
     * | [eyeAltitudeM] | 眼离海平面高度：60 km 处密度 `exp(-7)` ⇒ 抬头是黑的 |
     * | [hazeRed] 等 | 该天体白昼天空色：低仰角时把天空染成尘霾色（火星的奶油色靠它） |
     *
     * 三者**都取默认值**时逐值等于 `P2-B6` 之前的行为（地球、海平面、无色偏）：
     * `AtmosphericSkyTest` 的四条相对判据因此不受影响。
     *
     * **候选 A（2026-11-28）**：散射 RGB 额外乘一条 `SunPathOptics.transmittanceRatioOf` ——
     * 太阳方向气柱的**相对**透过率（天顶 = 1）。天顶太阳时三通道都是 1，白昼逐值不变；
     * 太阳压低后红留得比蓝多，暮光才从"偏橙"继续走到"深红"。
     *
     * @param viewX/Y/Z 单位视线（天体坐标）
     * @param sunX/Y/Z 指向太阳的单位方向（天体坐标）
     * @param upX/Y/Z 天顶单位方向（= −球心方向）
     * @param out 写入处
     * @param profile 该天体的大气剖面（`planet.AtmosphereProfile.of(body)`）
     * @param eyeAltitudeM 眼离海平面的高度（米）：决定大气密度，60 km ⇒ 8.6e-4
     * @param hazeRed/Green/Blue 白昼天空色（线性光，按气候档取 `GroundSkyPalette.daySkyOf`）：
     *   只决定**偏色**，不改"亮不亮"（亮度仍由光学厚度与太阳高度决定）
     */
    fun sampleInto(
        viewX: Double,
        viewY: Double,
        viewZ: Double,
        sunX: Double,
        sunY: Double,
        sunZ: Double,
        upX: Double,
        upY: Double,
        upZ: Double,
        out: MutableLinearRgb,
        profile: AtmosphereProfile = AtmosphereProfile.EARTH,
        eyeAltitudeM: Double = 0.0,
        hazeRed: Double = 1.0,
        hazeGreen: Double = 1.0,
        hazeBlue: Double = 1.0,
    ) {
        // 密度：指数大气。无大气档 / 大气之上 ⇒ 直接给深空底（不留"真空里的蓝天"）。
        val density = profile.densityAtAltitude(eyeAltitudeM)
        if (density <= 0.0) {
            out.red = SPACE_RED
            out.green = SPACE_GREEN
            out.blue = SPACE_BLUE
            return
        }
        // opengl_sky 用 pos.y 当天顶分量；这里投影到 up
        val elevation = (viewX * upX + viewY * upY + viewZ * upZ).coerceIn(0.0, 1.0)
        if (elevation <= 0.0) {
            // 地平线以下：调用方不该来问；给地平线色兜底（按密度压暗，太空里不会亮）
            val scale = density.toFloat()
            out.red = 0.4f * scale
            out.green = 0.55f * scale
            out.blue = 0.75f * scale
            return
        }
        val sunElevation = (sunX * upX + sunY * upY + sunZ * upZ)
        val mu = (viewX * sunX + viewY * sunY + viewZ * sunZ).coerceIn(-1.0, 1.0)

        // —— 逐天体光学厚度：相对地球的比值，直接缩放 opengl_sky 的 KR / KM ——
        // 比值口径：同一温度、同一成分下垂直气柱 ∝ 1/g，由 AtmosphereProfile.of 已经算好。
        val earthTau = AtmosphereProfile.EARTH
        val tauRayleighScaleR = ratioOrOne(profile.tauRayleighRgb[0], earthTau.tauRayleighRgb[0])
        val tauRayleighScaleG = ratioOrOne(profile.tauRayleighRgb[1], earthTau.tauRayleighRgb[1])
        val tauRayleighScaleB = ratioOrOne(profile.tauRayleighRgb[2], earthTau.tauRayleighRgb[2])
        val tauMieScale = ratioOrOne(profile.tauMie, earthTau.tauMie)

        // —— Rayleigh + Mie（opengl_sky）——
        val rayleigh = 3.0 / (8.0 * PI) * (1.0 + mu * mu)
        val mieDenom = (1.0 + G * G - 2.0 * G * mu).coerceAtLeast(1e-6)
        val miePhase = (1.0 - G * G) / (2.0 + G * G) / mieDenom.pow(1.5)
        val mieR = ((KR_R * tauRayleighScaleR) + (KM_R * tauMieScale) * miePhase) / (BR + BM)
        val mieG = ((KR_G * tauRayleighScaleG) + (KM_G * tauMieScale) * miePhase) / (BR + BM)
        val mieB = ((KR_B * tauRayleighScaleB) + (KM_B * tauMieScale) * miePhase) / (BR + BM)

        val posY = elevation
        val fsunY = sunElevation
        val dayExtR =
            dayExtinctionChannel(posY, fsunY, KR_R)
        val dayExtG =
            dayExtinctionChannel(posY, fsunY, KR_G)
        val dayExtB =
            dayExtinctionChannel(posY, fsunY, KR_B)
        val night = ((1.0 - exp(fsunY.coerceAtMost(0.0))) * 0.2).coerceIn(0.0, 1.0)
        val nightMix = (-fsunY * 0.2 + 0.5).coerceIn(0.0, 1.0)
        val extR = mix(dayExtR, night, nightMix) * density
        val extG = mix(dayExtG, night, nightMix) * density
        val extB = mix(dayExtB, night, nightMix) * density

        // —— 臭氧（W7）：Chappuis 带把长斜程里的红抽掉 ⇒ 天顶更蓝、暮光不越过紫红 ——
        // airMass 乘上密度：高空空气稀薄，臭氧柱同样按 density 缩。
        val airMass = SkyOptics.airMassOf(elevation) * density
        val extOzoneR = extR * SkyOptics.ozoneTransmittanceOf(profile.tauOzoneRgb[0], airMass)
        val extOzoneG = extG * SkyOptics.ozoneTransmittanceOf(profile.tauOzoneRgb[1], airMass)
        val extOzoneB = extB * SkyOptics.ozoneTransmittanceOf(profile.tauOzoneRgb[2], airMass)

        var red = (rayleigh * mieR * extOzoneR).toFloat()
        var green = (rayleigh * mieG * extOzoneG).toFloat()
        var blue = (rayleigh * mieB * extOzoneB).toFloat()

        // —— 多次散射（W7）：单次散射在暮光 / 地平线偏暗，按光学厚度补回一小部分能量 ——
        // 三通道同乘，只改亮度不改色相（多次散射在真实大气里近似各向同性）。
        val opticalDepth =
            profile.tauRayleighRgb[0] + profile.tauRayleighRgb[1] + profile.tauRayleighRgb[2] + profile.tauMie
        val multipleScatter = SkyOptics.multipleScatterGain(opticalDepth, airMass).toFloat()
        red *= multipleScatter
        green *= multipleScatter
        blue *= multipleScatter

        // —— 太阳方向光学厚度（候选 A）：把"太阳越低 ⇒ 气柱越长 ⇒ 红留得比蓝多"补进来 ——
        // 用**相对**透过率（天顶 = 1），所以白昼逐值不变（既有白昼判据不受影响），
        // 只在低太阳角下逐帧红移 + 变暗。臭氧沿太阳方向一起积（Chappuis 带吃 600 nm）。
        val sunTint = SunPathOptics.transmittanceRatioOf(profile, sunElevation)
        red *= sunTint.red
        green *= sunTint.green
        blue *= sunTint.blue

        // —— 太阳盘：视线落在太阳角半径内时叠加强核心 ——
        val sunCos = cos(SUN_ANGULAR_RADIUS_RAD)
        if (mu >= sunCos && sunElevation > -0.05) {
            val edge = ((mu - sunCos) / (1.0 - sunCos)).coerceIn(0.0, 1.0).toFloat()
            val disc = edge * edge
            red += SUN_CORE_R * disc * extOzoneR.toFloat()
            green += SUN_CORE_G * disc * extOzoneG.toFloat()
            blue += SUN_CORE_B * disc * extOzoneB.toFloat()
        }

        // —— 云（opengl_sky：卷云一层 + 积云三层）——
        // 把视线投到"以天顶为 y 的局部架"：用 up 与任意切向构造 pos
        val (px, py, pz) = skyLocalPosition(viewX, viewY, viewZ, upX, upY, upZ, elevation)
        val extinctionScale = max(extR, max(extG, extB)).toFloat().coerceAtLeast(0.05f)
        // 逐天体云量：干旱档（火星）只有零星薄云，浓云档（金星）几乎满云。
        // 缩放比以地球为 1，双向夹在 [0, 2]：超过 2 倍对 smoothstep 已无意义。
        val cloudCoverageScale =
            (profile.cloudCoverage01 / AtmosphereProfile.EARTH.cloudCoverage01).coerceIn(0.0, 2.0).toFloat()
        val cirrusCover = (CIRRUS * cloudCoverageScale).coerceIn(0f, 1f)
        val cumulusCover = (CUMULUS * cloudCoverageScale).coerceIn(0f, 1f)

        // 贴地窗多数射线仰角 <5°：opengl_sky 的 px/py 会爆炸并把云层糊满；
        // 用抬高后的投影分母 + 仰角权重，让云只在中高仰角显形。
        val cloudProjY = max(py, 0.25)
        val elevW = elevation.toFloat().coerceIn(0f, 1f)
        val cirrusDensity =
            smoothstep(
                1f - cirrusCover,
                1f,
                fbm(px / cloudProjY * 2.0 + CLOUD_PHASE * 0.05, py, pz / cloudProjY * 2.0),
            ) * 0.3f
        val cirrusW = cirrusDensity * elevW * elevW
        red = mix(red, extinctionScale * 1.6f, cirrusW)
        green = mix(green, extinctionScale * 1.6f, cirrusW)
        blue = mix(blue, extinctionScale * 1.6f, cirrusW)

        for (layer in 0 until 3) {
            val scale = 0.7 + layer * 0.01
            val density =
                smoothstep(
                    1f - cumulusCover,
                    1f,
                    fbm(
                        scale * px / cloudProjY + CLOUD_PHASE * 0.3,
                        scale * 1.0,
                        scale * pz / cloudProjY + layer * 0.1,
                    ),
                )
            val w = min(density, 1f) * elevW * elevW
            val cloud = extinctionScale * density * 2.2f
            red = mix(red, cloud, w)
            green = mix(green, cloud, w)
            blue = mix(blue, cloud, w)
        }

        // —— 尘霾（`P2-B6`）：低仰角视线穿过更多气溶胶 ⇒ 亮起来并被染成该天体的天光色 ——
        //
        // 为什么必须有这一项：opengl_sky 的 Rayleigh 项只会给出**蓝**，而火星的天空
        // 亮度来源是悬浮尘（光学厚度 0.9，是地球的 22 倍）。只做"换色"会让火星变成
        // "又暗又灰"（实测 HDR 0.07/0.06/0.06，对地球 0.69）——那不是火星，那是夜里。
        //
        // 口径：地球的 `tauMie = 0.04` 已经含在 `KR/KM` 的标定里，所以这里只用
        // **超出地球的那部分尘埃** `max(0, τM − τM地球)`。因此：
        // - 地球：这一项恒 0，逐值不变（既有画面与单测不漂）；
        // - 火星：`1−exp(−0.86·斜程)` ≈ 1 ⇒ 多一层约 1.0 的散射亮度（`1−exp(−L)` 之后约 0.63）；
        // - 金星：τM=6 ⇒ 同样饱和 ⇒ 配合它更厚的 Rayleigh 项，变成"不透光的黄白云顶"。
        val extraDustTau = (profile.tauMie - EARTH_TAU_MIE).coerceAtLeast(0.0)
        if (extraDustTau > 0.0) {
            val dayLight = smoothstep(-0.10, 0.08, sunElevation)
            val hazePeak = max(hazeRed, max(hazeGreen, hazeBlue))
            if (dayLight > 0.0 && hazePeak > 1e-3) {
                val hazeUnitR = hazeRed / hazePeak
                val hazeUnitG = hazeGreen / hazePeak
                val hazeUnitB = hazeBlue / hazePeak
                val dustColumn = extraDustTau * density / max(elevation, MIN_DUST_ELEVATION)
                val singleScatter = 1.0 - exp(-dustColumn * HAZE_OD_SCALE)
                val weight = (HAZE_MAX_MIX * singleScatter * dayLight).toFloat()
                val dust = (HAZE_SCATTER_GAIN * singleScatter * dayLight).toFloat()
                // 目标色 = 原来的亮度 + 尘埃散射的亮度，色相取该天体天光色：
                // 换色不改"原有那部分的亮度"，新增的亮度来自尘埃本身（不是凭空提亮）。
                val luminance = (red + green + blue) / 3f + dust
                val targetR = (luminance * hazeUnitR).toFloat()
                val targetG = (luminance * hazeUnitG).toFloat()
                val targetB = (luminance * hazeUnitB).toFloat()
                red = mix(red, targetR, weight)
                green = mix(green, targetG, weight)
                blue = mix(blue, targetB, weight)
            }
        }

        // opengl_sky 片元末尾：`1 - exp(-color)`，把 HDR 散射压回可显示区间；
        // 不做这一步，光栅器的 clamp(0,1) 会把整片天空压成同一白。
        out.red = (1.0 - exp(-red.toDouble() * EXPOSURE)).toFloat()
        out.green = (1.0 - exp(-green.toDouble() * EXPOSURE)).toFloat()
        out.blue = (1.0 - exp(-blue.toDouble() * EXPOSURE)).toFloat()
    }

    /** opengl_sky `day_extinction` 单通道。 */
    private fun dayExtinctionChannel(posY: Double, fsunY: Double, kr: Double): Double {
        val heightTerm = exp(-posY * 16.0) + 0.1
        val inner = -((posY + fsunY * 4.0) * heightTerm / 80.0) / BR
        val a = exp(-exp(inner) * heightTerm * kr / BR)
        val b = exp(-posY * exp(-posY * 8.0) * 4.0)
        val c = exp(-posY * 2.0) * 4.0
        return a * b * c
    }

    /**
     * 把视线投到"天顶为 +Y"的局部坐标，供云噪声使用（模拟 opengl_sky 的 `pos`）。
     */
    private fun skyLocalPosition(
        viewX: Double,
        viewY: Double,
        viewZ: Double,
        upX: Double,
        upY: Double,
        upZ: Double,
        elevation: Double,
    ): Triple<Double, Double, Double> {
        // 选一个不与 up 平行的轴做叉积
        val ax = if (kotlin.math.abs(upY) < 0.9) 0.0 else 1.0
        val ay = if (kotlin.math.abs(upY) < 0.9) 1.0 else 0.0
        val az = 0.0
        var tx = ay * upZ - az * upY
        var ty = az * upX - ax * upZ
        var tz = ax * upY - ay * upX
        val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-9)
        tx /= tLen
        ty /= tLen
        tz /= tLen
        val bx = upY * tz - upZ * ty
        val by = upZ * tx - upX * tz
        val bz = upX * ty - upY * tx
        val east = viewX * tx + viewY * ty + viewZ * tz
        val north = viewX * bx + viewY * by + viewZ * bz
        return Triple(east, elevation.coerceAtLeast(0.05), north)
    }

    // —— 以下噪声直接移植自 opengl_sky（MIT）——

    private fun hash(n: Double): Double {
        val x = sin(n) * 43758.5453123
        return x - floor(x)
    }

    private fun noise(x: Double, y: Double, z: Double): Double {
        val fx = x - floor(x)
        val fy = y - floor(y)
        val fz = z - floor(z)
        val ix = floor(x)
        val iy = floor(y)
        val iz = floor(z)
        val n = ix * 1.0 + iy * 157.0 + iz * 113.0
        return mix(
            mix(
                mix(hash(n + 0.0), hash(n + 1.0), fx),
                mix(hash(n + 157.0), hash(n + 158.0), fx),
                fy,
            ),
            mix(
                mix(hash(n + 113.0), hash(n + 114.0), fx),
                mix(hash(n + 270.0), hash(n + 271.0), fx),
                fy,
            ),
            fz,
        )
    }

    /** opengl_sky 的 5 层 fbm（固定旋转矩阵 m）。 */
    private fun fbm(x0: Double, y0: Double, z0: Double): Float {
        var x = x0
        var y = y0
        var z = z0
        var f = 0.0
        f += noise(x, y, z) / 2.0
        // m = mat3(0, 1.6, 1.2, -1.6, 0.72, -0.96, -1.2, -0.96, 1.28)
        run {
            val nx = 0.0 * x + 1.6 * y + 1.2 * z
            val ny = -1.6 * x + 0.72 * y + -0.96 * z
            val nz = -1.2 * x + -0.96 * y + 1.28 * z
            x = nx * 1.1
            y = ny * 1.1
            z = nz * 1.1
        }
        f += noise(x, y, z) / 4.0
        run {
            val nx = 0.0 * x + 1.6 * y + 1.2 * z
            val ny = -1.6 * x + 0.72 * y + -0.96 * z
            val nz = -1.2 * x + -0.96 * y + 1.28 * z
            x = nx * 1.2
            y = ny * 1.2
            z = nz * 1.2
        }
        f += noise(x, y, z) / 6.0
        run {
            val nx = 0.0 * x + 1.6 * y + 1.2 * z
            val ny = -1.6 * x + 0.72 * y + -0.96 * z
            val nz = -1.2 * x + -0.96 * y + 1.28 * z
            x = nx * 1.3
            y = ny * 1.3
            z = nz * 1.3
        }
        f += noise(x, y, z) / 12.0
        run {
            val nx = 0.0 * x + 1.6 * y + 1.2 * z
            val ny = -1.6 * x + 0.72 * y + -0.96 * z
            val nz = -1.2 * x + -0.96 * y + 1.28 * z
            x = nx * 1.4
            y = ny * 1.4
            z = nz * 1.4
        }
        f += noise(x, y, z) / 24.0
        return f.toFloat()
    }

    private fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge0 == edge1) return if (x < edge0) 0f else 1f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
