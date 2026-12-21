package com.spacetraveler.musicbox.body

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.color.MutableLinearColor
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.celestial.shading.PlanetSurfaceShader
import com.spacetraveler.celestial.shading.SurfaceScratch
import com.spacetraveler.math.DoubleVec3
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 把一颗天体的外观配方**烘焙成像素**（纯函数，JVM 可测）。
 *
 * ## 两支产物，两种口径
 *
 * | 产物 | 投影 | 光照 | 为什么 |
 * | --- | --- | --- | --- |
 * | [bakeAlbedo] | 等距柱状（equirectangular） | **无**（纯反照率） | 贴到会自转的球上。若把太阳方向烘进贴图，用无光照材质渲染时晨昏线会跟着表面一起转 —— 画面状态是错的 |
 * | [bakeIcon] | 正交圆面 | Lambert 主光 + 大气边缘 | 静止 2D 图，承担"在列表 / 文件管理器里认出是哪颗天体" |
 *
 * 有全球图时直接缩小原图。只有程序天体需要在后台逐纹素调用
 * [PlanetSurfaceShader.sampleInto]，同时输出颜色与高度。静态图标可直接投影已保存的颜色。
 */
object BodyBake {

    /** 等距柱状贴图的默认宽度（像素）；2048 起在模拟器上会明显拖长烘焙。 */
    const val DEFAULT_ALBEDO_WIDTH: Int = 1024

    /** 等距柱状贴图高度 = 宽度 / 2（球面面积均匀的必要条件）。 */
    const val DEFAULT_ALBEDO_HEIGHT: Int = 512

    /** 图标默认边长（像素）：列表行图标显示 56 dp，512 已有 9 倍余量。 */
    const val DEFAULT_ICON_SIZE: Int = 512

    /**
     * 烘焙等距柱状**纯反照率**贴图。
     *
     * 行序约定：**第 0 行是北极**（与 `MusicBoxMeshFactory` 的 UV 约定一致）。
     * 列序：第 0 列是经度 −180°，向右经度增加。
     *
     * @param appearance 外观配方
     * @param width 贴图宽（像素），会被强制为偶数（否则赤道落在两行之间，纬度对称性破掉）
     * @param height 贴图高（像素），默认 `width / 2`
     * @param relief 需要高度时传入等长数组，接收与颜色同一采样点的相对高度
     * @return ARGB_8888 像素，行优先；alpha 恒为 255
     */
    fun bakeAlbedo(
        appearance: PlanetAppearance,
        width: Int = DEFAULT_ALBEDO_WIDTH,
        height: Int = width / 2,
        relief: IntArray? = null,
    ): IntArray {
        require(width >= 8 && height >= 4) { "贴图尺寸过小：${width}×$height" }
        require(relief == null || relief.size == width * height)
        val noise = ValueNoise3(appearance.seed)
        val scratch = SurfaceScratch()
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            // 行心纬度：+90°（北极）→ −90°（南极）
            val latitude = PI / 2.0 - (y + 0.5) / height * PI
            val cosLatitude = cos(latitude)
            val sinLatitude = sin(latitude)
            for (x in 0 until width) {
                // 列心经度：−180° → +180°
                val longitude = (x + 0.5) / width * 2.0 * PI - PI
                val nx = cosLatitude * cos(longitude)
                val ny = sinLatitude
                val nz = cosLatitude * sin(longitude)
                PlanetSurfaceShader.sampleInto(appearance, noise, nx, ny, nz, 1.0, scratch)
                pixels[y * width + x] = packStored(scratch.color)
                if (relief != null) relief[y * width + x] = (scratch.relief * 4096).toInt()
            }
        }
        return pixels
    }

    /**
     * 烘焙图标：正交投影的圆面 + Lambert 主光 + 淡大气边缘。
     *
     * 圆外的像素 alpha = 0（列表与文件管理器按透明处理），圆周留 1 像素抗锯齿过渡带。
     *
     * @param appearance 外观配方
     * @param size 边长（像素）
     * @param sunDirection 光源方向（**指向光源**，世界 / 图标空间同一朝向即可）
     * @param albedo 已保存的等距柱状颜色图，缺省时使用程序配方
     * @param width 颜色图宽（高为宽的一半）
     * @return ARGB_8888 像素（圆外透明）
     */
    fun bakeIcon(
        appearance: PlanetAppearance,
        size: Int = DEFAULT_ICON_SIZE,
        sunDirection: DoubleVec3 = DEFAULT_ICON_SUN,
        albedo: IntArray? = null,
        width: Int = DEFAULT_ALBEDO_WIDTH,
        emissive: Boolean = false,
    ): IntArray {
        require(size >= 16) { "图标尺寸过小：$size" }
        require(albedo == null || (width >= 2 && width % 2 == 0 && albedo.size == width * (width / 2)))
        val noise = ValueNoise3(appearance.seed)
        val scratch = SurfaceScratch()
        val pixels = IntArray(size * size)
        val center = (size - 1) * 0.5
        val light = sunDirection.normalizedOrZero()
        val atmosphere = appearance.atmosphere
        for (y in 0 until size) {
            // 屏幕坐标：+1 = 圆面上缘（北），故 north = −quadY
            val quadY = (y - center) / center
            for (x in 0 until size) {
                val quadX = (x - center) / center
                val squared = quadX * quadX + quadY * quadY
                if (squared > 1.0 + EDGE_SOFTNESS) {
                    pixels[y * size + x] = 0
                    continue
                }
                val east = quadX
                val north = -quadY
                // 正交投影：可见半球朝观察者的一侧（+Z）
                val nz = sqrt((1.0 - squared.coerceAtMost(1.0)).coerceAtLeast(0.0))
                val length = sqrt(squared + nz * nz).coerceAtLeast(1e-9)
                val nx = east / length
                val ny = north / length
                val nzc = nz / length
                if (albedo == null) {
                    PlanetSurfaceShader.sampleInto(appearance, noise, nx, ny, nzc, 1.0, scratch)
                } else {
                    // 与位移球相同，朝向 +Z 为零经度。封面和列表都取收藏时保存的像素。
                    val col = ((0.5 + atan2(nx, nzc) / (2 * PI)) * width).toInt()
                    val row = ((0.5 - asin(ny.coerceIn(-1.0, 1.0)) / PI) * (width / 2)).toInt()
                        .coerceIn(0, width / 2 - 1)
                    val rgb = albedo[row * width + col]
                    if (emissive) {
                        val gain = 0.5 + 0.5 * nzc
                        fun channel(shift: Int) = (((rgb ushr shift) and 255) * gain).toInt() shl shift
                        pixels[y * size + x] = (255 shl 24) or channel(16) or channel(8) or channel(0)
                        continue
                    }
                    scratch.color.set(
                        LinearColor.storedChannelToLinear(rgb ushr 16),
                        LinearColor.storedChannelToLinear(rgb ushr 8),
                        LinearColor.storedChannelToLinear(rgb),
                    )
                }
                val lambert = (nx * light.x + ny * light.y + nzc * light.z).coerceIn(0.0, 1.0)
                // 环境光 0.10，主光上限 1.15：让暗面不黑洞、亮面不过曝（图标要"认得出"）
                val shade = AMBIENT + lambert * DIRECT
                val rim = rimFactor(nx, ny, nzc, light) * atmosphere.strength
                val color =
                    LinearColor(
                        scratch.color.r * shade + atmosphere.color.r * rim,
                        scratch.color.g * shade + atmosphere.color.g * rim,
                        scratch.color.b * shade + atmosphere.color.b * rim,
                    )
                val alpha = ((1.0 - (squared - 1.0).coerceAtLeast(0.0) / EDGE_SOFTNESS) * 255.0).toInt()
                val packed = LinearColor.packDisplaySrgb(color.r, color.g, color.b)
                pixels[y * size + x] = (alpha.coerceIn(0, 255) shl 24) or (packed and 0x00FFFFFF)
            }
        }
        return pixels
    }

    /**
     * 球面方向 → 等距柱状贴图坐标（**像素中心**口径）。
     *
     * 只给测试与调试读数用：它保证 `bakeAlbedo` 的坐标换算与"顶点采样"是同一个映射，
     * 而不是各写一份。
     *
     * @param direction 单位方向（天体本地坐标，+Y 为北极）
     * @param width 贴图宽
     * @param height 贴图高
     * @return `Pair(x, y)` 像素下标（浮点，便于断言"落在这个纹素里"）
     */
    fun directionToTexel(direction: DoubleVec3, width: Int, height: Int): Pair<Double, Double> {
        val length = sqrt(direction.x * direction.x + direction.y * direction.y + direction.z * direction.z)
        val nx = if (length > 1e-9) direction.x / length else 0.0
        val ny = if (length > 1e-9) direction.y / length else 1.0
        val nz = if (length > 1e-9) direction.z / length else 0.0
        val latitude = asin(ny.coerceIn(-1.0, 1.0))
        val longitude = atan2(nz, nx)
        val x = (longitude + PI) / (2.0 * PI) * width
        val y = (PI / 2.0 - latitude) / PI * height
        return x to y
    }

    private fun rimFactor(nx: Double, ny: Double, nz: Double, light: DoubleVec3): Double {
        // 边缘 = 法向几乎垂直于视线（nz → 0）且朝向光源的一半
        val facingLight = (nx * light.x + ny * light.y + nz * light.z).coerceIn(0.0, 1.0)
        val edge = 1.0 - nz.coerceIn(0.0, 1.0)
        return edge * edge * facingLight
    }

    /** 反照率贴图统一走"gamma 编码、不做 ACES"：它后面还要被无光照材质直接显示。 */
    private fun packStored(color: MutableLinearColor): Int {
        val (red, green, blue) = LinearColor(color.r, color.g, color.b).toStoredSrgb()
        return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
    }

    /** 图标默认主光方向：右上偏前（`+X` 右、`+Y` 上、`+Z` 朝观察者）。 */
    val DEFAULT_ICON_SUN: DoubleVec3 = DoubleVec3(0.55, 0.38, 0.74)

    /** 环境光占比（图标）：太低会让暗面完全看不见形体。 */
    private const val AMBIENT: Double = 0.10

    /** 主光占比（图标）：0.90 时最亮处 ≈ 1.0，与反照率上限对齐，不截断。 */
    private const val DIRECT: Double = 0.90

    /**
     * 圆面边缘的软过渡宽度（以半径为 1 的归一化坐标计）。
     *
     * 0.02 在 512 px 图标上约 5 px 过渡带，肉眼看不到锯齿，也不会让圆面明显变小。
     */
    private const val EDGE_SOFTNESS: Double = 0.02
}

/**
 * 把方向归一化；长度过小时返回 `(0,0,1)`（朝观察者）。
 *
 * 单独写在这里而不是用 `DoubleVec3.normalized()`：那个函数在零向量时的行为
 * 是实现细节，而图标的主光方向**必须**有确定兜底，否则整张图会全黑。
 */
internal fun DoubleVec3.normalizedOrZero(): DoubleVec3 {
    val length = sqrt(x * x + y * y + z * z)
    return if (length > 1e-9) DoubleVec3(x / length, y / length, z / length) else DoubleVec3(0.0, 0.0, 1.0)
}

/**
 * 球面纬度（弧度）→ 极角（弧度，从北极算起）。
 *
 * 供铃铛与 HUD 带共用：两边都用"距赤道的弧长"来定带位置，换算只用这一个函数，
 * 避免一处写 `90° − lat`、另一处写 `π/2 − lat` 而差一个符号。
 */
internal fun polarAngleOfLatitude(latitudeRadians: Double): Double = PI / 2.0 - latitudeRadians

/**
 * 极角（从北极算起）→ 纬度（弧度）。
 *
 * [polarAngleOfLatitude] 的逆。
 */
internal fun latitudeOfPolarAngle(polarRadians: Double): Double = PI / 2.0 - polarRadians

/**
 * 弧长 → 极角差（弧度）。`arc / radius`。
 *
 * 只在 `arc << radius` 时近似为平面距离；本项目 0.02 m 弧长对应 0.10 m 半径（11.5°），
 * 仍在可用范围（误差 < 0.2%），但**必须用弧长公式而不是平面弦长**，否则 9 cm 那条带会偏 1°。
 */
internal fun polarDeltaOfArc(arcMeters: Double, radiusMeters: Double): Double =
    (arcMeters / radiusMeters).coerceIn(0.0, PI)

/** 角度转弧度（避免各处写 `* PI / 180`）。 */
internal fun degreesToRadians(degrees: Double): Double = degrees * PI / 180.0

/** 弧度转角度。 */
internal fun radiansToDegrees(radians: Double): Double = radians * 180.0 / PI

/** 反余弦的安全版本（浮点误差可能让自变量略超 1）。 */
internal fun safeAcos(value: Double): Double = acos(value.coerceIn(-1.0, 1.0))

/** 正切的安全版本（`±90°` 处会溢出，用于经纬度换算时要挡住）。 */
internal fun safeTan(value: Double): Double = tan(value.coerceIn(-(PI / 2.0) + 1e-6, PI / 2.0 - 1e-6))
