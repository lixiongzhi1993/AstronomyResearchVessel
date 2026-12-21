package com.spacetraveler.star

/**
 * 星体动画（自转 / 脉动）**写 ECS 的频率**。
 *
 * ## 为什么要降频（官方依据）
 *
 * 官方经验 `only-submit-materially-changed-ecs-values`：
 * 高频 ECS 写入会产生「客户端提交 + Binder 传递 + 引擎侧同步」的工作，
 * 应用只控制得了"改不改、改多频"，并要求**对非关键状态降频**。
 *
 * 星体的自转与脉动原本逐帧写（光球 1 次四元数、日冕 1 次、日珥 1 次、
 * 两个材质色各 1 次 = **每帧 5 次**）。但这些量的**实际变化量**远低于人眼阈值：
 *
 * | 量 | 角速度 / 周期 | 90 fps 下每帧变化 | 12 Hz 下每步变化 |
 * | --- | --- | --- | --- |
 * | 光球自转 | 0.25 °/s | 0.0028° | 0.021° |
 * | 日冕自转 | −0.06 °/s | 0.0007° | 0.005° |
 * | 日珥脉动 | 7 s 周期、±0.25 | ±0.0008 | ±0.006 |
 * | 日冕脉动 | 11 s 周期、±0.08 | ±0.0002 | ±0.0015 |
 *
 * 12 Hz 时相邻两次写入之间只差 0.021°，观感与逐帧无异；而每秒写入次数
 * 从 `5 × 90 = 450` 降到 `5 × 12 = 60`（−87%）。
 *
 * ## 实测单价与"12 Hz 是上限，不是实测值"（2026-11-02，模拟器）
 *
 * `atrace` 抓应用自埋切片 `ST/starAnimation` 统计 180 帧：144 帧 < 50 µs（跳过），
 * 30 帧 > 200 µs（真正写），写入段合计 91.8 ms ⇒ **单次批量写 ≈ 3.0 ms**
 * （p99 7.4 ms，最大 12 ms）。即"每帧写一次"在 60 fps 下是每帧固定 3 ms 的成本。
 *
 * 实测**写入间隔中位 99.9 ms（10.0 Hz）而不是 83.3 ms**：写入只能落在帧边界上，
 * 60 fps 下 5 帧 = 83.3 ms 恰好卡在阈值边缘（浮点累加常常差一点），于是落到第 6 帧。
 * 所以 [WRITES_PER_SECOND] 应理解为**上限**，实际频率是 `ceil(1/12 ÷ 帧间隔)` 帧
 * —— 帧率越低，同一份代码写得更稀（15 fps 时约 7.5 Hz），只会更省，不会更费。
 * 见 KB `pico-emulator/05-observed-limits.md` C35。
 *
 * ## 为什么时间参数仍用真实秒（不是帧数）
 *
 * 只降低**写入频率**，不改变**动画速度**：调用方传进来的 `elapsedSeconds`
 * 是场景累计真实秒数，自转角度照它算。所以 30 / 72 / 90 Hz 的设备上，
 * 同一时刻的星体姿态一致，只是"多久更新一次画面"不同。
 *
 * ## 哪些**不能**降频
 *
 * - 抵达逼近（`PortholeSpace.setStarApproachProgress`）：只有 1.4 s，必须逐帧；
 * - 位置重算（`applyLayout`）：逼近进度与姿态一变就要立即生效，否则会出现"天体滞后"。
 *
 * 这两条走的是别的入口，不经过本对象。
 */
object StarAnimationCadence {

    /**
     * 每秒写入次数。
     *
     * 12 Hz 的依据：光球在 12 Hz 下每步 0.021°，仍小于人眼对缓慢旋转的分辨阈值
     * （约 0.05°）；再降到 6 Hz 就会出现可见的"一格一格"。可以调，调完看一眼自转即可。
     */
    const val WRITES_PER_SECOND = 12f

    /** 两次写入之间的最小间隔（秒）。 */
    const val MIN_INTERVAL_SECONDS = 1f / WRITES_PER_SECOND

    /**
     * 边界比较的容差（秒）。
     *
     * 为什么需要它：同一个时刻用"一次乘法"和"逐帧累加"算出来会差 1 个 ULP。
     * 实测 `2.0f + 1f/12f = 2.0833333f`，再减回 `2.0f` 得到 `0.08333331f`，
     * 比 `1f/12f = 0.083333336f` **小一点** —— 严格 `>=` 会让"刚好到期"这一帧随机不写。
     * 1 µs 相对 83 ms 可忽略，但足以吸收这个误差。
     */
    private const val BOUNDARY_EPSILON_SECONDS = 1e-6f

    /**
     * 这一帧该不该写 ECS。
     *
     * @param lastWrittenSeconds 上次写入时的场景秒数；`null` = 还没写过
     * @param elapsedSeconds 本帧的场景累计秒数
     * @return `true` = 该写
     */
    fun shouldWrite(lastWrittenSeconds: Float?, elapsedSeconds: Float): Boolean {
        if (!elapsedSeconds.isFinite()) return false
        val last = lastWrittenSeconds ?: return true
        // 时间倒退只可能是新会话 / 时钟被重置：此时必须写一次，否则动画会冻在上个会话的姿态
        if (elapsedSeconds < last) return true
        return elapsedSeconds - last >= MIN_INTERVAL_SECONDS - BOUNDARY_EPSILON_SECONDS
    }
}
