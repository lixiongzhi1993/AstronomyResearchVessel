package com.spacetraveler.starmap.immersive.adapter

import com.spacetraveler.starmap.SkySearchIndex
import com.spacetraveler.starmap.adapter.SkySearchController

/** 同一帧的输入、命中对象和资料摘要。异步贴图完成前不接收旧行的点击。 */
internal data class ChartSearchPage(
    val hits: List<SkySearchIndex.Match> = emptyList(),
    val lockedId: String? = null,
    val message: String = "",
    val summary: String = "",
)

internal fun SkySearchController.hudPage() = ChartSearchPage(
    results, lockedId(),
    when {
        notice.isNotBlank() -> notice
        pending -> "检索中…"
        catalogFailed() -> "星表不可用，仍可查资料"
        !catalogReady() -> "星表载入中…"
        query.isNotBlank() && results.isEmpty() -> "没有匹配的天文结构"
        results.isNotEmpty() -> "捏合锁定，再次捏合解除"
        else -> ""
    },
    summary,
)
