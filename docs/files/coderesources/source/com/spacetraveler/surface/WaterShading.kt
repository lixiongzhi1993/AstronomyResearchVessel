package com.spacetraveler.surface

import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 水面着色（**纯函数**，T2 CPU 光栅用）。
 *
 * ## 为什么要有它
 *
 * 水面模型原先只存在于两份 GLSL（`planetSurface.glsl` 的 `psShadeWater` /
 * `terrainChunk.glsl` 的同名块），CPU 光栅这条路（模拟器与真机 < 240 km 的默认路径）
 * 把海洋当"深蓝的陆地"画：只有 Lambert + 天光，没有菲涅尔、没有波法线、没有碎光。
 * 表现是**掠射角看海面不反天**，海面像一块平板 —— 与 GLSL 那条路的同一条视线差一个量级。
 *
 * 这个模块把那条 GLSL 的数学搬成 Kotlin 纯函数，让两条路读到同一套公式。
 *
 * ## 与 GLSL 的对应（改一处必须改另一处）
 *
 * | 项 | `planetSurface.glsl` | 本文件 |
 * | --- | --- | --- |
 * | 菲涅尔 | `0.02 + 0.98 * pow(1 - cosTheta, 5)` | [fresnelOf] |
 * | 深度饱和 | `1 - exp(-depthM / PS_WATER_ABSORPTION_M)`（220 m） | [depthSaturation01] |
 * | 水体色 | `mix(shallow, deep, depth01^0.45) * (0.55 + 0.45 * sunUp)` | [shadeInto] |
 * | 天空反射 | `mix(skyHorizon, skyZenith, cosTheta)` | [shadeInto]（天光由调用方传入） |
 * | 高光 + 碎光 | `pow(nDotH, 300) * 8` / `pow(nDotH, 30) * 0.45 * wave` | [shadeInto] |
 * | 泡沫 | `mix(water, (0.92,0.95,0.97), foam * 0.75)` | [shadeInto] |
 *
 * **唯一不逐位对齐的一处**：GLSL 的 `psWaveNormal` 用多频噪声 + 足迹滤波表算波法线；
 * 这里用两条解析波纹（[waveNormalInto]），代价是"波纹长得不像海"，收益是零噪声表、可单测。
 * 视觉上要的是"高光不是一块均匀亮斑"，这一点解析波纹足够；真要换回噪声版，只改这一个函数。
 *
 * ## 方向约定（与 GLSL 一致，改之前先看）
 *
 * | 量 | 方向 |
 * | --- | --- |
 * | `normal` | 水面朝外（≈ 径向，可含波法线扰动） |
 * | `view` | **命中点 → 眼睛** |
 * | `sun` | **命中点 → 主星** |
 *
 * 菲涅尔的入射角余弦因此是 `dot(normal, view)`，**不加负号**（BUG-0119 的形态）。
 */
object WaterShading {

    /** 水的折射率 1.33 对应的垂直入射反射率（Schlick 的 `F0`）。 */
    const val SCHLICK_F0: Double = 0.02

    /**
     * 深度吸收的特征长度（米）：`depth01 = 1 − exp(−depthM / 这个值)`。
     *
     * 220 m 与 GLSL 的 `PS_WATER_ABSORPTION_M` 同值。含义是"约 220 m 深处已经看不出底色"，
     * 它决定浅海带有多宽（地球大陆架约 200 m 量级），不是物理吸收系数。
     */
    const val DEPTH_ABSORPTION_M: Double = 220.0

    /** 浅水色（线性空间）：偏青的亮蓝，接近 GLSL 的 `shallowWater`。 */
    const val SHALLOW_RED: Double = 0.06
    const val SHALLOW_GREEN: Double = 0.22
    const val SHALLOW_BLUE: Double = 0.26

    /** 深水色（线性空间）：几乎黑蓝，保证"深"读得出来。 */
    const val DEEP_RED: Double = 0.012
    const val DEEP_GREEN: Double = 0.055
    const val DEEP_BLUE: Double = 0.095

    /** 水体亮度里来自天空的最低份额：背光面也要能看见水，不能全黑。 */
    const val SUN_UP_FLOOR: Double = 0.55

    /** 太阳高度对水体亮度的贡献（与 [SUN_UP_FLOOR] 相加为 1）。 */
    const val SUN_UP_GAIN: Double = 0.45

    /** 日照直反射的窄叶指数：只有很平的水面才出现那条亮带。 */
    const val SPECULAR_EXPONENT: Double = 300.0

    /** 日照直反射强度（GLSL 同值）。 */
    const val SPECULAR_GAIN: Double = 8.0

    /** 碎光的宽叶指数：指数小 → 一块水面里多处发亮，读作"碎光"。 */
    const val GLITTER_EXPONENT: Double = 30.0

    /** 碎光强度（GLSL 同值）；再乘调用方的波浪强度倍率。 */
    const val GLITTER_GAIN: Double = 0.45

    /** 泡沫色（线性空间）：偏冷的白，不用纯白以免过曝。 */
    const val FOAM_RED: Double = 0.92
    const val FOAM_GREEN: Double = 0.95
    const val FOAM_BLUE: Double = 0.97

    /** 泡沫最多盖掉多少水色（0.75 与 GLSL 同值）：留一点水色，泡沫才"贴在水上"。 */
    const val FOAM_MAX_SHARE: Double = 0.75

    /** 水体颜色的深度曲线指数：0.45 让"变深"来得比线性更早（GLSL 同值）。 */
    const val DEPTH_CURVE_EXPONENT: Double = 0.45

    /**
     * 波法线的最大倾角（弧度）。
     *
     * 0.055 rad ≈ 3.2°：再大高光就散成一片噪点（远处纹素地距大，波纹本来就该被滤掉），
     * 再小则碎光看不出来。它乘调用方的 `waveStrength`。
     */
    const val WAVE_TILT_RADIANS: Double = 0.055

    /**
     * 波纹的特征波长（米）：纹素地距超过它，波纹权重按 `1 / (1 + 足迹 / 波长)` 衰减。
     *
     * 2.5 km 不是"海浪波长"（那是几十米），而是"在这个纹素尺度上还看得出的起伏"——
     * CPU 光栅的纹素地距从几十米到几公里，海浪级别必然走样，所以只保留能读出来的那一档。
     */
    const val WAVE_WAVELENGTH_M: Double = 2500.0

    /** 两条波纹的方向相位系数：互质，避免叠加成规则条纹。 */
    private const val WAVE_PHASE_A: Double = 3.7
    private const val WAVE_PHASE_B: Double = 2.3

    /**
     * 这一格是不是**液态海面**（T2 CPU 光栅的唯一判海入口）。
     *
     * 三个条件缺一都会把干天体画成海（BUG-0142 火星整片深水、BUG-0151 撒哈拉被细节噪声压到
     * 基准面以下），所以判海只留这一个函数，调用方不许自己写比较：
     *
     * 1. `hasLiquidWater`：这颗星有没有液态水（`BodyScale.climate` → `TerrainHeightField`，
     *    与 T3 片元的同名端口同源）；
     * 2. `seaLevel > 0`：海平面本身要在海面以上（`seaLevel = 0` 是"干天体"的既有表达）；
     * 3. `heightRatio < seaLevel`：**与色板同一个判据** —— 色板用这条画洋面，
     *    若这里改用 `heightM < 0`，每条海岸线上都会出现"色板说是水、着色说是地"的窄带。
     *
     * @param heightRatio 该点的归一化高程（`heightM / amplitudeM`）
     * @param seaLevel 该天体的归一化海平面（`PlanetAppearance.seaLevel`，0–1）
     * @param hasLiquidWater 该天体是否有液态水海洋
     * @return `true` = 走水面着色
     */
    fun isSea(heightRatio: Double, seaLevel: Double, hasLiquidWater: Boolean): Boolean {
        if (!hasLiquidWater) return false
        if (!(seaLevel > 0.0)) return false
        return heightRatio < seaLevel
    }

    /**
     * 菲涅尔反射率（Schlick 近似）。
     *
     * @param cosTheta 入射角余弦 = `dot(水面法线, 命中点→眼睛)`，取值 0–1（内部钳位）
     * @return 反射占比：正对水面 [SCHLICK_F0]（0.02，看得见水体），掠射 → 1（镜面天空）
     */
    fun fresnelOf(cosTheta: Double): Double {
        val c = cosTheta.coerceIn(0.0, 1.0)
        return SCHLICK_F0 + (1.0 - SCHLICK_F0) * (1.0 - c).pow(5.0)
    }

    /**
     * 深度饱和比。
     *
     * @param depthM 水面以下的深度（米，≥ 0；负值按 0 处理）
     * @return 0 = 岸线（看得见底），1 = 深到看不见底
     */
    fun depthSaturation01(depthM: Double): Double {
        if (!(depthM > 0.0) || !depthM.isFinite()) return 0.0
        return 1.0 - exp(-depthM / DEPTH_ABSORPTION_M)
    }

    /**
     * 波浪扰动后的水面法线（解析波纹，两条不同方向）。
     *
     * ## 为什么不是噪声
     *
     * GLSL 那条路的 `psWaveNormal` 要一张多频噪声表 + 足迹滤波；CPU 光栅的纹素地距跨三个数量级，
     * 把那张表搬过来还要再写一遍滤波。这里用两条解析波纹，**可达目的**（高光沿太阳方向碎开），
     * 且完全可单测。详见类注释「唯一不逐位对齐的一处」。
     *
     * @param out 写入单位法线（长度 1）；调用方复用同一个数组
     * @param normalX/Y/Z 未扰动的水面法线（≈ 径向，单位）
     * @param hitX/Y/Z 命中点的单位方向（天体坐标系）：用来给波纹定相位
     * @param footprintM 一个纹素覆盖的米数：越大波纹越弱（防远处闪烁）
     * @param waveStrength 波浪强度倍率（0 = 平静如镜）
     */
    fun waveNormalInto(
        out: DoubleArray,
        normalX: Double,
        normalY: Double,
        normalZ: Double,
        hitX: Double,
        hitY: Double,
        hitZ: Double,
        footprintM: Double,
        waveStrength: Double,
    ) {
        val strength = waveStrength.coerceIn(0.0, 4.0)
        if (strength <= 0.0) {
            out[0] = normalX
            out[1] = normalY
            out[2] = normalZ
            return
        }
        // 切空间：任取一个与法线不平行的轴做叉积（|n.y| 接近 1 时换 X 轴，避免退化）
        val helperX = if (abs(normalY) > 0.9) 1.0 else 0.0
        val helperY = if (abs(normalY) > 0.9) 0.0 else 1.0
        val tangentX = normalY * 0.0 - normalZ * helperY
        val tangentY = normalZ * helperX - normalX * 0.0
        val tangentZ = normalX * helperY - normalY * helperX
        val tangentLength = sqrt(tangentX * tangentX + tangentY * tangentY + tangentZ * tangentZ)
        if (tangentLength < 1e-12) {
            out[0] = normalX
            out[1] = normalY
            out[2] = normalZ
            return
        }
        val t1x = tangentX / tangentLength
        val t1y = tangentY / tangentLength
        val t1z = tangentZ / tangentLength
        // 第二条切向 = n × t1（右手系，保证两条波方向垂直）
        val t2x = normalY * t1z - normalZ * t1y
        val t2y = normalZ * t1x - normalX * t1z
        val t2z = normalX * t1y - normalY * t1x

        val phaseA = WAVE_PHASE_A * (hitX * t1x + hitY * t1y + hitZ * t1z) * 6.2831853
        val phaseB = WAVE_PHASE_B * (hitX * t2x + hitY * t2y + hitZ * t2z) * 6.2831853
        // 足迹滤波：纹素比波长大就淡出（远处不闪）
        val filtered = 1.0 / (1.0 + (if (footprintM.isFinite()) max(footprintM, 0.0) else 0.0) / WAVE_WAVELENGTH_M)
        val tiltA = WAVE_TILT_RADIANS * strength * filtered * cos(phaseA)
        val tiltB = WAVE_TILT_RADIANS * strength * filtered * cos(phaseB * 1.7)
        val gx = t1x * tiltA + t2x * tiltB
        val gy = t1y * tiltA + t2y * tiltB
        val gz = t1z * tiltA + t2z * tiltB
        val nx = normalX + gx
        val ny = normalY + gy
        val nz = normalZ + gz
        val length = sqrt(nx * nx + ny * ny + nz * nz)
        if (length < 1e-12) {
            out[0] = normalX
            out[1] = normalY
            out[2] = normalZ
            return
        }
        out[0] = nx / length
        out[1] = ny / length
        out[2] = nz / length
    }

    /**
     * 水面颜色（线性空间，未色调映射）。
     *
     * 与 GLSL `psShadeWater` 同序：菲涅尔混天空 → 加日照直反射与碎光 → 混泡沫。
     *
     * @param out 写入结果（0–1 线性）
     * @param normalX/Y/Z 水面法线（已含波法线扰动，单位）
     * @param viewX/Y/Z 命中点 → 眼睛（单位）
     * @param sunX/Y/Z 命中点 → 主星（单位）
     * @param depthM 水面以下深度（米）
     * @param foam 近岸泡沫强度 0–1（0 = 不画）
     * @param waveStrength 波浪强度倍率（1 = 常态）
     * @param skyZenithRed/Green/Blue 天顶方向的天光色（线性）
     * @param skyHorizonRed/Green/Blue 地平线方向的天光色（线性）
     * @param distanceM 该纹素离眼睛的距离（米）。与 [AerialPerspective] 一起决定远景雾
     * @param viewDistanceM 本带视距（米，T2 取地平线距离）。`0` = 不雾化（离线单测的默认值）
     */
    fun shadeInto(
        out: MutableLinearRgb,
        normalX: Double,
        normalY: Double,
        normalZ: Double,
        viewX: Double,
        viewY: Double,
        viewZ: Double,
        sunX: Double,
        sunY: Double,
        sunZ: Double,
        depthM: Double,
        foam: Double,
        waveStrength: Double,
        skyZenithRed: Double,
        skyZenithGreen: Double,
        skyZenithBlue: Double,
        skyHorizonRed: Double,
        skyHorizonGreen: Double,
        skyHorizonBlue: Double,
        distanceM: Double = 0.0,
        viewDistanceM: Double = 0.0,
    ) {
        // 入射角余弦：`view` 是"命中点 → 眼睛"，与朝外的法线同侧，直接点乘（BUG-0119）
        val cosTheta = (normalX * viewX + normalY * viewY + normalZ * viewZ).coerceIn(0.0, 1.0)
        val fresnel = fresnelOf(cosTheta)

        // 反射的天空：正对水面反射天顶（深），掠射反射地平线（亮）
        val skyRed = skyHorizonRed + (skyZenithRed - skyHorizonRed) * cosTheta
        val skyGreen = skyHorizonGreen + (skyZenithGreen - skyHorizonGreen) * cosTheta
        val skyBlue = skyHorizonBlue + (skyZenithBlue - skyHorizonBlue) * cosTheta

        // 水体颜色：按深度吸收，浅处见底、深处转深蓝
        val depth01 = depthSaturation01(depthM).pow(DEPTH_CURVE_EXPONENT)
        val sunUp = max(sunY, 0.0)
        val bodyLight = SUN_UP_FLOOR + SUN_UP_GAIN * sunUp
        val bodyRed = (SHALLOW_RED + (DEEP_RED - SHALLOW_RED) * depth01) * bodyLight
        val bodyGreen = (SHALLOW_GREEN + (DEEP_GREEN - SHALLOW_GREEN) * depth01) * bodyLight
        val bodyBlue = (SHALLOW_BLUE + (DEEP_BLUE - SHALLOW_BLUE) * depth01) * bodyLight

        // 半程向量：光源与视线都从表面朝外，所以是相加（BUG-0119）
        val halfX = sunX + viewX
        val halfY = sunY + viewY
        val halfZ = sunZ + viewZ
        val halfLength = sqrt(halfX * halfX + halfY * halfY + halfZ * halfZ)
        val nDotH =
            if (halfLength < 1e-12) {
                0.0
            } else {
                val hx = halfX / halfLength
                val hy = halfY / halfLength
                val hz = halfZ / halfLength
                max(normalX * hx + normalY * hy + normalZ * hz, 0.0)
            }
        val strength = waveStrength.coerceIn(0.0, 4.0)
        val specular = nDotH.pow(SPECULAR_EXPONENT) * SPECULAR_GAIN
        val glitter = nDotH.pow(GLITTER_EXPONENT) * GLITTER_GAIN * strength

        var red = bodyRed + (skyRed - bodyRed) * fresnel
        var green = bodyGreen + (skyGreen - bodyGreen) * fresnel
        var blue = bodyBlue + (skyBlue - bodyBlue) * fresnel
        // 高光偏暖（太阳色温），与冷色水形成对比
        red += (specular + glitter) * 1.0
        green += (specular + glitter) * 0.95
        blue += (specular + glitter) * 0.85

        // 近岸泡沫：白色薄带，强度由调用方的噪声打碎，不是一圈平滑的白边
        val foamShare = foam.coerceIn(0.0, 1.0) * FOAM_MAX_SHARE
        red += (FOAM_RED - red) * foamShare
        green += (FOAM_GREEN - green) * foamShare
        blue += (FOAM_BLUE - blue) * foamShare

        // 远景雾化：与陆地同一条曲线、同一个天空色（[AerialPerspective] 是唯一真值）。
        // 放在最后：高光与泡沫也必须被雾吃掉，否则地平线附近会留下一条"亮到不自然"的水带。
        val haze = DistanceHaze.shareOf(distanceM, viewDistanceM)
        if (haze > 0.0) {
            red += (skyHorizonRed - red) * haze
            green += (skyHorizonGreen - green) * haze
            blue += (skyHorizonBlue - blue) * haze
        }

        out.set(
            red.coerceIn(0.0, 1.0).toFloat(),
            green.coerceIn(0.0, 1.0).toFloat(),
            blue.coerceIn(0.0, 1.0).toFloat(),
        )
    }
}
