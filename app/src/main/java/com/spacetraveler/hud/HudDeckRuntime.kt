package com.spacetraveler.hud

import java.util.EnumMap

/**
 * 四屏**各自**的开合运行时（纯逻辑，可 JVM 测）。
 *
 * ## 为什么不再是一个布尔 + 一个 [HudDeckPortal]
 *
 * 2026-12-03 之前四块面板同开同合：`hudPanelExpanded` 一个布尔、一个 `hudPortal`
 * 时间轴。用户要求"看向哪一个就单独展开那一个，移开视线后这块继续保持 5 秒再收起"，
 * 于是"展开态"和"开合进度"都必须是**每槽一份**的状态。
 *
 * ## 状态分两份，不要合并
 *
 * | 状态 | 含义 | 谁读 |
 * | --- | --- | --- |
 * | `expanded[slot]` | 目标态：这块该不该在场（命中、光标、按钮语义按它走） | 组合根 |
 * | [HudDeckPortal] | 画面进度：0.22 s 滑进去 / 0.26 s 滑出来 | `applyHudPlacement` |
 *
 * 分开之后，收起动画播到一半时点击语义已经变成"这块收起了"，不会出现
 * "面板正在消失却还能点它的按钮"。
 *
 * ## 5 秒回滞的计时口径
 *
 * 只在**展开态**的槽位上计时：最后一次"视线落在它上面"的时刻 + [leaveSeconds]。
 * 视线一直在上面就一直续期；视线移开满 5 秒才收起。收起后计时项删除，
 * 不会反复触发。
 *
 * 线程：只在帧循环里读写（与 [HudDeckPortal] 同一约定）。
 *
 * @param leaveSeconds 视线离开多久收起（秒）。用户 2026-12-03 明确是 5 秒。
 */
class HudDeckRuntime(
    private val leaveSeconds: Double = HUD_DECK_LEAVE_SECONDS,
) {

    /** 每槽位的开合时间轴。 */
    private val portals = EnumMap<HudPanelSlot, HudDeckPortal>(HudPanelSlot::class.java)

    /** 每槽位的**目标态**：`true` = 应该在场。 */
    private val expanded = EnumMap<HudPanelSlot, Boolean>(HudPanelSlot::class.java)

    /** 每槽位"最后一次被视线看着"的时刻（秒）；只在展开态存在。 */
    private val lastSeenSeconds = EnumMap<HudPanelSlot, Double>(HudPanelSlot::class.java)

    /**
     * 开合动画是否可用。
     *
     * `false`（露出窗口网格没建出来）= 展开 / 收起直接切终态：没有裁剪网格时
     * 播动画只会让面板被压扁，比不播更难看（既有降级口径）。
     */
    var animationsEnabled: Boolean = true

    init {
        HudPanelSlot.entries.forEach { slot ->
            portals[slot] = HudDeckPortal()
            // 冷启动 = 四屏都收起：用户要的是"看向哪一块才展开哪一块"
            portals.getValue(slot).snapHidden(0.0)
            expanded[slot] = false
        }
    }

    /** 取某槽位的开合时间轴（永远非空）。 */
    fun portalOf(slot: HudPanelSlot): HudDeckPortal = portals.getValue(slot)

    /** 某槽位是否处于展开态（目标态）。 */
    fun isExpanded(slot: HudPanelSlot): Boolean = expanded[slot] == true

    /** 是否有任何一屏处于展开态（中央球 / 预烘焙用）。 */
    fun anyExpanded(): Boolean = HudPanelSlot.entries.any { isExpanded(it) }

    /** 处于展开态的槽位（日志用）。 */
    fun expandedSlots(): List<HudPanelSlot> = HudPanelSlot.entries.filter { isExpanded(it) }

    /**
     * 某槽位本帧的露出比例（0..1）。
     *
     * @param slot 槽位
     * @param nowSeconds 单调时钟（秒）
     */
    fun revealOf(slot: HudPanelSlot, nowSeconds: Double): Float =
        portalOf(slot).revealFraction(nowSeconds)

    /**
     * 视线落在某槽位上：续期计时，必要时展开。
     *
     * @param slot 本帧视线落在的槽位；`null` = 没落在任何一屏
     * @param nowSeconds 单调时钟（秒）
     * @return 本次**新展开**的槽位；`null` = 没有状态变化
     */
    fun lookAt(slot: HudPanelSlot?, nowSeconds: Double): HudPanelSlot? {
        if (slot == null) return null
        lastSeenSeconds[slot] = nowSeconds
        if (isExpanded(slot)) return null
        expand(slot, nowSeconds)
        return slot
    }

    /**
     * 推进：把视线离开满 [leaveSeconds] 的槽位收起。
     *
     * @param nowSeconds 单调时钟（秒）
     * @return 本帧**新收起**的槽位（通常为空或一个）
     */
    fun advance(nowSeconds: Double): List<HudPanelSlot> {
        if (lastSeenSeconds.isEmpty()) return emptyList()
        var due: MutableList<HudPanelSlot>? = null
        for (slot in HudPanelSlot.entries) {
            if (!isExpanded(slot)) continue
            val seen = lastSeenSeconds[slot] ?: continue
            if (nowSeconds - seen >= leaveSeconds) {
                val list = due ?: mutableListOf<HudPanelSlot>().also { due = it }
                list.add(slot)
            }
        }
        val expired = due ?: return emptyList()
        expired.forEach { slot ->
            collapse(slot, nowSeconds)
            lastSeenSeconds.remove(slot)
        }
        return expired
    }

    /**
     * 立刻展开某槽位（不存在"已经是展开态"的重复触发问题）。
     *
     * @param slot 槽位
     * @param nowSeconds 单调时钟（秒）
     */
    fun expand(slot: HudPanelSlot, nowSeconds: Double) {
        if (!isExpanded(slot)) {
            expanded[slot] = true
            if (animationsEnabled) portalOf(slot).expand(nowSeconds) else portalOf(slot).snapShown(nowSeconds)
        }
        lastSeenSeconds[slot] = nowSeconds
    }

    /**
     * 立刻收起某槽位。
     *
     * @param slot 槽位
     * @param nowSeconds 单调时钟（秒）
     */
    fun collapse(slot: HudPanelSlot, nowSeconds: Double) {
        expanded[slot] = false
        lastSeenSeconds.remove(slot)
        if (animationsEnabled) portalOf(slot).collapse(nowSeconds) else portalOf(slot).snapHidden(nowSeconds)
    }

    /** 全部展开（`hud show` 用；不走"看着才展开"）。 */
    fun expandAll(nowSeconds: Double) {
        HudPanelSlot.entries.forEach { expand(it, nowSeconds) }
    }

    /** 全部收起（`hud hide` / 切场景用）。 */
    fun collapseAll(nowSeconds: Double) {
        HudPanelSlot.entries.forEach { collapse(it, nowSeconds) }
    }

    /** 全部直接切到展开终态（首帧 / 无动画降级）。 */
    fun snapAllShown(nowSeconds: Double) {
        HudPanelSlot.entries.forEach { slot ->
            expanded[slot] = true
            portals.getValue(slot).snapShown(nowSeconds)
            lastSeenSeconds[slot] = nowSeconds
        }
    }

    /** 全部直接切到收起终态（拆场景 / 整块隐藏）。 */
    fun snapAllHidden(nowSeconds: Double) {
        HudPanelSlot.entries.forEach { slot ->
            expanded[slot] = false
            portals.getValue(slot).snapHidden(nowSeconds)
        }
        lastSeenSeconds.clear()
    }

    /**
     * 某槽位已经多久没被视线看着（秒）；不在展开态时 `null`（日志判读用）。
     *
     * @param slot 槽位
     * @param nowSeconds 当前时刻
     */
    fun idleSecondsOf(slot: HudPanelSlot, nowSeconds: Double): Double? =
        if (isExpanded(slot)) lastSeenSeconds[slot]?.let { nowSeconds - it } else null
}

/** 视线离开一屏多久收起（秒）。用户 2026-12-03 原话：5 秒。 */
const val HUD_DECK_LEAVE_SECONDS = 5.0
