package com.spacetraveler.hud

import com.spacetraveler.math.Vec3
import com.spacetraveler.pointer.PointerCursorStyle
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * 四面板布局（**2026-11-03 用户拍板的新形态**，取代旧的单块 640×576 面板）。
 *
 * ## 为什么是四个、摆在哪
 *
 * 用户原话：「面板位于左右两边（中间空出，避免遮挡前方视线），分别为左上方一个、
 * 左下方一个、右上方一个、右下方一个。中间区域没有面板，空出来给玩家做前方视觉窗口」。
 *
 * 于是每块面板只占一个**槽位**：[HudDeckSide] × [HudDeckRow] 的四种组合。
 * 前方中央留空 —— 那不是"没摆"，是**必须空着**：玩家的飞行视野、舷窗、轨道弧全在那里。
 *
 * ## 朝向：每块都朝**眼睛**
 *
 * 上排槽位仰起、下排槽位俯下，面板正面各指向眼睛（`toEye` = 眼睛 − 面板中心）。
 * 这样"抬头看上排 / 低头看下排"时，视线与面板正面几乎正交 —— 字不会被斜切拉长。
 *
 * 注意：这与旧单面板的"方位固定"不冲突。旧单面板要的是**不跟头转**（转头不改变面板方位），
 * 这里要的是**面板自身姿态朝眼倾斜**。两者同时成立：方位由 [HudDeckSpec] 的常量 + 整组
 * 旋转角决定（与头朝向无关），倾斜由"正面指向**静止的眼位**"决定（也不随转头变）。
 *
 * ## 整组旋转（中央那颗球）
 *
 * 四个槽位共享一个 [HudDeckSpec.AZIMUTH_DEGREES] 的基准方位，加上一个**整组旋转角**
 * （`deckAzimuthDegrees`，由中央球拖动决定）。旋转中心是**玩家眼睛**：改这个角，
 * 四块面板一起绕玩家转到别的方位，而不是各自原地转向。
 *
 * ## 与座舱的关系
 *
 * 槽位参数是"相对眼睛的方位 / 仰角 / 距离"，全部集中在 [HudDeckSpec]。
 * 将来搬进座舱时，把 [hudDeckSlotPose] 的锚点从"眼睛"换成"座舱挂点"即可，
 * 光栅化与命中判定不用改。
 */
object HudDeckSpec {

    /**
     * 四个槽位相对整组方位的**水平偏角**（度）。
     *
     * 30°：面板中心落在 ±30°，外侧边缘 ±(30 + 8) = **±38°**，整组 **76° 全角**，
     * 中央净空 **44°**。用户 2026-12-07 要求「中央区域左右夹角缩到 90° 全角，
     * 不用转头也能用眼追瞄准」—— 38° < 45°，眼睛落在屏幕中心附近即可命中，
     * 脖子不用动。旧值 36° 的外侧边缘在 44°，已贴着 45° 的舒适边界。
     * 再往内会让中央飞行视野被面板压住（内侧边缘 22°），所以 30° 是"看得清 + 够得着"的交点。
     */
    const val AZIMUTH_DEGREES = 30f

    /**
     * 上排槽位的仰角（度，正 = 上）。
     *
     * 15° 让面板内侧边缘落在 15° − 6.4° = **8.6°**（[PANEL_HEIGHT_DEGREES] / 2 = 6.4°），
     * 中央仍留出 **17.2°** 的净空（上下两排之间）。2026-12-03 面板加高到 8 行
     * （贴图 288 → 512 px，张角 7.2° → 12.8°）后，原来的 14° 只剩 7.6° 净空，
     * 低于"中央至少留 8°"的判据，所以上下各外移 1°。
     * 再往上就要明显抬头才能看到，低头推杆时会看不到读数。
     */
    const val ELEVATION_TOP_DEGREES = 15f

    /** 下排槽位的仰角（度，负 = 下）。与 [ELEVATION_TOP_DEGREES] 对称。 */
    const val ELEVATION_BOTTOM_DEGREES = -15f

    /**
     * 面板中心到眼睛的距离（米）。
     *
     * 1.15 m 与旧单面板一致（一臂之内：视差明显又不糊脸）。四块面板共用一个距离，
     * 远处的槽位不会因为斜着看而变小 —— 距离相等时角尺寸才一致。
     */
    const val DISTANCE_M = 1.15f

    /** 面板张角（度，宽）。16° 在 1.15 m 处约 0.32 m，一行读数约 15 个字。 */
    const val PANEL_WIDTH_DEGREES = 16f

    /** 面板贴图宽度（纹素）。640 对 16° 张角约 2 倍超采样，字边不糊。 */
    const val PANEL_TEXTURE_WIDTH_PX = 640

    /**
     * 面板贴图高度（纹素）。
     *
     * 512 配 8 行（见 [HudDeckLayout]）：`50 + 8 × 57 = 506`，还剩 6 px 底边。
     * 2026-12-03 用户要求 hud-1 用满 8 行（位置 / 目标 / 航线 / 航点信息），
     * 原来 288 只够 4 行；四屏统一改成 512 高，版面才有一致的行网格。
     * 高度必须与光栅化排版一起改：只加行不加高度，最后一行会被裁掉。
     */
    const val PANEL_TEXTURE_HEIGHT_PX = 512

    /**
     * 面板张角（度，高）。**由贴图宽高比派生**，不单独拍一个数 ——
     * 写死的 12° 配 640×360 时，多一行就会被拉伸（旧实现踩过）。
     */
    val PANEL_HEIGHT_DEGREES: Float
        get() = PANEL_WIDTH_DEGREES * PANEL_TEXTURE_HEIGHT_PX / PANEL_TEXTURE_WIDTH_PX

    /** 面板物理宽度（米）：`2·d·tan(θ/2)`。改距离或张角时不要另写常量。 */
    fun panelWidthMeters(): Float =
        2f * DISTANCE_M * tan(Math.toRadians((PANEL_WIDTH_DEGREES / 2f).toDouble())).toFloat()

    /** 面板物理高度（米）。 */
    fun panelHeightMeters(): Float =
        2f * DISTANCE_M * tan(Math.toRadians((PANEL_HEIGHT_DEGREES / 2f).toDouble())).toFloat()

    // ---- 中央那颗球（整组旋转的把手 / 定位核心） -------------------------------

    /**
     * 球的**默认**方位角（度）。只在调用方不传方位时生效（单测 / 首次摆位）。
     *
     * ## 2026-11-04 用户拍板：球跟着整组转
     *
     * 原来的设计让球钉在世界方位 0°，理由是"跟着转会把把手甩到身后"。
     * 用户指出球是面板系统的**定位核心**，必须始终在整组中间偏下：
     * 未抓取时方位 = 整组方位；抓取中方位/仰角 = 指针方向（球跟手走，上下左右都跟），
     * 松手后由位姿阻尼回到"整组中间偏下"。
     *
     * 甩到身后不再是问题：松手门槛（`HudDeckHubGrab.armed`）保证不会误抓，
     * 而球既然在整组中心，玩家转头看向面板系统就一定能看到它。
     */
    const val HUB_AZIMUTH_DEGREES = 0f

    /** 球的仰角（度）：中下方、前方视野下沿之外（面板下沿在 −17.6°，球再低 2.4°）。 */
    const val HUB_ELEVATION_DEGREES = -20f

    /**
     * 球的距离（米）：比面板近一点（0.95 m），让"伸手 / 视线够到它"的动作更自然。
     */
    const val HUB_DISTANCE_M = 0.95f

    /**
     * 球的**角直径**（度）。2.2° 在 0.95 m 处约 3.65 cm。
     *
     * 头动注视误差就有 1–2°，所以球必须比"看起来该有多大"更大；
     * 命中另给 [HUB_HIT_TOLERANCE_DEGREES] 的容差（按"指向球心方向"算，不是按球面求交）。
     */
    const val HUB_ANGULAR_DIAMETER_DEGREES = 2.2f

    /**
     * 球命中的角度容差（度）：视线与球心方向的夹角在这个范围内就算指着球。
     *
     * 与图标同理（见 `hudCollapsedIconGazeHit`）：头动的落点误差比球本身还大，
     * 按四边形精确求交会"差一点就抓不到"。
     */
    const val HUB_HIT_TOLERANCE_DEGREES = 3.2f

    /**
     * 球的**直径**（米）：角尺寸反算，`2·d·tan(θ/2)`，θ 取 [HUB_ANGULAR_DIAMETER_DEGREES]。
     *
     * 四边形贴图的边长直接取它（拿角**半径**代进去会小一半，正方形球看起来像块贴片）。
     */
    fun hubDiameterMeters(): Float =
        2f * HUB_DISTANCE_M * tan(Math.toRadians((HUB_ANGULAR_DIAMETER_DEGREES / 2f).toDouble())).toFloat()

    // ---- 指向光标（手柄射线的落点） ---------------------------------------------

    /**
     * 指向光标的**角直径**（度）。
     *
     * 唯一权威已下沉到 [PointerCursorStyle]（跨屏统一样式，2026-12-04）；
     * 这里保留名字是为了既有调用点与索引不换名。
     */
    const val CURSOR_ANGULAR_DIAMETER_DEGREES = PointerCursorStyle.ANGULAR_DIAMETER_DEGREES

    /**
     * 指向没命中任何东西时，光标停在多远的正前方（米）。
     *
     * 取面板距离（1.15 m）：与面板同一深度，玩家不会觉得光标"飞到房间外面去了"；
     * 停在更近的地方（例如 0.5 m）会在飞船舱壁前突然中止，看起来像穿模。
     */
    const val CURSOR_MISS_DISTANCE_M = DISTANCE_M

    /**
     * 光标在距离 [distanceM] 处的物理边长（米）：`2·d·tan(θ/2)`。
     *
     * 转发到 [PointerCursorStyle.quadSideMeters]：跨屏样式只有一个实现。
     *
     * @param distanceM 光标到**眼睛**的距离（米）；必须 > 0
     * @return 正方形四边形的边长（米）
     */
    fun cursorSizeMeters(distanceM: Float): Float = PointerCursorStyle.quadSideMeters(distanceM)
}

/** 槽位在左还是右（决定方位角的符号）。 */
enum class HudDeckSide {
    LEFT,
    RIGHT,
    ;

    /** 方位角符号：左 = 负（向左偏），右 = 正。 */
    val azimuthSign: Float
        get() = if (this == LEFT) -1f else 1f
}

/** 槽位在上还是下（决定仰角取哪一个常量）。 */
enum class HudDeckRow {
    TOP,
    BOTTOM,
}

/**
 * 四个面板槽位。顺序即"玩家从左到右、从上到下"的阅读顺序。
 *
 * @param side 左 / 右
 * @param row 上 / 下
 * @param displayName 中文名（日志与调试判读用）
 */
enum class HudPanelSlot(
    val side: HudDeckSide,
    val row: HudDeckRow,
    val hudId: String,
    val displayName: String,
) {

    /** 左上：位置链 / 瞄准目标 / 航线链（用户编号 hud-1）。 */
    HUD_1(HudDeckSide.LEFT, HudDeckRow.TOP, "hud-1", "左上·hud-1"),

    /** 左下：所在天文结构信息页（用户编号 hud-2）。 */
    HUD_2(HudDeckSide.LEFT, HudDeckRow.BOTTOM, "hud-2", "左下·hud-2"),

    /** 右上：载具速度与距目标剩余距离（用户编号 hud-3）。 */
    HUD_3(HudDeckSide.RIGHT, HudDeckRow.TOP, "hud-3", "右上·hud-3"),

    /** 右下：物体召唤 / 收起清单（用户编号 hud-4）。 */
    HUD_4(HudDeckSide.RIGHT, HudDeckRow.BOTTOM, "hud-4", "右下·hud-4"),
    ;

    /** 相对整组方位的水平偏角（度）：左负右正。 */
    val azimuthOffsetDegrees: Float
        get() = side.azimuthSign * HudDeckSpec.AZIMUTH_DEGREES

    /** 绝对仰角（度）：上排取正的常量、下排取负的常量（常量本身已带符号）。 */
    val elevationOffsetDegrees: Float
        get() = if (row == HudDeckRow.TOP) {
            HudDeckSpec.ELEVATION_TOP_DEGREES
        } else {
            HudDeckSpec.ELEVATION_BOTTOM_DEGREES
        }

    /**
     * 这个槽位在整组旋转 [deckAzimuthDegrees] 时的**绝对方位角**（度）。
     *
     * @param deckAzimuthDegrees 整组旋转角（度，0 = 默认朝前；由中央球拖动决定）
     * @return 绕到 ±180° 之外的角会被折回（`(-180, 180]`），避免滑块 / 命中阈值比较时跳变
     */
    fun absoluteAzimuthDegrees(deckAzimuthDegrees: Float): Float =
        wrapDegrees(deckAzimuthDegrees + azimuthOffsetDegrees)
}

/**
 * 槽位在 [deckAzimuthDegrees] 下的**目标姿态**（无阻尼）。
 *
 * 三个轴的含义与旧单面板一致（复用 [HudPanelPose]）：
 * - [HudPanelPose.centerM]：面板中心 = 眼睛 + 方位方向 × 距离；
 * - [HudPanelPose.toEye]：面板正面朝向**眼睛**（于是上排仰起、下排俯下，正视时不斜切）；
 * - [HudPanelPose.upAxis]：世界 +Y 的正交投影（文字永远竖直，不随转头翻滚）。
 *
 * @param eyeM 眼睛位置（米，Stage 坐标）
 * @param slot 槽位
 * @param deckAzimuthDegrees 整组旋转角（度）
 * @param elevationOffsetDegrees 整组仰角偏移（度，默认 0）。只给调试通道用：
 *   模拟器的头姿是静止的（俯角约 7°），不给偏移就永远只能命中某一排；
 *   产品值恒为 0。
 * @return 目标姿态
 */
fun hudDeckSlotPose(
    eyeM: Vec3,
    slot: HudPanelSlot,
    deckAzimuthDegrees: Float,
    elevationOffsetDegrees: Float = 0f,
): HudPanelPose = hudDeckPanelPose(
    eyeM, slot.absoluteAzimuthDegrees(deckAzimuthDegrees), slot.elevationOffsetDegrees + elevationOffsetDegrees,
)

/** 同一球面上的面板目标。HUD-5 直接用整组方位与仰角，不叠加四角的偏移。 */
internal fun hudDeckPanelPose(eyeM: Vec3, azimuthDegrees: Float, elevationDegrees: Float): HudPanelPose {
    val azimuth = Math.toRadians(azimuthDegrees.toDouble())
    val elevation = Math.toRadians(elevationDegrees.toDouble())
    val horizontal = (Vec3.FORWARD * cos(azimuth).toFloat() + Vec3.RIGHT * sin(azimuth).toFloat()).normalized()
    val direction =
        (horizontal * cos(elevation).toFloat() + Vec3.UP * sin(elevation).toFloat()).normalized()
    val center = eyeM + direction * HudDeckSpec.DISTANCE_M
    val toEye = (-direction).normalized()
    return HudPanelPose(centerM = center, toEye = toEye, upAxis = orthogonalUp(toEye, Vec3.UP))
}

/**
 * 中央球这一刻该摆在哪（方位 / 仰角，度）。
 *
 * @param azimuthDegrees 方位角（度，Stage 约定）
 * @param elevationDegrees 仰角（度，正 = 上）
 */
data class HudHubPlacement(
    val azimuthDegrees: Float,
    val elevationDegrees: Float,
)

/**
 * 算中央球该摆在哪：**抓取中跟指针、未抓取跟整组**。
 *
 * ## 用户 2026-11-04 拍板的规则
 *
 * - 球的方位/仰角在拖动时跟着指针走（上下左右都跟），整组只取方位角旋转；
 * - 松手后球回到"当前整组的中间偏下"（方位 = 整组方位、仰角 = 中下方）。
 *
 * 这条必须与命中（[hudDeckPick] 里的球）用同一个方位，否则会出现"看得见抓不到"。
 *
 * @param grabbed 本帧是否正在拖球
 * @param pointerAzimuthDegrees 指针方位角（度）
 * @param pointerElevationDegrees 指针仰角（度）
 * @param deckAzimuthDegrees 整组方位角（度）
 * @param elevationLimitDegrees 拖动时仰角的对称上限（度）。`±90°` 会让朝向玩家的四边形
 *   姿态退化（`orthogonalUp` 叉乘为零），默认留 70° 余量。
 * @return 球的方位 / 仰角
 */
fun hudHubPlacementDegrees(
    grabbed: Boolean,
    pointerAzimuthDegrees: Float,
    pointerElevationDegrees: Float,
    deckAzimuthDegrees: Float,
    elevationLimitDegrees: Float = 70f,
): HudHubPlacement =
    if (grabbed) {
        HudHubPlacement(
            azimuthDegrees = pointerAzimuthDegrees,
            elevationDegrees = pointerElevationDegrees.coerceIn(-elevationLimitDegrees, elevationLimitDegrees),
        )
    } else {
        HudHubPlacement(
            azimuthDegrees = deckAzimuthDegrees,
            elevationDegrees = HudDeckSpec.HUB_ELEVATION_DEGREES,
        )
    }

/**
 * 中央那颗球的姿态。
 *
 * 未抓取时方位 = 整组方位、仰角 = [HudDeckSpec.HUB_ELEVATION_DEGREES] ⇒ 永远在面板系统
 * 的中间偏下（定位核心）。抓取中调用方传**指针**的方位/仰角 ⇒ 球跟手走（上下左右都跟），
 * 松手后靠 [com.spacetraveler.tablet.PortholeEditorHost] 里的位姿阻尼自动回到中下方。
 *
 * @param eyeM 眼睛位置（米，Stage 坐标）
 * @param azimuthDegrees 球的方位角（度，Stage 约定，0 = 正前方）
 * @param elevationDegrees 球的仰角（度，正 = 上）
 * @return 球的姿态；`toEye` / `upAxis` 供实体摆位用（球是各向同性的，姿态只影响法线方向）
 */
fun hudDeckHubPose(
    eyeM: Vec3,
    azimuthDegrees: Float = HudDeckSpec.HUB_AZIMUTH_DEGREES,
    elevationDegrees: Float = HudDeckSpec.HUB_ELEVATION_DEGREES,
): HudPanelPose {
    val azimuth = Math.toRadians(azimuthDegrees.toDouble())
    val elevation = Math.toRadians(elevationDegrees.toDouble())
    val horizontal = (Vec3.FORWARD * cos(azimuth).toFloat() + Vec3.RIGHT * sin(azimuth).toFloat()).normalized()
    val direction =
        (horizontal * cos(elevation).toFloat() + Vec3.UP * sin(elevation).toFloat()).normalized()
    val center = eyeM + direction * HudDeckSpec.HUB_DISTANCE_M
    val toEye = (-direction).normalized()
    return HudPanelPose(centerM = center, toEye = toEye, upAxis = orthogonalUp(toEye, Vec3.UP))
}

/**
 * 把任意角的度数折回 `(-180, 180]`。
 *
 * 为什么需要：整组旋转会一直累加（玩家可能连转好几圈），而"方位角"参与
 * 角度比较与日志判读。不折回的话，日志里会出现 `+725°` 这种数，
 * 且 `deckAzimuthDegrees` 与槽位绝对方位角的差会随圈数偏移。
 *
 * @param degrees 任意角度（度）
 * @return 等价角度，范围 `(-180, 180]`
 */
fun wrapDegrees(degrees: Float): Float {
    if (degrees.isNaN()) return 0f
    var wrapped = degrees % 360f
    if (wrapped <= -180f) wrapped += 360f
    if (wrapped > 180f) wrapped -= 360f
    return wrapped
}
