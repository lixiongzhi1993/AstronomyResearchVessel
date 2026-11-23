package com.spacetraveler.hud

import com.spacetraveler.readout.ReadoutTexts

/**
 * 四面板里**一块**面板的读数行（已格式化，可直接画 / 可直接打印）。
 *
 * ## 为什么与 [HudRow] 分开
 *
 * [HudRow] 是旧单面板 640×576 的排版单位（5 行 + 滑块 + 行星区）。四面板每块只有
 * 640×288、最多 [HudDeckLayout.MAX_LINE_COUNT] 行，而且**有的行可以注视锁定**
 * （本系行星）、有的行只是读数。把"能不能锁"直接挂在行上，
 * 命中判定就不必再按槽位写 `when` 分支（解耦规则：扩展点要显式，不要越长越多的 if）。
 *
 * @param label 左侧短标签（2–3 字）
 * @param value 主读数（最亮）
 * @param note 次读数（亮度低一档）；`null` = 这一行没有次读数
 * @param targetId 该行对应的可锁定目标 id；`null` = 纯展示行
 * @param locked 是否是当前锁定目标（画 `●` 并提亮）
 */
data class HudPanelLine(
    val label: String,
    val value: String,
    val note: String? = null,
    val targetId: String? = null,
    val locked: Boolean = false,
)

/**
 * 一块四面板槽位的内容快照（不可变、可比较）。
 *
 * 比较相等就表示"这块面板不必重画"——贴图注册是全链路最贵的操作（KB C30）。
 *
 * @param title 标题（`导航 · NAV`）
 * @param lines 读数行（最多 [HudDeckLayout.MAX_LINE_COUNT] 行；不足 4 行就少画几行）
 * @param isAlert `true` = 该面板转告警色（干扰 / 越界档）
 */
data class HudPanelContent(
    val title: String,
    val lines: List<HudPanelLine>,
    val isAlert: Boolean = false,
) {

    /**
     * 一行式读数（logcat / `hud status` 判读用）。
     *
     * 模拟器截图拿不到空间层（KB C20），"这块面板到底写了什么"必须有**不依赖截图**的证据。
     */
    fun readout(): String =
        buildString {
            append(title)
            lines.forEach { line ->
                append(" | ")
                if (line.locked) append("●")
                append(line.label)
                append("=")
                append(line.value)
                line.note?.let {
                    append("（")
                    append(it)
                    append("）")
                }
            }
        }
}

/**
 * 把一份**整组面板快照**拆成四块面板的内容。
 *
 * ## 分配原则（用户 2026-11-03：4 个面板由你规划，未用上的先占位）
 *
 * | 槽位 | 内容 | 为什么放这里 |
 * | --- | --- | --- |
 * | 左上 [HudPanelSlot.NAVIGATION] | 锁定目标 + 本系行星行（最多 3 条，可注视锁定） | 左上是"去哪"的问题，锁定动作用左手边的面板最顺手 |
 * | 左下 [HudPanelSlot.FLIGHT] | 档位 / 速度 + **航线进度** | 与油门同一侧；航线在执行时是在推油门，进度写在油门旁边才读得顺 |
 * | 右上 [HudPanelSlot.CELESTIAL] | 最近天体 + 干扰 / 逃逸锥 | 天体与干扰是同一件事的两面（被谁挡、能不能升档） |
 * | 右下 [HudPanelSlot.AUXILIARY] | 本系概况 + **跳过原因 / 提前结束原因** | 原来的"占位"行在 2026-11-23 换成真实内容（缺口 #16）：跳过与提前结束都是"船没按你想要的走"，属于辅助信息而不是飞行读数 |
 *
 * 五条基础读数**全部保留**，只是从一块面板搬到四块 —— 没有任何一条被丢弃。
 *
 * @param snapshot 由 `HudSnapshot.of(...)` 产出的整组快照
 * @param texts 界面语言文案（默认中文：日志与旧单测按中文判读）
 * @return 四个槽位 → 内容（四个键恒齐）
 */
fun hudDeckContents(
    snapshot: HudSnapshot,
    texts: ReadoutTexts = ReadoutTexts.Chinese,
): Map<HudPanelSlot, HudPanelContent> {
    val rows = snapshot.rows
    val target = rows.getOrNull(0)
    val tier = rows.getOrNull(1)
    val contact = rows.getOrNull(2)
    val interference = rows.getOrNull(3)
    val system = rows.getOrNull(4)
    val alert = snapshot.isAlert

    val navigation = buildList {
        target?.let { add(HudPanelLine(it.label, it.value, it.note)) }
        snapshot.planetRows.take(HudDeckLayout.MAX_LINE_COUNT - size).forEach { planet ->
            add(
                HudPanelLine(
                    label = planet.kindLabel,
                    value = planet.name,
                    note = planet.detailText,
                    targetId = planet.id,
                    locked = planet.locked,
                ),
            )
        }
        if (snapshot.planetRows.isEmpty()) {
            add(HudPanelLine(texts.hudDeckSystemLabel, texts.hudDeckNoSystemValue, texts.hudDeckNoSystemNote))
        }
    }

    val flight = buildList {
        tier?.let { add(HudPanelLine(it.label, it.value, it.note)) }
        // 航线进度（缺口 #16）：与油门同一侧。`route == null` 时不出这一行
        // （旧快照 / 单测没提供读数，凭空写"未运行"会是假话）
        snapshot.route?.let { route ->
            add(
                HudPanelLine(
                    texts.hudDeckRouteLabel,
                    route.progressValueText(texts),
                    route.progressNoteText(texts),
                ),
            )
        }
    }

    val celestial = buildList {
        contact?.let { add(HudPanelLine(it.label, it.value, it.note)) }
        interference?.let { add(HudPanelLine(it.label, it.value, it.note)) }
    }

    val auxiliary = buildList {
        system?.let { add(HudPanelLine(it.label, it.value, it.note)) }
        // 跳过 / 提前结束（缺口 #16）：这两条原先只进日志，玩家在舱内看不到
        snapshot.route?.let { route ->
            add(
                HudPanelLine(
                    texts.hudDeckSkipLabel,
                    route.skipValueText(texts),
                    route.skipNoteText(texts),
                ),
            )
            route.abortReason?.let { reason ->
                add(
                    HudPanelLine(
                        texts.hudDeckAbortLabel,
                        texts.routeSkipReason(reason),
                        texts.hudDeckAbortNote,
                    ),
                )
            }
        }
    }

    return mapOf(
        HudPanelSlot.NAVIGATION to
            HudPanelContent(
                texts.hudDeckNavigationTitle,
                navigation.take(HudDeckLayout.MAX_LINE_COUNT),
                isAlert = false,
            ),
        HudPanelSlot.FLIGHT to HudPanelContent(texts.hudDeckFlightTitle, flight, isAlert = false),
        HudPanelSlot.CELESTIAL to HudPanelContent(texts.hudDeckCelestialTitle, celestial, isAlert = alert),
        // 提前结束是失败分支，必须一眼看到；跳过本身是自动航线的正常分支，不染橙
        HudPanelSlot.AUXILIARY to HudPanelContent(
            texts.hudDeckAuxiliaryTitle,
            auxiliary,
            isAlert = snapshot.route?.isAlert() ?: false,
        ),
    )
}

/**
 * 某个槽位在落点 [point] 上命中的**可锁定目标 id**。
 *
 * @param content 该槽位当前内容（行与 id 的对应关系）
 * @param point 面板内的归一化落点
 * @return 目标 id；没落在行上 / 该行只是展示 → `null`
 */
fun hudDeckLockTargetAt(content: HudPanelContent, point: HudPanelPoint): String? {
    val index = HudDeckLayout.lineIndexAt(point) ?: return null
    return content.lines.getOrNull(index)?.targetId
}

/**
 * 某个槽位在落点 [point] 上的行号（日志判读用）。
 *
 * @param content 该槽位当前内容
 * @param point 面板内的归一化落点
 * @return 行号（0 起）；没落在任何行上 → `null`
 */
fun hudDeckLineLabelAt(content: HudPanelContent, point: HudPanelPoint): String? {
    val index = HudDeckLayout.lineIndexAt(point) ?: return null
    return content.lines.getOrNull(index)?.label
}
