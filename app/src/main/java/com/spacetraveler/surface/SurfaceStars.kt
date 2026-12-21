package com.spacetraveler.surface

import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow

/**
 * 夜空星点与地平线气辉的 **Kotlin 镜像**（`planetSurface.glsl` / `planetSurfaceLite.glsl`
 * 的 `psStarField` / `psAirglow`）。
 *
 * ## 它解决什么（BUG-0137 §10）
 *
 * T2 窗面四边形是 OPAQUE，把背后的 `starPoints` / `SkyDome` 全遮住；v2 的 `psSky`
 * 在夜面只剩一块均匀的 `PS_SKY_NIGHT_FLOOR`。实测夜面窗内 **0 颗星**、平均
 * (30, 21, 16)，肉眼像"一块透明黑玻璃"。所以星空必须在着色器里现画，
 * 这份类就是那段着色器的可测版本。
 *
 * ## 算法（算法来源见 `algorithm-provenance.mdc`，档 0 自研）
 *
 * 视线经**立方体面投影**落到 6 个面 × `[CELLS]²` 的 2D 格上，每格至多一颗星：
 * 哈希决定"这格有没有星"、格内位置与星等；星点核是高斯 `exp(−d²·[SHARPNESS])`。
 * **只查视线所在格**：格边约 7% 的星会被切掉一小块，肉眼不可见，
 * 换来每像素常数开销（而不是 9 格邻域）。
 *
 * 为什么不用 `dir * N` 的 3D 格：格子与球面不相切，星的径向偏差（±0.5 格）
 * 会把整颗星推离本格，出现"星算出来了但永远看不见"。面投影的格与球面一一对应。
 *
 * ## 三条不变式
 *
 * 1. 只依赖方向、不含时间 ⇒ 视线转动时星不动、不闪；
 * 2. 同方向同亮度 ⇒ 星图稳定，截图可做回归判据；
 * 3. 白昼（`night = 0`）恒为 0 ⇒ 星不会长在亮天空里。
 *
 * ## 与着色器的关系
 *
 * 所有 `PS_STAR_*` / `PS_AIRGLOW_*` 常量必须与两份 GLSL **逐值相同**，
 * 由 `SurfaceStarsTest` 直接解析着色器源文件比对。哈希公式也逐位相同
 * （[hash01] 对 `psStarHash01` 的 32 位无符号运算），但 GPU 的 `float` 与 JVM 的
 * `double` 在格坐标边界上可能有 1 ulp 差异，**不承诺逐像素一致**。
 *
 * ## 输出域
 *
 * 两者都写**显示域**（0–1，与着色器 `colorOut` 同口径），直接加在天空底色上，
 * 不要再去过一次 `1−exp(−L)` 曝光（会把暗星光压没）。
 */
object SurfaceStars {

    /** 哈希 32 位掩码：Kotlin 用 Long 模拟 GLSL 的 `uint` 回绕。 */
    private const val MASK32: Long = 0xFFFFFFFFL

    /** 每个立方体面的格数：60 ⇒ 每格 1.5°×1.5°，全天约 2.2 万格。 */
    const val CELLS: Double = 60.0

    /** 每格出星概率：0.10 ⇒ 全天约 2000 颗，舷窗一屏（≈60°×45°）约 140 颗。 */
    const val DENSITY: Double = 0.10

    /** 星点核心锐度（格单位平方的倒数）：4000 ⇒ 可见半径 ≈ 0.024 格 ≈ 0.036° ≈ 1.3 像素。 */
    const val SHARPNESS: Double = 4000.0

    /** 星点峰值亮度（显示域）：1.0 = 满白，只有最亮的那几颗到顶。 */
    const val GAIN: Double = 1.0

    /** 地平线消光带（天顶余弦）：0 → 0.25 渐显；贴地的星被大气吃掉。 */
    const val HORIZON_FADE: Double = 0.25

    /** 最暗星的相对亮度：0.08 ⇒ 峰值约 20/255，在近黑底上仍数得出来。 */
    const val MIN_MAGNITUDE: Double = 0.08

    /** 星点色 R/G/B（GLSL `const vec3 PS_STAR_TINT = vec3(0.92, 0.96, 1.0)`）。 */
    val STAR_TINT: DoubleArray = doubleArrayOf(0.92, 0.96, 1.0)

    /** 气辉带峰值亮度（显示域）：0.045 ≈ 11/255，能看出"地平线不是纯黑"又不抢星。 */
    const val AIRGLOW_STRENGTH: Double = 0.045

    /** 气辉带衰减指数：6 ⇒ 地平线 1、仰角 30° 剩 2%、天顶基本为 0。 */
    const val AIRGLOW_FALLOFF: Double = 6.0

    /** 气辉色 R/G/B（GLSL `const vec3 PS_AIRGLOW_TINT = vec3(0.55, 1.0, 0.75)`）。 */
    val AIRGLOW_TINT: DoubleArray = doubleArrayOf(0.55, 1.0, 0.75)

    /** "这格有没有星"的哈希种子（GLSL `0x1B873593u`）。 */
    private const val SEED_LOTTERY: Long = 0x1B873593L

    /** 星在格内 x 偏移的哈希种子（GLSL `0x9E3779B9u`）。 */
    private const val SEED_OFFSET_X: Long = 0x9E3779B9L

    /** 星在格内 y 偏移的哈希种子（GLSL `0x85EBCA77u`）。 */
    private const val SEED_OFFSET_Y: Long = 0x85EBCA77L

    /**
     * 星点专用 32 位混洗（逐个与 GLSL `psStarHashU32` 相同）。
     *
     * @param cellX/cellY/cellZ 格坐标（可为负；按 uint 回绕解释）
     * @param seed 本次取用的种子，不同种子给出互不相关的序列
     * @return 32 位无符号结果，用 Long 的 0–0xFFFFFFFF 区间承载
     */
    private fun hashU32(cellX: Int, cellY: Int, cellZ: Int, seed: Long): Long {
        var h: Long = seed and MASK32
        h = h xor ((cellX.toLong() * 0x9E3779B1L) and MASK32)
        h = h xor ((cellY.toLong() * 0x85EBCA77L) and MASK32)
        h = h xor ((cellZ.toLong() * 0xC2B2AE3DL) and MASK32)
        h = h xor (h ushr 15)
        h = (h * 0x2C1B3C6DL) and MASK32
        h = h xor (h ushr 12)
        h = (h * 0x297A2D39L) and MASK32
        h = h xor (h ushr 15)
        return h and MASK32
    }

    /**
     * [0,1) 均匀分布（与 GLSL `psStarHash01` 相同：取低 24 位，正好是 float32 尾数位数）。
     *
     * 单独暴露是为了让测试能验"逐位镜像"这件事本身，而不是只验最终亮度。
     */
    fun hash01(cellX: Int, cellY: Int, cellZ: Int, seed: Long): Double =
        (hashU32(cellX, cellY, cellZ, seed) and 0xFFFFFFL) / 16777216.0

    /**
     * 视线在立方体面网格上的落点。
     *
     * @param face 面号 0–5（+X / −X / +Y / −Y / +Z / −Z）
     * @param cellU/cellV 面内格坐标（0–[CELLS)-1）
     * @param localU/localV 格内坐标 [0,1)
     */
    private data class StarCell(
        val face: Int,
        val cellU: Int,
        val cellV: Int,
        val localU: Double,
        val localV: Double,
    )

    /** 把单位视线投影到立方体面网格（与 GLSL `psStarCellUv` 同式）。 */
    private fun starCellOf(dirX: Double, dirY: Double, dirZ: Double): StarCell {
        val ax = abs(dirX)
        val ay = abs(dirY)
        val az = abs(dirZ)
        val u: Double
        val v: Double
        val face: Int
        when {
            ax >= ay && ax >= az -> {
                face = if (dirX >= 0.0) 0 else 1
                u = dirZ / ax
                v = dirY / ax
            }
            ay >= az -> {
                face = if (dirY >= 0.0) 2 else 3
                u = dirX / ay
                v = dirZ / ay
            }
            else -> {
                face = if (dirZ >= 0.0) 4 else 5
                u = dirX / az
                v = dirY / az
            }
        }
        // uv ∈ [−1,1] → 格坐标 [0, CELLS)；夹一下防止面边处出现第 61 格。
        val gridU = ((u * 0.5 + 0.5) * CELLS).coerceIn(0.0, CELLS - 0.001)
        val gridV = ((v * 0.5 + 0.5) * CELLS).coerceIn(0.0, CELLS - 0.001)
        val floorU = floor(gridU)
        val floorV = floor(gridV)
        return StarCell(
            face = face,
            cellU = floorU.toInt(),
            cellV = floorV.toInt(),
            localU = gridU - floorU,
            localV = gridV - floorV,
        )
    }

    /**
     * 给定视线方向的星点亮度（显示域，0–[GAIN]）。
     *
     * @param dirX/dirY/dirZ 单位视线（天体坐标；不要求精确归一，偏差只影响星的位置）
     * @param night 1 = 完全入夜，0 = 白天（= `1 − day`）
     * @param horizonFade 地平线消光：1 = 不受影响，0 = 完全吃掉
     * @return 星点亮度；多数方向是 0（约 90% 的格没有星，或有星但视线没扫到核）
     */
    fun brightnessAt(
        dirX: Double,
        dirY: Double,
        dirZ: Double,
        night: Double,
        horizonFade: Double,
    ): Double {
        if (night <= 0.001 || horizonFade <= 0.0) return 0.0

        val cell = starCellOf(dirX, dirY, dirZ)
        // 先判"这格有没有星"：约 90% 的格没有 ⇒ 到此为止，不再算两个偏移。
        val lottery = hash01(cell.cellU, cell.cellV, cell.face, SEED_LOTTERY)
        if (lottery > DENSITY) return 0.0

        // 星在格内 [0.2, 0.8]：避开格边，减少被邻格裁掉的比例。
        val starU = 0.2 + 0.6 * hash01(cell.cellU, cell.cellV, cell.face + 1, SEED_OFFSET_X)
        val starV = 0.2 + 0.6 * hash01(cell.cellU, cell.cellV, cell.face + 2, SEED_OFFSET_Y)
        val deltaU = cell.localU - starU
        val deltaV = cell.localV - starV
        val core = exp(-(deltaU * deltaU + deltaV * deltaV) * SHARPNESS)
        if (core < 0.01) return 0.0

        // 星等：lottery 越小越亮（0 ⇒ 1.0，DENSITY ⇒ 0.08）；三次方把大多数压暗。
        val rank = (lottery / DENSITY).coerceIn(0.0, 1.0)
        val magnitude = MIN_MAGNITUDE + (1.0 - MIN_MAGNITUDE) * (1.0 - rank).pow(3.0)
        return core * magnitude * GAIN * night * horizonFade
    }

    /**
     * 气辉带颜色（显示域 RGB，写入 [out]）。
     *
     * @param upness 单位视线在当地天顶上的分量（−1–1，内部夹到 0–1）
     * @param density 眼高处相对海平面的密度（0–1；60 km ⇒ 8.6e-4，几乎为 0）
     * @param night 1 = 完全入夜，0 = 白天
     * @param out 写入处；调用方负责与天空底色相加
     */
    fun airglowInto(upness: Double, density: Double, night: Double, out: MutableLinearRgb) {
        val band = (1.0 - upness.coerceIn(0.0, 1.0)).pow(AIRGLOW_FALLOFF)
        val scale = AIRGLOW_STRENGTH * band * density * night
        out.set(
            (AIRGLOW_TINT[0] * scale).toFloat(),
            (AIRGLOW_TINT[1] * scale).toFloat(),
            (AIRGLOW_TINT[2] * scale).toFloat(),
        )
    }

    /** 星点色与亮度相乘后逐通道写入 [out]（着色器里 `PS_STAR_TINT * psStarField(...)` 的镜像）。 */
    fun starInto(brightness: Double, out: MutableLinearRgb) {
        out.set(
            (STAR_TINT[0] * brightness).toFloat(),
            (STAR_TINT[1] * brightness).toFloat(),
            (STAR_TINT[2] * brightness).toFloat(),
        )
    }
}
