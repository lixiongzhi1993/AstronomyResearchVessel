package com.spacetraveler.hud

/**
 * hud-4（物品清单）**行实体**的命名与归属（BUG-0307 H8 前半，纯函数，JVM 可测）。
 *
 * ## 为什么要拆行实体
 *
 * 真机上眼追落点"低了一格"（BUG-0307 第 2 次复现）：平台给的 `uv` 与我们用
 * `uv → 行` 的反推之间只差一点点，但这一点点足以命中相邻那一行。
 * 把每一格做成独立的小四边形并挂碰撞体 + 可交互组件之后，平台会直接给出
 * `SpatialTapValue.targetEntity` —— 那一行由**平台命中**决定，不再经过我们的反推。
 *
 * ## 名字是唯一契约
 *
 * 平台只说"命中哪个实体"，不告诉我们下标。所以实体名必须**自解释且可逆**：
 * 适配层按 [nameOf] 建实体，点击侧按 [parse] 还原 `(槽位, 行下标)`。
 * 名字里带槽位是为了将来四块屏都拆行时不会互相串号。
 *
 * ## 名字格式
 *
 * `hud4.row.<slot>.<index>`：`slot` 用 [HudPanelSlot] 的枚举名（不含点，可安全切分），
 * `index` 是行下标（0 起，填充顺序见 [HudInventoryLayout.cellRect]）。
 */
object HudRowEntities {

    /** 命名前缀（与实体名的其它部分用 `.` 分隔）。 */
    const val PREFIX: String = "hud4.row"

    /**
     * 第 [index] 格行实体的名字。
     *
     * @param slot 哪块屏（hud-4 目前在 `RIGHT_DOWN`，但接口不写死）
     * @param index 行下标（0 起）
     * @return `hud4.row.<slot>.<index>`
     */
    fun nameOf(slot: HudPanelSlot, index: Int): String = "$PREFIX.${slot.name}.$index"

    /**
     * 从实体名解析出行归属。
     *
     * @param entityName 平台给的实体名（`null` / 不是本类命名的实体都不算）
     * @return `槽位 to 行下标`；不是行实体时 `null`（调用方退回 uv 反推）
     */
    fun parse(entityName: String?): Pair<HudPanelSlot, Int>? {
        if (entityName == null) return null
        val parts = entityName.split('.')
        if (parts.size != 4 || parts[0] != "hud4" || parts[1] != "row") return null
        val slot = HudPanelSlot.entries.firstOrNull { it.name == parts[2] } ?: return null
        val index = parts[3].toIntOrNull() ?: return null
        if (index < 0 || index >= HudInventoryLayout.MAX_CELLS) return null
        return slot to index
    }

    /**
     * 从实体名直接取某块屏要用的行下标。
     *
     * @param entityName 平台给的实体名
     * @param slot 这次点击落在哪块屏（实体名里的槽位必须与它一致，否则不采信）
     * @return 行下标；不是这块屏的行实体时 `null`
     */
    fun rowOf(entityName: String?, slot: HudPanelSlot): Int? {
        val parsed = parse(entityName) ?: return null
        return if (parsed.first == slot) parsed.second else null
    }
}
