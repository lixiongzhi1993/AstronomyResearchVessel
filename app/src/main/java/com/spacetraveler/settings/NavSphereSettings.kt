package com.spacetraveler.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.navsphere.NavSphereSpec

/**
 * 导航球面的**玩家设置**：球半径、是否显示飞船标定物。
 *
 * ## 唯一写者
 *
 * | 谁 | 做什么 |
 * | --- | --- |
 * | 平板「设置」页 | 调 [setRadius] / [nudgeRadius] / [setAnchorVisible] |
 * | 组合根 | 只读：每帧把 [radiusM] 与 [anchorVisible] 塞进 `NavSphereRenderState` |
 * | 调试指令 `nav radius` / `nav anchor show\|hide` | 也走这里（与玩家点按钮同一条路径） |
 *
 * 让调试指令走同一条写路径，是为了避免"调试能改、界面不能改"这种两条状态：
 * 出现问题时先看界面读数是否跟着变，就能判断是写入丢了还是渲染没用上。
 *
 * ## 为什么要持久化
 *
 * 半径是玩家按房间大小调出来的偏好，重启回到 2 m 会被当成"设置没保存"。
 * 键名带 `navsphere.` 前缀，与星空画质的键共用一个偏好文件但不撞名。
 *
 * ## 默认值
 *
 * - 半径 [NavSphereSpec.DEFAULT_RADIUS_M]（5 m）：默认球**大于普通房间**，
 *   所以大部分球面只能透过舷窗看到（负责人 2026-11-04 定）。正式版会在启动初始化阶段
 *   按房间数据自动给一个值，见 [DEFAULT_VERSION] 的迁移说明；
 * - 标定物**显示**：隐藏是"嫌挡视线"时才拨的开关，默认看不见等于功能不存在。
 *
 * @param context 用于打开应用私有偏好文件
 */
class NavSphereSettings(context: Context) {

    /** 偏好文件（与星空画质共用一个，键名互相独立）。 */
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /** 球半径（米）；写入时已钳制到 [NavSphereSpec.MIN_RADIUS_M]..[NavSphereSpec.MAX_RADIUS_M]。 */
    var radiusM: Float by mutableStateOf(initialRadiusM(preferences))
        private set

    /** 是否显示飞船标定物；隐藏时也不能被抓（抓握的另一半判据在组合根）。 */
    var anchorVisible: Boolean by mutableStateOf(preferences.getBoolean(KEY_ANCHOR_VISIBLE, true))
        private set

    /**
     * 目标可见范围（**半角**，度）。
     *
     * 目标离船头小于它时只画光点、不画指向箭头（玩家一眼能看见）。
     * 写入时已按 [NavSphereSpec.snapTargetVisibleHalfAngle] 吸附。
     */
    var targetVisibleHalfAngleDegrees: Float by
        mutableStateOf(
            NavSphereSpec.snapTargetVisibleHalfAngle(
                preferences.getFloat(
                    KEY_TARGET_VISIBLE_HALF_ANGLE_DEGREES,
                    NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_DEFAULT_DEGREES,
                ),
            ),
        )
        private set

    /**
     * 是否正在拖"目标可见范围"滑块（**瞬时**，不持久化）。
     *
     * 唯一作用是让组合根在拖拽期间画出同心预览圆；松手立刻回 `false`，
     * 所以它不该被存盘 —— 存了之后一次异常退出会让那条圆永远留在画面上。
     */
    var targetVisiblePreviewActive: Boolean by mutableStateOf(false)
        private set

    /**
     * 设置球半径。
     *
     * @param value 目标半径（米，未钳制）
     * @return 值真的变了返回 `true`（组合根据此打一条日志）
     */
    fun setRadius(value: Float): Boolean {
        val clamped = NavSphereSpec.clampRadius(value)
        if (clamped == radiusM) return false
        radiusM = clamped
        preferences.edit().putFloat(KEY_RADIUS_M, clamped).apply()
        return true
    }

    /**
     * 按步长增减半径（平板上的 − / + 按钮走这里）。
     *
     * 先按 [NavSphereSpec.RADIUS_STEP_M] 的整数倍吸附再加减：连点十次不会因为浮点
     * 累积变成 `2.3000002`，读数与吸附后的值始终一致。
     *
     * @param steps 步数；正 = 变大，负 = 变小
     * @return 值真的变了返回 `true`
     */
    fun nudgeRadius(steps: Int): Boolean {
        val step = NavSphereSpec.RADIUS_STEP_M
        val snapped = Math.round(radiusM / step) * step
        return setRadius(snapped + step * steps)
    }

    /**
     * 显示 / 隐藏飞船标定物。
     *
     * @param value `true` = 显示
     * @return 值真的变了返回 `true`
     */
    fun setAnchorVisible(value: Boolean): Boolean {
        if (value == anchorVisible) return false
        anchorVisible = value
        preferences.edit().putBoolean(KEY_ANCHOR_VISIBLE, value).apply()
        return true
    }

    /** 状态行用：`5.00 m`（两位小数方便看出步长吸附的结果）。 */
    fun radiusLabel(): String = String.format(java.util.Locale.US, "%.2f m", radiusM)

    /**
     * 设置目标可见范围（半角）。
     *
     * @param degrees 目标半角（度，未吸附）；非法值回到默认值
     * @return 值真的变了返回 `true`
     */
    fun setTargetVisibleHalfAngle(degrees: Float): Boolean {
        val snapped = NavSphereSpec.snapTargetVisibleHalfAngle(degrees)
        if (snapped == targetVisibleHalfAngleDegrees) return false
        targetVisibleHalfAngleDegrees = snapped
        preferences.edit().putFloat(KEY_TARGET_VISIBLE_HALF_ANGLE_DEGREES, snapped).apply()
        return true
    }

    /**
     * 按步长增减目标可见范围（平板的 − / + 按钮走这里）。
     *
     * @param steps 步数；正 = 变大，负 = 变小
     * @return 值真的变了返回 `true`
     */
    fun nudgeTargetVisibleHalfAngle(steps: Int): Boolean =
        setTargetVisibleHalfAngle(
            targetVisibleHalfAngleDegrees + NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_STEP_DEGREES * steps,
        )

    /**
     * 拖拽态：`true` = 手指按在滑块上（组合根据此画预览圆）。
     *
     * @param active 是否正在拖
     * @return 状态真的变了返回 `true`
     */
    fun setTargetVisiblePreview(active: Boolean): Boolean {
        if (active == targetVisiblePreviewActive) return false
        targetVisiblePreviewActive = active
        return true
    }

    /** 状态行用：`15.0°（全角 30.0°）`。 */
    fun targetVisibleHalfAngleLabel(): String =
        String.format(
            java.util.Locale.US,
            "%.1f°（全角 %.1f°）",
            targetVisibleHalfAngleDegrees,
            targetVisibleHalfAngleDegrees * 2f,
        )

    private companion object {
        /** 与星空画质共用同一个偏好文件。 */
        const val PREFERENCES_NAME = "spacetraveler_settings"

        /** 球半径的键（米）。 */
        const val KEY_RADIUS_M = "navsphere.radius_m"

        /** 标定物可见性的键。 */
        const val KEY_ANCHOR_VISIBLE = "navsphere.anchor_visible"

        /** 目标可见范围（半角，度）的键。 */
        const val KEY_TARGET_VISIBLE_HALF_ANGLE_DEGREES = "navsphere.target_visible_half_angle_deg"

        /**
         * 半径**默认值**的版本号（键值单独存，不参与半径读写）。
         *
         * ## 为什么需要它
         *
         * 半径是持久化设置，默认值一改，旧安装里存着的旧值会把它"顶掉"：
         * 负责人把默认从 2 m 改成 5 m 后，模拟器上仍然是 2 m，看起来像没生效。
         *
         * 规则：存着的版本低于 [DEFAULT_VERSION] ⇒ **重置为新默认值**并写回版本。
         * 这会覆盖玩家手调过的值，是有意的取舍 —— 默认值变更本身就是一次"标定"，
         * 旧值属于旧房间/旧设计。版本号只在"改默认值"时 +1，平时不动。
         */
        const val KEY_RADIUS_DEFAULT_VERSION = "navsphere.radius_default_version"

        /** 当前默认值版本：2026-11-04 默认半径 2 m → 5 m。 */
        const val DEFAULT_VERSION = 2

        /**
         * 读半径；默认值版本过期时写回新默认值。
         *
         * @param preferences 应用偏好
         * @return 钳制后的半径（米）
         */
        fun initialRadiusM(preferences: android.content.SharedPreferences): Float {
            val storedVersion = preferences.getInt(KEY_RADIUS_DEFAULT_VERSION, 1)
            if (storedVersion < DEFAULT_VERSION) {
                val radius = NavSphereSpec.clampRadius(NavSphereSpec.DEFAULT_RADIUS_M)
                preferences
                    .edit()
                    .putFloat(KEY_RADIUS_M, radius)
                    .putInt(KEY_RADIUS_DEFAULT_VERSION, DEFAULT_VERSION)
                    .apply()
                return radius
            }
            return NavSphereSpec.clampRadius(
                preferences.getFloat(KEY_RADIUS_M, NavSphereSpec.DEFAULT_RADIUS_M),
            )
        }
    }
}
