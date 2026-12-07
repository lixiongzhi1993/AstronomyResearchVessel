package com.spacetraveler.star

import com.spacetraveler.math.DoubleVec3
import kotlin.math.tan

/**
 * 星体各层的**几何布局**（纯数学，可单测）。
 *
 * ## 天体位置是**天球上固定的方向**，不是"船头正前方"（2026-11-02 修正）
 *
 * 旧实现把恒星钉在天球根实体的局部 `(0, 0, −D)`：实体位置不随自身旋转改变，
 * 所以转向时恒星**一直贴在视野正中、只是原地自转** —— 与"天体在天球上的位置固定"
 * 完全相反。正确做法是：恒星位置由它的**天球方向**决定，
 *
 * ```
 * 星球中心（Stage） = 眼睛 + 天球方向经姿态旋转后的方向 × 距离
 * 局部位置          = 星球中心 − 天球球心（窗心）
 * ```
 *
 * 天球方向由 [placementOf] 的调用方先乘上姿态旋转（sky → Stage），所以本文件收到的
 * 已经是 **Stage 坐标下的单位方向**。
 *
 * ## 2026-11-26：光球从"球"改成"正对眼睛的圆盘"
 *
 * 细节（米粒 / 黑子 / 临边昏暗）全部烘在**圆面贴图**里（`StarSurfaceDisc`），
 * 载体只需要一块正对眼睛的圆盘（`StarDisc`）。于是约束变成与日冕相同的一条：
 *
 * > **板心与眼睛的连线必须垂直于板面**，即板的法线 = `normalize(眼睛 − 板心)`。
 *
 * 这条规则对**所有发光天体**成立（后续的行星大气、星云、光斑同理）。
 *
 * ## ⚠️ 渲染半径必须按**眼睛距离**算，不是按天球半径算
 *
 * 这是本项目一个已存在但被忽略的偏差：天球球心在**窗面中心**，而玩家站在窗后
 * 约 4 m 处。于是"距离"其实是 `窗心到球心(≈9.8 m) + 眼睛到窗心(≈4.5 m) ≈ 14.3 m`，
 * 按 9.8 m 建出来的张角会比设计值小约 30%。
 *
 * 所以本层显式收 `eyeDistanceM`（眼睛到球心的距离），由调用方量好传进来。
 *
 * ## 层与层的先后
 *
 * 光球圆盘写深度（挡住背景星）；日冕是加法层、沿**法线方向**朝眼睛挪一点
 * （否则与圆盘共面，会 z-fighting 成闪点）。
 */
object StarLayerLayout {

    /**
     * 光球圆盘的渲染半径（米）。
     *
     * `r = tan(θ) × d`：用 tan 而不是 `θ × d`，因为张角是**屏幕上看到的角**，
     * 25° 时两者差 10% 以上，用弧度近似会让球明显偏小。
     *
     * @param eyeDistanceM 眼睛到球心（恒星中心）的距离（米，> 0）
     * @param halfAngleRad 目标半角（弧度）
     */
    fun photosphereRadiusM(eyeDistanceM: Double, halfAngleRad: Double): Double {
        require(eyeDistanceM > 0.0) { "眼睛距离必须为正：$eyeDistanceM" }
        return tan(halfAngleRad) * eyeDistanceM
    }

    /**
     * 光晕公告板的半边长（米）—— **按光晕板自己的深度**算，不是按光球中心的深度。
     *
     * ## 为什么必须带 `coronaDistanceFactor`（2026-11-26，近看一圈黑边）
     *
     * 光晕板被 [coronaForwardOffsetM] 朝眼睛挪了光球半径的 2%，于是它比光球**近** 2%。
     * 若板半边长仍按 `R / glowEdgeRatio` 给，投影到眼里时整块板会被放大
     * `d / (d − offset)`（25° 到站实测约 **+0.94%**，屏幕上约 7 px）：
     * 贴图里那个"圆面以内强度恒为 0"的内缘就落到光球轮廓**外面**，
     * 光球边缘与日冕亮环之间出现一条没有光的缝 —— 就是截图里那圈黑边。
     *
     * 所以按板的实际深度反算：`R_board = tan(θ) × (d − offset)`，
     * 板半边长 = `R_board / glowEdgeRatio`。再加上 [CORONA_SEAM_OVERLAP] 让内缘
     * 略微压进光球轮廓内，加法混合的亮环就能盖住轮廓那一两个纹素。
     *
     * @param photosphereRadiusM 光球渲染半径（米，按光球中心深度 `d` 算出）
     * @param eyeDistanceM 眼睛到**光球中心**的距离（米，> 0）
     * @param glowEdgeRatio 光晕贴图里"圆面半径占板半边的比例"。恒星 / 中子星是
     *   [StarCorona.DISC_EDGE_RATIO]（0.58）；黑洞的引力透镜贴图要把 8.5 R_s 的盘装进板里，
     *   阴影只占 0.28（`BlackHoleGlowPaths.BAKED_EDGE_RATIO`）。**必须与所用贴图一致**，
     *   否则阴影轮廓与光球错位（环套在球外面或缩进球里）
     * @return 板半边长（米）；`eyeDistanceM − offset ≤ 0`（眼睛几乎贴在板上）时退回未修正值
     */
    fun coronaHalfSizeM(
        photosphereRadiusM: Double,
        eyeDistanceM: Double,
        glowEdgeRatio: Double = StarCorona.DISC_EDGE_RATIO.toDouble(),
    ): Double {
        val offsetM = coronaForwardOffsetM(photosphereRadiusM)
        val boardDistanceM = eyeDistanceM - offsetM
        val depthFactor =
            if (boardDistanceM > MIN_CORONA_BOARD_DISTANCE_M && eyeDistanceM > 0.0) {
                boardDistanceM / eyeDistanceM
            } else {
                // 眼睛贴到板上（只可能出现在调试摆位）：不做透视修正，退化为旧行为
                1.0
            }
        return photosphereRadiusM / glowEdgeRatio * depthFactor * (1.0 - CORONA_SEAM_OVERLAP)
    }

    /**
     * 日冕板半边长再收进去的比例（相对光球半径）。
     *
     * ## 0.6% → 2%（2026-11-26，负责人截图上那圈黑边没被彻底盖住）
     *
     * 0.6% 是"理论上刚好贴住轮廓"的值：它只够抵消透视放大的计算误差，
     * 却没有余量吸收下面三件**实测存在**的事：
     *
     * 1. 光球圆盘自己的**临边昏暗**：轮廓最外 1–2% 的半径区间亮度已经降到 0.54，
     *    日冕内缘（强度恒为 0）正好从这段最暗的位置开始 ⇒ 视觉上是一条暗带；
     * 2. 双线性 + mip：512² 的圆面贴图在 25° 时约 1.5 屏像素/纹素，
     *    轮廓两侧各被软化约一个纹素；日冕贴图的内缘同理；
     * 3. 两层是**分别**按各自深度做透视修正的，浮点与姿态换算的残差在 1e-3 量级。
     *
     * 三项叠起来就是截图里 3–4 像素宽的一条纯黑缝（负责人 2026-11-26 报）。
     * 取 2%：25° 时约 15 个屏像素的重叠，让亮环**压进**光球轮廓之内而不是贴在轮廓上，
     * 即使有 1% 的错位也仍被盖住。代价是日冕有效半径收到 0.98 倍
     * （1.72 R → 1.69 R，肉眼不可分辨）。
     *
     * ⚠️ 黑洞的引力透镜贴图也走这个函数（`glowEdgeRatio = 0.28`）：收 2% 之后
     * 贴图仍装得下 8.5 R_s 的盘（上限 9.28 R_s → 9.09 R_s），不要往上加到 5% 以上。
     */
    internal const val CORONA_SEAM_OVERLAP = 0.02

    /** 眼睛到板距离的下限（米）：低于它透视修正会放大到无意义，改用未修正值。 */
    private const val MIN_CORONA_BOARD_DISTANCE_M = 1e-3

    /**
     * 日冕板相对光球中心的 Z 偏移（米）：**朝观察者一侧**挪一点。
     *
     * 不挪会与光球圆盘在轮廓处共面（深度几乎相等），表现为边缘一圈闪点。
     * 取光球半径的 2%：足够脱离共面，又不会让日冕明显"浮在前面"。
     *
     * @param photosphereRadiusM 光球渲染半径（米）
     */
    fun coronaForwardOffsetM(photosphereRadiusM: Double): Double =
        photosphereRadiusM * CORONA_FORWARD_SHARE

    /**
     * 一颗星在**天球根实体局部坐标**里的摆放结果。
     *
     * 坐标系：天球根实体只做平移（位置 = 窗心）、自身不旋转，所以它的局部坐标轴
     * 与 Stage 坐标轴同向 —— 下面的向量可以直接当作"从窗心指向某处的位移"来读。
     *
     * @param photosphereCenterM 光球圆盘中心（米，相对窗心）
     * @param photosphereRadiusM 光球渲染半径（米，恒定；抵达逼近只改距离，见 [StarApproach]）
     * @param coronaHalfSizeM 日冕正方形板的半边长（米）
     * @param coronaCenterM 日冕板心（米）
     * @param billboardNormal 公告板法线（单位向量，星球中心 → 眼睛）。光球圆盘与日冕共用
     */
    data class StarPlacement(
        val photosphereCenterM: DoubleVec3,
        val photosphereRadiusM: Double,
        val coronaHalfSizeM: Double,
        val coronaCenterM: DoubleVec3,
        val billboardNormal: DoubleVec3,
    )

    /**
     * 算出一颗星在某一扇窗里的完整摆位。
     *
     * @param starStageDirection 恒星方向（**Stage 坐标下的单位向量**：天球方向已乘姿态旋转）。
     *   非单位向量会被就地单位化；退化成零向量时退回"正前方"（-Z），
     *   宁可画错方向也不要算出 NaN 让实体消失
     * @param starDistanceM 眼睛到星球中心的距离（米，> 0）。抵达逼近时它是**变量**，
     *   由 [StarApproach.distanceAt] 给出；半径不随它变
     * @param photosphereRadiusM 光球渲染半径（米，恒定；各层尺寸都由它派生）
     * @param skyRootWorldM 天球球心（米，Stage 坐标，= 窗心）
     * @param eyeWorldM 眼睛位置（米，Stage 坐标）：决定公告板朝向与日冕前移方向
     * @param positionEyeWorldM 用来**定位置**的眼睛位置（米，Stage 坐标）：抵达逼近时
     *   冻结在挂上星体那一刻，这样玩家走动时天体的角位置会平移（视差），而不是跟着头走。
     *   默认等于 [eyeWorldM]（= 无限远的"贴纸"行为）
     * @param glowEdgeRatio 光晕贴图里圆面半径占板半边的比例（见 [coronaHalfSizeM]）。
     *   默认按恒星日冕的 [StarCorona.DISC_EDGE_RATIO]
     * @return 各层摆位；法线恒等于"星球中心 → 眼睛"
     */
    fun placementOf(
        starStageDirection: DoubleVec3,
        starDistanceM: Double,
        photosphereRadiusM: Double,
        skyRootWorldM: DoubleVec3,
        eyeWorldM: DoubleVec3,
        positionEyeWorldM: DoubleVec3 = eyeWorldM,
        glowEdgeRatio: Double = StarCorona.DISC_EDGE_RATIO.toDouble(),
    ): StarPlacement {
        require(starDistanceM > 0.0) { "眼睛到星球中心的距离必须为正：$starDistanceM" }
        val direction =
            starStageDirection.normalized().let { unit ->
                if (unit.lengthSquared() < 0.5) FALLBACK_DIRECTION_STAGE else unit
            }
        val radiusM = photosphereRadiusM
        val centerWorldM = positionEyeWorldM + direction * starDistanceM
        val centerLocalM = centerWorldM - skyRootWorldM
        // 板面法线 = 星球中心 → 眼睛：这样任何观察角度看到的都是完整的圆形日冕
        val normal = (eyeWorldM - centerWorldM).normalized().let { unit ->
            if (unit.lengthSquared() < 0.5) -direction else unit
        }
        // 透视修正必须用**实时眼**到光球中心的距离（板朝向也由它定）；
        // 用定位眼会在玩家走动时把内缘又推开（见 coronaHalfSizeM 的说明）。
        val eyeToCenterM = (eyeWorldM - centerWorldM).length()
        return StarPlacement(
            photosphereCenterM = centerLocalM,
            photosphereRadiusM = radiusM,
            coronaHalfSizeM = coronaHalfSizeM(radiusM, eyeToCenterM, glowEdgeRatio),
            coronaCenterM = centerLocalM + normal * coronaForwardOffsetM(radiusM),
            billboardNormal = normal,
        )
    }

    /** 方向退化时的兜底：Stage 坐标的正前方（−Z）。 */
    private val FALLBACK_DIRECTION_STAGE = DoubleVec3(0.0, 0.0, -1.0)

    /** 日冕板朝观察者一侧的偏移占光球半径的比例。2% 见 [coronaForwardOffsetM]。 */
    private const val CORONA_FORWARD_SHARE = 0.02
}
