package com.spacetraveler.hud

import com.spacetraveler.autopilot.RouteRunInfo
import com.spacetraveler.autopilot.RouteSkipReason
import com.spacetraveler.readout.ReadoutTexts

/**
 * 航线（自动驾驶）在四面板上的只读读数。
 *
 * ## 为什么 HUD 要有一条航线读数
 *
 * 审查缺口 #16：航线进度与**跳过原因**此前只有平板导航页能看到，玩家站在舱里推杆时
 * 只能从"船忽然不去了"猜发生了什么。一旦某站被跳过（`航点不可达` / `起飞超时`），
 * 舱内没有任何一处文字说明原因 —— 这是"失败分支不可归因"，不只是少一行字。
 *
 * ## 为什么单独成型而不是塞进 [HudPanelExtras] 的散字段
 *
 * [HudPanelExtras.differsFrom] 决定"这块面板要不要重传贴图"。航线有 6 个会变的量
 * （运行态 / 阶段 / 第几站 / 跳过数 / 跳过原因 / 提前结束原因），散成 6 个 String?
 * 字段时每加一个都要记得同步三处（构造、比较、拼行）。收成一个数据类之后只有一处。
 *
 * 数据来自 [RouteRunInfo]（执行器发布的只读快照），本类**只做格式化**，不判断任何飞行状态。
 *
 * @param running 是否正在执行（与 [finished] 互斥）
 * @param finished 是否已经停下（走完 / 提前结束 / 空航线启动）
 * @param waypointNumber 当前人读序号（1 起）；结束 / 未启动时按执行器给的值
 * @param waypointCount 本航线航点总数
 * @param phaseLabel 执行阶段名（`SEEKING` / `DESCEND` / `DOCKED` …，与日志同源）
 * @param skippedCount 已跳过的航点数
 * @param lastSkipBodyLabel 最近一次跳过的天体标签；没有跳过时 `null`
 * @param lastSkipReason 最近一次跳过的原因（与 [lastSkipBodyLabel] 成对出现）
 * @param abortReason 提前结束原因；正常走完或还在跑时 `null`
 * @param draftWaypointCount 草稿里的航点数（未运行时用来说明"加了航点为什么船不动"）
 */
data class HudRouteReadout(
    val running: Boolean = false,
    val finished: Boolean = false,
    val waypointNumber: Int = 0,
    val waypointCount: Int = 0,
    val phaseLabel: String = "",
    val skippedCount: Int = 0,
    val lastSkipBodyLabel: String? = null,
    val lastSkipReason: RouteSkipReason? = null,
    val abortReason: RouteSkipReason? = null,
    val draftWaypointCount: Int = 0,
) {

    /**
     * 「飞行」面板那一行的主读数。
     *
     * 三种形态必须一眼分开：**在跑**（第几站）/ **已结束** / **未运行**。
     * 不写"0/0 站"：那会被读成"航线有 0 个航点还跑起来了"。
     *
     * @param texts 界面语言文案（默认中文：日志与旧单测按中文判读）
     */
    fun progressValueText(texts: ReadoutTexts = ReadoutTexts.Chinese): String =
        when {
            running -> texts.hudRouteProgressRunning(waypointNumber, waypointCount)
            finished -> texts.hudRouteProgressFinished
            else -> texts.hudRouteProgressIdle
        }

    /**
     * 「飞行」面板那一行的次读数：阶段 + 跳过数，或"为什么没在跑"。
     *
     * 未运行且草稿非空时写「草稿 N 站 · 导航页可开始」——玩家加了航点船不动，
     * 原因只能是"还没点开始"，这行就是那个解释（与导航页读数同一条口径）。
     *
     * @param texts 界面语言文案（默认中文）
     */
    fun progressNoteText(texts: ReadoutTexts = ReadoutTexts.Chinese): String =
        when {
            running -> texts.hudRouteNoteRunning(phaseLabel, skippedCount)
            finished ->
                when {
                    abortReason != null -> texts.hudRouteNoteAborted(skippedCount)
                    // 每一站都被跳过时不能写"走完"：那种航线实际上一个地方都没到
                    waypointCount > 0 && skippedCount >= waypointCount ->
                        texts.hudRouteNoteAllSkipped(waypointCount)
                    else -> texts.hudRouteNoteCompleted(waypointCount, skippedCount)
                }
            draftWaypointCount > 0 -> texts.hudRouteNoteDraft(draftWaypointCount)
            else -> texts.hudRouteNoteNoDraft
        }

    /**
     * 「辅助」面板「跳过」行的主读数。
     *
     * 没跑过写「未运行」而不是「无」：「无」是"跑了但一站没跳"，
     * 两者混在一起时玩家无法判断"这条航线到底执行过没有"。
     *
     * @param texts 界面语言文案（默认中文）
     */
    fun skipValueText(texts: ReadoutTexts = ReadoutTexts.Chinese): String =
        when {
            skippedCount > 0 -> texts.hudSkipValue(skippedCount)
            running || finished -> texts.hudSkipNone
            else -> texts.hudSkipIdle
        }

    /**
     * 「辅助」面板「跳过」行的次读数：最近一次跳过的原因。
     *
     * 原因是审查缺口 #16 的核心：`航点不可达` / `起飞超时` 这类判定原先只进日志。
     * 本类不做截断 —— 面板行宽由光栅化按像素裁，截断会变成"原因看不全"。
     *
     * @param texts 界面语言文案（默认中文）
     */
    fun skipNoteText(texts: ReadoutTexts = ReadoutTexts.Chinese): String =
        when {
            lastSkipBodyLabel != null && lastSkipReason != null ->
                texts.skipRecord(lastSkipBodyLabel, lastSkipReason)
            running -> texts.hudSkipNoteAllVisitedRunning
            finished -> texts.hudSkipNoteAllVisitedFinished
            else -> texts.hudSkipNoteNoRoute
        }

    /**
     * 这条航线读数是"需要玩家注意"的吗（面板转告警色）。
     *
     * 只有**提前结束**算：那是失败分支，玩家必须一眼看到。跳过不算 ——
     * 跳过本身是自动航线的正常分支（海王星那类目标本来就落不了），
     * 每次跳过都把面板染橙会让告警色失去意义。
     */
    fun isAlert(): Boolean = abortReason != null
}

/**
 * 由执行器快照 + 草稿航点数拼出一份面板读数。
 *
 * @param info 执行器发布的只读快照（`routeRunInfoOf` 的产物）
 * @param draftWaypointCount 当前草稿里的航点数（未运行时解释"船为什么不动"）
 * @return 面板读数（不可变、可比较）
 */
fun hudRouteReadoutOf(info: RouteRunInfo, draftWaypointCount: Int): HudRouteReadout =
    HudRouteReadout(
        running = info.running,
        finished = info.finished,
        waypointNumber = info.waypointNumber,
        waypointCount = info.waypointCount,
        phaseLabel = info.phaseLabel,
        skippedCount = info.skippedCount,
        lastSkipBodyLabel = info.lastSkipBodyLabel,
        lastSkipReason = info.lastSkipReason,
        abortReason = info.abortReason,
        draftWaypointCount = draftWaypointCount,
    )
