package com.spacetraveler.star

import com.spacetraveler.math.SeededNoise
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow

/**
 * 吸积盘的**程序化强度函数**（贴图由适配层逐纹素生成，本文件不碰 Bitmap）。
 *
 * ## 为什么黑洞不能复用日冕贴图
 *
 * 日冕的形状是**放射状冕流**（[StarCorona]：`cos(nθ)` 谐波沿半径方向拉出条纹），
 * 那是恒星磁场的产物。吸积盘是**绕黑洞旋转的薄盘**，看起来必须是
 * "一圈细亮环 + 环外一条逐渐变暗的盘面"，两者一眼就能分开。
 * 把日冕贴图套到黑洞上，会得到一个"会喷火的黑色圆点"。
 *
 * ## 三层结构
 *
 * | 层 | 归一化半径 | 依据 | 这里怎么画 |
 * | --- | --- | --- | --- |
 * | 阴影 | `< 0.40` | 光子球以内的光逃不出来，可见光里是纯黑 | 强度恒 0（不能给阴影加亮） |
 * | 光子环 | `≈ 0.45` | 强引力透镜把盘的后方弯到阴影边缘，形成一圈细亮环 | 高斯细环，峰值 1.0 |
 * | 盘面 | `0.45 – 0.92` | 盘从 ISCO 向外延展，亮度按 `r^-2` 量级衰减 | 幂律衰减 + 角向条纹 |
 *
 * ## 为什么纹理坐标的 0.45 就是"阴影轮廓"
 *
 * 光晕公告板的半边长由 `StarLayerLayout.coronaHalfSizeM` 决定，等于 `R / DISC_EDGE_RATIO`
 * （[StarCorona.DISC_EDGE_RATIO] = 0.45）。也就是说**贴图里的 0.45 恰好落在光球的轮廓上**。
 * 所以这里把光子环放在 0.45，不需要任何布局参数，也不会与光球错位。
 *
 * ## 多普勒不对称
 *
 * 盘的一侧朝观察者运动、另一侧远离，亮温按 `(1 ∓ β)/(1 ± β)` 的四次方变化，
 * 观感是"一侧明显更亮"。这里用 `1 + β·cos θ` 的线性近似：真实值对黑洞尺度
 * 可以差一个数量级，但线性项足以让它读作"在转"，而不是一张静止的环。
 */
object AccretionRing {

    /** 阴影的归一化半径：小于它一律为 0（阴影里没有可见光）。 */
    const val SHADOW_RADIUS = 0.40f

    /**
     * 光子环的归一化半径。
     *
     * 必须**等于** `StarCorona.DISC_EDGE_RATIO`（0.45）：那是光球轮廓在贴图里的位置，
     * 环压在轮廓上才像"阴影边缘被照亮"。有一条单测锁住这个等式。
     */
    const val PHOTON_RING_RADIUS = StarCorona.DISC_EDGE_RATIO

    /** 光子环的厚度（归一化半径的高斯 σ）。0.028 ≈ 盘半径的 6%，在 14° 半角上约 35 px。 */
    private const val RING_SIGMA = 0.028f

    /** 光子环的权重（相对峰值）。 */
    private const val RING_WEIGHT = 1.0f

    /** 盘面的起始归一化半径（= 光子环外侧，盘在阴影之外）。 */
    private const val DISC_INNER = PHOTON_RING_RADIUS

    /** 盘面的外缘归一化半径：到它必须严格归零，否则贴图边界会出现一条直边。 */
    private const val DISC_OUTER = 0.92f

    /** 盘面最亮处的权重（贴着光子环外侧）。 */
    private const val DISC_WEIGHT = 0.42f

    /**
     * 盘面亮度的径向幂次。
     *
     * 2.2 ≈ 真实薄盘的 `r^-3`（温度 `r^-3/4`，黑体辐射 ~`T^4`）在视觉亮度上的近似 ——
     * 用 3 会在贴图上掉得太快，整条盘只剩一条线；用 1.5 又太均匀，看不出"内热外冷"。
     */
    private const val DISC_FALLOFF_POWER = 2.2

    /** 盘面条纹的角向谐波次数（质数，避免等距花瓣感）。 */
    private val DISC_HARMONICS = intArrayOf(7, 11, 23)

    /** 各谐波权重。 */
    private val DISC_HARMONIC_WEIGHTS = floatArrayOf(0.5f, 0.3f, 0.2f)

    /** 盘面条纹对亮度的调制幅度（±）。 */
    private const val DISC_STREAK_AMPLITUDE = 0.35f

    /** 盘面的多普勒不对称幅度（±）：`cos θ` 一侧更亮。 */
    private const val DISC_DOPPLER = 0.30f

    /** 光子环的多普勒不对称幅度。比盘面小：环本身是透镜成像，两侧都亮。 */
    private const val RING_DOPPLER = 0.12f

    /** 相位哈希的通道号（与日冕 / 日珥错开，避免相位序列重合）。 */
    private const val RING_PHASE_CHANNEL = 23

    /**
     * 归一化半径 [radius] 处的吸积盘强度。
     *
     * @param radius 归一化半径：0 = 板心（= 天体中心），1 = 贴图边界（= 2.22 × 阴影半径）
     * @param angleRadians 该纹素相对板心的极角（弧度，0..2π）
     * @param seed 相位种子：同一个黑洞永远同一套盘面条纹
     * @return 强度 0–1；阴影内部（`< SHADOW_RADIUS`）与贴图边界处恒为 0
     */
    fun intensityAt(radius: Float, angleRadians: Double, seed: Long): Float {
        if (radius <= SHADOW_RADIUS || radius >= 1f) return 0f

        val doppler = 1.0 + DISC_DOPPLER * cos(angleRadians)

        // ① 光子环：以 0.45 为中心的高斯细环，压在阴影轮廓上
        val ringOffset = ((radius - PHOTON_RING_RADIUS) / RING_SIGMA).toDouble()
        val ring =
            RING_WEIGHT * exp(-(ringOffset * ringOffset)) *
                (1.0 + RING_DOPPLER * cos(angleRadians))

        // ② 盘面：从环外向 0.92 衰减，边界处归零（否则贴图边上会出现一条直边）
        val disc =
            if (radius <= DISC_INNER) {
                0.0
            } else {
                val fromInner =
                    ((radius.toDouble() - DISC_INNER) / (DISC_OUTER - DISC_INNER)).coerceIn(0.0, 1.0)
                val radial = (radius / DISC_INNER).toDouble().pow(-DISC_FALLOFF_POWER)
                // 外缘平滑收边：`1 − t²` 的平方在 t=1 处一阶导为 0
                val edge = (1.0 - fromInner * fromInner).pow(2.0)
                DISC_WEIGHT * radial * edge * streakFactor(angleRadians, seed)
            }

        return ((ring + disc) * doppler).toFloat().coerceIn(0f, 1f)
    }

    /**
     * 角向条纹（`1 ± 0.35`）：让盘面看起来在转、不是一张均匀的环。
     *
     * 与日冕同一种做法（多谐波叠加），但**不沿半径方向**：条纹只随角度变，
     * 于是它在盘面上是"径向的亮暗扇区"，正是差速转动下被剪切的等离子体条带。
     */
    private fun streakFactor(angleRadians: Double, seed: Long): Double {
        var sum = 0.0
        for (index in DISC_HARMONICS.indices) {
            val harmonic = DISC_HARMONICS[index]
            val phase = SeededNoise.hashToUnit(seed, harmonic, RING_PHASE_CHANNEL, 0) * 2.0 * PI
            sum += DISC_HARMONIC_WEIGHTS[index] * (cos(harmonic * angleRadians + phase) * 0.5 + 0.5)
        }
        return 1.0 + DISC_STREAK_AMPLITUDE * (sum * 2.0 - 1.0)
    }
}
