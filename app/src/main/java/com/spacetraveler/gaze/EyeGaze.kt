package com.spacetraveler.gaze

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.abs

/**
 * 一次眼追样本（**带平台时间戳**）。
 *
 * 时间戳来自平台的 `EyeTrackingData.timestamp`（设备 UTC 毫秒），与 `System.currentTimeMillis()`
 * 同一时钟，所以"样本龄 = 现在 − 时间戳"可以直接当 **M5（注视→高亮延迟）** 的底噪读。
 *
 * 坐标：**Stage**（原点在玩家脚下、Y 向上、−Z 为正前方）。与 content 实体比较前必须
 * 过 `StageToContentFrame`（`coordinate-space.mdc`）。
 *
 * @param originM 眼球位置（米，Stage 坐标）
 * @param direction 注视方向（单位向量，Stage 坐标）
 * @param timestampMs 平台采样时刻（毫秒）；0 = 平台没给
 */
data class EyeGazeRay(
    val originM: Vec3,
    val direction: Vec3,
    val timestampMs: Long,
)

/**
 * 局部注视前向按眼球四元数转到世界方向（**纯函数**，JVM 可测）。
 *
 * 约定与手柄射线一致：四元数是"局部 → 世界"，局部 **−Z** 才是注视方向
 * （SDK 的 `Vector3.FORWARD` 是 `+Z`，直接用它会让所有注视射线朝后）。
 *
 * @param rotation 眼球朝向（局部 → 世界；从 `EyePose.rotation` 原样拆出的 x/y/z/w）
 * @return 世界方向（单位向量）；退化输入返回 [Vec3.ZERO]（调用方据此判"没有有效射线"）
 */
internal fun eyeGazeDirection(rotation: FlightQuat): Vec3 =
    rotation.rotate(GAZE_LOCAL_FORWARD).normalized()

/**
 * 平台给的眼追位姿是否**可以当射线用**（纯函数，JVM 可测）。
 *
 * ## 为什么要判这个（BUG-0307 的第一条根因）
 *
 * 2026-12-08 真机读数里出现 `EYE-RAY 起点=(0,0,0)`：平台在"还没拿到眼追数据"时
 * 返回的是**全零位姿**，旋转也常常是单位四元数。照直用就会得到一条
 * `起点=(0,0,0) 方向=(0,0,-1)` 的"假注视射线"—— 它离玩家眼睛两米开外，
 * 高亮与落点就会在"原点方向"与"真实注视"之间来回跳。
 *
 * 三条判据，缺一即不可用：
 *
 * 1. **分量有限**：NaN / ±Inf 是换算出错，不是位姿；
 * 2. **起点不是占位零值**：Stage 原点在玩家脚下，真实眼球不可能落在它
 *    [EYE_RAY_ZERO_ORIGIN_EPSILON_M] 内；
 * 3. **方向不是退化向量**：四元数坏掉时 `normalized()` 返回零向量。
 *
 * @param originM 眼球位置（Stage 坐标，米）
 * @param direction 注视方向（应已单位化；零向量 = 退化）
 * @return `true` = 可以当悬停射线；`false` = 本帧不提供（调用方退回头朝向）
 */
internal fun eyeRayUsable(originM: Vec3, direction: Vec3): Boolean {
    if (!originM.x.isFinite() || !originM.y.isFinite() || !originM.z.isFinite()) return false
    if (!direction.x.isFinite() || !direction.y.isFinite() || !direction.z.isFinite()) return false
    val zeroOrigin =
        abs(originM.x) < EYE_RAY_ZERO_ORIGIN_EPSILON_M &&
            abs(originM.y) < EYE_RAY_ZERO_ORIGIN_EPSILON_M &&
            abs(originM.z) < EYE_RAY_ZERO_ORIGIN_EPSILON_M
    if (zeroOrigin) return false
    return direction.length() >= EYE_RAY_MIN_DIRECTION_LENGTH
}

/**
 * 判定"占位零值起点"的容差（米）。
 *
 * 1e-4 m = 0.1 mm：比任何手部 / 眼部抖动都小，只用来识别"三个分量都是 0"这种
 * 平台占位值。**不要放大到厘米级** —— 坐下时眼球 y 本来就可能只有 1.1 m，
 * 但 x/z 也会接近 0（玩家正好站在原点），放大就会把真实位姿误判成占位。
 */
internal const val EYE_RAY_ZERO_ORIGIN_EPSILON_M = 1e-4f

/** 方向向量被认为"不是退化"的最小模长（单位化的方向应当 ≈1，零向量 = 退化）。 */
internal const val EYE_RAY_MIN_DIRECTION_LENGTH = 0.9f

/** 注视射线的局部前向（Stage 约定下 `−Z`；SDK 的 `Vector3.FORWARD` 是 `+Z`）。 */
private val GAZE_LOCAL_FORWARD = Vec3(0f, 0f, -1f)
