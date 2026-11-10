package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 一扇舷窗对**当前眼睛**张开的孔径视锥（Stage 坐标，米）。
 *
 * ## 为什么不是「窗面积」
 *
 * 玩家看到的星尘密度取决于**单位立体角的条数**，不是窗的平方米数：
 * 同一扇窗退后两步，它在视野里占的角就小一半；斜贴 60° 的窗，同样的平方米只占一半立体角。
 * 立体角一次把「面积 × 距离 × 倾斜」全吃进去：
 *
 * ```
 * Ω ≈ A · cosθ / d²        // 小角近似；本类用精确解，见 [starDustSolidAngle]
 * ```
 *
 * ## 为什么网格必须按视锥裁，而不是拿固定球凑数
 *
 * 星尘网格是**物理 3D 几何**，窗只是一个孔洞。拿一个与窗大小无关的固定球烘 160 条，
 * 大半落在孔径之外 —— 玩家看到的只是其中很小一部分（实测：0.56 m 侧窗 160 条里只有 12 条可见，
 * 4.58 m 外的 0.5 m 小窗只有 1 条）。视锥裁剪把「烘」与「看」对齐后，
 * 条数**就是**可见条数，预算才有意义。
 *
 * ## 孔径的矩形近似
 *
 * 用窗面视口的**外接矩形**（`WindowViewport.halfWidthM / halfHeightM`）而不是真实轮廓：
 * 轮廓最多几十个顶点，视锥判定每帧要做几百次，矩形只要 4 次点积。
 * 代价是三角 / 椭圆窗的立体角被高估（三角形约 2 倍）；这类窗都在 [STAR_DUST_MIN_STREAKS_PER_WINDOW]
 * 下限区，体现不出来。**大窗（整墙窗）本身就是矩形族**，近似误差可忽略。
 *
 * @property eyeStageM 眼睛位置（米，Stage）
 * @property window 窗面基底（窗心 / 三轴 / 孔径半尺寸）
 * @property maxRadiusM 星尘离眼睛的**最远半径**（米）；见 [STAR_DUST_APERTURE_MAX_RADIUS_M]
 */
data class StarDustAperture(
    val eyeStageM: Vec3,
    val window: StarDustWindowFrame,
    val maxRadiusM: Float = STAR_DUST_APERTURE_MAX_RADIUS_M,
) {

    /**
     * 眼到窗面沿窗外方向的**垂直**距离（米）。
     *
     * 不做下限钳位：它同时用于立体角与视锥除法，钳位会让人为地把窗推远。
     * 太近（贴到玻璃上）由 [isVisible] 统一切掉。
     */
    val planeDepthM: Float =
        Vec3.dot(window.centerStageM - eyeStageM, window.outwardAxis)

    /**
     * 这扇窗现在是否**值得画星尘**。
     *
     * 三个必要条件：
     * 1. 眼睛在窗的正面（`planeDepth > 0`）；
     * 2. 不是贴在玻璃上（`planeDepth > [STAR_DUST_APERTURE_MIN_PLANE_DEPTH_M]`）——
     *   贴脸时窗占满视野，再往上加条数只会糊成一片；
     * 3. 孔径半尺寸有效（窗还在建 / 没有视口时是 0）。
     */
    val isVisible: Boolean =
        planeDepthM > STAR_DUST_APERTURE_MIN_PLANE_DEPTH_M &&
            window.apertureHalfWidthM > 0f &&
            window.apertureHalfHeightM > 0f

    /** 窗面矩形对眼睛张开的立体角（球面度）；不可见时为 0。 */
    val solidAngleSr: Float = if (isVisible) starDustSolidAngle(this) else 0f

    /** 该窗的光条预算（条）：由立体角乘密度，再夹在上下限之间。 */
    val streakBudget: Int = starDustStreakBudget(solidAngleSr)

    /**
     * 某条"眼→孔径"射线上允许的**玻璃外深度区间** `[近深, 远深]`（米）。
     *
     * `cos` 是该射线与窗外方向的点积（`1` = 正对窗面，越小越斜）。返回 `null` = 这条射线
     * 没有可用体积（几乎贴着墙面掠过时，半径上限内根本出不了玻璃）。
     *
     * ## 远深为什么是"两个上限取小"
     *
     * 1. **体积上限 [STAR_DUST_APERTURE_DEPTH_M]**：同样的粒子摊得越开越稀，远处光条还会缩成点；
     * 2. **半径上限 [maxRadiusM]**：`沿射线距离 = (垂直 + 玻璃外深度) / 垂直 × 眼到玻璃的距离`，
     *    斜视时这个放大倍数按 `1/垂直距离` 发散（实测 4–19 倍，见 BUG-0042）。
     *    不设半径上限，贴墙斜看时星尘会被推到 **25 m** 外 —— 越出网格包围盒、
     *    也越出 10 m 天球，画面上就是"窗内一条都没有"。
     *
     * 两个上限取小之后，正对窗面时行为与旧实现**完全一致**（半径远没到上限）。
     *
     * ## 半径上限压死时怎么办
     *
     * 极端斜视时"玻璃外 0.8 m"的护带本身就会顶到半径上限。这时**放低近深**（最紧到
     * [STAR_DUST_GLASS_GUARD_M]，仍远大于光条半宽），而不是让远深越过半径上限 ——
     * 越界是 BUG-0042 本身要治的病。只有连 `maxRadiusM` 内贴玻璃都放不下时
     * （窗离眼超过约 8.3 m）才返回 `null`，那条射线不重生粒子。
     *
     * @param cos 射线与窗外方向的点积（须 > 0）
     * @return 玻璃外深度区间；该方向没有可用体积时为 `null`
     */
    fun depthBandM(cos: Float): ClosedFloatingPointRange<Float>? {
        if (!(cos > STAR_DUST_MIN_RAY_COS)) return null
        val far = minOf(STAR_DUST_APERTURE_DEPTH_M, maxRadiusM * cos - planeDepthM)
        if (far <= STAR_DUST_GLASS_GUARD_M) return null
        val near =
            maxOf(
                minOf(STAR_DUST_NEAR_DEPTH_M, far - STAR_DUST_MIN_BAND_DEPTH_M),
                STAR_DUST_GLASS_GUARD_M,
            )
        return near..far
    }

    /**
     * 一个 Stage 点是否落在这扇窗的**可见视锥**里。
     *
     * 判据分三步（缺一不可）：
     * 1. 点在窗外：玻璃外深度落在 [depthBandM] 区间内（已含半径上限）；
     * 2. 把点沿眼→点射线投回窗面，落在外接矩形 × [STAR_DUST_APERTURE_MARGIN] 内 ——
     *    这就是"从眼睛看过去能穿过这个孔"的定义；
     * 3. 射线不是极贴墙面（`cos > [STAR_DUST_MIN_RAY_COS]`），否则体积退化成一条线。
     *
     * @param pointStageM 待判点（米，Stage）
     */
    fun containsStage(pointStageM: Vec3): Boolean {
        if (!isVisible) return false
        val fromEye = pointStageM - eyeStageM
        val distance = fromEye.length()
        if (distance <= STAR_DUST_DISTANCE_EPSILON_M) return false
        val towardEyeDepth = Vec3.dot(fromEye, window.outwardAxis)
        if (towardEyeDepth <= 0f) return false
        val band = depthBandM(towardEyeDepth / distance) ?: return false
        val beyondGlass = Vec3.dot(pointStageM - window.centerStageM, window.outwardAxis)
        if (beyondGlass < band.start || beyondGlass > band.endInclusive) return false
        // 眼→点的射线打到**窗面**上的交点，再量它相对窗心的横向偏移。
        // 这里不能直接用 `dot(点−眼, 轴)`：窗心本身相对眼睛就有横向偏移，
        // 漏掉 `dot(眼−窗心, 轴)` 会让判据整体随眼平移而错位（走两步星尘就从窗边漏出去）。
        val ratio = planeDepthM / towardEyeDepth
        val intersection = eyeStageM + fromEye * ratio
        val offsetFromCenter = intersection - window.centerStageM
        val lateralU = Vec3.dot(offsetFromCenter, window.rightAxis)
        val lateralV = Vec3.dot(offsetFromCenter, window.upAxis)
        if (abs(lateralU) > window.apertureHalfWidthM * STAR_DUST_APERTURE_MARGIN) return false
        if (abs(lateralV) > window.apertureHalfHeightM * STAR_DUST_APERTURE_MARGIN) return false
        return true
    }

    /**
     * 在视锥内均匀取一个点（米，Stage），供粒子重生用。
     *
     * **先在孔径矩形里取一点、再沿"眼→该点"射线推远**，而不是"窗面点 + 沿法线平移"：
     * 后者在眼睛偏离窗心时会推出孔径（投回窗面落到矩形外），粒子重生后立刻被判出视锥，
     * 形成"一直在重生、永远不在场内"的活锁。
     *
     * 深度沿射线**均匀**取（不是按体积 ∝ d²）：均匀深度是 BUG-0032 #2 的要求 ——
     * 全部粒子在远端出生会成一张薄片推进，条数周期性塌缩。
     *
     * 孔径矩形上取到的点若落在"半径上限压死"的方向上（[depthBandM] 返回 `null`），
     * 就换一个点重试；全部失败时退回窗心方向，保证**永远给得出一颗粒子**。
     *
     * @param random 随机源（与场内其他随机共用，保证同种子可复现）
     */
    fun sampleStagePoint(random: Random): Vec3 {
        repeat(STAR_DUST_SAMPLE_ATTEMPTS) {
            val lateralU = (random.nextFloat() * 2f - 1f) * window.apertureHalfWidthM
            val lateralV = (random.nextFloat() * 2f - 1f) * window.apertureHalfHeightM
            val targetOnGlass =
                window.centerStageM +
                    window.rightAxis * lateralU +
                    window.upAxis * lateralV
            pointAlong(targetOnGlass, random.nextFloat())?.let { return it }
        }
        // 兜底：沿窗心方向的近端。极端斜视下这里仍可能被判出视锥、下一帧再重生一次，
        // 但不会出现"一颗粒子都放不进去"的死循环。
        val centerOnGlass = window.centerStageM
        return pointAlong(centerOnGlass, 0f)
            ?: (
                eyeStageM +
                    (centerOnGlass - eyeStageM) *
                    ((planeDepthM + STAR_DUST_NEAR_DEPTH_M) / planeDepthM)
                )
    }

    /**
     * 沿"眼→窗面上某点"的射线，按分位取一个 Stage 点。
     *
     * @param onGlassStageM 窗面上的一点（米，Stage）
     * @param quantile 在深度区间里的分位 `[0,1]`；0 = 贴玻璃的近端
     * @return 合法点；该方向没有可用体积时为 `null`
     */
    private fun pointAlong(onGlassStageM: Vec3, quantile: Float): Vec3? {
        val offset = onGlassStageM - eyeStageM
        val distance = offset.length()
        if (distance <= STAR_DUST_DISTANCE_EPSILON_M) return null
        val cos = Vec3.dot(offset, window.outwardAxis) / distance
        val band = depthBandM(cos) ?: return null
        val depth = band.start + quantile * (band.endInclusive - band.start)
        // 深度沿射线均匀：放大倍数只由**本射线**的垂直深度决定，不同射线互不影响，
        // 于是"每颗尘埃的轴向速度分量"在全场内仍然一致（BUG-0032 #2 的前提）。
        val along = (planeDepthM + depth) / planeDepthM
        return eyeStageM + offset * along
    }
}

/**
 * 由窗面基底与眼睛位置构造孔径（便宜：一次立体角 + 一次预算）。
 *
 * @param window 窗面基底（含孔径半尺寸）
 * @param eyeStageM 眼睛位置（米，Stage）
 */
fun starDustApertureOf(window: StarDustWindowFrame, eyeStageM: Vec3): StarDustAperture =
    StarDustAperture(eyeStageM = eyeStageM, window = window)

/**
 * 窗面矩形对眼睛张开的立体角（球面度，恒为 0 或正数）。
 *
 * 用 Van Oosterom–Strackee 解析式（IEEE TBME 1983）把矩形拆成两个三角形求和：
 * 精确、`O(顶点数)`、凹形与任意眼位都成立，不需要数值积分。
 * 眼睛落在窗面平面上（`平面深度 ≈ 0`）或窗在背面时返回 0。
 *
 * @param aperture 孔径视锥
 */
internal fun starDustSolidAngle(aperture: StarDustAperture): Float {
    val window = aperture.window
    if (!aperture.isVisible) return 0f
    val halfWidth = window.apertureHalfWidthM * STAR_DUST_APERTURE_MARGIN
    val halfHeight = window.apertureHalfHeightM * STAR_DUST_APERTURE_MARGIN
    val corners =
        listOf(
            Vec3(-halfWidth, -halfHeight, 0f),
            Vec3(halfWidth, -halfHeight, 0f),
            Vec3(halfWidth, halfHeight, 0f),
            Vec3(-halfWidth, halfHeight, 0f),
        ).map { local ->
            window.centerStageM +
                window.rightAxis * local.x +
                window.upAxis * local.y
        }
    var total = 0f
    for (index in 1 until corners.size - 1) {
        total += triangleSolidAngle(aperture.eyeStageM, corners[0], corners[index], corners[index + 1])
    }
    return abs(total)
}

/**
 * 一个三角形对一点的**带符号**立体角（球面度）。
 *
 * ```
 * tan(Ω/2) = a·(b×c) / (|a||b||c| + (a·b)|c| + (a·c)|b| + (b·c)|a|)
 * ```
 *
 * 用 `atan2` 而不是 `atan`：既能保住符号（扇形求和时靠符号抵消），也不会在
 * 分母趋零时跳到另一支。
 *
 * @param eye 观测点（米）
 * @param a 三角形顶点 A（米，世界）
 * @param b 三角形顶点 B（米，世界）
 * @param c 三角形顶点 C（米，世界）
 */
private fun triangleSolidAngle(eye: Vec3, a: Vec3, b: Vec3, c: Vec3): Float {
    val ra = a - eye
    val rb = b - eye
    val rc = c - eye
    val la = ra.length()
    val lb = rb.length()
    val lc = rc.length()
    if (la < 1e-4f || lb < 1e-4f || lc < 1e-4f) return 0f
    val numerator = Vec3.dot(ra, Vec3.cross(rb, rc))
    val denominator =
        la * lb * lc +
            Vec3.dot(ra, rb) * lc +
            Vec3.dot(ra, rc) * lb +
            Vec3.dot(rb, rc) * la
    return 2f * atan2(numerator, denominator)
}

/**
 * 立体角 → 光条预算（条）。
 *
 * ```
 * N = clamp(round(ρ · Ω), MIN, MAX)
 * ```
 *
 * 三个数都是有实测依据的，改任何一个都要重跑 `StarDustApertureTest` 与本表的推导：
 *
 * | 常量 | 值 | 依据 |
 * | --- | --- | --- |
 * | 密度 ρ | [STAR_DUST_STREAK_DENSITY_PER_SR] = 215 条/sr | 由默认房间整墙窗反推：实测可见 141 条 / Ω=0.663 sr ≈ 213 |
 * | 上限 | [MAX_STREAKS_PER_WINDOW] = 160 条 | 640 顶点 ≈ 6–8 ms，一帧只能喂一扇窗 |
 * | 下限 | [STAR_DUST_MIN_STREAKS_PER_WINDOW] = 40 条 | 美术下限：0.5 m 舷窗 4.6 m 外按物理只该有 2 条，看不出"在飞" |
 *
 * @param solidAngleSr 窗面立体角（球面度）；≤ 0 时返回 0（看不见就没有星尘）
 */
fun starDustStreakBudget(solidAngleSr: Float): Int {
    if (!(solidAngleSr > 0f) || !solidAngleSr.isFinite()) return 0
    val raw = solidAngleSr * STAR_DUST_STREAK_DENSITY_PER_SR
    return raw.roundToInt().coerceIn(STAR_DUST_MIN_STREAKS_PER_WINDOW, MAX_STREAKS_PER_WINDOW)
}

/**
 * 每立体角的光条数（条/sr）。
 *
 * 观感的不变量是这个数，不是"每窗多少条"。215 由默认房间的整墙窗反推
 * （模拟器实测可见 141 条 / 0.663 sr ≈ 213），取整后让大窗观感**一字不改**：
 * 新预算 143 条 vs 旧实测可见 141 条，差 1.4%，人眼分辨不出。
 */
const val STAR_DUST_STREAK_DENSITY_PER_SR = 215f

/**
 * 单窗光条下限（条）。
 *
 * 40：默认房间的六扇观察舷窗（0.12–0.25 m²、2.4–4.6 m）按面积算只有 2–12 条，
 * 那是"窗里几乎什么都没有"。40 条才能读出"在动"。**这 40 条是明确承认的物理让步**，
 * 不是算出来的值 —— 想让小窗也严格守密度，把它改成 1 即可（回归测试会一起失败）。
 */
const val STAR_DUST_MIN_STREAKS_PER_WINDOW = 40

/**
 * 视锥在玻璃之外延伸的深度（米）。
 *
 * 3.0：默认房间窗到对墙约 3–5 m，给到 3.0 已有足够纵深；再深只是把同样的粒子摊薄
 * （粒子数按预算分配，体积越大每立方米越稀），并让远处光条缩成点。
 */
const val STAR_DUST_APERTURE_DEPTH_M = 3.0f

/**
 * 星尘离眼睛的**最远半径**（米）。
 *
 * 8.5 = `0.85 × 默认天球半径 10 m`：近场尘埃必须留在这层"无限远"替身以内，
 * 越过去就变成"画在星星背后的尘埃"。
 *
 * ## 为什么必须有这个上限（BUG-0042）
 *
 * 玻璃外深度是沿**墙法线**量的，而玩家看的是**沿射线的远近**：
 *
 * ```
 * 沿射线距离 = (垂直距离 + 玻璃外深度) / 垂直距离 × 眼到玻璃的距离
 * ```
 *
 * 贴墙斜视时垂直距离只有 0.15–0.4 m，放大倍数 4–19 倍 ⇒ 3 m 的深度上限被放大成
 * **8–27 m**，光条全部越出网格包围盒、也越出天球，画面上是"窗内一条都没有"。
 *
 * ## 为什么是 8.5 而不是 6
 *
 * 远墙（整墙风挡离眼 4.6 m）要求"玻璃外 0.8 m"⇒ 半径至少 5.4 m，加孔径横向张开
 * 到角落已是 7 m；6 m 会把风挡四角整块裁掉。8.5 m 同时满足"风挡四角有尘埃"
 * 与"不越过天球"。
 *
 * ## 什么时候不生效
 *
 * 窗离眼超过约 8.3 m 时，`maxRadiusM` 内连"贴着玻璃"的体积都没有。那时该窗**不重生粒子**
 * （见 [StarDustAperture.depthBandM]），这是刻意选的硬边界：宁可远墙的窗没有星尘，
 * 也不再把近场尘埃画到天球之外。当前房间最远的窗（整墙风挡）约 4.6 m，离这条边界还有余量。
 */
const val STAR_DUST_APERTURE_MAX_RADIUS_M = 8.5f

/**
 * 玻璃外深度区间的**最小厚度**（米）。
 *
 * 0.6：半径上限逼近时，近深会被往下压以保证这段厚度（见 [StarDustAperture.depthBandM]）。
 * 取"一个拖尾长度"量级，避免贴墙斜视时粒子全挤在同一层。
 */
const val STAR_DUST_MIN_BAND_DEPTH_M = 0.6f

/**
 * 射线与窗外方向点积的下限。
 *
 * 0.10 ≈ 与墙面夹角 84°。再斜的射线对应的体积退化成一条线（`1/cos` 发散），
 * 让它不参与重生比给它一个畸形体积更稳。
 */
const val STAR_DUST_MIN_RAY_COS = 0.10f

/**
 * 玻璃外深度的**最小护带**（米）。
 *
 * 0.15：极端斜视时近深会被压到这里（见 [StarDustAperture.depthBandM]）。它必须显著大于
 * 光条半宽（最远 8.5 m 处约 0.023 m）与玻璃厚度，才能保证光条不会戳进窗内。
 */
const val STAR_DUST_GLASS_GUARD_M = 0.15f

/** 距离判零用（米）：小于它的点在方向归一化时会放大误差。 */
const val STAR_DUST_DISTANCE_EPSILON_M = 1e-4f


/** 重生取点的最大重试次数：极端斜视时孔径边缘的方向可能没有可用体积。 */
const val STAR_DUST_SAMPLE_ATTEMPTS = 6

/**
 * 视锥横向外扩系数。
 *
 * 1.15：拖尾从头向尾延伸，头部刚好落在孔径外的光条尾部仍在孔径内 —— 外扩保证
 * 这部分不被裁掉；同时给眼眶转动留一点余量。再大就会把孔外的粒子烘进来（白费顶点）。
 */
const val STAR_DUST_APERTURE_MARGIN = 1.15f

/**
 * 眼到窗面的最小深度（米）：低于它就按它算，避免比例因子爆掉。
 *
 * 0.15：贴到玻璃上时玩家也看不到窗外，这个值只是数值保护。
 */
const val STAR_DUST_APERTURE_MIN_PLANE_DEPTH_M = 0.15f
