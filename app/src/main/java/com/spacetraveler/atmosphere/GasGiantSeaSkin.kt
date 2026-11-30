package com.spacetraveler.atmosphere

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.PlanetSurfaceKind
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 气巨 / 冰巨的**表面外观配方**：「光谱海 + 全云天空 + 贴身云团」。
 *
 * ## 尺度的唯一原则：**细节按距离 / 眼高分级，按屏幕频率定尺寸**（P2-B9，2026-11-30）
 *
 * 2026-11-23 的版本把涟漪波长写死 45 m、云团格子写死 84 m。实测（离线光栅，144×108 窗）
 * 贴地 5 m 时窗面只覆盖 **3.0 m** 的液面 ⇒ 45 m 的波在窗里是**一条直线**，
 * 而 20 km 时窗面覆盖 12 km ⇒ 84 m 的云团是**亚像素**。两端都糊成一片
 * （`p95−p50`：木星 5 m = 8.4、20 km = 2.1；海王星 20 km = 0.0）。
 *
 * 所以尺度不再有"米数"这个产品口径，而是：
 *
 * | 细节 | 尺寸由谁定 | 目标 |
 * | --- | --- | --- |
 * | 涟漪 | **命中点距离**：`λ = 0.45 × distanceM` | 窗内始终有 2–3 个波 ⇒ 任何高度都不糊、也不闪（不会落到亚像素） |
 * | 云团格子 | **眼高**按 2 的幂分级，两级交叉淡化 | 身边永远有几团云；跨级时连续过渡，不"换一套云" |
 *
 * 这条同时解决 B9 的第 ③ 条（"尺度自适应"）：同一天体在不同高度、不同半径的天体在同一
 * **眼高**下，角尺寸一致 —— 因为尺寸只由眼高 / 距离决定，不读天体半径。
 *
 * ## 光谱色为什么不取色板
 *
 * 色板（`PlanetAppearance.palette`）是**云顶反照率**——那是大气顶被照亮的云带颜色，
 * 与深层的流体／液面颜色不是一回事。真实气巨的色调由吸收物决定（Tholin、氨、甲烷、
 * 碱金属……），所以这里用**天体种子**确定性选一种深色，同种子同宇宙、不同天体不同色族：
 * 深红 / 深琥珀 / 深绿 / 深青 / 深蓝 / 深紫。
 *
 * 代价（写清楚，别当成没发生）：从外面看（T0/T1）仍然是色板的条带色，
 * 进入大气后换成光谱色 —— 这是一次**有意**的换色族，不是"同一片地表换脸"，
 * 因为外面看到的是云顶、里面看到的是液面。
 *
 * ## 云团的立体明暗（B9 第 ② 条）
 *
 * 只调 alpha 的云团在窗里是一层"亮雾"：中心实、边缘软，但没有顶光与暗底，
 * 所以看不出是一团云。这里给每团一份**逐团明暗**（[BlobField.shade]）：
 * 射线从团心附近穿过时最亮，往边缘按 `1 − q²` 压暗；团在眼上方时再压一档
 * （看到的是背光的一面）。它是纯几何量，CPU 与 GLSL 用同一表达式。
 *
 * ## 与 GPU 窗面的一致性
 *
 * 本类是**纯函数 + 常量**的唯一来源：CPU 光栅（`GasGiantSurfacePainter`）直接调它，
 * `planetSurface.glsl` / `planetSurfaceLite.glsl` 用手写镜像（`PS_GAS_*` 常量与
 * `psGasSea` / `psGasSky` / `psGasBlobField`）。色板通过 [palette] 传进 `p0..p4` 端口，
 * 所以**颜色只有一份**，镜像的只是公式与尺度常量。
 *
 * @param seed 天体种子（云团格子与"选哪一种光谱色"都由它决定）
 * @param spectralColor 海面深色（线性光，p0）
 * @param spectralHighlight 海面涟漪亮部（线性光，p1）
 * @param cloudLit 云团受光色（线性光，p2）
 * @param cloudShadow 云团暗部（线性光，p3；当前只给 CPU 的云团底部做读数，着色器留给后续）
 * @param cloudWall 天空云墙色（线性光，p4）
 * @param descent 下降剖面：越深越暗越暖、云层里白化（见 [GasGiantDescent]）
 */
class GasGiantSeaSkin private constructor(
    val seed: Long,
    val spectralColor: LinearColor,
    val spectralHighlight: LinearColor,
    val cloudLit: LinearColor,
    val cloudShadow: LinearColor,
    val cloudWall: LinearColor,
    val descent: GasGiantDescent,
) {

    /**
     * 交给着色器 `p0..p4` 的**唯一色板**（顺序即端口顺序）。
     *
     * 顺序不能改：`planetSurface*.glsl` 的气巨分支按 `p0` 海面 / `p1` 亮部 /
     * `p2` 云受光 / `p3` 云暗部 / `p4` 云墙读取。
     */
    val palette: List<LinearColor> =
        listOf(spectralColor, spectralHighlight, cloudLit, cloudShadow, cloudWall)

    /** 云团格子的哈希源：与云墙噪声分开一个域，避免"云团正好落在噪声极值上"。 */
    private val cloudNoise = ValueNoise3(seed xor CLOUD_SEED_SALT)

    /** 天气场（纬向风 + 局部涡旋）：P2-B9 ④ 唯一的时间演化来源，同种子恒等。 */
    val weather: GasGiantWeather = GasGiantWeather.of(seed)

    /** 天气采样的复用容器（热路径零分配：每像素写入同一个对象）。 */
    private val weatherScratch = GasGiantWeather.Sample()

    /** 云团场的复用容器（热路径零分配：每帧不新建任何对象）。 */
    private val blobFieldScratch = BlobField()

    /** 单级云团的复用容器（与 [blobFieldScratch] 分开，避免自覆盖）。 */
    private val blobOctaveScratch = BlobField()

    /**
     * 光谱海的颜色（**零分配**，热循环用）。
     *
     * 组成：涟漪（两个倍频程解析正弦，波长随**命中距离**走）→ 海面与亮部插值 →
     * 按距离混进云墙色（雾）→ 叠上眼与海面之间的云团（带逐团明暗）。
     *
     * @param rayEast 单位视线在局部 ENU 的东分量
     * @param rayNorth 同上，北分量
     * @param rayUp 同上，天顶分量（+1 = 抬头）
     * @param distanceM 眼到命中点的距离（米）
     * @param eyeAltitudeM 眼相对流体层顶的高程（米，≥ 0）
     * @param timeSeconds 天气演化时间（秒，单调递增；0 = 首帧）。见 [GasGiantWeather]
     * @param out 写入线性 RGB（0–1）
     */
    fun seaColorInto(
        rayEast: Double,
        rayNorth: Double,
        rayUp: Double,
        distanceM: Double,
        eyeAltitudeM: Double,
        timeSeconds: Double = 0.0,
        out: MutableLinearRgb,
    ) {
        val hitEastM = rayEast * distanceM
        val hitNorthM = rayNorth * distanceM
        // 天气：流体层顶的密度扰动（正 = 云更厚 ⇒ 海面被遮暗；负 = 云更薄 ⇒ 更爽亮）。
        // 每像素一次，零分配；涡旋与风带都在里面。
        weather.sample(hitEastM, hitNorthM, timeSeconds, weatherScratch)
        val cloudShadow = if (weatherScratch.density > 0.0) weatherScratch.density else 0.0
        // 波高 → 波峰占比；再用"东向坡度"做受光。坡度是波高的解析差分，
        // 所以亮暗与波形严格对应（不会出现"亮的在波谷"这种抵消）。
        val crest = 0.5 + 0.5 * rippleHeight(hitEastM, hitNorthM, distanceM)
        // 坡度步长取最细那一档波长的 1/4：细波段在高空已被 LOD 关掉，这一步不会引入噪声。
        val slopeStepM = RIPPLE_FINEST_M * RIPPLE_SLOPE_STEP
        val slope =
            rippleHeight(hitEastM + slopeStepM, hitNorthM, distanceM) -
                rippleHeight(hitEastM - slopeStepM, hitNorthM, distanceM)
        val sheen = 0.5 + 0.5 * (slope / RIPPLE_SLOPE_SCALE).coerceIn(-1.0, 1.0)

        // 波谷 → 波峰：不是"深色混一点亮色"，而是**两档颜色**再乘受光系数。
        // 旧版只把 34% 混向亮部，线性差 0.126 ≈ sRGB 6 级 ⇒ 窗里根本看不出波。
        val troughRed = spectralColor.r * RIPPLE_TROUGH_SHARE
        val troughGreen = spectralColor.g * RIPPLE_TROUGH_SHARE
        val troughBlue = spectralColor.b * RIPPLE_TROUGH_SHARE
        val light = SHEEN_BASE + SHEEN_RANGE * sheen
        var red = (troughRed + (spectralHighlight.r - troughRed) * crest) * light
        var green = (troughGreen + (spectralHighlight.g - troughGreen) * crest) * light
        var blue = (troughBlue + (spectralHighlight.b - troughBlue) * crest) * light

        // ── 距离雾：液面越远越接近云墙色。这不是"装饰"：它同时承担
        //    「液面与气体之间界限模糊」这一条 —— 远处没有一条硬地平线。
        //    上限刻意留在 0.86：雾太浓会把涟漪的最后一点结构也吃掉（B9 实测）。
        //    特征距离随**眼高**变（`GasGiantDescent.seaFogDistanceM`）：越靠近云底，
        //    眼到液面之间的气柱越长 ⇒ 液面被云打淡得越厉害。写死 900 m 时 3 km 与 20 km
        //    的窗面几乎同色（实测只差 3.01/255）。
        val fog = (1.0 - exp(-distanceM / descent.seaFogDistanceM(eyeAltitudeM))) * SEA_FOG_MAX
        red += (cloudWall.r - red) * fog
        green += (cloudWall.g - green) * fog
        blue += (cloudWall.b - blue) * fog

        // ── 天气的遮挡**在雾之后**施加：远处的液面已经被雾刷成云墙色，
        //    若把压暗放在雾之前，20 km 高空那一片会被雾直接冲掉
        //    （实测 4 s 画面差只有 0.44/255 ⇒ 看起来静止）。
        //    物理上也对：挡住入射光的是眼与液面之间那层云，与液面被雾"看淡"无关。
        if (cloudShadow > 0.0) {
            val shade = 1.0 - SEA_CLOUD_SHADE * cloudShadow
            red *= shade
            green *= shade
            blue *= shade
        }

        // ── 眼与海面之间的云团：云在任何高度都有，所以低头也要能看见。
        val field = blobField(rayEast, rayNorth, rayUp, eyeAltitudeM, timeSeconds, weatherScratch.stormCore)
        val alpha = field.alpha * SEA_BLOB_SHARE
        val lit = SEA_BLOB_LIT_LEVEL * field.shade
        red += (cloudLit.r * lit - red) * alpha
        green += (cloudLit.g * lit - green) * alpha
        blue += (cloudLit.b * lit - blue) * alpha

        // ── 下降剖面（P2-B10，2026-11-30）：整帧统一衰减。
        //    越深越暗（眼上方气柱更长 ⇒ 吸收更多）、蓝通道再多压一点（偏暖）；
        //    云层里再朝"云白"白化。三者都只乘在颜色上，不改几何与不透明度，
        //    所以涟漪 / 云团的相对对比度不受影响（B9 的判据仍然成立）。
        val depthScale = descent.depthGain(eyeAltitudeM)
        red *= depthScale
        green *= depthScale
        blue *= descent.blueGain(eyeAltitudeM)
        val whiteout = descent.whiteout(eyeAltitudeM)
        if (whiteout > 0.0) {
            red += (GasGiantDescent.WHITEOUT_COLOR.r - red) * whiteout
            green += (GasGiantDescent.WHITEOUT_COLOR.g - green) * whiteout
            blue += (GasGiantDescent.WHITEOUT_COLOR.b - blue) * whiteout
        }

        out.set(red.toFloat(), green.toFloat(), blue.toFloat())
    }

    /**
     * 天空（地平线以上）的颜色：**完全不透明的云墙** + 贴身云团（带逐团明暗）。
     *
     * 云墙本身带两层噪声起伏（不至于是一块死色），云团再叠上去形成"附近随处可见的云块"。
     * 返回的颜色一定不透明，所以气巨的天空里**没有星空、没有太阳**。
     *
     * @param directionBodyX 视线在天体坐标系的单位方向 X（噪声采样用）
     * @param directionBodyY 同上，Y
     * @param directionBodyZ 同上，Z
     * @param rayEast 单位视线在局部 ENU 的东分量
     * @param rayNorth 同上，北分量
     * @param rayUp 同上，天顶分量
     * @param eyeAltitudeM 眼相对流体层顶的高程（米）
     * @param noise 与天体种子绑定的噪声（调用方复用实例）
     * @param timeSeconds 天气演化时间（秒，单调递增；0 = 首帧）。见 [GasGiantWeather]
     * @param out 写入线性 RGB（0–1）
     */
    fun skyColorInto(
        directionBodyX: Double,
        directionBodyY: Double,
        directionBodyZ: Double,
        rayEast: Double,
        rayNorth: Double,
        rayUp: Double,
        eyeAltitudeM: Double,
        noise: ValueNoise3,
        timeSeconds: Double = 0.0,
        out: MutableLinearRgb,
    ) {
        val variation =
            noise.fbm(
                directionBodyX * SKY_NOISE_CELLS,
                directionBodyY * SKY_NOISE_CELLS,
                directionBodyZ * SKY_NOISE_CELLS,
                octaves = 2,
            )
        // 天空的天气采样取射线上一段**固定距离**（不是命中点，因为天空没有命中点）：
        // 200 m 在窗里的张角约 3° ⇒ 同一片云横跨多个像素，看得出是"一块"而不是逐像素噪点。
        weather.sample(
            rayEast * SKY_WEATHER_DISTANCE_M,
            rayNorth * SKY_WEATHER_DISTANCE_M,
            timeSeconds,
            weatherScratch,
        )
        val level = SKY_LEVEL_BASE + SKY_LEVEL_RANGE * variation + SKY_WEATHER_RANGE * weatherScratch.density
        var red = cloudWall.r * level
        var green = cloudWall.g * level
        var blue = cloudWall.b * level

        val field = blobField(rayEast, rayNorth, rayUp, eyeAltitudeM, timeSeconds, weatherScratch.stormCore)
        val lit = (BLOB_LIT_BASE + BLOB_LIT_RANGE * variation) * field.shade
        red += (cloudLit.r * lit - red) * field.alpha
        green += (cloudLit.g * lit - green) * field.alpha
        blue += (cloudLit.b * lit - blue) * field.alpha

        // ── 下降剖面（与 [seaColorInto] 同一段）：越深越暗越暖，云层里白化。
        //    天空与海面必须用同一组系数，否则海平线上会出现一条"亮度台阶"。
        val depthScale = descent.depthGain(eyeAltitudeM)
        red *= depthScale
        green *= depthScale
        blue *= descent.blueGain(eyeAltitudeM)
        val whiteout = descent.whiteout(eyeAltitudeM)
        if (whiteout > 0.0) {
            red += (GasGiantDescent.WHITEOUT_COLOR.r - red) * whiteout
            green += (GasGiantDescent.WHITEOUT_COLOR.g - green) * whiteout
            blue += (GasGiantDescent.WHITEOUT_COLOR.b - blue) * whiteout
        }

        out.set(red.toFloat(), green.toFloat(), blue.toFloat())
    }

    /**
     * 海面涟漪的亮度系数（0–1，0.5 = 平）。见 [rippleHeight] 的尺度说明。
     *
     * @param rayEast 单位视线东分量
     * @param rayNorth 单位视线北分量
     * @param distanceM 眼到命中点的距离（米）
     * @return 0–1 的起伏系数（0.5 = 平）
     */
    fun rippleMask(rayEast: Double, rayNorth: Double, distanceM: Double): Double =
        0.5 + 0.5 * rippleHeight(rayEast * distanceM, rayNorth * distanceM, distanceM)

    /**
     * 波高场（−1–1）：**四档固定物理波长**（450 m / 45 m / 4.5 m / 0.45 m），
     * 按"落在屏幕上有几像素"做 LOD 淡入淡出，最后按权重归一。
     *
     * ## 为什么是固定物理波长 + 屏幕 LOD，而不是"波长跟距离走"
     *
     * 2026-11-23 版是固定 45 m：贴地 5 m 时窗面只覆盖 3 m ⇒ 窗里是一条直线；
     * 20 km 时窗面覆盖 12 km ⇒ 45 m 是亚像素噪声。两端都糊。
     *
     * 中途试过把波长写成 `0.24 × 距离`（屏幕频率固定）：数字好看了，但**相位只跟视线
     * 方向有关、与距离无关** —— 前进时波纹不迎面而来，画面像贴了一层静止花纹（游动）。
     * 所以最后用物理波长 + LOD：近处用细波段、远处用粗波段，相位是真实空间位置，
     * 前进时波纹会朝你压过来。
     *
     * ## LOD 判据
     *
     * 一档波长 `λ` 在距离 `d` 处占 `λ / d / RIPPLE_PIXEL_RAD` 个像素（`RIPPLE_PIXEL_RAD`
     * 是 T2 窗面中心一个像素的张角，≈ 0.0042 rad）。低于 [RIPPLE_LOD_MIN_PX] 就淡出，
     * 到 [RIPPLE_LOD_FULL_PX] 完全在场 —— 于是**不会出现亚像素闪烁**，也不会整片刷平。
     *
     * @param hitEastM 命中点相对眼的东向米数
     * @param hitNorthM 命中点相对眼的北向米数
     * @param distanceM 眼到命中点的距离（米，LOD 用）
     * @return −1–1 的波高（0 = 静水面）
     */
    fun rippleHeight(hitEastM: Double, hitNorthM: Double, distanceM: Double): Double {
        var sum = 0.0
        var weightSum = 0.0
        var wavelength = RIPPLE_COARSEST_M
        for (octave in 0 until RIPPLE_OCTAVE_COUNT) {
            val featurePixels = wavelength / distanceM / RIPPLE_PIXEL_RAD
            // 细端：亚像素就关掉（闪烁源）；粗端：一个波占满窗面也关掉，
            // 否则它只是把整片液面整体提亮/压暗，还把归一化权重抢走（实测对比度掉一半）。
            val fineIn =
                ((featurePixels - RIPPLE_LOD_MIN_PX) / (RIPPLE_LOD_FULL_PX - RIPPLE_LOD_MIN_PX))
                    .coerceIn(0.0, 1.0)
            val coarseOut =
                ((RIPPLE_LOD_COARSE_PX - featurePixels) / RIPPLE_LOD_COARSE_SPAN_PX)
                    .coerceIn(0.0, 1.0)
            val weight = fineIn * coarseOut
            if (weight > 0.0) {
                sum += weight * rippleOctave(hitEastM, hitNorthM, wavelength, octave)
                weightSum += weight
            }
            wavelength *= RIPPLE_OCTAVE_RATIO
        }
        return if (weightSum <= 0.0) 0.0 else (sum / weightSum).coerceIn(-1.0, 1.0)
    }

    /**
     * 单档波高（−1–1）：两对互相斜交的正弦，两档之间方向错开，避免所有波峰叠在同一方向。
     *
     * @param hitEastM 命中点相对眼的东向米数
     * @param hitNorthM 同上，北向
     * @param wavelengthM 该档波长（米）
     * @param octave 档位序号（决定方向错角）
     * @return −1–1 的波高
     */
    private fun rippleOctave(
        hitEastM: Double,
        hitNorthM: Double,
        wavelengthM: Double,
        octave: Int,
    ): Double {
        val u = hitEastM / wavelengthM
        val v = hitNorthM / wavelengthM
        // 每档方向转 37°：整数倍的正弦不会锁成一张规则格纹
        val angle = octave * RIPPLE_OCTAVE_TURN_RAD
        val cosTurn = kotlin.math.cos(angle)
        val sinTurn = kotlin.math.sin(angle)
        val turnedEast = u * cosTurn - v * sinTurn
        val turnedNorth = u * sinTurn + v * cosTurn
        val waveA = sin(turnedEast * 3.1 + turnedNorth * 1.7) * sin(turnedNorth * 2.9 - turnedEast * 1.3)
        val waveB = sin(turnedEast * 6.7 - turnedNorth * 4.3) * sin(turnedNorth * 5.3 + turnedEast * 3.9)
        return RIPPLE_OCTAVE_MAIN * waveA + RIPPLE_OCTAVE_FINE * waveB
    }

    /**
     * 贴身云团的累积不透明度（0–1）。保留这条签名给"只要有云没云"的调用方。
     *
     * @param rayEast 单位视线东分量
     * @param rayNorth 单位视线北分量
     * @param rayUp 单位视线天顶分量
     * @param eyeAltitudeM 眼相对流体层顶的高程（米）
     * @param timeSeconds 天气演化时间（秒）；默认 0 = 首帧
     * @return 该视线上累积的云团不透明度（0 = 没有云，1 = 完全挡住）
     */
    fun cloudAlpha(
        rayEast: Double,
        rayNorth: Double,
        rayUp: Double,
        eyeAltitudeM: Double,
        timeSeconds: Double = 0.0,
    ): Double = blobField(rayEast, rayNorth, rayUp, eyeAltitudeM, timeSeconds).alpha

    /**
     * 云团场的采样结果。
     *
     * @param alpha 累积不透明度（0–1）
     * @param shade 逐团明暗（[SHADE_BASE]–[SHADE_BASE]+[SHADE_RANGE]；1 = 正对受光面）
     */
    class BlobField {
        /** 累积不透明度（0–1）。 */
        var alpha: Double = 0.0

        /** 逐团明暗（见 [SHADE_BASE] / [SHADE_RANGE]；1 = 正对受光面）。 */
        var shade: Double = 1.0
    }

    /**
     * 云团场：按眼高做 **2 的幂分级 + 两级交叉淡化**。
     *
     * ## 几何
     *
     * 云团落在边长 `cellM` 的立方格子里，格子**锚在眼位**上（x / y 以眼为原点，
     * z 用绝对高程）——所以玩家飞到任何高度，身边都有云团。
     * 每格一片，取眼所在格与相邻的 2×2×2 共 8 片；再乘两个相邻分级（共 16 片）。
     *
     * `cellM = BLOB_CELL_NEAR_M × 2^k`，`k = floor(log2(max(眼高, 参考眼高) / 参考眼高))`，
     * 两级权重 `1 − f` / `f`（f 为对数的小数部分）。跨级时两级同时在场，
     * 所以云团不会"换一套"。
     *
     * ## 为什么用解析球体而不是 3D 噪声步进
     *
     * 光栅是 CPU 逐纹素跑的（一扇窗 8,992 纹素），每像素 27 次噪声采样会把
     * 单片成本从 17–34 ms 推到 60 ms+。球心 / 半径是**每次绘制算一次**的常量，
     * 每像素只做 16 次射线-球最近距离判定（每次约 10 次浮点运算）。
     *
     * @param rayEast 单位视线东分量
     * @param rayNorth 单位视线北分量
     * @param rayUp 单位视线天顶分量
     * @param eyeAltitudeM 眼相对流体层顶的高程（米）
     * @param timeSeconds 天气演化时间（秒）：风把云团整体推走，涡心处云量加成
     * @param stormCore 该像素处的涡旋核心权重（0–1，来自 [GasGiantWeather.sample]）
     * @return 累积不透明度与逐团明暗
     */
    fun blobField(
        rayEast: Double,
        rayNorth: Double,
        rayUp: Double,
        eyeAltitudeM: Double,
        timeSeconds: Double = 0.0,
        stormCore: Double = 0.0,
    ): BlobField {
        // 分级：眼高相对参考眼高的 2 的幂。眼高为 0（贴液面）时按参考眼高算 ⇒ k = 0。
        val altitude = max(eyeAltitudeM, BLOB_REFERENCE_ALTITUDE_M)
        val level = ln(altitude / BLOB_REFERENCE_ALTITUDE_M) / LN_2
        val levelIndex = floor(level).toInt()
        val blend = (level - levelIndex).coerceIn(0.0, 1.0)
        val cellNear = BLOB_CELL_NEAR_M * pow2(levelIndex)

        // 两级不写成局部函数：局部函数在热路径上会带捕获参数，读数也一样要落地到字段。
        val nearWeight = 1.0 - blend
        val farWeight = blend
        var accumulated = 0.0
        var shadeSum = 0.0
        var shadeWeight = 0.0

        if (nearWeight > 0.0) {
            blobOctave(rayEast, rayNorth, rayUp, eyeAltitudeM, cellNear, timeSeconds, blobOctaveScratch)
            val alpha = blobOctaveScratch.alpha * nearWeight
            if (alpha > 0.0) {
                // 前层在上：新的一层压在已累积的后面，避免两层简单相加把不透明度顶到 1
                accumulated = alpha + accumulated * (1.0 - alpha)
                shadeSum += blobOctaveScratch.shade * alpha
                shadeWeight += alpha
            }
        }
        if (farWeight > 0.0) {
            blobOctave(rayEast, rayNorth, rayUp, eyeAltitudeM, cellNear * 2.0, timeSeconds, blobOctaveScratch)
            val alpha = blobOctaveScratch.alpha * farWeight
            if (alpha > 0.0) {
                accumulated = alpha + accumulated * (1.0 - alpha)
                shadeSum += blobOctaveScratch.shade * alpha
                shadeWeight += alpha
            }
        }

        // 涡心云量加成：涡旋是上升气流，云比周围厚。作用在**不透明度**上而不是颜色上，
        // 这样涡心看起来是"云压下来了"，不是"云变色了"。
        if (stormCore > 0.0) accumulated *= 1.0 + BLOB_STORM_GAIN * stormCore

        val shade = if (shadeWeight <= 1e-9) 1.0 else shadeSum / shadeWeight
        blobFieldScratch.alpha = accumulated.coerceIn(0.0, 1.0)
        blobFieldScratch.shade = shade.coerceIn(SHADE_FLOOR, 1.0)
        return blobFieldScratch
    }

    /** 单级云团的累积（8 片格子）。返回该级的不透明度与明暗。 */
    private fun blobOctave(
        rayEast: Double,
        rayNorth: Double,
        rayUp: Double,
        eyeAltitudeM: Double,
        cellM: Double,
        timeSeconds: Double,
        out: BlobField,
    ): BlobField {
        var accumulated = 0.0
        var shadeSum = 0.0
        var shadeWeight = 0.0
        val baseCellZ = floor(eyeAltitudeM / cellM).toInt()
        // 平流：把风向位移换成"格坐标里的相位 + 整数格偏移"。
        // 图案向东移动 `v·t` 等价于采样坐标向西移动同样的距离；整数部分决定用哪一批哈希，
        // 小数部分让云团在格内连续滑行 —— 于是云【整体流走】且【新云从对侧进来】，
        // 而不是"整簇云平移离开视野"（那是把 8 片格子一起挪的常见错法）。
        val phaseEast = -weather.windEastMs * timeSeconds / cellM
        val phaseNorth = -weather.windNorthMs * timeSeconds / cellM
        val shiftEast = floor(phaseEast).toInt()
        val shiftNorth = floor(phaseNorth).toInt()
        val fracEast = phaseEast - shiftEast
        val fracNorth = phaseNorth - shiftNorth
        for (cellX in -1..0) {
            for (cellY in -1..0) {
                for (cellZOffset in -1..0) {
                    val cellZ = baseCellZ + cellZOffset
                    // 哈希索引取**绝对格**（含平流偏移），抖动才会随图案一起走。
                    val hashX = cellX + shiftEast
                    val hashY = cellY + shiftNorth
                    // 抖动：每片在自己的格子里偏 0.15–0.85 格，避免所有云心都落在格点上
                    val jitterEast = 0.15 + 0.70 * cellHash(hashX, hashY, cellZ, SALT_EAST)
                    val jitterNorth = 0.15 + 0.70 * cellHash(hashX, hashY, cellZ, SALT_NORTH)
                    val jitterUp = 0.15 + 0.70 * cellHash(hashX, hashY, cellZ, SALT_UP)
                    val centerEast = (cellX + fracEast + jitterEast) * cellM
                    val centerNorth = (cellY + fracNorth + jitterNorth) * cellM
                    // 格心用**绝对高程**再减眼高：云团不跟着玩家升降，而是玩家穿过它们
                    val centerUp = ((cellZ + jitterUp) * cellM) - eyeAltitudeM
                    val radius =
                        cellM *
                            (BLOB_RADIUS_MIN_SHARE +
                                (BLOB_RADIUS_MAX_SHARE - BLOB_RADIUS_MIN_SHARE) *
                                cellHash(hashX, hashY, cellZ, SALT_RADIUS))

                    // 射线与球心最近点的参数：t ≤ 0 表示整团在眼睛背后
                    val alongM = centerEast * rayEast + centerNorth * rayNorth + centerUp * rayUp
                    if (alongM <= 0.0) continue
                    val perpendicularSquared =
                        centerEast * centerEast + centerNorth * centerNorth + centerUp * centerUp -
                            alongM * alongM
                    val radiusSquared = radius * radius
                    if (perpendicularSquared >= radiusSquared) continue
                    // 不做"近团淡出"：眼被云团包住时**照样画**，靠逐团明暗（下面的 shade）
                    // 给出内部梯度。淡出会把贴地那一层云整片抹掉（实测覆盖面从 35% 掉到 9%），
                    // 变成"身边没有云"——那是 B9 反过来的失败形态。
                    val normalized = sqrt(max(perpendicularSquared, 0.0) / radiusSquared)
                    // (1 − q²)²：中心实、边缘归零，软边没有一圈硬轮廓
                    val core = 1.0 - normalized * normalized
                    val visibility = exp(-alongM / (cellM * BLOB_VISIBILITY_SHARE))
                    val opacity = cellHash(hashX, hashY, cellZ, SALT_OPACITY)
                    val alpha = core * core * (CLOUD_OPACITY * (0.7 + 0.6 * opacity)) * visibility
                    // 逐团明暗：团心最亮，往边缘按 1 − q² 压暗；团在眼上方时是背光面
                    val facing = if (centerUp >= 0.0) BLOB_UNDERSIDE_SHADE else 1.0
                    val shade = (SHADE_BASE + SHADE_RANGE * core) * facing
                    accumulated += alpha * (1.0 - accumulated)
                    shadeSum += shade * alpha
                    shadeWeight += alpha
                }
            }
        }
        val shade = if (shadeWeight <= 1e-9) 1.0 else shadeSum / shadeWeight
        out.alpha = accumulated.coerceIn(0.0, 1.0)
        out.shade = shade
        return out
    }

    /** 诊断读数：这颗天体按哪一套光谱海画（模拟器截不到空间层时靠日志取证）。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "光谱色=(%.2f,%.2f,%.2f) 云受光=(%.2f,%.2f,%.2f) 云墙=(%.2f,%.2f,%.2f) " +
                "涟漪=%.0f/%.0fm 云团格子=%.0f–%.0fm",
            spectralColor.r,
            spectralColor.g,
            spectralColor.b,
            cloudLit.r,
            cloudLit.g,
            cloudLit.b,
            cloudWall.r,
            cloudWall.g,
            cloudWall.b,
            RIPPLE_COARSEST_M,
            RIPPLE_FINEST_M,
            BLOB_CELL_NEAR_M,
            BLOB_CELL_NEAR_M * 2.0,
        ) + " " + weather.describe() + " 下降[" + descent.describe() + "]"

    /**
     * 一片云团格子的确定性抖动值（0–1）。
     *
     * 每个用途（东 / 北 / 高 / 半径 / 不透明度）用一个独立的整数偏移，
     * 而不是"一个哈希拆成五段"：拆位会让五个量互相相关（云心一密集，
     * 同一格里的云也一定更大更实），看起来像"一串串云葫芦"。
     *
     * @param salt 用途偏移（见 `SALT_*` 常量）
     */
    private fun cellHash(cellX: Int, cellY: Int, cellZ: Int, salt: Int): Double =
        cloudNoise.cellUnitHash(cellX + salt * SALT_STRIDE, cellY - salt * (SALT_STRIDE * 2), cellZ + salt * SALT_STRIDE * 3)

    companion object {

        /** 2 的整数次幂（云团分级的格子边长）。 */
        private fun pow2(exponent: Int): Double {
            var result = 1.0
            var remaining = exponent
            while (remaining > 0) {
                result *= 2.0
                remaining -= 1
            }
            while (remaining < 0) {
                result *= 0.5
                remaining += 1
            }
            return result
        }

        /** 自然对数 2（分级换算用；不开 `kotlin.math.log2` 的装箱开销）。 */
        private const val LN_2: Double = 0.6931471805599453

        /** 海面到云墙的雾特征距离（米）：**已随眼高变**，见 [GasGiantDescent.seaFogDistanceM]。 */
        const val SEA_FOG_DISTANCE_M: Double = GasGiantDescent.SEA_FOG_BASE_DISTANCE_M

        /**
         * 雾的最强混合比例（现值 0.72）。
         *
         * 0.94（2026-11-23 的值）会把远处液面连涟漪一起刷平；B9 实测 20 km 高空的
         * `p95−p50` 只有 2.1/255。逐档下调到 0.72 后，远端液面的可见度交给
         * [GasGiantDescent.seaFogDistanceM] 控制，混合上限只保证"最远处仍是云墙色"。
         */
        const val SEA_FOG_MAX: Double = 0.72

        /**
         * 厚云对海面的压暗比例（密度 1 时最大压暗 42%）。
         *
         * 物理上云挡住入射光 ⇒ 海面变暗，这是"影"而不是"换色"；
         * 取 0.42 是因为再深就与 [SEA_FOG_MAX] 叠成一片黑，看不出涟漪。
         */
        const val SEA_CLOUD_SHADE: Double = 0.42

        /**
         * 天空的天气采样距离（米）：射线走这么远再取密度。
         *
         * 200 m 在窗里张角约 3° ⇒ 同一块云横跨多个像素；取太近会退化成逐像素噪点，
         * 取太远则整片天空变成均匀明暗（看不出"云在动"）。
         */
        const val SKY_WEATHER_DISTANCE_M: Double = 200.0

        /** 天气密度对天空亮度的幅度：密度 ±1 ⇒ 亮度 ±0.22（与 [SKY_LEVEL_RANGE] 同量级）。 */
        const val SKY_WEATHER_RANGE: Double = 0.22

        /** 涡心对云量的加成上限（核心权重 1 时 +55% 不透明度）：上升气流处云更厚。 */
        const val BLOB_STORM_GAIN: Double = 0.55

        /** 最粗一档波高（米）：450 m 在 20 km 高空的窗里约 5 px，是远带唯一的波纹尺度。 */
        const val RIPPLE_COARSEST_M: Double = 450.0

        /** 每档比上一档细多少倍（450 → 45 → 4.5 → 0.45）。 */
        const val RIPPLE_OCTAVE_RATIO: Double = 0.1

        /** 档数：四档覆盖 5 m 到 20 km 的窗面跨度。 */
        const val RIPPLE_OCTAVE_COUNT: Int = 4

        /** 最细一档（米）：坡度差分的步长基准。 */
        const val RIPPLE_FINEST_M: Double = 0.45

        /** 相邻档之间的方向错角（弧度，37°）。 */
        const val RIPPLE_OCTAVE_TURN_RAD: Double = 0.6457718232379019

        /** T2 窗面中心一个像素的张角（弧度）：0.3 m 窗宽 / 144 px 在 0.5 m 处 ≈ 0.00417。 */
        const val RIPPLE_PIXEL_RAD: Double = 0.00417

        /** LOD 淡出起点（该档在此像素数以下完全关闭）：低于 1.5 px 就是闪烁源。 */
        const val RIPPLE_LOD_MIN_PX: Double = 1.5

        /** LOD 全量像素数：到 3 px 时该档完全在场。 */
        const val RIPPLE_LOD_FULL_PX: Double = 3.0

        /** 粗端淡出的起始像素数：一个波超过 150 px 就只是整片明暗，不再算"涟漪"。 */
        const val RIPPLE_LOD_COARSE_PX: Double = 150.0

        /** 粗端淡出的跨度（像素）：150 → 210 px 之间权重线性降到 0。 */
        const val RIPPLE_LOD_COARSE_SPAN_PX: Double = 60.0

        /** 海面深色 → 亮部的最大混合比（保留给调用方做可用性判断；着色改用波谷/波峰两档）。 */
        const val RIPPLE_MIX: Double = 0.34

        /** 基准倍频程的权重（单档内两对正弦的主副权重）。 */
        const val RIPPLE_OCTAVE_MAIN: Double = 0.68

        /** 单档内第二对正弦的权重。 */
        const val RIPPLE_OCTAVE_FINE: Double = 0.32

        /** 波谷相对光谱深色的比例：比深色再压 32%，让波谷真的暗下去。 */
        const val RIPPLE_TROUGH_SHARE: Double = 0.68

        /** 受光坡度差分步长（相对最细波长的比例）。 */
        const val RIPPLE_SLOPE_STEP: Double = 0.25

        /** 坡度量程：波高差除以它再夹到 ±1。 */
        const val RIPPLE_SLOPE_SCALE: Double = 1.2

        /** 受光系数基准（无坡度时）。 */
        const val SHEEN_BASE: Double = 0.88

        /** 受光系数随坡度起伏的幅度。 */
        const val SHEEN_RANGE: Double = 0.24

        /** 云团分级的参考眼高（米）：这一高度上格子边长 = [BLOB_CELL_NEAR_M]。 */
        const val BLOB_REFERENCE_ALTITUDE_M: Double = 6.0

        /** 参考眼高处的格子边长（米）：5 m 贴地时窗面跨度 3 m ⇒ 一格跨出窗面一半。 */
        const val BLOB_CELL_NEAR_M: Double = 18.0

        /** 云团半径相对格边长的下限。 */
        const val BLOB_RADIUS_MIN_SHARE: Double = 0.35

        /** 云团半径相对格边长的上限：与格边长同量级，相邻云团才会互相咬合。 */
        const val BLOB_RADIUS_MAX_SHARE: Double = 0.70

        /** 单团云的不透明度基准（再乘 0.7–1.3 的逐团抖动）。 */
        const val CLOUD_OPACITY: Double = 0.62

        /** 云团的距离衰减以"格边长 × 该倍数"为单位：分级后衰减距离跟着一起放大。 */
        const val BLOB_VISIBILITY_SHARE: Double = 6.2



        /** 逐团明暗：团心（q=0）的亮度基准。 */
        const val SHADE_BASE: Double = 0.66

        /** 逐团明暗：从团心到边缘的亮度差（越大轮廓越清楚）。 */
        const val SHADE_RANGE: Double = 0.60

        /** 云团在眼上方（看到背光面）时再乘的比例。 */
        const val BLOB_UNDERSIDE_SHADE: Double = 0.80

        /** 明暗下限：再低云团会黑成剪影。 */
        const val SHADE_FLOOR: Double = 0.45

        /** 云墙噪声的采样频率（单位球方向 × 该值）：约 3.5 个斑占满天球。 */
        const val SKY_NOISE_CELLS: Double = 3.5

        /** 云墙的亮度基准（乘噪声前的系数）。 */
        const val SKY_LEVEL_BASE: Double = 0.82

        /** 云墙随噪声起伏的幅度。 */
        const val SKY_LEVEL_RANGE: Double = 0.34

        /** 云团受光亮度基准。 */
        const val BLOB_LIT_BASE: Double = 0.92

        /** 云团受光亮度随噪声起伏的幅度。 */
        const val BLOB_LIT_RANGE: Double = 0.16

        /** 海面上叠加的云团透明度份额：海面要仍然看得见，所以不按天空的 100% 叠。 */
        const val SEA_BLOB_SHARE: Double = 0.85

        /** 海面云团的受光系数（比天空里的云略暗：它们挡住了向上的光）。 */
        const val SEA_BLOB_LIT_LEVEL: Double = 0.86

        /** 云团格的哈希域（与云墙噪声分开）。 */
        const val CLOUD_SEED_SALT: Long = 0x2F0B_9A31_5C7D_4E63L

        /** 抖动用途：东偏移。 */
        private const val SALT_EAST = 1

        /** 抖动用途：北偏移。 */
        private const val SALT_NORTH = 2

        /** 抖动用途：天顶偏移。 */
        private const val SALT_UP = 3

        /** 抖动用途：半径。 */
        private const val SALT_RADIUS = 4

        /** 抖动用途：不透明度。 */
        private const val SALT_OPACITY = 5

        /** 抖动用途之间的整数步长（与 GLSL 的 `PS_GAS_SALT_STRIDE` 同值）。 */
        const val SALT_STRIDE: Int = 131

        /**
         * 6 种深色光谱色（线性光）。顺序即种子取模后的编号。
         *
         * 数值取"深但显示得出来"：sRGB 编码后落在 45–110 级，在头盔里是明显的深色，
         * 不会糊成黑。系数 1.0 = 本表，不再乘任何天体的反照率 —— 色族只由种子决定。
         */
        private val SPECTRAL_HUES: List<LinearColor> =
            listOf(
                LinearColor(0.28, 0.045, 0.045), // 深红
                LinearColor(0.30, 0.14, 0.03), // 深琥珀
                LinearColor(0.05, 0.26, 0.09), // 深绿
                LinearColor(0.03, 0.22, 0.24), // 深青
                LinearColor(0.04, 0.09, 0.32), // 深蓝
                LinearColor(0.16, 0.05, 0.28), // 深紫
            )

        /** 云受光色 = 光谱色 × 该系数 + [CLOUD_LIFT]（同色相、更亮，仍是深色云）。 */
        const val CLOUD_LIT_GAIN: Double = 2.6

        /** 云受光色的抬升量：让最暗的深蓝也能看出"云比海亮"。 */
        const val CLOUD_LIFT: Double = 0.06

        /** 云暗部相对受光色的比例。 */
        const val CLOUD_SHADOW_SHARE: Double = 0.42

        /** 云墙相对受光色的比例（整体略暗：它是最远的散射层）。 */
        const val CLOUD_WALL_SHARE: Double = 0.70

        /** 海面涟漪亮部相对深色的比例。 */
        const val SEA_HIGHLIGHT_GAIN: Double = 1.75

        /**
         * 由天体种子构造一份配方。
         *
         * 尺度不读天体半径（见类注释的"尺度原则"）：尺寸只由眼高与命中距离决定，
         * 所以同一眼高下不同半径的天体角尺寸一致。
         *
         * @param seed 天体种子（`BodyScale.seed`）
         * @param descent 下降剖面；默认按气巨（见 [GasGiantDescent.forPlanet]）
         * @return 该天体的光谱海配方；同种子恒等
         */
        fun of(
            seed: Long,
            descent: GasGiantDescent = GasGiantDescent.forPlanet(PlanetSurfaceKind.GAS_GIANT),
        ): GasGiantSeaSkin {
            val index =
                (ValueNoise3(seed xor SPECTRAL_SEED_SALT).cellUnitHash(0, 0, 0) * SPECTRAL_HUES.size)
                    .toInt()
                    .coerceIn(0, SPECTRAL_HUES.size - 1)
            val spectral = SPECTRAL_HUES[index]
            val highlight = spectral * SEA_HIGHLIGHT_GAIN
            val cloudLit =
                LinearColor(
                    spectral.r * CLOUD_LIT_GAIN + CLOUD_LIFT,
                    spectral.g * CLOUD_LIT_GAIN + CLOUD_LIFT,
                    spectral.b * CLOUD_LIT_GAIN + CLOUD_LIFT,
                )
            return GasGiantSeaSkin(
                seed = seed,
                spectralColor = spectral,
                spectralHighlight = highlight,
                cloudLit = cloudLit,
                cloudShadow = cloudLit * CLOUD_SHADOW_SHARE,
                cloudWall = cloudLit * CLOUD_WALL_SHARE,
                descent = descent,
            )
        }

        /** 光谱色选择的哈希域（与云团格子分开）。 */
        private const val SPECTRAL_SEED_SALT: Long = 0x6A09_E667_F3BC_C908L
    }
}

/**
 * 眼位的**局部 ENU 基**（天体坐标系）。
 *
 * 云团格子、涟漪、云墙的采样都要在"当地水平 / 天顶"里做：
 * 天体坐标系（Y 是自转轴）在同一个纬度上是同一个朝向，但玩家会在球面任何位置降落，
 * 所以每个视点都要现造一套 ENU。
 *
 * 构造规则：天顶 = 眼 → 球心的反向；东 = `up × 天体 +Y`；北 = `up × 东`。
 * 在极区附近 `up` 与 +Y 几乎平行时退到 +X（否则叉积退化，整片云会变成 NaN）。
 *
 * @param east 东向单位向量（天体坐标系）
 * @param north 北向单位向量（天体坐标系）
 * @param up 天顶单位向量（天体坐标系，背离球心）
 */
class LocalEnu(
    val east: DoubleVec3,
    val north: DoubleVec3,
    val up: DoubleVec3,
) {
    companion object {

        /** `up` 与天体 +Y 的夹角余弦超过它就用 +X 兜底（≈ 8.1°）。 */
        private const val POLE_PARALLEL_COS = 0.99

        /**
         * 由"当地天顶方向"构造 ENU。
         *
         * @param upX 天顶单位向量 X（天体坐标系）
         * @param upY 同上，Y
         * @param upZ 同上，Z
         * @return 正交归一基（east × north = up）
         */
        fun of(upX: Double, upY: Double, upZ: Double): LocalEnu {
            val length = sqrt(upX * upX + upY * upY + upZ * upZ)
            val ux = if (length > 1e-12) upX / length else 0.0
            val uy = if (length > 1e-12) upY / length else 1.0
            val uz = if (length > 1e-12) upZ / length else 0.0
            // 参考轴：天体 +Y 一般可用；极区附近换成 +X
            val axisX = if (abs(uy) > POLE_PARALLEL_COS) 1.0 else 0.0
            val axisY = if (abs(uy) > POLE_PARALLEL_COS) 0.0 else 1.0
            // east = normalize(up × axis)
            var eastX = uy * 0.0 - uz * axisY
            var eastY = uz * axisX - ux * 0.0
            var eastZ = ux * axisY - uy * axisX
            val eastLength = sqrt(eastX * eastX + eastY * eastY + eastZ * eastZ)
            if (eastLength > 1e-12) {
                eastX /= eastLength
                eastY /= eastLength
                eastZ /= eastLength
            } else {
                // 理论上到不了这里（up 是单位向量、axis 与它不同向），留个可解释的兜底
                eastX = 1.0
                eastY = 0.0
                eastZ = 0.0
            }
            // north = up × east
            val northX = uy * eastZ - uz * eastY
            val northY = uz * eastX - ux * eastZ
            val northZ = ux * eastY - uy * eastX
            return LocalEnu(
                east = DoubleVec3(eastX, eastY, eastZ),
                north = DoubleVec3(northX, northY, northZ),
                up = DoubleVec3(ux, uy, uz),
            )
        }
    }
}









