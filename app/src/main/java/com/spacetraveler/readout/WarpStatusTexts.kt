package com.spacetraveler.readout

import com.spacetraveler.warp.WarpTransit

/**
 * 跃迁状态一行的**中文**口径（日志与既有单测用）。
 *
 * 判定只有一份：`WarpTransit.status()` 抽出结构，[ReadoutTexts.warpStatus] 负责措辞。
 * 这里固定取中文，是为了让日志**不随界面语言漂移** —— 玩家切到 English 之后，
 * 排查时仍能 grep 到同一个「对齐充能」。
 *
 * 驾驶台 / HUD 走 `telemetry.warpStatusLine(texts)`（按界面语言渲染同一份结构）。
 */
fun WarpTransit.statusText(): String = ReadoutTexts.Chinese.warpStatus(status())
