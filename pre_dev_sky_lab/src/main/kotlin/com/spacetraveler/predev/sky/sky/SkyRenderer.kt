package com.spacetraveler.predev.sky.sky

import com.spacetraveler.predev.sky.color.LinearColor
import com.spacetraveler.predev.sky.math.Vec3
import com.spacetraveler.predev.sky.render.ImageBuffer
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天球渲染：等距圆柱（equirect）母图与立方体贴图。
 *
 * ## 方向约定（与父项目 Stage 坐标一致）
 *
 * - 右手系，Y 向上。
 * - `u = 0.5, v = 0.5` 对应方向 `+Z`；`u` 增大沿 `+X` 方向绕。
 * - 纬度 `+90°` 在 `v = 0`（图的最上一行），`-90°` 在 `v = 1`。
 *
 * 这套约定必须与运行时天球的 UV 一致，否则接图后整片星空会旋转 90° 或镜像。
 * 自检见 `.cursor/skills/sky-cubemap-export/SKILL.md`。
 */
object SkyRenderer {

    /** 立方体贴图的六个面（顺序固定，便于文件名与测试对齐）。 */
    enum class CubeFace(
        /** 文件名后缀，如 `posX`。 */
        val fileSuffix: String,
        /** 面中心朝向。 */
        val forward: Vec3,
        /** 面上方向（用于构造基）。 */
        val faceUp: Vec3,
    ) {
        POS_X("posX", Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0)),
        NEG_X("negX", Vec3(-1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0)),
        POS_Y("posY", Vec3(0.0, 1.0, 0.0), Vec3(0.0, 0.0, -1.0)),
        NEG_Y("negY", Vec3(0.0, -1.0, 0.0), Vec3(0.0, 0.0, 1.0)),
        POS_Z("posZ", Vec3(0.0, 0.0, 1.0), Vec3(0.0, 1.0, 0.0)),
        NEG_Z("negZ", Vec3(0.0, 0.0, -1.0), Vec3(0.0, 1.0, 0.0)),
    }

    /** 等距圆柱图的方向映射：`u/v ∈ [0,1]` → 单位方向。 */
    fun directionForEquirect(u: Double, v: Double): Vec3 {
        val longitude = (u - 0.5) * 2.0 * PI
        val latitude = (0.5 - v) * PI
        val cosLatitude = cos(latitude)
        return Vec3(
            cosLatitude * sin(longitude),
            sin(latitude),
            cosLatitude * cos(longitude),
        ).normalized()
    }

    /** 方向的等距圆柱 UV；`v` 可能因浮点误差略超出 `[0,1]`，调用方自行钳制。 */
    fun equirectUv(direction: Vec3): Pair<Double, Double> {
        val normalized = direction.normalized()
        val latitude = asin(normalized.y.coerceIn(-1.0, 1.0))
        val longitude = atan2(normalized.x, normalized.z)
        return Pair(longitude / (2.0 * PI) + 0.5, 0.5 - latitude / PI)
    }

    /** 立方体面内的方向映射：`s/t ∈ [-1,1]`（t 向上）→ 单位方向。 */
    fun directionForFace(face: CubeFace, s: Double, t: Double): Vec3 {
        val right = face.faceUp.cross(face.forward).normalized()
        val up = face.forward.cross(right).normalized()
        // 90° 视场 ⇒ tan(45°) = 1，面边缘正好是 ±1。
        return (face.forward + right * s + up * t).normalized()
    }

    // ------------------------------------------------------------------
    // 完整管线（多层合成）
    // ------------------------------------------------------------------

    /**
     * 渲染完整天球：弥散光 → 尘埃 → 星点 → 星云 → 星系贴片 → 泛光。
     *
     * @param model 天球模型
     * @param width 图宽；高固定为宽的一半（2:1）
     * @param options 采样与开关
     */
    fun renderSkyEquirect(
        model: SkyModel,
        width: Int,
        options: SkyRenderOptions = SkyRenderOptions(),
    ): SkyRenderResult {
        require(width >= 64) { "width 太小：$width" }
        val evenWidth = if (width % 2 == 0) width else width + 1
        return renderSky(model, EquirectProjection(evenWidth, evenWidth / 2), options)
    }

    /** 渲染立方体贴图的一个面（与等距圆柱走同一条管线，星点不会被"另一种算法"画糊）。 */
    fun renderSkyCubeFace(
        model: SkyModel,
        face: CubeFace,
        size: Int,
        options: SkyRenderOptions = SkyRenderOptions(),
    ): SkyRenderResult {
        require(size >= 16) { "size 太小：$size" }
        return renderSky(model, CubeFaceProjection(size, face), options)
    }

    /** 兼容旧调用：等距圆柱 + 指定超采样，其余用默认值。 */
    fun renderEquirect(model: SkyModel, width: Int, supersample: Int = 1): ImageBuffer =
        renderSkyEquirect(model, width, SkyRenderOptions(supersample = supersample)).buffer

    /** 兼容旧调用：立方体单面 + 指定超采样，其余用默认值。 */
    fun renderCubeFace(model: SkyModel, face: CubeFace, size: Int, supersample: Int = 1): ImageBuffer =
        renderSkyCubeFace(model, face, size, SkyRenderOptions(supersample = supersample)).buffer

    /**
     * 管线本体。
     *
     * ## 为什么弥散光要并行、其余层串行
     *
     * 弥散光是 2 亿次步进，必须按行并行；星点 / 星云 / 贴片都是"画少量光点"，
     * 串行更快也更简单（并行反而要解决对同一像素的写冲突）。
     */
    fun renderSky(
        model: SkyModel,
        projection: SkyProjection,
        options: SkyRenderOptions,
    ): SkyRenderResult {
        val totalStart = System.nanoTime()
        val width = projection.width
        val height = projection.height
        val supersample = options.supersample.coerceAtLeast(1)
        val image = SkyImage(width, height, projection.horizontalWrap)

        val diffuseStart = System.nanoTime()
        val transmissionMap = FloatArray(width * height) { 1.0f }
        val luminanceMap = DoubleArray(width * height)
        val sampleCount = supersample * supersample
        val inverseSamples = 1.0 / sampleCount
        IntStream.range(0, height).parallel().forEach { y ->
            val sample = model.newSample()
            for (x in 0 until width) {
                var red = 0.0
                var green = 0.0
                var blue = 0.0
                var transmission = 0.0
                for (sampleY in 0 until supersample) {
                    for (sampleX in 0 until supersample) {
                        val direction = projection.directionFor(
                            x + (sampleX + 0.5) / supersample,
                            y + (sampleY + 0.5) / supersample,
                        )
                        model.sampleInto(direction, sample)
                        red += sample.color[0]
                        green += sample.color[1]
                        blue += sample.color[2]
                        transmission += sample.transmission
                    }
                }
                red *= inverseSamples
                green *= inverseSamples
                blue *= inverseSamples
                image.add(x, y, red, green, blue)
                val index = y * width + x
                transmissionMap[index] = (transmission * inverseSamples).toFloat()
                luminanceMap[index] = 0.2126 * red + 0.7152 * green + 0.0722 * blue
            }
        }
        val diffuseSeconds = (System.nanoTime() - diffuseStart) / 1e9

        val detailStart = System.nanoTime()
        val dustClumpCount = if (options.dustClumpsEnabled) {
            model.localSources?.drawDustClumps(image, projection, transmissionMap) ?: 0
        } else {
            0
        }
        var starCount = 0
        if (options.starsEnabled) {
            val layer = SkyStarLayer(model.parameters, model.parameters.seed xor 0x5DEECE66DL)
            starCount = layer.draw(
                image,
                projection,
                luminanceMap,
                transmissionMap,
                SkyStarLayer.scaledCount(model.parameters.starCount, width, height),
            )
        }
        var hiiCount = 0
        var globularCount = 0
        var galaxyStats = SkyGalaxyDrawStats(0, 0, 0.0)
        if (options.nebulaeEnabled) {
            model.localSources?.let { sources ->
                hiiCount = sources.drawHiiRegions(image, projection)
                globularCount = sources.drawGlobularClusters(image, projection)
            }
        }
        if (options.galaxiesEnabled) {
            galaxyStats = model.galaxyField.drawWithStats(image, projection)
        }
        image.applyBloom(options.bloomStrength, options.bloomThreshold)
        val detailSeconds = (System.nanoTime() - detailStart) / 1e9

        val buffer = image.toImageBuffer(model.parameters.exposure * options.exposure)
        return SkyRenderResult(
            buffer = buffer,
            starCount = starCount,
            dustClumpCount = dustClumpCount,
            hiiCount = hiiCount,
            globularCount = globularCount,
            galaxyCount = model.galaxyField.count(),
            galaxyStats = galaxyStats,
            diffuseSeconds = diffuseSeconds,
            detailSeconds = detailSeconds,
            totalSeconds = (System.nanoTime() - totalStart) / 1e9,
        )
    }
}

/**
 * 天球渲染的可调参数。
 *
 * 星点数 / 步数都是**美术优先**下的默认值：2048 宽一张约几十秒到两分钟，
 * 不是运行时预算。集成时的降级顺序见 `docs/decisions/ADR-0004-interior-galaxy-sky.md`。
 */
data class SkyRenderOptions(
    /** 每轴超采样数（`2` = 4 采样）。星点很小，最终图建议 ≥ 2。 */
    val supersample: Int = 2,
    /** 是否画可分辨星点。 */
    val starsEnabled: Boolean = true,
    /** 是否画近邻星系 / 团成员的贴片。 */
    val galaxiesEnabled: Boolean = true,
    /** 是否画 HII 区 / 球状星团（尘埃团块跟着这一项走单独开关）。 */
    val nebulaeEnabled: Boolean = true,
    /** 是否画太阳附近的尘埃团块（关掉可单独看解析暗带）。 */
    val dustClumpsEnabled: Boolean = true,
    /** 泛光强度；0 = 关闭。 */
    val bloomStrength: Double = 0.22,
    /** 泛光阈值（线性亮度）。 */
    val bloomThreshold: Double = 0.55,
    /** 额外曝光（乘在配方曝光上）。 */
    val exposure: Double = 1.0,
) {
    init {
        require(supersample in 1..4) { "supersample 必须在 1–4（现在是 $supersample）" }
        require(bloomStrength >= 0.0) { "bloomStrength 不能为负" }
        require(exposure >= 0.0) { "exposure 不能为负" }
    }
}

/** 一帧的渲染结果与统计。 */
data class SkyRenderResult(
    val buffer: ImageBuffer,
    /** 画出的星点数。 */
    val starCount: Int,
    /** 画出的局部尘埃团个数。 */
    val dustClumpCount: Int,
    /** 画出的 HII 区个数。 */
    val hiiCount: Int,
    /** 画出的球状星团个数。 */
    val globularCount: Int,
    /** 天球上的星系个数（近邻 / 暗星系 / 团成员）。 */
    val galaxyCount: Int,
    /** 星系层的绘制统计（贴片 / 光点 / 耗时）。 */
    val galaxyStats: SkyGalaxyDrawStats,
    /** 弥散光步进耗时（秒）。 */
    val diffuseSeconds: Double,
    /** 星点 / 星云 / 星系贴片耗时（秒）。 */
    val detailSeconds: Double,
    /** 总耗时（秒）。 */
    val totalSeconds: Double,
)

/** 便于日志与调试：把线性颜色压成 `#RRGGBB`。 */
fun LinearColor.toHex(): String {
    val (r, g, b) = toDisplaySrgb()
    return "#%02X%02X%02X".format(r, g, b)
}
