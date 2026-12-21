package com.spacetraveler.tablet.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.settings.AppLanguage

/**
 * 平板组合树里当前的**读数文案**（中文 / English）。
 *
 * ## 为什么用 CompositionLocal 而不是一路传参
 *
 * 驾驶台、导航页、HUD 的读数分散在十几处 `@Composable` 里，逐层传 `texts`
 * 会污染每一个中间签名（`TabletShell` → 页面 → 卡片 → 行）。这里与 [tabletString]
 * 的思路一致：组合根注入一次，下面按需读。
 *
 * 默认中文：单测 / `@Preview` 不提供也不会崩（`staticCompositionLocalOf` 的默认值即唯一值）。
 */
val LocalReadoutTexts = staticCompositionLocalOf { ReadoutTexts.Chinese }

/**
 * 界面语言 → 读数文案（**唯一**的映射处）。
 *
 * `AppLanguage` 是设置层（Android + Compose），`ReadoutTexts` 是纯 Kotlin 文案层；
 * 两者只在这里相遇，所以读数层可以在 JVM 单测里直接跑，不需要 Android 环境。
 *
 * @param language 平板当前界面语言
 */
fun readoutTextsOf(language: AppLanguage): ReadoutTexts =
    when (language) {
        AppLanguage.ZH -> ReadoutTexts.Chinese
        AppLanguage.EN -> ReadoutTexts.English
    }
