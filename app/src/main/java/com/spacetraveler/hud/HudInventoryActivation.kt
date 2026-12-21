package com.spacetraveler.hud

/**
 * hud-4 物品行的一次**激活来源**。
 *
 * 两条来源走同一个入口（`PortholeEditorHost.activateHudInventoryRow`），
 * 但语义不同：**只有点击能改变状态**（放出 / 收起 / 进布置模式）。
 * 停留（悬停）不改变任何状态 —— 用户 2026-12-05 明确要求
 * 「光点靠近就触发点击效果不对，必须点击后才触发收起 / 放置」。
 */
enum class HudRowActivationSource {
    /**
     * 指着同一行满 0.6 s 的"停留"（`HudLockDwell`）。
     *
     * **恒不改变状态**（[HudInventoryRowPolicy] 一律返回 [HudRowAction.IGNORE]）。
     * 保留这个来源是为了让日志 / 测试能写出"停留被忽略"这件事，
     * 也为了将来若要给停留安排**幂等**动作时有明确落点。
     */
    HOVER,

    /** 扣扳机点在行上（或落在 0.5 s 宽容窗内的那一行）。 */
    CLICK,
}

/**
 * 一次物品行激活应当落到什么动作。
 *
 * 纯值类型：判定在 [HudInventoryRowPolicy]，执行在组合根，两者分开才能单测。
 */
enum class HudRowAction {
    /** 直接切换该物品的放出 / 收起（`toggleHudInventoryItem`，与 `hud item <id>` 同一条路）。 */
    SWITCH,

    /** 进入布置模式：前方出现虚影，再扣一次扳机才真正放下。 */
    BEGIN_PLACEMENT,

    /** 什么都不做（布置模式中的停留属于这一类）。 */
    IGNORE,
}

/**
 * hud-4 物品行的激活规则（纯函数，JVM 可测）。
 *
 * ## 为什么"停留"什么都不做（2026-12-05 修正）
 *
 * 旧规则（2026-12-04，BUG-0267）允许"停留落在**已放出**的行上 ⇒ 收起"。用户
 * 2026-12-05 对照实际观感修正了这条：**光点靠近（悬停）就改变状态**本身就不对，
 * 设计口径是"点击后才触发收起 / 放置"。两条理由：
 *
 * 1. 面板本身在动（注视展开 0.26 s 动画、整组自动朝向），固定射线会在 0.6 s 内
 *    "走过"好几行 —— 停留不是玩家能精确表达的意图；
 * 2. 同一行既可能被悬停改变、也可能被点击改变时，玩家永远说不清"我刚才到底做了什么"，
 *    而二值开关被翻两次就回到原状态（BUG-0267 的形态）。
 *
 * 所以规则收成一句：**只有当帧的一次扳机点击能改变状态，停留不改变任何状态。**
 * 悬停仍然有视觉反馈（`ImmersiveHudHover` / 面板行高亮）与"点击宽容窗"
 * （`hudInventoryHoverLatch`），但都不写业务状态。
 *
 * 为什么"点击未放出且可布置"要进布置模式而不是直接放出：用户 2026-12-03 的原话是
 * 「点击某按钮 → 虚影 → 扣扳机放置」，落点必须由玩家先看到。
 */
object HudInventoryRowPolicy {

    /**
     * 决定一次激活的动作。
     *
     * @param source 激活来源（停留 / 点击）
     * @param deployed 该物品当前是否放出（`hudDeployedItems` 是真值来源）
     * @param inPlacement 布置模式是否正在等确认
     * @param placeableByPointer 该物品是否支持"虚影 + 任意落点"
     * @return 该执行的动作
     */
    fun decide(
        source: HudRowActivationSource,
        deployed: Boolean,
        inPlacement: Boolean,
        placeableByPointer: Boolean,
    ): HudRowAction =
        when {
            // 布置中：行激活一律不理。确认放置由"扣扳机 → confirmHudPlacement"那条分支负责，
            // 停留 / 再点一行只会把虚影莫名其妙地取消 / 重建。
            inPlacement -> HudRowAction.IGNORE
            // 停留（悬停）不改变任何状态 —— 2026-12-05 用户修正：
            // 只有点击能触发收起 / 放置。悬停只做高亮与点击宽容窗的记录。
            source == HudRowActivationSource.HOVER -> HudRowAction.IGNORE
            // 点击：未放出且可布置 ⇒ 进布置模式；其余（已放出 / 不支持布置）⇒ 直接切换
            !deployed && placeableByPointer -> HudRowAction.BEGIN_PLACEMENT
            else -> HudRowAction.SWITCH
        }
}

/**
 * hud-4 物品行的**免疫窗**：同一行在 [DEFAULT_REARM_SECONDS] 内只接受一次激活。
 *
 * ## 它挡的是哪一种重复
 *
 * 一次玩家动作可能在同几帧里产生两次激活：
 *
 * | 重复形态 | 时序 |
 * | --- | --- |
 * | 停留与点击叠在一起 | 停留恰好在扣扳机那一帧到 0.6 s ⇒ 同一帧两次激活 |
 * | 双击 / 扳机抖动 | 两次 `triggerClicked` 相隔 1–3 帧 |
 * | 指针抖动出行的瞬间又回来 | 停留计时被清零重计，0.6 s 后再触发一次 |
 *
 * 对**二值开关**来说，两次激活 = 转回来。收起之后再激活一次就变成
 * `!deployed && placeableByPointer` ⇒ 进布置模式 ⇒ 前方挂一个虚影。
 * 免疫窗把"一次动作一次切换"钉死，`0.40 s` 大于同一次动作的抖动窗口、
 * 小于"玩家看清结果后主动再点一次"的反应时间。
 *
 * 线程：只在帧循环里调（与 `HudLockDwell` 同一约定）。
 *
 * @param rearmSeconds 免疫窗长度（秒）
 */
class HudRowRearmGuard(private val rearmSeconds: Double = DEFAULT_REARM_SECONDS) {

    /** 上一次被接受的物品 id；`null` = 还没接受过任何一次。 */
    private var lastItemId: String? = null

    /** [lastItemId] 被接受的时刻（单调秒）。 */
    private var lastAcceptedSeconds: Double = 0.0

    /**
     * 这次激活能不能放行。
     *
     * 放行时记下 `(itemId, nowSeconds)`；被拒时不改记录，所以连续抖动不会把窗口越推越长。
     *
     * @param itemId 物品键（`HudInventoryItem.id`）
     * @param nowSeconds 单调时钟（秒）
     * @return `true` = 可以执行；`false` = 刚切换过，忽略
     */
    fun accept(itemId: String, nowSeconds: Double): Boolean {
        if (lastItemId == itemId && nowSeconds - lastAcceptedSeconds < rearmSeconds) return false
        lastItemId = itemId
        lastAcceptedSeconds = nowSeconds
        return true
    }

    /** 清空记录（换场景 / 收起 HUD 时调；否则旧时间戳会跨状态生效）。 */
    fun reset() {
        lastItemId = null
        lastAcceptedSeconds = 0.0
    }

    companion object {
        /**
         * 免疫窗长度（秒）。
         *
         * 0.40：大于"同一动作的两帧抖动"（实测双击间隔 1–3 帧 = 17–50 ms）
         * 与停留的到达抖动，又明显小于玩家"看清结果 → 再点一次"的反应时间（约 0.6–0.8 s）。
         * 改小会让双击漏进来，改大会让玩家觉得"点了没反应"。
         */
        const val DEFAULT_REARM_SECONDS: Double = 0.40
    }
}
