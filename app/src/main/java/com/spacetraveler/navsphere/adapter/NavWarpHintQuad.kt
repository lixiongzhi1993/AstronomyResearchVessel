package com.spacetraveler.navsphere.adapter

import com.spacetraveler.platform.addRoomEntity
import android.graphics.Typeface
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.navsphere.NavSphereSpec
import com.spacetraveler.navsphere.NavWarpHint
import com.spacetraveler.platform.quatFromBasis
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.cos
import kotlin.math.sin

/**
 * 准星**下方**的跃迁提示面片（单行字：`跃迁准备` / `跃迁升级 x 秒`）。
 *
 * ## 摆在哪、跟着谁动
 *
 * 与锁定读数（[NavTargetReadoutQuad]）完全同构：一个空根实体
 * （`NavSphereWarpHintRoot`）与准星**同源** —— 位置 = 球心、姿态 = `Δ`、缩放 = 球半径；
 * 面片是它的子实体，局部变换**只在建层时算一次**：
 *
 * | 量 | 值 | 为什么 |
 * | --- | --- | --- |
 * | 局部位置 | 极角 3.3°（= 上边缘 2.6° + 半高 0.7°）、方位正下方 | 上边缘落在圆弧外 1.0° 的留白里 |
 * | 局部朝向 | `+X` = 船体右、`+Y` = 船体上方向、`+Z` 指向球心 | 字正着、面正对眼睛，且**不随半径变化** |
 * | 局部缩放 | `(角宽弦长, 角高弦长, 1)` | 顶点建在单位球上 ⇒ 父级乘半径后角张角守恒 |
 *
 * 方向推导：球面单位方向 `d = (0, −sinθ, −cosθ)`（θ = 极角）；
 * 面上"上"取 `+Y` 在切平面里的投影 `(0, cosθ, −sinθ)`，
 * `+Z = −d = (0, sinθ, cosθ)`，`+X = cross(+Y, +Z) = (1, 0, 0)`。
 * 三者构成右手基，用 [quatFromBasis] 一次算出。
 *
 * ## 为什么必须异步建贴图
 *
 * `TextureResource.create` 在模拟器上单次 0.8–0.9 s（KB C50），同步做会卡住主线程。
 * 沿用 HUD / 锁定读数的三段式：**主线程判定内容变了 → 后台光栅化 + 建贴图 →
 * 下一帧主线程换绑**。同一时刻只允许一个任务在飞（[uploadBusy]）。
 *
 * ## 内容闸
 *
 * `visible` 由 [com.spacetraveler.navsphere.navSphereLayerVisibility] 给（已算进
 * `hud hide` 与"这一帧有没有提示"）。本类再加一道**内容闸**：当前内容与已绑定的字
 * 不一致时不显示 —— 否则切态的那一帧会先用旧字顶上（"已开始充能却还写着跃迁准备"）。
 */
class NavWarpHintQuad private constructor(
    /** 与准星同源的根实体（位置 / 姿态 / 缩放由 [place] 每帧写）。 */
    private val root: Entity,
    /** 面片材质（加法混合、不测深度：与导航球线条同一套穿帮取舍）。 */
    private val material: UnlitMaterial,
    private val rasterizer: NavWarpHintRasterizer,
    /** 后台执行器（由组合根提供，与 HUD 贴图共用一条线程）。 */
    private val executor: Executor,
) {

    /** 后台建好、等主线程换绑的贴图；`null` = 没有在飞的任务。 */
    private class PendingUpload(val texture: TextureResource?, val content: NavWarpHint)

    private val pending = AtomicReference<PendingUpload?>(null)

    /** 是否有后台任务在跑；`true` 时本帧不再提交（避免队列堆积）。 */
    private val uploadBusy = AtomicBoolean(false)

    /** 上一次**提交**给后台的内容；`null` = 还没有提交过（或上次失败已作废）。 */
    private var submittedContent: NavWarpHint? = null

    /** 已绑定贴图对应的字；`null` = 还没有任何贴图。 */
    private var boundText: String? = null

    /** 当前绑在材质上的贴图；换绑成功后关掉旧图。 */
    private var texture: TextureResource? = null

    /** 上一次提交的时刻（`System.nanoTime()` 口径）：节流用。 */
    private var lastSubmitNanos: Long = 0L

    /** 是否已经打过建贴图失败的日志（失败可能持续发生，不能每帧刷）。 */
    private var loggedFailure = false

    /** 可见性幂等写入（与准星 / 读数同一个实现）。 */
    private val gate = VisibilityGate()

    /**
     * 写一帧的刚体变换（与准星共用同一组数：球心 / `Δ` / 半径）。
     *
     * @param centerM 球心（Stage 米）
     * @param modelAttitude 模型姿态 `Δ`
     * @param radiusM 球半径（米）
     */
    fun place(centerM: Vector3, modelAttitude: Quat, radiusM: Float) {
        root.components[TransformComponent::class.java]?.let { transform ->
            transform.setPosition(centerM)
            transform.setQuaternion(modelAttitude)
            transform.setScaleVector(Vector3(radiusM, radiusM, radiusM))
        }
    }

    /**
     * 更新内容与可见性（每帧调用，内部按"内容变没变"决定要不要重传贴图）。
     *
     * @param hint 本帧的提示；`null` = 这一帧不显示
     * @param visible 叠加层总开关（`hud hide` / 整层不画时为 `false`）
     */
    fun update(hint: NavWarpHint?, visible: Boolean) {
        if (visible && hint != null && hint != submittedContent) {
            submitIfDue(hint)
        }
        // 字对不上就先不显示：宁可空一帧，也不要把上一态的字挂在当前状态上
        val show = visible && hint != null && hint.text == boundText
        gate.apply(root, show)
    }

    /**
     * 把后台建好的贴图换绑到材质上（**主线程**，每帧一次）。
     *
     * 失败时清掉 [submittedContent]，让下一次重试（否则这块字会永远停在失败那一刻）。
     */
    fun pump() {
        val done = pending.getAndSet(null) ?: return
        uploadBusy.set(false)
        val created = done.texture
        if (created == null) {
            submittedContent = null
            if (!loggedFailure) {
                loggedFailure = true
                Log.w(TAG_NAV_HINT, "NAV: 跃迁提示贴图创建失败（提示暂不显示，后续静默重试）")
            }
            return
        }
        loggedFailure = false
        val previous = texture
        texture = created
        material.setBaseColorTexture(created)
        previous?.let { runCatching { it.close() } }
        boundText = done.content.text
    }

    /**
     * 释放材质与贴图（**幂等**）。
     *
     * 面片网格是组合根传进来的**共享**单位四边形（HUD / 锁定读数也在用），本类不关它。
     */
    fun close() {
        pending.getAndSet(null)?.texture?.let { runCatching { it.close() } }
        texture?.let { runCatching { it.close() } }
        texture = null
        boundText = null
        runCatching { material.close() }
    }

    /** 按节流间隔提交一次后台贴图任务。 */
    private fun submitIfDue(content: NavWarpHint) {
        val now = System.nanoTime()
        if (lastSubmitNanos != 0L && now - lastSubmitNanos < NavSphereSpec.WARP_HINT_REUPLOAD_NANOS) {
            return
        }
        if (!uploadBusy.compareAndSet(false, true)) return
        lastSubmitNanos = now
        submittedContent = content
        val task =
            Runnable {
                var bitmap: android.graphics.Bitmap? = null
                val created =
                    try {
                        bitmap = rasterizer.render(content)
                        TextureResource.create(bitmap)
                    } catch (error: Throwable) {
                        Log.w(TAG_NAV_HINT, "NAV: 跃迁提示光栅化 / 建贴图失败 -> ${error.message}")
                        null
                    } finally {
                        bitmap?.let { if (!it.isRecycled) it.recycle() }
                    }
                pending.set(PendingUpload(created, content))
            }
        try {
            executor.execute(task)
        } catch (error: Throwable) {
            // 执行器已停（场景收尾时 `hudTextureExecutor.shutdownNow()` 先于本层收工）
            uploadBusy.set(false)
            submittedContent = null
            Log.w(TAG_NAV_HINT, "NAV: 跃迁提示后台任务提交失败 -> ${error.javaClass.simpleName}")
        }
    }

    companion object {

        /**
         * 建"跃迁提示"这一层（幂等由调用方保证：整个 rig 只建一次）。
         *
         * @param content 场景内容容器（与准星同一个根）
         * @param executor 后台执行器（组合根提供；与 HUD 贴图共用一条线程）
         * @param quadMesh **共享**的单位四边形网格（组合根提供，HUD / 锁定读数用的同一份）
         * @param typeface 字体（组合根传入 HUD 已选好的那个）
         * @return 句柄；实体建不出来时返回 `null`（提示不显示，其余照旧）
         */
        fun attach(
            content: SpatialViewContent,
            executor: Executor,
            quadMesh: MeshResource,
            typeface: Typeface,
        ): NavWarpHintQuad? =
            runCatching {
                    val material =
                        UnlitMaterial.create(BlendingMode.ADD).apply {
                            setBaseColor(Color4.WHITE)
                            setCullingMode(MaterialCullingMode.NONE)
                            setDepthWrite(false)
                            // 与导航球线条同一条取舍（BUG-0047）
                            setDepthTest(false)
                            setApplyToneMapping(false)
                            setOpacity(1f)
                        }
                    val quad =
                        ModelEntity(mesh = quadMesh, material = material).apply {
                            setName(ENTITY_NAME)
                            val (position, rotation) = localPose()
                            components[TransformComponent::class.java]?.let { transform ->
                                transform.setPosition(position)
                                transform.setQuaternion(rotation)
                                transform.setScaleVector(localScale())
                            }
                        }
                    val root =
                        Entity().apply {
                            setName("NavSphereWarpHintRoot")
                            addChild(quad)
                        }
                    content.addRoomEntity(root)
                    // 与准星同一套首帧策略：先隐藏，等第一帧 render 按真实状态点亮
                    root.setSubtreeModelVisible(false)
                    NavWarpHintQuad(
                        root = root,
                        material = material,
                        rasterizer = NavWarpHintRasterizer(typeface),
                        executor = executor,
                    )
                }
                .onFailure { error ->
                    Log.w(
                        TAG_NAV_HINT,
                        "NAV: 跃迁提示层建立失败（提示不显示，其余照旧）-> " +
                            "${error.javaClass.simpleName}: ${error.message}",
                    )
                }
                .getOrNull()

        /**
         * 面片在**单位球、船体坐标**里的局部位置与朝向（常量，建层时算一次）。
         *
         * 位置：正下方（方位 −90°）上、极角 = 上边缘 + 半个角高。
         * 面片是平的，所以"上边缘在 2.6°"要靠把**中心**推到 3.3° 实现。
         */
        private fun localPose(): Pair<Vector3, Quat> {
            val centerPolarRad =
                Math.toRadians(
                    (
                        NavSphereSpec.WARP_HINT_TOP_POLAR_DEGREES +
                            NavSphereSpec.WARP_HINT_HEIGHT_DEGREES * 0.5f
                    ).toDouble(),
                ).toFloat()
            val sinPolar = sin(centerPolarRad)
            val cosPolar = cos(centerPolarRad)
            // 船体坐标：前 = −Z、右 = +X、上 = +Y（与 FlightQuat 的约定一致）
            val position = Vector3(0f, -sinPolar, -cosPolar)
            val xAxis = Vector3(1f, 0f, 0f)
            val yAxis = Vector3(0f, cosPolar, -sinPolar)
            val zAxis = Vector3(0f, sinPolar, cosPolar)
            return position to quatFromBasis(xAxis, yAxis, zAxis)
        }

        /** 面片在单位球坐标里的缩放：`(角宽弦长, 角高弦长, 1)`。 */
        private fun localScale(): Vector3 =
            Vector3(
                NavSphereSpec.unitSphereWidth(NavSphereSpec.WARP_HINT_WIDTH_DEGREES),
                NavSphereSpec.unitSphereWidth(NavSphereSpec.WARP_HINT_HEIGHT_DEGREES),
                1f,
            )

        /** 面片实体名（`nav status` / 截图取证时按名字找）。 */
        internal const val ENTITY_NAME = "NavSphereWarpHint"
    }
}

/** 日志标签：与其余模块共用，方便一次筛出整条链路。 */
private const val TAG_NAV_HINT = "SpaceTraveler"
