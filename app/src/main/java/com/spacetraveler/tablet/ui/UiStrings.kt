package com.spacetraveler.tablet.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * 平板界面取一条本地化字符串。
 *
 * ## 为什么不用 Compose 自带的 `stringResource`
 *
 * 平板的语言是**应用内设置**（`settings/AppLanguageSettings`），不是系统语言：
 * 组合根 `TabletShell` 用 `localizedContext(language)` 造了一个改了 locale 的 Context，
 * 由 `CompositionLocalProvider(LocalContext provides …)` 注入。本函数直接向
 * `LocalContext.current` 要字符串，所以拿到的一定是注入后的那一份。
 *
 * 若改用 `stringResource`，它读的是 `LocalResources` / `LocalConfiguration` 那一套
 * （由宿主 Activity 提供），不会跟着我们注入的 Context 变 —— 于是"切了语言但界面没变"。
 *
 * ## 参数
 *
 * `remember` 的键包含 Context 与参数：切语言时 Context 变、重组取新译文；
 * 带格式参数的读数（`%1$s`）也会在数值变化时重新格式化。
 *
 * @param id 字符串资源
 * @param args 格式化参数（与资源里的 `%1$s` / `%2$.2f` 对应）
 * @return 当前语言下的字符串
 */
@Composable
fun tabletString(@StringRes id: Int, vararg args: Any): String {
    val context = LocalContext.current
    val arguments = args.toList()
    return remember(id, context, arguments) { context.getString(id, *args) }
}
