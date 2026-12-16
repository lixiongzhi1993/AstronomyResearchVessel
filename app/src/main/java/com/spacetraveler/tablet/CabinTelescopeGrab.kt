package com.spacetraveler.tablet

import android.util.Log
import com.spacetraveler.interaction.GRAB_HAND_RADIUS_M
import com.spacetraveler.interaction.GRAB_SHELL_SLACK_M
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabHold
import com.spacetraveler.interaction.GrabOffer
import com.spacetraveler.interaction.GrabProbe
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.telescope.TelescopeGrabShells
import com.spacetraveler.telescope.TelescopeInstallation
import com.spacetraveler.telescope.TelescopeStandPort
import com.spacetraveler.telescope.adapter.TelescopeRelocation
import com.spacetraveler.telescope.adapter.TelescopeRelocationResolver
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.shape.Point2
import java.util.Locale
import kotlin.math.hypot

/**
 * 天文望远镜**支架**的自锁定抓握（用户 2026-12-07 R5.3：自锁 3 s，拖动预览，松手重解球冠窗 + 重建挖孔）。
 *
 * ## 为什么只有支架走这里
 *
 * 镜筒与支架屏是**即时抓握**（R5.2）：它们驱动的是望远镜自己的自由度（指向 θ/φ、屏幕连杆），
 * 已经由 `TelescopeAssemblyRig.update` 按"手部握拳 = gripHeld"消费（见组合根的
 * `advanceTelescopeView`）。支架搬的是**整台机器**：它要换墙、重解球冠窗、重建墙面挖孔、
 * 按新窗心重接窗内宇宙 —— 后果不可逆，所以必须 3 s 确认。
 *
 * ## 拖动预览只写实体变换
 *
 * 60 Hz 拖动期间调 [TelescopeStandPort.previewOffset]（写两个根实体的变换）；
 * `installation` 数据、球冠网格、挖孔区、窗内宇宙**一律不动**，松手那一帧才走
 * [TelescopeStandPort.commitRelocation]。否则每帧重建一次窗内世界，帧率与星空都会掉。
 *
 * ## 松手判定
 *
 * 落墙、锚点、球冠重解全部来自纯函数 [TelescopeRelocationResolver.resolve]（有 JVM 用例）。
 * 解不出来（离任何墙都太远 / 墙放不下 / 被真实舷窗占满）就把整机写回原位 ——
 * 不做"就近塞到某面墙上"的猜测，那会让玩家看到望远镜自己跑掉。
 *
 * ## 命中范围：支架的**圆柱壳**（2026-12-08，§2.1）
 *
 * 装配根位置 + 整机缩放定出一根竖直圆柱：半径 [TelescopeGrabShells.STAND_RADIUS_AT_UNIT_M]·`s`，
 * 高度从地面 3 cm 到 `0.98`·`s`。上限刻意压在支架屏连杆（`1.105`·`s`）以下、
 * 镜筒（`1.455`·`s`）更远：握拳在那些高度上应当是"抓屏 / 握筒"的即时动作，
 * 不能同时被 3 s 自锁定抢走。
 *
 * 判定与舱内其它装置同口径：掌心到圆柱表面 ≤ 手球 5.5 cm + 物体侧 1 cm
 * （[TelescopeGrabShells.REACH_M]），不再用"水平距离 + 高度区间"两条手调闸 ——
 * 那两条闸在圆柱的顶/底端会把"手从上方压下来"漏掉，也会把"手在柱外侧 20 cm"收进范围。
 *
 * @param port 取当前安装（`null` = 还没装好 / 已拆掉）
 * @param surfaces 本次房间扫描的承载面（重解落墙用）
 * @param avoidPolygons 各墙真实舷窗的轮廓（重解时避开，与首次安装同一份输入）
 * @param onRelocated 搬动提交后的通知（组合根用它重算墙面挖孔）
 */
class CabinTelescopeGrab(
    private val port: () -> TelescopeStandPort?,
    private val surfaces: () -> List<HostSurface>,
    private val avoidPolygons: () -> List<List<Point2>>,
    private val onRelocated: (TelescopeInstallation) -> Unit = {},
) {

    /** 抓握状态机（3 s 计时与"同一部位才继续"的规则都在 `GrabHold` 里）。 */
    private val hold = GrabHold()

    /** 抓起那一刻的安装数据：拖动位移与松手重解都以它为起点。 */
    private var startInstallation: TelescopeInstallation? = null

    /** 抓起那一刻的手位置（米，Stage）：拖动位移 = 手现在 − 手起点。 */
    private var startHandM: Vec3? = null

    /** 本帧累计的拖动位移（米，Stage）；手部丢帧时保持上一次的值。 */
    private var dragDeltaM: Vec3 = Vec3.ZERO

    /** 上一帧指到的部位（日志节流用；这里只可能是支架或 `null`）。 */
    private var lastAimed: String? = null

    /** 本帧手到支架壳的距离（米）；`NaN` = 本帧没算（没装支架 / 没有手）——影子仲裁用。 */
    private var lastGapM: Float = Float.NaN

    /** 本帧判定真正用过的壳（与命中判据同一份几何）；`null` = 本帧没判中支架。 */
    private var lastHitShell: GrabShell.Cylinder? = null

    /** 握拳未命中的限频取证（BUG-0305：只在命中时打日志，等于没有证据）。 */
    private val probe = GrabProbe(tag = TAG_TELESCOPE_GRAB)

    /**
     * 一帧的对外结果。
     *
     * @param grabbed 本帧是否正抓着支架（含拖动中）
     * @param justGrabbed 本帧刚抓住（3 s 满）
     * @param justReleased 本帧刚松手
     * @param progress 自锁定进度 `0..1`
     * @param relocation 本帧提交的重解结果；`null` = 没提交（松手时解不出来也会留在 `null`）
     * @param settled `true` = 松手且已落墙，`false` = 松手但写回原位，`null` = 本帧没松手
     */
    data class Step(
        val grabbed: Boolean = false,
        val justGrabbed: Boolean = false,
        val justReleased: Boolean = false,
        val progress: Float = 0f,
        val relocation: TelescopeRelocation? = null,
        val settled: Boolean? = null,
    )

    /**
     * 推进一帧。
     *
     * @param handM 手（掌心）位置（Stage 米）；`null` = 没有手部数据（模拟器 / 丢帧）
     * @param fistHeld 是否保持握拳
     * @param nowSeconds 单调时钟（秒）
     */
    fun update(
        handM: Vec3?,
        fistHeld: Boolean,
        nowSeconds: Double,
        ownerPartId: String? = null,
    ): Step {
        // 每帧先清空：没有手 / 没装支架时不能留着上一帧的距离当候选（影子仲裁会读到脏值）
        lastGapM = Float.NaN
        val rig = port()
        if (rig == null) {
            // 望远镜被拆掉（收起走 `setVisible`，不会拆）：抓着的东西已经不存在，直接放下
            hold.release()
            if (startInstallation != null) {
                clearGrab()
                return Step(justReleased = true, settled = false)
            }
            return Step()
        }
        val hit = handM?.let { aimedPart(rig, it) }
        if (hit != lastAimed) {
            lastAimed = hit
            if (hit != null) {
                Log.i(TAG_TELESCOPE_GRAB, "TELESCOPE-GRAB: 手贴到支架（握拳 3 s 自锁定搬动整机）")
            }
        }
        // 握拳但没贴到：把两条闸（高度区间 / 水平半径）的实测值与允许值都打出来。
        // 支架的判据是"双闸串联"，只说"没贴到"没法知道卡在高度还是半径（BUG-0305）。
        if (fistHeld && hit == null) {
            probe.take(nowSeconds) {
                if (handM == null) {
                    GrabProbe.noHandLine(targetLabel = "望远镜支架", frameCount = 0)
                } else {
                    missLineFor(rig, handM)
                }
            }?.let { Log.i(TAG_TELESCOPE_GRAB, it) }
        } else if (hit != null || !fistHeld) {
            probe.reset()
        }
        val state = hold.update(hit, fistHeld, nowSeconds, ownerPartId, handM)
        var justGrabbed = false
        var released: Boolean? = null
        var relocation: TelescopeRelocation? = null
        var wasGrabbing = startInstallation != null
        when (state.phase) {
            GrabHold.Phase.GRABBED -> {
                if (!wasGrabbing) {
                    beginGrab(rig, handM)
                    wasGrabbing = true
                    justGrabbed = true
                }
                dragDeltaM = dragOffset(handM)
                rig.previewOffset(dragDeltaM.toDoubleVec3())
            }
            GrabHold.Phase.IDLE,
            GrabHold.Phase.CHARGING,
            -> if (wasGrabbing) {
                val result = settle(rig)
                released = result != null
                relocation = result
            }
        }
        val grabbing = startInstallation != null
        return Step(
            grabbed = grabbing,
            justGrabbed = justGrabbed,
            justReleased = released != null,
            progress = state.progress,
            relocation = relocation,
            settled = released,
        )
    }

    /**
     * 本帧是否处于"正在抓 / 正在确认"（组合根用它暂停望远镜自身的握筒 / 握屏）。
     *
     * 两者共用同一只手：一边在给支架充能，另一边把同一帧的握拳读成"握筒"，会同时改两个东西。
     */
    fun isBusy(): Boolean {
        val phase = hold.state().phase
        return phase == GrabHold.Phase.GRABBED || phase == GrabHold.Phase.CHARGING
    }

    /** 立即放下（切 Stage / 释放装配 / 调试指令）：走的与自然松手同一条路径。 */
    fun release() {
        val rig = port()
        if (rig != null && startInstallation != null) settle(rig)
        hold.release()
        clearGrab()
    }

    /**
     * 取消这次搬动：整机**写回原位**，不落墙。
     *
     * 用于"望远镜被收起 / 场景释放"这类外部打断：玩家没有主动松手，不该因此把机器搬到别处。
     */
    fun cancel() {
        if (startInstallation != null) port()?.clearPreview()
        hold.release()
        clearGrab()
    }

    /** 一行读数（`telescope status` 追加）。 */
    fun statusLine(): String {
        val state = hold.state()
        return String.format(
            Locale.US,
            "支架抓握=%s 进度=%.0f%% 拖动=(%.2f, %.2f, %.2f)m",
            state.phase.name,
            state.progress * 100f,
            dragDeltaM.x,
            dragDeltaM.y,
            dragDeltaM.z,
        )
    }

    // ────────────────────────── 内部 ──────────────────────────

    /** 抓住瞬间：记下安装与手位置（不写数据，预览从位移 0 开始）。 */
    private fun beginGrab(rig: TelescopeStandPort, handM: Vec3?) {
        startInstallation = rig.installation
        startHandM = handM
        dragDeltaM = Vec3.ZERO
        Log.i(
            TAG_TELESCOPE_GRAB,
            "TELESCOPE-GRAB: 抓住支架（3 s 自锁定完成）装配=${rig.installation.describe()}",
        )
    }

    /** 本帧位移：手部丢帧时保持上一次的值（不要让整机跳回起点）。 */
    private fun dragOffset(handM: Vec3?): Vec3 {
        val start = startHandM
        if (handM == null || start == null) return dragDeltaM
        return handM.minus(start)
    }

    /**
     * 松手：能落墙就提交，落不上就写回原位。
     *
     * @return 提交的重解结果；`null` = 没落墙（已写回原位）
     */
    private fun settle(rig: TelescopeStandPort): TelescopeRelocation? {
        val start = startInstallation
        if (start == null) {
            clearGrab()
            return null
        }
        val center =
            Vec3(
                (start.portholePositionM.x + dragDeltaM.x).toFloat(),
                (start.portholePositionM.y + dragDeltaM.y).toFloat(),
                (start.portholePositionM.z + dragDeltaM.z).toFloat(),
            )
        val relocation =
            TelescopeRelocationResolver.resolve(
                portholeCenterM = center,
                surfaces = surfaces(),
                mountScale = rig.mountScale,
                assemblyHeightM = start.assemblyPositionM.y,
                avoidPolygons = avoidPolygons(),
            )
        if (relocation == null) {
            rig.clearPreview()
            Log.i(
                TAG_TELESCOPE_GRAB,
                "TELESCOPE-GRAB: 松手未落墙（${center.describe()}），整机写回原位",
            )
            clearGrab()
            return null
        }
        rig.commitRelocation(relocation.installation)
        onRelocated(relocation.installation)
        Log.i(
            TAG_TELESCOPE_GRAB,
            "TELESCOPE-GRAB: 松手落墙=${relocation.surface.kind.name} " +
                String.format(
                    Locale.US,
                    "锚点x=%.3fm 离墙=%.2fm %s",
                    relocation.anchorX,
                    relocation.distanceM,
                    relocation.installation.describe(),
                ),
        )
        clearGrab()
        return relocation
    }

    /** 清掉"抓在手上"的本地记忆（状态机由 [hold] 自己管）。 */
    private fun clearGrab() {
        startInstallation = null
        startHandM = null
        dragDeltaM = Vec3.ZERO
    }

    /**
     * 手是否贴到支架圆柱壳（§2.1）。
     *
     * @return 命中的部位 id（`telescope.stand`）；没贴到返回 `null`
     */
    private fun aimedPart(rig: TelescopeStandPort, handM: Vec3): String? {
        val shell =
            TelescopeGrabShells.standShellM(
                assemblyPositionM = rig.installation.assemblyPositionM,
                scale = rig.mountScale.scale,
            )
        // 影子仲裁要的"手到支架壳的距离"（米）：与命中判据同一个壳，避免两套几何漂移。
        lastGapM = shell.gapM(handM)
        val hit = if (shell.touches(handM)) GrabCatalog.telescopeStand.id else null
        lastHitShell = if (hit != null) shell else null
        return hit
    }

    /**
     * 影子仲裁候选（`docs/design/interaction-arbitration.md` §8 P0）：只读本帧算过的壳间隙，
     * 不推进状态机；没装望远镜 / 没手时为 `null`。
     */
    fun snapshotOffer(): GrabOffer? {
        val gap = lastGapM
        if (gap.isNaN()) return null
        return GrabOffer(
            partId = GrabCatalog.telescopeStand.id,
            moduleId = MODULE_ID,
            gapM = gap,
            insideReach = gap <= GRAB_HAND_RADIUS_M + GRAB_SHELL_SLACK_M,
        )
    }

    /** 当前蓄力 / 抓住的部位 id（`null` = 手上没东西）；影子仲裁用它判"连续性"。 */
    fun activePartId(): String? = hold.state().partId

    val charge: GrabHold.Charge? get() = hold.charge

    /** 刚握住时用命中壳，解锁后用跟手预览的位置。 */
    fun activeShell(): GrabShell? {
        val start = startInstallation ?: return if (hold.charge != null) lastHitShell else null
        val rig = port() ?: return null
        return TelescopeGrabShells.standShellM(start.assemblyPositionM, rig.mountScale.scale).translatedBy(dragDeltaM)
    }

    /**
     * 本帧判定真正用过的壳（`grab volume on` 的可视化层只读）。
     *
     * @param partId 部位 id；只认 `telescope.stand`
     */
    fun debugShells(partId: String?): List<GrabShell> =
        if (partId == GrabCatalog.telescopeStand.id) listOfNotNull(lastHitShell) else emptyList()

    /**
     * 支架的"握拳但未贴到"读数：把壳的实测距离与允许值、以及竖直 / 水平两个分量的位置一次写全。
     *
     * 只说"没贴到"无法区分是蹲得太低、站得太远，还是高度落在可抓段之外，所以这里把三组数都打出来。
     *
     * @param rig 当前安装（取装配根位置与缩放）
     * @param handM 掌心位置（米，Stage）
     * @return 一行读数（不含标签前缀，由 [GrabProbe] 拼）
     */
    private fun missLineFor(rig: TelescopeStandPort, handM: Vec3): String {
        val shell =
            TelescopeGrabShells.standShellM(
                assemblyPositionM = rig.installation.assemblyPositionM,
                scale = rig.mountScale.scale,
            )
        val lowY = shell.centerM.y - shell.halfHeightM
        val highY = shell.centerM.y + shell.halfHeightM
        val allowedRadius = shell.radiusM
        val horizontalM = hypot(handM.x - shell.centerM.x, handM.z - shell.centerM.z)
        val heightOk = handM.y >= lowY && handM.y <= highY
        val radiusOk = horizontalM <= allowedRadius
        val verdict =
            when {
                !heightOk && !radiusOk -> "高度与水平都超"
                !heightOk -> "高度超"
                else -> "水平超"
            }
        return String.format(
            Locale.US,
            "握拳但未够到望远镜支架（%s）：手=%s 距壳面=%.1fcm 判据≤%.1fcm 高度=%.2fm 允许[%.2f, %.2f]m 水平=%.2fm 允许≤%.2fm",
            verdict,
            handM.describe(),
            shell.gapM(handM) * 100f,
            TelescopeGrabShells.REACH_M * 100f,
            handM.y,
            lowY,
            highY,
            horizontalM,
            allowedRadius,
        )
    }
}

/** 本项目 `Vec3` → 双精度（逐分量搬运，米）。 */
private fun Vec3.toDoubleVec3(): DoubleVec3 =
    DoubleVec3(x.toDouble(), y.toDouble(), z.toDouble())

private const val TAG_TELESCOPE_GRAB = "SpaceTraveler"

/** 仲裁候选的模块标识（影子探针按它分组，不参与排序）。 */
private const val MODULE_ID = "telescope"
