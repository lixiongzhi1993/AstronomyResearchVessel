package com.spacetraveler.hud

/**
 * 「启动游戏」这一次点击留下的**一次性默认值请求**（纯 Kotlin，进程级）。
 *
 * ## 为什么需要它
 *
 * 用户 2026-12-07 需求第 3 条：「打开游戏后会跟随玩家的HUD默认开启，并且默认自动跟随模式」。
 *
 * 但 HUD 的显隐与朝向模式是**持久化设置**（`settings/HudOrientationSettings`）：玩家上次
 * 手动调成"隐藏 / 手动朝向"后，下一次启动会原样恢复。产品要的是**每次启动都回到默认**
 * （显示 + 自动跟随），所以启动按钮必须先记一笔，等舱内 Stage 的组合树建起来时消费它。
 *
 * 窗口页（`HomePage`）与 Stage（`PortholeEditorHost`）是两棵不同的组合树，
 * 中间只隔着进程内存 —— 与 `EgressHandoverLatch` 同一条理由、同一种写法。
 *
 * ## 单写者
 *
 * - **写**：`LaunchScene` 的「进入游戏」（每次点击一次）；
 * - **读**：舱内组合根首帧 `consume()`（读一次就清空，不会把下一次的启动意图带进来）。
 */
object HudLaunchDefaults {

    /** 是否有一次尚未消费的"回到默认 HUD"请求。 */
    @Volatile
    private var pending = false

    /**
     * 记一笔"本次启动要回到默认 HUD"。
     *
     * 覆盖语义：连续点两次启动按钮只算一次（幂等）。
     */
    fun requestOnGameStart() {
        pending = true
    }

    /**
     * 取走并清空请求。
     *
     * @return `true` = 本次启动要应用"显示 + 自动跟随"
     */
    fun consume(): Boolean {
        val value = pending
        pending = false
        return value
    }

    /** 看一眼（不清空）。日志 / 调试读数用。 */
    fun isPending(): Boolean = pending

    /** 清空（测试收尾 / 启动失败回滚）。 */
    fun clear() {
        pending = false
    }
}
