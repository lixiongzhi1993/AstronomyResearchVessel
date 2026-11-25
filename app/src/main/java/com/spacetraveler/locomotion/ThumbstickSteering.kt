package com.spacetraveler.locomotion

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 右手柄**推杆向量**的解算（纯函数，JVM 可测）。
 *
 * ## 输入是什么
 *
 * `ThumbstickValue(x, y)`：摇杆在**手柄自身平面**上的读数（无单位，约 `−1…1`）。
 * 惯例上 `x` 向右、`y` 向前，但 **PICO 的 `y` 正负没有文档**（模拟器不派发摇杆轴，
 * 见 KB 05 C15），所以这里用 [FORWARD_SIGN] 一处常量表达符号：
 * 真机实测若"前推变成后退"，只改这一个数，不要在别处乘 −1。
 *
 * ## 输出是什么
 *
 * 一次移动的**推杆量**（0…1）与**世界方位**（弧度，绕 +Y，`Holoport.yawOf` 同一口径：
 * `0` = Stage −Z、`+90°` = −X）。方位按**头部朝向**解到世界里：
 * 前推 = 朝视线方向走，右推 = 朝头的右手边平移（VRChat 的第三人称摇杆走就是这个手感）。
 *
 * ## 为什么单独成一个纯函数
 *
 * 摇杆轴的符号、斜推是否该归一、抬头看天时怎么办 —— 这三件事都能在 JVM 里断言，
 * 不该塞进每帧读 SDK 的适配层。适配层只负责"把最新一次回调的原始 x / y 交出来"。
 */
object ThumbstickSteering {

    /**
     * 摇杆 `y` 的"前推"符号。
     *
     * `+1`：认为 `y > 0` 是前推（右手柄向上推）。PICO 文档未写明，**真机未验证**；
     * 验证办法：`avatar status` 会打出原始 `x / y`，前推时若 `y` 变负就改成 `−1`。
     * 改动只在这里一处 —— 不要在各调用点分别取反（两处反号 = 没有反）。
     */
    const val FORWARD_SIGN: Float = 1f

    /** 水平投影退化的判据（平方）：抬头 90° 时前向的 XZ 分量接近 0，要退回世界 −Z。 */
    private const val MIN_HORIZONTAL_SQUARED = 1e-4f

    /**
     * 一帧推杆解算结果。
     *
     * @param magnitude 推杆量（0…1，已把斜推归一；`0` = 摇杆在中心）
     * @param yawRadians 世界方位（弧度，绕 +Y，`Holoport.yawOf` 口径）；
     *   推杆量 0 时等于头部偏航（调用方不会用它，但保证返回值总是有定义）
     */
    data class Aim(val magnitude: Float, val yawRadians: Float)

    /**
     * 把摇杆读数解成"推杆量 + 世界方位"。
     *
     * @param headForward 头部前向（Stage，不必单位化）；`null` 或竖直时退回世界 −Z
     * @param stickX 摇杆 X（右为正，无单位）
     * @param stickY 摇杆 Y（前为正，见 [FORWARD_SIGN]）
     * @return 解算结果；输入含非有限值时返回 `null`（调用方按"没推杆"处理）
     */
    fun resolve(headForward: Vec3?, stickX: Float, stickY: Float): Aim? {
        if (!stickX.isFinite() || !stickY.isFinite()) return null
        val forward = horizontalForward(headForward)
        val headYaw = Holoport.yawOf(forward.x, forward.z)
        val x = stickX
        val y = stickY * FORWARD_SIGN
        // 斜推（1,1）的模长是 1.414：夹到 1，否则"斜着推"会比"直推"走得更远（不对）
        val magnitude = sqrt(x * x + y * y).coerceIn(0f, 1f)
        if (magnitude <= 0f) return Aim(magnitude = 0f, yawRadians = headYaw)
        // 头的右手方向 = 前向 × 世界 +Y；前向 (0,0,−1) 时得到 (1,0,0)
        val right = Vec3(-forward.z, 0f, forward.x)
        val direction = forward * y + right * x
        if (direction.lengthSquared() < MIN_HORIZONTAL_SQUARED) {
            return Aim(magnitude = magnitude, yawRadians = headYaw)
        }
        return Aim(magnitude = magnitude, yawRadians = Holoport.yawOf(direction.x, direction.z))
    }

    /**
     * 头部前向的水平投影（单位向量）。
     *
     * 抬头 / 低头到接近竖直时 XZ 分量退化（`±(0,1,0)`），此时没有"水平前方"可言，
     * 退回 Stage 正前方 −Z（与 `Holoport` 的默认方位同一口径）。
     */
    private fun horizontalForward(headForward: Vec3?): Vec3 {
        if (headForward == null) return Vec3.FORWARD
        val x = headForward.x
        val z = headForward.z
        val squared = x * x + z * z
        if (!squared.isFinite() || squared < MIN_HORIZONTAL_SQUARED) return Vec3.FORWARD
        val length = sqrt(squared)
        if (abs(length) < 1e-6f) return Vec3.FORWARD
        return Vec3(x / length, 0f, z / length)
    }
}
