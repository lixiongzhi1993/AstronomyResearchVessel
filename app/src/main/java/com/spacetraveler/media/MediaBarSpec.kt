package com.spacetraveler.media

import com.spacetraveler.interaction.projectOnSurface
import com.spacetraveler.interaction.rayPointOnPlane
import com.spacetraveler.math.Vec3

/**
 * 沉浸播放控制条上的一个可点区域。
 *
 * 与绘制**共用同一份归一化落点**：贴图按这里的矩形画按钮，射线命中按同一组矩形判，
 * 所以不会出现"看得见点不中"（`interactive-affordance.mdc` §二）。
 *
 * @param left 左边界（归一化 0..1，条内坐标）
 * @param top 上边界（0 = 条顶）
 * @param right 右边界
 * @param bottom 下边界
 */
data class MediaBarRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    /** 落点是否在矩形内（归一化坐标）。 */
    fun contains(u: Float, v: Float): Boolean = u in left..right && v in top..bottom
}

/**
 * 沉浸播放控制条的动作。命中判定的返回值就是它 —— 调用方只认语义，不认像素。
 *
 * [SEEK_TRACK] 需要额外的横向比例（见 [MediaBarHit]），其余动作只看"点在哪个格子"。
 */
enum class MediaBarAction {
    /** 播放 / 暂停。 */
    PLAY_PAUSE,

    /** 后退 10 秒。 */
    SEEK_BACK,

    /** 前进 10 秒。 */
    SEEK_FORWARD,

    /** 进度条：命中位置决定跳转比例。 */
    SEEK_TRACK,

    /** 音量切换（本项目只做 0 / 50 / 100 三档循环，避免在球里做滑条）。 */
    VOLUME,

    /** 投影切换（平面 / 180 / 360 循环）。 */
    PROJECTION,

    /** 退出沉浸（回到窗口 / 返回浏览）。 */
    EXIT,
}

/**
 * 一次射线命中的结果。
 *
 * @param action 命中的动作
 * @param fraction 仅 [MediaBarAction.SEEK_TRACK] 有效：0..1 的进度比例
 */
data class MediaBarHit(val action: MediaBarAction, val fraction: Float = 0f)

/**
 * 沉浸播放控制条的规格与几何（纯 Kotlin，零 SDK）。
 *
 * ## 位置怎么来的
 *
 * 通行做法是"点击召唤一条悬浮在正前方偏下的控制条"。取 **1.4 m / 下移 0.35 m**：
 *
 * - 1.4 m 在手臂之外、又能一眼读完整条（0.92 m 宽 → 约 **37°** 张角）；
 *   再近会挡住 180° / 360° 画面的中心，再远按钮角尺寸掉到读不清；
 * - 下移 0.35 m ≈ **14° 俯角**。这比"低头看脚边"温和得多 —— 后者被实测为
 *   颈部不适的主因（见本轮调研 NATALIE WOODFORD 的 360 播放器可用性测试）；
 * - 每个按钮中心距 ≥ 0.074 m ≈ **3.0°**，高于 visionOS 给的 **2.5°** 下限
 *   （60 pt ≈ 2.5°，1 m 处 4.4 cm）。
 *
 * 朝向只跟**水平**朝向（与 `HudToggleChipSpec` 同一口径）：抬头低头时控制条不翻面，
 * 也不做"永远面向眼睛"（侧身时文字会镜像）。
 */
object MediaBarSpec {

    /** 控制条中心到眼睛的距离（米）。 */
    const val DISTANCE_M: Float = 1.4f

    /** 控制条中心相对眼位的下移量（米）：0.35 / 1.4 ≈ 14° 俯角。 */
    const val DROP_M: Float = 0.35f

    /** 控制条宽（米）：1.4 m 处约 37°，能并排放下 7 个可读按钮。 */
    const val WIDTH_M: Float = 0.92f

    /** 控制条高（米）：0.16 / 1.4 ≈ 6.5°，一行字 + 一条进度刚好。 */
    const val HEIGHT_M: Float = 0.16f

    /** 贴图像素宽：1024 与 0.92 m 的比例下，1 cm ≈ 11 px，字形边缘够清楚。 */
    const val TEXTURE_WIDTH_PX: Int = 1024

    /** 贴图像素高（与 0.92 : 0.16 同比例，避免圆/字被拉扁）。 */
    const val TEXTURE_HEIGHT_PX: Int = 178

    /** 命中容差（半宽 / 半高的放大倍数）：手抖时更好点，只许比绘制大。 */
    const val HIT_TOLERANCE: Float = 1.08f

    /** 沉浸态自动隐藏时间（秒）：4 s 介于 r3f-xr-widgets 的 3 s 与 shaka 的 12 s 之间。 */
    const val AUTO_HIDE_SECONDS: Float = 4f

    /**
     * 窗口态自动隐藏时间（秒）。
     *
     * 比沉浸短一档：窗口里玩家本来就在看画面，控制条多留 1 s 只会多遮视频。
     */
    const val WINDOW_AUTO_HIDE_SECONDS: Float = 3f

    /** 进入沉浸时先亮这么久再收：给"这里能点出控制条"一个可见入口。 */
    const val FIRST_SHOW_SECONDS: Float = 2.5f

    /** 全部可点区域的竖直范围（条内归一化）：上下各留 18% 边距，容量画满一点。 */
    private const val ROW_TOP = 0.18f
    private const val ROW_BOTTOM = 0.82f

    /** 按从左到右的顺序列出按钮与矩形（绘制与命中共用这一份）。 */
    val buttons: List<Pair<MediaBarAction, MediaBarRect>> =
        listOf(
            MediaBarAction.PLAY_PAUSE to rect(0.015f, 0.095f),
            MediaBarAction.SEEK_BACK to rect(0.105f, 0.170f),
            MediaBarAction.SEEK_FORWARD to rect(0.180f, 0.245f),
            MediaBarAction.SEEK_TRACK to rect(0.255f, 0.620f),
            MediaBarAction.VOLUME to rect(0.630f, 0.700f),
            MediaBarAction.PROJECTION to rect(0.710f, 0.845f),
            MediaBarAction.EXIT to rect(0.855f, 0.985f),
        )

    /** 画一个"从 left 到 right、竖直占满整行"的矩形。 */
    private fun rect(left: Float, right: Float) =
        MediaBarRect(left = left, top = ROW_TOP, right = right, bottom = ROW_BOTTOM)

    /** 进度条的矩形（贴图里单独画轨道与已播段）。 */
    val trackRect: MediaBarRect
        get() = buttons.first { it.first == MediaBarAction.SEEK_TRACK }.second
}

/**
 * 控制条本帧的姿态（中心 / 正面朝向 / 上方向 / 尺寸）。
 *
 * 与 HUD 面板同一套右手系：`right = up × toEye`，`toEye` 指向眼睛一侧。
 */
data class MediaBarPose(
    val centerM: Vec3,
    val toEye: Vec3,
    val upAxis: Vec3,
    val widthM: Float,
    val heightM: Float,
) {
    /** 右方向（单位）。 */
    fun rightAxis(): Vec3 = Vec3.cross(upAxis, toEye).normalized()
}

/**
 * 算控制条本帧的姿态。
 *
 * @param eyeM 眼位（米，Stage 坐标）
 * @param forward 视线方向（不必归一化；只取水平分量）
 */
fun mediaBarPose(eyeM: Vec3, forward: Vec3): MediaBarPose {
    val flat = Vec3(forward.x, 0f, forward.z)
    // 正上 / 正下看时水平分量为 0：退回世界正前方，别把条转到身后
    val horizontal =
        if (flat.x * flat.x + flat.z * flat.z < 1e-8f) Vec3.FORWARD else flat.normalized()
    val center = eyeM + horizontal * MediaBarSpec.DISTANCE_M - Vec3.UP * MediaBarSpec.DROP_M
    return MediaBarPose(
        centerM = center,
        toEye = -horizontal,
        upAxis = Vec3.UP,
        widthM = MediaBarSpec.WIDTH_M,
        heightM = MediaBarSpec.HEIGHT_M,
    )
}

/**
 * **三维落点**命中控制条上的哪个动作（平台点击 / 调试注入走这条）。
 *
 * 与 [MediaBarSpec.buttons] 共用同一组矩形，与 [mediaBarHit] 共用同一套投影
 * （`projectOnSurface`）—— 射线版只是先把射线换成落点再走这里，
 * 所以"手柄扣扳机"与"眼睛看着捏一下"命中结果必然一致。
 *
 * @param pose 本帧姿态（必须是**已经写进实体**的那一份）
 * @param pointM 三维落点（Stage 坐标，米）
 * @return 命中的动作；`null` = 没打中控制条（含按钮缝隙 / 边距）
 */
fun mediaBarPointHit(pose: MediaBarPose, pointM: Vec3): MediaBarHit? {
    val surface =
        projectOnSurface(
            centerM = pose.centerM,
            toEye = pose.toEye,
            upAxis = pose.upAxis,
            widthM = pose.widthM,
            heightM = pose.heightM,
            pointM = pointM,
            tolerance = MediaBarSpec.HIT_TOLERANCE,
        ) ?: return null
    MediaBarSpec.buttons.firstOrNull { (_, rect) -> rect.contains(surface.u, surface.v) }
        ?.let { (action, rect) ->
            val fraction =
                if (action == MediaBarAction.SEEK_TRACK) {
                    ((surface.u - rect.left) / (rect.right - rect.left)).coerceIn(0f, 1f)
                } else {
                    0f
                }
            return MediaBarHit(action, fraction)
        }
    // 打中条但落在按钮缝隙 / 边距里：算"点空白"（调用方用来收起，而不是穿透到场景）
    return null
}

/**
 * 射线命中控制条上的哪个动作。
 *
 * 与 [MediaBarSpec.buttons] 共用同一组矩形；射线方向**先归一化**再算交点
 * （未归一化会让落点沿射线多推 `|d|` 倍，表现为"正对着却点不中"）。
 *
 * @param pose 本帧姿态
 * @param rayOriginM 射线起点（米）
 * @param rayDirection 射线方向（不必归一化）
 * @return 命中的动作；`null` = 没打中控制条
 */
fun mediaBarHit(pose: MediaBarPose, rayOriginM: Vec3, rayDirection: Vec3): MediaBarHit? {
    // 先换成落点，再与平台点击走**同一条**判定：两条输入路径只能有一份命中实现
    val point = rayPointOnPlane(pose.centerM, pose.toEye, rayOriginM, rayDirection) ?: return null
    return mediaBarPointHit(pose, point)
}

/**
 * 面内归一化落点 → 世界坐标（米）。
 *
 * 逆运算，用途有两个：光标 / 高亮要走它，**调试注入**也要走它
 * （`media tap <u>` 只有 u 时，靠它把"第几格"换成真实落点，才能验到真正的投影判定，
 * 而不是绕过判定直接调按钮）。
 *
 * @param pose 面姿态
 * @param u 横向归一化位置 0..1
 * @param v 纵向归一化位置 0..1
 */
fun mediaBarPointAtUv(pose: MediaBarPose, u: Float, v: Float): Vec3 {
    val right = pose.rightAxis()
    val offsetRight = (u * pose.widthM) - pose.widthM * 0.5f
    // 图像第 0 行在顶部，与世界 +Y 相反
    val offsetUp = pose.heightM * 0.5f - v * pose.heightM
    return pose.centerM + right * offsetRight + pose.upAxis * offsetUp
}

/**
 * 落点是否落在控制条这块面内（含按钮缝隙）。
 *
 * 用途：判断"这一点该归控制条还是归场景" —— 缝隙也算控制条，避免点头缝里把点击漏给后面的画面。
 */
fun mediaBarPointContains(pose: MediaBarPose, pointM: Vec3): Boolean =
    projectOnSurface(
        centerM = pose.centerM,
        toEye = pose.toEye,
        upAxis = pose.upAxis,
        widthM = pose.widthM,
        heightM = pose.heightM,
        pointM = pointM,
        tolerance = MediaBarSpec.HIT_TOLERANCE,
    ) != null

/**
 * 射线是否落在控制条这块面内（含按钮缝隙）。
 *
 * @param pose 本帧姿态
 * @param rayOriginM 射线起点（米）
 * @param rayDirection 射线方向（不必归一化）
 */
fun mediaBarContains(pose: MediaBarPose, rayOriginM: Vec3, rayDirection: Vec3): Boolean {
    val point = rayPointOnPlane(pose.centerM, pose.toEye, rayOriginM, rayDirection) ?: return false
    return mediaBarPointContains(pose, point)
}
