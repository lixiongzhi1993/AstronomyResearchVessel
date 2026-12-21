package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3

/**
 * 一次握持**抓住的是什么**（需求星图第 7 条）。
 *
 * 手势层（[ImmersiveGesture]）只产出位移 / 倍率 / 间距变化，**不判断**它作用在
 * 选中结构还是整张星图上；那个判断是适配层"射线命中"的结果（见该类注释）。
 * 本枚举就是那个判断的两个出口。
 */
enum class ImmersiveGrabTarget {

    /**
     * 抓到了选中光圈里的结构：拖整张星图，但**保留选中**。
     *
     * 需求第 7 条原文：「抓住光圈里的模型 = 平移整张图」；对应
     * [ImmersiveChartSession.dragGrabbedSelectionBy]。
     */
    SELECTED_STRUCTURE,

    /**
     * 抓在空处：拖整张星图，并**取消选中**（模型退回光点 / 贴片）。
     *
     * 需求第 7 条原文：「抓空处 = 取消选中」；对应
     * [ImmersiveChartSession.dragChartBy]。
     */
    EMPTY,
}

/**
 * 握持抓取目标的**纯几何判定**（JVM 可测，不碰 SDK）。
 *
 * ## 判据
 *
 * 只有当这一帧处于 [ImmersivePhase.SELECTED]（有一颗可抓的选中球）**且**射线与
 * 那颗球相交时，才算"抓到结构"；其余一律算"抓空"。
 *
 * 为什么用球而不是"光圈里的预览网格"：选中球的显示半径就是
 * [ImmersivePose.selectionRadiusM]，预览几何（光点云 / 轨道环 / 贴片）都画在这个
 * 半径内，射线只要碰到球面就已经在光圈里了。对光点云做逐点求交既慢又没必要。
 *
 * ## 退化输入
 *
 * 没有射线（模拟器没给位姿、玩家没握持）、半径非正、相位不是选中态 —— 都返回
 * [ImmersiveGrabTarget.EMPTY]，绝不抛异常：手势链路每帧都会走一次。
 */
object ImmersiveGrabRouter {

    /** 近场握持点在盒内，或手柄的正向射线穿过盒子。各轴取同一段射线参数的交集。 */
    fun canStart(hand: ImmersiveHand, cubeEdgeM: Double): Boolean {
        val origin = hand.positionM
        if (!origin.lengthSquared().isFinite()) return false
        if (ImmersiveGeometry.isInsideCube(origin, cubeEdgeM)) return true
        val d = hand.forward ?: return false
        if (!d.lengthSquared().isFinite() || d.lengthSquared() < 1e-8f) return false
        val half = cubeEdgeM.toFloat() * 0.5f
        var near = 0f
        var far = Float.POSITIVE_INFINITY
        fun crosses(p: Float, v: Float): Boolean {
            if (kotlin.math.abs(v) < 1e-6f) return p in -half..half
            val a = (-half - p) / v
            val b = (half - p) / v
            near = maxOf(near, minOf(a, b))
            far = minOf(far, maxOf(a, b))
            return near <= far
        }
        return crosses(origin.x, d.x) && crosses(origin.y, d.y) && crosses(origin.z, d.z)
    }

    /** 按实际起握的手判定目标。手部追踪直接测握点，手柄另测自身射线。 */
    fun targetOf(state: ImmersiveChartState, input: ImmersiveGestureInput): ImmersiveGrabTarget {
        if (state.phase != ImmersivePhase.SELECTED) return ImmersiveGrabTarget.EMPTY
        val center = state.selectionCenterAbsoluteM
        val radius = state.selectionRadiusM
        fun hit(hand: ImmersiveHand?): Boolean {
            if (hand?.gripHeld != true) return false
            if (hand.positionM.distanceTo(center) <= radius) return true
            val direction = hand.forward ?: return false
            return targetOf(state.phase, center, radius, ImmersivePickRay(hand.positionM, direction)) ==
                ImmersiveGrabTarget.SELECTED_STRUCTURE
        }
        return if (hit(input.left) || hit(input.right)) ImmersiveGrabTarget.SELECTED_STRUCTURE
        else ImmersiveGrabTarget.EMPTY
    }


    /**
     * 判定这一次握持抓住的是什么。
     *
     * @param phase 握手那一刻的稳定相位
     * @param selectionCenterM 选中球中心（立方体本地坐标，米；已含平移）
     * @param selectionRadiusM 选中球显示半径（米）
     * @param ray 握手那一刻的指向射线（立方体本地坐标）；`null` = 没有指向
     * @return 抓到球 = [ImmersiveGrabTarget.SELECTED_STRUCTURE]；否则 [ImmersiveGrabTarget.EMPTY]
     */
    fun targetOf(
        phase: ImmersivePhase,
        selectionCenterM: Vec3,
        selectionRadiusM: Double,
        ray: ImmersivePickRay?,
    ): ImmersiveGrabTarget {
        if (phase != ImmersivePhase.SELECTED) return ImmersiveGrabTarget.EMPTY
        if (ray == null) return ImmersiveGrabTarget.EMPTY
        if (!selectionRadiusM.isFinite() || selectionRadiusM <= 0.0) return ImmersiveGrabTarget.EMPTY
        if (!selectionCenterM.x.isFinite() || !selectionCenterM.y.isFinite() || !selectionCenterM.z.isFinite()) {
            return ImmersiveGrabTarget.EMPTY
        }

        val toCenter = selectionCenterM - ray.originM
        val along = Vec3.dot(toCenter, ray.direction).toDouble()
        if (!along.isFinite()) return ImmersiveGrabTarget.EMPTY

        // 球心在射线背后：只有"起点已经在球内"才算抓到（玩家把手伸进了球里）
        if (along <= 0.0) {
            val distanceToCenter = toCenter.length().toDouble()
            return if (distanceToCenter.isFinite() && distanceToCenter <= selectionRadiusM) {
                ImmersiveGrabTarget.SELECTED_STRUCTURE
            } else {
                ImmersiveGrabTarget.EMPTY
            }
        }

        // 球心到射线的垂距（球体求交的标准写法：投影点 ≠ 最近点）
        val closest = ray.originM + ray.direction * along.toFloat()
        val distanceToAxis = (selectionCenterM - closest).length().toDouble()
        if (!distanceToAxis.isFinite()) return ImmersiveGrabTarget.EMPTY
        return if (distanceToAxis <= selectionRadiusM) {
            ImmersiveGrabTarget.SELECTED_STRUCTURE
        } else {
            ImmersiveGrabTarget.EMPTY
        }
    }
}
