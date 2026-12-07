package com.spacetraveler.surface

import kotlin.math.sqrt

/**
 * 远景雾化（**空气透视** / aerial perspective）的距离曲线 —— 与
 * [AerialPerspective]（"眼到云带中面"那段空气的 α）**不是同一件事**，故分开：
 *
 * | | 这个对象 | [AerialPerspective] |
 * | --- | --- | --- |
 * | 算的是 | 地表片元"离得多远就洗成天空色" | 天空薄片"云前面压了多厚一层空气" |
 * | 输入 | 该点到眼的距离 + 本带视距 | 仰角 + 大气剖面 + 云带高度 |
 * | 用在哪 | 陆地片元（[SurfaceColorizer]）与水面（[WaterShading]） | `AirDomeMesh` 顶点 α |
 *
 * ## 为什么按"本带视距"而不是绝对米数
 *
 * 同一条曲线要能用在 1 km 宽的 T3 地形块上，也能用在 2000 km 宽的 T2 曲壳带上：
 * 绝对米数（比如"2 km 起雾"）在高轨视角下等于没有雾，在贴地视角下等于整屏糊成一片。
 * 所以起点与饱和点都写成**本带视距的比例** —— 远处永远是"视距的那一头"。
 *
 * ## 档位
 *
 * 曲线是纯函数（JVM 可测）。它与真实大气的**光学厚度积分**不是一回事
 * （不给高度剖面、不给方向依赖），属于"观感对标"；要做物理版时替换 [shareOf]
 * 的实现即可，调用点不用动。
 */
object DistanceHaze {

    /**
     * 雾开始出现的视距比例：0.55 —— 与 `SurfaceColorizer` 的历史值同一个数。
     *
     * 保留 55% 的理由是"近景一格不变"：视野里一半以上的地表仍是本来的颜色，
     * 雾只作用在远处那一圈，T3 贴地时不会把脚下的地形也糊掉。
     */
    const val START_FRACTION: Double = 0.55

    /**
     * 雾完全饱和的视距比例：1.0 —— 视距尽头（地平线 / 本带边界）与天空同色。
     *
     * 取 1.0 而不是更早，是为了让地平线本身仍是可见的过渡，而不是一整片纯色。
     * 超过 1.0 的距离按 1 处理（远处钳在天空色，不能继续变亮）。
     */
    const val FULL_FRACTION: Double = 1.0

    /**
     * 雾的占比。
     *
     * @param distanceM 该点离眼睛的距离（米；负值按 0 处理）
     * @param viewDistanceM 本带视距（米；`<= 0` 表示**不雾化**，返回 0）
     * @return 0 = 本来的颜色，1 = 完全是天空色；中间是 `smoothstep` 平滑过渡
     */
    fun shareOf(distanceM: Double, viewDistanceM: Double): Double {
        if (!(viewDistanceM > 0.0) || !viewDistanceM.isFinite()) return 0.0
        if (!(distanceM > 0.0)) return 0.0
        val start = viewDistanceM * START_FRACTION
        val full = (viewDistanceM * FULL_FRACTION).coerceAtLeast(start + 1.0)
        if (distanceM >= full) return 1.0
        if (distanceM <= start) return 0.0
        val t = (distanceM - start) / (full - start)
        // smoothstep：两端导数为 0，雾边看不出一条"开始起雾"的直线
        return t * t * (3.0 - 2.0 * t)
    }

    /**
     * 眼到**地平线**的距离（米）：T2 把本带视距取成它。
     *
     * 几何：从高度 `h` 看半径 `R` 的球，切线长 `d = sqrt((R+h)² − R²)`。
     * 8 km 眼高、地球半径 ⇒ 约 319.6 km；223 km 眼高 ⇒ 约 1 690 km。
     *
     * 为什么不用"窗跨"或"纹素地距"：两者随高度连续变化，做分母会让同一片海的雾
     * 在窗心与窗边不一样浓。地平线距离只随**眼高**变，一帧之内是常量。
     *
     * @param radiusM 天体半径（米）
     * @param eyeAltitudeM 眼高（米，相对求交球面；负值按 0 处理）
     * @return 地平线距离（米）；参数非法时返回 0（= 不雾化）
     */
    fun horizonDistanceM(radiusM: Double, eyeAltitudeM: Double): Double {
        if (!(radiusM > 0.0) || !radiusM.isFinite()) return 0.0
        val altitude = eyeAltitudeM.coerceAtLeast(0.0)
        if (!altitude.isFinite()) return 0.0
        val eyeDistance = radiusM + altitude
        return sqrt((eyeDistance * eyeDistance - radiusM * radiusM).coerceAtLeast(0.0))
    }
}
