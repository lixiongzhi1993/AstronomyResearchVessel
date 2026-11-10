package com.spacetraveler.surface

import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 贴地天空：太阳盘 + Rayleigh/Mie 方向性散射 + 卷云/积云。
 *
 * ## 算法来源
 *
 * | 部分 | 出处 | 许可 |
 * | --- | --- | --- |
 * | Rayleigh 相位 `3/16π · (1+μ²)`、Mie 各向异性相位 | Nishita et al. 1993 / 教科书标准式 | 公开文献（档 1） |
 * | 消光拟合、卷云/积云 fBm 层叠 | [shff/opengl_sky](https://github.com/shff/opengl_sky) `main.c` 片元着色器 | **MIT**（Silvio Henrique Ferreira, 2019） |
 * | 太阳盘角半径 | 天文常数 ≈ 0.267°（日地距离处） | 公开常数 |
 *
 * Kotlin 移植保留 opengl_sky 的常数（`Br`/`Bm`/`g`/`nitrogen`）与云层 `smoothstep` 结构；
 * 坐标系改为"天顶 = 远离行星中心"，太阳方向由调用方传入（本项目没有全局 time 动画太阳）。
 *
 * ## 不做的
 *
 * - 不引入 GLSL / 自定义着色器（平台没有）
 * - 不拷贝 Celestia / SpaceEngine
 * - 云只改天空颜色，不改地表高度
 */
object AtmosphericSky {

    /** Rayleigh 散射系数标度（opengl_sky）。 */
    private const val BR = 0.0025

    /** Mie 散射系数标度（opengl_sky）。 */
    private const val BM = 0.0003

    /** Mie 各向异性因子（越接近 1 日晕越尖）。 */
    private const val G = 0.98

    /** 氮波长代理（opengl_sky `nitrogen`）。 */
    private const val NITROGEN_R = 0.650
    private const val NITROGEN_G = 0.570
    private const val NITROGEN_B = 0.475

    /** 太阳角半径（弧度）：0.267°。 */
    private val SUN_ANGULAR_RADIUS_RAD = Math.toRadians(0.267)

    /** 太阳盘核心线性色（略偏暖，透过大气后再乘 extinction）。 */
    private const val SUN_CORE_R = 12f
    private const val SUN_CORE_G = 11f
    private const val SUN_CORE_B = 10f

    /** 卷云覆盖（0–1），opengl_sky 默认 0.4。 */
    private const val CIRRUS = 0.45f

    /** 积云覆盖（0–1），opengl_sky 默认 0.8；贴地窗里略降以免糊满。 */
    private const val CUMULUS = 0.55f

    /** 云层相位（无风动画时固定；留接口给日后推进）。 */
    private const val CLOUD_PHASE = 0.0

    /**
     * 曝光（opengl_sky 等价于对 color 做 `1-exp(-c)` 前的增益）。
     * 1.0 保留源项目观感；偏小会压暗整片天。
     */
    private const val EXPOSURE = 1.0

    private val KR_R = BR / NITROGEN_R.pow(4.0)
    private val KR_G = BR / NITROGEN_G.pow(4.0)
    private val KR_B = BR / NITROGEN_B.pow(4.0)
    private val KM_R = BM / NITROGEN_R.pow(0.84)
    private val KM_G = BM / NITROGEN_G.pow(0.84)
    private val KM_B = BM / NITROGEN_B.pow(0.84)

    /**
     * 采样一缕贴地天空色（线性 RGB，可能 >1，调用方再钳位编码）。
     *
     * @param viewX/Y/Z 单位视线（天体坐标）
     * @param sunX/Y/Z 指向太阳的单位方向（天体坐标）
     * @param upX/Y/Z 天顶单位方向（= −球心方向）
     * @param out 写入处
     */
    fun sampleInto(
        viewX: Double,
        viewY: Double,
        viewZ: Double,
        sunX: Double,
        sunY: Double,
        sunZ: Double,
        upX: Double,
        upY: Double,
        upZ: Double,
        out: MutableLinearRgb,
    ) {
        // opengl_sky 用 pos.y 当天顶分量；这里投影到 up
        val elevation = (viewX * upX + viewY * upY + viewZ * upZ).coerceIn(0.0, 1.0)
        if (elevation <= 0.0) {
            // 地平线以下：调用方不该来问；给地平线色兜底
            out.red = 0.4f
            out.green = 0.55f
            out.blue = 0.75f
            return
        }
        val sunElevation = (sunX * upX + sunY * upY + sunZ * upZ)
        val mu = (viewX * sunX + viewY * sunY + viewZ * sunZ).coerceIn(-1.0, 1.0)

        // —— Rayleigh + Mie（opengl_sky）——
        val rayleigh = 3.0 / (8.0 * PI) * (1.0 + mu * mu)
        val mieDenom = (1.0 + G * G - 2.0 * G * mu).coerceAtLeast(1e-6)
        val miePhase = (1.0 - G * G) / (2.0 + G * G) / mieDenom.pow(1.5)
        val mieR = (KR_R + KM_R * miePhase) / (BR + BM)
        val mieG = (KR_G + KM_G * miePhase) / (BR + BM)
        val mieB = (KR_B + KM_B * miePhase) / (BR + BM)

        val posY = elevation
        val fsunY = sunElevation
        val dayExtR =
            dayExtinctionChannel(posY, fsunY, KR_R)
        val dayExtG =
            dayExtinctionChannel(posY, fsunY, KR_G)
        val dayExtB =
            dayExtinctionChannel(posY, fsunY, KR_B)
        val night = ((1.0 - exp(fsunY.coerceAtMost(0.0))) * 0.2).coerceIn(0.0, 1.0)
        val nightMix = (-fsunY * 0.2 + 0.5).coerceIn(0.0, 1.0)
        val extR = mix(dayExtR, night, nightMix)
        val extG = mix(dayExtG, night, nightMix)
        val extB = mix(dayExtB, night, nightMix)

        var red = (rayleigh * mieR * extR).toFloat()
        var green = (rayleigh * mieG * extG).toFloat()
        var blue = (rayleigh * mieB * extB).toFloat()

        // —— 太阳盘：视线落在太阳角半径内时叠加强核心 ——
        val sunCos = cos(SUN_ANGULAR_RADIUS_RAD)
        if (mu >= sunCos && sunElevation > -0.05) {
            val edge = ((mu - sunCos) / (1.0 - sunCos)).coerceIn(0.0, 1.0).toFloat()
            val disc = edge * edge
            red += SUN_CORE_R * disc * extR.toFloat()
            green += SUN_CORE_G * disc * extG.toFloat()
            blue += SUN_CORE_B * disc * extB.toFloat()
        }

        // —— 云（opengl_sky：卷云一层 + 积云三层）——
        // 把视线投到"以天顶为 y 的局部架"：用 up 与任意切向构造 pos
        val (px, py, pz) = skyLocalPosition(viewX, viewY, viewZ, upX, upY, upZ, elevation)
        val extinctionScale = max(extR, max(extG, extB)).toFloat().coerceAtLeast(0.05f)

        // 贴地窗多数射线仰角 <5°：opengl_sky 的 px/py 会爆炸并把云层糊满；
        // 用抬高后的投影分母 + 仰角权重，让云只在中高仰角显形。
        val cloudProjY = max(py, 0.25)
        val elevW = elevation.toFloat().coerceIn(0f, 1f)
        val cirrusDensity =
            smoothstep(
                1f - CIRRUS,
                1f,
                fbm(px / cloudProjY * 2.0 + CLOUD_PHASE * 0.05, py, pz / cloudProjY * 2.0),
            ) * 0.3f
        val cirrusW = cirrusDensity * elevW * elevW
        red = mix(red, extinctionScale * 1.6f, cirrusW)
        green = mix(green, extinctionScale * 1.6f, cirrusW)
        blue = mix(blue, extinctionScale * 1.6f, cirrusW)

        for (layer in 0 until 3) {
            val scale = 0.7 + layer * 0.01
            val density =
                smoothstep(
                    1f - CUMULUS,
                    1f,
                    fbm(
                        scale * px / cloudProjY + CLOUD_PHASE * 0.3,
                        scale * 1.0,
                        scale * pz / cloudProjY + layer * 0.1,
                    ),
                )
            val w = min(density, 1f) * elevW * elevW
            val cloud = extinctionScale * density * 2.2f
            red = mix(red, cloud, w)
            green = mix(green, cloud, w)
            blue = mix(blue, cloud, w)
        }

        // opengl_sky 片元末尾：`1 - exp(-color)`，把 HDR 散射压回可显示区间；
        // 不做这一步，光栅器的 clamp(0,1) 会把整片天空压成同一白。
        out.red = (1.0 - exp(-red.toDouble() * EXPOSURE)).toFloat()
        out.green = (1.0 - exp(-green.toDouble() * EXPOSURE)).toFloat()
        out.blue = (1.0 - exp(-blue.toDouble() * EXPOSURE)).toFloat()
    }

    /** opengl_sky `day_extinction` 单通道。 */
    private fun dayExtinctionChannel(posY: Double, fsunY: Double, kr: Double): Double {
        val heightTerm = exp(-posY * 16.0) + 0.1
        val inner = -((posY + fsunY * 4.0) * heightTerm / 80.0) / BR
        val a = exp(-exp(inner) * heightTerm * kr / BR)
        val b = exp(-posY * exp(-posY * 8.0) * 4.0)
        val c = exp(-posY * 2.0) * 4.0
        return a * b * c
    }

    /**
     * 把视线投到"天顶为 +Y"的局部坐标，供云噪声使用（模拟 opengl_sky 的 `pos`）。
     */
    private fun skyLocalPosition(
        viewX: Double,
        viewY: Double,
        viewZ: Double,
        upX: Double,
        upY: Double,
        upZ: Double,
        elevation: Double,
    ): Triple<Double, Double, Double> {
        // 选一个不与 up 平行的轴做叉积
        val ax = if (kotlin.math.abs(upY) < 0.9) 0.0 else 1.0
        val ay = if (kotlin.math.abs(upY) < 0.9) 1.0 else 0.0
        val az = 0.0
        var tx = ay * upZ - az * upY
        var ty = az * upX - ax * upZ
        var tz = ax * upY - ay * upX
        val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-9)
        tx /= tLen
        ty /= tLen
        tz /= tLen
        val bx = upY * tz - upZ * ty
        val by = upZ * tx - upX * tz
        val bz = upX * ty - upY * tx
        val east = viewX * tx + viewY * ty + viewZ * tz
        val north = viewX * bx + viewY * by + viewZ * bz
        return Triple(east, elevation.coerceAtLeast(0.05), north)
    }

    // —— 以下噪声直接移植自 opengl_sky（MIT）——

    private fun hash(n: Double): Double {
        val x = sin(n) * 43758.5453123
        return x - floor(x)
    }

    private fun noise(x: Double, y: Double, z: Double): Double {
        val fx = x - floor(x)
        val fy = y - floor(y)
        val fz = z - floor(z)
        val ix = floor(x)
        val iy = floor(y)
        val iz = floor(z)
        val n = ix * 1.0 + iy * 157.0 + iz * 113.0
        return mix(
            mix(
                mix(hash(n + 0.0), hash(n + 1.0), fx),
                mix(hash(n + 157.0), hash(n + 158.0), fx),
                fy,
            ),
            mix(
                mix(hash(n + 113.0), hash(n + 114.0), fx),
                mix(hash(n + 270.0), hash(n + 271.0), fx),
                fy,
            ),
            fz,
        )
    }

    /** opengl_sky 的 5 层 fbm（固定旋转矩阵 m）。 */
    private fun fbm(x0: Double, y0: Double, z0: Double): Float {
        var x = x0
        var y = y0
        var z = z0
        var f = 0.0
        f += noise(x, y, z) / 2.0
        // m = mat3(0, 1.6, 1.2, -1.6, 0.72, -0.96, -1.2, -0.96, 1.28)
        run {
            val nx = 0.0 * x + 1.6 * y + 1.2 * z
            val ny = -1.6 * x + 0.72 * y + -0.96 * z
            val nz = -1.2 * x + -0.96 * y + 1.28 * z
            x = nx * 1.1
            y = ny * 1.1
            z = nz * 1.1
        }
        f += noise(x, y, z) / 4.0
        run {
            val nx = 0.0 * x + 1.6 * y + 1.2 * z
            val ny = -1.6 * x + 0.72 * y + -0.96 * z
            val nz = -1.2 * x + -0.96 * y + 1.28 * z
            x = nx * 1.2
            y = ny * 1.2
            z = nz * 1.2
        }
        f += noise(x, y, z) / 6.0
        run {
            val nx = 0.0 * x + 1.6 * y + 1.2 * z
            val ny = -1.6 * x + 0.72 * y + -0.96 * z
            val nz = -1.2 * x + -0.96 * y + 1.28 * z
            x = nx * 1.3
            y = ny * 1.3
            z = nz * 1.3
        }
        f += noise(x, y, z) / 12.0
        run {
            val nx = 0.0 * x + 1.6 * y + 1.2 * z
            val ny = -1.6 * x + 0.72 * y + -0.96 * z
            val nz = -1.2 * x + -0.96 * y + 1.28 * z
            x = nx * 1.4
            y = ny * 1.4
            z = nz * 1.4
        }
        f += noise(x, y, z) / 24.0
        return f.toFloat()
    }

    private fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge0 == edge1) return if (x < edge0) 0f else 1f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
