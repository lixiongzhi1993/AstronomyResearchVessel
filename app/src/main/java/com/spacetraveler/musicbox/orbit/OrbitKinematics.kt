package com.spacetraveler.musicbox.orbit

import kotlin.math.PI
import kotlin.math.pow

/**
 * 轨道运动与自转的相位推进（纯函数，便于断言"同一时刻位置一致"）。
 *
 * ## 两条时间轴
 *
 * | 时间轴 | 角速度 | 谁决定 |
 * | --- | --- | --- |
 * | 公转 | 最内轨 0.15 rad/s（≈8.6°/s），随半径按 `r^0.75` 衰减 | [orbitOmegaRadiansPerSecond]；**不做开普勒**（`r^1.5` 会让最外圈慢到看上去不动） |
 * | 自转 | 空闲 10°/s；播放时 `360° / 曲目时长` | [PlaybackSession] 决定 |
 *
 * 相位都用**弧度**存放（渲染层直接喂 `cos/sin`），只在日志与 UI 里转成度。
 */
object OrbitKinematics {

    /**
     * 最内轨（0.20 m）的公转角速度（弧度/秒）。
     *
     * 2026-12-08 负责人反馈"公转速度过快"，定为主观可接受的 **当前值的 1/3**：
     * 0.45 / 3 = 0.15 rad/s ≈ 8.6 °/s（最内轨约 42 s 一圈）。
     * 这只是暂定值，调它只改这一个常量。
     */
    const val INNERMOST_ORBIT_RAD_PER_SECOND: Float = 0.15f

    /** 公转角速度随半径衰减的幂次（见 [orbitOmegaRadiansPerSecond]）。 */
    const val ORBIT_RADIUS_FALLOFF_EXPONENT: Double = 0.75

    /** 轨道半径的参考值（米）：0 号槽，衰减公式以它为 1。 */
    const val ORBIT_RADIUS_REFERENCE_M: Float = 0.20f

    /** 空闲自转角速度（度/秒）。 */
    const val IDLE_SPIN_DEGREES_PER_SECOND: Float = 10f

    /** 赤道周长对应的自转角（弧度）。 */
    const val FULL_TURN_RADIANS: Float = (2.0 * PI).toFloat()

    private const val DEGREES_TO_RADIANS: Float = (PI / 180.0).toFloat()

    /**
     * 公转角速度（弧度/秒），随半径按 `r^0.75` 衰减。
     *
     * 用幂律而不是真开普勒（`r^-1.5`）：内圈 0.15 rad/s ≈ 42 s 一圈，
     * 外圈若按 1.5 次方会慢到 4 分钟一圈，模拟器上根本看不出在动。
     * 0.75 次方 → 最外轨约 3 分钟一圈，既"内外不同速"又"看得出在公转"。
     *
     * @param radiusM 轨道半径（米）；`<= 0` 按参考半径处理
     */
    fun orbitOmegaRadiansPerSecond(radiusM: Float): Float {
        val ratio = (radiusM / ORBIT_RADIUS_REFERENCE_M).coerceAtLeast(1e-3f)
        return INNERMOST_ORBIT_RAD_PER_SECOND / ratio.toDouble().pow(ORBIT_RADIUS_FALLOFF_EXPONENT).toFloat()
    }

    /**
     * 推进公转相位。
     *
     * @param phaseRad 当前相位（弧度）
     * @param deltaSeconds 帧间隔（秒）；负数按 0 处理
     * @return 新相位，保持在 `[0, 2π)`
     */
    fun advanceOrbit(phaseRad: Float, deltaSeconds: Float): Float =
        wrapRadians(phaseRad + INNERMOST_ORBIT_RAD_PER_SECOND * deltaSeconds.coerceAtLeast(0f))

    /**
     * 播放时的自转角速度（弧度/秒）。
     *
     * @param durationMs 曲目时长（毫秒）；`<= 0` 时退回空闲速度（防止除零）
     */
    fun playingSpinRadiansPerSecond(durationMs: Long): Float {
        if (durationMs <= 0L) return IDLE_SPIN_DEGREES_PER_SECOND * DEGREES_TO_RADIANS
        return FULL_TURN_RADIANS / (durationMs / 1000f)
    }

    /**
     * 推进自转相位。
     *
     * @param spinRad 当前自转角（弧度）
     * @param radiansPerSecond 角速度（弧度/秒）
     * @param deltaSeconds 帧间隔（秒）
     */
    fun advanceSpin(spinRad: Float, radiansPerSecond: Float, deltaSeconds: Float): Float =
        wrapRadians(spinRad + radiansPerSecond * deltaSeconds.coerceAtLeast(0f))

    /**
     * 自转四元数 `(x, y, z, w)`：**绕局部 +Y（北极）转** [spinRad]。
     *
     * ## 为什么是这个轴
     *
     * 球网格的北极在局部 `+Y`（`BodyBake` 的 UV 约定：`v = 1 − 纬度比`），纬度带与铃铛
     * 也都按 `+Y` 摆放。所以"绕南北极连线自转、北极始终朝上"就是绕 `+Y`；
     * 绕 X / Z 都会把北极甩到侧面，看起来像躺着翻滚（2026-12-08 用户报"自转方向不对"）。
     *
     * 单独做成纯函数是为了能在 JVM 上锁住这条不变式：`x = z = 0`、`y² + w² = 1`。
     *
     * @return 四元数分量 `[x, y, z, w]`
     */
    fun spinQuaternion(spinRad: Float): FloatArray {
        val half = spinRad * 0.5f
        return floatArrayOf(0f, kotlin.math.sin(half), 0f, kotlin.math.cos(half))
    }

    /**
     * 天体表面某点的**当前经度**（弧度，`[0, 2π)`）。
     *
     * 铃铛固定在天体表面的某个局部经度上，天体自转 `spinRad` 后它转到
     * `local + spin`。音频位置与它保持同步（`audioPosition = λ / 2π × duration`）。
     *
     * @param localLongitudeRad 该点在**天体本地**的经度
     * @param spinRad 天体已自转的角度
     */
    fun surfaceLongitude(localLongitudeRad: Float, spinRad: Float): Float =
        wrapRadians(localLongitudeRad + spinRad)

    /**
     * 把播放进度换算回自转角（用于"以音频为准"的校准）。
     *
     * @param positionMs 音频当前播放位置（毫秒）
     * @param durationMs 曲目时长（毫秒）
     * @return 对应自转角（弧度），`[0, 2π)`
     */
    fun spinFromPlayback(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        val ratio = (positionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0)
        return (ratio * 2.0 * PI).toFloat()
    }

    /** 放置后的"飞向轨道"时长（秒）：太短像瞬移，太长玩家以为没吸附。 */
    const val PLACEMENT_TRANSIT_SECONDS: Float = 0.7f

    /**
     * 放置过程中的**当前轨道半径**：从松手点的距离平滑过渡到该轨半径。
     *
     * 需求（2026-12-08）「松手时按距离最近的空闲轨道球面自行飞过去形成新的轨道」：
     * 天体不能就地跳到环上，要有可见的位移过程（原则 2"过渡必须连续"）。
     * 用 ease-out 三次曲线：先快后慢、末端速度为 0，正好接上等速公转。
     *
     * @param startRadiusM 松手点到核心的距离（米）
     * @param targetRadiusM 目标轨道半径（米）
     * @param elapsedSeconds 放置开始后经过的时间（秒）
     * @param durationSeconds 总时长（秒）；`<= 0` 直接返回目标值
     * @return 这一帧应该使用的半径（米），单调、不超调
     */
    fun placementTransitRadiusM(
        startRadiusM: Float,
        targetRadiusM: Float,
        elapsedSeconds: Float,
        durationSeconds: Float = PLACEMENT_TRANSIT_SECONDS,
    ): Float {
        if (durationSeconds <= 0f) return targetRadiusM
        val progress = (elapsedSeconds / durationSeconds).coerceIn(0f, 1f)
        val eased = 1f - (1f - progress) * (1f - progress) * (1f - progress)
        return startRadiusM + (targetRadiusM - startRadiusM) * eased
    }

    /** 归一化到 `[0, 2π)`（负角也正确）。 */
    fun wrapRadians(angle: Float): Float {
        var value = angle % FULL_TURN_RADIANS
        if (value < 0f) value += FULL_TURN_RADIANS
        return value
    }
}
