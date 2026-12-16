package com.spacetraveler.autopilot

/**
 * 航线**草稿**：玩家在平板导航页里一点点拼出来、还没开始跑的那条航线。
 *
 * ## 为什么要有"草稿"这一层
 *
 * [RoutePlan] 是"已经提交给执行器的一条航线"（不可变），而玩家拼航线是**多步**的：
 * 锁一颗天体 → 加入 → 换一颗 → 加入 → 觉得第二站不合适 → 移除。
 * 如果每点一次就新建一个 `RouteRunner` 去执行，玩家会在半成品航线上被拖着飞；
 * 如果界面自己拿一个 `MutableList` 攒，又会出现"界面里的草稿"与"存盘里的航线"
 * 两个所有者。所以草稿在这里单独成型：**它只描述玩家想飞什么，不启动任何东西**。
 *
 * ## 与 [RoutePlan] 的关系
 *
 * 一一对应、可无损互转：[plan] 把草稿变成可执行的航线，[of] 把存档 / 调试指令
 * 给的航线装回草稿。文本编解码全部复用 [RoutePlan.encode] / [RoutePlan.decode]，
 * 不在这里另写一套格式（否则存盘与调试通道会各自漂移）。
 *
 * ## 为什么是不可变的
 *
 * 每次编辑返回新实例，组合根就能用 `mutableStateOf` 发布"当前草稿"：
 * 同值不触发重组、旧值可以安全地当快照传进日志。可变列表会让"点了移除但界面没变"
 * 这类问题只能靠肉眼复现。
 *
 * @param waypoints 按飞行顺序排列的航点；空列表 = 草稿还没有航点
 */
data class RouteDraft(val waypoints: List<RouteTarget> = emptyList()) {

    /** 航点数量。 */
    val waypointCount: Int get() = waypoints.size

    /** 是否一个航点都没有（此时「开始航线」不可点）。 */
    val isEmpty: Boolean get() = waypoints.isEmpty()

    /**
     * 取第 [index] 个航点（0 起）。
     *
     * @param index 草稿下标；越界返回 `null`（移除时下标可能已因另一处编辑而失效）
     */
    fun waypointAt(index: Int): RouteTarget? = waypoints.getOrNull(index)

    /**
     * 在末尾追加一个航点。
     *
     * 不去重：`地球 → 谷神星 → 地球` 是合法航线（M1 验收就跑过反向段），
     * 按天体去重会把"再飞回来"悄悄删掉。
     *
     * @param target 新航点
     * @return 追加后的新草稿
     */
    fun append(target: RouteTarget): RouteDraft = copy(waypoints = waypoints + target)

    /**
     * 移除第 [index] 个航点（0 起）。
     *
     * 越界时**原样返回**而不是抛异常：界面的移除按钮按下到回调之间若刚好换了草稿，
     * 这里最安全的失败方式就是"什么都没做"。
     *
     * @param index 要移除的航点下标（0 起）
     * @return 移除后的新草稿
     */
    fun without(index: Int): RouteDraft =
        if (index !in waypoints.indices) {
            this
        } else {
            copy(waypoints = waypoints.filterIndexed { waypointIndex, _ -> waypointIndex != index })
        }

    /** 清空所有航点。 */
    fun moved(index: Int, to: Int): RouteDraft {
        if (index !in waypoints.indices || to !in waypoints.indices || index == to) return this
        return RouteDraft(waypoints.toMutableList().apply { add(to, removeAt(index)) })
    }

    fun toggled(index: Int): RouteDraft {
        val target = waypointAt(index) ?: return this
        if (target.targetId != null && target.systemId == null) return this
        val action = if (target.action == RouteAction.LAND) RouteAction.FLYBY else RouteAction.LAND
        return RouteDraft(waypoints.toMutableList().apply { set(index, target.copy(action = action, offset = null)) })
    }

    fun cleared(): RouteDraft = copy(waypoints = emptyList())

    /**
     * 变成可执行的航线（执行器只认识 [RoutePlan]）。
     *
     * @return 与草稿同序的航线；空草稿得到空航线
     */
    fun plan(): RoutePlan = RoutePlan(waypoints)

    /** 编成存盘 / 调试通道用的文本（格式见 [RoutePlan.encode]）。 */
    fun encode(): String = plan().encode()

    companion object {

        /** 什么都没有的草稿。 */
        val EMPTY: RouteDraft = RouteDraft()

        /**
         * 把一条航线装回草稿（存档恢复 / 调试指令共用）。
         *
         * @param plan 航线
         * @return 同序的草稿
         */
        fun of(plan: RoutePlan): RouteDraft = RouteDraft(plan.waypoints)

        /**
         * 解析存盘文本；**任何一行不合法就整份当没有**（`null`）。
         *
         * 与 [RoutePlan.decode] 的"整条拒绝"口径一致：航线是玩家资产，
         * 悄悄少一个航点比直接回空更难排查。调用方拿到 `null` 时回空草稿并打一条警告。
         *
         * @param text 存盘文本
         * @return 解析成功的草稿；格式不合法时 `null`
         */
        fun decode(text: String): RouteDraft? =
            when (val parsed = RoutePlan.decode(text)) {
                is RoutePlanParse.Success -> of(parsed.plan)
                is RoutePlanParse.Failure -> null
            }
    }
}
