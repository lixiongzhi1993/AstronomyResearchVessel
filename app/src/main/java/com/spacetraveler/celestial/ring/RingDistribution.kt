// ─── 迁入来源（ADR-0021 阶段 A：纯函数落地）──────────────────────────────
// 原始实现：E:\pico\labs\pre_dev_celestial_lab（独立仓库，**不**并入本仓库）
//   提交：e56fa02e68c17250faf8c6378f32d4488e4d6928（2026-11-13）
//   原文件：src/main/kotlin/com/spacetraveler/predev/celestial/ring/RingSystem.kt
// 迁入方式：手工拷贝 + 包名与类型名改写（子项目的双精度 Vec3 → 父项目 com.spacetraveler.math.DoubleVec3）；
//   除类型名外函数体逐字一致。**外观参数与公式不要在这里调**，否则与子项目的参考出图失去对照价值。
// 算法来源：子项目内自研（值噪声 / 黑体色 / 轨道力学 / 环光学均为公开教科书做法），
//   太阳系数值来自 JPL Table 1 等公开数据；按 `algorithm-provenance.mdc` 第 0–3 档，无第三方许可负担。
package com.spacetraveler.celestial.ring

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.celestial.noise.ValueNoise3
// 种子哈希用父项目已有的 `universe.fnv1a64`，不再自带一份：两份同算法实现必然漂移
// （ADR-0021 §4「子项目 math 与父项目重复项」）。迁入时已逐字比对，两边完全相同。
import com.spacetraveler.universe.fnv1a64
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * 一段扇形弧：从 [startDegrees] 起、张开 [spanDegrees]。
 *
 * 一条环带可以挂多段弧，用它们拼出"残缺扇形环"（例如 110° 一段 + 45° 一段）。
 * 360° 的弧表示完整圆环。
 *
 * @property startDegrees 起始方位（度，环面内，0 = 环面基准轴 e1）
 * @property spanDegrees 张开角度（度，`(0, 360]`）
 */
data class RingArc(val startDegrees: Double, val spanDegrees: Double) {
    init {
        require(spanDegrees > 0.0 && spanDegrees <= 360.0) { "扇形张开角必须在 (0, 360]：$spanDegrees" }
    }

    /** 是否整圈。整圈不做接缝淡出，否则 0° 处会画出一条假的缝。 */
    val isFullCircle: Boolean get() = spanDegrees >= 360.0 - 1e-9

    val startRadians: Double get() = Math.toRadians(startDegrees)

    val spanRadians: Double get() = Math.toRadians(spanDegrees)
}

/**
 * 一条环带：**内外半径 + 厚度 + 扇形 + 雾的颜色/不透明度 + 颗粒与陨石密度**。
 *
 * ## 单位约定
 *
 * 所有长度都是**行星半径的倍数**（天体半径 = 1）。集成到父项目时乘真实半径（米），
 * 不要改这里的比例参数，否则本目录调好的观感会整体漂移。
 *
 * ## 结构怎么搭
 *
 * - 完整环：`innerRadius < outerRadius`，`sectors = [RingArc(0, 360)]`
 * - 扇形环：`sectors = [RingArc(200, 90)]`（90° 一段）
 * - 残缺扇形环：`sectors` 里放多段，中间自然出现缺口
 * - 有缝的多层环：**同心圆叠几条 [RingBand]**，中间留空就是缝
 *
 * @property innerRadius 内缘半径（行星半径倍数）
 * @property outerRadius 外缘半径（行星半径倍数）
 * @property thickness 垂直**全厚度**（行星半径倍数）。0.01 是薄环，0.15 是小行星带
 * @property color 雾的颜色（线性光）；颗粒与陨石的反照率也以它为基色
 * @property opacity 雾的**最大不透明度**（0–1）。0.35 = 透明纱，1 = 不透光的尘墙
 * @property dustDensity 尘埃密度（乘在光学厚度上）。决定自吸收与前后层次
 * @property particleDensity 细颗粒密度（远处只看得到它们混在雾里的亮度）
 * @property asteroidDensity 陨石密度（近处才是能分辨的模型，远处并入雾）
 * @property asteroidRadius 陨石平均半径（行星半径倍数）。实际半径在 0.45–2.2 倍之间摆动
 * @property asteroidCell 陨石所在的确定性哈希格子边长（行星半径倍数）
 * @property albedo 颗粒反照率（0–1）
 * @property radialDetail 径向花纹的细节倍率：1 = 土星环那样的密环纹；0.25 = 陨石带那种宽团簇
 * @property sectors 扇形弧列表；缺省是整圈
 * @property seed 该环带的噪声/颗粒种子（显式，不用 hashCode）
 * @property label 中文名，只用于日志与文件名
 */
data class RingBand(
    val innerRadius: Double,
    val outerRadius: Double,
    val thickness: Double,
    val color: LinearColor,
    val opacity: Double = 0.85,
    val dustDensity: Double = 1.0,
    val particleDensity: Double = 1.0,
    val asteroidDensity: Double = 1.0,
    val asteroidRadius: Double = 0.0025,
    val asteroidCell: Double = 0.035,
    val albedo: Double = 0.62,
    val radialDetail: Double = 1.0,
    val sectors: List<RingArc> = listOf(RingArc(0.0, 360.0)),
    val seed: Long = 0L,
    val label: String = "",
) {
    init {
        require(innerRadius >= 0.0) { "环带内缘不能为负：$innerRadius" }
        require(outerRadius > innerRadius) { "外缘必须大于内缘：$outerRadius ≤ $innerRadius" }
        require(thickness > 0.0) { "厚度必须为正：$thickness" }
        require(opacity in 0.0..1.0) { "不透明度必须在 0–1：$opacity" }
        require(dustDensity >= 0.0) { "尘埃密度不能为负：$dustDensity" }
        require(particleDensity >= 0.0) { "细颗粒密度不能为负：$particleDensity" }
        require(asteroidDensity >= 0.0) { "陨石密度不能为负：$asteroidDensity" }
        require(asteroidRadius > 0.0) { "陨石半径必须为正：$asteroidRadius" }
        require(asteroidCell > 0.0) { "陨石格子必须为正：$asteroidCell" }
        require(sectors.isNotEmpty()) { "环带至少需要一段扇形弧" }
        require(albedo in 0.0..1.0) { "反照率必须在 0–1：$albedo" }
        require(radialDetail > 0.0) { "径向细节倍率必须为正：$radialDetail" }
    }

    /** 环带中线半径。 */
    val midRadius: Double get() = (innerRadius + outerRadius) * 0.5

    /** 环带宽度（行星半径倍数）。 */
    val width: Double get() = outerRadius - innerRadius

    /** 垂直半厚度。 */
    val halfThickness: Double get() = thickness * 0.5

    /** 是否整圈（所有弧合起来覆盖 360°）。 */
    val isFullCircle: Boolean get() = sectors.any { it.isFullCircle }

    /**
     * 径向边缘的淡出宽度。
     *
     * 取环带宽度的一小部分：太小会出现一刀切的硬边（太空里的环没有真实硬边，
     * 只有密度骤降），太大会把窄环整条淡没。
     */
    val edgeFade: Double get() = max(1.5e-3, width * 0.012)
}

/**
 * 一个星环系统的全部参数：若干同心 [RingBand] + 环面法线。
 *
 * @property bands 环带（可以互相重叠，但正常用法是同心分层，中间留空做缝）
 * @property pole 环面法线（= 行星自转轴，单位向量）；环面过行星中心
 * @property seed 主种子，用于派生每条环带自己的种子
 */
data class RingSystemSpec(
    val bands: List<RingBand>,
    val pole: DoubleVec3 = DoubleVec3(0.0, 1.0, 0.0),
    val seed: Long = 0L,
) {
    init {
        require(bands.isNotEmpty()) { "星环系统至少需要一条环带" }
    }

    /** 整条系统的内缘。 */
    val innerRadius: Double get() = bands.minOf { it.innerRadius }

    /** 整条系统的外缘。 */
    val outerRadius: Double get() = bands.maxOf { it.outerRadius }

    /** 整条系统最厚的半厚度（给包围盒/求交用）。 */
    val halfThickness: Double get() = bands.maxOf { it.halfThickness }
}

/** 三阶 smoothstep；`edge1 <= edge0` 时退化成阶跃，避免除零。 */
internal fun smoothstep(edge0: Double, edge1: Double, value: Double): Double {
    if (edge1 <= edge0) return if (value < edge0) 0.0 else 1.0
    val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}

/** 径向剖面的采样数。2048 档在 1.5 倍半径宽的一条环上约 0.0007 倍半径一格。 */
private const val RADIAL_LUT_SIZE = 2048

/** 掠射时每段光线对垂直剖面取几个平均样本。 */
private const val VERTICAL_SUBSAMPLES = 4

/** 字符串 → 稳定 64 位种子（FNV-1a，不用 JVM 的 hashCode）。 */
private fun hashText(text: String): Long = fnv1a64(text)

/**
 * 环带的采样器：把世界坐标换成（半径、方位、离面高度），算出尘埃密度。
 *
 * 只读、可在并行渲染里安全共享。每条环带一个 [ValueNoise3]（按该环带的 seed 派生），
 * 所以"同 seed 同像素"由显式参数保证。
 */
class RingSampler(val system: RingSystemSpec) {

    /** 环面法线（单位向量）。 */
    val axis: DoubleVec3 = system.pole.normalized()

    /** 环面内的第一根基准轴（0° 方位）。 */
    private val basisA: DoubleVec3

    /** 环面内的第二根基准轴（90° 方位）。 */
    private val basisB: DoubleVec3

    /** 每条环带一条噪声流。 */
    private val noises: List<ValueNoise3> = system.bands.map { ValueNoise3(it.seed) }

    /** 石头轮廓/起伏的噪声（与环带无关，按系统种子派生）。 */
    internal val shapeNoise: ValueNoise3 = ValueNoise3(system.seed xor hashText("ring:shape"))

    /**
     * 每条环带的**径向剖面查找表**。
     *
     * 环纹与边缘淡出只随半径变化（真实环带基本是轴对称的），所以一次烘好、逐样本查表即可：
     * 体积积分里每像素要做几十次密度采样，若每次都跑 5 个八度的 fBm，1024² 会慢一个数量级。
     * 表在构造时生成，之后只读，并行渲染安全。
     */
    private val radialLuts: List<DoubleArray>

    /**
     * 径向剖面的**多级平均表**（mip 链），每级长度减半。
     *
     * 一个像素覆盖的径向宽度随距离变大（远处 0.04 R 的环纹只占 1–2 像素），
     * 直接用 2048 档原表逐样本取会把这些环纹采成闪动的噪点。按像素足迹选一级
     * 已预平均的表，等于免费做了一次箱式滤波。
     */
    private val radialMips: List<List<DoubleArray>>

    /** mip 链最深一级的下标。 */
    private val maxMipLevel: Int

    init {
        val reference = if (abs(axis.y) < 0.9) DoubleVec3(0.0, 1.0, 0.0) else DoubleVec3(1.0, 0.0, 0.0)
        basisA = (reference - axis * reference.dot(axis)).normalized().let {
            if (it.length() < 1e-9) DoubleVec3(1.0, 0.0, 0.0) else it
        }
        basisB = axis.cross(basisA).normalized()
        radialLuts = system.bands.mapIndexed { index, band -> buildRadialLut(index, band) }
        radialMips = radialLuts.map { lut -> buildMipChain(lut) }
        maxMipLevel = (radialMips.minOf { it.size } - 1).coerceAtLeast(0)
    }

    /**
     * 把一维表逐级减半平均。
     *
     * 第 0 级就是原表；第 k 级的一格 = 原表 2^k 格的平均（严格按面积，不是抽样）。
     */
    private fun buildMipChain(lut: DoubleArray): List<DoubleArray> {
        val chain = ArrayList<DoubleArray>()
        var current = lut
        chain.add(current)
        while (current.size > 8) {
            val next = DoubleArray(current.size / 2)
            for (i in next.indices) {
                val a = current[i * 2]
                val b = current[i * 2 + 1]
                next[i] = (a + b) * 0.5
            }
            chain.add(next)
            current = next
        }
        return chain
    }

    /**
     * 按像素足迹选 mip 级。
     *
     * @param footprint 这一步覆盖的**径向**宽度（行星半径倍数）
     */
    private fun mipLevel(band: RingBand, footprint: Double): Int {
        if (footprint <= 0.0) return 0
        // 原表一格对应的径向宽度
        val texel = band.width / radialLuts[0].size
        if (footprint <= texel) return 0
        val level = kotlin.math.log2(footprint / texel).toInt()
        return level.coerceIn(0, maxMipLevel)
    }

    /** 烘一条环带的径向剖面（边缘淡出 × 环纹 × 团块）。 */
    private fun buildRadialLut(index: Int, band: RingBand): DoubleArray {
        val lut = DoubleArray(RADIAL_LUT_SIZE)
        // 细节倍率：环纹与团块的频率都乘它。土星环 = 1；陨石带 = 0.25（宽团簇、宽空档）。
        val detail = band.radialDetail
        for (i in lut.indices) {
            val r = band.innerRadius + band.width * (i + 0.5) / lut.size
            val edge =
                smoothstep(band.innerRadius, band.innerRadius + band.edgeFade, r) *
                    (1.0 - smoothstep(band.outerRadius - band.edgeFade, band.outerRadius, r))
            // 径向环纹：土星环那种一圈圈的明暗。频率以半径为单位，与视角无关。
            val ringlets = 0.50 + 0.95 * noises[index].fbm(
                r * 24.0 * detail,
                r * 4.7 * detail,
                r * 1.3 * detail + 7.1,
                octaves = 3,
            )
            // 大尺度密度波：整圈也是不均匀的，否则像一块均匀的色板。
            val clumps = 0.82 + 0.36 * noises[index].fbm(
                r * 6.2 * detail + 13.7,
                r * 2.1 * detail,
                r * 0.7 * detail + 29.3,
                octaves = 2,
            )
            lut[i] = (edge * ringlets * clumps).coerceIn(0.0, 1.8)
        }
        return lut
    }

    /**
     * 径向剖面：按足迹选 mip 级，再查表 + 线性插值。
     *
     * @param footprint 这一步覆盖的径向宽度；0 表示按最高细节查
     */
    internal fun radialProfile(bandIndex: Int, radius: Double, footprint: Double = 0.0): Double {
        val band = system.bands[bandIndex]
        val level = mipLevel(band, footprint)
        val lut = radialMips[bandIndex][level]
        val x = ((radius - band.innerRadius) / band.width * (lut.size - 1)).coerceIn(0.0, lut.size - 1.0)
        val index = x.toInt()
        val fraction = x - index
        val next = if (index + 1 < lut.size) lut[index + 1] else lut[index]
        return lut[index] + (next - lut[index]) * fraction
    }

    /** 点到环面的有符号高度（沿法线）。 */
    fun height(point: DoubleVec3): Double = point.dot(axis)

    /** 点投影到环面后的半径。 */
    fun radius(point: DoubleVec3): Double = (point - axis * point.dot(axis)).length()

    /** 点投影到环面后的方位角（弧度，`[-π, π]`）。 */
    fun angle(point: DoubleVec3): Double {
        val planar = point - axis * point.dot(axis)
        return atan2(planar.dot(basisB), planar.dot(basisA))
    }

    /** 方位角落在哪些弧里；返回 0–1 的软边权重（多段弧取最大）。 */
    fun sectorWeight(band: RingBand, angleRadians: Double): Double {
        if (band.isFullCircle) return 1.0
        var best = 0.0
        for (arc in band.sectors) {
            if (arc.isFullCircle) return 1.0
            var delta = angleRadians - arc.startRadians
            // 归一化到 [0, 2π)
            delta -= 2.0 * PI * kotlin.math.floor(delta / (2.0 * PI))
            if (delta > arc.spanRadians) continue
            // 弧两端各留一点点软边：硬切在环形扇面上会是一条刀刃。
            val edge = min(0.02, arc.spanRadians * 0.06)
            val weight = smoothstep(0.0, edge, delta) * smoothstep(0.0, edge, arc.spanRadians - delta)
            if (weight > best) best = weight
        }
        return best
    }

    /**
     * 某条环带在某点的**归一化尘埃密度**（0–约 1.6）。
     *
     * 已经包含：内外缘淡出、扇形软边、垂直软边、径向环纹。**不含** [RingBand.dustDensity]，
     * 由调用方乘上去（求交与阴影用不同的缩放）。
     *
     * @param bandIndex 环带下标（与 [RingSystemSpec.bands] 一致）
     * @param footprint 这一步覆盖的径向宽度；0 = 最高细节
     */
    fun density(bandIndex: Int, point: DoubleVec3, footprint: Double = 0.0): Double {
        val band = system.bands[bandIndex]
        val h = point.dot(axis)
        val half = band.halfThickness
        val vertical = abs(h) / half
        if (vertical > 1.0) return 0.0
        val planar = point - axis * h
        val r = planar.length()
        if (r < band.innerRadius || r > band.outerRadius) return 0.0
        val sector = if (band.isFullCircle) 1.0 else {
            val weight = sectorWeight(band, atan2(planar.dot(basisB), planar.dot(basisA)))
            if (weight <= 0.0) return 0.0
            weight
        }
        // 垂直方向：中间是平台（薄环本来就是一片扁的尘层），上下 45% 内淡出。
        val verticalWeight = 1.0 - smoothstep(0.55, 1.0, vertical)
        return (radialProfile(bandIndex, r, footprint) * sector * verticalWeight).coerceIn(0.0, 1.8)
    }

    /**
     * 光线上一小段 `[t0, t1]` 里的平均密度。
     *
     * 与 [density] 的区别只在垂直方向：**按这一段实际跨过的高度取平均**。
     * 掠射光一步就能横跨整片尘层，若只取中点采样，薄环会闪成一条明暗相间的虚线；
     * 这里对垂直剖面做 4 点平均，代价是每条光线多几个多项式，但省掉了为垂直变化
     * 加几十倍步数的开销。
     */
    internal fun segmentDensity(
        bandIndex: Int,
        origin: DoubleVec3,
        direction: DoubleVec3,
        t0: Double,
        t1: Double,
        footprint: Double,
    ): Double {
        val band = system.bands[bandIndex]
        val half = band.halfThickness
        val middle = (t0 + t1) * 0.5
        val point = origin + direction * middle
        val h = point.dot(axis)
        val planar = point - axis * h
        val r = planar.length()
        if (r < band.innerRadius || r > band.outerRadius) return 0.0
        val sector = if (band.isFullCircle) 1.0 else {
            val weight = sectorWeight(band, atan2(planar.dot(basisB), planar.dot(basisA)))
            if (weight <= 0.0) return 0.0
            weight
        }
        val hStart = origin.dot(axis) + direction.dot(axis) * t0
        val hEnd = origin.dot(axis) + direction.dot(axis) * t1
        var vertical = 0.0
        for (i in 0 until VERTICAL_SUBSAMPLES) {
            val sample = hStart + (hEnd - hStart) * (i + 0.5) / VERTICAL_SUBSAMPLES
            vertical += 1.0 - smoothstep(0.55, 1.0, abs(sample) / half)
        }
        vertical /= VERTICAL_SUBSAMPLES
        if (vertical <= 0.0) return 0.0
        return (radialProfile(bandIndex, r, footprint) * sector * vertical).coerceIn(0.0, 1.8)
    }

    /**
     * 环上的一个点收到多少阳光（0–1）。已含环面的入射角与行星投在环上的影子。
     *
     * 环面法线与太阳夹角越接近直角，颗粒被照得越亮；太阳几乎贴着环面时只剩侧照，
     * 但不会全黑（真实环带在掠射时仍然亮，因为颗粒是三维的）。
     *
     * @param point 环上的点（行星半径倍数）
     * @param sunDirection 指向太阳的单位向量
     */
    fun sunLight(point: DoubleVec3, sunDirection: DoubleVec3): Double {
        val incidence = abs(axis.dot(sunDirection))
        val tilt = 0.26 + 0.90 * Math.pow(incidence, 0.75)
        // 行星投影：从环点朝太阳走，若穿过行星圆盘就被挡。
        val toCenter = point * -1.0
        val along = toCenter.dot(sunDirection)
        if (along <= 0.0) return tilt
        val perpendicularSquared = (toCenter.dot(toCenter) - along * along).coerceAtLeast(0.0)
        val edge = smoothstep(0.96, 1.08, kotlin.math.sqrt(perpendicularSquared))
        return tilt * (0.10 + 0.90 * edge)
    }


    /**
     * 沿某条光线、在某个距离处取"穿过整条系统"的尘埃密度（只用于行星上的环影）。
     *
     * @param point 环面上的点
     * @return 各环带密度之和（已乘 dustDensity）
     */
    fun combinedDustDensity(point: DoubleVec3): Double {
        var sum = 0.0
        for (index in system.bands.indices) {
            val band = system.bands[index]
            sum += band.dustDensity * density(index, point)
        }
        return sum
    }

    /**
     * 环带在某个方位的"是否属于该环带"的硬判据（陨石用；软边只留给雾）。
     *
     * 陨石要么属于这条环带、要么不属于，不能按软边把一颗石头淡成半个。
     */
    fun containsHard(band: RingBand, point: DoubleVec3): Boolean {
        val h = point.dot(axis)
        if (abs(h) > band.halfThickness * 0.92) return false
        val planar = point - axis * h
        val r = planar.length()
        if (r < band.innerRadius + band.edgeFade || r > band.outerRadius - band.edgeFade) return false
        if (band.isFullCircle) return true
        val angle = atan2(planar.dot(basisB), planar.dot(basisA))
        return sectorWeight(band, angle) > 0.5
    }
}

/**
 * 星环预置。
 *
 * 全部由显式主种子派生：同一 seed + 同一预置 → 同一张图。
 * 半径是行星半径倍数；土星环的真实比例见
 * `docs/findings/2026-11-08-solar-system-demo.md`（NASA NSSDCA 数据）。
 */
object RingPresets {

    /** 可用的预置名。 */
    val names: List<String> = listOf("saturn", "double", "sector", "broken", "belt", "dust", "disk")

    /**
     * 按名字造一条星环系统。
     *
     * @param name 预置名（大小写不敏感）
     * @param seed 主种子
     * @param pole 环面法线（行星自转轴）
     */
    fun create(name: String, seed: Long, pole: DoubleVec3 = DoubleVec3(0.0, 1.0, 0.0)): RingSystemSpec {
        val bands =
            when (name.lowercase()) {
                "saturn" -> saturnBands()
                "double" -> doubleBands()
                "sector" -> sectorBands()
                "broken" -> brokenSectorBands()
                "belt" -> beltBands()
                "dust" -> dustBands()
                "disk" -> diskBands()
                else -> error("未知星环预置 `$name`，可用：${names.joinToString(", ")}")
            }
        // 每条环带用自己的派生种子：给 C 环改厚度不会改变 A 环的环纹。
        val derived = bands.mapIndexed { index, band ->
            band.copy(seed = seed xor hashLabel("ring:${band.label}:$index"))
        }
        return RingSystemSpec(bands = derived, pole = pole, seed = seed)
    }

    /** 三个主环 + 卡西尼缝 + 一条细 F 环。 */
    private fun saturnBands(): List<RingBand> = listOf(
        RingBand(
            innerRadius = 1.24,
            outerRadius = 1.53,
            thickness = 0.006,
            color = srgb(138, 126, 104),
            opacity = 0.55,
            dustDensity = 0.55,
            particleDensity = 0.7,
            asteroidDensity = 0.35,
            asteroidRadius = 0.0018,
            label = "C环",
        ),
        RingBand(
            innerRadius = 1.53,
            outerRadius = 1.95,
            thickness = 0.010,
            color = srgb(206, 187, 152),
            opacity = 0.92,
            dustDensity = 1.45,
            particleDensity = 1.4,
            // 少而大：近景要能看出"石头"，不是一层亮沙。半径 0.0038 R ≈ 240 km 的块体。
            // 格子 0.028 R：环带体积里约 6 万颗，近景那 0.5 R 外的表层能铺出成片的石头。
            asteroidDensity = 1.20,
            asteroidRadius = 0.0038,
            asteroidCell = 0.028,
            albedo = 0.70,
            label = "B环",
        ),
        // 1.95–2.02 留空：卡西尼缝。
        RingBand(
            innerRadius = 2.02,
            outerRadius = 2.27,
            thickness = 0.008,
            color = srgb(186, 167, 133),
            opacity = 0.78,
            dustDensity = 0.95,
            particleDensity = 1.0,
            asteroidDensity = 0.8,
            asteroidRadius = 0.0022,
            label = "A环",
        ),
        RingBand(
            innerRadius = 2.32,
            outerRadius = 2.345,
            thickness = 0.004,
            color = srgb(214, 204, 184),
            opacity = 0.40,
            dustDensity = 0.35,
            particleDensity = 0.5,
            asteroidDensity = 0.15,
            asteroidRadius = 0.0012,
            label = "F环",
        ),
    )

    /** 两条亮环，中间一条宽缝：最直观的"嵌套"示例。 */
    private fun doubleBands(): List<RingBand> = listOf(
        RingBand(
            innerRadius = 1.55,
            outerRadius = 1.95,
            thickness = 0.008,
            color = srgb(214, 196, 158),
            opacity = 0.88,
            dustDensity = 1.2,
            particleDensity = 1.3,
            asteroidDensity = 1.0,
            label = "内环",
        ),
        RingBand(
            innerRadius = 2.30,
            outerRadius = 2.62,
            thickness = 0.008,
            color = srgb(176, 166, 152),
            opacity = 0.70,
            dustDensity = 0.85,
            particleDensity = 0.9,
            asteroidDensity = 0.7,
            label = "外环",
        ),
    )

    /** 一整片扇形（约 110°）。 */
    private fun sectorBands(): List<RingBand> = listOf(
        RingBand(
            innerRadius = 1.45,
            outerRadius = 2.60,
            thickness = 0.016,
            color = srgb(196, 178, 148),
            opacity = 0.80,
            dustDensity = 1.0,
            particleDensity = 1.1,
            asteroidDensity = 1.2,
            sectors = listOf(RingArc(startDegrees = 150.0, spanDegrees = 110.0)),
            label = "扇形",
        ),
    )

    /** 残缺扇形环：同一圈里三段弧，中间两个缺口。 */
    private fun brokenSectorBands(): List<RingBand> = listOf(
        RingBand(
            innerRadius = 1.60,
            outerRadius = 2.45,
            thickness = 0.014,
            color = srgb(188, 172, 146),
            opacity = 0.78,
            dustDensity = 0.95,
            particleDensity = 1.0,
            asteroidDensity = 1.0,
            sectors = listOf(
                RingArc(startDegrees = 100.0, spanDegrees = 95.0),
                RingArc(startDegrees = 240.0, spanDegrees = 52.0),
                RingArc(startDegrees = 330.0, spanDegrees = 18.0),
            ),
            label = "残环",
        ),
    )

    /**
     * 行星系陨石带：厚、暗、几乎全是石头，雾很淡。
     *
     * 观感的三条取舍（第一版全错在这）：
     *
     * 1. **雾要几乎没有**。真实小行星带近乎真空；一条雾墙会把石头全糊掉，画面变成均匀褐雾。
     *    这里尘埃密度压到 0.06，雾只当薄纱。
     * 2. **石头要大而稀**。半径 0.012 R、格子 0.09 R（整条带约一万颗）：一颗在 8 倍半径外约 4 像素，
     *    能看出轮廓；稀疏才有"一颗一颗"的颗粒感。
     * 3. **径向花纹要宽**。`radialDetail = 0.25` 把环纹频率乘 1/4，
     *    变成几条宽团簇与宽空档，而不是土星环那种密条纹。
     */
    private fun beltBands(): List<RingBand> = listOf(
        RingBand(
            innerRadius = 2.7,
            outerRadius = 4.3,
            thickness = 0.20,
            color = srgb(150, 136, 118),
            opacity = 0.24,
            dustDensity = 0.06,
            particleDensity = 0.16,
            asteroidDensity = 1.00,
            asteroidRadius = 0.012,
            asteroidCell = 0.090,
            albedo = 0.50,
            radialDetail = 0.25,
            label = "陨石带",
        ),
    )

    /**
     * 完整圆形区域：内缘 0，一整片尘盘。
     *
     * 用来验证"内缘 = 0"这条边界（不是环，是盘）。中心被行星挡住，
     * 但相机偏到行星外时能直接看到从圆心铺开的尘。
     */
    private fun diskBands(): List<RingBand> = listOf(
        RingBand(
            innerRadius = 0.0,
            outerRadius = 2.40,
            thickness = 0.020,
            color = srgb(196, 176, 148),
            opacity = 0.70,
            dustDensity = 0.85,
            particleDensity = 0.90,
            asteroidDensity = 0.60,
            asteroidRadius = 0.0022,
            label = "圆盘",
        ),
    )

    /** 纯雾：一条很宽的淡环，用来单独评审体积雾的层次。 */    private fun dustBands(): List<RingBand> = listOf(
        RingBand(
            innerRadius = 1.35,
            outerRadius = 2.70,
            thickness = 0.030,
            color = srgb(176, 164, 148),
            opacity = 0.45,
            dustDensity = 0.75,
            particleDensity = 0.5,
            asteroidDensity = 0.25,
            label = "尘雾",
        ),
    )

    private fun srgb(red: Int, green: Int, blue: Int): LinearColor = LinearColor.fromSrgb255(red, green, blue)

    /** 用 FNV-1a 只把标签变成种子（不依赖 JVM 的 hashCode）。 */
    private fun hashLabel(text: String): Long = fnv1a64(text)
}
