package com.spacetraveler.universe

import com.spacetraveler.compact.CompactStructureKind
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.star.StarAppearance

/**
 * 一个行星系**中心天体**（恒星 / 中子星 / 黑洞）在窗外该长什么样。
 *
 * ## 为什么需要这一层（2026-11-02）
 *
 * 在此之前只有 `SkyBody.isStar` 一个布尔量，能选的东西只有两样：
 * "有光球"或"没有光球"。抵达黑洞 / 中子星系统时它们被当成"没有光球的发光点"，
 * 于是和其它 impostor 一样画成一张 14° 的纸板（`BodyImpostorMesh` 的文件头写了
 * 12° 以上纸板一眼能看出来）。
 *
 * 现在中心天体一律走**真圆面 + 抵达逼近**（`PortholeSpace.showCenterBodySphere`），
 * 差异就落到了"圆面怎么画"这件事上。三类天体的表面对应三种完全不同的物理：
 *
 * | 类型 | 表面 | 光晕 |
 * | --- | --- | --- |
 * | 恒星 | 光球：米粒组织 + 黑子 + 临边昏暗 | 日冕 |
 * | 中子星 | **平滑**高温表面（没有对流米粒、没有黑子） | 热辐射光晕 |
 * | 黑洞 | **近黑阴影**（不是发光面） | 吸积盘亮环（`AccretionRing`） |
 *
 * ## 2026-11-26：走"圆面贴图"
 *
 * 三类天体最终都画成一张**正对眼睛的圆盘** + 一张烘好的圆面贴图
 * （见 `StarSurfaceDisc` / `StarDisc`）。所以这里不再区分球体细分级别，
 * 也不再有"日珥开关"（那个功能已整层删除，见 `docs/bugs/BUG-0202`）。
 *
 * ## 单位与坐标系
 *
 * 与 [StarAppearance] 一致：颜色是**线性 RGB**，`SkyBody` 的顶点色已经乘过亮度，
 * 这里只在黑洞的阴影上把它压暗（阴影不是发光体，不该跟着盘的温度变亮）。
 *
 * @param style 表面类型（决定光晕贴图与圆面贴图的配方）
 * @param appearance 光球外观（基色 / 种子 / 米粒幅度 / 黑子覆盖率），直接喂给圆面贴图
 * @param glowColor 光晕基色；`null` = 用恒星那套"由光球基色推日冕色"的默认算法。
 *   黑洞给**中性白**：盘的颜色已经烘在贴图里（见 [centerBodySurfaceOf] 的说明）
 */
data class CenterBodySurface(
    val style: CenterBodySurfaceStyle,
    val appearance: StarAppearance,
    val glowColor: LinearRgb?,
) {

    /** 一行说明，写进抵达日志：换了一种天体时能立刻看出表面为什么变了。 */
    fun describe(): String =
        "表面=${style.label} ${appearance.describe()}" +
            (glowColor?.let { " 光晕基色=${"%.2f/%.2f/%.2f".format(it.red, it.green, it.blue)}" } ?: "")
}

/**
 * 中心天体的表面类型。
 *
 * @param label 中文名（日志）
 */
enum class CenterBodySurfaceStyle(val label: String) {

    /** 恒星的光球：米粒 / 黑子 / 临边昏暗，光晕用日冕贴图。 */
    PHOTOSPHERE("光球"),

    /** 中子星的平滑高温表面：没有对流米粒与黑子，光晕仍用日冕贴图（热辐射）。 */
    SMOOTH_COMPACT("平滑高温面"),

    /** 黑洞的阴影：近黑圆面，光晕换成吸积盘亮环。 */
    ACCRETION_SHADOW("吸积盘阴影"),
    ;
}

/**
 * 按天体类型算出一套表面参数。
 *
 * ## 为什么黑洞的阴影是**中性深灰**而不是把天体色压暗
 *
 * 黑洞的 `SkyBody` 颜色来自**吸积盘亮温**（3×10⁵ K，`SystemCenterKind`），
 * 压暗之后仍然是蓝白的，画出来是"一颗很暗的蓝星"，读不出"这里什么都看不见"。
 * 阴影在可见光里不发光，所以直接给中性深灰 —— 与盘的颜色无关。
 *
 * @param body 天体（只读 [SkyBody.kind] 与三个颜色分量）
 * @param seed 表面扰动种子（由天体名派生，同一种子同一张表面）
 * @param effectiveTemperatureK 中心天体有效温度（K）。**只影响恒星**的米粒对比度与
 *   黑子覆盖率（见 [StarAppearance.activityOfTemperatureK]）：O/B 型外层是辐射区、
 *   没有对流米粒，M 型的米粒与星斑更强。缺省用太阳温度，因为单测与老调用方没有温度；
 *   生产路径（`PortholeSpace.ensureStarResources`）会传 `system.centerTemperatureK`
 * @return 表面参数；**不是中心天体**（行星 / 星系）时返回 `null` —— 它们不该走真圆面
 */
fun centerBodySurfaceOf(
    body: SkyBody,
    seed: Long,
    effectiveTemperatureK: Double = SUN_EFFECTIVE_TEMPERATURE_K,
): CenterBodySurface? =
    when (body.kind) {
        SkyBodyKind.STAR -> {
            val activity = StarAppearance.activityOfTemperatureK(effectiveTemperatureK)
            CenterBodySurface(
                style = CenterBodySurfaceStyle.PHOTOSPHERE,
                appearance =
                    StarAppearance(
                        baseColor = photosphereColor(body),
                        seed = seed,
                        granulationAmplitude = activity.granulationAmplitude,
                        spotCoverage = activity.spotCoverage,
                    ),
                glowColor = null,
            )
        }

        SkyBodyKind.NEUTRON_STAR ->
            CenterBodySurface(
                style = CenterBodySurfaceStyle.SMOOTH_COMPACT,
                appearance =
                    StarAppearance(
                        baseColor = baseColorOf(body),
                        seed = seed,
                        // 中子星外壳是固态地壳 + 极强磁场，没有对流米粒，也没有黑子。
                        // 给 0 不是"懒得画"，而是画上去就是错的
                        granulationAmplitude = 0f,
                        spotCoverage = 0f,
                    ),
                glowColor = null,
            )

        SkyBodyKind.WHITE_DWARF ->
            CenterBodySurface(
                style = CenterBodySurfaceStyle.SMOOTH_COMPACT,
                appearance =
                    StarAppearance(
                        baseColor = baseColorOf(body),
                        seed = seed,
                        // 白矮星是简并电子气表面，也没有对流米粒与黑子
                        granulationAmplitude = 0f,
                        spotCoverage = 0f,
                    ),
                // 白矮星的日冕**比主序星薄**：子项目按 0.28 的冕流强度出图
                // （`DescentScene.shellSpec`，12 000 K / 频率 18），在父项目里等价于
                // "同一张日冕贴图、基色压到 0.35"。不压的话 7 000 km 的白矮星会顶着一圈
                // 和太阳一样厚的冕流，读起来像"小号太阳"而不是致密残骸。
                glowColor = baseColorOf(body) * WHITE_DWARF_GLOW_SHARE,
            )

        SkyBodyKind.BLACK_HOLE ->
            CenterBodySurface(
                style = CenterBodySurfaceStyle.ACCRETION_SHADOW,
                appearance =
                    StarAppearance(
                        baseColor = LinearRgb(SHADOW_LEVEL, SHADOW_LEVEL, SHADOW_LEVEL),
                        seed = seed,
                        granulationAmplitude = 0f,
                        spotCoverage = 0f,
                    ),
                // 盘的颜色**已经按黑体谱 + 多普勒频移烘进贴图**（`AccretionDiskLight`），
                // 这里传中性白：再乘一道天体色会把朝向侧的蓝白与背离侧的橙红洗成同一个色调。
                // 天体色仍然通过 `SkyBody` 影响 impostor 那一层（远处看到的点）
                glowColor = ACCRETION_GLOW_TINT,
            )

        SkyBodyKind.PLANET, SkyBodyKind.GALAXY -> null
    }

/** 恒星色按峰值归一化，保持同一谱型在各级细节下的色调。 */
private fun photosphereColor(body: SkyBody): LinearRgb {
    // 天球颜色取自 kelvinToRgb（显示 sRGB），光球烘焙及贴近着色在线性空间进行。
    fun decode(channel: Float): Float {
        val value = channel.coerceIn(0f, 1f)
        return if (value <= 0.04045f) value / 12.92f else Math.pow((value + 0.055) / 1.055, 2.4).toFloat()
    }
    return LinearRgb(decode(body.red), decode(body.green), decode(body.blue)).withBrightness(PHOTOSPHERE_BRIGHTNESS)
}

private fun baseColorOf(body: SkyBody): LinearRgb =
    LinearRgb(body.red, body.green, body.blue).withBrightness(PHOTOSPHERE_BRIGHTNESS)

/**
 * 光球基色的亮度归一化系数。
 *
 * 1.0 = 峰值拉到满：抵达时中心天体是画面里最亮的东西，压暗反而像"远处的灰点"。
 */
private const val PHOTOSPHERE_BRIGHTNESS = 1f

/**
 * 缺省的中心天体有效温度（K）：太阳。
 *
 * 单测与"没有温度来源"的调用方走这一档，结果与 2026-11-26 之前完全一致
 * （太阳档的米粒 0.35 / 黑子 0.06 就是旧常量值）。
 */
private const val SUN_EFFECTIVE_TEMPERATURE_K = 5_772.0

/**
 * 黑洞阴影的亮度（线性 RGB 三通道相同）。
 *
 * 0.02 是"接近纯黑但仍能被深度遮挡判断为非透明"的量级：纯 0 在加法混合的
 * 邻接层上偶尔会被当成"没画"（背景星透过来）。
 */
private const val SHADOW_LEVEL = 0.02f

/**
 * 吸积盘光晕的基色：**中性白**。
 *
 * 颜色不能在这里给 —— 盘面的蓝白 / 橙红色差来自 `g⁴` 亮度与 `g` 色温的逐像素变化
 * （朝观察者运动的一侧蓝移、背离侧红移），已经由 `createBlackHoleLensTexture`
 * 烘进贴图。材质基色只负责整体亮度（脉动也乘在它上面），所以取白。
 */
private val ACCRETION_GLOW_TINT = LinearRgb(1f, 1f, 1f)

/**
 * 白矮星日冕相对主序星的亮度比例。
 *
 * 0.35：子项目的白矮星冕流强度是 0.28（主序星 0.8 以上），压到这一档后
 * 7 000 km 的白矮星只有一圈很薄的亮边，与"小而热"的致密残骸读法一致。
 */
private const val WHITE_DWARF_GLOW_SHARE = 0.35f

/**
 * 窗外天体类型 → 结构尺度类型（是否画射流、包络多大）。
 *
 * 行星 / 星系没有"结构层"，按本体处理（[CompactStructureKind.MAIN_SEQUENCE] 的
 * 包络是 1.0）；它们本来也不会走到中心天体的构图路径。
 *
 * @param kind 窗外天体类型
 */
fun compactStructureKindOf(kind: SkyBodyKind): CompactStructureKind =
    when (kind) {
        SkyBodyKind.STAR -> CompactStructureKind.MAIN_SEQUENCE
        SkyBodyKind.NEUTRON_STAR -> CompactStructureKind.NEUTRON_STAR
        SkyBodyKind.WHITE_DWARF -> CompactStructureKind.WHITE_DWARF
        SkyBodyKind.BLACK_HOLE -> CompactStructureKind.BLACK_HOLE
        SkyBodyKind.PLANET, SkyBodyKind.GALAXY -> CompactStructureKind.MAIN_SEQUENCE
    }

/**
 * 行星系中心类型 → 结构尺度类型。
 *
 * 与 [compactStructureKindOf] 分成两个重载，而不是让 `SystemCenterKind` 反过来依赖
 * `SkyBodyKind`：两套枚举各自在数据层与渲染层使用，映射只在这里出现一次。
 *
 * @param kind 中心天体类型
 */
fun compactStructureKindOf(kind: SystemCenterKind): CompactStructureKind =
    when (kind) {
        SystemCenterKind.STAR -> CompactStructureKind.MAIN_SEQUENCE
        SystemCenterKind.NEUTRON_STAR -> CompactStructureKind.NEUTRON_STAR
        SystemCenterKind.WHITE_DWARF -> CompactStructureKind.WHITE_DWARF
        SystemCenterKind.BLACK_HOLE -> CompactStructureKind.BLACK_HOLE
    }
