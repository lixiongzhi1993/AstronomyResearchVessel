package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.max
import kotlin.math.sqrt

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

    /** 有大气时的环境光占比（§5.5 的 AMBIENT）**满昼值**。 */
    const val AMBIENT_WITH_ATMOSPHERE = 0.30f

    /** 无大气时的环境光占比。更低 ⇒ 明暗面对比更强，读起来像"没有散射的空气"。 */
    const val AMBIENT_AIRLESS = 0.22f

    /**
     * 夜面环境光（有大气）：气辉 + 星光散射的天光地板。
     *
     * 2026-11-24 起环境光不再是常量：太阳落到地平线以下就没有天光（见 [ambientOf]）。
     * 这个值决定"夜里能看清多少地面" —— 0 会变成纯黑，0.30 就是改之前那种
     * "夜面地面和正午一样亮"。
     *
     * **2026-12-11 从 0.06 抬到 0.10**（用户反馈"舷窗里地形是纯黑剪影"）：
     * 0.06 时脚下只剩 (4, 2, 1)/255，与夜空底色（约 38/255）之间没有可读的层次。
     * 0.10 正好是满昼的 1/3 —— 保住 `SurfaceAmbientBySunTest` 里那条
     * "夜面地板不得高于白昼 1/3"的不变式（"夜面地面和正午一样亮"是这个缺陷的历史形态），
     * 同时把地面从纯黑抬到"能看出轮廓与配色"。
     *
     * 与 `terrainChunk.glsl` 的 `TC_AMBIENT_NIGHT_WITH_ATMOSPHERE` 同值（结构锁保证）。
     */
    const val AMBIENT_NIGHT_WITH_ATMOSPHERE = 0.10f

    /**
     * 夜面环境光（无大气）：只剩星光。
     *
     * 比 [AMBIENT_NIGHT_WITH_ATMOSPHERE] 更低，因为无大气天体的夜空本身近黑
     * （`AtmosphereSky.NIGHT_SKY`，屏幕上 ≤ 2/255），地面不该比自己的天空更亮。
     */
    const val AMBIENT_NIGHT_AIRLESS = 0.03f

    /** 环境光开始衰减的太阳仰角正弦（−0.22 ≈ 地平线下 12.7°）。与 GLSL `TC_AMBIENT_SUN_LOW` 同值。 */
    const val AMBIENT_SUN_LOW = -0.22

    /** 环境光到达满值的太阳仰角正弦（+0.22 ≈ 地平线上 12.7°）。与 GLSL `TC_AMBIENT_SUN_FULL` 同值。 */
    const val AMBIENT_SUN_FULL = 0.22

    /**
     * 方向向量长度的下限：低于它按"没有主星 / 方向未定义"处理。
     *
     * 为什么是 1e-12 而不是 0：`sunDirection` 有时来自归一化后的 double 计算，
     * 理论上不会恰好为 0，但比较平方长度比比较向量相等更省，也不需要精确语义 ——
     * 长度 < 1e-6 的方向在天体坐标系里已经没有任何意义。
     */
    private const val NO_STAR_EPSILON = 1e-12

    /** 漫反射占比（§5.5 的 DIFFUSE）。 */
    const val DIFFUSE = 0.70f

    /**
     * 雾在 `本带视距 × 该比例` 处才开始起雾，到 `× 1.0` 完全饱和（两侧同值，见 GLSL 的
     * `TC_HAZE_START_FRACTION` / `TC_HAZE_FULL_FRACTION`）。
     *
     * 2026-11-17 晚改：原值是 `0.6` 的单一线性比例，即从 0 m 起就吃雾、`0.6 × 视距` 饱和。
     * 贴地时本带视距只有 0.97 km，于是 300 m 处已糊掉 51%，屏幕上唯一有结构的中近景被抹平。
     * 现在改成"近处完全不吃雾、只在带边缘收边"。
     */
    const val HAZE_START_FRACTION = 0.55

    /** 雾完全饱和的位置（`本带视距 × 该比例`）：与地形带最外缘重合，交界处无"世界尽头"。 */
    const val HAZE_FULL_FRACTION = 1.0

    /** 无大气时的"天空色"是黑的：远山直接收敛到星空的底色（与穹顶夜面色同一份常量）。 */
    private val SKY_AIRLESS = AtmosphereSky.NIGHT_SKY

    // —— 色带（按 h/amp 的归一化高度，-1 = 最低处，+1 = 最高处）——
    //
    // 2026-11-16 起，色带**不再写在本文件里**：它来自 `celestial.appearance.PlanetAppearance`
    // 的 `palette` 与 `seaLevel`（ADR-0021 的替换口径 —— 旧的外观生成管线已删除）。
    // 这里只保留"高度 → 色板分段"的插值方式，颜色本身一律由外观配方给出。

    /**
     * 生物群系底色（未受光）。
     *
     * 高度按 [PlanetAppearance.seaLevel] 分成水域与陆地两段：
     *
     * | 高度 | 取色 |
     * | --- | --- |
     * | `h01 < seaLevel` | 色板第 0 → 1 段之间插值（深海 → 浅海 / 深盆 → 浅盆） |
     * | `h01 ≥ seaLevel` | 色板第 2 段起到最后一段等分插值（低地 → 高地 → 峰顶） |
     *
     * 陆地刻意不从第 1 段起：那一档在类地色板里是"浅海"、在荒漠色板里是"浅盆"，
     * 站在地面上会看到整片海蓝色（2026-11-16 离线预览实测过）。
     *
     * @param heightRatio `h / amp`，范围 [−1,1]
     * @param appearance 外观配方（色板 / 海平面的唯一来源）
     */
    fun biomeColor(heightRatio: Double, appearance: PlanetAppearance): LinearRgb {
        val out = MutableLinearRgb()
        biomeColorInto(heightRatio, appearance, out)
        return out.toLinearRgb()
    }

    /**
     * [biomeColor] 的**零分配版本**：结果写进复用容器。
     *
     * 与 [biomeColor] 是同一个实现（不可变版本就是转发到这里），所以色带不会分叉。
     *
     * @param heightRatio `h / amp`，范围 [−1,1]
     * @param appearance 外观配方（色板 / 海平面的唯一来源）
     * @param out 写入底色（复用容器，调用方自备）
     */
    fun biomeColorInto(
        heightRatio: Double,
        appearance: PlanetAppearance,
        out: MutableLinearRgb,
    ) {
        val palette = appearance.palette
        val highest = palette.size - 1
        val height01 = ((heightRatio.coerceIn(-1.0, 1.0) + 1.0) * 0.5)
        val seaLevel = appearance.seaLevel.coerceIn(0.0, 1.0)
        // 陆地一律从色板第 2 段起：第 1 段在岩石 / 荒漠色板里是"浅盆"，在类地色板里是"浅海"，
        // 两者都不是玩家站在地面上该看到的颜色（2026-11-16 离线预览实测：
        // 5 m 视场里整片地表是 RGB(12..19, 50..68, 82..110) 的浅海蓝 —— 站在山上像站在海里）。
        val lowestLandIndex = 2
        val landBands = highest - lowestLandIndex + 1
        if (landBands <= 0) {
            writePalette(palette[highest], out)
            return
        }
        if (height01 < seaLevel) {
            val depth = (height01 / seaLevel).coerceIn(0.0, 1.0)
            lerpPalette(palette[0], palette[minOf(1, highest)], depth, out)
            return
        }
        val land = ((height01 - seaLevel) / (1.0 - seaLevel).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
        val scaled = land * landBands
        val band = scaled.toInt().coerceIn(0, landBands - 1)
        val local = (scaled - band).coerceIn(0.0, 1.0)
        val from = palette[lowestLandIndex + band]
        val to = palette[minOf(lowestLandIndex + band + 1, highest)]
        lerpPalette(from, to, local, out)
    }

    /** 把外观色板的一段写进复用容器（双精度 → 单精度只在这里发生）。 */
    private fun writePalette(color: LinearColor, out: MutableLinearRgb) {
        out.set(color.r.toFloat(), color.g.toFloat(), color.b.toFloat())
    }

    /** 色板两段之间的插值（零分配，直接写进 [out]）。 */
    private fun lerpPalette(from: LinearColor, to: LinearColor, fraction: Double, out: MutableLinearRgb) {
        val f = fraction.coerceIn(0.0, 1.0)
        out.set(
            (from.r + (to.r - from.r) * f).toFloat(),
            (from.g + (to.g - from.g) * f).toFloat(),
            (from.b + (to.b - from.b) * f).toFloat(),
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
     * @param viewDistanceM 本带视距（米）。雾从 `0.55 × 视距` 起、到 `1.0 × 视距` 饱和
     * @param hasAtmosphere 影响环境光强度与天空色
     * @param daySky 白昼天空色（按气候档取 [GroundSkyPalette.daySkyOf]）；
     *   默认 [AtmosphereSky.DAY_SKY]（温带）
     */
    fun shade(
        biome: LinearRgb,
        normal: DoubleVec3,
        sunDirection: DoubleVec3,
        distanceM: Double,
        viewDistanceM: Double,
        hasAtmosphere: Boolean,
        daySky: LinearRgb = AtmosphereSky.DAY_SKY,
        upDirection: DoubleVec3 = normal,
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
            daySky = daySky,
            upX = upDirection.x,
            upY = upDirection.y,
            upZ = upDirection.z,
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
     * @param viewDistanceM 本带视距（米）。雾从 `0.55 × 视距` 起、到 `1.0 × 视距` 饱和
     * @param hasAtmosphere 影响环境光强度与天空色
     * @param out 写入最终颜色（复用容器，调用方自备）
     * @param daySky 白昼天空色（按气候档取 [GroundSkyPalette.daySkyOf]）；
     *   默认 [AtmosphereSky.DAY_SKY]（温带）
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
        daySky: LinearRgb = AtmosphereSky.DAY_SKY,
        upX: Double = normalX,
        upY: Double = normalY,
        upZ: Double = normalZ,
    ) {
        // 环境光随当地太阳仰角衰减（2026-11-24）：天顶默认取法线 —— 球面代理 / 地球皮肤 /
        // 程序化球体的顶点法线就是径向方向，这两者本来就相等；地形块与 T2 光栅的
        // "坡"与"天顶"不同，调用方必须显式传锚点方向，否则背阴坡会在白天被判成夜里。
        val ambient = ambientOf(hasAtmosphere, sunUpOf(upX, upY, upZ, sunX, sunY, sunZ))
        val lambert = max(0.0, normalX * sunX + normalY * sunY + normalZ * sunZ).toFloat()
        val lightFactor = ambient + DIFFUSE * lambert
        val sky = if (hasAtmosphere) daySky else SKY_AIRLESS
        val hazeStart = (viewDistanceM * HAZE_START_FRACTION).coerceAtLeast(0.0)
        val hazeFull = (viewDistanceM * HAZE_FULL_FRACTION).coerceAtLeast(hazeStart + 1.0)
        val haze = smoothstep(hazeStart, hazeFull, distanceM)
        // 与 LinearRgb 那条路径同序：先乘光照，再按 haze 向天空色插值，最后钳位
        out.set(
            (biome.red * lightFactor).let { it + (sky.red - it) * haze }.coerceIn(0f, 1f),
            (biome.green * lightFactor).let { it + (sky.green - it) * haze }.coerceIn(0f, 1f),
            (biome.blue * lightFactor).let { it + (sky.blue - it) * haze }.coerceIn(0f, 1f),
        )
    }

    /**
     * 环境光占比：**随当地太阳仰角衰减**（与 GLSL `tcAmbientAt` 逐值一致）。
     *
     * ## 为什么不是常量
     *
     * 环境光代表"天光"（大气散射 + 气辉 + 星光）。把它写成常量 0.30 的后果是
     * 夜面地面和正午一样亮 —— 夜里 `lambert = 0`，`lightFactor` 恒等于 0.30，
     * 逐像素完全均匀（[BUG-0123](../../../../../docs/bugs/BUG-0123-surface-dark-and-flat-when-grounded.md) §14
     * 记录过同一形态）。
     *
     * ## 曲线
     *
     * `sunUp` 在 [AMBIENT_SUN_LOW]（−12.7°）到 [AMBIENT_SUN_FULL]（+12.7°）之间平滑过渡，
     * 两端外各自夹住：**满昼取原值**（白天的画面一格不变），只有晨昏线与夜面变暗。
     *
     * @param hasAtmosphere 有大气 → 天光更强、夜面地板是气辉
     * @param sunUp 当地太阳仰角的正弦 = `dot(当地天顶, 指向主星的方向)`，取值 −1…1
     *   （**不是** `dot(normal, sun)`：用表面法线会把背阴坡在大白天判成夜里）
     * @return 环境光占比（满昼 0.30 / 0.22，夜面 0.12 / 0.03）
     */
    fun ambientOf(hasAtmosphere: Boolean, sunUp: Double): Float {
        val day = if (hasAtmosphere) AMBIENT_WITH_ATMOSPHERE else AMBIENT_AIRLESS
        val night = if (hasAtmosphere) AMBIENT_NIGHT_WITH_ATMOSPHERE else AMBIENT_NIGHT_AIRLESS
        val dayShare = smoothstep(AMBIENT_SUN_LOW, AMBIENT_SUN_FULL, sunUp)
        return night + (day - night) * dayShare
    }

    /**
     * 当地太阳仰角的正弦：`dot(天顶, 指向主星)`。
     *
     * 没有主星（深空天体，`sun` 为零向量）时返回 1（按满昼处理）：那个环境光不是
     * "天光"而是星云 / 星光的常量底，没有昼夜可分，不能因为"太阳在 0 方向"就被砍一半。
     *
     * @param upX 当地天顶（天体坐标系单位向量，通常是顶点 / 锚点的径向方向）
     * @param sunX 指向主星的方向（天体坐标系单位向量；全 0 表示没有主星）
     */
    @Suppress("LongParameterList")
    private fun sunUpOf(upX: Double, upY: Double, upZ: Double, sunX: Double, sunY: Double, sunZ: Double): Double {
        val sunLengthSquared = sunX * sunX + sunY * sunY + sunZ * sunZ
        if (sunLengthSquared < NO_STAR_EPSILON) return 1.0
        val upLength = sqrt(upX * upX + upY * upY + upZ * upZ)
        if (upLength < NO_STAR_EPSILON) return 1.0
        return (upX * sunX + upY * sunY + upZ * sunZ) / (upLength * sqrt(sunLengthSquared))
    }

    /**
     * 三阶 smoothstep（与 GLSL 的 `smoothstep` 同公式）。
     *
     * 片元路径（`terrainChunk.glsl`）与 CPU 顶点色路径（本函数）必须逐值一致，
     * 否则同一块地形在两条路径下雾的浓度不同，A/B 会被误判成"另一种 bug"。
     * `edge1 <= edge0` 时退化为阶跃，避免除零。
     *
     * @param edge0 起雾距离（米）
     * @param edge1 饱和距离（米）
     * @param value 该点离观察者的距离（米）
     * @return `[0, 1]` 的雾权重
     */
    private fun smoothstep(edge0: Double, edge1: Double, value: Double): Float {
        val span = edge1 - edge0
        if (span <= 0.0) return if (value >= edge1) 1f else 0f
        // 2026-12-05 起公式只留 `math.smoothstep` 一份；这里只做 Double → Float 的收口。
        return com.spacetraveler.math.smoothstep(edge0, edge1, value).toFloat()
    }

    /**
     * 背景壳（天空 / 深空）在雾饱和处的颜色，供"收边必须与天空同色"的断言使用（§5.5 末行）。
     *
     * @param hasAtmosphere 有大气 → 该天体的白昼天空色；无大气 → 近黑
     * @param daySky 白昼天空色（按气候档取 [GroundSkyPalette.daySkyOf]）；
     *   默认 [AtmosphereSky.DAY_SKY]（温带）
     */
    fun horizonColor(
        hasAtmosphere: Boolean,
        daySky: LinearRgb = AtmosphereSky.DAY_SKY,
    ): LinearRgb =
        if (hasAtmosphere) daySky else SKY_AIRLESS
}
