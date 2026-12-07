package com.spacetraveler.frame

/**
 * 帧阶段表的**公共契约**（审查 R5 / R10，2026-12-05）。
 *
 * 项目里有两棵不同的 Stage 树，各自一帧内的阶段完全不同，所以表是两份：
 *
 * | 表 | 管哪棵树 | 源码顺序锁 |
 * | --- | --- | --- |
 * | [FrameStage] | 舱内宿主 `PortholeEditorHost.advanceFlight`（35 段） | `FrameStageOrderTest` |
 * | [SurfaceFrameStage] | 地表 `SurfaceWorldScene.frame` + `SurfaceWorldRig.update`（16 段） | `SurfaceFrameStageOrderTest` |
 *
 * 但**语义只有一套**：声明顺序 = 唯一合法执行顺序；[why] 写违反之后的**可观察后果**；
 * 顺序检查器 [FrameOrder] 与两份表解耦（只依赖本接口），新增第三种 Stage 时只加一个枚举。
 */
interface FrameStageEntry {
    /** 日志 / 源码标记用的标识；同一张表内必须唯一。 */
    val tracingId: String

    /** 中文短名（日志与文档里直接用这个词）。 */
    val titleZh: String

    /** 违反顺序之后会发生什么（不是“这一步做什么”）。 */
    val why: String
}

/**
 * 帧阶段顺序检查器：与具体是哪张表无关。
 *
 * 语义：把一帧内实际执行的阶段**按执行顺序**喂进 [firstViolation]，只要有一处“后面的阶段
 * 排名比前面小”就返回那一对。阶段是条件执行的，所以**允许缺省**（不要求跑满），
 * 也**允许重复**（同一排名不算违规）。
 *
 * 为什么不在运行时读源码：热路径不该为校验付每帧一次的开销；源码顺序由各表的
 * 顺序锁测试（读源码文本）在构建期卡住。
 */
object FrameOrder {

    /**
     * 找出第一处倒序。
     *
     * @param executedThisFrame 一帧内实际执行到的阶段，**按执行顺序**排列
     * @param rankOf 排名函数；默认取枚举声明顺序（两份表的声明顺序就是唯一合法顺序）
     * @return 第一处 `前一个阶段排名 > 后一个阶段排名` 的相邻对；顺序合法或不足两段时返回 `null`
     */
    fun <T : FrameStageEntry> firstViolation(
        executedThisFrame: List<T>,
        rankOf: (T) -> Int = { entry -> (entry as? Enum<*>)?.ordinal ?: 0 },
    ): FrameOrderViolation<T>? {
        for (index in 1 until executedThisFrame.size) {
            val previous = executedThisFrame[index - 1]
            val current = executedThisFrame[index]
            if (rankOf(previous) > rankOf(current)) {
                return FrameOrderViolation(before = previous, after = current, rankOf = rankOf)
            }
        }
        return null
    }

    /** 把一段执行序列与 [canonical] 比对，返回**缺失的阶段**（按声明顺序，忽略执行顺序）。 */
    fun <T : FrameStageEntry> missingFrom(executedThisFrame: List<T>, canonical: List<T>): List<T> {
        val executed = executedThisFrame.toSet()
        return canonical.filter { it !in executed }
    }
}

/**
 * 一处帧阶段倒序。
 *
 * @param before 先执行的阶段（排名较大，属于“太晚了”）
 * @param after 后执行的阶段（排名较小，属于“太早了”）
 * @param rankOf 排名函数；用于把“排名”写进可读消息（默认按枚举声明顺序）
 */
data class FrameOrderViolation<T : FrameStageEntry>(
    val before: T,
    val after: T,
    private val rankOf: (T) -> Int = { entry -> (entry as? Enum<*>)?.ordinal ?: 0 },
) {
    /** 中文可读形态，供日志与断言消息直接使用。 */
    override fun toString(): String =
        "帧阶段倒序：`${before.tracingId}`（${before.titleZh}，排名 ${rankOf(before)}）" +
            " 跑在 `${after.tracingId}`（${after.titleZh}，排名 ${rankOf(after)}）之后。" +
            "违反的约束：${after.why}"
}
