package com.spacetraveler.portal

import kotlin.math.sin

/**
 * 紫色光幕（需求 R10）的**纯曲线**：门后的内容还没装配好时，把洞口盖成一块紫色；
 * 内容就绪后 `0.8 s` 内淡出。
 *
 * ## 为什么要盖住而不是"什么都不画"
 *
 * 舱内门的窗内是**借来的** `UniverseWorld@shared`：地形第一批块（`TerrainTakeoverGate`）
 * 要 1–8 s 才到。这段时间洞里是空的（黑 / 透出舱壁阴影），玩家看到的是"门是坏的"。
 * 紫色是项目里唯一的"正在装配"色（与地表 `SurfaceWorldRig` 的全屏蓝幕是同一叙事），
 * 但它只盖**洞口**，不是整屏 —— 房间本身早就可看，没理由把整个视野压掉。
 *
 * ## 为什么带一点点呼吸
 *
 * 定值半透明会让"卡住了"和"在加载"看起来一样。`±0.16` 的慢呼吸（`2.4 rad/s`）
 * 让画面自己在动，玩家就知道还在等。幅度与地表全屏幕蓝幕**同一套参数**
 * （施工图 §12「紫幕沿用蓝幕那套参数，只把 RGB 换成紫」）：两处是同一个叙事，
 * 换一套曲线只会让"加载中"看起来有两种含义。
 *
 * ## 为什么淡出而不是直接消失
 *
 * 硬切会让"地形出现"和"紫幕消失"变成同一帧的两个突变；`0.8 s` 线性淡出让地形
 * 先透出来，玩家能看见"门里的世界长出来了"。
 *
 * ## 超时兜底
 *
 * 内容可能**永远**不就绪（地形失败 / 世界没接管）。`30.0 s` 之后按就绪处理并淡出，
 * 让玩家至少能看见洞里到底有什么，而不是对着一块紫板等到下线
 * （`modular-decoupling.mdc` §三：一切外部等待都要有超时与降级）。
 *
 * 全部是纯函数：`JVM` 可测（见 `PortalLoadingCurtainTest`）。
 */
object PortalLoadingCurtain {

    /** 光幕的红色分量（线性 RGB）：`0.62` 偏洋红，与地表蓝幕区分得开。 */
    const val RED: Float = 0.62f

    /** 光幕的绿色分量：`0.40` —— 压绿才显得紫。 */
    const val GREEN: Float = 0.40f

    /** 光幕的蓝色分量：`1.00` 满蓝。 */
    const val BLUE: Float = 1.00f

    /** 加载期的基准不透明度：`0.62`，与地表全屏幕蓝幕同一个值。 */
    const val BASE_OPACITY: Float = 0.62f

    /** 呼吸幅度（不透明度）：`±0.16`，与地表全屏幕蓝幕同一个值。 */
    const val PULSE_AMPLITUDE: Float = 0.16f

    /** 呼吸角速度（弧度 / 秒）：`2.4`（`2.6 s` 一个来回），与地表全屏幕同一个节奏。 */
    const val PULSE_RAD_PER_SECOND: Double = 2.4

    /** 淡出时长（秒）：`0.8`，与地表全屏幕蓝幕同一条曲线。 */
    const val FADE_SECONDS: Double = 0.8

    /**
     * 等内容的超时（秒）：`30.0`。
     *
     * ## 为什么从 `8.0` 改成 `30.0`（2026-12-02 模拟器实测，BUG-0239）
     *
     * `8.0` 是按"内容侧的建网格量级约 `1 s`"留 8 倍余量定的，但那次估算漏了**槽位池装配**：
     * `board` 之后 `T3-POOL` 建满 64 个槽位实测 **3.7 s**（均 58.3 ms / 槽），
     * 之后才轮到流式调度，前 9 块上屏又多花十几秒。仪表面板上量到的时间线：
     * 紫幕亮起 `03:01:10.4` → 槽位建满 `03:01:23.3` → `在画` 首次 ≥ 9 约 `03:01:31.7`
     * ⇒ **内容真正可看要约 21 s**。旧值 `8.0` 会在内容到来前 13 s 就放弃，
     * 洞门随后空着（玩家看到的是"门坏了"），正是 R10 要避免的那一帧。
     *
     * `30.0` = 实测 `21 s` 的 1.4 倍余量。超时仍只是**最后兜底**：正常路径由
     * `TerrainSurfaceRig.apertureContentReady`（接管门同一条门槛）在内容可看的那一帧淡出。
     * 真机比模拟器快，超时只会更少被碰到。
     */
    const val TIMEOUT_SECONDS: Double = 30.0


    /**
     * 某时刻的光幕不透明度。
     *
     * @param loadingSinceNanos 开始等内容的时刻（`System.nanoTime()`）
     * @param readyAtNanos 内容就绪的时刻；`null` = 还在等
     * @param nowNanos 当前时刻（`System.nanoTime()`）
     * @return `0..1`；`0` 表示不用画（调用方据此隐藏实体）
     */
    fun opacityAt(loadingSinceNanos: Long, readyAtNanos: Long?, nowNanos: Long): Float {
        if (readyAtNanos == null) {
            // 超时兜底：按"就绪时刻 = 加载起点 + 超时"算，等价于"从超时那一刻开始淡出"。
            // 放在纯函数里而不是调用方，是为了让"加载中 / 超时后 / 淡出完"三种画面
            // 都只由这一个函数决定（调用方不需要第二个状态位）。
            val timeoutAt = loadingSinceNanos + (TIMEOUT_SECONDS * NANOS_PER_SECOND).toLong()
            if (nowNanos < timeoutAt) {
                return pulseAt((nowNanos - loadingSinceNanos) / NANOS_PER_SECOND)
            }
            return fadeAfter(loadingSinceNanos, timeoutAt, nowNanos)
        }
        return fadeAfter(loadingSinceNanos, readyAtNanos, nowNanos)
    }

    /**
     * 从 [startNanos] 起按呼吸值、到 [fadeFromNanos] 开始线性淡出。
     *
     * @param loadingSinceNanos 开始等内容的时刻
     * @param fadeFromNanos 淡出起点（就绪时刻或超时时刻）
     * @param nowNanos 当前时刻
     */
    private fun fadeAfter(loadingSinceNanos: Long, fadeFromNanos: Long, nowNanos: Long): Float {
        // 从"淡出起点那一刻的呼吸值"开始：不从 BASE 重新起算，避免就绪瞬间跳一下
        val fadeStart = pulseAt((fadeFromNanos - loadingSinceNanos) / NANOS_PER_SECOND)
        val progress = ((nowNanos - fadeFromNanos) / NANOS_PER_SECOND / FADE_SECONDS).coerceIn(0.0, 1.0)
        return (fadeStart.toDouble() * (1.0 - progress)).toFloat().coerceIn(0f, 1f)
    }

    /**
     * 呼吸曲线：`[BASE_OPACITY] ± [PULSE_AMPLITUDE]`。
     *
     * 时刻为负（时钟抖动 / 就绪时刻早于加载时刻）时按 `0` 处理，不让 `sin` 出负相位。
     *
     * @param elapsedSeconds 已等待的秒数
     */
    fun pulseAt(elapsedSeconds: Double): Float {
        val elapsed = elapsedSeconds.coerceAtLeast(0.0)
        val wave = sin(elapsed * PULSE_RAD_PER_SECOND)
        return (BASE_OPACITY + (PULSE_AMPLITUDE * wave).toFloat()).coerceIn(0f, 1f)
    }

    /** 每秒的纳秒数（本文件内换算用）。 */
    private const val NANOS_PER_SECOND: Double = 1_000_000_000.0
}
