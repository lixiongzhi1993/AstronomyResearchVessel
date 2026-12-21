package com.spacetraveler.readout

import com.spacetraveler.landing.LandingReadout

/**
 * 降落块的读数入口：**按钮文案与状态一行**。
 *
 * 判定在 [LandingReadout]（数值 + 判定结果），措辞在 [ReadoutTexts]。
 * 两者分开之后，同一个按钮在中文界面写「降落」、英文界面写 `Land`，
 * 而"什么时候该写起飞"只判定一次。
 */

/** 降落 / 起飞按钮文案（停靠 = 起飞，下降 = 降落中…）。 */
fun LandingReadout.buttonLabel(texts: ReadoutTexts): String = texts.landingButton(this)

/** 状态一行（HUD 与按钮下方共用同一条，不可能出现两份说法）。 */
fun LandingReadout.statusText(texts: ReadoutTexts): String = texts.landingStatus(this)
