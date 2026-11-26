package com.spacetraveler.star

import kotlin.math.ln

/**
 * 恒星**表面与光晕**的曝光增益（视觉光照自适应，纯函数）。
 *
 * ## 它解决什么
 *
 * 同一个恒星光球，远看是"一小片刺眼的亮斑"，贴近到舷窗占满视野时却是"米粒、黑子、
 * 临边昏暗都看得清"。真实原因是**眼睛的适应**：视场里那块发光面积越大，瞳孔/感光
 * 增益越往下压。渲染侧没有相机的自动曝光通道（`UnlitMaterial` 带 `setApplyToneMapping(false)`），
 * 所以由这一层按**恒星的视半角**给出一个乘在光球与日冕基色上的增益：
 *
 * ```
 * 增益 = 1.0（半角 ≤ 2°） ──缓降──> CLOSE_SURFACE_GAIN（半角 ≥ 25°）
 * ```
 *
 * 于是：
 *
 * - **远**：恒星只占几个像素，光斑亮度满值（"远处看起来更亮"）；
 * - **近**：同样的颜色乘 0.55，米粒对比度与黑子细节不会被白到没有层次。
 *
 * 光斑（`StarGlareModel`）自己另有一套按 `1/Θ²` 的衰减，两者方向一致、互不重复：
 * 眩光衰减的是**溢出轮廓的那圈光**，本对象衰减的是**光球本身的亮度**。
 *
 * ## 为什么用 log(θ) 而不是线性插值
 *
 * 视亮度与发光面积的关系近似对数（Weber–Fechner）：半角从 2° 到 25°，面积差了 156 倍，
 * 感知亮度却只从"刺眼"到"很清楚"两档。按 log(θ) 插值，2°→5° 这一段先降得较多、
 * 之后趋缓，与"刚靠近时刺眼感下降最快"的观感一致；线性插值会让 5° 时还很晃眼。
 *
 * ## 数值为什么是这三个
 *
 * | 半角 | 增益 | 场景 |
 * | --- | --- | --- |
 * | ≤ 2° | 1.00 | 远景 / 到站前的光点（此时表面细节本来就看不见，不需要压） |
 * | 5° | ≈ 0.88 | 接近中 |
 * | 14° | ≈ 0.63 | `SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG` 到站第一眼 |
 * | ≥ 25° | 0.55 | 25° 舷窗满视野（`StarApproach` 的近点），留出 1.8 倍的层次余量 |
 */
object StarExposure {

    /**
     * 增益开始下降的视半角（度）。
     *
     * 2°：与 3D 恒星球 / impostor 的换装判据（`SPHERE_STAR_MIN_HALF_ANGLE_DEG`）同一个值 ——
     * 低于它恒星只是一块亮斑，压暗没有意义，还会让远看变暗（与"越远越亮"相反）。
     */
    const val FAR_REFERENCE_HALF_ANGLE_DEG = 2f

    /**
     * 增益落到下限的视半角（度）。
     *
     * 25°：舷窗设计里最大的恒星角径（`StarApproach` 的近点 / 2K 舷窗满视野）。
     * 取比到站 14° 更大的一档，保证抵达之后**继续贴近**时还能再压下去一点。
     */
    const val CLOSE_HALF_ANGLE_DEG = 25f

    /**
     * 近看时光球 / 日冕的基色增益。
     *
     * 0.55：约 0.26 EV 的压暗（`log2(0.55) ≈ −0.86`）。实测依据：512² 圆面贴图里的
     * 米粒对比度约 6%（`StarPhotosphere` 的噪声幅度），基色乘 1.0 时高光处已经接近
     * 纯白、米粒被削掉一半；乘 0.55 后整块圆面落回 0.5–0.7 区间，层次回来而
     * 仍明显比黑子亮。调低会让恒星"发灰"，调高则细节重新被白削平。
     */
    const val CLOSE_SURFACE_GAIN = 0.55f

    /**
     * 按视半角算表面曝光增益。
     *
     * @param halfAngleDegrees 恒星**视**半角（度，= `asin(R/d)`）；非有限值按 1 处理
     * @return 乘在光球 / 日冕基色上的增益，范围 [CLOSE_SURFACE_GAIN, 1]
     */
    fun surfaceGain(halfAngleDegrees: Float): Float {
        if (!halfAngleDegrees.isFinite()) return 1f
        val theta = halfAngleDegrees
        if (theta <= FAR_REFERENCE_HALF_ANGLE_DEG) return 1f
        if (theta >= CLOSE_HALF_ANGLE_DEG) return CLOSE_SURFACE_GAIN
        // log(θ) 归一化到 0..1：2° → 0、25° → 1
        val span = ln(CLOSE_HALF_ANGLE_DEG.toDouble()) - ln(FAR_REFERENCE_HALF_ANGLE_DEG.toDouble())
        val t = (ln(theta.toDouble()) - ln(FAR_REFERENCE_HALF_ANGLE_DEG.toDouble())) / span
        return lerp(1f, CLOSE_SURFACE_GAIN, smoothStep(t.toFloat()))
    }

    /** 线性插值（`a + (b − a) × t`）。 */
    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** 平滑阶跃（两端导数为 0，所以两档之间没有可见的折角）。 */
    private fun smoothStep(t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        return clamped * clamped * (3f - 2f * clamped)
    }
}
