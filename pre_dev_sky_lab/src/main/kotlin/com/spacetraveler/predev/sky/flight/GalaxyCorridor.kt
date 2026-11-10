package com.spacetraveler.predev.sky.flight

import com.spacetraveler.predev.sky.galaxy.GalaxyArmLayout
import com.spacetraveler.predev.sky.galaxy.GalaxyFactory
import com.spacetraveler.predev.sky.galaxy.GalaxyParameters
import com.spacetraveler.predev.sky.galaxy.GalaxySeeds
import com.spacetraveler.predev.sky.galaxy.GalaxyShape
import com.spacetraveler.predev.sky.math.DeterministicRandom
import com.spacetraveler.predev.sky.math.Vec3
import com.spacetraveler.predev.sky.sky.GalacticFrame
import com.spacetraveler.predev.sky.sky.SkyModel
import com.spacetraveler.predev.sky.sky.SkyParameters
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 世界坐标里的一颗星系：可以**被飞近、被穿过、再被甩在后面**的实体。
 *
 * ## 与天球贴图里那些星系的分工
 *
 * | | 天球贴图里的星系 | 本类 |
 * | --- | --- | --- |
 * | 距离 | 视为无限远 | 有限，光年 |
 * | 相机平移 | 不动 | 按透视变大、横移 |
 * | 用途 | 背景星斑 | 近景观察 / 穿越 |
 *
 * ## 尺度是**艺术尺度**
 *
 * 真实旋涡星系盘半径 10–20 kpc（3–7 万光年）。这里用 900–2,600 ly，
 * 因为本子项目要在一分钟内看到"一颗又一颗"；按真实尺度，飞穿一颗就要 30 秒以上。
 * 这个取舍写在 `docs/findings/`，不是把它当"真实星表渲染"。
 *
 * @param id 短名（HUD / 日志用，如 `G1`）
 * @param positionLightYears 星系中心（世界坐标，光年）
 * @param diskRadiusLightYears 盘半径（光年，艺术尺度）
 * @param normal 盘面法线（世界坐标，单位向量）：决定从走廊方向看过去是"俯视"还是"侧视"
 * @param brightness 面亮度增益（乘在预渲染贴片上）
 * @param parameters 三维配方（kpc 尺度）：贴片与"内部天空"都由它生成
 * @param armSummary 旋臂条数摘要，写进 HUD
 * @param skyEntryRadiusLightYears "这片星系自己的天空"开始生效的半径（光年）
 */
data class WorldGalaxy(
    val id: String,
    val positionLightYears: Vec3,
    val diskRadiusLightYears: Double,
    val normal: Vec3,
    val brightness: Double,
    val parameters: GalaxyParameters,
    val armSummary: String,
    val skyEntryRadiusLightYears: Double,
) {

    /** 视线与盘面法线的夹角余弦绝对值：1 = 正对盘面（圆），0 = 完全侧视（一条线）。 */
    fun opennessFor(viewDirection: Vec3): Double = abs(viewDirection.normalized().dot(normal))

    /**
     * 该星系内部天空的混合权重：`1` = 完全在里面，`0` = 完全在外面。
     *
     * 纯函数、只依赖距离，所以离线帧与交互窗口得到同一结果。
     * 曲线在 `0.78 × entry` 到 `entry` 之间做 smoothstep，进出各有一个"带"，
     * 不会在穿越盘边缘时突然换天。
     */
    fun skyWeight(distanceLightYears: Double): Double =
        1.0 - SkyRangeTransition.smoothstep(
            skyEntryRadiusLightYears * INSIDE_FRACTION,
            skyEntryRadiusLightYears,
            distanceLightYears,
        )

    companion object {
        /** `entry × 这个系数` 之内算"已经在里面"（权重 1）。 */
        const val INSIDE_FRACTION: Double = 0.78
    }
}

/**
 * 本帧的天球混合结果：用哪颗星系的内部天空、混合多少、离它多远。
 *
 * @param activeIndex 生效星系在 [GalaxyCorridor.galaxies] 里的下标；`-1` = 只有虚空天
 * @param weight `0` = 纯虚空天，`1` = 纯该星系的内部天空
 * @param galaxyName 生效星系短名（HUD 用）；无则空串
 * @param distanceLightYears 相机到生效星系中心的距离（光年）；无则 `Double.MAX_VALUE`
 */
data class GalaxyDeckTick(
    val activeIndex: Int,
    val weight: Double,
    val galaxyName: String,
    val distanceLightYears: Double,
) {
    /** 是否完全在虚空里（没有星系天空参与）。 */
    val isVoid: Boolean get() = activeIndex < 0 || weight <= 0.0
}

/**
 * 一条**飞行走廊**：沿一条直线摆一列星系，相机顺着走廊依次穿过它们。
 *
 * 为什么沿直线：本演示要回答"连续穿越多颗星系时，天球怎么换、星怎么动"，
 * 直线让每一帧的因果关系都能读懂（前方那颗就是下一颗）。真实星系的相对位置
 * 当然是三维散布的，那属于后续"自由航行"，不是这一轮的验收对象。
 *
 * @param galaxies 走廊上的星系（按沿轴顺序排列）
 * @param axis 走廊方向（单位向量）
 */
class GalaxyCorridor(
    val galaxies: List<WorldGalaxy>,
    val axis: Vec3,
    /** 走廊起点（相机出发处）。生成时由调用方给出，[FlightApproach.corridor] 据此摆相机。 */
    val originLightYears: Vec3,
) {

    /** 离相机最近的星系下标；空走廊返回 -1。 */
    fun nearestIndex(positionLightYears: Vec3): Int {
        var bestIndex = -1
        var bestDistance = Double.MAX_VALUE
        galaxies.forEachIndexed { index, galaxy ->
            val distance = (galaxy.positionLightYears - positionLightYears).length()
            if (distance < bestDistance) {
                bestDistance = distance
                bestIndex = index
            }
        }
        return bestIndex
    }

    /**
     * 按相机位置解出"该用哪片星系的天空、混合多少"。
     *
     * 多颗星系的权重同时大于 0 时取权重最大者：走廊间距远大于盘半径，
     * 实际不会出现两头都亮的情况；取最大而不是全部叠加，是为了避免
     * "两条银河带同时挂在天上"这种不可能的画面。
     */
    fun deckAt(positionLightYears: Vec3): GalaxyDeckTick {
        var bestIndex = -1
        var bestWeight = 0.0
        var bestDistance = Double.MAX_VALUE
        galaxies.forEachIndexed { index, galaxy ->
            val distance = (galaxy.positionLightYears - positionLightYears).length()
            val weight = galaxy.skyWeight(distance)
            if (weight > bestWeight) {
                bestWeight = weight
                bestIndex = index
                bestDistance = distance
            }
        }
        return if (bestIndex < 0) {
            GalaxyDeckTick(-1, 0.0, "", Double.MAX_VALUE)
        } else {
            GalaxyDeckTick(bestIndex, bestWeight, galaxies[bestIndex].id, bestDistance)
        }
    }

    /**
     * 相机靠近星系时自动减速的倍率。
     *
     * 不做这件事的话，匀速 1,000 ly/s 穿过一颗 2,000 ly 的星系只要 4 秒，
     * 还没看清旋臂就已经出去了；而全程减速又会让星系之间变得无聊。
     * 折中：`entry` 之外全速，进入天空生效半径后线性降到 [MIN_SPEED_FACTOR]。
     */
    fun slowdownFactor(positionLightYears: Vec3): Double {
        if (galaxies.isEmpty()) return 1.0
        var closest = Double.MAX_VALUE
        for (galaxy in galaxies) {
            val distance = (galaxy.positionLightYears - positionLightYears).length()
            val span = galaxy.skyEntryRadiusLightYears
            if (span <= 0.0) continue
            val normalized = (distance / span).coerceIn(0.0, 1.0)
            if (normalized < closest) closest = normalized
        }
        if (closest >= 1.0) return 1.0
        return MIN_SPEED_FACTOR + (1.0 - MIN_SPEED_FACTOR) * SkyRangeTransition.smoothstep(
            WorldGalaxy.INSIDE_FRACTION,
            1.0,
            closest,
        )
    }

    companion object {
        /** 在星系内部时速度降到走廊巡航速的多少。 */
        const val MIN_SPEED_FACTOR: Double = 0.28

        /** 走廊第一颗星系到起点的距离（光年）。 */
        const val FIRST_DISTANCE_LIGHT_YEARS: Double = 5_000.0

        /** 相邻星系间距（光年）。1,000 ly/s 时约 6 秒一颗。 */
        const val SPACING_LIGHT_YEARS: Double = 6_000.0

        /** 世界盘半径范围（光年，艺术尺度）。 */
        const val MIN_DISK_RADIUS_LIGHT_YEARS: Double = 900.0
        const val MAX_DISK_RADIUS_LIGHT_YEARS: Double = 2_600.0

        /** 盘面法线与走廊轴的夹角范围（度）：35–70° 兼顾"看得见旋臂"与"看得出盘面"。 */
        private const val MIN_TILT_DEGREES: Double = 35.0
        private const val MAX_TILT_DEGREES: Double = 70.0

        /** 生成一条走廊上的 [count] 颗星系。 */
        fun generate(
            seed: Long,
            count: Int = 6,
            originLightYears: Vec3,
            axis: Vec3 = Vec3(1.0, 0.0, 0.0),
        ): GalaxyCorridor {
            require(count > 0) { "走廊至少要有一颗星系" }
            val flightAxis = axis.normalized().let { if (it.length() < 1e-9) Vec3(1.0, 0.0, 0.0) else it }
            // 走廊的横向两个基：用来给星系加侧向偏移与决定法线的方位角。
            val helper = if (abs(flightAxis.y) < 0.9) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
            val side = flightAxis.cross(helper).normalized()
            val up = side.cross(flightAxis).normalized()

            val galaxies = ArrayList<WorldGalaxy>(count)
            for (index in 0 until count) {
                // 每颗走廊星系一个唯一 seed：形态、结构、星点、尘埃都由它复现。
                val galaxySeed = GalaxySeeds.forIndex(seed xor GalaxySeeds.DOMAIN_CORRIDOR, index)
                val random = DeterministicRandom(galaxySeed)
                val shape = pickShape(random)
                val layout = GalaxyArmLayout.randomFor(shape, random)
                // 同类星系也要有大有小：3–5 倍差异是"尺度感"的来源（观感判据）。
                val armScale = random.nextBetween(0.75, 1.35)
                val parameters = GalaxyFactory.build(
                    shape = shape,
                    layout = layout,
                    seed = galaxySeed,
                    random = random,
                    armScale = armScale,
                )
                // 尺寸沿"几何均匀"取：如果线性取，大星系会太少，走廊看起来都一样大。
                val radius = MIN_DISK_RADIUS_LIGHT_YEARS *
                    (MAX_DISK_RADIUS_LIGHT_YEARS / MIN_DISK_RADIUS_LIGHT_YEARS).pow(random.nextDouble())

                // 侧向偏移：不在走廊正中，避免每颗都"正中靶心"；仍在盘内，所以照样穿得过去。
                val lateralAngle = random.nextBetween(0.0, 2.0 * PI)
                val lateralFraction = 0.62 * sqrt(random.nextDouble())
                val lateral = (side * cos(lateralAngle) + up * sin(lateralAngle)) * (radius * lateralFraction)

                val along = FIRST_DISTANCE_LIGHT_YEARS + index * SPACING_LIGHT_YEARS
                val position = originLightYears + flightAxis * along + lateral

                // 盘面法线相对走廊轴倾斜 35–70°，方位角随机：每颗星系的"俯视程度"都不同。
                val tilt = Math.toRadians(random.nextBetween(MIN_TILT_DEGREES, MAX_TILT_DEGREES))
                val azimuth = random.nextBetween(0.0, 2.0 * PI)
                val inPlaneDirection = side * cos(azimuth) + up * sin(azimuth)
                val normal = (flightAxis * cos(tilt) + inPlaneDirection * sin(tilt)).normalized()

                galaxies += WorldGalaxy(
                    id = "G${index + 1}",
                    positionLightYears = position,
                    diskRadiusLightYears = radius,
                    normal = normal,
                    brightness = random.nextBetween(0.85, 1.35),
                    parameters = parameters,
                    armSummary = layout.summary(),
                    skyEntryRadiusLightYears = radius * SKY_ENTRY_RADIUS_FACTOR,
                )
            }
            return GalaxyCorridor(galaxies, flightAxis, originLightYears)
        }

        /** 内部天空开始生效的半径 / 盘半径。1.15 ≈ 盘边缘外一点就开始换天。 */
        const val SKY_ENTRY_RADIUS_FACTOR: Double = 1.15

        /**
         * 走廊里的形态分布：偏向"看得出结构"的旋涡。
         *
         * 不按真实宇宙的体积分布（那里面椭圆占多数），因为走廊是**观察样本**不是普查：
         * 观众要看的是旋臂、尘埃带、核球，椭圆只能给"一团光"。
         */
        private fun pickShape(random: DeterministicRandom): GalaxyShape {
            val roll = random.nextDouble()
            return when {
                roll < 0.30 -> GalaxyShape.GRAND_DESIGN_SPIRAL
                roll < 0.55 -> GalaxyShape.BARRED_SPIRAL
                roll < 0.75 -> GalaxyShape.MULTI_ARM_SPIRAL
                roll < 0.87 -> GalaxyShape.FLOCCULENT_SPIRAL
                roll < 0.94 -> GalaxyShape.LENTICULAR
                else -> GalaxyShape.ELLIPTICAL
            }
        }
    }
}

/**
 * 一条演示路线：从哪出发、飞多快、沿途有没有世界星系。
 *
 * 把"路线"从一个枚举变成数据，是为了让交互窗口与离线帧共用同一条装配逻辑：
 * 两边都只拿到一个 [FlightApproach]，不需要各自决定"要不要建走廊、从哪开始"。
 *
 * @param startCamera 起点相机
 * @param cruiseSpeedLightYearsPerSecond 巡航速度（光年/秒）
 * @param corridorScene 走廊资产；`null` = 旧的"飞出银河"路线
 */
class FlightApproach(
    val startCamera: FlightCamera,
    val cruiseSpeedLightYearsPerSecond: Double,
    val corridorScene: CorridorScene?,
) {
    companion object {

        /** 旧的"飞出银河 → 虚空"路线：没有世界星系。 */
        fun leaveGalaxy(): FlightApproach = FlightApproach(
            startCamera = FlightSimulation.initialCamera(),
            cruiseSpeedLightYearsPerSecond = FlightSimulation.CRUISE_SPEED_LIGHT_YEARS_PER_SECOND,
            corridorScene = null,
        )

        /**
         * "一颗又一颗穿越"的走廊路线。
         *
         * 相机从走廊起点朝走廊轴出发，略微抬/偏一点：完全水平的姿态会让
         * "星辰倒退"看起来像沿着画面中轴缩放，缺少透视感。
         */
        fun corridor(scene: CorridorScene): FlightApproach {
            val axis = scene.corridor.axis
            val start = scene.corridor.originLightYears
            val alongAxis = FlightCamera.facing(start, axis, rollDegrees = 5.0)
            return FlightApproach(
                startCamera = alongAxis.withAttitude(alongAxis.yawDegrees, 4.0, 5.0),
                cruiseSpeedLightYearsPerSecond =
                FlightSimulation.CORRIDOR_CRUISE_SPEED_LIGHT_YEARS_PER_SECOND,
                corridorScene = scene,
            )
        }
    }
}

/**
 * 走廊路线的**全部资产**：星系表 + 每颗星系的内部天空 + 每颗星系的预渲染贴片。
 *
 * 三份数据必须按下标对齐（`galaxies[i]` ↔ `skies[i]` ↔ `impostors[i]`），
 * 所以放在同一个类里由一次 [bake] 生成，而不是让调用方各自拼装。
 */
class CorridorScene(
    val corridor: GalaxyCorridor,
    val skies: List<BakedCube>,
    val impostors: List<GalaxyImpostor>,
) {
    init {
        require(skies.size == corridor.galaxies.size) { "内部天空数量与星系数量不一致" }
        require(impostors.size == corridor.galaxies.size) { "贴片数量与星系数量不一致" }
    }

    companion object {

        /**
         * 烘焙整条走廊。
         *
         * 耗时集中在两处：内部天空（每颗 6 面视线积分）与贴片（每颗一次 384² 渲染）。
         * 面 128 + 96 步时一颗星系约 1 秒；面数每翻倍耗时 ×4。
         *
         * @param skyFaceSize 内部天空的立方体面边长。128 在 640×360 演示窗口里够用；
         *   要出离线评审帧用 192–256
         * @param supersample 内部天空超采样
         * @param galaxyBrightnessGain 内部天空里星系贴片层的亮度增益
         */
        fun bake(
            corridor: GalaxyCorridor,
            seed: Long,
            skyFaceSize: Int = 128,
            supersample: Int = 1,
            galaxyBrightnessGain: Double = 2.4,
        ): CorridorScene {
            val skies = corridor.galaxies.mapIndexed { index, galaxy ->
                BakedCube.bake(
                    model = SkyModel(interiorParameters(galaxy, seed + index * 31L, galaxyBrightnessGain)),
                    faceSize = skyFaceSize,
                    supersample = supersample,
                )
            }
            val impostors = corridor.galaxies.map { galaxy ->
                // 烘焙仰角取"从走廊方向看过去"的真实张开度：贴片一开始就是正确倾角。
                val approach = corridor.axis * -1.0
                val openness = galaxy.opennessFor(approach).coerceIn(0.18, 0.92)
                val inclination = Math.toDegrees(asin(openness))
                GalaxyImpostor.bake(
                    parameters = galaxy.parameters,
                    inclinationDegrees = inclination,
                    exposure = IMPOSTOR_EXPOSURE,
                )
            }
            return CorridorScene(corridor, skies, impostors)
        }

        /** 贴片曝光。与天球贴片同量级：太低则"近景看一片黑"，太高则核球糊成白饼。 */
        const val IMPOSTOR_EXPOSURE: Double = 0.62

        /**
         * 一颗世界星系的**内部天空**配方。
         *
         * 关键点：银极方向取这颗星系自己的盘面法线（[GalacticFrame.anglesForPole]）。
         * 否则"外面看到的盘"与"进去后看到的带"不在一个平面上，观众一眼看出是两张图。
         */
        fun interiorParameters(
            galaxy: WorldGalaxy,
            seed: Long,
            galaxyBrightnessGain: Double,
        ): SkyParameters {
            val (tilt, roll) = GalacticFrame.anglesForPole(galaxy.normal)
            return SkyParameters.galaxy(seed).copy(
                galaxy = galaxy.parameters,
                // 站在盘面内 0.45 R 处：既在臂里，又不会贴上核球。
                observerRadiusKpc = galaxy.parameters.diskRadiusKpc * 0.45,
                observerHeightKpc = galaxy.parameters.diskScaleHeightKpc * 0.4,
                poleTiltDegrees = tilt,
                poleRollDegrees = roll,
                starCount = 0,
                localDustCloudCount = 0,
                hiiCount = 0,
                globularCount = 0,
                includeKnownGalaxies = false,
                faintGalaxyCount = 12,
                galaxyBrightnessGain = galaxyBrightnessGain,
                // 演示窗口只有 640 px 宽，96 步已看不出条带；烘焙时间省一半。
                marchSteps = 96,
            )
        }
    }
}
