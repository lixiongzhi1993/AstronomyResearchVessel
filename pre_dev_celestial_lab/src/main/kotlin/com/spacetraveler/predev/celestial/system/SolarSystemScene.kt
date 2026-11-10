package com.spacetraveler.predev.celestial.system

import com.spacetraveler.predev.celestial.color.LinearColor
import com.spacetraveler.predev.celestial.math.SplitMix64
import com.spacetraveler.predev.celestial.math.Vec3
import com.spacetraveler.predev.celestial.math.fnv1a64
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/** 地球半径（km），用于把行星半径换算成"地球半径"再取显示尺度。 */
private const val EARTH_RADIUS_KM = 6_371.0

/** J2000 黄赤交角（度）。 */
private const val OBLIQUITY_DEGREES = 23.43928

/**
 * **显示变换**：把真实天文尺度压进一张可读的图。
 *
 * ## 为什么必须压缩
 *
 * 真实太阳系里，海王星轨道半径约是太阳半径的 6 400 倍，地球半径只是日地距离的 1/23 500。
 * 在 1024×1024 里按真实比例画，地球不到 0.001 像素。所以全景视图必须做两件事：
 *
 * 1. **径向压缩**：`r_display = R_ref · ln(1 + r/innerScale) / ln(1 + r_ref/innerScale)`。
 *    对数映射把内行星拉开、外行星收拢，同时保持"谁在内谁在外"和轨道角度。
 * 2. **天体半径放大**：`r_display = scale · (R/R⊕)^exponent`（指数 0.45 把木星与地球的
 *    109 : 3.9 直径比压成约 2.9 : 1），否则小行星只是几个像素。
 *
 * ## 这不是物理
 *
 * 所有压缩只发生在**显示空间**。轨道求交、光照方向、相位都仍用真实 AU 位置计算
 * （见 [SolarSystemScene]）。集成到父项目时，全景/星图要用这套显示参数；
 * 近距视图必须换回真实尺度。
 *
 * @property innerScaleAu 对数映射的内尺度（AU）；0.5 时水星到地球的间距最舒展
 * @property referenceAu 映射的参考半径（AU），默认海王星 30 AU
 * @property referenceDisplayRadius 参考半径对应的显示半径（任意单位，1 单位 ≈ 若干像素）
 * @property planetRadiusScale 行星显示半径系数（显示单位 / 地球半径^指数）
 * @property planetRadiusExponent 行星显示半径的幂次（0.45：压缩大小差异但保留排序）
 * @property starDisplayRadius 太阳显示半径（显示单位）；远小于真实比例，否则会盖住水星轨道
 */
data class SolarDisplayStyle(
    val innerScaleAu: Double = 0.5,
    val referenceAu: Double = 30.0,
    val referenceDisplayRadius: Double = 30.0,
    val planetRadiusScale: Double = 1.3,
    val planetRadiusExponent: Double = 0.45,
    val starDisplayRadius: Double = 1.0,
) {
    init {
        require(innerScaleAu > 0.0) { "innerScaleAu 必须为正：$innerScaleAu" }
        require(referenceAu > 0.0) { "referenceAu 必须为正：$referenceAu" }
        require(referenceDisplayRadius > 0.0) { "referenceDisplayRadius 必须为正：$referenceDisplayRadius" }
        require(planetRadiusScale > 0.0) { "planetRadiusScale 必须为正：$planetRadiusScale" }
        require(planetRadiusExponent > 0.0) { "planetRadiusExponent 必须为正：$planetRadiusExponent" }
        require(starDisplayRadius > 0.0) { "starDisplayRadius 必须为正：$starDisplayRadius" }
    }

    /**
     * 真实日心距 → 显示半径。
     *
     * @param radiusAu 日心距（AU，≥ 0）
     * @return 显示半径（与 [referenceDisplayRadius] 同单位）
     */
    fun compressedRadius(radiusAu: Double): Double {
        if (radiusAu <= 0.0) return 0.0
        val numerator = ln(1.0 + radiusAu / innerScaleAu)
        val denominator = ln(1.0 + referenceAu / innerScaleAu)
        return referenceDisplayRadius * numerator / denominator
    }

    /**
     * 行星真实半径（km）→ 显示半径。
     *
     * @param radiusKm 行星半径（km）
     * @return 显示半径（与 [referenceDisplayRadius] 同单位）
     */
    fun planetRadius(radiusKm: Double): Double {
        val earthRadii = radiusKm / EARTH_RADIUS_KM
        return planetRadiusScale * earthRadii.pow(planetRadiusExponent)
    }
}

/**
 * 透视相机（右手系，Y 向上）。
 *
 * @param position 相机位置（显示单位）
 * @param target 注视点（显示单位）
 * @param up 参考上方向（不必严格正交）
 * @param verticalFovDegrees 垂直视场角（度）
 */
data class SceneCamera(
    val position: Vec3,
    val target: Vec3,
    val up: Vec3 = Vec3(0.0, 1.0, 0.0),
    val verticalFovDegrees: Double = 40.0,
) {
    init {
        require(verticalFovDegrees in 1.0..179.0) { "视场角超出范围：$verticalFovDegrees" }
    }

    /** 视线方向（单位向量）。 */
    val forward: Vec3 = (target - position).normalized()

    /** 屏幕右方向（单位向量）。 */
    val right: Vec3 = forward.cross(up).normalized()

    /** 屏幕真实上方向（单位向量）。 */
    val trueUp: Vec3 = right.cross(forward).normalized()

    /** 半视场角的正切。 */
    val tanHalfFov: Double = tan(Math.toRadians(verticalFovDegrees) / 2.0)

    /** 近平面前距离（显示单位）；小于它的点不投影。 */
    private val nearDistance: Double = 1e-6

    /**
     * 把一个显示空间点投到 NDC。
     *
     * @param point 显示空间点
     * @return `(x, y, depth)`；`x/y ∈ [-1, 1]`（画面内），`depth` 是沿视线的距离；
     *   点在相机后方时返回 `null`
     */
    fun project(point: Vec3): ProjectedPoint? {
        val delta = point - position
        val depth = delta.dot(forward)
        if (depth <= nearDistance) return null
        val x = delta.dot(right) / (depth * tanHalfFov)
        val y = delta.dot(trueUp) / (depth * tanHalfFov)
        return ProjectedPoint(x, y, depth)
    }

    /**
     * 球体在画面上的近似半径（像素）。
     *
     * 用 `tan(asin(r/d)) / tan(fov/2)`，在近距（detail 视图）也成立；
     * 相机位于球内时返回一个极大值，由调用方裁剪。
     *
     * @param radius 球的显示半径
     * @param depth 球心沿视线的距离
     * @param heightPixels 输出图高度（像素）
     */
    fun projectedRadiusPixels(radius: Double, depth: Double, heightPixels: Int): Double {
        if (depth <= 0.0) return 0.0
        val ratio = radius / depth
        if (ratio >= 1.0) return heightPixels.toDouble()
        val angular = asin(ratio)
        return (tan(angular) / tanHalfFov) * (heightPixels / 2.0)
    }
}

/** 投影结果：NDC 坐标 + 沿视线的深度。 */
data class ProjectedPoint(val ndcX: Double, val ndcY: Double, val depth: Double)

/** 场景里的太阳（或其它恒星）。 */
data class RenderStar(
    /** 显示半径（显示单位）。 */
    val radius: Double,
    /** 有效温度（K），决定日面色与辉光色。 */
    val effectiveTemperatureK: Double,
    /** 在显示空间里的位置。 */
    val position: Vec3,
)

/**
 * 场景里的一颗行星。
 *
 * @param body 物理数据 + 外观配方
 * @param position 显示空间位置（已经过压缩）
 * @param radius 显示半径（全景是放大后的，detail 是真实半径换算值）
 * @param pole 自转北极（显示空间单位向量）；决定环面与纬向带方向
 * @param heliocentricAu 真实日心位置（AU，黄道坐标）；给 HUD / 调试输出用，不参与绘制
 */
data class RenderPlanet(
    val body: PlanetBody,
    val position: Vec3,
    val radius: Double,
    val pole: Vec3,
    val heliocentricAu: Vec3,
)

/** 场景里的一条轨道线（显示空间点列，首尾不重复）。 */
data class RenderOrbit(
    val planetId: String,
    val points: List<Vec3>,
    val color: LinearColor,
)

/** 场景里的一条小天体带。 */
data class RenderBelt(
    val color: LinearColor,
    val points: List<Vec3>,
    /** 每个点的显示半径；全景里通常是 0.02–0.05 个显示单位。 */
    val pointRadius: Double,
)

/**
 * 一个可渲染的太阳系场景：相机 + 天体 + 轨道 + 小天体带。
 *
 * `sunDirectionOverride` 非空时（detail 视图）用平行光；否则每颗行星朝太阳的真实方向取光。
 */
data class SolarSystemScene(
    val camera: SceneCamera,
    val star: RenderStar?,
    val planets: List<RenderPlanet>,
    val orbits: List<RenderOrbit>,
    val belts: List<RenderBelt>,
    val seed: Long,
    val sunDirectionOverride: Vec3? = null,
) {
    /**
     * 某点接收到的太阳光方向（单位向量，从该点指向太阳）。
     *
     * @param point 显示空间位置
     */
    fun sunDirectionAt(point: Vec3): Vec3 =
        sunDirectionOverride ?: (requireNotNull(star) { "既没有太阳也没有平行光" }.position - point).normalized()
}

/** 构造太阳系场景的工厂：全景 / 近距两种取景。 */
object SolarSystemSceneFactory {

    /** 默认全景相机方位角（度）。 */
    const val DEFAULT_AZIMUTH_DEGREES = 18.0

    /** 默认全景相机仰角（度）；26° 让轨道呈更明显的椭圆，又不至于压扁。 */
    const val DEFAULT_ELEVATION_DEGREES = 26.0

    /** 默认全景相机距离（显示单位）；参考半径 30 的 3 倍，外缘留边且行星够大。 */
    const val DEFAULT_DISTANCE = 90.0

    /** 默认全景视场角（度）。 */
    const val DEFAULT_FOV_DEGREES = 40.0

    /** 轨道线采样点数：720 在 1024 图上已经看不出折线。 */
    private const val ORBIT_SAMPLE_COUNT = 720

    /**
     * 构造全景（orrery）。
     *
     * @param system 太阳系数据
     * @param epochDays 距 J2000.0 的天数（允许小数）；**显式参数**，不从系统时钟取
     * @param seed 小天体带撒点种子（行星纹理种子在 [SolarSystemCatalog] 里已派生好）
     * @param style 显示变换
     * @param azimuthDegrees 相机方位角（度）
     * @param elevationDegrees 相机仰角（度，0 = 黄道面内）
     * @param distance 相机到太阳的显示距离
     * @param fovDegrees 垂直视场角（度）
     */
    fun orrery(
        system: SolarSystem,
        epochDays: Double,
        seed: Long,
        style: SolarDisplayStyle = SolarDisplayStyle(),
        azimuthDegrees: Double = DEFAULT_AZIMUTH_DEGREES,
        elevationDegrees: Double = DEFAULT_ELEVATION_DEGREES,
        distance: Double = DEFAULT_DISTANCE,
        fovDegrees: Double = DEFAULT_FOV_DEGREES,
    ): SolarSystemScene {
        val centuries = epochDays / 36_525.0
        val planets =
            system.planets.map { body ->
                val heliocentricAu = OrbitalMechanics.positionAu(body.elements, centuries)
                val displayRadius = style.compressedRadius(heliocentricAu.length())
                val direction = heliocentricAu.normalized()
                val position = eclipticToRender(direction * displayRadius)
                RenderPlanet(
                    body = body,
                    position = position,
                    radius = style.planetRadius(body.radiusKm),
                    pole = equatorialToRender(body.poleRightAscensionDeg, body.poleDeclinationDeg),
                    heliocentricAu = heliocentricAu,
                )
            }

        val orbits =
            system.planets.map { body ->
                val path =
                    OrbitalMechanics.orbitPathAu(body.elements, centuries, ORBIT_SAMPLE_COUNT).map { pointAu ->
                        val direction = pointAu.normalized()
                        val displayRadius = style.compressedRadius(pointAu.length())
                        eclipticToRender(direction * displayRadius)
                    }
                RenderOrbit(
                    planetId = body.id,
                    points = path,
                    color = orbitColor(body),
                )
            }

        val belts =
            system.belts.mapIndexed { index, belt ->
                buildBelt(
                    belt = belt,
                    seed = seed + 0x51EDL * (index + 1),
                    style = style,
                )
            }

        val azimuthRad = Math.toRadians(azimuthDegrees)
        val elevationRad = Math.toRadians(elevationDegrees)
        val horizontal = distance * cos(elevationRad)
        val cameraPosition =
            Vec3(
                horizontal * sin(azimuthRad),
                distance * sin(elevationRad),
                horizontal * cos(azimuthRad),
            )

        return SolarSystemScene(
            camera =
                SceneCamera(
                    position = cameraPosition,
                    target = Vec3.ZERO,
                    up = Vec3(0.0, 1.0, 0.0),
                    verticalFovDegrees = fovDegrees,
                ),
            star =
                RenderStar(
                    radius = style.starDisplayRadius,
                    effectiveTemperatureK = system.star.effectiveTemperatureK,
                    position = Vec3.ZERO,
                ),
            planets = planets,
            orbits = orbits,
            belts = belts,
            seed = seed,
        )
    }

    /**
     * 构造一颗行星的近距特写（detail）。
     *
     * 天体放在原点，相机距离 = 天体半径 × [DETAIL_DISTANCE_IN_RADII]，太阳光按真实黄道方向
     * 取平行光（不画太阳）。相机刻意略高于环面，让土星环有张角。
     *
     * @param system 太阳系数据
     * @param bodyId 行星 id（大小写不敏感）
     * @param epochDays 距 J2000.0 的天数
     * @param seed 星场与噪声种子
     * @param distanceInRadii 相机距离（天体半径的倍数），默认 5.2
     * @param fovDegrees 垂直视场角（度）
     */
    fun detail(
        system: SolarSystem,
        bodyId: String,
        epochDays: Double,
        seed: Long,
        distanceInRadii: Double = DETAIL_DISTANCE_IN_RADII,
        fovDegrees: Double = 34.0,
    ): SolarSystemScene {
        require(distanceInRadii > 1.2) { "detail 相机距离必须大于 1.2 个半径：$distanceInRadii" }
        val body = system.planet(bodyId) ?: error("目录里没有天体 `$bodyId`：${system.planets.joinToString { it.id }}")
        val centuries = epochDays / 36_525.0
        val heliocentricAu = OrbitalMechanics.positionAu(body.elements, centuries)
        // 从行星指向太阳的真实方向（黄道 → 渲染坐标）。
        val sunDirection = eclipticToRender(heliocentricAu.normalized() * -1.0)
        val pole = equatorialToRender(body.poleRightAscensionDeg, body.poleDeclinationDeg)
        // 视线：偏向太阳一侧，同时抬高到环面之上，得到"大半亮面 + 环有张角"。
        val side = pole.cross(sunDirection).normalized().let { if (it.length() < 0.1) Vec3(1.0, 0.0, 0.0) else it }
        val viewDirection = (sunDirection * 0.72 + pole * 0.38 + side * 0.40).normalized()
        val bodyRadiusAu = body.radiusKm / AU_KM
        // 有环天体自动拉远：否则土星环会超出画幅（环外缘 2.4 R，5.2 R 的相机装不下）。
        val ringExtent = body.rings?.let { it.outerRadiusKm / body.radiusKm } ?: 1.0
        val effectiveDistance = max(distanceInRadii, ringExtent * 3.5 + 0.5)
        val cameraPosition = viewDirection * (bodyRadiusAu * effectiveDistance)

        return SolarSystemScene(
            camera =
                SceneCamera(
                    position = cameraPosition,
                    target = Vec3.ZERO,
                    up = pole,
                    verticalFovDegrees = fovDegrees,
                ),
            star = null,
            planets =
                listOf(
                    RenderPlanet(
                        body = body,
                        position = Vec3.ZERO,
                        radius = bodyRadiusAu,
                        pole = pole,
                        heliocentricAu = heliocentricAu,
                    ),
                ),
            orbits = emptyList(),
            belts = emptyList(),
            seed = seed xor fnv1a64("detail:${body.id}"),
            sunDirectionOverride = sunDirection,
        )
    }

    /** detail 视图的默认相机距离（天体半径倍数）。 */
    const val DETAIL_DISTANCE_IN_RADII = 5.2

    /** 在环带里确定性撒点。 */
    private fun buildBelt(belt: BeltSpec, seed: Long, style: SolarDisplayStyle): RenderBelt {
        val random = SplitMix64(seed xor fnv1a64(belt.id))
        val points = ArrayList<Vec3>(belt.bodyCount)
        repeat(belt.bodyCount) {
            val radialFraction = random.nextDouble()
            val radiusAu = belt.innerAu + (belt.outerAu - belt.innerAu) * radialFraction
            val angle = random.nextDouble() * 2.0 * PI
            // 三次均匀分布相加减 1.5：近似高斯，中心密、边缘稀。
            val verticalFraction = (random.nextDouble() + random.nextDouble() + random.nextDouble() - 1.5) / 1.5
            val eccentric = 1.0 + belt.meanEccentricity * sin(angle * 3.0 + radiusAu)
            val localRadius = radiusAu * eccentric
            val verticalAu = verticalFraction * belt.verticalThicknessAu
            val ecliptic = Vec3(localRadius * cos(angle), localRadius * sin(angle), verticalAu)
            val direction = ecliptic.normalized()
            val displayRadius = style.compressedRadius(ecliptic.length())
            points += eclipticToRender(direction * displayRadius)
        }
        return RenderBelt(
            color = belt.color,
            points = points,
            pointRadius = max(0.012, 0.026),
        )
    }

    /**
     * 赤道坐标（J2000 RA/Dec）→ 渲染坐标（Y 向上）。
     *
     * 步骤：赤道单位向量 → 绕 x 轴转 −ε 到黄道 → 交换 y/z 使黄道面成为渲染的 XZ 平面。
     *
     * @param rightAscensionDeg 赤经（度）
     * @param declinationDeg 赤纬（度）
     */
    fun equatorialToRender(rightAscensionDeg: Double, declinationDeg: Double): Vec3 {
        val rightAscensionRad = Math.toRadians(rightAscensionDeg)
        val declinationRad = Math.toRadians(declinationDeg)
        val equatorial =
            Vec3(
                cos(declinationRad) * cos(rightAscensionRad),
                cos(declinationRad) * sin(rightAscensionRad),
                sin(declinationRad),
            )
        val obliquityRad = Math.toRadians(OBLIQUITY_DEGREES)
        val ecliptic =
            Vec3(
                equatorial.x,
                cos(obliquityRad) * equatorial.y + sin(obliquityRad) * equatorial.z,
                -sin(obliquityRad) * equatorial.y + cos(obliquityRad) * equatorial.z,
            )
        return eclipticToRender(ecliptic)
    }

    /**
     * 黄道坐标（x 春分点、z 黄道北）→ 渲染坐标（x、y 向上、z）。
     */
    fun eclipticToRender(ecliptic: Vec3): Vec3 = Vec3(ecliptic.x, ecliptic.z, ecliptic.y)

    /**
     * 轨道线颜色：取行星配色的中间调，**先归一化再压到很暗**。
     *
     * 不能直接乘一个系数：木星/土星的亮带颜色本身接近 1，直接乘 0.4 仍然是画面里
     * 最亮的东西，会把行星和太阳盖过去。归一化后乘 0.075，轨道只剩一圈暗色轮廓。
     */
    private fun orbitColor(body: PlanetBody): LinearColor {
        val base = body.appearance.palette[2]
        val maximum = max(base.r, max(base.g, base.b)).coerceAtLeast(1e-6)
        val scale = 0.085 / maximum
        return LinearColor(base.r * scale * 0.80, base.g * scale * 0.90, base.b * scale * 1.10)
    }
}
