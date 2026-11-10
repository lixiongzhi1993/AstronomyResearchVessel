package com.spacetraveler.window.activity

/**
 * **世界级内容的档位**（ADR-0017 Phase 4 的「B 档视觉降档」）。
 *
 * ## 为什么世界级内容还要一个档
 *
 * Phase 3 之后 6 扇舷窗共用**一个** `SharedUniverseWorld`：星点层 / 晕圈层 / 深空层
 * / 天体层都是一份实体，被所有窗的 Portal 面共同引用。所以「只把外周那扇窗的星点关掉」
 * 在结构上做不到 —— 关掉就是 6 扇窗一起黑，包括玩家正看着的那扇。
 *
 * 于是世界级降档只能按一个**全局条件**生效：本帧**没有任何一扇窗处于 A 档（注视区）**。
 * 这个条件成立时，玩家看的不是任何一扇塑窗（在看房间 / HUD / 平板），
 * 窗外内容只落在视野外周 —— 那里把晕圈收掉、星点减到亮星，是能接受的取舍。
 *
 * ## 与逐窗档位的关系
 *
 * | 层 | 判定单位 | 档位来源 |
 * | --- | --- | --- |
 * | 星尘 / T2 曲壳带 | 每扇窗 | [WindowActivityTier]（A / B / C） |
 * | 星点 / 晕圈 / 深空 | 整个世界 | 本枚举（由 [WorldContentTierGate] 从逐窗档位汇总出来） |
 *
 * ## 明确不做的
 *
 * 深空层低清图集、T1 行星代理低模球**不在**本档范围内：前者要另建一份 2048×64 → 512×16
 * 的图集（实测建一次 1,092 ms），后者要第二套 icosphere 并重算接管阈值。两者都是
 * 「按层数乘」的工作量，等真机读数证明 GPU 侧真的需要再做。
 */
enum class WorldContentTier {
    /** 全质量：星点按 5.0 等上限（约 1638 颗）+ 亮星晕圈。 */
    FULL,

    /**
     * 轻量：星点按 4.0 等上限（约 500 颗）+ **关掉晕圈层**。
     *
     * 为什么先砍晕圈而不是先砍星点：晕圈是每颗亮星一个放大的加法四边形，
     * 覆盖面积是核心的 4–25 倍（加法混合 ⇒ 填充率成本高），而它在
     * 「一眼扫过」时的信息量远小于星点本身。
     */
    LIGHT,
}

/**
 * 把**逐窗**档位汇总成**世界级**档位（纯逻辑，可在 JVM 单测里把停留时间钉死）。
 *
 * ## 规则（两条，方向相反地不对称）
 *
 * | 事件 | 动作 | 为什么 |
 * | --- | --- | --- |
 * | 出现一扇 A 档窗 | **同一帧**回到 [WorldContentTier.FULL] | 玩家正看着那扇窗，晚一帧就是「看着糊」 |
 * | 连续 [holdSeconds] 没有 A 档窗、且**至少有一扇 B 档窗** | 降到 [WorldContentTier.LIGHT] | 扫视 20–50 ms、转头 0.3 s，1 s 足够把这些全部排除 |
 *
 * ## 为什么要求「至少一扇 B 档窗」
 *
 * 全部窗休眠（C 档）时 Portal 已关、世界根本不渲染，降档既没有收益，还会在
 * 「醒来 → 又睡」的边缘来回切可见性（外周对闪烁最敏感，ADR-0017 §3.3）。
 * 所以这个条件一不成立就当作 FULL，并清空计时。
 *
 * ## 为什么是 1 s
 *
 * 一阶平滑（`GazeDirectionSmoother`）已经把注视方向压到 200 ms 量级；
 * 这里的停留要排除的是「玩家正在转头找下一扇窗」这种**秒级以下**的间隙。
 * 1 s 之后仍然没有注视窗，说明玩家确实在看别处（HUD / 平板 / 房间）。
 * 停留越长，降档越少生效；取 1 s 是「宁可少降，不要闪」。
 *
 * @param holdSeconds 降到 LIGHT 前必须先持续「没有 A 档窗」的秒数；非正数按默认值处理
 */
class WorldContentTierGate(
    private val holdSeconds: Float = DEFAULT_WORLD_LIGHT_HOLD_SECONDS,
) {

    /** 「从哪一刻开始没有 A 档窗」；`null` = 当前不满足降档前提（或有 A 档窗）。 */
    private var noGazeSinceSeconds: Double? = null

    /**
     * 推进一帧。
     *
     * @param gazeWindowCount 本帧 A 档（注视区）窗数
     * @param peripheralWindowCount 本帧 B 档（外周、Portal 仍开着）窗数
     * @param nowSeconds 单调时钟（秒）。**必须与判档用的是同一个时钟**，
     *   否则停留计时与档位变化会互相错位
     * @return 本帧世界级档位
     */
    fun update(
        gazeWindowCount: Int,
        peripheralWindowCount: Int,
        nowSeconds: Double,
    ): WorldContentTier {
        // 有注视窗：立刻全质量。清计时，这样下一次"看别处"要重新数满 holdSeconds
        if (gazeWindowCount > 0) {
            noGazeSinceSeconds = null
            return WorldContentTier.FULL
        }
        // 没有可见的外周窗（全休眠 / 没有窗）：降档无意义，也避免醒来时的来回切
        if (peripheralWindowCount <= 0) {
            noGazeSinceSeconds = null
            return WorldContentTier.FULL
        }
        // 时钟无效时不要凭记忆降档：宁可保持全质量
        if (!nowSeconds.isFinite()) return WorldContentTier.FULL
        val since = noGazeSinceSeconds
        if (since == null) {
            noGazeSinceSeconds = nowSeconds
            return WorldContentTier.FULL
        }
        val dwell = nowSeconds - since
        // 时钟回退（理论上不该发生）：重新计时，不把负的停留当成"已经够久"
        if (!(dwell >= 0.0)) {
            noGazeSinceSeconds = nowSeconds
            return WorldContentTier.FULL
        }
        val hold = if (holdSeconds > 0f) holdSeconds else DEFAULT_WORLD_LIGHT_HOLD_SECONDS
        return if (dwell >= hold) WorldContentTier.LIGHT else WorldContentTier.FULL
    }

    /** 清空计时：下一次要重新数满 [holdSeconds]（切设置 / 重建场景后调用）。 */
    fun reset() {
        noGazeSinceSeconds = null
    }
}

/**
 * 星点 / 晕圈 / 轻量星点三层在某一档位下**该不该可见**。
 *
 * @property fullStarPoints 全量星点层（5.0 等上限，约 1638 颗）
 * @property starHalos 亮星晕圈层
 * @property lightStarPoints 轻量星点层（4.0 等上限，约 500 颗）
 */
data class SkyLayerVisibility(
    val fullStarPoints: Boolean,
    val starHalos: Boolean,
    val lightStarPoints: Boolean,
)

/**
 * 由档位算出三层的可见性（纯函数：可见性判定的**唯一**权威）。
 *
 * ## 为什么必须是一个纯函数
 *
 * 这三层可见性过去由三处各写一半（降档函数、图层补建、虚空档开关），
 * 每处只覆盖一部分条件，于是谁最后写谁赢：降档期间补建出来的星点层永远留在
 * 「全量可见」，从虚空档回来又把限额档的星点一起打开（BUG-0051）。
 * 把判定收成一个纯函数，写入方只剩一处，且分支能被 JVM 单测钉住。
 *
 * ## 四条规则
 *
 * | 条件 | 全量星点 | 晕圈 | 轻量星点 |
 * | --- | --- | --- | --- |
 * | 虚空档（`starCatalogAllowed = false`） | 关 | 关 | 关 |
 * | [WorldContentTier.FULL] | 开 | 开 | 关 |
 * | [WorldContentTier.LIGHT] 且轻量层已就绪 | 关 | 关 | 开 |
 * | [WorldContentTier.LIGHT] 但轻量层没建好 | **开** | 关 | 关 |
 *
 * 最后一行是刻意的降级：宁可少降，也不要在主线程现建一份网格（几百毫秒卡顿）。
 * 两套星点**永远不同时可见** —— 否则同一颗星会被画两遍，亮度翻倍。
 *
 * @param tier 世界级内容档
 * @param lightStarPointsReady 轻量星点实体是否已经挂在世界里
 * @param starCatalogAllowed 星表来的层是否允许存在（虚空档为 `false`）
 */
fun skyLayerVisibility(
    tier: WorldContentTier,
    lightStarPointsReady: Boolean,
    starCatalogAllowed: Boolean,
): SkyLayerVisibility {
    if (!starCatalogAllowed) {
        return SkyLayerVisibility(fullStarPoints = false, starHalos = false, lightStarPoints = false)
    }
    return when (tier) {
        WorldContentTier.FULL ->
            SkyLayerVisibility(
                fullStarPoints = true,
                // 晕圈只在全质量档开：覆盖面积是星点核心的 4–25 倍，填充率成本最高的一项
                starHalos = true,
                lightStarPoints = false,
            )
        WorldContentTier.LIGHT ->
            SkyLayerVisibility(
                fullStarPoints = !lightStarPointsReady,
                starHalos = false,
                lightStarPoints = lightStarPointsReady,
            )
    }
}

/**
 * 降档前必须先持续「没有注视窗」的默认秒数。
 *
 * 1 s：扫视 20–50 ms、转头 0.3 s 都在它之内，所以正常的注视切换不会触发降档；
 * 而「在看 HUD / 平板 / 房间」是秒级以上的状态，1 s 不会让降档迟迟不来。
 */
const val DEFAULT_WORLD_LIGHT_HOLD_SECONDS = 1.0f
