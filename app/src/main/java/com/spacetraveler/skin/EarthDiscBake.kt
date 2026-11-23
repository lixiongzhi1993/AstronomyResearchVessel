package com.spacetraveler.skin

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.PhaseBasis
import kotlin.math.sqrt

/**
 * **窗外圆面（T0）的道地地球反照率**：把 [`EarthSkin`] 按正交投影烘到一个圆面上。
 *
 * ## 为什么需要它（`ADR-0023` §4.3 A「T0 按皮肤烘焙」）
 *
 * T0 圆面贴图原来是一张**纯径向渐变**：中心亮、边缘暗，**没有任何地貌**。
 * 所以 12° 以内的地球是一颗灰白色的球，跨过 12° 换成球面代理（T1，读真实反照率）的
 * 那一瞬间就会"换一颗星球"—— 正是负责人反馈的「外部视角太差 / 与地表毫无关联」。
 *
 * 本类是那条链上的**纯函数**部分：给定圆面上的一个归一化位置，返回该处应当是什么颜色。
 * 栅格化（android `Bitmap`）与 alpha 覆盖度在 `universe/BodyImpostorTexture` 里，
 * 于是这里能在 JVM 单测里直接断言"圆面左边是陆地色、右边是海洋色"。
 *
 * ## 投影与朝向（改之前先读，BUG-0149 就是这一节错掉的结果）
 *
 * 圆面按**正交投影**画可见半球，半球中心由 [PhaseBasis.outward] 给出 ——
 * 也就是"天体固定系里正对观察者的那个方向"。圆面右 = [PhaseBasis.east]（贴图 +u），
 * 圆面上 = [PhaseBasis.north]（贴图顶行）。
 *
 * ### 旧实现为什么错（2026-11-20，BUG-0149）
 *
 * 旧签名 `surfaceLinearAt(east, north, skin)` **没有观察者入参**：圆面中心恒等于
 * 天体固定系的 `+Z`（0°E / 0°N，非洲）。于是无论飞船绕到地球哪一侧，T0 圆面都画
 * 非洲那半球，而 T1 球面代理按真实方向取色 —— 12° 跨带溶解时观感是"大洲挪了位置"。
 *
 * 现在只认 [PhaseBasis]：烘焙与四边形朝向**都**从 `phaseBasisOf(观察者方向)` 取，
 * 少一个入参就少一个自由度。三参重载 [surfaceLinearAt] 走的是
 * [PhaseBasis.DEFAULT_VIEW]（`+Z`），只为单测与退化路径保留。
 *
 * ### 贴图 uv 的对应关系
 *
 * `EarthSkin.uvOf` 的约定是极轴 `+Y`、本初子午线 `+Z`、`atan2(x, z)` 为经度。
 * 当 `outward = +Z` 时 `east = +X`、`north = +Y`，于是圆面中心落在 u = 0.5 那一列，
 * 画出来就是非洲 / 欧洲 —— 与旧的固定观感逐像素相同（A/B 对比的唯一变量不变）。
 *
 * ## 采样密度
 *
 * 固定足迹 [FOOTPRINT_M]（80 km）：`EarthSkin` 会据此选 mip 级（约 512 px 一级，
 * 0.7°/纹素），约等于圆面直径 256 px 时的每像素尺度。取更细会在圆面缩小时出现花斑
 * （`EarthSkin.levelForFootprintRad` 的注释里记过这个坑）。
 */
object EarthDiscBake {

    /**
     * 烘焙时假定的采样足迹（米）：**80 km**。
     *
     * 为什么是它（`ADR-0023` §4.2 表）：12° 角径的地球在 2K 舷窗上圆面约 550 像素宽，
     * 直径 12 742 km / 550 ≈ 23 km/像素；取 3.5 倍余量后圆面缩小到 150 像素仍不闪。
     * 太小（< 30 km）会让 `EarthSkin` 选取最细 mip，缩小时闪烁；太大（> 200 km）大洲轮廓会糊掉。
     */
    const val FOOTPRINT_M: Double = 80_000.0

    /** 地球平均半径（米）：只用于把 [FOOTPRINT_M] 换成弧度。 */
    private const val EARTH_MEAN_RADIUS_M: Double = 6_371_000.0

    /** 足迹（弧度）＝ 80 km / 6 371 km ≈ 0.01256 rad。 */
    val FOOTPRINT_RAD: Double = FOOTPRINT_M / EARTH_MEAN_RADIUS_M

    /**
     * 圆面边缘的大气色（**线性**）。
     *
     * `(0.16, 0.34, 0.78)`：比海水的深蓝更亮更青一点，读作"大气层散射"而不是"深洋"。
     * 线性值，栅格化时再转 sRGB。
     */
    val ATMOSPHERE_LINEAR: LinearRgb = LinearRgb(0.16f, 0.34f, 0.78f)

    /**
     * 临边昏暗幅度：圆面边缘的亮度降到 `1 − 0.22 = 0.78`。
     *
     * 比通用圆面贴图的 0.30 小：真实地球的大气散射会**补亮**临边，纯几何的 0.70
     * 叠上去会让边缘看起来发黑。0.22 是"看得出是球面、又不吃掉边缘大洲"的折中。
     */
    private const val LIMB_DARKENING = 0.22

    /** 开始混大气色的归一化半径（占圆面半径的比例）：最后 6%。 */
    private const val RIM_BLEND_START = 0.94

    /** 圆面边缘最多混入多少大气色：0.55 ⇒ 边缘是"蓝边"但仍看得见轮廓。 */
    private const val RIM_BLEND_MAX = 0.55f

    /**
     * 圆面内一点的颜色（**线性**反照率），以 [PhaseBasis.DEFAULT_VIEW] 为半球中心。
     *
     * 只为单测与"没有观察者信息"的退化路径保留；生产路径必须用带 [basis] 的重载，
     * 否则又回到"圆面永远画非洲"（BUG-0149）。
     *
     * @param east 圆面横向偏移（占圆面半径的比例，`+` = 东）
     * @param north 圆面纵向偏移（占圆面半径的比例，`+` = 北）
     * @param skin 真实地球皮肤（反照率 + 高程）
     * @return 线性色；`|(east, north)| ≥ 1`（圆面之外）返回 [ATMOSPHERE_LINEAR]
     */
    fun surfaceLinearAt(east: Double, north: Double, skin: EarthSkin): LinearRgb =
        surfaceLinearAt(east, north, PhaseBasis.DEFAULT_VIEW, skin)

    /**
     * 圆面内一点的颜色（**线性**反照率），半球中心与两个切向轴由 [basis] 给出。
     *
     * @param east 圆面横向偏移（占圆面半径的比例，`+` = [PhaseBasis.east] 方向）
     * @param north 圆面纵向偏移（占圆面半径的比例，`+` = [PhaseBasis.north] 方向）
     * @param basis 观察基（**必须**由 `phaseBasisOf(观察者方向)` 构造，与 T1 同源）
     * @param skin 真实地球皮肤（反照率 + 高程）
     * @return 线性色；`|(east, north)| ≥ 1`（圆面之外）返回 [ATMOSPHERE_LINEAR]
     */
    fun surfaceLinearAt(east: Double, north: Double, basis: PhaseBasis, skin: EarthSkin): LinearRgb {
        val out = MutableLinearRgb()
        surfaceLinearInto(east, north, basis, skin, out)
        return LinearRgb(out.red, out.green, out.blue)
    }

    /**
     * [surfaceLinearAt] 的**零分配**版本：把一个圆面坐标的颜色写进 [out]。
     *
     * 为什么需要它：T0 圆面每次重烘要算 256 × 256 = 65 536 个纹素，一次烘焙里
     * 建 6.5 万个 `LinearRgb` 是纯垃圾（BUG-0149 方案 A 的实测主耗时就在填充）。
     *
     * 与 [surfaceLinearAt] 逐位相同：反照率走 `EarthSkin.albedoLinearInto`（同一个
     * mip 选择 + 同一个双线性 + 同一张 sRGB→线性查表），**不再算高程** ——
     * 圆面只用得到颜色，高程那一趟双线性纯属浪费。
     *
     * @param east 圆面横向偏移（占圆面半径的比例）
     * @param north 圆面纵向偏移（占圆面半径的比例）
     * @param basis 观察基（见 [surfaceLinearAt]）
     * @param skin 真实地球皮肤
     * @param out 输出（线性反照率 + 临边昏暗 + 边缘大气色）
     */
    fun surfaceLinearInto(
        east: Double,
        north: Double,
        basis: PhaseBasis,
        skin: EarthSkin,
        out: MutableLinearRgb,
    ) {
        val qSquared = east * east + north * north
        if (qSquared >= 1.0) {
            out.set(ATMOSPHERE_LINEAR.red, ATMOSPHERE_LINEAR.green, ATMOSPHERE_LINEAR.blue)
            return
        }
        // 可见半球的球面法线：朝观察者的分量由正交投影反推，所以 e² + n² + v² = 1
        val towardViewer = sqrt(1.0 - qSquared)
        val direction = basis.directionAt(east, north, towardViewer)
        skin.albedoLinearInto(direction.x, direction.y, direction.z, FOOTPRINT_RAD, out)
        val limb = (1.0 - LIMB_DARKENING * qSquared).toFloat()
        var red = out.red * limb
        var green = out.green * limb
        var blue = out.blue * limb
        // 边缘混大气蓝：只在最后一圈发生，避免整颗星球发蓝（那会读成"气巨"）
        if (qSquared > RIM_BLEND_START * RIM_BLEND_START) {
            val q = sqrt(qSquared)
            val t = ((q - RIM_BLEND_START) / (1.0 - RIM_BLEND_START)).coerceIn(0.0, 1.0).toFloat()
            // smoothstep：线性斜坡在圆面边缘会留下一条"发光细环"（Mach band）
            val weight = t * t * (3f - 2f * t) * RIM_BLEND_MAX
            red += (ATMOSPHERE_LINEAR.red - red) * weight
            green += (ATMOSPHERE_LINEAR.green - green) * weight
            blue += (ATMOSPHERE_LINEAR.blue - blue) * weight
        }
        out.set(red, green, blue)
    }

    /**
     * 线性分量 → sRGB 字节（IEC 61966-2-1）。
     *
     * 为什么必须转：`UnlitMaterial` 的贴图按 sRGB 采样（硬件解码回线性），
     * 而 `EarthSkin` 给的是线性反照率。直接写 `linear × 255` 会让整颗星球**发暗**
     * （线性 0.25 写进 sRGB 会读回线性 0.05，暗 5 倍）——
     * 这是"真实数据接上了但颜色明显不对"时最先要排除的一条。
     *
     * @param linear 线性分量（`[0, 1]`，超界会被夹住）
     * @return `0..255`
     */
    fun srgbByteOf(linear: Float): Int {
        val v = linear.coerceIn(0f, 1f).toDouble()
        val encoded = if (v <= 0.0031308) v * 12.92 else 1.055 * Math.pow(v, 1.0 / 2.4) - 0.055
        return (encoded * 255.0 + 0.5).toInt().coerceIn(0, 255)
    }
}
