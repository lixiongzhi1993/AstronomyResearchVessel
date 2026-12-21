package com.spacetraveler.debug.probe.surface

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import kotlin.math.cos
import kotlin.math.sin

/**
 * S0 探针 A/B：地形网格的**资源预算**。
 *
 * ## 为什么必须先量这一条
 *
 * 平台实测（KB 06 §7.4）：`MeshResource.createWithMeshModel` 约 **0.5 s/次**，
 * `replaceWithMeshModel` 只有 **2.74 ms/次**（那次样本是 63–75 个三角形）。
 * 地形有两件事直接由这两个数字决定：
 *
 * | 问题 | 两种答案的后果 |
 * | --- | --- |
 * | 每块一个 `MeshResource`，还是**每环一个**？ | 72 块 × 0.5 s = 36 s，应用根本起不来 → 只能每环一个 |
 * | 一次建 8 个环网格能否在下降的 3–5 s 内摊掉？ | 不能 → 必须提前预热，并把"下降过程"当加载动画 |
 *
 * 但 2.74 ms 只量过 75 个三角形。**它随顶点数怎么涨没有数据**：
 * 如果 3.7 万顶点要 50 ms，那"块进出时整环重写"也一样会把帧打穿。
 * 所以这里把横轴拉开（625 / 5,329 / 37,249 顶点）各量一遍。
 *
 * ## 三个规模从哪来
 *
 * 网格取 `quads + 1` 的平方个顶点（见 [buildProbeChunk]），与设计值一一对应
 * （`design/landing-and-terrain.md` §5.3，`TERRAIN_GRID_QUADS = 24`）：
 *
 * | quads | 顶点 | 三角形 | 对应 |
 * | --- | --- | --- | --- |
 * | 24 | 625 | 1,152 | **一个地形块**（近带每一块都是这个规模） |
 * | 72 | 5,329 | 10,368 | **一个环**（9 块合并成一张网格后的量级） |
 * | 192 | 37,249 | 73,728 | 单环上限（若某个环要装更多块） |
 *
 * 8 连建用 5,329 顶点：8 环 × 5,329 = 42,632 顶点，与"同屏 72 块 × 625 = 45,000"
 * 是同一个量级 —— 这条正是 §9 里"同屏地形顶点 ≤ 8 万"的一半。
 *
 * ## 判据（跑完直接读日志）
 *
 * | 日志字段 | 判据 | 不满足时怎么办 |
 * | --- | --- | --- |
 * | `replace avg`（37,249 顶点） | < 8 ms（一帧 16.7 ms 的一半） | 缩小环内块数 / 降级到 DXT 式"每块一个小网格"以外的方案 |
 * | `rings total`（8 × 5,329） | < 2,000 ms | 必须在下降过程分帧建，或批量预热 |
 * | `failures` | 必须为 0 | 池子不够（ADR-0009），先冷启动模拟器再量 |
 *
 * ## 不测量什么
 *
 * - **不测 GPU 绘制耗时**：这把尺子量的是"把网格交给平台"，不是"画出来"。
 * - **不测真机**：模拟器 ×86 + houdini 的绝对值不能当真机预算（KB 06 §7.4 结论 4）。
 *   这里能用的是"随顶点数怎么涨"这条相对结论。
 */

/** 被测的三个规模（`quads`：每个方向的分段数，顶点数 = `(quads+1)²`）。 */
private val SCALE_QUADS = listOf(24, 72, 192)

/** 每个规模 `createWithMeshModel` 采几次（约 0.5 s/次，3 次足够看出量级）。 */
private const val CREATE_SAMPLE_COUNT = 3

/**
 * 每个规模 `replaceWithMeshModel` 采几次。
 *
 * 20 次：单次只有几毫秒，样本太少会被调度抖动盖住；20 次 × 16 ms 的让帧间隔
 * 让渲染线程真的用上一帧新顶点（与 `MeshRebuildProbe` 的模式 C 同一做法）。
 */
private const val REPLACE_SAMPLE_COUNT = 20

/** "一个环"的顶点规模（9 个地形块合并成一张网格的量级）。 */
private const val RING_QUADS = 72

/** 一次建几个环网格（`design/landing-and-terrain.md` §5.3 的 8 环）。 */
private const val RING_COUNT = 8

/** 探针块的边长（米）。与 §5.3 中景环的块边长同量级；只影响顶点间距，不影响顶点数。 */
private const val CHUNK_EDGE_M = 300f

/** 探针块的高度起伏幅度（米）：真实地形块是起伏的，别用一张纯平面糊过去。 */
private const val CHUNK_RELIEF_M = 24f

/** 探针方块摆在哪（Stage 坐标，米）：右前方地面附近，避开正前方整墙窗与其余探针。 */
private val HOST_POSITION = Vector3(-0.85f, 1.25f, -1.35f)

private const val TAG = "SpaceTraveler"

/** 一个规模的全部结果（只为打一行日志，不参与逻辑）。 */
private data class ScaleCost(
    val quads: Int,
    val vertices: Int,
    val triangles: Int,
    val createAverageMs: Double,
    val createMaxMs: Double,
    val replaceAverageMs: Double,
    val replaceMaxMs: Double,
    val failures: Int,
)

/**
 * 依次跑三个规模的 `create` / `replace`，再跑一次"8 环连建"。
 *
 * 放在 `SpatialView.initial` 里执行（挂起函数，会主动让帧）：
 * 全程约 10–20 s，**只用于调试构建**（开关 `DEBUG_TERRAIN_BUDGET_PROBE`）。
 *
 * @param content `initial` 给的内容容器（只用来摆一个宿主实体）
 */
suspend fun SpatialViewContent.runTerrainMeshBudgetProbe() {
    Log.i(
        TAG,
        "S0-MESH: start scales=" +
            SCALE_QUADS.joinToString("/") { "${it}q=${(it + 1) * (it + 1)}v" } +
            " create=$CREATE_SAMPLE_COUNT replace=$REPLACE_SAMPLE_COUNT rings=$RING_COUNT",
    )

    val material =
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            // 显式白色：Unlit 默认基色不保证是白，不是白色时顶点色会被乘成接近黑
            setBaseColor(Color4(0.85f, 0.85f, 0.85f, 1f))
            // 顶点色读数不能被映射再压一档，否则"顶点色对不对"这个判据就失效了（KB C56）
            setApplyToneMapping(false)
        }

    // 宿主实体只挂最小规模：`createWithMeshModel` 的上传发生在 create 内部，
    // 与"是否挂到实体"无关；挂一个实体只是为了确认这份网格被渲染层接受（不是坏网格）
    val hostMesh = createChunkResource(SCALE_QUADS.first(), sample = 0).getOrNull()
    if (hostMesh != null) {
        val host =
            ModelEntity(mesh = hostMesh, material = material).apply { setName("S0TerrainBudgetHost") }
        host.components[TransformComponent::class.java]?.setPosition(HOST_POSITION)
        addEntity(host)
        yield()
    } else {
        Log.w(TAG, "S0-MESH: 宿主网格建失败，仍继续测（只影响画面，不影响计时）")
    }

    val results = ArrayList<ScaleCost>(SCALE_QUADS.size)
    val replaceTargets = ArrayList<MeshResource>(SCALE_QUADS.size)
    for (quads in SCALE_QUADS) {
        val scale = measureScale(quads)
        results += scale.first
        scale.second?.let { replaceTargets += it }
        yield()
    }
    results.forEach { logScale(it) }

    measureRingBurst()
    logVerdict(results)

    // 池子必须还回去：探针自己吃掉几十 MB 会让后续正常流程失败（ADR-0009）
    replaceTargets.forEach { closeQuietly(it, "S0 规模网格") }
    hostMesh?.let { closeQuietly(it, "S0 宿主网格") }
    Log.i(TAG, "S0-MESH: done（网格已 close）")
}

/**
 * 量一个规模：先 `create` [CREATE_SAMPLE_COUNT] 次，再用保留的那份 `replace` [REPLACE_SAMPLE_COUNT] 次。
 *
 * @param quads 每个方向的分段数
 * @return 本规模的汇总 + 保留下来供 replace 的实例（全失败时为 null）
 */
private suspend fun SpatialViewContent.measureScale(quads: Int): Pair<ScaleCost, MeshResource?> {
    val vertices = (quads + 1) * (quads + 1)
    val triangles = quads * quads * 2
    val box = chunkBoundingBox()
    val createCosts = ArrayList<Double>(CREATE_SAMPLE_COUNT)
    var kept: MeshResource? = null
    var failures = 0

    repeat(CREATE_SAMPLE_COUNT) { sample ->
        val start = System.nanoTime()
        val created = createChunkResource(quads, sample)
        createCosts += (System.nanoTime() - start) / 1_000_000.0
        val resource = created.getOrNull()
        if (resource == null) {
            failures++
            Log.w(TAG, "S0-MESH: create 失败 quads=$quads sample=$sample -> ${created.exceptionOrNull()}")
        } else {
            // 只留最后一份：三份同规模一起占池子会把后续测量顶到 OOM（ADR-0009）
            kept?.let { closeQuietly(it, "S0 同规模旧网格") }
            kept = resource
        }
        yield()
    }

    val replaceCosts = ArrayList<Double>(REPLACE_SAMPLE_COUNT)
    val resource = kept
    if (resource == null) {
        return ScaleCost(
                quads = quads,
                vertices = vertices,
                triangles = triangles,
                createAverageMs = createCosts.average(),
                createMaxMs = createCosts.maxOrNull() ?: 0.0,
                replaceAverageMs = Double.NaN,
                replaceMaxMs = Double.NaN,
                failures = failures,
            ) to null
    }

    // 两份同规模、不同高度的模型交替替换：真实的"块进出"就是同顶点数、不同内容
    val modelA = buildProbeChunk(quads, 101)
    val modelB = buildProbeChunk(quads, 202)
    repeat(REPLACE_SAMPLE_COUNT) { sample ->
        val model = if (sample % 2 == 0) modelA else modelB
        val start = System.nanoTime()
        val replaced = runCatching { resource.replaceWithMeshModel(model, box) }
        replaceCosts += (System.nanoTime() - start) / 1_000_000.0
        if (replaced.isFailure) {
            failures++
            Log.w(TAG, "S0-MESH: replace 失败 quads=$quads sample=$sample -> ${replaced.exceptionOrNull()}")
        } else if (replaced.getOrNull() == false && sample == 0) {
            Log.w(TAG, "S0-MESH: replace 返回 false（第 $sample 次，quads=$quads）")
        }
        // 给渲染线程一帧去用新顶点，避免 20 次全部挤在同一帧里（与 MeshRebuildProbe 一致）
        delay(16)
    }

    return ScaleCost(
            quads = quads,
            vertices = vertices,
            triangles = triangles,
            createAverageMs = createCosts.average(),
            createMaxMs = createCosts.maxOrNull() ?: 0.0,
            replaceAverageMs = replaceCosts.average(),
            replaceMaxMs = replaceCosts.maxOrNull() ?: 0.0,
            failures = failures,
        ) to resource
}

/**
 * 一次建 [RING_COUNT] 个 [RING_QUADS] 规模的网格，量总耗时后全部关闭。
 *
 * 这条对应"进带的那一瞬间要备好 8 个环"：如果总耗时远超"下降 3–5 s"的窗口，
 * 就不能在抵达时同步建，必须提前预热（`design/landing-and-terrain.md` §9 V2）。
 */
private suspend fun SpatialViewContent.measureRingBurst() {
    val box = chunkBoundingBox()
    val created = ArrayList<MeshResource>(RING_COUNT)
    val costs = ArrayList<Double>(RING_COUNT)
    var failures = 0
    val startAll = System.nanoTime()
    repeat(RING_COUNT) { index ->
        val start = System.nanoTime()
        val result = createChunkResource(RING_QUADS, sample = 300 + index)
        costs += (System.nanoTime() - start) / 1_000_000.0
        val resource = result.getOrNull()
        if (resource == null) {
            failures++
            Log.w(TAG, "S0-MESH: ring create 失败 index=$index -> ${result.exceptionOrNull()}")
        } else {
            created += resource
        }
        yield()
    }
    val totalMs = (System.nanoTime() - startAll) / 1_000_000.0
    Log.i(
        TAG,
        "S0-MESH: rings count=${created.size}/$RING_COUNT quads=$RING_QUADS " +
            "vertices=${(RING_QUADS + 1) * (RING_QUADS + 1)} total=%.1fms avg=%.1fms max=%.1fms failures=%d"
                .format(totalMs, costs.average(), costs.maxOrNull() ?: 0.0, failures),
    )
    // 立即还池子：8 个 5,329 顶点的网格同时挂着会挤占后续正常流程
    created.forEach { closeQuietly(it, "S0 环网格") }
    // 顺便确认包围盒没白算（避免"盒子算错了当成测量结论"）
    Log.i(TAG, "S0-MESH: rings box=${box.center}/${box.halfExtent}")
}

/** 打一个规模的一行汇总。 */
private fun logScale(cost: ScaleCost) {
    Log.i(
        TAG,
        "S0-MESH: scale quads=${cost.quads} vertices=${cost.vertices} triangles=${cost.triangles} " +
            "create avg=%.2fms max=%.2fms replace avg=%.2fms max=%.2fms failures=%d"
                .format(
                    cost.createAverageMs,
                    cost.createMaxMs,
                    cost.replaceAverageMs,
                    cost.replaceMaxMs,
                    cost.failures,
                ),
    )
}

/**
 * 把测量结果翻成"能不能这么做"的结论，直接写进日志。
 *
 * 判据来自 `design/landing-and-terrain.md` §6.2 / §9：
 * 一帧 16.7 ms 里留给上传的时间不超过一半；8 环连建要能塞进下降 3–5 s。
 *
 * **这是辅助判读**，最终结论仍要人看数字 —— 阈值的理由写在下面每条 `when` 里。
 */
private fun logVerdict(results: List<ScaleCost>) {
    val largest = results.maxByOrNull { it.vertices }
    val replace = largest?.replaceAverageMs
    val replaceVerdict =
        when {
            replace == null || replace.isNaN() -> "未测到（该规模 create 全失败）"
            // 8 ms：一帧 16.7 ms 的一半。超过它，块进出就会和其余渲染抢帧
            replace < 8.0 -> "可行（<8ms，每帧一次整环重写）"
            else -> "不可行（≥8ms：整环重写会打穿一帧，需要拆小环或分帧替换）"
        }
    Log.i(
        TAG,
        "S0-MESH: verdict 最大规模 replace=${largest?.vertices ?: 0}v -> $replaceVerdict；" +
            " rings 判据见上一行 total（>2000ms 就必须预热/分帧）",
    )
}

/** 造一份"地形块"网格（未挂实体）。 */
private fun createChunkResource(quads: Int, sample: Int): Result<MeshResource> =
    runCatching {
        MeshResource.createWithMeshModel(
            buildProbeChunk(quads, sample),
            chunkBoundingBox(),
            "S0Chunk_${quads}_$sample",
        )
    }

/**
 * 造一份地形块网格：`(quads+1)²` 个顶点、`quads² × 2` 个三角形。
 *
 * ## 形状为什么是"带起伏的曲面片"
 *
 * 这把尺子量的是**顶点数 → 上传耗时**，形状本身不参与（GPU 只看到 float 缓冲）。
 * 但完全用平面又容易掩盖"顶点 3D 分散"的实现差异，所以按 `sin × cos` 抬一点高度。
 *
 * 顶点色带上：真实地形把光照与雾都烘在顶点色里（`design/landing-and-terrain.md` §5.5），
 * 这条测量必须包含**顶点色**的体积，否则会低估算。
 *
 * @param quads 每个方向的分段数
 * @param sample 采样序号：只改高度相位，保证顶点数不变（`replace` 要求同规模）
 */
private fun buildProbeChunk(quads: Int, sample: Int): MeshModel {
    val side = quads + 1
    val positions = ArrayList<Vector3>(side * side)
    val normals = ArrayList<Vector3>(side * side)
    val colors = ArrayList<Color4>(side * side)
    val indices = ArrayList<Int>(quads * quads * 6)
    val halfEdge = CHUNK_EDGE_M * 0.5f
    val phase = sample * 0.7f

    for (row in 0 until side) {
        // `v` 是**块内**的归一化纵坐标（−0.5…0.5），所以顶点永远相对块中心存
        val v = row.toFloat() / quads - 0.5f
        for (column in 0 until side) {
            val u = column.toFloat() / quads - 0.5f
            val height = (sin(u * 9f + phase) * cos(v * 7f - phase) * CHUNK_RELIEF_M)
            positions += Vector3(u * CHUNK_EDGE_M, height, v * CHUNK_EDGE_M)
            normals += Vector3(0f, 1f, 0f)
            // 顶点色随高度轻微变化：与真实地形"按高度混生态色"同一量级
            val shade = 0.55f + 0.35f * (height / CHUNK_RELIEF_M).coerceIn(-1f, 1f)
            colors += Color4(shade, shade * 0.95f, shade * 0.85f, 1f)
        }
    }
    for (row in 0 until quads) {
        for (column in 0 until quads) {
            val topLeft = row * side + column
            val topRight = topLeft + 1
            val bottomLeft = topLeft + side
            val bottomRight = bottomLeft + 1
            indices += topLeft
            indices += bottomLeft
            indices += topRight
            indices += topRight
            indices += bottomLeft
            indices += bottomRight
        }
    }
    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
    )
}

/**
 * 探针块的包围盒（**中心在块中心**）。
 *
 * 用 `BoundingBox(center, halfExtent)`：SDK 的第二个构造参数是**半尺寸**，
 * 不是 max 角点（`javap` 核对过 `getCenter` / `getHalfExtent`）。写错会让整块被剔除，
 * 症状与"没建出来"一样。
 */
private fun chunkBoundingBox(): BoundingBox =
    BoundingBox(
        Vector3.ZERO,
        Vector3(CHUNK_EDGE_M * 0.5f, CHUNK_RELIEF_M, CHUNK_EDGE_M * 0.5f),
    )

/** 关资源并吞掉异常：平台回收后再 `close()` 会抛，不能让它打断探针后续步骤（ADR-0009 §4.3）。 */
private fun closeQuietly(resource: MeshResource, label: String) {
    runCatching { resource.close() }
        .onFailure { Log.w(TAG, "S0-MESH: $label close 失败 -> ${it.message}") }
}
