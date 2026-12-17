package com.spacetraveler.room.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.mesh.MeshAnchor
import com.spacetraveler.math.Vec3
import com.spacetraveler.room.occlusion.PortholeAperture
import com.spacetraveler.room.occlusion.RoomOccluderPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * **房间网格的逐像素遮挡体**：把真实房间的三角形用"只写深度、不写颜色"的材质重画一遍。
 *
 * ## 为什么必须"自己重画房间"
 *
 * 模拟器 / 真机的房间网格**不在应用的深度缓冲里**（KB C42：房间侧没有虚拟几何，
 * 能写深度挡住虚拟物体的只有舷窗 Portal 窗面）。所以：
 *
 * - 无论材质怎么设，都挡不住"系统画的那个房间"；
 * - 唯一可行的做法是把同一份网格**再挂一次**到应用场景里，用遮挡材质写深度。
 *
 * 材质是 Spatial Editor 的 **Occlusion Surface** 材质（`ND__occlusion_surfaceshader`，
 * 无输入、只输出 surfaceshader ⇒ 不写颜色）。它由 `editor-asset` 的 `ProbeScene.usda`
 * 携带，路径 `Scenes/ProbeScene/Root/OcclusionProbe/OcclusionPlane/OcclusionMaterial`。
 *
 * ## 为什么用 `MeshResource.loadFromMeshAnchor` 而不是自己搬三角形
 *
 * SDK 自带这条通道：anchors 的三角形由系统管（LOD、缓存都在它那边），
 * 我们只需把资源挂到应用自己的实体上。自己搬 6.9 万顶点 / 7.8 万三角形不仅慢，
 * 还会和系统的网格更新脱节。
 *
 * ## 已知边界
 *
 * - 只替换 RoomMonitor 已确认变化的节点，未确认的锚点继续使用旧网格。
 * - **只收非承重面**（默认）：墙面与舷窗共面会闪，见 [RoomOccluderPolicy]；
 * - **遮挡体本身可能被别的东西挡**（例如镜头贴墙时）：与真实房间同一份几何，不会更差。
 */
class RoomMeshOccluder private constructor(
    /** 所有遮挡体节点（每个网格锚点一个；重建网格时保留锚点原始三角形）。 */
    private val nodes: MutableList<OccluderNode>,
    private val root: Entity,
    private val material: ShaderGraphMaterial,
    /** 按语义剔掉的锚点数。 */
    val skippedCount: Int,
    /** 网格资源建失败的锚点数（不是致命错误，其余照常挡）。 */
    val failedCount: Int,
    /** 是否连承重面也当遮挡体。 */
    val includeStructural: Boolean,
    /**
     * 锚点 Stage 坐标 → 内容坐标的**位置平移量**（`T`，米）。
     *
     * 为什么只存平移量而不是整个换算函数：建遮挡体（每锚点 1 次）与挖孔（每顶点 1 次，
     * 48 个锚点 × 数百顶点）都要用；逐顶点调 `convertPositionFrom` 会把主线程拖住。
     * 平移量在建立时取一次，之后顶点只需三次加法。
     *
     * 精确性依赖"两个坐标系之间没有倾斜"（实测 `R` 为单位阵，见
     * `docs/review/2026-12-09-coordinate-space-audit.md` §1）；若将来出现倾斜，
     * 这里必须改成按旋转重建顶点，不能只加平移。
     */
    private val contentShiftM: Vec3 = Vec3(0f, 0f, 0f),
) {

    /** 遮挡是否生效（`cockpit occluder off` 之后为 `false`，退回 CPU 件级判定）。 */
    val occluderCount get() = nodes.size
    private var enabled = true
    var active: Boolean = false
        private set

    /** 当前已经挖过孔的舷窗吸附区数量（`cockpit status` 读数；0 = 没装凸面舷窗）。 */
    var carvedApertureCount: Int = 0
        private set

    /** 挖孔 / 恢复的串行闸：同一帧内可能连发多次，交错应用会把挖过的洞与整块墙混在一起。 */
    private val carveMutex = Mutex()

    /**
     * 打开 / 关闭遮挡。
     *
     * 关掉只是把实体隐藏：深度不写，就退回"房间挡不住虚拟物体"的旧形态，
     * 由 `CockpitOcclusionRig` 的件级判定兜底。**不销毁资源**，再打开是零成本。
     */
    fun setActive(enabled: Boolean) {
        this.enabled = enabled
        active = enabled && nodes.isNotEmpty()
        for (node in nodes) {
            runCatching { node.entity.components[ModelComponent::class.java]?.isVisible = active }
                .onFailure { Log.w(TAG_ROOM_OCCLUDER, "ROOM-OCC: 遮挡体显隐失败 -> ${it.message}") }
        }
        Log.i(TAG_ROOM_OCCLUDER, "ROOM-OCC: 深度遮挡 -> ${if (active) "开" else "关"}")
    }

    /**
     * 把**舷窗吸附区内的墙体**从深度遮挡里挖掉（2026-12-03 用户：舷窗玻璃鼓在墙外被墙挡住）。
     *
     * 做法：只重建**与吸附区相交**的锚点网格，其余锚点保持 SDK 直接加载的那份。
     * 判定是纯函数 [PortholeAperture.shouldCarveTriangle]，见那里的口径。
     *
     * 幂等：每次都从锚点原始三角形重新筛，不会"挖两次洞变大"。因此可以在
     * 房间扫描换代 / 舷窗移动 / 望远镜重新安装后重复调用。
     *
     * @param apertures 需要挖孔的舷窗吸附区；空表 = **把挖过的洞补回去**
     *   （玩家删掉全部舷窗后，墙面必须恢复成完整的一层，否则会剩一个没有窗的洞）
     */
    suspend fun carvePortholes(apertures: List<PortholeAperture>) {
        // 串行化：布置变更 / 望远镜安装 / 遮挡体就绪可能在同一帧连发两次，
        // 两次挖孔交错会把"挖过的洞"与"恢复的整块墙"混在一起。
        carveMutex.withLock {
            if (apertures.isEmpty()) {
                restoreCarvedNodes(emptySet())
                carvedApertureCount = 0
                return
            }
            carvedApertureCount = apertures.size
            val carveStartNanos = System.nanoTime()
            // ① 快速排除：包围盒离所有窗心都超过"外接圆柱 + 半厚"的锚点，一定没有该挖的三角形。
            //    这一步等价于原实现里扫完发现 `carved == 0`（都不重建），只是不用真扫。
            val candidates =
                nodes.filter { node ->
                    val bounds = node.bounds ?: return@filter true // 没有盒 = 宁可多扫，不漏挖
                    apertures.any { aperture -> bounds.mayTouch(aperture) }
                }
            val skippedByBounds = nodes.size - candidates.size
            // ② 几何扫描（顶点变换 + 逐三角形判定）一律在 IO：48 个锚点里真正被切到的
            //    一次要几百毫秒，留在主线程就是一帧 2 s（BUG-0356）。这里只产出纯数据。
            val plans =
                withContext(Dispatchers.IO) {
                    candidates.mapNotNull { node ->
                        runCatching { planCarve(node, apertures) }
                            .onFailure {
                                Log.w(
                                    TAG_ROOM_OCCLUDER,
                                    "ROOM-OCC: 舷窗挖孔重建失败 ${node.anchor.anchorUUID} -> ${it.message}",
                                )
                            }
                            .getOrNull()
                    }
                }
            // ③ 回到主线程只做平台网格创建与 `mesh` 赋值。
            restoreCarvedNodes(plans.mapTo(mutableSetOf()) { it.node })
            var rebuilt = 0
            var carvedTriangles = 0
            var createMsTotal = 0.0
            for (plan in plans) {
                runCatching { applyCarve(plan) }
                    .onFailure {
                        Log.w(
                            TAG_ROOM_OCCLUDER,
                            "ROOM-OCC: 舷窗挖孔应用失败 ${plan.node.anchor.anchorUUID} -> ${it.message}",
                        )
                    }
                    .onSuccess { createMs ->
                        rebuilt++
                        carvedTriangles += plan.carvedTriangles
                        createMsTotal += createMs
                    }
            }
            Log.i(
                TAG_ROOM_OCCLUDER,
                "ROOM-OCC: 舷窗挖孔 吸附区=${apertures.size} 重建锚点=$rebuilt 挖掉三角形=$carvedTriangles" +
                    " 锚点总数=${nodes.size} 预筛跳过=$skippedByBounds 建网格合计=%.1fms 总耗时=%.1fms".format(
                        java.util.Locale.US,
                        createMsTotal,
                        (System.nanoTime() - carveStartNanos) / 1_000_000.0,
                    ),
            )
        }
    }

    /** 移窗或删窗后补回旧开孔。使用已确认的快照，避免按 UUID 重新加载尚在计时的环境变化。 */
    private fun restoreCarvedNodes(stillCarved: Set<OccluderNode>) {
        for (node in nodes) {
            if (node.mesh === node.originalMesh || node in stillCarved) continue
            runCatching {
                node.entity.components[ModelComponent::class.java]?.mesh = node.originalMesh
                node.mesh = node.originalMesh
            }.onFailure {
                Log.w(TAG_ROOM_OCCLUDER, "ROOM-OCC: 舷窗挖孔恢复失败 ${node.anchor.anchorUUID} -> ${it.message}")
            }
        }
    }

    /**
     * 一个锚点如果被吸附区切到，算出重建后的几何（**纯 Kotlin，可在 IO 上跑**）。
     *
     * @return 挖孔计划；没有切到（或数据缺失）返回 `null`，调用方跳过
     */
    private fun planCarve(node: OccluderNode, apertures: List<PortholeAperture>): CarvePlan? {
        val anchor = node.anchor
        val vertices = anchor.vertices ?: return null
        val indices = anchor.indices ?: return null
        val transform = anchor.transform ?: return null
        val position = transform.position ?: return null
        val quaternion = transform.quaternion ?: return null
        val scale = transform.scale ?: Vector3.ONE
        if (vertices.isEmpty() || indices.size < 3) return null

        // 顶点只转一次：一个锚点的三角形共享顶点，写在循环里会重复算 O(indices) 次。
        // 位置同样要换到**内容空间**：舷窗吸附区（`PortholeAperture`）是 content 系的，
        // 不换就等于拿偏了一个房间向量的三角形去判"该不该挖"，洞会开在窗旁边。
        val shift = contentShiftM
        val stageVertices =
            Array(vertices.size) { index ->
                val local = vertices[index]
                val scaled = Vector3(local.x * scale.x, local.y * scale.y, local.z * scale.z)
                val rotated = quaternion.rotateVector(scaled)
                Vec3(
                    position.x + rotated.x + shift.x,
                    position.y + rotated.y + shift.y,
                    position.z + rotated.z + shift.z,
                )
            }

        val remap = IntArray(vertices.size) { -1 }
        val keptIndices = ArrayList<Int>(indices.size)
        val positions = ArrayList<Vector3>()
        var carved = 0
        // 拆开计时：`扫描` = 逐三角形判定（纯 Kotlin），`建网格` = 平台 `createWithMeshModel`。
        // 2026-12-10 实测整批 48 锚点 1.4–2.3 s，但单锚点建网格只有 6–34 ms，
        // 必须先分清钱花在哪一段，否则"搬到后台线程"可能搬错了地方。
        val scanStartNanos = System.nanoTime()
        // 挖孔数为 0 时最容易"看不出来为什么"：顺手留一块**横在窗心正前方**的三角形读数。
        // 只看投影包住窗心的面；取离窗面最近的那块（|平均偏移| 最小）。
        var bestDiagnostic: String? = null
        var bestDiagnosticDistance = Float.MAX_VALUE
        var i = 0
        while (i + 2 < indices.size) {
            val ia = indices[i]
            val ib = indices[i + 1]
            val ic = indices[i + 2]
            i += 3
            if (ia !in vertices.indices || ib !in vertices.indices || ic !in vertices.indices) continue
            val a = stageVertices[ia]
            val b = stageVertices[ib]
            val c = stageVertices[ic]
            if (apertures.any { it.shouldCarveTriangle(a, b, c) }) {
                carved++
                continue
            }
            for (aperture in apertures) {
                if (!aperture.projectionContainsCenter(a, b, c)) continue
                val distance = kotlin.math.abs(aperture.meanPlaneOffsetM(a, b, c))
                if (distance > DIAGNOSTIC_AXIS_MAX_OFFSET_M || distance >= bestDiagnosticDistance) continue
                bestDiagnosticDistance = distance
                bestDiagnostic =
                    "锚点=${anchor.dominantSemanticName()} 离面=%+.3fm ".format(aperture.meanPlaneOffsetM(a, b, c)) +
                        aperture.diagnoseTriangle(a, b, c)
            }
            keptIndices.add(vertexIndex(ia, vertices, remap, positions))
            keptIndices.add(vertexIndex(ib, vertices, remap, positions))
            keptIndices.add(vertexIndex(ic, vertices, remap, positions))
        }
        if (carved == 0) {
            if (bestDiagnostic != null) {
                Log.i(TAG_ROOM_OCCLUDER, "ROOM-OCC: 舷窗挖孔未命中窗心遮挡 $bestDiagnostic")
            }
            return null
        }
        if (positions.isEmpty()) return null

        // 遮挡材质只写深度、不读光照，法线给单位 +Y 即可；真正需要的是包围盒。
        val normals = ArrayList<Vector3>(positions.size).apply { repeat(positions.size) { add(Vector3.UP) } }
        val scanMs = (System.nanoTime() - scanStartNanos) / 1_000_000.0
        return CarvePlan(
            node = node,
            positions = positions,
            indices = keptIndices,
            normals = normals,
            box = boxOf(positions),
            carvedTriangles = carved,
            originalTriangles = indices.size / 3,
            scanMs = scanMs,
        )
    }

    /**
     * 把一份已经算好的挖孔结果落成平台网格并挂到实体上（**必须在主线程**）。
     *
     * @return 平台建网格耗时（毫秒），供调用方汇总
     */
    private fun applyCarve(plan: CarvePlan): Double {
        val startNanos = System.nanoTime()
        val mesh =
            MeshResource.createWithMeshModel(
                MeshModel(plan.positions, plan.indices, plan.normals),
                plan.box,
                "RoomOccluderCarved",
            )
        val component = plan.node.entity.components[ModelComponent::class.java] ?: return 0.0
        component.mesh = mesh
        plan.node.mesh = mesh
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0
        Log.i(
            TAG_ROOM_OCCLUDER,
            String.format(
                java.util.Locale.US,
                "ROOM-OCC: 舷窗挖孔锚点 %s 三角形=%d→%d 顶点=%d 扫描=%.1fms 建网格=%.1fms",
                plan.node.anchor.dominantSemanticName(),
                plan.originalTriangles,
                plan.indices.size / 3,
                plan.positions.size,
                plan.scanMs,
                elapsedMs,
            ),
        )
        return elapsedMs
    }

    /** 取（或新建）一个顶点在重建网格里的下标；保持三角形共享顶点，避免三份重复。 */
    private fun vertexIndex(
        originalIndex: Int,
        vertices: List<Vector3>,
        remap: IntArray,
        positions: MutableList<Vector3>,
    ): Int {
        val existing = remap[originalIndex]
        if (existing >= 0) return existing
        val local = vertices[originalIndex]
        val created = positions.size
        positions.add(Vector3(local.x, local.y, local.z))
        remap[originalIndex] = created
        return created
    }

    /** 重建网格的局部包围盒（每个轴留 1 mm 余量，防平台按盒剔除）。 */
    private fun boxOf(positions: List<Vector3>): BoundingBox {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE
        for (point in positions) {
            if (point.x < minX) minX = point.x
            if (point.y < minY) minY = point.y
            if (point.z < minZ) minZ = point.z
            if (point.x > maxX) maxX = point.x
            if (point.y > maxY) maxY = point.y
            if (point.z > maxZ) maxZ = point.z
        }
        // `BoundingBox(中心, 半尺寸)`：先把 min/max 角点折成中心与半尺寸。
        // 2026-12-04 修：旧写法把 min 当中心、max 当半尺寸，盒心偏掉半个房间。
        val lowX = minX - BOX_MARGIN_M
        val lowY = minY - BOX_MARGIN_M
        val lowZ = minZ - BOX_MARGIN_M
        val highX = maxX + BOX_MARGIN_M
        val highY = maxY + BOX_MARGIN_M
        val highZ = maxZ + BOX_MARGIN_M
        return BoundingBox(
            Vector3((lowX + highX) * 0.5f, (lowY + highY) * 0.5f, (lowZ + highZ) * 0.5f),
            Vector3((highX - lowX) * 0.5f, (highY - lowY) * 0.5f, (highZ - lowZ) * 0.5f),
        )
    }

    /** 一行状态读数（`cockpit status` 追加）。 */
    fun describe(): String =
        "深度遮挡=${if (active) "开" else "关"} 锚点=$occluderCount" +
            "（剔承重=$skippedCount 建失败=$failedCount" +
            " 含承重面=${if (includeStructural) "是" else "否"}" +
            " 舷窗挖孔=$carvedApertureCount）"

    /** 释放：先摘实体（`destroy` 会把子节点一起收掉）。 */
    fun close() {
        for (node in nodes) {
            runCatching { node.entity.destroy() }
                .onFailure { Log.w(TAG_ROOM_OCCLUDER, "ROOM-OCC: 遮挡体释放失败 -> ${it.message}") }
        }
        runCatching { root.destroy() }
    }

    /** Unchanged anchors keep their mesh, transform and carved openings. No raw
     * reload of unrelated furniture when a single chair finishes moving. */
    internal suspend fun refresh(anchors: List<MeshAnchor>): Boolean {
        val current = nodes.associateBy { it.anchor.anchorUUID }
        val wanted = anchors.associateBy { it.anchorUUID }
        val changed = anchors.filter { current[it.anchorUUID]?.anchor !== it }
        val loaded = loadAnchorMeshes(changed)
        return carveMutex.withLock {
            var complete = true
            for (node in nodes.toList()) {
                if (node.anchor.anchorUUID in wanted) continue
                nodes.remove(node)
                node.entity.destroy()
            }
            for (item in loaded) {
                val mesh = item.mesh
                val anchor = item.anchor
                if (mesh == null) {
                    complete = false
                    continue
                }
                val entity = buildOccluderEntity(anchor, mesh, material, contentShiftM)
                entity.components[ModelComponent::class.java]?.isVisible = enabled
                root.addChild(entity)
                current[anchor.anchorUUID]?.let { old ->
                    nodes.remove(old)
                    old.entity.destroy()
                }
                nodes += OccluderNode(anchor, entity, mesh, mesh, anchorContentBounds(anchor, contentShiftM))
            }
            active = enabled && nodes.isNotEmpty()
            complete
        }
    }

    companion object {

        /** 遮挡材质所在的资产包（与穹顶 / 地形共用同一个 `editor-asset.bundle`）。 */
        const val BUNDLE_URL: String = "asset://editor-asset.bundle"

        /** 遮挡材质的 bundle 内路径：**必须是全路径**，传叶子名会 `No entry for path`。 */
        const val MATERIAL_PATH: String = "Scenes/ProbeScene/Root/OcclusionProbe/OcclusionPlane/OcclusionMaterial"

        /**
         * 单个锚点网格的加载上限（毫秒）。
         *
         * 为什么要限时：`MeshResource.loadFromMeshAnchor` 是**同步**平台调用，
         * 平台那边不返回时调用方只能自己给上限。2026-12-05 的 ANR 就是它在
         * 主线程上卡住（4 份 `/data/anr` 记录同一栈）⇒ 越过 5 s 输入派发超时。
         *
         * 4 s 的依据：模拟器 48 个锚点实测 180–1787 ms/份（`ROOM-OCC: 锚点 … 网格加载`），
         * 留一倍余量防高负载时被误判超时；超时的那一份只少一层遮挡，
         * 不影响其它锚点，也不影响 CPU 件级判定兜底。
         */
        private const val ANCHOR_LOAD_TIMEOUT_MS = 4_000L

        /**
         * 建遮挡体并挂进场景。
         *
         * 任何一步失败都**降级成"没有遮挡体"**（返回 `null`），不抛：
         * 房间挡不住虚拟物体是缺功能，不是崩溃理由。
         *
         * ## 线程纪律（2026-12-05 ANR 后补）
         *
         * 只有**挂实体**在主线程，读锚点与加载平台网格一律在 IO：
         * `MeshTrackingManager.loadAllAnchors()` 的续体由平台在引擎回调里
         * Unconfined 就地恢复，若紧接着在这里做重活，代码实际会跑在**主线程**上，
         * 而 `MeshResource.loadFromMeshAnchor` 一旦卡住就直接把主线程拖死。详见
         * [`docs/bugs/BUG-0049`] 的同类修复与第 21 次复现记录。
         *
         * @param content 场景内容容器
         * @param includeStructural `true` = 连墙面 / 天花板也当遮挡体（调试 A/B）
         * @param mapPoint 锚点位置换算（Stage → 内容空间）；`null` = 不换（旧行为）
         * @return 遮挡体句柄；没有可用锚点 / 材质加载失败时 `null`
         */
        suspend fun attach(
            content: SpatialViewContent,
            anchors: List<MeshAnchor>,
            includeStructural: Boolean = false,
            mapPoint: ((Vec3) -> Vec3)? = null,
        ): RoomMeshOccluder? {
            val bundle =
                withContext(Dispatchers.IO) {
                    runCatching { AssetBundle.load(BUNDLE_URL) }
                        .onFailure {
                            Log.w(
                                TAG_ROOM_OCCLUDER,
                                "ROOM-OCC: 资产包加载失败 $BUNDLE_URL -> ${it.javaClass.simpleName}: ${it.message}",
                            )
                        }
                        .getOrNull()
                } ?: return null
            val material =
                withContext(Dispatchers.IO) {
                    runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, MATERIAL_PATH) }
                        .onFailure {
                            Log.w(
                                TAG_ROOM_OCCLUDER,
                                "ROOM-OCC: 遮挡材质加载失败 $MATERIAL_PATH -> " +
                                    "${it.javaClass.simpleName}: ${it.message}",
                            )
                        }
                        .getOrNull()
                } ?: return null

            if (anchors.isEmpty()) {
                Log.w(TAG_ROOM_OCCLUDER, "ROOM-OCC: 没有网格锚点 → 不做深度遮挡")
                return null
            }

            val candidates =
                anchors.filter {
                    RoomOccluderPolicy.shouldOcclude(it.dominantSemanticName(), includeStructural)
                }
            val skipped = anchors.size - candidates.size

            // 平台网格加载一律离开主线程**（见 attach 的线程纪律）。
            val loadedMeshes = loadAnchorMeshes(candidates)

            // 锚点位置（Stage）→ 内容空间：只取一次平移量，之后每锚点/每顶点只做加法。
            val shift = mapPoint?.invoke(Vec3(0f, 0f, 0f)) ?: Vec3(0f, 0f, 0f)
            if (shift.x != 0f || shift.y != 0f || shift.z != 0f) {
                Log.i(
                    TAG_ROOM_OCCLUDER,
                    "ROOM-OCC: 锚点坐标换算到内容空间 shift=(%.3f,%.3f,%.3f) m".format(
                        java.util.Locale.US,
                        shift.x,
                        shift.y,
                        shift.z,
                    ),
                )
            }

            var failed = 0
            val nodes = ArrayList<OccluderNode>(loadedMeshes.size)
            // 回到调用方线程（组合根是主线程）：这里只剩实体装配，代价与锚点数无关。
            for (loaded in loadedMeshes) {
                val mesh = loaded.mesh
                if (mesh == null) {
                    failed++
                    continue
                }
                val built =
                    runCatching { buildOccluderEntity(loaded.anchor, mesh, material, shift) }
                        .onFailure {
                            Log.w(
                                TAG_ROOM_OCCLUDER,
                                "ROOM-OCC: 锚点 ${loaded.anchor.anchorUUID} 遮挡体建失败 -> " +
                                    "${it.javaClass.simpleName}: ${it.message}",
                            )
                        }
                        .getOrNull()
                if (built == null) {
                    failed++
                    continue
                }
                // 包围盒只在此刻算一次（顶点与变换是静态快照），之后每次挖孔重算拿它做快速排除。
                val bounds = anchorContentBounds(loaded.anchor, shift)
                nodes.add(
                    OccluderNode(
                        anchor = loaded.anchor,
                        entity = built,
                        mesh = mesh,
                        originalMesh = mesh,
                        bounds = bounds,
                    ),
                )
                logAnchorFootprint(loaded.anchor, bounds)
            }
            if (nodes.isEmpty()) {
                Log.w(
                    TAG_ROOM_OCCLUDER,
                    "ROOM-OCC: 没有一个可用遮挡体（剔除承重=$skipped 失败=$failed）",
                )
                return null
            }

            val root = Entity().apply { setName("RoomOccluderRoot") }
            for (node in nodes) root.addChild(node.entity)
            content.addEntity(root)
            val occluder =
                RoomMeshOccluder(
                    nodes = nodes,
                    root = root,
                    material = material,
                    skippedCount = skipped,
                    failedCount = failed,
                    includeStructural = includeStructural,
                    contentShiftM = shift,
                )
            occluder.setActive(true)
            Log.i(
                TAG_ROOM_OCCLUDER,
                "ROOM-OCC: 深度遮挡体已建立 锚点=${anchors.size} 收=${nodes.size} " +
                    "剔承重=$skipped 失败=$failed 含承重面=$includeStructural",
            )
            return occluder
        }

        /**
         * 打印一个遮挡体的**世界包围盒**（**只在建立时打一次**，不每帧刷日志）。
         *
         * 为什么要这么一行：遮挡体生效之后，判断"某件虚拟物体是被床挡的还是被地板吞的"
         * 只能靠比对包围盒。没有这张表就得靠猜，而床与地板在画面上都是棕色。
         *
         * [bounds] 由 [anchorContentBounds] 算好（与挖孔预筛用的是同一份，不重复遍历顶点）。
         */
        private fun logAnchorFootprint(anchor: MeshAnchor, bounds: AnchorBounds?) {
            if (bounds == null) {
                Log.i(TAG_ROOM_OCCLUDER, "ROOM-OCC: 锚点 ${anchor.dominantSemanticName()} 无变换/无顶点")
                return
            }
            Log.i(
                TAG_ROOM_OCCLUDER,
                String.format(
                    java.util.Locale.US,
                    "ROOM-OCC: 世界盒 %s x=[%.2f,%.2f] y=[%.2f,%.2f] z=[%.2f,%.2f] 顶点=%d",
                    anchor.dominantSemanticName(),
                    bounds.minX,
                    bounds.maxX,
                    bounds.minY,
                    bounds.maxY,
                    bounds.minZ,
                    bounds.maxZ,
                    anchor.vertices?.size ?: 0,
                ),
            )
        }

        /**
         * 锚点原始网格在**内容空间**的轴对齐包围盒（米）；变换/顶点缺失时返回 `null`。
         *
         * 顶点是锚点局部坐标：先乘 [MeshAnchor.transform] 的缩放，再按四元数转到世界系，
         * 最后平移并加 [shift]。**必须带上缩放** —— 挖孔判定里也乘了缩放，
         * 不带就会把"放大过的小家具"误判成碰不到窗而漏挖。
         */
        private fun anchorContentBounds(anchor: MeshAnchor, shift: Vec3): AnchorBounds? {
            val transform = anchor.transform
            val position = transform?.position ?: return null
            val quaternion = transform?.quaternion
            val scale = transform?.scale ?: Vector3.ONE
            val vertices = anchor.vertices
            if (vertices.isEmpty()) return null
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var minZ = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            var maxZ = -Float.MAX_VALUE
            for (vertex in vertices) {
                val scaled = Vector3(vertex.x * scale.x, vertex.y * scale.y, vertex.z * scale.z)
                val world = quaternion?.rotateVector(scaled) ?: scaled
                val x = world.x + position.x + shift.x
                val y = world.y + position.y + shift.y
                val z = world.z + position.z + shift.z
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (z < minZ) minZ = z
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
                if (z > maxZ) maxZ = z
            }
            return AnchorBounds(minX, minY, minZ, maxX, maxY, maxZ)
        }

        /**
         * 逐个锚点在 IO 线程上加载平台网格，**每个锚点独立限时**。
         *
         * 为什么用 `withTimeoutOrNull { withContext(IO) { … } }` 而不是在 IO 块里
         * `withTimeoutOrNull`：`loadFromMeshAnchor` 是**不合作的阻塞调用**，
         * 超时只有落在"等 `withContext` 这个挂起点"上才会生效；写在块内则要等
         * 原生调用自己返回，等于没有上限。
         *
         * 一个锚点超时只丢它自己那份遮挡（其余照常挡），也不会把整批拖住。
         * 这里**绝不**在主线程调用 —— 见 [attach] 的线程纪律。
         *
         * @return 与 [candidates] 同序的结果；`mesh == null` 表示超时或加载失败
         */
        private suspend fun loadAnchorMeshes(candidates: List<MeshAnchor>): List<LoadedAnchorMesh> =
            candidates.map { anchor ->
                val startedAtNanos = System.nanoTime()
                val loaded =
                    withTimeoutOrNull(ANCHOR_LOAD_TIMEOUT_MS) {
                        withContext(Dispatchers.IO) {
                            runCatching { MeshResource.loadFromMeshAnchor(anchor.anchorUUID) }
                                .onFailure {
                                    Log.w(
                                        TAG_ROOM_OCCLUDER,
                                        "ROOM-OCC: 锚点 ${anchor.dominantSemanticName()} 网格加载异常 -> " +
                                            "${it.javaClass.simpleName}: ${it.message}",
                                    )
                                }
                                .getOrNull()
                        }
                    }
                val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000.0
                Log.i(
                    TAG_ROOM_OCCLUDER,
                    String.format(
                        java.util.Locale.US,
                        "ROOM-OCC: 锚点 %s 网格加载 %s 耗时=%.1fms",
                        anchor.dominantSemanticName(),
                        if (loaded == null) "超时/失败(上限=${ANCHOR_LOAD_TIMEOUT_MS}ms)" else "成功",
                        elapsedMs,
                    ),
                )
                LoadedAnchorMesh(anchor = anchor, mesh = loaded)
            }

        /**
         * 一个已加载网格的锚点 → 一个遮挡体实体（**主线程**装配，只做 ECS 挂接）。
         *
         * `MeshResource.loadFromMeshAnchor` 给的网格是**锚点局部坐标**，
         * 所以实体的变换必须写成锚点的变换 —— 但位置要用 [shift] 换算到**内容空间**：
         * 锚点是 Stage 系，实体在 content 系，不换算整块遮挡体就偏一个房间向量（真机实测 25.6 cm）。
         *
         * @param shift 位置平移量（Stage → 内容空间）
         */
        private fun buildOccluderEntity(
            anchor: MeshAnchor,
            mesh: MeshResource,
            material: ShaderGraphMaterial,
            shift: Vec3,
        ): Entity {
            val entity = ModelEntity(mesh = mesh, material = material).apply {
                setName("RoomOccluder_${anchor.anchorUUID}")
            }
            val transform = anchor.transform
            entity.components[TransformComponent::class.java]?.apply {
                transform.position?.let { position ->
                    setPosition(Vector3(position.x + shift.x, position.y + shift.y, position.z + shift.z))
                }
                transform.quaternion?.let { setQuaternion(it) }
                transform.scale?.let { scale -> setScaleVector(Vector3(scale.x, scale.y, scale.z)) }
            }
            return entity
        }

        /**
         * 锚点的**主导语义名**（按顶点出现次数最多）。
         *
         * 与 `MeshRoomScan.dominantSemantic` 同一口径（那边是私有扩展函数）：
         * 一个锚点会带几百条按顶点的标签，取最多的那条才是"这块是什么"。
         */
        private fun MeshAnchor.dominantSemanticName(): String {
            val labels = semantics ?: return "NONE"
            if (labels.isEmpty()) return "NONE"
            return labels.groupingBy { it.name }.eachCount().maxByOrNull { it.value }?.key ?: "NONE"
        }
    }
}

/**
 * 一个遮挡体节点：锚点原始三角形 + 当前实体 + 当前网格。
 *
 * 保留 [anchor] 是为了挖孔时能从**原始**三角形重筛（而不是在上一次结果上再挖）。
 *
 * @param anchor SDK 的空间网格锚点（顶点 / 索引 / Stage 变换的唯一来源）
 * @param entity 挂进场景的遮挡体实体（材质不变，只换网格）
 * @param mesh 当前网格资源；挖孔重建后指向新网格
 * @param originalMesh SDK 直接加载的原始网格；挖过孔之后用来判断"要不要恢复"
 */
private class OccluderNode(
    val anchor: MeshAnchor,
    val entity: Entity,
    var mesh: MeshResource,
    val originalMesh: MeshResource,
    /**
     * 锚点原始网格在**内容空间**的轴对齐包围盒（米）；数据缺失时为 `null`。
     *
     * 建遮挡体时算一次就够（顶点与变换都是静态快照），之后每次挖孔重算只拿它做
     * O(1) 快速排除：2026-12-10 实测 48 个锚点里只有 9 个真的会被窗切到，
     * 另外 39 个全量扫三角形白花约 1.2 s（见 BUG-0356）。
     */
    val bounds: AnchorBounds?,
)

/**
 * 遮挡体锚点在内容空间的轴对齐包围盒（米）。
 *
 * 只用于"确定碰不到就跳过"的快速排除：包围盒只会比真实几何**更大**，
 * 所以按它排除掉的锚点一定没有该挖的三角形（不会漏挖）。
 */
private class AnchorBounds(
    val minX: Float,
    val minY: Float,
    val minZ: Float,
    val maxX: Float,
    val maxY: Float,
    val maxZ: Float,
) {
    /** 与一个舷窗吸附区做排除测试：`true` = 可能相交（要继续扫三角形）。 */
    fun mayTouch(aperture: PortholeAperture): Boolean =
        aperture.mayTouchBox(
            Vec3(minX, minY, minZ),
            Vec3(maxX, maxY, maxZ),
        )
}

/**
 * 一次挖孔重算里，**纯几何**阶段的产物：已经算好顶点 / 索引 / 法线，只差平台建网格。
 *
 * 拆出这个中间态是为了把重的部分（顶点变换 + 逐三角形判定）放在 IO，
 * 主线程只做 `createWithMeshModel` 与 `mesh` 赋值 —— 设计 §6.4 的线程纪律。
 */
private class CarvePlan(
    val node: OccluderNode,
    val positions: List<Vector3>,
    val indices: List<Int>,
    val normals: List<Vector3>,
    val box: BoundingBox,
    val carvedTriangles: Int,
    val originalTriangles: Int,
    val scanMs: Double,
)

/**
 * 一次锚点网格加载的结果。
 *
 * [mesh] 为 `null` 表示超时或失败：该锚点少一层遮挡，但**不阻断**其余锚点装配。
 * 这个"可空"是刻意的 —— 平台加载卡死时唯一能做的降级就是丢掉那一份。
 */
private class LoadedAnchorMesh(
    val anchor: MeshAnchor,
    val mesh: MeshResource?,
)

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_ROOM_OCCLUDER = "SpaceTraveler"

/** 重建网格包围盒的每轴余量（米）：1 mm 只防"最外一圈三角形正好压在盒面上"被剔除。 */
private const val BOX_MARGIN_M = 0.001f

/**
 * 挖孔未命中时记诊断日志的深度上限（米）：只报"横在窗心正前方、离窗面 2 m 以内"的面。
 *
 * 取 2.0：窗心正前方 2 m 内的面才可能解释"玻璃还是被挡住"；更远的面即使横在窗前，
 * 也已经把窗心让给了更近的东西，日志会被无关的墙 / 地板刷满。
 */
private const val DIAGNOSTIC_AXIS_MAX_OFFSET_M = 2.0f
