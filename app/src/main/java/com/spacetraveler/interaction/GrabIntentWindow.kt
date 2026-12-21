package com.spacetraveler.interaction

import kotlin.math.exp

/**
 * **意图窗口**：把"最近几百毫秒里手一直更想抓哪一件"累积成一个稳定的赢家。
 *
 * ## 为什么单靠"当帧最近"不够（第一性原理）
 *
 * 起抓是**一次性事件**（握拳合拢那一刻），而手部追踪在合拢瞬间有 1–3 cm 的抖动：
 * 当帧最近的那件可能只是噪声的产物。玩家自己的判据是"我刚才一直伸向哪一件"——
 * 那是**一段时间上的意图**，不是一帧的瞬时极值。
 *
 * 所以起抓时用累积分而不是瞬时距离：抖动在两个候选之间来回跳时，累积分会稳定在
 * 玩家真正靠近的那一件上，不会每帧翻脸。
 *
 * ## 与 IntenSelect 的区别（只借一半）
 *
 * IntenSelect 对**所有帧**无条件累积，原文自评"静态场景里过于粘手"（de Haan et al. 2005 §5）。
 * 这里只借"累积 + 指数衰减"，并加三条约束，把粘性关进笼子：
 *
 * 1. **只在起抓时当判据**（持有期间根本不比较，见 [GrabArbiter] 的连续性优先）；
 * 2. 仲裁器只在**几乎并列**时才采纳它（[GrabArbiter.INTENT_TOLERANCE_M] = 8 mm），
 *    明显更近的那件仍然直接赢 —— 意图永远不会翻越一个明确的更近者；
 * 3. 衰减时间常数 [DECAY_TIME_CONSTANT_SECONDS] = 0.12 s，约 0.3 s 后旧倾向基本清零，
 *    玩家改主意时不会被"粘"在上一件上。
 *
 * ## 有界性
 *
 * 只保留得分 > [MIN_SCORE] 的部位，且最多 [MAX_TRACKED_PARTS] 条 —— 手在舱里乱晃一整天
 * 也不会把表撑大。代价是每帧 O(候选数)，与候选数量同阶（≤ 6）。
 *
 * ## 线程
 *
 * 帧循环单线程持有（组合根）；纯数学，无 SDK，可在 JVM 里按任意帧序列重放。
 */
class GrabIntentWindow(
    private val timeConstantSeconds: Float = DECAY_TIME_CONSTANT_SECONDS,
) {

    /**
     * 部位 id → 衰减后的累积得分（无单位，量级 0–1）。
     *
     * 用 `HashMap` 而不是数组：部位 id 是字符串且只增不减地出现（10 余件），
     * 若按 [GrabCatalog.all] 下标映射，加一件物品就要同步改索引。
     */
    private val scores = HashMap<String, Float>(INITIAL_CAPACITY)

    /** 最近一次观测后的赢家（`null` = 没有任何候选够得到）。 */
    private var winnerPartId: String? = null

    /**
     * 观测一帧。
     *
     * @param offers 本帧候选；只有 `insideReach` 且间隙有限的项参与累积
     * @param deltaSeconds 距上一帧的秒数；`<= 0`（首帧 / 暂停）只衰减不累积 ——
     *   用 `deltaSeconds` 而不是固定步长，是为了让累积量随帧率一致（60 Hz 与 72 Hz 同手感）
     */
    fun observe(offers: List<GrabOffer>, deltaSeconds: Float) {
        val dt = deltaSeconds.coerceIn(0f, MAX_STEP_SECONDS)
        decayAll(dt)
        for (offer in offers) {
            if (!offer.insideReach) continue
            val gap = offer.gapM
            if (gap.isNaN()) continue
            val rate = contributionOf(gap) * (dt / timeConstantSeconds)
            scores[offer.partId] = (scores[offer.partId] ?: 0f) + rate
        }
        pruneIfNeeded()
        winnerPartId = argmax()
    }

    /**
     * 当前意图赢家（只读）。
     *
     * @return 部位 id；没有候选 / 得分全部归零时为 `null`
     */
    fun winner(): String? = winnerPartId

    /**
     * 某个部位的当前得分（调试读数与单测用）。
     *
     * @param partId 部位 id
     * @return 累积得分；没观测到过时为 `0`
     */
    fun scoreOf(partId: String): Float = scores[partId] ?: 0f

    /** 清空累积（切场景 / 手源切换 / 调试清零）：旧倾向不能跨场景复活。 */
    fun reset() {
        scores.clear()
        winnerPartId = null
    }

    /** 让所有得分按 `exp(-dt/τ)` 衰减；衰减到 [MIN_SCORE] 以下的直接删掉（保持有界）。 */
    private fun decayAll(dt: Float) {
        if (scores.isEmpty()) return
        val factor = if (dt <= 0f) 1f else exp(-dt / timeConstantSeconds)
        val iterator = scores.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val decayed = entry.value * factor
            if (decayed < MIN_SCORE) {
                iterator.remove()
            } else {
                entry.setValue(decayed)
            }
        }
    }

    /** 条目超过上限时丢掉最弱的一半（不会被逐帧触发：上限远大于候选数）。 */
    private fun pruneIfNeeded() {
        if (scores.size <= MAX_TRACKED_PARTS) return
        val keep =
            scores.entries
                .sortedByDescending { it.value }
                .take(MAX_TRACKED_PARTS / 2)
                .associate { it.key to it.value }
        scores.clear()
        scores.putAll(keep)
    }

    /** 取最大得分；并列时按 [GrabCatalog] 清单顺序，保证逐帧确定性（不让平局随哈希序翻转）。 */
    private fun argmax(): String? {
        var bestId: String? = null
        var bestScore = MIN_SCORE
        var bestIndex = Int.MAX_VALUE
        for ((partId, score) in scores) {
            val index = catalogIndex(partId)
            val better =
                score > bestScore + SCORE_TIE_EPSILON ||
                    (score > bestScore - SCORE_TIE_EPSILON && index < bestIndex)
            if (bestId == null || better) {
                bestId = partId
                bestScore = score
                bestIndex = index
            }
        }
        return bestId
    }

    private companion object {

        /**
         * 衰减时间常数（秒）：0.12 s。
         *
         * 取 0.12 而不是 IntenSelect 那种数百毫秒级：我们只需要抹平"合拢瞬间的 2–3 帧抖动"，
         * 不需要替玩家"猜他想指哪"。0.3 s 后旧倾向 < 10%，改主意时不会粘住。
         */
        const val DECAY_TIME_CONSTANT_SECONDS: Float = 0.12f

        /**
         * 单帧最大步长（秒）：0.25 s。
         *
         * 重帧（建窗 / 装望远镜可达 1 s）时若按真实步长累积，一帧就能把某一件推到极高，
         * 等于"重帧时意图由那一帧单独决定"。截到 0.25 s 相当于"慢帧只算一次正常累积"。
         */
        const val MAX_STEP_SECONDS: Float = 0.25f

        /**
         * 计分参考间隙（米）：0.02 m。
         *
         * `贡献 = 1 / (1 + gap/0.02)`：贴住（gap≈0）记 1.0、差 2 cm 记 0.5、差 6 cm 记 0.25。
         * 用倒数而不是线性截断，是因为"已经贴在壳上"与"差 1 cm"对意图的区分度远大于
         * "差 4 cm"与"差 5 cm"之间的差别。
         */
        const val REFERENCE_GAP_M: Float = 0.02f

        /** 得分低于它就从表里删（避免长尾条目无限堆积）。 */
        const val MIN_SCORE: Float = 0.01f

        /** 得分并列判据（无单位）：1e-4 远小于一帧的累积量（约 0.1–1）。 */
        const val SCORE_TIE_EPSILON: Float = 1e-4f

        /** 表容量上限（部位数 10 余件的两倍余量）。 */
        const val MAX_TRACKED_PARTS: Int = 24

        /** 初始容量：候选数上限 6 的两倍余量，避免开局扩容。 */
        const val INITIAL_CAPACITY: Int = 16

        /** 部位在 [GrabCatalog] 里的序号；未知 id 排最后（与 [GrabArbiter] 同一口径）。 */
        fun catalogIndex(partId: String): Int {
            val index = GrabCatalog.all.indexOfFirst { it.id == partId }
            return if (index < 0) Int.MAX_VALUE else index
        }

        /** 间隙 → 本帧贡献率（`0..1`，单调递减）。 */
        fun contributionOf(gapM: Float): Float = 1f / (1f + gapM.coerceAtLeast(0f) / REFERENCE_GAP_M)
    }
}
