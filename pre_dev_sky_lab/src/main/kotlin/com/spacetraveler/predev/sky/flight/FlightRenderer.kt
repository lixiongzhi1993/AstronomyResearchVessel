package com.spacetraveler.predev.sky.flight

import com.spacetraveler.predev.sky.color.LinearColor
import com.spacetraveler.predev.sky.math.Vec3
import com.spacetraveler.predev.sky.render.ImageBuffer
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 单帧渲染选项。
 *
 * @param widthPixels 画面宽
 * @param heightPixels 画面高
 * @param verticalFovDegrees 垂直视场（度）；60° 在 16:9 下约 91° 水平视场
 * @param starRangeLightYears 星点视程（光年）；更远的星由弥散天代表
 * @param maxStars 单帧最多画的星数；超出时先保留视亮度高的
 * @param exposure 星点整体曝光（乘在视亮度上）
 * @param streaksEnabled 是否画运动流星条
 * @param worldGalaxyGain 世界坐标星系的贴片增益（乘在预渲染贴片上）。
 *   1.0 = 贴片原样；调高只让"可飞近的星系"更亮，不影响天球贴图里的背景星斑
 */
data class FlightRenderOptions(
    val widthPixels: Int = 1280,
    val heightPixels: Int = 720,
    val verticalFovDegrees: Double = 62.0,
    val starRangeLightYears: Double = 450.0,
    val maxStars: Int = 24_000,
    val exposure: Double = 1.0,
    val streaksEnabled: Boolean = true,
    val worldGalaxyGain: Double = 1.7,
) {
    init {
        require(widthPixels >= 64 && heightPixels >= 64)
        require(verticalFovDegrees in 10.0..170.0)
        require(starRangeLightYears > 0.0)
    }
}

/**
 * 单帧渲染输入。
 *
 * @param camera 当前相机
 * @param previousCamera 上一帧相机（算流星条）
 * @param tick 切换机本帧结果
 * @param speedLightYearsPerSecond 当前速度（只用于 HUD / 统计）
 * @param galaxyGain 银河弥散天的额外增益（1 = 原样；飞出银河时可以压暗）
 * @param deck 走廊路线的天球混合结果；`null` = 走旧的"银河 ↔ 虚空"两片天
 */
data class FlightRenderState(
    val camera: FlightCamera,
    val previousCamera: FlightCamera,
    val tick: SkyTransitionTick,
    val speedLightYearsPerSecond: Double,
    val galaxyGain: Double = 1.0,
    val deck: GalaxyDeckTick? = null,
)

/**
 * 单帧渲染结果。
 *
 * @param buffer 已合成好的浮点帧
 * @param starCount 本帧画出的星点数
 * @param streakCount 本帧画出流星条的星数
 * @param meanStreakLengthPixels 本帧流星条平均长度（像素）；用来证明"星辰倒退"随速度增强
 * @param maxStreakLengthPixels 本帧最长流星条（像素）
 * @param worldGalaxyCount 本帧画出的世界星系个数
 */
data class FlightRenderResult(
    val buffer: ImageBuffer,
    val starCount: Int,
    val streakCount: Int,
    val meanStreakLengthPixels: Double,
    val maxStreakLengthPixels: Double,
    val worldGalaxyCount: Int = 0,
)

/**
 * 飞行星场的软件渲染器。
 *
 * ## 分层（顺序即设计）
 *
 * 1. **弥散天**：立方体贴图按方向采样；星系 / 虚空两片按 `domeBlend` 混合。
 *    相机平移不改变它（无限远），只有转向才会动。
 * 2. **世界星系**：有限距离的星系贴片，按透视投影放大；飞近时它真的变大、横移。
 * 3. **世界星点**：真实三维位置，逐颗投影；近星横移快、远星慢。
 * 4. **流星条**：同一颗星的上一帧屏幕位置 → 当前位置连一条加法线。
 * 5. **闪光壳**：换表那 0.3 s 的加法白，压在所有层之上。
 *
 * ## 为什么星点是逐颗画而不是烘进贴图
 *
 * 贴图里的星钉在球面上，相机平移时不动。星点必须参与透视，
 * 否则"星辰倒退"就退化成"整片天在转"。逐颗画还能让近星自然变大、变亮。
 *
 * ## 走廊路线（[corridorScene] 非空时）
 *
 * 弥散天不再是固定的"银河 / 虚空"两片，而是按相机位置在"当前星系的内部天空"
 * 与"虚空天"之间混合（[GalaxyDeckTick]）。世界星系贴片负责"从外面看它"，
 * 内部天空负责"已经在它里面"，两者在盘边缘交叉淡入淡出。
 *
 * @param galaxySky 默认的星系内部天空（旧路线用；走廊路线下作为兜底）
 * @param voidSky 星系之间的虚空天
 * @param seed 星场种子
 * @param options 分辨率 / 曝光 / 增益
 * @param corridorScene 走廊路线的资产；`null` = 旧的"飞出银河"路线
 */
class FlightRenderer(
    private val galaxySky: BakedCube,
    private val voidSky: BakedCube,
    private val seed: Long,
    private val options: FlightRenderOptions = FlightRenderOptions(),
    private val corridorScene: CorridorScene? = null,
) {

    /** 走廊星系对应的恒星密度团：飞进星系时星点真的变密，而不是靠淡入。 */
    private val densityCenters: List<StarDensityCenter> =
        corridorScene?.corridor?.galaxies.orEmpty().map { galaxy ->
            StarDensityCenter(
                positionLightYears = galaxy.positionLightYears,
                radiusLightYears = galaxy.diskRadiusLightYears * 0.9,
                peakDensity = 1.1,
            )
        }

    /** 当前缓存星场对应的 epoch；换表后 epoch 变，星场整片重生成。 */
    private var cachedEpoch: Int = Int.MIN_VALUE
    private var cachedField: StarParticleField? = null

    /** 取当前 epoch 的星场；epoch 不变时复用，避免每帧重新建对象。 */
    private fun fieldFor(epoch: Int): StarParticleField {
        val existing = cachedField
        if (existing != null && cachedEpoch == epoch) return existing
        val created = StarParticleField(
            seed = seed,
            epoch = epoch,
            densityCenters = densityCenters,
            // 走廊路线在星系之间穿行：宿主银河的密度模型在这里没有意义。
            hostDiskEnabled = corridorScene == null,
            baselineDensity = if (corridorScene == null) 0.0 else CORRIDOR_BASELINE_DENSITY,
        )
        cachedEpoch = epoch
        cachedField = created
        return created
    }

    /**
     * 渲染一帧。
     *
     * @param state 相机、上一帧相机、切换结果
     * @return 浮点帧与星点统计
     */
    fun render(state: FlightRenderState): FlightRenderResult {
        val width = options.widthPixels
        val height = options.heightPixels
        val buffer = ImageBuffer(width, height)
        drawBackground(buffer, state)
        val worldGalaxyCount = drawWorldGalaxies(buffer, state)
        val stats = drawStars(buffer, state)
        drawCoverFlash(buffer, state.tick.coverOpacity)
        return FlightRenderResult(
            buffer = buffer,
            starCount = stats.starCount,
            streakCount = stats.streakCount,
            meanStreakLengthPixels = if (stats.streakCount == 0) 0.0
            else stats.totalStreakLengthPixels / stats.streakCount,
            maxStreakLengthPixels = stats.maxStreakLengthPixels,
            worldGalaxyCount = worldGalaxyCount,
        )
    }

    /**
     * 弥散天：每个像素一条世界方向，采样两片天并按权重混合。
     *
     * 走廊路线下"星系那一片"由 [GalaxyDeckTick] 逐帧指定，
     * 所以同一个函数就能表达"从虚空 → 进入 G3 的里面 → 再回到虚空"。
     */
    private fun drawBackground(buffer: ImageBuffer, state: FlightRenderState) {
        val camera = state.camera
        val width = buffer.width
        val height = buffer.height
        val focal = FlightCamera.focalLengthPixels(height, options.verticalFovDegrees)
        val forward = camera.forward
        val right = camera.right
        val up = camera.up
        val halfWidth = width * 0.5
        val halfHeight = height * 0.5

        val deck = state.deck
        val activeSky = resolveActiveSky(deck)
        val blendCube = activeSky ?: galaxySky
        val voidWeight = if (deck != null) {
            1.0 - (if (activeSky != null) deck.weight.coerceIn(0.0, 1.0) else 0.0)
        } else {
            state.tick.domeBlend
        }.coerceIn(0.0, 1.0)
        val galaxyGain = state.galaxyGain.coerceIn(0.0, 1.5)

        // 逐行并行：每个像素只写自己那一行，互不重叠，所以不需要锁；
        // 背景采样是纯 CPU 的大头（万级星点的拖影另算），并行后交互窗口才跑得动。
        // 离线渲染的像素结果与串行完全一致（每行内部仍是同一套浮点运算）。
        java.util.stream.IntStream.range(0, height).parallel().forEach { y ->
            val screenY = halfHeight - (y + 0.5)
            for (x in 0 until width) {
                val screenX = (x + 0.5) - halfWidth
                // 不归一化也能采样：立方体采样只用方向分量的比值。
                val direction = forward * focal + right * screenX + up * screenY
                val color = when {
                    voidWeight <= 0.0005 -> withGalaxyGain(blendCube, direction, galaxyGain)
                    voidWeight >= 0.9995 -> voidSky.sample(direction)
                    else -> blendSky(blendCube, voidSky, direction, galaxyGain, voidWeight)
                }
                buffer.set(x, y, color)
            }
        }
    }

    /** 本帧生效的"星系内部天空"；没有（完全在虚空里）时返回 `null`。 */
    private fun resolveActiveSky(deck: GalaxyDeckTick?): BakedCube? {
        val scene = corridorScene ?: return null
        if (deck == null) return null
        if (deck.activeIndex !in scene.skies.indices) return null
        if (deck.weight <= MIN_DECK_WEIGHT) return null
        return scene.skies[deck.activeIndex]
    }

    /** 只有一片天时的快速路径：避免无谓地采样另一片贴图。 */
    private fun withGalaxyGain(cube: BakedCube, direction: Vec3, galaxyGain: Double): LinearColor {
        val base = cube.baseColor
        return base + (cube.sample(direction) - base) * galaxyGain
    }

    /**
     * 世界坐标星系：把预渲染贴片按当前透视投影上去。
     *
     * ## 三档处理
     *
     * | 屏幕半径 | 做法 | 为什么 |
     * | --- | --- | --- |
     * | < [MIN_IMPOSTOR_RADIUS_PIXELS] | 一个高斯亮点 | 贴片缩到一个像素时双线性采样会采到黑 |
     * | 小 → 铺满屏幕 | 旋转 + 沿短轴压扁的贴片 | 透视放大，转头时跟着世界转 |
     * | 铺满屏幕 → 进去 | 淡出 | 再放大就只剩核球一大片糊光，改由"内部天空"接管 |
     *
     * @return 本帧画出的星系个数（含折算成亮点的）
     */
    private fun drawWorldGalaxies(buffer: ImageBuffer, state: FlightRenderState): Int {
        val scene = corridorScene ?: return 0
        val camera = state.camera
        val width = buffer.width
        val height = buffer.height
        val focal = FlightCamera.focalLengthPixels(height, options.verticalFovDegrees)
        val screenMin = minOf(width, height).toDouble()
        val gain = options.worldGalaxyGain
        var drawn = 0

        scene.corridor.galaxies.forEachIndexed { index, galaxy ->
            val relative = galaxy.positionLightYears - camera.positionLightYears
            val depth = relative.dot(camera.forward)
            if (depth <= FlightCamera.MIN_DEPTH_LIGHT_YEARS) return@forEachIndexed
            val distance = relative.length()
            if (distance <= 0.0) return@forEachIndexed
            val radiusPixels = focal * galaxy.diskRadiusLightYears / depth
            if (!radiusPixels.isFinite() || radiusPixels <= 0.0) return@forEachIndexed
            val center = camera.project(
                galaxy.positionLightYears,
                width,
                height,
                options.verticalFovDegrees,
            ) ?: return@forEachIndexed
            val impostor = scene.impostors[index]
            val brightness = gain * galaxy.brightness

            if (radiusPixels < MIN_IMPOSTOR_RADIUS_PIXELS) {
                // 很远：整颗星系小于一个像素。按"面亮度 × 面积"折算成光点；
                // 面积下限保证它不会缩成不可见 —— 这就是"远处的星斑也要看得见"。
                if (!isNearScreen(center, width, height, 4.0)) return@forEachIndexed
                val area = (radiusPixels / MIN_IMPOSTOR_RADIUS_PIXELS).coerceAtLeast(MIN_POINT_AREA_FRACTION)
                val amplitude = impostor.meanLuminance * area * brightness
                if (amplitude <= 1e-7) return@forEachIndexed
                splatGaussian(
                    buffer,
                    center.xPixels,
                    center.yPixels,
                    POINT_SIGMA_PIXELS,
                    POINT_TINT * amplitude,
                )
                drawn++
                return@forEachIndexed
            }

            val opacity = impostorOpacity(radiusPixels, screenMin)
            if (opacity <= 0.002) return@forEachIndexed

            val placement = galaxyPlacementOf(
                galaxy = galaxy,
                impostor = impostor,
                camera = camera,
                widthPixels = width,
                heightPixels = height,
                verticalFovDegrees = options.verticalFovDegrees,
            ) ?: return@forEachIndexed

            val majorHalf = placement.majorHalfPixels
            val minorHalf = placement.minorHalfPixels
            val extent = placement.extentPixels
            val centerX = placement.center.xPixels
            val centerY = placement.center.yPixels
            val minX = floor(centerX - extent).toInt().coerceAtLeast(0)
            val maxX = ceil(centerX + extent).toInt().coerceAtMost(width - 1)
            val minY = floor(centerY - extent).toInt().coerceAtLeast(0)
            val maxY = ceil(centerY + extent).toInt().coerceAtMost(height - 1)
            if (minX > maxX || minY > maxY) return@forEachIndexed

            val cosRotation = placement.cosRotation
            val sinRotation = placement.sinRotation
            val energyScale = opacity * brightness
            for (y in minY..maxY) {
                val deltaY = y + 0.5 - centerY
                for (x in minX..maxX) {
                    val deltaX = x + 0.5 - centerX
                    val alongMajor = deltaX * cosRotation + deltaY * sinRotation
                    val alongMinor = -deltaX * sinRotation + deltaY * cosRotation
                    val s = 0.5 + 0.5 * (alongMajor / majorHalf)
                    val t = 0.5 - 0.5 * (alongMinor / minorHalf)
                    if (s < 0.0 || s >= 1.0 || t < 0.0 || t >= 1.0) continue
                    val color = impostor.sample(s, t)
                    buffer.addLight(x, y, color * energyScale)
                }
            }
            drawn++
        }
        return drawn
    }

    /**
     * 星系贴片的不透明度：铺满屏幕之前不淡，之后快速淡出。
     *
     * 淡出是**必须**的：贴片是一张平行投影的图，相机再靠近它只会变成
     * 一团糊光，而真实情况是"你已经飞进去了"——由该星系的内部天空接管。
     */
    private fun impostorOpacity(radiusPixels: Double, screenMinPixels: Double): Double =
        1.0 - SkyRangeTransition.smoothstep(
            IMPOSTOR_FADE_START * screenMinPixels,
            IMPOSTOR_FADE_END * screenMinPixels,
            radiusPixels,
        )

    /**
     * 世界星点 + 流星条。
     *
     * 亮度筛选放在这里而不是星场里：星场的密度只决定"有几颗"，
     * "看不看得见"由距离、本征亮度与曝光共同决定。
     */
    private fun drawStars(buffer: ImageBuffer, state: FlightRenderState): StarDrawStats {
        val field = fieldFor(state.tick.starEpoch)
        val candidates = field.starsAround(state.camera, options.starRangeLightYears)
        val width = buffer.width
        val height = buffer.height
        val margin = 96.0
        var starCount = 0
        var streakCount = 0
        var totalStreakLengthPixels = 0.0
        var maxStreakLengthPixels = 0.0

        for (star in candidates) {
            val current = state.camera.project(
                star.worldPositionLightYears,
                width,
                height,
                options.verticalFovDegrees,
            ) ?: continue
            val distance = (star.worldPositionLightYears - state.camera.positionLightYears).length()
            val apparentFlux = star.luminosity * distanceAttenuation(distance) * options.exposure
            if (apparentFlux < MIN_VISIBLE_FLUX) continue
            if (!isNearScreen(current, width, height, margin)) continue

            val color = colorForTemperature(star.temperatureRoll) * (apparentFlux * POINT_ENERGY_GAIN)
            val sigma = starSigmaPixels(apparentFlux)
            val previous = state.previousCamera.project(
                star.worldPositionLightYears,
                width,
                height,
                options.verticalFovDegrees,
            )

            var drewStreak = false
            if (options.streaksEnabled && previous != null) {
                val deltaX = current.xPixels - previous.xPixels
                val deltaY = current.yPixels - previous.yPixels
                val lengthPixels = sqrt(deltaX * deltaX + deltaY * deltaY)
                if (lengthPixels > MIN_STREAK_PIXELS) {
                    drawStreak(buffer, previous, current, lengthPixels, color * STREAK_GAIN)
                    drewStreak = true
                    streakCount++
                    totalStreakLengthPixels += lengthPixels
                    if (lengthPixels > maxStreakLengthPixels) maxStreakLengthPixels = lengthPixels
                }
            }

            // 星头始终画：流星条是"拖影"，不是把星本身抹掉。
            splatGaussian(
                buffer,
                current.xPixels,
                current.yPixels,
                sigma,
                if (drewStreak) color * HEAD_ENERGY_FRACTION else color,
            )
            starCount++
        }
        return StarDrawStats(
            starCount = starCount,
            streakCount = streakCount,
            totalStreakLengthPixels = totalStreakLengthPixels,
            maxStreakLengthPixels = maxStreakLengthPixels,
        )
    }

    /** 一帧星点绘制的统计；只在本类内传递，不进对外契约。 */
    private data class StarDrawStats(
        val starCount: Int,
        val streakCount: Int,
        val totalStreakLengthPixels: Double,
        val maxStreakLengthPixels: Double,
    )

    /** 一条加法流星条：沿两帧投影连线上等距叠高斯。 */
    private fun drawStreak(
        buffer: ImageBuffer,
        previous: ScreenPoint,
        current: ScreenPoint,
        lengthPixels: Double,
        color: LinearColor,
    ) {
        // 上限 96 步：一条 1,000 px 的拖影再细分也不会更顺滑，只会白烧 CPU。
        val steps = ceil(lengthPixels).toInt().coerceIn(1, MAX_STREAK_STEPS)
        val energyPerStep = color * (1.0 / steps)
        for (step in 0..steps) {
            val t = step.toDouble() / steps
            val x = previous.xPixels + (current.xPixels - previous.xPixels) * t
            val y = previous.yPixels + (current.yPixels - previous.yPixels) * t
            splatGaussian(buffer, x, y, STREAK_SIGMA_PIXELS, energyPerStep)
        }
    }

    /**
     * 加法高斯光斑。
     *
     * @param x 中心列（像素，可为小数）
     * @param y 中心行
     * @param sigma 高斯标准差（像素）；必须 > 0
     * @param color 中心像素的能量
     */
    private fun splatGaussian(buffer: ImageBuffer, x: Double, y: Double, sigma: Double, color: LinearColor) {
        val radius = ceil(sigma * 3.0).toInt().coerceIn(1, 6)
        val centerX = floor(x).toInt()
        val centerY = floor(y).toInt()
        val inverseTwoSigmaSquared = 1.0 / (2.0 * sigma * sigma)
        for (offsetY in -radius..radius) {
            for (offsetX in -radius..radius) {
                val dx = centerX + offsetX - x
                val dy = centerY + offsetY - y
                val weight = exp(-(dx * dx + dy * dy) * inverseTwoSigmaSquared)
                if (weight < 1.0 / 4096.0) continue
                buffer.addLight(centerX + offsetX, centerY + offsetY, color * weight)
            }
        }
    }

    /** 换表闪光：加一层白，压在星点与天图上。 */
    private fun drawCoverFlash(buffer: ImageBuffer, coverOpacity: Double) {
        if (coverOpacity <= 0.001) return
        val white = LinearColor(1.0, 1.0, 1.0) * (coverOpacity * COVER_FLASH_GAIN)
        for (y in 0 until buffer.height) {
            for (x in 0 until buffer.width) {
                buffer.addLight(x, y, white)
            }
        }
    }

    /**
     * 距离衰减：本征亮度 → 视亮度。
     *
     * 真实是 `1/d²`，但 450 ly 视程里最远的星会暗 20 万倍，屏幕上只剩黑。
     * 这里用 `(r/(d+r))^1.15` 把动态范围压平：近星仍然明显更大更亮，
     * 远星保留可见的层次。**这是观感取舍，不是物理**（写进 findings）。
     */
    private fun distanceAttenuation(distanceLightYears: Double): Double {
        val denominator = distanceLightYears + DISTANCE_REFERENCE_LIGHT_YEARS
        return (DISTANCE_REFERENCE_LIGHT_YEARS / denominator).pow(DISTANCE_ATTENUATION_EXPONENT)
    }

    /** 星点高斯半径（像素）：亮星略大，暗星保持点状。 */
    private fun starSigmaPixels(apparentFlux: Double): Double =
        STAR_SIGMA_BASE_PIXELS + STAR_SIGMA_FLUX_FACTOR * log10(1.0 + apparentFlux * 24.0)

    /** 面板外留一点余量：流星条从画面外连进来时不会被裁掉。 */
    private fun isNearScreen(point: ScreenPoint, width: Int, height: Int, margin: Double): Boolean =
        point.xPixels >= -margin && point.xPixels <= width + margin &&
            point.yPixels >= -margin && point.yPixels <= height + margin

    companion object {
        /** 低于这个视亮度就不画：再暗的星星在 8 位输出里也看不出。 */
        const val MIN_VISIBLE_FLUX: Double = 0.0016

        /** 走廊路线下星系之间的基线星密度：真空不是绝对黑，否则"飞出星系"像掉进黑屏。 */
        const val CORRIDOR_BASELINE_DENSITY: Double = 0.010

        /** 星系内部天空权重低于它就当"完全在虚空里"，省掉一次贴图采样。 */
        const val MIN_DECK_WEIGHT: Double = 0.0005

        /** 世界星系贴片开始淡出的屏幕半径（占画面短边比例）。 */
        const val IMPOSTOR_FADE_START: Double = 0.60

        /** 世界星系贴片完全淡出的屏幕半径（占画面短边比例）。 */
        const val IMPOSTOR_FADE_END: Double = 1.10

        /** 盘半径小于这个像素数就折算成一个光点，不走贴片采样。 */
        const val MIN_IMPOSTOR_RADIUS_PIXELS: Double = 1.4

        /** 光点模式下的面积下限：保证"远到只有一个像素"的星系仍然可见。 */
        const val MIN_POINT_AREA_FRACTION: Double = 0.35

        /** 光点模式的 σ（像素）。比星点略大：星系是扩展天体，不该比星还锐。 */
        const val POINT_SIGMA_PIXELS: Double = 0.9

        /** 光点模式的颜色：星系整体偏暖白（核球主导），不要用纯白以免像星点。 */
        val POINT_TINT: LinearColor = LinearColor(1.0, 0.93, 0.82)

        /** 视亮度 → 星头能量的增益。 */
        const val POINT_ENERGY_GAIN: Double = 0.55

        /** 有流星条时，星头保留的能量比例。 */
        const val HEAD_ENERGY_FRACTION: Double = 0.35

        /** 流星条能量增益：线比点细，需要补一点才不至于看起来比星暗。 */
        const val STREAK_GAIN: Double = 1.8

        /** 拖影超过这个像素长度才画线，否则只画点。 */
        const val MIN_STREAK_PIXELS: Double = 0.8

        /** 单条拖影最多细分多少步。 */
        const val MAX_STREAK_STEPS: Int = 96

        /** 拖影的高斯半径（像素）。 */
        const val STREAK_SIGMA_PIXELS: Double = 0.55

        /** 星点高斯半径下限（像素）。 */
        const val STAR_SIGMA_BASE_PIXELS: Double = 0.52

        /** 星点高斯半径随亮度的增长系数。 */
        const val STAR_SIGMA_FLUX_FACTOR: Double = 0.38

        /** 距离衰减的参考距离（光年）。 */
        const val DISTANCE_REFERENCE_LIGHT_YEARS: Double = 120.0

        /** 距离衰减指数；1 是 `r/(d+r)`，略大于 1 让远星更暗一点。 */
        const val DISTANCE_ATTENUATION_EXPONENT: Double = 1.15

        /** 闪光壳的加法强度；1.4 让最亮一帧确实"过曝"，但不至于把整屏烧成纯白很久。 */
        const val COVER_FLASH_GAIN: Double = 1.4

        /** 色温分位 → 颜色：蓝白 → 中性白 → 暖橙。 */
        fun colorForTemperature(temperatureRoll: Double): LinearColor {
            val cool = LinearColor(0.60, 0.73, 1.00)
            val neutral = LinearColor(1.00, 0.97, 0.92)
            val warm = LinearColor(1.00, 0.68, 0.40)
            return if (temperatureRoll < 0.5) {
                cool.mix(neutral, temperatureRoll * 2.0)
            } else {
                neutral.mix(warm, (temperatureRoll - 0.5) * 2.0)
            }
        }
    }
}
