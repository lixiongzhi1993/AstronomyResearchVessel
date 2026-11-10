package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.max

/**
 * 把「高度 + 法线 + 距离」算成**顶点色**（`landing-and-terrain.md` §5.5）。
 *
 * ## 为什么必须烘进顶点色
 *
 * 平台**没有雾、没有后期**，`ShaderGraphMaterial` 只能从 asset bundle 加载
 * （`universe-visuals.md` §1.1，aar 全类名核对过）。也就是说运行时拿不到 fog、
 * 拿不到自定义着色器，唯一可用的通道是 `UnlitMaterial` 的逐顶点颜色。
 * 于是：光照 = 顶点色里的 Lambert 项，大气 = 顶点色向天空色收敛，收边 = 顶点色等于天空色。
 *
 * ## 已知弱点（V5，未验证）
 *
 * 顶点色是逐顶点插值的，625 顶点/块的密度下，**极近处（离地 5 m）会看到色带**
 * —— 一块 19 m 的块平均每 0.8 m 一个顶点。是否可接受要真机看（§13 V5）。
 */
object SurfaceColorizer {

    /** 有大气时的环境光占比（§5.5 的 AMBIENT）。 */
    const val AMBIENT_WITH_ATMOSPHERE = 0.30f

    /** 无大气时的环境光占比。更低 ⇒ 明暗面对比更强，读起来像"没有散射的空气"。 */
    const val AMBIENT_AIRLESS = 0.22f

    /** 漫反射占比（§5.5 的 DIFFUSE）。 */
    const val DIFFUSE = 0.70f

    /** 雾化距离相对视距的比例（§5.5 的 `D_haze = 0.6 × 视距`）。 */
    const val HAZE_DISTANCE_FRACTION = 0.6

    /** 有大气时的天空色：远山收敛到这个颜色，看上去像大气。 */
    private val SKY_WITH_ATMOSPHERE = LinearRgb(0.52f, 0.62f, 0.78f)

    /** 无大气时的"天空色"是黑的：远山直接收敛到星空的底色。 */
    private val SKY_AIRLESS = LinearRgb(0.02f, 0.02f, 0.03f)

    // —— 生物群系色带（按 h/amp 的归一化高度，-1 = 最低处，+1 = 最高处）——

    /** 有大气：低处的水体 / 湿地。 */
    private val BIOME_WATER = LinearRgb(0.06f, 0.17f, 0.28f)

    /** 有大气：平原与低缓丘陵。 */
    private val BIOME_PLAIN = LinearRgb(0.17f, 0.30f, 0.14f)

    /** 岩石带（有大气与无大气共用）。 */
    private val BIOME_ROCK = LinearRgb(0.29f, 0.26f, 0.23f)

    /** 高处：雪 / 霜。无大气天体上表现为浅色高反照率岩层。 */
    private val BIOME_SNOW = LinearRgb(0.86f, 0.88f, 0.92f)

    /** 无大气：低地暗色玄武岩。没有水的天体不该出现蓝色。 */
    private val BIOME_BASALT = LinearRgb(0.13f, 0.12f, 0.12f)

    /**
     * 生物群系底色（未受光）。
     *
     * 纯按归一化高度取，是刻意的简化：真正的气候带（纬度、洋流）需要额外噪声层，
     * 而 S2/S3 的验收标准只要求"看起来是一颗有地貌的球"（§10）。
     *
     * @param heightRatio `h / amp`，范围 [−1,1]
     * @param hasAtmosphere 有大气 → 出现水体色；无大气 → 低地是暗玄武岩
     */
    fun biomeColor(heightRatio: Double, hasAtmosphere: Boolean): LinearRgb {
        val out = MutableLinearRgb()
        biomeColorInto(heightRatio, hasAtmosphere, out)
        return out.toLinearRgb()
    }

    /**
     * [biomeColor] 的**零分配版本**：结果写进复用容器。
     *
     * 与 [biomeColor] 是同一个实现（不可变版本就是转发到这里），所以色带不会分叉。
     *
     * @param heightRatio `h / amp`，范围 [−1,1]
     * @param hasAtmosphere 有大气 → 出现水体色；无大气 → 低地是暗玄武岩
     * @param out 写入底色（复用容器，调用方自备）
     */
    fun biomeColorInto(heightRatio: Double, hasAtmosphere: Boolean, out: MutableLinearRgb) {
        val t = heightRatio.coerceIn(-1.0, 1.0).toFloat()
        when {
            t < -0.35f -> copyInto(if (hasAtmosphere) BIOME_WATER else BIOME_BASALT, out)
            t < -0.10f ->
                if (hasAtmosphere) {
                    lerpInto(BIOME_WATER, BIOME_PLAIN, (t + 0.35f) / 0.25f, out)
                } else {
                    lerpInto(BIOME_BASALT, BIOME_ROCK, (t + 0.35f) / 0.25f, out)
                }
            t < 0.30f -> copyInto(if (hasAtmosphere) BIOME_PLAIN else BIOME_ROCK, out)
            t < 0.62f -> copyInto(BIOME_ROCK, out)
            else -> lerpInto(BIOME_ROCK, BIOME_SNOW, (t - 0.62f) / 0.38f, out)
        }
    }

    /** 把不可变色板拷进复用容器（与 `out.set(from)` 同义，仅为可读性）。 */
    private fun copyInto(color: LinearRgb, out: MutableLinearRgb) {
        out.set(color)
    }

    /** [LinearRgb.lerp] 的零分配版本：直接写进 [out]。 */
    private fun lerpInto(from: LinearRgb, to: LinearRgb, fraction: Float, out: MutableLinearRgb) {
        val f = fraction.coerceIn(0f, 1f)
        out.set(
            from.red + (to.red - from.red) * f,
            from.green + (to.green - from.green) * f,
            from.blue + (to.blue - from.blue) * f,
        )
    }

    /**
     * 最终顶点色：`biome × (ambient + diffuse·max(0, n·sun))`，再按距离向天空色收敛。
     *
     * @param biome 底色（[biomeColor]）
     * @param normal 该点的单位法线（天体坐标系）
     * @param sunDirection 指向主星的方向（**单位**向量，天体坐标系）；无主星时传 [DoubleVec3.ZERO]
     *   则只剩环境光（深空天体不该被某个方向照亮）
     * @param distanceM 该点离观察者的距离（米），只用于雾化
     * @param viewDistanceM 本带视距（米）。雾在 `0.6 × 视距` 处饱和
     * @param hasAtmosphere 影响环境光强度与天空色
     */
    fun shade(
        biome: LinearRgb,
        normal: DoubleVec3,
        sunDirection: DoubleVec3,
        distanceM: Double,
        viewDistanceM: Double,
        hasAtmosphere: Boolean,
    ): LinearRgb {
        val biomeCarrier = MutableLinearRgb()
        biomeCarrier.set(biome)
        val out = MutableLinearRgb()
        shadeInto(
            biome = biomeCarrier,
            normalX = normal.x,
            normalY = normal.y,
            normalZ = normal.z,
            sunX = sunDirection.x,
            sunY = sunDirection.y,
            sunZ = sunDirection.z,
            distanceM = distanceM,
            viewDistanceM = viewDistanceM,
            hasAtmosphere = hasAtmosphere,
            out = out,
        )
        return out.toLinearRgb()
    }

    /**
     * [shade] 的**零分配版本**：底色从复用容器读、结果写进复用容器。
     *
     * 与 [shade] 是同一个实现（不可变版本就是转发到这里），所以两带的光照不会分叉。
     *
     * @param biome 底色（复用容器，读；不会被修改）
     * @param normalX/Y/Z 该点的单位法线（天体坐标系）
     * @param sunX/Y/Z 指向主星的方向（**单位**向量，天体坐标系）；全 0 时只剩环境光
     * @param distanceM 该点离观察者的距离（米），只用于雾化
     * @param viewDistanceM 本带视距（米）。雾在 `0.6 × 视距` 处饱和
     * @param hasAtmosphere 影响环境光强度与天空色
     * @param out 写入最终颜色（复用容器，调用方自备）
     */
    @Suppress("LongParameterList")
    fun shadeInto(
        biome: MutableLinearRgb,
        normalX: Double,
        normalY: Double,
        normalZ: Double,
        sunX: Double,
        sunY: Double,
        sunZ: Double,
        distanceM: Double,
        viewDistanceM: Double,
        hasAtmosphere: Boolean,
        out: MutableLinearRgb,
    ) {
        val ambient = if (hasAtmosphere) AMBIENT_WITH_ATMOSPHERE else AMBIENT_AIRLESS
        val lambert = max(0.0, normalX * sunX + normalY * sunY + normalZ * sunZ).toFloat()
        val lightFactor = ambient + DIFFUSE * lambert
        val sky = if (hasAtmosphere) SKY_WITH_ATMOSPHERE else SKY_AIRLESS
        val hazeDistance = (viewDistanceM * HAZE_DISTANCE_FRACTION).coerceAtLeast(1.0)
        val haze = (distanceM / hazeDistance).coerceIn(0.0, 1.0).toFloat()
        // 与 LinearRgb 那条路径同序：先乘光照，再按 haze 向天空色插值，最后钳位
        out.set(
            (biome.red * lightFactor).let { it + (sky.red - it) * haze }.coerceIn(0f, 1f),
            (biome.green * lightFactor).let { it + (sky.green - it) * haze }.coerceIn(0f, 1f),
            (biome.blue * lightFactor).let { it + (sky.blue - it) * haze }.coerceIn(0f, 1f),
        )
    }

    /**
     * 背景壳（天空 / 深空）在雾饱和处的颜色，供"收边必须与天空同色"的断言使用（§5.5 末行）。
     *
     * @param hasAtmosphere 有大气 → 浅蓝；无大气 → 近黑
     */
    fun horizonColor(hasAtmosphere: Boolean): LinearRgb =
        if (hasAtmosphere) SKY_WITH_ATMOSPHERE else SKY_AIRLESS
}
