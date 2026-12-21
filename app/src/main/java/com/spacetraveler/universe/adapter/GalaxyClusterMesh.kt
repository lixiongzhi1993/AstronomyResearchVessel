package com.spacetraveler.universe.adapter

import com.spacetraveler.math.StructureApproachGeometry
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.universe.TILE_SOFT_GLOW
import kotlin.math.hypot
import com.spacetraveler.universe.ClusterApproachShell
import com.spacetraveler.universe.GalaxyClusterApproachLayout
import com.spacetraveler.universe.ClusterApproachSprite
import com.spacetraveler.universe.encodedLuminance
import com.spacetraveler.universe.isDeepSkyTileColorBaked
import com.spacetraveler.math.RadialProjection
import kotlin.math.cos
import kotlin.math.sin

/** 过站用原图集的成员星系。去掉旧的中央假核与雾片，以黄金角分开相邻的小星系。 */
internal fun clusterPassField(id: String, members: Int): ClusterApproachShell {
    val layout = GalaxyClusterApproachLayout
    val shells = layout.shellsOf(id, members)
    val galaxies = shells.filterNot { it.blurred }.flatMap { it.sprites }
        .filterNot { it.isPoint || (it.x == 0f && it.y == 0f && it.z == 0f) }
    val result = ArrayList<ClusterApproachSprite>()
    // 中央 5° 内只放形态贴片，外围仍是点。保留成员原有的深度、颜色、倾角和形态。
    val cone = kotlin.math.tan(Math.toRadians(layout.GALAXY_CONE_FULL_ANGLE_DEG / 2.0)).toFloat()
    for ((i, sprite) in galaxies.withIndex()) {
        val phi = i * 2.39996323 + sprite.rollDegrees * 0.0006
        val depth = layout.eyeDistanceRadii - sprite.z
        val offset = depth * cone * kotlin.math.sqrt((i + 0.56f) / galaxies.size) * 0.87f
        result += sprite.copy(
            x = offset * cos(phi).toFloat(), y = offset * sin(phi).toFloat(),
            halfSize = layout.angularHalfSizeRadii(depth, 0.80f + 0.32f * sprite.rollDegrees / 360f),
        )
    }
    for (shell in shells) for ((i, sprite) in shell.sprites.withIndex()) {
        if (!sprite.isPoint || i % 3 != 0) continue
        val r = hypot(sprite.x, sprite.y) * clusterRadialScale(sprite, 1f)
        if (r < 0.105f) continue
        result += sprite
    }
    return ClusterApproachShell(result, false)
}

/** 把团的三维分布按实际投影重新分层，避免放大后只往窗外加点。 */
internal fun clusterDetailLayers(
    shells: List<ClusterApproachShell>,
    clusterRadiusM: Float,
    lensStrength: Float,
): List<ClusterApproachShell> {
    val layers = List(StructureApproachGeometry.LAYER_COUNT) { ArrayList<ClusterApproachSprite>() }
    var ordinal = 0
    for (shell in shells) for (sprite in shell.sprites) {
        val scale = clusterRadialScale(sprite, clusterRadiusM)
        val x = sprite.x * scale
        val y = sprite.y * scale
        val r = hypot(x, y) * if (sprite.isPoint) RadialProjection.projectedScale(x, y, 1f, lensStrength) else 1f
        layers[StructureApproachGeometry.detailLayer(r, ordinal++)] += sprite
    }
    return layers.map { ClusterApproachShell(it, blurred = false) }
}

private fun clusterRadialScale(sprite: ClusterApproachSprite, clusterRadiusM: Float): Float {
    if (sprite.isPoint) return 0.42f + 0.58f * (sprite.x * sprite.x + sprite.y * sprite.y)
    val layout = GalaxyClusterApproachLayout
    if (!layout.isInsideGalaxyCone(sprite.x, sprite.y, sprite.z)) return 1f
    val z = approachDepthM(sprite.z * clusterRadiusM) / layout.terminalClusterRadiusM()
    return (layout.eyeDistanceRadii - z) / (layout.eyeDistanceRadii - sprite.z)
}

/**
 * 把一层**星系团的成员贴片**画成一个 mesh、一次 draw call。
 *
 * ## 与另外三套四边形网格的分工
 *
 * | 网格 | 输入 | 何时建 |
 * | --- | --- | --- |
 * | `DeepSkyMesh` | 深空星表（2068 个真实天体） | 建窗时一次 |
 * | `VoidGalaxyMesh` | 虚空档的团成员（**天球方向**） | 进入虚空时 |
 * | `GalaxyModelMesh` | 单颗星系的底盘 + 6 k 星点 | 跃迁逼近一颗星系 |
 * | **本文件** | 团逼近的一层成员（**团内三维位置**） | 跃迁逼近一个团 |
 *
 * 四者都是"四边形 + 加法混合 + 不写深度 + 共用形态图集"，差别只在**坐标来源**
 * 与生命周期：本层与 `GalaxyModelMesh` 一样是跃迁表演件，表演结束就释放。
 *
 * ## 四边形为什么朝 +Z（局部 +Z 指向观察者）
 *
 * 与 `createGalaxyModelMeshModel` 的星点同一约定：模型摆在窗外、飞船沿视线正对目标，
 * 视点在整段表演里几乎不动（贴脸只放大、不靠近）。朝 +Z 的贴片在**最终缩放下**
 * 会随位置被甩到视野边缘，但因为它与像平面平行，投影不会拉斜 —— 这是这份
 * "原地放大"表演里最便宜也最不容易露馅的取向。
 *
 * ## 顶点色与烘色规则
 *
 * 与 `voidGalaxyTintColorOf` 完全一样：烘了色的图集格（星系格）顶点色只给**等效灰阶亮度**，
 * 否则"旋臂的蓝 + 顶点色的蓝"会叠成一块饱和的色板。柔边雾格没烘色，才用原始色。
 *
 * @param shell 一层贴片（`GalaxyClusterApproachLayout.shellsOf` 的产物）
 * @param clusterRadiusM 团的渲染半径（米）：贴片的团坐标是"半径 = 1"，这里乘成米
 * @return 可直接喂给 [MeshResource.createWithMeshModel] 的模型
 */
fun createClusterApproachMeshModel(
    shell: ClusterApproachShell,
    clusterRadiusM: Float,
    lensStrength: Float = 0f,
    memberScale: Float = 1f,
): MeshModel {
    require(clusterRadiusM > 0f) { "团半径必须为正，收到 $clusterRadiusM" }
    val sprites = shell.sprites
    val positions = ArrayList<Vector3>(sprites.size * VERTS_PER_SPRITE)
    val normals = ArrayList<Vector3>(sprites.size * VERTS_PER_SPRITE)
    val colors = ArrayList<Color4>(sprites.size * VERTS_PER_SPRITE)
    val uvs = ArrayList<Vector2>(sprites.size * VERTS_PER_SPRITE)
    val indices = ArrayList<Int>(sprites.size * INDICES_PER_SPRITE)

    // 0.22° 的点只占几像素。整格采样会把星团颗粒平均成黑色，改取无色光核的中央约 10 像素。
    val glow = deepSkyTileUvRect(TILE_SOFT_GLOW)
    val insetU = (glow.u1 - glow.u0) * 0.42f
    val insetV = (glow.v1 - glow.v0) * 0.42f
    val pointUv = DeepSkyTileUvRect(glow.u0 + insetU, glow.v0 + insetV, glow.u1 - insetU, glow.v1 - insetV)
    sprites.forEach { sprite ->
        val centerZ = approachDepthM(sprite.z * clusterRadiusM)
        val layout = GalaxyClusterApproachLayout
        val z = centerZ / layout.terminalClusterRadiusM()
        val radialScale = clusterRadialScale(sprite, clusterRadiusM)
        val rawX = sprite.x * clusterRadiusM * radialScale
        val rawY = sprite.y * clusterRadiusM * radialScale
        // 成员贴片已按前方 5° 视锥采样，额外放大会把它们挤出中心。
        val lens = if (sprite.isPoint) RadialProjection.projectedScale(rawX, rawY, clusterRadiusM, lensStrength) else 1f
        val spread = if (sprite.isPoint) lens else memberScale
        val centerX = rawX * spread
        val centerY = rawY * spread
        val oldDistance = layout.distanceFromEyeRadii(sprite.x, sprite.y, sprite.z)
        val newDistance = layout.distanceFromEyeRadii(sprite.x * radialScale, sprite.y * radialScale, z)
        val radius = hypot(centerX, centerY) / clusterRadiusM
        val halo = StructureApproachGeometry.haloWeight(radius)
        // 用稳定的随机转角在两种采样间分配光点。直接插值四边形大小和 UV 会在过渡带形成亮环。
        // 中心少量弥散光填补亚像素空隙，越往外越稀薄，远处全部使用完整的光晕格。
        val diffuse = memberScale == 1f && sprite.isPoint && sprite.rollDegrees >= 288f * (1f - halo)
        val halfSize = if (diffuse) {
            clusterRadiusM * (0.018f + 0.016f * halo)
        } else {
            val sizeScale = if (sprite.isPoint && memberScale > 1f) {
                // 用距离反推终态张角，避免深层点从侧面投影成大方块。
                memberScale * (layout.eyeDistanceRadii - z) / newDistance * 0.82f
            } else memberScale
            sprite.halfSize * clusterRadiusM * (newDistance / oldDistance) * sizeScale
        }
        // 非有限值（坏配方）直接跳过：写进网格会让整块 mesh 变成花屏
        if (!centerX.isFinite() || !centerY.isFinite() || !centerZ.isFinite() || !halfSize.isFinite()) {
            return@forEach
        }
        if (halfSize <= 0f) return@forEach

        // 切平面两条轴：切线 = 转角后的横轴，副切线 = 切线在 XY 面上顺转 90°
        val tangentX = tangentComponentX(sprite.rollDegrees)
        val tangentY = tangentComponentY(sprite.rollDegrees)
        val bitangentX = -tangentY
        val bitangentY = tangentX
        val baseIndex = positions.size
        // 顺序：左下 → 右下 → 右上 → 左上（与 UV 的 (u0,v0) (u1,v0) (u1,v1) (u0,v1) 对应）
        positions += Vector3(
            centerX - tangentX * halfSize - bitangentX * halfSize,
            centerY - tangentY * halfSize - bitangentY * halfSize,
            centerZ,
        )
        positions += Vector3(
            centerX + tangentX * halfSize - bitangentX * halfSize,
            centerY + tangentY * halfSize - bitangentY * halfSize,
            centerZ,
        )
        positions += Vector3(
            centerX + tangentX * halfSize + bitangentX * halfSize,
            centerY + tangentY * halfSize + bitangentY * halfSize,
            centerZ,
        )
        positions += Vector3(
            centerX - tangentX * halfSize + bitangentX * halfSize,
            centerY - tangentY * halfSize + bitangentY * halfSize,
            centerZ,
        )
        repeat(VERTS_PER_SPRITE) { normals += Vector3(0f, 0f, 1f) }

        val gain = when {
            diffuse -> 0.18f / (1f + radius * 7f)
            memberScale == 1f -> 1f
            sprite.isPoint -> 0.76f
            else -> 1.65f
        }
        val color = clusterSpriteColorOf(sprite, gain)
        repeat(VERTS_PER_SPRITE) { colors += color }

        val tileRect = when {
            !sprite.isPoint -> deepSkyTileUvRect(sprite.tileIndex)
            diffuse -> glow
            else -> pointUv
        }
        uvs += Vector2(tileRect.u0, tileRect.v0)
        uvs += Vector2(tileRect.u1, tileRect.v0)
        uvs += Vector2(tileRect.u1, tileRect.v1)
        uvs += Vector2(tileRect.u0, tileRect.v1)

        indices += baseIndex
        indices += baseIndex + 1
        indices += baseIndex + 2
        indices += baseIndex
        indices += baseIndex + 2
        indices += baseIndex + 3
    }

    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = uvs,
    )
}

/**
 * 建一层团贴片的 mesh 资源。
 *
 * @param model [createClusterApproachMeshModel] 的产物
 * @param clusterRadiusM 团的渲染半径（米），只用于包围盒
 * @param name 网格名（日志 / 调试器里认得出是哪一层）
 * @return 可直接挂到实体上的网格资源
 */
fun createClusterApproachMesh(
    model: MeshModel,
    clusterRadiusM: Float,
    name: String = "ClusterApproach",
): MeshResource =
    MeshResource.createWithMeshModel(model, clusterApproachBoundingBox(clusterRadiusM), name)

/**
 * 团贴片层的包围盒。
 *
 * 半边取 `1.3 × 团半径`：贴片中心最远在团半径上，再向外延伸半个贴片
 * （团缘团块最大 0.062 团半径）。包围盒只参与剔除、不影响绘制，偏大没有代价；
 * 偏小会被渲染层当成"不在视锥内"整体剔除，症状是"层建好了、画面里什么都没有"
 * （`VoidGalaxyMeshTest` 锁过同一条）。
 *
 * @param clusterRadiusM 团的渲染半径（米）
 */
fun clusterApproachBoundingBox(clusterRadiusM: Float): BoundingBox {
    val extent = clusterRadiusM * CLUSTER_APPROACH_BOUNDING_SCALE
    return BoundingBox(Vector3.ZERO, Vector3(extent, extent, extent))
}

/**
 * 一片团成员贴图的顶点色。
 *
 * 与 `voidGalaxyTintColorOf` 同一条规则（两处必须一致，否则团成员在两种观景点下颜色不同）：
 * 烘了色的图集格 → 顶点色只给等效灰阶亮度；没烘色的格（柔边雾格）→ 用原始色。
 *
 * @param sprite 一片贴图（rgb 已乘过亮度）
 */
internal fun clusterSpriteColorOf(sprite: ClusterApproachSprite, gain: Float = 1f): Color4 =
    if (isDeepSkyTileColorBaked(sprite.tileIndex)) {
        val gray = encodedLuminance(sprite.red, sprite.green, sprite.blue)
        Color4(gray * gain, gray * gain, gray * gain, 1f)
    } else {
        Color4(sprite.red * gain, sprite.green * gain, sprite.blue * gain, 1f)
    }

/**
 * 贴片转角的横轴在 X 上的分量（`cos`）。
 *
 * 转角把 `tangent` 朝 `bitangent` 转（右手系、朝观察者为顺时针），
 * 与 `voidGalaxyRotatedBasis` 的语义一致：同一个转角在团成员层与虚空层读出来是同一个方向。
 *
 * @param rollDegrees 转角（度）；非有限值时按 0 处理
 */
private fun tangentComponentX(rollDegrees: Float): Float =
    cos(rollRadiansOf(rollDegrees)).toFloat()

/**
 * 贴片转角的横轴在 Y 上的分量（`sin`）；与 [tangentComponentX] 是同一个转角。
 *
 * @param rollDegrees 转角（度）；非有限值时按 0 处理
 */
private fun tangentComponentY(rollDegrees: Float): Float =
    sin(rollRadiansOf(rollDegrees)).toFloat()

/** 转角（度）→ 弧度；非有限值按 0。 */
private fun rollRadiansOf(rollDegrees: Float): Double =
    Math.toRadians((if (rollDegrees.isFinite()) rollDegrees else 0f).toDouble())

/** 每片贴图 4 个顶点（两个三角形）。 */
private const val VERTS_PER_SPRITE = 4

/** 每片贴图 6 个索引。 */
private const val INDICES_PER_SPRITE = 6

/** 包围盒相对团半径的倍数。见 [clusterApproachBoundingBox]。 */
private const val CLUSTER_APPROACH_BOUNDING_SCALE = 1.3f
