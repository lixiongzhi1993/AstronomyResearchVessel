package com.spacetraveler.store

import kotlin.math.cos
import kotlin.math.sin

/**
 * 天体收藏卡「行星系结构图」的**几何唯一来源**（纯 Kotlin，零 Compose / 零 SDK）。
 *
 * ## 为什么单独一层
 *
 * 图要画在 Compose 画布上，但"天体在这张图上落在哪、点哪里算选中"是**规则**：
 * 它必须能在 JVM 里断言（换画布尺寸不压扁、点空白不误选、卫星挂在母行星下）。所以
 * 像素映射放在本文件，Compose 那边只调 [pointPx] / [hitTest] 再画线画点。
 *
 * ## 为什么半径按短边算
 *
 * 平板页面在真机上不是正方形。若按宽、高各自归一化，轨道会变成椭圆，"行星系结构图"
 * 就成了示意图。按**短边**折算之后，任何画布尺寸下轨道都是正圆，只是留白不同。
 *
 * ## 与 hud-2 轨道图的关系
 *
 * 天体的**归一化轨道半径 / 相位角 / 点色**来自 [StoreCardBody]（组合根从
 * `hudSystemBodiesOf` 搬来，两处同一份天文口径）。本文件只负责最后一步"归一化 → 像素"，
 * 不重算任何天体数据。
 */
object StoreCardDiagram {

    /** 内圈半径（相对画布短边）：再小会与中心天体叠在一起。 */
    const val INNER_FRACTION: Float = 0.14f

    /** 外圈半径（相对画布短边）：再大就贴到面板边。 */
    const val OUTER_FRACTION: Float = 0.41f

    /** 天体点半径（相对画布短边）：约等于 hud-2 的 0.012 u。 */
    const val BODY_FRACTION: Float = 0.016f

    /** 选中环半径（相对画布短边）。 */
    const val SELECT_RING_FRACTION: Float = 0.036f

    /**
     * 点选容差（相对画布短边）：0.07 ≈ 平板实际尺寸下 2 cm 半径。
     *
     * 比点本身（0.016）大四倍多：指着点必然有一点手抖，容差小于手抖就是"点不中"。
     */
    const val HIT_FRACTION: Float = 0.07f

    /** 中心天体盘的半径（相对画布短边）。 */
    const val CENTER_FRACTION: Float = 0.022f

    /** 中心天体光晕半径（相对画布短边）。 */
    const val CENTER_GLOW_FRACTION: Float = 0.055f

    /** 归一化点（像素）。 */
    data class PointPx(val x: Float, val y: Float)

    /** 中央天体和有轨道位置的天体，顺序与目录一致。缺少母星位置的卫星仍可从列表选。 */
    fun diagramBodies(bodies: List<StoreCardBody>): List<StoreCardBody> =
        bodies.filter { it.isCenter || it.orbitFraction != null }

    /** 某颗行星的卫星（`parentKey` 指向它）；母星键为空时返回空表。 */
    fun satellitesOf(bodies: List<StoreCardBody>, parentKey: String?): List<StoreCardBody> {
        if (parentKey == null) return emptyList()
        return bodies.filter { it.parentKey == parentKey }
    }

    /**
     * 天体在画布上的像素位置（正圆轨道）。
     *
     * @param body 天体（`orbitFraction` 为 `null` 时按 0 处理，落在内圈）
     * @param widthPx 画布宽（像素）
     * @param heightPx 画布高（像素）
     * @return 像素坐标；相位角 0 = 右、逆时针为正（屏幕 y 向下，所以 sin 取负）
     */
    fun bodyRadiusPx(body: StoreCardBody, widthPx: Int, heightPx: Int): Float =
        minOf(widthPx, heightPx) * minOf(BODY_FRACTION, (OUTER_FRACTION - INNER_FRACTION) * body.bodyFraction)

    fun pointPx(body: StoreCardBody, widthPx: Int, heightPx: Int): PointPx {
        val parent = parentPointPx(body, widthPx, heightPx)
        val moon = body.moon ?: return parent
        val distance = moon.distance(bodyRadiusPx(body, widthPx, heightPx))
        return PointPx(parent.x + moon.x * distance, parent.y - moon.y * distance)
    }

    /** 母星或行星本身的点，单位 px。 */
    fun parentPointPx(body: StoreCardBody, widthPx: Int, heightPx: Int): PointPx {
        val radiusPx = primaryRadiusPx(body, widthPx, heightPx)
        val radians = Math.toRadians(body.azimuthDegrees.toDouble())
        return PointPx(
            x = widthPx * 0.5f + cos(radians).toFloat() * radiusPx,
            y = heightPx * 0.5f - sin(radians).toFloat() * radiusPx,
        )
    }

    /** 轨道圈的像素半径（短边折算）。 */
    fun orbitRadiusPx(body: StoreCardBody, widthPx: Int, heightPx: Int): Float =
        body.moon?.distance(bodyRadiusPx(body, widthPx, heightPx)) ?: primaryRadiusPx(body, widthPx, heightPx)

    /** 主星轨道的压缩半径，留出外缘卫星的空间。 */
    private fun primaryRadiusPx(body: StoreCardBody, widthPx: Int, heightPx: Int): Float {
        if (body.isCenter) return 0f
        val shortSide = minOf(widthPx, heightPx).toFloat()
        val fraction = (body.orbitFraction ?: 0f).coerceIn(0f, 1f)
        return shortSide * (INNER_FRACTION + (OUTER_FRACTION - INNER_FRACTION) * fraction)
    }

    /**
     * 落点命中的天体（取最近、且在容差内的一颗）。
     *
     * @param bodies [diagramBodies] 返回的可见天体，含局部轨道上的卫星
     * @param xPx 落点 x（像素）
     * @param yPx 落点 y（像素）
     * @return 命中的天体；没命中返回 `null`（点空白不改变原选择）
     */
    fun hitTest(
        bodies: List<StoreCardBody>,
        xPx: Float,
        yPx: Float,
        widthPx: Int,
        heightPx: Int,
    ): StoreCardBody? {
        if (bodies.isEmpty() || widthPx <= 0 || heightPx <= 0) return null
        val shortSide = minOf(widthPx, heightPx).toFloat()
        val hitRadius = shortSide * HIT_FRACTION
        var best: StoreCardBody? = null
        var bestDistance = Float.MAX_VALUE
        bodies.forEach { body ->
            val point = pointPx(body, widthPx, heightPx)
            val dx = xPx - point.x
            val dy = yPx - point.y
            val distance = dx * dx + dy * dy
            if (distance <= hitRadius * hitRadius && distance < bestDistance) {
                bestDistance = distance
                best = body
            }
        }
        return best
    }
}
