package com.spacetraveler.starmap

import kotlin.math.ln

/**
 * 一颗星系群在星图上的积分星光：颜色按形态，亮度按成员数。
 *
 * Cosmicflows 表里没有光谱。形态权重与子项目 `GalaxyGenome` 的 `SHAPE_WEIGHTS`
 * 相同（旋涡含棒旋约三分之二，椭圆与透镜约四分之一，不规则很少）。
 * 颜色取自同一份 `GalaxyPalette`：椭圆用核球橙，旋涡用年轻臂的蓝，
 * 不再让 3.8 万个群共用 (186, 150, 255)。
 *
     * 亮度用子项目体积雾的质量权重 `0.35 + 0.12·ln(1+Ngal)`，覆盖度和光点上限都用它。
     */
object GalaxyIntegratedLight {

    /** 椭圆：核球 / 老年星，sRGB 与 `GalaxyPalette.bulge` 相同。 */
    private val ELLIPTICAL = intArrayOf(255, 198, 140)

    /** 透镜：盘上的老年星，比核球更浅，但避开近白以免加法材质洗白。 */
    private val LENTICULAR = intArrayOf(255, 210, 150)

    /** 旋涡：年轻臂，sRGB 与 `GalaxyPalette.youngArm` 相同。 */
    private val SPIRAL = intArrayOf(128, 172, 255)

    /** 棒旋：核球橙与年轻臂蓝对半，绿通道低于红，和雾的淡紫分开。 */
    private val BARRED = intArrayOf(210, 168, 200)

    /** 不规则：比旋涡更蓝，对应更年轻的星族。 */
    private val IRREGULAR = intArrayOf(110, 160, 255)

    /**
     * 形态权重（千分比），顺序与子项目 `SHAPE_WEIGHTS` 一致。
     *
     * 棒旋 260、多臂 150、宏象旋涡 140、絮状旋涡 130、椭圆 160、透镜 120、不规则 40。
     */
    private val WEIGHTS = intArrayOf(260, 150, 140, 130, 160, 120, 40)

    /** 成员数 1 时的质量权重。覆盖度从这里起算。 */
    private val WEIGHT_AT_ONE: Double = 0.35 + 0.12 * ln(2.0)

    /** 成员数 500 时的质量权重。再大的群覆盖度封顶，不再更亮。 */
    private val WEIGHT_AT_RICH: Double = 0.35 + 0.12 * ln(501.0)

    /**
     * 这一颗群的 sRGB。
     *
     * @param pgc 主星系编号。同一个编号永远得到同一个形态
     * @return 长度 3 的 sRGB（0–255）
     */
    fun srgb(pgc: Int): IntArray {
        val roll = morphologyRoll(pgc)
        var cursor = 0
        val palette = arrayOf(BARRED, SPIRAL, SPIRAL, SPIRAL, ELLIPTICAL, LENTICULAR, IRREGULAR)
        for (index in WEIGHTS.indices) {
            cursor += WEIGHTS[index]
            if (roll < cursor) return palette[index].copyOf()
        }
        return IRREGULAR.copyOf()
    }

    /**
     * 质量档，0–1。成员数 1 是 0，大约 500 颗到 1，再多也不再升高。
     *
     * 覆盖度和光点尺寸上限共用这一档，避免两套质量公式。
     *
     * @param memberCount 群内星系数（Cosmicflows 的 Ngal）。0 按 1 颗算
     */
    fun grade(memberCount: Int): Double {
        val count = memberCount.coerceAtLeast(1)
        val weight = 0.35 + 0.12 * ln(1.0 + count)
        val span = (WEIGHT_AT_RICH - WEIGHT_AT_ONE).coerceAtLeast(1e-6)
        return ((weight - WEIGHT_AT_ONE) / span).coerceIn(0.0, 1.0)
    }

    /**
     * 覆盖度。成员越多越亮。
     *
     * @param memberCount 群内星系数（Cosmicflows 的 Ngal）。0 按 1 颗算
     * @return 0.92–1。孤立群也要在亮房间里看得见，约 500 颗成员到 1
     */
    fun alpha(memberCount: Int): Float = (0.92 + 0.08 * grade(memberCount)).toFloat()

    /**
     * 0–999 的形态抽签。只依赖 PGC，不读时钟。
     *
     * @param pgc 主星系编号
     */
    private fun morphologyRoll(pgc: Int): Int {
        var value = pgc.toLong() and 0xffffffffL
        value = value * 1664525L + 1013904223L
        return ((value ushr 16) % 1000L).toInt()
    }
}
