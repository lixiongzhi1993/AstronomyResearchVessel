package com.spacetraveler.porthole

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.surface.GazeConeLod
import com.spacetraveler.surface.GazeConeMembership
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyFrameGeometry

/**
 * T1 代理逐窗筛选。每个天体共用一次天球到舞台的旋转，每扇窗独立计时。
 * 只复用几何输入完全相同的角距。天体大小和出锥停留时间每帧都可能改变。
 */
internal class ProxyWindowGaze {
    private val bodies = HashMap<String, Body>()

    private class Body {
        val windows = ArrayList<Slot>()
        var visited = false
        private var direction: Vec3? = null
        private var rotation: FlightQuat? = null
        private var stage = DoubleVec3.ZERO

        fun project(sky: Vec3, skyToStage: FlightQuat): DoubleVec3 {
            if (sky != direction || skyToStage != rotation) {
                val v = SkyFrameGeometry.stageDirection(sky, skyToStage)
                stage = DoubleVec3(v.x.toDouble(), v.y.toDouble(), v.z.toDouble())
                direction = sky
                rotation = skyToStage
            }
            return stage
        }
    }

    private class Slot(val key: String) {
        private val membership = GazeConeMembership(Math.toRadians(GazeConeLod.WINDOW_MARGIN_DEG))
        private var previousEye: DoubleVec3? = null
        private var previousWindow: WindowViewport? = null
        private var previousDirection: DoubleVec3? = null
        private var angle = 0.0

        fun sees(
            eye: DoubleVec3,
            window: WindowViewport?,
            direction: DoubleVec3,
            halfAngleRad: Double,
            seconds: Double,
        ): Boolean {
            // 窗面数据尚未就位，沿用允许升格的回退，不改动上次有效的成员资格。
            if (window == null) return true
            if (direction !== previousDirection || eye != previousEye || window != previousWindow) {
                angle = GazeConeLod.outsideWindowRad(eye, window, direction)
                previousEye = eye
                previousWindow = window
                previousDirection = direction
            }
            return membership.update(angle, halfAngleRad, seconds)
        }
    }

    inner class Frame(
        private val eye: DoubleVec3,
        private val rotation: FlightQuat,
        private val viewports: List<WindowViewport?>,
    ) {
        private val inside = HashSet<String>()

        /** 保留建窗顺序，供圆面像素足迹取第一扇有效窗。 */
        fun windowsSeeing(sky: SkyBody, seconds: Double): List<Int> {
            val body = bodies.getOrPut(sky.label) { Body() }
            body.visited = true
            val direction = body.project(sky.direction, rotation)
            val halfAngle = Math.toRadians(sky.halfAngleDegrees.toDouble())
            val slots = body.windows
            while (slots.size > viewports.size) slots.removeAt(slots.lastIndex)
            var result: ArrayList<Int>? = null
            for (index in viewports.indices) {
                if (index == slots.size) slots.add(Slot("${sky.label}@$index"))
                val slot = slots[index]
                if (slot.sees(eye, viewports[index], direction, halfAngle, seconds)) {
                    inside.add(slot.key)
                    if (result == null) result = ArrayList(viewports.size)
                    result.add(index)
                }
            }
            return result ?: emptyList()
        }

        /** 移除本帧未进入 T1 判定的天体，避免下次出现时继承停留时间。 */
        fun finish(): Set<String> {
            val iterator = bodies.values.iterator()
            while (iterator.hasNext()) {
                val body = iterator.next()
                if (body.visited) body.visited = false else iterator.remove()
            }
            return inside
        }
    }

    fun clear() = bodies.clear()
}
