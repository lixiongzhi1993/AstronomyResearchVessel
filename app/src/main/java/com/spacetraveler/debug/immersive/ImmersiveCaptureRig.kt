package com.spacetraveler.debug.immersive

import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PortalComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.spacetraveler.universe.adapter.probePortalMaterial
import kotlin.math.cos
import kotlin.math.sin

/**
 * 全沉浸取证穹顶：一个**包住玩家**的球形 Portal 窗面，窗内渲染借来的宇宙世界
 * （星空 + 天体 + 太阳），让玩家四周全是游戏场景，便于真机 / 模拟器截图取证。
 *
 * ## 为什么必须是球形 Portal，而不是「把宇宙世界搬到主场景」
 *
 * 宇宙世界（`PortholeSpace.sharedUniverseWorldRoot()`）是 `PortalWorldComponent` 的子树，
 * **搬不到主场景**（KB 06 §7.2.2 F1–F2：`removeChild` + `addEntity` 结构成功但一个像素不画）。
 * 唯一能把宇宙内容整片画到玩家四周的通道是「曲面 Portal 窗面」：一个世界可以被多个
 * Portal 引用（KB 06 §7.2），曲面网格可以直接当 Portal 窗面出图（KB 06 §7.2，
 * 望远镜球冠 P1 已验证）。所以这里做一个**内表面朝向玩家**的完整球面，挂上
 * `PortalComponent(宇宙世界根)`，效果就是「玩家站在宇宙正中央」。
 *
 * ## 单面渲染与绕序
 *
 * `PortalComponent` 的窗面**只画正面**，正面由三角形绕序决定（KB 06 §7.2.3：
 * 站在绕序背面看是纯黑）。玩家在球内，所以球面每个三角形的
 * `cross(v1−v0, v2−v0)` 必须指向**球心**。本类在生成网格时按「质心方向点积」自校正：
 * cross 朝外（与质心方向同向）就翻转绕序，保证所有三角形正面朝内。
 *
 * ## 材质与 Portal 开关
 *
 * 窗面材质用 `PortalMaterial`（构造器是 `internal`，只能反射拿，见 [probePortalMaterial]）；
 * 拿不到时退回洋红兜底（房间里不会出现这个颜色，一眼看出是降级）。
 * 借用世界时**不写** `panelColor` / `backgroundMode`：那两个是**世界级**状态（KB 06 §7.2），
 * 写一次会把全部舷窗的底色一起改掉。
 *
 * ## 生命周期
 *
 * - [create]：建球面网格 + 挂 Portal + 挂进 `content`。借来的世界**不归本类**，
 *   销毁时只摘实体、不 `destroy` 世界（那会让整片舷窗夜空消失）。
 * - [close]：先关 Portal（`enable = false`）再销毁实体、释放网格与材质。
 *   顺序不能反 —— 隐藏实体挡不住 Portal（KB：`ModelComponent.isVisible = false` 只摘网格，
 *   `PortalComponent` 仍按自己的世界渲染那一块透视画面）。
 *
 * @param root 穹顶装配根实体（挂进 `content`）
 * @param dome 球面实体（窗面）
 * @param domeMesh 球面网格（自建，`close` 时释放）
 * @param portalMaterial Portal 材质（或洋红兜底）
 * @param borrowedWorld 借来的宇宙世界根（**不拥有**，不销毁）
 */
class ImmersiveCaptureRig private constructor(
    private val root: Entity,
    private val dome: ModelEntity,
    private val domeMesh: MeshResource,
    private val portalMaterial: Material,
    private val borrowedWorld: Entity,
) {

    /** 关闭 Portal 并释放自建资源（借来的世界不碰）。幂等，可重复调用。 */
    fun close() {
        runCatching {
            dome.components[PortalComponent::class.java]?.let { it.enable = false }
        }.onFailure {
            Log.w(TAG_IMMERSIVE, "OMNI: 关闭 Portal 失败 -> ${it.message}")
        }
        runCatching { root.destroy() }
            .onFailure { Log.w(TAG_IMMERSIVE, "OMNI: 销毁穹顶根失败 -> ${it.message}") }
        runCatching { domeMesh.close() }
            .onFailure { Log.w(TAG_IMMERSIVE, "OMNI: 释放球面网格失败 -> ${it.message}") }
        runCatching { portalMaterial.close() }
            .onFailure { Log.w(TAG_IMMERSIVE, "OMNI: 释放 Portal 材质失败 -> ${it.message}") }
        Log.i(TAG_IMMERSIVE, "OMNI: 全沉浸取证穹顶已关闭")
    }

    companion object {

        /** 球形 Portal 面的半径（米）。 */
        private const val DOME_RADIUS_M = 5.0f

        /** 球心相对 Stage 原点的高度（米）：贴近站立玩家的头部，让玩家处在球心附近。 */
        private const val DOME_CENTER_HEIGHT_M = 1.6f

        /** 极向分段（从北极到南极的环数）。 */
        private const val RING_COUNT = 24

        /** 周向分段（赤道一圈的段数）。 */
        private const val SEGMENT_COUNT = 48

        /**
         * 建一个包住玩家的球形 Portal 穹顶。
         *
         * @param content 主场景内容容器（穹顶必须挂在**主场景**，Portal 面才能与玩家同框）
         * @param universeWorldRoot 借来的宇宙世界根（`PortholeSpace.sharedUniverseWorldRoot()`）
         * @return 建好的穹顶；宇宙世界缺失或网格 / Portal 挂载失败时返回 `null` 并打日志
         */
        fun create(
            content: SpatialViewContent,
            universeWorldRoot: Entity?,
        ): ImmersiveCaptureRig? {
            if (universeWorldRoot == null) {
                Log.w(TAG_IMMERSIVE, "OMNI: 宇宙世界缺失（还没有舷窗世界），穹顶不建")
                return null
            }
            val mesh =
                runCatching { buildInwardSphere(DOME_RADIUS_M, DOME_CENTER_HEIGHT_M, RING_COUNT, SEGMENT_COUNT) }
                    .onFailure { Log.w(TAG_IMMERSIVE, "OMNI: 球面网格生成失败 -> ${it.message}") }
                    .getOrNull()
                    ?: return null

            // Portal 材质：`PortalMaterial` 构造器是 internal，只能反射（`probePortalMaterial`）。
            // 拿不到时用洋红占位 —— 房间里 / 地表上都不会出现这个颜色，一眼看出是降级。
            val material: Material = probePortalMaterial() ?: magentaFallback()
            runCatching { material.toGlobal() }
                .onFailure { Log.w(TAG_IMMERSIVE, "OMNI: Portal 材质转 global 失败 -> ${it.message}") }

            val root = Entity().apply { setName(ROOT_NAME) }
            val dome =
                ModelEntity(mesh = mesh, material = material).apply {
                    setName(DOME_NAME)
                    setEntityVisible(this, true)
                }
            root.addChild(dome)

            return runCatching {
                attachPortal(dome = dome, world = universeWorldRoot)
                // 球心高度已在顶点里 bake（`buildInwardSphere` 的 centerY），根实体保持原点即可。
                content.addEntity(root)
                Log.i(
                    TAG_IMMERSIVE,
                    "OMNI: 全沉浸取证穹顶已开 半径=${DOME_RADIUS_M}m 球心高度=${DOME_CENTER_HEIGHT_M}m",
                )
                ImmersiveCaptureRig(
                    root = root,
                    dome = dome,
                    domeMesh = mesh,
                    portalMaterial = material,
                    borrowedWorld = universeWorldRoot,
                )
            }.onFailure {
                Log.w(TAG_IMMERSIVE, "OMNI: 穹顶装配失败 -> ${it.message}")
                runCatching { mesh.close() }
                runCatching { material.close() }
                runCatching { root.destroy() }
            }.getOrNull()
        }

        /**
         * 给球面挂 Portal（借来的宇宙世界）。
         *
         * - `allowClipping = false`：与舷窗 / 舱门同一条纪律（BUG-0056，开着会剔掉近场内容）；
         * - **不写** `panelColor` / `backgroundMode`：借来的世界里这两个是**世界级**状态，
         *   写一次会把全部舷窗底色一起改掉（KB 06 §7.2）。
         */
        @OptIn(ExperimentalSpatialApi::class)
        private fun attachPortal(dome: ModelEntity, world: Entity) {
            runCatching {
                val component = PortalComponent(world)
                component.allowClipping = false
                component.enable = true
                dome.components.set(component)
                Log.i(TAG_IMMERSIVE, "OMNI: 球面挂 Portal OK enable=${component.enable}")
            }.onFailure {
                Log.w(TAG_IMMERSIVE, "OMNI: 球面挂 Portal 失败 -> ${it.javaClass.simpleName}: ${it.message}")
                throw it
            }
        }

        /**
         * 生成「内表面朝向球心」的完整球面网格。
         *
         * ## 绕序自校正
         *
         * Portal 窗面正面 = 三角形绕序的 `cross(v1−v0, v2−v0)` 方向（KB 06 §7.2.3）。
         * 玩家在球心，正面必须朝球心。这里对每个三角形用「质心方向点积」判一次：
         * 质心方向近似径向外向，`cross` 与质心方向**同向**（朝外）就翻转绕序，
         * 保证 `cross` 恒指向球心 —— 不依赖记对教科书绕序。
         *
         * @param radiusM 球半径（米）
         * @param rings 极向环数（北极到南极）
         * @param segments 周向段数
         * @return 内表面球面网格（法线朝球心、绕序正面朝球心）
         */
        private fun buildInwardSphere(
            radiusM: Float,
            centerY: Float,
            rings: Int,
            segments: Int,
        ): MeshResource {
            val positions = ArrayList<com.pico.spatial.core.math.Vector3>(rings * segments + 2)
            val normals = ArrayList<com.pico.spatial.core.math.Vector3>(rings * segments + 2)
            val indices = ArrayList<Int>()

            // 顶点先按球心原点算（法线 = −径向，指向球心），再把球心高度整体平移进顶点。
            // 根实体无需 TransformComponent；平移不改变三角形绕序（cross 不变）。
            // P(θ,φ) = R·(sinθ·sinφ, cosθ, sinθ·cosφ)
            fun addVertex(theta: Double, phi: Double) {
                val rx = (radiusM * sin(theta) * sin(phi)).toFloat()
                val ry = (radiusM * cos(theta)).toFloat()
                val rz = (radiusM * sin(theta) * cos(phi)).toFloat()
                positions.add(com.pico.spatial.core.math.Vector3(rx, ry + centerY, rz))
                // 法线朝球心（−径向），与绕序正面一致，避免光照 / 剔除异常
                normals.add(com.pico.spatial.core.math.Vector3(-rx / radiusM, -ry / radiusM, -rz / radiusM))
            }

            val ringStart = IntArray(rings + 1)
            ringStart[0] = 0
            addVertex(0.0, 0.0) // 北极
            for (ring in 1 until rings) {
                ringStart[ring] = positions.size
                val theta = Math.PI * ring / rings
                for (segment in 0 until segments) {
                    addVertex(theta, 2.0 * Math.PI * segment / segments)
                }
            }
            ringStart[rings] = positions.size
            addVertex(Math.PI, 0.0) // 南极

            // 三角形：自校正绕序，让 cross(v1−v0, v2−v0) 指向球心。
            fun addTriangle(a: Int, b: Int, c: Int) {
                val pa = positions[a]
                val pb = positions[b]
                val pc = positions[c]
                val abx = pb.x - pa.x
                val aby = pb.y - pa.y
                val abz = pb.z - pa.z
                val acx = pc.x - pa.x
                val acy = pc.y - pa.y
                val acz = pc.z - pa.z
                // cross(ab, ac)
                val cx = aby * acz - abz * acy
                val cy = abz * acx - abx * acz
                val cz = abx * acy - aby * acx
                // 质心方向（近似径向外向，从球心 (0, centerY, 0) 算）
                val mx = (pa.x + pb.x + pc.x) / 3f
                val my = (pa.y + pb.y + pc.y) / 3f - centerY
                val mz = (pa.z + pb.z + pc.z) / 3f
                val outward = cx * mx + cy * my + cz * mz
                if (outward > 0f) {
                    // cross 朝外 → 翻转绕序，正面朝内
                    indices.add(a)
                    indices.add(c)
                    indices.add(b)
                } else {
                    indices.add(a)
                    indices.add(b)
                    indices.add(c)
                }
            }

            // 北极扇
            for (segment in 0 until segments) {
                val next = (segment + 1) % segments
                addTriangle(0, ringStart[1] + segment, ringStart[1] + next)
            }
            // 环带
            for (ring in 1 until rings - 1) {
                for (segment in 0 until segments) {
                    val next = (segment + 1) % segments
                    val a = ringStart[ring] + segment
                    val b = ringStart[ring] + next
                    val c = ringStart[ring + 1] + segment
                    val d = ringStart[ring + 1] + next
                    addTriangle(a, c, d)
                    addTriangle(a, d, b)
                }
            }
            // 南极扇
            val south = positions.size - 1
            for (segment in 0 until segments) {
                val next = (segment + 1) % segments
                addTriangle(south, ringStart[rings - 1] + next, ringStart[rings - 1] + segment)
            }

            val model = MeshModel(positions = positions, triangleIndices = indices, normals = normals)
            // `BoundingBox(center, halfExtent)`：球心在 (0, centerY, 0)，半尺寸 = 半径。
            // 包围盒只参与视锥剔除、不影响绘制，偏大没有代价；写错中心会让穹顶被错误剔除。
            return MeshResource.createWithMeshModel(
                model,
                BoundingBox(
                    com.pico.spatial.core.math.Vector3(0f, centerY, 0f),
                    com.pico.spatial.core.math.Vector3(radiusM, radiusM, radiusM),
                ),
                "OmniCaptureDome",
            )
        }

        /** 洋红兜底（`PortalMaterial` 反射失败时用）：房间里 / 地表上都不会出现。 */
        private fun magentaFallback(): Material =
            com.pico.spatial.core.ecs.resource.UnlitMaterial
                .create(com.pico.spatial.core.ecs.resource.BlendingMode.OPAQUE).apply {
                    setBaseColor(com.pico.spatial.core.math.Color4(1f, 0.05f, 0.9f, 1f))
                    setCullingMode(com.pico.spatial.core.ecs.resource.MaterialCullingMode.NONE)
                    setApplyToneMapping(false)
                }

        /** 单实体显隐（`ModelComponent` 不在该实体上时是空操作）。 */
        private fun setEntityVisible(entity: Entity, visible: Boolean) {
            runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
                .onFailure { Log.w(TAG_IMMERSIVE, "OMNI: 可见性写入失败 -> ${it.message}") }
        }

        /** 穹顶装配根实体名（渲染调试信息里可筛）。 */
        private const val ROOT_NAME = "OmniCaptureRoot"

        /** 球面实体名。 */
        private const val DOME_NAME = "OmniCaptureDome"
    }
}

/** 渲染层日志标签（与项目其它模块同一串，`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_IMMERSIVE = "SpaceTraveler"
