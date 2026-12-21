package com.spacetraveler.autopilot

import android.content.Context
import android.util.Log

/**
 * **航线草稿的持久化**：把玩家在导航页拼出来的航线写进 `SharedPreferences`（缺口 #4）。
 *
 * ## 为什么它住在 `autopilot` 而不是 `platform`（R7，2026-12-05）
 *
 * 存档的编解码就是领域知识（[RouteDraft.decode] / [RoutePlan.encode] 都在这条链上），
 * 把它放在最低层会让 `platform` 反向 import `autopilot` —— 分层倒置。规则是
 * **适配器跟着被存的数据走**：谁拥有模型，谁拥有它的存档格式（与 `starmap/StarMapNavStore`
 * 同一口径）。`platform` 只留 SDK 桥与观测，不再认识任何领域模型。
 *
 * ## 存什么、不存什么
 *
 * 存**草稿本身**（航点列表），不存"正在跑到第几站"。执行状态是会话里的临时量：
 * 重启后自动接着飞等于替玩家做了"继续出航"的决定，而船可能已经停在别的天体上。
 * 所以重启只恢复"我上次编好的航线还在"，出发仍然要点「开始航线」。
 *
 * ## 为什么整条存成一段文本
 *
 * 与舷窗布置同一个理由：航线是"一份整体"（顺序 + 天体 + 落点），拆成多个键
 * 写一半被杀进程会留下自相矛盾的存档。文本编解码全部在 [RouteDraft]（纯函数、JVM 可测），
 * 这里只负责 IO。存成文本还让玩家能手工改（格式见 `docs/design/autopilot.md`）。
 *
 * ## 读失败 / 写失败怎么办
 *
 * - 读失败 / 文本损坏 / 任一行不合法：返回 `null`，调用方回空草稿。**不抛异常**：
 *   航线丢了是"回出厂"，不能把 Stage 一起拖死。
 * - 写失败：只记一行警告。草稿是"下次启动的便利"，不是运行时依赖。
 */
class RoutePlanStore(context: Context) {

    private val preferences =
        runCatching {
            context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        }.onFailure { Log.w(TAG, "ROUTE-SAVE: 打开偏好失败 -> ${it.message}") }
            .getOrNull()

    /**
     * 读上一次的航线草稿；没有记录 / 记录不可信时返回 `null`。
     *
     * @return 解析成功的草稿；`null` = 没有存档或存档无效（调用方回空草稿）
     */
    fun read(): RouteDraft? {
        val prefs = preferences ?: return null
        val text =
            runCatching { prefs.getString(KEY_PLAN, null) }
                .onFailure { Log.w(TAG, "ROUTE-SAVE: 读取失败 -> ${it.message}") }
                .getOrNull()
        if (text.isNullOrBlank()) return null
        val draft = RouteDraft.decode(text)
        if (draft == null) {
            // 明确说"存档无效"而不是静默回空：玩家报"航线没了"时要能指到这一行
            Log.w(TAG, "ROUTE-SAVE: 航线存档无效（长度=${text.length}），回空草稿")
            return null
        }
        Log.i(TAG, "ROUTE-SAVE: 读到航线 ${draft.waypointCount} 个航点")
        return draft
    }

    /**
     * 写一份航线草稿（覆盖旧存档）。
     *
     * @param plan 要存的航线（草稿的 [RouteDraft.plan]）
     * @return 是否真的写下去了（`false` = 偏好不可用 / 写失败）
     */
    fun write(plan: RoutePlan): Boolean {
        val prefs = preferences ?: return false
        val text = plan.encode()
        return runCatching {
            // `commit()`：草稿编辑稀疏（玩家动作驱动），而"编完就退出"很常见，
            // 异步写有概率还没落盘就被杀进程。
            prefs.edit().putString(KEY_PLAN, text).commit()
        }.onFailure { Log.w(TAG, "ROUTE-SAVE: 写入失败 -> ${it.message}") }
            .getOrDefault(false)
    }

    /** 清掉航线存档（草稿被清空时用）：下次启动回空草稿。 */
    fun clear() {
        val prefs = preferences ?: return
        runCatching { prefs.edit().remove(KEY_PLAN).commit() }
            .onFailure { Log.w(TAG, "ROUTE-SAVE: 清除失败 -> ${it.message}") }
        Log.i(TAG, "ROUTE-SAVE: 已清除航线存档")
    }

    private companion object {
        /** 与飞行存档 / 舷窗布置 / 舱内布局分开：清一个不该连带清掉另一个。 */
        const val PREFERENCES_NAME = "route_plan"

        /** 单槽位键（将来多槽位时按 `route.plan.<槽位>` 扩展）。 */
        const val KEY_PLAN = "route.plan"

        const val TAG = "SpaceTraveler"
    }
}
