package com.spacetraveler.settings

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * 界面**语言**：中文 / English 两种。
 *
 * ## 为什么只有两种，且不含「跟随系统」
 *
 * 「跟随系统」听着礼貌，实际会让同一台设备上"我明明选过中文、进游戏又变英文"。
 * 这个应用只有两份完整文案（`values/` 中文、`values-en/` 英文），
 * 多出来的档位只会制造"选了一个没有译文的口"的空白。两种显式可选、可验证。
 *
 * ## 为什么用"资源 + 本地化 Context"而不是 AppCompat 的按应用语言
 *
 * 平台的启动 Activity 不是 AppCompat 体系（`SpatialLaunchActivity`），
 * `AppCompatDelegate.setApplicationLocales` 对它能否生效不受本项目控制；
 * 而**自己造一个改了 locale 的 Context** 只依赖 Android 公开 API：
 * 用 [localizedContext] 包一层，Compose 里所有取字符串的地方都读它。
 * 好处是切换**立刻生效**（重组即可），不需要重启进程，也不需要平台配合。
 *
 * @param tag BCP-47 标签（喂给 [Locale.forLanguageTag]）
 * @param labelRes 语言名（用资源 id 而不是写死，切换后自身也要跟着变）
 */
enum class AppLanguage(val tag: String, val labelRes: Int) {

    /** 简体中文（默认；`values/` 就是中文）。 */
    ZH("zh-Hans", com.spacetraveler.R.string.language_zh),

    /** 英文（`values-en/`）。 */
    EN("en", com.spacetraveler.R.string.language_en),
    ;

    /** 这个语言对应的 [Locale]（每次新建：Locale 不可变，缓存没有收益）。 */
    fun locale(): Locale = Locale.forLanguageTag(tag)

    /**
     * 日志 / 调试回执里的名字。
     *
     * 为什么不用 [labelRes]：那是**界面文案**（切换后自身也要跟着变），
     * 而回执必须固定、可 grep；两者混用会让日志随语言漂移。
     */
    val logName: String
        get() =
            when (this) {
                ZH -> "中文"
                EN -> "English"
            }

    companion object {

        /** 默认语言：中文。没存过偏好、或存了个不认识的值时用它。 */
        val DEFAULT: AppLanguage = ZH

        /**
         * 按枚举名还原（读偏好设置用）。
         *
         * @param stored 存下来的枚举名；null / 不认识时回退 [fallback]
         * @param fallback 回退语言
         */
        fun fromStoredName(stored: String?, fallback: AppLanguage = DEFAULT): AppLanguage =
            entries.firstOrNull { it.name == stored } ?: fallback
    }
}

/**
 * 把任意 [Context] 包成"用指定语言解析资源"的 Context。
 *
 * `createConfigurationContext` 返回的 Context 只改了这一份配置，不影响全局 ——
 * 所以调试读数 / 日志仍然按设备语言走，只有玩家界面换语言。
 *
 * @param language 目标语言
 * @return 用该语言解析字符串的 Context（其它配置项原样继承）
 */
fun Context.localizedContext(language: AppLanguage): Context {
    val configuration = Configuration(resources.configuration)
    configuration.setLocale(language.locale())
    return createConfigurationContext(configuration)
}

/**
 * **界面语言设置**：唯一写者 + 持久化。
 *
 * | 谁 | 做什么 |
 * | --- | --- |
 * | 平板「设置 → 语言」 | 调 [setLanguage] |
 * | 调试指令 `locale zh\|en` | 也走这里（与玩家点按钮同一条路径） |
 * | `TabletShell` | 读 [language] 造本地化 Context 给所有平板页面 |
 *
 * 与其它设置共用 `spacetraveler_settings`；键名带领域前缀。
 *
 * @param context 用于打开应用私有偏好文件
 * @param runtimeDefault 本环境默认语言（测试里传固定值）
 */
class AppLanguageSettings(
    context: Context,
    runtimeDefault: AppLanguage = AppLanguage.DEFAULT,
) {

    /** 偏好文件（与其他设置共用）。 */
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /** 当前语言（已持久化；变化会触发 Compose 重组）。 */
    var language: AppLanguage by
        mutableStateOf(
            AppLanguage.fromStoredName(
                stored = preferences.getString(KEY_LANGUAGE, null),
                fallback = runtimeDefault,
            ),
        )
        private set

    /**
     * 设置语言。
     *
     * @param next 目标语言
     * @return 值真的变了返回 `true`（调用方据此打日志）
     */
    fun setLanguage(next: AppLanguage): Boolean {
        if (next == language) return false
        language = next
        preferences.edit().putString(KEY_LANGUAGE, next.name).apply()
        return true
    }

    private companion object {
        /** 与其他设置共用同一个偏好文件。 */
        const val PREFERENCES_NAME = "spacetraveler_settings"

        /** 界面语言的键（存枚举名）。 */
        const val KEY_LANGUAGE = "app.language"
    }
}
