package com.spacetraveler.flight

import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.warp.WarpLocation

/**
 * 一次**飞越**的记录：到了航点，但这一级没有可用的下一级。
 *
 * ## 与 [WaypointRecord] 的区别
 *
 * | 记录 | 档位 | 目标 | 窗外 |
 * | --- | --- | --- | --- |
 * | [WaypointRecord]（下潜） | **降一档** | 换成下一级子结构 | 换天球（进了这个星系） |
 * | 本类（飞越） | 不动 | **清空**（放开锁定，继续飞） | **不换天** |
 *
 * 这正是缺口 #7 要的那条路：窗口到期时没有可落的结构，飞船不应假装"到站"，
 * 也不应换天 —— 它只是从旁边飞过去了。
 *
 * ## 什么时候产生
 *
 * 只有 `WarpDescent.DescentOutcome.DEAD_END`（航点没有成员 / 已是最低跃迁档）。
 * **不**由杆位或档位决定：2026-11-01 的"压着越界档就算没减速"规则已被
 * BUG-0106 证伪（自动减速到站会被误判成飞越，白光一闪 + 丢目标），
 * 生产路径一律传 `overdrive = false`。
 *
 * @param arrived 被飞越的结构
 * @param location 飞越时的所在层级（**不变**）
 * @param reason 一行中文说明（进日志，来自下潜计划）
 */
data class PassedByRecord(
    val arrived: WarpTarget,
    val location: WarpLocation,
    val reason: String,
)
