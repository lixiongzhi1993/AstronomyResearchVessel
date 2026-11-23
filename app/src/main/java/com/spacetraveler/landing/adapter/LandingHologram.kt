package com.spacetraveler.landing.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.landing.LandingDiskGeometry
import com.spacetraveler.landing.LandingFootprint
import com.spacetraveler.landing.LandingSite
import com.spacetraveler.platform.quatFromTo

/**
 * **全息地形盘**：悬浮在座舱里的一块圆形全息面，显示船正下方的地形网格。
 *
 * ## 现在为什么是"凌空显示"
 *
 * 需求原话："这个圆盘后续会放置到单独建模的操作台上，当前先凌空显示"。
 * 所以位置写死成 [HOLOGRAM_POSITION_M]，等操作台模型到位时把这里换成
 * "取操作台面板位姿"即可 —— 网格与配色逻辑不需要改。
 *
 * ## 摆放（为什么是这几个数）
 *
 * | 项 | 值 | 依据 |
 * | --- | --- | --- |
 * | 位置 | `(0, 1.25, −0.62)` | 眼高 1.6 m 下移 35 cm、前 62 cm：低头 29° 就能看全，不挡舷窗 |
 * | 法线 | 指向玩家眼睛 | 盘面正对视线时圆是**正圆**；侧面看会退化成椭圆，读不出形状 |
 * | 显示半径 | [LandingDiskGeometry.DISPLAY_RADIUS_M] = 7.5 cm | 0.71 m 视距上张角约 12°，与平板不相撞 |
 *
 * ## 材质
 *
 * `UnlitMaterial` + **加法混合** + 不写深度 + 双面 + 关色调映射：
 * 全息盘是"叠在空气里的光"，写深度会把盘后面的地形切掉一块；
 * 加法混合让网格线交叉处自然变亮，正是全息的感觉。
 *
 * 颜色（绿 / 红）放在**基色**上，顶点色只承载灰度（见 `LandingDiskGeometry`）：
 * 换色不重建网格，而换色可能每帧都发生（坡度在门槛附近时）。
 */
class LandingHologram private constructor(
    private val entity: ModelEntity,
    private val mesh: MeshResource,
    private val material: UnlitMaterial,
) {

    /** 上一次建网格用的键：键没变就不重建（重建是毫秒级的主线程成本）。 */
    private var lastKey: String? = null

    /** 上一次的配色（`true` = 可降落绿）。 */
    private var lastReady: Boolean? = null

    /**
     * 当前盘心位置（米，Stage 坐标）。
     *
     * 产品位是 [HOLOGRAM_POSITION_M]；[placeAt] 可以把它搬到别处（调试取证用），
     * 读数给调试通道 `hologram status` 用，所以必须记下来而不是每次从常量推。
     */
    var positionM: Vector3 = HOLOGRAM_POSITION_M
        private set

    /**
     * 把盘面搬到另一个位置，并重新朝向玩家眼睛（调试取证 / 后续摆到操作台上用）。
     *
     * 朝向必须跟着位置一起改：盘面法线的定义是"盘心 → 眼睛"，
     * 只改位置不改朝向会让盘面侧对视线，圆被压成椭圆（那正是这个盘唯一要读的形状）。
     *
     * @param position 新盘心（米，Stage 坐标）
     */
    fun placeAt(position: Vector3) {
        positionM = position
        val transform = entity.components[TransformComponent::class.java] ?: return
        transform.setPosition(position)
        transform.setQuaternion(quatFromTo(Vector3.FORWARD, facingNormalFrom(position)))
    }

    /**
     * 显示 / 刷新全息盘。
     *
     * @param geometry 由 [LandingDiskGeometry.build] 生成的盘面几何
     * @param ready `true` = 可降落（绿），`false` = 不可（红）
     * @param key 内容键（船下方方向 + 高度 + 足迹的圆整值）：键不变时只改可见性
     * @return 是否成功显示（`false` = 平台拒绝，调用方不要每帧重试）
     */
    fun show(geometry: LandingDiskGeometry.Geometry, ready: Boolean, key: String): Boolean {
        if (key != lastKey) {
            val model = toMeshModel(geometry)
            val replaced =
                runCatching { mesh.replaceWithMeshModel(model, boundingBox()) }
                    .onFailure { Log.w(TAG_LANDING_HOLOGRAM, "LANDING-DISK: 盘面网格替换失败 -> ${it.message}") }
                    .getOrDefault(false)
            if (!replaced) return false
            lastKey = key
        }
        if (lastReady != ready) {
            material.setBaseColor(if (ready) READY_COLOR else BLOCKED_COLOR)
            lastReady = ready
        }
        setVisible(true)
        return true
    }

    /** 收起全息盘（离地高于 200 m / 没有解析地形时）。 */
    fun hide() {
        lastKey = null
        setVisible(false)
    }

    /** 释放实体与网格（宿主 dispose 时调用；顺序：先摘实体、再关资源，BUG-0091）。 */
    fun close() {
        runCatching { entity.destroy() }
            .onFailure { Log.w(TAG_LANDING_HOLOGRAM, "LANDING-DISK: 实体释放失败 -> ${it.message}") }
        runCatching { material.close() }
            .onFailure { Log.w(TAG_LANDING_HOLOGRAM, "LANDING-DISK: 材质释放失败 -> ${it.message}") }
        runCatching { mesh.close() }
            .onFailure { Log.w(TAG_LANDING_HOLOGRAM, "LANDING-DISK: 网格释放失败 -> ${it.message}") }
    }

    private fun setVisible(visible: Boolean) {
        runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
            .onFailure { Log.w(TAG_LANDING_HOLOGRAM, "LANDING-DISK: 可见性设置失败 -> ${it.message}") }
    }

    companion object {
        /** 全息盘中心（米，Stage 坐标：原点在玩家脚下、Y 向上、−Z 为正前方）。 */
        val HOLOGRAM_POSITION_M: Vector3 = Vector3(0f, 1.25f, -0.62f)

        /**
         * 调试取证位：把盘心抬到**眼睛高度**（`(0, 1.6, −0.62)`），正对视线的中央。
         *
         * 产品位在视线下方 29°，而模拟器的头姿是固定的水平直视、没有位姿 API（KB C11 / C22），
         * 所以在模拟器里永远拍不到产品位的盘面。这个位置只给调试通道 `hologram center` 用，
         * 玩家路径不会碰它。
         */
        val CENTERED_POSITION_M: Vector3 = Vector3(0f, 1.6f, -0.62f)

        /** 可降落的颜色（绿）。与 `LandingSite` 的判据一一对应，界面与盘面不会两种绿。 */
        val READY_COLOR: Color4 = Color4(0.24f, 1.0f, 0.42f, 1f)

        /** 不可降落的颜色（红）。偏一点点橙，纯红在加法混合下会糊成白点。 */
        val BLOCKED_COLOR: Color4 = Color4(1.0f, 0.20f, 0.16f, 1f)

        /**
         * 建一个全息盘实体并挂进场景。
         *
         * @param content 场景内容容器（与平板同一个根：全息盘不属于任何一扇窗）
         * @return 句柄；平台建不出网格 / 材质时返回 `null`（整层不显示，不影响飞行）
         */
        fun attach(content: SpatialViewContent): LandingHologram? =
            runCatching {
                    val geometry = placeholderGeometry()
                    val mesh =
                        MeshResource.createWithMeshModel(
                            toMeshModel(geometry),
                            boundingBox(),
                            "LandingHologramDisk",
                        )
                    val material =
                        UnlitMaterial.create(BlendingMode.ADD).apply {
                            setBaseColor(BLOCKED_COLOR)
                            setCullingMode(MaterialCullingMode.NONE)
                            setDepthWrite(false)
                            // 平台默认开映射会把灰度压暗（KB C56）；全息盘与星空同一层亮度语言
                            setApplyToneMapping(false)
                        }
                    val entity = ModelEntity(mesh = mesh, material = material).apply { setName("LandingHologram") }
                    val transform = entity.components[TransformComponent::class.java]
                    transform?.apply {
                        setPosition(HOLOGRAM_POSITION_M)
                        // 盘面的局部 +Z 是"盘的正面"：转到 [facingNormal]
                        setQuaternion(quatFromTo(Vector3.FORWARD, facingNormal()))
                        setScaleVector(Vector3(1f, 1f, 1f))
                    }
                    runCatching { entity.components[ModelComponent::class.java]?.isVisible = false }
                    content.addEntity(entity)
                    Log.i(
                        TAG_LANDING_HOLOGRAM,
                        "LANDING-DISK: 全息地形盘已建立 pos=${HOLOGRAM_POSITION_M} " +
                            "显示半径=${(LandingDiskGeometry.DISPLAY_RADIUS_M * 100f)}cm",
                    )
                    LandingHologram(entity = entity, mesh = mesh, material = material)
                }
                .onFailure { Log.w(TAG_LANDING_HOLOGRAM, "LANDING-DISK: 全息盘创建失败 -> ${it.message}") }
                .getOrNull()

        /**
         * 盘面法线：从盘心指向玩家眼睛的方向。
         *
         * 这样盘面与视线垂直，看到的是一个正圆；取"竖直向上"会让盘面侧对玩家，
         * 13° 的半宽在斜视下压成一条扁椭圆（形状读不出来，正是这个盘唯一的价值）。
         */
        private fun facingNormal(): Vector3 = facingNormalFrom(HOLOGRAM_POSITION_M)

        /**
         * 从某个盘心指向玩家眼睛的单位向量。
         *
         * @param position 盘心（米，Stage 坐标）
         * @return 单位向量；与眼睛重合时退回 [Vector3.FORWARD]（退化时不能返回零向量）
         */
        private fun facingNormalFrom(position: Vector3): Vector3 {
            // 眼高 1.6 m（与 `TabletPlacement` 的默认眼高同一个假设）
            val toEye = Vector3(-position.x, EYE_HEIGHT_M - position.y, -position.z)
            val length = kotlin.math.sqrt(toEye.x * toEye.x + toEye.y * toEye.y + toEye.z * toEye.z)
            return if (length < 1e-4f) Vector3.FORWARD else Vector3(toEye.x / length, toEye.y / length, toEye.z / length)
        }

        /** 默认眼高（米，Stage 坐标）：站立 1.6 m，与平板摆位同一条假设。 */
        private const val EYE_HEIGHT_M = 1.6f

        /** 网格 → 平台的 `MeshModel`（顶点色承载灰度）。 */
        private fun toMeshModel(geometry: LandingDiskGeometry.Geometry): MeshModel {
            val vertexCount = geometry.positions.size / 3
            val positions = ArrayList<Vector3>(vertexCount)
            val normals = ArrayList<Vector3>(vertexCount)
            val colors = ArrayList<Color4>(vertexCount)
            for (index in 0 until vertexCount) {
                positions.add(
                    Vector3(
                        geometry.positions[index * 3],
                        geometry.positions[index * 3 + 1],
                        geometry.positions[index * 3 + 2],
                    ),
                )
                // 法线朝上：加法混合下不参与着色，换受光材质时它是对的
                normals.add(Vector3.UP)
                val gray = geometry.gray.getOrElse(index) { 1f }
                colors.add(Color4(gray, gray, gray, 1f))
            }
            return MeshModel(
                positions = positions,
                triangleIndices = geometry.indices,
                normals = normals,
                colors = colors,
            )
        }

        /**
         * 挂载时用的**占位盘面**：一块完全平坦的圆盘。
         *
         * 必须先有一份几何才能建 `MeshResource`（平台不允许"空网格"），
         * 而真实几何要等船降到 200 m 以下才有。平坦盘也就是"还没评估"的样子 ——
         * 它初始不可见，玩家不会看到。
         */
        private fun placeholderGeometry(): LandingDiskGeometry.Geometry {
            val points = ArrayList<LandingSite.PatchPoint>()
            points.add(LandingSite.PatchPoint(0.0, 0.0, 0.0))
            for (ring in 1..LandingSite.RING_COUNT) {
                val radius = LandingFootprint.radiusM * ring / LandingSite.RING_COUNT
                for (sector in 0 until LandingSite.SECTORS_PER_RING) {
                    val azimuth = Math.PI * 2.0 * sector / LandingSite.SECTORS_PER_RING
                    points.add(
                        LandingSite.PatchPoint(
                            eastM = kotlin.math.cos(azimuth) * radius,
                            northM = kotlin.math.sin(azimuth) * radius,
                            heightM = 0.0,
                        ),
                    )
                }
            }
            val patch =
                LandingSite.Patch(
                    points = points,
                    rings = LandingSite.RING_COUNT,
                    sectors = LandingSite.SECTORS_PER_RING,
                    footprintRadiusM = LandingFootprint.radiusM,
                )
            return LandingDiskGeometry.build(patch) ?: LandingDiskGeometry.Geometry(emptyList(), emptyList(), emptyList())
        }

        /** 盘面包围盒（本地坐标）：视锥剔除用，留 10% 余量。盒心必须在实体原点。 */
        private fun boundingBox(): BoundingBox {
            val half = LandingDiskGeometry.DISPLAY_RADIUS_M * 1.1f
            return BoundingBox(Vector3.ZERO, Vector3(half, half, half))
        }
    }
}

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_LANDING_HOLOGRAM = "SpaceTraveler"
