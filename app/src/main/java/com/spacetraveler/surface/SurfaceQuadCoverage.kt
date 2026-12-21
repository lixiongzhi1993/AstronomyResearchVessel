package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.WindowViewport
import kotlin.math.acos

/**
 * **逐像素窗面四边形**（T2 那套 `planetSurface` 着色器）能不能安全接管一颗远处天体。
 *
 * ## 为什么需要这条判据（ADR-0026）
 *
 * 四边形是**不透明的**：它把窗面范围内每一个像素都画掉。近地表时这是对的
 * （窗外本来全是地表 / 天空），但从轨道看一颗**没铺满窗**的天体时，
 * 圆面外面的像素会被画成 `psSky` 的一条假大气渐变，把星空糊掉。
 *
 * 所以四边形只在**圆面铺满整窗**时接管：那时窗内每个像素都落在天体上，
 * 不存在"该显示背景"的像素，也就不需要 alpha（材质是 `OPAQUE`，
 * 换 `TRANSPARENT` 在部分配置下整张图静默失效，见 KB 06 §4.0.3）。
 *
 * ## 判据的推导
 *
 * 设天体圆心偏离窗法线 `offAxis`，窗内任意方向的偏离上限是 `windowAngle`
 * （四个窗角里最大的那个）。三角形不等式给出：
 *
 * ```
 * 窗内所有方向 u：angle(u, 天体中心) ≤ windowAngle + offAxis
 * ```
 *
 * 只要天体**物理半角** ≥ 这个和（再留一点余量），圆面就盖住整窗。
 * 上式是**充分条件**、不是必要条件（角上会浪费一点），但它是纯几何、可 JVM 单测，
 * 且方向永远偏保守 —— 宁可晚一点接管，也不要在窗里糊掉星空。
 *
 * ## 线程与依赖
 *
 * 纯函数，无 SDK 类型、无状态：只在组合根每帧调一次，也可在单测里随便跑。
 * 坐标一律 **Stage**（原点在玩家脚下、Y 向上、−Z 为正前方），单位米 / 度。
 */
object SurfaceQuadCoverage {

    /**
     * 判据余量（度）。
     *
     * 0.5° 覆盖三件小事：① 云壳顶在固体半径之上约 13 km（地球 ≈ 0.12° 的角）；
     * ② 窗角与天体圆面都是"刚好贴住"的极限情形，浮点误差会让边缘露出 1 px 背景；
     * ③ 天体角径的读数本身按 float 传递。再大就会明显推迟接管（每度 ≈ 2000 km 高度）。
     */
    const val SAFETY_MARGIN_DEG = 0.5

    /**
     * 窗内方向偏离**窗外法线**的最大角（度）：四个窗角里最大的那个。
     *
     * 用逐角点求解而不是 `atan(hypot(w,h)/d)`：后者假定眼睛正好在窗法线上，
     * 玩家侧移 0.5 m 就会偏差好几度（舷窗半宽 0.6 m 时更明显）。
     *
     * @param viewport 窗面（`centerM` 为窗心，`halfWidthM/halfHeightM` 为半尺寸）
     * @param eyeM 眼睛位置（Stage，米）
     * @return 最大偏离角（度）；眼睛正好落在窗面上时返回 90°（任何天体都盖不满，永不接管）
     */
    fun maxWindowAngleDeg(viewport: WindowViewport, eyeM: DoubleVec3): Double {
        // `normalAxis` 指向**房间内侧**（见 `WindowViewport` 的注释），窗外方向是它的反向
        val outward = -viewport.normalAxis
        var maxDegrees = 0.0
        for (cornerU in 0..1) {
            for (cornerV in 0..1) {
                val corner = viewport.planePointAt(cornerU.toDouble(), cornerV.toDouble())
                val toCorner = corner - eyeM
                val length = toCorner.length()
                if (length < MIN_EYE_TO_WINDOW_M) return MAX_ANGLE_DEG
                val cos = (toCorner.dot(outward) / length).coerceIn(-1.0, 1.0)
                val degrees = Math.toDegrees(acos(cos))
                if (degrees > maxDegrees) maxDegrees = degrees
            }
        }
        return maxDegrees
    }

    /**
     * 天体中心偏离窗外法线的角（度）。
     *
     * @param viewport 窗面
     * @param stageDirection 眼 → 天体中心的单位方向（Stage）
     */
    fun offAxisDeg(viewport: WindowViewport, stageDirection: DoubleVec3): Double {
        val outward = -viewport.normalAxis
        val unit = stageDirection.normalized()
        if (unit.lengthSquared() < 0.5) return MAX_ANGLE_DEG
        val cos = unit.dot(outward).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cos))
    }

    /**
     * 让四边形安全接管所需的**最小物理半角**（度）。
     *
     * @param offAxisDeg 天体偏心角（度，见 [offAxisDeg]）
     * @param windowAngleDeg 窗内最大偏离角（度，见 [maxWindowAngleDeg]）
     * @param marginDeg 判据余量（度），默认 [SAFETY_MARGIN_DEG]
     */
    fun requiredHalfAngleDeg(
        offAxisDeg: Double,
        windowAngleDeg: Double,
        marginDeg: Double = SAFETY_MARGIN_DEG,
    ): Double = offAxisDeg + windowAngleDeg + marginDeg

    /**
     * 判据本体：这个天体够不够大，能盖住整窗。
     *
     * @param halfAngleDegrees 天体**物理**半角（度，`asin(R/d)`，不截断）
     */
    fun covers(offAxisDeg: Double, windowAngleDeg: Double, halfAngleDegrees: Double): Boolean =
        halfAngleDegrees >= requiredHalfAngleDeg(offAxisDeg, windowAngleDeg)

    /** 眼睛到窗面的距离下限（米）：比这更近时视角趋近 180°，判据失去意义。 */
    private const val MIN_EYE_TO_WINDOW_M = 0.05

    /** 退化的最大角（度）：等同于"怎么都盖不满"。 */
    private const val MAX_ANGLE_DEG = 180.0
}
