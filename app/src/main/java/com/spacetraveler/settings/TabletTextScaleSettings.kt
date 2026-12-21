package com.spacetraveler.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * **平板字号**的三档缩放。
 *
 * ## 为什么只缩放 sp，不缩放 dp
 *
 * 实现方式是给 `TabletPanelDensity` 传一个 `fontScale`（Compose 的 `Density.fontScale`）：
 * 它只放大 `sp`（文字），`dp`（行高 / 间距 / 卡片）全部不动。这样做的两个理由：
 * 1. **玩家要的是"字大一点"，不是"整个界面变大"** —— 后者等于把面板当成放大镜，
 *    同屏信息量会跟着掉，且和 `TabletMetrics` 已按 1.10 m 观看距离折算过的那套字号打架；
 * 2. `TabletMetrics` 的 137 处引用、`TabletPanelDensity` 以外的控件（SDK 自带）都**不用改**，
 *    不会出现"某个页面放大、某个页面没放大"的半套状态。
 *
 * ## 三档的取值依据
 *
 * 面板上最小的字是 9 sp（说明文字，物理 7.2 mm，1.10 m 处 0.37°）。
 * 以它为标尺：
 * - 0.90 → 6.5 mm（≈ iPad 11 pt），仍大于"最小可读"经验值 5 mm；
 * - 1.00 → 7.2 mm，现行取值；
 * - 1.15 → 8.3 mm（≈ iPad 14 pt），比正文（11 sp）还小一档，不会把行撑破。
 *
 * 行高 36 dp 装 11 sp × 1.15 ≈ 12.65 sp 的行（行高约 15 sp）仍有富余，
 * 所以三档都**不需要**改任何 `TabletMetrics` 的 dp 值。
 *
 * ## 为什么不做连续滑块
 *
 * 连续缩放会让"某一行刚好开始换行 / 被裁"的临界值落在任意位置，而空间层截图
 * 在这台模拟器上是冻结的（KB C20 / C62），没有逐档人眼判据就调不出"安全的连续区间"。
 * 三档是可枚举、可逐个验的形态。
 *
 * @param factor 字号倍率（只乘 sp）
 * @param title 界面上的档位名
 */
enum class TabletTextScale(val factor: Float, val title: String) {

    /** 小：0.90 倍（最小说明文字约 6.5 mm）。 */
    SMALL(0.90f, "小"),

    /** 标准：1.00 倍（现行 `TabletMetrics` 的取值）。 */
    STANDARD(1.00f, "标准"),

    /** 大：1.15 倍（最小说明文字约 8.3 mm）。 */
    LARGE(1.15f, "大"),
    ;

    companion object {

        /** 默认档：标准。没有存过偏好、或存了个不认识的值时用它。 */
        val DEFAULT: TabletTextScale = STANDARD

        /**
         * 按枚举名还原（读偏好设置用）。
         *
         * @param stored 存下来的枚举名；null / 不认识 / 已移除的档位时回退 [fallback]
         * @param fallback 回退档
         */
        fun fromStoredName(
            stored: String?,
            fallback: TabletTextScale = DEFAULT,
        ): TabletTextScale = entries.firstOrNull { it.name == stored } ?: fallback

        /**
         * 在档位表里前进 / 后退若干步，**夹在两端不绕回**。
         *
         * 不绕回是刻意的：从"大"再点 + 应该停在"大"（按钮看起来没反应 = 已经到顶），
         * 绕回"小"会让玩家以为设置自己跳了。
         *
         * @param scale 当前档
         * @param steps 步数；正 = 变大
         * @return 夹取后的档
         */
        fun shift(scale: TabletTextScale, steps: Int): TabletTextScale {
            val index = entries.indexOf(scale) + steps
            return entries[index.coerceIn(0, entries.lastIndex)]
        }
    }
}

/**
 * **平板字号设置**：唯一写者 + 持久化。
 *
 * | 谁 | 做什么 |
 * | --- | --- |
 * | 平板「设置 → 显示与文字」 | 调 [setScale] / [nudge] |
 * | 调试指令 `textscale small\|standard\|large` | 也走这里（与玩家点按钮同一条路径） |
 * | `SettingsTablet` | 只读 [fontScale]，塞进 `TabletPanelDensity` |
 *
 * 与 `SkyQualitySettings` / `FoveationSettings` 共用一个偏好文件
 * （`spacetraveler_settings`），键名带领域前缀，互不干扰。
 *
 * @param context 用于打开应用私有偏好文件
 * @param runtimeDefault 本环境默认档（测试里传固定值）
 */
class TabletTextScaleSettings(
    context: Context,
    runtimeDefault: TabletTextScale = TabletTextScale.DEFAULT,
) {

    /** 偏好文件（与其他设置共用）。 */
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /** 当前档位（已持久化）。 */
    var scale: TabletTextScale by
        mutableStateOf(
            TabletTextScale.fromStoredName(
                stored = preferences.getString(KEY_TEXT_SCALE, null),
                fallback = runtimeDefault,
            ),
        )
        private set

    /**
     * 本帧要灌进 `Density.fontScale` 的倍率。
     *
     * 组合根（`SettingsTablet`）每帧读它；**只影响平板面板内的 sp**。
     */
    val fontScale: Float
        get() = scale.factor

    /**
     * 设置档位。
     *
     * @param next 目标档
     * @return 值真的变了返回 `true`（调用方据此打日志）
     */
    fun setScale(next: TabletTextScale): Boolean {
        if (next == scale) return false
        scale = next
        preferences.edit().putString(KEY_TEXT_SCALE, next.name).apply()
        return true
    }

    /**
     * 按档位表增减（平板上的 − / + 按钮走这里）。
     *
     * @param steps 步数；正 = 变大
     * @return 值真的变了返回 `true`
     */
    fun nudge(steps: Int): Boolean = setScale(TabletTextScale.shift(scale, steps))

    /** 状态行用：`标准（1.00 倍）`。 */
    fun label(): String = String.format(java.util.Locale.US, "%s（%.2f 倍）", scale.title, scale.factor)

    private companion object {
        /** 与其他设置共用同一个偏好文件。 */
        const val PREFERENCES_NAME = "spacetraveler_settings"

        /** 字号档位（存枚举名）的键。 */
        const val KEY_TEXT_SCALE = "tablet.text_scale"
    }
}
