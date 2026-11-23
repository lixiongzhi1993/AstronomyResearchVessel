package com.spacetraveler.window.probe

import android.os.Debug
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.debug.DEBUG_MESH_REBUILD_PROBE
import com.spacetraveler.window.shape.PlaneTriangle
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.RegularPolygonShape
import com.spacetraveler.window.shape.buildFrameBandTriangles
import com.spacetraveler.window.shape.ensureCounterClockwise
import com.spacetraveler.window.shape.triangulateSimplePolygon
import com.spacetraveler.window.shape.unionPolygons
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

/**
 * R3 探针：**编辑期反复重建 `MeshResource` 到底有多贵、旧资源要不要手动释放**。
 *
 * ## 为什么必须先量
 *
 * 拖动控制点会让轮廓每一帧都变。如果每帧新建一个 `MeshResource` 且不释放，
 * 显存会随拖拽时长线性增长；如果释放方式不对，又可能把仍在渲染的资源关掉（画面闪烁/崩溃）。
 * 这条不量清楚，渲染层就只能靠猜：要么卡顿，要么泄漏。
 *
 * ## 三种做法（同一次运行里依次跑，各自 40 次）
 *
 * | 模式 | 做法 | 适用假设 |
 * | --- | --- | --- |
 * | A | 每次 `createWithMeshModel` 新建，**关掉旧的 `close()`** | 最直接的写法，怀疑会卡或泄漏 |
 * | B | 每次新建 + 旧 `close()` | 假设 `close()` 是"延迟释放"、不会切掉正在用的资源 |
 * | C | 一次建好，之后 `replaceWithMeshModel(...)` 原地换顶点 | 猜想的低成本路径 |
 *
 * 每个模式记录：单次几何耗时、单次资源耗时、native 堆增量、异常。
 * **判读**：
 *
 * - C 明显更快、堆不涨 → 编辑期走 C；
 * - A 堆持续涨 → 必须 B 或 C；
 * - B 抛异常 / 画面变黑 → `close()` 不能这么用，只能 C。
 *
 * 几何规模刻意按"真实舷窗"取：两个图元并集 + 边框带，顶点数在 100–300 量级。
 */

/** 每个模式重复多少次。40 次足够看出趋势，又不会让一次启动拖太久。 */
private const val ITERATION_COUNT = 40

/** 边框宽度（米）：取中间档 7 cm。 */
private const val PROBE_BAND_WIDTH_M = 0.07f

/** 探针方板在 Stage 里的位置（米）：右前方，避开正前方 2D 窗口与 R1/R2 探针。 */
private val PROBE_POSITION = Vector3(0.95f, 1.55f, -1.4f)

private const val TAG_MESH_PROBE = "SpaceTraveler"

/** 一次迭代的耗时分解（纳秒转毫秒后写入日志）。 */
private data class IterationCost(
    val geometryMillis: Double,
    val resourceMillis: Double,
    val triangles: Int,
)

/**
 * 跑完 A/B/C 三种重建方式。
 *
 * 放在 `initial` 里顺序执行（它是挂起函数，会让出帧），不阻塞 UI 线程。
 *
 * @param content `initial` 给的内容容器
 */
suspend fun SpatialViewContent.runMeshRebuildProbe() {
    val material =
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.2f, 0.9f, 0.4f, 1f))
            // 探针颜色要能当"设定值 = 屏幕值"读，不能让映射再压一档（KB C56）
            setApplyToneMapping(false)
        }
    val first = buildProbeGeometry(0)
    if (first.isEmpty()) {
        Log.w(TAG_MESH_PROBE, "MESH-PROBE: 初始几何为空，探针跳过")
        return
    }
    val host =
        ModelEntity(mesh = buildFrameMesh(first, "MeshProbe_initial"), material = material).apply {
            setName("MeshRebuildProbe")
        }
    host.components[TransformComponent::class.java]?.setPosition(PROBE_POSITION)
    addEntity(host)
    val model = host.components[ModelComponent::class.java]
    if (model == null) {
        Log.w(TAG_MESH_PROBE, "MESH-PROBE: 宿主缺少 ModelComponent，探针无法运行")
        return
    }
    yield()

    val nativeBefore = Debug.getNativeHeapAllocatedSize()
    Log.i(
        TAG_MESH_PROBE,
        "MESH-PROBE: start nativeBefore=${nativeBefore / 1024}KB " +
            "triangles=${first.size} position=$PROBE_POSITION",
    )

    runModeA(model)
    runModeB(model)
    runModeC(model)

    Log.i(
        TAG_MESH_PROBE,
        "MESH-PROBE: done nativeAfter=${Debug.getNativeHeapAllocatedSize() / 1024}KB",
    )
}

/** 模式 A：每次新建资源，不关闭旧的。 */
private suspend fun SpatialViewContent.runModeA(model: ModelComponent) {
    val costs = ArrayList<IterationCost>(ITERATION_COUNT)
    val nativeBefore = Debug.getNativeHeapAllocatedSize()
    for (iteration in 0 until ITERATION_COUNT) {
        val geometryStart = System.nanoTime()
        val triangles = buildProbeGeometry(iteration)
        val geometryMillis = (System.nanoTime() - geometryStart) / 1_000_000.0
        // 某些角度组合下并集可能算出空轮廓：跳过这一轮，别让探针自己把应用打崩
        if (triangles.isEmpty()) {
            Log.w(TAG_MESH_PROBE, "MESH-PROBE: A 第 $iteration 轮三角化为空，跳过")
            continue
        }
        val resourceStart = System.nanoTime()
        val resource = buildFrameMesh(triangles, "MeshProbe_A_$iteration")
        val resourceMillis = (System.nanoTime() - resourceStart) / 1_000_000.0
        model.mesh = resource
        costs += IterationCost(geometryMillis, resourceMillis, triangles.size)
        yield()
    }
    val nativeDelta = (Debug.getNativeHeapAllocatedSize() - nativeBefore) / 1024
    logSummary("A-new-no-close", costs, nativeDelta)
}

/** 模式 B：每次新建资源，显式 `close()` 旧的。 */
private suspend fun SpatialViewContent.runModeB(model: ModelComponent) {
    val costs = ArrayList<IterationCost>(ITERATION_COUNT)
    val nativeBefore = Debug.getNativeHeapAllocatedSize()
    for (iteration in 0 until ITERATION_COUNT) {
        val geometryStart = System.nanoTime()
        val triangles = buildProbeGeometry(iteration)
        val geometryMillis = (System.nanoTime() - geometryStart) / 1_000_000.0
        if (triangles.isEmpty()) {
            Log.w(TAG_MESH_PROBE, "MESH-PROBE: B 第 $iteration 轮三角化为空，跳过")
            continue
        }
        val resourceStart = System.nanoTime()
        val previous = model.mesh
        val resource = buildFrameMesh(triangles, "MeshProbe_B_$iteration")
        val resourceMillis = (System.nanoTime() - resourceStart) / 1_000_000.0
        model.mesh = resource
        previous?.close()
        costs += IterationCost(geometryMillis, resourceMillis, triangles.size)
        yield()
    }
    val nativeDelta = (Debug.getNativeHeapAllocatedSize() - nativeBefore) / 1024
    logSummary("B-new-then-close", costs, nativeDelta)
}

/** 模式 C：一次建好，之后 `replaceWithMeshModel` 原地换顶点。 */
private suspend fun SpatialViewContent.runModeC(model: ModelComponent) {
    val costs = ArrayList<IterationCost>(ITERATION_COUNT)
    val nativeBefore = Debug.getNativeHeapAllocatedSize()
    val reusable = model.mesh ?: return
    for (iteration in 0 until ITERATION_COUNT) {
        val geometryStart = System.nanoTime()
        val triangles = buildProbeGeometry(iteration)
        val geometryMillis = (System.nanoTime() - geometryStart) / 1_000_000.0
        if (triangles.isEmpty()) {
            Log.w(TAG_MESH_PROBE, "MESH-PROBE: C 第 $iteration 轮三角化为空，跳过")
            continue
        }
        val resourceStart = System.nanoTime()
        val replaced =
            runCatching {
                reusable.replaceWithMeshModel(
                    toMeshModel(triangles),
                    boundingBoxOf(triangles),
                )
            }
        val resourceMillis = (System.nanoTime() - resourceStart) / 1_000_000.0
        replaced
            .onFailure { failure ->
                Log.w(
                    TAG_MESH_PROBE,
                    "MESH-PROBE: C replaceWithMeshModel 失败 -> ${failure.javaClass.simpleName}: ${failure.message}",
                )
            }
            .onSuccess { ok ->
                if (!ok) Log.w(TAG_MESH_PROBE, "MESH-PROBE: C replaceWithMeshModel 返回 false（第 $iteration 次）")
            }
        costs += IterationCost(geometryMillis, resourceMillis, triangles.size)
        // 给渲染线程一帧的时间去用新顶点，避免所有迭代挤在同一帧里
        delay(16)
    }
    val nativeDelta = (Debug.getNativeHeapAllocatedSize() - nativeBefore) / 1024
    logSummary("C-replace-in-place", costs, nativeDelta)
}

/** 打一个模式的汇总：均值 / 最大值 / native 堆增量。 */
private fun logSummary(mode: String, costs: List<IterationCost>, nativeDeltaKb: Long) {
    if (costs.isEmpty()) {
        Log.w(TAG_MESH_PROBE, "MESH-PROBE: $mode 没有采样")
        return
    }
    val geometryAverage = costs.map { it.geometryMillis }.average()
    val geometryMax = costs.maxOf { it.geometryMillis }
    val resourceAverage = costs.map { it.resourceMillis }.average()
    val resourceMax = costs.maxOf { it.resourceMillis }
    val format =
        "MESH-PROBE: %s iterations=%d geometry avg=%.2fms max=%.2fms " +
            "resource avg=%.2fms max=%.2fms nativeDelta=%dKB triangles=%d"
    // 注意：`format` 必须先拼成一个完整字符串再调 `.format(...)`。
    // 直接写 `"a" + "b%d".format(x)` 时，`.format` 只作用于最后一个字面量，
    // 参数会整体错位（实测崩在 IllegalFormatConversionException: d != java.lang.Double）。
    Log.i(
        TAG_MESH_PROBE,
        format.format(
            mode,
            costs.size,
            geometryAverage,
            geometryMax,
            resourceAverage,
            resourceMax,
            nativeDeltaKb,
            costs.last().triangles,
        ),
    )
}

/**
 * 造一份"真实舷窗规模"的轮廓并三角化成边框带。
 *
 * 两个图元并集（正六边形 + 正八边形，轻微错位），再按 7 cm 做外扩边框带 ——
 * 顶点数与融合后的真实舷窗同量级，测出来的耗时能直接用于预算。
 *
 * @param iteration 迭代序号，用来轻微改变第二个图元的位置（模拟拖控制点）
 */
private fun buildProbeGeometry(iteration: Int): List<PlaneTriangle> {
    val step = (iteration % 8) * 0.004f
    val hexagon =
        RegularPolygonShape(
            sideCount = 6,
            center = Point2(0f, 0f),
            circumradiusM = 0.22f,
        ).outlinePolygon()
    val octagon =
        RegularPolygonShape(
            sideCount = 8,
            center = Point2(0.18f + step, 0f),
            circumradiusM = 0.16f,
        ).outlinePolygon()
    val union = unionPolygons(listOf(hexagon, octagon))
    val outline =
        union.largestOuterLoop()?.let(::ensureCounterClockwise) ?: emptyList()
    if (outline.size < 3) return emptyList()
    val band = buildFrameBandTriangles(outline, PROBE_BAND_WIDTH_M)
    val fill = triangulateSimplePolygon(outline)
    // 边框 + 窗面：真实场景两者都要建，一起计时
    return band + fill
}

/** 把三角形列表转成 `MeshModel`（每个三角形独立顶点，法线 +Z）。 */
private fun toMeshModel(triangles: List<PlaneTriangle>): MeshModel {
    val positions = ArrayList<Vector3>(triangles.size * 3)
    val normals = ArrayList<Vector3>(triangles.size * 3)
    val indices = ArrayList<Int>(triangles.size * 3)
    for (triangle in triangles) {
        for (point in listOf(triangle.first, triangle.second, triangle.third)) {
            indices += positions.size
            positions += Vector3(point.x, point.y, 0f)
            normals += Vector3(0f, 0f, 1f)
        }
    }
    return MeshModel(positions, indices, normals)
}

/** 包围盒：XY 取实际范围，Z 给 1 mm 厚度（零厚度包围盒会让剔除/拾取算不出交点）。 */
private fun boundingBoxOf(triangles: List<PlaneTriangle>): BoundingBox {
    require(triangles.isNotEmpty()) { "三角形列表为空，无法算包围盒" }
    var minX = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    for (triangle in triangles) {
        for (point in listOf(triangle.first, triangle.second, triangle.third)) {
            if (point.x < minX) minX = point.x
            if (point.x > maxX) maxX = point.x
            if (point.y < minY) minY = point.y
            if (point.y > maxY) maxY = point.y
        }
    }
    val center = Vector3((minX + maxX) / 2f, (minY + maxY) / 2f, 0f)
    val halfExtent = Vector3((maxX - minX) / 2f, (maxY - minY) / 2f, 0.001f)
    return BoundingBox(center, halfExtent)
}

/** 由三角形列表直接建一个 `MeshResource`。 */
private fun buildFrameMesh(triangles: List<PlaneTriangle>, name: String): MeshResource =
    MeshResource.createWithMeshModel(toMeshModel(triangles), boundingBoxOf(triangles), name)
