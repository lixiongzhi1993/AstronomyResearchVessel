package com.spacetraveler.trace

/**
 * **全流程阶段令牌**：把「跃迁 → 抵达 → 降落 → 起飞」拆成一组稳定、可检索、可排序的英文键。
 *
 * ## 为什么要有这一层，而不是继续用中文句子
 *
 * 这条通道的消费者有两个：人和脚本。
 *
 * - 人读 `[FLOW] stage=SURFACE_SCAN step=ENTER ...` 能直接知道卡在哪一段；
 * - 脚本（[`tools/debug/flow-check.ps1`]）按 `stage=` 统计「这一段发生过没有」，
 *   于是「全流程跑不通」从一句主观描述变成一张缺项清单。
 *
 * 如果阶段只写在中文字符串里，脚本就要匹配中文措辞，改一个字判据就失效。
 *
 * ## 口径
 *
 * - **一个阶段只回答"现在在流程的哪一段"**，不回答"画出来没有"。
 *   渲染 / 模型生成 / 闸门判定用独立通道（`RENDER` / `MODEL` / `GATE`）记录，
 *   但它们的行里也带同一个 `stage=`，便于把画面证据挂回流程段。
 * - `order` 只用于**报告顺序**（先跃迁后降落），不是硬断言：
 *   航点下潜会重复回到 [WARP_TRANSIT]，脚本只把它记为"非单调"，不算失败。
 * - 令牌**只增不改**：改名等于让所有历史日志与脚本判据失效。
 *
 * ## 与 `WarpPhase` / `SurfacePhase` 的关系
 *
 * 那两者是领域状态机（有转移守卫），这里是**日志词汇表**。映射函数放在组合根
 * （`PortholeEditorHost.flowStageOf`），因为它们不应该反向依赖日志。
 */
enum class FlowStage(
    /** 日志里 `stage=` 后面的稳定令牌（英文大写、下划线）。 */
    val token: String,
    /** 给人看的中文名（只出现在汇总 / 报错里，不进机器判据）。 */
    val labelZh: String,
    /** 流程先后序号（同一趟里单调不减；重复回到更早的段属于合法回退）。 */
    val order: Int,
) {

    /** 锁定 / 清空导航目标（跃迁的起点；也可能停在"锁着但没升档"）。 */
    WARP_LOCK("WARP_LOCK", "锁定目标", 10),

    /** 船头自动对准目标（约 0.6 s）。 */
    WARP_ALIGN("WARP_ALIGN", "跃迁对齐", 20),

    /** 3 s 充能（档位被挂起，完成后才真正入档）。 */
    WARP_CHARGE("WARP_CHARGE", "跃迁充能", 30),

    /** 已在跃迁途中，退出窗口尚未打开。 */
    WARP_TRANSIT("WARP_TRANSIT", "跃迁中", 40),

    /** 10 s 退出窗口已打开（含每秒剩余时间）。 */
    WARP_WINDOW("WARP_WINDOW", "退出窗口", 50),

    /** 到站判定的那一次（抵达 / 航点 / 飞越 / 空中退出）。 */
    WARP_ARRIVE("WARP_ARRIVE", "抵达判定", 60),

    /** 落点行星系的预加载与天体挂台（看见窗外天体之前的那一步）。 */
    ARRIVAL_BODIES("ARRIVAL_BODIES", "抵达天体", 70),

    /** 抵达扑面：观测距从"看得见整个行星系"收到落点距（约 5 s）。 */
    ARRIVAL_APPROACH("ARRIVAL_APPROACH", "抵达扑面", 80),

    /** 地表接近：从当前高度降到摆平高度（200 m）。 */
    SURFACE_APPROACH("SURFACE_APPROACH", "接近地表", 90),

    /** 摆平：停在摆平高度把船底转到当地水平面。 */
    SURFACE_LEVEL("SURFACE_LEVEL", "摆平", 100),

    /** 扫描：慢速水平飞，找一块足迹判定为 `READY` 的地面（60 s 超时）。 */
    SURFACE_SCAN("SURFACE_SCAN", "扫描落点", 110),

    /** 垂直下降：从摆平高度降到 5 m 悬停高度。 */
    SURFACE_DESCENT("SURFACE_DESCENT", "垂直下降", 120),

    /** 已停靠：5 m 悬停、输入全锁，等起飞。 */
    DOCKED("DOCKED", "停靠", 130),

    /** 起飞：从 5 m 升到 100 m 飞行地板。 */
    TAKEOFF("TAKEOFF", "起飞", 140),

    /** 交回飞行：地板恢复 100 m，航线可以接着飞下一段。 */
    FLIGHT_RESUME("FLIGHT_RESUME", "交回飞行", 150),
    ;

    companion object {

        /**
         * 一次**完整产品流程**期望出现的阶段（顺序即先后）。
         *
         * 只列"从零起跳"的路径：跃迁 → 抵达 → 降落 → 起飞 → 交回飞行。
         * 调试摆位（`arrival` / `land` / `installDebugLand`）不会产生前半段，
         * 用这张表判"全流程跑通"时**必须**从真实跃迁开始，不许拿摆位补足
         * （[`first-principles.mdc`](../../../../../.cursor/rules/first-principles.mdc) §四）。
         */
        val FULL_FLOW: List<FlowStage> =
            listOf(
                WARP_LOCK,
                WARP_ALIGN,
                WARP_CHARGE,
                WARP_TRANSIT,
                WARP_WINDOW,
                WARP_ARRIVE,
                ARRIVAL_BODIES,
                ARRIVAL_APPROACH,
                SURFACE_APPROACH,
                SURFACE_LEVEL,
                SURFACE_SCAN,
                SURFACE_DESCENT,
                DOCKED,
                TAKEOFF,
                FLIGHT_RESUME,
            )

        /** 按令牌反查；未知令牌返回 `null`（脚本 / 日志解析用，不抛异常）。 */
        fun byToken(token: String): FlowStage? = entries.firstOrNull { it.token == token }
    }
}
