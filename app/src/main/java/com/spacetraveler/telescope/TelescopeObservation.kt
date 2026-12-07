package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleVec3
import java.util.Locale
import kotlin.math.asin
import kotlin.math.log10

/**
 * 一次观测：**逻辑视向 + 当前视场**，以及由它们推出的倍率与像素尺度。
 *
 * ## 放大的本体语义
 *
 * 平台没有相机、没有离屏渲染（`docs/plans/2026-11-30-telescope-development-plan.md` §0.3），
 * 所以放大不是光学放大，而是"**虚拟相机沿视线前移**"：
 *
 * ```
 * M   = 30 / F
 * d_v = (d + 0.652) / M    // 虚拟相机从目镜处沿光轴前移后的距离
 * ```
 *
 * 画面 = 求值"`d_v` 处、以 [axis] 为轴、半角 `F/2` 的锥里有什么"。
 *
 * **为什么是 `d + 0.652` 而不是 `d`**（2026-12-02 用户口径）：
 * 「画面缩小有最小值（即不放大，虚拟相机位于望远镜目镜处）」。
 * 目镜在镜筒尾部、离俯仰轴 0.652 m（资产事实），所以 `M = 1` 时相机在目镜处，
 * 到窗面（距轴 `d`）的距离是 `d + 0.652`；放大时相机前移，`M → ∞` 才贴到窗面。
 * 旧式 `d / M` 相当于把相机放在**俯仰轴**上，1× 时已经站在窗边。
 *
 * ## 为什么把 `d` 也放进观测
 *
 * `d_v` 与"天体在画面里的视半角"都依赖转轴到墙面的距离 `d`，而 `d` 由整机缩放 `s`
 * 决定（[TelescopeMountScale]）。把 `d` 放在同一个不可变对象里，换档与换身高都只有
 * 一个入口，不会出现"倍率用了新 `s`、画面半角用了旧 `d`"的漂移。
 *
 * @param axis 逻辑视向（单位向量；不必预先归一，读 [unitAxis]）
 * @param fieldDegrees 当前视场全角（度，`0.01..30`）
 * @param apertureDistanceM 转轴到墙面距离 `d`（米，`> 0`；来自 [TelescopeMountScale.apertureDistanceM]）
 */
data class TelescopeObservation(
    val axis: DoubleVec3,
    val fieldDegrees: Double,
    val apertureDistanceM: Double,
) {
    init {
        require(fieldDegrees.isFinite() && fieldDegrees in MIN_FIELD_DEGREES..BASE_FIELD_DEGREES) {
            "视场必须在 ${MIN_FIELD_DEGREES}°–${BASE_FIELD_DEGREES}°，收到 $fieldDegrees"
        }
        require(apertureDistanceM.isFinite() && apertureDistanceM > 0.0) {
            "转轴到墙面的距离必须为正，收到 $apertureDistanceM"
        }
    }

    /** 归一后的逻辑视向（零向量时退回 Stage 正前方 `−Z`，避免采样器拿到 NaN）。 */
    val unitAxis: DoubleVec3
        get() = axis.normalized().let { if (it.lengthSquared() > 0.0) it else DoubleVec3(0.0, 0.0, -1.0) }

    /** 倍率 `M = 30 / F`（无量纲）。 */
    val magnification: Double
        get() = BASE_FIELD_DEGREES / fieldDegrees

    /** 虚拟相机沿视线前移的距离（米）：从目镜处起算，`(d + 0.652) / M`。 */
    val virtualDistanceM: Double
        get() = (apertureDistanceM + EYEPIECE_SETBACK_M) / magnification

    /** 像面每像素覆盖的角秒数（像面 512² 圆盘）。 */
    val arcSecondsPerPixel: Double
        get() = fieldDegrees * SECONDS_PER_DEGREE / IMAGE_DISK_PIXELS

    /**
     * Airy 第一暗环半径（像素）。
     *
     * 口径 0.190 m、`λ = 550 nm` ⇒ `1.22·λ/D = 0.728″`；除以 [arcSecondsPerPixel]。
     * 0.1° 档恰好约 1.03 px —— 这就是"0.1° 是衍射极限档"的量化依据。
     */
    val airyRadiusPx: Double
        get() = AIRY_RADIUS_ARCSECONDS / arcSecondsPerPixel

    /** Airy 斑直径（像素）＝ 2 × [airyRadiusPx]。 */
    val airyDiameterPx: Double
        get() = 2.0 * airyRadiusPx

    /**
     * 是否已进入**空放大段**（`F < 0.1°`）。
     *
     * 空放大段的三条硬约束见方案 §5.4：镜筒不再转、不生成新星点、点源按 Airy 斑变大变糊。
     * 这个标志只用于读数与"冻结指向"的判据，**不是**"画面可以不更新"。
     */
    val isSaturated: Boolean
        get() = fieldDegrees < DIFFRACTION_LIMIT_DEGREES

    /**
     * 读数用的极限星等（示意，不是精确光度学）：`m_lim = 6.5 + 5·log10(M)`。
     *
     * 只用于像面读数；不要把模拟器上量到的数字填进真机预算。
     */
    val limitingMagnitude: Double
        get() = 6.5 + 5.0 * log10(magnification)

    /**
     * 天体在像面上的**视半角**（度）。
     *
     * 三种情形里的前两种都在这里：
     * - `d_v > R_body`：`θ′ = asin(R_body / d_v)`（角径被放大 `M` 倍）；
     * - `d_v ≤ R_body`：相机已经穿进天体，逻辑上"铺满画面"，返回 `90°`。
     *
     * @param bodyRadiusM 天体半径（米）
     */
    fun imageHalfAngleDegrees(bodyRadiusM: Double): Double {
        if (!bodyRadiusM.isFinite() || bodyRadiusM <= 0.0) return 0.0
        if (virtualDistanceM <= bodyRadiusM) return 90.0
        return Math.toDegrees(asin((bodyRadiusM / virtualDistanceM).coerceIn(0.0, 1.0)))
    }

    /**
     * 相机是否已经穿进天体（情形 ②）。
     *
     * 成立时调用方必须把 `d_v` **夹到** `R_body` 再求表面，不能继续往前穿
     * （那会变成负距离）。
     *
     * @param bodyRadiusM 天体半径（米）
     */
    fun isInsideBody(bodyRadiusM: Double): Boolean = bodyRadiusM > 0.0 && virtualDistanceM <= bodyRadiusM

    /** 一行读数（日志 / 像面角标）。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "视场=%.3f° 倍率=%.1f× d_v=%.4fm %.3f″/px Airy=%.2fpx m_lim=%.1f%s",
            fieldDegrees,
            magnification,
            virtualDistanceM,
            arcSecondsPerPixel,
            airyRadiusPx,
            limitingMagnitude,
            if (isSaturated) "（空放大）" else "",
        )

    companion object {

        /** 基准档全角（度）：望远镜的 1× 视野，也是合成求值的零点。 */
        const val BASE_FIELD_DEGREES: Double = 30.0

        /**
         * 目镜相对俯仰轴的后退距离（米，资产事实）：目镜眼杯顶在镜筒本地 `+Z = 0.652 m`。
         *
         * 1× 时虚拟相机在目镜处，到窗面的距离因此是 `d + 0.652`。
         *
         * **2026-12-02 修正**：原值写的是 `0.147`，那是眼杯**高出俯仰轴**的高度，
         * 不是沿光轴的后退量。资产事实见 `tools/asset/build_telescope.py`
         * （`DIAGONAL_CENTER_Z_M = 0.652`，眼杯 z 实测 0.625–0.679）。
         * 这个量只影响"虚拟相机在哪"（真捕获路线的前移基准），不影响合成采样的角位置。
         */
        const val EYEPIECE_SETBACK_M: Double = 0.652

        /** 倍率上限档（度）：0.01° = 3000×。 */
        const val MIN_FIELD_DEGREES: Double = 0.01

        /**
         * 衍射极限档（度）：0.1° ⇒ 0.703″/px，已经贴住 0.19 m 口径的 Airy 半径 0.728″。
         *
         * `F < 0.1°` 就是空放大段；**不要**把这条阈值改成"某一档的常数"以外的量。
         */
        const val DIFFRACTION_LIMIT_DEGREES: Double = 0.1

        /** 像面圆盘边长（像素）：512² 是所有"每像素多少角秒"的基准。 */
        const val IMAGE_DISK_PIXELS: Int = 512

        /** 每度角秒数。 */
        const val SECONDS_PER_DEGREE: Double = 3600.0

        /**
         * Airy 第一暗环半径（角秒）：`1.22 · 550e-9 / 0.190`。
         *
         * 口径按 `s = 1` 的资产值；整机缩放后口径同比缩小，但**视场档与像素尺度不变**，
         * 所以读数仍用这个常量，缩放只在几何（窗半径）里体现。
         */
        const val AIRY_RADIUS_ARCSECONDS: Double = 0.728

        /** 从 30° 到 0.01° 的档位阶梯（`0.1°` 与 `0.01°` 之间是连续空放大段）。 */
        val FIELD_STEPS_DEGREES: List<Double> =
            listOf(30.0, 10.0, 3.0, 1.0, 0.3, 0.1, 0.01)
    }
}
