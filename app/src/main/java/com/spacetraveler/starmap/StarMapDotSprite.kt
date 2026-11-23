package com.spacetraveler.starmap

import kotlin.math.sqrt

/**
 * 光点用的发光冒充贴图。
 *
 * 平台没有 Bloom（Kotlin 侧搜不到后处理入口，见知识库 06）。
 * 给每个光点做一颗真球会把顶点从 4 个抬到十几二十个，缩放重建时上传会变贵。
 * 这张贴图把一枚正对眼睛的四边形画成「亮核 + 软光晕」：正看像一颗发光小球，
 * 侧看也不会变成贴在球面上的扁片——扁片是法线朝向球心造成的，不靠加几何解决。
 *
 * 贴图只提供覆盖度。颜色在顶点色里，再乘一次有色贴图会把色相乘暗。
 */
object StarMapDotSprite {

    /** 贴图边长（像素）。32 足够一块几毫米的四边形，再大对沙盘没有可见差别。 */
    const val SIDE_PX: Int = 32

    /**
     * 实心亮核的半径比例。0.28 以内覆盖度为 1。
     *
     * 核比整张四边形小，剩下的环是光晕。核如果占到 0.62，光晕几乎没有，
     * 看起来仍是一块染了色的圆面。
     */
    const val OPAQUE_CORE_RADIUS: Double = 0.28

    /**
     * 生成一张中心实、边缘透明的白点，ARGB，行优先。
     *
     * 颜色恒为白，因为顶点色已经带色相；贴图再乘一次颜色会把色相乘暗。
     *
     * @param sidePx 边长，至少 2；调用方通常用 [SIDE_PX]
     * @return 长度 `sidePx²` 的 ARGB 像素，左上角为第一项
     */
    fun argb(sidePx: Int = SIDE_PX): IntArray {
        val side = sidePx.coerceAtLeast(2)
        val pixels = IntArray(side * side)
        val center = (side - 1) * 0.5
        val radius = center.coerceAtLeast(1.0)
        for (y in 0 until side) {
            for (x in 0 until side) {
                val dx = (x - center) / radius
                val dy = (y - center) / radius
                val radius2 = dx * dx + dy * dy
                val coverage = coverageAt(radius2)
                val alpha = (coverage * 255.0).toInt().coerceIn(0, 255)
                pixels[y * side + x] = (alpha shl 24) or 0x00FF_FFFF
            }
        }
        return pixels
    }

    /**
     * 归一化半径平方处的覆盖度。圆外为 0，核内为 1，核外按平方落到 0。
     *
     * 平方衰减比线性更像光：靠近核还比较亮，贴边已经很淡，不会是一块均匀色盘。
     *
     * @param radius2 到贴图中心的距离平方，1 = 贴到圆边
     */
    fun coverageAt(radius2: Double): Double {
        if (radius2 >= 1.0) return 0.0
        val radial = sqrt(radius2)
        if (radial <= OPAQUE_CORE_RADIUS) return 1.0
        val fade = (radial - OPAQUE_CORE_RADIUS) / (1.0 - OPAQUE_CORE_RADIUS)
        val remain = 1.0 - fade
        return remain * remain
    }
}
