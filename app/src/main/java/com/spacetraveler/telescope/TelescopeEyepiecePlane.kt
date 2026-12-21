package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleVec3
import java.util.Locale
import kotlin.math.sqrt

/**
 * 目镜像面盘**沿孔轴的位置**：眼睛远离时不动，眼睛贴近时始终留在相机前 `EYE_GAP_M`。
 *
 * ## 为什么需要它（2026-12-03 用户原话）
 *
 * 「当玩家摄像机进入目镜筒内时则由于目镜屏幕在摄像机后方导致无法看到目镜屏幕画面」。
 * 像面是一块固定在锚点上的平面：玩家把头凑进 106 mm 深的孔（内径 36 mm）以后，
 * 平面会落到相机**后面**，整个视场变成黑筒。
 *
 * 真实目镜不出这个问题 —— 视场光阑在目镜内部的固定位置，眼睛越近只是"看得越大"；
 * 而本平台的像面是一块有物理位置的几何面，所以只能让它**跟着相机走**。
 *
 * ## 口径（锚点本地坐标，米）
 *
 * ```
 * 锚点（眼杯顶上方 2 mm）        y =  0.000
 * 静止像面（孔口上方 2.5 mm）     y = +0.0005   ← 眼睛远时停在这里
 * 孔口（眼杯顶）                 y = -0.002
 * 筒底封板                       y = -0.108     ← 像面最深只能到 -0.107
 * ```
 *
 * 眼睛进到「静止像面 − `EYE_GAP_M`」以内之后，像面按 1:1 跟着眼走，
 * 直到筒底。眼睛越过筒底之后像面停在筒底上方 1 mm —— 再往下没有空间，
 * 而这种"整颗头穿过目镜"的姿势本来也不该出现在产品里。
 *
 * ## 横向门槛
 *
 * 只在**头显中点**横向偏移 ≤ [ENGAGE_LATERAL_M]（50 mm）时才让像面下沉。这个门槛
 * **不是观察孔半径**：平台给的是两眼中点，单眼贴孔时中点恒偏 `IPD/2 ≈ 31–35 mm`，
 * 按孔半径（18 mm）取会把唯一该跟随的姿势判成"头在孔外"（2026-12-03 真机实测）。
 * 仍要留门槛：头从侧面掠过望远镜时轴向高度也可能很小，那时玩家并没有在看孔里，
 * 把 36 mm 的圆盘拖到眼前会变成一块悬空的贴纸。
 */
object TelescopeEyepiecePlane {

    /** 目镜锚点比孔口平面（眼杯顶）高多少（米）：资产事实 `0.147 − 0.145`。 */
    const val ANCHOR_ABOVE_RIM_M: Double = 0.002

    /** 静止像面在孔口**上方**多少（米）：`TelescopeImageRig.PLANE_ABOVE_RIM_M` 的同一口径。 */
    const val REST_ABOVE_RIM_M: Double = 0.0025

    /** 静止像面在**锚点本地 +Y** 上的偏移（米）。 */
    const val REST_OFFSET_Y_M: Double = REST_ABOVE_RIM_M - ANCHOR_ABOVE_RIM_M

    /** 筒底封板在锚点本地 +Y 上的位置（米）：`0.039 − 0.147`（资产事实）。 */
    const val BORE_BOTTOM_OFFSET_Y_M: Double = -0.108

    /** 像面可以下沉到的最深位置（米）：筒底封板上方 1 mm，避免与封板共面闪烁。 */
    const val DEEPEST_OFFSET_Y_M: Double = BORE_BOTTOM_OFFSET_Y_M + 0.001

    /**
     * 相机与像面之间要保持的距离（米）：**30 mm**。
     *
     * ## 为什么不是用户原话的 5 mm（2026-12-03 第二次真机反馈后改）
     *
     * 用户要求的是「约 0.5 厘米」，但像面是**几何面**：几何离相机太近会被平台的
     * **近裁剪面**整块切掉，玩家看到的不是"贴着眼的画面"而是"什么都没有"——
     * 与"像面没跟随"在头显里长得一模一样，光看画面分不出是哪一种。
     *
     * 本平台的近裁剪面**不可设、也读不到**（`docs/knowledge-base/pico-emulator/06-api-surface.md`
     * §4.0.7 用深度精度反演出 0.043–0.14 m 两个不自洽的拟合值，量不出真值）。5 mm
     * 落在任何运行时的近裁剪面里侧，属于**必然看不见**的取值；30 mm 是"还像贴着眼"
     * 与"几乎肯定在近裁剪面之外"的折中，孔深 106 mm 里仍有 76 mm 的跟随行程。
     *
     * 真机上如果 30 mm 仍被切掉（孔里还是空筒），用 `telescope gap <毫米>` 往上试
     * （1…100 mm），量出真机近裁剪面后把这里改成实测值 —— 公式不用动，只改这个常数。
     */
    const val EYE_GAP_M: Double = 0.030

    /**
     * 让像面跟随的横向门槛（米）：**0.050**。
     *
     * ## 为什么不是孔半径 0.018（2026-12-03 真机实测踩坑）
     *
     * 平台给的眼位是**头显位姿**（`HMDTrackingProvider.latestData.hmdPose.position`），
     * 它是两眼中点附近，不是渲染用的那只眼。玩家把**一只眼**贴到目镜上时，
     * 两眼中点必然横向偏出孔轴 `IPD/2 ≈ 0.031–0.035 m`（成年人瞳距 62–70 mm）——
     * 于是 `0.018` 这条门槛把"正对着目镜看"这个**唯一该跟随的姿势**判成了"头在孔外"，
     * 像面永远停在静止位置、相机一进筒就落在像面后面，真机看到的就是黑筒。
     *
     * 50 mm = `IPD/2` 上界 35 mm + 15 mm 目镜对准余量。超过 50 mm 时玩家已经
     * 明显偏在孔外（看不到像面），此时再跟随只会把圆盘拖到脸侧，所以仍然拦掉。
     */
    const val ENGAGE_LATERAL_M: Double = 0.050

    /**
     * 让像面跟随的**最深处眼位**（米，锚点本地 +Y）：筒底再往下 50 mm。
     *
     * 筒底 `-0.108`；比这再低 5 cm 说明玩家站在望远镜**下方**（不是在看孔里）。
     * 没有这条下限时，横向门槛放宽到 50 mm 会让"站在目镜轴线正下方"误触发跟随。
     */
    const val ENGAGE_LOWEST_EYE_Y_M: Double = -0.158

    /**
     * 算像面在锚点本地 +Y 上的偏移。
     *
     * @param eyeLocalM 眼睛在**锚点本地坐标**里的位置（米，未乘整机缩放）；
     *   `null` / 含非有限分量 = 没有眼位，按静止处理
     * @param gapM 相机与像面要保持的间隙（米）；默认 [EYE_GAP_M]。
     *   只给调试指令（`telescope gap`）改，用来在真机上量"近裁剪面到底切多近"；
     *   超出 `[MIN_GAP_M, MAX_GAP_M]` 的值按最近边界夹住
     * @return 像面本地 +Y 偏移（米）：`[DEEPEST_OFFSET_Y_M, REST_OFFSET_Y_M]`
     */
    fun offsetY(eyeLocalM: DoubleVec3?, gapM: Double = EYE_GAP_M): Double {
        val rest = REST_OFFSET_Y_M
        val eye = eyeLocalM ?: return rest
        if (!eye.x.isFinite() || !eye.y.isFinite() || !eye.z.isFinite()) return rest
        val lateral = sqrt(eye.x * eye.x + eye.z * eye.z)
        if (lateral > ENGAGE_LATERAL_M) return rest
        if (eye.y < ENGAGE_LOWEST_EYE_Y_M) return rest
        val wanted = eye.y - effectiveGapM(gapM)
        if (wanted >= rest) return rest
        return wanted.coerceAtLeast(DEEPEST_OFFSET_Y_M)
    }

    /**
     * 实际生效的间隙（米）：把调试值夹进 `[MIN_GAP_M, MAX_GAP_M]`，非有限值退回 [EYE_GAP_M]。
     *
     * 下限 1 mm 防止像面与相机共面闪烁；上限 100 mm 保证"贴脸"这件事还成立
     * （再远就不该叫跟随间隙了，直接改常量）。
     */
    fun effectiveGapM(gapM: Double): Double =
        if (!gapM.isFinite()) EYE_GAP_M else gapM.coerceIn(MIN_GAP_M, MAX_GAP_M)

    /**
     * 眼睛进入筒内多深（米）：`静止像面 − 眼睛`，负数 = 眼睛还在静止像面之外。
     *
     * 只用于日志与单测；产品判定一律用 [offsetY]。
     */
    fun eyeDepthBelowRestM(eyeLocalM: DoubleVec3?): Double? {
        val eye = eyeLocalM ?: return null
        if (!eye.y.isFinite()) return null
        return REST_OFFSET_Y_M - eye.y
    }

    /** 一行读数（`telescope status` 用）。 */
    fun describe(
        planeOffsetY: Double,
        eyeLocalM: DoubleVec3?,
        gapM: Double = EYE_GAP_M,
    ): String {
        val gapText =
            if (eyeLocalM == null || !eyeLocalM.y.isFinite()) {
                "眼位=未知"
            } else {
                val lateral = sqrt(eyeLocalM.x * eyeLocalM.x + eyeLocalM.z * eyeLocalM.z)
                val engaged = TelescopeEyepiecePlane.offsetY(eyeLocalM, gapM) < REST_OFFSET_Y_M
                String.format(
                    Locale.US,
                    "眼位y=%+.1fmm 侧向=%.1fmm 跟随=%s",
                    eyeLocalM.y * 1000.0,
                    lateral * 1000.0,
                    if (engaged) "是" else "否",
                )
            }
        return String.format(
            Locale.US,
            "像面y=%+.1fmm（静止%+.1fmm 筒底%+.1fmm 跟随间隙%.0fmm）%s",
            planeOffsetY * 1000.0,
            REST_OFFSET_Y_M * 1000.0,
            DEEPEST_OFFSET_Y_M * 1000.0,
            effectiveGapM(gapM) * 1000.0,
            gapText,
        )
    }

    /** 间隙下限（米）：1 mm，再小像面与相机共面会闪。 */
    const val MIN_GAP_M: Double = 0.001

    /** 间隙上限（米）：100 mm，再大就不叫"贴脸跟随"了，应当直接改 [EYE_GAP_M]。 */
    const val MAX_GAP_M: Double = 0.100
}
