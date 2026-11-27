package com.spacetraveler.surface

import com.spacetraveler.math.MutableLinearRgb
import kotlin.math.max
import kotlin.math.sin

/**
 * 地面天空**云穹顶顶点色**的着色规则（阶段 1.3 模拟器版，BUG-0167 §11.4 的收尾）。
 *
 * ## 一笔顶点色里存两件事
 *
 * 旧实现只存**云密度**（灰度，写在 RGB），交给 `BlendingMode.ADD` 当"加多少白光"。
 * 加法只能变亮、不能变暗，所以云底永远无法比身后的天空暗 —— 云看上去是一层平涂白纱。
 * 本轮改成 `BlendingMode.TRANSPARENT`（与星环 / 星图光点同一条已验证通道），
 * 顶点色于是有两个独立通道可用：
 *
 * | 通道 | 存什么 | 谁读 |
 * | --- | --- | --- |
 * | **alpha** | 不透明度（光线被云挡住的比例） | 混合方程 `底色·(1−α) + 云色·α` |
 * | **RGB** | 云的**相对亮度**（云顶 1.0 → 云底 [SHADED_BRIGHTNESS_SHARE]） | 与材质基色（云白 × 昼夜因子）相乘 |
 *
 * 亮度走 RGB、透明度走 alpha，两个量不互相污染：云底可以**又实又暗**
 * （α 不变、RGB 变低），这正是加法通道做不到的那件事。
 *
 * ## 为什么亮度要用**体积步进**而不是一条经验公式
 *
 * 云的明暗物理上来自两件事：①这一段云离云顶有多深（自阴影，见
 * [GpuCloudMarch.compositeVolumeInto] 的 `sunTransmittance`）；②视线擦过云层的长度
 * （地平线方向的云更暗、也更不透明）。两者都要沿视线与朝光方向积分才拿得到，
 * 一条与仰角挂钩的经验曲线无法让"同一片云的另一部分"落在别的亮度上。
 * 所以这里直接复用 T2 用的同一套积分器 —— 与 §11.4 第 4 行要求的
 * "T2/T3 是同一套积分"对齐。
 *
 * ## 为什么光从**正上方**来（`sunDir = 当地天顶`）
 *
 * 穹顶顶点色是**烘一次**的（建网格时），它不能随太阳移动
 * （否则每改一次 `sun phase` 就要重建 12–33k 顶点的网格，正是 BUG-0169 那类问题的来源）。
 * 所以这里只烘**与太阳方位无关**的那一半：垂直方向的自阴影与厚度。
 * 与太阳方位有关的那一半（朝光面更亮、日落变暖）交给每帧可改的材质基色
 * （[CloudLayer.cloudBaseColor] 的昼夜因子）。
 *
 * 代价写清楚：太阳贴地平线时，真实云底会被**侧向**照亮而变亮，本实现仍按天顶光算，
 * 云底会偏暗一档。这是"顶点色只烘一次"换来的，属于模拟器版的已知偏差。
 *
 * ## 为什么可以逐顶点单独采样（不算抗锯齿）
 *
 * 传给积分的 `footprintM` 就是**一个顶点的地面足迹**（由仰角与云带中高换算），
 * `CloudField` 会把细于这个足迹的频带淡出 —— 与 [CloudField.Sampler.proxyDensity]
 * 的面积平均是同一个"带宽限制"思想（BUG-0156 根因 B），只是把限制放进了
 * `volumeDensity` 自己的频带权重里。
 */
object CloudDomeShading {

    /**
     * 穹顶顶点的步进段数。
     *
     * 取 5（与 CPU 光栅的 [GpuCloudMarch.STEPS_CPU] 同档）：不透明度的实测值是饱和的 ——
     * 5 步与 6 步在同一批方向上差 < 0.01（云带 11 km、消光 1/2000 m ⇒ 两三个步长就走满），
     * 而每加一步都要再乘 [LIGHT_STEPS] 次自阴影采样。建网格是**一次性**烘焙，
     * 但它在主线程上，模拟器 CPU 又比 JVM 慢 22–90 倍（KB C67），所以省这一步是划算的。
     */
    const val MARCH_STEPS: Int = 5

    /**
     * 自阴影步数：**6 步 ≈ 7.2 km**，不是 [GpuCloudMarch.LIGHT_STEPS_LITE] 的 2 步。
     *
     * 依据（2026-11-22 实测，探针在 12° 仰角、云量 0.95 下扫步数）：
     * 2 步只走了 2.4 km 的光路，而贴地仰望时云带顶在 13 km、可见云体在 6–9 km，
     * **云顶之上还有 5–7 km 的云没被算进光学厚度** ⇒ 归一化亮度 0.80，云底几乎和云顶一样亮
     * （平板）。4 步降到 0.65、6 步降到 0.59、8 步 0.57（已经走出云带，再加只降 0.01）。
     *
     * 为什么 T2 不需要这么多：从轨道 / 高空往下看，视线与太阳都在云**上方**，
     * 2 步覆盖的正是"云顶到眼睛之间"那一段；贴地时方向反过来，光路必须走到云顶。
     */
    const val LIGHT_STEPS: Int = 6

    /**
     * 云底相对云顶的亮度份额。
     *
     * 0.45 的来历：见 [SELF_SHADOW_GAMMA] 与 `normalized` 的实测区间
     * （9° 仰角 0.30、天顶 0.44、云的薄边接近 1.0）。映射到 [0.45, 1] 后：
     * 云底 0.45×0.92 ≈ 0.41 线性、云顶 0.92 —— 与真实层积云"底暗顶亮"的观感同档，
     * 同时云整体仍明显亮于 8°–22° 那一带天空（0.1–0.5 线性），云不会消失。
     */
    internal const val SHADED_BRIGHTNESS_SHARE: Double = 0.45

    /**
     * 自阴影的**多次散射补偿**指数：亮度 ∝ `normalized^γ`，γ = 3。
     *
     * 为什么需要它：积分器给的是**单次散射**的平均受光程度（0–1），而真实云底不是黑 ——
     * 多次散射会把光"绕"到底面，只是比云顶暗一档。单次散射把云底说得太亮
     * （实测厚云区的归一化亮度只落在 0.64–0.71，跨度 10%），直接拿来当初色时云看上去仍是平板。
     * γ=3 把 0.64→0.26、0.71→0.36，厚云区的相对跨度变成约 35%，薄云边缘（归一化 ≈1）仍是 1 ——
     * 屏幕上是"厚处灰、薄处亮"，与层积云底面的观感一致。
     *
     * 这是一个**观感系数**，不是物理定律：真要做多次散射补偿应当解辐射转移方程
     * （见 `docs/design/terrain-horizon-shadow.md` 的同类口径），本轮不做。
     */
    internal const val SELF_SHADOW_GAMMA: Double = 3.0

    /** 不透明度低于它就不写颜色（留出顶点色全零的晴空区，三角形插值才不会拖出灰边）。 */
    private const val MIN_OPACITY: Double = 0.004

    /** 足迹下限（米）：天顶附近斜距很短，不设下限会让频带权重吃到最高频、出斑点。 */
    private const val MIN_FOOTPRINT_M: Double = 150.0

    /** 足迹上限（米）：地平线附近斜距 50 km 以上，足迹再大就把云系本身抹平了。 */
    private const val MAX_FOOTPRINT_M: Double = 6_000.0

    /**
     * 晴空早退的密度门槛（[CloudField.Sampler.proxyDensity] 的返回值，0–1）。
     *
     * 取 0.005（≈"云量 0.5 的场里最稀薄的云边"）：只筛掉完全无云的方向。
     * 不要提高 —— 面积平均会把云边抹到 0.05–0.2，抬到那里等于把云的轮廓削一圈，
     * 穹顶上会看到按 2.8° 网格排的"毛边"。
     */
    private const val CLEAR_SKY_GATE: Double = 0.005

    /**
     * 可用的最小仰角正弦。
     *
     * 0.05 ≈ 2.9°：低于它时 [CloudLayer.CLOUD_ELEVATION_LOW_RAD]（8°）的包络已经是 0，
     * 且斜距趋无穷（`1/sin` 发散）。提前返回比让除法去碰 1e-9 更安全。
     */
    private const val MIN_SIN_ELEVATION: Double = 0.05

    /**
     * 逐顶点复用的中间容器（建穹顶网格时一个顶点调一次，几万次）。
     *
     * 存在的理由与 [GpuCloudMarch.Scratch] 相同：这条路径上哪怕每次分配一个
     * `DoubleArray`，33k 顶点就是 33k 次短命分配，主线程建网格时会被 GC 打断。
     */
    class Scratch {

        /** 积分器的内部容器（云带区间 + 受光云色）。 */
        val march: GpuCloudMarch.Scratch = GpuCloudMarch.Scratch()

        /** 积分结果的合成色（本类只取"云自身贡献"，底色传 0）。 */
        val composited: MutableLinearRgb = MutableLinearRgb()

        /** 受光云色（白基色、无雾），用于把合成色归一化回"相对亮度"。 */
        val litColor: DoubleArray = DoubleArray(3)

        /** 上一次采样得到的相对亮度（0–1，云顶 1.0）。 */
        var brightness: Double = 1.0
            internal set

        /** 上一次采样得到的不透明度（0–1）。 */
        var opacity: Double = 0.0
            internal set
    }

    /**
     * 采样一个穹顶顶点方向：把云的**不透明度**与**相对亮度**写进 [scratch]。
     *
     * @param sampler 该天体的云场采样器（种子 = 天体种子，与 T2 同一份）
     * @param frame 落点当地 ENU 基与天体半径（决定眼睛位置与"上"）
     * @param elevationRad 仰角（弧度，地平线以上为正）
     * @param azimuthRad 方位角（弧度，0 = 北、+π/2 = 东）
     * @param coverage 云量（与 T2 着色器同一个值）
     * @param scratch 复用容器（**必传**）
     * @return `true` = 这个方向有云（[Scratch.opacity] > 0）；`false` = 晴空或地平线以下
     */
    fun sample(
        sampler: CloudField.Sampler,
        frame: SurfaceFrame,
        elevationRad: Double,
        azimuthRad: Double,
        coverage: Double,
        scratch: Scratch,
    ): Boolean {
        scratch.opacity = 0.0
        scratch.brightness = 1.0
        if (coverage <= 0.0 || !elevationRad.isFinite() || !azimuthRad.isFinite()) return false
        val sinElevation = sin(elevationRad)
        if (sinElevation <= MIN_SIN_ELEVATION) return false
        val envelope = smoothstep(CloudLayer.CLOUD_ELEVATION_LOW_RAD, CloudLayer.CLOUD_ELEVATION_HIGH_RAD, elevationRad)
        if (envelope <= 0.0) return false

        // 当地 ENU 方向 → 天体坐标系方向（云场只认天体坐标系）
        val direction = frame.directionOf(elevationRad, azimuthRad)
        val dirX = direction.x
        val dirY = direction.y
        val dirZ = direction.z

        // 晴空早退：先用 1 次面积平均的 `proxyDensity` 判"这个方向有没有云"。
        // 有它就白白付 5×(1+6)=30 次体积密度（12.5k 顶点 × 30 在模拟器上 20–30 s，
        // 见 `SurfaceBandAssembly.ensureCloudDome`）。阈值取很小：这条判据只筛掉
        // **完全晴空**的方向，云斑边缘仍然走完整积分（否则云的轮廓会按代理网格长毛边）。
        if (sampler.proxyDensity(
                dirX,
                dirY,
                dirZ,
                CloudLayer.DOME_VERTEX_FOOTPRINT_RAD,
                coverage,
            ) <= CLEAR_SKY_GATE
        ) {
            return false
        }

        // 眼睛在锚点高度（贴地时几米），云带在 2–13 km：这个高度差就是"从地面看云"的全部视差来源。
        // 这里的锚点高度是**地形高**（相对平均球面，盆地里为负），不是眼高：
        // 云带与"地面遮挡"都必须以这层真实地表为基准，否则盆地里仰望会让
        // `slabSpan` 把整片天空判成"在地下"（BUG-0167 §17：云穹顶全透明、云团 0 顶点）。
        val groundRadiusM = frame.bodyRadiusM + frame.anchorAltitudeM
        val camX = frame.up.x * groundRadiusM
        val camY = frame.up.y * groundRadiusM
        val camZ = frame.up.z * groundRadiusM

        // 一个顶点在云带中高处的足迹（米）：斜距 × 顶点角间隔
        val footprintM = vertexFootprintM(elevationRad)

        // 底色 0 + 雾 0：只取"云自己的贡献"，`litColor` 归一化后就是相对亮度。
        // 云影项（`shadow`）在底色为 0 时不影响结果，所以地表方向传当地天顶即可。
        val alpha =
            GpuCloudMarch.compositeVolumeInto(
                sampler = sampler,
                baseRed = 0f,
                baseGreen = 0f,
                baseBlue = 0f,
                surfaceDirX = frame.up.x,
                surfaceDirY = frame.up.y,
                surfaceDirZ = frame.up.z,
                camBodyX = camX,
                camBodyY = camY,
                camBodyZ = camZ,
                rayBodyX = dirX,
                rayBodyY = dirY,
                rayBodyZ = dirZ,
                radiusM = groundRadiusM,
                footprintM = footprintM,
                coverage = coverage,
                // 烘进顶点色的只有"天顶光下的自阴影"这一半，方位相关的部分留给材质基色
                sunDirX = frame.up.x,
                sunDirY = frame.up.y,
                sunDirZ = frame.up.z,
                hazeRed = 0.0,
                hazeGreen = 0.0,
                hazeBlue = 0.0,
                steps = MARCH_STEPS,
                lightSteps = LIGHT_STEPS,
                scratch = scratch.march,
                out = scratch.composited,
            )
        if (alpha <= MIN_OPACITY || !alpha.isFinite()) return false

        CloudField.litCloudColor(0.0, 0.0, 0.0, scratch.litColor)
        // 合成色 = Σ(T_k·a_k)·lit·b_k，而 alpha = Σ(T_k·a_k) ⇒ 除以 alpha 与 lit 得到
        // "沿这条视线的亮度加权平均 b"，物理上正是这一段云的平均受光程度。
        val litRed = scratch.litColor[0]
        val litGreen = scratch.litColor[1]
        val litBlue = scratch.litColor[2]
        val normalized =
            if (litRed <= 0.0 || litGreen <= 0.0 || litBlue <= 0.0) {
                1.0
            } else {
                val redShare = scratch.composited.red / (alpha * litRed)
                val greenShare = scratch.composited.green / (alpha * litGreen)
                val blueShare = scratch.composited.blue / (alpha * litBlue)
                ((redShare + greenShare + blueShare) / 3.0).coerceIn(0.0, 1.0)
            }

        scratch.opacity = (alpha * envelope).coerceIn(0.0, 1.0)
        val shaded = Math.pow(normalized, SELF_SHADOW_GAMMA)
        scratch.brightness = SHADED_BRIGHTNESS_SHARE + (1.0 - SHADED_BRIGHTNESS_SHARE) * shaded
        return scratch.opacity > MIN_OPACITY
    }

    /**
     * 一个穹顶顶点的地面足迹（米）：斜距 × [CloudLayer.DOME_VERTEX_FOOTPRINT_RAD]，夹在
     * [MIN_FOOTPRINT_M]–[MAX_FOOTPRINT_M]。
     *
     * 抽成公开纯函数只为让单测能锁"天顶足迹 < 地平线足迹"这条方向性：
     * 频带权重靠它决定，反过来会让天顶出斑点、地平线糊成一片。
     *
     * @param elevationRad 仰角（弧度）
     */
    fun vertexFootprintM(elevationRad: Double): Double {
        val sinElevation = max(sin(elevationRad), MIN_SIN_ELEVATION)
        val midAltitudeM = 0.5 * (CloudField.VOLUME_BASE_ALTITUDE_M + CloudField.VOLUME_TOP_ALTITUDE_M)
        return (midAltitudeM / sinElevation * CloudLayer.DOME_VERTEX_FOOTPRINT_RAD)
            .coerceIn(MIN_FOOTPRINT_M, MAX_FOOTPRINT_M)
    }
}
