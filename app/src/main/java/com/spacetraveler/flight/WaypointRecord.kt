package com.spacetraveler.flight

import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.drive.ThrottleTier

/**
 * 一次**航点**抵达的记录：到的是哪一级结构、接下来锁谁、降到哪一档。
 *
 * ## 为什么它不能塞进 [ArrivalRecord]
 *
 * | 记录 | 飞船 | 窗外 |
 * | --- | --- | --- |
 * | [ArrivalRecord]（终点） | 停住，被行星系捕获 | 换成本系天体层 |
 * | 本类（航点） | **继续跃迁**，只是换了目标与档位 | 换成本星系的天球，天体层保持不变（还在虚空里飞） |
 *
 * 混成一条会让组合根既去装天体层（那需要一个落点，而航点没有），
 * 又把"继续飞"误当成"到站了"。所以按后果分队列，与 `VoidExitRecord` 的分法同理。
 *
 * @param arrived 刚刚抵达的结构（团 / 星系）
 * @param nextTarget 接下来要锁定的子结构
 * @param nextTier 降到的档位
 * @param location 抵达后的所在层级（团内 / 星系内）
 * @param state 换目标那一刻的飞行状态（速度已按新档重标定）
 * @param reason 一行中文说明（进日志）
 */
data class WaypointRecord(
    val arrived: WarpTarget,
    val nextTarget: WarpTarget,
    val nextTier: ThrottleTier,
    val location: WarpLocation,
    val state: FlightState,
    val reason: String,
)
