package com.spacetraveler.telescope.adapter

import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.telescope.TelescopeEyepiecePlane
import com.spacetraveler.telescope.TelescopeEyepieceView
import com.spacetraveler.telescope.TelescopeFrame
import com.spacetraveler.telescope.TelescopeImageStyle
import com.spacetraveler.telescope.TelescopeSkySpot
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import java.util.Locale

/**
 * 望远镜的**像面盘**：一块"望远镜里看到的画面"，挂在目镜锚点上方。
 *
 * ## 为什么是几何而不是贴图
 *
 * `TextureResource.create` 实测 800–919 ms 且没有原地更新入口（方案 §9）；
 * 而 30° 档的星点数量是几十到几百个 —— 用四边形画，重建成本按
 * `replaceWithMeshModel` 的 11.5 ms/1000 顶点线性摊，静止时又完全不重建
 * （[TelescopeFrame.signature] 相同就零写入）。这与星点层
 * （`universe/StarPointMesh`）的选择一致。
 *
 * ## 几何（装配根坐标，米）
 *
 * ```
 * TelescopeEyepieceAnchor（眼杯顶，镜筒下 local=(0, 0.147, 0.652)）
 * └── TelescopeImageRoot   local=(0, −0.004, 0)，rotation = RotX(−90°)：像面法线 +Y 朝眼睛
 *     ├── 暗底圆盘    z = −0.002（最远，不透明黑；半径贴住孔壁）
 *     ├── 铺满圆盘    z = −0.001（天体铺满视场时显示）
 *     └── 星点网格    z = 0
 * ```
 *
 * **目镜里没有准星**（2026-12-02 用户口径："准心是在支架显示屏上，不是目镜"）：
 * 这一块只画"望远镜看到的画面"，十字准星 / 名字条 / 刻度全部在支架屏
 * （`TelescopePanelRig`）上。真实目镜视场里也不该有叠加图形。
 *
 * 像面盘放在**目镜孔内**：v5 资产把眼杯口挖通了（内径 0.018 m、孔深 60 mm），
 * 如果盘还放在眼杯顶上（v4 的位置），玩家从侧面会看到一张悬空的圆片。
 * 现在盘心在眼杯顶下方 30 mm，边缘比孔壁小 0.1 mm，孔内是真的"看到一个像"。
 * 平面坐标 `(x, y)` 是**像面归一化坐标**（圆盘半径 = 1），与 [TelescopeSkySpot] 同口径；
 * 适配层只乘一次 [DISK_RADIUS_M]。
 *
 * ## 尺寸为什么改成目镜内径
 *
 * v4 的盘径 0.060 m 是按"眼睛距像面 0.12 m、视张角 28°"给的，盘在眼杯**上方**。
 * v5 把盘收进孔径为 0.018 m 的孔里：盘径必须 ≤ 0.018 m，否则会从孔壁穿出去。
 * 视张角靠"眼睛凑近"补回来（眼距 0.03–0.08 m 时约 26°–63°），这也符合真实目镜的用法。
 *
 * ## 为什么只放进 4 mm（不是 30 mm）
 *
 * 孔是 106 mm 深、内径 36 mm 的直筒，像面越深、接收角越小：30 mm 处只有 `atan(18/30) ≈ 31°`。
 * 玩家站在望远镜前低头看目镜时，视轴与孔轴的夹角约 60–70°（眼高 1.6 m、眼杯 1.38 m、
 * 水平距 0.5 m），30 mm 深度下孔里必然是黑的 —— 用户截图 1 就是这种形态。
 * 4 mm 处接收角 `atan(18/4) ≈ 77°`，盘边仍落在孔壁（18.5 mm）以内。
 *
 * ## 平台设置的三件事
 *
 * 1. `setCullingMode(NONE)`：四边形朝向眼睛，从侧面看也不消失（与天空层同口径）；
 * 2. 星点 `BlendingMode.ADD` + `setDepthWrite(false)`：星点是光源，叠亮不遮暗；
 * 3. `setApplyToneMapping(false)`：顶点色已经是显示编码（`StarColor` 的输出），
 *    再过一次色调映射会把星点压灰。
 *
 * @param root 像面根（已挂在目镜锚点下、已写朝向）
 * @param starEntity 星点 / 天体圆盘实体（加法混合）
 * @param fullFrameEntity 天体铺满时的整盘实体（`null` = 建失败，退化成本帧只有星点）
 * @param fullFrameMaterial 整盘材质（只改基色）
 * @param backdropMaterial 暗底圆盘材质（接近显隐要改透明度）
 * @param starMaterial 星点材质（接近显隐要改透明度）
 * @param paintEntities 真正带 `ModelComponent` 的子实体；显隐必须落在它们身上
 */
@OptIn(ExperimentalSpatialApi::class)
class TelescopeImageRig private constructor(
    val root: Entity,
    private val starEntity: Entity,
    private val fullFrameEntity: Entity?,
    private val fullFrameMaterial: UnlitMaterial,
    private val backdropMaterial: UnlitMaterial,
    private val starMaterial: UnlitMaterial,
    private val paintEntities: List<Entity>,
) {

    /** 星点网格；第一次 [apply] 时创建，之后只做 `replaceWithMeshModel`。 */
    private var starMesh: MeshResource? = null

    /** 上一次真正写进网格的指纹；`null` = 还没写过（下一帧必须重建）。 */
    private var lastSignature: Long? = null

    /** 已成功应用的帧数（调试读数用）。 */
    var appliedFrames: Int = 0
        private set

    /** 最近一次重建的顶点数（调试读数用）。 */
    var lastVertexCount: Int = 0
        private set

    /** 最近一次重建的耗时（毫秒）；没有重建时为 0。 */
    var lastRebuildMs: Double = 0.0
        private set

    /** 全局可见开关（离开望远镜视角 / 拆装时关掉）。 */
    private var globallyVisible: Boolean = true

    /** 当前接近显隐的不透明度（`0..1`）。 */
    var proximityOpacity: Double = 1.0
        private set

    /** 最近一次喂进来的眼睛距离（米）；`null` = 没有眼位数据。 */
    var eyeDistanceM: Double? = null
        private set

    /**
     * 当前像面在锚点本地 `+Y` 上的偏移（米）。
     *
     * 静止值是 [PLANE_OFFSET_M]（孔口上方 2.5 mm）；玩家把头凑进孔里时
     * 由 [setEyeLocal] 把它推到相机前 [TelescopeEyepiecePlane.EYE_GAP_M]。
     */
    var planeOffsetY: Double = PLANE_OFFSET_M.toDouble()
        private set

    /** 最近一次喂进来的眼睛位置（锚点本地坐标，米）；`null` = 没有眼位数据。 */
    var eyeLocalM: DoubleVec3? = null
        private set

    /** 当前生效的跟随时相机间隙（米）；产品路径恒为 [TelescopeEyepiecePlane.EYE_GAP_M]。 */
    var eyeGapM: Double = TelescopeEyepiecePlane.EYE_GAP_M
        private set

    /**
     * 把一帧求值结果画到像面盘上。
     *
     * @param frame 采样结果（[com.spacetraveler.telescope.TelescopeSkySampler] 的输出）
     * @param force 忽略指纹强制重建（首帧 / 调试）
     * @return `true` = 网格已更新或无需更新；`false` = 平台拒绝（日志已打，下一帧重试）
     */
    fun apply(frame: TelescopeFrame, force: Boolean = false): Boolean {
        val full = frame.fullFrame
        if (full != null) {
            // 天体铺满：只显示整盘（星点即使画了也被盖住，不值得一次重建）
            setPaintVisible(starEntity, false)
            fullFrameEntity?.let { setPaintVisible(it, true) }
            fullFrameMaterial.setBaseColor(
                Color4(full[0].toFloat(), full[1].toFloat(), full[2].toFloat(), 1f),
            )
            appliedFrames++
            return true
        }
        fullFrameEntity?.let { setPaintVisible(it, false) }
        setPaintVisible(starEntity, true)

        if (!force && lastSignature == frame.signature) {
            appliedFrames++
            return true
        }
        if (frame.spots.isEmpty() && lastSignature == null) {
            // 首帧就没有任何光点：不必建网格，但要把"空"记下来，避免每帧重试
            lastSignature = frame.signature
            appliedFrames++
            return true
        }

        val model = buildStarModel(frame.spots)
        val box = imageBoundingBox()
        val start = System.nanoTime()
        val ok =
            if (starMesh == null) {
                runCatching {
                        MeshResource.createWithMeshModel(model, box, "TelescopeImageStars").also { starMesh = it }
                    }
                    .onFailure { Log.w(TAG, "TELESCOPE-IMAGE: 星点网格创建失败 -> ${it.message}") }
                    .getOrNull()
                    ?.let { mesh -> attachMesh(starEntity, mesh) }
                    ?: false
            } else {
                runCatching { starMesh!!.replaceWithMeshModel(model, box) }
                    .onFailure { Log.w(TAG, "TELESCOPE-IMAGE: 星点网格替换失败 -> ${it.message}") }
                    .getOrDefault(false)
            }
        lastRebuildMs = (System.nanoTime() - start) / 1_000_000.0
        lastVertexCount = model.positions.size
        if (ok) {
            lastSignature = frame.signature
            appliedFrames++
        } else {
            // 失败时清指纹：下一帧必须重试，否则"一次失败 = 永远空盘"
            lastSignature = null
        }
        return ok
    }

    /**
     * 按"眼睛到眼杯顶的距离"淡入 / 淡出整块像面。
     *
     * 只改材质透明度与根实体可见性，不重建网格；每帧调用的成本是几个 uniform 写入。
     *
     * @param distanceM 眼睛到眼杯顶的距离（米）；`null` = 没有眼位数据，按可见处理
     * @return `true` = 不透明度或可见性发生了变化
     */
    fun setProximity(distanceM: Double?): Boolean {
        eyeDistanceM = distanceM
        val target = TelescopeEyepieceView.opacityForDistance(distanceM)
        val changed = kotlin.math.abs(target - proximityOpacity) > OPACITY_STEP_EPSILON
        proximityOpacity = target
        applyOpacity(target.toFloat())
        applyVisibility()
        return changed
    }

    /**
     * 按**眼睛在锚点本地坐标里的位置**决定像面沿孔轴的位置。
     *
     * 玩家把头凑进目镜筒（106 mm 深、内径 36 mm）以后，固定在孔口的平面会落到相机后面，
     * 视场变成黑筒 —— 2026-12-03 用户实测。这里按
     * [TelescopeEyepiecePlane.offsetY] 的口径把像面推到"相机前 `gapM`"（产品值 30 mm）：
     *
     * - 眼睛远：停在静止位置（孔口上方 2.5 mm），画面不变；
     * - 眼睛贴近：跟着眼走，始终留 `gapM`；
     * - 眼睛越过筒底：停在筒底上方 1 mm（再往下没有空间）。
     *
     * **为什么不是更小（比如用户原话的 5 mm）**：像面是几何面，比平台近裁剪面还近会被
     * 整块切掉 —— 那时画面与"根本没跟随"在头显里完全一样。详见
     * [TelescopeEyepiecePlane.EYE_GAP_M] 的注释。
     *
     * 只写一个 `setPosition`（每帧一次），不重建网格。
     *
     * @param eyeLocalM 眼睛位置（锚点本地坐标，米）；`null` = 没有眼位 → 回到静止位置
     * @param gapM 相机与像面的间隙（米）；产品路径恒为 [TelescopeEyepiecePlane.EYE_GAP_M]，
     *   只有调试指令 `telescope gap` 会改它（量近裁剪面用）
     * @return `true` = 像面位置发生了变化
     */
    fun setEyeLocal(
        eyeLocalM: DoubleVec3?,
        gapM: Double = TelescopeEyepiecePlane.EYE_GAP_M,
    ): Boolean {
        this.eyeLocalM = eyeLocalM
        this.eyeGapM = TelescopeEyepiecePlane.effectiveGapM(gapM)
        val wanted = TelescopeEyepiecePlane.offsetY(eyeLocalM, this.eyeGapM)
        if (abs(wanted - planeOffsetY) < PLANE_STEP_EPSILON) return false
        planeOffsetY = wanted
        return runCatching {
                root.components[TransformComponent::class.java]
                    ?.setPosition(Vector3(0f, wanted.toFloat(), 0f))
                true
            }
            .onFailure { Log.w(TAG, "TELESCOPE-IMAGE: 像面下沉失败 -> ${it.message}") }
            .getOrDefault(false)
    }

    /** 整块像面是否可见（离开望远镜视角时整体隐藏，省掉 draw）。 */
    fun setVisible(visible: Boolean) {
        if (globallyVisible == visible) return
        globallyVisible = visible
        applyVisibility()
        if (visible) {
            applyOpacity(proximityOpacity.toFloat())
        } else {
            applyOpacity(0f)
        }
    }

    /**
     * 把不透明度写到所有材质。
     *
     * 加法混合的星点也要写：`UnlitMaterial` 的 `opacity` 同时作用于覆盖与加法路径，
     * 只关暗底会让星点在孔外仍然可见（就是"孔里飘着几点星光"的穿帮）。
     */
    private fun applyOpacity(opacity: Float) {
        runCatching { backdropMaterial.setOpacity(opacity) }
        runCatching { starMaterial.setOpacity(opacity) }
        runCatching { fullFrameMaterial.setOpacity(opacity) }
    }

    /**
     * 根实体可见性 = 全局开关 && 接近显隐还有一点不透明。
     *
     * **必须落到每个带 `ModelComponent` 的子实体上**：像面的 root 是纯 `Entity()`
     * （没有模型组件），给 root 写 `isVisible` 是空操作 —— 2026-12-02 之前
     * "强制隐藏像面"的 A/B 求差得到 0，就是这个原因。
     */
    private fun applyVisibility() {
        val visible = globallyVisible && proximityOpacity > OPACITY_VISIBLE_THRESHOLD
        paintEntities.forEach { setEntityVisible(it, visible) }
    }

    /**
     * 按"本帧想画什么"设置某个子实体的显隐，并叠加全局开关。
     *
     * @param entity 子实体（必须有 `ModelComponent`）
     * @param wanted 本帧是否需要它
     */
    private fun setPaintVisible(entity: Entity, wanted: Boolean) {
        setEntityVisible(entity, wanted && globallyVisible)
    }

    /** 释放网格与实体（幂等）。先关网格再销毁实体：反了会让引用指向已回收资源。 */
    fun dispose() {
        starMesh?.let { mesh ->
            runCatching { mesh.close() }
                .onFailure { Log.w(TAG, "TELESCOPE-IMAGE: 关闭星点网格失败 -> ${it.message}") }
        }
        starMesh = null
        runCatching { fullFrameMaterial.close() }
        runCatching { root.destroy() }
    }

    /** 一行状态（调试指令 `telescope` 用）。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "像面 整块=%s 已应用=%d帧 顶点=%d 上次重建=%.1fms %s 不透明度=%.2f %s",
            if (globallyVisible) "开" else "关",
            appliedFrames,
            lastVertexCount,
            lastRebuildMs,
            TelescopeEyepieceView.describe(eyeDistanceM),
            proximityOpacity,
            TelescopeEyepiecePlane.describe(planeOffsetY, eyeLocalM, eyeGapM),
        )

    private fun attachMesh(entity: Entity, mesh: MeshResource): Boolean =
        runCatching {
                val component = entity.components[ModelComponent::class.java] ?: return false
                component.mesh = mesh
                true
            }
            .onFailure { Log.w(TAG, "TELESCOPE-IMAGE: 挂网格失败 -> ${it.message}") }
            .getOrDefault(false)

    companion object {

        /** 日志标签。 */
        private const val TAG = "ST-TELESCOPE-IMAGE"

        /** 像面圆盘半径（米）：等于 v5 目镜孔内径 0.018 m，盘边不穿出孔壁。 */
        const val DISK_RADIUS_M: Float = 0.018f

        /**
         * 目镜锚点比**孔口平面**（眼杯顶）高多少（米）：资产事实 `0.147 − 0.145`。
         *
         * 锚点写在 `EYEPIECE_OFFSET_Y_M = 0.147`，而 v5 的眼杯顶是
         * `EYEPIECE_TOP_Y_M + EYECUP_HEIGHT_M = 0.125 + 0.020 = 0.145`
         * （`tools/asset/build_telescope.py`）。两者差 2 mm，所有"相对孔口"的读数
         * 都必须先扣掉它 —— 2026-12-02 的注释把 `PLANE_OFFSET_M = −1.5 mm` 写成"孔内 1.5 mm"，
         * 实际盘面已在孔口**上方** 0.5 mm。
         *
         * 单一来源是 [TelescopeEyepiecePlane.ANCHOR_ABOVE_RIM_M]（那边还要算筒底）。
         */
        const val ANCHOR_ABOVE_RIM_M: Float = TelescopeEyepiecePlane.ANCHOR_ABOVE_RIM_M.toFloat()

        /**
         * 像面盘在**孔口平面之上**多少（米）。
         *
         * **2026-12-03 定为 +2.5 mm**（用户第二次反馈「目镜显示屏位置太深了，需要靠近目镜出口位置」）。
         *
         * 旧值 `PLANE_OFFSET_M = −1.5 mm`（相对锚点）= 孔口上方 **0.5 mm**：虽然已在孔外，
         * 但盘面与顶圈几乎共面，斜看时盘边与孔沿混在一起，读起来仍像"沉在杯口里"。
         * 抬到 2.5 mm 后，盘面明确"浮在杯口上"，且 0.5 mm 的环缝被顶圈挡住（俯视不可见）。
         *
         * 上限：盘是无厚度圆面，越往上越像悬空贴纸；超过 5 mm 后从侧面掠看会看到
         * 盘与眼杯之间的空隙。**这是"更浅"的上限，不要再往上调。**
         *
         * 这只是**静止位置**：玩家把头凑进孔里之后由
         * [`TelescopeEyepiecePlane`] 把盘往下推（见 [TelescopeImageRig.setEyeLocal]）。
         */
        const val PLANE_ABOVE_RIM_M: Float = TelescopeEyepiecePlane.REST_ABOVE_RIM_M.toFloat()

        /**
         * 像面在目镜锚点本地 `+Y` 上的**静止**偏移（米）。
         *
         * 锚点比孔口高 [ANCHOR_ABOVE_RIM_M]，所以"孔口之上 2.5 mm"写进锚点坐标是
         * `2.5 − 2 = +0.5 mm`。**不要**直接拿 [PLANE_ABOVE_RIM_M] 当锚点偏移。
         */
        const val PLANE_OFFSET_M: Float = TelescopeEyepiecePlane.REST_OFFSET_Y_M.toFloat()

        /** 暗底圆盘的半径（米）：比像面小 0.1 mm，孔壁之外什么都看不到。 */
        private const val DARK_DISC_RADIUS_M: Float = DISK_RADIUS_M - 0.0001f

        /** 不透明度变化判据：小于它不重写材质（避免每帧刷 uniform）。 */
        private const val OPACITY_STEP_EPSILON: Double = 0.005

        /** 可见性阈值：不透明度低于它直接隐藏根实体。 */
        private const val OPACITY_VISIBLE_THRESHOLD: Double = 0.01

        /** 层间前后偏移（米）：避免共面 z-fighting。 */
        private const val LAYER_OFFSET_M: Float = 0.001f

        /**
         * 光点的最小可见尺寸不再在这里定：统一口径是
         * [`TelescopeImageStyle.MIN_VISIBLE_RADIUS_RATIO`]（占视场半径的 1.94%），
         * 目镜与支架屏共用，保证同一颗星在两块屏上的相对大小一致（2026-12-03 用户要求内容统一）。
         */

        /** 星点核心 / 光晕的分段数：8 段（0.35–0.8 mm 半径上边缘误差 < 2 µm，肉眼是圆的）。 */
        private const val STAR_SEGMENTS: Int = 8

        /** 像面位置变化判据（米）：小于它不写实体（避免每帧刷同一位置）。 */
        private const val PLANE_STEP_EPSILON: Double = 1e-6

        /** 暗底圆盘的边缘亮度：0.25 让孔内的"视场光阑"有一圈自然压暗。 */
        private const val BACKDROP_EDGE_ALPHA: Double = 0.25

        /**
         * 暗底圆盘的颜色：**深海军蓝**，不是纯黑。
         *
         * 纯黑（`Color4.BLACK`）与镜筒内壁的黑分不开，读起来像"孔里没东西"；
         * 一点点蓝把"这是一块发光的像面"与"这是空孔"区分开，
         * 同时不会亮到破坏暗适应（0.02–0.07 的线性值）。
         */
        private val BACKDROP_COLOR = Color4(0.02f, 0.035f, 0.07f, 1f)

        /** 圆盘分段数：0.03 m 半径上 48 段，边缘误差 < 0.1 mm。 */
        private const val SEGMENTS: Int = 48

        /**
         * 在目镜锚点下建出像面盘。
         *
         * @param anchor 目镜锚点（`TelescopeMountRig.eyepieceAnchor`）
         * @return 建好的像面 rig；平台拒绝时返回 `null`（望远镜照样能指向，只是没有像面）
         */
        fun attach(anchor: Entity): TelescopeImageRig? {
            val root = Entity().apply { setName("TelescopeImageRoot") }
            runCatching {
                root.components[TransformComponent::class.java]?.let { transform ->
                    transform.setPosition(Vector3(0f, PLANE_OFFSET_M, 0f))
                    // RotX(−90°)：本地 +Z（四边形法线）→ +Y（朝眼睛）
                    val half = (-Math.PI / 4.0).toFloat()
                    transform.setQuaternion(Quat(sin(half), 0f, 0f, cos(half)).normalize())
                }
            }.onFailure {
                Log.w(TAG, "TELESCOPE-IMAGE: 像面根位姿写入失败 -> ${it.message}")
                runCatching { root.destroy() }
                return null
            }

            val backdropMaterial =
                UnlitMaterial.create().apply {
                    setBaseColor(BACKDROP_COLOR)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(true)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            val darkDisc =
                createModelEntity(
                    model = buildDiscModel(DARK_DISC_RADIUS_M, edgeAlpha = BACKDROP_EDGE_ALPHA),
                    material = backdropMaterial,
                    name = "TelescopeImageBackdrop",
                    depthM = -2f * LAYER_OFFSET_M,
                )
            if (darkDisc == null) {
                runCatching { root.destroy() }
                return null
            }

            // 星点实体先用一个 1 像素的占位网格建出来；首帧 apply 会原地换成真正的星点
            val starPlaceholder = buildDiscModel(0.0001f, 6)
            val starMaterial =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(Color4.WHITE)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            val starEntity =
                createModelEntity(
                    model = starPlaceholder,
                    material = starMaterial,
                    name = "TelescopeImageStars",
                    depthM = 0f,
                )
            if (starEntity == null) {
                runCatching { darkDisc.destroy() }
                runCatching { root.destroy() }
                return null
            }

            val fullFrameMaterial =
                UnlitMaterial.create().apply {
                    setBaseColor(Color4.BLACK)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(true)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            val fullFrameEntity =
                createModelEntity(
                    model = buildDiscModel(DARK_DISC_RADIUS_M, edgeAlpha = TelescopeImageStyle.FULL_FRAME_CORNER_ALPHA),
                    material = fullFrameMaterial,
                    name = "TelescopeImageFullFrame",
                    depthM = -LAYER_OFFSET_M,
                )
            if (fullFrameEntity == null) {
                runCatching { fullFrameMaterial.close() }
            }

            runCatching {
                    root.addChild(darkDisc)
                    root.addChild(starEntity)
                    fullFrameEntity?.let { root.addChild(it) }
                    anchor.addChild(root)
                }
                .onFailure {
                    Log.w(TAG, "TELESCOPE-IMAGE: 像面挂载失败 -> ${it.message}")
                    runCatching { root.destroy() }
                    return null
                }

            fullFrameEntity?.let { setEntityVisible(it, false) }
            Log.i(
                TAG,
                String.format(
                    Locale.US,
                    "TELESCOPE-IMAGE: 像面已挂上 半径=%.1fmm 孔口之上=%.1fmm（锚点偏移 %+.1fmm） 铺满盘=%s（准星只在支架屏）",
                    DISK_RADIUS_M * 1000.0,
                    PLANE_ABOVE_RIM_M * 1000.0,
                    PLANE_OFFSET_M * 1000.0,
                    fullFrameEntity != null,
                ),
            )
            return TelescopeImageRig(
                root = root,
                starEntity = starEntity,
                fullFrameEntity = fullFrameEntity,
                fullFrameMaterial = fullFrameMaterial,
                backdropMaterial = backdropMaterial,
                starMaterial = starMaterial,
                paintEntities =
                    listOfNotNull(
                        darkDisc,
                        starEntity,
                        fullFrameEntity,
                    ),
            )
        }

        /** 用网格 + 材质建一个 ModelEntity（失败返回 `null`，并回收已建网格）。 */
        private fun createModelEntity(
            model: MeshModel,
            material: UnlitMaterial,
            name: String,
            depthM: Float,
        ): Entity? =
            runCatching {
                    val mesh = MeshResource.createWithMeshModel(model, imageBoundingBox(), name + "Mesh")
                    ModelEntity(mesh = mesh, material = material)
                        .apply {
                            setName(name)
                            components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, depthM))
                        }
                }
                .onFailure {
                    Log.w(TAG, "TELESCOPE-IMAGE: $name 创建失败 -> ${it.message}")
                    runCatching { material.close() }
                }
                .getOrNull()

        /** 包围盒：像面是薄片，z 半尺寸给足 5 mm 免得被视锥裁掉。 */
        private fun imageBoundingBox(): BoundingBox =
            BoundingBox(Vector3.ZERO, Vector3(DISK_RADIUS_M, DISK_RADIUS_M, 0.005f))

        /** 圆盘网格（三角扇，+Z 法线）。
         *
         * @param radiusM 半径（米）
         * @param segments 分段数
         * @param edgeAlpha 边缘亮度系数（`1` = 与中心同色；小于 1 就是一圈自然衰减）
         */
        private fun buildDiscModel(radiusM: Float, segments: Int = SEGMENTS, edgeAlpha: Double = 1.0): MeshModel {
            val positions = ArrayList<Vector3>(segments + 1)
            val normals = ArrayList<Vector3>(segments + 1)
            val colors = ArrayList<Color4>(segments + 1)
            val indices = ArrayList<Int>(segments * 3)
            val rim = edgeAlpha.coerceIn(0.0, 1.0).toFloat()
            positions += Vector3(0f, 0f, 0f)
            normals += Vector3(0f, 0f, 1f)
            colors += Color4.WHITE
            for (i in 0 until segments) {
                val angle = 2.0 * Math.PI * i / segments
                positions += Vector3((cos(angle) * radiusM).toFloat(), (sin(angle) * radiusM).toFloat(), 0f)
                normals += Vector3(0f, 0f, 1f)
                colors += Color4(rim, rim, rim, 1f)
            }
            for (i in 0 until segments) {
                indices += 0
                indices += 1 + i
                indices += 1 + (i + 1) % segments
            }
            return MeshModel(positions = positions, triangleIndices = indices, normals = normals, colors = colors)
        }

        /**
         * 星点 / 天体网格：每个光点画成**一组同心扇 + 可选十字星芒**。
         *
         * 层表来自 [TelescopeImageStyle.layersOf]（目镜与支架屏共用同一份口径）：
         * 星点是「热核（0.45×，硬亮芯）→ 核心（中心满亮 → 边缘 0.30）→ 亮星的淡光晕」，
         * 这样在 0.3 m 处看是一颗颗星点，而不是一片灰雾（2026-12-03 用户「很模糊不真实」）。
         *
         * 顶点预算：30° 档约 260 颗星，每颗 2 层 × 9 点 + 星芒 8 点 × 4 ——
         * 最坏约 5k 顶点，只在**指纹变化**时重建（转动望远镜时），静止时零写入。
         */
        private fun buildStarModel(spots: List<TelescopeSkySpot>): MeshModel {
            val builder = ImageMeshBuilder()
            val ranks = TelescopeImageStyle.spikeRanks(spots.map { it.intensity })
            for (index in spots.indices) {
                val spot = spots[index]
                val centerX = spot.x * DISK_RADIUS_M
                val centerY = spot.y * DISK_RADIUS_M
                // 与支架屏同一个公式（[TelescopeImageStyle.displayRadiusM]）：同一颗星在两块屏上
                // 的相对大小一致；天体不乘显示增益，保留真实角径。
                val coreRadius =
                    TelescopeImageStyle.displayRadiusM(
                        spot.radius,
                        DISK_RADIUS_M.toDouble(),
                        spot.isBody,
                        spot.intensity,
                    )
                val color =
                    Color4(
                        spot.red.toFloat().coerceIn(0f, 1f),
                        spot.green.toFloat().coerceIn(0f, 1f),
                        spot.blue.toFloat().coerceIn(0f, 1f),
                        1f,
                    )
                for (layer in TelescopeImageStyle.layersOf(spot)) {
                    builder.fan(
                        centerX = centerX,
                        centerY = centerY,
                        radiusM = coreRadius * layer.radiusScale,
                        color = color,
                        centerAlpha = layer.centerAlpha,
                        edgeAlpha = layer.edgeAlpha,
                        segments = STAR_SEGMENTS,
                    )
                }
                if (TelescopeImageStyle.hasSpikes(spot, ranks[index])) {
                    val length = coreRadius * TelescopeImageStyle.SPIKE_LENGTH_SCALE
                    val halfWidth = coreRadius * TelescopeImageStyle.SPIKE_HALF_WIDTH_SCALE
                    builder.bar(
                        centerX - length,
                        centerY - halfWidth,
                        centerX + length,
                        centerY + halfWidth,
                        color,
                        TelescopeImageStyle.SPIKE_ALPHA,
                    )
                    builder.bar(
                        centerX - halfWidth,
                        centerY - length,
                        centerX + halfWidth,
                        centerY + length,
                        color,
                        TelescopeImageStyle.SPIKE_ALPHA,
                    )
                }
            }
            return builder.build()
        }
    }
}

/** 实体可见性（`ModelComponent.isVisible`；组件缺失时静默忽略）。 */
private fun setEntityVisible(entity: Entity, visible: Boolean) {
    runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
}

/**
 * 像面网格的累加器：只做两件事 —— **同心扇**（软边圆点）与**细长条**（星芒）。
 *
 * 为什么不用四边形：四边形的四个角只能是同一个颜色，画出来的星点是硬边方块；
 * 圆盘用"中心满亮 + 边缘衰减"的三角扇，加法混合下自然是一颗带晕的星。
 *
 * 法线恒 `+Z`（像面朝向眼睛）；顶点色携带亮度，alpha 恒 1（透明由材质 `opacity` 控制）。
 */
private class ImageMeshBuilder {
    private val positions = ArrayList<Vector3>()
    private val normals = ArrayList<Vector3>()
    private val colors = ArrayList<Color4>()
    private val indices = ArrayList<Int>()

    /**
     * 加一个同心扇（中心 + `segments` 个边缘点）。
     *
     * @param centerX 圆心 x（米，像面本地坐标）
     * @param centerY 圆心 y（米）
     * @param radiusM 半径（米；非正数或非有限数时忽略）
     * @param color 顶点原色
     * @param centerAlpha 中心的亮度系数（`1` = 原色）
     * @param edgeAlpha 边缘的亮度系数
     * @param segments 分段数（≥ 3）
     */
    fun fan(
        centerX: Double,
        centerY: Double,
        radiusM: Double,
        color: Color4,
        centerAlpha: Double,
        edgeAlpha: Double,
        segments: Int,
    ) {
        if (!radiusM.isFinite() || radiusM <= 0.0) return
        if (!centerX.isFinite() || !centerY.isFinite()) return
        val count = segments.coerceAtLeast(3)
        val base = positions.size
        positions += Vector3(centerX.toFloat(), centerY.toFloat(), 0f)
        normals += Vector3(0f, 0f, 1f)
        colors += scaled(color, centerAlpha)
        val rim = scaled(color, edgeAlpha)
        for (i in 0 until count) {
            val angle = 2.0 * Math.PI * i / count
            positions += Vector3((centerX + cos(angle) * radiusM).toFloat(), (centerY + sin(angle) * radiusM).toFloat(), 0f)
            normals += Vector3(0f, 0f, 1f)
            colors += rim
        }
        for (i in 0 until count) {
            indices += base
            indices += base + 1 + i
            indices += base + 1 + (i + 1) % count
        }
    }

    /**
     * 加一根细长条（星芒的一臂）。
     *
     * @param x0 起点 x（米）
     * @param y0 起点 y（米）
     * @param x1 终点 x（米）
     * @param y1 终点 y（米）
     * @param color 顶点原色
     * @param alpha 亮度系数
     */
    fun bar(x0: Double, y0: Double, x1: Double, y1: Double, color: Color4, alpha: Double) {
        val base = positions.size
        positions += Vector3(x0.toFloat(), y0.toFloat(), 0f)
        positions += Vector3(x1.toFloat(), y0.toFloat(), 0f)
        positions += Vector3(x1.toFloat(), y1.toFloat(), 0f)
        positions += Vector3(x0.toFloat(), y1.toFloat(), 0f)
        val tint = scaled(color, alpha)
        repeat(4) {
            normals += Vector3(0f, 0f, 1f)
            colors += tint
        }
        indices += base
        indices += base + 1
        indices += base + 2
        indices += base
        indices += base + 2
        indices += base + 3
    }

    /** 生成网格（没有任何顶点时给一个零面积占位三角形，平台不接受空网格）。 */
    fun build(): MeshModel {
        if (positions.isEmpty()) {
            return MeshModel(
                positions = listOf(Vector3.ZERO, Vector3.ZERO, Vector3.ZERO),
                triangleIndices = listOf(0, 1, 2),
                normals = listOf(Vector3(0f, 0f, 1f), Vector3(0f, 0f, 1f), Vector3(0f, 0f, 1f)),
                colors = listOf(Color4.WHITE, Color4.WHITE, Color4.WHITE),
            )
        }
        return MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            colors = colors,
        )
    }

    private fun scaled(color: Color4, alpha: Double): Color4 {
        val a = if (alpha.isFinite()) alpha.coerceIn(0.0, 1.0).toFloat() else 1f
        return Color4(color.red * a, color.green * a, color.blue * a, 1f)
    }
}
