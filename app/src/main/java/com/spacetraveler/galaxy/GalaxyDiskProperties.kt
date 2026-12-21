package com.spacetraveler.galaxy

/**
 * 星系底盘着色器要的那一组参数（**纯数据，无平台类型**）。
 *
 * ## 为什么单独一个文件
 *
 * 着色器那边的 `galaxyDisk(...)` 有 15 个 float 端口，其中 12 个是"配方归一化后的量"
 * （长度一律除以盘半径、角度一律度、条数一律 float）。换算是纯算术，必须能在 JVM 里测
 * —— 上机之前要能回答"同一个 id 是否给同一份参数""极端配方会不会除零"。
 *
 * ## 归一化的口径
 *
 * 着色器按「盘半径 = 1」工作：四边形 object 空间 ±0.5，`fragPos.xy * 2` 之后
 * `r ∈ [0,1]` 就是盘半径。所以所有长度型字段都在这里除以 [diskRadiusKpc]，
 * **不要**在着色器里除（那边拿不到盘半径，只有一个已经归一化的数）。
 *
 * @param axisRatio 短轴 / 长轴（0.05–1）。**必须**与 `createGalaxyModelMeshModel` 的
 *   `sinTilt` 相同，否则星点会浮在盘外
 * @param diskScaleNorm 盘标长 / 盘半径
 * @param bulgeNorm 核球有效半径 / 盘半径
 * @param barLengthNorm 棒半长 / 盘半径（0 = 无棒）
 * @param barWidthNorm 棒半宽 / 盘半径
 * @param barAngleDeg 棒方位角（度）
 * @param armCount 主旋臂条数（0 = 无旋臂）
 * @param armPitchDeg 旋臂螺距角（度，正数）
 * @param armStartNorm 旋臂起始半径 / 盘半径
 * @param armWidthNorm 旋臂半宽 / 盘半径
 * @param armBoost 臂脊相对臂间的亮度增量
 * @param dustStrength 尘埃暗带强度（0 = 无暗带）
 * @param seedOffset 盘面相位的种子偏移（0–1），同一 id 必须给同一个值
 */
data class GalaxyDiskProperties(
    val axisRatio: Float,
    val diskScaleNorm: Float,
    val bulgeNorm: Float,
    val barLengthNorm: Float,
    val barWidthNorm: Float,
    val barAngleDeg: Float,
    val armCount: Float,
    val armPitchDeg: Float,
    val armStartNorm: Float,
    val armWidthNorm: Float,
    val armBoost: Float,
    val dustStrength: Float,
    val seedOffset: Float,
)

/**
 * 把一份星系配方换算成着色器参数。
 *
 * ## 为什么每个量都要夹
 *
 * `.usda` 里的默认值是产品默认配方；但配方来自星表（`GalaxyStructureFactory` 会按
 * 观测频率填入环、羽毛等结构，半径可能超出盘半径）。着色器里没有 `if` 兜底的空间
 * （端口值直接进 GPU），所以**夹取必须在这里做**：除数是 0 就是空白画面，
 * 而且不会报错 —— 这类错误在设备上极难定位。
 *
 * @param parameters 星系配方（`GalaxyModelRecipe.of(id)` 的产物）
 * @param axisRatio 盘面短轴 / 长轴（与星点网格同一个值）
 * @return 可直接逐端口喂给 `ShaderGraphMaterial.setParameter` 的参数组
 */
fun galaxyDiskPropertiesOf(
    parameters: GalaxyParameters,
    axisRatio: Double,
): GalaxyDiskProperties {
    val radiusKpc = parameters.diskRadiusKpc
    // 盘半径为 0 / 负数 / NaN 的坏配方：退回"盘半径 = 1 kpc"，让画面至少是"一个盘"。
    val safeRadius = if (radiusKpc.isFinite() && radiusKpc > 0.0) radiusKpc else 1.0
    return GalaxyDiskProperties(
        axisRatio = axisRatio.toFloat().coerceIn(MINIMUM_AXIS_RATIO, 1f),
        diskScaleNorm = normalizedLengthRatio(parameters.diskScaleLengthKpc, safeRadius, fallback = 0.16f),
        bulgeNorm = normalizedLengthRatio(parameters.bulgeEffectiveRadiusKpc, safeRadius, fallback = 0.06f),
        barLengthNorm = normalizedLengthRatio(parameters.barHalfLengthKpc, safeRadius, fallback = 0f),
        barWidthNorm = normalizedLengthRatio(parameters.barHalfWidthKpc, safeRadius, fallback = 0.05f),
        barAngleDeg = parameters.barAngleDegrees.toFloat().takeIf { it.isFinite() } ?: 0f,
        armCount = parameters.armCount.coerceIn(0, MAXIMUM_ARM_COUNT).toFloat(),
        armPitchDeg = parameters.armPitchDegrees.toFloat().coerceIn(MINIMUM_PITCH_DEGREES, 60f),
        armStartNorm = normalizedLengthRatio(parameters.armStartRadiusKpc, safeRadius, fallback = 0.25f),
        armWidthNorm = normalizedLengthRatio(parameters.armWidthKpc, safeRadius, fallback = 0.08f),
        armBoost = parameters.armBoost.toFloat().coerceIn(0f, MAXIMUM_ARM_BOOST),
        dustStrength = parameters.dustGain.toFloat().coerceIn(0f, MAXIMUM_DUST_STRENGTH),
        seedOffset = seedOffsetOf(parameters.seed),
    )
}

/**
 * 种子 → 盘面相位偏移（0–1）。
 *
 * ## 为什么是散列而不是取模
 *
 * `GalaxyParameters.milkyWay(seed)` 的种子是 **1、2、3…** 这样的小整数。取模再除以模数
 * 会让相邻种子得到 `0.000001` 与 `0.000002` —— 两个星系几乎同一个盘，只是转了 0.000006 圈，
 * 而设计要求"同屏两个星系不能像复制品"。所以先把 Long 打散成散列（SplitMix64 的收尾混合），
 * 再取高 24 位。
 *
 * @param seed 星系种子（`GalaxyParameters.seed`）
 * @return `[0, 1)`；`seed = 0` 给 0（便于"默认配方"复现）
 */
fun seedOffsetOf(seed: Long): Float {
    if (seed == 0L) return 0f
    var scrambled = seed
    scrambled = (scrambled xor (scrambled ushr 33)) * SPLITMIX_MULTIPLIER_A
    scrambled = (scrambled xor (scrambled ushr 29)) * SPLITMIX_MULTIPLIER_B
    scrambled = scrambled xor (scrambled ushr 32)
    // 只取高位：低位在小种子上几乎是连续整数，正是上面要避免的"相邻种子几乎同相"。
    val highBits = (scrambled ushr 40).toInt() and SEED_PHASE_MASK
    return highBits.toFloat() / SEED_PHASE_SCALE.toFloat()
}

/** 长度 / 盘半径，并夹到 [0, 1.5]：超出盘半径 1.5 倍的结构在盘面里已经没有意义。 */
internal fun normalizedLengthRatio(lengthKpc: Double, radiusKpc: Double, fallback: Float): Float {
    if (!lengthKpc.isFinite() || lengthKpc <= 0.0) return fallback
    if (!radiusKpc.isFinite() || radiusKpc <= 0.0) return fallback
    return (lengthKpc / radiusKpc).toFloat().coerceIn(0f, 1.5f)
}

/** 轴比下限：再小就是把盘看成一条线，除法没有意义（与 `.usda` 的 0.05 一致）。 */
private const val MINIMUM_AXIS_RATIO = 0.05f

/** 旋臂条数上限：再多的话角宽会小到亚像素，只剩摩尔纹。 */
private const val MAXIMUM_ARM_COUNT = 8

/** 螺距角下限（度）：0 度是圆环、负数会反卷，都不是旋臂。 */
private const val MINIMUM_PITCH_DEGREES = 2f

/** 臂对比度上限：超过它整盘只剩臂脊，臂间全黑。 */
private const val MAXIMUM_ARM_BOOST = 8f

/** 尘埃强度上限：超过它暗带会吃成黑线（CPU 侧 `dustTauPerKpc` 踩过同一个坑）。 */
private const val MAXIMUM_DUST_STRENGTH = 3f

/** SplitMix64 收尾混合的第一乘子（公开常数）。 */
private const val SPLITMIX_MULTIPLIER_A = -0xae502812aa7333L

/** SplitMix64 收尾混合的第二乘子（公开常数）。 */
private const val SPLITMIX_MULTIPLIER_B = -0x3b314601e57a13adL

/** 取散列的高 24 位当 [0,1) 的分子。 */
private const val SEED_PHASE_MASK = 0xFFFFFF

/** 高 24 位的分母。 */
private const val SEED_PHASE_SCALE = 0x1000000
