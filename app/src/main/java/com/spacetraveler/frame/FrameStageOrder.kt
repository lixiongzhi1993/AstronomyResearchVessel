package com.spacetraveler.frame

/**
 * 舱内宿主帧阶段表的**顺序检查器**（纯函数，审查 R5）。
 *
 * 具体语义见 [FrameOrder]（与地表那张表共用同一套检查逻辑，只是表不同）。
 * 保留这个薄包装是为了让调用点读起来是“舱内表”而不是泛型表。
 *
 * 为什么不在这里直接读源码：运行时不需要知道 `PortholeEditorHost` 的存在，也不该为校验
 * 引入每帧一次的开销。源码顺序的锁定放在 `FrameStageOrderTest`（读源码文本，构建期红灯）。
 */
object FrameStageOrder {

    /** 唯一合法顺序：就是 [FrameStage] 的声明顺序。 */
    val canonical: List<FrameStage> = FrameStage.entries

    /** 该阶段在唯一合法顺序里的排名（从 0 起）。 */
    fun rankOf(stage: FrameStage): Int = stage.ordinal

    /**
     * 找出第一处倒序。
     *
     * @param executedThisFrame 一帧内实际执行到的阶段，**按执行顺序**排列
     * @return 第一处 `前一个阶段排名 > 后一个阶段排名` 的相邻对；顺序合法或不足两段时返回 `null`
     */
    fun firstViolation(executedThisFrame: List<FrameStage>): FrameOrderViolation<FrameStage>? =
        FrameOrder.firstViolation(executedThisFrame, ::rankOf)

    /** 把一段执行序列与唯一合法顺序比对，返回**缺失的阶段**（按声明顺序，忽略执行顺序）。 */
    fun missingFrom(executedThisFrame: List<FrameStage>): List<FrameStage> =
        FrameOrder.missingFrom(executedThisFrame, canonical)
}
