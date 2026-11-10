package com.spacetraveler.star

import com.spacetraveler.math.SeededNoise
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow

/**
 * 日冕的**程序化强度函数**（贴图由适配层用这里的结果逐纹素生成，本文件不碰 Bitmap）。
 *
 * ## 真实日冕为什么长这样
 *
 * | 成分 | 物理 | 这里怎么近似 |
 * | --- | --- | --- |
 * | K 冕（内冕） | 自由电子散射光球辐射，亮度随距日心距离**陡降**（约 `r^-2.5` 量级），在 1 R☉ 处约为光球的百万分之一 | 边缘处的亮环 + 紧贴圆面的短裙 |
 * | 冕流（streamer） | 磁场约束等离子体，沿径向拉出**放射状条纹**，赤道附近最长 | 角向多谐波叠加出的"流苏" |
 * | 极区冕洞 | 开放磁力线区，日冕稀薄 ⇒ 更暗 | 角向调制里留出的暗谷 |
 *
 * ## 关键取舍：亮度写在哪一层
 *
 * 这张图只负责**形状**（0–1 的相对强度），实际亮度由材质的基色与顶点色决定。
 * 理由与 `StarGlareTexture.kt` 相同：加法混合下引擎按 `src×a + dst` 还是 `src + dst`
 * 实现没有文档，把强度全写进 RGB 才能两种实现都成立。
 *
 * ## 为什么角向用"谐波叠加"而不是噪声
 *
 * 冕流是**径向**的，用 3D 噪声会得到一团团斑块而不是条纹（这也是把它做成
 * 2D 极坐标贴图而不是球面噪声的原因）。多谐波 `cos(nθ + φ)` 天然给出
 * "沿半径方向不变、随角度起伏"的条纹，正是冕流的形状。
 */
object StarCorona {

    /**
     * 圆面在这张贴图里的归一化半径（= 1 / 贴图相对圆面的放大倍数）。
     *
     * **0.45（2026-11-02 起）**：板子扩到圆面的 2.22 倍，日冕流才能在轮廓外延伸
     * 到一个圆面半径以上。此前取 0.62（板 = 1.61 R☉）时，冕流在 1.1 R☉ 处就掉到
     * 几乎看不见 —— 观感上只是"轮廓外一圈细亮边"，没有 corona 的体积感。
     *
     * 再小（例如 0.35）会让圆面只占贴图的 35%，边缘附近的纹素被浪费在空白上，
     * 而且板子铺得太开时加法混合会把整扇窗糊成一片亮雾。
     */
    const val DISC_EDGE_RATIO = 0.45f

    /** 贴到最后一条冕流还要往外延伸到的归一化半径：外圈到 1.0 时必须严格归零。 */
    private const val OUTER_FADE_POWER = 1.7

    /**
     * 冕流用到的角向谐波次数。
     *
     * 3 / 5 / 9 / 17 / 29：低次给出"大花瓣"（冕流主体），高次给出细密条纹。
     * 全部取质数，避免谐波之间出现周期性重合（会出现"花瓣等距"的机械感）。
     */
    private val STREAMER_HARMONICS = intArrayOf(3, 5, 9, 17, 29)

    /** 各谐波的权重（与 [STREAMER_HARMONICS] 一一对应，总和为 1）。 */
    private val STREAMER_WEIGHTS = floatArrayOf(0.34f, 0.26f, 0.20f, 0.13f, 0.07f)

    /**
     * 归一化半径 [radius] 处的日冕强度。
     *
     * @param radius 归一化半径：0 = 贴图中心（= 恒星中心），1 = 贴图边界
     * @param angleRadians 该纹素相对贴图中心的角度（弧度，0..2π）
     * @param seed 种子：同一种子给出同一套冕流相位
     * @param discEdgeRatio 圆面在这张贴图里的归一化半径。默认 [DISC_EDGE_RATIO]；
     *   外圈日冕用更小的值（圆面相对贴图更小 ⇒ 冕流铺得更远），见 `StarLayerLayout`
     * @return 强度 0–1；圆面内部（`r < discEdgeRatio`）恒为 0，边界处严格归零
     */
    fun intensityAt(
        radius: Float,
        angleRadians: Double,
        seed: Long,
        discEdgeRatio: Float = DISC_EDGE_RATIO,
    ): Float {
        val edge = discEdgeRatio
        if (radius <= edge || radius >= 1f) return 0f

        // 从圆面边缘到贴图边界的归一化进度：0 = 紧贴圆面，1 = 贴图边界
        val t = ((radius - edge) / (1f - edge)).toDouble()
        val streamers = streamerShape(angleRadians, seed)

        // ① 贴边亮环：色球/内冕在圆面外一两个像素内最亮（真实日冕在边缘附近亮度陡变）
        val rimDistance = ((radius - edge) / RIM_WIDTH_SHARE).toDouble()
        val rim = exp(-(rimDistance * rimDistance))
        // ② 外侧冕流：二次以上幂衰减 + 角向调制，边界处归零
        val skirt = (1.0 - t).pow(OUTER_FADE_POWER) * streamers

        return (RIM_WEIGHT * rim + SKIRT_WEIGHT * skirt).toFloat().coerceIn(0f, 1f)
    }

    /**
     * 角向条纹形状（0–1）：多个谐波叠加，再用幂次拉开对比。
     *
     * @param angleRadians 极角（弧度）
     * @param seed 种子（决定每个谐波的相位）
     */
    fun streamerShape(angleRadians: Double, seed: Long): Float {
        var sum = 0.0
        for (index in STREAMER_HARMONICS.indices) {
            val harmonic = STREAMER_HARMONICS[index]
            // 相位取自确定性哈希：同一个种子 + 同一个谐波次数 → 永远同一个相位
            val phase = SeededNoise.hashToUnit(seed, harmonic, CORONA_PHASE_CHANNEL, 0) * 2.0 * PI
            val wave = cos(harmonic * angleRadians + phase) * 0.5 + 0.5
            // 幂次把波峰拉窄：一次方是圆滑的"花瓣"，三次方才是"流苏"
            sum += STREAMER_WEIGHTS[index] * wave.pow(STREAMER_SHARPNESS)
        }
        return sum.toFloat().coerceIn(0f, 1f)
    }

    /**
     * 耀斑（日珥）弧的强度。
     *
     * ## 形状
     *
     * 一条从足点拱起到 [PROMINENCE_APEX_HEIGHT] 的**抛物线弧**，横向可偏（[tilt] 越接近
     * ±1 越像"被磁场拉歪的环"）。强度按到弧线的垂直距离做高斯衰减，两端淡出。
     *
     * ## 为什么做成一条弧而不是一团亮斑
     *
     * 真实耀斑在边缘处看到的是"拱形的等离子体环"（日珥 / 冕环），它不是圆点。
     * 画成亮斑会立刻暴露成"贴图上的一个白点"。
     *
     * @param u 归一化横向位置 0..1（0 = 左足点，1 = 右足点）
     * @param v 归一化纵向位置 0..1（0 = 弧的基线，1 = 弧顶可达的最大高度）
     * @param thickness 弧的线宽（归一化单位，0.02–0.08）
     * @param apexHeight 弧顶高度（归一化单位，0.2–0.9）
     * @param tilt 横向偏移（-1..1）：正值把弧顶推到右侧
     * @return 强度 0–1
     */
    fun prominenceIntensityAt(
        u: Float,
        v: Float,
        thickness: Float,
        apexHeight: Float,
        tilt: Float,
    ): Float {
        if (u <= 0f || u >= 1f) return 0f
        // 抛物线：两端 v=0，中点 v=apex；tilt 让弧顶横移
        val centered = u - 0.5f - tilt * 0.22f
        val arch = (apexHeight * (1f - 4f * centered * centered)).coerceAtLeast(0f)
        // 两端淡出：足点处弧线突然断掉会像"被剪断的绳子"。
        // 只在最外 8% 上做平滑，中段保持满亮度（否则整条弧会发灰）
        val endFade =
            minOf(
                smoothstep(u / PROMINENCE_END_FADE_SHARE),
                smoothstep((1f - u) / PROMINENCE_END_FADE_SHARE),
            )
        val distance = (v - arch) / thickness.coerceAtLeast(MIN_PROMINENCE_THICKNESS)
        val profile = exp(-(distance * distance)).toFloat()
        return (profile * endFade).coerceIn(0f, 1f)
    }

    /** smoothstep：`3t² − 2t³`，端点一阶导为 0。入参按 0..1 钳制。 */
    private fun smoothstep(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** 日珥两端淡出的占比。8% 在 512 纹素上约 40 像素，够看出"收尖"。 */
    private const val PROMINENCE_END_FADE_SHARE = 0.08f

    /** 线宽的下限：再薄会细于贴图像素，出现"断线"（抗锯齿只能靠纹素自身）。 */
    private const val MIN_PROMINENCE_THICKNESS = 0.02f

    /** 贴边亮环的宽度（归一化半径单位）。0.05 ≈ 贴图宽度的 5%。 */
    private const val RIM_WIDTH_SHARE = 0.05

    /** 贴边亮环的权重。 */
    private const val RIM_WEIGHT = 0.55

    /** 外侧冕流的权重。两者之和不必为 1：亮环处本来就该更亮。 */
    private const val SKIRT_WEIGHT = 0.85

    /** 谐波幂次：1 = 圆滑花瓣，4 = 细流苏。见 [streamerShape]。 */
    private const val STREAMER_SHARPNESS = 4.0

    /** 相位哈希用的通道号（与其它调用方错开，避免相位序列重合）。 */
    private const val CORONA_PHASE_CHANNEL = 7

    /** 日珥贴图里弧顶可达的最大高度比例（供适配层生成贴图时用）。 */
    const val PROMINENCE_APEX_DEFAULT = 0.72f
}

