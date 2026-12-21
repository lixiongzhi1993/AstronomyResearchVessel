package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.ceil
import kotlin.math.floor

/** 以立方体负面为格线起点。仅计算指尖落点的一个单元，正面边界归最后一格。 */
object ImmersivePinchGrid {
    const val EDGE_M = 0.005

    fun cellAt(point: Vec3, cubeEdgeM: Double): ImmersiveCell? {
        if (!cubeEdgeM.isFinite() || cubeEdgeM <= 0) return null
        val half = cubeEdgeM * 0.5
        val count = ceil(cubeEdgeM / EDGE_M).toInt()
        fun index(x: Float): Int {
            if (!x.isFinite() || x < -half.toFloat() || x > half.toFloat()) return -1
            // 格线恰好落在浮点坐标上时，按同样精度比较，避免 5 mm 被向下舍入到前一格。
            val lower = floor((x + half) / EDGE_M).toInt().coerceIn(0, count - 1)
            return if (lower + 1 < count && x >= ((lower + 1) * EDGE_M - half).toFloat()) lower + 1 else lower
        }
        val x = index(point.x)
        val y = index(point.y)
        val z = index(point.z)
        if (x < 0 || y < 0 || z < 0) return null
        fun edge(n: Int) = (minOf(n * EDGE_M, cubeEdgeM) - half).toFloat()
        val lo = Vec3(edge(x), edge(y), edge(z))
        val hi = Vec3(edge(x + 1), edge(y + 1), edge(z + 1))
        return ImmersiveCell((lo + hi) * 0.5f, (hi - lo) * 0.5f)
    }

    /** 先验格心是否属于已平移、缩放的当前容器。仅在成功后查逻辑星表，完全不读取绘制列表或光点尺寸。 */
    internal fun target(state: ImmersiveChartState, cell: ImmersiveCell, items: List<ImmersiveStructure>): ImmersiveStructure? {
        if (state.navigating || state.transition != null || state.pose.lock?.animating == true) return null
        if (state.container?.tier == ImmersiveTier.PLANETARY_SYSTEM) return null
        val pose = state.pose
        val relative = cell.center - state.containerCenterAbsoluteM
        val radius = pose.containerRadiusM
        if (relative.lengthSquared() > radius * radius) return null
        if (pose.container == null) return ImmersiveStructure.microwaveBackground(state.params)
        val location = relative / pose.layerZoom(state.params)
        var best: ImmersiveStructure? = null
        var distance = Float.POSITIVE_INFINITY
        for (item in items) {
            if (!state.canSelect(item)) continue
            val d = (item.centerM - location).lengthSquared()
            if (d < distance || (d == distance && best != null && item.id < best.id)) {
                best = item
                distance = d
            }
        }
        return best
    }
}

/** 以米计的包围盒。自定义边长不是 5 mm 的整数倍时，最外一格按实际剩余宽度截断。 */
data class ImmersiveCell(val center: Vec3, val half: Vec3) {
    fun relativeTo(origin: Vec3, scale: Float = 1f) = ImmersiveCell((center - origin) / scale, half / scale)
}

/** 单元保存在内容根坐标中，后续拖动随星空一起移动。格心是起点，长大时才逐步避让立方体边缘。 */
data class ImmersiveCellLock(val cell: ImmersiveCell, val elapsed: Double = 0.0) {
    val animating: Boolean get() = elapsed < DURATION
    val growth: Float get() {
        val t = ((elapsed - GROW_START) / (DURATION - GROW_START)).coerceIn(0.0, 1.0)
        return (t * t * (3.0 - 2.0 * t)).toFloat()
    }
    val spark: Float get() = if (elapsed < CLEAR_END) 0f else (1f - growth * 2.5f).coerceAtLeast(0f)

    companion object {
        const val CLEAR_END = 0.05
        const val GROW_START = 0.17
        const val DURATION = 0.53
    }
}
