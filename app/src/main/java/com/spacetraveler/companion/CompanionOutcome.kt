package com.spacetraveler.companion

/**
 * 一次**世界动作**的结果（召唤 / 收起 / 放花）。
 *
 * ## 为什么不用字符串
 *
 * 商城需要区分成功与失败来决定"是否回滚持有状态"，而 `CompanionSystem` 不该 import
 * 商城的 `StoreActionResult`（依赖方向：商城 → 宠物，不能反向）。所以宠物包只给
 * 「成没成 + 一句给人看的读数」，由商城自己翻译成界面文案。
 *
 * @property ok 动作是否已经生效（`false` = 世界没有变，调用方应回滚）
 * @property line 一行读数（日志 / 调试回执用；以 `bird：` / `nectar：` 开头）
 */
data class CompanionOutcome(
    val ok: Boolean,
    val line: String,
) {

    companion object {

        /** 成功。 */
        fun success(line: String): CompanionOutcome = CompanionOutcome(true, line)

        /** 失败（世界未变）。 */
        fun failure(line: String): CompanionOutcome = CompanionOutcome(false, line)
    }
}
