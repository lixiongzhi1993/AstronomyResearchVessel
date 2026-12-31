package com.spacetraveler.interaction

/**
 * 一次点击被路由之后的结果。
 *
 * @param ownerId 落点**归哪块面**（`null` = 谁都不认，说明点在空白 / 场景里）
 * @param handled 那块面是否真的处理了（`ownerId` 非空但 `handled=false`
 *   = "落点在我身上，但落在按钮缝隙 / 边距里"）
 * @param click 原始点击（调用方要写日志 / 做"点空白"判定时用）
 */
data class ClickRoute(
    val ownerId: String?,
    val handled: Boolean,
    val click: SpatialClick,
    /**
     * 被交互源开关拒绝时，是哪一个源（`null` = 没被拒绝）。
     *
     * 必须与"点空白"分开：点空白说明输入进来了、只是没落在任何面上；
     * 被拒绝说明这条输入**根本不该参与判定**（手柄扳机 / 鼠标 / 未识别）。
     * 混成一个 `ownerId == null` 会让读数上分不清"玩家点歪了"和"这个源没开"。
     */
    val rejected: InputSource? = null,
) {
    /** 这一下是否算"点空白"（按项目口径：没人认领，且不是被源开关挡掉的）。 */
    val isBlank: Boolean get() = ownerId == null && rejected == null

    /** 这一下是否被交互源开关拒绝（见 [InputSourceSwitch]）。 */
    val isRejected: Boolean get() = rejected != null || click.kind == ClickKind.UNKNOWN
}

/**
 * 空间点击的**唯一路由**。
 *
 * ## 它解决什么
 *
 * 本项目此前每块 UI 各吃各的输入：控制条读 `consumeTriggerClick()`、弹窗读同一个
 * 扳机的另一份副本、HUD 四屏又读一遍，靠"谁先读谁赢"的约定维持顺序。结果是
 * **每接一种新输入（真手捏合 / 系统眼手 / 手柄）都要把同一条优先级链再实现一遍**，
 * 而自绘 UI 干脆一条输入都接不上（平台的眼追 + 捏合进不了贴图四边形）。
 *
 * 现在只有一份链：所有输入先归一化成 [SpatialClick]，再进 [route]，
 * 按**注册顺序**依次问，第一个认领的赢，后面谁都看不到这一次。
 *
 * ## 优先级就是注册顺序
 *
 * 项目口径（`interactive-affordance.mdc` §四）：**出舱弹窗 → HUD 切换按钮 →
 * HUD 四屏 → 平板 → 播放控制条**。越"必须被点中"的越先注册；读屏 / 场景层最后。
 * 不要在这里写 `when (surfaceId)` 分支，顺序由装配处（组合根）决定。
 *
 * ## 线程
 *
 * 只在帧循环（渲染线程）上调用，非线程安全。
 */
class SpatialClickRouter {

    /**
     * 交互源开关（产品口径见 [InputSourceSwitch]）。
     *
     * 只影响**点击**：悬停仍然按几何判（[hoveredSurface]）。改成放宽集只允许出现在
     * 调试 / 单测里 —— 产品路径放宽等于绕开"真机上有没有这条输入源"这一问。
     */
    var inputSwitch: InputSourceSwitch = InputSourceSwitch.PRODUCT

    /** Temporarily silence surfaces hidden by a modal scene without changing their registration order. */
    internal var exclusiveSurface: String? = null

    /** 已注册的面，顺序即优先级。 */
    private val surfaces = ArrayList<SpatialSurface>()

    /** 累计路由次数（诊断：确认"平台点击到底有没有送进来"）。 */
    var routedCount: Int = 0
        private set

    /** 累计"有面认领"的次数（诊断：与 [routedCount] 的差 = 点空白次数）。 */
    var ownedCount: Int = 0
        private set

    /** 累计被交互源开关拒绝的次数（诊断：手柄扳机 / 鼠标 / 未识别都记在这里）。 */
    var rejectedCount: Int = 0
        private set

    /** 已注册面的 id（调试通道 / 日志用）。 */
    val surfaceIds: List<String>
        get() = surfaces.map { it.surfaceId }

    /**
     * 注册一块面。同一 id 重复注册会被忽略（幂等：`attach` 可能每帧都调）。
     *
     * @param surface 可点面
     * @return `true` = 新注册；`false` = 同 id 已存在
     */
    fun register(surface: SpatialSurface): Boolean {
        if (surfaces.any { it.surfaceId == surface.surfaceId }) return false
        surfaces.add(surface)
        return true
    }

    /** 按 id 注销（面板关闭 / 切场景时调；幂等）。 */
    fun unregister(surfaceId: String) {
        surfaces.removeAll { it.surfaceId == surfaceId }
    }

    /** 清空（切 Stage 时调，避免上一场景的面继续吃输入）。 */
    fun clear() {
        surfaces.clear()
    }

    /**
     * 本帧落点**指着哪块面**（悬停判定的唯一入口）。
     *
     * @param pointM 三维落点（米）
     * @return 面的 id；没有面认领时 `null`
     */
    fun hoveredSurface(pointM: com.spacetraveler.math.Vec3): String? =
        surfaces.firstOrNull { (exclusiveSurface == null || it.surfaceId == exclusiveSurface) && it.contains(pointM) }?.surfaceId

    /**
     * 路由一次点击。
     *
     * 判定顺序：先 `contains`（归不归我），再 `consume`（我处不处理）。
     * `contains` 为真但 `consume` 为假时**在此停止**，不再往下问 ——
     * 否则"点在按钮缝隙"会穿透到后面的画面，变成一次意外的空白点击。
     *
     * @param click 归一化后的点击
     * @return 归属与处理结果
     */
    fun route(click: SpatialClick): ClickRoute {
        routedCount += 1
        // 先过源开关：不在产品口径里的输入**不进几何判定**（防止"手柄扳机顺手点掉了 HUD"）。
        if (!inputSwitch.allows(click.kind)) {
            rejectedCount += 1
            return ClickRoute(
                ownerId = null,
                handled = false,
                click = click,
                rejected = InputSource.of(click.kind),
            )
        }
        for (surface in surfaces) {
            if (exclusiveSurface != null && surface.surfaceId != exclusiveSurface) continue
            if (!surface.contains(click.pointM)) continue
            ownedCount += 1
            val handled = surface.consume(click)
            return ClickRoute(ownerId = surface.surfaceId, handled = handled, click = click)
        }
        return ClickRoute(ownerId = null, handled = false, click = click)
    }

    /** 一行诊断读数（日志 / 调试通道用）。 */
    fun statusLine(): String =
        "输入路由=${routedCount}次 认领=${ownedCount}次 源拒绝=${rejectedCount}次 " +
            "允许源=${inputSwitch.describe()} 面=${surfaceIds.joinToString("/").ifEmpty { "无" }}"
}
