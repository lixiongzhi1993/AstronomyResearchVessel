package com.spacetraveler.universe.adapter

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyTint
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 一条**行星轨道线**（渲染层输入）：天球上的一串方向 + 逐点亮度。
 *
 * ## 为什么不再用「角距 + 方位角」描述
 *
 * 旧结构（`OrbitArcTarget`）把轨道线当成"以主星为圆心的小圆"：给一个角距 + 一个方位角
 * 就能画，因为它假设行星摆在 `SystemSkyLayout` 的**显示约定**位置上（1.6°–34° 均匀铺开）。
 * 超巡一旦按天文尺度摆行星（`SystemSkyFromCruise`，单位 AU），这套参数就与行星的真实
 * 方向脱钩 —— 实测现象就是"黄线不穿过行星"。
 *
 * 现在轨道线由**船位 + 半长轴**直接投影出来（见 `navigation/SystemOrbitRings.kt`），
 * 每颗行星的轨道是一条**任意形状的闭合曲线**，唯一的通用描述就是一串方向。
 *
 * @param directions 天球方向（单位向量，首尾同向 = 闭合）；相邻两点连成一段线
 * @param fades 逐点亮度系数（0 = 不画，1 = 满亮度），长度必须等于 [directions]
 * @param tint 线性空间颜色。导航线与小行星带都按透明度混合。
 * @param halfWidthDegrees 线宽**半**角（度）：顶点偏移按 `半径 × tan(半角)` 落在天球球面内，
 *   所以屏幕上的粗细只由视场决定，与天体远近无关
 */
data class OrbitRingPath(
    val directions: List<Vec3>,
    val fades: List<Float>,
    val tint: SkyTint,
    val halfWidthDegrees: Float = ORBIT_LINE_HALF_WIDTH_DEG,
    val kind: OrbitPathKind = OrbitPathKind.ORBIT,
)

/** 相邻的 BELT_ROW 共享方位采样，沿径向相连。极侧视时仅保留一条 BELT_EDGE。 */
enum class OrbitPathKind { ORBIT, BELT_ROW, BELT_EDGE }

private const val BELT_MAX_ALPHA = 0.32f
private const val BELT_MAX_CHANNEL = 0.055f

/**
 * 一条轨道线的样式（颜色 + 线宽）：与实际几何分开，便于单测，也避免"锁定"这件事
 * 散落在渲染层的三元表达式里。
 *
 * @param tint 顶点色（线性空间）
 * @param halfWidthDegrees 线宽半角（度）
 */
data class OrbitRingStyle(
    val tint: SkyTint,
    val halfWidthDegrees: Float,
)

/**
 * 取轨道线样式：锁定目标的轨道**更亮 + 更粗**，其余同色压暗、标准宽度。
 *
 * ## 为什么要两个通道
 *
 * 只有亮度差（0.45 → 0.85）在屏幕上并不可靠：当线压在明亮的银河带上，
 * 亮度差会被背景吃掉；而 2K 舷窗上 0.12° 只有 2.4 px，亮度差在 2 px 的线里也不明显。
 * 线宽差（0.12° → 0.18°）是**几何**差异，缩到 2–4 px 仍然读得出"这条更粗 = 我正在去这里"。
 *
 * 为什么不做成"锁定换色相"：锁定之外的线是背景信息，换色会让画面出现两种导航主色，
 * 与「主色只有一个」的 HUD 约定冲突（见 `hud/HudPanelSpec` 的强调黄）。
 *
 * @param locked 这条轨道线是否属于锁定目标
 */
fun orbitRingStyleOf(locked: Boolean): OrbitRingStyle =
    if (locked) {
        OrbitRingStyle(tint = ORBIT_LINE_LOCKED_TINT, halfWidthDegrees = ORBIT_LINE_LOCKED_HALF_WIDTH_DEG)
    } else {
        OrbitRingStyle(tint = ORBIT_LINE_TINT, halfWidthDegrees = ORBIT_LINE_HALF_WIDTH_DEG)
    }

/**
 * 普通轨道线的顶点色（线性空间）：导航主色 `#FFD84A` × 0.45。
 *
 * 压暗是有理由的：轨道线是**背景信息**，不能抢过星点与行星。
 */
private val ORBIT_LINE_TINT = SkyTint(0.45f, 0.32f, 0.027f)

/** 锁定目标的轨道线：同一色相 × 0.85（亮一档，作为"正在导航到这里"的提示）。 */
private val ORBIT_LINE_LOCKED_TINT = SkyTint(0.85f, 0.61f, 0.05f)

/**
 * 把若干条轨道线烘成一个 mesh（**一次 draw call**）。
 *
 * ## 几何
 *
 * 相邻两点 `d(i) / d(i+1)` 连成一个四边形，宽度沿球面切向偏移：
 *
 * ```
 *   切线 t  = normalize(d(i+1) − d(i))
 *   侧向 s  = normalize(d × t)                      // 球切平面内，垂直轨道线
 *   顶点    = d·R ± s·(R·tan(半角宽))               // 角宽度恒定 ⇒ 屏幕线宽与距离无关
 * ```
 *
 * 侧向只与方向有关、与距离无关，这就是"无论远近同样粗细"的全部来源 ——
 * 不需要按距离缩放，也不需要透视补偿。
 *
 * ## 断点
 *
 * 下列两种情况会让一段不画（而不是画出一条横跨天空的长条）：
 * 1. 两端亮度都是 0（船贴着这条轨道飞过时的近距剔除，见 `SystemOrbitRings`）；
 * 2. 两端方向的夹角超过 [MAX_RING_SEGMENT_DEGREES]（采样点跨过了船舷，
 *    弦会切进天球内部）。丢掉这一段比画一条"从头顶穿过去"的斜线更接近真实观感。
 *
 * @param paths 要画的轨道线（每条自带颜色与线宽）
 * @param radiusM 天球半径（米），必须与调用方的天体层半径一致
 * @return 可直接喂给 [MeshResource.createWithMeshModel] 的模型
 */
fun createOrbitRingMeshModel(
    paths: List<OrbitRingPath>,
    radiusM: Float,
): MeshModel {
    val buffer = OrbitRingBuffer(includeNormals = true)
    buffer.build(paths, radiusM)
    return buffer.toModel()
}

/**
 * 场景线程轮流写入各组轨道的暂存区。普通模型和动态流共用同一套闭环、断口及带状尘埃算法。
 * 有效范围由 vertexCount 和 indexCount 限定，缩短时不上传尾部旧数据。
 */
internal class OrbitRingBuffer(private val includeNormals: Boolean = false) {
    var vertices = FloatArray(0)
        private set
    var indices = IntArray(0)
        private set
    var vertexCount = 0
        private set
    var indexCount = 0
        private set
    private val normals = if (includeNormals) ArrayList<Vector3>() else null

    /** 与 DynamicSkyMesh 一致，每顶点依次写 XYZ、RGBA、UV。 */
    private fun vertex(direction: Vec3, x: Float, y: Float, z: Float, path: OrbitRingPath, fade: Float) {
        var offset = vertexCount * STRIDE
        if (offset + STRIDE > vertices.size) vertices = vertices.copyOf(maxOf(256 * STRIDE, vertices.size * 2))
        val tint = path.tint
        val dust = path.kind != OrbitPathKind.ORBIT
        // 所有星系的尘带共享亮度上限，按比例保留各自色相。
        val scale = if (dust) BELT_MAX_CHANNEL / maxOf(BELT_MAX_CHANNEL, tint.red, tint.green, tint.blue) else 1f
        vertices[offset++] = x
        vertices[offset++] = y
        vertices[offset++] = z
        vertices[offset++] = tint.red * scale
        vertices[offset++] = tint.green * scale
        vertices[offset++] = tint.blue * scale
        vertices[offset++] = (if (dust) BELT_MAX_ALPHA else 1f) * fade.coerceIn(0f, 1f)
        vertices[offset++] = 0.5f
        vertices[offset] = 0.5f
        normals?.add(Vector3(-direction.x, -direction.y, -direction.z))
        vertexCount++
    }

    private fun index(value: Int) {
        if (indexCount == indices.size) indices = indices.copyOf(maxOf(768, indices.size * 2))
        indices[indexCount++] = value
    }

    /** 仅首建或平台不支持动态流时走完整模型。 */
    fun toModel(): MeshModel = MeshModel(
        positions = List(vertexCount) { i ->
            val j = i * STRIDE
            Vector3(vertices[j], vertices[j + 1], vertices[j + 2])
        },
        triangleIndices = List(indexCount) { indices[it] },
        normals = requireNotNull(normals).toList(),
        colors = List(vertexCount) { i ->
            val j = i * STRIDE + 3
            Color4(vertices[j], vertices[j + 1], vertices[j + 2], vertices[j + 3])
        },
        uv0 = List(vertexCount) { Vector2(0.5f, 0.5f) },
    )

    /** 顶点数相同也可能在不同位置断开。逐项比较已安装的独立索引快照。 */
    fun sameIndices(previous: IntArray?): Boolean {
        if (previous == null || previous.size != indexCount) return false
        for (i in previous.indices) if (indices[i] != previous[i]) return false
        return true
    }

    fun build(paths: List<OrbitRingPath>, radiusM: Float) {
        vertexCount = 0
        indexCount = 0
        normals?.clear()
        if (paths.isEmpty() || !radiusM.isFinite() || radiusM <= 0f) return
        val minSegmentDot = cos(Math.toRadians(MAX_RING_SEGMENT_DEGREES.toDouble())).toFloat()

        var previousRow = -1
        var previousColumns = 0
        paths.forEach { path ->
            if (path.kind == OrbitPathKind.BELT_ROW) {
                // 相邻径向采样只共享一条边。即便带宽小于一个像素也没有多圈重复加亮。
                val columns = path.directions.size - 1
                val row = vertexCount
                for (i in 0 until columns) {
                    val d = path.directions[i]
                    vertex(d, d.x * radiusM, d.y * radiusM, d.z * radiusM, path, path.fades[i])
                    if (previousRow < 0 || previousColumns != columns) continue
                    val next = (i + 1) % columns
                    index(previousRow + i)
                    index(row + i)
                    index(row + next)
                    index(previousRow + i)
                    index(row + next)
                    index(previousRow + next)
                }
                previousRow = row
                previousColumns = columns
                return@forEach
            }
            previousRow = -1
            // 线宽逐条算：锁定目标那条更粗（`orbitRingStyleOf`）。坏参数只让这一条不画，
            // 不要让它把整层线都吃掉。
            val halfWidthM = (radiusM * tan(Math.toRadians(path.halfWidthDegrees.toDouble()))).toFloat()
            if (!halfWidthM.isFinite() || halfWidthM <= 0f) return@forEach
            val count = minOf(path.directions.size, path.fades.size)
            if (count < 2) return@forEach

            // 相邻段共享左右顶点。两段法线的平分线给出圆滑接缝，断口只用有效一侧。
            // 闭环末点复用起点，遇到共面投影折返时不把相反的左右边接成交叉带。
            val last = count - 1
            val closed = path.directions.first() == path.directions[last] && path.fades.first() == path.fades[last]
            fun sideAt(i: Int): Vec3? {
                if (i !in 0 until last || (path.fades[i] <= 0f && path.fades[i + 1] <= 0f)) return null
                val start = path.directions[i]
                val end = path.directions[i + 1]
                if (Vec3.dot(start, end) < minSegmentDot) return null
                return unitOf(Vec3.cross(start, end))
            }
            fun pair(i: Int, side: Vec3): Int {
                val base = vertexCount
                val direction = path.directions[i]
                val fade = path.fades[i]
                val x = direction.x * radiusM
                val y = direction.y * radiusM
                val z = direction.z * radiusM
                val dx = side.x * halfWidthM
                val dy = side.y * halfWidthM
                val dz = side.z * halfWidthM
                vertex(direction, x + dx, y + dy, z + dz, path, fade)
                vertex(direction, x - dx, y - dy, z - dz, path, fade)
                return base
            }
            var previous = if (closed) sideAt(last - 1) else null
            var startPair = -1
            var seamPair = -1
            for (i in 0..last) {
                val next = sideAt(i)
                val incoming = previous
                val join = if (incoming != null && next != null && Vec3.dot(incoming, next) > -0.9f) {
                    unitOf(incoming + next)
                } else null
                val endPair = when {
                    i == last && seamPair >= 0 -> seamPair
                    join != null -> pair(i, join)
                    i > 0 && incoming != null -> pair(i, incoming)
                    else -> -1
                }
                if (i == 0 && join != null) seamPair = endPair
                if (startPair >= 0 && endPair >= 0) {
                    index(startPair)
                    index(endPair)
                    index(endPair + 1)
                    index(startPair)
                    index(endPair + 1)
                    index(startPair + 1)
                }
                startPair = when {
                    next == null -> -1
                    join != null -> endPair
                    else -> pair(i, next)
                }
                previous = next
            }
        }

    }

    companion object {
        const val STRIDE = 9
    }
}

/**
 * 把一串天球方向烘成**一条闭合细线**（世界视界线用；与轨道线同一套几何）。
 *
 * ## 为什么与轨道线共用几何
 *
 * 顶点偏移都是"球切平面内 `半径 × tan(半角)`"，所以**屏幕上的线宽只由视场决定**，
 * 与天体远近、与天球半径都无关 —— 这就是"细线（玩家视角）"的全部来源，
 * 不需要按距离缩放，也不需要透视补偿。
 *
 * ## 与 [createOrbitRingMeshModel] 的差别只有两点
 *
 * 1. **自动闭合**：视界线是一整圈，方向串不重复首点（`WorldHorizon.solidRingDirections`
 *    返回 128 个互不相同的方向）。漏掉最后一段会在环上留一个缺口，而缺口正好落在
 *    玩家正后方时几乎永远看不见，属于"最难在截图里发现"的缺陷。
 * 2. **亮度恒为 1**：视界线没有"近距剔除"这回事（轨道线贴着飞过时会渐隐，见
 *    [OrbitRingPath.fades]）。
 *
 * 为什么不直接改调 `createOrbitRingMeshModel`：那个名字说的是"轨道"，视界线复用它
 * 会让读代码的人自己去猜两者是不是同一套几何。留一个能读懂名字的入口。
 *
 * @param directions 闭合环上的采样方向（单位向量，**不必**首尾相同：本函数补闭合段）
 * @param radiusM 天球半径（米），必须与调用方天体层的半径一致
 * @param halfWidthDegrees 线宽**半**角（度）：全宽 2× 这个值
 * @param tint 顶点色（线性空间）
 * @return 可直接喂给 `MeshResource.createWithMeshModel` 的模型；入参不足时是空网格
 */
fun createClosedSkyLineMeshModel(
    directions: List<Vec3>,
    radiusM: Float,
    halfWidthDegrees: Float,
    tint: SkyTint,
): MeshModel =
    createOrbitRingMeshModel(closedSkyLinePaths(directions, halfWidthDegrees, tint), radiusM)

/** 全量创建与动态顶点写入共享闭合段、线宽和着色，避免首帧与续帧几何不一致。 */
internal fun closedSkyLinePaths(
    directions: List<Vec3>,
    halfWidthDegrees: Float,
    tint: SkyTint,
): List<OrbitRingPath> {
    if (directions.isEmpty()) return emptyList()
    val closed = ArrayList<Vec3>(directions.size + 1)
    closed.addAll(directions)
    closed.add(directions.first())
    return listOf(OrbitRingPath(closed, List(closed.size) { 1f }, tint, halfWidthDegrees))
}

/**
 * 轨道线网格的包围盒。
 *
 * 线贴在天球上（半径 `radiusM`），任意方位都可能出现；直接给整个球，
 * 省掉"按顶点算盒子"的每次重建开销，也不会把窗口边缘的线提前剔除掉。
 *
 * 盒心必须是实体原点：`BoundingBox(中心, 半尺寸)` 的第一个参数是中心，旧写法把
 * `(-e,-e,-e)` 当中心，盒落到 `(-2e..0)³`（KB C77 / BUG-0164）。
 *
 * @param radiusM 天球半径（米）
 */
fun orbitRingBoundingBox(radiusM: Float): BoundingBox {
    val extent = radiusM * 1.02f
    return BoundingBox(
        Vector3.ZERO,
        Vector3(extent, extent, extent),
    )
}

/** 一条轨道线的**线宽半角**（度）：全宽 0.12°。 */
const val ORBIT_LINE_HALF_WIDTH_DEG = 0.06f

/**
 * 轨道线网格分成几组（2026-11-10，BUG-0065 §12/§13）。
 *
 * ## 为什么拆组
 *
 * `replaceWithMeshModel` 按顶点线性计费（KB `06-api-surface` §7.4.1：11.5 ms / 1000 顶点）。
 * 13 条 × 128 段整块替换要 **79–95 ms**，超巡时每 4 帧一次 ⇒ 主线程一半时间在做这件事。
 * 拆组后每次只重传"真的变了"的那一组（判据见 `orbitRingGroupChanged`）。
 *
 * ## 为什么是 6（模拟器实测，不是估算）
 *
 * | 组数 | 单组段数 | 单次 `ST/cruiseOrbitRings` | 首建（分帧，每组约 0.5 s） | 超巡 `帧体均 / 最大` |
 * | --- | --- | --- | --- | --- |
 * | 1（整块） | 1664 | 90–111 ms | 0.5 s | 31.4 / 165 ms |
 * | 3 | 640 / 512 | 44–48 ms（swap 36–39） | 3 帧 | 31.1 / 112.8 ms |
 * | **6** | **384 / 256** | **19 ms**（掉出慢帧榜） | **6 帧（约 9 s 内陆续出现）** | **22.0 / 71.2 ms** |
 *
 * 3 组的 39 ms 仍然大于"帧间隔的一半"，每次重建都会把那一帧压到 8 fps 左右；
 * 6 组把单次压到 **19 ms**（≈ 半个 42 ms 帧），已经不再进 50 ms 的慢帧榜。
 *
 * 代价是首建要 6 帧、轨道线在进系后约 9 s 内逐组出现（内组最先，玩家先看到离自己最近的）。
 * 这个代价可以接受：轨道线本来就是"地图"层，不是第一眼的画面主体。
 */
const val ORBIT_RING_GROUP_COUNT = 6

/**
 * 把一条轨道线列表按半长轴顺序（内→外）均分成 [groupCount] 组（纯函数）。
 *
 * 用"下标均分"而不是"按 AU 阈值分"：行星系的半长轴范围从 0.4 到 30 AU 都有，
 * 固定阈值会在缺内行星的系里把分组变成一组或两组；按下标分则永远每组都有线。
 *
 * @param paths 完整轨道线列表（与 `system.planets` 同序、内→外）
 * @param groupCount 组数（产品 = [ORBIT_RING_GROUP_COUNT]）
 * @return 长度固定为 [groupCount] 的列表；空系返回全部空组
 */
internal fun splitOrbitRingGroups(
    paths: List<OrbitRingPath>,
    groupCount: Int = ORBIT_RING_GROUP_COUNT,
): List<List<OrbitRingPath>> {
    val groups = List(groupCount) { ArrayList<OrbitRingPath>() }
    if (groupCount == 0) return groups
    val planets = paths.count { it.kind == OrbitPathKind.ORBIT }
    // 尘带的径向行必须留在同一网格中。没有尘带时，行星照常用满六组。
    val planetGroups = if (planets < paths.size && groupCount > 1) groupCount - 1 else groupCount
    var index = 0
    for (path in paths) {
        val group = if (path.kind == OrbitPathKind.ORBIT) index++ * planetGroups / planets else groupCount - 1
        groups[group].add(path)
    }
    return groups
}

/**
 * 新的一批轨道线进来时，每一组**该不该显示**（纯函数）。
 *
 * ## 锁的是"换到行星更少的系"这条路径（BUG-0278）
 *
 * 六个组一旦建过网格就常驻（只做显隐）。新系统只有 1 颗行星时，第 1–5 组分不到线，
 * 如果调用方对空组"跳过不动"，上一次行星系烘进去的网格会继续留在窗外 ——
 * 表现是"HUD 说行星 1 颗，舷窗里却是七八条同心轨道，中间那颗星还不在环心"。
 *
 * 所以判据必须是**显式**的：分到线的组才显示，空组一律收掉。
 *
 * @param paths 这一帧要画的全部轨道线（与 `system.planets` 同序）
 * @param groupCount 组数（产品 = [ORBIT_RING_GROUP_COUNT]）
 * @return 长度 = [groupCount]；`true` = 这一组属于当前行星系、应显示
 */
internal fun orbitGroupShouldShow(
    paths: List<OrbitRingPath>,
    groupCount: Int = ORBIT_RING_GROUP_COUNT,
): BooleanArray {
    val groups = splitOrbitRingGroups(paths, groupCount)
    return BooleanArray(groupCount) { index -> groups[index].isNotEmpty() }
}

/**
 * 单组轨道线"要不要重烘"的方向容差（度）。
 *
 * 取 0.1°：线宽全宽 0.12°，也就是**偏移到半个线宽**才重建 —— 小于它时新旧网格
 * 在屏幕上完全重合，重建纯属浪费。上限受 float 精度约束：`cos(0.1°)` 与 1.0 的差
 * 约 1.5e-6，而 float 在 1.0 附近的精度约 1.2e-7，还留了一个数量级余量。
 */
const val ORBIT_RING_GROUP_ANGLE_TOLERANCE_DEG = 0.1f

/**
 * 判"这一组变没变"时每条线抽查几个采样点。
 *
 * 不逐点比：128 个点 × 数条线 × 每组的方向点乘在低帧率设备上也是纯浪费，
 * 而"整条线在屏幕上的偏移"用等距抽查就能代表（线的形状是连续的）。
 */
internal const val ORBIT_RING_GROUP_ANGLE_PROBES = 8

/**
 * 这一组轨道线是否需要重新烘网格（**纯函数**，BUG-0065 §13 的回归锁）。
 *
 * ## 判据（任一成立即要重建）
 *
 * 1. 之前没画过这一组（`before == null`）；
 * 2. 线数变了（行星表刷新）；
 * 3. 某条线的采样数变了（近弧细分开关）；
 * 4. 某条线的**线宽或颜色**变了（锁定 / 解锁只改这两样）；
 * 5. 采样方向的夹角超过 [toleranceDegrees]。
 * 6. 轨道与尘带互换，或尘带正在改变可见度。
 *
 * 第 5 条只抽查固定数量的等距采样，不逐点比较 —— 128 个点 × 数条线的方向点乘
 * 在低帧率设备上也是纯浪费，而"整条线在屏幕上的偏移"由抽查点就能代表。
 *
 * 注意：这不是"船动了多少"的判据。船位只是粗筛（`OrbitRingRefreshGate`），
 * 到了这里必须按**这一组的线到底偏了多少**决定，否则拆组就白拆了。
 *
 * @param before 上一次烘进网格的线；`null` = 没画过
 * @param after 这一帧算出来的线
 * @param toleranceDegrees 方向容差（度）；见 [ORBIT_RING_GROUP_ANGLE_TOLERANCE_DEG]
 * @param probes 每条线抽查几个点；见 [ORBIT_RING_GROUP_ANGLE_PROBES]
 * @return `true` = 必须重建这一组的网格
 */
internal fun orbitRingGroupChanged(
    before: List<OrbitRingPath>?,
    after: List<OrbitRingPath>,
    toleranceDegrees: Float = ORBIT_RING_GROUP_ANGLE_TOLERANCE_DEG,
    probes: Int = ORBIT_RING_GROUP_ANGLE_PROBES,
): Boolean {
    if (before == null || before.size != after.size) return true
    // float 在 1.0 附近的精度约 1.2e-7，所以容差必须 > 0.02° 才不会被数值噪声当成"变了"
    // （0.1° ⇒ 1 − cos ≈ 1.5e-6）。
    val minDot = Math.cos(Math.toRadians(toleranceDegrees.toDouble())).toFloat()
    for (i in before.indices) {
        val old = before[i]
        val new = after[i]
        if (old.directions.size != new.directions.size) return true
        if (old.halfWidthDegrees != new.halfWidthDegrees) return true
        if (old.tint != new.tint || old.kind != new.kind) return true
        if (new.kind != OrbitPathKind.ORBIT && old.fades.firstOrNull() != new.fades.firstOrNull()) return true
        val sampleCount = new.directions.size
        if (sampleCount == 0) continue
        val stride = maxOf(1, sampleCount / maxOf(1, probes))
        var probe = 0
        while (probe < sampleCount) {
            if (Vec3.dot(old.directions[probe], new.directions[probe]) < minDot) return true
            probe += stride
        }
    }
    return false
}

/**
 * 锁定目标的线宽半角（度）：全宽 0.18°。
 *
 * 1.5 倍：在 2K 舷窗上 0.12° ≈ 2.4 px、0.18° ≈ 3.6 px，
 * 3.6 px vs 2.4 px 的**几何**差在缩小时仍然可辨（见 [orbitRingStyleOf] 的推导）。
 */
const val ORBIT_LINE_LOCKED_HALF_WIDTH_DEG = 0.09f

/**
 * 相邻采样点允许的最大夹角（度）。
 *
 * 超过就丢掉这一段：船贴着某条轨道飞过时，相邻采样点的方向会跨过 90°，
 * 四边形会变成一条横穿视野的宽带。6° 在 2K 舷窗上约 120 px，
 * 比正常的段长（240 段采样时约 1.5°）宽松，只在真的掠过时触发。
 */
private const val MAX_RING_SEGMENT_DEGREES = 6f

/** 单位化；零向量 / 非有限值返回 `null`（只让这一小段不画，不要崩渲染循环）。 */
private fun unitOf(vector: Vec3): Vec3? {
    val length = sqrt(vector.x * vector.x + vector.y * vector.y + vector.z * vector.z)
    if (!length.isFinite() || length < 1e-6f) return null
    return Vec3(vector.x / length, vector.y / length, vector.z / length)
}
