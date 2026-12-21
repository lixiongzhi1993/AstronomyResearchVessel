package com.spacetraveler.flight

import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.SpeedBand

/**
 * 行星系超巡速度区间的**尺度定标**：按"当前所在行星系有多大"决定这一档能多快。
 *
 * ## 为什么不再用一个常数（2026-11-18 负责人需求）
 *
 * 原实现把超巡上限写死 `200.1c`（[ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND]）。问题是
 * **同一个 200c 在不同大小的行星系里含义完全不同**：
 *
 * | 行星系 | 直径 | 200c 横穿用时 | 观感 |
 * | --- | --- | --- | --- |
 * | 太阳系（最外 阋神星 67.8 AU） | 135.6 AU | 5.6 分钟 | 勉强够看 |
 * | 黑洞测试系（最外 白矮星 2.0 AU） | 4.0 AU | **10 秒** | 一眨眼到对面 |
 * | 生成系（最外 0.5 AU 量级） | 1.0 AU | **2.5 秒** | 行星还没看清就飞过了 |
 *
 * 负责人给的规则是**按尺度反推**：
 *
 * > 行星系巡航的速度范围，根据当前所在行星系尺度动态调整（即抵达行星系时计算出巡航速度范围，
 * > 星系内直径飞行最长时间为 10 分钟计算），在虚空中巡航速度则使用当前默认范围。
 *
 * 于是上限 = `直径 ÷ 600 s`。小系自然慢下来（观光节奏），大系顶到默认上限为止
 * （不会为了"10 分钟"造出比默认更快的超巡）。
 *
 * ## 直径怎么取
 *
 * `2 × 最外侧绕转天体的轨道半长轴`（[PlanetarySystem.outermostSemiMajorAxisAu]）。
 * 取**轨道**而不是"脱离门槛"（那是最外侧轨道 × 4，见 `departureDetachDistanceAu`）：
 * 玩家真正会飞到的最远一颗天体在这一圈上，轨道以外是空的，飞过去没有可看的东西。
 *
 * ## 下限为什么不动
 *
 * `0.001c ≈ 300 km/s` 是草稿里写死的需求值（"超巡不能为 0"），也是"贴着天体贴地飞"
 * 与"系内巡航"之间的那一档缝隙。它不随系大小变：把下限也拉低会让小系里的
 * 微调段（杆位正中附近）变得比贴地速度还慢，与"超巡就是系内巡航"的语义冲突。
 *
 * ## 纯函数
 *
 * 不碰会话、不读时钟、不看帧率：同一个系永远算出同一个区间，所以 JVM 能锁。
 * 唯一的有状态处是"谁把它写进会话"（组合根，见 `PortholeEditorHost.updateSupercruiseBand`）。
 */
object SystemCruiseBand {

    /**
     * "横穿整个行星系直径"允许的最长用时（秒）：**10 分钟**（负责人 2026-11-18 定）。
     *
     * 600 s 与主循环 A 的单次活动预算（5–15 分钟）同量级：一次横穿刚好吃掉半次观光，
     * 玩家不会觉得"这个系小得没东西可看"，也不会觉得"飞了半天还在半路"。
     */
    const val DIAMETER_TRANSIT_SECONDS = 600.0

    /**
     * 一光…一**天文单位**的公里数（IAU 2012 定义值，精确）。
     *
     * 写成常数而不是引用 `SurfaceProximity.METERS_PER_AU`：那一份是"地球半径口径"的
     * 空间尺度模块，飞行包引用它会把 `surface` 拖进来。两者的一致性由
     * `SystemCruiseBandTest` 用 `SystemCruiseState.AU_PER_SECOND_AT_C` 反算校验。
     */
    private const val KILOMETERS_PER_AU = 149_597_870.7

    /**
     * 小系兜底：定标出的上限至少是本档下限的这个倍数。
     *
     * 10 倍保证"对数杆"还有意义（见 `ThrottleLever` 的对数映射：区间比 1 的话整根杆
     * 都给出同一个速度）。只有当最外侧轨道 < 约 1.2 AU 的**极小系**才触发，
     * 实际数据里只有黑洞测试系（4 AU 直径）贴着这条线附近。
     */
    private const val MIN_MAX_TO_MIN_RATIO = 10.0

    /**
     * 虚空（不在任何行星系里）用的**默认区间**：与写死时代完全一致。
     *
     * `0.001c … 200.1c`。保留它作为"上限的天花板"：任何系算出的上限都不会超过这里，
     * 所以"最大速度"这条产品红线不随系变化。
     */
    val DEFAULT: SpeedBand get() = ThrottleTier.SUPERCRUISE.speedBandKmPerSecond()

    /**
     * 行星系的**直径**（AU）：`2 × 最外侧绕转天体的半长轴`。
     *
     * @param system 行星系
     * @return 直径（AU）；没有绕转天体时返回 0（调用方会退回 [DEFAULT]）
     */
    fun spanAuOf(system: PlanetarySystem): Double = 2.0 * system.outermostSemiMajorAxisAu

    /**
     * 某个行星系应有的超巡区间。
     *
     * @param system 行星系
     * @return 速度区间（km/s）；尺度非法（没有绕转天体 / NaN）时退回 [DEFAULT]
     */
    fun forSystem(system: PlanetarySystem): SpeedBand = forSpanAu(spanAuOf(system))

    /**
     * 给定直径算超巡区间。
     *
     * ## 公式
     *
     * `v_max = spanAu ÷ 600 s × 1 AU 的公里数`，再夹到
     * `[下限 × 10, 默认上限]`：
     *
     * | 直径 | v_max | 说明 |
     * | --- | --- | --- |
     * | 4 AU（黑洞测试系） | 9.97×10⁵ km/s（3.32c） | 横穿 600 s |
     * | 135.6 AU（太阳系） | 3.38×10⁷ km/s（112.7c） | 横穿 600 s |
     * | 240 AU 以上 | 5.999×10⁷ km/s（200.1c） | 顶到默认上限，横穿 < 600 s |
     * | 0.01 AU | 3000 km/s（下限 × 10） | 触底兜底，横穿 600 s 太快，但杆还有行程 |
     *
     * @param spanAu 行星系直径（AU）
     * @return 速度区间（km/s）；非有限或 `<= 0` 时返回 [DEFAULT]
     */
    fun forSpanAu(spanAu: Double): SpeedBand {
        if (!spanAu.isFinite() || spanAu <= 0.0) return DEFAULT
        val min = ThrottleTier.SUPERCRUISE_MIN_KM_PER_SECOND
        val rawMax = spanAu / DIAMETER_TRANSIT_SECONDS * KILOMETERS_PER_AU
        if (!rawMax.isFinite()) return DEFAULT
        val max = rawMax.coerceIn(min * MIN_MAX_TO_MIN_RATIO, ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND)
        return SpeedBand(min, max)
    }

    /**
     * 这个区间横穿 [spanAu] 需要多少秒（**只给测试与日志用**）。
     *
     * 它存在的意义是把"10 分钟"这条规则写成可断言的等式：
     * `transitSeconds(spanAu, forSpanAu(spanAu))` 必须在未被上下限夹住时回到 600。
     *
     * @param spanAu 直径（AU）
     * @param band 本次使用的区间
     * @return 用时（秒）；输入非法时返回 `NaN`
     */
    fun transitSeconds(spanAu: Double, band: SpeedBand): Double {
        if (!spanAu.isFinite() || spanAu <= 0.0) return Double.NaN
        if (!(band.max > 0.0) || !band.max.isFinite()) return Double.NaN
        val auPerSecond = band.max / KILOMETERS_PER_AU
        return spanAu / auPerSecond
    }
}
