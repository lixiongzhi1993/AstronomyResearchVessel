package com.spacetraveler.predev.sky.galaxy

import com.spacetraveler.predev.sky.math.DeterministicRandom

/**
 * 按**形态 + 旋臂布局**造一颗星系配方。
 *
 * ## 为什么需要这一层
 *
 * [GalaxyParameters.milkyWay] 只描述"银河系这一类棒旋"。天球里还有椭圆、透镜、
 * 絮状、不规则——它们的差别不是"改两个亮度"，而是**盘 / 棒 / 核球 / 旋臂的相对权重**
 * 完全不同：椭圆没有盘也没有臂，絮状有盘但臂很短很碎，透镜有盘有核球几乎没有臂。
 *
 * 这里把这些差别落成配方数值，让天球里每个星系都是"用同一套模型生成的一颗**不同的**星系"，
 * 而不是同一个星系换亮度。
 *
 * ## 约定
 *
 * - 全部长度单位 kpc，角度单位度；
 * - 所有随机量来自传入的 [DeterministicRandom]，同一个 random 状态给出同一颗星系；
 * - 不改变"点光源 / 扩展天体分开归一化"（见 ADR-0003），这里只决定形状。
 */
object GalaxyFactory {

    /**
     * 造一颗星系。
     *
     * @param shape 形态大类
     * @param layout 旋臂条数与其来源
     * @param seed 星点 / 尘埃团块的种子（决定"脏点"，不决定形态）
     * @param random 形态随机源（棒角、螺距、盘标长、宏观结构……）
     * @param armScale 整体角径缩放：同一种形态的星系要有大有小，不能全一样大
     * @param catalogueId 有星表记录时传 id：结构按实测写死；`null` = 按形态随机
     */
    fun build(
        shape: GalaxyShape,
        layout: GalaxyArmLayout,
        seed: Long,
        random: DeterministicRandom,
        armScale: Double = 1.0,
        catalogueId: String? = null,
    ): GalaxyParameters {
        // 盘半径：同类星系也要有 3–5 倍的大小差异，否则"尺度感"就没了。
        val diskRadius = random.nextBetween(9.0, 17.5) * armScale
        // 臂宽随条数反比：6 条臂不可能和 2 条臂一样宽。
        val visibleArms = layout.majorArmCount.coerceAtLeast(1)
        val armWidth = (2.7 * 2.0 / visibleArms).coerceIn(0.55, 2.40) * armScale
        // 絮状星系的臂更短：从更大的半径才开始。
        val armStart = diskRadius * when (shape) {
            GalaxyShape.FLOCCULENT_SPIRAL -> random.nextBetween(0.34, 0.48)
            GalaxyShape.IRREGULAR -> random.nextBetween(0.30, 0.42)
            else -> random.nextBetween(0.22, 0.30)
        }

        val base = GalaxyParameters(
            seed = seed,
            diskScaleLengthKpc = diskRadius / random.nextBetween(4.6, 6.4),
            diskRadiusKpc = diskRadius,
            diskScaleHeightKpc = random.nextBetween(0.22, 0.34),
            // 旋臂条数**不在这里**定：`GalaxyParameters` 要求 `armCount == 0` 时
            // `armBoost == 0`，而 armBoost 要由形态分支决定。所以先留默认值建底，
            // 等形态增益都填好之后，在函数末尾一次性把条数 + 兜底写进去。
            armBoost = 0.0,
            armPitchDegrees = random.nextBetween(10.0, 20.0),
            armStartRadiusKpc = armStart,
            armWidthKpc = armWidth,
            armWidthGrowth = random.nextBetween(0.06, 0.14),
            armFeathering = random.nextBetween(0.22, 0.40),
            armPhaseDegrees = random.nextBetween(0.0, 360.0),
            warpPhaseDegrees = random.nextBetween(0.0, 360.0),
            dustArmOffsetDegrees = random.nextBetween(9.0, 13.0),
        )

        val shaped = when (shape) {
            GalaxyShape.GRAND_DESIGN_SPIRAL -> base.copy(
                // 大设计旋涡：两条长臂、臂间干净、棒很弱。
                barGain = 0.6,
                barHalfLengthKpc = random.nextBetween(2.0, 3.0),
                bulgeEffectiveRadiusKpc = random.nextBetween(0.7, 1.1),
                armBoost = random.nextBetween(2.4, 3.2),
                interArmFloor = random.nextBetween(0.14, 0.20),
                secondaryArmContrast = 0.0,
                dustTauPerKpc = random.nextBetween(22.0, 34.0),
            )

            GalaxyShape.MULTI_ARM_SPIRAL -> base.copy(
                // 多臂：臂多、彼此不等长（用 feather 做分叉），棒弱。
                barGain = 0.4,
                barHalfLengthKpc = random.nextBetween(1.6, 2.6),
                bulgeEffectiveRadiusKpc = random.nextBetween(0.5, 0.9),
                armBoost = random.nextBetween(1.5, 2.2),
                interArmFloor = random.nextBetween(0.18, 0.26),
                armFeathering = random.nextBetween(0.35, 0.55),
                dustTauPerKpc = random.nextBetween(16.0, 26.0),
            )

            GalaxyShape.FLOCCULENT_SPIRAL -> base.copy(
                // 絮状：臂很短、很碎，几乎没有对比；盘面自身就有一层斑点状的光。
                barGain = 0.3,
                barHalfLengthKpc = random.nextBetween(1.4, 2.2),
                bulgeEffectiveRadiusKpc = random.nextBetween(0.4, 0.7),
                armBoost = random.nextBetween(0.55, 1.00),
                interArmFloor = random.nextBetween(0.34, 0.46),
                armFeathering = random.nextBetween(0.70, 1.10),
                dustTauPerKpc = random.nextBetween(10.0, 18.0),
            )

            GalaxyShape.BARRED_SPIRAL -> base.copy(
                // 棒旋：棒是主角，臂从棒端甩出。
                barGain = random.nextBetween(2.2, 3.2),
                barHalfLengthKpc = random.nextBetween(3.2, 5.2),
                barAngleDegrees = random.nextBetween(0.0, 180.0),
                bulgeEffectiveRadiusKpc = random.nextBetween(0.8, 1.3),
                armBoost = random.nextBetween(2.0, 2.8),
                interArmFloor = random.nextBetween(0.18, 0.24),
                dustTauPerKpc = random.nextBetween(20.0, 32.0),
            )

            GalaxyShape.LENTICULAR -> base.copy(
                // 透镜：有盘、有核球、几乎没有臂；尘埃是一条薄带而不是臂上的暗纹。
                barGain = 0.5,
                barHalfLengthKpc = random.nextBetween(1.6, 2.6),
                bulgeEffectiveRadiusKpc = random.nextBetween(1.4, 2.4),
                bulgeGain = 2.2,
                diskScaleHeightKpc = random.nextBetween(0.18, 0.26),
                diskYoungStarShare = 0.03,
                armYoungStarBoost = 0.0,
                dustTauPerKpc = random.nextBetween(28.0, 44.0),
                diskGain = 1.6,
                youngDiskGain = 1.2,
            )

            GalaxyShape.ELLIPTICAL -> base.copy(
                // 椭圆：没有盘、没有臂、没有尘埃；光全部来自一个巨大的核球 + 极淡的晕。
                barGain = 0.0,
                barHalfLengthKpc = 1.0,
                bulgeEffectiveRadiusKpc = random.nextBetween(2.0, 3.6) * armScale,
                bulgeFlattening = random.nextBetween(0.72, 1.0),
                bulgeGain = 2.6,
                diskScaleLengthKpc = random.nextBetween(3.0, 5.0) * armScale,
                diskScaleHeightKpc = random.nextBetween(0.8, 1.4) * armScale,
                diskGain = 0.10,
                youngDiskGain = 0.05,
                diskYoungStarShare = 0.02,
                armYoungStarBoost = 0.0,
                dustTauPerKpc = 0.0,
                dustGain = 0.0,
                haloGain = 0.020,
                thickDiskFraction = 0.55,
                thickDiskScaleHeightKpc = random.nextBetween(1.2, 2.0) * armScale,
            )

            GalaxyShape.IRREGULAR -> base.copy(
                // 不规则：一条棒 / 一段臂 + 一团亮斑；盘面很厚，也没有对称的暗纹。
                barGain = random.nextBetween(1.8, 2.8),
                barHalfLengthKpc = random.nextBetween(0.9, 1.8),
                bulgeEffectiveRadiusKpc = random.nextBetween(0.3, 0.6),
                armBoost = random.nextBetween(0.7, 1.2),
                interArmFloor = random.nextBetween(0.30, 0.44),
                armFeathering = random.nextBetween(0.9, 1.4),
                diskScaleHeightKpc = random.nextBetween(0.35, 0.55),
                dustTauPerKpc = random.nextBetween(6.0, 14.0),
            )
        }

        // 旋臂条数在这里**一次性**写进去，并按"有没有臂"兜底。
        // 条数为 0 就是"没有臂"，任何残留的臂增益 / 年轻星加成都会在模型里
        // 画出一条并不存在的亮弧（`GalaxyParameters.init` 也会拦）。
        // 放在末尾而不是每个分支里判断，是因为"以后再加一个形态分支"才是真正的风险点。
        val hasArms = layout.totalArmCount() > 0

        // 宏观结构：有星表记录的按实测；没有的按形态 + 观测频率随机。
        // 星表里没有这个 id（例如以后新增的近邻星系）时退回随机，不让它变成"没有二级结构"的样板。
        val catalogueFeatures = catalogueId?.let {
            GalaxyStructureFactory.catalogue(
                id = it,
                diskRadiusKpc = shaped.diskRadiusKpc,
                barHalfLengthKpc = shaped.barHalfLengthKpc,
                barAngleDegrees = shaped.barAngleDegrees,
            )
        }.orEmpty()
        val drawnFeatures = if (catalogueFeatures.isNotEmpty()) {
            catalogueFeatures
        } else {
            GalaxyStructureFactory.randomFor(
                shape = shape,
                diskRadiusKpc = shaped.diskRadiusKpc,
                barHalfLengthKpc = shaped.barHalfLengthKpc,
                barAngleDegrees = shaped.barAngleDegrees,
                random = random,
            )
        }
        // 没有旋臂的形态不可能有"臂分支"：它会在一个没有主臂的盘上画出一撮孤立的刻丝。
        val features = if (hasArms) drawnFeatures else drawnFeatures.filterNot { it.kind == GalaxyFeatureKind.ARM_BRANCH }

        return shaped.copy(
            armCount = layout.majorArmCount,
            secondaryArmCount = layout.minorArmCount,
            secondaryArmContrast = if (hasArms) layout.minorContrast else 0.0,
            armBoost = if (hasArms) shaped.armBoost else 0.0,
            armYoungStarBoost = if (hasArms) shaped.armYoungStarBoost else 0.0,
            features = features,
        )
    }

    /**
     * 从"已知星系"记录造配方：形态与旋臂条数都用实测值。
     *
     * @param known 近邻星系表里的一条
     * @param seed 星点 / 尘埃团块种子
     */
    fun build(known: KnownGalaxy, seed: Long): GalaxyParameters {
        val random = DeterministicRandom(seed xor 0x2545F4914F6CDD1DL)
        return build(
            shape = known.shape,
            layout = known.layout,
            seed = seed,
            random = random,
            // 大角径的星系在同类里也偏大；用角径的立方根压一下，避免 M31 变成 3 倍大的银河。
            armScale = Math.cbrt(known.majorAxisDegrees.coerceIn(0.1, 12.0) / 1.2).coerceIn(0.75, 1.45),
            catalogueId = known.id,
        )
    }
}
