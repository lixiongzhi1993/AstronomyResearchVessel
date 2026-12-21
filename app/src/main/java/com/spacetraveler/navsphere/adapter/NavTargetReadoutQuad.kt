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
import com.spacetraveler.navsphere.NavSphereSpec
import com.spacetraveler.navsphere.NavTargetReadout
import com.spacetraveler.platform.quatFromBasis
import com.spacetraveler.cockpit.CockpitLayout
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.atan
import com.spacetraveler.math.FlightQuat

/**
 * 准星右侧的**锁定读数面片**（两行字：目标简名 / 剩余距离）。
 *
 * ## 摆在哪、跟着谁动
 *
 * 一个空根实体（`NavSphereTargetReadoutRoot`）与准星**完全同源**：位置 = 球心、
 * 姿态 = `Δ`、缩放 = 球半径；读数面片是它的子实体，局部变换**只在建层时算一次**：
 *
 * | 量 | 值 | 为什么 |
 * | --- | --- | --- |
 * | 局部位置 | 极角 5.2°、方位 90°（正右方）的单位球点 | 面片中心 = 左边缘 2.0° + 半个角宽 3.2° |
 * | 局部朝向 | `+X` 沿极角增大的切向、`+Y` = 船体上方向、`+Z` 指向球心 | 字正着、面正对眼睛，且**不随半径变化** |
 * | 局部缩放 | `(角宽弦长, 角高弦长, 1)` | 顶点建在单位球上 ⇒ 父级乘半径后角宽守恒（同 `NavSphereSpec.unitSphereWidth`） |
 *
 * 父级每帧只写一次刚体变换（与准星共用同一组数），子面片的局部量是常量 ——
 * 所以转向 / 改半径时不需要重建任何东西。
 *
 * ## 为什么必须异步建贴图
 *
 * `TextureResource.create` 在模拟器上单次 0.8–0.9 s（KB C50），同步做会卡住主线程。
 * 这里沿用 HUD 的三段式：**主线程判定内容变了 → 后台光栅化 + 建贴图 → 下一帧主线程换绑**。
 * 同一时刻只允许一个任务在飞（[uploadBusy]），重传间隔见
 * [NavSphereSpec.TARGET_READOUT_REUPLOAD_NANOS]。
 *
 * ## 什么时候显示（需求：只在锁定后显示）
 *
 * `visible` 由 [com.spacetraveler.navsphere.navSphereLayerVisibility] 给（它已经算进
 * `hud hide` 与"没有锁定 ⇒ 没有读数"）。本类再加一道**贴图闸**：
 * 当前读数与已绑定的贴图**名字不一致**时不显示 —— 否则换目标的那一帧会先用旧名字顶上
 * （"锁的是地球，显示的是 LK-3"这种最具误导性的错误）。距离行允许落后一两帧：
 * 名字没变时继续显示旧距离，不会闪。
 */
class NavTargetReadoutQuad private constructor(
    /** 与准星同源的根实体（位置 / 姿态 / 缩放由 [place] 每帧写）。 */
    private val root: Entity,
    /** 面片材质（加法混合、不测深度：与导航球线条同一套穿帮取舍）。 */
    private val material: UnlitMaterial,
    private val rasterizer: NavTargetReadoutRasterizer,
    /** 后台执行器（由组合根提供，与 HUD 贴图共用一条线程，见组合根）。 */
    private val executor: Executor,
) {

    /** 后台建好、等主线程换绑的贴图；`null` = 没有在飞的任务。 */
    private class PendingUpload(val texture: TextureResource?, val content: NavTargetReadout)

    private val pending = AtomicReference<PendingUpload?>(null)

    /** 是否有后台任务在跑；`true` 时本帧不再提交（避免队列堆积）。 */
    private val uploadBusy = AtomicBoolean(false)

    /** 上一次**提交**给后台的内容；`null` = 还没有提交过（或上次失败已作废）。 */
    private var submittedContent: NavTargetReadout? = null

    /** 已绑定贴图对应的**名字**；`null` = 还没有任何贴图。 */
    private var boundName: String? = null
    private val closed = AtomicBoolean(false)

    /** 当前绑在材质上的贴图；换绑成功后关掉旧图。 */
    private var texture: TextureResource? = null

    /** 上一次提交的时刻（`System.nanoTime()` 口径）：节流用。 */
    private var lastSubmitNanos: Long = 0L

    /** 是否已经打过"贴图已就绪"日志（只是取证用，打一次即可）。 */
    private var loggedFirstBind = false

    /** 是否已经打过建贴图失败的日志（失败可能持续发生，不能每帧刷）。 */
    private var loggedFailure = false

    /** 可见性幂等写入（与准星 / 光点同一个实现）。 */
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
     * 更新读数与可见性（每帧调用，内部按"内容变没变"决定要不要重传贴图）。
     *
     * @param readout 本帧的锁定读数；`null` = 没有锁定 ⇒ 整块隐藏
     * @param visible 叠加层总开关（`hud hide` / 整层不画时为 `false`）
     */
    fun update(readout: NavTargetReadout?, visible: Boolean) {
        if (visible && readout != null && readout != submittedContent) {
            submitIfDue(readout)
        }
        // 名字对不上就先不显示：宁可空一帧，也不要把上一个目标的名字挂在当前锁定上
        val show = visible && readout != null && readout.name == boundName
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
                Log.w(TAG_NAV_READOUT, "NAV: 锁定读数贴图创建失败（读数暂不显示，后续静默重试）")
            }
            return
        }
        loggedFailure = false
        val previous = texture
        texture = created
        material.setBaseColorTexture(created)
        previous?.let { runCatching { it.close() } }
        boundName = done.content.name
        if (!loggedFirstBind) {
            loggedFirstBind = true
            Log.i(
                TAG_NAV_READOUT,
                "NAV: 锁定读数贴图已就绪 ${NavSphereSpec.TARGET_READOUT_TEXTURE_WIDTH_PX}x" +
                    "${NavSphereSpec.TARGET_READOUT_TEXTURE_HEIGHT_PX} · 首帧内容=" +
                    "\"${done.content.name}\" / \"${done.content.distanceText}\"",
            )
        }
    }

    /**
     * 释放材质与贴图（**幂等**）。
     *
     * 面片网格是组合根传进来的**共享**单位四边形（HUD 也在用），本类不关它。
     */
    fun close() {
        closed.set(true)
        // 还在飞的那张也算"本类持有"：它建好之后没有人会再来换绑，只能在这里关
        pending.getAndSet(null)?.texture?.let { runCatching { it.close() } }
        texture?.let { runCatching { it.close() } }
        texture = null
        boundName = null
        runCatching { material.close() }
    }

    /**
     * 按节流间隔提交一次后台贴图任务。
     *
     * @param content 要画的两行内容
     */
    private fun submitIfDue(content: NavTargetReadout) {
        val now = System.nanoTime()
        if (submittedContent?.name == content.name && lastSubmitNanos != 0L && now - lastSubmitNanos < NavSphereSpec.TARGET_READOUT_REUPLOAD_NANOS) {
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
                        Log.w(TAG_NAV_READOUT, "NAV: 锁定读数光栅化 / 建贴图失败 -> ${error.message}")
                        null
                    } finally {
                        bitmap?.let { if (!it.isRecycled) it.recycle() }
                    }
                val upload = PendingUpload(created, content)
                pending.set(upload)
                if (closed.get() && pending.compareAndSet(upload, null)) created?.let { runCatching { it.close() } }
            }
        try {
            executor.execute(task)
        } catch (error: Throwable) {
            // 执行器已停（场景收尾时 `hudTextureExecutor.shutdownNow()` 先于本层收工）：
            // 放开闸门并作废这次提交，避免之后每一次读数变化都抛一次
            uploadBusy.set(false)
            submittedContent = null
            Log.w(TAG_NAV_READOUT, "NAV: 锁定读数后台任务提交失败 -> ${error.javaClass.simpleName}")
        }
    }

    companion object {

        /**
         * 建"锁定读数"这一层（幂等由调用方保证：整个 rig 只建一次）。
         *
         * @param content 场景内容容器（与准星同一个根：它属于导航球，不属于任何一扇窗）
         * @param executor 后台执行器（组合根提供；与 HUD 贴图共用一条线程）
         * @param quadMesh **共享**的单位四边形网格（组合根提供，HUD 面板用的同一份；
         *   再建一份要多付一次 `createWithMeshModel` ≈ 0.5 s）
         * @param typeface 字体（组合根传入 HUD 已选好的那个，避免缺中文字形画成方框）
         * @return 句柄；实体建不出来时返回 `null`（读数不显示，准星与其余球面线条照旧）
         */
        fun attach(
            content: SpatialViewContent,
            executor: Executor,
            quadMesh: MeshResource,
            typeface: Typeface,
            trayParent: Entity? = null,
        ): NavTargetReadoutQuad? =
            runCatching {
                    val material =
                        UnlitMaterial.create(BlendingMode.ADD).apply {
                            setBaseColor(Color4.WHITE)
                            setCullingMode(MaterialCullingMode.NONE)
                            setDepthWrite(false)
                            // 与导航球线条同一条取舍（BUG-0047）：测深度会让球面在窗面之后时
                            // 被窗面挡掉，可见性被迫分裂成房间侧 / 窗外侧两条渲染路径。
                            setDepthTest(false)
                            setApplyToneMapping(false)
                            setOpacity(1f)
                        }
                    val quad =
                        ModelEntity(mesh = quadMesh, material = material).apply {
                            setName(ENTITY_NAME)
                            components[TransformComponent::class.java]?.let { transform ->
                                if (trayParent == null) {
                                    val (position, rotation) = localPose()
                                    transform.setPosition(position)
                                    transform.setQuaternion(rotation)
                                    transform.setScaleVector(localScale())
                                } else {
                                    transform.setScaleVector(Vector3(
                                        CockpitLayout.TARGET_LABEL_WIDTH_M, CockpitLayout.TARGET_LABEL_HEIGHT_M, 1f,
                                    ))
                                }
                            }
                        }
                    val root =
                        Entity().apply {
                            setName("NavSphereTargetReadoutRoot")
                            addChild(quad)
                        }
                    if (trayParent == null) content.addRoomEntity(root) else trayParent.addChild(root)
                    // 与准星同一套首帧策略：先隐藏，等第一帧 render 按真实状态点亮，
                    // 否则会在球心处闪一块白面片
                    root.setSubtreeModelVisible(false)
                    NavTargetReadoutQuad(
                        root = root,
                        material = material,
                        rasterizer = NavTargetReadoutRasterizer(typeface, centered = trayParent != null),
                        executor = executor,
                    )
                }
                .onFailure { error ->
                    Log.w(
                        TAG_NAV_READOUT,
                        "NAV: 锁定读数层建立失败（读数不显示，其余照旧）-> " +
                            "${error.javaClass.simpleName}: ${error.message}",
                    )
                }
                .getOrNull()

        /**
         * 面片在**单位球、船体坐标**里的局部位置与朝向（常量，建层时算一次）。
         *
         * 位置：方位 90°（右手边）上、极角 = 左边缘 + 半个面片角宽。面片是平的，
         * 所以"左边缘在 2.0°"要靠把**中心**推到 5.2° 实现。
         *
         * 朝向：`+Z` = 指向球心（面正对眼睛）；`+Y` = 船体上（字不歪）；
         * `+X` = 极角增大的切向（字从左往右排）。三者构成右手基，用
         * [quatFromBasis] 一次算出（`quatFromTo` 只锁一个轴，会让字带滚转）。
         *
         * @return 局部位置（单位球）+ 局部姿态
         */
        private fun localPose(): Pair<Vector3, Quat> {
            val halfWidthRad = atan(NavSphereSpec.unitSphereWidth(NavSphereSpec.TARGET_READOUT_WIDTH_DEGREES) * 0.5f)
            val centerPolarRad =
                Math.toRadians(NavSphereSpec.TARGET_READOUT_LEFT_POLAR_DEGREES.toDouble()).toFloat() + halfWidthRad
            val sinPolar = kotlin.math.sin(centerPolarRad)
            val cosPolar = kotlin.math.cos(centerPolarRad)
            // 船体坐标：前 = −Z、右 = +X、上 = +Y（与 FlightQuat 的约定一致）
            val position = Vector3(sinPolar, 0f, -cosPolar)
            val xAxis = Vector3(cosPolar, 0f, sinPolar)
            val yAxis = Vector3(0f, 1f, 0f)
            val zAxis = Vector3(-sinPolar, 0f, cosPolar)
            return position to quatFromBasis(xAxis, yAxis, zAxis)
        }

        /**
         * 面片在单位球坐标里的缩放：`(角宽弦长, 角高弦长, 1)`。
         *
         * 与 `NavSphereSpec.unitSphereWidth` 同一个换算（网格建在单位球、父级乘半径），
         * 所以读数在 0.5–6 m 的任意球半径下张角都不变。
         */
        private fun localScale(): Vector3 =
            Vector3(
                NavSphereSpec.unitSphereWidth(NavSphereSpec.TARGET_READOUT_WIDTH_DEGREES),
                NavSphereSpec.unitSphereWidth(NavSphereSpec.TARGET_READOUT_HEIGHT_DEGREES),
                1f,
            )

        /** 面片实体名（`nav status` / 截图取证时按名字找）。 */
        internal const val ENTITY_NAME = "NavSphereTargetReadout"
    }
}

/** 日志标签：与其余模块共用，方便一次筛出整条链路。 */
private const val TAG_NAV_READOUT = "SpaceTraveler"
