package com.spacetraveler.musicbox.playback

import kotlin.math.PI

/**
 * 唱针（铃铛）与播放进度的换算（纯函数，2026-12-12 需求 4/5）。
 *
 * ## 需求原话拆成三条几何事实
 *
 * | 需求 | 几何表达 |
 * | --- | --- |
 * | 「铃铛放置在哪个经度，哪个位置即为此音乐的播放位置」 | 第一次放上带的那一点是**起点经度** `start` |
 * | 「自转 1 圈即播放完毕」 | 进度 `p ∈ [0,1]`，唱针沿带反向走 `2π·p` |
 * | 「落点是当前歌曲条带上的位置 → 按条带位置与起点算新进度」 | `p = wrap(start − drop) / 2π` |
 *
 * ## 为什么唱针要"反向"走
 *
 * 唱片自转是 `+经度` 方向（球体本地经度转到世界经度是 `world = local + spin`）。
 * 铃铛是**世界固定**的唱针，所以它相对唱片本地的经度随自转**减小**：
 *
 * ```text
 * needleLocal(t) = start − 2π · p(t)
 * ```
 *
 * 这也是"进度填色从起点长到唱针"能同时成立的原因：填色弧 = `[唱针, 起点]`，
 * 其扫角正好是 `2π·p`。
 *
 * ## 0/2π 环绕
 *
 * 一切经度先归一到 `[0, 2π)` 再相减，避免"放回 0° 附近"时出现 `−6.28` 的进度。
 */
object PlayheadMath {

    /** 一整圈（弧度）。 */
    const val TWO_PI: Float = (2.0 * PI).toFloat()

    /** 把角度归一化到 `[0, 2π)`。 */
    fun wrapLongitude(radians: Float): Float {
        val wrapped = radians % TWO_PI
        return if (wrapped < 0f) wrapped + TWO_PI else wrapped
    }

    /**
     * 播放进度（`0..1`）。
     *
     * @param audioFraction 平台音频进度；`null` / 非有限值 / 越界都按 0 处理
     */
    fun progressOf(audioFraction: Float?): Float {
        val value = audioFraction ?: return 0f
        if (!value.isFinite()) return 0f
        return value.coerceIn(0f, 1f)
    }

    /**
     * 唱针此刻的**本地**经度（弧度）。
     *
     * @param startLongitudeRad 这首歌的起点经度（第一次放上带的那一点，本地系）
     * @param progress 播放进度 `0..1`
     */
    fun needleLongitudeRad(startLongitudeRad: Float, progress: Float): Float =
        wrapLongitude(startLongitudeRad - TWO_PI * progress.coerceIn(0f, 1f))

    /**
     * 铃铛落在 [dropLongitudeRad] 时，歌曲应跳到哪个进度（"搓唱片"）。
     *
     * @param startLongitudeRad 这首歌的起点经度（本地系）
     * @param dropLongitudeRad 铃铛落点的本地经度
     * @return `[0, 1)`；`0` = 正好落在起点
     */
    fun progressAtDrop(startLongitudeRad: Float, dropLongitudeRad: Float): Float =
        wrapLongitude(startLongitudeRad - dropLongitudeRad) / TWO_PI

    /** 进度填色的起始经度 = 唱针经度（弧从唱针往起点方向长）。 */
    fun fillStartLongitudeRad(startLongitudeRad: Float, progress: Float): Float =
        needleLongitudeRad(startLongitudeRad, progress)

    /** 落带时盘面的角度不跳变，续播时扣掉已经走过的角度。 */
    fun spinOriginAtDrop(spinRad: Float, seekFraction: Float): Float =
        wrapLongitude(spinRad - TWO_PI * seekFraction)

    /** 进度填色的扫角（弧度）= `2π · p`。 */
    fun fillSweepRad(progress: Float): Float = TWO_PI * progress.coerceIn(0f, 1f)

    /**
     * 世界经度 → 天体本地经度。
     *
     * `world = local + spin`（[com.spacetraveler.musicbox.orbit.OrbitKinematics] 的自转方向），
     * 所以本地 = 世界 − 自转。
     */
    fun toLocalLongitude(worldLongitudeRad: Float, spinRad: Float): Float =
        wrapLongitude(worldLongitudeRad - spinRad)

    /** 天体本地经度 → 世界经度。 */
    fun toWorldLongitude(localLongitudeRad: Float, spinRad: Float): Float =
        wrapLongitude(localLongitudeRad + spinRad)
}
