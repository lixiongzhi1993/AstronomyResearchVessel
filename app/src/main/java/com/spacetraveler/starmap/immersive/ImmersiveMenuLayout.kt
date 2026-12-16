package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.abs

/** 选中圈菜单的实体、Canvas 与视线命中共用同一份布局。 */
object ImmersiveMenuLayout {
    const val WIDTH_M = 0.16f
    const val HEIGHT_M = 0.09f
    const val WIDTH_PX = 512
    const val HEIGHT_PX = 288
    const val PADDING_PX = 20f
    private const val GAP_PX = 16f

    data class ButtonRect(val left: Float, val right: Float, val top: Float = 150f, val bottom: Float = 224f) {
        fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
    }

    /** null 命中表示面板外。面板内的留白、间隙和禁用按钮仍截获捏合，action 为空。 */
    data class Hit(val pointM: Vec3, val action: ImmersiveAction?)

    fun buttonRect(index: Int, count: Int): ButtonRect {
        val width = (WIDTH_PX - 2f * PADDING_PX - GAP_PX * (count - 1)) / count
        val left = PADDING_PX + index * (width + GAP_PX)
        return ButtonRect(left, left + width)
    }

    /** 菜单是内容根子节点，这里不加 pan。 */
    fun centerOf(selection: ImmersiveSceneSelection): Vec3 =
        selection.rimCenterM + selection.frame.right * (selection.ringRadiusM.toFloat() + WIDTH_M * 0.55f) +
            selection.frame.up * 0.02f

    /** 射线与返回的交点均在立方体坐标系。Canvas 的纵坐标从上往下。 */
    fun hit(scene: ImmersiveChartScene, ray: ImmersivePickRay): Hit? {
        val selection = scene.selection ?: return null
        if (scene.lock?.animating == true) return null
        val frame = selection.frame
        val center = scene.panM + centerOf(selection)
        val denominator = Vec3.dot(ray.direction, frame.normal)
        if (abs(denominator) < 1e-5f) return null
        val distance = Vec3.dot(center - ray.originM, frame.normal) / denominator
        if (!distance.isFinite() || distance <= 0f) return null
        val point = ray.originM + ray.direction * distance
        val offset = point - center
        val x = (0.5f + Vec3.dot(offset, frame.right) / WIDTH_M) * WIDTH_PX
        val y = (0.5f - Vec3.dot(offset, frame.up) / HEIGHT_M) * HEIGHT_PX
        if (x !in 0f..WIDTH_PX.toFloat() || y !in 0f..HEIGHT_PX.toFloat()) return null
        val buttons = selection.buttons
        val index = buttons.indices.firstOrNull { buttonRect(it, buttons.size).contains(x, y) }
        val button = index?.let { buttons[it] }
        return Hit(point, button?.takeIf { it.enabled && scene.interactionEnabled }?.action)
    }
}
