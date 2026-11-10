package com.spacetraveler.lighting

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
