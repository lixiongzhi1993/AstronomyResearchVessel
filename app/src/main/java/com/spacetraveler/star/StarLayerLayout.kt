package com.spacetraveler.star

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.SeededNoise
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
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
 * ## 发光层是**面向眼睛的公告板**（2026-11-02 修正）
 *
 * 日冕与日珥是平面贴图。旧的实现把平面固定在天球朝向里，于是从侧后方看时
 * 平面变成一条细线、甚至穿帮（负责人截图确认）。规则：**板心与眼睛的连线必须垂直于板面**，
 * 即板的法线 = `normalize(眼睛 − 板心)`。这就是 [StarPlacement.billboardNormal]。
 * 这条规则适用于**所有发光天体**（后续的行星大气、星云、光斑同理）。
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
 * 光球写深度（挡住背景星）；日冕与日珥是加法层、沿**法线方向**朝眼睛挪一点
 * （否则与光球表面共面，会 z-fighting 成闪点）。
 */
object StarLayerLayout {

    /**
     * 星体局部坐标里"指向观察者"的轴（`+Z`）。
     *
     * 两处用它，含义是同一个"正对眼睛"：
     * - `StarSphereMesh` 用它决定光球表面图案（米粒 / 临边昏暗）的投影方向；
     * - 公告板网格的法线就建在这条轴上，所以"让板面正对眼睛"= 把 `+Z` 转到
     *   [StarPlacement.billboardNormal]。
     */
    val OBSERVER_DIRECTION_IN_LOCAL: DoubleVec3 = DoubleVec3(0.0, 0.0, 1.0)

    /**
     * 光球的渲染半径（米）。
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
     * 光晕公告板的半边长（米）。
     *
     * 贴图里圆面只占 `glowEdgeRatio`，所以板子要比光球大 `1 / glowEdgeRatio` 倍，
     * 圆面才会正好对齐光球轮廓。
     *
     * @param photosphereRadiusM 光球渲染半径（米）
     * @param glowEdgeRatio 光晕贴图里"圆面半径占板半边的比例"。恒星 / 中子星是
     *   [StarCorona.DISC_EDGE_RATIO]（0.45）；黑洞的引力透镜贴图要把 8.5 R_s 的盘装进板里，
     *   阴影只占 0.28（`BlackHoleGlowPaths.BAKED_EDGE_RATIO`）。**必须与所用贴图一致**，
     *   否则阴影轮廓与光球错位（环套在球外面或缩进球里）
     */
    fun coronaHalfSizeM(
        photosphereRadiusM: Double,
        glowEdgeRatio: Double = StarCorona.DISC_EDGE_RATIO.toDouble(),
    ): Double = photosphereRadiusM / glowEdgeRatio

    /**
     * 日冕板相对光球中心的 Z 偏移（米）：**朝观察者一侧**挪一点。
     *
     * 不挪会与光球表面在圆面边缘共面（深度几乎相等），表现为边缘一圈闪点。
     * 取光球半径的 2%：足够脱离共面，又不会让日冕明显"浮在前面"。
     *
     * @param photosphereRadiusM 光球渲染半径（米）
     */
    fun coronaForwardOffsetM(photosphereRadiusM: Double): Double =
        photosphereRadiusM * CORONA_FORWARD_SHARE

    /**
     * 日珥批次相对光球中心的偏移（米）：同样朝眼睛一侧挪，比日冕再远一点。
     *
     * 日珥贴在圆面边缘，与日冕同一块区域重叠；两者都写加法混合、**不写深度**，
     * 所以只要不共面就不会打架，错开 1 cm 量级即可（半径的 3%）。
     */
    fun prominenceForwardOffsetM(photosphereRadiusM: Double): Double =
        photosphereRadiusM * PROMINENCE_FORWARD_SHARE

    /**
     * 日珥（耀斑弧）的公告板布局，**单位圆**版本（光球半径 = 1）。
     *
     * 返回的板贴在单位圆的圆周上，`+y` 指向径向外侧（所以旋转角是 `θ − 90°`），
     * `v=0` 的那条边落在光球轮廓上 —— 看上去就是"从边缘拱起来的环"。
     *
     * ## 为什么返回单位圆而不是按米算
     *
     * 网格要**所有窗共用一份**（每建一份要 0.5 s）。而渲染半径按窗不同（每个窗心到
     * 恒星的距离不一样），所以几何建在单位圆上、由实体 `setScaleVector` 放大。
     * 缩放是 `(R, R, 1)`：Z 不缩放，因为板的 Z 由实体位置给定（保证与光球不共面）。
     *
     * @param seed 种子：决定日珥落点角度与大小（同一种子同一套布局）
     */
    fun unitProminenceBoards(seed: Long): List<StarBillboardBatch.Board> =
        List(PROMINENCE_COUNT) { index ->
            // 角度：等分 + 每块一个确定性抖动，避免"等距花瓣"的机械感
            val baseAngle = 2.0 * PI * index / PROMINENCE_COUNT
            val jitter =
                (SeededNoise.hashToUnit(seed, index, PROMINENCE_ANGLE_CHANNEL, 0) - 0.5) *
                    PROMINENCE_ANGLE_JITTER_RAD
            val angle = baseAngle + jitter
            // 半边长随种子在 0.22–0.42 之间变化：大小一样的几条弧一眼就是复制品
            val sizeShare =
                PROMINENCE_MIN_SIZE_SHARE +
                    (PROMINENCE_MAX_SIZE_SHARE - PROMINENCE_MIN_SIZE_SHARE) *
                    SeededNoise.hashToUnit(seed, index, PROMINENCE_SIZE_CHANNEL, 0).toFloat()
            val centerRadius = 1f + sizeShare
            StarBillboardBatch.Board(
                halfSizeM = sizeShare,
                centerX = (cos(angle) * centerRadius).toFloat(),
                centerY = (sin(angle) * centerRadius).toFloat(),
                // Z 由实体位置给（见函数头），几何留在 z=0 平面上
                centerZ = 0f,
                // +y 指向径向外侧
                rotationRadians = (angle - PI / 2.0).toFloat(),
                // 一半镜像，让同一张贴图看起来是两条方向不同的弧
                uvRect = if (index % 2 == 0) UvRect.FULL else UvRect.FLIPPED_U,
            )
        }

    /** 日冕板朝观察者一侧的偏移占光球半径的比例。2% 见 [coronaForwardOffsetM]。 */
    private const val CORONA_FORWARD_SHARE = 0.02

    /**
     * 日珥批次朝观察者一侧的偏移占光球半径的比例。
     *
     * 3% 比日冕多 1 个百分点：两层都在圆面边缘、都不写深度，靠这点错开避免
     * 加法层在边缘叠成一条亮线。
     */
    private const val PROMINENCE_FORWARD_SHARE = 0.03

    /**
     * 一颗星在**天球根实体局部坐标**里的摆放结果。
     *
     * 坐标系：天球根实体只做平移（位置 = 窗心）、自身不旋转，所以它的局部坐标轴
     * 与 Stage 坐标轴同向 —— 下面的向量可以直接当作"从窗心指向某处的位移"来读。
     *
     * @param photosphereCenterM 光球球心（米，相对窗心）
     * @param photosphereRadiusM 光球渲染半径（米，恒定；抵达逼近只改距离，见 [StarApproach]）
     * @param coronaHalfSizeM 日冕正方形板的半边长（米）
     * @param coronaCenterM 日冕板心（米）
     * @param prominenceCenterM 日珥批次原点（米）
     * @param billboardNormal 公告板法线（单位向量，星球中心 → 眼睛）
     */
    data class StarPlacement(
        val photosphereCenterM: DoubleVec3,
        val photosphereRadiusM: Double,
        val coronaHalfSizeM: Double,
        val coronaCenterM: DoubleVec3,
        val prominenceCenterM: DoubleVec3,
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
        return StarPlacement(
            photosphereCenterM = centerLocalM,
            photosphereRadiusM = radiusM,
            coronaHalfSizeM = coronaHalfSizeM(radiusM, glowEdgeRatio),
            coronaCenterM = centerLocalM + normal * coronaForwardOffsetM(radiusM),
            prominenceCenterM = centerLocalM + normal * prominenceForwardOffsetM(radiusM),
            billboardNormal = normal,
        )
    }

    /** 方向退化时的兜底：Stage 坐标的正前方（−Z）。 */
    private val FALLBACK_DIRECTION_STAGE = DoubleVec3(0.0, 0.0, -1.0)

    /** 日珥条数。3 条在整墙上已经能读出"表面有活动"，再多会像彩带。 */
    const val PROMINENCE_COUNT = 3

    /** 日珥半边长相对光球半径的下限。0.22 ≈ 圆面半径的 1/5。 */
    private const val PROMINENCE_MIN_SIZE_SHARE = 0.22f

    /** 日珥半边长相对光球半径的上限。 */
    private const val PROMINENCE_MAX_SIZE_SHARE = 0.42f

    /** 日珥落点角度的抖动幅度（弧度）：±11°。 */
    private const val PROMINENCE_ANGLE_JITTER_RAD = 0.38

    /** 角度抖动的哈希通道。 */
    private const val PROMINENCE_ANGLE_CHANNEL = 11

    /** 尺寸抖动的哈希通道。 */
    private const val PROMINENCE_SIZE_CHANNEL = 13
}
