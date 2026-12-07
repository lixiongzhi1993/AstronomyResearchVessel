package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.smoothstep
import com.spacetraveler.planet.BodyScale
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 体积云走哪一版（`gpu-dual-path.mdc` 两版）。
 *
 * 模拟器版 = 逐顶点把**不透明度 + 自阴影亮度**烘进穹顶顶点色（透明混合，`CloudDomeMesh`
 * + `CloudDomeShading`），真机版 = 同一份云场里**逐像素**沿视线步进的 raymarch
 * （`GpuCloudMarch`）。两版读同一个云场、同一套步进器，只是采样密度不同。
 * 组合根只读 [CloudLayer.ACTIVE_PATH]，着色器资源未绑定时 [resolvedPath] 退回模拟器版。
 */
enum class CloudPath {

    /** 当前模拟器默认：顶点色穹顶（网格 + 无光照材质），不加载自定义着色器。 */
    EMULATOR,

    /** 真机：沿视线对密度场积分。资源未绑定时退回 [EMULATOR]。 */
    DEVICE_GPU,
}

/**
 * 体积云的组合根开关，外加两版共享的云密度与颜色。
 *
 * ## 为什么云密度要在领域层算
 *
 * 模拟器版要把**不透明度与亮度**烘进**穹顶顶点色**（一次），真机版片元着色器要**逐像素**
 * 步进同一份密度场，地表与轨道上则由 `planetSurface.glsl` / CPU 光栅步进同一份场。
 * 三条路径必须读同一套噪声核与同一套「云带高度 / 剖面 / 消光」，
 * 否则切路径时云的形状与浓淡会跳。所以噪声与包络留在 `CloudField`，本对象只管
 * **路径选择**与**云色**，JVM 可测，不 import `com.pico.spatial.*`。
 */
object CloudLayer {

    /** 现在用哪一版。保持 [CloudPath.EMULATOR]：真机着色器资源还没有，切过去也会被退回。 */
    val ACTIVE_PATH: CloudPath = CloudPath.EMULATOR

    /**
     * 实际采用的路径。
     *
     * @param requested 组合根想要的路径
     * @param shaderBound 真机着色器资源是否已经绑上
     */
    fun resolvedPath(requested: CloudPath, shaderBound: Boolean): CloudPath {
        if (requested == CloudPath.DEVICE_GPU && shaderBound) return CloudPath.DEVICE_GPU
        return CloudPath.EMULATOR
    }

    /**
     * 云穹顶的基色（线性光）：白昼是被太阳照亮的暖白，夜里退回纯黑。
     *
     * 用 [AtmosphereSky.dayFactor] 而不是简单的 `0.5 + 0.5·sunUp`：天空穹顶的昼夜
     * 就由它驱动，云要与天空**同一时刻**亮起来 / 暗下去，否则傍晚会出现"天已黑、云还亮"。
     *
     * 云穹顶是**透明混合**（`createCloudDomeEntity`），基色与顶点 RGB（相对亮度）相乘后
     * 参与 `天空·(1−α) + 云色·α`。夜里基色为黑 ⇒ 云层只剩遮挡效果（把星空压暗成一片黑），
     * 这与白天"云比天空亮"是同一套物理：云自身不发光，没光可反就没有亮度。
     *
     * @param hasAtmosphere 该天体有没有大气；`false` 时恒为黑（真空中没有云）
     * @param sunUp [AtmosphereSky.sunUp] 的结果
     * @return 云基色（线性光，0–1）
     */
    fun cloudBaseColor(hasAtmosphere: Boolean, sunUp: Double): LinearRgb {
        val day = AtmosphereSky.dayFactor(hasAtmosphere, sunUp).toFloat()
        return LinearRgb(CLOUD_DAY_R, CLOUD_DAY_G, CLOUD_DAY_B) * day
    }

    /**
     * 视线方向上的云包络覆盖度（0–1）：**仰角包络 × 顶点足迹内的面积平均**。
     *
     * ## 谁还在用
     *
     * 贴地云穹顶自 2026-11-22 起改走 [CloudDomeShading] 的体积步进（同时给出不透明度与
     * 自阴影亮度），**不再**用本函数；留着它是因为「按顶点足迹做面积平均」这条契约仍被
     * `CloudFieldParityTest` 当对拍基准（穹顶的带宽限制就是照它定的）。
     * T1 球面代理直接调 `CloudField.Sampler.proxyDensity`，与本函数同一套面积平均。
     *
     * ## ENU 换基为什么必须传
     *
     * `CloudField` 的方向是**天体坐标系**（从天心往外），而穹顶顶点在**当地 ENU** 里
     * （x 东、y 北、z 上）。不换基就直接喂给云场，穹顶上的云会是天体坐标系里另一片云 ——
     * 贴地那一刻天上的云系与着陆前窗外看到的那片对不上（"穿进大气云换了形状"）。
     *
     * @param sampler 已建好的云场采样器（种子必须与 T2 用的是同一个天体种子）
     * @param elevationRad 仰角（弧度，地平线以上为正）
     * @param azimuthRad 方位角（弧度，0 = 北、+π/2 = 东）
     * @param coverage 云量（`PlanetAppearance`）：与 T2 着色器同一个值，否则云多寡会跳
     * @param enu 落点的当地 ENU 基（三轴为天体坐标系单位向量）；`null` 时把 ENU 当体坐标
     *   （只有单测会这么用，省一个夹具）
     * @return `[0, 1]`；地平线以下（`elevationRad ≤ 0`）恒为 0
     */
    fun coverage2D(
        sampler: CloudField.Sampler,
        elevationRad: Double,
        azimuthRad: Double,
        coverage: Double = DEFAULT_COVERAGE,
        enu: SurfaceFrame? = null,
    ): Float {
        if (elevationRad <= 0.0 || coverage <= 0.0) return 0f
        val envelope = smoothstep(CLOUD_ELEVATION_LOW_RAD, CLOUD_ELEVATION_HIGH_RAD, elevationRad)
        // enu == null 时把 ENU 当体坐标（只有单测会这么用）；否则走 `SurfaceFrame.directionOf`
        // 这唯一一条换基实现，避免两处各写一遍余弦正弦的顺序
        val cosElevation = cos(elevationRad)
        val direction =
            enu?.directionOf(elevationRad, azimuthRad)
                ?: DoubleVec3(
                    cosElevation * sin(azimuthRad),
                    cosElevation * cos(azimuthRad),
                    sin(elevationRad),
                )
        val density =
            sampler.proxyDensity(
                direction.x,
                direction.y,
                direction.z,
                DOME_VERTEX_FOOTPRINT_RAD,
                coverage,
            )
        return (envelope * density).coerceIn(0.0, 1.0).toFloat()
    }

    /** 没有传云量时的默认值：与旧实现固定阈值 0.55 的观感同档（约 45% 云）。 */
    const val DEFAULT_COVERAGE = 0.5

    /** 白昼云的暖白（线性光）。夜里由 [cloudBaseColor] 的 `day` 因子整体压到 0。 */
    internal const val CLOUD_DAY_R = 0.92f
    internal const val CLOUD_DAY_G = 0.92f
    internal const val CLOUD_DAY_B = 0.88f

    /**
     * 云带下沿仰角（弧度）：地平线到 8° 之间留白，让"地平线亮带"不被云压住。
     *
     * **2026-11-28 起这只管「近 / 中云带」**（[CloudDomeShading.ElevationBand.NEAR_BAND]，
     * 云团粒子的候选方向与 [coverage2D] 的代理）。远云带改由
     * [CloudDomeShading.ElevationBand.FAR_BAND]（1.2°→3.0° + alpha 封顶）承担，
     * 两个常量**不再**是穹顶的下沿。
     *
     * 2026-11-22 实测过把它降到 2°、上沿 12°：**整片天空变成一面白墙**（A/B 截图差 49.8%，
     * 天空带亮度从 83 抬到 175、方差 3–10 ⇒ 没有云斑，只有均匀覆盖）。原因是贴地平视时
     * 视线在云带里走 30–300 km，5 步积分必然吃满不透明度；而这条路径上本来也没有
     * 大气雾把它拉回天空色（`compositeVolumeInto` 的 haze 传的是 0）。
     * 所以低仰角要重开，得**同时**补封顶（`CloudDomeShading.farBandOpacityCap`），
     * 不是只改包络 —— 这就是 P1 的做法。
     */
    internal val CLOUD_ELEVATION_LOW_RAD: Double = Math.toRadians(8.0)

    /** 云带上沿仰角（弧度）：22° 起满密度。 */
    internal val CLOUD_ELEVATION_HIGH_RAD: Double = Math.toRadians(22.0)

    /**
     * 云穹顶顶点色路径的**角足迹**（弧度）= 较粗的那一维（经线 128 段 ⇒ 2.8°）。
     *
     * 面积平均要按**较大**的间距来取，否则沿纬线方向仍会有锯齿：平均半径小于真实间距
     * 等于只平滑了一半。数字必须与 `CloudDomeMesh.CLOUD_DOME_PARALLEL_SEGMENTS` 同步
     * （128 段 = 360°/128 = 2.8125°）。
     */
    val DOME_VERTEX_FOOTPRINT_RAD: Double = Math.toRadians(360.0 / 128.0)
}

/**
 * 体积云的**视线积分器**（真机版算法契约，JVM 可测）。
 *
 * ## 它是什么
 *
 * 沿一条视线在 `CloudField` 的云带（[CloudField.VOLUME_BASE_ALTITUDE_M] –
 * [CloudField.VOLUME_TOP_ALTITUDE_M]）里步进，每一步取
 * [CloudField.Sampler.volumeDensity]，按 Beer–Lambert 累积透过率与颜色；
 * 每一步再朝太阳方向走几步，得到云体的自阴影（云顶亮、云底灰）。
 *
 * ## 为什么不用 3D 贴图
 *
 * 平台没有 `sampler3D`，也没有深度缓冲（KB 06 §4.0.2）。所以密度只能**程序化**求值 ——
 * 这不是降级：`CloudField` 的频率结构本来就是按"这一格在屏上几像素"淡入的，
 * 它比固定分辨率的 3D 贴图更适合从 24 000 km 一路贴到 5 m。
 *
 * ## 台阶数与路径
 *
 * | 路径 | 步数 | 光照步数 | 用在哪 |
 * | --- | --- | --- | --- |
 * | [STEPS_FULL] | 16 | 3 | 真机 GPU 版（`planetSurface.glsl`，`PS_CLOUD_MARCH_STEPS`） |
 * | [STEPS_LITE] | 8 | 2 | 模拟器版（`planetSurfaceLite.glsl`，同名的 8 / 2） |
 * | [STEPS_CPU] | 5 | 1 | CPU 光栅（128 px 窗面贴图，主线程分片跑） |
 *
 * 三个数必须与两份 GLSL 的常量逐个一致（`CloudFieldParityTest` 锁）。
 * 步数不同的两版**浓淡必须对得上**：`CloudFieldVolumeTest` 断言 5 / 8 / 16 步的
 * 不透明度差 < 0.12。
 */
object GpuCloudMarch {

    /** 覆盖度上限。云可以整朵不透明，所以封顶 1.0。 */
    const val MAX_OPACITY: Float = 1.0f

    /** 真机 GPU 版的步进段数。 */
    const val STEPS_FULL: Int = 16

    /** 模拟器 GPU 版（lite 着色器）的步进段数。 */
    const val STEPS_LITE: Int = 8

    /** CPU 光栅的步进段数。 */
    const val STEPS_CPU: Int = 5

    /** 真机版的自阴影步数。 */
    const val LIGHT_STEPS_FULL: Int = 3

    /** 模拟器版的自阴影步数。 */
    const val LIGHT_STEPS_LITE: Int = 2

    /**
     * CPU 光栅的自阴影步数：**0（不算自阴影）**。
     *
     * 依据（2026-11-21 实测）：`SurfaceViewPreviewTest.单帧光栅化成本在可接受量级`
     * 在 144x108 上，1 步自阴影会让 CPU 光栅成本升到标量核的 12.2 倍（上限 12），
     * 0 步回落到 9.4 倍。
     *
     * 为什么可以不要：CPU 光栅只在「窗面足迹小于 GPU 门槛」时接管
     * （模拟器 < 1 m/texel、真机 < 64 m/texel），即玩家贴着地表时；
     * 这一档云在几十公里外、只占几条扫描线，云底变暗的观感差异看不见，
     * 而 GPU 档（Lite 2 步 / 全量 3 步）仍然有完整的自阴影。
     */
    const val LIGHT_STEPS_CPU: Int = 0

    /** 单步的最大不透明度：防止一步把一朵厚云吃成实心（与 GLSL 同值）。 */
    const val MAX_STEP_ALPHA: Double = 0.35

    /** 透过率低于它就提前结束（剩下的贡献 < 1%，画不出差别）。 */
    const val MIN_TRANSMITTANCE: Double = 0.01

    /** 背光侧 / 顶光的亮度范围：云底 0.45、云顶 1.0（与球壳版的 `SHELL_BASE_BRIGHT` 同向）。 */
    const val CLOUD_BASE_BRIGHTNESS: Double = 0.45

    /** 按路径给步数。 */
    fun resolvedSteps(path: CloudPath): Int =
        when (path) {
            CloudPath.DEVICE_GPU -> STEPS_FULL
            CloudPath.EMULATOR -> STEPS_LITE
        }

    /** 按路径给自阴影步数。 */
    fun resolvedLightSteps(path: CloudPath): Int =
        when (path) {
            CloudPath.DEVICE_GPU -> LIGHT_STEPS_FULL
            CloudPath.EMULATOR -> LIGHT_STEPS_LITE
        }

    /**
     * 逐纹素复用的中间容器。
     *
     * 为什么必须有它：`compositeVolumeInto` 在 128 px 窗面贴图上是**每个纹素调一次**
     * （每帧上万次）。里面只要新建一个 `DoubleArray` 或返回一个 `Pair`，
     * 就是每帧上万次短命分配 —— `SurfaceViewAllocationTest` 的预算会直接红，
     * 真机上表现为 GC 抖动。所以云色与云带区间都写在调用方持有的这份容器里。
     */
    class Scratch {

        /** 受光后的云色（线性光，三通道）。`litCloudColor` 的写入目标。 */
        val litColor: DoubleArray = DoubleArray(3)

        /** 云样本的受光系数（rgb，可乘到 [litColor] 上）。`CloudField.cloudLight` 的写入目标。 */
        val light: DoubleArray = DoubleArray(3)

        /** 视线进入云带的距离（米）：由 `slabSpan` 写，只在本类内部读。 */
        var enterM: Double = 0.0

        /** 视线离开云带的距离（米）：同上。 */
        var exitM: Double = 0.0
    }

    /**
     * 沿视线积分体积云，并把结果**合成到给定底色上**写入 [out]。
     *
     * 调用方拿到的是"已经画上云之后的地表色"，返回值是不透明度（给调试档与单测用）。
     *
     * 坐标系：全部在**天体固定系**，`camBody` 是眼睛相对天心的位置（米），
     * `rayBody` 是单位视线方向。云带、剖面、噪声都只认天体固定系，
     * 所以换带 / 换窗 / 换路径时云不会跟着飞船转。
     *
     * @param sampler 该天体的云场采样器（种子必须与顶点色路径同一个）
     * @param baseRed/Green/Blue 地表（或水面）已受光后的颜色（线性光，0–1）
     * @param surfaceDirX/Y/Z 地表命中点的单位方向（天体坐标系）：只用来算云影
     * @param camBodyX/Y/Z 眼睛在天体坐标系下的位置（米）
     * @param rayBodyX/Y/Z 视线（天体坐标系，单位）
     * @param radiusM 天体平均半径（米）
     * @param footprintM 一个像素覆盖的地表米数（米）
     * @param coverage 云量（0 = 无云）
     * @param sunDirX/Y/Z 指向主星的方向（天体坐标系，单位）
     * @param hazeRed/Green/Blue 大气散射色（线性光）
     * @param steps 步进段数（[resolvedSteps] 或 [STEPS_CPU]）
     * @param lightSteps 自阴影段数（[resolvedLightSteps] 或 [LIGHT_STEPS_CPU]）
     * @param scratch 逐纹素复用的中间容器（**必传**：本函数在热循环里每个纹素调一次）
     * @param out 写入目标（最终颜色，含云影与云）
     * @return 云的不透明度（0–1）；`0` = 这条视线上没有云
     */
    @Suppress("LongParameterList")
    fun compositeVolumeInto(
        sampler: CloudField.Sampler,
        baseRed: Float,
        baseGreen: Float,
        baseBlue: Float,
        surfaceDirX: Double,
        surfaceDirY: Double,
        surfaceDirZ: Double,
        camBodyX: Double,
        camBodyY: Double,
        camBodyZ: Double,
        rayBodyX: Double,
        rayBodyY: Double,
        rayBodyZ: Double,
        radiusM: Double,
        footprintM: Double,
        coverage: Double,
        sunDirX: Double,
        sunDirY: Double,
        sunDirZ: Double,
        hazeRed: Double,
        hazeGreen: Double,
        hazeBlue: Double,
        steps: Int,
        lightSteps: Int,
        scratch: Scratch,
        out: MutableLinearRgb,
    ): Double {
        if (coverage <= 0.001 || radiusM <= 0.0 || steps <= 0) {
            out.set(baseRed, baseGreen, baseBlue)
            return 0.0
        }

        // 云影：从地表点沿**太阳方向**求云带透过率（与 GLSL `psCloudSunTransmittance` 同一式）。
        // 2026-11-28 之前这里是"地表正上方最低那层的覆盖"，即垂直投影 ——
        // 影子永远在云正下方、与云形逐像素同形（见 `docs/plans/2026-11-28-cloud-shadow-option-analysis.md`）。
        // CPU 光栅档只走 `SHADOW_STEPS_CPU` 步（预算紧），影子比 GPU 档略淡，属降级档接受的差异；
        // **偏移方向**两档一致，切路径时影子不会跳到云的另一侧。
        val sunT =
            sampler.sunTransmittance(
                surfaceDirX,
                surfaceDirY,
                surfaceDirZ,
                sunDirX,
                sunDirY,
                sunDirZ,
                radiusM,
                footprintM,
                coverage,
                CloudField.SHADOW_STEPS_CPU,
            )
        val shadow = 1.0 - CloudField.SHADOW_STRENGTH * (1.0 - sunT)
        val baseShadowedR = baseRed * shadow
        val baseShadowedG = baseGreen * shadow
        val baseShadowedB = baseBlue * shadow

        // 昼夜因子：与云穹顶（`CloudLayer.cloudBaseColor` → `AtmosphereSky.dayFactor`）
        // 同一条响应曲线，否则夜里天空已经全黑、云还挂着白。
        // 太阳高度取**地表命中点**的当地仰角（`surfaceDir` 就是那一点的当地天顶）。
        val sunElevation = surfaceDirX * sunDirX + surfaceDirY * sunDirY + surfaceDirZ * sunDirZ
        val day = AtmosphereSky.dayFactor(hasAtmosphere = true, sunUp = sunElevation)
        if (day <= 0.0) {
            // 夜面：没有光可散，云只剩遮挡（压暗底色），不发光。
            out.set(baseShadowedR.toFloat(), baseShadowedG.toFloat(), baseShadowedB.toFloat())
            return 0.0
        }

        if (!slabSpan(camBodyX, camBodyY, camBodyZ, rayBodyX, rayBodyY, rayBodyZ, radiusM, sampler.deck, scratch)) {
            out.set(baseShadowedR.toFloat(), baseShadowedG.toFloat(), baseShadowedB.toFloat())
            return 0.0
        }
        val enterM = scratch.enterM
        val exitM = scratch.exitM
        val spanM = minOf(exitM - enterM, CloudField.MARCH_MAX_LENGTH_M)
        if (spanM <= 0.0) {
            out.set(baseShadowedR.toFloat(), baseShadowedG.toFloat(), baseShadowedB.toFloat())
            return 0.0
        }
        val stepM = spanM / steps

        CloudField.litCloudColor(hazeRed, hazeGreen, hazeBlue, scratch.litColor)
        val litColor = scratch.litColor

        var transmittance = 1.0
        var accumulatedR = 0.0
        var accumulatedG = 0.0
        var accumulatedB = 0.0

        for (step in 0 until steps) {
            // 取步中点：两端各让半步，云的进入 / 离开不会被系统性提前或推后。
            val distanceM = enterM + (step + 0.5) * stepM
            val pointX = camBodyX + rayBodyX * distanceM
            val pointY = camBodyY + rayBodyY * distanceM
            val pointZ = camBodyZ + rayBodyZ * distanceM
            val pointRadiusM = sqrt(pointX * pointX + pointY * pointY + pointZ * pointZ)
            if (pointRadiusM <= 0.0) continue
            val altitudeM = pointRadiusM - radiusM
            val density =
                sampler.volumeDensity(
                    pointX / pointRadiusM,
                    pointY / pointRadiusM,
                    pointZ / pointRadiusM,
                    altitudeM,
                    radiusM,
                    footprintM,
                    coverage,
                )
            if (density <= 0.0) continue

            val sigmaPerM = density * CloudField.EXTINCTION_PER_M
            val rawStepAlpha = 1.0 - exp(-sigmaPerM * stepM)
            val stepAlpha = rawStepAlpha.coerceAtMost(MAX_STEP_ALPHA)
            if (stepAlpha <= 0.0) continue

            // 自阴影：朝太阳走几步，看这一段云有多厚。
            val sunTransmittance =
                sunTransmittance(
                    sampler = sampler,
                    pointX = pointX,
                    pointY = pointY,
                    pointZ = pointZ,
                    pointRadiusM = pointRadiusM,
                    radiusM = radiusM,
                    footprintM = footprintM,
                    coverage = coverage,
                    sunDirX = sunDirX,
                    sunDirY = sunDirY,
                    sunDirZ = sunDirZ,
                    lightSteps = lightSteps,
                )
            // 朝向：正对太阳那一侧更亮；背光侧落到云底灰。
            val sunDot = (pointX * sunDirX + pointY * sunDirY + pointZ * sunDirZ) / pointRadiusM
            // 受光模型（W2）：多散射 + 高度环境光 + 归一化相位。
            // 旧式 `(0.30 + 0.70·T) · mix(0.45, 1.0, facing)` 只有一个透射项，
            // 厚云顶压到 0.30 的灰，是"云整体偏暗"的另一半原因（BUG-0167 §18.5）。
            val altitudeShare = sampler.deck.altitudeShareAt(altitudeM)
            CloudField.cloudLight(sunTransmittance, altitudeShare, sunDot, scratch.light)
            val lightR = scratch.light[0] * day
            val lightG = scratch.light[1] * day
            val lightB = scratch.light[2] * day

            val weight = transmittance * stepAlpha
            accumulatedR += weight * litColor[0] * lightR
            accumulatedG += weight * litColor[1] * lightG
            accumulatedB += weight * litColor[2] * lightB
            transmittance *= 1.0 - stepAlpha
            if (transmittance < MIN_TRANSMITTANCE) break
        }

        val alpha = (1.0 - transmittance).coerceIn(0.0, MAX_OPACITY.toDouble())
        out.set(
            (baseShadowedR * transmittance + accumulatedR).toFloat(),
            (baseShadowedG * transmittance + accumulatedG).toFloat(),
            (baseShadowedB * transmittance + accumulatedB).toFloat(),
        )
        return alpha
    }

    /**
     * 求视线在云带里的区间，写进 [scratch] 的 `enterM` / `exitM`。
     *
     * 三种位置要分开处理（否则贴地看天、或从云带内部往上看都会算错）：
     *
     * | 眼睛位置 | 进入 | 离开 |
     * | --- | --- | --- |
     * | 云带上方（太空 / 高空） | 顶壳近交点 | 底壳近交点 |
     * | 云带内部 | 0 | 底壳远交点（向下）或顶壳远交点（向上） |
     * | 云带下方（贴地） | 底壳远交点 | 顶壳远交点 |
     *
     * 这就是"云壳求交只取近根"（`CloudField.Sampler.shellHit`）不能直接用的原因：
     * 它在眼睛位于壳内时返回 −1，贴地时云会被整层丢掉。
     *
     * 另外**必须被行星本体截断**：贴地向下看时底壳的远交点在地球另一侧（≈2R 之外），
     * 不截断就会把对跖点上空的云算到脚下。所以返回值统一夹到地面交点之前。
     *
     * @return 这条视线是否穿过云带；区间写在 [scratch] 里（不返回对象：这是逐纹素调用的）
     */
    @Suppress("LongParameterList")
    private fun slabSpan(
        camX: Double,
        camY: Double,
        camZ: Double,
        rayX: Double,
        rayY: Double,
        rayZ: Double,
        radiusM: Double,
        deck: CloudDeck,
        scratch: Scratch,
    ): Boolean {
        val topRadiusM = radiusM + deck.topAltitudeM
        val bottomRadiusM = radiusM + deck.baseAltitudeM
        val camRadiusM = sqrt(camX * camX + camY * camY + camZ * camZ)
        if (camRadiusM <= 0.0) return false
        val b = camX * rayX + camY * rayY + camZ * rayZ
        val cameraSquared = camRadiusM * camRadiusM

        val discTop = b * b - (cameraSquared - topRadiusM * topRadiusM)
        if (discTop <= 0.0) return false
        val root = sqrt(discTop)
        val nearTop = -b - root
        val farTop = -b + root

        val discBottom = b * b - (cameraSquared - bottomRadiusM * bottomRadiusM)
        val nearBottom = if (discBottom > 0.0) -b - sqrt(discBottom) else Double.NaN
        val farBottom = if (discBottom > 0.0) -b + sqrt(discBottom) else Double.NaN

        // 地面遮挡：视线一撞到行星本体，后面的云就不该参与积分。
        // 为什么必须有这一步：贴地**向下**看时，云带底壳的"远交点"在地球另一侧
        // （≈2R 之外），不截断就会把对跖点上空的云算到脚下。
        val groundDisc = b * b - (cameraSquared - radiusM * radiusM)
        val groundHitM =
            when {
                // 严格低于地表才算"从地下看"：眼睛恰在地表（锚点系里 eyeRadius == radiusM）
                // 必须走下面的求交分支。旧写法用 `<=` 把整片天空判成地下
                // （BUG-0167 §17：盆地/平地锚点下云穹顶全透明、云团 0 顶点）。
                camRadiusM < radiusM -> 0.0
                // 视线不碰行星，或**碰点在身后**（朝上看）：都不构成遮挡。
                groundDisc <= 0.0 -> Double.POSITIVE_INFINITY
                else -> {
                    val nearGround = -b - sqrt(groundDisc)
                    if (nearGround > 0.0) nearGround else Double.POSITIVE_INFINITY
                }
            }

        val enterM: Double
        val exitM: Double
        when {
            camRadiusM < bottomRadiusM -> {
                // 眼在云带下方：只有向上的视线能进云（向下的视线远交点 <= 0）。
                if (nearBottom.isNaN()) return false
                enterM = farBottom
                exitM = farTop
            }
            camRadiusM < topRadiusM -> {
                // 眼在云带内部：从眼睛开始，向下走到底壳远交点、向上走到顶壳远交点。
                val bottomExit = if (nearBottom.isNaN()) 0.0 else farBottom
                enterM = 0.0
                exitM = max(bottomExit, farTop)
            }
            else -> {
                // 眼在云带上方：近交点进、近交点出。掠射（不碰底壳）没有云。
                if (nearBottom.isNaN()) return false
                enterM = nearTop
                exitM = nearBottom
            }
        }
        if (!enterM.isFinite() || !exitM.isFinite()) return false
        if (enterM < 0.0 || exitM <= enterM) return false
        // 撞到地面就停：这一条是"脚下的云"那一类 bug 的唯一防线。
        val clippedExitM = minOf(exitM, groundHitM)
        if (clippedExitM <= enterM) return false
        scratch.enterM = enterM
        scratch.exitM = clippedExitM
        return true
    }

    /**
     * 采样点朝太阳方向的透过率（0–1）：1 = 这一段云没有被自己挡住。
     *
     * 路径上只走 [CloudField.LIGHT_STEP_M] 的固定步长，走完云带就停 ——
     * 距离越长越暗的物理项由 [exp] 自然给出，不需要额外的归一化。
     */
    @Suppress("LongParameterList")
    private fun sunTransmittance(
        sampler: CloudField.Sampler,
        pointX: Double,
        pointY: Double,
        pointZ: Double,
        pointRadiusM: Double,
        radiusM: Double,
        footprintM: Double,
        coverage: Double,
        sunDirX: Double,
        sunDirY: Double,
        sunDirZ: Double,
        lightSteps: Int,
    ): Double {
        if (lightSteps <= 0) return 1.0
        var opticalDepth = 0.0
        for (step in 0 until lightSteps) {
            val distanceM = (step + 0.5) * CloudField.LIGHT_STEP_M
            val sampleX = pointX + sunDirX * distanceM
            val sampleY = pointY + sunDirY * distanceM
            val sampleZ = pointZ + sunDirZ * distanceM
            val sampleRadiusM = sqrt(sampleX * sampleX + sampleY * sampleY + sampleZ * sampleZ)
            if (sampleRadiusM <= 0.0) continue
            val altitudeM = sampleRadiusM - radiusM
            val density =
                sampler.volumeDensity(
                    sampleX / sampleRadiusM,
                    sampleY / sampleRadiusM,
                    sampleZ / sampleRadiusM,
                    altitudeM,
                    radiusM,
                    footprintM,
                    coverage,
                )
            if (density <= 0.0) continue
            opticalDepth += density * CloudField.EXTINCTION_PER_M * CloudField.LIGHT_STEP_M
        }
        return exp(-opticalDepth)
    }
}

/**
 * 真机着色器还没从 Spatial Editor 导出。
 *
 * [isBound] 为 false 时组合根不切到 [CloudPath.DEVICE_GPU]。绑上之后这里改成加载那份
 * 资源，替换的是同一次云层绘制，不是再叠一层模拟器版。
 */
object GpuCloudShader {

    /**
     * 资源包里的相对路径。`null` = 还没有云着色器。
     * 有了包再填，不要在这里猜一个文件名。
     */
    val bundlePath: String? = null

    /** 着色器资源是否可加载。 */
    val isBound: Boolean get() = !bundlePath.isNullOrBlank()
}
