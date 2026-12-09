package com.spacetraveler.musicbox.orbit

import com.spacetraveler.math.Vec3

/**
 * 唱片机的轨道几何常量与"放哪一轨"的求解。
 *
 * ## 数字从哪来
 *
 * 全部来自负责人 2026-12-08 的需求原话：
 * - 「轨道与轨道之间的半径差值固定为11cm」→ [RADIUS_STEP_M]
 * - 「最多放置12条轨道」→ [SLOT_COUNT]
 * - 「中间的音乐模型尺寸缩小到直径20cm球形空间内」→ 核心半径 0.10 m，最内轨与核心相切 ⇒ [BASE_RADIUS_M] = 0.20
 * - 「音乐模型外围有一个逻辑上的边界球范围」→ [BOUNDARY_RADIUS_M] = 最外轨 + 一个步长 = 1.52
 *
 * ## 为什么第 0 轨贴着核心球而不管穿不穿插
 *
 * 负责人明确"直接在轨道上放大即可，不做碰撞"。第 0 轨的圆心距 0.20 m = 核心半径 0.10 +
 * 唱片半径 0.10，两颗球正好外切；核心本身 90% 是空气（钢琴 / 琵琶的包围球），
 * 视觉上"贴边但不撞"。真做碰撞反而要为了几毫米把最内轨推出去，得不偿失。
 */
object OrbitSlots {

    /** 核心（乐器）包围球半径（米）：直径 20 cm。 */
    const val CORE_RADIUS_M: Float = 0.10f

    /** 最内轨半径（米）= 核心半径 + 唱片半径。 */
    const val BASE_RADIUS_M: Float = 0.20f

    /** 相邻轨道半径差（米）：需求"11cm"。 */
    const val RADIUS_STEP_M: Float = 0.11f

    /** 轨道条数上限（需求"最多12条"）。 */
    const val SLOT_COUNT: Int = 12

    /** 最外轨半径（米）= 0.20 + 11 × 0.11 = 1.41。 */
    const val OUTER_RADIUS_M: Float = BASE_RADIUS_M + RADIUS_STEP_M * (SLOT_COUNT - 1)

    /**
     * 逻辑边界球半径（米）= 1.41 + 0.11 = 1.52。
     *
     * 松手点超出这个半径视为"放到唱片机外面"（不收）。
     */
    const val BOUNDARY_RADIUS_M: Float = OUTER_RADIUS_M + RADIUS_STEP_M

    /** 第 [slot] 轨的半径（米）；`slot` 会被夹到 `0..11`。 */
    fun radiusOf(slot: Int): Float = BASE_RADIUS_M + RADIUS_STEP_M * slot.coerceIn(0, SLOT_COUNT - 1)

    /** 半径 → 最近的槽位（四舍五入，夹到 `0..11`）。 */
    fun nearestSlot(radiusM: Float): Int {
        val raw = (radiusM - BASE_RADIUS_M) / RADIUS_STEP_M
        return Math.round(raw).coerceIn(0, SLOT_COUNT - 1)
    }

    /**
     * 选一个空槽：从最近槽位开始向两侧找。
     *
     * "向两侧"而不是"永远向外交替"是为了让玩家放下的位置尽量不变 —— 相邻两轨差 11 cm，
     * 玩家松手在 0.30 m 处、若 0/1 都被占则分别落到 2（0.42）或最近空槽，择优取更近的那个。
     *
     * @param radiusM 松手点到核心的距离（米）
     * @param occupied 已占用的槽位
     * @return 选中的槽位；全满返回 `null`
     */
    fun pickSlot(radiusM: Float, occupied: Set<Int>): Int? {
        if (occupied.size >= SLOT_COUNT) return null
        val preferred = nearestSlot(radiusM)
        if (preferred !in occupied) return preferred
        for (distance in 1 until SLOT_COUNT) {
            val outer = preferred + distance
            if (outer < SLOT_COUNT && outer !in occupied) return outer
            val inner = preferred - distance
            if (inner >= 0 && inner !in occupied) return inner
        }
        return null
    }

    /** 松手点是否落在边界球内。 */
    fun isInsideBoundary(relativeToCenter: Vec3): Boolean =
        relativeToCenter.length() <= BOUNDARY_RADIUS_M

    /** 松手点是否离核心太近（在核心球内部，无法判断意图）。 */
    fun isInsideCore(relativeToCenter: Vec3): Boolean =
        relativeToCenter.length() < CORE_RADIUS_M * 0.5f
}
