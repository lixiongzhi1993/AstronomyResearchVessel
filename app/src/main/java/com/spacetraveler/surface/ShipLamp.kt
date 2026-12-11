package com.spacetraveler.surface

/**
 * 载具照明灯（船体照向地表的灯）的照度模型：**纯函数，无 SDK 类型，可 JVM 单测**。
 *
 * ## 为什么需要它
 *
 * 2026-12-11 用户反馈"舷窗里地形都是黑色剪影"。查下来不是没材质、也不是没光照：
 * 船在火星夜面（`太阳·地法线 = −0.92`），地形照度只剩 `TC_AMBIENT_NIGHT_WITH_ATMOSPHERE`，
 * 脚下实测 (4, 2, 1)/255，与夜空底色（约 38/255）比就是一块黑影。
 *
 * 环境光抬高只能给**整片**地表补一层平光：它没有方向，看不出坡向，也不代表任何东西在发光。
 * 载具灯是另一件事 —— 它是**船上的灯**，只照船附近，且随法线朝向变化，能把落点的起伏照出来。
 *
 * ## 分工（不要混）
 *
 * | 现象 | 归谁 |
 * | --- | --- |
 * | 夜面整片地面比夜空还黑 | 环境光地板 `SurfaceColorizer.AMBIENT_NIGHT_*` |
 * | 落点附近的地形起伏看不见 | 本灯的 `facing` 项 + 距离衰减 |
 * | 舱内 / 出舱后身边一圈亮 | `AvatarLamp` / `AvatarLampGlow`（那是"人带着的灯"） |
 *
 * ## 权威在哪
 *
 * `terrainChunk.glsl` 的 `tcShipLampAt` 与本类是**同一条公式的两份实现**（着色器读不到
 * Kotlin 侧的常量，平台没有共享常量的通道）。所以：
 * - 本类常量是**权威**，GLSL 侧的 `TC_SHIP_LAMP_*` 由 JVM 结构锁
 *   （`ShipLampTest`）逐值比对，漂了直接失败；
 * - 改公式时两边一起改，测试会卡住只改一边的情况。
 *
 * ## 坐标与单位
 *
 * - 距离：米（片元到灯心的**直线光程**）。
 * - 增益：无量纲，加在 `lightFactor` 上（与 `TC_DIFFUSE × lambert` 同量纲，满昼 `TC_DIFFUSE = 0.70`）。
 * - `facing`：法线与"片元 → 灯"方向的点积（−1…1），越接近 1 表示这个面正对灯。
 */
object ShipLamp {

    /**
     * 距离衰减长度（米）：`falloff = 1 / (1 + (d/L)²)`。
     *
     * 600 m 的取值依据（一次算完，不再靠扫值）：
     * - 100 m 高度（`T3` 接管后常见的悬停高度）→ 0.97，落点几乎满亮；
     * - 600 m → 0.50（"还能看清"的边界）；
     * - 2 km → 0.08，5 km → 0.014（远山不该被船灯点亮）。
     *
     * 再大就变成"给整片地表补光"，与环境光地板重复；再小则 5 m 停靠时
     * 光斑只剩脚下几米，接不住"看清落点"这件事。
     */
    const val FALLOFF_M: Float = 600f

    /**
     * 背坡的照度保底份额（0–1）。
     *
     * 0.25：法线背对船的坡面仍留四分之一照度。取 0（纯余弦）会让地形褶皱里出现
     * **纯黑死区**，看上去像"那块地没画出来"而不是"背光"；取 1 则完全失去起伏感。
     */
    const val FACING_FLOOR: Float = 0.25f

    /**
     * 产品默认增益（无量纲，加到 `lightFactor` 上）。
     *
     * 0.45：地面照度从"只有环境光 0.12"变成 0.12 + 0.45 ≈ 0.57，约等于 0.8 × 满昼直射，
     * 夜面落点读得清起伏又不至于被照成白昼。上限见 [MAX_GAIN]。
     */
    const val DEFAULT_GAIN: Float = 0.45f

    /** 允许的增益上限：再高整片近场会过曝成白色，扫值也不需要。 */
    const val MAX_GAIN: Float = 1.5f

    /**
     * 把任意输入夹到合法增益；非有限值按 0（宁可关灯，也不要 NaN 交给 GPU）。
     *
     * @param value 期望增益（无量纲）
     * @return `0…[MAX_GAIN]` 的有限值
     */
    fun clampGain(value: Float): Float {
        if (!value.isFinite()) return 0f
        return value.coerceIn(0f, MAX_GAIN)
    }

    /**
     * 距离衰减（0–1）：`1 / (1 + (d/L)²)`。
     *
     * 用 1/(1+x²) 而不是 smoothstep：smoothstep 在截断距离处有一圈可见的**边界环**，
     * 而这条曲线的尾巴按 1/d² 掉、永远不到 0，远山只是暗下去，不会有环。
     *
     * @param distanceM 片元到灯心的光程（米）；负数按 0 处理
     * @return 1（灯心处）…0（无穷远）
     */
    fun falloffAt(distanceM: Float): Float {
        if (!distanceM.isFinite()) return 0f
        val ratio = distanceM.coerceAtLeast(0f) / FALLOFF_M
        return 1f / (1f + ratio * ratio)
    }

    /**
     * 朝向系数（[FACING_FLOOR]–1）：法线朝灯的面最亮。
     *
     * @param normalDotToLamp 法线与"片元 → 灯"单位方向的点积（−1…1）；区间外被夹住
     */
    fun facingAt(normalDotToLamp: Float): Float {
        if (!normalDotToLamp.isFinite()) return FACING_FLOOR
        val clamped = normalDotToLamp.coerceIn(0f, 1f)
        return FACING_FLOOR + (1f - FACING_FLOOR) * clamped
    }

    /**
     * 一点上的照度（0…gain），可断言的全部行为都在这里。
     *
     * @param distanceM 片元到灯心的光程（米）
     * @param normalDotToLamp 法线与"片元 → 灯"单位方向的点积（−1…1）
     * @param gain 灯增益（先经 [clampGain] 夹取）
     * @return 加到 `lightFactor` 上的照度；关灯（gain ≤ 0）时恒 0
     */
    fun illuminanceAt(distanceM: Float, normalDotToLamp: Float, gain: Float): Float {
        val clamped = clampGain(gain)
        if (clamped <= 0f) return 0f
        return clamped * falloffAt(distanceM) * facingAt(normalDotToLamp)
    }
}
