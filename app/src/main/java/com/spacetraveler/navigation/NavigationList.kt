package com.spacetraveler.navigation

import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.readout.TargetDistance
import com.spacetraveler.readout.targetDistanceOf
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
 * @param name 显示名（`G 型黄星` / 行星名）；按界面语言映射专名（见 `ReadoutTexts.displayName`）
 * @param kind 层级（`恒星` / `行星`）；措辞由 `ReadoutTexts.kindLabel` 渲染
 * @param distance 距离读数（结构目标给光年，星体给 `轨道 0.42 AU` / `观测 0.12 AU`）
 * @param locked 是否是当前锁定的目标
 *
 * 2026-11-23（P3-C8b）：`kindLabel` / `detailText` 从拼好的中文串改成枚举 + 结构化距离，
 * 否则切到 English 后这一列仍是中文。
 */
data class NavigationBodyRow(
    val id: String,
    val name: String,
    val kind: WarpTargetKind,
    val distance: TargetDistance,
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
 * @param texts 界面语言文案（专名的英文映射走它；默认中文 = 数据名原样）
 * @return 与 [bodies] 等长、同序的行
 */
fun navigationBodyRows(
    bodies: List<WarpTarget>,
    lockedId: String?,
    texts: ReadoutTexts = ReadoutTexts.Chinese,
): List<NavigationBodyRow> =
    bodies.map { target ->
        NavigationBodyRow(
            id = target.id,
            name = texts.displayName(target.name),
            kind = target.kind,
            distance = targetDistanceOf(target),
            locked = target.id == lockedId,
        )
    }

/**
 * 导航页顶部"当前锁定 / 停靠"那一格的一句话读数。
 *
 * ## 为什么停靠要单独一档
 *
 * 抵达团 / 星系之后锁定会被清空（落在结构自身上也是"抵达"），只认 [locked] 的话
 * 这一格会写"未锁定目标" —— 玩家明明停在结构旁。所以停靠中的结构是第二来源，
 * 且必须带**星表距离**（渲染距离是"盘半径 ÷ tan 30°"的 5 m 级数字，写出来是假数）。
 *
 * @param locked 当前锁定的目标（优先）
 * @param docked 停靠中的结构（团 / 星系）；`null` = 没有停靠结构
 * @param texts 界面语言文案包（默认中文；日志与旧单测按中文判读）
 * @return 形如 `已锁定 G 型黄星 · 恒星` / `已停靠 星系群 PGC 41220 · 观测 1.6 亿 ly` / `未锁定目标`
 */
fun navigationLockReadout(
    locked: WarpTarget?,
    docked: WarpTarget? = null,
    texts: ReadoutTexts = ReadoutTexts.Chinese,
): String =
    when {
        locked != null -> texts.navigationLocked(locked.name, locked.kind)
        docked != null -> texts.navigationDocked(docked.name, targetDistanceOf(docked))
        else -> texts.navigationNoLock
    }

/**
 * 面板第 6 区「本系行星」的一行（面板第 6 区，设计稿 §5.2）。
 *
 * 与基础读数行（`hud.HudRow`）刻意分开：这一区的行**可以被注视锁定**，
 * 所以必须带上稳定的目标 id；而基础读数行是纯展示，不该混进可点判据里。
 *
 * ## 为什么类型住在 `navigation` 而不是 `hud`
 *
 * 行是**本包算出来的**（[hudPlanetRows]），HUD 只是消费者。放在 `hud` 会让
 * `navigation → hud` 反向依赖，形成 `hud ↔ navigation` 环；放在这里之后
 * 依赖只有一个方向：`hud → navigation`。
 *
 * @param id 目标的稳定标识（注视锁定用它；不要用下标 —— 换系统后下标会重排）
 * @param name 显示名（`岩石行星 I`）；按界面语言映射专名（`水星` → `Mercury`）
 * @param detailText 已格式化的轨道文本（`轨道 0.42 AU`）
 * @param locked 是否是当前锁定目标（画 `●` 并提高亮度）
 * @param kindLabel 这一行左边写什么（`行星` / `矮行星`）。由目标类型给出：
 *   谷神星 / 冥王星写成"行星"是玩家能当场核对出来的错误
 */
data class HudPlanetRow(
    val id: String,
    val name: String,
    val detailText: String,
    val locked: Boolean,
    val kindLabel: String = "行星",
)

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
 * @param texts 界面语言文案（默认中文：日志与旧单测按中文判读）
 * @return 0..[limit] 行；没有行星时为空
 */
fun hudPlanetRows(
    bodies: List<WarpTarget>,
    lockedId: String?,
    limit: Int = HUD_PLANET_ROW_LIMIT,
    texts: ReadoutTexts = ReadoutTexts.Chinese,
): List<HudPlanetRow> {
    if (limit <= 0) return emptyList()
    // `isPlanetLike` 而不是 `== PLANET`：矮行星也属于"本系行星"这一行（HUD 标题是宽泛义）
    val planets = bodies.filter { it.kind.isPlanetLike }
    if (planets.isEmpty()) return emptyList()
    val ordered =
        planets.sortedWith(
            compareBy<WarpTarget> { if (it.id == lockedId) 0 else 1 }
                .thenBy { it.orbitalRadiusAu ?: Double.MAX_VALUE },
        )
    return ordered.take(limit).map { planet ->
        HudPlanetRow(
            id = planet.id,
            name = texts.displayName(planet.name),
            detailText = texts.targetDistance(targetDistanceOf(planet)),
            locked = planet.id == lockedId,
            // 类型文案走文案包：矮行星这一档存在就是为了"别把它写成行星"
            kindLabel = texts.kindLabel(planet.kind),
        )
    }
}

/** 面板「本系行星」的最大行数；与 `HudPanelSpec.MAX_PLANET_ROWS` 同一个数。 */
private const val HUD_PLANET_ROW_LIMIT = 3

