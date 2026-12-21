package com.spacetraveler.interaction

/**
 * 抓握区可视化层的**点亮 / 淡出计时**（纯逻辑，可 JVM 单测）。
 *
 * ## 规则（用户 2026-12-09 原话拆成三条可判定行为）
 *
 * 1. **被判定抓握时点亮**：某部位从"未点亮"变成"本帧被判中"的那一帧开始计时。
 * 2. **点亮 [visibleSeconds] 后自动消失**：计时**不因持续抓握而重置** ——
 *    用户原话「持续抓握到时间后则颜色显示区域变透明消失」。所以一直抓着也会到点熄灭。
 * 3. **松手（取消）提前消失**：不再被判中的那一帧起，在 [fadeSeconds] 内线性淡到 0。
 *
 * 三条合起来只需要一份"剩余点亮秒数"表：激活边沿把剩余写成 `visibleSeconds`，
 * 之后每帧递减，剩余落到 0 就移除。抓握中不重置 ⇒ 规则 2；不激活就递减 ⇒ 规则 3。
 *
 * ## 为什么"边沿"而不是"每帧重置"
 *
 * 每帧重置会让"抓着不放"永远亮着，规则 2 就不成立；而只在边沿点亮，
 * 恰好同时满足"持续抓握到时间后消失"与"松手立刻消失"。
 *
 * ## 线程
 *
 * 只在帧循环里调（主线程）。不持锁、不做 IO。
 */
class GrabVolumeLifetime(
    private val visibleSeconds: Float = DEBUG_VISIBLE_SECONDS,
    private val fadeSeconds: Float = DEFAULT_FADE_SECONDS,
) {

    /** 部位 id → 剩余点亮秒数（`<= 0` 的条目每帧移除，表长 ≤ 部位总数）。 */
    private val remainingSeconds = HashMap<String, Float>()

    /** 上一帧被判中的部位（用来判"激活边沿"，只在 [update] 里写）。 */
    private var previousActive: Set<String> = emptySet()

    /**
     * 推进一帧。
     *
     * @param activePartIds 本帧**被判定抓握**的部位 id（命中或正在抓住）；空集 = 都没抓住
     * @param deltaSeconds 本帧秒数；`0`（截图 / 暂停帧）只判边沿、不递减
     * @return 仍在显示的部位 → 不透明度（`0..1`）；不在表里的部位本帧不画
     */
    fun update(activePartIds: Set<String>, deltaSeconds: Float): Map<String, Float> {
        // 规则 1：只有"这一帧新激活"才重新计满；持续激活不重置（规则 2）
        for (partId in activePartIds) {
            if (partId !in previousActive) remainingSeconds[partId] = visibleSeconds
        }
        val decaySeconds = if (deltaSeconds.isFinite() && deltaSeconds > 0f) deltaSeconds else 0f
        if (decaySeconds > 0f) {
            val iterator = remainingSeconds.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                // 规则 3：这一帧不再被判中 ⇒ 立刻进入淡出段（把剩余时长压到 fadeSeconds）。
                // 只在"掉出激活集合"后钳一次：已经更小的剩余时间不会被 `min` 拉回去。
                if (entry.key !in activePartIds) {
                    entry.setValue(entry.value.coerceAtMost(fadeSeconds))
                }
                val next = entry.value - decaySeconds
                if (next <= 0f) {
                    iterator.remove()
                } else {
                    entry.setValue(next)
                }
            }
        }
        previousActive = if (activePartIds.isEmpty()) emptySet() else HashSet(activePartIds)
        val opacities = LinkedHashMap<String, Float>(remainingSeconds.size)
        for ((partId, remaining) in remainingSeconds) {
            opacities[partId] = if (fadeSeconds <= 0f) 1f else (remaining / fadeSeconds).coerceIn(0f, 1f)
        }
        return opacities
    }

    /** 关掉可视化 / 场景重建时清空：下一次抓握重新从边沿点亮。 */
    fun reset() {
        remainingSeconds.clear()
        previousActive = emptySet()
    }

    companion object {

        /**
         * 测试期的点亮时长（秒）：用户 2026-12-09 原话「20秒(这是测试值，正式参数为1秒)」。
         *
         * 20 s 足够在真机上"抓一次 → 摘下头显 → 回头看半透明块还在"，正式手感要的是 1 s。
         */
        const val DEBUG_VISIBLE_SECONDS: Float = 20f

        /** 正式期的点亮时长（秒）：用户指定的正式值。 */
        const val PRODUCTION_VISIBLE_SECONDS: Float = 1f

        /**
         * 松开后的淡出时长（秒）：0.15 s ≈ 9 帧。
         *
         * 不用"立刻消失"：一帧内从 70% 不透明跳到 0 会被读成"闪了一下"，
         * 0.15 s 既看不出过程又不会觉得物体在动。
         */
        const val DEFAULT_FADE_SECONDS: Float = 0.15f

        /**
         * 当前默认点亮时长（秒）：测试期取 [DEBUG_VISIBLE_SECONDS]。
         *
         * 切正式值只改这一个引用，不要在调用点各写一个数。
         */
        private const val DEFAULT_VISIBLE_SECONDS: Float = DEBUG_VISIBLE_SECONDS
    }
}
