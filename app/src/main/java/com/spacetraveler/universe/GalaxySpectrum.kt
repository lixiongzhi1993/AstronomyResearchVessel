package com.spacetraveler.universe

/**
 * 星系的**恒星族配色**：核球偏红、旋臂偏蓝、HII 结偏粉。
 *
 * ## 为什么星系不能用一个 tint
 *
 * 真实星系里同一个天体的不同区域来自**不同年龄的恒星**：
 *
 * | 区域 | 恒星年龄 | 有效色温 | 观感 |
 * | --- | --- | --- | --- |
 * | 核球 / 椭圆星系本体 / 棒 | 80–120 亿年，几乎只剩 G/K 巨星 | ≈ 4800 K | 偏黄红 |
 * | 盘面臂间 | 混合（老星为主 + 少量年轻星） | ≈ 6000 K | 近白 |
 * | 旋臂 | 年轻 O/B 星 + 电离氢区 | ≈ 12 000 K | 偏蓝白 |
 * | HII 团块 | 电离氢的发射线（Hα / [O III]） | 谱线（见 [NebulaSpectrum]） | 粉 |
 *
 * 于是"一个星系什么颜色"取决于**它各部分的亮度配比**，而不是类型码。
 * 椭圆星系几乎没有年轻星 → 整块偏红；晚型旋涡的旋臂亮 → 整体偏蓝。
 *
 * ## 链路（与恒星色完全同一条尾巴）
 *
 * ```
 * 每一部分的光 = 黑体谱（4800 K / 12 000 K）或发射线谱（HII）
 *   ↓ 按 GalaxyStructure 的分项**线性加权**（线性 XYZ 可加，编码后的 sRGB 不可加）
 * XYZ → 归一化（最亮通道 = 1）→ sRGB 编码   ← 与 StarColor / NebulaSpectrum 共用
 * ```
 *
 * 在线性空间加权是必须的：两个亮度不同的光源叠加，人眼看到的是**光通量相加**，
 * 若直接混编码值，蓝色旋臂会把红色核球"洗成灰"（编码空间不是线性可加的）。
 *
 * ## 权重从哪来
 *
 * 权重是**文献里的定性配比**，不是逐星系测量：星表没有"恒星族占比"这一列
 * （依据：`docs/design/sky-generation-research.md` §5.3、Hubble 序列的定性特征）。
 * 数值集中在本文件底部，改一处就整体改，便于以后按真机观感调。
 */
internal object GalaxySpectrum {

    /**
     * 核球 / 椭圆星系（[GalaxyStructure.bulge]）的老星族色温。
     *
     * 4800 K：G/K 型巨星的典型有效温度，也是椭圆星系积分光谱的常见估计区间（4500–5200 K）。
     */
    private const val OLD_POPULATION_KELVIN = 4800f

    /**
     * 旋臂（[GalaxyStructure.arm]）的年轻星族色温。
     *
     * 12 000 K：A 型为主、混 B 型；再高（>20 000 K）会把旋臂染成明显的青蓝，
     * 真实照片里旋臂更接近"冷白偏蓝"。
     */
    private const val YOUNG_POPULATION_KELVIN = 12000f

    /** 核球里年轻星的残余占比（真实核球并非 100% 老星，但很低）。 */
    private const val BULGE_YOUNG_SHARE = 0.06f

    /** 臂间盘面里年轻星的占比（老星为主）。 */
    private const val DISC_YOUNG_SHARE = 0.30f

    /** 旋臂里年轻星的占比（年轻星主导）。 */
    private const val ARM_YOUNG_SHARE = 0.65f

    /**
     * HII 团块的权重：以 [GalaxyStructure.knot] 为基准再乘这个系数。
     *
     * 取 0.55 让团块在臂上"点得出来"却不成片：真实星系里 HII 区只占臂上很小一段，
     * 权重给到 1.0 会把整条臂染粉。
     */
    private const val KNOT_WEIGHT = 0.55f

    /** 老星族 / 年轻星族的 XYZ（惰性算一次：每格 4096 个像素都要用）。 */
    private val oldPopulationXyz: FloatArray by lazy { unitLuminanceXyz(blackbodyXyz(OLD_POPULATION_KELVIN)) }

    /** 见 [oldPopulationXyz]。 */
    private val youngPopulationXyz: FloatArray by lazy { unitLuminanceXyz(blackbodyXyz(YOUNG_POPULATION_KELVIN)) }

    /** HII 团块的 XYZ（同样归一化到单位亮度）。 */
    private val hiiXyz: FloatArray by lazy { unitLuminanceXyz(NebulaSpectrum.hiiRegionXyz()) }

    /**
     * 把任意尺度的 XYZ 归一化到 **Y = 1**。
     *
     * ## 为什么必须归一化
     *
     * [blackbodyXyz] 返回的是**绝对**三刺激值：普朗克谱的辐射总量随 `T⁴` 增长，
     * 所以 12 000 K 的 XYZ 比 4800 K 大一个量级还多。直接按"光照占比"加权的话，
     * 旋臂 6% 的权重会压过核球的 94% —— 结果是**所有星系都变成蓝的**（实测踩过：
     * 4800 K 算出来是 (0.89, 0.89, 1.00)）。
     *
     * 归一化到 Y = 1 之后，权重才真的是"这部分贡献多少光"，
     * 与色调无关（色调由 X/Z 与 Y 的比例给出）。
     *
     * @param xyz 任意尺度的 `[X, Y, Z]`
     * @return 归一化后的 `[X, Y, Z]`，`Y = 1`
     */
    private fun unitLuminanceXyz(xyz: FloatArray): FloatArray {
        val luminance = xyz[1]
        if (luminance <= 0f) return floatArrayOf(1f, 1f, 1f)
        return floatArrayOf(xyz[0] / luminance, 1f, xyz[2] / luminance)
    }

    /**
     * 一个星系格在某坐标处的**显示色度**。
     *
     * @param structure 该坐标处各部分的相对强度（[deepSkyGalaxyStructure] 的输出）
     * @return 显示编码的 sRGB，最亮通道恰为 1；全空结构退化成白色
     */
    fun colorOf(structure: GalaxyStructure): Triple<Float, Float, Float> {
        if (structure.isEmpty) return Triple(1f, 1f, 1f)
        val oldWeight =
            (1f - BULGE_YOUNG_SHARE) * structure.bulge +
                (1f - DISC_YOUNG_SHARE) * structure.disc +
                (1f - ARM_YOUNG_SHARE) * structure.arm
        val youngWeight =
            BULGE_YOUNG_SHARE * structure.bulge +
                DISC_YOUNG_SHARE * structure.disc +
                ARM_YOUNG_SHARE * structure.arm
        val knotWeight = KNOT_WEIGHT * structure.knot

        val xyz = FloatArray(3)
        for (channel in 0..2) {
            xyz[channel] =
                oldWeight * oldPopulationXyz[channel] +
                    youngWeight * youngPopulationXyz[channel] +
                    knotWeight * hiiXyz[channel]
        }
        val encoded = xyzToEncodedSrgb(xyz)
        return Triple(encoded[0], encoded[1], encoded[2])
    }

    /**
     * 各部分的**参考色度**（日志与单测用）。
     *
     * 为什么要单独给一组：图集里的颜色是逐像素混出来的，
     * 日志只有打出"核球 = 某色、旋臂 = 某色"才能判断"混出来的是不是心里那个方向"。
     *
     * @return `(核球色, 臂间盘面色, 旋臂色, HII 结色)`，都是显示编码 sRGB
     */
    fun referencePalette(): List<Triple<Float, Float, Float>> =
        listOf(
            colorOf(GalaxyStructure(bulge = 1f, disc = 0f, arm = 0f, knot = 0f)),
            colorOf(GalaxyStructure(bulge = 0f, disc = 1f, arm = 0f, knot = 0f)),
            colorOf(GalaxyStructure(bulge = 0f, disc = 0f, arm = 1f, knot = 0f)),
            colorOf(GalaxyStructure(bulge = 0f, disc = 0f, arm = 0f, knot = 1f)),
        )

    /** 一行配色摘要（日志用）：四个参考色。 */
    fun describePalette(): String {
        val names = listOf("核球", "臂间盘面", "旋臂", "HII结")
        return referencePalette().mapIndexed { index, color ->
            "${names[index]}=${formatChroma(color.first, color.second, color.third)}"
        }.joinToString(" ")
    }
}

/**
 * 把 0–1 的三个分量画成便于横向比较的字符串（日志与断言失败信息用）。
 *
 * @param red 红分量（显示编码 sRGB）
 * @param green 绿分量
 * @param blue 蓝分量
 * @return 形如 `(1.00,0.64,0.92)` 的字符串
 */
internal fun formatChroma(red: Float, green: Float, blue: Float): String =
    "(${"%.2f".format(red)},${"%.2f".format(green)},${"%.2f".format(blue)})"

/**
 * 显示编码 sRGB 的感知亮度（Rec. 709 权重）。
 *
 * 用途：图集已经把**色度**烘进贴图之后，顶点色只该承担亮度。
 * 程序化星系原本带一个逐星系的 tint（装饰性），把它压成等效灰阶才不会与贴图颜色打架。
 *
 * @param red 红分量（显示编码）
 * @param green 绿分量
 * @param blue 蓝分量
 * @return 0–1 的灰阶
 */
internal fun encodedLuminance(red: Float, green: Float, blue: Float): Float =
    (0.2126f * red + 0.7152f * green + 0.0722f * blue).coerceIn(0f, 1f)

