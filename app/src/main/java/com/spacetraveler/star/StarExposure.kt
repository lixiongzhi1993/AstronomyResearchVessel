package com.spacetraveler.star

import kotlin.math.ln
import kotlin.math.pow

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
 * ## T2 也吃同一个增益（2026-12-06）
 *
 * 贴近到约 50° 时中心天体交给 T2 曲壳带逐纹素画光球（`PhotosphereSurfacePainter`）。
 * 两条通道若各自决定亮度，接管那一帧就会**换一张脸**：实测直连乘基色时
 * T1 圆面 118、T2 窗面 166（同一机位差 1.4 倍）。所以 `PhotosphereSurfacePainter`
 * 也吃本对象的增益，但**必须走 [applyDisplayGain]** —— 星层是平台把基色乘在编码后的
 * 显示值上，T2 直写线性值，直接乘会差 1.4 倍（该函数的 KDoc 有实测数字）。
 * **一个策略、两个使用点**，跨带只剩几何差异，不再有亮度台阶。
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
     * 0.55：约 0.86 EV 的压暗（`log2(0.55) ≈ −0.86`）。实测依据：512² 圆面贴图里的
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

    /**
     * 把一个**线性**亮度按 [surfaceGain] 的**显示域**口径压暗。
     *
     * ## 为什么不是直接乘
     *
     * 星层的压暗走的是 `UnlitMaterial.setBaseColor`，而平台把基色乘在**编码后**的
     * 显示值上（2026-12-06 模拟器实测，同一颗中子星同一机位）：
     *
     * | 增益 | T1 圆面（材质基色） | T2 窗面（自己写 sRGB 字节） |
     * | --- | --- | --- |
     * | 1.00 | 211.4 | 215.0 |
     * | 0.55 | 118（= 211 × 0.559） | 166（= 215 × 0.55^(1/2.2)，线性域口径） |
     *
     * 也就是 T1 压的是**显示值**、T2 压的是**辐射亮度**。两种都"暗一档"，但相差 1.4 倍，
     * 接管那一刻整块亮一截。T2 是纯 Kotlin 光栅，可以照 T1 的口径算：
     * **先 sRGB 编码 → 乘增益 → 再解码回线性**（写进贴图时又会被编码回去，
     * 于是贴图字节 = `sRGB(线性) × 增益`，与 T1 的"贴图字节 × 基色"逐字节相同）。
     *
     * ## 为什么选显示域而不是线性域
     *
     * [CLOSE_SURFACE_GAIN] 的 0.55 是照**屏幕值**调的（"圆面落回 0.5–0.7 区间"），
     * 日冕脉动、临边光晕、射流的近景档也都走 `setBaseColor`，天然是显示域。
     * 只有 T2 光栅直写线性值 —— 所以这里改 T2，不去动另外三处。
     *
     * @param linear 线性亮度（0–1，通常是"基色 × 临边昏暗 × 调制"，**还没乘增益**）
     * @param gain 增益（[surfaceGain] 的返回值；1 = 不变）
     * @return 压暗后的线性亮度（写进 sRGB 贴图后，屏幕上等于 `sRGB(linear) × gain`）
     */
    fun applyDisplayGain(linear: Float, gain: Float): Float {
        if (!gain.isFinite()) return linear
        val clamped = linear.coerceIn(0f, 1f)
        val encoded =
            if (clamped <= 0.0031308f) {
                clamped * 12.92f
            } else {
                1.055f * clamped.pow(1f / 2.4f) - 0.055f
            }
        val dimmed = (encoded * gain).coerceIn(0f, 1f)
        return if (dimmed <= 0.04045f) {
            dimmed / 12.92f
        } else {
            ((dimmed + 0.055f) / 1.055f).pow(2.4f)
        }
    }

    /** 线性插值（`a + (b − a) × t`）。 */
    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** 平滑阶跃（两端导数为 0，所以两档之间没有可见的折角）。 */
    private fun smoothStep(t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        return clamped * clamped * (3f - 2f * clamped)
    }
}
