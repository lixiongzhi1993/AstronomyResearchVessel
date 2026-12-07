package com.spacetraveler.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.starmap.immersive.ImmersiveChartMode
import com.spacetraveler.starmap.immersive.ImmersiveChartParams
import com.spacetraveler.starmap.immersive.ImmersiveEditableRanges

/**
 * 沉浸星图的**三个几何参数**的玩家设置（需求第 8 条）。
 *
 * ## 唯一写者
 *
 * | 谁 | 做什么 |
 * | --- | --- |
 * | 平板「设置」页 | 调 [setCubeEdgeM] / [setBoundaryRadiusM] / [setSqueezeDistanceM] |
 * | 调试指令 | 也走这三个方法（同一条写路径，避免"调试能改、界面不能改"） |
 * | 组合根 / 星图会话 | 只读 [params]，参数变了再调 `ImmersiveChartSession.updateParams` |
 *
 * ## 为什么存的是三个原始值而不是一个 `ImmersiveChartParams`
 *
 * `ImmersiveChartParams` 是**不可变值类型**，且 [ImmersiveChartParams.sanitized] 会
 * 把非法组合收进合法范围。设置页每次只改一个滑块，另外两个保持当前值；存三个键
 * 才能做到"改边长不会把边界重置成默认值"。
 *
 * ## 默认值
 *
 * 就是需求给的 2 m / 21 cm / 10 cm。参数校验与派生半径（边界 − 1 cm）全部在
 * [ImmersiveChartParams] 内，本类不复制第二套真值。
 *
 * @param context 用于打开应用私有偏好文件
 */
class ImmersiveChartSettings(context: Context) {

    /** 与画质 / 导航球共用同一个偏好文件，键名互相独立。 */
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /**
     * 当前参数（已 sanitize）。
     *
     * Compose 可观察：设置页改它、组合根读它，读到的一定是合法值。
     */
    var params: ImmersiveChartParams by mutableStateOf(readParams())
        private set

    /**
     * 当前用哪一套星图（需求：旧星图保留作兜底）。
     *
     * 组合根按它选 `ImmersiveStarMapRig` 或旧的 `StarMapRig`；切换后下一次进星图生效，
     * 不在渲染循环里做 `if (mode)`。
     */
    var mode: ImmersiveChartMode by mutableStateOf(
        ImmersiveChartMode.fromStoredName(preferences.getString(KEY_MODE, null)),
    )
        private set

    /**
     * 切换星图模式并持久化。
     *
     * @param value 目标模式
     * @return 值真的变了返回 `true`
     */
    fun setMode(value: ImmersiveChartMode): Boolean {
        if (value == mode) return false
        mode = value
        preferences.edit().putString(KEY_MODE, value.name).apply()
        return true
    }

    /**
     * 新星图初始化失败时切到兜底模式（旧桌面沙盘）。
     *
     * @return 模式真的变了返回 `true`
     */
    fun fallBackToTabletop(): Boolean = setMode(mode.fallback)

    /**
     * 设置立方体边长（米）。
     *
     * @param value 目标边长；非法 / 越界会被 [ImmersiveChartParams.sanitized] 收进来
     * @return 值真的变了返回 `true`（组合根据此重建星图 / 打日志）
     */
    fun setCubeEdgeM(value: Double): Boolean =
        apply(params.copy(cubeEdgeM = value))

    /**
     * 设置天文结构展开边界半径（米）。
     *
     * @param value 目标半径；会被夹到"大于挤压进程、小于 1 m、边界球装得进立方体"
     * @return 值真的变了返回 `true`
     */
    fun setBoundaryRadiusM(value: Double): Boolean =
        apply(params.copy(boundaryRadiusM = value))

    /**
     * 设置双手挤压坍缩所需的进程长度（米）。
     *
     * @param value 目标长度；会被夹到 `5 cm < value < 边界半径`
     * @return 值真的变了返回 `true`
     */
    fun setSqueezeDistanceM(value: Double): Boolean =
        apply(params.copy(squeezeDistanceM = value))

    /** 恢复需求默认值（2 m / 21 cm / 10 cm）。 */
    fun resetDefaults(): Boolean = apply(ImmersiveChartParams.DEFAULT)

    /**
     * 按步长增减立方体边长（设置页 − / + 按钮走这里）。
     *
     * 先按 [CUBE_EDGE_STEP_M] 的整数倍吸附再加减：连点十次不会因为浮点累积变成
     * `2.3000002`，读数与吸附后的值始终一致。
     *
     * @param steps 步数；正 = 变大，负 = 变小
     */
    fun nudgeCubeEdgeM(steps: Int): Boolean {
        val snapped = Math.round(params.cubeEdgeM / CUBE_EDGE_STEP_M) * CUBE_EDGE_STEP_M
        return setCubeEdgeM(snapped + CUBE_EDGE_STEP_M * steps)
    }

    /** 按步长增减展开边界半径（米，步长 [BOUNDARY_RADIUS_STEP_M]）。 */
    fun nudgeBoundaryRadiusM(steps: Int): Boolean {
        val snapped = Math.round(params.boundaryRadiusM / BOUNDARY_RADIUS_STEP_M) * BOUNDARY_RADIUS_STEP_M
        return setBoundaryRadiusM(snapped + BOUNDARY_RADIUS_STEP_M * steps)
    }

    /** 按步长增减挤压进程长度（米，步长 [SQUEEZE_DISTANCE_STEP_M]）。 */
    fun nudgeSqueezeDistanceM(steps: Int): Boolean {
        val snapped = Math.round(params.squeezeDistanceM / SQUEEZE_DISTANCE_STEP_M) * SQUEEZE_DISTANCE_STEP_M
        return setSqueezeDistanceM(snapped + SQUEEZE_DISTANCE_STEP_M * steps)
    }


    /**
     * 三条参数的可调区间（米），供设置页出滑块 / 步进器。
     *
     * 直接转发 [ImmersiveChartParams.editableRanges]；设置页不要把这份区间再抄一遍。
     */
    fun editableRanges(): ImmersiveEditableRanges =
        ImmersiveChartParams.editableRanges(params.cubeEdgeM, params.boundaryRadiusM)

    /** 状态行用的一行读数。 */
    fun label(): String = params.describe()

    /**
     * 写入一组参数。
     *
     * @param candidate 候选参数（未 sanitize）
     * @return 值真的变了返回 `true`
     */
    private fun apply(candidate: ImmersiveChartParams): Boolean {
        val safe = candidate.sanitized()
        if (safe == params) return false
        params = safe
        android.util.Log.i(
            "IMMERSIVE-CHART",
            "IMMERSIVE: 参数写入 ${safe.describe()}（来自 ${if (safe == candidate) "整数值" else "越界夹取"}）",
        )
        preferences
            .edit()
            .putLong(KEY_CUBE_EDGE_M, safe.cubeEdgeM.toRawBits())
            .putLong(KEY_BOUNDARY_RADIUS_M, safe.boundaryRadiusM.toRawBits())
            .putLong(KEY_SQUEEZE_DISTANCE_M, safe.squeezeDistanceM.toRawBits())
            .apply()
        return true
    }

    /** 读回持久化参数；没存过 / 读到脏值时用默认值兜底。 */
    private fun readParams(): ImmersiveChartParams {
        val stored = ImmersiveChartParams(
            cubeEdgeM = readDouble(KEY_CUBE_EDGE_M),
            boundaryRadiusM = readDouble(KEY_BOUNDARY_RADIUS_M),
            squeezeDistanceM = readDouble(KEY_SQUEEZE_DISTANCE_M),
        )
        // 三个键都没存过时 sanitize 会退回默认值；只存过一两个时另两个是 NaN，同样退回默认。
        val safe = stored.sanitized()
        android.util.Log.i(
            "IMMERSIVE-CHART",
            "IMMERSIVE: 读回参数 ${safe.describe()}（存档 cube=${cubeEdgeMOf(stored)} boundary=${boundaryOf(stored)}）",
        )
        return safe
    }

    /**
     * 从偏好里读一个 double。
     *
     * **必须用 [java.lang.Double.longBitsToDouble] 还原**：写入时用的是
     * `Double.toRawBits()`（`0.1` 存成 `4591870180066957722`），如果直接
     * `Long.toDouble()` 会得到 4.59e18 —— 数值被 `sanitized()` 夹到上限，
     * 表现出来就是"设了 2 m，重启变 8 m"（BUG 记录见本轮交接）。
     *
     * @param key 键名
     * @return 存过的值；没存过返回 `NaN`（交给 `sanitized()` 用默认值）
     */
    private fun readDouble(key: String): Double {
        // 用 `contains` 判"存过没有"：任何一个 Long 位型都对应某个 double
        // （`Long.MIN_VALUE` 就是 −0.0），拿哨兵值区分"没存过"必然有歧义。
        if (!preferences.contains(key)) return Double.NaN
        return java.lang.Double.longBitsToDouble(preferences.getLong(key, 0L))
    }

    /** 存档里读到的原始边长（日志用；NaN 显示成 `未存`）。 */
    private fun cubeEdgeMOf(stored: ImmersiveChartParams): String =
        if (stored.cubeEdgeM.isFinite()) "%.3f".format(java.util.Locale.US, stored.cubeEdgeM) else "未存"

    /** 存档里读到的原始边界半径（日志用）。 */
    private fun boundaryOf(stored: ImmersiveChartParams): String =
        if (stored.boundaryRadiusM.isFinite()) "%.3f".format(java.util.Locale.US, stored.boundaryRadiusM) else "未存"

    private companion object {
        /** 与画质 / 导航球共用一个偏好文件。 */
        const val PREFERENCES_NAME = "spacetraveler_settings"

        /** 立方体边长的步长（米）：0.1 m，2 m 立方体按 10 cm 调。 */
        const val CUBE_EDGE_STEP_M = 0.1

        /** 展开边界半径的步长（米）：1 cm，默认 21 cm 按 1 cm 调。 */
        const val BOUNDARY_RADIUS_STEP_M = 0.01

        /** 挤压进程长度的步长（米）：1 cm。 */
        const val SQUEEZE_DISTANCE_STEP_M = 0.01

        /** 立方体边长的键（米，按 `Double.toRawBits` 存 Long 保留精度）。 */
        const val KEY_CUBE_EDGE_M = "immersive.cube_edge_m"

        /** 星图模式（沉浸式 / 桌面沙盘）的键。 */
        const val KEY_MODE = "immersive.mode"

        /** 天文结构展开边界半径的键（米）。 */
        const val KEY_BOUNDARY_RADIUS_M = "immersive.boundary_radius_m"

        /** 双手挤压进程长度的键（米）。 */
        const val KEY_SQUEEZE_DISTANCE_M = "immersive.squeeze_distance_m"
    }
}
