package com.spacetraveler.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.hud.HudOrientationMode

/**
 * **HUD 朝向模式的玩家设置**（用户 2026-12-03 需求第 3 条）。
 *
 * ## 唯一写者
 *
 * | 谁 | 做什么 |
 * | --- | --- |
 * | 平板「设置 → HUD」 | 拨 [setMode] |
 * | 调试指令 `hud orient auto\|manual` | 也走这里（与玩家点按钮同一条路径） |
 * | 组合根 | 只读：每帧按 [mode] 决定中央球是否可交互、是否让 [com.spacetraveler.hud.HudAutoOrient] 生效 |
 *
 * 让调试指令走同一条写路径，是为了避免"调试能改、界面不能改"的两套状态。
 *
 * ## 两种模式的差别（不要合并成"开关"）
 *
 * | 模式 | 整组方位 | 中央球 |
 * | --- | --- | --- |
 * | [HudOrientationMode.MANUAL] | 只由玩家握球拖动 / `hud azimuth` 决定 | 显示、可抓 |
 * | [HudOrientationMode.AUTO] | 视线偏出左右边界 1 s 后自动追随，追平即停 | **隐藏且不可抓**（逻辑上仍存在） |
 *
 * @param context 用于打开应用私有偏好文件
 */
class HudOrientationSettings(context: Context) {

    /** 偏好文件（与星空画质 / 导航球 / HUD 其它设置共用一个，键名互相独立）。 */
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /** HUD-4 的虚影与放置确认共用同一只手，其余双手操作不受影响。 */
    var defaultHand by mutableStateOf(
        preferences.getString(KEY_DEFAULT_HAND, null)?.let { stored ->
            HandSide.entries.firstOrNull { it.name == stored }
        } ?: HandSide.RIGHT,
    )
        private set

    fun chooseDefaultHand(side: HandSide) {
        defaultHand = side
        preferences.edit().putString(KEY_DEFAULT_HAND, side.name).apply()
    }

    /** 当前朝向模式（Compose 状态：设置页与组合根读同一份）。 */
    var mode: HudOrientationMode by
        mutableStateOf(readMode(preferences.getString(KEY_HUD_ORIENTATION, null)))
        private set

    /**
     * 切换朝向模式。
     *
     * @param next 新模式
     * @return 值真的变了返回 `true`（组合根据此复位自动追随状态机、打日志）
     */
    fun setMode(next: HudOrientationMode): Boolean {
        if (next == mode) return false
        mode = next
        preferences.edit().putString(KEY_HUD_ORIENTATION, next.name).apply()
        return true
    }

    /** 是否自动朝向（组合根每帧读它决定是否推进 [com.spacetraveler.hud.HudAutoOrient]）。 */
    val autoOrientEnabled: Boolean
        get() = mode == HudOrientationMode.AUTO

    /** 状态行用：`手动` / `自动`。 */
    fun modeLabel(): String = mode.label

    private companion object {
        const val KEY_DEFAULT_HAND = "hud.default_hand"

        /** 与星空画质 / 导航球共用同一个偏好文件。 */
        const val PREFERENCES_NAME = "spacetraveler_settings"

        /** 朝向模式的键。 */
        const val KEY_HUD_ORIENTATION = "hud.orientation_mode"

        /**
         * 读存盘的枚举名。
         *
         * 未知值 / 没存过时回落到 [HudOrientationMode.MANUAL]：
         * 旧版本没有这个键，升级后行为必须与升级前一致（球可抓、方位不动）。
         *
         * @param stored 存盘的枚举名；`null` = 没存过
         */
        fun readMode(stored: String?): HudOrientationMode =
            HudOrientationMode.entries.firstOrNull { it.name == stored } ?: HudOrientationMode.MANUAL
    }
}
