package com.spacetraveler.musicbox.orbit

import com.spacetraveler.math.Vec3
import kotlin.math.sqrt

/**
 * 中心模型的**延迟跟随**：天体与轨道晚 1 秒才动，且先加速、后匀速、再减速。
 *
 * ## 需求原文
 *
 * 「天体和天体轨道稍微延迟(1s延迟后根据与音乐模型的距离，先加速，后匀速，再减速，
 * 以跟上音乐模型的位置移动)地会跟随音乐模型被移动位置」
 *
 * ## 为什么是"先加速后减速"而不是"匀速追"
 *
 * 匀速追会在接近目标时**过冲**（一帧跨过目标再折回来），观感是"抖"。
 * 用梯形速度曲线时，末端速度由制动距离决定：
 *
 * ```text
 * v = min(v + a_accel·dt,  min(V_MAX, sqrt(2·a_decel·d)))
 * ```
 *
 * `sqrt(2·a·d)` 就是"以 `a_decel` 刹车还能停在目标上"的最大速度，
 * 所以接近目标时速度自然收敛到 0，不过冲、不抖。
 *
 * ## 延迟怎么实现
 *
 * 内部保留最近 [capacity] 帧的位置历史，每帧取 `now − delay` 时刻的插值位置作为目标。
 * 用**环形缓冲 + FloatArray**（每帧零分配）：本类在帧循环里被调用，不能每帧 new 对象。
 *
 * ## 一个刻意的取舍
 *
 * 延迟 1 s 意味着**松手那一秒内天体还在往"1 秒前的位置"走**。这是需求要的
 * "稍微延迟"；如果玩家把中心模型猛拽 1.5 m，天体最多落后 1.5 m 再追上来。
 * 边界球固定在**当前**中心，所以松手放置的判定用的是当下的位置，不受延迟影响。
 */
class CenterFollower(
    private val delaySeconds: Float = DEFAULT_DELAY_SECONDS,
    private val maxSpeedMps: Float = DEFAULT_MAX_SPEED_MPS,
    private val accelerationMps2: Float = DEFAULT_ACCELERATION_MPS2,
    private val decelerationMps2: Float = DEFAULT_DECELERATION_MPS2,
    capacity: Int = DEFAULT_CAPACITY,
) {

    private val capacity = capacity.coerceAtLeast(8)
    /** 每帧四个数：`t, x, y, z`（环形缓冲）。 */
    private val samples = FloatArray(this.capacity * 4)
    private var sampleCount = 0
    private var writeIndex = 0
    private var elapsedSeconds = 0f
    private var current: Vec3 = Vec3.ZERO
    private var speed: Float = 0f
    private var initialized = false

    /** 当前跟随位置（米）。中心模型还没初始化时是 [Vec3.ZERO]。 */
    val positionM: Vec3 get() = current

    /** 当前速度（m/s），供调试读数。 */
    val speedMps: Float get() = speed

    /**
     * 重置到某个位置（召唤 / 收起 / 传送后调用）。
     *
     * 重置会清空历史 —— 否则"新位置"会和"旧历史"混在一起，天体先往旧位置跑一下。
     */
    fun reset(positionM: Vec3) {
        current = positionM
        speed = 0f
        sampleCount = 0
        writeIndex = 0
        elapsedSeconds = 0f
        initialized = true
        pushSample(0f, positionM)
    }

    /**
     * 推进一帧。
     *
     * @param deltaSeconds 帧间隔（秒），会被夹到 `0..0.5`（超过半秒的卡顿按半秒算，避免瞬移）
     * @param centerNowM 中心模型**当前**位置（本帧）
     * @return 天体 / 轨道应该跟随到的位置
     */
    fun advance(deltaSeconds: Float, centerNowM: Vec3): Vec3 {
        val dt = deltaSeconds.coerceIn(0f, MAX_FRAME_SECONDS)
        if (!initialized) {
            reset(centerNowM)
            return current
        }
        elapsedSeconds += dt
        pushSample(elapsedSeconds, centerNowM)
        val target = delayedTarget(elapsedSeconds) ?: centerNowM
        val delta = target - current
        val distance = delta.length()
        if (distance < SNAP_DISTANCE_M) {
            current = target
            speed = 0f
            return current
        }
        val brakingLimit = sqrt(2f * decelerationMps2 * distance)
        speed = minOf(speed + accelerationMps2 * dt, maxSpeedMps, brakingLimit)
        val step = minOf(speed * dt, distance)
        current += delta / distance * step
        return current
    }

    /** 取 `elapsed − delay` 时刻的位置（线性插值）；历史不足时返回最早的一条。 */
    private fun delayedTarget(nowSeconds: Float): Vec3? {
        if (sampleCount == 0) return null
        val wanted = nowSeconds - delaySeconds
        var previousTime = 0f
        var previousX = 0f
        var previousY = 0f
        var previousZ = 0f
        var havePrevious = false
        for (offset in 0 until sampleCount) {
            val index = (writeIndex - sampleCount + offset + capacity) % capacity
            val base = index * 4
            val time = samples[base]
            if (time >= wanted) {
                if (!havePrevious) {
                    return Vec3(samples[base + 1], samples[base + 2], samples[base + 3])
                }
                val span = (time - previousTime).coerceAtLeast(1e-6f)
                val t = ((wanted - previousTime) / span).coerceIn(0f, 1f)
                return Vec3(
                    previousX + (samples[base + 1] - previousX) * t,
                    previousY + (samples[base + 2] - previousY) * t,
                    previousZ + (samples[base + 3] - previousZ) * t,
                )
            }
            previousTime = time
            previousX = samples[base + 1]
            previousY = samples[base + 2]
            previousZ = samples[base + 3]
            havePrevious = true
        }
        // 全部历史都早于 wanted（例如刚 reset 就大跳时间）：用最新一帧
        val newest = ((writeIndex - 1 + capacity) % capacity) * 4
        return Vec3(samples[newest + 1], samples[newest + 2], samples[newest + 3])
    }

    private fun pushSample(timeSeconds: Float, positionM: Vec3) {
        // 满时写指针正好指向最旧的一格，直接覆盖即可（环形缓冲）
        val base = writeIndex * 4
        samples[base] = timeSeconds
        samples[base + 1] = positionM.x
        samples[base + 2] = positionM.y
        samples[base + 3] = positionM.z
        writeIndex = (writeIndex + 1) % capacity
        if (sampleCount < capacity) sampleCount += 1
    }

    companion object {
        /** 需求："1s 延迟"。 */
        const val DEFAULT_DELAY_SECONDS: Float = 1.0f

        /**
         * 最大跟随速度 0.60 m/s。
         *
         * 依据：手部移动速度在舱内从容移动约 0.3–0.8 m/s；0.60 能让天体"追得上但看得出在追"，
         * 再快就会显得是硬贴上去的（延迟感消失）。
         */
        const val DEFAULT_MAX_SPEED_MPS: Float = 0.60f

        /** 加速度 1.20 m/s²：从静止到最大速度约 0.5 s，肉眼能看见"起步"。 */
        const val DEFAULT_ACCELERATION_MPS2: Float = 1.20f

        /** 减速度 0.90 m/s²：比加速稍软，末段更缓，避免停下时"点头"。 */
        const val DEFAULT_DECELERATION_MPS2: Float = 0.90f

        /** 历史容量：60 FPS 下 1.5 s 足够覆盖 1 s 延迟并留插值余量。 */
        const val DEFAULT_CAPACITY: Int = 96

        /** 单帧最大推进：卡顿超过 0.5 s 时按 0.5 s 算，防止"瞬移"。 */
        private const val MAX_FRAME_SECONDS: Float = 0.5f

        /** 到这个距离内直接贴合（毫米级误差，肉眼不可见，避免持续微抖）。 */
        private const val SNAP_DISTANCE_M: Float = 0.0015f
    }
}
