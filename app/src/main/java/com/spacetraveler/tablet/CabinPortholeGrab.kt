package com.spacetraveler.tablet

import android.util.Log
import com.pico.spatial.core.math.Quat
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.interaction.GRAB_HAND_RADIUS_M
import com.spacetraveler.interaction.GRAB_SHELL_SLACK_M
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabHold
import com.spacetraveler.interaction.GrabMode
import com.spacetraveler.interaction.GrabOffer
import com.spacetraveler.interaction.GrabProbe
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.SnapFootprint
import com.spacetraveler.window.render.WallSnap
import com.spacetraveler.window.render.nearGrip
import com.spacetraveler.window.render.autoSnapTarget
import com.spacetraveler.window.render.portholeFrameShellsOf
import com.spacetraveler.window.render.portholeGlassShellOf
import com.spacetraveler.window.render.slideDeltaOnPlane
import com.spacetraveler.window.render.wallPortholeAtGaze
import com.spacetraveler.window.render.windowGrabShapeOf
import com.spacetraveler.window.session.PortholeEditSession
import com.spacetraveler.window.session.WindowAttachResult
import com.spacetraveler.window.session.WindowMoveResult
import com.spacetraveler.window.session.regionPolygons
import com.spacetraveler.window.shape.Point2
import java.util.Locale

/**
 * 舷窗的**抓握适配层**（用户 2026-12-07 抓握规范 R5.4）。
 *
 * ## 两个部位、两种语义
 *
 * | 部位 | 语义 | 抓着的时候 | 松手 |
 * | --- | --- | --- | --- |
 * | 玻璃 `porthole.glass` | 即时 | 沿**当前那面墙**平移（[PortholeEditSession.moveWindow]） | 停在原地 |
 * | 外边框 `porthole` | 自锁定 3 s | 原位保留透视，移走后整窗跟手 | 实测网格按窗形三点支撑，普通平面按原距离和角度吸附 |
 *
 * 贴墙时可注视玻璃或边框后保持掐捏，无需把手伸进墙面。按下沿锁定手和部位，
 * 玻璃要求同手同窗 1 s 内松开再捏才沿墙滑动，外框沿用 3 s 取下计时。近场握拳仍走原判定。
 *
 * ## 为什么玻璃只在吸附态可用
 *
 * 玻璃的语义是"在墙上挪一挪"。窗已经悬浮时它没有"当前墙"可沿，抓着玻璃只能得到
 * 一个不知道该往哪动的结果；这时要移动整扇窗必须走外边框的自锁定抓握（3 s 确认），
 * 与"取下一扇窗"是同一件后果不可逆的事。
 *
 * ## 为什么拖动只写渲染位姿、不写注册表
 *
 * 注册表每变一次，`PortholeScene.sync` 都要重算这扇窗的轮廓 / 边框 / 窗面；60 Hz 下
 * 那是每秒几十次网格重写。拖动期间只有"在哪、朝哪"变了，改 `root` 变换就够
 * （见 `PortholeVisual.setGrabPose`）。注册表只在两个时刻写：取下那一帧（`host = null`，
 * 窗面由此切成玻璃）与松手那一帧（吸附成功写 `host`，失败写空中坐标系）。
 *
 * ## 数据来源
 *
 * 全部由构造参数注入：注册表快照、本次扫描的承载面、编辑会话、位姿写入。
 * 本类不 import 平台 SDK 的 ECS 类型，所以整段拖动能在 JVM 用例里重放。
 *
 * @param records 注册表快照（每帧取一次；只读）
 * @param surfaces 本次房间扫描的承载面（顺序与 `RoomSurfaceSet` 一致）
 * @param session 舷窗编辑会话（唯一写注册表的入口）
 * @param applyPose 把拖动位姿写给渲染层；`null` 位姿 = 清掉覆盖、按锚点重摆
 */
class CabinPortholeGrab(
    private val records: () -> List<PortholeRecord>,
    private val surfaces: () -> List<HostSurface>,
    private val session: PortholeEditSession,
    private val applyPose: (Long, Vec3?, Quat?) -> Unit,
) {

    /**
     * 悬浮窗的**空中坐标系**（id → 坐标系）。
     *
     * 交给 `PortholeScene.detachedFrames`：场景重建（房间重扫）后悬浮窗仍能落在原处。
     * 按"松手时窗心 + 当时的朝向"反解，所以重建后的位姿与松手那一刻一致。
     */
    val detachedFrames: MutableMap<Long, PlaneFrame> = LinkedHashMap()

    /** 抓握状态机（两种语义共用；语义来自 `GrabCatalog`）。 */
    var showGuides: (List<HostSurface>, HostSurface?, PlaneFrame?) -> Unit = { _, _, _ -> }
    private var movingPlane = false
    private var stillMounted = false
    private var sliding = false
    private var sourceRecord: PortholeRecord? = null
    private var grabPolygons = emptyList<List<Point2>>()

    private fun alignedFrame(snap: WallSnap, frame: PlaneFrame): PlaneFrame {
        val wall = snap.surface.frame
        return wall.copy(originM = wall.toWorld(snap.planeAnchor - startAnchor),
            halfWidthM = frame.halfWidthM, halfHeightM = frame.halfHeightM)
    }

    private fun targets(): List<HostSurface> = buildList {
        val host = session.primary()?.host
        if (!movingPlane && host?.spatialFrame != null) {
            add(HostSurface(com.spacetraveler.window.render.SurfaceKind.FRONT, host.spatialFrame, host))
        }
        addAll(surfaces().filter { it.isWall })
    }

    private val hold = GrabHold()

    /** 所有窗框共用一个部位 id，蓄力时还要区分具体哪一扇窗。 */
    private var chargingId: Long? = null

    /** 只在按下时选窗和部位。持续掐捏期间即便视线或另一只手移到别处也不会换目标。 */
    private data class WallPinch(
        val side: HandSide, val target: PortholeHit, val startedAt: Double, val hitM: Vec3, val preparing: Boolean,
    )

    private var prepared: WallPinch? = null
    private var wallPinch: WallPinch? = null
    val pinchSide: HandSide? get() = wallPinch?.side

    /** 如实复用窗框和玻璃命中，不进入双捏准备态。 */
    internal fun gazeDistance(originM: Vec3, direction: Vec3): Float? =
        wallPortholeAtGaze(records(), session.knownSurfaces.ifEmpty { surfaces() }, originM, direction)?.distanceM

    fun beginWallPinch(side: HandSide, originM: Vec3, direction: Vec3, nowSeconds: Double): Boolean {
        if (wallPinch != null || activePartId() != null) return false
        val previous = prepared
        prepared = null
        val hit = wallPortholeAtGaze(records(), session.knownSurfaces.ifEmpty { surfaces() }, originM, direction) ?: return false
        val part = if (hit.glass) GrabCatalog.portholeGlass else GrabCatalog.porthole
        val second = previous != null && previous.side == side && previous.target.id == hit.id &&
            nowSeconds - previous.startedAt in 0.0..DOUBLE_PINCH_SECONDS
        wallPinch = WallPinch(side, PortholeHit(hit.id, part.id, 0f), nowSeconds, originM + direction * hit.distanceM,
            preparing = hit.glass && !second)
        if (hit.glass) Log.i(TAG_PORTHOLE_GRAB, "PORTHOLE-GRAB: 玻璃 #${hit.id} ${if (second) "二次掐捏" else "首次预备"}")
        return true
    }

    /** 当前抓住的那扇窗；`null` = 没抓。 */
    private var grabbedId: Long? = null
    val holdingWindow: Boolean get() = grabbedId != null

    /** 当前抓住的部位 id（`porthole.glass` / `porthole`）。 */
    private var grabbedPartId: String? = null

    /** 玻璃拖动上一帧的手位置（米）：位移按"帧间增量"累加，抓住瞬间不会跳一下。 */
    private var lastHandM: Vec3? = null

    /** 手到抓点是固定的世界偏移（隔空触及距离或近场校准量），抓点到窗心则跟窗一起转。 */
    private var handToPivotM = Vec3.ZERO
    private var pivotToCenterLocalM = Vec3.ZERO

    /** 外边框拖动：抓住那一刻的手腕姿态（算相对旋转用）。 */
    private var startHandQuat: FlightQuat? = null

    /** 外边框拖动：抓住那一刻的窗面坐标系（起点朝向 + 半尺寸）。 */
    private var startFrame: PlaneFrame? = null

    /** 外边框拖动：抓住那一刻窗心在平面坐标里的重心（反解空中坐标系用）。 */
    private var startAnchor: Point2 = Point2(0f, 0f)

    /** 外边框拖动：本帧的窗心（米）。松手吸附判据用它，不重新从记录里推。 */
    private var dragCenterM: Vec3? = null

    /** 外边框拖动：本帧的窗面朝向（局部 → 世界）。 */
    private var dragRotation: FlightQuat? = null

    /** 上一帧指到的部位（日志节流用）。 */
    private var lastAimedKey: String? = null

    /** 握拳未命中的限频取证（BUG-0305：只在命中时打日志，等于没有证据）。 */
    private val probe = GrabProbe(tag = TAG_PORTHOLE_GRAB)

    /** 本帧**最近**那扇窗：距离（米）与它的命中门槛（米）。`NaN` = 场景里没有可判的窗。 */
    private var nearestGapM: Float = Float.NaN

    /** 最近那扇窗的命中门槛（米）：`gap <= 它` 才算贴到。 */
    private var nearestReachM: Float = Float.NaN

    /** 最近那扇窗的人读名（`#3 外边框`）。 */
    private var nearestLabel: String = "没有可判的窗"

    /** 最近那个部位的 id（影子仲裁用；`null` = 没有可判的窗）。 */
    private var nearestPartId: String? = null

    /** 本帧判定真正用过的壳（与命中判据同一份几何）；空表 = 本帧没判中。 */
    private var lastHitShells: List<GrabShell> = emptyList()

    /** [lastHitShells] 所属的部位 id。 */
    private var lastHitPartId: String? = null

    /**
     * 一帧的对外结果。
     *
     * @param grabbedPartId 本帧抓住的部位（`null` = 没抓）
     * @param grabbedPortholeId 本帧抓住的舷窗 id
     * @param justGrabbed 本帧刚抓住（用于日志与"停掉别的动画"）
     * @param justReleased 本帧刚松手
     * @param progress 自锁定进度 `0..1`
     */
    data class Step(
        val grabbedPartId: String? = null,
        val grabbedPortholeId: Long? = null,
        val justGrabbed: Boolean = false,
        val justReleased: Boolean = false,
        val progress: Float = 0f,
    )

    /**
     * 推进一帧。
     *
     * @param handM 手（掌心）位置（Stage 米）；`null` = 没有手部数据（模拟器）
     * @param handQuat 手腕姿态（局部 → 世界）；`null` = 不做旋转，只跟位置
     * @param fistHeld 是否保持握拳
     * @param nowSeconds 单调时钟（秒）
     */
    /**
     * 按部位的房间平移。玻璃和外边框可以各有一份。`null` = 都不平移。
     *
     * 只改命中用的点。拖动是帧间差值，同一常数在两帧里减掉后抵消，不必再改跟手。
     */
    var handAdjust: ((String, Vec3) -> Vec3)? = null

    fun update(
        handM: Vec3?,
        handQuat: FlightQuat?,
        fistHeld: Boolean,
        nowSeconds: Double,
        ownerPartId: String? = null,
        pinching: Boolean = false,
    ): Step {
        if (fistHeld || ownerPartId != null || prepared?.let { nowSeconds - it.startedAt !in 0.0..DOUBLE_PINCH_SECONDS } == true) {
            prepared = null
        }
        val capture = wallPinch
        if (capture?.preparing == true) {
            val valid = !fistHeld && ownerPartId == null && handM != null &&
                nowSeconds - capture.startedAt in 0.0..DOUBLE_PINCH_SECONDS &&
                records().any { it.id == capture.target.id && it.isAttachedToWall }
            if (valid && !pinching) prepared = capture
            if (!pinching || !valid) wallPinch = null
            return Step()
        }
        val hit = if (capture == null) {
            handM?.let { hitTest(it) }
        } else {
            val target = capture.target
            // 取框后窗会主动脱墙，只有起抓前才要求仍吸附。丢手或目标被删则结束。
            val valid = pinching && handM != null && (ownerPartId == null || ownerPartId == target.partId) &&
                records().any {
                    it.id == target.id && (it.isAttachedToWall || grabbedId == it.id ||
                        (!it.isVirtual && it.host?.spatialFrame != null))
                }
            if (!valid) wallPinch = null
            target.takeIf { valid }
        }
        // 过滤短促点击造成的玻璃抖动，外框仍由 GrabHold 计满原有的 3 秒。
        val held = if (capture == null) fistHeld else hit != null
        if (hit?.key != lastAimedKey) {
            lastAimedKey = hit?.key
            if (hit != null) {
                val source = if (capture == null) "手贴到" else "注视掐捏"
                Log.i(TAG_PORTHOLE_GRAB, "PORTHOLE-GRAB: $source #${hit.id} 的${hit.label()}")
            }
        }
        // 握拳但没贴到：留下"手在哪、最近的窗差多少、门槛是多少"（BUG-0305 的取证能力）。
        // 没有这一行时，"坐标口径错"与"没伸手"在日志上完全一样。
        if (fistHeld && hit == null) {
            probe.take(nowSeconds) {
                if (handM == null) {
                    GrabProbe.noHandLine(targetLabel = "舷窗", frameCount = 0)
                } else if (nearestGapM.isNaN()) {
                    "握拳但场景里没有可判的舷窗（注册表 ${records().size} 扇 / 承载面 ${surfaces().size} 面）"
                } else {
                    GrabProbe.missLine(
                        handM = handM,
                        targetLabel = nearestLabel,
                        gapM = nearestGapM,
                        reachM = nearestReachM,
                    )
                }
            }?.let { Log.i(TAG_PORTHOLE_GRAB, it) }
        } else if (hit != null || !fistHeld) {
            probe.reset()
        }
        // 切窗时上一帧的占用仍属于本模块，不能把它当成别人的抓握而让新窗漏亮一帧。
        val switchedWindow = chargingId != null && chargingId != hit?.id
        if (switchedWindow) hold.release()
        val otherOwner = ownerPartId?.takeUnless { switchedWindow && it == GrabCatalog.porthole.id }
        val state = hold.update(hit?.partId, held, nowSeconds, otherOwner, handM)
        chargingId = if (state.phase == GrabHold.Phase.CHARGING) hit?.id else null
        val wasGrabbing = grabbedId != null
        var justGrabbed = false
        when (state.phase) {
            GrabHold.Phase.GRABBED -> {
                if (!wasGrabbing) {
                    val heldPartId = state.partId
                    if (heldPartId == null || hit == null) {
                        // 状态机已判"抓住"但拿不到具体那扇窗：直接放掉，不要留下半抓状态
                        hold.release()
                        clearGrab()
                    } else {
                        beginGrab(hit.id, heldPartId, handM, handQuat)
                        justGrabbed = true
                    }
                }
                grabbedId?.let { drag(it, handM, handQuat) }
            }
            GrabHold.Phase.IDLE,
            GrabHold.Phase.CHARGING,
            -> if (wasGrabbing) release()
        }
        return Step(
            grabbedPartId = grabbedPartId,
            grabbedPortholeId = grabbedId,
            justGrabbed = justGrabbed,
            justReleased = wasGrabbing && grabbedId == null,
            progress = state.progress,
        )
    }

    /** 立即松手（切 Stage / 释放装配 / 调试指令）。走的与自然松手同一条路径。 */
    fun release() {
        prepared = null
        wallPinch = null
        chargingId = null
        val id = grabbedId
        val partId = grabbedPartId
        hold.release()
        if (id != null && partId == GrabCatalog.porthole.id) settleFrame(id)
        Log.i(TAG_PORTHOLE_GRAB, "PORTHOLE-GRAB: 松手 #${id ?: "—"}")
        clearGrab()
    }

    val charge: GrabHold.Charge? get() = hold.charge

    /** 近场蓄力复用本帧命中壳，隔空蓄力按掐捏锁定的窗取框，拖动时按预览姿态重算。 */
    fun activeShell(): GrabShell? {
        if (chargingId != null && wallPinch == null) return lastHitShells.singleOrNull()
        val id = grabbedId ?: chargingId ?: return null
        val record = records().firstOrNull { it.id == id } ?: sourceRecord ?: return null
        val start = startFrame
        val center = dragCenterM
        val frame = if (grabbedPartId == GrabCatalog.porthole.id && start != null && center != null) {
            detachedFrameOf(start, startAnchor, center, dragRotation ?: quatOf(start))
        } else frameOf(record) ?: return null
        val shape = windowGrabShapeOf(record, frame) ?: return null
        return if (grabbedPartId == GrabCatalog.portholeGlass.id) portholeGlassShellOf(shape, frame)
        else portholeFrameShellsOf(shape, frame)
    }

    fun activePartId(): String? = hold.state().partId ?: grabbedPartId

    /**
     * 本帧判定真正用过的壳（`grab volume on` 的可视化层只读）。
     *
     * @param partId 部位 id；与 [lastHitPartId] 不一致时返回空表
     */
    fun debugShells(partId: String?): List<GrabShell> =
        if (partId != null && partId == lastHitPartId) lastHitShells else emptyList()

    /**
     * 标点用的壳（玻璃一个盒，外边框四段）。
     *
     * 取注册表里第一扇：房间平移是按部位存的，不是按每一扇窗存的。
     * 还没有窗时返回 `null`，标点侧这帧不画点。
     *
     * @param partId `porthole.glass` 或 `porthole`
     */
    fun calibrationShell(partId: String): GrabShell? {
        val record = records().firstOrNull() ?: return null
        val recordFrame = frameOf(record) ?: return null
        val shape = windowGrabShapeOf(record, recordFrame) ?: return null
        return when (partId) {
            GrabCatalog.portholeGlass.id -> portholeGlassShellOf(shape, recordFrame)
            GrabCatalog.porthole.id -> portholeFrameShellsOf(shape, recordFrame)
            else -> null
        }
    }

    /**
     * 影子仲裁候选（`docs/design/interaction-arbitration.md` §8 P0）：只读本帧最近那个，
     * 不推进状态机；没有可判的窗时为 `null`。
     */
    fun snapshotOffer(): GrabOffer? {
        val id = nearestPartId ?: return null
        val gap = nearestGapM
        if (gap.isNaN()) return null
        return GrabOffer(
            partId = id,
            moduleId = MODULE_ID,
            gapM = gap,
            insideReach = gap <= REACH_M,
        )
    }

    /** 一行读数（`porthole status` 追加）。 */
    fun statusLine(): String {
        val state = hold.state()
        val mode =
            when (state.mode) {
                GrabMode.INSTANT -> "即时"
                GrabMode.SELF_LOCKING -> "自锁定"
                null -> "—"
            }
        return "舷窗抓握=${state.phase.name} 语义=$mode 目标=${state.partId ?: "—"} " +
            "进度=${String.format(Locale.US, "%.0f%%", state.progress * 100f)} 悬浮窗=${detachedFrames.size}"
    }

    // ────────────────────────── 抓握生命周期 ──────────────────────────

    /** 抓住只记起点。已贴墙的真窗要等离开原位才摘下，保留原有开孔和透视。 */
    private fun beginGrab(id: Long, partId: String, handM: Vec3?, handQuat: FlightQuat?) {
        val record = records().firstOrNull { it.id == id } ?: return
        val frame = frameOf(record) ?: return
        sourceRecord = record
        grabPolygons = regionPolygons(record)
        grabbedId = id
        grabbedPartId = partId
        lastHandM = handM
        if (partId != GrabCatalog.porthole.id) {
            Log.i(TAG_PORTHOLE_GRAB, "PORTHOLE-GRAB: 抓住玻璃 #$id（即时抓握，只能沿当前墙面滑动）")
            return
        }
        val center = frame.toWorld(record.anchor)
        startFrame = frame
        startAnchor = record.anchor
        startHandQuat = handQuat
        val rotation = quatOf(frame)
        dragRotation = rotation
        dragCenterM = center
        val hand = handM ?: center
        val pivot = wallPinch?.hitM ?: handAdjust?.invoke(partId, hand) ?: hand
        handToPivotM = pivot - hand
        pivotToCenterLocalM = rotation.conjugate().rotate(center - pivot)
        movingPlane = session.primary()?.id == id
        stillMounted = !movingPlane && record.isAttachedToWall && !record.isVirtual
        if (!stillMounted) {
            applyPose(id, center, rotation.toSdkQuat())
            if (!movingPlane) session.detachWindow(id)
        }
        Log.i(TAG_PORTHOLE_GRAB, "PORTHOLE-GRAB: 抓住外边框 #$id 原位透视=$stillMounted")
    }

    /** 抓着的时候每帧做什么（语义分叉都在这里）。 */
    private fun drag(id: Long, handM: Vec3?, handQuat: FlightQuat?) {
        if (grabbedPartId == GrabCatalog.portholeGlass.id) {
            slideGlass(id, handM)
            if (grabbedId != null) {
                val record = records().find { it.id == id } ?: return
                val frame = frameOf(record) ?: return
                val center = frame.toWorld(record.anchor)
                val nearby = surfaces().filter { it.nearGrip(center) }
                showGuides(nearby, nearby.find { it.planeId == record.host?.planeId }, null)
            }
            return
        }
        val hand = handM ?: return
        val rotation = rotationOf(handQuat)
        val center = hand + handToPivotM + rotation.rotate(pivotToCenterLocalM)
        val frame = startFrame ?: return
        val floating = detachedFrameOf(frame, startAnchor, center, rotation)
        if (stillMounted) {
            // 8 mm 和约 2° 的死区过滤握拳与追踪抖动。比较的是抓取起点，慢移也能取下。
            val home = frame.toWorld(startAnchor)
            if (center.distanceTo(home) < .008f &&
                Vec3.dot(floating.normalAxis, frame.normalAxis) > .99939f &&
                Vec3.dot(floating.rightAxis, frame.rightAxis) > .99939f) {
                val nearby = targets().filter { it.nearGrip(home) }
                showGuides(nearby, nearby.find { it.planeId == sourceRecord?.host?.planeId }, null)
                return
            }
            applyPose(id, center, rotation.toSdkQuat())
            session.detachWindow(id)
            stillMounted = false
        }
        dragCenterM = center
        dragRotation = rotation
        val all = targets()
        val ready = placement(id, center, floating, all)
        val nearby = all.filter { it === ready?.surface || it.nearGrip(center) }
        showGuides(nearby, ready?.surface, floating.takeIf { movingPlane })
        if (movingPlane) {
            val host = session.primary()?.host ?: return
            records().filter { it.host == host }.forEach {
                applyPose(it.id, floating.toWorld(it.anchor), rotation.toSdkQuat())
            }
        } else applyPose(id, center, rotation.toSdkQuat())
    }

    /**
     * 玻璃：把手的帧间位移投到墙面两轴上，交给 `moveWindow`。
     *
     * 重心出墙时 `moveWindow` 会清 `host`（ADR-0006 D10）；那一帧必须**结束这次抓握**，
     * 否则下一帧还会对着"已经不贴墙"的窗继续滑，玩家看到的是窗在半空中平移。
     */
    private fun slideGlass(id: Long, handM: Vec3?) {
        val hand = handM ?: return
        val previous = lastHandM ?: run {
            lastHandM = hand
            return
        }
        val record = records().firstOrNull { it.id == id } ?: return
        if (record.host == null) {
            Log.i(TAG_PORTHOLE_GRAB, "PORTHOLE-GRAB: #$id 已不贴墙，玻璃抓握结束")
            hold.release()
            clearGrab()
            return
        }
        val frame = frameOf(record) ?: return
        val delta = slideDeltaOnPlane(previous, hand, frame)
        if (!sliding) {
            if (delta.x * delta.x + delta.y * delta.y < .008f * .008f) return
            sliding = true
        }
        if (surfaces().none { it.planeId == record.host.planeId }) {
            session.placeFloating(id, frame.copy(originM = frame.toWorld(delta)))
            hold.release()
            clearGrab()
            return
        }
        lastHandM = hand
        if (delta.x == 0f && delta.y == 0f) return
        when (session.moveWindow(id, delta, recordHistory = false, slidingGlass = true)) {
            WindowMoveResult.MOVED -> Unit
            WindowMoveResult.DETACHED_OUT_OF_WALL -> {
                Log.i(TAG_PORTHOLE_GRAB, "PORTHOLE-GRAB: #$id 重心出墙 → 已脱离墙面，玻璃抓握结束")
                hold.release()
                clearGrab()
            }
            WindowMoveResult.OVERLAPS_PORTHOLE ->
                Log.i(TAG_PORTHOLE_GRAB, "PORTHOLE-GRAB: #$id 会压到另一扇真实窗，这一帧不移动")
            WindowMoveResult.NOT_FOUND -> {
                hold.release()
                clearGrab()
            }
        }
    }

    // 预览和松手看同一批墙、同一窗形。1 m 仅限制蓝色提示范围。
    private fun placement(id: Long, center: Vec3, floating: PlaneFrame, all: List<HostSurface>): WallSnap? =
        autoSnapTarget(center, floating.normalAxis, all, footprint = SnapFootprint(floating, grabPolygons))
            ?.takeIf { movingPlane || session.canAttach(id, it) }

    private fun settleFrame(id: Long) {
        if (stillMounted) return
        val center = dragCenterM ?: return
        val frame = startFrame ?: return
        val rotation = dragRotation ?: quatOf(frame)
        val floating = detachedFrameOf(frame, startAnchor, center, rotation)
        val snap = placement(id, center, floating, targets())
        if (movingPlane) {
            val host = session.primary()?.host ?: return
            records().filter { it.host == host }.forEach { applyPose(it.id, null, null) }
            val target = snap?.let { alignedFrame(it, frame) } ?: floating
            session.movePlane(target)
            return
        }
        if (snap != null) {
            applyPose(id, null, null)
            when (session.attachWindowTo(id, snap)) {
                WindowAttachResult.ATTACHED -> {
                    detachedFrames.remove(id)
                    Log.i(
                        TAG_PORTHOLE_GRAB,
                        String.format(
                            Locale.US,
                            "PORTHOLE-GRAB: #%d 松手自动吸附到墙面=%d（离墙 %.1f cm，夹角 %.1f°）",
                            id,
                            snap.surface.planeId.value,
                            snap.distanceM * 100f,
                            snap.angleDeg,
                        ),
                    )
                    return
                }
                WindowAttachResult.OUT_OF_WALL ->
                    Log.w(TAG_PORTHOLE_GRAB, "PORTHOLE-GRAB: #$id 吸附落点出墙，改为悬浮")
                WindowAttachResult.OVERLAPS_PORTHOLE -> {
                    val source = sourceRecord
                    if (source?.host != null &&
                        session.attachWindowTo(id, source.host, source.anchor) == WindowAttachResult.ATTACHED) return
                }
                WindowAttachResult.NOT_FOUND -> {
                    Log.w(TAG_PORTHOLE_GRAB, "PORTHOLE-GRAB: #$id 已不存在")
                    return
                }
            }
        }
        // 没吸上（或吸附被拒）：留在松手的位置，空中坐标系按"窗心 + 当前朝向"反解
        detachedFrames.remove(id)
        session.placeFloating(id, floating)
        applyPose(id, null, null)
        Log.i(
            TAG_PORTHOLE_GRAB,
            String.format(Locale.US, "PORTHOLE-GRAB: #%d 松手未吸附，留在空中 %s", id, center.describe()),
        )
    }

    /** 清掉"抓在手上"的本地记忆（状态机由 [hold] 自己管）。 */
    private fun clearGrab() {
        wallPinch = null
        movingPlane = false
        stillMounted = false
        sourceRecord = null
        sliding = false
        grabPolygons = emptyList()
        showGuides(emptyList(), null, null)
        grabbedId = null
        grabbedPartId = null
        lastHandM = null
        handToPivotM = Vec3.ZERO
        pivotToCenterLocalM = Vec3.ZERO
        startHandQuat = null
        startFrame = null
        startAnchor = Point2(0f, 0f)
        dragCenterM = null
        dragRotation = null
    }

    // ────────────────────────── 命中与坐标系 ──────────────────────────

    /**
     * 手贴到的那扇窗。
     *
     * ## 部位怎么选（2026-12-08 起）
     *
     * 玻璃与外边框各是一个 [GrabShell]（薄盒 / 4 段框条），都按"掌心到物体表面
     * ≤ 手半径 + 1 cm"判；**两个都命中时取更近的那个**，相等时玻璃优先。
     *
     * 为什么不再用"玻璃优先"硬规则：玻璃的判定范围是窗面矩形外扩 6.5 cm，
     * 若它永远先赢，整圈边框（最薄档只有 1.1 cm 宽）都会被玻璃吃掉，
     * 于是"把窗从墙上取下来"变成永远触发不了。取更近的那个正好在窗面边界处分开：
     * 手压在窗面上 = 玻璃，搭在框条上 = 边框。
     */
    private fun hitTest(handM: Vec3): PortholeHit? {
        var best: PortholeHit? = null
        nearestGapM = Float.NaN
        nearestReachM = Float.NaN
        nearestLabel = "没有可判的窗"
        nearestPartId = null
        lastHitShells = emptyList()
        lastHitPartId = null
        for (record in records()) {
            val recordFrame = frameOf(record) ?: continue
            val shape = windowGrabShapeOf(record, recordFrame) ?: continue
            // 两个壳各算一次：命中判据与可视化层共用它们，不要各算一份
            val glassShell = portholeGlassShellOf(shape, recordFrame)
            val frameShell = portholeFrameShellsOf(shape, recordFrame)
            val glassPoint = handAdjust?.invoke(GrabCatalog.portholeGlass.id, handM) ?: handM
            val framePoint = handAdjust?.invoke(GrabCatalog.porthole.id, handM) ?: handM
            val glassGap = glassShell.gapM(glassPoint)
            val frameGap = frameShell.gapM(framePoint)
            // 悬浮窗没有"当前墙"，玻璃不可用（只能走外边框的自锁定取放）
            val glassAvailable = record.isAttachedToWall || record.host != null && record.host == session.primary()?.host
            val glassHit = glassAvailable && glassGap <= REACH_M
            val frameHit = frameGap <= REACH_M
            if (!glassHit && !frameHit) {
                // 没命中也要留"最近差多少"给 BUG-0305 那种取证（取两部位里更近的一个）
                val closest = if (glassAvailable) minOf(glassGap, frameGap) else frameGap
                if (nearestGapM.isNaN() || closest < nearestGapM) {
                    nearestGapM = closest
                    nearestReachM = REACH_M
                    nearestLabel =
                        "#${record.id} 的" + if (glassAvailable && glassGap <= frameGap) "玻璃" else "外边框"
                    nearestPartId =
                        if (glassAvailable && glassGap <= frameGap) {
                            GrabCatalog.portholeGlass.id
                        } else {
                            GrabCatalog.porthole.id
                        }
                }
                continue
            }
            // 玻璃在"相等"时优先（<=）：绑在墙上的窗，先给玩家"在墙上挪"的选择
            val glassWins = glassHit && (!frameHit || glassGap <= frameGap)
            val partId =
                if (glassWins) GrabCatalog.portholeGlass.id else GrabCatalog.porthole.id
            val hitGap = if (glassWins) glassGap else frameGap
            if (nearestGapM.isNaN() || hitGap < nearestGapM) {
                nearestGapM = hitGap
                nearestReachM = REACH_M
                nearestLabel = "#${record.id} 的" + if (glassWins) "玻璃" else "外边框"
                nearestPartId = partId
            }
            if (best == null || hitGap < best.gapM) {
                best = PortholeHit(record.id, partId, hitGap)
                lastHitPartId = partId
                lastHitShells = if (glassWins) listOf(glassShell) else listOf(frameShell)
            }
        }
        return best
    }

    /** 这扇窗的坐标系：贴墙用墙面、悬浮用空中坐标系；都没有时退回第一面墙（判定用兜底）。 */
    private fun frameOf(record: PortholeRecord): PlaneFrame? {
        val host = record.host
        host?.spatialFrame?.let { return it }
        val all = surfaces()
        if (host != null) {
            session.framesByPlane[host.planeId]?.let { return it }
            all.firstOrNull { it.planeId == host.planeId }?.let { return it.frame }
        }
        detachedFrames[record.id]?.let { return it }
        return all.firstOrNull()?.frame
    }

    /** 坐标系对应的旋转四元数（由三轴基向量重建，避免依赖渲染层的私有换算）。 */
    private fun quatOf(frame: PlaneFrame): FlightQuat =
        FlightQuat.quatFromBasis(frame.rightAxis, frame.upAxis, frame.normalAxis)

    /** 本帧的窗面朝向：`手现在 · 手起点⁻¹ · 起始朝向`。短暂丢失腕姿时保持上一帧朝向。 */
    private fun rotationOf(handQuat: FlightQuat?): FlightQuat {
        val start = startFrame?.let { quatOf(it) } ?: FlightQuat.IDENTITY
        val startHand = startHandQuat ?: return start
        val now = handQuat ?: return dragRotation ?: start
        val delta = (now.normalized() * startHand.normalized().conjugate()).normalized()
        return (delta * start).normalized()
    }

    /**
     * 由"窗心 + 朝向"反解一个空中坐标系。
     *
     * 原点要减掉 `anchor` 在窗面内的偏移：`PlaneFrame.toWorld(anchor)` 才是窗心，
     * 直接把原点放成窗心会让重建后的窗偏出 `right·anchor.x + up·anchor.y`。
     */
    private fun detachedFrameOf(
        frame: PlaneFrame,
        anchor: Point2,
        center: Vec3,
        rotation: FlightQuat,
    ): PlaneFrame {
        val right = rotation.rotate(Vec3.RIGHT)
        val up = rotation.rotate(Vec3.UP)
        val normal = rotation.rotate(-Vec3.FORWARD)
        val anchorOffset = right.times(anchor.x).plus(up.times(anchor.y))
        return PlaneFrame(
            originM = center.minus(anchorOffset),
            rightAxis = right,
            upAxis = up,
            normalAxis = normal,
            halfWidthM = frame.halfWidthM,
            halfHeightM = frame.halfHeightM,
        )
    }

    /** 一次命中的结果（`key` 只用于日志节流）。 */
    private data class PortholeHit(
        val id: Long,
        val partId: String,
        val gapM: Float,
    ) {
        val key: String get() = "$id/$partId"

        /** 人读的部位名（日志用）。 */
        fun label(): String =
            if (partId == GrabCatalog.portholeGlass.id) "玻璃（即时，沿墙滑）" else "外边框（保持 3 s 自锁定）"
    }

    private companion object {

        /** 与舷窗其它模块同一个标签，方便一次筛出整条链路。 */
        const val TAG_PORTHOLE_GRAB = "SpaceTraveler"
        const val DOUBLE_PINCH_SECONDS = 1.0

        /**
         * 抓握门槛（米）：掌心到物体表面 ≤ 手球半径 5.5 cm + 物体侧外扩 1 cm。
         *
         * 这个 1 cm 是 `grab-interaction.md` §2.1 的统一口径，与玻璃 / 框条各自的
         * 薄盒外扩共用同一个常量，所以"贴在窗面上"和"搭在框条上"难度一致。
         */
        const val REACH_M = GRAB_HAND_RADIUS_M + GRAB_SHELL_SLACK_M

        /** 仲裁候选的模块标识（影子探针按它分组，不参与排序）。 */
        const val MODULE_ID = "porthole"
    }
}

/** 本项目四元数 → SDK 四元数（分量顺序一致，只做类型搬运）。 */
private fun FlightQuat.toSdkQuat(): Quat = Quat(x, y, z, w)
