package com.spacetraveler.universe

/**
 * 开局所在的地方：**银河系内部**（太阳附近）。
 *
 * ## 为什么需要它（负责人 2026-11-02 拍板）
 *
 * 开局的窗外是**母星系天球贴图**（子项目渲染的赤道等距柱面），那张图只在银河系内成立
 * （见 `docs/design/sky-backdrop-and-approach.md` §1.2）。
 * 可是飞行会话原来的初始层级是"团外深空"—— 一边显示"身处银河系内"的星空，
 * 一边宣称自己不在任何星系里，第一次跃迁就会撞上这个矛盾：
 * "飞进某个星系"本该是**从外面进去**，而玩家其实一直在银河系里没动过。
 *
 * 所以开局层级改成"星系内"，与窗外那张贴图自洽：**我在银河系里，窗外就是银河系**。
 *
 * ## 为什么只是常量，不是 `WarpTarget`
 *
 * 银河系不在可跃迁目标表里：目标表由 OpenNGC（河外星系）与 Abell（星系团）构成，
 * 银河系是**我们所在的那一个**，把自己列成跃迁目标没有意义（距离恒为 0，倒计时算不出来）。
 * 参考 `WarpTargeting.priorityOf` 的第一条：`target.id == location.galaxyId` 的目标
 * 本来就会被排除。
 *
 * 因此这里只提供"层级里那个 id"与"它显示成什么名字"，
 * 由组合根在构造驾驶会话时写进 `WarpLocation(galaxyId = ...)`。
 * 这一层**不引入任何字段**到 `WarpLocation` / `WarpTarget`（决策 #1：不写母星系字段），
 * 母星系档是**状态**，不是数据属性。
 */
object HomeGalaxy {

    /**
     * 层级 id。与 `ProceduralUniverse` 的命名风格一致（`"<kind>:<name>"`），
     * 且**不会**与星表里的任何天体 id 撞车 —— 星表里的星系 id 都以 `cluster:` 开头。
     */
    const val ID = "galaxy:Milky Way"

    /**
     * 显示名。用英文与其它星系名（`Abell 1656 G1` 这类星表原名）保持一致，
     * 免得 HUD 上出现中英混排的一格。
     */
    const val NAME = "Milky Way"

    /**
     * id → 名字，只认 [ID]；其它 id 返回 `null`，让调用方继续走星表。
     *
     * 用途：驾驶台顶部那条四级链条（`navigation/locationChainOf`）在星表里查不到
     * 银河系，会把它显示成 `-` —— 而"我在哪个星系"这一格恰恰是开局唯一有值的格子，
     * 变成 `-` 等于告诉玩家"你不知道自己在哪"。
     *
     * @param id 层级里存的 id（可能来自星表，也可能是 [ID]）
     * @return 对应的显示名；不是银河系时返回 `null`
     */
    fun nameOf(id: String): String? = if (id == ID) NAME else null
}
