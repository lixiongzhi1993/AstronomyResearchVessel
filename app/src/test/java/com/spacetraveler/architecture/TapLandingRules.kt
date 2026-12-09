package com.spacetraveler.architecture

import java.io.File

/**
 * **落点判定不许读悬停行**（BUG-0307 H5 的静态闸）。
 *
 * ## 为什么这条必须是静态闸
 *
 * 2026-12-08 的教训（E5）：「看着第 2 行却放出第 3 行」的修复诱惑永远是
 * "悬停刚才是第 2 行，那就用悬停兜一下"。这条在真机上调参能立刻变好，但它把
 * **平台的落点**换成了**我们自算的射线** —— 于是偏差被藏起来，下一次换个面板、
 * 换个视角又出来，而且永远查不出"到底谁判错了"。
 *
 * 所以落点链（`TapLanding` / `SpatialClickRouter` / 平台点击适配）里**不允许出现**
 * 悬停类型与悬停状态的名字。唯一的例外是组合根 hud-4 的"宽容点击"：它只在
 * `pageHit == null`（点空）时兜底，属于产品已拍板的语义，不在本闸的文件清单里。
 *
 * 只读文本、不编译，毫秒级跑完。
 */
object TapLandingRules {

    /** 落点链的文件（相对 `app/src/main/java/com/spacetraveler`）。 */
    private val LANDING_FILES =
        listOf(
            "interaction/TapLanding.kt",
            "interaction/SpatialClickRouter.kt",
            "interaction/adapter/SpatialTapSource.kt",
            "hud/adapter/HudDeckSurface.kt",
        )

    /** 悬停链的名字：出现在落点链里就说明"用悬停判落点"的念头已经写进代码。 */
    private val HOVER_TOKENS =
        listOf(
            "HudPointer",
            "HoverRaySource",
            "hudGazeHit",
            "hudGazePoint",
            "hudInventoryHoverLatch",
        )

    /**
     * 扫一遍落点链，返回所有违规（空 = 通过）。
     *
     * @param sourceRoot `app/src/main/java/com/spacetraveler`
     */
    fun violations(sourceRoot: File): List<String> {
        val problems = mutableListOf<String>()
        LANDING_FILES.forEach { relative ->
            val file = File(sourceRoot, relative)
            if (!file.isFile) {
                problems +=
                    "落点链登记的文件不存在：$relative —— 改名 / 删除请同步 TapLandingRules（否则这条闸静默失效）"
                return@forEach
            }
            val text = file.readText()
            HOVER_TOKENS.forEach { token ->
                if (text.contains(token)) {
                    problems +=
                        "$relative 出现了悬停链的名字 `$token` —— 落点只能来自平台 " +
                        "`SpatialTapValue`（targetEntity / position），不许用自算悬停射线判" +
                        "「点了哪一行」（BUG-0307 E1 / E5）"
                }
            }
        }
        return problems
    }
}
