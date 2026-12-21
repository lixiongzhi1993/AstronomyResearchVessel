package com.spacetraveler.celestial.shading

import com.spacetraveler.celestial.color.MutableLinearColor

/**
 * [PlanetSurfaceShader.sampleInto] 的**复用容器**：调用方构造一次，之后逐纹素重复用。
 *
 * ## 为什么不是让公式内部自己 `val scratch = ...`
 *
 * 光栅器一帧 7,552 个纹素；每个纹素新建一个容器就是几百 KB/帧的垃圾
 * （见 [MutableLinearColor] 的注释）。所以容器必须由**调用方持有**：
 * 着色器实例持有一个，`SurfaceViewRasterizer` 单线程调用，不需要同步。
 *
 * ## 字段
 *
 * @property color 表面反照率输出（线性，双精度）
 * @property warp 域扭曲用的三点临时坐标（`[0] = x`、`[1] = y`、`[2] = z`）
 * @property isWater 上一次调用是否判为水面（只有岩石行星会置 true）
 */
class SurfaceScratch {

    /** 反照率输出容器。 */
    val color: MutableLinearColor = MutableLinearColor()

    /** 域扭曲后的采样坐标（三元素复用数组）。 */
    val warp: DoubleArray = DoubleArray(3)

    /** 上一次调用是否水面。 */
    var isWater: Boolean = false

    /** 无量纲的可见层高度。供收藏球生成视差图，海面取海平面，气巨取云带。 */
    var relief: Double = 0.0
}
