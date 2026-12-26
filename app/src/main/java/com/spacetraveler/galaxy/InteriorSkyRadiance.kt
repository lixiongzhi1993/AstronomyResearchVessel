package com.spacetraveler.galaxy

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 一条内部天图视线：积分光 + 未分辨星光底光，已经过"中心 = 锚点"标定。
 *
 * @param radiance 该视线的**总**面亮度（任意单位，标定后 `radiance / centerRadiance`
 *   就是相对中心的亮度比）
 * @param red 归一后的红分量（0–1，三通道最大值 = 1）
 * @param green 归一后的绿分量
 * @param blue 归一后的蓝分量
 * @param extinctionAv 该视线的总消光 `A_V`（星等），由透射率换算
 */
data class InteriorSkyRadianceSample(
    val radiance: Double,
    val red: Double,
    val green: Double,
    val blue: Double,
    val extinctionAv: Double,
)

/**
 * 星系内部的**可出图**天图：积分器（形状） + 未分辨星光底光（标定）。
 *
 * ## 为什么需要这一层
 *
 * [InteriorGalaxySky] 只积**星系自己的光**。2026-11-15 实测：按中心 22.92 mag/arcsec²
 * 反推，北银极是 29.36 mag，比文献锚点（23.83）暗 5.53 mag，带-极倍率 377
 * （真实夜空约 2.3）。原因不是 bug —— 真实夜空的极区有一半以上来自
 * **未被解析的恒星、气辉与黄道光**，刚才的积分一项都没有。
 *
 * 所以这里补上那一层：一条**各向同性**的加性底光，量级按"极区应当落在锚点上"定标，
 * 并随每个星系自己的中心亮度等比缩放（标定是显示问题，不是密度问题）。
 *
 * ## 显示映射（与物理标定分开）
 *
 * **物理**只回答"这条视线有多少光"（[magnitudeOf] 对 Leinert 锚点）；
 * **显示**回答"画在屏幕上有多亮"，两者不能同一条公式，实测依据如下：
 *
 * 2026-11-15 模拟器出图后按"总亮度比开方"上屏，1024×512 的输出行平均亮度只在
 * 149–178 / 255（带 : 极 = 1.20 : 1）—— 整片天是一块亮灰，**带看不出来**。
 * 原因不是密度场错了：底光被标成中心亮度的 43%（这是真实夜空的事实），
 * 开方后它还占 0.65 的屏幕亮度，把只有 2% 的盘面结构压平了。
 *
 * 所以显示曲线分两步（见 [displayBrightness]）：
 *
 * 1. 先**扣掉各向同性底光**（[backgroundRadiance]），只对"星系自己那部分光"开方 ——
 *    结构对比度回到积分器本来的量级（极区 ≈ 0.13，中心 1.0）；
 * 2. 再加回一个**压暗过的**底光 [AMBIENT_DISPLAY_FLOOR]（显示值 0.06）：
 *    底光在画面上是"不是纯黑的暗背景"，而不是"冲淡一切的结构"。
 *
 * 眼睛在暗环境里会局部适应，光度计不会 —— 这两步就是替它做适应。
 *
 * ## 单位与坐标系
 *
 * 长度 kpc、角度度；方向用银道坐标（`l = 0` 指向星系中心）。输出是线性光，
 * **不含** sRGB 编码 —— 出图由 `GalaxySkyTexture` 负责。
 *
 * @param parameters 观察点与积分参数
 * @param galaxy 星系配方（与贴片 / 贴脸模型共用同一份）
 * @param ambientRelativeToCenter 底光相对中心亮度的比例；默认由 Leinert 锚点反推，
 *   见 [AMBIENT_RELATIVE_TO_CENTER]
 */
class InteriorSkyRadiance(
    val parameters: InteriorSkyParameters,
    val galaxy: GalaxyParameters,
    private val ambientRelativeToCenter: Double = AMBIENT_RELATIVE_TO_CENTER,
) {

    /** 这颗星系的三维模型（与贴片 / 贴脸模型同一个生成器）。 */
    val model: GalaxyModel = GalaxyModel(galaxy)

    /** 天球与银道面的旋转。 */
    val frame: GalacticFrame = GalacticFrame(parameters.poleTiltDegrees, parameters.poleRollDegrees)

    private val interior: InteriorGalaxySky = InteriorGalaxySky(parameters, model)

    // 局部银经零度始终朝向盘心。观察点向 +Z 绕行时，朝内视线从 -X 转向 -Z。
    private fun localRay(longitude: Double, latitude: Double) =
        frame.toModelDirection(frame.directionForGalactic(longitude - parameters.observerAzimuthDegrees, latitude))

    /**
     * 中心方向（`l = 0, b = 0`）的**总**面亮度，作为这颗星系亮度标定的基准。
     *
     * 只算一次并缓存：一张天图只生成一次，而它会被每个像素的显示映射用到。
     * 它 = 积分光 + 底光 + 深空底色，与 [sample] 的算法完全一致（不自引用）。
     */
    val centerRadiance: Double by lazy { rawCenterRadiance + backgroundRadiance }

    /**
     * 各向同性底光 + 深空底色在**同一条视线**上的亮度和（与方向无关）。
     *
     * 显示曲线要从总亮度里扣掉它（见类注释"显示映射"）：它不含任何星系结构，
     * 留在显示值里只会把盘面压平。
     */
    val backgroundRadiance: Double by lazy {
        val sky = parameters.deepSpaceColor
        ambientRadiance * ambientLuminanceWeight + 0.2126 * sky.r + 0.7152 * sky.g + 0.0722 * sky.b
    }

    /**
     * 中心方向的**积分光**亮度（不含底光与深空底色）。
     *
     * 标定的输入：底光要补多少，取决于星系自己贡献了多少。
     */
    private val rawCenterRadiance: Double by lazy {
        val out = DoubleArray(3)
        interior.integrate(
            localRay(0.0, Math.toDegrees(kotlin.math.atan2(-parameters.observerHeightKpc, parameters.observerRadiusKpc))),
            out,
        )
        0.2126 * out[0] + 0.7152 * out[1] + 0.0722 * out[2]
    }

    /** 底光自身的面亮度（任意单位）：把极区钉到锚点所需的那一份，见 [AMBIENT_RELATIVE_TO_CENTER]。 */
    val ambientRadiance: Double by lazy {
        val share = ambientRelativeToCenter.coerceIn(0.0, MAX_AMBIENT_SHARE)
        // 锚点比 R 是"极区总亮度 / 中心总亮度"。积分器的极区贡献只有中心的 0.3%，
        // 当 0 处理后：A / (rawCenter + A) = R ⇒ A = R·rawCenter / (1 − R)，误差 < 0.01 mag。
        share * rawCenterRadiance / (1.0 - share)
    }

    /**
     * 采样一条视线。
     *
     * @param longitudeDegrees 银经（度），0 = 指向星系中心
     * @param latitudeDegrees 银纬（度），0 = 盘面
     * @return 总亮度、归一颜色与消光；任何输入（含 NaN）都退化成深空底色，不抛异常
     */
    fun sample(longitudeDegrees: Double, latitudeDegrees: Double): InteriorSkyRadianceSample {
        if (!longitudeDegrees.isFinite() || !latitudeDegrees.isFinite()) return EMPTY_SAMPLE

        val out = DoubleArray(3)
        val transmission = interior.integrate(
            localRay(longitudeDegrees, latitudeDegrees),
            out,
        )

        // 底光：各向同性，带一点点冷色（真实夜空的气辉偏绿、星光偏黄，合成后略偏蓝）。
        val sky = parameters.deepSpaceColor
        val red = out[0] + ambientRadiance * AMBIENT_RED + sky.r
        val green = out[1] + ambientRadiance * AMBIENT_GREEN + sky.g
        val blue = out[2] + ambientRadiance * AMBIENT_BLUE + sky.b

        val radiance = 0.2126 * red + 0.7152 * green + 0.0722 * blue
        val peakChannel = max(red, max(green, blue)).coerceAtLeast(MIN_COLOR_CHANNEL)
        val extinctionAv = (-2.5 * log10(transmission.coerceAtLeast(1e-6))).coerceAtLeast(0.0)
        return InteriorSkyRadianceSample(
            radiance = radiance,
            red = red / peakChannel,
            green = green / peakChannel,
            blue = blue / peakChannel,
            extinctionAv = extinctionAv,
        )
    }

    /**
     * 面亮度 → 贴图亮度（0–1，`1` = 这颗星系中心）。
     *
     * 两步，见类注释"显示映射"：
     * 1. 扣掉各向同性底光，只把**星系自己那部分光**对中心值归一后开方
     *    （开方抬低亮度，对上"暗环境里对弱光更敏感"的观感）；
     * 2. 加上压暗的底光 [AMBIENT_DISPLAY_FLOOR]，保证"看不看得出来的不是纯黑"。
     *
     * 为什么不能只用总亮度开方：实测那样带 : 极只有 1.20 : 1，整片天是一块亮灰。
     *
     * @param radiance 总面亮度（任意单位，与 [centerRadiance] 同一量纲）
     * @return 显示亮度，落在 `[AMBIENT_DISPLAY_FLOOR, 1]`；输入非有限时返回 0
     */
    fun displayBrightness(radiance: Double): Double {
        if (!radiance.isFinite()) return 0.0
        val galactic = (radiance - backgroundRadiance).coerceAtLeast(0.0)
        val ratio = galactic / rawCenterRadiance.coerceAtLeast(MIN_RADIANCE)
        val curve = sqrt(ratio).coerceIn(0.0, 1.0)
        return AMBIENT_DISPLAY_FLOOR + (1.0 - AMBIENT_DISPLAY_FLOOR) * curve
    }

    /**
     * 把任意面亮度换算成 `mag/arcsec²`（以中心 = [ANCHOR_CENTER_MAG] 为标定）。
     *
     * 只用于日志与测试，不参与出图。
     */
    fun magnitudeOf(radiance: Double): Double =
        ANCHOR_CENTER_MAG - 2.5 * log10(radiance.coerceAtLeast(1e-30) / centerRadiance.coerceAtLeast(MIN_RADIANCE))

    companion object {
        /** Leinert 1998 的中心方向锚点（mag/arcsec²）：标定零点。 */
        const val ANCHOR_CENTER_MAG: Double = 22.92

        /** Leinert 1998 的北银极锚点（mag/arcsec²）：验收目标。 */
        const val ANCHOR_POLE_MAG: Double = 23.83

        /**
         * 底光相对中心的比例。
         *
         * 由锚点反推：真实夜空里极区 = 中心 × `10^(-(23.83-22.92)/2.5) = 0.4323`。
         * 再扣掉积分器自己已经贡献的那一点点极区光（约 0.0027 / 0.95），补 0.4296。
         * 这个数是**标定**，不是物理常数：换锚点文献就跟着换。
         */
        const val AMBIENT_RELATIVE_TO_CENTER: Double = 0.4296

        /**
         * 底光在**显示值**里占的份额（0.06）。
         *
         * 不是物理量：底光物理上占中心亮度的 43%，但按 43% 上屏会把带压平（实测带 : 极 = 1.20 : 1）。
         * 0.06 是"暗到不像雾、又明显不是纯黑"的取值：贴图最暗处 = 15 / 255，
         * 与 `GALAXY_SKY_FLOOR`（0.015）留出余量，细节层不会把它抖成满天灰点。
         */
        const val AMBIENT_DISPLAY_FLOOR: Double = 0.06

        /** 底光的红分量权重（略低于绿蓝：气辉偏绿、星光偏黄，合起来比日光冷）。 */
        private const val AMBIENT_RED: Double = 0.86

        /** 底光的绿分量权重。 */
        private const val AMBIENT_GREEN: Double = 0.94

        /** 底光的蓝分量权重。 */
        private const val AMBIENT_BLUE: Double = 1.0

        /** 归一化颜色时的通道下限，避免全黑方向出现 0/0。 */
        private const val MIN_COLOR_CHANNEL: Double = 1e-12

        /** 标定用的亮度下限。 */
        private const val MIN_RADIANCE: Double = 1e-30

        /** 非有限输入退化的样本：只有深空底色级别的一点光。 */
        private val EMPTY_SAMPLE = InteriorSkyRadianceSample(
            radiance = 1e-9,
            red = 1.0,
            green = 1.0,
            blue = 1.0,
            extinctionAv = 0.0,
        )

        /** 供测试 / 日志用：`pow` 转线性比（不要在渲染循环里用，只为可读性）。 */
        internal fun magnitudeToRatio(deltaMag: Double): Double = 10.0.pow(-deltaMag / 2.5)

        /** 底光比例的合法上限：1 意味着"全是底光"，没有意义。 */
        private const val MAX_AMBIENT_SHARE: Double = 0.95

        /**
         * 底光的三通道 → 亮度的权重（与 [AMBIENT_RED] / [AMBIENT_GREEN] / [AMBIENT_BLUE] 同一组常数）。
         *
         * 单独写一份是为了让 `centerRadiance` 不必为求亮度而构造颜色。
         */
        private const val ambientLuminanceWeight: Double =
            0.2126 * AMBIENT_RED + 0.7152 * AMBIENT_GREEN + 0.0722 * AMBIENT_BLUE
    }
}
