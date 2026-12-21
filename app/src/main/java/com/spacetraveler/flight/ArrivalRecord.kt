package com.spacetraveler.flight

import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.warp.LandingSite
import com.spacetraveler.warp.WarpLocation

/**
 * 一次抵达的完整记录：**到的是谁** + **落到哪** + **到站那一瞬间的飞行状态**。
 *
 * ## 为什么不能等到帧末再读状态
 *
 * 抵达是"落到停靠姿态"（速度三轴归零、船头正对中心天体）之后**立刻**发生的，
 * 但一帧可能还要再推进几个子步：只要油门没松，船就会从静止重新加速。
 * 实测（2026-11-01 钻取，油门钉在 0.99）：帧末读到 2.1 亿 km/s，
 * 而抵达那一刻其实是 0 —— 用帧末状态判断"有没有停靠"会得出完全相反的结论。
 *
 * 所以停靠姿态在 [FlightSession.arriveAtTarget] 里就地记下来，随目标一起交给组合根。
 *
 * ## 为什么 `target` 与 `landing` 是两件事
 *
 * 锁定的目标可能是**星系团**，但飞船实际停靠在那团**边缘某个行星系**的中心天体旁
 * （速度太高，结构中心跳不出去，见 `WarpLanding` 的类注释）。
 * 组合根要"装窗外天体"时必须用 [landing]，用 [target] 会画出一个玩家并不在里面的
 * 团核心。
 *
 * @param target 锁定的目标（层级见 [WarpTarget.kind]）；主动取消时为落到的那个行星系
 * @param dockedState 停靠姿态：速度与角速度全为 0、船头指向落点中心天体的方向
 * @param landing 落点；`null` = 团外真虚空（没有可落的行星系，原地退出）
 */
data class ArrivalRecord(
    val target: WarpTarget,
    val dockedState: FlightState,
    val landing: LandingSite? = null,
)

/**
 * 一次**空中退出**的记录：跃迁没到导航目标就退出了，飞船停在虚空。
 *
 * ## 为什么它必须与 [ArrivalRecord] 分开
 *
 * 两种退出的后果是相反的：
 *
 * | 退出 | 位置 | 窗外 |
 * | --- | --- | --- |
 * | 抵达（[ArrivalRecord]） | 被捕获到某个行星系中心天体旁，停住 | 换成本系天体层 |
 * | 空中退出（本类） | 原地停在虚空，速度落在超巡区间 | **必须清空**上一处抵达的天体层 |
 *
 * 如果把空中退出也塞进 [ArrivalRecord]（`landing = null`），组合根既分不清
 * "被结构捕获但没有落点"（星表缺失）与"根本没到目标"，也会保留上一个行星系的天体
 * —— 于是玩家在星际虚空里仍然看得见刚才那个恒星系的行星，这是最明显的穿帮。
 *
 * ## 存"退出那一刻"的状态
 *
 * 与 [ArrivalRecord] 同理：本帧后续子步（油门没松）会重新加速，
 * 帧末读到的速度已经不能代表"退出瞬间"了。
 *
 * @param target 原本锁定的目标；主动取消（玩家自己跳出）时为 `null`
 * @param state 退出那一刻的飞行状态（档位已落超巡、速度已重标定）
 * @param location 退出后所在的虚空层级（见 `WarpLanding.voidLocationFor`）
 */
data class VoidExitRecord(
    val target: WarpTarget?,
    val state: FlightState,
    val location: WarpLocation,
)
