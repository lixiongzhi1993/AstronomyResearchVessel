package com.spacetraveler.predev.sky.sky

import com.spacetraveler.predev.sky.galaxy.GalaxyArmCatalog
import com.spacetraveler.predev.sky.galaxy.GalaxyArmLayout
import com.spacetraveler.predev.sky.galaxy.GalaxyFactory
import com.spacetraveler.predev.sky.galaxy.GalaxySeeds
import com.spacetraveler.predev.sky.galaxy.GalaxyShape
import com.spacetraveler.predev.sky.math.DeterministicRandom
import com.spacetraveler.predev.sky.math.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 天球上星系层的绘制统计。
 *
 * @param patchCount 走了"离屏渲染一颗三维星系"路径的个数
 * @param pointCount 走"只画一个高斯光点"路径的个数（角径 < 3 px）
 * @param seconds 整个星系层耗时
 */
data class SkyGalaxyDrawStats(
    val patchCount: Int,
    val pointCount: Int,
    val seconds: Double,
)

/**
 * 天球上的星系表：近邻已知星系 + 随机暗星系（星系模式），或星系团成员（团模式）。
 *
 * ## 旋臂条数怎么来
 *
 * 三类来源，优先级从高到低（见 [GalaxyArmLayout]）：
 *
 * 1. **实测**：M31 = 2 臂、M51 = 2 臂、M101 = 5 臂、银河系 = 4 臂……
 *    这些星系在天球上的位置、角径、位置角也用真实值，所以"南天有大麦哲伦云"
 *    这件事是真的，不是随机摆出来的；
 * 2. **形态**：椭圆 / 透镜没有旋臂，不规则星系只有一段臂；
 * 3. **随机**：其余按形态抽 1–6 条，权重按真实分布（2 臂最常见，5–6 臂很少但一定出现）。
 *
 * 条数**不是**全统一：随机源每个星系独立推进，同一天球里同时会有 0、1、2、3、4、5、6 臂。
 *
 * ## 星系团为什么"中间椭圆、外围旋涡"
 *
 * 真实星系团（室女团、后发团）的形态–密度关系就是这样：团心以 E / S0 为主，
 * 旋涡星系更多分布在外围。这里按"朝团心的对齐度"调早型星系概率，
 * 于是团心是一片黄红的椭球，外围才有带旋臂的蓝色盘。
 */
class SkyGalaxyField(
    private val parameters: SkyParameters,
    private val frame: GalacticFrame,
) {

    /** 全部星系（按生成顺序；贴片按这个顺序叠加）。 */
    val galaxies: List<SkyGalaxy> = when (parameters.mode) {
        SkyMode.GALAXY -> generateNearbyGalaxies()
        SkyMode.CLUSTER -> generateClusterMembers()
    }

    /** 成员数量，供指标与测试使用。 */
    fun count(): Int = galaxies.size

    /** 中心方向列表（团模式用来检查"是否向团心聚集"）。 */
    fun directions(): List<Vec3> = galaxies.map { it.direction }

    /** 每个星系的旋臂布局摘要，写进指标 md。 */
    fun armSummaries(): List<String> = galaxies.map { "${it.id}: ${it.armSummary}" }

    /** 把全部星系合成到画布上。 */
    fun draw(image: SkyImage, projection: SkyProjection) {
        drawWithStats(image, projection)
    }

    /**
     * 把全部星系合成到画布上，并返回统计（贴片 / 光点各多少个、各花多久）。
     *
     * 分开统计是因为两条路径的成本差三个量级：贴片要离屏渲染一颗三维星系（毫秒级），
     * 光点只是一次高斯 splat。烘焙立方体贴图时"贴片太多"是最常见的性能坑。
     */
    fun drawWithStats(image: SkyImage, projection: SkyProjection): SkyGalaxyDrawStats {
        if (galaxies.isEmpty()) return SkyGalaxyDrawStats(0, 0, 0.0)
        val gain = parameters.galaxyBrightnessGain
        var patchCount = 0
        var pointCount = 0
        val start = System.nanoTime()
        for (galaxy in galaxies) {
            when (SkyGalaxyStamp.draw(image, projection, galaxy, gain)) {
                SkyGalaxyStamp.DrawMode.PATCH -> patchCount++
                SkyGalaxyStamp.DrawMode.POINT -> pointCount++
                SkyGalaxyStamp.DrawMode.SKIPPED -> Unit
            }
        }
        val seconds = (System.nanoTime() - start) / 1e9
        return SkyGalaxyDrawStats(patchCount, pointCount, seconds)
    }

    // ------------------------------------------------------------------
    // 星系模式：近邻已知星系 + 暗星系
    // ------------------------------------------------------------------

    private fun generateNearbyGalaxies(): List<SkyGalaxy> {
        val result = mutableListOf<SkyGalaxy>()
        if (parameters.includeKnownGalaxies) {
            GalaxyArmCatalog.knownGalaxies.forEach { known ->
                // 已知星系的 seed 由 id 决定，与它在表里的位置无关：以后换顺序也还是同一颗 M31。
                val seed = GalaxySeeds.forCatalogue(parameters.seed, known.id)
                result += SkyGalaxy(
                    id = known.id,
                    direction = frame.directionForGalactic(
                        known.galacticLongitudeDegrees,
                        known.galacticLatitudeDegrees,
                    ),
                    majorAxisDegrees = known.majorAxisDegrees,
                    axisRatio = known.axisRatio,
                    positionAngleDegrees = known.positionAngleDegrees,
                    brightness = known.brightness,
                    parameters = GalaxyFactory.build(known, seed),
                    armSummary = known.layout.summary(),
                )
            }
        }

        val random = DeterministicRandom(parameters.seed xor 0x7FB5D329728EA185uL.toLong())
        val shapes = listOf(
            GalaxyShape.GRAND_DESIGN_SPIRAL,
            GalaxyShape.MULTI_ARM_SPIRAL,
            GalaxyShape.FLOCCULENT_SPIRAL,
            GalaxyShape.BARRED_SPIRAL,
            GalaxyShape.IRREGULAR,
            GalaxyShape.ELLIPTICAL,
        )
        repeat(parameters.faintGalaxyCount) { index ->
            val direction = sampleUniformDirection(random)
            // 每颗暗星系有自己的 seed：形态、宏观结构、星点与尘埃全部由它决定，
            // 不依赖它在这张列表里的位置，也不与近邻 / 团成员共用命名空间。
            val seed = GalaxySeeds.forIndex(parameters.seed xor GalaxySeeds.DOMAIN_NEARBY, index)
            val galaxyRandom = DeterministicRandom(seed)
            val shape = shapes[galaxyRandom.nextInt(shapes.size)]
            val layout = GalaxyArmLayout.randomFor(shape, galaxyRandom)
            result += SkyGalaxy(
                id = "faint-%03d".format(index),
                direction = direction,
                // 0.05–0.5°：比近邻星系小一个量级，只当"天上有别的东西"。
                majorAxisDegrees = 0.05 * 10.0.pow(random.nextDouble()),
                axisRatio = random.nextBetween(0.30, 1.0),
                positionAngleDegrees = random.nextBetween(0.0, 180.0),
                brightness = 0.004 + 0.020 * random.nextDouble().pow(2.0),
                parameters = GalaxyFactory.build(shape, layout, seed, galaxyRandom),
                armSummary = layout.summary(),
            )
        }
        return result
    }

    // ------------------------------------------------------------------
    // 星系团：向团心聚集的成员
    // ------------------------------------------------------------------

    private fun generateClusterMembers(): List<SkyGalaxy> {
        val random = DeterministicRandom(parameters.seed xor 0x2545F4914F6CDD1DL)
        val core = clusterCoreDirection()
        val result = mutableListOf<SkyGalaxy>()
        repeat(parameters.clusterGalaxyCount) { index ->
            // 先在整球上均匀取一个方向，再按 concentration 往团心"拉"。
            val local = sampleUniformDirection(random)
            val pulled = local + core * parameters.clusterConcentration
            val center = if (pulled.length() < 1e-6) core else pulled.normalized()
            val alignment = center.dot(core)

            // 形态–密度关系：团心早型居多，外围旋涡居多。
            val earlyTypeProbability = 0.20 + 0.55 * max(0.0, alignment)
            val seed = GalaxySeeds.forIndex(parameters.seed xor GalaxySeeds.DOMAIN_CLUSTER, index)
            val galaxyRandom = DeterministicRandom(seed)
            val shape = if (galaxyRandom.nextDouble() < earlyTypeProbability) {
                if (galaxyRandom.nextDouble() < 0.45) GalaxyShape.ELLIPTICAL else GalaxyShape.LENTICULAR
            } else {
                when {
                    galaxyRandom.nextDouble() < 0.30 -> GalaxyShape.GRAND_DESIGN_SPIRAL
                    galaxyRandom.nextDouble() < 0.60 -> GalaxyShape.MULTI_ARM_SPIRAL
                    galaxyRandom.nextDouble() < 0.80 -> GalaxyShape.FLOCCULENT_SPIRAL
                    else -> GalaxyShape.BARRED_SPIRAL
                }
            }
            val layout = GalaxyArmLayout.randomFor(shape, galaxyRandom)

            // 角径：多数 1.4°，少数到 6.6°（前景大星系）。
            val majorDegrees = 0.30 * 22.0.pow(random.nextDouble())
            result += SkyGalaxy(
                id = "member-%03d".format(index),
                direction = center,
                majorAxisDegrees = majorDegrees,
                axisRatio = random.nextBetween(0.35, 1.0),
                positionAngleDegrees = random.nextBetween(0.0, 180.0),
                brightness = 0.015 + 0.110 * random.nextDouble().pow(3.0),
                parameters = GalaxyFactory.build(shape, layout, seed, galaxyRandom),
                armSummary = layout.summary(),
            )
        }
        return result
    }

    /** 团核心方向（单位向量）：与旧版一致的斜置方向，避免每个团都长一个样。 */
    fun clusterCoreDirection(): Vec3 {
        val coreTilt = Math.toRadians(parameters.clusterCoreTiltDegrees)
        return Vec3(
            sin(coreTilt) * 0.86,
            cos(coreTilt),
            sin(coreTilt) * 0.51,
        ).normalized()
    }

    /** 球面上均匀分布的单位向量。 */
    private fun sampleUniformDirection(random: DeterministicRandom): Vec3 {
        val cosTheta = random.nextBetween(-1.0, 1.0)
        val phi = random.nextBetween(0.0, 2.0 * PI)
        val sinTheta = sqrt(max(0.0, 1.0 - cosTheta * cosTheta))
        return Vec3(sinTheta * cos(phi), cosTheta, sinTheta * sin(phi))
    }
}
