package com.spacetraveler.surface

import com.spacetraveler.celestial.photometry.SunAngularSize

/**
     * 地面天空里的**太阳盘**（Phase 2.2：太阳在天体表面的直射光斑）。
     *
     * ## 它补上什么
     *
     * 贴地时大气穹顶只给出「地平线亮带 + 天顶暗色」（[AtmosphereSky]），窗外没有太阳本体。
     * 巡航段那个亮斑（`showStarGlare`）用的是**巡航天球系**的方向；贴地时天球被切到当地
     * ENU 基（`GroundSkyOrientation.rotation` 的 `BodyFromSky` 叙事姿态），两个方向对不上号，
     * 于是太阳亮斑不会出现在它该在的天空位置。
     *
     * 本对象给的是「太阳在 ENU 天球上的物理张角 + 随高度角起落的亮度」，由组合根把太阳方向
     * 投到 ENU（`sunDirectionBody` 与 [SurfaceFrame] 的 `east/north/up` 做点积），再交给一个
     * 加法公告板画在天空 / 云穹顶之外。
     *
     * ## 单位约定
     *
     * - [HALF_ANGLE_DEG]：半角（度）。`0.266°` = 太阳在 1 AU 处的物理半角，全角 `0.53°`。
     * - [brightness]：亮度随 `sin(太阳仰角)`（[AtmosphereSky.sunUp] 的结果）起落，地平线以下为 0。
     *   太阳盘是**光球本身**，与有没有大气无关（月球白昼照样有太阳盘，只是没有散射天光），
     *   所以这里不接收 `hasAtmosphere`。
     */
object SunDisk {

    /**
     * 太阳在 **1 AU** 处的物理半角（度）：全角 0.53°。
     *
     * ## 2026-11-28（V7）：这是**参考值**，不是产品路径的固定角径
     *
     * 旧版把它当"太阳盘尺寸"直接传给 `showSunDisk`，于是火星（1.52 AU）的太阳
     * 也被画成 0.53° 全角（物理 0.35°，大 52%）。
     * 现在三带都按天体到主星的实际距离现算（[com.spacetraveler.universe.SunAngularSize]），
     * 这个常量只留给单测与"没有星体距离时的兜底"，数值直接复用同一份常量，不再抄一遍。
     */
    const val HALF_ANGLE_DEG = SunAngularSize.HALF_ANGLE_AT_ONE_AU_DEG

    /** 太阳盘基色（线性光 0–1）：与恒星外观基色同一档的暖白（`1.00/0.93/0.88`）。 */
    const val DISK_COLOR_RED = 1.00f
    const val DISK_COLOR_GREEN = 0.93f
    const val DISK_COLOR_BLUE = 0.88f

    /**
     * 亮度淡入带（`sin(仰角)` 单位）：约 3° 仰角内从 0 涨到满亮。
     *
     * 取 0.05（≈ `asin(0.05)` 约 2.9°）而不是 0：太阳盘在贴近地平线时会因为大气折射
     * 变得又红又暗，但本平台没有地平线折射，这里只是让它别在地平线上「啪」地一下消失，
     * 用一小段平滑带过渡。真空中这段会更锐，但视觉上给一小段过渡更稳。
     */
    private const val FADE_UP = 0.05

    /**
     * 太阳盘亮度（0–1）：随太阳高度角起落，地平线以下归零。
     *
     * @param sunUp [AtmosphereSky.sunUp] 的结果（`sin(仰角)`，`[-1, 1]`）
     * @return 亮度；`sunUp ≤ 0`（太阳在地平线以下）时为 0
     */
    fun brightness(sunUp: Double): Float {
        if (sunUp <= 0.0) return 0f
        // smoothstep：两端斜率为 0，避免在淡入带首尾各留一道折痕
        val position = (sunUp / FADE_UP).coerceIn(0.0, 1.0)
        val smooth = position * position * (3.0 - 2.0 * position)
        return smooth.toFloat()
    }
}
