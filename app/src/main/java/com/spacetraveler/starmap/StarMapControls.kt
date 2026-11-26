package com.spacetraveler.starmap

import com.spacetraveler.readout.StarMapMessage
import com.spacetraveler.universe.WarpTarget

/**
 * 全息星图的**交互状态机**（纯函数，零 SDK 依赖）。
 *
 * 触摸面板上的每个按钮都只是"调一个方法、换成新状态"，判定规则全部在这里，
 * 于是"锁定后不能缩放""定位飞船只在未锁定时可用"这类规则可以在 JVM 上直接测，
 * 不需要模拟器、不需要 Compose。
 *
 * ## 状态只有三样
 *
 * | 字段 | 作用 | 谁写 |
 * | --- | --- | --- |
 * | [view] | 焦点 / 视半径 / 朝向（唯一的视角真值） | 缩放、平移、旋转、定位飞船、复位 |
 * | [lockedId] / [lockedName] | 星图锁定的目标 | 只有 [toggleLock] 与 [unlock] |
 * | [notice] | 一行给玩家看的结果（结构化：已锁定 / 已复位 / 被拒…） | 上面两条路径 |
 *
 * **锁定不改变视角**：锁定只是记住"圈里咬住的那个目标"，星图停住不动，
 * 玩家才能看清自己锁了什么。锁定期间**缩放 / 平移 / 旋转全部可用**
 * （2026-11-27 星图导航联动起：星图按"可抓住的三维物体"对待，瞄准圈跟着下一个航点走），
 * 只有「定位飞船」「复位」仍被禁用 —— 它们会把焦点从锁定目标上抢走。
 *
 * @param view 当前视角
 * @param lockedId 已锁定的目标 id（`chart:group/<PGC>[/g0[/s<n>]]`）；`null` = 未锁定
 * @param lockedName 已锁定目标的显示名（面板与 HUD 用）
 * @param notice 最近一次操作的结果：**结构化**的 [StarMapMessage]，措辞由
 *   `ReadoutTexts.starMapMessage` 按界面语言渲染（日志固定中文）
 */
data class StarMapControls(
    val view: StarMapView = StarMapView.HOME,
    val lockedId: String? = null,
    val lockedName: String? = null,
    val notice: StarMapMessage? = null,
) {

    /** 是否已锁定。锁定期间仍可缩放 / 平移 / 旋转（2026-11-27 起，见 [canZoom]）。 */
    val isLocked: Boolean get() = lockedId != null

    /** 当前的瞄准圈读数（冻结的纯函数，不在状态里缓存）。 */
    fun reading(catalog: ChartCatalog): StarMapLock = StarMapLockReader.read(catalog, view)

    /** 「锁定」按钮此刻能不能点：未锁定且圈里咬住了东西。 */
    fun canLock(catalog: ChartCatalog): Boolean = !isLocked && reading(catalog).isLockable

    /**
     * 缩放是否可用。
     *
     * **2026-11-27 起锁定也允许缩放**（在此之前一律禁用）。原因：星图导航联动会由程序
     * 驱动"平移 + 放大"，而需求同时要求"星图模拟一个可以任意拖拽平移/旋转/缩放的
     * 3 维物体" —— 玩家抓住星图就该能缩放。旧规则的存在理由是"移动焦点会让锁定目标
     * 与瞄准圈错位"；联动引入后瞄准圈本来就跟着"下一个航点"走，不再靠冻结视角维持对齐。
     */
    val canZoom: Boolean get() = true

    /** 平移（拖动星图）是否可用。与 [canZoom] 同一条（2026-11-27 起锁定也可用）。 */
    val canPan: Boolean get() = true

    /** 「定位飞船」可用条件：未锁定，且知道飞船位置（调用方传 `null` 表示不知道）。 */
    fun canLocateShip(shipWorldMpc: ChartVector?): Boolean = !isLocked && shipWorldMpc != null

    /** 「一键复位」可用条件：未锁定。 */
    val canReset: Boolean get() = !isLocked

    /**
     * 缩放 [steps] 格（正 = 往外拉远）。
     *
     * 锁定期间同样生效（2026-11-27 设计变更，见 [canZoom]）：星图是一个可抓住的三维物体，
     * 玩家任何时候都能放大 / 缩小。程序的联动动画会先被取消（调用方负责）。
     *
     * @param steps 滚轮格数（-6..6）
     * @param catalog 星系群表（算缩放下限要用它）
     */
    fun zoom(steps: Int, catalog: ChartCatalog): StarMapControls {
        if (steps == 0) return this
        val unclamped = view.zoomedBy(steps, StarMapScale.MIN_VIEW_MPC)
        val focus = StarMapScale.presentedFocus(catalog, unclamped.focusMpc, unclamped.viewRadiusMpc)
        val floor = StarMapScale.zoomFloorMpc(catalog, focus)
        val radius = unclamped.viewRadiusMpc.coerceIn(floor, StarMapView.HOME_VIEW_RADIUS_MPC)
        if (radius == view.viewRadiusMpc && focus == view.focusMpc) {
            return copy(notice = if (steps < 0) StarMapMessage.ZoomAtNearest else StarMapMessage.ZoomAtFarthest)
        }
        val next = view.copy(focusMpc = focus, viewRadiusMpc = radius)
        return copy(
            view = next,
            notice = StarMapMessage.ViewRadius(StarMapScale.formatRadius(next.viewRadiusMpc)),
        )
    }

    /**
     * 调试用：直接把视半径设成 [viewRadiusMpc]（Mpc）。
     *
     * 与 [zoom] 的差别：不看锁定。`starmap view` 是取证入口，锁定着也要能跳到星系层。
     * 低于缩放下限的夹到下限，高于开局视半径的夹回开局。
     *
     * @param viewRadiusMpc 目标视半径（Mpc）
     * @param catalog 星系群表（算下限要用）
     */
    fun debugViewRadius(viewRadiusMpc: Double, catalog: ChartCatalog): StarMapControls {
        val requested = viewRadiusMpc.coerceIn(StarMapScale.MIN_VIEW_MPC, StarMapView.HOME_VIEW_RADIUS_MPC)
        val focus = StarMapScale.presentedFocus(catalog, view.focusMpc, requested)
        val floor = StarMapScale.zoomFloorMpc(catalog, focus)
        val next = requested.coerceIn(floor, StarMapView.HOME_VIEW_RADIUS_MPC)
        return copy(
            view = view.copy(focusMpc = focus, viewRadiusMpc = next),
            notice = StarMapMessage.ViewRadius(StarMapScale.formatRadius(next)),
        )
    }

    /**
     * 平移瞄准圈。三个方向都是**沙盘米**（触摸盘 / 手柄给的位移），这里换成世界 Mpc。
     *
     * 正 [rightMeters] = 焦点往画面右侧走（内容看起来向左滑），
     * 与"按住地图往左拖"一致。
     *
     * **锁定期间同样生效**（2026-11-27 设计变更，见 [canPan]）：玩家抓住星图就能拖。
     * 旋转本来就一直可用。
     *
     * @param rightMeters 右方向位移（米）
     * @param upMeters 上方向位移（米）
     * @param forwardMeters 视线方向位移（米），正 = 往画面深处
     */
    fun pan(rightMeters: Double, upMeters: Double, forwardMeters: Double): StarMapControls {
        if (rightMeters == 0.0 && upMeters == 0.0 && forwardMeters == 0.0) return this
        val scale = StarMapSandbox.worldLengthMpc(1.0, view)
        val next = view.panned(rightMeters * scale, upMeters * scale, forwardMeters * scale)
        return copy(view = next)
    }

    /**
     * 按倍率缩放（手柄捏合 / 联动用，连续量）。
     *
     * 与 [zoom] 的差别：不看滚轮格数、也不做 `presentedFocus` 的"落到最近恒星"吸附 ——
     * 捏合是连续手势，吸附会让画面在手心里跳。下限仍是 [StarMapScale.zoomFloorMpc]。
     *
     * @param radiusFactor 视半径倍率，`> 1` = 放远（画面变小）
     * @param catalog 星系群表（算缩放下限要用它）
     */
    fun pinchZoom(radiusFactor: Double, catalog: ChartCatalog): StarMapControls {
        if (!radiusFactor.isFinite() || radiusFactor == 1.0) return this
        val floor = StarMapScale.zoomFloorMpc(catalog, view.focusMpc)
        val next = view.zoomedByFactor(radiusFactor, floor)
        if (next == view) {
            return copy(
                notice = if (radiusFactor > 1.0) {
                    StarMapMessage.ZoomAtFarthest
                } else {
                    StarMapMessage.ZoomAtNearest
                },
            )
        }
        return copy(view = next)
    }

    /**
     * 绕瞄准圈转。
     *
     * @param deltaYawRadians 方位增量（弧度）
     * @param deltaPitchRadians 俯仰增量（弧度）
     */
    fun orbit(deltaYawRadians: Double, deltaPitchRadians: Double): StarMapControls {
        if (deltaYawRadians == 0.0 && deltaPitchRadians == 0.0) return this
        return copy(view = view.orbited(deltaYawRadians, deltaPitchRadians))
    }

    /**
     * 锁定 / 解锁。
     *
     * 未锁定时：把圈里咬住的对象变成 `WarpTarget` 并记下 id。
     * 已锁定时：只清锁定，**视角不动**（玩家接着就能缩放）。
     *
     * @param catalog 星系群表
     */
    fun toggleLock(catalog: ChartCatalog): StarMapControls {
        if (isLocked) {
            return copy(lockedId = null, lockedName = null, notice = StarMapMessage.Unlocked)
        }
        val reading = reading(catalog)
        if (!reading.isLockable) {
            return copy(notice = StarMapMessage.NothingToLock)
        }
        val target = StarMapTargets.targetOf(catalog, reading) ?: return copy(notice = StarMapMessage.NoWarpTargetHere)
        return copy(
            lockedId = target.id,
            lockedName = target.name,
            notice = StarMapMessage.Locked(target.name),
        )
    }

    /**
     * 由外部（驾驶台 / 自动锁定）写入的锁定，星图同步显示。
     *
     * 星图**不复制**锁定真值：真值在 `FlightSession.warp.target`，这里只是显示镜像。
     * 所以两个方向都要能对上：星图锁 → 写飞行；飞行自己锁了 → 星图这里跟上。
     *
     * @param target 飞行会话当前的目标；`null` = 没有锁定
     */
    fun mirrorLock(target: WarpTarget?): StarMapControls {
        val id = target?.id
        if (id == lockedId) return this
        return copy(lockedId = id, lockedName = target?.name)
    }

    /** 只清锁定（外部解锁时同步用）。 */
    fun unlock(): StarMapControls =
        if (lockedId == null) this else copy(lockedId = null, lockedName = null, notice = StarMapMessage.Unlocked)

    /**
     * 定位飞船：在**当前缩放尺度下**把焦点移到飞船位置，标记就落到瞄准圈里。
     *
     * 锁定时不可用（需求原文第 4 条）：锁定状态下移动星图会让"锁的目标"和"圈"错位。
     *
     * @param shipWorldMpc 飞船的世界位置（Mpc）；`null` = 不知道在哪
     */
    fun locateShip(shipWorldMpc: ChartVector?): StarMapControls {
        if (isLocked) return copy(notice = StarMapMessage.LocateBlocked(lockedName))
        if (shipWorldMpc == null) return copy(notice = StarMapMessage.ShipUnknown)
        return copy(
            view = view.centeredOn(shipWorldMpc),
            notice = StarMapMessage.ShipLocated,
        )
    }

    /** 一键复位：回到开局姿势（可观测宇宙 + 微波背景壳）。锁定时不可用。 */
    fun reset(): StarMapControls {
        if (isLocked) return copy(notice = StarMapMessage.ResetBlocked(lockedName))
        return copy(view = StarMapView.HOME, notice = StarMapMessage.ResetDone)
    }
}
