package com.spacetraveler.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 界面语言（中文 / English）的规则锁。
 *
 * ## 为什么这几条值得锁
 *
 * `AppLanguageSettings` 自己持有 Android `Context`（SharedPreferences），
 * JVM 单测只能覆盖它**脱离 Android 的部分**：[AppLanguage] 的 BCP-47 标签、
 * 坏存档回退、以及"日志名不随界面语言漂移"这条口径。
 *
 * 这三条一旦漂移，现象分别是：切了英文仍是中文（标签不认）、
 * 存档里写了坏值就崩（回退丢了）、日志里出现两种语言混着 grep 不到（日志名混用）。
 */
class AppLanguageTest {

    /** 默认语言是中文：没有偏好时不能悄悄给玩家换成英文。 */
    @Test
    fun `默认语言是中文`() {
        assertEquals(AppLanguage.ZH, AppLanguage.DEFAULT)
    }

    /** 两种语言的标签必须能被 `Locale.forLanguageTag` 解析成不同语言。 */
    @Test
    fun `标签解析成不同的 Locale`() {
        assertEquals("zh", AppLanguage.ZH.locale().language)
        assertEquals("en", AppLanguage.EN.locale().language)
        assertNotEquals(AppLanguage.ZH.locale(), AppLanguage.EN.locale())
        assertEquals("zh-Hans", AppLanguage.ZH.tag)
        assertEquals("en", AppLanguage.EN.tag)
    }

    /** 存档里是 null / 空串 / 不认识的枚举名时回退默认语言，不抛异常。 */
    @Test
    fun `坏存档回退默认语言`() {
        assertEquals(AppLanguage.DEFAULT, AppLanguage.fromStoredName(null))
        assertEquals(AppLanguage.DEFAULT, AppLanguage.fromStoredName(""))
        assertEquals(AppLanguage.DEFAULT, AppLanguage.fromStoredName("FR"))
    }

    /** 枚举名往返：写进去什么，读出来还是什么。 */
    @Test
    fun `枚举名往返一致`() {
        for (language in AppLanguage.entries) {
            assertEquals(language, AppLanguage.fromStoredName(language.name))
        }
    }

    /**
     * 日志名固定、且互不相同。
     *
     * 日志名若跟着界面语言变，排查时就要按"玩家当时选了哪个语言"去猜串；
     * 两者混用是双语项目里最常见的 grep 陷阱。
     */
    @Test
    fun `日志名固定且互不相同`() {
        assertEquals("中文", AppLanguage.ZH.logName)
        assertEquals("English", AppLanguage.EN.logName)
        assertEquals(AppLanguage.entries.size, AppLanguage.entries.map { it.logName }.toSet().size)
    }
}
