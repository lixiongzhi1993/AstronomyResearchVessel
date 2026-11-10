package com.spacetraveler.universe

import kotlin.math.sqrt

/**
 * 行星圆面的**昼夜相位**（纯函数）：把"恒星从哪边照过来"算成圆面每个顶点的亮度系数。
 *
 * ## 为什么必须自己算，而不是挂一盏 PBR 灯
 *
 * 行星在窗外是一张**朝眼睛的公告板**（`BodyImpostorMesh`），它的表面法线全指向眼睛、
 * 几何上是个平面。真实光照系统照上去会得到"一张被均匀照亮的纸"，读不出昼夜线；
 * 而画成真球又太贵（0.01° 张角的天体不需要 5 000 面）。
 * 所以把球面法线**解析地**还原到每个顶点上：圆面归一化偏移 `(u, v)` 处，
 * 球面法线是 `u·T + v·B − √(1−u²−v²)·V`（`T`/`B` 是切平面基，`V` 是眼睛→行星方向）。
 *
 * ## 相位只由三个点积决定
 *
 * `n · L = u·(T·L) + v·(B·L) − w·(V·L)`，其中 `L` 是**行星→恒星**的单位方向
 * （天球坐标）。所以本对象只需要三个点积，不碰坐标系、不碰 SDK，可以脱离模拟器单测。
 *
 * ## 为什么留一层环境光
 *
 * 全黑的夜面在星点背景上会"缺一块"（星点透过来，看起来像被咬掉了）。
 * [NIGHT_AMBIENT] 给夜面一点残余，读起来是"背光面"而不是"洞"。
 */
object PlanetPhase {

    /**
     * 夜面残余亮度（0–1）。
     *
     * 0.06：在 8 位色深里约 15 级，星点背景（约 0–40 级）之下仍能分辨出圆面轮廓，
     * 再高（>0.15）满相与半相的差别就被抬平了，读不出"哪边被照亮"。
     */
    const val NIGHT_AMBIENT = 0.06f

    /**
     * 圆面上某一点的亮度系数（0–1，乘到天体基色上）。
     *
     * @param offsetU 归一化偏移（圆面内 `u²+v² ≤ 1`；`1` = 圆面边缘），沿切平面 `T`
     * @param offsetV 同上，沿切平面 `B`
     * @param starDotTangent `T · L`（`L` = 行星→恒星单位方向）
     * @param starDotBitangent `B · L`
     * @param starDotView `V · L`（`V` = 眼睛→行星单位方向）
     * @param ambient 夜面残余亮度（一般传 [NIGHT_AMBIENT]）
     * @return 亮度系数；`ambient` = 完全背光，`1` = 正对恒星
     */
    fun brightnessAt(
        offsetU: Float,
        offsetV: Float,
        starDotTangent: Float,
        starDotBitangent: Float,
        starDotView: Float,
        ambient: Float = NIGHT_AMBIENT,
    ): Float {
        // 圆面外的顶点属于**光晕**：把偏移压回圆面边缘再取值。
        // 这样光晕的明暗等于它那一侧**临边**的明暗 —— 夜面外侧不会留一圈发亮的环
        // （先用 w=0 直算会让光晕的亮度随偏移线性增长，看起来像行星套了个亮圈）。
        val squared = offsetU * offsetU + offsetV * offsetV
        val u: Float
        val v: Float
        if (squared > 1f) {
            val inv = 1f / sqrt(squared)
            u = offsetU * inv
            v = offsetV * inv
        } else {
            u = offsetU
            v = offsetV
        }
        val facing = sqrt((1f - (u * u + v * v)).coerceIn(0f, 1f))
        val lit = u * starDotTangent + v * starDotBitangent - facing * starDotView
        val clampedAmbient = ambient.coerceIn(0f, 1f)
        return clampedAmbient + (1f - clampedAmbient) * lit.coerceIn(0f, 1f)
    }

    /**
     * 被恒星照亮的面积比例（0–1）：1 = 满相（"满月"），0 = 纯背光（"新月"）。
     *
     * 相位角 `θ`（行星处看恒星与看飞船的夹角）满足 `cos θ = V · L`，
     * 照亮比例 = `(1 + cos θ) / 2 = (1 − V·L) / 2`。
     *
     * @param starDotView `V · L`（眼睛→行星 · 行星→恒星）
     */
    fun illuminatedFraction(starDotView: Float): Float =
        ((1f - starDotView) * 0.5f).coerceIn(0f, 1f)
}
