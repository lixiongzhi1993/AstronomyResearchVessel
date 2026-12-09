package com.spacetraveler.media

/**
 * 沉浸播放的**来源 Stage 账本**（纯 Kotlin，可 JVM 单测）。
 *
 * ## 为什么需要它
 *
 * 180° / 360° 只能在 Stage 里画（`WindowContainer` 是矩形视口）。平台同一时刻只允许
 * 一个 Stage（ADR-0004 C2），所以「进沉浸」必须先把**当前 Stage 关掉**，「出沉浸」再开回来。
 *
 * 原来的实现把"开回来"写死成舱内 `UniverseStage`：从**天体表面**进沉浸时，地表 Stage
 * 被关掉、退出时却开了宇宙 Stage —— 用户看到的就是"播放 180° 3D 视频后场景退化回房间"
 * （2026-12-07 需求第 4 条）。
 *
 * 这个对象只做一件事：**记住进沉浸之前玩家在哪个 Stage**，退出 / 失败兜底时按它还原。
 *
 * ## 单写者
 *
 * - **写**：打开多媒体窗口的那一方（舱内 `PortholeEditorHost` / 地表 `SurfaceStage`），
 *   在 `openWindowContainer` 之前 `note(...)` 一次；
 * - **读**：`MediaStageTransition` 在"进沉浸失败兜底"与"退出沉浸"时各读一次。
 *
 * 窗口页自己不知道它是从哪个 Stage 打开的（它活在 `WindowContainer` 里，与 Stage 解耦），
 * 所以来源必须在**开窗那一刻**记账，而不是在窗口里猜。
 *
 * @param fallbackStageId 没有记账时的兜底 Stage（舱内宇宙 Stage）
 */
class MediaOriginBookkeeper(private val fallbackStageId: String) {

    /** 最近一次记账的来源 Stage；初值 = 兜底（从未出舱时的舱内语义）。 */
    @Volatile
    private var recordedStageId: String = fallbackStageId

    /**
     * 记一笔"本次是由哪个 Stage 打开的多媒体窗口"。
     *
     * @param stageId 来源 Stage id；`null` / 空串视为脏输入，**不覆盖**已有记账
     *   （宁可回上一次的来源，也不要回一个空 id 把 Stage 切成空白）
     */
    fun note(stageId: String?) {
        val normalized = stageId?.trim().orEmpty()
        if (normalized.isEmpty()) return
        recordedStageId = normalized
    }

    /** 退出沉浸 / 进入失败兜底时该还原的 Stage id。 */
    fun stageToRestore(): String = recordedStageId

    /** 一行读数（日志 / 调试用）：`origin=... fallback=...`。 */
    fun describe(): String = "origin=$recordedStageId fallback=$fallbackStageId"
}
