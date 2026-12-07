package com.spacetraveler.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * **开启操作引导**：中央仪表台屏上「慢闪」这类引导提示的总开关（用户 2026-12-05 需求）。
 *
 * ## 这个开关只关"闪"，不关"能不能用"
 *
 * | 效果 | 受本开关影响 | 依据 |
 * | --- | --- | --- |
 * | 「自动驾驶」标签底色慢闪 | ✅ 关掉就不闪 | 纯引导视觉 |
 * | 起飞 / 降落按钮的慢闪 | ✅ 关掉就不闪 | 同上 |
 * | 按钮的**绿色 / 置灰**判定 | ❌ 永远生效 | 那是"满足不满足条件"，是产品状态 |
 * | 点击能否开始降落 / 起飞 | ❌ 永远生效 | 判据在 `LandingSite` / `SurfaceApproach` |
 *
 * 换句话说：关掉引导之后，玩家仍然会在满足条件时看到**绿色**的起飞 / 降落按钮，
 * 只是它不闪、标签也不闪。设置项不许变成绕过起降判定的后门。
 *
 * ## 为什么默认开启
 *
 * 关闭引导后，玩家得自己盯着那一格按钮才知道"现在可以降落了" —— 而屏在膝前、
 * 起降窗口又随高度变化。默认开启是"先让人看见"，觉得吵的玩家再关。
 *
 * @param context 用于打开应用私有偏好文件
 * @param runtimeDefault 本环境默认值（测试里传固定值）
 */
class OperationGuideSettings(
    context: Context,
    runtimeDefault: Boolean = true,
) {

    /** 偏好文件（与其他设置共用）。 */
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /**
     * 是否开启操作引导（已持久化）。
     *
     * 只被组合根读去决定"闪不闪"，**不参与**起飞 / 降落的任何判定。
     */
    var enabled: Boolean by
        mutableStateOf(preferences.getBoolean(KEY_GUIDE_ENABLED, runtimeDefault))
        private set

    /**
     * 打开 / 关闭操作引导。
     *
     * @param enabled `true` = 闪（默认）
     * @return 值真的变了返回 `true`（调用方据此打日志）
     */
    fun setEnabled(enabled: Boolean): Boolean {
        if (enabled == this.enabled) return false
        this.enabled = enabled
        preferences.edit().putBoolean(KEY_GUIDE_ENABLED, enabled).apply()
        return true
    }

    /** 开关行右侧的当前值：`开启` / `关闭`。 */
    fun label(): String = if (enabled) "开启" else "关闭"

    private companion object {
        /** 与其他设置共用同一个偏好文件。 */
        const val PREFERENCES_NAME = "spacetraveler_settings"

        /** 操作引导是否开启的键。 */
        const val KEY_GUIDE_ENABLED = "ui.operation_guide_enabled"
    }
}
