package com.spacetraveler.debug.probe.cockpit

import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.cockpit.CockpitLayout
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3

/**
 * 托盘定位探针：**把"程序以为的托盘"画出来**（圆心 + 一圈边界点）。
 *
 * ## 为什么需要它
 *
 * 用户 2026-12-03 报"显示件没放到托盘上、偏移、太小、机头反了"。这句话有三个独立的量：
 * 圆心偏了多少、显示件相对盘面小了多少、朝向差多少度。截图里只有像素，
 * 没有"程序以为的圆心"，所以**无法归因**——是常量错了，还是父级变换没生效。
 *
 * 探针在仪表台装配根下摆两组方块：
 *
 * | 颜色 | 位置 | 读什么 |
 * | --- | --- | --- |
 * | 品红 | 托盘圆心 | 圆心对不对 |
 * | 绿 | `CockpitLayout.TRAY_RADIUS_LOCAL_M` 的圆周上 8 点 | **半径对不对**：绿圈应与盘沿重合 |
 * | 青 | 小飞船机头尖 | 朝向对不对（应指向仪表台正前方） |
 *
 * 判读方法：绿环与模型上的暗色圆盘盘沿**重合** ⇒ 常量正确，问题在别处（材质 / 遮挡）；
 * 绿环明显小于盘沿 ⇒ 模型被画得比布局假设的大，或半径常量偏小（比值就是误差倍数）。
 *
 * ## 用完就关
 *
 * 这是取证件，不进产品：把 [ATTACHED] 改回 `false` 即可。
 */
@OptIn(ExperimentalSpatialApi::class)
object CockpitTrayProbe {

    /** 探针总开关：取证完改回 `false`，不要留在产品构建里。 */
    const val ATTACHED: Boolean = false

    /** 方块边长（米）：盘面半径的 1/10 左右，小到不遮盘面，又大到截图里好找。 */
    private const val MARKER_SIZE_M: Float = 0.010f

    /** 圆环上的方块数。 */
    private const val RING_POINTS: Int = 8

    private const val TAG = "ST-COCKPIT-TRAY"

    /**
     * 把两组方块挂到仪表台装配根下。
     *
     * @param consoleRoot 仪表台装配根（方块与显示件同一个父级，所以读数是同一套坐标）
     */
    fun attach(consoleRoot: Entity) {
        val left = CockpitLayout.leftTrayM()
        val right = CockpitLayout.rightTrayM()
        // 盘面内两条正交方向：法线已知，剩下两条随便取（取世界 Z 在盘面内的投影 + 叉积）
        val normal = CockpitLayout.trayNormalLocal()
        val inPlaneA = (DoubleVec3(0.0, 0.0, 1.0) - normal * normal.z).normalized()
        val inPlaneB = normal.cross(inPlaneA)
        val radius = CockpitLayout.TRAY_RADIUS_LOCAL_M * CockpitLayout.CONSOLE_SCALE

        ring(consoleRoot, "TrayProbeLeft", left, inPlaneA, inPlaneB, radius.toFloat())
        ring(consoleRoot, "TrayProbeRight", right, inPlaneA, inPlaneB, radius.toFloat())
        marker(consoleRoot, "TrayProbeLeftCenter", left, Color4(1f, 0f, 1f, 1f))
        marker(consoleRoot, "TrayProbeRightCenter", right, Color4(1f, 0.4f, 0f, 1f))

        // 机头：托盘倾斜 · 基础朝向 作用在资产 −Z 上（与 `applyShip` 同一套合成）
        val noseDirection =
            (
                CockpitLayout.trayTiltQuat() *
                    DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, CockpitLayout.SHIP_WIRE_YAW_RADIANS)
                ).rotate(DoubleVec3(0.0, 0.0, -1.0))
        val noseDistance = (CockpitLayout.SHIP_WIRE_LENGTH_M * 0.5).toDouble()
        val nose = right + noseDirection * noseDistance
        marker(consoleRoot, "TrayProbeNose", nose, Color4(0f, 1f, 1f, 1f))
        Log.i(
            TAG,
            "TRAY-PROBE: 左=(${left.x},${left.y},${left.z}) 右=(${right.x},${right.y},${right.z}) " +
                "环半径=%.4fm 机头=(${nose.x},${nose.y},${nose.z}) 方块边长=${MARKER_SIZE_M}m".format(radius),
        )
    }

    private fun ring(
        root: Entity,
        name: String,
        center: DoubleVec3,
        axisA: DoubleVec3,
        axisB: DoubleVec3,
        radiusM: Float,
    ) {
        for (index in 0 until RING_POINTS) {
            val angle = index * 2.0 * Math.PI / RING_POINTS
            val offset = axisA * (kotlin.math.cos(angle) * radiusM) + axisB * (kotlin.math.sin(angle) * radiusM)
            marker(root, "${name}_$index", center + offset, Color4(0f, 1f, 0f, 1f))
        }
    }

    private fun marker(root: Entity, name: String, at: DoubleVec3, color: Color4): Entity? {
        val half = MARKER_SIZE_M / 2f
        // 立方体 6 面 × 2 三角形：位置写死成 ±half，包围盒中心 = 实体原点（KB C77）
        val positions = ArrayList<Vector3>(24)
        val normals = ArrayList<Vector3>(24)
        val quads =
            listOf(
                listOf(floatArrayOf(half, -half, -half), floatArrayOf(half, half, -half), floatArrayOf(half, half, half), floatArrayOf(half, -half, half)),
                listOf(floatArrayOf(-half, -half, half), floatArrayOf(-half, half, half), floatArrayOf(-half, half, -half), floatArrayOf(-half, -half, -half)),
                listOf(floatArrayOf(-half, half, -half), floatArrayOf(-half, half, half), floatArrayOf(half, half, half), floatArrayOf(half, half, -half)),
                listOf(floatArrayOf(-half, -half, half), floatArrayOf(-half, -half, -half), floatArrayOf(half, -half, -half), floatArrayOf(half, -half, half)),
                listOf(floatArrayOf(half, -half, half), floatArrayOf(half, half, half), floatArrayOf(-half, half, half), floatArrayOf(-half, -half, half)),
                listOf(floatArrayOf(-half, -half, -half), floatArrayOf(-half, half, -half), floatArrayOf(half, half, -half), floatArrayOf(half, -half, -half)),
            )
        val indices = ArrayList<Int>(36)
        for ((quadIndex, quad) in quads.withIndex()) {
            val base = quadIndex * 4
            for (v in quad) {
                positions.add(Vector3(v[0], v[1], v[2]))
                normals.add(Vector3.UP)
            }
            indices.addAll(listOf(base, base + 1, base + 2, base, base + 2, base + 3))
        }
        return runCatching {
            val mesh =
                MeshResource.createWithMeshModel(
                    MeshModel(positions, indices, normals),
                    BoundingBox(Vector3.ZERO, Vector3(half, half, half)),
                    name,
                )
            val material =
                UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                    setBaseColor(color)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthTest(false)
                    setApplyToneMapping(false)
                }
            val entity = ModelEntity(mesh = mesh, material = material).apply { setName(name) }
            entity.components[TransformComponent::class.java]?.setPosition(
                Vector3(at.x.toFloat(), at.y.toFloat(), at.z.toFloat()),
            )
            root.addChild(entity)
            entity
        }.onFailure { Log.w(TAG, "TRAY-PROBE: $name 建件失败 -> ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
    }
}
