package com.spacetraveler.interaction.adapter

import com.spacetraveler.platform.RoomWorldRoot
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.interaction.ClickKind
import com.spacetraveler.interaction.ClickRoute
import com.spacetraveler.interaction.ClickSource
import com.spacetraveler.interaction.SpatialClick
import com.spacetraveler.interaction.SpatialClickRouter
import com.spacetraveler.interaction.SpatialSurface
import com.spacetraveler.math.Vec3

/**
 * **一个 Stage 的空间输入句柄**：注册面 + 悬停分发 + 点击路由。
 *
 * ## 为什么需要这一层，而不是让组合根直接用 `SpatialClickRouter`
 *
 * 组合根（`tablet/PortholeEditorHost`）有结构规模预算（`HostBudgetRules`），
 * 每多一个函数 / 一个可变字段都得是一次有理由的决定。而这里要做的事对每个 Stage 都一样：
 *
 * ```
 * SpatialView 上的两个 Modifier  →  悬停落点 → 面自己的高亮
 *                                →  点击落点 → 优先级路由 → 面自己的动作
 * ```
 *
 * 三个 Stage（舱内 / 地表 / 沉浸播放）各写一遍就等于把"哪块面先认领"的判据复制三份。
 * 所以把它收成一个句柄：组合根只多一个 `val` 字段、零个函数。
 *
 * ## 悬停为什么挂在注册表里
 *
 * 平台只给"落点"，不给"你这是指在哪块面上"。所以悬停必须先过一遍
 * [SpatialSurface.contains]，再用同一个 `surfaceId` 找到那块面自己的高亮入口。
 * 把两者放在同一次注册里，就不会出现"注册了命中、忘了注册高亮"的半接入状态。
 *
 * ## 线程
 *
 * [hoverAt] / [tapAt] 由 Compose 输入线程调用；它们只记状态、排请求，
 * **不写场景、不切 Stage**（动作由各面下一帧执行，见 `modular-decoupling.mdc` §三）。
 *
 * @param logTag 日志标签（各 Stage 用各自那一串，`adb logcat -s SpaceTraveler` 一次看全）
 */
class SpatialInputHub(private val logTag: String) {

    /** 优先级路由表（先注册的先认领，见 [SpatialClickRouter]）。 */
    private val router = SpatialClickRouter()

    internal fun limitTo(surfaceId: String?) {
        router.exclusiveSurface = surfaceId
    }

    internal fun controllers(active: Boolean) {
        router.inputSwitch = if (active) com.spacetraveler.interaction.InputSourceSwitch.CONTROLLERS
            else com.spacetraveler.interaction.InputSourceSwitch.PRODUCT
    }

    /**
     * 面 id → 悬停入口。
     *
     * 与 [SpatialClickRouter] 的表一一对应，但分开存：路由表在领域层（可单测、不认识高亮），
     * 高亮是表现层的事（要投 UV、要改贴图），不能进领域层。
     */
    private val hoverHandlers = LinkedHashMap<String, (Vec3) -> Unit>()

    /** 已注册的面 id（诊断 / 单测用）。 */
    val surfaceIds: List<String>
        get() = router.surfaceIds

    /**
     * 当前场景容器（`SpatialView` 的 content）。
     *
     * 只用于**把平台的视图局部像素落点换算成米**（见 [spacePointOf]）。
     * 由 Stage 的 content lambda 调用 [attachContent] 写入 —— 平台可能给新容器
     * （BUG-0089 同一类），所以每次都要更新，不要只在首帧写一次。
     */
    private var viewContent: SpatialViewContent? = null

    /**
     * 绑定场景容器（幂等）。
     *
     * @param content `SpatialView` 交给应用的场景容器；换算坐标系以它为准
     */
    fun attachContent(content: SpatialViewContent) {
        if (viewContent === content) return
        viewContent = content
        Log.i(logTag, "SPATIAL-INPUT: 已绑定场景容器（视图局部像素 → 米 的换算入口就绪）")
    }

    /**
     * 视图局部像素 → 场景空间（米）。
     *
     * 直接转发给 [spacePointOf]（换算口径只有一份）。容器还没绑定时返回 `null`，
     * 调用方据此**不派发**点击 —— 宁可丢这一下，也不拿像素冒充米去判命中。
     *
     * @param x 视图局部像素 x
     * @param y 视图局部像素 y（向下为正）
     * @param z 视图局部像素深度
     * @return 场景空间坐标（米）；容器未就绪 / 换算失败时 `null`
     */
    fun spacePointOf(x: Float, y: Float, z: Float): Vec3? =
        viewContent?.let { view ->
            val local = view.spacePointOf(x, y, z) ?: return@let null
            RoomWorldRoot.of(view)?.contentFromRoom?.inverse()?.point(local) ?: local
        }

    /**
     * 注册一块可点面。
     *
     * @param surface 面本身（几何 + 动作）
     * @param onHover 悬停入口；`null` = 这块面不做悬停反馈（只接点击）
     * @return `true` = 注册成功；`false` = 同 id 已存在（重复注册是缺陷，不静默覆盖）
     */
    fun register(surface: SpatialSurface, onHover: ((Vec3) -> Unit)? = null): Boolean {
        if (!router.register(surface)) {
            Log.w(logTag, "SPATIAL-INPUT: 面 id 重复，忽略注册「${surface.surfaceId}」")
            return false
        }
        if (onHover != null) hoverHandlers[surface.surfaceId] = onHover
        Log.i(
            logTag,
            "SPATIAL-INPUT: 已注册可点面「${surface.surfaceId}」" +
                (if (onHover != null) "（含悬停反馈）" else "（只接点击）"),
        )
        return true
    }

    /** 注销一块面（面自己释放时调）。 */
    fun unregister(surfaceId: String) {
        router.unregister(surfaceId)
        hoverHandlers.remove(surfaceId)
    }

    /** 清空（Stage 收尾）。 */
    fun clear() {
        router.clear()
        hoverHandlers.clear()
    }

    /**
     * 悬停落点 → 落在哪块面就喂给谁。
     *
     * @param pointM 平台给的 Stage 坐标落点（米）
     */
    fun hoverAt(pointM: Vec3) {
        val surfaceId = router.hoveredSurface(pointM) ?: return
        hoverHandlers[surfaceId]?.invoke(pointM)
    }

    /**
     * 点击落点 → 优先级路由。
     *
     * @param click 平台点击（含 3D 落点与输入种类）
     * @return 路由结果（谁认领、面是否处理）
     */
    fun tapAt(click: SpatialClick): ClickRoute {
        val route = router.route(click)
        if (route.isRejected) {
            // 被源开关挡掉与"点歪了"是两件事：前者要能在读数里一眼看出来，
            // 否则真机上"手柄扳机点不动"会被误读成"碰撞体没挂"。
            Log.i(
                logTag,
                "SPATIAL-INPUT: 点击被源开关拒绝(${click.kind}/${click.source}) " +
                    "落点=${click.pointM.describe()} 原因=${router.inputSwitch.rejectReason(click.kind)}",
            )
        } else {
            Log.i(
                logTag,
                "SPATIAL-INPUT: 平台点击(${click.kind}) 落点=${click.pointM.describe()} " +
                    "→ 面=${route.ownerId ?: "未命中"} 处理=${route.handled}",
            )
        }
        return route
    }

    /** 一行诊断读数。 */
    fun statusLine(): String = router.statusLine()

    /**
     * 调试通道的**空间落点探针**（`spatial tap|hover|status <x> <y> <z>`）。
     *
     * ## 为什么需要它
     *
     * 模拟器不给手柄 / 手部位姿，也不给可用的空间命中点（KB C15 / 06 §4.1）：
     * 平台手势流在模拟器里送不出 `SpatialTapValue.position`。若只能靠平台派发，
     * "落点 → 面 → 按钮 → 动作"这段在模拟器里**永远验不了**。
     *
     * 所以这条探针**只注入落点**，后面走的仍是产品同一条链路：
     * [SpatialClickRouter] 的优先级命中 → 面的 `consume` → 面自己的动作。
     * 它不直接调任何按钮的回调，也不改面状态 —— 是后门，不是产品路径。
     *
     * @param action `tap` / `hover` / `status`
     * @param xM 落点 X（Stage 坐标，米）
     * @param yM 落点 Y（Stage 坐标，米；玩家脚下为 0）
     * @param zM 落点 Z（Stage 坐标，米；正前方为 −Z）
     * @return 给调试通道回的一行读数
     */
    fun debugProbe(action: String, xM: Float, yM: Float, zM: Float): String {
        val pointM = Vec3(xM, yM, zM)
        return debugProbeAt(action, pointM)
    }

    private fun debugProbeAt(action: String, pointM: Vec3): String = when (action.lowercase()) {
        "tap" -> {
            // 用 GAZE_PINCH 作为探针的输入种类：它是 OS 6 的默认交互，
            // 面若对种类敏感（比如只接 POKE），这里就能暴露出来。
            val route = tapAt(SpatialClick(pointM, ClickKind.GAZE_PINCH, ClickSource.DEBUG))
            "SPATIAL-PROBE: tap ${pointM.describe()} → 面=${route.ownerId ?: "未命中"} " +
                "处理=${route.handled}"
        }
        "hover" -> {
            val surfaceId = router.hoveredSurface(pointM)
            if (surfaceId == null) {
                "SPATIAL-PROBE: hover ${pointM.describe()} → 未命中任何面"
            } else {
                hoverAt(pointM)
                "SPATIAL-PROBE: hover ${pointM.describe()} → 面=$surfaceId（已喂高亮）"
            }
        }
        else -> "SPATIAL-PROBE: ${statusLine()}"
    }
}
