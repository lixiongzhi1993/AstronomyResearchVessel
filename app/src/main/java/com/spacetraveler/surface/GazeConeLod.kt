package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import kotlin.math.acos

/**
 * **头朝向注视锥**（ADR-0012 粗版）：判断一个天体是否落在"优先细分"的锥内。
 *
 * ## 为什么需要它
 *
 * 近域里同时可能出现主星（星体三层）+ 多颗 T1 行星球面代理。每个代理都是一整张网格，
 * 而平台的 `createWithMeshModel` 很贵（`landing-and-terrain.md` §6.1）。
 * ADR-0012 的决策是：**只给玩家正在看的那一颗升格 / 升细分**，锥外的退回 impostor。
 *
 * ## 为什么用"锥"而不是逐天体距离
 *
 * 距离只能回答"谁近"，回答不了"玩家在看谁"。同一帧里两颗行星都近时，
 * 只有落在视野中心的那颗值得花顶点预算 —— 这正是注视点渲染要解决的问题，
 * 只是本平台没有眼动 API 与自定义多分辨率 FB，所以退化为**对象级**筛选（ADR-0012 §2）。
 *
 * ## 坐标与单位
 *
 * - 两个方向都必须是**同一坐标系**（运行时代码传 **Stage 坐标**的单位向量），单位向量；
 * - 角度一律**弧度**，对外字段与方法名带 `Rad` 后缀；
 * - 本文件不 import 任何 SDK / Android 类型 —— 纯函数，可在 JVM 单测里把阈值钉死。
 */
object GazeConeLod {

    /**
     * 锥半角的初值（度）。ADR-0012 §2 给的范围是 25°–35°，取中值 30°。
     *
     * 30° 的物理含义：视野中心 ±30° 内的天体才升格。一体机上这是"一眼能看清主体"的范围；
     * 真机扫视时若发现边缘天体频繁升降格，往 35° 调（调大 = 更多天体保持高细分，代价是顶点预算）。
     */
    const val DEFAULT_HALF_ANGLE_DEG = 30.0

    /**
     * 回滞半宽（度）：进入 / 退出阈值各让半步。
     *
     * 直接复用 [SurfaceBandSpec.BAND_HYSTERESIS_DEG]（2°）：两者都在回答"姿态抖动要不要换档"，
     * 各写一套魔法数会让"为什么这里是 2° 那里是 3°"无从判断。2° 的物理含义见那个常量的注释。
     */
    val HYSTERESIS_RAD: Double get() = Math.toRadians(SurfaceBandSpec.BAND_HYSTERESIS_DEG)

    /**
     * 锥内成员资格的**最短停留时间**（秒）。
     *
     * 来自 Patney et al. 2016 的工程结论：外周降质必须有时间回滞，否则扫视时会出现闪烁。
     * 0.4 s 与 `CROSS_FADE_SECONDS`（T1↔T2 交叉淡入）同量级 —— 人眼在 0.4 s 内
     * 分辨不出一次升降格，但连续每帧翻转会非常明显。
     */
    const val MIN_DWELL_SECONDS = 0.4

    /**
     * 两个单位方向之间的夹角（弧度）。
     *
     * @param firstUnit 单位向量（与 [secondUnit] 同坐标系）
     * @param secondUnit 单位向量
     * @return 夹角 `[0, π]`；任一向量退化（长度平方 < 0.5，含零向量与非单位向量）时返回
     *   [Double.POSITIVE_INFINITY] —— 调用方的"是否在锥内"判定因此恒为 `false`，
     *   这是**安全降级**：方向坏了就不升格（保持 impostor），而不是随便挑一个天体升格。
     */
    fun angleRadOf(firstUnit: DoubleVec3, secondUnit: DoubleVec3): Double {
        if (firstUnit.lengthSquared() < 0.5 || secondUnit.lengthSquared() < 0.5) {
            return Double.POSITIVE_INFINITY
        }
        val cosine = DoubleVec3.dot(firstUnit.normalized(), secondUnit.normalized())
        return acos(cosine.coerceIn(-1.0, 1.0))
    }

    /**
     * 不带回滞的判定：天体是否在注视锥内。
     *
     * 只给单测与"这一帧要不要立刻升格"的冷启动用；运行时的稳态判定走 [GazeConeMembership]，
     * 否则姿态在锥边缘抖动时代理会每帧建 / 拆。
     *
     * @param headForwardUnit 头（或船头）前向，单位向量
     * @param bodyDirectionUnit 天体方向，单位向量，**与 [headForwardUnit] 同坐标系**
     * @param halfAngleRad 锥半角（弧度），必须 > 0
     */
    fun isInsideCone(
        headForwardUnit: DoubleVec3,
        bodyDirectionUnit: DoubleVec3,
        halfAngleRad: Double = Math.toRadians(DEFAULT_HALF_ANGLE_DEG),
    ): Boolean {
        if (!(halfAngleRad > 0.0)) return false
        val angle = angleRadOf(headForwardUnit, bodyDirectionUnit)
        return angle <= halfAngleRad
    }
}

/**
 * 一颗天体在注视锥里的**成员资格状态机**（带回滞 + 最短停留）。
 *
 * ## 三个状态转移
 *
 * | 当前 | 条件 | 结果 |
 * | --- | --- | --- |
 * | 锥外 | `角距 ≤ 进入阈值` | **立刻**进锥（响应优先：玩家转过来就要看到细节） |
 * | 锥内 | `角距 ≥ 退出阈值` 且已停留 ≥ [MIN_DWELL_SECONDS] | 出锥 |
 * | 锥内 | `角距 ≥ 退出阈值` 但停留不足 | 继续留在锥内（避免扫视时闪一下） |
 * | 锥内 | `角距` 介于两阈值之间 | 保持（回滞带） |
 *
 * ## 为什么"进快出慢"
 *
 * 进锥意味着要建 / 换网格（贵，但玩家正要看）；出锥意味着拆掉细节（省预算，但玩家可能马上转回来）。
 * 两个方向的代价不对称，所以阈值不对称：进入无延迟，退出有 0.4 s 下限。
 *
 * ## 线程与生命周期
 *
 * 只在组合根的单线程帧循环里读写；每颗天体一个实例，天体离开系统时由调用方丢弃
 * （不存在"清空整个表"的全局状态，避免两个模块写同一份可变状态）。
 */
class GazeConeMembership(
    halfAngleRad: Double = Math.toRadians(GazeConeLod.DEFAULT_HALF_ANGLE_DEG),
    hysteresisRad: Double = GazeConeLod.HYSTERESIS_RAD,
    private val minDwellSeconds: Double = GazeConeLod.MIN_DWELL_SECONDS,
) {

    /**
     * 进入阈值：比半角窄一个回滞半宽。
     *
     * 与 [exitHalfAngleRad] 一起构成"角距落在 (enter, exit) 时维持原状态"的窄带。
     */
    private val enterHalfAngleRad: Double = (halfAngleRad - hysteresisRad).coerceAtLeast(1e-6)

    /** 退出阈值：比半角宽一个回滞半宽。 */
    private val exitHalfAngleRad: Double = halfAngleRad + hysteresisRad

    /** 当前是否被判定为"锥内"（外部只读）。 */
    var isInside: Boolean = false
        private set

    /** 上一次成员资格翻转的时刻（秒，调用方给单调时钟）；初值取 −∞ 表示"从未进过锥"。 */
    private var lastChangeSeconds: Double = Double.NEGATIVE_INFINITY

    /**
     * 推进一帧。
     *
     * @param angleRad 本帧"前向 → 天体"的夹角（弧度）；退化方向传 [Double.POSITIVE_INFINITY]
     * @param nowSeconds 单调时钟（秒）。运行时传 `System.nanoTime() * 1e-9`，单测传固定序列
     * @return 本帧判定后是否在锥内
     */
    fun update(angleRad: Double, nowSeconds: Double): Boolean {
        if (!isInside) {
            // 退化方向（+∞）永远不会满足 ≤ 进入阈值，等价于"锥外不升格"
            if (angleRad <= enterHalfAngleRad) {
                isInside = true
                lastChangeSeconds = nowSeconds
            }
            return isInside
        }
        val dwelledLongEnough = nowSeconds - lastChangeSeconds >= minDwellSeconds
        if (angleRad >= exitHalfAngleRad && dwelledLongEnough) {
            isInside = false
            lastChangeSeconds = nowSeconds
        }
        return isInside
    }

    /** 强制回到锥外（天体离开系统 / 窗口重建时用，避免旧状态被下一次进锥继承）。 */
    fun reset() {
        isInside = false
        lastChangeSeconds = Double.NEGATIVE_INFINITY
    }
}
