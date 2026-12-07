package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.universe.DEEP_SKY_ATLAS_TILE_COUNT
import com.spacetraveler.universe.VoidGalaxy
import com.spacetraveler.universe.encodedLuminance
import com.spacetraveler.universe.isDeepSkyTileColorBaked
import kotlin.math.tan

/**
 * 把虚空档的成员星系画成**一个 mesh、一次 draw call** 的四边形。
 *
 * ## 与 `BodyImpostorMesh` / `DeepSkyMesh` 的分工
 *
 * | 层 | 输入 | 贴图 | 何时建 |
 * | --- | --- | --- | --- |
 * | 深空（`DeepSkyMesh`） | 深空星表（2068 个真实天体） | 形态图集 | 建窗时一次 |
 * | 系统天体（`BodyImpostorMesh`） | `SkyBody`（主星 + 行星） | 天体圆面 | 抵达行星系时 |
 * | **本层** | [VoidGalaxy]（团成员，程序化） | **形态图集**（与深空同一张） | 进入虚空时 |
 *
 * 三者都是"朝球心的四边形 + 加法混合 + 不写深度"。本层单独一层而不是并进深空层，
 * 是因为**生命周期不同**：深空层随窗口存在，本层随"在不在星系里"出现 / 消失。
 *
 * ## 形状来自形态，不是从类型硬编码
 *
 * 每个四边形取 [VoidGalaxy.tileIndex] 那一格（旋涡 / 椭圆由
 * `GalacticSkyLayout.morphologyOfGalaxy` 决定），UV 用 `deepSkyTileUvRect` 内缩半个纹素 ——
 * 否则双线性采样会把隔壁格的图案带进来，星系边缘出现一条"别人的旋臂"。
 *
 * ## 为什么四边形是正方的（不按位置角拉成椭圆）
 *
 * 程序化星系没有 `PosAng` / `MajAx` / `MinAx` 数据。给它编一组长短轴，会与"星表天体按
 * `PosAng` 对齐"撞车：同一片天里一半天体有观测方位、一半是编的，看起来像数据坏了。
 * 椭圆感交给贴图格自己（`E4` 那格本身就是扁的）。
 *
 * **转角（[VoidGalaxy.rollDegrees]）是另一件事**：它只把正方形绕视轴旋转，不改变长短轴比例，
 * 所以不会与星表的 `PosAng` 语义冲突 —— 那一条讲的是"椭圆长轴朝哪"，这里讲的是
 * "这一片贴图摆正了没有"。没有转角时整屏贴片都"正着摆"，一眼就是复制粘贴。
 *
 * @param galaxies 成员星系（`VoidSkyLayout.galaxiesOf` 的输出）
 * @param radiusM 四边形所在球半径（米）
 * @return 可直接喂给 `MeshResource.createWithMeshModel` 的模型
 */
fun createVoidGalaxyMeshModel(galaxies: List<VoidGalaxy>, radiusM: Float): MeshModel {
    val positions = ArrayList<Vector3>(galaxies.size * VERTS_PER_VOID_GALAXY)
    val normals = ArrayList<Vector3>(galaxies.size * VERTS_PER_VOID_GALAXY)
    val colors = ArrayList<Color4>(galaxies.size * VERTS_PER_VOID_GALAXY)
    val uvs = ArrayList<Vector2>(galaxies.size * VERTS_PER_VOID_GALAXY)
    val indices = ArrayList<Int>(galaxies.size * INDICES_PER_VOID_GALAXY)
    val tileUsage = IntArray(DEEP_SKY_ATLAS_TILE_COUNT)

    galaxies.forEach { galaxy ->
        // 退化方向（零向量）直接跳过：画到原点会变成贴脸的巨大方块
        if (galaxy.direction.lengthSquared() < 0.5f) return@forEach
        val direction = galaxy.direction.toVector3().normalize()
        val normal = direction.times(-1f)
        val center = direction.times(radiusM)
        val (tangent, bitangent) = voidGalaxyRotatedBasis(direction, galaxy.rollDegrees)
        // 半角 → 半边长用 tan：0.45°–1.5° 的小角度上 tan 与弧度等价，但大角径时不至于偏小
        val halfSize = (tan(Math.toRadians(galaxy.halfAngleDegrees.toDouble())) * radiusM).toFloat()
        if (!halfSize.isFinite() || halfSize <= 0f) return@forEach

        // 色度分工与 `DeepSkyMesh` 一致：烘了色的格（本层都是星系格）顶点色只给亮度。
        // 程序化星系的 tint 原本是逐星系的装饰色，压成等效灰阶才不会给烘进贴图的颜色再染一遍。
        val color = voidGalaxyTintColorOf(galaxy)
        val tileRect = deepSkyTileUvRect(galaxy.tileIndex)
        tileUsage[galaxy.tileIndex]++

        val baseIndex = positions.size
        positions += center.plus(tangent.times(-halfSize)).plus(bitangent.times(-halfSize))
        positions += center.plus(tangent.times(halfSize)).plus(bitangent.times(-halfSize))
        positions += center.plus(tangent.times(halfSize)).plus(bitangent.times(halfSize))
        positions += center.plus(tangent.times(-halfSize)).plus(bitangent.times(halfSize))

        repeat(VERTS_PER_VOID_GALAXY) {
            normals += normal
            colors += color
        }
        // UV 顺序与上面的顶点顺序一一对应（与 `DeepSkyMesh` 完全一致）
        uvs += Vector2(tileRect.u0, tileRect.v1)
        uvs += Vector2(tileRect.u1, tileRect.v1)
        uvs += Vector2(tileRect.u1, tileRect.v0)
        uvs += Vector2(tileRect.u0, tileRect.v0)

        indices += baseIndex
        indices += baseIndex + 1
        indices += baseIndex + 2
        indices += baseIndex
        indices += baseIndex + 2
        indices += baseIndex + 3
    }

    Log.i(
        TAG_VOID_GALAXY_MESH,
        "VOID-SKY: 星系网格 ${galaxies.size} 个，图集使用 " +
            tileUsage.withIndex().filter { it.value > 0 }.joinToString(" ") { "${it.index}:${it.value}" },
    )

    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = uvs,
    )
}

/**
 * 一颗虚空星系的顶点色（团成员层与目的地占位共用这一条规则）。
 *
 * 烘了色的图集格（本层都是星系格）顶点色只给**等效灰阶亮度**；没烘色的格才用原始 tint。
 * 两处分开写迟早不一致 —— 占位与团成员层是同一颗星系的两种画法。
 *
 * @param galaxy 星系列表里的一项（tint 已按需要折过亮度）
 * @return 顶点色（alpha 恒 1，亮度靠加法混合表达）
 */
internal fun voidGalaxyTintColorOf(galaxy: VoidGalaxy): Color4 =
    if (isDeepSkyTileColorBaked(galaxy.tileIndex)) {
        val gray = encodedLuminance(galaxy.red, galaxy.green, galaxy.blue)
        Color4(gray, gray, gray, 1f)
    } else {
        Color4(galaxy.red, galaxy.green, galaxy.blue, 1f)
    }

/**
 * 建虚空星系的 mesh 资源。
 *
 * @param model [createVoidGalaxyMeshModel] 的产物
 * @param radiusM 球半径（米）
 * @return 可直接挂到天球根上的网格资源
 */
fun createVoidGalaxyMesh(model: MeshModel, radiusM: Float): MeshResource =
    MeshResource.createWithMeshModel(model, voidGalaxyBoundingBox(radiusM), "VoidGalaxies")

/**
 * 虚空星系层的包围盒。
 *
 * ## 参数语义来自 `javap`（`core-6.1.9`）
 *
 * `BoundingBox(Vector3 center, Vector3 halfExtent)`：
 * `min = center − halfExtent`、`max = center + halfExtent`。
 * 所以**中心必须给原点** —— 传 `(−e,−e,−e)` 会得到 `[−2e, 0]` 这样一个偏向一侧的盒子
 * （同目录下深空层与系统天体层就是这样传的；它们靠 `getBoundingSphereRadius()`
 * 兜住了，但那不是本层该复制的写法）。
 *
 * 半边取 `1.2 × 球半径`：最大的贴片是雾团（半角 16°，`tan 16° ≈ 0.29 ×` 球半径），
 * 1.2 倍留足余量。偏小会被渲染层当成"不在视锥内"整体剔除，
 * 症状是"层装上了、什么也看不见"；包围盒只参与剔除、不影响绘制，偏大没有代价。
 *
 * @param radiusM 球半径（米）
 */
fun voidGalaxyBoundingBox(radiusM: Float): BoundingBox {
    val extent = radiusM * VOID_GALAXY_BOUNDING_RADIUS_SCALE
    return BoundingBox(Vector3.ZERO, Vector3(extent, extent, extent))
}

/**
 * 虚空星系层的球半径（米）。
 *
 * 取深空层的 [VOID_GALAXY_RADIUS_RATIO]：团成员星系在物理上比"背景里的遥远星系"
 * **近**，所以画在深空层之内。两层都是加法混合、不写深度，所以这个差只影响视差，
 * 不影响可见性（0.2% × 10 m = 2 cm，肉眼读不出，但排序语义是对的）。
 *
 * @param deepSkyRadiusM 深空层球半径（米）
 */
fun voidGalaxyRadiusM(deepSkyRadiusM: Float): Float = deepSkyRadiusM * VOID_GALAXY_RADIUS_RATIO

/** 每个星系 4 个顶点（两个三角形拼一个四边形）。 */
private const val VERTS_PER_VOID_GALAXY = 4

/** 每个星系 6 个索引（两个三角形）。 */
private const val INDICES_PER_VOID_GALAXY = 6

/** 包围盒相对球半径的倍数。见 [voidGalaxyBoundingBox]。 */
private const val VOID_GALAXY_BOUNDING_RADIUS_SCALE = 1.2f

/** 虚空星系层相对深空层的球半径比例。见 [voidGalaxyRadiusM]。 */
const val VOID_GALAXY_RADIUS_RATIO = 0.998f

/** 日志标签（与全局 TAG 一致，便于 `adb logcat -s SpaceTraveler` 过滤）。 */
private const val TAG_VOID_GALAXY_MESH = "SpaceTraveler"

/**
 * 由方向构造切平面的一对正交轴（虚空星系两层共用的那一份）。
 *
 * 与 `BodyImpostorMesh` / `DeepSkyMesh` 同一套退化处理：方向接近 ±Y 时改用 +X 当参考轴，
 * 否则叉积退化、四边形会塌成一条线。
 *
 * 团成员层（[createVoidGalaxyMeshModel]）与目的地占位（`VoidGalaxyImpostor`）必须用
 * **同一个**基：同一个方向在两层里朝向差一点点，切换的那一帧就看得见"歪一下"。
 * 名字带 `voidGalaxy` 前缀是为了不与同包其它 `tangentBasis` 副本撞签名。
 *
 * @param direction 单位方向
 * @return 两个与 [direction] 正交的单位切向量
 */
internal fun voidGalaxyTangentBasis(direction: Vector3): Pair<Vector3, Vector3> {
    val reference =
        if (kotlin.math.abs(direction.y) > 0.99f) Vector3(1f, 0f, 0f) else Vector3(0f, 1f, 0f)
    val tangent = crossProduct(reference, direction).normalize()
    val bitangent = crossProduct(direction, tangent).normalize()
    return tangent to bitangent
}

/**
 * 在 [voidGalaxyTangentBasis] 之上按**转角**旋转一对切向轴（团成员层与目的地占位共用）。
 *
 * ## 为什么转角烘进顶点，而不是写进实体四元数
 *
 * 天球根的姿态由 `skyRotation` 独占（每帧整体写入），实体四元数再塞一个转角会在下一帧
 * 被覆盖。而转角对一个贴片是**常量**，烘进顶点不产生任何每帧成本 —— 与角径、
 * 图集格同一条理由（见 [VoidGalaxyImpostor] 的"为什么不能沿用"）。
 *
 * ## 旋转方向
 *
 * 在切平面内把 `tangent` 朝 `bitangent` 转 `rollDegrees`（右手系、朝观察者为顺时针），
 * 与 `VoidSkyLayout` / `ClusterDockLayout` 里"按 id 派生转角"的语义一致。
 * 两处必须调**同一个**函数：同一个星系在团成员层与占位层朝向差一点点，切换那一帧会"歪一下"。
 *
 * @param direction 单位方向（指向该贴片）
 * @param rollDegrees 转角（度）；非有限值时按 0 处理
 * @return 旋转后的单位切向轴（`tangent × bitangent = direction` 保持右手系）
 */
internal fun voidGalaxyRotatedBasis(
    direction: Vector3,
    rollDegrees: Float,
): Pair<Vector3, Vector3> {
    val (baseTangent, baseBitangent) = voidGalaxyTangentBasis(direction)
    if (!rollDegrees.isFinite() || rollDegrees == 0f) return baseTangent to baseBitangent
    val rollRadians = Math.toRadians(rollDegrees.toDouble())
    val cosRoll = kotlin.math.cos(rollRadians).toFloat()
    val sinRoll = kotlin.math.sin(rollRadians).toFloat()
    val tangent = baseTangent.times(cosRoll).plus(baseBitangent.times(sinRoll))
    val bitangent = baseBitangent.times(cosRoll).plus(baseTangent.times(-sinRoll))
    return tangent to bitangent
}

/** 叉积（右手系）。SDK `Vector3` 的静态方法签名在不同版本里不一致，这里自己写。 */
private fun crossProduct(a: Vector3, b: Vector3): Vector3 =
    Vector3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x,
    )
