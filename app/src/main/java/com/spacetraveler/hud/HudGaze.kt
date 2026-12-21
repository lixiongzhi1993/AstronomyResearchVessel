package com.spacetraveler.hud

import com.spacetraveler.math.Vec3
import kotlin.math.acos

/**
 * 视线 → 面板上的一点（归一化）。命中不到时返回 `null`。
 *
 * ## 只认"头朝向"，不认眼动
 *
 * 平台给的是头姿（`HeadPose.forward`），不是眼动向量。于是"注视落点"是本方法的
 * 主要误差源：**头动比眼动粗得多**，斜着看时落点能偏 1–2°。所以命中区域一律做厚
 * （滑块是一条 32 px 的带、行星行是整行 44 px 高），而不是靠精确瞄准。
 *
 * ## 判定链
 *
 * 1. 必须**面向**面板：`forward` 与面板正面（[HudPanelPose.toEye]）的夹角 < 90°。
 *    背对时射线从背面穿出，算出来的点会落在面板"镜像"的位置上。
 * 2. 射线与面板平面的交点必须在眼睛前方 [MIN_DISTANCE_M]–[MAX_DISTANCE_M] 之间：
 *    贴着面板（<15 cm）或远到不可能（>4 m）都不算。
 * 3. 交点换到面板局部（[HudPanelPose.rightAxis] / [HudPanelPose.upAxis]）后，
 *    落在 `|dx| ≤ w/2`、`|dy| ≤ h/2` 之内才算命中。
 *
 * @param pose 面板**当前**（阻尼后）姿态；用目标姿态会让"正在跟上"的那几帧判错
 * @param viewer 观察者位姿（只用 [HudViewerPose.eyeM] 与 [HudViewerPose.forward]）
 * @param widthM 面板物理宽度（米）
 * @param heightM 面板物理高度（米）
 * @return 归一化命中点（`u` 从左到右、`v` 从上到下）；没命中返回 `null`
 */
fun hudPanelGazePoint(
    pose: HudPanelPose,
    viewer: HudViewerPose,
    widthM: Float,
    heightM: Float,
): HudPanelPoint? {
    val normal = pose.toEye.normalized()
    if (normal == Vec3.ZERO) return null
    val forward = viewer.forward.normalized()
    if (forward == Vec3.ZERO) return null
    val denominator = Vec3.dot(forward, normal)
    // 视线与面板正面夹角 ≥ 90°（或几乎平行）：不是"在看面板"
    if (denominator > -MIN_FACING_COSINE) return null

    val toCenter = pose.centerM - viewer.eyeM
    val distanceAlongRay = Vec3.dot(toCenter, normal) / denominator
    if (distanceAlongRay < MIN_DISTANCE_M || distanceAlongRay > MAX_DISTANCE_M) return null

    val hitPoint = viewer.eyeM + forward * distanceAlongRay
    val offset = hitPoint - pose.centerM
    val dx = Vec3.dot(offset, pose.rightAxis())
    val dy = Vec3.dot(offset, pose.upAxis)
    if (widthM <= 0f || heightM <= 0f) return null
    val u = dx / widthM + 0.5f
    // 图像第 0 行在顶部，与世界 +Y 相反
    val v = 0.5f - dy / heightM
    if (u !in 0f..1f || v !in 0f..1f) return null
    return HudPanelPoint(u = u, v = v)
}

/**
 * 注视图标 / 门框判定的历史入口。
 *
 * 2026-12-03 起收起态不再有"中央 3° 图标"（四屏各自按视线展开，见 [HudDeckRuntime]），
 * 所以这里只保留"视线是否落在某块面板的收起位置上"这一件事，
 * 由 [hudDeckPick] 按**目标姿态**判（收起态没有可见四边形可判）。
 *
 * @param pose 面板（收起态 = 竖线所在处）姿态
 * @param viewer 观察者位姿
 * @param toleranceDegrees 未使用；保留签名以免调用方再改一遍
 * @return `true` = 视线落在这块面板的位置上
 */
fun hudCollapsedIconGazeHit(
    pose: HudPanelPose,
    viewer: HudViewerPose,
    toleranceDegrees: Float = HudPanelSpec.ICON_GAZE_TOLERANCE_DEGREES,
): Boolean {
    val pointer = HudPointer(originM = viewer.eyeM, direction = viewer.forward)
    val hit =
        hudDeckPickVisible(
            pointer = pointer,
            hubPose = null,
            panels =
                mapOf(
                    HudPanelSlot.HUD_1 to
                        HudDeckVisiblePanel(
                            pose = pose,
                            widthM = HudDeckSpec.panelWidthMeters(),
                            heightM = HudDeckSpec.panelHeightMeters(),
                        ),
                ),
        )
    return hit != null
}

/**
 * 「注视停留」状态机：同一个目标被连续注视 [requiredSeconds] 才触发一次。
 *
 * ## 为什么必须"同一个目标"
 *
 * 头动落点会抖，换行时若沿用旧计时，玩家扫一眼就能把沿途每一行都触发一遍。
 * 换目标就**清零重计**，这样"停在某一行"才是唯一能触发的动作。
 *
 * ## 为什么触发一次就锁住
 *
 * 触发后若继续注视（换行前）不再重复触发：锁定是幂等的，但日志与重复调用
 * `lockTarget` 会刷屏。要求"离开这一行再回来"才可能再次触发。
 *
 * 线程：只在帧循环里调，非线程安全（与 `surface/GazeConeMembership` 同一约定）。
 *
 * @param requiredSeconds 触发所需的连续停留时长（秒）
 */
class HudDwellTimer(private val requiredSeconds: Double) {

    /** 当前正在计时的目标；`null` = 没有在计时。 */
    private var current: HudHit? = null

    /** [current] 开始被注视的时刻（秒，调用方给的单调时钟）。 */
    private var startedSeconds: Double = 0.0

    /** [current] 是否已经触发过（触发后要离开才算重新开始）。 */
    private var fired = false

    /**
     * 推进一次。
     *
     * @param hit 本帧的命中目标；`null` = 没看面板
     * @param nowSeconds 单调时钟（秒）
     * @return 本次**刚好**达到停留时长时返回该目标，其余情况返回 `null`
     */
    fun update(hit: HudHit?, nowSeconds: Double): HudHit? {
        if (hit == null) {
            current = null
            fired = false
            return null
        }
        if (hit != current) {
            current = hit
            startedSeconds = nowSeconds
            fired = false
            return null
        }
        if (fired) return null
        if (nowSeconds - startedSeconds >= requiredSeconds) {
            fired = true
            return hit
        }
        return null
    }

    /** 复位（面板收起 / 展开、换场景时调；不调的话旧的计时会跨状态生效）。 */
    fun reset() {
        current = null
        fired = false
    }
}

/**
 * 「凝视拖动方位滑块」状态机。
 *
 * ## 为什么不是"看哪就转到哪"
 *
 * 那样只要视线扫过滑块，面板就会甩到那个方位 —— 玩家根本没想改设置。
 * 所以要求**先在滑块上停住 [grabSeconds]** 才算抓住，之后横向位置才接管方位。
 *
 * ## 为什么不会自激振荡
 *
 * 面板绕**眼睛**旋转，视线方向不变时，交点在面板局部坐标里是**不变的**
 * （刚体绕视点旋转的像不动）。所以"看住轨道 70% 处"就是稳定停在那个方位，
 * 不会出现"转过去 → 交点又变了 → 再转"的正反馈。
 * 例外是阻尼还没落位的那几帧（旋转中心滞后于眼睛），所以抓取到的方位会有
 * 毫米级抖动 —— 由 [HudPanelSpec.azimuthFractionOf] 的量化再吸收一次。
 *
 * 线程：只在帧循环里调。
 *
 * @param grabSeconds 在滑块上停留多久才算抓住（秒）。0.30 s 与"注意到自己停住了"相当
 * @param releaseGraceSeconds 视线短暂离开滑块仍保持抓住的宽限（秒）；吸收头动抖动
 */
class HudSliderGrab(
    private val grabSeconds: Double = 0.30,
    private val releaseGraceSeconds: Double = 0.12,
) {

    /** 是否已抓住滑块。 */
    var grabbed: Boolean = false
        private set

    /** 本帧视线第一次落在滑块上的时刻；`null` = 当前没在滑块上。 */
    private var hoveringSinceSeconds: Double? = null

    /** 上一次确认仍在滑块上的时刻（宽限用）。 */
    private var lastOnSliderSeconds: Double = 0.0

    /**
     * 推进一次。
     *
     * @param hit 本帧的命中目标
     * @param nowSeconds 单调时钟（秒）
     * @return 抓住时返回**新的方位归一化位置**（0..1）；没抓住或本帧不应改方位时返回 `null`
     */
    fun update(hit: HudHit?, nowSeconds: Double): Float? {
        if (hit is HudHit.Slider) {
            val hoveringSince = hoveringSinceSeconds
            if (hoveringSince == null) {
                hoveringSinceSeconds = nowSeconds
            } else if (!grabbed && nowSeconds - hoveringSince >= grabSeconds) {
                grabbed = true
            }
            lastOnSliderSeconds = nowSeconds
            return if (grabbed) hit.fraction else null
        }
        // 离开滑块：宽限期内保持抓住（头动会让落点在带边缘进出）
        if (grabbed && nowSeconds - lastOnSliderSeconds <= releaseGraceSeconds) return null
        grabbed = false
        hoveringSinceSeconds = null
        return null
    }

    /** 复位（面板收起 / 换场景时调）。 */
    fun reset() {
        grabbed = false
        hoveringSinceSeconds = null
        lastOnSliderSeconds = 0.0
    }
}

/** 判"在面板正面一侧"的余弦阈值：夹角必须大于约 78°，否则算侧看 / 背看。 */
private const val MIN_FACING_COSINE = 0.2f

/** 视线交点到眼睛的最小距离（米）：再近就是贴着脸，几何没有意义。 */
private const val MIN_DISTANCE_M = 0.15f

/** 视线交点到眼睛的最大距离（米）：面板在一臂距离，超过 4 m 一定是算错了。 */
private const val MAX_DISTANCE_M = 4.0f
