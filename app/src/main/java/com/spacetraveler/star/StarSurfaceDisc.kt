package com.spacetraveler.star

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.SeededNoise
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 恒星**圆面贴图**的程序化配方（纯函数，不碰 Bitmap / SDK）。
 *
 * ## 为什么从"球 + 顶点色"改成"圆面贴图"
 *
 * 2026-11-26 负责人贴出参考图（Celestiary 的太阳）：圆面上是**成百上千颗细密米粒**，
 * 本项目的 L6 球（40,962 顶点、顶点间距 1.08°）在同样的圆面上只有约 20 像素一粒，
 * 采样出来是一层"奶油色渐变"。**顶点网格的分辨率上限就是"看得到几颗米粒"的上限**，
 * 这不是调参能解决的。
 *
 * 圆面贴图把"每颗米粒"变成纹素：
 *
 * | 方案 | 细节载体 | 平台风险 | 每帧成本 |
 * | --- | --- | --- | --- |
 * | 球 + 顶点色（旧） | 顶点 | 无 | 8 万三角形 |
 * | 球 + 球面贴图 | uv0（`MeshModel` 不暴露 UV 的旧结论存疑）+ 顶点色相乘行为未验证 | **两处未验证** | 同上 |
 * | **圆面贴图 + 圆盘公告板（本方案）** | 纹素 | 无（与日冕/吸积盘/行星 impostor 同一条已验证的通道） | 64 段圆盘（65 顶点） |
 *
 * 圆盘公告板还有两个附带好处：
 *
 * 1. **临边昏暗天然正确**：贴图就是"从眼睛方向看到的样子"，公告板每帧正对眼睛，
 *    所以不需要"按建模那一刻的正对方向烘死"这条边界；
 * 2. 球面 UV 的经线接缝问题不存在（圆盘 UV 是 [0,1]²，不环绕）。
 *
 * 代价：没有球体的"近侧更近"遮挡（圆面是平的）。在舱内 14 m 看 25° 的圆面，
 * 球面近极点与圆面中心的深度差 4.7 m，两者都不会与舱内任何东西相交 —— 观感无差。
 *
 * ## 配方
 *
 * ```
 * 颜色 = 基色 × 逐通道临边昏暗(μ) × (1 − 2a + 2a·米粒) × 黑子 × 光斑
 * ```
 *
 * - μ = 圆面法线与视线的夹角余弦。圆盘上 `μ = sqrt(1 − r²)`（r = 归一化半径），
 *   直接由屏幕坐标给出，不需要反查球面；
 * - 米粒用**湍流噪声** `Σ|valueNoise|`：零交叉处形成暗纹网络，格子内部是亮斑 ——
 *   这正是米粒"亮细胞 + 暗通道"的形态（fBm 之和是云团，不是细胞）；
 * - 黑子与光斑复用 `StarPhotosphere` 的阈值化噪声（[StarPhotosphere.spotNoiseAt]），
 *   只把频率换成贴图档的 [DISC_SPOT_FREQUENCY]（10° 而不是 18° —— 贴图分辨得出更小的黑子）。
 *
 * ## 单位与坐标系
 *
 * 全部是**线性 RGB**、无量纲。圆盘局部坐标：`+Z` 指向观察者，`x/y ∈ [−1, 1]` 是
 * 归一化半径，`z = sqrt(1 − x² − y²)` 是球面上的第三分量。
 */
object StarSurfaceDisc {

    /**
     * 贴图边长（纹素）。**512** ⇒ 圆面直径 512 纹素。
     *
     * 2026-11-26 从 1024 降回 512（模拟器实测：1024² 在主线程上烘焙 **2.5–3.7 s**、
     * 纹理上传再 **1.0–1.2 s**，一颗恒星就把主线程卡住四五秒，两颗星连续出现时
     * 调试通道 1.8 s 内都执行不到 —— 属于"观感换到不可用"的交换）。
     *
     * 为什么 512 仍然够：米粒最细一档 120 rad⁻¹ 在 25° 半角（0.44 rad）的圆面上
     * 只有约 52 个特征贯穿，512 纹素 ⇒ **每个特征 10 纹素**；再往上加分辨率
     * 是超采样，画面上看不出来，只多付烘焙与上传。
     * 代价：圆面最大的时候（25° 半角、整墙舷窗约 1000 px）由 1 纹素/像素变成
     * 2 纹素/像素，贴图会被双线性放大一次 —— 对等离子体纹理是可接受的软化。
     */
    const val TEXTURE_SIZE_PX = 512

    /**
     * 米粒的三档角频率（每弧度多少个特征）：2.9° / 1.1° / 0.48°。
     *
     * 为什么旧的三档（1.8 / 4.0 / 8.0）不够：那是**顶点网格**能表达的带宽上限
     * （最高一档 7°，L6 顶点间距的 6.5 倍）。贴图档的极限是纹素：512 纹素跨 50°
     * ⇒ 1 纹素 = 0.098°，所以最高一档可以到 120 rad⁻¹（0.48° ≈ 5 纹素，仍在 Nyquist 之上）。
     *
     * 2026-11-26 第二轮又整体上移（9/24/56 → 20/52/120）：参考图上可见半球有
     * **上千个**米粒，而 9 rad⁻¹ 的一档（6.4°）只有约 15 个大斑，读起来像云团。
     * 三档现在覆盖"超米粒（2.9°）/ 米粒（1.1°）/ 细纹（0.48°）"。
     */
    val GRANULE_FREQUENCIES: DoubleArray = doubleArrayOf(20.0, 52.0, 120.0)

    /** 三档米粒的权重（与 [GRANULE_FREQUENCIES] 一一对应，总和 1）。 */
    val GRANULE_WEIGHTS: FloatArray = floatArrayOf(0.34f, 0.36f, 0.30f)

    /**
     * `StarAppearance.granulationAmplitude` → 贴图里的实际对比度倍率。
     *
     * 旧幅度是按**顶点色**标定的（0.35 在 L5/L6 上读起来像"斑驳"）。贴图把
     * 同一幅度画成"暗纹 vs 亮斑"的峰谷差，视觉上强得多，所以乘 0.60：
     * 太阳档 0.35 → 0.21 ⇒ 暗纹 0.58、亮斑 1.00（峰谷 42%）。
     * 参考图（Celestiary 的太阳）上暗纹与亮斑的差接近一半，0.48（34%）在
     * 512 纹素尺度上仍读成"浅金色斑驳"，0.60 才有"网络"感。
     */
    const val GRANULE_GAIN = 0.60f

    /**
     * 黑子噪声在贴图档的频率（每弧度）：9.0 rad⁻¹ ≈ 6.4° 的特征尺度。
     *
     * `StarPhotosphere.SPOT_FREQUENCY = 3.2`（18°）是**顶点档**的值；贴图档
     * 分辨率足够画更小的黑子群。2026-11-26 从 5.5 提到 9.0：5.5（10°）在 1024² 贴图上
     * 是一个 180 纹素的软斑，读作"一片暗云"；9.0（6.4°）给出参考图上那种
     * **成对/成群的小黑子**（本影 + 半影各十几纹素）。
     */
    const val DISC_SPOT_FREQUENCY = 9.0

    /**
     * 光斑（faculae，黑子周围更亮的磁网络）的提亮幅度。
     *
     * 0.09：光斑是真实太阳上"黑子旁边更亮的那一圈"，与米粒对比不同量级 ——
     * 给到 0.2 以上会变成"发光的云"，给 0 则黑子周围少一层层次。
     */
    const val FACULA_GAIN = 0.09f

    /** 光斑开始出现的噪声阈值（低于黑子阈值 [StarPhotosphere.SPOT_THRESHOLD]）。 */
    const val FACULA_THRESHOLD = 0.14f

    /**
     * 谱斑 / 光斑（活动区亮斑）的最大提亮幅度。
     *
     * 0.34：参考图右侧方框那一块亮斑相对周围亮约三成；再高会烧成白色（贴图 8 位会截断），
     * 再低就看不出来。乘的是活动度与纤维网络，所以只有活跃恒星的活跃区才亮。
     */
    const val PLAGE_GAIN = 0.34f

    /**
     * 耀斑核的最大提亮幅度。
     *
     * 0.55：白光标定下耀斑核只是几个百分点的亮斑，但这里是"看得见的太阳"的显示口径
     * （参考图左侧方框的亮度和谱斑同量级），取到 0.55 才有"亮点"的读法。
     * 只有一部分恒星有耀斑（见 [flareKernelAt]），致密残骸没有。
     */
    const val FLARE_GAIN = 0.55f

    /**
     * 暗条（filament）的最大遮暗比例。
     *
     * 0.16：参考图上的暗纹比米粒暗通道更宽、更连贯，但不是黑线；
     * 再深（>0.3）会读成"圆面上裂了一道缝"。
     */
    const val FILAMENT_DEPTH = 0.16f

    /** 活动区噪声的角频率（每弧度特征数）：2.3 ⇒ 约 25° 的成片区域。 */
    private const val ACTIVE_REGION_FREQUENCY = 2.3

    /** 活动区阈值：噪声高于它才算活动区。0.25 ⇒ 圆面上约六成面积落在活动区附近。 */
    private const val ACTIVE_REGION_THRESHOLD = 0.25

    /** 纤维网络的角频率（每弧度特征数）：48 ⇒ 约 1.2° 的细纤维。 */
    private const val FIBRE_FREQUENCY = 48.0

    /** 纤维掩膜的拉伸端点：`|噪声|` 低于它算纤维之间，高于它算纤维中心。 */
    private const val FIBRE_FLOOR = 0.22
    private const val FIBRE_CEIL = 0.62

    /** 有耀斑的恒星比例下限：抽签值低于它就没有耀斑（约 65% 的恒星有）。 */
    private const val FLARE_PRESENCE_THRESHOLD = 0.35

    /** 耀斑核中心相对圆心的最大偏移（归一化半径）：0.62 ⇒ 核一定落在圆面内。 */
    private const val FLARE_MAX_OFFSET = 0.62

    /** 耀斑核的高斯标准差（归一化半径）：0.022 × 25° ≈ 0.55°，约 10 屏纹素。 */
    private const val FLARE_CORE_SIGMA = 0.022

    /** 耀斑柔晕的标准差（归一化半径）。 */
    private const val FLARE_HALO_SIGMA = 0.055

    /** 暗条条数：参考图上同时可见 3–4 条。 */
    private const val FILAMENT_COUNT = 3

    /** 暗条带宽（弧度，用球面方向的距离近似）。0.03 ≈ 1.7°。 */
    private const val FILAMENT_WIDTH = 0.03

    /** 耀斑方向的哈希通道号（与活动区 / 暗条的通道错开）。 */
    private const val FLARE_CHANNEL = 31

    /** 暗条法向的哈希通道号。 */
    private const val FILAMENT_CHANNEL = 33

    /** 对比度拉伸的下端：归一化湍流低于它的算"暗纹中心"，压到 0。 */
    const val LANE_FLOOR = 0.30f

    /** 对比度拉伸的上端：高于它的算"格子内部"，拉到 1。 */
    const val LANE_CEIL = 0.88f

    /**
     * 圆盘上归一化坐标 `(x, y)` 对应的**球面方向**。
     *
     * @param normalizedX 圆盘局部 X（−1..1，右为正）
     * @param normalizedY 圆盘局部 Y（−1..1，上为正）
     * @param out 长度 ≥ 3 的输出数组（x, y, z）
     * @return `true` = 在圆面内；`false` = 圆面外（`out` 不保证有意义）
     */
    fun directionAt(normalizedX: Double, normalizedY: Double, out: DoubleArray): Boolean {
        require(out.size >= 3) { "输出数组至少 3 个元素，收到 ${out.size}" }
        val radiusSquared = normalizedX * normalizedX + normalizedY * normalizedY
        if (!(radiusSquared <= 1.0)) return false
        val z = sqrt((1.0 - radiusSquared).coerceAtLeast(0.0))
        out[0] = normalizedX
        out[1] = normalizedY
        out[2] = z
        return true
    }

    /**
     * 圆盘上某个方向的**最终颜色**（线性 RGB，已乘基色与全部明暗项）。
     *
     * @param x 单位方向 X（圆盘局部：右为正）
     * @param y 单位方向 Y（上为正）
     * @param z 单位方向 Z（**指向观察者**；它就是 μ）
     * @param appearance 外观参数（基色 / 种子 / 米粒幅度 / 黑子覆盖率）
     * @param out 长度 ≥ 3 的输出数组（线性 RGB）
     */
    fun colorInto(
        x: Double,
        y: Double,
        z: Double,
        appearance: StarAppearance,
        out: FloatArray,
        // 收藏用整球经纬图，没有固定观察面，临边昏暗不能烘进背面。
        mu: Float = z.coerceIn(0.0, 1.0).toFloat(),
    ) {
        require(out.size >= 3) { "输出数组至少 3 个元素，收到 ${out.size}" }

        // 快路：既没有米粒也没有磁活动（中子星 / 白矮星 / 黑洞阴影）时，
        // 表面只剩临边昏暗。跳过两次噪声采样 —— 一张 1024² 贴图约省 200 ms 烘焙时间，
        // 而且这样能保证"平滑高温面"在数值上**严格平滑**（不残留任何噪声痕迹）。
        if (appearance.granulationAmplitude <= 0f && appearance.spotCoverage <= 0f) {
            out[0] = appearance.baseColor.red * StarPhotosphere.limbDarkeningRed(mu)
            out[1] = appearance.baseColor.green * StarPhotosphere.limbDarkeningGreen(mu)
            out[2] = appearance.baseColor.blue * StarPhotosphere.limbDarkeningBlue(mu)
            return
        }

        // 米粒：三档湍流。a 是峰谷半幅（1 − 2a .. 1）
        val amplitude = (appearance.granulationAmplitude * GRANULE_GAIN).coerceIn(0f, 0.5f)
        val cells = granulationAt(x, y, z, appearance)
        val modulation = 1f - 2f * amplitude + 2f * amplitude * cells

        // 黑子 + 光斑：同一份噪声，阈值以上压暗（本影 / 半影），阈值稍低处提亮。
        // 光斑按**磁活动强度**（覆盖率 / 默认覆盖率）缩放：致密残骸的覆盖率为 0，
        // 于是光斑也一并关掉 —— 否则中子星表面会浮出一圈圈"发亮的云"，
        // 与"平滑高温面"的设定矛盾（光斑是磁对流网络的产物）。
        val noise = StarPhotosphere.spotNoiseAt(x, y, z, appearance, DISC_SPOT_FREQUENCY)
        val spot = StarPhotosphere.spotFactorAtNoise(noise, appearance)
        val magneticActivity =
            (appearance.spotCoverage / StarAppearance.DEFAULT_SPOT_COVERAGE).coerceIn(0f, 1f)
        val facula =
            1f + FACULA_GAIN * magneticActivity * smoothStepUnit(
                (noise - FACULA_THRESHOLD) / (StarPhotosphere.SPOT_THRESHOLD - FACULA_THRESHOLD),
            ) * (1f - smoothStepUnit((noise - StarPhotosphere.SPOT_THRESHOLD) / 0.2f))

        // 活动区（成片的谱斑 / 光斑）与它内部的纤维状亮网络。光斑在**临边**更显眼
        // （视线穿过磁流管的时间更长），所以按 (1 − μ) 提亮：这正是参考图里
        // 右侧方框那一块"靠近边缘的亮斑"。
        val activeRegion = activeRegionAt(x, y, z, appearance)
        val fibre = fibreNetworkAt(x, y, z, appearance)
        val plage =
            1f + PLAGE_GAIN * magneticActivity * activeRegion *
                (0.35f + 0.65f * fibre) * (0.45f + 0.55f * (1f - mu))

        // 耀斑核：一颗星按种子"抽签"，只有一部分恒星在某一时刻恰好有亮点。
        // 参考图左侧方框就是这样一个几角秒的圆形亮核（白光标定下的耀斑核）。
        val flare = 1f + FLARE_GAIN * magneticActivity * flareKernelAt(x, y, appearance.seed)

        // 暗条（filament）：磁通量绳投影在圆面上的一条暗带。用"过球心的大圆带"近似：
        // 大圆投影到圆面上是一条弧形暗线，正好是参考图上那几条弯曲的暗纹。
        val filament = 1f - FILAMENT_DEPTH * magneticActivity * filamentMaskAt(x, y, z, appearance.seed)

        val brightness = modulation * spot * facula * plage * flare * filament
        out[0] = appearance.baseColor.red * StarPhotosphere.limbDarkeningRed(mu) * brightness
        out[1] = appearance.baseColor.green * StarPhotosphere.limbDarkeningGreen(mu) * brightness
        out[2] = appearance.baseColor.blue * StarPhotosphere.limbDarkeningBlue(mu) * brightness
    }

    /**
     * [colorInto] 的**向量版**（预览 / 单测用；每纹素一次会分配对象，热路径请用 [colorInto]）。
     *
     * @param direction 单位方向（圆盘局部，z 指向观察者）
     * @param appearance 外观参数
     */
    fun colorAt(direction: DoubleArray, appearance: StarAppearance): LinearRgb {
        val out = FloatArray(3)
        colorInto(direction[0], direction[1], direction[2], appearance, out)
        return LinearRgb(out[0], out[1], out[2])
    }

    // 球面三维采样。最粗层同时扰动细层，打散轴对齐的纹路，保留米粒间的暗沟。
    private fun granulationAt(x: Double, y: Double, z: Double, appearance: StarAppearance): Float {
        val coarse = appearance.noise(x, y, z, GRANULE_FREQUENCIES[0], 1)
        val bend = coarse * 0.006
        var sum = GRANULE_WEIGHTS[0] * abs(coarse)
        for (band in 1 until GRANULE_FREQUENCIES.size) {
            val sample = appearance.noise(x + bend * y, y - bend * z, z + bend * x, GRANULE_FREQUENCIES[band], band + 1)
            sum += GRANULE_WEIGHTS[band] * abs(sample)
        }
        return smoothStepUnit((sum / 0.57f - LANE_FLOOR) / (LANE_CEIL - LANE_FLOOR))
    }

    private fun activeRegionAt(x: Double, y: Double, z: Double, appearance: StarAppearance): Float {
        val raw = appearance.noise(x, y, z, ACTIVE_REGION_FREQUENCY, 4)
        return smoothStepUnit(((raw - ACTIVE_REGION_THRESHOLD) / (1.0 - ACTIVE_REGION_THRESHOLD)).toFloat())
    }

    /** 与光球同源的谱斑和耀斑。外层在低分辨率上取样并扩散，黑子与细颗粒由原圆面保留。 */
    internal fun activeLightAt(x: Double, y: Double, z: Double, appearance: StarAppearance): Float =
        activeRegionAt(x, y, z, appearance) + flareKernelAt(x, y, appearance.seed)

    private fun fibreNetworkAt(x: Double, y: Double, z: Double, appearance: StarAppearance): Float {
        val raw = abs(appearance.noise(x, y, z, FIBRE_FREQUENCY, 5))
        return smoothStepUnit(((raw - FIBRE_FLOOR) / (FIBRE_CEIL - FIBRE_FLOOR)).toFloat())
    }

    /**
     * **耀斑核**的亮度（0–1，乘 [FLARE_GAIN] 后加到基色上）。
     *
     * 参考图左侧方框里那个几角秒的圆亮核。两条约束：
     * 1. 不是每颗星时刻都有 —— 按种子抽签（约六成恒星有），避免"每颗星同一位置一个白点"；
     * 2. 位置在圆面内、但避开正中心，形状是"核心 + 柔晕"，不能是一个硬边圆点。
     *
     * @param normalizedX 圆盘归一化 X（−1..1）
     * @param normalizedY 圆盘归一化 Y（−1..1）
     * @param seed 表面种子
     * @return 0（无耀斑）– 1（核中心）
     */
    fun flareKernelAt(normalizedX: Double, normalizedY: Double, seed: Long): Float {
        if (SeededNoise.hashToUnit(seed, 0, FLARE_CHANNEL, 0) < FLARE_PRESENCE_THRESHOLD) return 0f
        val centerX = (SeededNoise.hashToUnit(seed, 1, FLARE_CHANNEL, 0) * 2.0 - 1.0) * FLARE_MAX_OFFSET
        val centerY = (SeededNoise.hashToUnit(seed, 2, FLARE_CHANNEL, 0) * 2.0 - 1.0) * FLARE_MAX_OFFSET
        val offsetX = normalizedX - centerX
        val offsetY = normalizedY - centerY
        val distanceSquared = offsetX * offsetX + offsetY * offsetY
        val core = exp(-distanceSquared / (2.0 * FLARE_CORE_SIGMA * FLARE_CORE_SIGMA))
        val halo = exp(-distanceSquared / (2.0 * FLARE_HALO_SIGMA * FLARE_HALO_SIGMA))
        val amplitude =
            0.65f + 0.35f * SeededNoise.hashToUnit(seed, 3, FLARE_CHANNEL, 0).toFloat()
        return ((0.75 * core + 0.25 * halo) * amplitude).toFloat().coerceIn(0f, 1f)
    }

    /**
     * **暗条**（filament）的遮暗掩膜（0–1）：过球心的大圆带。
     *
     * 真实暗条是磁通量绳在圆面上的投影，长而弯。用"大圆带"近似有两个好处：
     * 投影到圆面上天然是一条**弧线**（参考图上那几条弯暗纹），且不需要沿经度铺贴图。
     * 条数固定 [FILAMENT_COUNT]，法向按种子随机 —— 不同恒星有不同走向。
     *
     * @param x 单位方向 X
     * @param y 单位方向 Y
     * @param z 单位方向 Z
     * @param seed 表面种子
     * @return 0（带外）– 1（带中心）
     */
    fun filamentMaskAt(x: Double, y: Double, z: Double, seed: Long): Float {
        var strongest = 0.0
        for (index in 0 until FILAMENT_COUNT) {
            val normalX = SeededNoise.hashToUnit(seed, index, FILAMENT_CHANNEL, 0) * 2.0 - 1.0
            val normalY = SeededNoise.hashToUnit(seed, index, FILAMENT_CHANNEL, 1) * 2.0 - 1.0
            val normalZ = SeededNoise.hashToUnit(seed, index, FILAMENT_CHANNEL, 2) * 2.0 - 1.0
            val length = sqrt(normalX * normalX + normalY * normalY + normalZ * normalZ)
            if (length < 1e-3) continue
            val distance = kotlin.math.abs(
                (x * normalX + y * normalY + z * normalZ) / length,
            )
            val band = exp(-(distance / FILAMENT_WIDTH) * (distance / FILAMENT_WIDTH))
            if (band > strongest) strongest = band
        }
        return strongest.toFloat()
    }

    /** smoothstep：`3t² − 2t³`，端点一阶导为 0；入参按 0..1 钳制。 */
    private fun smoothStepUnit(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** 贴图里"圆面外"的像素也填上边缘色，避免双线性采样在轮廓处吸到黑边。 */
    fun edgeDirectionAt(normalizedX: Double, normalizedY: Double, out: DoubleArray) {
        val length = sqrt(normalizedX * normalizedX + normalizedY * normalizedY)
        if (length <= 1e-9) {
            out[0] = 0.0
            out[1] = 0.0
            out[2] = 1.0
            return
        }
        out[0] = normalizedX / length
        out[1] = normalizedY / length
        out[2] = 0.0
    }

    /** 纹素行号 → 圆盘归一化 Y（位图第 0 行在顶部，而圆盘 +Y 向上）。 */
    fun normalizedYOfRow(row: Int, heightPx: Int): Double =
        1.0 - 2.0 * (row + 0.5) / heightPx.coerceAtLeast(1)

    /** 纹素列号 → 圆盘归一化 X。 */
    fun normalizedXOfColumn(column: Int, widthPx: Int): Double =
        2.0 * (column + 0.5) / widthPx.coerceAtLeast(1) - 1.0

    /**
     * 把整张圆面贴图烘成**行优先 ARGB**（纯 Kotlin，可 JVM 单测，不碰 `Bitmap`）。
     *
     * ## 为什么在领域层
     *
     * 逐纹素只做"方向 → 颜色 → 字节"，没有任何平台对象；放在这里以后，
     * 后台烘焙线程（`star/adapter/StarSurfaceBakeJob`）、同步兜底路径与单测
     * 共用**同一份光栅**，不会出现"预览 / 产品 / 测试各写一遍"的漂移。
     *
     * ## 圆面外填什么
     *
     * 圆面外的纹素填**轮廓色**（[edgeDirectionAt] 的方向，μ = 0），而不是黑：
     * 双线性采样在轮廓处会吸到相邻纹素，填黑会让圆面边缘出现一圈暗边。
     *
     * @param sizePx 边长（纹素，≥ 1）
     * @param appearance 外观参数
     * @param srgbEncoded `true` = 按 sRGB 编码写入（产品的默认口径，见 `StarAdapter.SURFACE_TEXTURE_SRGB`）；
     *   `false` = 直接把线性值乘 255（只在排查"真机是否把位图当线性用"时用）
     * @return 长度 `sizePx²` 的 ARGB（alpha 恒为 255）
     */
    fun renderArgb(sizePx: Int, appearance: StarAppearance, srgbEncoded: Boolean): IntArray {
        require(sizePx > 0) { "贴图边长必须为正：$sizePx" }
        val pixels = IntArray(sizePx * sizePx)
        val direction = DoubleArray(3)
        val color = FloatArray(3)
        for (row in 0 until sizePx) {
            val normalizedY = normalizedYOfRow(row, sizePx)
            val rowOffset = row * sizePx
            for (column in 0 until sizePx) {
                val normalizedX = normalizedXOfColumn(column, sizePx)
                if (!directionAt(normalizedX, normalizedY, direction)) {
                    edgeDirectionAt(normalizedX, normalizedY, direction)
                }
                colorInto(direction[0], direction[1], direction[2], appearance, color)
                val red = channelByte(encode(color[0], srgbEncoded))
                val green = channelByte(encode(color[1], srgbEncoded))
                val blue = channelByte(encode(color[2], srgbEncoded))
                pixels[rowOffset + column] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
        return pixels
    }

    /** 线性亮度 → 写进 8 位贴图的值（见 [renderArgb] 的 `srgbEncoded`）。 */
    internal fun encode(linear: Float, srgbEncoded: Boolean): Float {
        val clamped = linear.coerceIn(0f, 1f)
        if (!srgbEncoded) return clamped
        return if (clamped <= 0.0031308f) {
            clamped * 12.92f
        } else {
            1.055f * clamped.toDouble().pow(1.0 / 2.4).toFloat() - 0.055f
        }
    }

    /** 向下取整成 0..255 的字节值（浮点做 floor 而不是整数截断，负数才不会翻正）。 */
    fun channelByte(linear: Float): Int =
        (floor(linear.coerceIn(0f, 1f) * 255f + 0.5f)).toInt().coerceIn(0, 255)
}
