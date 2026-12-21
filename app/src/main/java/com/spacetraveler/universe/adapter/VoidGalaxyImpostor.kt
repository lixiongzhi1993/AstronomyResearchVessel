package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.universe.VoidGalaxy
import kotlin.math.tan

/**
 * 跃迁逼近时的**单颗**目的地星系占位：一个**单位四边形**，角径与亮度靠实体变换调。
 *
 * ## 为什么不能沿用 [createVoidGalaxyMeshModel]
 *
 * 那一份把"角径"烘进顶点位置、"亮度"烘进顶点色，所以逼近段每帧都得
 * `replaceWithMeshModel` 重建一次网格 —— 光斑段实测 **9.6 次/秒**（[BUG-0104]）。
 * 而这段动画里真正变化的只有两个连续量：**多大**、**多亮**。两者都可以走实体层：
 *
 * | 量 | 旧做法 | 本文件 |
 * | --- | --- | --- |
 * | 角径 | 改顶点位置（重建网格） | 实体缩放（`setScaleVector`，一帧级） |
 * | 亮度 | 折进顶点色（重建网格） | 材质基色（`setBaseColor`，一帧级） |
 *
 * ## 几何（**本地单位空间**）
 *
 * 四边形中心在本地原点、两条边沿该星系的切向基（[tangentBasis]）铺开、半边长为 **1**。
 * 于是：
 *
 * - 实体位置 = `方向 × 天球半径`（把四边形摆到那颗星系的方位上）；
 * - 实体缩放 = `tan(半角) × 天球半径`（单位半边 → 目标半边，见 [VoidGalaxyImpostorScale]）；
 * - 实体四元数仍由"随天球旋转"那条链路写（本层与团成员层同一条，不自己写朝向）。
 *
 * 朝向必须像旧实现那样**烘进顶点**：实体四元数被天球姿态独占，硬塞进去会在下一帧被覆盖。
 *
 * ## 贴图
 *
 * 与团成员层、深空层共用同一张形态图集（`deepSkyAtlasProvider`）。图集格在**任何角径下都是
 * 同一格**，所以"越靠近越精细"并不存在 —— 占位从第一帧就用的是最细的那张图，
 * 换的只是它有多大。
 *
 * [BUG-0104]: ../../../../docs/bugs/BUG-0104-approach-impostor-rebuilt-every-frame.md
 */
object VoidGalaxyImpostor {

    /**
     * 建单位四边形模型（本地半边 1）。
     *
     * @param galaxy 目的地星系：只用到方向（定切向基）、图集格与 tint（定顶点色）
     * @return 可直接 [createVoidGalaxyImpostorMesh] 的模型；方向退化时返回空模型
     */
    fun createModel(galaxy: VoidGalaxy): MeshModel {
        // 退化方向（零向量）直接返回空网格：画到原点会变成贴脸的巨大方块
        if (galaxy.direction.lengthSquared() < MINIMUM_DIRECTION_LENGTH_SQUARED) {
            return MeshModel(
                positions = emptyList(),
                triangleIndices = emptyList(),
                normals = emptyList(),
                colors = emptyList(),
                uv0 = emptyList(),
            )
        }
        val direction = galaxy.direction.toVector3().normalize()
        val normal = direction.times(-1f)
        val (tangent, bitangent) = voidGalaxyRotatedBasis(direction, galaxy.rollDegrees)
        val tint = voidGalaxyTintColorOf(galaxy)

        // 顶点顺序与 UV 对应关系与 `createVoidGalaxyMeshModel` 完全一致（左下一个 → 顺时针）
        val positions = mutableListOf<Vector3>()
        positions += tangent.times(-1f).plus(bitangent.times(-1f))
        positions += tangent.times(1f).plus(bitangent.times(-1f))
        positions += tangent.times(1f).plus(bitangent.times(1f))
        positions += tangent.times(-1f).plus(bitangent.times(1f))
        val tileRect = deepSkyTileUvRect(galaxy.tileIndex)
        return MeshModel(
            positions = positions,
            triangleIndices = listOf(0, 1, 2, 0, 2, 3),
            normals = List(VOID_GALAXY_IMPOSTOR_VERTEX_COUNT) { normal },
            colors = List(VOID_GALAXY_IMPOSTOR_VERTEX_COUNT) { tint },
            uv0 = listOf(
                Vector2(tileRect.u0, tileRect.v1),
                Vector2(tileRect.u1, tileRect.v1),
                Vector2(tileRect.u1, tileRect.v0),
                Vector2(tileRect.u0, tileRect.v0),
            ),
        )
    }

    /**
     * 建占位网格资源。
     *
     * 包围盒按**单位空间**给（半边 2）：实体缩放最大到 `tan(20.8°) ≈ 0.38 × 半径`，
     * 乘完后仍有余量。包围盒只参与剔除、不影响绘制，偏大没有代价；偏小会让整层
     * 在"盒子中心出画"时被剔掉（症状是光斑忽然消失）。
     *
     * @param model [createModel] 的产物
     * @return 可直接挂到实体上的网格资源
     */
    fun createMesh(model: MeshModel): MeshResource =
        MeshResource.createWithMeshModel(
            model,
            BoundingBox(Vector3.ZERO, Vector3(2f, 2f, 2f)),
            VOID_GALAXY_IMPOSTOR_MESH_NAME,
        )

    /**
     * 报一行"占位装好了"的日志。
     *
     * @param galaxy 目的地星系
     * @param halfAngleDegrees 当前角径（度）
     */
    fun logInstalled(galaxy: VoidGalaxy, halfAngleDegrees: Float) {
        Log.i(
            VOID_GALAXY_IMPOSTOR_TAG,
            "WARP-APPROACH: 目的地占位（单位四边形）装好 星系=${galaxy.label} " +
                "图集格=${galaxy.tileIndex} 角径=${"%.2f".format(halfAngleDegrees)}°",
        )
    }
}

/**
 * 占位的**角径 → 实体缩放**换算（纯函数）。
 *
 * ## 为什么是 tan 而不是弧度
 *
 * 四边形是**平面**、摆在半径 `R` 的球面上：半边 `h` 在眼里张开的角度是
 * `atan(h / R)`。要让它等于目标半角 θ，就得 `h = tan(θ) · R`。
 * 小角度下 `tan θ ≈ θ`，1° 时只差 0.01%（tan = 0.017455 vs 弧度 = 0.017453），
 * 但光斑段会涨到 20°+，线性近似会小 **4.3%**（30° 时 10%），肉眼能看出"贴片比光斑小一圈"。
 *
 * ## 为什么单位网格直接用米
 *
 * 网格半边烘的是 **1**，所以缩放值就是"半边米数"，不再有第二个参考角径要记。
 */
object VoidGalaxyImpostorScale {

    /**
     * 目标半边（米）= 实体缩放值。
     *
     * @param radiusM 天球半径（米，虚空星系层那一个）
     * @param halfAngleDegrees 目标半角（度，`0..90`）
     * @return 实体各轴缩放；参数退化（半径非正 / 角径非有限 / 角径 ≤ 0）时返回 0
     */
    fun halfSizeM(radiusM: Float, halfAngleDegrees: Float, expanded: Boolean = false): Float {
        if (!radiusM.isFinite() || radiusM <= 0f) return 0f
        if (!halfAngleDegrees.isFinite() || halfAngleDegrees <= 0f) return 0f
        val limit = if (expanded) 72.5f else MAXIMUM_HALF_ANGLE_DEGREES
        val clampedDegrees = halfAngleDegrees.coerceAtMost(limit)
        return (tan(Math.toRadians(clampedDegrees.toDouble())) * radiusM).toFloat()
    }

    /**
     * 半边长实际张开的角度（度）：`halfSizeM` 的逆运算，只用于断言与日志。
     *
     * @param radiusM 天球半径（米）
     * @param halfSizeM 半边（米）
     * @return 角度（度）；参数退化时返回 0
     */
    fun halfAngleDegreesOf(radiusM: Float, halfSizeM: Float): Float {
        if (!radiusM.isFinite() || radiusM <= 0f) return 0f
        if (!halfSizeM.isFinite() || halfSizeM <= 0f) return 0f
        return Math.toDegrees(kotlin.math.atan(halfSizeM.toDouble() / radiusM)).toFloat()
    }
}

/** 每个占位四边形的顶点数（与团成员层同一个四边形构造）。 */
private const val VOID_GALAXY_IMPOSTOR_VERTEX_COUNT = 4

/** 角径上限（度）：超过它 `tan` 会发散，而真实逼近里最大只到 ~21°。 */
private const val MAXIMUM_HALF_ANGLE_DEGREES = 45f

/** 退化方向判据（与团成员层一致）。 */
private const val MINIMUM_DIRECTION_LENGTH_SQUARED = 0.5f

/** 网格资源名（调试 / 资源池读数里能认出是哪一份）。 */
private const val VOID_GALAXY_IMPOSTOR_MESH_NAME = "VoidGalaxyImpostor"

/** 日志标签（与全局 TAG 一致，便于 `adb logcat -s SpaceTraveler` 过滤）。 */
private const val VOID_GALAXY_IMPOSTOR_TAG = "SpaceTraveler"
