package com.spacetraveler.galaxy

import kotlin.math.acos
import kotlin.math.atan
import kotlin.math.tan

/**
 * 把一颗星系配方烘成一张**贴片**（天球图集的一格、跃迁逼近时的公告板）。
 *
 * ## 为什么贴片也要走同一个渲染器
 *
 * 远处星系的贴片、贴脸时的三维点云模型、穿过之后内部天球里的那条银河，
 * 必须是**同一颗星系**的三种画法（`docs/design/galaxy-model-and-approach.md` §1「同 id 必须同星系」）。
 * 如果贴片用解析椭圆、模型用密度场渲染，贴脸那一刻能直接看出"换了个人画的"。
 *
 * ## 分辨率与超采样
 *
 * 贴片按 [sizePixels] 的 **N 倍**渲染再 N×N 平均（线性光上平均，见 [GalaxyPlate.downsampleHdr]）。
 * 星系在屏幕上只有几十像素时，旋臂与尘埃本来就在一两个像素里，
 * 不超采样会被硬采样成噪点；而 4 倍以上在 64 px 的目标上没有可见收益（子项目实测）。
 *
 * ## 成本
 *
 * 主要由**渲染边长² × 步进次数**决定（弥散光层），与星点数弱相关。
 * 64 px 目标 × 2 倍超采样 = 128² × 64 步 ≈ 1.05 M 次密度求值 ——
 * 单张在 JVM 上是几十毫秒量级（实测值写进 `GALAXY-BAKE:` 日志，不写死在这里）。
 * 26 格图集一次性烘完是秒级，因此**不能在主线程烘**（见 `DeepSkyAtlas`）。
 */
object GalaxyBake {

    /**
     * 烘一张贴片。
     *
     * @param parameters 星系配方（`DeepSkyGalaxyRecipe.recipeOf` / `tileRecipeOf` 的输出）
     * @param sizePixels 目标边长（像素）；实际渲染边长 = `sizePixels × supersample`
     * @param supersample 超采样倍数（1–4）；1 = 关闭
     * @param marginRatio 盘半径占半幅的比例倒数：`1.02` 表示盘半径占半幅的 98%，
     *   留 2% 余量防止晕被切掉
     * @param axisRatio 短轴 / 长轴（0–1）：`1` = 正面（face-on，图集用），
     *   `< 1` 时相机按 `acos(axisRatio)` 倾斜（公告板用，倾斜直接烘进像素）
     * @return 贴片 + 渲染统计 + 渲染耗时
     */
    fun impostor(
        parameters: GalaxyParameters,
        sizePixels: Int,
        supersample: Int = 2,
        marginRatio: Double = 1.02,
        axisRatio: Double = 1.0,
    ): GalaxyBakeResult {
        require(sizePixels >= 16) { "贴片边长太小：$sizePixels（最小值 16）" }
        val factor = supersample.coerceIn(1, 4)
        val renderSize = sizePixels * factor
        // 渲染器的最小画布是 32 px（见 `GalaxySceneOptions.init`）：再小就只剩几个像素，
        // 弥散光的步进与高斯 splat 都不再有意义。
        require(renderSize >= MINIMUM_RENDER_SIZE_PX) {
            "渲染边长太小：${renderSize}px（$sizePixels × $factor），最小 $MINIMUM_RENDER_SIZE_PX"
        }
        val camera = cameraFor(parameters, renderSize, marginRatio, axisRatio)
        val options = optionsFor(renderSize, parameters)
        val startedAt = System.nanoTime()
        val render = GalaxySceneRenderer(model = GalaxyModel(parameters), camera = camera, options = options).render()
        val downsampled = GalaxyPlate.downsampleHdr(render.hdr, renderSize, renderSize, factor)
        val plate = GalaxyPlate.fromHdr(downsampled.hdr, downsampled.width, downsampled.height)
        val millis = (System.nanoTime() - startedAt) / 1_000_000
        return GalaxyBakeResult(plate = plate, render = render, supersample = factor, millis = millis)
    }

    /**
     * 按配方造一个"刚好把盘装进画面"的相机。
     *
     * 距离取盘半径的 [DISTANCE_IN_DISK_RADII] 倍：够远，透视不过分夸张
     * （近端 / 远端差异 < 6%），又够近，`GalaxySceneRenderer` 的 24 kpc 步进剪枝不会误杀。
     *
     * @param parameters 星系配方
     * @param renderSize 渲染边长（像素，正方形）
     * @param marginRatio 盘半径占半幅的比例倒数
     * @param axisRatio 轴比（1 = 正面）
     */
    private fun cameraFor(
        parameters: GalaxyParameters,
        renderSize: Int,
        marginRatio: Double,
        axisRatio: Double,
    ): GalaxyCamera {
        val diskRadius = parameters.diskRadiusKpc
        val distance = diskRadius * DISTANCE_IN_DISK_RADII
        // 垂直视场：让盘半径正好落在半幅的 1/marginRatio 处。
        val halfAngle = atan(marginRatio * diskRadius / distance)
        val verticalFovDegrees = Math.toDegrees(2.0 * halfAngle)
        // 轴比 → 相机仰角（0 = 贴盘面看，90 = 俯视）。夹到 ±89：正对盘面时 up 参考轴退化。
        val elevationDegrees = if (axisRatio >= 0.999) {
            FACE_ON_ELEVATION_DEGREES
        } else {
            (90.0 - Math.toDegrees(acos(axisRatio.coerceIn(0.02, 1.0)))).coerceIn(-89.0, 89.0)
        }
        return GalaxyCameraSettings(
            distanceKpc = distance,
            inclinationDegrees = elevationDegrees,
            // 方位角固定 0：贴片是"正面看"，棒朝哪边由配方里的 `barAngleDegrees` 决定，
            // 再叠一个相机方位角等于把同一件事随机两次。
            azimuthDegrees = 0.0,
            verticalFovDegrees = verticalFovDegrees,
            rollDegrees = 0.0,
        ).buildCamera(renderSize, renderSize)
    }

    /**
     * 贴片的渲染参数：**按目标边长给的固定密度**，不是美术静帧的那套。
     *
     * 与子项目 `SkyGalaxyStamp.renderPatch` 同一取舍：
     * - 每像素固定几颗星（`0.05 / 0.02 / 0.010`），保证"远看有颗粒"；
     * - 渲染边长 < [DETAILED_SIZE_PX] 时**关掉精灵层**：那时每颗星摊到 0.1 px，
     *   叠一百颗也只是一层薄雾，却要付固定的构造成本；
     * - 泛光 / 暗角恒为 0：贴片是"一块光"，图上加暗角会让四条边变暗，拼进天球后像打了格子。
     *
     * @param renderSize 渲染边长（像素）
     * @param parameters 配方（曝光取它的 `exposure`，与模型 / 天球同一曝光）
     */
    private fun optionsFor(renderSize: Int, parameters: GalaxyParameters): GalaxySceneOptions {
        val pixels = renderSize * renderSize
        val detailed = renderSize >= DETAILED_SIZE_PX
        val spriteDensity = if (detailed) 1.0 else 0.0
        return GalaxySceneOptions(
            widthPixels = renderSize,
            heightPixels = renderSize,
            diskStarCount = (pixels * 0.05 * spriteDensity).toInt(),
            bulgeStarCount = (pixels * 0.02 * spriteDensity).toInt(),
            brightArmStarCount = (pixels * 0.010 * spriteDensity).toInt(),
            hiiRegionCount = (pixels * 0.0008 * spriteDensity).toInt(),
            dustCloudCount = (pixels * 0.06 * spriteDensity).toInt(),
            globularClusterCount = 0,
            satelliteStarCount = 0,
            backgroundStarCount = 0,
            distantGalaxyCount = 0,
            // 步进次数随边长走：32 px 时 24 步已经看不出分层（云本身是光滑的）。
            marchSteps = (renderSize / 2).coerceIn(24, 96),
            starFluxGain = 2.5,
            bloomStrength = 0.0,
            vignetteStrength = 0.0,
            exposure = 0.55 * parameters.exposure.coerceAtLeast(1.0),
            particlesEnabled = detailed,
            dustCloudsEnabled = detailed,
        )
    }

    /** 相机距离（单位：盘半径）。见 [cameraFor] 的注释。 */
    private const val DISTANCE_IN_DISK_RADII = 3.0

    /** 正面视角的相机仰角（度）。不用 90 是因为 `forward` 与 `up` 参考轴会退化。 */
    private const val FACE_ON_ELEVATION_DEGREES = 89.0

    /** 渲染边长达到它才画星点 / 尘埃精灵层（子项目实测阈值）。 */
    private const val DETAILED_SIZE_PX = 48

    /** 渲染画布的最小边长（像素），与 `GalaxySceneOptions` 的下限一致。 */
    private const val MINIMUM_RENDER_SIZE_PX = 32
}

/**
 * 一次烘焙的结果。
 *
 * @param plate 显示编码的贴片（可直接上传 GPU）
 * @param render 渲染统计（星点数、耗时），用于日志与性能预算核对
 * @param supersample 实际使用的超采样倍数
 * @param millis 整次烘焙耗时（含渲染、缩小、色调映射）
 */
data class GalaxyBakeResult(
    val plate: GalaxyPlate,
    val render: GalaxyRenderResult,
    val supersample: Int,
    val millis: Long,
)
