package com.spacetraveler.tablet

import android.util.Log
import com.spacetraveler.interaction.FurnitureGrabPort
import com.spacetraveler.interaction.GRAB_HAND_RADIUS_M
import com.spacetraveler.interaction.GRAB_SHELL_SLACK_M
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabHold
import com.spacetraveler.interaction.GrabMode
import com.spacetraveler.interaction.GrabOffer
import com.spacetraveler.interaction.GrabPartPriority
import com.spacetraveler.interaction.GrabProbe
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * **整件搬动的家具**的抓握（用户 2026-12-07 R5.6：星图白桌 / 传送门框）。
 *
 * ## 与望远镜支架、舷窗外框是同一条判据
 *
 * 三件东西搬的都是"整块装置"，后果不可逆（星图桌带走控制台、门带走窗内宇宙），
 * 所以都走 [GrabHold] 的 `SELF_LOCKING`：贴住 + 握拳满
 * [com.spacetraveler.interaction.GrabCatalog.SELF_LOCK_SECONDS] 才起搬，松手即落位。
 * 计时与"同一部位才继续"的规则**只有一份**，在 [GrabHold] 里。
 *
 * **2026-12-11 14:0x 起也有 `INSTANT` 部位**：天星花蜜（`GrabCatalog.nectar`）握拳贴住就搬，
 * 不等 3 s —— 它是高频摆位的东西。语义差别只在 [GrabHold] 的状态机里，
 * 本类只是按 `state.mode` 打不同的日志。
 *
 * ## 为什么按住期间不算"锁定完成"
 *
 * 松手那一帧才 [FurnitureGrabPort.commit]：拖动中的写入全部是预览（只写实体变换）。
 * 这样"搬一半被打断"（切 Stage / 家具被收起）能靠 [cancel] 写回原位，不会留下
 * "半路上的位置"被当成玩家的选择。
 *
 * ## 命中判据：手与家具的体积重叠
 *
 * 与座舱三件套同一条（`cockpit/GrabAim.handOverlapsGrabVolume`，手球半径 0.055 m）。
 * 只看**手在哪**，不看射线指向哪 —— 伸手抓握必须真的够到。
 * 多个家具同时重叠时按 [GrabPartPriority] 选：**即时部位优先**，同语义内按
 * [GrabCatalog.all] 的登记序（`design/grab-interaction.md` §4.3；"取球心最近"已作废）。
 *
 * ## 偏航
 *
 * 手腕绕竖直轴的转角差（[horizontalYawOf]）作为偏航增量；手竖直朝上下时水平分量太小，
 * 那一帧不更新偏航（保持上一次的值，不要让 90° 翻转把家具甩一圈）。
 * 星图白桌是圆桌，偏航对它没有可见后果，仍照常传（接口统一，避免各家具各一套）。
 *
 * **不接受偏航的件不传**（[FurnitureGrabPort.acceptsYaw] = `false`，现行唯一一例是天星花蜜）：
 * 花必须永远平放，否则鸟的吸食动作会歪。此时偏航钉在 0，读数写"固定"。
 *
 * ## 调试后门
 *
 * 模拟器不派发握拳（KB C37），3 s 长按在模拟器上无法完成，所以 [debugGrab] 跳过计时。
 * 产品路径**不要**调它：自锁定部位的正常路径必须先走 `CHARGING` 满时长。
 *
 * @param ports 参与"整件搬动"的家具（顺序 = 同语义内的优先顺序）
 */
class CabinFurnitureGrab(private val ports: List<FurnitureGrabPort>) {

    /**
     * 一帧的对外结果（组合根只用它打日志；判断本身都在内部）。
     *
     * @param grabbedPartId 本帧是否正抓着某件家具（含拖动中）
     * @param justGrabbed 本帧刚抓住（3 s 满）
     * @param justReleased 本帧刚松手
     * @param committed 本帧松手并**真的提交**了（`false` + `justReleased` = 提交失败，已写回）
     * @param progress 自锁定进度 `0..1`
     */
    data class Step(
        val grabbedPartId: String? = null,
        val justGrabbed: Boolean = false,
        val justReleased: Boolean = false,
        val committed: Boolean = false,
        val progress: Float = 0f,
    )

    /** 抓握状态机（3 s 计时与"同一部位才继续"的规则都在这里）。 */
    private val hold = GrabHold()

    /** 本帧被搬着的那件家具；`null` = 没在搬。 */
    private var heldPort: FurnitureGrabPort? = null

    /** 抓起那一刻的手位置（米，Stage）：位移 = 手现在 − 手起点。 */
    private var startHandM: Vec3? = null

    /** 抓起那一刻的手腕偏航（弧度）；`null` = 那一帧手竖直朝上下，不做旋转。 */
    private var startYawRadians: Float? = null

    /** 本帧累计位移（米，Stage）；手部丢帧时保持上一次的值。 */
    private var dragDeltaM: Vec3 = Vec3.ZERO

    /** 本帧累计偏航（弧度）；手部丢帧时保持上一次的值。 */
    private var dragYawRadians: Float = 0f

    /** 调试钉住的部位 id（`null` = 不在调试后门里，握拳按真实手形判）。 */
    private var debugPartId: String? = null

    /** 上一帧指到的部位（日志节流：只在变化时打一行）。 */
    private var lastAimed: String? = null

    /** 握拳未命中的限频取证（BUG-0305：只在命中时打日志，等于没有证据）。 */
    private val probe = GrabProbe(tag = TAG_FURNITURE_GRAB)

    /** 本帧**最近**那件家具：距离（米）与它的命中门槛（米）。`NaN` = 没有可抓家具。 */
    private var nearestGapM: Float = Float.NaN

    /** 最近那件家具的命中门槛（米）：`gap <= 它` 才算贴到。 */
    private var nearestReachM: Float = Float.NaN

    /** 最近那件家具的人读名。 */
    private var nearestLabel: String = "没有可抓的家具"

    /** 最近那件家具的部位 id（影子仲裁要用 id 比较；`null` = 没有可抓家具）。 */
    private var nearestPartId: String? = null

    /** 本帧判定真正用过的壳（与命中判据同一份几何）；`null` = 本帧没判中任何家具。 */
    private var lastHitShell: GrabShell? = null

    /** [lastHitShell] 所属的部位 id。 */
    private var lastHitPartId: String? = null

    /**
     * 推进一帧。
     *
     * @param handM 手（掌心 / 腕）位置（Stage 米）；`null` = 没有手部数据（丢帧 / 未追踪）
     * @param handQuat 手腕姿态（局部 → 世界）；`null` = 没有旋转数据（手柄 / 丢帧）
     * @param fistHeld 是否保持握拳（[GripKeySemantics] 判过的手部语义）
     * @param nowSeconds 单调时钟（秒）
     * @param ownerPartId 别的模块本帧正在持有 / 蓄力的部位（`null` = 空手）；
     *   非空时本模块只许保持、不许起抓（BUG-0329 单手一件）
     */
    /**
     * 按部位的房间平移。星图桌和传送门可以各有一份。`null` = 都不平移。
     *
     * 只改「贴没贴上」用的点。搬动是帧间差值，常数平移在差值里抵消。
     */
    var handAdjust: ((String, Vec3) -> Vec3)? = null

    /** 白桌在星图层处理，避免同时挡住唱片或舷窗。已起抓、充能和调试指定的目标不重排。 */
    fun deferStarMap(handM: Vec3?): Boolean =
        handM != null && activePartId() == null && debugPartId == null &&
            nearestPortId(handM) == GrabCatalog.starMap.id

    fun update(
        handM: Vec3?,
        handQuat: FlightQuat?,
        fistHeld: Boolean,
        nowSeconds: Double,
        ownerPartId: String? = null,
    ): Step {
        val debugId = debugPartId
        val hitPartId = debugId ?: handM?.let { nearestPortId(it) }
        // 调试后门里"手一直握着"：否则松拳帧会立刻把家具放下，后门就没法验拖动
        val gripHeld = debugId != null || fistHeld
        val state = hold.update(hitPartId, gripHeld, nowSeconds, ownerPartId, handM)
        if (hitPartId != lastAimed) {
            lastAimed = hitPartId
            if (hitPartId != null) {
                val hint =
                    if (GrabCatalog.find(hitPartId)?.mode == GrabMode.INSTANT) {
                        "握拳当帧即时抓握"
                    } else {
                        "握拳 3 s 自锁定搬动整件"
                    }
                Log.i(TAG_FURNITURE_GRAB, "FURNITURE-GRAB: 手贴到${describePart(hitPartId)}（$hint）")
            }
        }
        // 握拳但没贴到：留下"手在哪、最近的家具差多少"（BUG-0305 取证能力）。
        // 调试后门（`furniture grab <部位>`）不参与：那条路径本来就不用真手。
        if (fistHeld && debugId == null && hitPartId == null) {
            probe.take(nowSeconds) {
                if (handM == null) {
                    GrabProbe.noHandLine(targetLabel = "家具", frameCount = 0)
                } else if (nearestGapM.isNaN()) {
                    "握拳但场景里没有可抓的家具（登记 ${ports.size} 件 / 可用 ${ports.count { it.available }} 件）"
                } else {
                    GrabProbe.missLine(
                        handM = handM,
                        targetLabel = nearestLabel,
                        gapM = nearestGapM,
                        reachM = nearestReachM,
                    )
                }
            }?.let { Log.i(TAG_FURNITURE_GRAB, it) }
        } else if (hitPartId != null || !fistHeld) {
            probe.reset()
        }
        var justGrabbed = false
        var committed = false
        var justReleased = false
        when (state.phase) {
            GrabHold.Phase.GRABBED -> {
                val held = heldPort
                if (held == null) {
                    val port = portOf(state.partId)
                    if (port != null && port.beginDrag()) {
                        heldPort = port
                        startHandM = handM
                        startYawRadians = horizontalYawOf(handQuat)
                        dragDeltaM = Vec3.ZERO
                        dragYawRadians = 0f
                        justGrabbed = true
                        Log.i(
                            TAG_FURNITURE_GRAB,
                            "FURNITURE-GRAB: 抓住${describePart(port.partId)}" +
                                "（${if (state.mode == GrabMode.INSTANT) "即时抓握" else "3 s 自锁定完成"}）" +
                                "锚点=${port.anchorM.describe()}",
                        )
                    } else {
                        // 状态机已经进入 GRABBED，但家具其实搬不动（刚被拆 / 收起）：
                        // 立刻松手，保持"说能抓就一定抓得住"
                        hold.release()
                    }
                } else {
                    dragDeltaM = dragOffset(handM)
                    dragYawRadians = yawOffset(handQuat)
                    held.previewOffset(dragDeltaM, dragYawRadians)
                }
            }
            GrabHold.Phase.IDLE,
            GrabHold.Phase.CHARGING,
            -> {
                val held = heldPort
                if (held != null) {
                    committed = held.commit(dragDeltaM, dragYawRadians)
                    justReleased = true
                    Log.i(
                        TAG_FURNITURE_GRAB,
                        "FURNITURE-GRAB: 松手${describePart(held.partId)} " +
                            String.format(
                                Locale.US,
                                "位移=(%.2f, %.2f, %.2f)m %s 落位=%s",
                                dragDeltaM.x,
                                dragDeltaM.y,
                                dragDeltaM.z,
                                if (held.acceptsYaw) {
                                    String.format(Locale.US, "偏航=%.0f°", Math.toDegrees(dragYawRadians.toDouble()))
                                } else {
                                    "偏航=固定（不跟手腕转）"
                                },
                                if (committed) "已提交" else "失败（写回原位）",
                            ),
                    )
                    clearGrab()
                }
            }
        }
        return Step(
            grabbedPartId = heldPort?.partId,
            justGrabbed = justGrabbed,
            justReleased = justReleased,
            committed = committed,
            progress = state.progress,
        )
    }

    /** 本帧是否处于"正在搬 / 正在确认"（组合根用它避免与其它即时抓握抢同一只手）。 */
    fun isBusy(): Boolean {
        val phase = hold.state().phase
        return phase == GrabHold.Phase.GRABBED || phase == GrabHold.Phase.CHARGING
    }

    /**
     * 影子仲裁候选（`docs/design/interaction-arbitration.md` §8 P0）：只读本帧最近那件，
     * 不推进状态机；没有可抓家具时为 `null`。
     */
    fun snapshotOffer(): GrabOffer? {
        val id = nearestPartId ?: return null
        val gap = nearestGapM
        if (gap.isNaN()) return null
        return GrabOffer(
            partId = id,
            moduleId = MODULE_ID,
            gapM = gap,
            insideReach = !nearestReachM.isNaN() && gap <= nearestReachM,
        )
    }

    val charge: GrabHold.Charge? get() = hold.charge

    /** 当前蓄力 / 抓住的部位 id（`null` = 手上没东西）；影子仲裁用它判"连续性"。 */
    fun activePartId(): String? = hold.state().partId ?: heldPort?.partId

    /**
     * 立刻放下（切 Stage / 场景释放）：按**当前位移提交**，与自然松手同一条路径。
     *
     * 为什么提交而不是写回：玩家已经看到家具在手上，切场景那一刻的位置就是他的选择；
     * 写回原位会让"搬完立刻收 HUD"变成"搬的东西自己回去了"。
     */
    fun release() {
        val held = heldPort
        if (held != null) held.commit(dragDeltaM, dragYawRadians)
        hold.release()
        debugPartId = null
        clearGrab()
    }

    /**
     * 取消这次搬动：家具**写回起始位姿**，不提交。
     *
     * 用于外部打断（家具被收起 / 场景重建）：玩家没有主动松手，不该因此把东西搬走。
     */
    fun cancel() {
        heldPort?.clearPreview()
        hold.release()
        debugPartId = null
        clearGrab()
    }

    /** 一行读数（调试 `furniture status`）。 */
    fun statusReport(): String {
        val state = hold.state()
        val held = heldPort
        val yawText =
            if (held != null && !held.acceptsYaw) {
                "偏航=固定（不跟手腕转）"
            } else {
                String.format(Locale.US, "偏航=%.0f°", Math.toDegrees(dragYawRadians.toDouble()))
            }
        return String.format(
            Locale.US,
            "furniture: 阶段=%s 部位=%s 进度=%.0f%% 位移=(%.2f, %.2f, %.2f)m %s 可抓=[%s]",
            state.phase.name,
            state.partId ?: "无",
            state.progress * 100f,
            dragDeltaM.x,
            dragDeltaM.y,
            dragDeltaM.z,
            yawText,
            ports.filter { it.available }.joinToString(",") { it.partId },
        ).let { line ->
            if (held == null) line else "$line 抓着=${held.partId}"
        }
    }

    // ────────────────────────── 调试后门 ──────────────────────────

    /**
     * 强制抓起 / 放下（**调试后门**，跳过 3 s 计时）。
     *
     * 只替换"什么时候算抓住"，拖动与落位仍走产品代码（[FurnitureGrabPort.previewOffset] /
     * [FurnitureGrabPort.commit]），所以模拟器上验到的落位语义与真机一致。
     *
     * @param id 部位 id（`starmap` / `portal`）；`null` = 松手落位
     * @return 一行结果（调试通道直接回显）
     */
    fun debugGrab(id: String?): String {
        if (id == null) {
            val held = heldPort
            val committed = held?.commit(dragDeltaM, dragYawRadians) ?: false
            hold.release()
            debugPartId = null
            clearGrab()
            return if (held == null) {
                "furniture: 没抓着东西（无需松手）"
            } else {
                "furniture: 松手${describePart(held.partId)} → ${if (committed) "已提交" else "提交失败"}"
            }
        }
        val port = portOf(id)
            ?: return "furniture: 没有这个部位「$id」（可用：${ports.joinToString(",") { it.partId }}）"
        if (!port.available) return "furniture: ${describePart(id)}现在不可抓（还没建好 / 已收起 / 正在移动）"
        if (!port.beginDrag()) return "furniture: ${describePart(id)}拿不到起始位姿，抓不了"
        hold.forceGrab(id)
        debugPartId = id
        heldPort = port
        startHandM = null
        startYawRadians = null
        dragDeltaM = Vec3.ZERO
        dragYawRadians = 0f
        Log.i(TAG_FURNITURE_GRAB, "FURNITURE-GRAB: 调试抓起${describePart(id)}（跳过 3 s 计时）")
        return "furniture: 调试抓起${describePart(id)}（拖动用 furniture move，落位用 furniture grab off）"
    }

    /**
     * 调试拖动（**必须先调试抓起**）：把当前位移再挪一个增量。
     *
     * @param deltaM 增量（米，Stage 坐标）
     * @return 一行结果
     */
    fun debugMove(deltaM: Vec3): String {
        val held = heldPort ?: return "furniture: 没抓着东西（先 furniture grab <部位>）"
        if (!deltaM.x.isFinite() || !deltaM.y.isFinite() || !deltaM.z.isFinite()) {
            return "furniture: 位移必须是有限数"
        }
        dragDeltaM = dragDeltaM.plus(deltaM)
        held.previewOffset(dragDeltaM, dragYawRadians)
        return String.format(
            Locale.US,
            "furniture: ${describePart(held.partId)} 位移=(%.2f, %.2f, %.2f)m 锚点=%s",
            dragDeltaM.x,
            dragDeltaM.y,
            dragDeltaM.z,
            held.anchorM.describe(),
        )
    }

    /**
     * 调试偏航（**必须先调试抓起**）：把当前偏航再转一个角度。
     *
     * @param degrees 增量（度，绕 +Y，正值 = 逆时针俯视）
     * @return 一行结果
     */
    fun debugTurn(degrees: Float): String {
        val held = heldPort ?: return "furniture: 没抓着东西（先 furniture grab <部位>）"
        if (!held.acceptsYaw) {
            return "furniture: ${describePart(held.partId)}不跟手腕转（姿态恒平放，只挪位置）"
        }
        if (!degrees.isFinite()) return "furniture: 角度必须是有限数"
        dragYawRadians = wrapToPi(dragYawRadians + Math.toRadians(degrees.toDouble()).toFloat())
        held.previewOffset(dragDeltaM, dragYawRadians)
        return String.format(Locale.US, "furniture: ${describePart(held.partId)} 偏航=%.0f°", Math.toDegrees(dragYawRadians.toDouble()))
    }

    // ────────────────────────── 内部 ──────────────────────────

    /** 本帧位移：手部丢帧时保持上一次的值（不要让家具跳回起点）。 */
    private fun dragOffset(handM: Vec3?): Vec3 {
        val start = startHandM
        if (handM == null || start == null) return dragDeltaM
        return handM.minus(start)
    }

    /** 本帧偏航：手腕转角差（弧度）；手竖直朝上下时保持上一次的值。 */
    private fun yawOffset(handQuat: FlightQuat?): Float {
        // 不接受偏航的件（天星花蜜）：姿态由"永远平放"这条规则定死，手腕怎么转都不传
        if (heldPort?.acceptsYaw == false) return 0f
        val start = startYawRadians ?: return dragYawRadians
        val now = horizontalYawOf(handQuat) ?: return dragYawRadians
        return wrapToPi(now - start)
    }

    /** 清掉"搬在手上"的本地记忆（状态机由 [hold] 自己管）。 */
    private fun clearGrab() {
        heldPort = null
        startHandM = null
        startYawRadians = null
        dragDeltaM = Vec3.ZERO
        dragYawRadians = 0f
    }

    /**
     * 手贴到哪一件家具上；没贴到返回 `null`（同时记下最近的那件，供取证）。
     *
     * 判据：手球与家具的[凸体近似][GrabShell]相交（含物体侧外扩 1 cm）。
     * 不用"球心距离"一把抓：细长 / 扁平的件（门框 1.70 × 2.20 × 0.30 m）用球近似
     * 会把门洞正中、门后空中的手都判成贴住。
     *
     * **选中顺序走设计的统一规则**（`interaction/GrabPartPriority`，
     * `design/grab-interaction.md` §4.3）：即时部位优先于自锁定部位，同语义内按
     * [com.spacetraveler.interaction.GrabCatalog.all] 的登记序。
     * 为什么不能按"壳距离最近"：花（即时）与栖杆（自锁定）物理上可以挨着，
     * 手卡在两者之间时按距离会随机选中一件 —— 玩家想挪花，结果握了 3 s 把鸟的栖杆搬走。
     */
    private fun nearestPortId(handM: Vec3): String? {
        var bestGap = Float.MAX_VALUE
        var bestReach = Float.NaN
        var bestShell: GrabShell? = null
        nearestGapM = Float.NaN
        nearestReachM = Float.NaN
        nearestLabel = "没有可抓的家具"
        nearestPartId = null
        lastHitShell = null
        lastHitPartId = null
        // 本帧够得到的候选（按部位 id 保序，方便把 GrabPartPriority 的结果映射回端口）
        val hits = mutableListOf<FurnitureGrabPort>()
        for (port in ports) {
            if (!port.available) continue
            val shell = port.shell ?: continue
            val sample = handAdjust?.invoke(port.partId, handM) ?: handM
            val gap = shell.gapM(sample)
            if (!gap.isFinite()) continue
            val reach = GRAB_HAND_RADIUS_M + GRAB_SHELL_SLACK_M
            if (nearestGapM.isNaN() || gap < nearestGapM) {
                nearestGapM = gap
                nearestReachM = reach
                nearestLabel = describePart(port.partId)
                nearestPartId = port.partId
            }
            if (gap > reach) continue
            hits += port
            bestReach = reach
            if (gap < bestGap) {
                bestGap = gap
                bestShell = shell
            }
        }
        if (hits.isEmpty()) return null
        val byId = hits.associateBy { it.partId }
        val parts = hits.mapNotNull { GrabCatalog.find(it.partId) }
        val chosen = GrabPartPriority.pick(parts) ?: parts.firstOrNull() ?: return null
        val best = byId[chosen.id] ?: return null
        nearestReachM = bestReach
        lastHitShell = best.shell ?: bestShell
        lastHitPartId = best.partId
        return best.partId
    }

    /** 按 id 取家具；未知 id 返回 `null`（调用方按"没有目标"处理，不要抛）。 */
    private fun portOf(id: String?): FurnitureGrabPort? =
        if (id == null) null else ports.firstOrNull { it.partId == id }

    /**
     * 本帧判定真正用过的壳（`grab volume on` 的可视化层只读）。
     *
     * @param partId 部位 id；与 [lastHitPartId] 不一致时返回空表
     */
    fun debugShells(partId: String?): List<GrabShell> =
        if (partId != null && partId == lastHitPartId) listOfNotNull(lastHitShell) else emptyList()

    /**
     * 标点用的壳（星图桌或传送门现在的凸体）。
     *
     * 家具没收起、壳算得出来才有。没有时标点侧不画点。
     *
     * @param partId `starmap` 或 `portal`
     */
    fun calibrationShell(partId: String): GrabShell? =
        ports.firstOrNull { it.partId == partId }?.shell

    /** 日志里的中文名（未登记的 id 原样输出，方便发现拼写错误）。 */
    private fun describePart(id: String): String =
        com.spacetraveler.interaction.GrabCatalog.find(id)?.label ?: id
}

private const val TAG_FURNITURE_GRAB = "SpaceTraveler"

/** 仲裁候选的模块标识（影子探针按它分组，不参与排序）。 */
private const val MODULE_ID = "furniture"

/**
 * 手腕姿态的**水平偏航**（弧度，绕 +Y，右手定则）。
 *
 * 取腕部局部 `−Z`（"指向前方"）在世界里的水平投影，按 `forward = (−sinθ, 0, −cosθ)` 反解 θ。
 *
 * @return `null` = 手竖直朝上 / 朝下（水平分量 < [MIN_HORIZONTAL_FORWARD]），此时偏航无意义
 */
private fun horizontalYawOf(quat: FlightQuat?): Float? {
    if (quat == null) return null
    val forward = quat.rotate(Vec3(0f, 0f, -1f))
    val horizontal = hypot(forward.x, forward.z)
    if (horizontal < MIN_HORIZONTAL_FORWARD) return null
    return atan2(-forward.x.toDouble(), -forward.z.toDouble()).toFloat()
}

/**
 * 水平分量下限：手竖直朝上下时 `|forward.xz|` 接近 0，此时 `atan2` 会放大抖动。
 *
 * 0.2 ≈ 与水平面夹角 11.5°；低于它就把这一帧当成"没有偏航"。
 */
private const val MIN_HORIZONTAL_FORWARD: Float = 0.2f

/** 把角度归一化到 `(−π, π]`（弧度）：跨过 ±π 时不能读成"转了一整圈"。 */
private fun wrapToPi(radians: Float): Float {
    var value = radians
    val twoPi = (2.0 * PI).toFloat()
    while (value > PI.toFloat()) value -= twoPi
    while (value <= -PI.toFloat()) value += twoPi
    return value
}
