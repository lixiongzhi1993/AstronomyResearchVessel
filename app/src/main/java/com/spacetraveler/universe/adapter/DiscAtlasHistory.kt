package com.spacetraveler.universe.adapter

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.PhaseBasis

/** 每个舷窗场景独有。正在使用的图、占位图及进程共享的首图永远不入队。 */
internal class DiscAtlasHistory<T : Any>(
    private val capacity: Int = 12,
    private val retire: (T) -> Unit,
) {
    data class Atlas<T>(val texture: T, val view: PhaseBasis, val cloud: DiscCloudInput?)

    private val recent = ArrayDeque<Atlas<T>>()

    fun keep(texture: T, view: PhaseBasis, cloud: DiscCloudInput?) {
        recent.addFirst(Atlas(texture, view, cloud))
        if (recent.size > capacity) retire(recent.removeLast().texture)
    }

    /** 命中即移交所有权。三轴均须吻合，容差只吸收坐标变换的浮点误差，远小于一个纹素。 */
    fun take(view: PhaseBasis, cloud: DiscCloudInput?): Atlas<T>? {
        val index = recent.indexOfFirst {
            it.cloud == cloud && matches(it.view.outward, view.outward) &&
                matches(it.view.east, view.east) && matches(it.view.north, view.north)
        }
        return if (index >= 0) recent.removeAt(index) else null
    }

    fun clear() {
        while (recent.isNotEmpty()) retire(recent.removeLast().texture)
    }

    private fun matches(a: DoubleVec3, b: DoubleVec3) = (a - b).lengthSquared() < 1e-8
}
