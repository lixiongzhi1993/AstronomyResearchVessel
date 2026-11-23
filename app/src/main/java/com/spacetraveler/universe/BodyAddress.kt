package com.spacetraveler.universe

/**
 * 分层的**天体地址**（ADR-0003 §2.1.1 的最小版）：用 id 链条指名"宇宙里的哪一层"。
 *
 * ## 它和 `UniversalPosition` 是两件事，不要混
 *
 * | | 是什么 | 精度 | 用途 |
 * | --- | --- | --- | --- |
 * | `UniversalPosition` | 飞船**当前在哪**（连续点） | Double 光年 | 存档位置、返航方向、距离 |
 * | [BodyAddress] | 某个**结构**的编号（离散链） | 整数 / 字符串 id | 目标锁定、种子派生、存档读回、日志 |
 *
 * 飞船可以漂在星际空间里，那时它有一个 `UniversalPosition` 但**没有** `BodyAddress`
 * （不在任何星系 / 行星系旁）。反过来，地址不需要连续：跨到星系之间的虚空时
 * "归属哪个星系"由最近星系决定，交界处地址会跳变 —— 那是虚空，没有可序列化的状态。
 *
 * ## 为什么只保留三级 id（最小版）
 *
 * 完整的 `SectorKey`（扇区网格 + 最近星系）属于"完整版"，本版不追求
 * （见 [`docs/architecture/ADR-0003-space-scale-and-coordinates.md`] 与
 * [`docs/plans/2026-11-22-gap-closure-plan.md`] 的 A7 范围）。
 * 现在真正需要的是"能存、能读回、能判断同一层"，而现有层级链恰好就是这三格。
 *
 * @param clusterId 星系团 id；`null` = 不在任何团内
 * @param galaxyId 星系 id；`null` = 不在任何星系内
 * @param systemId 行星系 id；`null` = 不在任何行星系旁
 */
data class BodyAddress(
    val clusterId: String? = null,
    val galaxyId: String? = null,
    val systemId: String? = null,
) {

    /** 是否什么都没指（团外深空）。 */
    val isEmpty: Boolean
        get() = clusterId == null && galaxyId == null && systemId == null

    /** 最深一级的 id（存档 / 日志用）：行星系 → 星系 → 团 → `-`。 */
    val deepestId: String?
        get() = systemId ?: galaxyId ?: clusterId

    /** 一行读数：`团/星系/行星系` 三格，空格用 `-` 占位。 */
    fun describe(): String = "${clusterId ?: "-"} / ${galaxyId ?: "-"} / ${systemId ?: "-"}"
}
