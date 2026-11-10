package com.spacetraveler.universe

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.platform.toVector3
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * 把 [SkyBody] 列表画成**一个 mesh、一次 draw call** 的公告板四边形。
 *
 * ## 为什么是四边形而不是球
 *
 * 行星在轨道距离上的物理张角只有 0.001° 量级（`celestial-generation-research.md` §7.1），
 * 造一个 5,120 面的 icosphere 去换 0.13 个屏幕像素是纯浪费；
 * 8 颗行星 + 主星就 4 万面。而深空层已经证明"朝向球心的四边形 + 径向衰减贴图"
 * 在加法混合下看起来就是天体。
 *
 * ## 四边形比物理张角大 [BODY_HALO_SCALE] 倍（**不是**画大了天体）
 *
 * 贴图（`BodyImpostorTexture`）把四边形的一半留给实心圆面、另一半留给外侧发光，
 * 圆面正好落在"物理角半径"对应的位置上。所以这里的 `halfSize` 是
 * `tan(半角) × 球半径 × 2.6`，天体的**圆面**仍然是 `SkyBody.halfAngleDegrees`，
 * 多出来的部分只是光晕。历史教训：直接用星点晕圈那种点状贴图时，
 * 1.14° 的恒星只剩 0.1° 的亮核，看起来"前方没有天体"。
 *
 * ## 有相位数据的行星走"极坐标圆盘"，其余仍是 1 个四边形
 *
 * 昼夜相位（[PlanetPhase]）是**逐顶点**的亮度：四边形只有 4 个顶点，
 * 明暗线只能是一条直线段，弯的晨昏线画不出来。所以给"够大且带相位"的行星
 * 生成一个极坐标网格（中心扇形 + 若干环），顶点色按球面法线算出来 ——
 * 于是晨昏线随相位角自然弯曲，而不是一条斜切的硬边。
 *
 * 门限 [PHASE_MIN_HALF_ANGLE_DEG]：小于它的行星在窗面上不到 3 个像素，
 * 逐顶点相位既看不出来、又白付顶点。
 *
 * ## 与 `DeepSkyMesh` 的三处差别
 *
 * | 项 | 深空层 | 本层 |
 * | --- | --- | --- |
 * | 半角 | 由星表的视直径决定（下限统一 0.11°） | 由 `SkyBody` 给定（恒星 / 行星各有下限） |
 * | 朝向 | 四边形长轴对齐星表的 `PosAng` | **长宽相等**：行星没有可读的方位角，画成圆盘 |
 * | 触发 | 建窗时一次性建好 | **抵达行星系时**才建，换系统时原地替换 |
 * | 贴图 | 同样是径向衰减，但按椭圆压扁 | **天体圆面 + 外发光**（`BodyImpostorTexture`），不是点状 PSF |
 * | 尺寸 | 四边形 = 视直径 | 四边形 = 视直径 × [BODY_HALO_SCALE]，**圆面**才等于视直径 |
 *
 * ## 内存
 *
 * 一个系统最多 1 + 8 个天体；不画相位时 36 个顶点、54 个索引可以忽略；
 * 画相位的行星每颗 [PHASE_SECTOR_COUNT] × ([PHASE_DISC_RING_COUNT] + [PHASE_HALO_RING_COUNT]) + 1 个顶点，
 * 而**同时**满足门限的通常只有 1–2 颗（其余行星角径在 0.01° 量级），所以总量仍是几百顶点。
 * 仍然做成"一份共享网格 + `replaceWithMeshModel` 原地替换"，因为
 * `createWithMeshModel` 实测约 0.5 s（KB §7.4），换系统时不能重建资源。
 *
 * @param bodies 天体（主星在前）
 * @param radiusM 四边形所在球半径（米）。必须**小于**深空层球半径，
 *   否则行星会被画在星系后面（它是"最近的"那一层，见 [SkyLayerRadii.bodyImpostorRadiusM]）
 * @return 可直接喂给 [MeshResource.createWithMeshModel] 的模型
 */
fun createBodyImpostorMeshModel(bodies: List<SkyBody>, radiusM: Float): MeshModel {
    val positions = ArrayList<Vector3>()
    val normals = ArrayList<Vector3>()
    val colors = ArrayList<Color4>()
    val uvs = ArrayList<Vector2>()
    val indices = ArrayList<Int>()

    bodies.forEach { body ->
        // 退化方向（零向量）直接跳过：画到原点会变成贴脸的巨大方块。
        // 判据用项目自己的 `Vec3`（SDK 的 `Vector3` 没有 lengthSquared），
        // 而且必须在 `normalize()` **之前**判 —— SDK 的 normalize 在零向量上会抛异常
        if (body.direction.lengthSquared() < 0.5f) return@forEach
        val direction = body.direction.toVector3().normalize()
        val center = direction.times(radiusM)

        val (tangent, bitangent) = tangentBasis(direction)
        // 半角 → 半边长：用 tan 而不是弧度近似，大角尺寸（恒星 0.6°）时才不偏小。
        // 再乘 BODY_HALO_SCALE：贴图里圆面只占四边形的一半，放大后圆面才等于物理张角
        val halfSize =
            (tan(Math.toRadians(body.halfAngleDegrees.toDouble())) * radiusM * BODY_HALO_SCALE).toFloat()
        if (!halfSize.isFinite() || halfSize <= 0f) return@forEach

        // 朝球心：从房间内部任何角度看都是正面（与星点 / 深空同一约定）
        val normal = direction.times(-1f)
        // 恒星 / 星系自己发光，没有相位；小角径的行星付不起网格（见 PHASE_MIN_HALF_ANGLE_DEG）
        val litFrom =
            body.sunDirectionStage
                ?.toVector3()
                ?.takeIf {
                    body.kind == SkyBodyKind.PLANET &&
                        body.halfAngleDegrees >= PHASE_MIN_HALF_ANGLE_DEG
                }

        if (litFrom != null) {
            appendPhaseDisc(
                positions = positions,
                normals = normals,
                colors = colors,
                uvs = uvs,
                indices = indices,
                center = center,
                tangent = tangent,
                bitangent = bitangent,
                normal = normal,
                view = direction,
                halfSize = halfSize,
                body = body,
                sunDirection = litFrom,
            )
        } else {
            appendPlainQuad(
                positions = positions,
                normals = normals,
                colors = colors,
                uvs = uvs,
                indices = indices,
                center = center,
                tangent = tangent,
                bitangent = bitangent,
                normal = normal,
                halfSize = halfSize,
                color = Color4(body.red, body.green, body.blue, 1f),
            )
        }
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
 * 追加**不带相位**的公告板四边形（4 顶点 / 2 三角形）。
 *
 * 强度全部编码在 RGB 里、alpha 恒为 1：加法混合按 `rgb×a` 还是 `rgb` 实现都一致。
 */
private fun appendPlainQuad(
    positions: MutableList<Vector3>,
    normals: MutableList<Vector3>,
    colors: MutableList<Color4>,
    uvs: MutableList<Vector2>,
    indices: MutableList<Int>,
    center: Vector3,
    tangent: Vector3,
    bitangent: Vector3,
    normal: Vector3,
    halfSize: Float,
    color: Color4,
) {
    val baseIndex = positions.size
    positions += center.plus(tangent.times(-halfSize)).plus(bitangent.times(-halfSize))
    positions += center.plus(tangent.times(halfSize)).plus(bitangent.times(-halfSize))
    positions += center.plus(tangent.times(halfSize)).plus(bitangent.times(halfSize))
    positions += center.plus(tangent.times(-halfSize)).plus(bitangent.times(halfSize))

    repeat(VERTS_PER_QUAD) {
        normals += normal
        colors += color
    }
    // 径向衰减贴图是中心对称的，覆盖 0–1 全幅即可
    uvs += Vector2(0f, 1f)
    uvs += Vector2(1f, 1f)
    uvs += Vector2(1f, 0f)
    uvs += Vector2(0f, 0f)

    indices += baseIndex
    indices += baseIndex + 1
    indices += baseIndex + 2
    indices += baseIndex
    indices += baseIndex + 2
    indices += baseIndex + 3
}

/**
 * 追加**带昼夜相位**的极坐标圆盘（中心扇形 + 圆面环 + 光晕环）。
 *
 * ## 几何
 *
 * 极坐标半径以**圆面半径**为单位（`r = 1` = 物理角半径 = 贴图里圆面边界）：
 * - 圆面：`r ∈ (0, 1]`，[PHASE_DISC_RING_COUNT] 圈；
 * - 光晕：`r ∈ (1, 1/DISC_EDGE_RATIO]`，[PHASE_HALO_RING_COUNT] 圈（最后一圈正好是四边形边界）。
 *
 * 顶点偏移 → 贴图 UV 的换算是 `uv = 0.5 ± 0.5 × DISC_EDGE_RATIO × (r·cosφ, r·sinφ)`，
 * 与四边形版本逐像素等价（圆面边界落在 `DISC_EDGE_RATIO` 处，见 `BodyImpostorTexture`）。
 *
 * ## 亮度
 *
 * 逐顶点调 [PlanetPhase.brightnessAt]：把圆面偏移当成球面法线的水平分量，
 * 于是晨昏线是**弯的**（顶点密的地方贴合球面的项线）。
 * 光晕的顶点按同一函数取值（它内部会把偏移压回圆面边缘），
 * 所以夜面外侧不会留一圈发亮的裙边。
 */
private fun appendPhaseDisc(
    positions: MutableList<Vector3>,
    normals: MutableList<Vector3>,
    colors: MutableList<Color4>,
    uvs: MutableList<Vector2>,
    indices: MutableList<Int>,
    center: Vector3,
    tangent: Vector3,
    bitangent: Vector3,
    normal: Vector3,
    view: Vector3,
    halfSize: Float,
    body: SkyBody,
    sunDirection: Vector3,
) {
    // 三个点积就是相位的全部输入（见 `PlanetPhase`）：与坐标系无关，所以不需要在这里再传姿态
    val starDotTangent = Vector3.dot(tangent, sunDirection)
    val starDotBitangent = Vector3.dot(bitangent, sunDirection)
    val starDotView = Vector3.dot(view, sunDirection)
    val baseRed = body.red
    val baseGreen = body.green
    val baseBlue = body.blue

    // 圆面半径（米）：四边形的 DISC_EDGE_RATIO 处正是物理角半径
    val discRadius = halfSize * DISC_EDGE_RATIO

    // 半径序列（以圆面为单位）：圆面内部逐圈加密，光晕只留两圈（它本来就是平的）
    val radii = ArrayList<Float>(1 + PHASE_DISC_RING_COUNT + PHASE_HALO_RING_COUNT)
    for (ring in 1..PHASE_DISC_RING_COUNT) {
        radii += ring.toFloat() / PHASE_DISC_RING_COUNT
    }
    for (ring in 1..PHASE_HALO_RING_COUNT) {
        // 从 1 线性铺到四边形边界（= 1 / DISC_EDGE_RATIO）
        val boundary = 1f / DISC_EDGE_RATIO
        radii += 1f + (boundary - 1f) * ring.toFloat() / PHASE_HALO_RING_COUNT
    }

    // 圆心的亮度（扇形所有三角形共用这一个顶点）
    val centerIndex = positions.size
    positions += center
    normals += normal
    uvs += Vector2(0.5f, 0.5f)
    colors += colorAt(baseRed, baseGreen, baseBlue, starDotTangent, starDotBitangent, starDotView, 0f, 0f)

    // 每圈的第一个顶点索引，供相邻两圈之间连四边形
    val ringStartIndices = IntArray(radii.size)
    radii.forEachIndexed { ringIndex, radius ->
        ringStartIndices[ringIndex] = positions.size
        for (sector in 0 until PHASE_SECTOR_COUNT) {
            val angle = sector.toFloat() / PHASE_SECTOR_COUNT * TWO_PI
            val cosAngle = cos(angle)
            val sinAngle = sin(angle)
            val offsetTangent = radius * cosAngle * discRadius
            val offsetBitangent = radius * sinAngle * discRadius
            positions += center.plus(tangent.times(offsetTangent)).plus(bitangent.times(offsetBitangent))
            normals += normal
            // 贴图 UV：以四边形半边长归一化（radius × DISC_EDGE_RATIO ∈ 0–1）
            val uvRadius = radius * DISC_EDGE_RATIO
            uvs +=
                Vector2(
                    0.5f + 0.5f * uvRadius * cosAngle,
                    0.5f - 0.5f * uvRadius * sinAngle,
                )
            colors +=
                colorAt(
                    baseRed,
                    baseGreen,
                    baseBlue,
                    starDotTangent,
                    starDotBitangent,
                    starDotView,
                    radius * cosAngle,
                    radius * sinAngle,
                )
        }
    }

    // 圆心扇形（第一圈）
    val firstRing = ringStartIndices[0]
    for (sector in 0 until PHASE_SECTOR_COUNT) {
        val current = firstRing + sector
        val next = firstRing + (sector + 1) % PHASE_SECTOR_COUNT
        indices += centerIndex
        indices += current
        indices += next
    }

    // 圈与圈之间：每格两个三角形，绕向与四边形版本一致（+T → +B 为逆时针）
    for (ringIndex in 0 until radii.size - 1) {
        val inner = ringStartIndices[ringIndex]
        val outer = ringStartIndices[ringIndex + 1]
        for (sector in 0 until PHASE_SECTOR_COUNT) {
            val innerCurrent = inner + sector
            val innerNext = inner + (sector + 1) % PHASE_SECTOR_COUNT
            val outerCurrent = outer + sector
            val outerNext = outer + (sector + 1) % PHASE_SECTOR_COUNT
            indices += innerCurrent
            indices += outerCurrent
            indices += outerNext
            indices += innerCurrent
            indices += outerNext
            indices += innerNext
        }
    }
}

/**
 * 一个相位顶点的颜色：基色 × 亮度（alpha 恒为 1，与四边形版本同一约定）。
 *
 * 抽出来只为让"乘法只写一处"——加减一个漫反射项时不必改 9 处。
 */
private fun colorAt(
    red: Float,
    green: Float,
    blue: Float,
    starDotTangent: Float,
    starDotBitangent: Float,
    starDotView: Float,
    offsetU: Float,
    offsetV: Float,
): Color4 {
    val brightness =
        PlanetPhase.brightnessAt(
            offsetU = offsetU,
            offsetV = offsetV,
            starDotTangent = starDotTangent,
            starDotBitangent = starDotBitangent,
            starDotView = starDotView,
        )
    return Color4(red * brightness, green * brightness, blue * brightness, 1f)
}

/**
 * 建天体 impostor 的 mesh 资源。
 *
 * @param bodies 天体列表（**不能为空**：0 顶点的网格在各实现上的行为不一致）
 * @param radiusM 球半径（米）
 */
fun createBodyImpostorMesh(bodies: List<SkyBody>, radiusM: Float): MeshResource =
    createBodyImpostorMesh(createBodyImpostorMeshModel(bodies, radiusM), radiusM)

/**
 * 建天体 impostor 的 mesh 资源（已经建好模型时用这条）。
 *
 * 单独留一个入口，是为了让调用方能在**同一份模型**上打日志（顶点数 / 张角）
 * 再喂给平台，避免为了记日志把模型重建两次。
 *
 * @param model [createBodyImpostorMeshModel] 的产物
 * @param radiusM 球半径（米）
 */
fun createBodyImpostorMesh(model: MeshModel, radiusM: Float): MeshResource =
    MeshResource.createWithMeshModel(model, bodyImpostorBoundingBox(radiusM), "SystemBodies")

/**
 * 天体 mesh 的包围盒（**必须比球半径大**）。
 *
 * 四边形按 [BODY_HALO_SCALE] 放大过，最大半角 12° 的天体最远顶点到
 * `0.15 × 半径` 之外；包围盒偏小会被渲染层当成"不在视锥内"整体剔除，
 * 症状又是"天体层装上了但什么也看不见"。这里取 2.2 倍半径留足余量，
 * 包围盒只参与剔除、不影响绘制，偏大没有代价。
 *
 * @param radiusM 球半径（米）
 */
fun bodyImpostorBoundingBox(radiusM: Float): BoundingBox {
    val extent = radiusM * BODY_BOUNDING_RADIUS_SCALE
    return BoundingBox(
        Vector3(-extent, -extent, -extent),
        Vector3(extent, extent, extent),
    )
}

/**
 * 由方向构造切平面的一对正交轴。
 *
 * 与 `StarPointMesh` / `DeepSkyMesh` 同一套退化处理：方向接近 ±Y 时改用 +X 当参考轴，
 * 否则叉积退化、四边形会塌成一条线。
 *
 * @param direction 单位方向
 * @return 两个与 [direction] 正交的单位切向量（`tangent × bitangent = direction`）
 */
private fun tangentBasis(direction: Vector3): Pair<Vector3, Vector3> {
    val reference = if (kotlin.math.abs(direction.y) > 0.99f) Vector3(1f, 0f, 0f) else Vector3(0f, 1f, 0f)
    val tangent = crossProduct(reference, direction).normalize()
    val bitangent = crossProduct(direction, tangent).normalize()
    return tangent to bitangent
}

/** 叉积（右手系）。SDK `Vector3` 的静态方法签名在不同版本里不一致，这里自己写。 */
private fun crossProduct(a: Vector3, b: Vector3): Vector3 =
    Vector3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x,
    )

/** 每个天体 4 个顶点（两个三角形拼一个四边形）。 */
private const val VERTS_PER_QUAD = 4

/**
 * 相位圆盘的扇区数（绕一圈多少格）。
 *
 * 24：地球开局 5.9° 角径在 2K 舷窗上圆面直径约 200 像素，一格 12.5° 对应临边约
 * 13 像素 —— 晨昏线的弯折在 13 像素的弦上已看不出折角。再加密只增加顶点。
 */
private const val PHASE_SECTOR_COUNT = 24

/**
 * 圆面内部的圈数（从中心到圆面边界）。
 *
 * 5：圆面半径方向 200 像素 / 2 = 100 像素被 5 圈切开，每圈 20 像素；
 * 相位亮度沿半径是 `√(1−r²)` 型（临边处变化最快），5 圈刚好把最陡的一段分到 1–2 层。
 */
private const val PHASE_DISC_RING_COUNT = 5

/**
 * 光晕圈数。
 *
 * 2：光晕的亮度已经由"临边取值 + 贴图 alpha 衰减"决定，顶点只负责**角度方向**的过渡，
 * 半径方向再加密看不出分别。
 */
private const val PHASE_HALO_RING_COUNT = 2

/**
 * 画昼夜相位的最小角径（度）。
 *
 * 0.15° 在 2K 舷窗上约 2.6 像素：再小的圆面连"半边亮"都挤不出一个像素，
 * 逐顶点相位纯属浪费（而且太阳系里 6 颗外行星都在 0.06° 以下）。
 */
private const val PHASE_MIN_HALF_ANGLE_DEG = 0.15f

/** 2π（弧度）。 */
private const val TWO_PI = (Math.PI * 2.0).toFloat()

/**
 * 包围盒相对球半径的倍数。
 *
 * 四边形按 [BODY_HALO_SCALE] 放大后，最大半角 12° 的天体顶点会到球外
 * `tan(12°) × 2.6 ≈ 0.55` 倍半径；取 2.2 倍留足余量。
 * 只影响视锥剔除，偏大没有运行时代价。
 */
const val BODY_BOUNDING_RADIUS_SCALE = 2.2f
