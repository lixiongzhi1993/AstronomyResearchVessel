package com.spacetraveler.window.shape

import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 一扇**外凸球冠**玻璃的网格（朝向与 `z` 约定沿用 [PortholeSolid]）。
 *
 * ## 几何口径（与施工图 §5.1 一致）
 *
 * 球心落在墙外一侧的转轴上，球面被墙面切下一个圆帽：
 * `d = √(R² − r²)`（球心到墙面的距离）、`sag = R − d`（矢高）。
 * 窗缘在墙面上（`z = 0`），玻璃向**房间外**鼓，顶点在 `z = −sag`。
 *
 * @param glass 玻璃面的三角形（单面；法线朝房间内侧 `+z`）
 * @param capRadiusM 球面半径 `R`（米）
 * @param rimRadiusM 窗缘半径 `r`（米）
 * @param sagittaM 矢高 `sag = R − d`（米，恒正）
 * @param apexZ 顶点所在的 `z`（米，恒为 `−sag`）
 */
data class SphericalCapPortholeMesh(
    val glass: List<MeshTriangle3>,
    val capRadiusM: Float,
    val rimRadiusM: Float,
    val sagittaM: Float,
    val apexZ: Float,
) {
    /** 球心到墙面的距离 `d = √(R² − r²)`（米）。 */
    val centerZ: Float get() = capRadiusM - sagittaM

    /** 给定离轴半径处的玻璃 `z`（米）；`ρ ≥ R` 时返回顶点值兜底。 */
    fun glassZAt(radialDistanceM: Float): Float {
        val innerSquared = capRadiusM * capRadiusM - radialDistanceM * radialDistanceM
        if (innerSquared <= 0f) return apexZ
        return centerZ - sqrt(innerSquared)
    }
}

/**
 * 由"球面半径 + 窗缘半径"造出外凸球冠的玻璃面。
 *
 * ## 为什么单独一份（不复用 `PortholeSolid`）
 *
 * [PortholeSolid] 的几何路径是**平面挤出**（`z ∈ [0, depth]` 的棱柱），
 * 它是舷窗窗框的形态。球冠是曲面，两者只共享"绕向/法线朝外"这一条约定，
 * 顶点生成、法线来源、包围盒都不同 —— 硬塞进挤出路径会让 `frameBandWindingIsConsistent`
 * 这类既有判据变成"有时成立"，比多一个文件更贵。
 *
 * ## 法线与绕向
 *
 * - 球心在 `(0, 0, d)`、点在 `p`，法线 `n = (球心 − p) / R` ⇒ 顶点处恰好 `+z`（朝房间内侧），
 *   与 [MeshTriangle3] "法线指向材质外侧"的约定一致（玻璃的"外侧"= 玩家所在的一侧）。
 * - 三角形顶点顺序按 `+z` 看逆时针（与 `PortholeSolid` 同一套右手定则），
 *   单测里逐面断言 `normal.z > 0`。
 *
 * @param capRadiusM 球面半径 `R`（米），必须为正
 * @param rimRadiusM 窗缘半径 `r`（米），必须满足 `0 < r < R`
 * @param ringCount 径向分段数（从顶点到窗缘），至少 1
 * @param segmentCount 周向分段数，至少 3
 * @return 玻璃网格；参数非法时抛 `IllegalArgumentException`（这是代码错误，不是运行时输入）
 */
fun buildSphericalCapPorthole(
    capRadiusM: Double,
    rimRadiusM: Double,
    ringCount: Int = SPHERICAL_CAP_DEFAULT_RING_COUNT,
    segmentCount: Int = SPHERICAL_CAP_DEFAULT_SEGMENT_COUNT,
): SphericalCapPortholeMesh {
    require(capRadiusM > 0.0) { "球面半径必须为正，收到 $capRadiusM" }
    require(rimRadiusM > 0.0) { "窗缘半径必须为正，收到 $rimRadiusM" }
    require(rimRadiusM < capRadiusM) { "窗缘半径 $rimRadiusM 必须小于球面半径 $capRadiusM" }
    require(ringCount >= 1) { "径向分段数至少 1，收到 $ringCount" }
    require(segmentCount >= 3) { "周向分段数至少 3，收到 $segmentCount" }

    val capRadius = capRadiusM.toFloat()
    val rimRadius = rimRadiusM.toFloat()
    val centerZ = sqrt(capRadius * capRadius - rimRadius * rimRadius)
    val sagitta = capRadius - centerZ

    // 顶点：环 0 = 顶点（ρ = 0），环 ringCount = 窗缘（ρ = rimRadius）。
    // 周向参数化 x = ρ·sinθ、y = ρ·cosθ（与既有舷窗的方位角约定同向）。
    val ringStart = IntArray(ringCount + 1)
    val positions = ArrayList<Point3>(ringCount * segmentCount + 1)
    for (ring in 0..ringCount) {
        val radialDistance = rimRadius * ring.toFloat() / ringCount
        ringStart[ring] = positions.size
        val countInRing = if (ring == 0) 1 else segmentCount
        for (segment in 0 until countInRing) {
            val angle = TWO_PI * segment / segmentCount
            val x = radialDistance * kotlin.math.sin(angle)
            val y = radialDistance * kotlin.math.cos(angle)
            // z = d − √(R² − ρ²)：ρ = 0 时 −sag（最外），ρ = r 时 0（墙面）
            val innerSquared = capRadius * capRadius - radialDistance * radialDistance
            val z = centerZ - sqrt(if (innerSquared > 0f) innerSquared else 0f)
            positions.add(Point3(x, y, z))
        }
    }

    val triangles = ArrayList<MeshTriangle3>(ringCount * segmentCount * 2)
    // 顶点环与第一圈之间是三角扇
    for (segment in 0 until segmentCount) {
        val next = (segment + 1) % segmentCount
        triangles.add(
            MeshTriangle3(
                first = positions[0],
                second = positions[ringStart[1] + next],
                third = positions[ringStart[1] + segment],
            ),
        )
    }
    // 其余环之间每格拆两个三角形
    for (ring in 1 until ringCount) {
        val innerStart = ringStart[ring]
        val outerStart = ringStart[ring + 1]
        for (segment in 0 until segmentCount) {
            val next = (segment + 1) % segmentCount
            val innerSegment = positions[innerStart + segment]
            val innerNext = positions[innerStart + next]
            val outerNext = positions[outerStart + next]
            val outerSegment = positions[outerStart + segment]
            triangles.add(MeshTriangle3(first = innerSegment, second = innerNext, third = outerNext))
            triangles.add(MeshTriangle3(first = innerSegment, second = outerNext, third = outerSegment))
        }
    }

    return SphericalCapPortholeMesh(
        glass = triangles,
        capRadiusM = capRadius,
        rimRadiusM = rimRadius,
        sagittaM = sagitta,
        apexZ = -sagitta,
    )
}

/** 默认径向分段数：12 段在 1 m 级球冠上每段 < 1° 折角，肉眼已无棱。 */
const val SPHERICAL_CAP_DEFAULT_RING_COUNT: Int = 12

/** 默认周向分段数：48 段让窗缘圆在 2 m 外仍看不出折线。 */
const val SPHERICAL_CAP_DEFAULT_SEGMENT_COUNT: Int = 48

/**
 * 球冠网格的分段数（径向环数 / 周向段数）。
 *
 * @param ringCount 从顶点到窗缘的环数
 * @param segmentCount 窗缘圆上的段数
 */
data class SphericalCapTessellation(
    val ringCount: Int,
    val segmentCount: Int,
)

/**
 * 按**几何尺寸**给出球冠的分段数（2026-12-02：窗缘半径从 0.42 m 扩到 0.84 m 时用）。
 *
 * ## 为什么不能一直用默认的 12 / 48
 *
 * 48 段在 `r = 0.42` 时弦长 `2r·sin(π/48) ≈ 0.055 m`；`r` 翻倍后同样 48 段的弦长
 * 变成 0.11 m —— 窗缘会看出明显的多边形棱。分段必须**跟着半径走**，
 * 而不是把窗口放大后沿用一个按下限调出来的常量。
 *
 * ## 判据（两条都取"保持现状的折线密度"）
 *
 * - 周向：目标弦长 [SPHERICAL_CAP_TARGET_CHORD_M] = 0.055 m（= 现状 `r=0.42`/48 段的弦长），
 *   `segmentCount = ceil(π / asin(0.055 / 2r))`，夹在 `[48, 256]`。
 * - 径向：目标角步长 [SPHERICAL_CAP_TARGET_RING_DEGREES] = 2.62°
 *   （旧口径 `a=31.4°` / 12 段的实际步长 2.613°，取略大值让向上取整仍是 12），
 *   `ringCount = ceil(a / 2.62°)`，夹在 `[12, 48]`。
 *
 * 顶点预算：`r=0.84` 时约 `96 × 20 ≈ 1.9k` 个顶点、3.8k 三角形，单扇窗一次性网格。
 *
 * @param capRadiusM 球面半径 `R`（米，`> 0`）
 * @param rimRadiusM 窗缘半径 `r`（米，`0 < r < R`）
 * @return 径向与周向分段数；参数非法时抛 `IllegalArgumentException`
 */
fun sphericalCapTessellation(
    capRadiusM: Double,
    rimRadiusM: Double,
): SphericalCapTessellation {
    require(capRadiusM > 0.0) { "球面半径必须为正，收到 $capRadiusM" }
    require(rimRadiusM > 0.0) { "窗缘半径必须为正，收到 $rimRadiusM" }
    require(rimRadiusM < capRadiusM) { "窗缘半径 $rimRadiusM 必须小于球面半径 $capRadiusM" }

    // 周向：弦长 ≥ 目标值 ⇒ 段数下限。asin 参数夹到 1，避免 r 很小时除出 >1。
    val halfChordRatio = (SPHERICAL_CAP_TARGET_CHORD_M / (2.0 * rimRadiusM)).coerceIn(1e-9, 1.0)
    val segments = ceil(kotlin.math.PI / asin(halfChordRatio)).toInt()
    val segmentCount = segments.coerceIn(SPHERICAL_CAP_MIN_SEGMENT_COUNT, SPHERICAL_CAP_MAX_SEGMENT_COUNT)

    // 径向：球冠从顶点到窗缘张开的角度 a = asin(r / R)。
    val capAngleDegrees = Math.toDegrees(asin((rimRadiusM / capRadiusM).coerceIn(0.0, 1.0)))
    val rings = ceil(capAngleDegrees / SPHERICAL_CAP_TARGET_RING_DEGREES).toInt()
    val ringCount = rings.coerceIn(SPHERICAL_CAP_MIN_RING_COUNT, SPHERICAL_CAP_MAX_RING_COUNT)

    return SphericalCapTessellation(ringCount = ringCount, segmentCount = segmentCount)
}

/** 周向目标弦长（米）：与旧口径 `r=0.42`、48 段的实际弦长一致，放哪里都不改变既有观感。 */
const val SPHERICAL_CAP_TARGET_CHORD_M: Double = 0.055

/** 径向目标角步长（度）：比旧口径 `a=31.4°` / 12 段的实际步长 2.613° 略大，向上取整后仍是 12 环。 */
const val SPHERICAL_CAP_TARGET_RING_DEGREES: Double = 2.62

/** 周向段数下限：低于它小窗也会出现折线。 */
const val SPHERICAL_CAP_MIN_SEGMENT_COUNT: Int = 48

/** 周向段数上限：`r=1.10` 时算出来约 126，留到 256 给更大的窗。 */
const val SPHERICAL_CAP_MAX_SEGMENT_COUNT: Int = 256

/** 径向环数下限：与旧默认值相同。 */
const val SPHERICAL_CAP_MIN_RING_COUNT: Int = 12

/** 径向环数上限：防止极端参数把顶点预算打爆（48 环 ≈ 12k 顶点）。 */
const val SPHERICAL_CAP_MAX_RING_COUNT: Int = 48

private const val TWO_PI: Float = (2.0 * Math.PI).toFloat()

/**
 * 球冠舷窗的**窗框圈**：绕窗缘圆的一圈金属环（有厚度，不是贴纸）。
 *
 * ## 四个面与它们的朝外方向
 *
 * | 面 | 位置 | 法线 |
 * | --- | --- | --- |
 * | 前环面 | `z = +frontM`（伸进房间） | `+z` |
 * | 后环面 | `z = −backM`（埋进墙里） | `−z` |
 * | 外壁 | `ρ = rim + width` | 径向朝外 |
 * | 内壁 | `ρ = rim` | 径向朝内（朝向孔心） |
 *
 * ## 为什么不做成"挤出一圈平面"
 *
 * 内壁是玩家凑近看目镜时会扫到的面（视线从窗缘旁边掠过）；
 * 如果只画前环面，斜看时能直接看穿到墙外去。
 *
 * @param rimRadiusM 窗缘半径 `r`（米），必须为正
 * @param widthM 环的径向宽度（米），必须为正
 * @param frontM 伸进房间的深度（米，`> 0`）
 * @param backM 埋进墙里的深度（米，`> 0`）
 * @param segmentCount 周向分段数，至少 3
 * @return 窗框三角形（绕向 / 法线沿用 [MeshTriangle3] 的外侧约定）
 */
fun buildSphericalCapBezel(
    rimRadiusM: Double,
    widthM: Double,
    frontM: Double,
    backM: Double,
    segmentCount: Int = SPHERICAL_CAP_DEFAULT_SEGMENT_COUNT,
): List<MeshTriangle3> {
    require(rimRadiusM > 0.0) { "窗缘半径必须为正，收到 $rimRadiusM" }
    require(widthM > 0.0) { "环宽必须为正，收到 $widthM" }
    require(frontM > 0.0) { "前伸深度必须为正，收到 $frontM" }
    require(backM > 0.0) { "后埋深度必须为正，收到 $backM" }
    require(segmentCount >= 3) { "周向分段数至少 3，收到 $segmentCount" }

    val innerRadius = rimRadiusM.toFloat()
    val outerRadius = (rimRadiusM + widthM).toFloat()
    val frontZ = frontM.toFloat()
    // 向房间外埋：z 为负
    val backZ = -backM.toFloat()
    val triangles = ArrayList<MeshTriangle3>(segmentCount * 8)

    // 角度参数化与球冠一致：x = ρ·sinθ、y = ρ·cosθ
    fun ringPoint(radius: Float, segment: Int, z: Float): Point3 {
        val angle = TWO_PI * (segment % segmentCount) / segmentCount
        return Point3(radius * sin(angle), radius * cos(angle), z)
    }

    for (segment in 0 until segmentCount) {
        val next = (segment + 1) % segmentCount
        // 前环面（法线 +z）
        val frontInnerSeg = ringPoint(innerRadius, segment, frontZ)
        val frontInnerNext = ringPoint(innerRadius, next, frontZ)
        val frontOuterSeg = ringPoint(outerRadius, segment, frontZ)
        val frontOuterNext = ringPoint(outerRadius, next, frontZ)
        triangles.add(MeshTriangle3(frontInnerSeg, frontInnerNext, frontOuterNext))
        triangles.add(MeshTriangle3(frontInnerSeg, frontOuterNext, frontOuterSeg))

        // 后环面（法线 −z）：绕序与前环面相反
        val backInnerSeg = ringPoint(innerRadius, segment, backZ)
        val backInnerNext = ringPoint(innerRadius, next, backZ)
        val backOuterSeg = ringPoint(outerRadius, segment, backZ)
        val backOuterNext = ringPoint(outerRadius, next, backZ)
        triangles.add(MeshTriangle3(backInnerNext, backInnerSeg, backOuterSeg))
        triangles.add(MeshTriangle3(backInnerNext, backOuterSeg, backOuterNext))

        // 外壁（法线径向朝外）
        triangles.add(MeshTriangle3(frontOuterSeg, frontOuterNext, backOuterNext))
        triangles.add(MeshTriangle3(frontOuterSeg, backOuterNext, backOuterSeg))

        // 内壁（法线朝向孔心 = 径向朝内）
        triangles.add(MeshTriangle3(frontInnerNext, frontInnerSeg, backInnerSeg))
        triangles.add(MeshTriangle3(frontInnerNext, backInnerSeg, backInnerNext))
    }
    return triangles
}
