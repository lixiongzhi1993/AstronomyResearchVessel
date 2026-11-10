package com.spacetraveler.predev.celestial.system

import com.spacetraveler.predev.celestial.color.LinearColor
import com.spacetraveler.predev.celestial.color.blackbodyLinearColor
import com.spacetraveler.predev.celestial.math.Vec3
import com.spacetraveler.predev.celestial.noise.ValueNoise3
import com.spacetraveler.predev.celestial.planet.PlanetSurfaceShader
import com.spacetraveler.predev.celestial.planet.SurfaceKind
import com.spacetraveler.predev.celestial.render.ImageBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 太阳系场景渲染器：把 [SolarSystemScene] 画成一张静帧。
 *
 * ## 与单行星渲染器的分工
 *
 * - 表面配色读同一份 [com.spacetraveler.predev.celestial.planet.PlanetAppearance]，
 *   通过 [PlanetSurfaceShader] 复用；不存在"全景一套、特写另一套"的配方漂移。
 * - 这里负责投影、深度、光照方向（每颗行星朝太阳）、环的透射/遮挡、轨道线、星场。
 *
 * ## 深度与采样
 *
 * 深度缓冲用"沿相机前向的距离"（不是欧氏距离）。同一像素的光线方向固定，
 * 所以两种深度对同一像素是单调等价的。内部按 `size × supersample` 绘制，
 * 最后区域平均降采样；所有采样都是固定网格，无随机抖动。
 *
 * ## 性能
 *
 * 本阶段**不以帧率为判据**（见 `art-first-quality-gate.mdc`）。2048² 内部解析度、
 * 8 颗行星、土星环与 2 300 个小天体点，单张图在秒级到十几秒量级。
 */
object SystemRenderer {

    /** 太阳照明强度（线性）；略高于 1，让阳面有高光余量。 */
    private const val SUN_INTENSITY = 1.45

    /** 场景环境光：保证背光面不是纯黑，但不至于把相位关系冲淡。 */
    private const val SCENE_AMBIENT = 0.022

    /** 背光面的冷色补光（模拟星光/行星反照）。 */
    private val NIGHT_AMBIENT = LinearColor(0.010, 0.014, 0.026)

    /** 水的镜面高光指数（与单行星渲染器一致，便于对比）；越大高光越窄。 */
    private const val WATER_SPECULAR_POWER = 110.0

    /** 环影落在行星表面的最大压暗比例。 */
    private const val RING_SHADOW_STRENGTH = 0.65

    /** 行星落到环上的阴影亮度比例。 */
    private const val PLANET_SHADOW_ON_RING = 0.16

    /** 轨道线在内部解析度下的半宽（像素）。 */
    private const val ORBIT_LINE_HALF_WIDTH = 0.75

    /** 轨道线基础不透明度：读得清轨道，但不至于把行星盖住。 */
    private const val ORBIT_LINE_ALPHA = 0.45

    /**
     * 日冕的绘制范围（太阳半径的倍数）。
     *
     * 全景里太阳显示半径 1.0、水星轨道显示半径约 6.6；16 倍会把整个内行星系统
     * 糊成一团白光。4 倍 ≈ 52 px，刚好在水星轨道内侧收住。
     */
    private const val CORONA_EXTENT_IN_RADII = 4.0

    /** 小天体带点的基础不透明度；太高会变成一圈亮粉。 */
    private const val BELT_POINT_ALPHA = 0.40

    /**
     * 渲染场景。
     *
     * @param scene 场景（相机、天体、轨道、小天体带）
     * @param size 输出边长（正方形），像素
     * @param samplesPerAxis 每轴超采样数；`2` 表示内部 2×2 后降采样
     * @return 输出尺寸为 `size × size` 的浮点帧缓冲
     */
    fun render(scene: SolarSystemScene, size: Int, samplesPerAxis: Int = 2): ImageBuffer {
        require(size >= 32) { "size 太小：$size" }
        require(samplesPerAxis in 1..4) { "samplesPerAxis 必须在 1–4：$samplesPerAxis" }
        val internalSize = size * samplesPerAxis
        // 2048² 的 Double 三通道约 100 MB；1600² 是 61 MB。给一个明确上限，避免误用。
        require(internalSize <= 4_096) { "内部解析度 $internalSize 超过 4096，请降低 --size 或 --ss" }

        val background = DeepSkyBackground.create(scene.camera, internalSize, internalSize, scene.seed)
        val buffer = ImageBuffer(internalSize, internalSize)
        for (y in 0 until internalSize) {
            for (x in 0 until internalSize) {
                buffer.set(x, y, background.colorAt(x, y))
            }
        }

        val depthBuffer = DoubleArray(internalSize * internalSize) { Double.POSITIVE_INFINITY }

        paintSunCorona(buffer, scene, internalSize)
        drawBodies(buffer, depthBuffer, scene, internalSize)
        drawBelts(buffer, depthBuffer, scene, internalSize)
        drawOrbits(buffer, depthBuffer, scene, internalSize)
        drawRings(buffer, depthBuffer, scene, internalSize)

        return buffer.downsampled(samplesPerAxis)
    }

    /** 绘制日冕：日面之外的高斯/幂律辉光，加性叠在背景上。 */
    private fun paintSunCorona(buffer: ImageBuffer, scene: SolarSystemScene, size: Int) {
        val star = scene.star ?: return
        val camera = scene.camera
        val projected = camera.project(star.position) ?: return
        val radiusPixels = camera.projectedRadiusPixels(star.radius, projected.depth, size)
        if (radiusPixels < 0.8) return
        val centerX = (projected.ndcX * 0.5 + 0.5) * size
        val centerY = (0.5 - projected.ndcY * 0.5) * size
        val extent = radiusPixels * CORONA_EXTENT_IN_RADII
        val baseColor = blackbodyLinearColor(star.effectiveTemperatureK)
        val left = floor(centerX - extent).toInt().coerceAtLeast(0)
        val right = ceil(centerX + extent).toInt().coerceAtMost(size - 1)
        val top = floor(centerY - extent).toInt().coerceAtLeast(0)
        val bottom = ceil(centerY + extent).toInt().coerceAtMost(size - 1)

        for (y in top..bottom) {
            for (x in left..right) {
                val dx = x + 0.5 - centerX
                val dy = y + 0.5 - centerY
                val normalized = sqrt(dx * dx + dy * dy) / radiusPixels
                if (normalized <= 1.0) continue
                // 内层 1/d^2.8 陡降，外层 1/d^1.5 拖尾：接近真实日冕的"紧 + 宽"两层。
                val inner = 0.30 * normalized.pow(-2.8)
                val outer = 0.045 * normalized.pow(-1.5)
                val halo = inner + outer
                if (halo < 1e-4) continue
                val warmth = ((normalized - 1.0) / 5.0).coerceIn(0.0, 0.55)
                val color = baseColor.mix(LinearColor(1.0, 0.55, 0.28), warmth)
                buffer.set(x, y, buffer.get(x, y) + color * halo)
            }
        }
    }

    /** 画太阳 + 所有行星（顺序无关，深度缓冲负责遮挡）。 */
    private fun drawBodies(
        buffer: ImageBuffer,
        depthBuffer: DoubleArray,
        scene: SolarSystemScene,
        size: Int,
    ) {
        scene.star?.let { star ->
            drawStar(buffer, depthBuffer, scene.camera, star, scene.seed, size)
        }
        val bodyNoises = scene.planets.map { ValueNoise3(it.body.appearance.seed) }
        val ringNoises = scene.planets.map { planet -> planet.body.rings?.let { ValueNoise3(it.seed) } }
        scene.planets.forEachIndexed { index, planet ->
            drawPlanet(
                buffer = buffer,
                depthBuffer = depthBuffer,
                camera = scene.camera,
                scene = scene,
                planet = planet,
                noise = bodyNoises[index],
                ringNoise = ringNoises[index],
                size = size,
            )
        }
    }

    /** 太阳日面：临边昏暗 + 米粒组织噪声 + HDR 高光。 */
    private fun drawStar(
        buffer: ImageBuffer,
        depthBuffer: DoubleArray,
        camera: SceneCamera,
        star: RenderStar,
        seed: Long,
        size: Int,
    ) {
        val projected = camera.project(star.position) ?: return
        val radiusPixels = camera.projectedRadiusPixels(star.radius, projected.depth, size)
        if (radiusPixels < 0.5) return
        val centerX = (projected.ndcX * 0.5 + 0.5) * size
        val centerY = (0.5 - projected.ndcY * 0.5) * size
        val left = floor(centerX - radiusPixels - 1).toInt().coerceAtLeast(0)
        val right = ceil(centerX + radiusPixels + 1).toInt().coerceAtMost(size - 1)
        val top = floor(centerY - radiusPixels - 1).toInt().coerceAtLeast(0)
        val bottom = ceil(centerY + radiusPixels + 1).toInt().coerceAtMost(size - 1)
        val noise = ValueNoise3(seed)
        val baseColor = blackbodyLinearColor(star.effectiveTemperatureK)

        for (y in top..bottom) {
            for (x in left..right) {
                val dx = (x + 0.5 - centerX) / radiusPixels
                val dy = (y + 0.5 - centerY) / radiusPixels
                val radialSquared = dx * dx + dy * dy
                if (radialSquared > 1.0) continue

                val viewNormalZ = sqrt(max(0.0, 1.0 - radialSquared))
                val normal =
                    (camera.right * dx + camera.trueUp * (-dy) - camera.forward * viewNormalZ).normalized()
                val depth = projected.depth - star.radius * viewNormalZ
                val index = y * size + x
                if (depth >= depthBuffer[index]) continue

                // 临边昏暗：mu = cos(视线与法线)；中心 1.0，边缘 0.0。
                val limb = 0.36 + 0.64 * sqrt(viewNormalZ)
                val granulation = 0.86 + 0.28 * noise.fbm(normal.x * 9.0, normal.y * 9.0, normal.z * 9.0, octaves = 4)
                val limbColor = baseColor.mix(LinearColor(1.0, 0.48, 0.20), (1.0 - viewNormalZ) * 0.45)
                val disk = limbColor * (limb * granulation * 7.5)
                // 中心再补一点白热，ACES 会把 >4 的部分压成接近纯白。
                val core = LinearColor(1.0, 0.97, 0.90) * (viewNormalZ.pow(4.0) * 3.0)
                buffer.set(x, y, disk + core)
                depthBuffer[index] = depth
            }
        }
    }

    /** 一颗行星：表面配色 + 光照 + 大气边缘光 + 可能的环影。 */
    private fun drawPlanet(
        buffer: ImageBuffer,
        depthBuffer: DoubleArray,
        camera: SceneCamera,
        scene: SolarSystemScene,
        planet: RenderPlanet,
        noise: ValueNoise3,
        ringNoise: ValueNoise3?,
        size: Int,
    ) {
        val projected = camera.project(planet.position) ?: return
        val radiusPixels = camera.projectedRadiusPixels(planet.radius, projected.depth, size)
        if (radiusPixels < 0.45) {
            // 亚像素行星：画一个最小的亮点，避免"肉眼看不见"。
            drawSubPixelBody(buffer, depthBuffer, planet, projected, size)
            return
        }
        val centerX = (projected.ndcX * 0.5 + 0.5) * size
        val centerY = (0.5 - projected.ndcY * 0.5) * size
        val left = floor(centerX - radiusPixels - 1).toInt().coerceAtLeast(0)
        val right = ceil(centerX + radiusPixels + 1).toInt().coerceAtMost(size - 1)
        val top = floor(centerY - radiusPixels - 1).toInt().coerceAtLeast(0)
        val bottom = ceil(centerY + radiusPixels + 1).toInt().coerceAtMost(size - 1)

        for (y in top..bottom) {
            for (x in left..right) {
                val dx = (x + 0.5 - centerX) / radiusPixels
                val dy = (y + 0.5 - centerY) / radiusPixels
                val radialSquared = dx * dx + dy * dy
                if (radialSquared > 1.0) continue

                val viewNormalZ = sqrt(max(0.0, 1.0 - radialSquared))
                val normal =
                    (camera.right * dx + camera.trueUp * (-dy) - camera.forward * viewNormalZ).normalized()
                val depth = projected.depth - planet.radius * viewNormalZ
                val index = y * size + x
                if (depth >= depthBuffer[index]) continue

                val color =
                    shadePlanet(
                        scene = scene,
                        camera = camera,
                        planet = planet,
                        normal = normal,
                        viewNormalZ = viewNormalZ,
                        noise = noise,
                        ringNoise = ringNoise,
                    )
                buffer.set(x, y, color)
                depthBuffer[index] = depth
            }
        }
    }

    /** 亚像素天体：用一个抗锯齿小点表示，仍参与深度测试。 */
    private fun drawSubPixelBody(
        buffer: ImageBuffer,
        depthBuffer: DoubleArray,
        planet: RenderPlanet,
        projected: ProjectedPoint,
        size: Int,
    ) {
        val centerX = (projected.ndcX * 0.5 + 0.5) * size
        val centerY = (0.5 - projected.ndcY * 0.5) * size
        val pixelX = centerX.toInt()
        val pixelY = centerY.toInt()
        if (pixelX !in 0 until size || pixelY !in 0 until size) return
        val index = pixelY * size + pixelX
        if (projected.depth >= depthBuffer[index]) return
        // 只有 1 个像素时无法表达相位，用中间调颜色 + 亮度系数示意"这里有一颗天体"。
        val albedo = planet.body.appearance.palette[2]
        buffer.set(pixelX, pixelY, albedo * (0.55 + 0.55 * planet.body.brightness))
    }

    /**
     * 行星表面着色。
     *
     * @param normal 显示空间的世界法向（单位向量，指向相机一侧）
     * @param viewNormalZ 视线方向与法线夹角的余弦（1 = 正对相机）
     */
    private fun shadePlanet(
        scene: SolarSystemScene,
        camera: SceneCamera,
        planet: RenderPlanet,
        normal: Vec3,
        viewNormalZ: Double,
        noise: ValueNoise3,
        ringNoise: ValueNoise3?,
    ): LinearColor {
        val body = planet.body
        val appearance = body.appearance
        val localNormal = toBodyLocalNormal(normal, planet.pole)
        val sample = PlanetSurfaceShader.sample(appearance, noise, localNormal)

        val point = planet.position + normal * planet.radius
        val sunDirection = scene.sunDirectionAt(point)
        val ndl = normal.dot(sunDirection)
        // 轻包裹：终结线略软，但保留明显的晨昏线（这是太阳系场景的主要观感）。
        val wrapped = ((ndl + 0.10) / 1.10).coerceIn(0.0, 1.0)
        var illumination = SCENE_AMBIENT + SUN_INTENSITY * wrapped

        // 环影：从表面点朝太阳走，若穿过环面且落在环带内，就压暗。
        val rings = body.rings
        if (rings != null && ringNoise != null) {
            illumination *= ringShadowFactor(planet, point, sunDirection, rings, ringNoise)
        }

        // 气态行星的临边昏暗：按本渲染器自己的视线余弦，不能用本体坐标的 z。
        val limbDarkening = if (appearance.kind == SurfaceKind.GAS) 0.70 + 0.30 * sqrt(viewNormalZ) else 1.0
        var color = sample.color * (illumination * body.brightness * limbDarkening)
        // 背光面冷色补光。
        color += sample.color.modulate(NIGHT_AMBIENT) * ((1.0 - wrapped) * 0.9)

        // 冰 / 浅海的次表面通透。
        if (appearance.subsurface > 0.0) {
            val transmitted = ((1.0 - wrapped) * appearance.subsurface * 0.55).coerceIn(0.0, 1.0)
            color += sample.color.modulate(LinearColor(0.35, 0.65, 0.85)) * transmitted
        }

        // 水面镜面高光。
        if (sample.isWater && ndl > 0.0) {
            val viewDirection = (camera.position - point).normalized()
            val halfVector = (sunDirection + viewDirection).normalized()
            val specular = max(0.0, normal.dot(halfVector)).pow(WATER_SPECULAR_POWER)
            // 0.22 而不是 0.55：正对太阳时高光会盖住整片海洋，把地球洗成白球。
            color += LinearColor(1.0, 0.96, 0.88) * (specular * 0.22 * wrapped)
        }

        // 大气边缘光：视线越贴近球缘越亮；只在向阳侧明显。
        val fresnel = (1.0 - viewNormalZ).coerceIn(0.0, 1.0).pow(appearance.atmosphere.rimPower)
        val rimLighting = (0.12 + 0.88 * ((ndl + 1.0) / 2.0)).coerceIn(0.0, 1.0)
        color += appearance.atmosphere.color * (fresnel * appearance.atmosphere.strength * rimLighting * 0.85)

        return color
    }

    /**
     * 把显示空间法向转回"天体本地"坐标：`y` 轴沿自转北极。
     *
     * 这样 [PlanetSurfaceShader] 的纬向带（气巨）与极冠（岩石/冰）才会围绕真实极轴，
     * 而不是围绕屏幕上方。
     */
    private fun toBodyLocalNormal(worldNormal: Vec3, pole: Vec3): Vec3 {
        val reference = if (abs(pole.y) < 0.9) Vec3(0.0, 1.0, 0.0) else Vec3(0.0, 0.0, 1.0)
        val east = pole.cross(reference).normalized()
        val localForward = pole.cross(east).normalized()
        return Vec3(worldNormal.dot(east), worldNormal.dot(pole), worldNormal.dot(localForward))
    }

    /** 环影系数（1 = 无影，0.35 左右 = 被厚环压暗）。 */
    private fun ringShadowFactor(
        planet: RenderPlanet,
        point: Vec3,
        sunDirection: Vec3,
        rings: RingSystemSpec,
        ringNoise: ValueNoise3,
    ): Double {
        val denominator = sunDirection.dot(planet.pole)
        if (abs(denominator) < 1e-6) return 1.0
        val distanceToPlane = (planet.position - point).dot(planet.pole) / denominator
        if (distanceToPlane <= 0.0) return 1.0
        val ringPoint = point + sunDirection * distanceToPlane
        val kilometersPerDisplayUnit = planet.body.radiusKm / planet.radius
        val radiusKm = (ringPoint - planet.position).length() * kilometersPerDisplayUnit
        val opticalDepth = rings.opticalDepthAt(radiusKm, ringNoise)
        if (opticalDepth <= 0.0) return 1.0
        return 1.0 - RING_SHADOW_STRENGTH * (1.0 - exp(-opticalDepth))
    }

    /** 小天体带：每个点画成一个小圆点，深度测试后做 alpha 混合。 */
    private fun drawBelts(
        buffer: ImageBuffer,
        depthBuffer: DoubleArray,
        scene: SolarSystemScene,
        size: Int,
    ) {
        val camera = scene.camera
        scene.belts.forEach { belt ->
            belt.points.forEachIndexed { index, point ->
                val projected = camera.project(point) ?: return@forEachIndexed
                val centerX = (projected.ndcX * 0.5 + 0.5) * size
                val centerY = (0.5 - projected.ndcY * 0.5) * size
                if (centerX < -2.0 || centerX > size + 2.0 || centerY < -2.0 || centerY > size + 2.0) {
                    return@forEachIndexed
                }
                val radiusPixels = camera.projectedRadiusPixels(belt.pointRadius, projected.depth, size)
                    .coerceIn(0.45, 2.2)
                // 黄金分割序列给每个点一个稳定的亮度差，避免整条带像一条均匀的粉。
                val brightness = 0.42 + 0.58 * ((index * 0.6180339887498949) % 1.0)
                val left = floor(centerX - radiusPixels).toInt()
                val right = ceil(centerX + radiusPixels).toInt()
                val top = floor(centerY - radiusPixels).toInt()
                val bottom = ceil(centerY + radiusPixels).toInt()
                for (y in top..bottom) {
                    for (x in left..right) {
                        if (x !in 0 until size || y !in 0 until size) continue
                        if (projected.depth > depthBuffer[y * size + x]) continue
                        val dx = (x + 0.5 - centerX) / radiusPixels
                        val dy = (y + 0.5 - centerY) / radiusPixels
                        val radialSquared = dx * dx + dy * dy
                        if (radialSquared > 1.0) continue
                        val coverage = (1.0 - sqrt(radialSquared)).coerceIn(0.0, 1.0)
                        val alpha = BELT_POINT_ALPHA * coverage * brightness
                        buffer.set(x, y, buffer.get(x, y).mix(belt.color, alpha))
                    }
                }
            }
        }
    }

    /** 轨道线：屏幕空间抗锯齿线段 + 深度测试。 */
    private fun drawOrbits(
        buffer: ImageBuffer,
        depthBuffer: DoubleArray,
        scene: SolarSystemScene,
        size: Int,
    ) {
        val camera = scene.camera
        scene.orbits.forEach { orbit ->
            val projected = orbit.points.map { camera.project(it) }
            val count = projected.size
            if (count < 2) return@forEach
            for (index in 0 until count) {
                val first = projected[index] ?: continue
                val second = projected[(index + 1) % count] ?: continue
                drawOrbitSegment(buffer, depthBuffer, first, second, orbit.color, size)
            }
        }
    }

    /** 画一段轨道线：两个 NDC 点 → 像素空间线段，按覆盖率混合。 */
    private fun drawOrbitSegment(
        buffer: ImageBuffer,
        depthBuffer: DoubleArray,
        first: ProjectedPoint,
        second: ProjectedPoint,
        color: LinearColor,
        size: Int,
    ) {
        val firstX = (first.ndcX * 0.5 + 0.5) * size
        val firstY = (0.5 - first.ndcY * 0.5) * size
        val secondX = (second.ndcX * 0.5 + 0.5) * size
        val secondY = (0.5 - second.ndcY * 0.5) * size
        val deltaX = secondX - firstX
        val deltaY = secondY - firstY
        val lengthSquared = deltaX * deltaX + deltaY * deltaY
        if (lengthSquared < 1e-9) return

        val left = floor(min(firstX, secondX) - ORBIT_LINE_HALF_WIDTH - 1.0).toInt()
        val right = ceil(max(firstX, secondX) + ORBIT_LINE_HALF_WIDTH + 1.0).toInt()
        val top = floor(min(firstY, secondY) - ORBIT_LINE_HALF_WIDTH - 1.0).toInt()
        val bottom = ceil(max(firstY, secondY) + ORBIT_LINE_HALF_WIDTH + 1.0).toInt()

        for (y in top..bottom) {
            if (y !in 0 until size) continue
            for (x in left..right) {
                if (x !in 0 until size) continue
                val pixelX = x + 0.5
                val pixelY = y + 0.5
                val projection = (((pixelX - firstX) * deltaX + (pixelY - firstY) * deltaY) / lengthSquared)
                    .coerceIn(0.0, 1.0)
                val nearestX = firstX + deltaX * projection
                val nearestY = firstY + deltaY * projection
                val distance = sqrt((pixelX - nearestX) * (pixelX - nearestX) + (pixelY - nearestY) * (pixelY - nearestY))
                val coverage = (ORBIT_LINE_HALF_WIDTH + 0.5 - distance).coerceIn(0.0, 1.0)
                if (coverage <= 0.0) continue
                val depth = first.depth + (second.depth - first.depth) * projection
                if (depth > depthBuffer[y * size + x]) continue
                val alpha = ORBIT_LINE_ALPHA * coverage
                buffer.set(x, y, buffer.get(x, y).mix(color, alpha))
            }
        }
    }

    /** 环：逐像素与环面求交，按光学厚度做前向 alpha 合成；被行星/天体遮挡时由深度拒绝。 */
    private fun drawRings(
        buffer: ImageBuffer,
        depthBuffer: DoubleArray,
        scene: SolarSystemScene,
        size: Int,
    ) {
        val camera = scene.camera
        scene.planets.forEach { planet ->
            val rings = planet.body.rings ?: return@forEach
            val ringNoise = ValueNoise3(rings.seed)
            val projected = camera.project(planet.position) ?: return@forEach
            val outerRadiusDisplay = planet.radius * (rings.outerRadiusKm / planet.body.radiusKm)
            val outerRadiusPixels = camera.projectedRadiusPixels(outerRadiusDisplay, projected.depth, size)
            if (outerRadiusPixels < 1.0) return@forEach
            val centerX = (projected.ndcX * 0.5 + 0.5) * size
            val centerY = (0.5 - projected.ndcY * 0.5) * size
            val left = floor(centerX - outerRadiusPixels - 2).toInt().coerceAtLeast(0)
            val right = ceil(centerX + outerRadiusPixels + 2).toInt().coerceAtMost(size - 1)
            val top = floor(centerY - outerRadiusPixels - 2).toInt().coerceAtLeast(0)
            val bottom = ceil(centerY + outerRadiusPixels + 2).toInt().coerceAtMost(size - 1)
            val kilometersPerDisplayUnit = planet.body.radiusKm / planet.radius

            for (y in top..bottom) {
                for (x in left..right) {
                    val ndcX = ((x + 0.5) / size) * 2.0 - 1.0
                    val ndcY = 1.0 - ((y + 0.5) / size) * 2.0
                    val direction =
                        (camera.forward + camera.right * (ndcX * camera.tanHalfFov) +
                            camera.trueUp * (ndcY * camera.tanHalfFov)).normalized()
                    val denominator = direction.dot(planet.pole)
                    if (abs(denominator) < 1e-6) continue
                    val distance = (planet.position - camera.position).dot(planet.pole) / denominator
                    if (distance <= 0.0) continue
                    val ringPoint = camera.position + direction * distance
                    val offset = ringPoint - planet.position
                    val radiusKm = offset.length() * kilometersPerDisplayUnit
                    if (radiusKm < rings.innerRadiusKm || radiusKm > rings.outerRadiusKm) continue

                    val depth = distance * direction.dot(camera.forward)
                    val pixelIndex = y * size + x
                    if (depth > depthBuffer[pixelIndex]) continue

                    val cosineView = abs(denominator)
                    val alpha = rings.opacityAt(radiusKm, cosineView, ringNoise)
                    if (alpha <= 0.001) continue

                    val sunDirection = scene.sunDirectionAt(ringPoint)
                    val incidence = abs(sunDirection.dot(planet.pole))
                    var lighting = 0.22 + 1.05 * incidence
                    // 行星落在环上的影子。
                    val toPlanet = planet.position - ringPoint
                    val alongLight = toPlanet.dot(sunDirection)
                    if (alongLight > 0.0) {
                        val closestSquared = toPlanet.dot(toPlanet) - alongLight * alongLight
                        if (closestSquared < planet.radius * planet.radius) {
                            lighting *= PLANET_SHADOW_ON_RING
                        }
                    }
                    val grain = 0.82 + 0.36 * ringNoise.fbm(radiusKm * 0.0021, 1.7, 3.3, octaves = 3)
                    val albedo = rings.albedoAt(radiusKm)
                    val ringColor = rings.baseColor * (albedo * lighting * grain)
                    buffer.set(x, y, buffer.get(x, y).mix(ringColor, alpha))
                }
            }
        }
    }
}
