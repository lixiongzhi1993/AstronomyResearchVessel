package com.spacetraveler.universe

/**
 * 程序化天空（阶段 D）的**星系形态 + 观察点**参数。
 *
 * ## 为什么这些参数要"由种子派生"
 *
 * 设计文档要求程序化档不是"画一张好看的星空"，而是把密度场沿视线积起来
 * （`docs/design/sky-generation-research.md` §4.1）。积分需要两类输入：
 *
 * 1. 星系本身的形态（旋臂数、螺距角、盘的标长 / 标高、核球、尘埃）；
 * 2. 观察者**在这个星系内部**的位置（银心距、高度、方位）。
 *
 * 这两类数据 OpenNGC / Abell 都没有，而重新引入导航层级或给 `WarpLocation`
 * 加字段会推翻"不写母星系字段"的拍板（见设计稿 §6 决策 #1）。
 * 所以按调研稿 §6 的建议：**全部由 `galaxyId` 的种子派生**。
 * 同一个星系在任何设备、任何启动顺序上都是同一套参数、同一片天。
 *
 * ## 文献出处（只记"参数从哪来"，不抄实现）
 *
 * | 量 | 来源 |
 * | --- | --- |
 * | 薄盘 / 厚盘 / 晕的标长、标高、比例、太阳位置 | Jurić et al. 2008, ApJ 673, 864, Table 10 |
 * | 尘埃盘标长、基准标高、张开系数 | Drimmel & Spergel 2001, ApJ 556, 181 |
 * | 螺距角与哈勃类型的对应（转折螺距角 Φ） | Ringermacher & Mead 2009, MNRAS 397, 164, Table 1 |
 * | 消光与红化（R_V=3.1、平面 A_V≈1 mag/kpc） | 常引值，见调研稿 §4.4 |
 * | 亮度锚点（银心 22.92、北银极 23.83 mag/arcsec²） | Leinert et al. 1998, A&AS 127, 1, Table 24 |
 *
 * ## 单位
 *
 * 长度一律 **kpc**，角度一律**度**。观察者位置用星系盘坐标系：
 * 盘面为 `z = 0`，原点在星系中心，`+x` 指向"银心方向"（观察者看到的 `l = 0°`）。
 *
 * @param galaxyId 星系稳定 id（种子来源，也进日志）
 * @param galaxyClass 形态（旋涡 / 椭圆），决定有没有旋臂
 * @param armCount 旋臂条数。2 = 恒星示踪的主导臂数（Drimmel & Spergel 2001）
 * @param pitchAngleDegrees 螺距角（度）。Sa 19–22、Sb 23–25、Sc 29–31（Ringermacher & Mead 2009）
 * @param armStrength 旋臂密度波振幅（薄盘的乘性扰动幅度，0 = 无旋臂）
 * @param thinScaleLengthKpc 薄盘径向标长（Jurić 2008：2.6）
 * @param thinScaleHeightKpc 薄盘标高（Jurić 2008：0.3）
 * @param thickScaleLengthKpc 厚盘径向标长（3.6）
 * @param thickScaleHeightKpc 厚盘标高（0.9）
 * @param thickFraction 厚盘相对薄盘的数密度比例（0.12）
 * @param haloFraction 晕相对薄盘的归一化比例（0.0051）
 * @param haloExponent 晕的幂律指数（−2.8）
 * @param haloFlattening 晕的 z 方向压扁系数（0.64）
 * @param bulgeRadiusKpc 核球的高斯半径（1.0，显示器约定值，见类注释）
 * @param bulgeFlattening 核球的 z 方向压扁（0.6）
 * @param bulgeWeight 核球的光度权重（只影响亮度配比，不影响星数密度）
 * @param dustScaleLengthKpc 尘埃盘径向标长（Drimmel & Spergel 2001：2.26 kpc）
 * @param dustHeightKpc 尘埃盘基准标高（134.4 pc）
 * @param dustFlareKpcPerKpc 尘埃盘张开系数（14.8 pc/kpc，`R > 4.40 kpc` 起）
 * @param dustStrength 消光强度倍数。1.0 = 银道面内 `A_V ≈ 1 mag/kpc` 的标定
 * @param dustInnerHoleFraction 尘埃在星系中心的**剩余比例**。真实尘埃面密度在 4–5 kpc 有峰，
 *   中心反而低；不压这一项会让"看向银心"的视线在 2 kpc 内就被尘埃吃光（`A_V > 80`）
 * @param dustInnerHoleKpc 上述抑制的径向尺度（高斯，kpc）
 * @param observerRadiusKpc 观察者的银心距（kpc）
 * @param observerHeightKpc 观察者离盘面的高度（kpc，可为负）
 * @param observerAzimuthDegrees 观察者的方位角（度，`0` = 落在 +x 轴上）
 */
data class GalaxySkyParameters(
    val galaxyId: String,
    val galaxyClass: GalaxyClass,
    val armCount: Int,
    val pitchAngleDegrees: Float,
    val armStrength: Float,
    val thinScaleLengthKpc: Float,
    val thinScaleHeightKpc: Float,
    val thickScaleLengthKpc: Float,
    val thickScaleHeightKpc: Float,
    val thickFraction: Float,
    val haloFraction: Float,
    val haloExponent: Float,
    val haloFlattening: Float,
    val bulgeRadiusKpc: Float,
    val bulgeFlattening: Float,
    val bulgeWeight: Float,
    val dustScaleLengthKpc: Float,
    val dustHeightKpc: Float,
    val dustFlareKpcPerKpc: Float,
    val dustStrength: Float,
    val dustInnerHoleFraction: Float,
    val dustInnerHoleKpc: Float,
    val observerRadiusKpc: Float,
    val observerHeightKpc: Float,
    val observerAzimuthDegrees: Float,
) {
    /** 观察者所在的盘面半径与高度是否会让积分退化（贴在中心 / 盘面外）。 */
    val observerIsInsideDisk: Boolean
        get() = observerRadiusKpc > MIN_OBSERVER_RADIUS_KPC && observerRadiusKpc < 20f

    companion object {
        /** 观察者银心距下限（kpc）：再近就落在核球里，"盘"的整片天空不成立。 */
        const val MIN_OBSERVER_RADIUS_KPC = 3.5f
    }
}

/**
 * 由 `galaxyId` 派生一套 [GalaxySkyParameters]。
 *
 * ## 为什么不引入新的随机源
 *
 * 与 [GalacticSkyLayout.morphologyOfGalaxy] 用同一个 `fnv1a64` + `SplitMix64`，
 * 所以"这个星系是旋涡还是椭圆"（外面看到的形状）与"站进去看到什么天"是同一个种子 ——
 * 不会出现"外面是蓝旋涡、进到里面却是椭圆核球的天"。
 *
 * ## 为什么参数只做小幅抖动
 *
 * 文献给的是**银河系**的值。把一个 Sc 星系的标长也在 2.6 ± 15% 内抖动，
 * 是在承认"我们没有别的星系的实测形态参数"（调研稿 §6 的数据缺口），
 * 而不是假装能推出每一个星系。抖动的目的是"换星系必然换天"，
 * 不是"造出统计学正确的星系群"。
 */
object GalaxySkyParametersDerivation {

    /** 旋涡星系螺距角的基准（度）。Sc 的实测区间 29–31° 取中值。 */
    const val SPIRAL_PITCH_ANGLE_DEGREES = 30f

    /** 椭圆星系沿用的螺距角（度）。Sa 区间 19–22° 取中值；椭圆没有旋臂，只用来定盘面。 */
    const val ELLIPTICAL_PITCH_ANGLE_DEGREES = 20.5f

    /** 螺距角的种子抖动幅度（度）。±2° 与 Ringermacher & Mead 的实测区间宽度一致。 */
    const val PITCH_ANGLE_JITTER_DEGREES = 2f

    /** 旋涡星系的旋臂密度波振幅。0.35 给出"能读出臂、但盘面不裂开"的对比度。 */
    const val SPIRAL_ARM_STRENGTH = 0.35f

    /** 旋臂条数：恒星示踪的主导臂数（HII 区示踪是 4 条，见调研稿 §4.3）。 */
    const val ARM_COUNT = 2

    /**
     * 派生一套参数。
     *
     * @param galaxyId 星系稳定 id（`WarpTarget.id`）
     * @return 参数；同一个 id 永远得到同一份
     */
    fun of(galaxyId: String): GalaxySkyParameters {
        val random = SplitMix64(fnv1a64("$galaxyId/sky-params"))
        val morphology = GalacticSkyLayout.morphologyOfGalaxy(galaxyId)
        val isSpiral = morphology.galaxyClass != GalaxyClass.ELLIPTICAL
        val pitchBase = if (isSpiral) SPIRAL_PITCH_ANGLE_DEGREES else ELLIPTICAL_PITCH_ANGLE_DEGREES
        val pitch =
            pitchBase + (random.nextDouble() * 2.0 - 1.0).toFloat() * PITCH_ANGLE_JITTER_DEGREES
        // 标长 / 标高：文献值是银河系的，按 ±15% 抖动。椭圆盘略厚（没有年轻星族的薄盘）
        val thickness = if (isSpiral) 1f else 1.5f
        return GalaxySkyParameters(
            galaxyId = galaxyId,
            galaxyClass = morphology.galaxyClass,
            armCount = ARM_COUNT,
            pitchAngleDegrees = pitch,
            armStrength = if (isSpiral) SPIRAL_ARM_STRENGTH else 0f,
            thinScaleLengthKpc = 2.6f * jitter(random, 0.15f),
            thinScaleHeightKpc = 0.3f * thickness * jitter(random, 0.15f),
            thickScaleLengthKpc = 3.6f * jitter(random, 0.15f),
            thickScaleHeightKpc = 0.9f * thickness * jitter(random, 0.15f),
            thickFraction = 0.12f,
            haloFraction = 0.0051f,
            haloExponent = 2.8f,
            haloFlattening = 0.64f,
            bulgeRadiusKpc = if (isSpiral) 1.0f else 2.2f,
            bulgeFlattening = 0.6f,
            bulgeWeight = if (isSpiral) 3.0f else 6.0f,
            dustScaleLengthKpc = 2.26f,
            dustHeightKpc = 0.1344f,
            dustFlareKpcPerKpc = 0.0148f,
            dustStrength = if (isSpiral) 1f else 0.6f,
            dustInnerHoleFraction = 0.15f,
            dustInnerHoleKpc = 2.0f,
            // 观察点：银心距 6–10.5 kpc（避免落进核球，也避免站到盘外）；
            // 高度 ±0.12 kpc（薄盘标高 0.3 以内 → 视野里始终有一条贯穿的带）
            observerRadiusKpc = 6f + random.nextDouble().toFloat() * 4.5f,
            observerHeightKpc = (random.nextDouble() * 2.0 - 1.0).toFloat() * 0.12f,
            observerAzimuthDegrees = random.nextDouble().toFloat() * 360f,
        )
    }

    /**
     * 以 1 为中心的确定性抖动。
     *
     * @param random 该星系的随机序列
     * @param amplitude 最大相对偏移（0.15 = ±15%）
     */
    private fun jitter(random: SplitMix64, amplitude: Float): Float =
        1f + (random.nextDouble() * 2.0 - 1.0).toFloat() * amplitude
}
