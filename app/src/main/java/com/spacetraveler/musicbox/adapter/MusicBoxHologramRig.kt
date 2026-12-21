package com.spacetraveler.musicbox.adapter

import com.spacetraveler.platform.addRoomEntity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.musicbox.hologram.HologramGeometry
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.platform.toVector3

/**
 * 平板全息预览的**表现层**：光束锥 + 全息球 + 「天体已拾取」文字牌 + 被拿走后的世界实体。
 *
 * ## 几何来源
 *
 * 位置 / 阈值 / 动画都在 [HologramGeometry]（纯函数，JVM 可测）里；本类只做两件事：
 * 把已经算好的数写进 ECS，以及管好这几件资源谁建谁关。
 *
 * ## 局部坐标系
 *
 * [root] 的原点 = **平板屏幕中心**，局部 `+Z` = 屏幕正面法线（指向玩家），
 * 局部 `+Y` = 屏幕上方。于是：
 *
 * - 光束锥：局部 `z ∈ [0, 0.40]`，锥尖在屏幕、锥底罩住球体近侧；
 * - 全息球：局部 `(0, 0, 0.40)`，直径 20 cm；
 * - 文字牌：同样在 `(0, 0, 0.40)`，正对玩家（球被拿走后球隐藏，只剩文字）。
 *
 * ## 资源所有权
 *
 * | 资源 | 谁建 | 谁关 |
 * | --- | --- | --- |
 * | 球网格 / 四边形网格 | 由装配方传入（可与他处共享） | [dispose] |
 * | 全息材质 / 文字材质 / 贴图 | 本类 | [dispose] |
 * | 文字位图贴图 | 本类（调用方在后台烘焙好后交进来） | [dispose] |
 *
 * 被拿走的"世界实体"与全息球**共用**同一份材质与网格：同一颗天体在两处出现时
 * 永远长得一样，不必烘第二张贴图（也避免"放回去之后颜色变了"）。
 */
class MusicBoxHologramRig private constructor(
    private val content: SpatialViewContent,
    private val root: Entity,
    private val sphereMesh: MeshResource,
    private val quadMesh: MeshResource,
    private val preview: ModelEntity,
    private val beam: ModelEntity?,
    private val plate: ModelEntity?,
    private val previewMaterial: UnlitMaterial,
    private val plateMaterial: UnlitMaterial?,
) {

    /** 天体贴图（与全息球 / 世界实体共用）。 */
    private var texture: BodyVisual? = null

    /** 文字牌的贴图（`天体已拾取`）。 */
    private var plateTexture: TextureResource? = null

    /** 被拿走后的世界实体（懒建：只有真的拿走过才存在）。 */
    private var detached: ModelEntity? = null

    /**
     * 世界实体的**不透明**材质（§7.4：脱开后从全息半透明变实体）。
     *
     * `previewMaterial` 是加色半透明，不能复用；这份是本类自己建的，`dispose` 时关掉。
     * 懒建：只有真的脱离过才有这一份，没拿走过就不占资源。
     */
    private var detachedMaterial: UnlitMaterial? = null

    /** 这套实体是否还在场景里（`false` 时所有写操作都是空操作）。 */
    var alive: Boolean = false
        private set

    /**
     * 摆到平板上的位置与朝向（每帧调用）。
     *
     * @param screenCenterM 屏幕中心（米，Stage 坐标）
     * @param normalM 屏幕正面法线（单位向量，指向玩家）
     * @param upM 屏幕上方（单位向量；与法线正交）
     */
    fun setPose(screenCenterM: Vec3, normalM: Vec3, upM: Vec3) {
        if (!alive) return
        val normal = if (normalM.lengthSquared() < MIN_AXIS_LENGTH_SQUARED) Vec3.FORWARD else normalM.normalized()
        // 右方向 = 上 × 法线（右手系：+X 右、+Y 上、+Z 朝向观察者）
        val rightRaw = Vec3.cross(upM, normal)
        val right = if (rightRaw.lengthSquared() < MIN_AXIS_LENGTH_SQUARED) {
            Vec3.cross(Vec3.UP, normal).normalized()
        } else {
            rightRaw.normalized()
        }
        val up = Vec3.cross(normal, right).normalized()
        runCatching {
            val transform = root.components[TransformComponent::class.java] ?: return
            transform.setPosition(screenCenterM.toVector3())
            transform.setQuaternion(
                quatFromBasis(right.toVector3(), up.toVector3(), normal.toVector3()),
            )
        }.onFailure { Log.w(TAG, "MUSICBOX: 全息位姿写入失败 -> ${it.message}") }
    }

    /**
     * 全息球的缩放（打开动画）。
     *
     * @param fraction 0 = 收起（不画），1 = 完整 20 cm
     */
    fun setOpenFraction(fraction: Float, diameterM: Float) {
        if (!alive) return
        val clamped = fraction.coerceIn(0f, 1f)
        val scale = HologramGeometry.scaleOf(clamped)
        val diameter = diameterM * scale
        runCatching {
            preview.enabled = clamped > 0.001f
            preview.components[TransformComponent::class.java]?.setScaleVector(
                Vector3(diameter * 0.5f, diameter * 0.5f, diameter * 0.5f),
            )
            // 光束跟着淡入淡出：用不透明度表达，避免"锥体突然出现"
            beam?.let { cone ->
                cone.enabled = clamped > BEAM_VISIBLE_FRACTION
                beamMaterial?.setOpacity(BEAM_OPACITY * clamped)
            }
        }.onFailure { Log.w(TAG, "MUSICBOX: 全息缩放写入失败 -> ${it.message}") }
    }

    /**
     * 绑定天体贴图（后台烘好后在主线程调用）。
     *
     * **不关旧贴图**，而是把旧的**交还**调用方：换一颗天体时系统可以把它放回缓存，
     * 下次切回来直接复用（`TextureResource.create` 在模拟器上是秒级重活，KB C50）。
     *
     * @return 上一张贴图（所有权转回调用方）；之前没有贴图时返回 `null`
     */
    internal fun bindTexture(next: BodyVisual): BodyVisual? {
        fun applyVisual(visual: BodyVisual) {
            visual.bind(preview, previewMaterial, sphereMesh)
            detached?.let { visual.bind(it, detachedMaterial ?: previewMaterial, sphereMesh) }
        }
        val previous = texture
        try {
            applyVisual(next)
        } catch (error: Exception) {
            runCatching { previous?.let(::applyVisual) }
            throw error
        }
        if (previous !== next) previous?.attachment?.detach()
        texture = next
        return previous
    }

    /**
     * 绑定文字牌贴图（`天体已拾取` / `唱片已拿取` / 需求提示）。
     *
     * **不关旧贴图**，而是交还调用方：三张固定文案由 `MusicBoxSystem` 缓存，
     * 切来切去不应该反复烘焙 / 关闭（与全息球贴图同一条纪律）。
     *
     * @return 上一张贴图（所有权转回调用方）；之前没有时返回 `null`
     */
    fun bindPlateTexture(next: TextureResource): TextureResource? {
        val material = plateMaterial ?: return null
        runCatching { material.setBaseColorTexture(next) }
            .onFailure { Log.w(TAG, "MUSICBOX: 文字牌贴图绑定失败 -> ${it.message}") }
        val previous = plateTexture
        plateTexture = next
        showPlate(true)
        return previous
    }

    /** 全息球是否已经绑过贴图（避免重复烘焙）。 */
    val hasTexture: Boolean get() = texture?.valid == true

    /** 显示 / 隐藏全息球（拿走之后球消失，只剩文字牌）。 */
    fun showPreview(visible: Boolean) {
        runCatching { preview.enabled = visible }
    }

    /** 文字牌是否显示中（调试读数用）。 */
    fun plateVisible(): Boolean = runCatching { plate?.enabled == true }.getOrDefault(false)

    /**
     * 文字牌相对球心的横向偏移（米，局部 +X = 屏幕右）。
     *
     * 「唱片已拿取 / 天体已拾取」居中；「需要先制作成天体唱片」是**球旁边的提示**，
     * 偏移到球右侧，避免盖住玩家正在看的全息影像。
     */
    fun setPlateOffsetM(rightM: Float) {
        if (!alive) return
        runCatching {
            plate?.components?.get(TransformComponent::class.java)?.setPosition(
                Vector3(rightM, 0f, HologramGeometry.SCREEN_TO_BODY_M),
            )
        }
    }

    /** 显示 / 隐藏文字牌。 */
    fun showPlate(visible: Boolean) {
        if (!alive) return
        runCatching { plate?.enabled = visible && plateTexture != null }
    }

    /** 整组显隐（平板被收起 / 离开视野时全关）。 */
    fun setVisible(visible: Boolean) {
        if (!alive) return
        // 只写根：被拿走的世界实体是独立物体，平板搬走时它必须留在原地
        runCatching { root.enabled = visible }
    }

    /**
     * 被拿走后：把世界实体摆到 [positionM]（球心）。
     *
     * 第一次调用会建出独立的世界实体（不在平板根下 —— 平板被搬走时它不能跟着走）。
     */
    fun placeDetached(positionM: Vec3, diameterM: Float = HologramGeometry.BODY_DIAMETER_M) {
        if (!alive) return
        val entity = detached ?: createDetached() ?: return
        runCatching {
            entity.enabled = true
            val transform = entity.components[TransformComponent::class.java] ?: return
            transform.setPosition(positionM.toVector3())
            val half = diameterM * 0.5f
            transform.setScaleVector(Vector3(half, half, half))
        }.onFailure { Log.w(TAG, "MUSICBOX: 世界实体摆位失败 -> ${it.message}") }
    }

    /** 放回平板：世界实体消失（放回后由全息球接手）。 */
    fun hideDetached() {
        runCatching { detached?.enabled = false }
    }

    /** 世界实体是否存在 / 是否可见（调试读数用）。 */
    fun detachedVisible(): Boolean = detached?.enabled == true

    private fun createDetached(): ModelEntity? = runCatching {
        // 脱开后是**实体**（§7.4「材质从全息半透明切实体」）：全息材质是加色半透明，
        // 摆在舱里会像一团发光的雾。用星球同一份不透明材质，并把当前贴图一并绑上
        // （贴图所有权仍在 rig，`dispose` 只关一次）。
        val material = MusicBoxAssets.createBodyMaterial() ?: previewMaterial
        texture?.let { bound -> runCatching { material.setBaseColorTexture(bound.color) } }
        if (material !== previewMaterial) detachedMaterial = material
        val entity = ModelEntity(mesh = texture?.mesh ?: sphereMesh, material = material).apply {
            setName("MusicBoxTakenBody")
        }
        content.addRoomEntity(entity)
        texture?.attachment?.bind(entity)
        entity.enabled = false
        detached = entity
        Log.i(TAG, "MUSICBOX: 全息脱离为世界实体")
        entity
    }.onFailure { Log.w(TAG, "MUSICBOX: 世界实体创建失败 -> ${it.message}") }.getOrNull()

    /** 释放全部实体与资源（幂等）。 */
    fun dispose() {
        if (!alive) return
        alive = false
        texture?.attachment?.detach()
        runCatching { detached?.destroy() }
        detached = null
        runCatching { detachedMaterial?.close() }
        detachedMaterial = null
        runCatching { preview.destroy() }
        runCatching { beam?.destroy() }
        runCatching { plate?.destroy() }
        runCatching { texture?.close() }
        // 文字牌贴图的所有权在 `MusicBoxSystem` 的缓存里（三种固定文案复用同一张自建贴图），
        // 本类只借用，不在这里关。
        runCatching { previewMaterial.close() }
        runCatching { plateMaterial?.close() }
        runCatching { beamMaterial?.close() }
        runCatching { root.destroy() }
        runCatching { sphereMesh.close() }
        runCatching { quadMesh.close() }
        Log.i(TAG, "MUSICBOX: 全息预览已释放")
    }

    /** 光束材质（存下来是为了做淡入淡出；`setOpenFraction` 会改它的不透明度）。 */
    private var beamMaterial: UnlitMaterial? = null

    companion object {

        private const val TAG = "SpaceTraveler"

        /** 光束锥底半径（米）：比球略大，视觉上"罩住"它。 */
        private const val BEAM_BASE_RADIUS_M = 0.12f

        /** 光束产品不透明度（乘在打开进度上）。 */
        private const val BEAM_OPACITY = 0.20f

        /** 打开到多少比例开始画锥体（再低只是一根几乎看不见的线）。 */
        private const val BEAM_VISIBLE_FRACTION = 0.02f

        /** 文字牌尺寸（米）：宽度约屏幕的 1/3，高度按 4:1 比例。 */
        private const val PLATE_WIDTH_M = 0.26f
        private const val PLATE_HEIGHT_M = 0.065f

        /** 文字牌位图尺寸（像素）：模拟器上 512×128 的贴图创建约 0.1 s。 */
        private const val PLATE_TEXTURE_WIDTH = 512
        private const val PLATE_TEXTURE_HEIGHT = 128

        /** 判"轴向量退化"的阈值（模长平方）。 */
        private const val MIN_AXIS_LENGTH_SQUARED = 1e-8f

        /** 文字牌文案（需求原文）。 */
        const val TAKEN_PLATE_TEXT: String = "天体已拾取"

        /** 天体已在唱片机上：全息位置改成立体文本（2026-12-11 需求）。 */
        const val RECORD_TAKEN_PLATE_TEXT: String = "唱片已拿取"

        /** 还没做成唱片就想拿走：球旁边的提示（2026-12-11 需求）。 */
        const val NEED_RECORD_PLATE_TEXT: String = "需要先制作成天体唱片"

        /**
         * 建整套全息装置并挂进场景。
         *
         * 网格由本类自建自关（球 / 四边形都只服务这一套装置），
         * 调用方不需要管网格的生命周期。
         *
         * @param content 场景容器
         * @return `null` = 网格 / 材质建不出来（全息不显示，但列表与唱片照常工作）
         */
        fun attach(content: SpatialViewContent): MusicBoxHologramRig? = runCatching {
            val root = Entity().apply { setName("MusicBoxHologramRoot") }
            content.addRoomEntity(root)
            root.enabled = false

            val sphereMesh = MusicBoxAssets.unitSphereMesh(64, 32, "MusicBoxHologramSphere") ?: return null
            val quadMesh = MusicBoxAssets.unitQuadMesh("MusicBoxHologramPlateMesh") ?: return null

            val bodyMaterial = MusicBoxAssets.createHologramMaterial() ?: return null
            val preview = ModelEntity(mesh = sphereMesh, material = bodyMaterial).apply {
                setName("MusicBoxHologramBody")
                enabled = false
            }
            val half = HologramGeometry.BODY_RADIUS_M
            preview.components[TransformComponent::class.java]?.let { transform ->
                transform.setPosition(Vector3(0f, 0f, HologramGeometry.SCREEN_TO_BODY_M))
                transform.setScaleVector(Vector3(half, half, half))
            }
            root.addChild(preview)

            // 光束：单位锥的锥尖在 +Y、锥底在 y=0。
            // 把 +Y 转到 −Z 后，锥尖落到局部原点（屏幕），锥底落到 z = 距离处。
            val beamMaterial = MusicBoxAssets.createBeamMaterial()
            val beam = beamMaterial?.let { material ->
                MusicBoxAssets.unitConeMesh(24, "MusicBoxHologramBeam")?.let { mesh ->
                    ModelEntity(mesh = mesh, material = material).apply {
                        setName("MusicBoxHologramBeam")
                        enabled = false
                        components[TransformComponent::class.java]?.let { transform ->
                            transform.setPosition(
                                Vector3(0f, 0f, HologramGeometry.SCREEN_TO_BODY_M),
                            )
                            transform.setQuaternion(
                                quatFromTo(Vector3(0f, 1f, 0f), Vector3(0f, 0f, -1f)),
                            )
                            transform.setScaleVector(
                                Vector3(
                                    BEAM_BASE_RADIUS_M,
                                    HologramGeometry.SCREEN_TO_BODY_M,
                                    BEAM_BASE_RADIUS_M,
                                ),
                            )
                        }
                    }.also { root.addChild(it) }
                }
            }

            // 文字牌：材质先建好，贴图由调用方在后台烘好后 bindPlateTexture 交进来。
            val plateMaterial = MusicBoxAssets.createPlateMaterial()
            val plate = plateMaterial?.let { material ->
                ModelEntity(mesh = quadMesh, material = material).apply {
                    setName("MusicBoxHologramPlate")
                    enabled = false
                    components[TransformComponent::class.java]?.let { transform ->
                        transform.setPosition(
                            Vector3(0f, 0f, HologramGeometry.SCREEN_TO_BODY_M),
                        )
                        transform.setScaleVector(Vector3(PLATE_WIDTH_M, PLATE_HEIGHT_M, 1f))
                    }
                }.also { root.addChild(it) }
            }

            MusicBoxHologramRig(
                content = content,
                root = root,
                sphereMesh = sphereMesh,
                quadMesh = quadMesh,
                preview = preview,
                beam = beam,
                plate = plate,
                previewMaterial = bodyMaterial,
                plateMaterial = plateMaterial,
            ).also {
                it.beamMaterial = beamMaterial
                it.alive = true
                Log.i(
                    TAG,
                    "MUSICBOX: 全息装置已建（球 Ø${"%.0f".format(HologramGeometry.BODY_DIAMETER_M * 100f)}cm " +
                        "距屏 ${"%.0f".format(HologramGeometry.SCREEN_TO_BODY_M * 100f)}cm，光束=${beam != null}）",
                )
            }
        }.onFailure { Log.w(TAG, "MUSICBOX: 全息装置创建失败 -> ${it.message}") }.getOrNull()

        /**
         * 把一段文字烘成 ARGB 位图（后台线程调用）。
         *
         * @return 宽 × 高的像素数组；画不出来返回 `null`
         */
        fun rasterizePlateText(text: String): IntArray? = runCatching {
            val bitmap = Bitmap.createBitmap(
                PLATE_TEXTURE_WIDTH,
                PLATE_TEXTURE_HEIGHT,
                Bitmap.Config.ARGB_8888,
            )
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.TRANSPARENT)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(255, 228, 168)
                textSize = PLATE_TEXTURE_HEIGHT * 0.52f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                setShadowLayer(6f, 0f, 0f, Color.argb(200, 255, 200, 110))
            }
            // 长文案（「需要先制作成天体唱片」9 个字）按可用宽度自动缩字号，
            // 否则 512 px 宽的牌会把两端裁掉。
            val available = PLATE_TEXTURE_WIDTH * 0.94f
            val measured = paint.measureText(text)
            if (measured > available && measured > 0f) {
                paint.textSize = paint.textSize * available / measured
            }
            val baseline = PLATE_TEXTURE_HEIGHT * 0.5f - (paint.ascent() + paint.descent()) * 0.5f
            canvas.drawText(text, PLATE_TEXTURE_WIDTH * 0.5f, baseline, paint)
            val pixels = IntArray(PLATE_TEXTURE_WIDTH * PLATE_TEXTURE_HEIGHT)
            bitmap.getPixels(pixels, 0, PLATE_TEXTURE_WIDTH, 0, 0, PLATE_TEXTURE_WIDTH, PLATE_TEXTURE_HEIGHT)
            bitmap.recycle()
            pixels
        }.onFailure { Log.w(TAG, "MUSICBOX: 文字牌光栅化失败 -> ${it.message}") }.getOrNull()

        /** 文字牌位图规格（供调用方建贴图）。 */
        val PLATE_SIZE: Pair<Int, Int> get() = PLATE_TEXTURE_WIDTH to PLATE_TEXTURE_HEIGHT
    }
}
