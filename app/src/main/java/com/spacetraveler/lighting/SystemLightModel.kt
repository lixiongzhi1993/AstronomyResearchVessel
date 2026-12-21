package com.spacetraveler.lighting

import com.spacetraveler.celestial.photometry.SunAngularSize
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.kelvinToRgb
import kotlin.math.max

/**
 * **中央恒星 → 舱内平行光**的换算（纯函数，可脱机单测）。
 *
 * ## 为什么要这一层
 *
 * 舷窗窗框与玻璃早就是 `PhysicallyBasedMaterial`（`FrameMaterialPalette`），
 * 但场景里**没有光源**：PBR 反照率不会被照亮，所以那两处只能靠 `emissive = 0.04`
 * 的兜底保住轮廓 —— 结果是"窗框永远一样亮、看不出光从哪来"。
 * `DirectionalLightComponent` 补上这一盏灯之后，"恒星是这个系统的光源"才落到
 * 房间里的实体上（而不只是窗外的圆盘）。
 *
 * ## 亮度为什么不是 `1/d²`
 *
 * 物理辐照度是 `L/d²`，但在 0.05 AU（恒星附近）它是 1 AU 的 400 倍：
 * 直接喂给材质会把窗框打成纯白一片；而在 30 AU（海王星）它又小到 0.001，
 * 窗框会变成全黑（`emissive` 那点兜底撑不住"看得见窗框"）。
 * 所以过一条**饱和曲线** `I = MAX · x/(x+1)`：近处收敛到 [MAX_INTENSITY]、
 * 远处保留可读的下限 [MIN_INTENSITY]，中间段与 `1/d²` 同形。
 *
 * ## 色温
 *
 * 颜色按黑体拟合（与窗外那颗星同一个 [kelvinToRgb]），再**归一化到峰值 1**：
 * 亮度只由强度决定，换色温不该顺带改亮度（否则蓝星会把房间压暗，看起来像"灯坏了"）。
 */
object SystemLightModel {
    /** 窗法线朝舱内。背光时无溢光，正对恒星时附加发光强度上限为 0.12。 */
    fun windowSpill(intoRoom: Vec3, toStar: Vec3?, intensity: Float): Float {
        if (toStar == null || intensity <= 0f || !intensity.isFinite()) return 0f
        val incidence = (-Vec3.dot(intoRoom, toStar)).coerceIn(0f, 1f)
        val flux = kotlin.math.sqrt((intensity / MAX_INTENSITY).coerceIn(0f, 1f))
        return incidence * flux * 0.12f
    }

    /**
     * 强度上限（引擎的**物理级**光度单位）。
     *
     * ## 单位不是 0–1，这一点踩过坑
     *
     * 最初按"相对亮度"把产品值定成 0.22–2.4。2026-11-08 在模拟器上开关这盏灯、
     * 逐像素比对整帧：**平均差 0.005 / 最大 2**（等于完全不可见）。
     * 改成一条调试指令扫描强度后才看清量级：200 才有可见变化，1000 之后画面基本饱和。
     * 官方《动态光照》示例给立方体打光用的是 `DirectionalLightComponent(Color4.WHITE, 2000f)`，
     * 与实测的"千级"完全一致。
     *
     * 4000 = 1 AU 阳光的 2 倍：0.3 AU 以内收敛到这个值，避免近星时数值继续飙
     * （画面本来就已经全白，多给只是让参数失真）。
     */
    const val MAX_INTENSITY = 4_000f

    /**
     * 强度下限（引擎光度单位）。
     *
     * 200：实测在 200 时窗框 / 舱壁的受光变化已经"看得出但很轻"（整帧平均差 5.9、
     * 48% 像素有变化），正好是"远处只剩一点方向感"的观感。
     * 它是**可读性下限**，不是物理量：30 AU 处阳光实际只有 1 AU 的 1/900，
     * 但真按物理走，窗框会暗到看不出光从哪来。
     */
    const val MIN_INTENSITY = 200f

    /**
     * **1 AU、1 太阳光度**处的强度。
     *
     * 2000 直接对齐官方《动态光照》示例的量级（那里的示例值就是 2000f）。
     * 与 [MAX_INTENSITY] 一起固定饱和曲线的两个端点：
     * `I = MAX · x/(x+1)`，`x = L/d²`，x = 1 时正好 `MAX/2 = 2000`…
     * 所以这里再单独覆盖一次 1 AU 的读数会与曲线冲突 —— 见 [intensityOf] 的实现：
     * 曲线用 [MAX_INTENSITY] 与 [KNEE_IRRADIANCE]，本常量只作为注释里的锚点与测试口径。
     */
    const val REFERENCE_INTENSITY_AT_ONE_AU = 2_000f

    /**
     * 饱和曲线的拐点（× 太阳光度）。
     *
     * 取 1：1 AU 处 x = 1，压缩比 0.5。与 [MAX_INTENSITY] 相乘正好是 2000，
     * 即 [REFERENCE_INTENSITY_AT_ONE_AU] —— 两者必须由同一条公式给出，不能各写各的。
     */
    private const val KNEE_IRRADIANCE = 1.0

    /**
     * 由中心天体的光度与船到它的距离算出平行光强度。
     *
     * @param luminositySolar 中心天体光度（太阳光度）；非正或非有限 → 0（关灯）
     * @param distanceAu 船到中心天体距离（AU）；非正或非有限 → 0（关灯）
     * @return 强度（[MIN_INTENSITY]–[MAX_INTENSITY]；退化输入返回 0 = 不画光）
     */
    fun intensityOf(luminositySolar: Double, distanceAu: Double): Float {
        if (!luminositySolar.isFinite() || luminositySolar <= 0.0) return 0f
        if (!distanceAu.isFinite() || distanceAu <= 0.0) return 0f
        val irradiance = luminositySolar / (distanceAu * distanceAu)
        val compressed = irradiance / (irradiance + KNEE_IRRADIANCE)
        val intensity = (MAX_INTENSITY * compressed).toFloat()
        return intensity.coerceIn(MIN_INTENSITY, MAX_INTENSITY)
    }

    /**
     * 中心天体在船上看到的**视半角**（度）。
     *
     * 舱内光的"自适应"与"补光"都按这个角走：它同时是"恒星在窗里有多大"和
     * "人眼被照到什么程度"的同一个量，一处算清，两处共用（BUG-0057 的老账）。
     *
     * 2026-11-28（V7）：公式搬到 [`SunAngularSize`]（三带唯一的角径来源），这里只做
     * "太阳半径 → AU"的换算与委托。**由 `atan` 改成 `asin`**：球体的视半角是
     * `asin(R/d)`（切点几何），两者在 `R/d ≤ 0.01` 时差 < 1e-4%（1 AU、10 AU 都一样），
     * 只在贴脸（`d` 接近 `R`）时拉开 —— `2R` 处 atan 给 26.6°、asin 给 30°。
     *
     * @param radiusSolar 中心天体半径（太阳半径）；非正 / 非有限 → 0（当作点光源）
     * @param distanceAu 船到中心天体的距离（AU）；非正 / 非有限 → 0
     * @return 视半角（度，0–90）
     */
    fun apparentHalfAngleDeg(radiusSolar: Double, distanceAu: Double): Float {
        if (!radiusSolar.isFinite() || radiusSolar <= 0.0) return 0f
        if (!distanceAu.isFinite() || distanceAu <= 0.0) return 0f
        val ratio = radiusSolar * AU_PER_SOLAR_RADIUS / distanceAu
        if (!ratio.isFinite()) return 0f
        return SunAngularSize.halfAngleDegreesOfRatio(ratio)
    }

    /**
     * "整颗恒星是一盏灯"的**补光份额**（占主光强度的比例）。
     *
     * ## 为什么要补光
     *
     * 只有一盏平行光时，房间的明暗完全由主光方向决定：恒星在 1 AU 和贴到 0.02 AU，
     * 窗框上的明暗**一模一样**（平行光与距离无关）。但那两种情况下窗外是
     * "0.27° 的一个点"和"占满整扇窗的一片亮面"，房间不该长得一样 ——
     * 后者会把光从窗口整面散进来，背光侧也是亮的。
     *
     * 平台只有 `DirectionalLightComponent`（没有面光源 / 环境光，KB C42 同一族），
     * 所以用一盏**反向的弱平行光**近似"窗口那片大发光面经房间反弹后的补光"：
     * 主光照向房间内，补光从玩家背后照向窗口 —— 正好填平主光打不到的背面。
     *
     * 份额按**立体角**（∝ sin²θ，用 sin θ 线性插值即可）从 0 升到
     * [FILL_MAX_SHARE]：0.27°（1 AU）时是 0，12° 以上到顶。
     * 这个量是观感参数，不是物理量：真实反弹比它复杂得多，这里只要
     * "贴脸时房间不再是单侧硬光"。
     *
     * @param halfAngleDeg 中心天体视半角（度），见 [apparentHalfAngleDeg]
     * @return 0–[FILL_MAX_SHARE]
     */
    fun fillShareOf(halfAngleDeg: Float): Float {
        if (!halfAngleDeg.isFinite() || halfAngleDeg <= 0f) return 0f
        val sinTheta = kotlin.math.sin(Math.toRadians(halfAngleDeg.toDouble())).toFloat()
        val t = ((sinTheta - SIN_FLOOR) / (SIN_FULL - SIN_FLOOR)).coerceIn(0f, 1f)
        return FILL_MAX_SHARE * t
    }

    /** 补光份额的上限。0.28：贴脸时背光侧亮度约为向阳侧的 1/4，读起来像"整窗在发光的房间"。 */
    private const val FILL_MAX_SHARE = 0.28f

    /** 补光开始出现的 sinθ（≈0.5°）：1 AU 的恒星（0.27°）还只是"一个点"，不该有补光。 */
    private val SIN_FLOOR = kotlin.math.sin(Math.toRadians(0.5)).toFloat()

    /** 补光到顶的 sinθ（≈12°）：再大就只是"更满的窗"，补光不必继续涨。 */
    private val SIN_FULL = kotlin.math.sin(Math.toRadians(12.0)).toFloat()

    /** 1 太阳半径 = 多少 AU（IAU 2015 标称值）。 */
    private const val AU_PER_SOLAR_RADIUS = 0.004650467

    /**
     * 中心天体的色温 → 光色（峰值归一化到 1）。
     *
     * @param temperatureK 有效温度（K）；非有限或 ≤ 0 返回暖白（[FALLBACK_COLOR]）
     * @return `(red, green, blue)`，每个分量 0–1，最大分量恒为 1
     */
    fun colorOf(temperatureK: Double): Triple<Float, Float, Float> {
        if (!temperatureK.isFinite() || temperatureK <= 0.0) return FALLBACK_COLOR
        val (red, green, blue) = kelvinToRgb(temperatureK.toFloat())
        val peak = max(red, max(green, blue))
        if (!peak.isFinite() || peak <= 1e-4f) return FALLBACK_COLOR
        return Triple(red / peak, green / peak, blue / peak)
    }

    /**
     * 退化输入用的光色（暖白）。
     *
     * 只在色温读不出来时使用：冷白 / 纯白会让"房间暗下来"看起来像渲染错误，
     * 暖白最接近人眼对"舱内灯"的预期。
     */
    private val FALLBACK_COLOR = Triple(1f, 0.94f, 0.86f)
}
