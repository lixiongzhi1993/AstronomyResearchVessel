package com.spacetraveler.navsphere

/**
 * 准星右侧的**锁定读数**：第一行简名、第二行剩余距离（2026-11-19）。
 *
 * ## 为什么只有两行、为什么不做成 HUD 面板
 *
 * 这组字属于"船头读数"：玩家盯着准星时顺带就能读到，不该要求他把视线移到面板上。
 * 所以它挂在导航球上（与准星同一个 `Δ` / 同一个半径缩放），而不是 HUD 面板组。
 *
 * ## 未锁定时不显示（需求原文）
 *
 * "未锁定目标时，不显示瞄准目标以及剩余距离……准星始终显示"。
 * 判定收在 [navTargetReadoutOf] 里：**只有** `stronglyLocked` 的标记才产出读数，
 * 没有锁定 ⇒ 返回 `null` ⇒ 适配层把整块字（含贴图）隐藏。准星自己的可见性不受影响。
 *
 * @property name 目标简名（不拼接父级结构，见调用方传入的 `shortNameOf`）
 * @property distanceText 剩余距离文本（与 HUD 同一套口径，见 `navigation.targetDistanceTextOf`）
 */
data class NavTargetReadout(
    val name: String,
    val distanceText: String,
)

/**
 * 从这一帧的目标标记里取"锁定读数"。
 *
 * ## 级别选择（名称显示层级算法落在这一层）
 *
 * 读数只回答"我现在锁的是谁"，所以只保留**目标自身那一级**的名字：
 *
 * | 目标 | 读数里显示的 | 不显示的 |
 * | --- | --- | --- |
 * | 行星 / 卫星 / 恒星 | 天体自己的名字（`地球` / `月球` / `太阳`） | 所在行星系、星系、星系团 |
 * | 行星系 | 行星系的名字（`LHS 283`） | 所在星系 / 星系团 |
 * | 星系 | 星系的名字 | 所在星系团 |
 * | 星系团 | 星系团的名字 | —— |
 *
 * 父级链在 HUD 的航迹读数里已经有了；这里再拼一遍会把"LHS 283"挤成一串读不完的路径，
 * 而且玩家转到别处时最需要的是"我锁的那一颗叫什么"，不是它属于谁。
 * 具体压缩规则由调用方传入的 [shortNameOf] 决定（虚拟长名 → 坐标段，见
 * `universe.shortTargetNameOf`），本层只负责"锁不锁、显示哪两行"。
 *
 * @param markers 本帧导航球要画的目标标记（同一时刻最多一个 `stronglyLocked`）
 * @param distanceTextOf 由调用方给出的距离文本（与 HUD 同源；`null` = 这一帧读不出距离）
 * @param shortNameOf 目标名 → 简名（虚拟长名的压缩在这里发生）
 * @return 有锁定且能读出距离时返回读数；否则 `null`（整块字都不画）
 */
fun navTargetReadoutOf(
    markers: List<NavTargetMarker>,
    distanceTextOf: (NavTargetMarker) -> String?,
    shortNameOf: (String) -> String,
): NavTargetReadout? {
    val locked = markers.firstOrNull { it.stronglyLocked } ?: return null
    val distance = distanceTextOf(locked)?.takeIf { it.isNotBlank() } ?: return null
    val name = shortNameOf(locked.name).trim().ifEmpty { locked.name.trim() }
    if (name.isEmpty()) return null
    return NavTargetReadout(name = name, distanceText = distance)
}
