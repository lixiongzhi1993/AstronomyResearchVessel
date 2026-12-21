package com.spacetraveler.hud.adapter

import android.util.Log
import com.spacetraveler.hud.HudDeckVisiblePanel
import com.spacetraveler.hud.HudPanelPoint
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.hud.HudRowEntities
import com.spacetraveler.interaction.HudDeckSurfaceId
import com.spacetraveler.interaction.SpatialClick
import com.spacetraveler.interaction.SpatialSurface
import com.spacetraveler.interaction.TapPanelPlane
import com.spacetraveler.interaction.panelUvOf
import com.spacetraveler.math.Vec3

/**
 * 四屏 HUD 的**平台可点面**（`surfaceId = "hud.deck.panel"`）。
 *
 * ## 为什么需要它（BUG-0303）
 *
 * 四屏面板此前只挂 `ModelComponent`：平台的眼追选不中、捏合给不出落点，
 * 点击只能靠本项目自建射线 + 26 关节分类。真机纯手势环境（没有手柄扳机）里，
 * "看着按钮捏一下"因此**永远不会发生** —— 系统侧连续打印 `right touch down pinch = 1`，
 * 应用侧一次点击都没有。
 *
 * 接上之后链路变成平台标准的那条：
 *
 * ```
 * 平台射线命中碰撞体 → SpatialTapValue.position（ViewCoordinateSpace.Local）
 *   → content.spacePointOf 换成 Stage 米 → SpatialInputHub → 本类 contains/consume
 *   → 记下"点到了哪块屏的第几个格子" → 组合根下一帧执行动作
 * ```
 *
 * ## 为什么 consume 只排队、不执行
 *
 * 平台的点击回调在 Compose 输入线程上；而动作会改飞行会话、清航线、切 HUD 内容 ——
 * 这些必须在帧循环里做（`modular-decoupling.mdc` §三：回调里不做重活、不跨线程写状态）。
 * 所以本类只保留一次**待执行点击**，由组合根在下一帧取走（[takePendingTap]）。
 *
 * ## 几何：与绘制共用同一份
 *
 * 命中不重新推一遍面板姿态，而是吃"这一帧真的画出来"的 [HudDeckVisiblePanel]
 * （阻尼后姿态、展开动画中的实际宽度、沿右方向的滑出偏移）。两份真值源必然漂移成
 * "看得见点不中"，这是本项目已经踩过两次的坑（BUG-0020 / BUG-0300）。
 *
 * 线程：`contains` / `consume` 由 Compose 输入线程调用；[takePendingTap] 由渲染线程调用。
 * 两者之间只交换一个不可变的 [PendingTap]，用 `@Volatile` 保证可见性。
 *
 * @param panels 读取"本帧真正画出来的面板"（缺项 = 该屏这一帧不可点）
 */
class HudDeckSurface(private val panels: () -> Map<HudPanelSlot, HudDeckVisiblePanel>) : SpatialSurface {

    /**
     * 一次等组合根执行的点击：哪块屏 + 屏内归一化落点 + 平台直接给的行下标。
     *
     * @param slot 被点的面板
     * @param point 屏内归一化落点（`u` 左→右、`v` 上→下，已钳在 `[0,1]`）
     * @param targetRow 平台 `targetEntity` 解析出的 hud-4 行下标（BUG-0307 H8）；
     *   `null` = 平台没给（模拟器 / 尚未拆行实体），动作侧退回 `uv` 反推
     * @param kind 平台识别出的交互方式（`GAZE_PINCH` / `DIRECT_PINCH` / `POKE` …）；
     *   只用于读数（L3：每次点击必须记 kind 与是否被接受），不参与落点判定
     * @param receivedAtMs 点击进入应用的时刻（毫秒）；`0` = 没有（非平台入口）
     * @param targetEntityName 平台给的原始实体名；`null` = 平台没给（读数用）
     */
    data class PendingTap(
        val slot: HudPanelSlot,
        val point: HudPanelPoint,
        val targetRow: Int? = null,
        val kind: com.spacetraveler.interaction.ClickKind? = null,
        val receivedAtMs: Long = 0L,
        val targetEntityName: String? = null,
    )

    override val surfaceId: String = SURFACE_ID

    /** 待执行的平台点击；`null` = 没有。只由输入线程写、渲染线程取走。 */
    @Volatile
    private var pendingTap: PendingTap? = null

    /** 最近一次被点到的屏（日志判读用；不是状态，只是证据）。 */
    @Volatile
    private var lastTappedSlot: HudPanelSlot? = null

    override fun contains(pointM: Vec3): Boolean = panelAt(pointM) != null

    override fun consume(pointM: Vec3): Boolean =
        record(pointM, targetEntityName = null, kind = null, receivedAtMs = 0L)

    /**
     * 平台点击（带目标实体）：拆了行实体之后，**平台直接说点在哪一行**。
     *
     * 这里只把行下标解析出来一起存进 [PendingTap]，落点仍然按同一套几何算 ——
     * 两条读数都留着，才能在真机上比对"实体行"与"uv 反推行"是否一致（H8 的判据）。
     */
    override fun consume(click: SpatialClick): Boolean =
        record(
            pointM = click.pointM,
            targetEntityName = click.targetEntityName,
            kind = click.kind,
            receivedAtMs = click.receivedAtMs,
        )

    /** 看一眼有没有待执行点击（**不取走**；帧内决定这一帧要不要打完整读数行用）。 */
    fun peekPendingTap(): PendingTap? = pendingTap

    /**
     * 记下一次点击（两条入口共用的唯一落点路径）。
     *
     * @param pointM 落点（Stage 米）
     * @param targetEntityName 平台给的目标实体名；`null` = 平台没给
     * @return `true` = 落点落在某块屏上并已排队
     */
    private fun record(
        pointM: Vec3,
        targetEntityName: String?,
        kind: com.spacetraveler.interaction.ClickKind?,
        receivedAtMs: Long,
    ): Boolean {
        val hit = panelAt(pointM) ?: return false
        // 实体名里的槽位必须与几何归属一致才采信（防止点到 A 屏却按 B 屏的行号执行）
        val targetRow = HudRowEntities.rowOf(targetEntityName, hit.first)
        pendingTap =
            PendingTap(
                slot = hit.first,
                point = hit.second,
                targetRow = targetRow,
                kind = kind,
                receivedAtMs = receivedAtMs,
                targetEntityName = targetEntityName,
            )
        lastTappedSlot = hit.first
        Log.i(
            TAG_HUD_SURFACE,
            "HUD 平台点击：屏=${hit.first.hudId} uv=(${"%.2f".format(hit.second.u)}," +
                "${"%.2f".format(hit.second.v)}) 行实体=${targetRow ?: "—"}" +
                " 实体名=${targetEntityName ?: "—"} kind=${kind?.name ?: "—"}" +
                " 落点=${pointM.describe()} → 下一帧执行",
        )
        return true
    }

    /**
     * 取走待执行点击（渲染线程，每帧调一次）。
     *
     * @return 本帧要执行的点击；`null` = 这一帧没有被平台点过
     */
    fun takePendingTap(): PendingTap? {
        val tap = pendingTap ?: return null
        pendingTap = null
        return tap
    }

    /** 一行诊断读数（`hud status` 用）。 */
    fun statusLine(): String {
        val count = panels().count { it.value.widthM > 0f && it.value.heightM > 0f }
        return "平台可点面=$SURFACE_ID 可点屏=$count/${HudPanelSlot.entries.size} " +
            "最近点击=${lastTappedSlot?.hudId ?: "—"} 待执行=${pendingTap != null}"
    }

    /**
     * 落点落在哪块屏的哪个格子。
     *
     * 面板的局部坐标由 [HudDeckVisiblePanel] 给的两个正交轴定义（与绘制同一份）：
     * `right` 右方向、`up` 上方向、`toEye` 法向。厚度带放宽到 [DEPTH_TOLERANCE_M]：
     * 平台给的是碰撞盒表面上的点，而碰撞盒厚度由 `attachInteractableSurface` 决定，
     * 取 0.05 m 足以覆盖"落在正面 / 背面 / 边缘"三种情况，又不会穿过 1 m 外的另一块屏。
     *
     * @return 屏 + 屏内归一化落点；不在任何屏上时 `null`
     */
    private fun panelAt(pointM: Vec3): Pair<HudPanelSlot, HudPanelPoint>? {
        val visible = panels()
        for (slot in HudPanelSlot.entries) {
            val panel = visible[slot] ?: continue
            // 完全收起（宽度为 0）的屏不可点：那块位置只剩一条竖线，点它不该有动作
            if (!(panel.widthM > 0f) || !(panel.heightM > 0f)) continue
            val pose = panel.visiblePose
            // 投影与"落点 → 行"共用同一个纯函数（`tapLandingResolve` 的底层）：
            // HUD 命中、平板、播放条以后都走它，避免每块面各写一份面内坐标公式。
            val uv =
                panelUvOf(
                    panel =
                        TapPanelPlane(
                            centerM = pose.centerM,
                            toEye = pose.toEye,
                            upAxis = pose.upAxis,
                            widthM = panel.widthM,
                            heightM = panel.heightM,
                        ),
                    pointM = pointM,
                ) ?: continue
            return slot to HudPanelPoint(u = uv.u, v = uv.v)
        }
        return null
    }
}

/** 路由 / 架构闸 / 调试通道共用的一串 id（定义在领域层，见 [HudDeckSurfaceId]）。 */
const val HUD_DECK_SURFACE_ID: String = HudDeckSurfaceId.DECK_PANEL

/** 本地常量别名：类内部读起来短，外部（目录表）用 [HUD_DECK_SURFACE_ID]。 */
private const val SURFACE_ID: String = HUD_DECK_SURFACE_ID

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_HUD_SURFACE = "SpaceTraveler"
