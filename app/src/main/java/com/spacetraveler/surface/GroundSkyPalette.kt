package com.spacetraveler.surface

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.SurfaceClimate

/**
 * 地面天空（地平线以上那一片）的**白昼色**，按气候档给（线性光，0–1）。
 *
 * ## 为什么必须按气候给（缺陷 2026-11-18）
 *
 * 天空色原本是一份常量 [AtmosphereSky.DAY_SKY] = 地球蓝 `(0.52, 0.62, 0.78)`，
 * 同时被三处消费：地形块的片元雾、CPU 顶点色雾、地面天空穹顶。于是**火星落地后
 * 整个画面被地球蓝压成冷色**：2026-11-18 模拟器实测，同一颗火星在 T1 圆面是
 * RGB(183, 113, 78)（锈红，正确），贴地 6 m 的窗区却是 RGB(98, 114, 133)、
 * `R − B = −35.5`（偏蓝）。用户原话是"陆地看起来是一块块绿色贴图块"。
 *
 * 根因不是"雾太浓"，而是**雾的饱和色选错了天体**：雾把远处地面拉向天空色，
 * 天空色是地球蓝，地面就被拉成青绿色。所以修法是把天空色变成"每颗天体自己的"。
 *
 * ## 取值依据
 *
 * 每一档都按"这颗天体上空的尘埃 / 云顶在日光下的颜色"取，写在 sRGB 里便于对照，
 * 代码里给线性值：
 *
 * | 档 | sRGB | 线性 | 依据 |
 * | --- | --- | --- | --- |
 * | [SurfaceClimate.TEMPERATE] | (190, 207, 227) | (0.52, 0.62, 0.78) | 地球白昼地平线附近的天光；**与旧常量逐值相同**，类地行星的画面不因这次改动变化 |
 * | [SurfaceClimate.ARID] | (200, 160, 120) | (0.58, 0.40, 0.19) | 火星天空是悬浮尘的散射色（"butterscotch"），比地表色板更亮更灰 |
 * | [SurfaceClimate.CLOUDED] | (230, 200, 120) | (0.79, 0.58, 0.19) | 金星硫酸云顶的硫黄色；比火星更亮更偏黄 |
 * | [SurfaceClimate.AIRLESS] | — | [AtmosphereSky.NIGHT_SKY] | 真空没有散射，白昼天空也是黑的；`dayFactor` 恒为 0，这个值实际不会被用到，取夜面色是为了"读代码时不会以为它会在白昼发亮" |
 *
 * ## 与夜面的关系
 *
 * 这里只给**白昼色**。夜间 / 暮光的插值仍由 [AtmosphereSky.horizonColor] 用
 * `sin(太阳仰角)` 做 smoothstep，夜面收敛到 [AtmosphereSky.nightSkyOf]：有大气 → 气辉底色，
 * 无大气 → 近黑 —— 否则"火星夜里天空是橙的"会是同一个错误的镜像。
 */
object GroundSkyPalette {
    /** 新天体读独立散射配色。旧存档及手工构造的尺度继续使用气候档。 */
    fun daySkyOf(body: BodyScale): LinearRgb {
        if (!body.hasAtmosphere) return AIRLESS_DAY_SKY
        val layer = body.scattering ?: return daySkyOf(body.climate)
        return LinearRgb(layer.red, layer.green, layer.blue)
    }


    /** 温带（地球类）的白昼天空色；与 [AtmosphereSky.DAY_SKY] 同一个值。 */
    val TEMPERATE_DAY_SKY: LinearRgb = AtmosphereSky.DAY_SKY

    /** 干旱（火星 / 水星类）的白昼天空色：尘霾的暖灰黄。 */
    val ARID_DAY_SKY: LinearRgb = LinearRgb(0.58f, 0.40f, 0.19f)

    /** 浓云（金星类）的白昼天空色：硫酸云顶的硫黄。 */
    val CLOUDED_DAY_SKY: LinearRgb = LinearRgb(0.79f, 0.58f, 0.19f)

    /** 无大气：白昼天空也是黑的（与夜面同色）。 */
    val AIRLESS_DAY_SKY: LinearRgb = AtmosphereSky.NIGHT_SKY

    /**
     * 该气候档的白昼天空色。
     *
     * @param climate 天体的气候档（`BodyScale.climate` 的唯一来源）
     * @return 线性光白昼天空色；**同一份值**必须同时喂给地形块着色器、CPU 雾、天空穹顶
     *   （三者不等就会在地面与天空交界处出现一条色阶缝）
     */
    fun daySkyOf(climate: SurfaceClimate): LinearRgb =
        when (climate) {
            SurfaceClimate.TEMPERATE -> TEMPERATE_DAY_SKY
            SurfaceClimate.ARID -> ARID_DAY_SKY
            SurfaceClimate.CLOUDED -> CLOUDED_DAY_SKY
            SurfaceClimate.AIRLESS -> AIRLESS_DAY_SKY
        }
}
