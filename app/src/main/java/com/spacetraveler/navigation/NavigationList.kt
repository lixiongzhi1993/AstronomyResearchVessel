package com.spacetraveler.navigation

import com.spacetraveler.hud.HudPlanetRow
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind

/**
 * 平板「导航」应用里的一行天体（已格式化，界面只负责画）。
 *
 * ## 为什么行数据要单独成型
 *
 * 同一个列表被三处消费：界面、日志（`navigation readout`）、JVM 单测。
 * 三处各写一份"名字 + 层级 + 距离"的拼法，排查"列表第 2 行锁到的却不是第 2 颗"
 * 时就会对不上。这里一次性把可比较的行做成数据类，`equals` 成立即"不必重组"。
 *
 * @param id 目标的稳定标识（锁定判据用它，**不要用下标**：换系统后下标会重排）
 * @param name 显示名（`G 型黄星` / 行星名）
 * @param kindLabel 层级标签（`恒星` / `行星`）
 * @param detailText 距离文本：结构目标给光年，星体给 `轨道 0.42 AU` / `观测 0.12 AU`
 * @param locked 是否是当前锁定的目标
 */
data class NavigationBodyRow(
    val id: String,
    val name: String,
    val kindLabel: String,
    val detailText: String,
    val locked: Boolean,
)

/**
 * 把"本系可锁定的星体表"摊成导航页的行。
 *
 * ## 顺序照抄输入，不重新排序
 *
 * 输入是 `FlightSession.systemBodyList()`（主星在前、行星按半长轴升序），
 * 而瞄准锁定用的是**同一份列表**。这里若按名字或角度重排，
 * 就会出现"列表第 2 行点下去锁到了第 3 颗"——最难查的一类界面错误。
 *
 * @param bodies 星体表（主星在前、行星在后）；空列表 = 不在任何行星系旁
 * @param lockedId 当前锁定目标的 id；`null` = 没有锁定
 * @return 与 [bodies] 等长、同序的行
 */
fun navigationBodyRows(
    bodies: List<WarpTarget>,
    lockedId: String?,
): List<NavigationBodyRow> =
    bodies.map { target ->
        NavigationBodyRow(
            id = target.id,
            name = target.name,
            kindLabel = target.kind.label,
            detailText = targetDistanceTextOf(target),
            locked = target.id == lockedId,
        )
    }

/**
 * 导航页顶部"当前锁定"那一格的一句话读数。
 *
 * @param target 当前锁定的目标；`null` = 没有锁定
 * @return 形如 `已锁定 G 型黄星 · 恒星` / `未锁定目标`
 */
fun navigationLockReadout(target: WarpTarget?): String =
    if (target == null) {
        "未锁定目标"
    } else {
        "已锁定 ${target.name} · ${target.kind.label}"
    }

/**
 * 面板第 6 区「本系行星」的行：只挑行星，锁定优先、其余按轨道由近到远。
 *
 * ## 为什么"锁定优先"而不是单纯按轨道排
 *
 * 玩家已经锁了第 5 颗行星，面板上却只列最近 3 颗的话，那一行会消失 ——
 * 面板不再能回答"我现在锁的是谁"，而这正是它第 ① 行在做的事。
 * 锁定那一颗永远占首行，其余按半长轴升序补满。
 *
 * ## 为什么不是"按名字"或"按角距"
 *
 * 角距每帧都在变，列表会自己乱跳（面板上的行不该在你注视它的时候换位置）；
 * 名字与物理顺序无关。半长轴是行星的**固有**属性，位置稳定且有意义。
 *
 * @param bodies 本系可锁定的星体（`FlightSession.systemBodyList()`，主星在前）
 * @param lockedId 当前锁定目标的 id；`null` = 没有锁定
 * @param limit 最多几条（面板只有 3 行的高度）
 * @return 0..[limit] 行；没有行星时为空
 */
fun hudPlanetRows(
    bodies: List<WarpTarget>,
    lockedId: String?,
    limit: Int = HUD_PLANET_ROW_LIMIT,
): List<HudPlanetRow> {
    if (limit <= 0) return emptyList()
    val planets = bodies.filter { it.kind == WarpTargetKind.PLANET }
    if (planets.isEmpty()) return emptyList()
    val ordered =
        planets.sortedWith(
            compareBy<WarpTarget> { if (it.id == lockedId) 0 else 1 }
                .thenBy { it.orbitalRadiusAu ?: Double.MAX_VALUE },
        )
    return ordered.take(limit).map { planet ->
        HudPlanetRow(
            id = planet.id,
            name = planet.name,
            detailText = targetDistanceTextOf(planet),
            locked = planet.id == lockedId,
        )
    }
}

/** 面板「本系行星」的最大行数；与 `HudPanelSpec.MAX_PLANET_ROWS` 同一个数。 */
private const val HUD_PLANET_ROW_LIMIT = 3
