package com.spacetraveler.navsphere.adapter

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.navsphere.NAV_RETICLE_COLOR
import com.spacetraveler.navsphere.NavSphereGeometry
import com.spacetraveler.navsphere.NavSphereRenderState
import com.spacetraveler.navsphere.NavSphereSpec
import com.spacetraveler.navsphere.NavTargetMarker
import com.spacetraveler.navsphere.ShipAnchorModelSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import com.spacetraveler.navsphere.NavTargetArrowBake
import com.spacetraveler.navsphere.RibbonRefresh
import com.spacetraveler.navsphere.navSphereLayerVisibility
import com.spacetraveler.navsphere.navTargetArrowBake
import com.spacetraveler.navsphere.navTargetArrowRibbonRefresh
import com.spacetraveler.navsphere.navTargetArrowRibbons
import com.spacetraveler.navsphere.navDetourRibbons
import com.spacetraveler.navsphere.navDotBakeQuantumDegrees
import com.spacetraveler.navsphere.navLinkTargetOf
import com.spacetraveler.navsphere.navTargetDotBake
import com.spacetraveler.navsphere.NavTargetDotBake
import com.spacetraveler.navsphere.navTargetDotRibbonRefresh
import com.spacetraveler.navsphere.navTargetDotRibbons
import com.spacetraveler.navsphere.navTargetPlaceholderRibbons
import com.spacetraveler.navsphere.navTargetSeparationDegrees
import com.spacetraveler.navsphere.navTargetVisibleRingRibbons
import com.spacetraveler.platform.toVector3

/**
 * 导航球面 + 飞船标定物的**实体层**（唯一碰 SDK 的地方）。
 *
 * ## 三个实体，各管一件事
 *
 * | 实体 | 跟着谁转 | 缩放 | 为什么要分开 |
 * | --- | --- | --- | --- |
 * | 准星 | `Δ`（模型在房间里的姿态） | 球半径 | 它永远在船头方向，是"船头的指针" |
 * | 逃逸圈 | `R`（天球 → 房间） | 球半径 | 圈轴是**天球方位**，船转身时窗外那条与球面这条必须一致 |
 * | 飞船模型（GLB） | `Δ·Ry(+90°)` | 0.095（真实 9.5 cm） | 它是实体标定物，不是球面标注，尺寸不随半径变 |
 *
 * 准星 / 模型用 `Δ`、圈用 `R` 是 ADR-0015 §4.3 的规定：一个球上绑了两个坐标系的东西，
 * 用同一个旋转必然有一边是错的（BUG-0033 / BUG-0034）。
 *
 * 准星与逃逸圈的网格都建在**单位球**上，靠实体缩放吃下球半径 ——
 * 角宽因此与半径无关（推导见 [NavSphereSpec.unitSphereWidth]）。
 *
 * ## 深度与混合
 *
 * 线用加法混合、不写深度、**不测深度**、双面（与 HUD 同一套配方，理由见
 * `hud/adapter/HudMeshFactory.createHudMaterial`）。
 *
 * ## 为什么连深度测试也关掉（BUG-0047，2026-11-06 实测）
 *
 * 球半径默认 5 m，而舷窗窗面离眼睛只有 3.3–4.7 m：球面**大部分在窗面之后**。
 * 窗面是不透明的 Portal 面，会写深度，于是实测到这样一条链：
 *
 * | 位置 | 房间侧那份 | 窗孔内 | 结果 |
 * | --- | --- | --- | --- |
 * | 窗孔外（墙上） | 可见 | —— | 稳定 |
 * | 窗孔内 | 被窗面深度挡掉 | 只能靠 `NavSpherePortalLayer` 的镜像显示 | 转向时整块闪 / 消失 |
 *
 * 关掉深度测试后，房间侧那份直接画在窗面之上，窗孔内外由**同一条渲染路径**提供，
 * 不再需要在窗孔边界上拼接两份（Portal 世界相机与主相机是两条管线，边界无法保证像素级互补）。
 *
 * **代价（明确接受）**：锚点飞船模型不再能挡住球面线条 —— 线条永远画在最前。
 * 该取舍由用户 2026-11-06 选定（方案 A）。
 */
class NavSphereRig private constructor(
    private val reticle: ModelEntity,
    private val reticleMaterial: UnlitMaterial,
    private val reticleMesh: MeshResource,
    private val ring: ModelEntity,
    private val ringMaterial: UnlitMaterial,
    private val ringMesh: MeshResource,
    /**
     * 目标箭头实体（**双缓冲**，两份轮流显示，见 [arrowBuffer]）。
     *
     * 为什么两份：箭头方位一变就得换顶点，而 `replaceWithMeshModel` 换的正是
     * "此刻正在被 7 个世界里的实体画着"的那份网格。换页策略是
     * "把新几何烘进**另一份**（此刻隐藏的）网格，成功后再切可见的那一份"，
     * 这样任何一帧被画的网格都不是正在被改写的那份 —— 转向时箭头不再闪（BUG-0047）。
     */
    private val arrows: List<ModelEntity>,
    /** 与 [arrows] 一一对应的网格（同一份材质，亮度走顶点色）。 */
    private val arrowsMeshes: List<MeshResource>,
    private val dots: ModelEntity,
    private val dotsMesh: MeshResource,
    private val preview: ModelEntity,
    private val previewMesh: MeshResource,
    private val targetMaterial: UnlitMaterial,
    /**
     * 准星右侧的**锁定读数**面片（目标简名 / 剩余距离）。`null` = 建不出来，读数不显示。
     *
     * 为什么由组合根建好再交进来：它需要"共享单位四边形 + 后台执行器 + 字体"三样
     * 组合根才有的东西，而导航球自己的网格 / 材质是这里建的。所有权仍归本类
     * （[close] 一起释放），与其余几层一视同仁。
     */
    private val readout: NavTargetReadoutQuad?,
    /**
     * 准星**下方**的跃迁提示（`跃迁准备` / `跃迁升级 x 秒`）。`null` = 建不出来，提示不显示。
     *
     * 与 [readout] 同一套所有权：组合根建好交进来（需要共享四边形 / 后台执行器 / 字体），
     * [close] 一起释放。
     */
    private val hint: NavWarpHintQuad?,
) {

    /**
     * 锚点模型（`assets/starship/shipfly.glb` 的实体）。`null` = 还在加载 / 加载失败。
     *
     * 为什么不是构造参数：`Entity.load` 会解码贴图并建材质，同步做会把主线程卡住
     * （ADR-0014 §2.7），所以它在 [startAnchorModelLoad] 里异步落位。
     * 加载期间球面线条照常画 —— 标定物是装饰件，不是导航功能本身。
     */
    private var anchorModel: Entity? = null

    /**
     * 锚点模型加载协程的作用域。
     *
     * 跟着**本 rig 的生命周期**走（[close] 取消），不是 `GlobalScope`：
     * 场景拆掉之后还往旧容器里加实体是"两个所有者"的典型症状。
     * 用 `Main.immediate` 是因为 `content.addEntity` 属于场景写操作，必须在主线程。
     */
    private val anchorLoadScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 加载任务句柄：`close()` 时取消，避免"关掉之后才回来"的实体漏进场景。 */
    private var anchorLoadJob: Job? = null

    /** 上一次建虚线网格用的世界轴；`null` = 还没有过（首帧一定重建）。 */
    private var ringAxis: Vec3? = null

    /** 上一次写进材质的高亮状态；避免每帧都调 `setBaseColor`。 */
    private var ringAligned: Boolean? = null

    /**
     * 上一次真正**烘进箭头网格**的签名（`id / 档位 / 方位`，见 [navTargetArrowBake]）。
     *
     * 箭头方位只能靠重建网格改（它是球面上不同方位的几块三角形，不是一次刚体旋转），
     * 所以每个转向帧都要判"值不值得重建"。判据是"与已烘进网格的方位相差是否 ≥
     * [NAV_TARGET_ARROW_AZIMUTH_QUANTUM_DEGREES]"（纯逻辑见
     * [navTargetArrowRibbonRefresh]）—— 用**已烘进网格**的值而不是量化档位，
     * 档位边界上的抖动才不会每帧触发重建。
     */
    private var arrowBaked: List<NavTargetArrowBake> = emptyList()

    /**
     * 此刻**可见**的箭头缓冲下标（0 或 1）。
     *
     * 换页时先烘另一份、成功后才改这个值 —— 房间侧与窗外侧的实体都按它决定谁可见
     * （见 `NavSpherePortalLayer`）。
     */
    private var arrowBuffer: Int = 0

    /**
     * 上一次烘进光点网格的内容（目标 `id / 档 / 角色 / **当时的天球方向**` + 虚拟目标）。
     *
     * 为什么记方向：顶点是**烘死**在天球坐标里的，实体只负责乘 `targetSkyRotation`；
     * 船一移动，锁定天体在天球里的方位就变，网格里的方位会落后于真值
     * （2026-12-14 模拟器实测：超巡 32 s 落后 71.9°）。判据与探针都读这一份。
     */
    private var dotBaked: NavTargetDotBake? = null

    /** 光点烘焙漂移探针上一次打印时刻（`System.nanoTime()`，纳秒）；`0` = 还没打过。 */
    private var dotDriftLogNanos: Long = 0L

    /**
     * 光点网格成功重建的累计次数（只在 [logDotBakeDrift] 里读数用）。
     *
     * 为什么记它：重建一次的代价约 2.7 ms，而"移动时该不该重建"的判据是量化步长 ——
     * 步长选得对不对只能用**实际速率**核对（相邻两行探针 1 s 一行，差值就是次/秒）。
     */
    private var dotRebuildCount: Int = 0

    /** 上一帧用来估"目标方位角速率"的天球方向；`null` = 还没有上一帧。 */
    private var dotRatePreviousDirection: Vec3? = null

    /** 上一帧估速率的时间戳（`System.nanoTime()`，纳秒）；`0` = 还没有上一帧。 */
    private var dotRatePreviousNanos: Long = 0L

    /**
     * 目标方位当前的角速率（度/秒，一阶低通后的读数）。
     *
     * 它只做一件事：给光点重建步长定档（[navDotBakeQuantumDegrees]）——
     * 慢时用 0.10° 求"洞里居中"，快时放大步长把重建频率压到 12.5 次/秒以内。
     */
    private var dotDriftRateDegreesPerSecond: Float = 0f

    /** 上一次建预览圆用的量化半角（度 × 2，即 0.5° 一档）；`null` = 还没建过。 */
    private var previewHalfAngleKey: Int? = null

    /**
     * 连续网格替换失败次数（只在写 [logThrottled] 时用）。
     *
     * 任何一次成功都归零 —— 归零之后下一次失败还能打一条，日志不会永久哑掉。
     */
    private var meshFailureStreak: Int = 0

    /**
     * 网格替换的**重试冷却**截止时刻（`System.nanoTime()` 口径，纳秒）。
     *
     * 失败后 [MESH_REPLACE_RETRY_COOLDOWN_NANOS] 之内不再尝试替换：这份网格救不回来，
     * 而每帧重试 60 次既刷日志又吃渲染预算（BUG-0047）。
     */
    private var meshReplaceNotBeforeNanos: Long = 0L

    private val reticleGate = VisibilityGate()

    private val ringGate = VisibilityGate()

    private val anchorGate = VisibilityGate()

    /**
     * 箭头双缓冲各自的可见性门控（与 [arrows] 一一对应）。
     *
     * 两份都要写：切换缓冲的那一帧必须"新的一份点亮、旧的一份熄灭"同帧发生，
     * 否则会看到一帧两份重叠（亮度翻倍）或一帧都不见。
     */
    private val arrowGates: List<VisibilityGate> = arrows.indices.map { VisibilityGate() }

    private val dotGate = VisibilityGate()

    private val previewGate = VisibilityGate()

    /**
     * 写一帧的态（幂等：值没变就不写 ECS）。
     *
     * ## 顺序为什么重要
     *
     * 先写变换、再写可见性：可见性从 `false → true` 的那一帧如果反过来，
     * 玩家会看到实体在**上一帧的位置**闪现一帧（换房间 / 展开时最明显）。
     *
     * @param state 本帧的导航球渲染态
     */
    fun render(state: NavSphereRenderState) {
        val radiusM = NavSphereSpec.clampRadius(state.radiusM)
        val center = state.centerM.toVector3()
        // 准星与锚点模型是**飞船自身位姿**在房间里的替身 ⇒ 用 `Δ`（BUG-0033 / ADR-0015 §2.2）。
        // 用 `A` 的话，推杆转向时房间里的模型会跟着天球一起拧。
        val modelQuat = state.modelAttitude.toSdkQuat()
        // 逃逸圈轴定义在**天球坐标**里 ⇒ 圈的实体朝向是 `R`（BUG-0034）。
        // 旧版这里写 `Quat.identity()`，等于假定"天球与房间同向"，窗外那条圈乘了 `R`、
        // 球面上这条没乘，两者的夹角就是天球旋转角（模拟器上差 150°）。
        val skyQuat = state.skyRotation.toSdkQuat()

        // ---- 准星：位置 + 模型姿态(Δ) + 半径缩放 ----
        reticle.transform()?.let { transform ->
            transform.setPosition(center)
            transform.setQuaternion(modelQuat)
            transform.setScaleVector(Vector3(radiusM, radiusM, radiusM))
        }

        // ---- 逃逸圈：位置 + 天球旋转(R) + 半径缩放 ----
        ring.transform()?.let { transform ->
            transform.setPosition(center)
            transform.setQuaternion(skyQuat)
            transform.setScaleVector(Vector3(radiusM, radiusM, radiusM))
        }

        // ---- 锚点模型：位置 + 姿态(Δ · 机头修正) ----
        // GLB 的机头在本地 +X，项目船头是 −Z：修正只能在领域层合成一次
        // （`ShipAnchorModelSpec.attitudeFor`）。直接写 `modelQuat` 会让模型**横躺**，
        // 而且看起来像"位姿写错了"，很难从现象反推到这里。
        // 缩放不在这里写：它是常量，加载完成时写一次（见 `applyShipAnchorScale`）。
        anchorModel?.let { model ->
            model.applyShipAnchorPose(center, ShipAnchorModelSpec.attitudeFor(state.modelAttitude).toSdkQuat())
        }

        // ---- 目标指向箭头：与准星同一坐标系（船体 → 房间）----
        // 环带是"离船头多少度"，不是宇宙方位，所以用 `Δ`。用 `R` 的话箭头会跟着天球转，
        // 玩家转身时箭头反而钉在星空上（与准星分家的典型症状）。
        arrows.forEach { entity ->
            entity.transform()?.let { transform ->
                transform.setPosition(center)
                transform.setQuaternion(modelQuat)
                transform.setScaleVector(Vector3(radiusM, radiusM, radiusM))
            }
        }

        // ---- 目标光点：顶点就在**天球方向**上，所以用天球旋转 ----
        // 这样转向时不需要重建网格：光点随星空刚性一起转，与窗外那颗星严格同向。
        //
        // 但它用的是**目标光点层自己的旋转** `targetSkyRotation`（默认等于 `R`）：贴地带的
        // `R` 是 `R_ground`（窗外星空跟地平线走），光点若跟着它换基，就会与准星（`Δ`，
        // 蕴含 `R_flight`）差出一个转角 —— 用户 2026-12-14 需求 1：船头对准目标、光点偏出 19.16°。
        val targetQuat = state.targetSkyRotation.toSdkQuat()
        dots.transform()?.let { transform ->
            transform.setPosition(center)
            transform.setQuaternion(targetQuat)
            transform.setScaleVector(Vector3(radiusM, radiusM, radiusM))
        }

        // ---- 可见范围预览圆：绕船头的圆 ⇒ `Δ` ----
        preview.transform()?.let { transform ->
            transform.setPosition(center)
            transform.setQuaternion(modelQuat)
            transform.setScaleVector(Vector3(radiusM, radiusM, radiusM))
        }

        // ---- 锁定读数：与准星同源（`Δ` + 同一个球心与半径）----
        // 它自己不再算一遍位姿：右侧 5.2° 的偏移是建层时写死的**局部**常量，
        // 球心 / 姿态 / 半径跟着准星走，所以转向时读数与准星严格一起动。
        val readoutLayer = readout
        if (readoutLayer != null) {
            readoutLayer.place(center, modelQuat, radiusM)
            // 换贴图必须在主线程：后台只负责光栅化与建贴图
            readoutLayer.pump()
        }
        // ---- 跃迁提示：与准星同源（`Δ` + 同一个球心与半径），局部偏移在建层时写死 ----
        val hintLayer = hint
        if (hintLayer != null) {
            hintLayer.place(center, modelQuat, radiusM)
            hintLayer.pump()
        }

        applyRingGeometry(state)
        applyTargetGeometry(state)
        val visible = navSphereLayerVisibility(state)
        reticleGate.apply(reticle, visible.reticle)
        // 锚点模型是房间里的实体（位姿刚性绑定飞船本体，不是本体本身），**不受** `linesVisible`（= `hud hide`）影响 ——
        // `hud hide` 的用途是拍干净的场景图，把飞船的替身一起拍掉正好拍不成。
        // 还在加载时 `anchorModel == null`：这一帧不写门控，加载完成时 `reset()` 让下一帧补上。
        anchorModel?.let { model -> anchorGate.apply(model, visible.anchorModel) }
        ringGate.apply(ring, visible.escapeRing)
        // 箭头两份：只有"当前缓冲"那份可见。切换必须同帧完成（见 arrowGates 的注释）
        arrowGates.forEachIndexed { index, gate ->
            gate.apply(arrows[index], visible.targetArrows && index == arrowBuffer)
        }
        dotGate.apply(dots, visible.targetDots)
        previewGate.apply(preview, visible.targetVisiblePreview)
        // 读数：`visible.targetReadout` 已经算进 `hud hide` 与"没有锁定就没有读数"；
        // 本层再加一道贴图闸（名字对不上先不显示，见 NavTargetReadoutQuad）
        readoutLayer?.update(state.targetReadout, visible.targetReadout)
        // 跃迁提示：与读数同一道可见性闸；内容闸在本层内部（字对不上先不显示）
        hintLayer?.update(state.warpHint, visible.warpHint)
    }

    /** 释放材质与网格（**幂等**；网格是本类自己建的，不共享）。 */
    fun close() {
        // 先停加载，再关资源：反过来的话"正在回来的那个实体"会落进一个已经拆掉的 rig
        anchorLoadJob?.cancel()
        anchorLoadJob = null
        anchorLoadScope.cancel()
        // 锚点模型是平台建的实体（自带材质 / 贴图），`destroy()` 会把它们一起收回；
        // 本类的 `close()` 不碰它的资源，避免重复释放
        anchorModel?.releaseShipAnchorModel()
        anchorModel = null
        runCatching { reticleMaterial.close() }
        runCatching { ringMaterial.close() }
        runCatching { targetMaterial.close() }
        runCatching { reticleMesh.close() }
        runCatching { ringMesh.close() }
        arrowsMeshes.forEach { mesh -> runCatching { mesh.close() } }
        runCatching { dotsMesh.close() }
        runCatching { previewMesh.close() }
        // 读数的贴图 / 材质是本类持有的（单位四边形网格是进程级共享，由 HUD 那边管）
        readout?.close()
        hint?.close()
    }

    /** 锚点模型是否已经落位（状态行 / 日志用；`false` = 还在加载或加载失败）。 */
    fun anchorModelReady(): Boolean = anchorModel != null

    /**
     * 起一次锚点模型加载。
     *
     * 只在 [attach] 里调一次；场景重建（换房间）时 rig 不变，模型也不重载。
     *
     * 落位顺序不能换：**先**设缩放与隐藏，**再** `addEntity`。反过来会有一帧
     * 以资产原始尺寸（1 m）出现在原点。
     */
    private fun startAnchorModelLoad(content: SpatialViewContent) {
        if (anchorLoadJob != null) return
        anchorLoadJob =
            anchorLoadScope.launch {
                val model = loadShipAnchorModel() ?: return@launch
                model.setName("ShipAnchorModel")
                model.applyShipAnchorScale()
                model.setSubtreeModelVisible(false)
                content.addRoomEntity(model)
                anchorModel = model
                // 门控记着"上一次写过的值"；不重置的话新实体永远等不到第一次写入，
                // 表现为"加载成功但看不见"
                anchorGate.reset()
                Log.i(
                    TAG_NAV_SPHERE,
                    "NAV: 锚点模型就绪（GLB 全长 ${ShipAnchorModelSpec.MODEL_LENGTH_M} m → " +
                        "缩放 ${"%.3f".format(ShipAnchorModelSpec.uniformScale())} · " +
                        "机头 +X 已转 −Z · 实体名 ShipAnchorModel）",
                )
            }
    }

    /** 上一次写进网格的轴（状态行 / 日志用）。 */
    fun lastRingAxis(): Vec3? = ringAxis

    /**
     * 建"窗外侧"的那一份（每扇舷窗 Portal 世界里的同一个球）。
     *
     * 共用本 rig 的网格与材质：逃逸圈重建 / 换色只写一次，房间内外**一起变**。
     * 返回的层**不拥有** GPU 资源 —— 先 [NavSpherePortalLayer.close] 再 [close]。
     *
     * 箭头是双缓冲，所以要把**两份网格**和"此刻哪份可见"一起交出去：窗外侧必须和房间侧
     * 同帧显示同一份，否则透过舷窗会看到一帧旧箭头（BUG-0047）。
     */
    fun createPortalLayer(): NavSpherePortalLayer =
        NavSpherePortalLayer(
            reticleMesh = reticleMesh,
            reticleMaterial = reticleMaterial,
            ringMesh = ringMesh,
            ringMaterial = ringMaterial,
            arrowsMeshes = arrowsMeshes,
            dotsMesh = dotsMesh,
            previewMesh = previewMesh,
            targetMaterial = targetMaterial,
            activeArrowBuffer = { arrowBuffer },
        )

    private fun applyRingGeometry(state: NavSphereRenderState) {
        // 轴在**天球坐标**里；圈实体的朝向由 `state.skyRotation` 负责（见 `render`）
        val axis = state.escapeAxisUniverseDirection
        val aligned = state.escapeAligned
        if (ringAligned != aligned) {
            ringAligned = aligned
            ringMaterial.setBaseColor(if (aligned) RING_ALIGNED_COLOR else RING_IDLE_COLOR)
        }
        if (axis == null) return
        val previous = ringAxis
        if (previous != null && NavSphereGeometry.axisUnchanged(previous, axis)) return
        val ribbons = NavSphereGeometry.ringRibbons(axis, state.escapeHalfAngleDegrees)
        val replaced =
            runCatching {
                    ringMesh.replaceWithMeshModel(ribbonMeshModel(ribbons), unitSphereBoundingBox())
                }
                .onFailure { logThrottled("NAV: 逃逸圈网格替换失败 -> ${it.message}") }
                .getOrDefault(false)
        if (!replaced) return
        meshFailureStreak = 0
        ringAxis = axis
        Log.i(
            TAG_NAV_SPHERE,
            "NAV: 逃逸圈重建 段数=${ribbons.size} 半角=${"%.1f".format(state.escapeHalfAngleDegrees)}° " +
                "对齐=$aligned",
        )
    }

    /**
     * 重建三份目标几何（箭头 / 光点 / 预览圆），**按需**。
     *
     * ## 三份的重建频率完全不同，这是刻意的
     *
     * | 几何 | 什么时候必须重建 | 为什么不每帧重建 |
     * | --- | --- | --- |
     * | 光点 | 目标集合或距离档变了 | 转向时顶点不用动：实体乘的是 `R`，光点随星空刚性转，**白转不用重建** |
     * | 箭头 | 箭头集合变了，或某支箭头的方位相对**已烘进网格的方位**变化 ≥
     *   [NAV_TARGET_ARROW_AZIMUTH_QUANTUM_DEGREES] | 方位就是顶点位置，只能靠重建改；但 0.75° 以下的抖动看不出来 |
     * | 预览圆 | 可见范围变了（0.5° 一档） | 只在拖滑块时显示，本来就低频 |
     *
     * ## 两条硬规矩（BUG-0047）
     *
     * 1. **空集只隐藏，不换网格。** 顶点为空的模型会被平台拒绝
     *    （`INVALID_CONTENT: Need Positions`），而"失败"不等于"试过了" —— 旧写法每一帧重试，
     *    60 次/秒的失败替换让导航球标记闪个不停。
     * 2. **箭头换页走双缓冲。** 新几何烘进此刻隐藏的那份，成功后才切可见的一份；
     *    正在被画的那份网格永远不被改写。
     *
     * `replaceWithMeshModel` 实测约 2.7 ms（KB §7.4），持续转向时箭头每秒重建十几次
     * 仍在帧预算内；而"每帧无条件重建三份"就是 8 ms/帧，等于把余量吃光。
     */
    private fun applyTargetGeometry(state: NavSphereRenderState) {
        // ---- 箭头（双缓冲换页）----
        val badges = state.targetBadges
        when (navTargetArrowRibbonRefresh(arrowBaked, badges)) {
            RibbonRefresh.KEEP -> Unit
            RibbonRefresh.HIDE -> {
                // 目标都进了可见范围：这一层由可见性门控关掉，网格内容不必（也不能）清成空
                arrowBaked = emptyList()
                Log.i(TAG_NAV_SPHERE, "NAV: 目标箭头隐藏（目标都在可见范围内）")
            }
            RibbonRefresh.REBUILD -> if (meshReplaceAllowed()) {
                // 烘进**另一份**：这份此刻不可见，改写它不会让任何一帧少画箭头
                val nextBuffer = 1 - arrowBuffer
                val replaced =
                    runCatching {
                            arrowsMeshes[nextBuffer].replaceWithMeshModel(
                                coloredRibbonMeshModel(navTargetArrowRibbons(badges)),
                                unitSphereBoundingBox(),
                            )
                        }
                        .onFailure { logThrottled("NAV: 目标箭头网格替换失败 -> ${it.message}") }
                        .getOrDefault(false)
                if (replaced) {
                    meshFailureStreak = 0
                    arrowBaked = navTargetArrowBake(badges)
                    arrowBuffer = nextBuffer
                    Log.i(
                        TAG_NAV_SPHERE,
                        "NAV: 目标箭头重建 条数=${badges.size} 缓冲=$nextBuffer",
                    )
                } else {
                    // 失败时**不**记账：签名保持旧值，冷却结束后会自动重试同一份内容。
                    // 旧写法失败也不记账 ⇒ 每帧重试 60 次（BUG-0047 的日志风暴）
                    noteMeshReplaceFailure()
                }
            }
        }

        // ---- 光点 ----
        val markers = state.targetMarkers
        val detour = state.detourWaypoint
        // 步长按**当前角速率**定档：慢时 0.10°（洞里居中），快时放大到 1.00°（重建频率 ≤ 12.5 次/秒）
        val dotQuantum = navDotBakeQuantumDegrees(updateDotDriftRate(markers))
        when (navTargetDotRibbonRefresh(dotBaked, markers, detour, dotQuantum)) {
            RibbonRefresh.KEEP -> Unit
            RibbonRefresh.HIDE -> {
                dotBaked = null
                Log.i(TAG_NAV_SPHERE, "NAV: 目标光点隐藏（没有目标）")
            }
            RibbonRefresh.REBUILD -> if (meshReplaceAllowed()) {
                // 虚拟目标与光点共用这一份网格与同一个层旋转：两者的连线必须落在同基上，
                // 分开两份网格就多一次"两层错位"的机会（2026-12-14 需求 2）。
                val ribbons =
                    navTargetDotRibbons(markers) +
                        navDetourRibbons(detour, navLinkTargetOf(markers))
                val replaced =
                    runCatching {
                            dotsMesh.replaceWithMeshModel(
                                coloredRibbonMeshModel(ribbons),
                                unitSphereBoundingBox(),
                            )
                        }
                        .onFailure { logThrottled("NAV: 目标光点网格替换失败 -> ${it.message}") }
                        .getOrDefault(false)
                if (replaced) {
                    meshFailureStreak = 0
                    dotBaked = navTargetDotBake(markers, detour)
                    dotRebuildCount++
                    Log.i(
                        TAG_NAV_SPHERE,
                        "NAV: 目标光点重建 个数=${markers.size} 步长=${"%.2f".format(dotQuantum)}° " +
                            "角速率=${"%.2f".format(dotDriftRateDegreesPerSecond)}°/s",
                    )
                } else {
                    // 同箭头：失败不记账，冷却后重试；绝不每帧重试
                    noteMeshReplaceFailure()
                }
            }
        }
        logDotBakeDrift(markers)

        // ---- 可见范围预览圆 ----
        if (state.targetVisiblePreviewActive && meshReplaceAllowed()) {
            val key = Math.round(state.targetVisibleHalfAngleDegrees * 2f)
            if (key != previewHalfAngleKey) {
                val replaced =
                    runCatching {
                            previewMesh.replaceWithMeshModel(
                                coloredRibbonMeshModel(
                                    navTargetVisibleRingRibbons(state.targetVisibleHalfAngleDegrees),
                                ),
                                unitSphereBoundingBox(),
                            )
                        }
                        .onFailure { logThrottled("NAV: 可见范围预览圆重建失败 -> ${it.message}") }
                        .getOrDefault(false)
                if (replaced) {
                    meshFailureStreak = 0
                    previewHalfAngleKey = key
                    Log.i(
                        TAG_NAV_SPHERE,
                        "NAV: 可见范围预览圆 半角=${"%.1f".format(state.targetVisibleHalfAngleDegrees)}°",
                    )
                } else {
                    noteMeshReplaceFailure()
                }
            }
        }
    }

    /**
     * 估"目标方位在天球里的角速率"（度/秒，一阶低通）。
     *
     * 只用来给光点重建步长定档：慢时步长 0.10°（求洞里居中），快时放大步长把重建频率
     * 压到 [NAV_DOT_REBUILD_MIN_INTERVAL_SECONDS] 的倒数以下（求帧预算）。
     *
     * 用**相邻两帧**的方向差除以时间差来估，而不是"与上一次烘焙比" ——
     * 后者总是小于当前步长，估不出真实速率。
     *
     * @param markers 这一帧的目标；空集时保留上一次读数（这一帧本来就要走"隐藏"分支）
     * @return 平滑后的角速率（度/秒）
     */
    private fun updateDotDriftRate(markers: List<NavTargetMarker>): Float {
        val reference = markers.firstOrNull()?.directionSky?.normalized()
        if (reference == null || reference.lengthSquared() < 0.5f) return dotDriftRateDegreesPerSecond
        val now = System.nanoTime()
        val previous = dotRatePreviousDirection
        val previousNanos = dotRatePreviousNanos
        if (previous != null && previousNanos != 0L) {
            val elapsedSeconds = (now - previousNanos) / 1_000_000_000f
            if (elapsedSeconds > 1e-4f) {
                val moved = navTargetSeparationDegrees(previous, reference)
                val instantaneous = moved / elapsedSeconds
                // 一阶低通：单帧抖动不该把步长一下顶到上限（0.3 = 约 3 帧跟上真实速率）
                dotDriftRateDegreesPerSecond = dotDriftRateDegreesPerSecond * 0.7f + instantaneous * 0.3f
            }
        }
        dotRatePreviousDirection = reference
        dotRatePreviousNanos = now
        return dotDriftRateDegreesPerSecond
    }

    /**
     * 光点网格「烘进网格的方位 vs 这一帧的真方位」探针（≤1 s 一行，超阈值才打）。
     *
     * ## 为什么需要它
     *
     * 光点的顶点烘死在天球坐标里（实体只乘 `targetSkyRotation`），所以**只有重建才能改方位**。
     * 而船一移动，锁定的天体在天球里的方位就跟着变 —— 网格里的方位会**落后**于这一帧的真值，
     * 画面上的光点因此越飞越偏（2026-12-14 实测：超巡 32 s 落后 71.9°）。
     * 这个落后量没有任何别的观察点：`NavSphereProbe` 用的是这一帧的活数据（永远算得出 0.00°），
     * `nav status` 同理 —— 只有这里能看见"网格里那份旧方位"。
     *
     * 判据：落后量应始终 ≤ 这一帧的量化步长，超过 [DOT_DRIFT_LOG_THRESHOLD_DEGREES] 才打一行。
     *
     * @param markers 这一帧的目标（与网格里那份同 id 比对）
     */
    private fun logDotBakeDrift(markers: List<NavTargetMarker>) {
        val baked = dotBaked ?: return
        if (markers.isEmpty()) return
        var worst = 0f
        markers.forEach { marker ->
            val bakedMarker = baked.markers.firstOrNull { it.id == marker.id } ?: return@forEach
            val live = marker.directionSky.normalized()
            if (live.lengthSquared() < 0.5f) return@forEach
            val drift = navTargetSeparationDegrees(bakedMarker.directionSky, live)
            if (drift > worst) worst = drift
        }
        if (worst < DOT_DRIFT_LOG_THRESHOLD_DEGREES) return
        val now = System.nanoTime()
        if (dotDriftLogNanos != 0L && now - dotDriftLogNanos < DOT_DRIFT_LOG_INTERVAL_NANOS) return
        dotDriftLogNanos = now
        Log.i(
            TAG_NAV_SPHERE,
            "NAV: 光点烘焙漂移=${"%.2f".format(worst)}°（网格里的方位 vs 这一帧的真方位；" +
                "角速率=${"%.2f".format(dotDriftRateDegreesPerSecond)}°/s 重建=累计 $dotRebuildCount 次）",
        )
    }

    /**
     * 网格替换是否允许**现在**尝试。
     *
     * 上一次失败之后会进入一小段冷却（[MESH_REPLACE_RETRY_COOLDOWN_NANOS]）。
     * 这一条把"失败了就每帧重试"堵死：60 Hz 的重试是 BUG-0047 里 3,540 行日志的直接来源，
     * 而每帧重试既救不回来，又把渲染线程的预算吃光。
     */
    private fun meshReplaceAllowed(): Boolean = System.nanoTime() >= meshReplaceNotBeforeNanos

    /** 记一次网格替换失败：开冷却（失败只在冷却结束后重试，签名保持旧值以便"重试同一份内容"）。 */
    private fun noteMeshReplaceFailure() {
        meshReplaceNotBeforeNanos = System.nanoTime() + MESH_REPLACE_RETRY_COOLDOWN_NANOS
    }

    /**
     * 网格替换失败的日志按"连续失败段"节流：只在每段第一次打。
     *
     * 旧的每帧一条会在几秒内刷出几千行（BUG-0047 的取证就靠那 3,540 行），
     * 把真正有用的日志冲掉。
     */
    private fun logThrottled(message: String) {
        if (meshFailureStreak == 0) Log.w(TAG_NAV_SPHERE, message)
        meshFailureStreak++
        if (meshFailureStreak == MESH_FAILURE_STREAK_LOG_LIMIT) {
            Log.w(TAG_NAV_SPHERE, "NAV: 网格替换连续失败已超过 $MESH_FAILURE_STREAK_LOG_LIMIT 次，后续同类失败不再逐条打印")
        }
    }

    /**
     * 写可见性（幂等；实现见同包的 [VisibilityGate]）。
     *
     * 抽出到单独文件是因为锁定读数的那个面片也要用同一套"只在变化时写 + 写整棵子树"，
     * 两处各写一份必然有一处漏掉 `setSubtreeModelVisible`。
     */

    companion object {

        /** 准星颜色：领域层的 [NAV_RETICLE_COLOR]（与锁定读数的文字同色）。 */
        private val RETICLE_COLOR =
            Color4(NAV_RETICLE_COLOR.red, NAV_RETICLE_COLOR.green, NAV_RETICLE_COLOR.blue, 1f)

        /** 逃逸圈在锥外的颜色：压暗的黄，表示"边界，但船头还没对上"。 */
        private val RING_IDLE_COLOR = Color4(0.62f, 0.50f, 0.16f, 1f)

        /** 逃逸圈在锥内的颜色：亮黄，与准星同色 —— 一眼看出"对上了"。 */
        private val RING_ALIGNED_COLOR =
            Color4(NAV_RETICLE_COLOR.red, NAV_RETICLE_COLOR.green, NAV_RETICLE_COLOR.blue, 1f)

        /**
         * 建三个实体并挂进场景。
         *
         * @param content 场景内容容器（与 HUD 同一个根：导航球不属于任何一扇窗）
         * @param initialRadiusM 初始球半径（米），之后由设置驱动
         * @param readout 准星右侧的锁定读数层（组合根建好；`null` = 读数不显示）
         * @param hint 准星下方的跃迁提示层（组合根建好；`null` = 提示不显示）
         * @return 句柄；任一网格 / 材质建不出来时返回 `null`（整层不显示，不影响飞行）
         */
        fun attach(
            content: SpatialViewContent,
            initialRadiusM: Float,
            readout: NavTargetReadoutQuad? = null,
            hint: NavWarpHintQuad? = null,
        ): NavSphereRig? =
            runCatching {
                    val reticleMesh = MeshResource.createWithMeshModel(
                        ribbonMeshModel(NavSphereGeometry.reticleRibbons()),
                        unitSphereBoundingBox(),
                        "NavSphereReticle",
                    )
                    val ringMesh = MeshResource.createWithMeshModel(
                        ribbonMeshModel(NavSphereGeometry.ringRibbons(Vec3.UP, INITIAL_ESCAPE_HALF_ANGLE_DEGREES)),
                        unitSphereBoundingBox(),
                        "NavSphereEscapeRing",
                    )
                    val reticleMaterial = createLineMaterial(RETICLE_COLOR)
                    val ringMaterial = createLineMaterial(RING_IDLE_COLOR)
                    // 目标标记（箭头 / 光点 / 预览圆）共用一份**白色**基色材质：
                    // 亮度全部来自顶点色，所以不必为 6 档亮度建 6 份材质。
                    val targetMaterial = createLineMaterial(Color4(1f, 1f, 1f, 1f))
                    val placeholder = navTargetPlaceholderRibbons()
                    // 箭头双缓冲：两份网格从同一份占位内容起家，之后各烘各的（见 arrowBuffer）
                    val arrowMeshes =
                        List(ARROW_BUFFER_COUNT) { index ->
                            MeshResource.createWithMeshModel(
                                coloredRibbonMeshModel(placeholder),
                                unitSphereBoundingBox(),
                                "NavSphereTargetArrows#$index",
                            )
                        }
                    val dotsMesh = MeshResource.createWithMeshModel(
                        coloredRibbonMeshModel(placeholder),
                        unitSphereBoundingBox(),
                        "NavSphereTargetDots",
                    )
                    val previewMesh = MeshResource.createWithMeshModel(
                        coloredRibbonMeshModel(placeholder),
                        unitSphereBoundingBox(),
                        "NavSphereTargetVisiblePreview",
                    )
                    val reticle = ModelEntity(mesh = reticleMesh, material = reticleMaterial).apply {
                        setName("NavSphereReticle")
                    }
                    val ring = ModelEntity(mesh = ringMesh, material = ringMaterial).apply {
                        setName("NavSphereEscapeRing")
                    }
                    val arrows = arrowMeshes.mapIndexed { index, mesh ->
                        ModelEntity(mesh = mesh, material = targetMaterial).apply {
                            setName("NavSphereTargetArrows#$index")
                        }
                    }
                    val dots = ModelEntity(mesh = dotsMesh, material = targetMaterial).apply {
                        setName("NavSphereTargetDots")
                    }
                    val preview = ModelEntity(mesh = previewMesh, material = targetMaterial).apply {
                        setName("NavSphereTargetVisiblePreview")
                    }
                    // `arrows` 是双缓冲的两份实体，要摊平后再逐个挂进场景
                    // 锚点模型不在这里：它是 GLB，由 `startAnchorModelLoad` 异步落位
                    (listOf(reticle, ring, dots, preview) + arrows).forEach { entity ->
                        entity.transform()?.setScaleVector(Vector3(1f, 1f, 1f))
                        setVisibleInitial(entity, false)
                        content.addRoomEntity(entity)
                    }
                    Log.i(
                        TAG_NAV_SPHERE,
                        "NAV: 导航球已建立（准星 4 条 / 逃逸圈 ${NavSphereGeometry.ringRibbonCount()} 段 / " +
                            "标定物=GLB（加载中）/ 目标标记 3 层，半径 " +
                            "${"%.2f".format(NavSphereSpec.clampRadius(initialRadiusM))} m）",
                    )
                    NavSphereRig(
                        reticle = reticle,
                        reticleMaterial = reticleMaterial,
                        reticleMesh = reticleMesh,
                        ring = ring,
                        ringMaterial = ringMaterial,
                        ringMesh = ringMesh,
                        arrows = arrows,
                        arrowsMeshes = arrowMeshes,
                        dots = dots,
                        dotsMesh = dotsMesh,
                        preview = preview,
                        previewMesh = previewMesh,
                        targetMaterial = targetMaterial,
                        readout = readout,
                        hint = hint,
                    ).also { rig -> rig.startAnchorModelLoad(content) }
                }
                .onFailure { Log.w(TAG_NAV_SPHERE, "NAV: 导航球建立失败（整层不显示）-> ${it.message}") }
                .getOrNull()

        /** 建出来先全隐藏：第一帧 [render] 会按真实状态点亮，避免在原点闪一下。 */
        private fun setVisibleInitial(entity: ModelEntity, visible: Boolean) {
            runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
        }

        /**
         * 球面线条材质：无光照 + 加法混合 + 不写深度 + **不测深度** + 双面 + 关色调映射。
         *
         * 与 HUD 线材质的差别只有**基色**（这里是黄），以及没有贴图 ——
         * 线的亮度完全由基色决定，换色就是换一个 `Color4`。
         *
         * `setDepthTest(false)` 的理由与代价见类文件头「为什么连深度测试也关掉」：
         * 球面在舷窗窗面之后时，测深度会让窗孔内那份被窗面挡掉，可见性被迫分裂成
         * 房间侧 / 窗外侧两条渲染路径（BUG-0047 的闪烁根因）。
         */
        private fun createLineMaterial(color: Color4): UnlitMaterial =
            UnlitMaterial.create(BlendingMode.ADD).apply {
                setBaseColor(color)
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setDepthTest(false)
                setApplyToneMapping(false)
            }

        /** 初始虚线圈的半角（度）：与 `SurfaceProximity` 的设定一致，避免首帧出现一个怪圈。 */
        private const val INITIAL_ESCAPE_HALF_ANGLE_DEGREES = 30.0f

        /**
         * 箭头网格的**缓冲份数**。
         *
         * 2 = 双缓冲：一份显示、一份烘焙。少了就是"改写正在画的那份"（BUG-0047），
         * 多一份也没有用（每次只换一页）。
         */
        private const val ARROW_BUFFER_COUNT = 2

        /** 连续失败日志的上限：超过它就不再逐条打印（只打一次"后续同类失败不再逐条打印"）。 */
        private const val MESH_FAILURE_STREAK_LOG_LIMIT = 5

        /**
         * 网格替换失败后的重试冷却（纳秒）。
         *
         * 500 ms：失败多半是资源问题，等这么久足够让"每帧 60 次"降到"每秒 2 次"，
         * 又不会让一次瞬时失败看起来像永久消失。
         */
        private const val MESH_REPLACE_RETRY_COOLDOWN_NANOS = 500_000_000L

        /**
         * 光点烘焙漂移探针的打印阈值（度）。
         *
         * 0.30° = 准星洞口判定阈值（BUG-0190 用的就是它）：光点外半径只有 1.2°，
         * 落后超过它就"看着不在洞里"了；而按角速率定档的步长在慢速段只有 0.10°，
         * 于是"该重建没重建"一定会越过这条线。
         */
        private const val DOT_DRIFT_LOG_THRESHOLD_DEGREES = 0.30f

        /** 光点烘焙漂移探针的最小打印间隔（纳秒）：1 s 一行，飞行时不会刷屏。 */
        private const val DOT_DRIFT_LOG_INTERVAL_NANOS = 1_000_000_000L
    }
}

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_NAV_SPHERE = "SpaceTraveler"

/** 指向实体变换组件；`null` = 平台没给（实体没建成）。 */
private fun ModelEntity.transform(): TransformComponent? = components[TransformComponent::class.java]

/** 本项目姿态 → SDK 四元数（分量顺序一致，逐分量搬运；见 `FlightQuat` 的约定）。 */
private fun FlightQuat.toSdkQuat(): Quat = Quat(x, y, z, w)

