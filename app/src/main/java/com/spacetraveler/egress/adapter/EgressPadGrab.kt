package com.spacetraveler.egress.adapter

import android.util.Log
import com.spacetraveler.egress.PortalPlacement
import com.spacetraveler.egress.PortalSpot
import com.spacetraveler.interaction.FurnitureGrabPort
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 舱内**地面传送出口**的整件搬动（用户 2026-12-11：自锁定抓握、松手落到地面水平放置）。
 *
 * ## 与立式门框不是同一件东西
 *
 * `PortalFrameGrab` 搬的是立式门框（`GrabCatalog.portal`，现已停用）；这里搬的是
 * 地面台子（`GrabCatalog.teleportPad`，id `teleport.pad`）。两者共用 id 会让
 * [com.spacetraveler.tablet.CabinFurnitureGrab] 把"先摸门框、再摸台子"当成同一部位继续计时。
 *
 * ## 拖动只写预览，松手才落位
 *
 * [previewOffset] 只写实体变换；[commit] 才更新 [EgressHatchRig.spot]。
 * 这与其它家具同一条规则：搬一半被打断（切 Stage / 家具被收起）能靠 [cancel] 写回原位，
 * 不会留下"半路上的位置"被当成玩家的选择。
 *
 * ## 永远是"地面水平"
 *
 * 位移只取水平分量，Y 由 [PortalSpot.floorYM] 决定（[EgressHatchRig.place] 写
 * `floorY + 贴地偏移`）；偏航只绕 +Y。所以无论玩家手腕怎么抬 / 怎么翻，台子放手后
 * 都躺在地板上，不会悬空或斜插进地面。
 *
 * ## 不卡进墙
 *
 * [PortalPlacement.clampHatchCenter] 把目标中心夹回原地板内缩
 * （台子半径 0.55 m + 边缘余量 0.05 m）。拖动预览也走同一条夹取，所以玩家看到的
 * 预览位置就是最终位置，不会"松手才突然跳回"。
 *
 * @param rig 取舱内传送出口实体（`null` / `spot == null` = 现在不可抓）
 * @param playerFloor 当前玩家脚下（头部水平投影，米）；只用于把"离人多远"写成日志
 */
class EgressPadGrab(
    private val rig: () -> EgressHatchRig?,
    private val playerFloor: () -> HorizontalPoint,
) : FurnitureGrabPort {

    /** 部位 id：与 [GrabCatalog.teleportPad] 同一个字符串（状态机靠它判"同一部位"）。 */
    override val partId: String = GrabCatalog.teleportPad.id

    /** 台子已摆出来（停靠中、没被收起）才可抓。 */
    override val available: Boolean
        get() = rig()?.spot != null

    /**
     * 抓握点（米，内容空间）= 台子几何中心。
     *
     * 高度取台子半高：模型总高 0.166 m，抓台面中心比抓地面中心更贴近"手贴上去"的真实位置。
     */
    override val anchorM: Vec3
        get() {
            val spot = rig()?.spot ?: return Vec3.ZERO
            return Vec3(
                spot.centerM.xM.toFloat(),
                (spot.floorYM + PAD_HALF_HEIGHT_M).toFloat(),
                spot.centerM.zM.toFloat(),
            )
        }

    /** 抓握区半径（米）：台子水平半径。判定实际走 [shell] 的扁圆柱。 */
    override val radiusM: Float
        get() = PAD_VISUAL_RADIUS_M

    /**
     * 台子的**凸体近似**：半径 0.50 m、半高 0.083 m 的实心圆柱。
     *
     * 用球会把"手悬在台子正上方 50 cm"也算贴住；用扁圆柱只有真的摸到台面 / 侧沿才算。
     */
    override val shell: GrabShell?
        get() {
            if (!available) return null
            val spot = rig()?.spot ?: return null
            return GrabShell.Cylinder(
                centerM =
                    Vec3(
                        spot.centerM.xM.toFloat(),
                        (spot.floorYM + PAD_HALF_HEIGHT_M).toFloat(),
                        spot.centerM.zM.toFloat(),
                    ),
                axisM = Vec3.UP,
                halfHeightM = PAD_HALF_HEIGHT_M,
                radiusM = PAD_VISUAL_RADIUS_M,
            )
        }

    /** 抓起那一刻的摆位；`null` = 没在拖。 */
    private var startSpot: PortalSpot? = null

    /** 抓起那一刻的偏航（弧度）。 */
    private var startYawRadians: Float = 0f

    /** 上一次真的写进 ECS 的位置 / 偏航（节流用）。 */
    private var lastCenterM: HorizontalPoint? = null
    private var lastYawRadians: Float = 0f

    override fun beginDrag(): Boolean {
        val hatch = rig() ?: return false
        val spot = hatch.spot ?: return false
        startSpot = spot
        startYawRadians = hatch.yawRadians
        lastCenterM = spot.centerM
        lastYawRadians = hatch.yawRadians
        return true
    }

    override fun previewOffset(deltaM: Vec3, yawRadians: Float) {
        val start = startSpot ?: return
        val target = targetSpot(start, deltaM, startYawRadians + yawRadians) ?: return
        // 2 cm / 2° 以内是手抖：重写 ECS 并打一行日志没有意义（与门框同一条节流）。
        val lastCenter = lastCenterM
        val moved = lastCenter == null || hypot(
            target.centerM.xM - lastCenter.xM,
            target.centerM.zM - lastCenter.zM,
        ) >= PREVIEW_MOVE_EPSILON_M
        val targetYaw = startYawRadians + yawRadians
        val turned = abs(normalizeRadians(targetYaw - lastYawRadians)) >= PREVIEW_YAW_EPSILON_RAD
        if (!moved && !turned) return
        lastCenterM = target.centerM
        lastYawRadians = targetYaw
        rig()?.place(target, targetYaw)
    }

    override fun clearPreview() {
        val start = startSpot ?: return
        lastCenterM = start.centerM
        lastYawRadians = startYawRadians
        rig()?.place(start, startYawRadians)
    }

    override fun commit(deltaM: Vec3, yawRadians: Float): Boolean {
        val start = startSpot ?: return false
        val targetYaw = startYawRadians + yawRadians
        val target = targetSpot(start, deltaM, targetYaw)
        if (target == null) {
            // 地板小到连夹取都放不下：写回原位，别把台子留在墙里。
            clearPreview()
            startSpot = null
            Log.w(TAG_EGRESS_PAD_GRAB, "EGRESS-PAD-GRAB: 落位失败（地板放不下）→ 写回原位")
            return false
        }
        startSpot = null
        lastCenterM = target.centerM
        lastYawRadians = targetYaw
        rig()?.place(target, targetYaw)
        Log.i(
            TAG_EGRESS_PAD_GRAB,
            "EGRESS-PAD-GRAB: 松手落位 ${PortalPlacement.describe(target)} " +
                "偏航=${String.format(java.util.Locale.US, "%.1f", Math.toDegrees(targetYaw.toDouble()))}°",
        )
        return true
    }

    /** 取消这次搬动（家具被收起 / 场景释放）：写回起始位姿。 */
    fun cancel() {
        val start = startSpot ?: return
        startSpot = null
        lastCenterM = start.centerM
        lastYawRadians = startYawRadians
        rig()?.place(start, startYawRadians)
    }

    /**
     * 起始位姿 + 水平位移 → 新的摆放位。
     *
     * @param start 起始摆位（提供地板边界）
     * @param deltaM 相对抓起那一刻的位移（米，内容空间）
     * @param yawRadians 目标绝对偏航（弧度，绕 +Y）
     * @return 夹进地板后的摆位；地板放不下时 `null`
     */
    private fun targetSpot(start: PortalSpot, deltaM: Vec3, yawRadians: Float): PortalSpot? {
        val raw =
            HorizontalPoint(
                xM = start.centerM.xM + deltaM.x,
                zM = start.centerM.zM + deltaM.z,
            )
        val clamped = PortalPlacement.clampHatchCenter(raw, start) ?: return null
        val player = playerFloor()
        return start.copy(
            centerM = clamped,
            // 搬过之后"离默认位多远"已经没有意义，这里改写为"离玩家脚下多远"，日志仍然可用。
            distanceFromPlayerM = hypot(player.xM - clamped.xM, player.zM - clamped.zM),
            clampedIntoFloor = true,
        )
    }
}

private const val TAG_EGRESS_PAD_GRAB = "SpaceTraveler"

/** 台子半高（米）：模型总高 0.166 m，抓握圆柱取一半。 */
private const val PAD_HALF_HEIGHT_M = 0.083f

/** 台子水平半径（米）：处理后模型水平最大半径 0.506 m，取 0.50 m 作为抓握壳。 */
private const val PAD_VISUAL_RADIUS_M = 0.50f

/** 拖动预览的最小位移（米）：2 cm ≈ 手指抖动。 */
private const val PREVIEW_MOVE_EPSILON_M = 0.02

/** 拖动预览的最小偏航（弧度）：2° ≈ 手腕抖动。 */
private val PREVIEW_YAW_EPSILON_RAD: Double = Math.toRadians(2.0)

/** 偏航归一化到 `(−π, π]`（弧度）；累加后不归一化会一直涨。 */
private fun normalizeRadians(radians: Float): Float {
    var value = radians.toDouble()
    val twoPi = 2.0 * Math.PI
    value -= twoPi * kotlin.math.floor((value + Math.PI) / twoPi)
    return value.toFloat()
}
