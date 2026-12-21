package com.spacetraveler.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * **天体世界视界圈**是否画出来。
 *
 * ## 这个开关只关"画线"，不关任何飞行判据
 *
 * 天体世界视界（`horizon/WorldHorizon.kt`）有两类效果：
 *
 * | 效果 | 受本开关影响 | 依据 |
 * | --- | --- | --- |
 * | 窗外那圈太空黄**实线** | ✅ 关掉就不画 | 纯画面元素，玩家可以嫌它挡视线 |
 * | 界内速度上限（`speedCapKmPerSecond`） | ❌ 永远生效 | 模拟规则，属 `first-principles.mdc` 原则 1 |
 * | 贴到 1.15 倍壳强制退跃迁 / 超巡 | ❌ 永远生效 | 同上 |
 *
 * 换句话说：隐藏视界圈之后，玩家仍然会被限速、仍然会被强制退档，只是**看不见那条线**。
 * 这是刻意的 —— 设置项不许变成"绕过飞控"的后门。
 *
 * ## 为什么默认显示
 *
 * 视界线是"为什么突然被限速"的唯一可视化解释（负责人 2026-11-19 第 1、2 条）。
 * 默认关会让玩家把限速读成"飞船坏了"，所以默认 **显示**。
 *
 * @param context 用于打开应用私有偏好文件
 * @param runtimeDefault 本环境默认值（测试里传固定值）
 */
class WorldHorizonRingSettings(
    context: Context,
    runtimeDefault: Boolean = true,
) {

    /** 偏好文件（与其他设置共用）。 */
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /**
     * 是否画天体世界视界线（已持久化）。
     *
     * 只被组合根读去"画不画"，**不参与**限速 / 强制退巡航的判定。
     */
    var ringVisible: Boolean by
        mutableStateOf(preferences.getBoolean(KEY_RING_VISIBLE, runtimeDefault))
        private set

    /**
     * 打开 / 关闭视界线的绘制。
     *
     * @param visible `true` = 画线
     * @return 值真的变了返回 `true`（调用方据此打日志）
     */
    fun setRingVisible(visible: Boolean): Boolean {
        if (visible == ringVisible) return false
        ringVisible = visible
        preferences.edit().putBoolean(KEY_RING_VISIBLE, visible).apply()
        return true
    }

    /** 开关行右侧的当前值：`显示` / `隐藏`。 */
    fun label(): String = if (ringVisible) "显示" else "隐藏"

    private companion object {
        /** 与其他设置共用同一个偏好文件。 */
        const val PREFERENCES_NAME = "spacetraveler_settings"

        /** 视界线是否绘制的键。 */
        const val KEY_RING_VISIBLE = "horizon.ring_visible"
    }
}
