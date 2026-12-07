package com.spacetraveler.hud

import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tan

/**
 * 虚拟信息面板的**摆位参数与贴图排版常量**（设计稿 `docs/design/navigation-hud.md` §5.1）。
 *
 * ## 为什么全部集中在这里
 *
 * 这些数同时决定三件互相牵连的事，分散就会脱节：
 * 1. "面板看起来多大"（[WIDTH_DEGREES] / [HEIGHT_DEGREES] / [DISTANCE_M]）；
 * 2. "贴图要画多细、每一行落在哪"（`*_PX` 系列，光栅化与注视命中都用它）；
 * 3. "方位滑块能转到多远"（[AZIMUTH_MIN_DEGREES] / [AZIMUTH_MAX_DEGREES]）。
 *
 * 第 2 条尤其重要：**[HudPanelRasterizer] 画的行位置与 [HudPanelLayout] 判的行位置必须是同一组数**，
 * 各写一份的话，会出现"看着第 2 行、锁到的却是第 3 颗"——这类错误在画面上看不出来。
 *
 * ## 锚定方式（2026-11-03 用户拍板，与设计稿旧版不同）
 *
 * - **朝向固定**：面板的姿态只由 [DEFAULT_AZIMUTH_DEGREES] / 方位滑块决定，**不跟随头朝向**。
 *   玩家转头时面板不转 —— 这样才存在"注视"这个量（转头才能看向面板）。
 * - **位置跟头**：面板中心 = 眼睛 + 方位方向 × [DISTANCE_M]，带头部的上下左右平移，
 *   并带 [FOLLOW_TIME_CONSTANT_SECONDS] 的平滑迟滞。
 * - **水平不翻转**：面板上方向恒取世界 +Y 的投影，抬头 / 低头不会让文字躺倒。
 * - **旋转中心是头**：改方位时面板绕着玩家转，而不是原地转向。
 *
 * 锚点用的是 **Stage 绝对坐标**（不是"头坐标系的偏移"），所以将来做座舱时，
 * 把这一层换成"座舱坐标系里的固定挂点"不需要改光栅化与命中逻辑。
 */
object HudPanelSpec {

    /**
     * 面板中心相对**眼睛**的距离（米）。1.15 m ≈ 一臂之内：
     * 转动头部时视差明显，又不会糊在脸上。
     */
    const val DISTANCE_M = 1.15f

    /** 面板中心的仰角（度，正 = 上）。略低于视平线：抬眼读屏与看窗外互不遮挡。 */
    const val ELEVATION_DEGREES = -8f

    /**
     * 调试通道允许的仰角下限（度）。
     *
     * ±60° 是"面板还能读"的边界：再往下就贴着地板，再往上会挡住正前方视野。
     * 生产值固定 [ELEVATION_DEGREES]，这两个界只约束运行时的临时调整。
     */
    const val ELEVATION_MIN_DEGREES = -60f

    /** 调试通道允许的仰角上限（度）。见 [ELEVATION_MIN_DEGREES]。 */
    const val ELEVATION_MAX_DEGREES = 60f

    /**
     * 默认方位角（度，0 = Stage 正前方 −Z，正 = 向右偏）。
     *
     * +25° 是"右前方"：正前方会挡住舷窗与飞行视野。这个值是**绝对值**
     * （相对 Stage 正前方），不是相对头朝向 —— 见类注释的"朝向固定"。
     */
    const val DEFAULT_AZIMUTH_DEGREES = 25f

    /**
     * 方位滑块的下限（度）。−180° = 面板正后方。
     *
     * 用整圈而不是"左右各 45°"：玩家在房间里转身、或将来坐进座舱后朝向变化，
     * 都需要把面板挪到另一侧；限得太死就得改代码而不是拖滑块。
     */
    const val AZIMUTH_MIN_DEGREES = -180f

    /** 方位滑块的上限（度）。+180° 与 −180° 重合，两端都能停住（不做环量吸附）。 */
    const val AZIMUTH_MAX_DEGREES = 180f

    /** 面板张角（度，宽）：22° 在 2K 舷窗上约 450 px，一行读数约 20 个字。 */
    const val WIDTH_DEGREES = 22f

    /**
     * 跟随阻尼时间常数（秒）。
     *
     * 0.20 s 是"明显能感觉到跟上来了，但不会晃"的档位：停头后约 0.6 s 内落位。
     * 旧值是 0.12 s —— 当时连**朝向**一起阻尼，怕晕所以取小；现在朝向固定、
     * 只有平移在阻尼，可以放宽一点换取用户要的"稍微的迟滞跟随感"。
     */
    const val FOLLOW_TIME_CONSTANT_SECONDS = 0.20f

    /** 面板贴图宽度（纹素）。640 对 22° 张角约 1.4 倍超采样，文字边缘不糊。 */
    const val TEXTURE_WIDTH_PX = 640

    /**
     * 面板贴图高度（纹素）。
     *
     * 576 = 标题区 + 5 行基础读数 + 方位滑块 + 3 行本系行星（见下方 `*_PX` 排版常量）。
     * 高度必须与排版一起改：只加行不加高度，最后一行会被裁掉一半。
     */
    const val TEXTURE_HEIGHT_PX = 576

    /**
     * 面板张角（度，高）。**由贴图宽高比派生**，不单独拍一个数。
     *
     * 旧实现写死 12° 而贴图是 640×360（比例 1.78），与 22°×12°（比例 1.83）只差一点，
     * 但多出一行就会被拉伸。派生之后"贴图多高、面板就多高"，不会再有这种漂移。
     */
    val HEIGHT_DEGREES: Float
        get() = WIDTH_DEGREES * TEXTURE_HEIGHT_PX / TEXTURE_WIDTH_PX

    /** 主色 `#FFD84A`（线性 ≈ 1.00 / 0.72 / 0.06）：深空底上最稳的可读黄。 */
    const val PRIMARY_COLOR_ARGB = 0xFFFFD84A.toInt()

    /** 次色 `#FF9E1B`：干扰 / 警告。与主色同色相，只降亮度，不引入第二个色相。 */
    const val ALERT_COLOR_ARGB = 0xFFFF9E1B.toInt()

    /**
     * 已锁定 / 可用的绿色 `#6CFF9E`。
     *
     * 用户 2026-12-03 要求 hud-1 的瞄准目标"锁定时则变为绿色字体"，
     * 航线链的"下一个航点 / 后续航点"也是绿色。三处必须同色：
     * 同一个"可去"的语义在四屏里换颜色，玩家会以为是两种状态。
     */
    const val LOCKED_COLOR_ARGB = 0xFF6CFF9E.toInt()

    /** 已过 / 已跳过的暗淡灰：航线链上"走过的站"，不是告警，所以既非黄也非绿。 */
    const val VISITED_COLOR_ARGB = 0xFF6E7276.toInt()

    /** 次读数的亮度（乘在主色上）：0.62 仍然可读，但不会与主读数抢注意力。 */
    const val NOTE_BRIGHTNESS = 0.62f

    /** 标签列的亮度：比主读数略暗，让"值"成为视觉落点。 */
    const val LABEL_BRIGHTNESS = 0.78f

    // ---- 贴图排版（像素；原点在左上角，y 向下增长） ------------------------------

    /** 内容左边界（像素）。左侧竖条在它左边 14 px。 */
    const val CONTENT_LEFT_PX = 26f

    /** 右侧留白（像素）。 */
    const val PANEL_RIGHT_PADDING_PX = 26f

    /** 标题基线（像素）。 */
    const val TITLE_BASELINE_PX = 40f

    /** 副标题基线（像素）。 */
    const val SUBTITLE_BASELINE_PX = 66f

    /** 标题下分隔线的 y（像素）。 */
    const val RULE_Y_PX = 72f

    /** 第一行基础读数的顶边（像素）。 */
    const val ROWS_TOP_PX = 76f

    /** 基础读数行高（像素）：5 行 × 54 = 270，到 346 px 结束。 */
    const val ROW_HEIGHT_PX = 54f

    /** 基础读数行数（锁定 / 档位 / 天体 / 干扰 / 本系）。**恒为 5**，缺数据写 `—`。 */
    const val BASE_ROW_COUNT = 5

    /** 方位滑块的标签基线（像素）。 */
    const val SLIDER_LABEL_BASELINE_PX = 374f

    /** 方位滑块轨道的 y（像素）。 */
    const val SLIDER_TRACK_Y_PX = 394f

    /**
     * 方位滑块的**可注视带**半高（像素）。
     *
     * 16 px ≈ 0.55°，而 2K 舷窗上 1 px ≈ 0.05°：看起来细，实际注视带比轨道粗得多。
     * 头显的注视落点误差（头动而非眼动）约 1–2°，靠"带"而不是"线"才点得中。
     */
    const val SLIDER_TRACK_HALF_HEIGHT_PX = 16f

    /** 滑块拇指半宽（像素）。 */
    const val SLIDER_THUMB_HALF_WIDTH_PX = 7f

    /** 滑块拇指半高（像素）。 */
    const val SLIDER_THUMB_HALF_HEIGHT_PX = 11f

    /** "本系行星"分区标题的基线（像素）。 */
    const val PLANET_HEADER_BASELINE_PX = 432f

    /** 第一行本系行星的顶边（像素）。 */
    const val PLANET_ROWS_TOP_PX = 442f

    /** 本系行星的行高（像素）：3 行 × 44 = 132，到 574 px 结束（贴图 576）。 */
    const val PLANET_ROW_HEIGHT_PX = 44f

    /** 面板上最多列出几颗本系行星。再多就要靠平板导航页（面板一行只有 20 个字）。 */
    const val MAX_PLANET_ROWS = 3

    /**
     * 收起态图标的角尺寸（度）。
     *
     * 3.0° 在 1.15 m 处约 6 cm。设计稿写的是 1.1°（约 2.2 cm），
     * 但**头动注视的落点误差就有 1–2°**，2 cm 的图标根本点不中，
     * 所以放大到 3° 并给 ±1.5° 的容差（见 [ICON_GAZE_TOLERANCE_DEGREES]）。
     */
    const val COLLAPSED_ICON_DEGREES = 3.0f

    /** 收起重开时，视线方向与图标方向的允许夹角（度）。3° 图标 + 1.5° 容差。 */
    const val ICON_GAZE_TOLERANCE_DEGREES = 3.0f

    /**
     * 面板的物理宽度（米）。
     *
     * 由张角与距离反算：`2·d·tan(θ/2)`。**不要**在这里写死 0.45 m ——
     * 改距离或张角时，写死的宽度会让面板看起来"忽大忽小"。
     */
    fun widthMeters(): Float = 2f * DISTANCE_M * tan(Math.toRadians((WIDTH_DEGREES / 2f).toDouble())).toFloat()

    /** 面板的物理高度（米）。与 [widthMeters] 同一个反算方式。 */
    fun heightMeters(): Float = 2f * DISTANCE_M * tan(Math.toRadians((HEIGHT_DEGREES / 2f).toDouble())).toFloat()

    /** 收起态图标的物理边长（米）：正方形，用同一个角尺寸反算。 */
    fun collapsedIconMeters(): Float =
        2f * DISTANCE_M * tan(Math.toRadians((COLLAPSED_ICON_DEGREES / 2f).toDouble())).toFloat()

    /**
     * 方位角 → 滑块的归一化位置（0 = 最左 = [AZIMUTH_MIN_DEGREES]，1 = 最右）。
     *
     * 光栅化画拇指、命中判定反推方位都用它，两边共用才不会"拖到哪、画到别处"。
     *
     * @param azimuthDegrees 面板方位角（度）
     * @return 0..1；超界值被钳住
     */
    fun azimuthFractionOf(azimuthDegrees: Float): Float =
        ((azimuthDegrees - AZIMUTH_MIN_DEGREES) / (AZIMUTH_MAX_DEGREES - AZIMUTH_MIN_DEGREES))
            .coerceIn(0f, 1f)

    /**
     * 滑块的归一化位置 → 方位角（度）。[azimuthFractionOf] 的逆。
     *
     * @param fraction 0..1（超界被钳住）
     */
    fun azimuthOfFraction(fraction: Float): Float =
        AZIMUTH_MIN_DEGREES + fraction.coerceIn(0f, 1f) * (AZIMUTH_MAX_DEGREES - AZIMUTH_MIN_DEGREES)
}

/**
 * 观察者的一次位姿采样（眼睛位置 + 头朝向）。
 *
 * 为什么不用 `tablet/HeadPose`：`hud/` 是纯领域模块，不能反向依赖平板适配层。
 * 组合根负责把平台的 `HeadPose` 转成本类型，方向只有一条（平台 → 领域）。
 *
 * @param eyeM 眼睛位置（米，Stage 坐标）
 * @param forward 头朝向（单位向量，Stage 坐标）。**只用于注视判定**，不参与面板摆位
 * @param up 头的上方（单位向量，Stage 坐标）。头显没有 roll 时就是世界 +Y；
 *   面板的姿态不用它（面板水平恒定），留给将来"随座舱俯仰"的变体
 */
data class HudViewerPose(
    val eyeM: Vec3,
    val forward: Vec3,
    val up: Vec3 = Vec3.UP,
) {

    companion object {

        /** 没有头姿时的兜底：站立眼高 1.6 m、看向 Stage 正前方。 */
        val DEFAULT = HudViewerPose(eyeM = Vec3(0f, 1.6f, 0f), forward = Vec3.FORWARD)
    }
}

/**
 * 面板在世界里的一次姿态（米，Stage 坐标）。
 *
 * 三个轴都是**单位向量**且互相正交：
 * - [centerM] 面板中心；
 * - [toEye] 面板正面朝向（从面板指向眼睛的**静止位置**）—— 贴图四边形只在这个朝向下才不会被看成镜面；
 * - [upAxis] 面板的上方向（世界 +Y 的投影：面板永远水平，抬头低头不翻转）。
 *
 * @param centerM 面板中心（米）
 * @param toEye 面板正面朝向眼睛的单位向量
 * @param upAxis 面板上方向（单位、与 [toEye] 正交）
 */
data class HudPanelPose(
    val centerM: Vec3,
    val toEye: Vec3,
    val upAxis: Vec3,
) {

    /** 面板右方向（单位）：`right = up × toEye`（右手系，与实体的局部 +X 一致）。 */
    fun rightAxis(): Vec3 = Vec3.cross(upAxis, toEye).normalized()
}

/**
 * 按"方位角 + 仰角 + 一臂距离"算出面板的**目标姿态**（不含阻尼）。
 *
 * ## 为什么这里完全不看 `viewer.forward`
 *
 * 用户拍板：**朝向固定、只跟位置**。玩家转头时面板不动，才存在"注视面板"这个动作；
 * 若跟着头转，面板永远在视野右侧 25°，注视判定没有意义。
 *
 * ## 为什么仰角是参数而不是常量
 *
 * 产品值固定为 [HudPanelSpec.ELEVATION_DEGREES]；参数化是为了**调试通道能临时改** ——
 * 模拟器给的头姿是水平直视，仰角 −8° 时水平视线从面板上边缘之上掠过（差 4 cm），
 * 注视链路就一条都验不到。允许运行时改仰角，才能真的看到"注视行星行 → 锁定"。
 *
 * @param viewer 观察者位姿（**只用 [HudViewerPose.eyeM]**）
 * @param azimuthDegrees 面板方位角（度，0 = Stage 正前方，正 = 右）；超界被钳到 ±180°
 * @param elevationDegrees 面板仰角（度，正 = 抬高面板）；超界被钳到 ±60°
 * @return 目标姿态（无阻尼、无滞后）
 */
fun hudPanelTargetPose(
    viewer: HudViewerPose,
    azimuthDegrees: Float = HudPanelSpec.DEFAULT_AZIMUTH_DEGREES,
    elevationDegrees: Float = HudPanelSpec.ELEVATION_DEGREES,
): HudPanelPose {
    val azimuth = Math.toRadians(azimuthDegrees.coerceIn(HudPanelSpec.AZIMUTH_MIN_DEGREES, HudPanelSpec.AZIMUTH_MAX_DEGREES).toDouble())
    val elevation = Math.toRadians(elevationDegrees.coerceIn(HudPanelSpec.ELEVATION_MIN_DEGREES, HudPanelSpec.ELEVATION_MAX_DEGREES).toDouble())
    // 方位在 Stage 水平面内量：0° 取 −Z（正前方），+90° 取 +X（右手边）
    val horizontal = (Vec3.FORWARD * cos(azimuth).toFloat() + Vec3.RIGHT * sin(azimuth).toFloat()).normalized()
    val direction =
        (horizontal * cos(elevation).toFloat() + Vec3.UP * sin(elevation).toFloat()).normalized()
    val center = viewer.eyeM + direction * HudPanelSpec.DISTANCE_M
    // 面板正面朝向"眼睛的静止方向"：位置与朝向都只由方位角决定，两者始终配套
    val toEye = (-direction).normalized()
    return HudPanelPose(centerM = center, toEye = toEye, upAxis = orthogonalUp(toEye, Vec3.UP))
}

/**
 * 把目标姿态按指数阻尼逼近上一帧的姿态。
 *
 * ## 为什么是"指数阻尼"而不是固定插值系数
 *
 * 固定系数（每帧 `lerp(prev, target, 0.2f)`）的效果随帧率变化：30 Hz 与 72 Hz 下
 * 滞后的**秒数**完全不同，模拟器上调好的手感上真机就变。指数阻尼
 * `1 − exp(−dt/τ)` 与帧率无关，τ 就是 [HudPanelSpec.FOLLOW_TIME_CONSTANT_SECONDS]。
 *
 * 现在朝向固定，[alpha] 实际只作用在位置上；保留整体姿态的插值意味着
 * 将来"面板随座舱俯仰"时不必再改这个函数。
 *
 * @param previous 上一帧的姿态；`null` = 首帧，直接取目标
 * @param target 本帧的目标姿态（[hudPanelTargetPose]）
 * @param deltaSeconds 距上一帧的秒数；`<= 0` 时保持上一帧
 * @return 阻尼后的姿态
 */
fun followHudPanelPose(
    previous: HudPanelPose?,
    target: HudPanelPose,
    deltaSeconds: Float,
): HudPanelPose {
    if (previous == null) return target
    if (deltaSeconds <= 0f) return previous
    val alpha = 1f - exp(-deltaSeconds / HudPanelSpec.FOLLOW_TIME_CONSTANT_SECONDS)
    val center = previous.centerM + (target.centerM - previous.centerM) * alpha
    // 方向插值在"几乎反向"时会退化（插值向量过零），此时直接取目标 ——
    // 玩家把滑块拖到身后时宁可生硬一点，也不能出现零向量
    val toEye = blendDirection(previous.toEye, target.toEye, alpha)
    return HudPanelPose(centerM = center, toEye = toEye, upAxis = orthogonalUp(toEye, Vec3.UP))
}

/**
 * 在 [axis] 的正交平面上取一个"上方向"。
 *
 * 面板的上方向必须与它自己的正面正交，否则实体的基不是正交基，
 * 文字会被斜切。面板正面接近竖直时 [upHint] 的投影就是世界 +Y；
 * 若几乎平行（面板朝天），退回世界 −Z。
 *
 * @param axis 面板正面朝向（单位）
 * @param upHint 希望贴近的上方向（通常是世界 +Y）
 */
internal fun orthogonalUp(axis: Vec3, upHint: Vec3): Vec3 {
    val projected = (upHint - axis * Vec3.dot(upHint, axis)).normalized()
    if (projected != Vec3.ZERO) return projected
    val fallback = (Vec3.FORWARD - axis * Vec3.dot(Vec3.FORWARD, axis)).normalized()
    if (fallback != Vec3.ZERO) return fallback
    return Vec3.UP
}

/**
 * 两个单位方向之间按 [alpha] 混合并归一化；接近反向时直接取 [to]。
 *
 * @param from 起始方向（单位）
 * @param to 目标方向（单位）
 * @param alpha 0..1 的混合系数
 */
internal fun blendDirection(from: Vec3, to: Vec3, alpha: Float): Vec3 {
    if (Vec3.dot(from, to) < -0.9f) return to
    return (from + (to - from) * alpha).normalized().let { if (it == Vec3.ZERO) to else it }
}
