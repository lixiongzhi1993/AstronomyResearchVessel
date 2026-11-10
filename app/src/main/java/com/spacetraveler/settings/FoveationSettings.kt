package com.spacetraveler.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.window.activity.DEFAULT_GAZE_HALF_ANGLE_DEG_NO_EYE_TRACKING
import com.spacetraveler.window.activity.DEFAULT_GAZE_HALF_ANGLE_DEG_WITH_EYE_TRACKING

/**
 * **分级渲染的玩家设置**：注视分区开关与注视区半角（P/2）。
 *
 * ## 唯一写者
 *
 * | 谁 | 做什么 |
 * | --- | --- |
 * | 平板「设置 → 分级渲染」 | 拨 [setGazePartitionEnabled] / 调 [setGazeHalfAngleDeg] |
 * | 调试指令 `render gaze on\|off` / `render gaze <半角>` | 也走这里（与玩家点按钮同一条路径） |
 * | 组合根 | 只读：每帧把 [effectiveGazeHalfAngleDeg] 塞进 `WindowActivityConfig` |
 *
 * 让调试指令走同一条写路径，是为了避免"调试能改、界面不能改"的两套状态 ——
 * 出问题时先看平板读数有没有跟着变，就能判断是写入丢了还是渲染没用上。
 *
 * ## 为什么默认**关**
 *
 * ADR-0017 §3.4：先不引入新行为。关掉时 B 档范围升为 A（视锥 + R 度内全效果），
 * C 档不变（R 度照旧生效）。玩家自己打开后才开始按注视方向分内容档。
 *
 * ## 两个半角的区别（不要合并）
 *
 * | 场景 | 半角 | 依据 |
 * | --- | --- | --- |
 * | 无眼动（当前全部设备） | [DEFAULT_GAZE_HALF_ANGLE_DEG_NO_EYE_TRACKING]（15°） | 头朝向当注视方向，误差 ±10–15° |
 * | 有眼动（未接入） | [DEFAULT_GAZE_HALF_ANGLE_DEG_WITH_EYE_TRACKING]（12°） | 文献 5–15° 半径区间中段 |
 *
 * 现在 [eyeTrackingAvailable] 恒为 `false`（SDK 有 `EyeTrackingProvider` 类，但设备是否给数据
 * **未核实**），所以打开开关实际用的是 15°。接入眼动后只改这一个字段，判定与设置都不动。
 *
 * @param context 用于打开应用私有偏好文件
 */
class FoveationSettings(context: Context) {

    /** 偏好文件（与星空画质 / 导航球共用一个，键名互相独立）。 */
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /** 是否按注视方向分内容档（`false` = 视锥 + R 内一律 A 档）。 */
    var gazePartitionEnabled: Boolean by
        mutableStateOf(preferences.getBoolean(KEY_GAZE_PARTITION, false))
        private set

    /**
     * 玩家调出来的注视区**半角**（度）。
     *
     * 存的是玩家上一次拖到的值（不影响"是否开"），这样关掉再打开时不会回到默认。
     */
    var gazeHalfAngleDeg: Float by
        mutableStateOf(
            snapGazeHalfAngleDeg(
                preferences.getFloat(KEY_GAZE_HALF_ANGLE_DEG, DEFAULT_GAZE_HALF_ANGLE_DEG_NO_EYE_TRACKING),
            ),
        )
        private set

    /**
     * 设备是否提供眼动数据。
     *
     * 当前恒 `false`（未接入）：SDK 6.1.9 有 `com.pico.spatial.tracking.eye.EyeTrackingProvider`，
     * 但"类存在"不等于"设备给数据"（ADR-0017 §3.5 的一处待复核）。接入后由组合根
     * 在探测成功时置 `true` —— 那时 [effectiveGazeHalfAngleDeg] 会改用 12°，玩家不用重新设置。
     */
    var eyeTrackingAvailable: Boolean by mutableStateOf(false)
        private set

    /**
     * 本帧真正生效的注视区半角（度）；开关关着时返回 `null`（= 不做注视分区）。
     *
     * 组合根每帧读它转成 `WindowActivityConfig.gazeHalfAngleDeg`。
     */
    val effectiveGazeHalfAngleDeg: Float?
        get() = if (gazePartitionEnabled) gazeHalfAngleDeg else null

    /**
     * 打开 / 关闭注视分区。
     *
     * @param enabled `true` = 按注视方向分 A/B 档
     * @return 值真的变了返回 `true`（组合根据此打日志、清判定历史）
     */
    fun setGazePartitionEnabled(enabled: Boolean): Boolean {
        if (enabled == gazePartitionEnabled) return false
        gazePartitionEnabled = enabled
        preferences.edit().putBoolean(KEY_GAZE_PARTITION, enabled).apply()
        return true
    }

    /**
     * 设置注视区半角。
     *
     * @param degrees 半角（度，未吸附）；非有限值时忽略
     * @return 值真的变了返回 `true`
     */
    fun setGazeHalfAngleDeg(degrees: Float): Boolean {
        if (!degrees.isFinite()) return false
        val snapped = snapGazeHalfAngleDeg(degrees)
        if (snapped == gazeHalfAngleDeg) return false
        gazeHalfAngleDeg = snapped
        preferences.edit().putFloat(KEY_GAZE_HALF_ANGLE_DEG, snapped).apply()
        return true
    }

    /**
     * 按步长增减半角（平板上的 − / + 按钮走这里）。
     *
     * @param steps 步数；正 = 变大
     * @return 值真的变了返回 `true`
     */
    fun nudgeGazeHalfAngleDeg(steps: Int): Boolean =
        setGazeHalfAngleDeg(gazeHalfAngleDeg + GAZE_HALF_ANGLE_STEP_DEG * steps)

    /**
     * 标记设备是否给眼动数据（组合根探测到之后调用）。
     *
     * 首次拿到眼动时把半角**降到** [DEFAULT_GAZE_HALF_ANGLE_DEG_WITH_EYE_TRACKING]：
     * 玩家存的是"无眼动下的 15°"，那个值在有眼动时过大（等于几乎不分区）。
     * 只在这个方向自动改，不改玩家手动调过的其它值。
     *
     * @param available 是否可用
     * @return 状态真的变了返回 `true`
     */
    fun setEyeTrackingAvailable(available: Boolean): Boolean {
        if (available == eyeTrackingAvailable) return false
        eyeTrackingAvailable = available
        if (available) {
            // 只在"还是无眼动默认值"时才自动改，玩家手调过的值保持不动
            if (gazeHalfAngleDeg == DEFAULT_GAZE_HALF_ANGLE_DEG_NO_EYE_TRACKING) {
                setGazeHalfAngleDeg(DEFAULT_GAZE_HALF_ANGLE_DEG_WITH_EYE_TRACKING)
            }
        }
        return true
    }

    /** 状态行用：`开 · 15.0°（全角 30.0°）` / `关`。 */
    fun gazePartitionLabel(): String =
        if (!gazePartitionEnabled) {
            "关"
        } else {
            String.format(
                java.util.Locale.US,
                "开 · %.1f°（全角 %.1f°）",
                gazeHalfAngleDeg,
                gazeHalfAngleDeg * 2f,
            )
        }

    /** 半角读数：`15.0°（全角 30.0°）`。 */
    fun gazeHalfAngleLabel(): String =
        String.format(
            java.util.Locale.US,
            "%.1f°（全角 %.1f°）",
            gazeHalfAngleDeg,
            gazeHalfAngleDeg * 2f,
        )

    private companion object {
        /** 与星空画质 / 导航球共用同一个偏好文件。 */
        const val PREFERENCES_NAME = "spacetraveler_settings"

        /** 注视分区开关的键。 */
        const val KEY_GAZE_PARTITION = "foveation.gaze_partition"

        /** 注视区半角（度）的键。 */
        const val KEY_GAZE_HALF_ANGLE_DEG = "foveation.gaze_half_angle_deg"
    }
}

/**
 * 注视区半角的下限（度）= 全角 10°。
 *
 * 再小就把"注视区"缩到中央凹 5° 以内：模拟器没有眼动、头朝向本身带 ±10° 误差，
 * 缩小到 10° 以下会让玩家明明在看却判成 B 档（观感是"窗户看起来糊了一档"）。
 */
const val GAZE_HALF_ANGLE_MIN_DEG = 5f

/**
 * 注视区半角的上限（度）= 全角 60°。
 *
 * 再大就接近"活跃上限 69°"，B 档几乎不存在，等于开关没打开。上限存在是为了让
 * 平板上的滑块有明确行程，滑到最右不会出现"设置还在动但画面没变化"的困惑。
 */
const val GAZE_HALF_ANGLE_MAX_DEG = 30f

/** 注视区半角的步长（度）：0.5° = 全角 1°，足够细也足够快点到。 */
const val GAZE_HALF_ANGLE_STEP_DEG = 0.5f

/**
 * 把半角吸附到步长网格并钳制到 [GAZE_HALF_ANGLE_MIN_DEG]..[GAZE_HALF_ANGLE_MAX_DEG]。
 *
 * 先吸附再钳制（顺序不能反）：否则 30.3° 会先被钳到 30° 再吸附，结果与直接吸附不同。
 *
 * @param degrees 目标半角（度）
 * @return 吸附并钳制后的半角（度）
 */
fun snapGazeHalfAngleDeg(degrees: Float): Float {
    if (!degrees.isFinite()) return DEFAULT_GAZE_HALF_ANGLE_DEG_NO_EYE_TRACKING
    val snapped = Math.round(degrees / GAZE_HALF_ANGLE_STEP_DEG) * GAZE_HALF_ANGLE_STEP_DEG
    return snapped.coerceIn(GAZE_HALF_ANGLE_MIN_DEG, GAZE_HALF_ANGLE_MAX_DEG)
}
