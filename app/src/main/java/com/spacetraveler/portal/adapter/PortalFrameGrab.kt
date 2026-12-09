package com.spacetraveler.portal.adapter

import android.util.Log
import com.spacetraveler.interaction.FurnitureGrabPort
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.Vec3
import com.spacetraveler.portal.DoorPose
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.portal.PairedPortalModel
import com.spacetraveler.portal.portalFrameShellOf
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 传送门**门框**的整件搬动（用户 2026-12-07 R5.6：3 s 自锁定，整门平移 + 旋转）。
 *
 * ## 抓框不抓门面
 *
 * 门面是 Portal 窗面（里面在放另一端的世界）。抓它的语义与"抓一块正在播放的屏幕"相同，
 * 而且窗面自己有几帧的采样 / 穿行判定。清单登记的是 `portal` 部位、抓握区 `门框`
 * （见 [GrabCatalog.portal]）。
 *
 * ## 拖动期间进移动锁
 *
 * [CabinPortalRig.setMoving]`(true)` 会让两侧全透明并拒绝穿行（R9）：拖动中的门两侧是
 * 同一块几何的两个面，此时"从门里走过去"要么穿到一半被搬走、要么把玩家送进出舱流程。
 * 松手提交后解锁，穿行判定照旧。
 *
 * ## 落点只改"水平位置 + 偏航"
 *
 * 门框是站在地板上的：拖高 / 拖低只改手的位置，门仍然落回它原来那块地板（`floorYM` 不动）。
 * 抬起来的门没有"门槛"可踩，穿行判定会给出穿越空中的假结论。
 *
 * ## 拖动节流
 *
 * [PortalDoorRig.place] 每次都会写 ECS 并打一行日志。60 Hz 全量调用会把日志冲掉，
 * 所以位移 < [PREVIEW_MOVE_EPSILON_M] 且偏航 < [PREVIEW_YAW_EPSILON_RAD] 时跳过这一次写。
 *
 * @param rig 取舱内门 rig（`null` = 还没建门：未停靠 / 没有共享宇宙世界）
 */
class PortalFrameGrab(private val rig: () -> CabinPortalRig?) : FurnitureGrabPort {

    /** 部位 id：与 [GrabCatalog.portal] 同一个字符串（状态机靠它判"同一部位"）。 */
    override val partId: String = GrabCatalog.portal.id

    /** 门已摆出来、且没在别人的移动锁里时才可抓。 */
    override val available: Boolean
        get() {
            val door = rig() ?: return false
            return door.pose != null && !door.isMoving
        }

    /**
     * 门框几何中心（Stage 米）：水平取门心，高度取门框外沿的一半。
     *
     * 用外沿而不是开口：玩家抓的是框（`OPENING_*` 里面是空的）。
     */
    override val anchorM: Vec3
        get() {
            val pose = rig()?.pose ?: return Vec3.ZERO
            return Vec3(
                pose.centerM.xM.toFloat(),
                (pose.floorYM + PairedPortalModel.FRAME_OUTER_HEIGHT_M / 2.0).toFloat(),
                pose.centerM.zM.toFloat(),
            )
        }

    /**
     * 抓握区半径：门框半宽（0.85 m）。
     *
     * 只作为"门有多宽"的读数用；**判定走 [shell] 的长方体**，不再用这个大球 ——
     * 半径 0.85 m 的球会把门洞正中、门后 0.8 m 的空中都判成"贴住"（站在门里就能搬门）。
     */
    override val radiusM: Float
        get() = (PairedPortalModel.FRAME_OUTER_WIDTH_M / 2.0).toFloat()

    /**
     * 门框的**凸体近似**（2026-12-08，§2.1）：2 段立柱 OBB + 1 段横梁 OBB，**门洞内是空的**。
     *
     * 旧实现是 `1.70 × 2.20 × 0.30 m` 的一个长方体：它把门洞也裹在里面，
     * 于是站在门洞里、门后 0.5 m 的空中都会被判成"贴着门框"，握拳 3 s 就能把门搬走。
     * 几何本身在 [portalFrameShellOf]（纯函数，JVM 可测），这里只做"取位姿 + 递进去"。
     */
    override val shell: GrabShell?
        get() {
            if (!available) return null
            val pose = rig()?.pose ?: return null
            return portalFrameShellOf(
                centerXM = pose.centerM.xM.toFloat(),
                centerZM = pose.centerM.zM.toFloat(),
                floorYM = pose.floorYM.toFloat(),
                yawRadians = pose.yawRadians,
            )
        }

    /** 抓起那一刻的门位姿；`null` = 没在拖。 */
    private var startPose: DoorPose? = null

    /** 上一次真的写进 ECS 的位姿（节流用）。 */
    private var lastPlacedPose: DoorPose? = null

    override fun beginDrag(): Boolean {
        val door = rig() ?: return false
        val pose = door.pose ?: return false
        startPose = pose
        lastPlacedPose = pose
        door.setMoving(true, "抓握门框")
        return true
    }

    override fun previewOffset(deltaM: Vec3, yawRadians: Float) {
        val start = startPose ?: return
        val target = poseOf(start, deltaM, yawRadians)
        val last = lastPlacedPose
        if (last != null && closeEnough(last, target)) return
        lastPlacedPose = target
        rig()?.place(target)
    }

    override fun clearPreview() {
        val start = startPose ?: return
        lastPlacedPose = start
        rig()?.place(start)
    }

    override fun commit(deltaM: Vec3, yawRadians: Float): Boolean {
        val start = startPose ?: return false
        startPose = null
        val door = rig() ?: return false
        val target = poseOf(start, deltaM, yawRadians)
        lastPlacedPose = target
        door.place(target)
        door.setMoving(false, "门框落位")
        Log.i(
            TAG_PORTAL_GRAB,
            "PORTAL-GRAB: 松手落位 " + PairedPortalModel.describe("门", target),
        )
        return true
    }

    /** 取消这次搬动（门被收起 / 场景释放）：写回起始位姿并解锁。 */
    fun cancel() {
        val start = startPose
        startPose = null
        val door = rig()
        if (start != null && door != null) {
            lastPlacedPose = start
            door.place(start)
            door.setMoving(false, "抓握取消")
        }
    }

    /**
     * 按"起始位姿 + 位移（+ 偏航）"算新位姿：水平随 `(x, z)`，高度锁定 `floorYM`。
     *
     * @param start 起始位姿
     * @param deltaM 相对抓起那一刻的位移（米，Stage）
     * @param yawRadians 相对抓起那一刻的偏航（弧度，绕 +Y）
     */
    private fun poseOf(start: DoorPose, deltaM: Vec3, yawRadians: Float): DoorPose =
        DoorPose(
            centerM = HorizontalPoint(
                xM = start.centerM.xM + deltaM.x,
                zM = start.centerM.zM + deltaM.z,
            ),
            floorYM = start.floorYM,
            yawRadians = normalizeRadians(start.yawRadians + yawRadians),
        )

    /** 两次位姿是否近到不用重写（位移 < 2 cm 且偏航 < 2°）。 */
    private fun closeEnough(a: DoorPose, b: DoorPose): Boolean {
        val moved = hypot(b.centerM.xM - a.centerM.xM, b.centerM.zM - a.centerM.zM)
        val turned = abs(normalizeRadians(b.yawRadians - a.yawRadians))
        return moved < PREVIEW_MOVE_EPSILON_M && turned < PREVIEW_YAW_EPSILON_RAD
    }
}

private const val TAG_PORTAL_GRAB = "SpaceTraveler"

/** 拖动预览的最小位移（米）：2 cm ≈ 手指抖动，重写 ECS 并打日志没有意义。 */
private const val PREVIEW_MOVE_EPSILON_M: Double = 0.02

/** 拖动预览的最小偏航（弧度）：2° ≈ 手腕抖动。 */
private val PREVIEW_YAW_EPSILON_RAD: Double = Math.toRadians(2.0)

/**
 * 偏航归一化到 `(−π, π]`（弧度）。
 *
 * 门位姿的偏航只需要"朝向"，累加后不做归一化会一直涨（转十圈 = 20π），
 * 与 [PairedPortalModel.frontDirection] 的三角函数比较时会出现精度损失。
 */
private fun normalizeRadians(radians: Float): Float {
    var value = radians.toDouble()
    val twoPi = 2.0 * Math.PI
    value -= twoPi * Math.floor((value + Math.PI) / twoPi)
    return value.toFloat()
}
