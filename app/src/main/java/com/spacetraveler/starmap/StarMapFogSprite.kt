package com.spacetraveler.starmap

import com.spacetraveler.universe.SkyNebula

/**
 * 体积雾模拟器版用的软边贴图。
 *
 * 和光点贴图分开：光点核是实的，雾要从中心就开始淡。
 * 贴图本身是白的，紫色在顶点色里，覆盖度再乘顶点 alpha（上限 0.40）。
 *
 * ## 两种画法（2026-12-06 需求 3b 起）
 *
 * | 方法 | 形态 | 用在哪 |
 * | --- | --- | --- |
 * | [argb] | 各向同性的软边圆盘（无内部结构） | 回退 / 单测基线 |
 * | [argbNebula] | 软边 + **内部絮状结构**（与窗外星云同一个噪声族） | 沉浸星图的雾片 |
 *
 * 后者是需求 3b 的"把背景星云拓展成体积雾"：雾片不再是一团均匀的椭圆光斑，
 * 而是"有丝、有空的云"。结构用 [SkyNebula.densityAt] 采样 —— 与天球贴图
 * **同一套域扭曲分形**，所以窗外那片云与星图里那团雾看起来是同一个宇宙的东西，
 * 而不是两套美术各画各的。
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

    /**
     * 带絮状结构的雾片（白色 RGB，覆盖度写进 alpha）。ARGB，行优先。
     *
     * ## 怎么把三维星云噪声压到一张四边形上
     *
     * 雾片是**面向玩家**的薄片，没有真正的深度，所以取 `z = [SLAB_DEPTH]` 这一层
     * 采样：等于"从星云里切一片薄片贴在四边形上"。切片的厚度决定结构的横向尺度，
     * 横纵方向以不同比例采样，再按每片的随机转角打散。
     *
     * 覆盖度 = 径向软边 ×（[STRUCTURE_FLOOR] + 其余部分给噪声）。
     * 下限 0.43 保证"雾还是雾"：纯噪声会让雾片变成镂空的蕾丝，
     * 叠几十片之后反而看不出体积。
     *
     * @param sidePx 边长，至少 2
     * @param seed 确定性种子（同一团雾每次重建同一张图）
     */
    fun argbNebula(sidePx: Int = SIDE_PX, seed: Long = 0x5EED_1A11L): IntArray {
        val side = sidePx.coerceAtLeast(2)
        val pixels = IntArray(side * side)
        val center = (side - 1) * 0.5
        val radius = center.coerceAtLeast(1.0)
        for (y in 0 until side) {
            for (x in 0 until side) {
                // 像素中心（x + 0.5）：偶数边长时几何中心在两像素之间，见星光贴图同一处注释。
                val dx = ((x - center) / radius).toFloat()
                val dy = ((y - center) / radius).toFloat()
                val radius2 = (dx * dx + dy * dy).toDouble()
                if (radius2 >= 1.0) {
                    pixels[y * side + x] = 0
                    continue
                }
                val remain = 1.0 - radius2
                val radial = remain * (0.55 + 0.45 * remain)
                val density = SkyNebula.densityAt(dx * 0.62f, dy * 0.85f, SLAB_DEPTH, seed)
                val structure = STRUCTURE_FLOOR + (1f - STRUCTURE_FLOOR) * density
                val coverage = (radial * structure).coerceIn(0.0, 1.0)
                val alpha = (coverage * 255.0 + 0.5).toInt().coerceIn(0, 255)
                pixels[y * side + x] = (alpha shl 24) or 0x00FF_FFFF
            }
        }
        return pixels
    }

    /** 采样切片所在的深度（星云噪声的 z 坐标）：决定雾片内部结构的横向尺度。 */
    private const val SLAB_DEPTH = 0.35f

    /** 结构下限：0.43 表示"最空的地方仍有 43% 覆盖度"，雾片不会变成镂空网。 */
    private const val STRUCTURE_FLOOR = 0.43f
}
