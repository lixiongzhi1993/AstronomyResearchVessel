package com.spacetraveler.predev.navigator.intent

/**
 * 导航员能处理的意图。
 *
 * 设计原则：**意图只表达"玩家问的是哪一类事实"**，不携带数值。
 * 数值一律在生成回复时从 [com.spacetraveler.predev.navigator.context.UniverseContext] 取，
 * 这样"编造距离"在结构上不可达。
 */
sealed class NavigatorIntent {

    /** 到目标还有多远。 */
    data object DistanceToTarget : NavigatorIntent()

    /** 还要多久到。 */
    data object EtaToTarget : NavigatorIntent()

    /** 我现在在哪。 */
    data object CurrentLocation : NavigatorIntent()

    /** 目标是什么 / 介绍一下目标。 */
    data object TargetBriefing : NavigatorIntent()

    /** 这个行星系里有什么 / 扫描结果。 */
    data object SystemScan : NavigatorIntent()

    /** 船体与燃料状态。 */
    data object ShipStatus : NavigatorIntent()

    /** 你能做什么。 */
    data object Help : NavigatorIntent()

    /** 没听懂：带上原话，便于日志与后续改进。 */
    data class Unknown(val heard: String) : NavigatorIntent()

    /** 给日志 / 单测用的稳定名字。 */
    fun tag(): String = when (this) {
        DistanceToTarget -> "distance"
        EtaToTarget -> "eta"
        CurrentLocation -> "location"
        TargetBriefing -> "target"
        SystemScan -> "scan"
        ShipStatus -> "status"
        Help -> "help"
        is Unknown -> "unknown"
    }
}
