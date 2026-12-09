package com.spacetraveler.placement.adapter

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
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.math.Vec3
import com.spacetraveler.placement.PlacementForm
import com.spacetraveler.placement.ghostHalfExtentsM
import kotlin.math.cos
import kotlin.math.sin

/**
 * hud-4 布置模式的**物品包围盒虚影**（绿色 = 可放置 / 红色 = 不可放置）。
 *
 * ## 2026-12-08：一律"刚好包裹物体的长方体"
 *
 * 这是对 2026-12-04「按物体形态画模型线框」的**直接反转**。用户 2026-12-08 原话：
 * 「放出物体时的物体 mesh 图，改为刚好包裹物体的长方体区域」。
 * 反转理由是**远距离可读性**：形态线框在真机上远看读成一团，而包围盒能一眼看出
 * "占多大、贴不贴得上"，而且它正好是 `PlacementSolver` 判合法性用的那份体积。
 *
 * > 想再给虚影加物体细节之前，先读
 * > [`changes/2026-12-08-hud4-two-column-ghost-box-and-hand-place.md`](../../../../../../../../docs/changes/2026-12-08-hud4-two-column-ghost-box-and-hand-place.md) §2.3：
 * > 这条口径被用户明确要求过，不要回退。
 *
 * 线框本身是真网格（12 条细长盒体），不是贴图，因此：
 * - 不依赖 GLB 的材质参数（有些资产没有 baseColor，改不动红绿）；
 * - 顶点数固定在几百级，布置每帧只写变换，不重建；
 * - 确认放置后虚影隐藏，真正的 GLB 由各物品自己的 rig 装配（`toggleHudInventoryItem`）。
 */
class SummonGhostRig private constructor(
    private val entity: ModelEntity,
    private val mesh: MeshResource,
    private val material: UnlitMaterial,
) {

    /** 当前是否显示（幂等判断用）。 */
    private var shown: Boolean = false

    /** 当前网格对应的物品（`null` = 还没建过）。 */
    private var builtItem: HudInventoryItem? = null

    /**
     * 当前网格对应的半尺寸（米）。
     *
     * 与 [builtItem] 一起作为"要不要重建"的判据：同一件星图会在
     * 「桌面沙盘矮盒」与「沉浸立方体」之间切换，尺寸变了但物品没变。
     */
    private var builtHalf: Vec3 = Vec3(0f, 0f, 0f)

    /** 放置确认后的淡出起点（纳秒）；0 = 没有在淡出。 */
    private var settleStartNanos: Long = 0L

    /** 放置确认后虚影淡出的时长（秒）：0.24 s 足够看清"线框→实物"的交接。 */
    private val settleSeconds: Float = 0.24f

    /** 当前线框半尺寸（米，仅用于日志/读数）。 */
    private var halfExtentsM: Vec3 = Vec3(0f, 0f, 0f)

    /**
     * 显示 / 更新虚影。
     *
     * @param item 物品（决定线框尺寸）
     * @param positionM 落点（Stage 米）：FLOOR = 地面接触点；WALL = 墙面接触点
     * @param yawRadians 物件朝向（弧度，绕 +Y；0 = 面向 Stage −Z）
     * @param form 落在哪种面上（决定竖直方向的抬起方式）
     * @param valid `true` = 绿色可放置；`false` = 红色不可放置
     * @param immersiveCubeEdgeM 沉浸式星图显示立方体的边长（米）；`null` = 当前不是沉浸形态。
     *   只对星图生效：虚影半长变成 `边长/2`，与 `confirmHudPlacement` 改锚点用的那个
     *   `cubeEdgeM * 0.5` 同源（用户 2026-12-08 第 3 条）。
     * @param centerOverrideM 直接给定的盒体中心（Stage 米）；`null` = 按 [form] 从落点推。
     *   沉浸式星图用它把"落地 / 贴墙两条形态的中心"与确认放置**同源**到同一个纯函数
     *   （`placement/immersiveCubeCenterM`），不再让虚影用 `落点 + 半高`。
     */
    fun show(
        item: HudInventoryItem,
        positionM: Vec3,
        yawRadians: Float,
        form: PlacementForm,
        valid: Boolean,
        immersiveCubeEdgeM: Float? = null,
        centerOverrideM: Vec3? = null,
    ) {
        val half =
            ghostHalfExtentsM(
                item = item,
                immersiveCubeHalfM = immersiveCubeEdgeM?.let { it * 0.5f },
            )
        halfExtentsM = half
        // 尺寸也会变（同一件星图在"桌面沙盘 / 沉浸立方体"间切换）：两份都要比，
        // 否则第二种形态会沿用第一次建好的网格尺寸。
        if (builtItem != item || builtHalf != half) rebuild(item, half)
        entity.components[TransformComponent::class.java]?.let { transform ->
            // 网格已经按米建好（不是单位盒），所以缩放恒为 1。
            // 换物品才重建网格，逐帧只写位置与朝向。
            transform.setScaleVector(Vector3(1f, 1f, 1f))
            // 地面物件把线框抬到"贴地"：中心 = 落点 + 半高。
            // 墙面物件的落点是墙面接触点，线框沿它的局部 +Z（背对墙）退半深，
            // 免得一半埋进墙里；朝向已由 solver 定为"面向房间内侧"。
            val forwardX = sin(yawRadians)
            val forwardZ = -cos(yawRadians)
            val center =
                // 沉浸星图：中心由调用方按 `immersiveCubeCenterM` 算好（与确认放置同一份）
                centerOverrideM?.let { Vector3(it.x, it.y, it.z) }
                    ?: when (form) {
                        // FREE（凌空跟手）的落点是"这一套的底面"，与 FLOOR 同一种抬起方式：
                        // 中心 = 底面点 + 半高。它不吸附任何面，但盒子不该有一半沉在落点下方。
                        PlacementForm.FLOOR,
                        PlacementForm.EITHER,
                        PlacementForm.FREE,
                        -> Vector3(positionM.x, positionM.y + half.y, positionM.z)
                        PlacementForm.WALL ->
                            Vector3(
                                positionM.x - forwardX * half.z,
                                positionM.y,
                                positionM.z - forwardZ * half.z,
                            )
                    }
            transform.setPosition(center)
            val halfYaw = yawRadians * 0.5f
            transform.setQuaternion(
                com.pico.spatial.core.math.Quat(0f, sin(halfYaw), 0f, cos(halfYaw)).normalize(),
            )
        }
        material.setBaseColor(if (valid) VALID_COLOR else INVALID_COLOR)
        if (!shown) {
            entity.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible = true
            shown = true
            Log.i(TAG, "HUD-4 虚影：显示（${item.id}，${lastTriangleCount} 三角形）")
        }
    }

    /** 隐藏虚影（布置模式退出 / 没有落点）。 */
    fun hide() {
        if (!shown) return
        settleStartNanos = 0L
        entity.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible = false
        shown = false
        Log.i(TAG, "HUD-4 虚影：隐藏")
    }

    /**
     * 放置确认：虚影停在原地淡出，真正的物体在下面出现（需求"放下后转绘制成物体实物"）。
     *
     * 不立刻隐藏，是为了避免线框"啪"地消失、实物在同一帧突然顶上来。
     */
    fun beginSettle() {
        if (!shown) return
        settleStartNanos = System.nanoTime()
        Log.i(TAG, "HUD-4 虚影：落定淡出（${"%.2f".format(settleSeconds)} s）")
    }

    /**
     * 每帧推进落定淡出（由宿主的 HUD 每帧调用；没在淡出时是空操作）。
     *
     * 透明度从可放置色（0.80）线性降到 0，同时整体轻微放大 4%，读起来像"贴合"。
     */
    fun advanceSettle() {
        val start = settleStartNanos
        if (start == 0L || !shown) return
        val elapsed = (System.nanoTime() - start) / 1_000_000_000f
        val progress = (elapsed / settleSeconds).coerceIn(0f, 1f)
        val alpha = (1f - progress) * VALID_COLOR.alpha
        material.setBaseColor(Color4(VALID_COLOR.red, VALID_COLOR.green, VALID_COLOR.blue, alpha))
        entity.components[TransformComponent::class.java]?.setScaleVector(
            Vector3(1f + 0.04f * progress, 1f + 0.04f * progress, 1f + 0.04f * progress),
        )
        if (progress >= 1f) {
            settleStartNanos = 0L
            entity.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible = false
            shown = false
            Log.i(TAG, "HUD-4 虚影：落定淡出结束")
        }
    }

    /** 一行读数（调试指令用）。 */
    fun describe(): String =
        "线框 显示=$shown 物品=${builtItem?.id ?: "无"} " +
            "半尺寸=(${halfExtentsM.x}, ${halfExtentsM.y}, ${halfExtentsM.z})m"

    /** 释放网格与材质（Stage 重建时调用）。 */
    fun close() {
        runCatching { mesh.close() }
        runCatching { material.close() }
            .onFailure { Log.w(TAG, "HUD-4 虚影：材质释放失败 -> ${it.message}") }
        runCatching { entity.destroy() }
            .onFailure { Log.w(TAG, "HUD-4 虚影：实体释放失败 -> ${it.message}") }
    }

    /** 换物品：重建线框网格（只在进入布置 / 换物品时发生）。 */
    private fun rebuild(item: HudInventoryItem, half: Vec3) {
        val soup = GhostWireSoup()
        buildGhostGeometry(item, half, soup)
        val model = soup.toMeshModel()
        val bounds = soup.boundingBox()
        val replaced = runCatching { mesh.replaceWithMeshModel(model, bounds) }.isSuccess
        builtItem = item
        builtHalf = half
        Log.i(
            TAG,
            "HUD-4 虚影：线框重建 ${item.id} 三角形=${soup.triangleCount} " +
                "包围盒=(${bounds.min.x},${bounds.min.y},${bounds.min.z})" +
                "-(${bounds.max.x},${bounds.max.y},${bounds.max.z}) 成功=$replaced",
        )
    }

    /** 三角形数（日志用；共享网格时也读得到最后一份）。 */

    companion object {

        /** 可放置：绿。线框不透明度 0.80，细梁也能看清。 */
        val VALID_COLOR: Color4 = Color4(0.15f, 1f, 0.35f, 0.80f)

        /** 不可放置：红。 */
        val INVALID_COLOR: Color4 = Color4(1f, 0.16f, 0.12f, 0.80f)

        /** 线框梁的粗细（米）：6 mm，远看是一条亮线，近看不糊。 */
        private const val BEAM_M: Float = 0.006f

        /** 最近一次重建的三角形数（跨实例共享，仅日志）。 */
        private var lastTriangleCount: Int = 0

        /**
         * 建一套线框虚影并挂进场景（只在第一次进入布置模式时调用）。
         *
         * @param content 场景内容容器
         * @return 失败返回 `null`（没有虚影也能放：确认路径不依赖它）
         */
        fun attach(content: SpatialViewContent): SummonGhostRig? =
            runCatching {
                // `BoundingBox(中心, 半尺寸)`：盒心必须是实体原点，否则线框被视锥剔掉。
                val box = BoundingBox(Vector3.ZERO, Vector3(1.5f, 1.5f, 1.5f))
                val mesh = MeshResource.createWithMeshModel(emptyModel(), box, "HudSummonGhost")
                val material =
                    UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                        setBaseColor(INVALID_COLOR)
                        // 纯色判据：平台默认的色调映射会把红/绿压暗，红绿就不好区分了（KB C56）
                        setApplyToneMapping(false)
                        // **不参与深度测试**（2026-12-08，BUG-0309）。
                        //
                        // 虚影此刻还不是场景里的物体，它的用途是"让玩家看清将要占多大的空间"。
                        // 一旦按常规深度比较，舱壁 / 家具 / 房扫网格会把线框切掉一半 ——
                        // 玩家以为盒子比看到的小，或者干脆看不到盒子（被墙挡住的那半边消失）。
                        // 虚影只在放置模式下出现，关掉深度测试不会挡任何真实物体。
                        setDepthTest(false)
                        // 同时不写深度：虚影是半透明叠加层，写深度会把它后面（更近眼）的
                        // 真实几何里的半透明件按顺序咬掉 —— 与本项目其它叠加层同一口径。
                        setDepthWrite(false)
                    }
                val entity = ModelEntity(mesh = mesh, material = material).apply {
                    setName("HudSummonGhost")
                }
                content.addEntity(entity)
                entity.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible = false
                SummonGhostRig(entity, mesh, material)
            }
                .onFailure { Log.w(TAG, "HUD-4 虚影：创建失败 -> ${it.message}") }
                .getOrNull()

        /** 占位网格。 */
        private fun emptyModel(): MeshModel =
            MeshModel(
                positions = listOf(Vector3.ZERO, Vector3.ZERO, Vector3.ZERO),
                triangleIndices = listOf(0, 1, 2),
                normals = listOf(Vector3.FORWARD, Vector3.FORWARD, Vector3.FORWARD),
                colors = listOf(Color4.WHITE, Color4.WHITE, Color4.WHITE),
                uv0 = listOf(Vector2(0f, 0f), Vector2(0f, 0f), Vector2(0f, 0f)),
            )

        /**
         * 按物品拼线框（局部坐标，原点在物体包围盒中心，米）。
         *
         * **2026-12-08 起所有物品都只是同一个包围盒**（见类头注释）：
         * 12 条棱 = `ghostHalfExtentsM(item)` 给的体积，不再有任何形态细节。
         * 唯一例外是"不进抛物线放置"的多媒体浏览器（它是动作入口，没有虚影）。
         */
        private fun buildGhostGeometry(item: HudInventoryItem, half: Vec3, soup: GhostWireSoup) {
            // 动作入口（开系统多媒体窗口），不走抛物线放置：不画虚影
            if (item == HudInventoryItem.MEDIA_BROWSER) return
            soup.wireBox(Vector3(0f, 0f, 0f), half, BEAM_M)
            lastTriangleCount = soup.triangleCount
        }
    }
}

/**
 * 线框网格累加器。
 *
 * 全部图元都是**细长盒体**（beam）：一条边一个盒子。比"平台线框材质"可靠 ——
 * 后者在模拟器上从未验证过，而三角形网格是已经跑通的路径。
 */
private class GhostWireSoup {

    private val positions = ArrayList<Vector3>()
    private val normals = ArrayList<Vector3>()
    private val colors = ArrayList<Color4>()
    private val uvs = ArrayList<Vector2>()
    private val indices = ArrayList<Int>()

    /** 三角形数。 */
    val triangleCount: Int get() = indices.size / 3

    /** 一条边：从 [from] 到 [to] 的方形梁。 */
    fun beam(from: Vector3, to: Vector3, thickness: Float) {
        val direction = (to - from).normalize()
        if (direction.length() < 1e-4f) return
        // 选一个与 direction 不平行的辅助轴，避免叉乘退化
        val helper = if (direction.y * direction.y < 0.81f) Vector3.UP else Vector3(1f, 0f, 0f)
        val side = Vector3.cross(direction, helper).normalize() * (thickness * 0.5f)
        val up = Vector3.cross(direction, side).normalize() * (thickness * 0.5f)
        val base = positions.size
        val corners = arrayOf(
            from - side - up,
            from + side - up,
            from + side + up,
            from - side + up,
            to - side - up,
            to + side - up,
            to + side + up,
            to - side + up,
        )
        corners.forEach { corner ->
            positions.add(corner)
            normals.add(direction)
            colors.add(Color4.WHITE)
            uvs.add(Vector2(0.5f, 0.5f))
        }
        // 六个面（每面两个三角形）
        val faces = arrayOf(
            intArrayOf(0, 1, 2, 3),
            intArrayOf(4, 5, 6, 7),
            intArrayOf(0, 1, 5, 4),
            intArrayOf(1, 2, 6, 5),
            intArrayOf(2, 3, 7, 6),
            intArrayOf(3, 0, 4, 7),
        )
        faces.forEach { face ->
            val a = base + face[0]
            val b = base + face[1]
            val c = base + face[2]
            val d = base + face[3]
            triangle(a, b, c)
            triangle(a, c, d)
        }
    }

    /** 轴对齐盒体线框：12 条边。 */
    fun wireBox(center: Vector3, half: Vec3, thickness: Float) {
        val minX = center.x - half.x
        val maxX = center.x + half.x
        val minY = center.y - half.y
        val maxY = center.y + half.y
        val minZ = center.z - half.z
        val maxZ = center.z + half.z
        val corners = arrayOf(
            Vector3(minX, minY, minZ),
            Vector3(maxX, minY, minZ),
            Vector3(maxX, minY, maxZ),
            Vector3(minX, minY, maxZ),
            Vector3(minX, maxY, minZ),
            Vector3(maxX, maxY, minZ),
            Vector3(maxX, maxY, maxZ),
            Vector3(minX, maxY, maxZ),
        )
        val edges = arrayOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 0,
            4 to 5, 5 to 6, 6 to 7, 7 to 4,
            0 to 4, 1 to 5, 2 to 6, 3 to 7,
        )
        edges.forEach { (a, b) -> beam(corners[a], corners[b], thickness) }
    }

    /** 一个三角形。调用方每面已经给了两组顶点，这里只写一组（不能重复）。 */
    private fun triangle(a: Int, b: Int, c: Int) {
        indices += a
        indices += b
        indices += c
    }

    /** 包围盒按实际顶点算。 */
    fun boundingBox(): BoundingBox {
        if (positions.isEmpty()) return BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f))
        var min = positions.first()
        var max = positions.first()
        positions.forEach { point ->
            min = Vector3(
                kotlin.math.min(min.x, point.x),
                kotlin.math.min(min.y, point.y),
                kotlin.math.min(min.z, point.z),
            )
            max = Vector3(
                kotlin.math.max(max.x, point.x),
                kotlin.math.max(max.y, point.y),
                kotlin.math.max(max.z, point.z),
            )
        }
        // `BoundingBox(中心, 半尺寸)`：把 min/max 角点折成中心与半尺寸。
        // 2026-12-04 修：旧写法把 min 当中心、max 当半尺寸 → 盒心偏半个物体，近处会被剔掉。
        val center =
            Vector3((min.x + max.x) * 0.5f, (min.y + max.y) * 0.5f, (min.z + max.z) * 0.5f)
        val half =
            Vector3((max.x - min.x) * 0.5f, (max.y - min.y) * 0.5f, (max.z - min.z) * 0.5f)
        return BoundingBox(center, half)
    }

    fun toMeshModel(): MeshModel =
        MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            colors = colors,
            uv0 = uvs,
        )
}

private const val TAG = "SpaceTraveler"
