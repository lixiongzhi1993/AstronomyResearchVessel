package com.spacetraveler.starmap

/**
 * 体积雾模拟器版用的软边贴图。
 *
 * 和光点贴图分开：光点核是实的，雾要从中心就开始淡。
 * 贴图本身是白的，紫色在顶点色里，覆盖度再乘顶点 alpha（上限 0.40）。
 */
object StarMapFogSprite {

    /** 边长（像素）。雾团比光点大，32 仍然够。 */
    const val SIDE_PX: Int = 32

    /**
     * 中心半透明、边缘为 0 的白点。ARGB，行优先。
     *
     * 覆盖度用 `(1 − r²)²`，没有实心核。顶点 alpha 再乘一次 0.40 之后，
     * 中心大约是 60% 透明度。
     *
     * @param sidePx 边长，至少 2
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
                val coverage = if (radius2 >= 1.0) 0.0 else {
                    val remain = 1.0 - radius2
                    remain * remain
                }
                val alpha = (coverage * 255.0).toInt().coerceIn(0, 255)
                pixels[y * side + x] = (alpha shl 24) or 0x00FF_FFFF
            }
        }
        return pixels
    }
}
