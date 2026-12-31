package com.spacetraveler.flight

import android.content.Context
import android.util.Log

/**
 * **飞行存档的持久化**：把 [FlightSave] 写进 `SharedPreferences`，重启先读它（缺口 #9）。
 *
 * ## 为什么它住在 `flight` 而不是 `platform`（R7，2026-12-05）
 *
 * [FlightSaveCodec] 是存档契约本身（版本行 + 字段顺序），它属于飞控领域。
 * 放在最低层会让 `platform` 反向 import `flight`。规则是**适配器跟着被存的数据走**
 * （与 `starmap/StarMapNavStore`、`autopilot/RoutePlanStore` 同一口径）。
 *
 * ## 为什么存成一段文本而不是十几个偏好键
 *
 * 存档是"一份整体"，不是"一组互相独立的设置"：版本号、地址、坐标必须同时成立。
 * 拆成十几个键之后，写一半被杀进程会留下**自相矛盾**的存档（位置是新的、地址是旧的），
 * 而每个键单独看都合法 —— 那种存档最难查。整段文本 + 版本行，要么整份有效，要么整份作废。
 *
 * ## 读失败 / 写失败怎么办
 *
 * - 读失败（偏好打不开 / 文本损坏 / 版本不认识）：返回 `null`，调用方回默认开局并记日志。
 * - 写失败：只记一行警告，**不影响飞行** —— 存档是"下次启动的便利"，不是运行时依赖。
 *
 * 这里不做节流：多久写一次由调用方决定（组合根按"层级变化 + 每 N 秒"触发），
 * 因为只有它知道"此刻的状态是否稳定到值得存"。
 */
class FlightSaveStore(context: Context) {

    private val preferences =
        runCatching {
            context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        }.onFailure { Log.w(TAG, "FLIGHT-SAVE: 打开偏好失败 -> ${it.message}") }
            .getOrNull()

    /** 读上一次的存档；没有 / 不可信时返回 `null`。 */
    fun read(): FlightSave? {
        val prefs = preferences ?: return null
        val text =
            runCatching { prefs.getString(KEY_SAVE, null) }
                .onFailure { Log.w(TAG, "FLIGHT-SAVE: 读取失败 -> ${it.message}") }
                .getOrNull()
        if (text.isNullOrBlank()) return null
        val save = FlightSaveCodec.decode(text)
        if (save == null) {
            // 明确说"存档无效"而不是静默回默认：玩家报"位置丢了"时要能指到这一行
            Log.w(TAG, "FLIGHT-SAVE: 存档无效（长度=${text.length}），回默认开局")
        }
        return save
    }

    /**
     * 写一份存档（覆盖旧存档）。
     *
     * @param save 要存的状态
     * @return 是否真的写下去了（`false` = 偏好不可用）
     */
    fun write(save: FlightSave): Boolean {
        val prefs = preferences ?: return false
        return runCatching {
            prefs.edit().putString(KEY_SAVE, FlightSaveCodec.encode(save)).commit()
        }.onFailure { Log.w(TAG, "FLIGHT-SAVE: 写入失败 -> ${it.message}") }
            .getOrDefault(false)
    }

    /** 开场先于航行存档加载。独立键允许尚未进舱的玩家保存选择，也不会覆盖正式航行进度。 */
    fun startWithTutorial(): Boolean =
        runCatching { preferences?.getBoolean(KEY_TUTORIAL, true) ?: true }
            .onFailure { Log.w(TAG, "FLIGHT-SAVE: 读取教程选择失败 -> ${it.message}") }
            .getOrDefault(true)

    fun saveTutorialChoice(enabled: Boolean) {
        runCatching { preferences?.edit()?.putBoolean(KEY_TUTORIAL, enabled)?.apply() }
            .onFailure { Log.w(TAG, "FLIGHT-SAVE: 保存教程选择失败 -> ${it.message}") }
    }

    /** 调试清档同时重置航行进度和开场选择。 */
    /** 只在实际呈现新课程时写一次。与飞行数据共用存档和清档入口，兼容没有该键的旧档。 */
    fun seenTutorials(): Set<String> =
        runCatching { preferences?.getStringSet(KEY_SEEN, null)?.toSet().orEmpty() }
            .onFailure { Log.w(TAG, "FLIGHT-SAVE: 读取首用提示失败", it) }
            .getOrDefault(emptySet())

    fun rememberTutorial(id: String) {
        runCatching { preferences?.edit()?.putStringSet(KEY_SEEN, seenTutorials() + id)?.apply() }
            .onFailure { Log.w(TAG, "FLIGHT-SAVE: 保存首用提示失败", it) }
    }

    fun clear() {
        val prefs = preferences ?: return
        runCatching { prefs.edit().remove(KEY_SAVE).remove(KEY_TUTORIAL).remove(KEY_SEEN).commit() }
            .onFailure { Log.w(TAG, "FLIGHT-SAVE: 清除失败 -> ${it.message}") }
        Log.i(TAG, "FLIGHT-SAVE: 已清除飞行存档，下次启动回默认开局")
    }

    private companion object {
        /** 与其它设置区分开：飞行存档将来可能有多个槽位，先独占一个文件。 */
        const val PREFERENCES_NAME = "flight_save"

        /** 单槽位键（多槽位时改成 `slot.<n>`）。 */
        const val KEY_SAVE = "flight.save"
        const val KEY_SEEN = "tutorial.seen.v1"
        const val KEY_TUTORIAL = "launch.startWithTutorial"

        const val TAG = "SpaceTraveler"
    }
}
