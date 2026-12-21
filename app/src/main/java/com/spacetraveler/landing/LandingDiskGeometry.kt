package com.spacetraveler.landing

import kotlin.math.max
import kotlin.math.sqrt

/**
 * **全息地形盘**的网格几何（纯函数，不碰 SDK）。
 *
 * ## 画的是什么
 *
 * 一块悬浮在座舱里的圆形全息面：把船正下方 [LandingFootprint.radiusM] 米内的地形
 * 抽成 `环 × 方位` 的网格，按高度抬起顶点，并在上面画出**等高环 + 辐射线**构成的线框。
 *
 * | 元素 | 亮度（顶点色灰度） | 为什么 |
 * | --- | --- | --- |
 * | 填充面 | [FILL_GRAY] = 0.30 | 只给"这是一块地面"的体感，不抢线框 |
 * | 网格线 | [GRID_GRAY] = 1.0 | 需求要的是"地形网格"，线必须是主体 |
 *
 * 颜色（绿 = 可降落 / 红 = 不可）由材质基色给，几何里只有灰度 ——
 * 换色不必重建网格，这是每帧都可能换状态的东西，重建是最贵的做法。
 *
 * ## 尺度（负责人："注意这个圆盘大小需要画成合适的尺度，不能与地面真实区域大小相同"）
 *
 * 显示半径由调用方给（[DISPLAY_RADIUS_M] = 7.5 cm，在 0.55 m 视距上张角约 15.5°）。
 * 真实足迹半径 3.33 m 与它无关：盘子上横向是**归一化**的
 * （`east / footprintRadius × displayRadius`），纵向按 [RELIEF_FRACTION] 放大 ——
 * 3.33 m 上真实起伏可能只有几十厘米，照实画就是一块平板，看不出"这里有坡"。
 *
 * ## 为什么高度要按最大起伏归一化
 *
 * 若固定"1 米 = 若干毫米"，平坦地形上盘子是纯平面（看不出可降落），陡坡上又会戳出盘外。
 * 按最大起伏归一化后，同一个 [RELIEF_FRACTION] 永远能画出可见的起伏形状，
 * **形状**（有没有坡、坡朝哪）才是玩家要读的信息；具体高度由 HUD 数字给。
 */
object LandingDiskGeometry {

    /** 全息盘在座舱里的显示半径（米）。见类注释"尺度"。 */
    const val DISPLAY_RADIUS_M: Float = 0.075f

    /** 起伏在盘面上的最大抬高（占显示半径的比例）：14% ⇒ 7.5 cm 盘最多抬 1.05 cm。 */
    const val RELIEF_FRACTION: Float = 0.14f

    /**
     * 网格线宽（占显示半径的比例）：3.5% ⇒ 2.6 mm。
     *
     * 盘面在 0.55 m 处，2.6 mm 约 0.27°；再细会在模拟器里糊成一片，
     * 再粗线框会连成一块布，看不出格。
     */
    const val GRID_LINE_FRACTION: Float = 0.035f

    /** 填充面的顶点色灰度（材质基色会再乘一次，见类注释）。 */
    const val FILL_GRAY: Float = 0.30f

    /** 网格线的顶点色灰度。 */
    const val GRID_GRAY: Float = 1.0f

    /**
     * 一份可以喂给 `MeshResource.createWithMeshModel` 的几何。
     *
     * @param positions 顶点位置（米，盘局部坐标：X = 东、Y = 北、Z = 上）
     * @param indices 三角形顶点下标
     * @param gray 每顶点灰度（0–1，乘在材质基色上）
     */
    data class Geometry(
        val positions: List<Float>,
        val indices: List<Int>,
        val gray: List<Float>,
    )

    /**
     * 由一块足迹采样生成全息盘几何。
     *
     * @param patch [LandingSite.samplesOf] 的结果（中心点在第 0 个）
     * @param displayRadiusM 盘面显示半径（米）
     * @return 几何；采样点不足（< 4 个）时返回 `null`
     */
    fun build(
        patch: LandingSite.Patch,
        displayRadiusM: Float = DISPLAY_RADIUS_M,
    ): Geometry? {
        val points = patch.points
        if (points.size < 4 || patch.footprintRadiusM <= 0.0) return null
        val builder = Builder(displayRadiusM)
        val footprint = patch.footprintRadiusM
        // 横向归一化：真实米 → 盘面米
        val horizontalScale = displayRadiusM.toDouble() / footprint
        // 纵向：按最大起伏归一化（见类注释），所以要先扫一遍
        val centerHeight = points[0].heightM
        var maxRelief = 0.0
        for (point in points) {
            val relief = kotlin.math.abs(point.heightM - centerHeight)
            if (relief > maxRelief) maxRelief = relief
        }
        val verticalScale =
            if (maxRelief < MIN_RELIEF_M) {
                0.0
            } else {
                (RELIEF_FRACTION * displayRadiusM / maxRelief).toDouble()
            }

        fun vertex(index: Int): FloatArray {
            val point = points[index]
            return floatArrayOf(
                (point.eastM * horizontalScale).toFloat(),
                (point.northM * horizontalScale).toFloat(),
                ((point.heightM - centerHeight) * verticalScale).toFloat(),
            )
        }

        // ---- 填充面 ----
        val rings = patch.rings
        val sectors = patch.sectors
        for (index in points.indices) {
            val position = vertex(index)
            builder.addVertex(position, FILL_GRAY)
        }
        // 内圈扇形：(中心, s, s+1)
        for (sector in 0 until sectors) {
            val first = 1 + sector
            val second = 1 + (sector + 1) % sectors
            builder.addTriangle(0, first, second)
        }
        // 外圈四边形
        for (ring in 1 until rings) {
            val innerBase = 1 + (ring - 1) * sectors
            val outerBase = 1 + ring * sectors
            for (sector in 0 until sectors) {
                val next = (sector + 1) % sectors
                val innerFirst = innerBase + sector
                val innerSecond = innerBase + next
                val outerFirst = outerBase + sector
                val outerSecond = outerBase + next
                builder.addTriangle(innerFirst, innerSecond, outerSecond)
                builder.addTriangle(innerFirst, outerSecond, outerFirst)
            }
        }

        // ---- 网格线：每环一条闭合带 + 每方位一条辐射带 ----
        val lineHalfWidth = GRID_LINE_FRACTION * displayRadiusM * 0.5f
        for (ring in 1..rings) {
            val base = 1 + (ring - 1) * sectors
            for (sector in 0 until sectors) {
                val first = base + sector
                val second = base + (sector + 1) % sectors
                builder.addRibbon(vertex(first), vertex(second), lineHalfWidth, GRID_GRAY)
            }
        }
        for (sector in 0 until sectors) {
            for (ring in 1..rings) {
                val inner = if (ring == 1) 0 else 1 + (ring - 2) * sectors + sector
                val outer = 1 + (ring - 1) * sectors + sector
                builder.addRibbon(vertex(inner), vertex(outer), lineHalfWidth, GRID_GRAY)
            }
        }
        return builder.build()
    }

    /**
     * 逐顶点累积的网格构造器。
     *
     * 线框用**独立的四边形**而不是三角形：两个三角形拼出来的带子在顶点色加法混下
     * 中间会亮一道（对角线的边被画两次），看起来像"裂纹"。
     */
    private class Builder(private val displayRadiusM: Float) {
        private val positions = ArrayList<Float>()
        private val indices = ArrayList<Int>()
        private val gray = ArrayList<Float>()

        fun addVertex(position: FloatArray, shade: Float): Int {
            val index = positions.size / 3
            positions.add(position[0])
            positions.add(position[1])
            positions.add(position[2])
            gray.add(shade)
            return index
        }

        fun addTriangle(a: Int, b: Int, c: Int) {
            indices.add(a)
            indices.add(b)
            indices.add(c)
        }

        /**
         * 一条线段 → 一个四边形（两个三角形），宽度沿**盘面内**与线段垂直的方向展开。
         *
         * @param from 起点（盘局部坐标）
         * @param to 终点
         * @param halfWidth 半宽（米）
         * @param shade 顶点灰度
         */
        fun addRibbon(from: FloatArray, to: FloatArray, halfWidth: Float, shade: Float) {
            val dx = (to[0] - from[0]).toDouble()
            val dy = (to[1] - from[1]).toDouble()
            val length = sqrt(dx * dx + dy * dy)
            if (length < MIN_SEGMENT_M) return
            // 盘面内法向（把线段在 XY 平面内转 90°）
            val nx = (-dy / length * halfWidth).toFloat()
            val ny = (dx / length * halfWidth).toFloat()
            val a = addVertex(floatArrayOf(from[0] + nx, from[1] + ny, from[2]), shade)
            val b = addVertex(floatArrayOf(from[0] - nx, from[1] - ny, from[2]), shade)
            val c = addVertex(floatArrayOf(to[0] - nx, to[1] - ny, to[2]), shade)
            val d = addVertex(floatArrayOf(to[0] + nx, to[1] + ny, to[2]), shade)
            addTriangle(a, b, c)
            addTriangle(a, c, d)
        }

        fun build(): Geometry = Geometry(positions = positions, indices = indices, gray = gray)

        /** 线段长度下限（米）：退化段不画，否则会得到零面积三角形。 */
        private val MIN_SEGMENT_M = 1e-5 * max(displayRadiusM.toDouble(), 1e-6)
    }

    /**
     * 起伏小于这个值（米）时按"完全平坦"处理（纵向抬升取 0）。
     *
     * 1 mm：比地形高度场的双精度噪声大两个数量级，又远小于任何真实起伏；
     * 不平坦时 `maxRelief` 至少是厘米级，所以这个阈值不会误伤。
     */
    private const val MIN_RELIEF_M = 0.001
}
