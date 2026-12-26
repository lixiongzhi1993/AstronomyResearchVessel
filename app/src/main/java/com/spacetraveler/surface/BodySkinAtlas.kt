package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.LimbScattering
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceRegime
import com.spacetraveler.skin.EarthDiscBake

/**
 * 一颗天体的**远景皮肤图集**：立方球六面横向拼接的 ARGB 像素。
 *
 * ## 它解决什么问题（P1 原型）
 *
 * T1 代理（4.3°/顶点）与 S 壳（5.6°/顶点）此前只能把底色**烘进顶点色**，
 * 于是"远处看到的天体"与"靠近后 T3 逐纹素的地面"是两条独立采样的路径，
 * 同一点的颜色可以差 4 个色阶（2026-12-11 同机位 A/B）。
 *
 * 图集把底色从**几何顶点**搬到**天体方向**：同一 `(x, y, z)` 方向，
 * 无论被 T1、S 还是 T3 采样，都取同一个函数值。顶点色只剩光照份额，
 * 远景与近景因此共享同一份"皮肤"。
 *
 * ## 为什么是"底色 + 云"，不含光照
 *
 * 光照随主星方向变化（T1/S 的 `sunDirection` 每帧可能不同，图集却按天体缓存），
 * 所以光照必须留在顶点色里。云的**位置**随天体种子固定、**明暗**随光照变化，
 * 因此云的颜色（未受光）进图集、受光在顶点色里乘 —— 与旧口径数学等价：
 * `shade(biome) × (1−a) + shade(cloud) × a = shade(biome × (1−a) + cloud × a)`。
 *
 * ## 通道
 *
 * 只有 RGB（反照率），alpha 恒为 255。**法线图是 P1b**：平台侧 `UnlitMaterial`
 * 只能吃一张基色贴图，法线要等 P2 的自定义着色器通道；本图集先只验证
 * "底色同源"这一条（判据见 `BodySkinAtlasBakeTest`）。
 *
 * @param faceSize 每面边长（纹素，不含护边）
 * @param pixels ARGB 像素，行优先；行宽 [width]，行数 [height]
 */
class BodySkinAtlas(
    val faceSize: Int,
    val pixels: IntArray,
) {

    /** 图集行宽（纹素）。 */
    val width: Int = CubeSphereAtlas.atlasWidth(faceSize)

    /** 图集行高（纹素）。 */
    val height: Int = CubeSphereAtlas.atlasHeight(faceSize)

    init {
        require(faceSize > 0) { "每面边长必须为正，收到 $faceSize" }
        require(pixels.size == width * height) {
            "像素数 ${pixels.size} 与尺寸 ${width}x$height 不符"
        }
    }

    /**
     * 取一个**面内**纹素的 ARGB（自动跳过护边）。
     *
     * @param face 面编号 0..5
     * @param column 面内列号 0 until faceSize
     * @param row 面内行号 0 until faceSize
     */
    fun argbAt(face: Int, column: Int, row: Int): Int {
        require(face in 0 until CubeSphereAtlas.FACE_COUNT) { "面编号必须在 0..5，收到 $face" }
        require(column in 0 until faceSize && row in 0 until faceSize) {
            "面内纹素必须在 0 until $faceSize，收到 ($column, $row)"
        }
        val x = face * (faceSize + 2 * CubeSphereAtlas.TEXEL_PADDING) +
            CubeSphereAtlas.TEXEL_PADDING + column
        val y = CubeSphereAtlas.TEXEL_PADDING + row
        return pixels[y * width + x]
    }

    /** 一行说明（建图日志用）。 */
    fun describe(): String =
        "天体远景图集 · 每面 $faceSize · 图集 ${width}x$height · 纹素角=" +
            "${"%.3f".format(Math.toDegrees(CubeSphereAtlas.texelAngleRad(faceSize)))}°"
}

/**
 * 一颗天体的**等距圆柱皮肤**（P1b）：给 `1.2°–60°` 圆面着色器的 `AlbedoImage` 用。
 *
 * @param width 图宽（纹素）
 * @param height 图高（纹素）
 * @param pixels ARGB 像素，行优先；**行 0 = 北纬 +90°**
 */
class BodySkinEquirect(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    /** 一行说明（建图日志用）。 */
    fun describe(): String =
        "天体远景等距圆柱 · ${width}x$height · 经度 ${"%.2f".format(360.0 / width)}°" +
            " · 纬度 ${"%.2f".format(180.0 / height)}°"
}

/**
 * 一条方向 → ARGB 的取色器（立方球图集与等距圆柱图**共用**）。
 *
 * 抽出来的唯一理由就是"同源"：两种投影必须是同一条函数，否则远看与近看不可能一致。
 * 内部复用 `cloudMix` 容器（131 072 个纹素各建对象是纯垃圾，与 T0 圆面烘焙同一条纪律）。
 */
private class SkinPainter(
    private val field: TerrainHeightField,
    private val albedo: RockyAlbedo,
    private val cloudSampler: CloudField.Sampler?,
    private val cloudColor: LinearRgb,
    private val footprintRad: Double,
) {
    private val cloudMix = FloatArray(3)
    private val biome = MutableLinearRgb()

    /** 一条方向（天体固定系单位向量）上的未受光底色。 */
    fun argbOf(direction: DoubleVec3): Int {
        SphereProxy.baseColorInto(field, direction, albedo, biome)
        var red = biome.red
        var green = biome.green
        var blue = biome.blue
        val sampler = cloudSampler
        if (sampler != null) {
            val density =
                sampler.proxyDensity(
                    direction.x,
                    direction.y,
                    direction.z,
                    footprintRad,
                    cloudCoverage,
                )
            if (density > 0.0) {
                val mix = (density * CloudField.LOW_RES_CLOUD_ALPHA).toFloat().coerceIn(0f, 1f)
                cloudMix[0] = red + (cloudColor.red - red) * mix
                cloudMix[1] = green + (cloudColor.green - green) * mix
                cloudMix[2] = blue + (cloudColor.blue - blue) * mix
                red = cloudMix[0]
                green = cloudMix[1]
                blue = cloudMix[2]
            }
        }
        val r = EarthDiscBake.srgbByteOf(red)
        val g = EarthDiscBake.srgbByteOf(green)
        val b = EarthDiscBake.srgbByteOf(blue)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** 云量（%），来自与顶点色 / T3 同一条外观来源。 */
    private val cloudCoverage = albedo.appearance.cloudCoverage

    companion object {
        /**
         * 按天体建取色器。
         *
         * @param footprintRad 本图一纹素对应的角（弧度）：云密度按足迹积分，
         *   所以立方球（0.35°）与等距圆柱（0.70°）会得到略有差别的云形状 —— 这是**预期的**：
         *   同一分辨率上限下，两种投影的纹素角本来就不同，强行一致只会让其中一种糊掉。
         */
        fun of(field: TerrainHeightField, body: BodyScale, footprintRad: Double, includeClouds: Boolean = true): SkinPainter {
            val appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body)
            val hasCloud = includeClouds && appearance.cloudCoverage > 0.001 && body.hasAtmosphere
            return SkinPainter(
                field = field,
                albedo = RockyAlbedo(body, appearance),
                cloudSampler = if (hasCloud) CloudField.Sampler(body.seed, CloudDeck.of(AtmosphereProfile.of(body))) else null,
                cloudColor = SphereProxy.cloudColorFor(body),
                footprintRad = footprintRad,
            )
        }
    }
}

/**
 * 把**一颗天体**的远景底色烘成 [BodySkinAtlas]（纯函数，JVM 可测）。
 *
 * ## 采样口径
 *
 * 与 T1 代理同一条 `SphereProxy.baseColorAt`（大陆层带限高度 → `SurfaceColorizer` 色带），
 * 与 T2 的逐纹素底色同源（见 `BandPaletteHomologyTest`）。云沿用
 * `CloudField.Sampler.proxyDensity` + `LOW_RES_CLOUD_ALPHA`，只是把足迹从
 * "顶点间距 4.3°"换成"纹素角 0.35°"——云因此从"三角形插值的团块"变成一张图，
 * 这正是 P1 想要的：远看也能看到云系形状，而不是几个顶点插值出的多边形。
 *
 * ## 为什么云色不进 `shade`
 *
 * 图集存的是**未受光**颜色。`SurfaceColorizer.shade` 对同一法线是线性的
 * （`biome × lightFactor`，代理路径的 `viewDistanceM = 0` ⇒ 雾项为 0），
 * 所以先合成再乘光照，与旧实现"先分别受光再按 alpha 混合"逐值等价。
 * 这条等价性锁在 `BodySkinAtlasBakeTest`（同方向、同太阳、含云与不含云两种）。
 *
 * ## 面边界
 *
 * 每面多烘一圈护边（见 [CubeSphereAtlas]），所以列/行从 `-1` 到 `faceSize`。
 * 护边方向由 `faceDirection` 在面外继续延伸给出，与本面内容连续。
 */
object BodySkinAtlasBake {

    /**
     * 默认每面边长（纹素）。
     *
     * 256 ⇒ 单面 0.35°，地球尺度约 39 km/纹素。选它的理由：
     * T1 代理顶点 4.3°、S 壳 5.6°，图集比两者都细 12–16 倍，
     * 于是"顶点色退化成的光照份额"能把形状完整留在纹理里；
     * 再细（512）只会让 `TextureResource.create` 与内存翻四倍，而 60° 张角下
     * 屏幕上一纹素已小于 1 px。
     */
    const val DEFAULT_FACE_SIZE = 256

    /**
     * 烘焙一颗天体的图集。
     *
     * @param field 高度场（提供大陆层带限高度）
     * @param body 天体尺度（种子 / 大气 / 气候决定色板与云）
     * @param faceSize 每面边长（纹素）；默认 [DEFAULT_FACE_SIZE]
     * @return 可直接上传的图集（ARGB，行优先）
     */
    fun bake(
        field: TerrainHeightField,
        body: BodyScale,
        faceSize: Int = DEFAULT_FACE_SIZE,
        rowCheckpoint: (() -> Unit)? = null,
    ): BodySkinAtlas {
        require(faceSize > 0) { "每面边长必须为正，收到 $faceSize" }
        val painter = SkinPainter.of(field, body, CubeSphereAtlas.texelAngleRad(faceSize))
        val width = CubeSphereAtlas.atlasWidth(faceSize)
        val height = CubeSphereAtlas.atlasHeight(faceSize)
        val pixels = IntArray(width * height)
        val faceWidth = faceSize + 2 * CubeSphereAtlas.TEXEL_PADDING
        for (face in 0 until CubeSphereAtlas.FACE_COUNT) {
            val xOffset = face * faceWidth + CubeSphereAtlas.TEXEL_PADDING
            for (row in -CubeSphereAtlas.TEXEL_PADDING until faceSize + CubeSphereAtlas.TEXEL_PADDING) {
                if ((row and 7) == 0) rowCheckpoint?.invoke()
                val y = CubeSphereAtlas.TEXEL_PADDING + row
                for (column in -CubeSphereAtlas.TEXEL_PADDING until faceSize + CubeSphereAtlas.TEXEL_PADDING) {
                    val direction = CubeSphereAtlas.directionOfTexel(face, column, row, faceSize)
                    val x = xOffset + column
                    pixels[y * width + x] = painter.argbOf(direction)
                }
            }
        }
        return BodySkinAtlas(faceSize = faceSize, pixels = pixels)
    }

    /**
     * 烘焙同一份皮肤的**等距圆柱**版（P1b：给 `1.2°–60°` 圆面着色器当 `AlbedoImage`）。
     *
     * 为什么不能直接拿立方球图集给圆面用：圆面的 `AlbedoImage` 按 `DemUv` 采样，
     * 那是等距圆柱（`u = 经度/2π + 0.5`、`v = 纬度/π + 0.5`）。
     * 同一颗天体的两种投影必须是**同一条取色函数**，否则"远景像不像近景"无从判断。
     *
     * @param field 高度场（与代理 / S 壳同一份）
     * @param body 天体尺度
     * @param width 图宽（纹素）；默认 [DEFAULT_EQUIRECT_WIDTH]
     * @param height 图高（纹素）；默认 [DEFAULT_EQUIRECT_HEIGHT]
     * @return 等距圆柱皮肤（行优先，**行 0 = 北纬 90°**，与 `assets/earth/albedo_*` 同序）
     */
    fun bakeEquirect(
        field: TerrainHeightField,
        body: BodyScale,
        width: Int = DEFAULT_EQUIRECT_WIDTH,
        height: Int = DEFAULT_EQUIRECT_HEIGHT,
        rowCheckpoint: (() -> Unit)? = null,
    ): BodySkinEquirect {
        require(width > 1 && height > 1) { "等距圆柱尺寸必须大于 1，收到 ${width}x$height" }
        // 每个纹素覆盖的角 = 纬度方向的纹素角（等距圆柱里经度方向更密，取较大的那个更保守）
        val footprintRad = Math.PI / height
        // 圆面着色器独立计算云层；底色不要再烘入低分辨率的静态云。
        // v2 直接复用离线全球图的方向、调色和形态，实时只截断高频细节。
        val sampler = body.surface?.let {
            val kind = when {
                it.style.regime != SurfaceRegime.GIANT -> PlanetSurfaceKind.ROCKY
                body.scattering == LimbScattering.METHANE -> PlanetSurfaceKind.ICE_GIANT
                else -> PlanetSurfaceKind.GAS_GIANT
            }
            PlanetTextureSampler(body, kind, hd = false)
        }
        val painter = if (sampler == null) SkinPainter.of(field, body, footprintRad, includeClouds = false) else null
        val pixels = IntArray(width * height)
        for (row in 0 until height) {
            if ((row and 7) == 0) rowCheckpoint?.invoke()
            for (column in 0 until width) {
                val direction = directionOfEquirectTexel(column, row, width, height, useDemUv = body.surface != null)
                pixels[row * width + column] = if (sampler != null) {
                    (0xff shl 24) or sampler.rgb(direction.x, direction.y, direction.z, 1.0)
                } else requireNotNull(painter).argbOf(direction)
            }
        }
        return BodySkinEquirect(width = width, height = height, pixels = pixels)
    }

    /**
     * 等距圆柱图某一纹素中心的方向（天体固定系单位向量）。
     *
     * 约定（与圆面 `DemUv` 一致）：`u = 经度/2π + 0.5`（列 0 起于 −180°）、
     * `v = 纬度/π + 0.5`，**行 0 = 北纬 90°**。
     * @param useDemUv v2 对齐高清图原点 +Z、正东 +X，旧记录保留原点 +X、正东 +Z。
     * 抽成公开函数是为了让测试能独立锁"行 0 确实在北半球"，而不是用烘焙里同一段公式自证。
     *
     * @param column 列号（0 until width）
     * @param row 行号（0 until height）
     */
    fun directionOfEquirectTexel(
        column: Int,
        row: Int,
        width: Int,
        height: Int,
        useDemUv: Boolean = false,
    ): DoubleVec3 {
        val latitudeRad = Math.PI / 2 - (row + 0.5) * Math.PI / height
        val cosLat = Math.cos(latitudeRad)
        val sinLat = Math.sin(latitudeRad)
        val longitudeRad = (column + 0.5) * 2 * Math.PI / width - Math.PI
        val meridian = cosLat * Math.cos(longitudeRad)
        val east = cosLat * Math.sin(longitudeRad)
        return if (useDemUv) DoubleVec3(east, sinLat, meridian) else DoubleVec3(meridian, sinLat, east)
    }

    /** 等距圆柱皮肤的默认宽（纹素）：512 ⇒ 经度 0.70°、纬度 0.70°，与立方球 0.35° 同量级。 */
    const val DEFAULT_EQUIRECT_WIDTH = 512

    /** 等距圆柱皮肤的默认高（纹素）。 */
    const val DEFAULT_EQUIRECT_HEIGHT = 256

    /**
     * 同一点"旧口径（先受光再混云）"与"新口径（先混云再受光）"的差值，供单测断言。
     *
     * ## 为什么会有一点点差（不是 0）
     *
     * `SurfaceColorizer.shade` 会把每个通道**钳到 1**。旧实现先分别钳 `biome × L` 与
     * `cloud × L` 再按 alpha 混合；新实现先混合再乘光照份额（`min(L, 1)`）。
     * 两者只在 `L > 1`（过曝）且底色较暗时不同，差的上界 ≈ `1 − 底色`，
     * 落在"已经接近白"的区域；`L ≤ 1` 时两条路径逐值相等。
     *
     * 这个差**不是缺陷**：T3 片元路径同样是"先乘再钳"，新口径与它更一致；
     * 旧口径的分别钳位才是顶点色时代的实现偶然。
     *
     * @return 三个通道的最大绝对差（0 = 数学等价；过曝时 ≤ 0.12）
     */
    fun verifyShadeCommutation(
        field: TerrainHeightField,
        body: BodyScale,
        direction: DoubleVec3,
        sunDirection: DoubleVec3,
    ): Float {
        val appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body)
        val cloudSampler = CloudField.Sampler(body.seed, CloudDeck.of(AtmosphereProfile.of(body)))
        val cloudColor = SphereProxy.cloudColorFor(body)
        val footprintRad = CubeSphereAtlas.texelAngleRad(DEFAULT_FACE_SIZE)
        val old =
            SphereProxy.vertexColorAt(
                field = field,
                body = body,
                sunDirection = sunDirection,
                direction = direction,
                cloudSampler = cloudSampler,
                cloudFootprintRad = footprintRad,
            )
        val biome = SphereProxy.baseColorAt(field, body, direction)
        val density = cloudSampler.proxyDensity(direction.x, direction.y, direction.z, footprintRad, appearance.cloudCoverage)
        val mix = (density * CloudField.LOW_RES_CLOUD_ALPHA).toFloat().coerceIn(0f, 1f)
        val unlit = LinearRgb(
            biome.red + (cloudColor.red - biome.red) * mix,
            biome.green + (cloudColor.green - biome.green) * mix,
            biome.blue + (cloudColor.blue - biome.blue) * mix,
        )
        val shaded = SphereProxy.shadeOnlyAt(body, sunDirection, direction)
        val composed = LinearRgb(unlit.red * shaded.red, unlit.green * shaded.green, unlit.blue * shaded.blue)
        return maxOf(
            kotlin.math.abs(old.red - composed.red),
            kotlin.math.abs(old.green - composed.green),
            kotlin.math.abs(old.blue - composed.blue),
        )
    }
}
