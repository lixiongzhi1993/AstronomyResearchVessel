package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.smoothstep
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
     * 远云带**覆盖度**过渡的密度尺度（[CloudField.Sampler.proxyDensity] 的返回值，0–1）。
     *
     * 为什么不继续用 [CLEAR_SKY_GATE] 那种"过门槛就整格满值"的判据（2026-11-28 整改）：
     * 贴地平视时视线在云带里走 30–300 km，`compositeVolumeInto` 的不透明度**在云带内部恒饱和**
     * （实测同一行 128 个方位里 0.72–0.83，封顶后全是 0.36），而云带边缘只要有一点密度就饱和。
     * 于是"不透明度"退化成一个 0/封顶 的二值判据，边界恰好落在**顶点格**上 ——
     * 屏幕上是 2.8° × 0.45° 的方块台阶（用户 2026-11-28 截图）。
     *
     * 现在把边界交给连续量：`presence = smoothstep(0, 0.45, proxyDensity 的面积平均)`。
     * 0.45 的取法：云带**内部**的代理密度实测 0.6–1.0（presence ≥ 0.96，带内不透明度不变），
     * 云带**边缘**实测 0 → 0.18 → 0.4 → 0.6 跨 1–2 格（presence 0 → 0.35 → 0.96），
     * 相邻顶点因此不再跳变，插值后是一条约一格宽的柔和过渡。
     * 不再提高（≥0.6）：斜视时中等密度的薄云会被整体压淡，远云带重新变回"地平线薄纱"。
     */
    private const val PRESENCE_FADE_DENSITY: Double = 0.45

    /**
     * 覆盖度面积平均的 4 个对角子样本（单位：**半格**）。
     *
     * (±1, ±1) 覆盖横竖各 **一格**（半格 × 2 = 一格）—— 这就是 BUG-0156 根因 B 用过的
     * "顶点色取角足迹内面积平均"，只是这次平均的是**覆盖度**而不是云密度：
     * 远云带的形状信息只剩"这一格有几成是云"，点采样再加二值化就是台阶。
     * 取一格而不是半格（2026-11-28 实测）：半格足迹下相邻顶点仍有 0.34 的一步跳变，
     * 一格足迹把它摊到 1–2 格宽，代价只有 4 次代理噪声（无步进）。
     */
    private val PRESENCE_SAMPLE_OFFSETS: Array<Pair<Double, Double>> =
        arrayOf(
            -1.0 to -1.0,
            1.0 to -1.0,
            -1.0 to 1.0,
            1.0 to 1.0,
        )

    /**
     * 可用的最小仰角正弦。
     *
     * 0.02 ≈ 1.15°：低于它时 [ElevationBand.FAR_BAND] 的包络（下沿 1.2°）已经是 0，
     * 且斜距趋无穷（`1/sin` 发散）。提前返回比让除法去碰 1e-9 更安全。
     *
     * 2026-11-28 从 0.05（2.9°）降下来：远云带的下沿移到了 1.2°，
     * 旧的 2.9° 会把 1.2°–2.9° 整段挡在门外（远云带等于没开）。足迹另有
     * [MAX_FOOTPRINT_M] 兜底，所以这里不需要再靠抬高门槛来防发散。
     */
    private const val MIN_SIN_ELEVATION: Double = 0.02

    /**
     * 远云带（[ElevationBand.FAR_BAND]）在地平线处的**不透明度上限**。
     *
     * 为什么必须有上限：贴地平视时视线在 2–13 km 的云带里走 30–300 km，
     * [MARCH_STEPS] 步积分必然吃满（α → 1）。而这条路径上 haze 传的是 0
     * （见 [sample] 的 `hazeRed` 注释），没有空气透视把云拉回天空色 ——
     * 2026-11-22 实测只降门槛不做封顶的后果是**整片天空变成一面白墙**
     * （A/B 截图差 49.8%、天空带亮度 83→175、方差 3–10 ⇒ 没有云斑）。
     *
     * 0.36 的量级依据：一层均匀 36% 的白纱 ≈ 远处层积云的观感（云底被
     * 散射+空气透视洗淡），同时仍看得出"比天空亮一档"。
     * 这个数**只有落机判据**能定：0–8° 条带的 alpha p50 要落在 [0.15, 0.55]、
     * 饱和像素（≥0.98）占比 < 1%。改它只需改这一个数。
     */
    internal const val FAR_OPACITY_CAP_FLOOR: Double = 0.36

    /**
     * 不透明度上限爬到 1.0（= 不再封顶）的仰角：24°。
     *
     * 24° 与旧的 [CloudLayer.CLOUD_ELEVATION_HIGH_RAD]（22°）同档：
     * 从这里往上，"远云带"已经不需要特殊对待 —— 视线在云带里的长度与中高天一样，
     * 云该多实就多实。上下两端（3° / 24°）都连续，因此封顶曲线可以单独调而不会
     * 在某个仰角上突然"放宽"。
     */
    internal val FAR_OPACITY_CAP_FULL_RAD: Double = Math.toRadians(24.0)

    /**
     * 穹顶底图的不透明度份额从 1.0 退到 `nearShare` 的过渡带（6° → 12°）。
     *
     * 为什么份额必须随仰角变（P1 的前提，不是 P4 的可选优化）：
     * 中高天的云由**粒子层**承担细节，底图只留 0.2 的"阴天底盘"
     * （`SurfaceBandAssembly.CLOUD_DOME_BASE_ALPHA_SHARE`）；但地平线附近**没有粒子**
     * （[ElevationBand.NEAR_BAND] 从 8° 起），远云带全靠底图。
     * 用同一个 0.2 去乘远云带 ⇒ 0.36 × 0.2 = 0.07，屏上几乎看不见，
     * 等于"开了门但没有云"。所以远带份额必须是 1.0。
     *
     * 6° 而不是 8°：粒子的下沿是 8°，过渡带要压在它下面开始，
     * 到 12° 时粒子已经铺满、底图可以彻底退回底盘 —— 中间不会出现"两层都不画"的空档。
     */
    internal val NEAR_SKY_FADE_LOW_RAD: Double = Math.toRadians(6.0)

    /** 份额过渡带的另一端（12°）：从这里往上底图只承担 `nearShare`。 */
    internal val NEAR_SKY_FADE_HIGH_RAD: Double = Math.toRadians(12.0)

    /**
     * 远云带的不透明度上限，作为仰角的函数（单调不减，[FAR_OPACITY_CAP_FLOOR] → 1）。
     *
     * @param elevationRad 仰角（弧度，地平线以上为正）
     * @return 上限（0–1）；仰角 ≥ [FAR_OPACITY_CAP_FULL_RAD] 时为 1.0（不封顶）
     */
    internal fun farBandOpacityCap(elevationRad: Double): Double =
        FAR_OPACITY_CAP_FLOOR +
            (1.0 - FAR_OPACITY_CAP_FLOOR) *
            smoothstep(ElevationBand.FAR_BAND.fullRad, FAR_OPACITY_CAP_FULL_RAD, elevationRad)

    /**
     * 穹顶底图在某仰角上的**不透明度份额**：地平线侧 1.0，中高天退到 `nearShare`。
     *
     * @param elevationRad 仰角（弧度）
     * @param nearShare 中高天底图的份额（生产值 0.2，见
     *   `SurfaceBandAssembly.CLOUD_DOME_BASE_ALPHA_SHARE`）
     * @return [nearShare, 1.0]；ε ≤ 6° 恒为 1.0，ε ≥ 12° 恒为 `nearShare`
     */
    internal fun domeAlphaShare(elevationRad: Double, nearShare: Double): Double =
        nearShare +
            (1.0 - nearShare) *
            (1.0 - smoothstep(NEAR_SKY_FADE_LOW_RAD, NEAR_SKY_FADE_HIGH_RAD, elevationRad))

    /**
     * 仰角开门的两档（P1，2026-11-28）。
     *
     * 同一份云场要被两层用：穹顶底图负责「远」，云团粒子负责「近 / 中」。
     *
     * | 档 | 下沿 → 满 | 封顶 alpha | 谁用 |
     * | --- | --- | --- | --- |
     * | [FAR_BAND] | 1.2° → 3.0° | 是（[FAR_OPACITY_CAP_FLOOR] 起） | 穹顶顶点色 |
     * | [NEAR_BAND] | 8° → 22° | 否 | 云团粒子的候选方向 |
     *
     * 为什么远带要「先开门 + 再封顶」，两件事缺一不可（2026-11-22 的实测教训）：
     * 只降门槛不做封顶 ⇒ 整片天空变白墙；只封顶不降门槛 ⇒ 地平线仍是空的，
     * 「云太近、天空太远」没解决。
     *
     * @property lowRad 包络下沿（弧度）：低于它完全不画
     * @property fullRad 包络满值（弧度）：高于它包络 = 1
     * @property capsOpacity 是否把不透明度封在 [farBandOpacityCap]
     */
    enum class ElevationBand(
        val lowRad: Double,
        val fullRad: Double,
        val capsOpacity: Boolean,
    ) {
        /** 远云带：穹顶底图用。地平线附近就开门，靠封顶避免白墙。 */
        FAR_BAND(Math.toRadians(1.2), Math.toRadians(3.0), capsOpacity = true),

        /** 近 / 中云带：云团粒子用。与 P1 之前的门槛完全一致。 */
        NEAR_BAND(Math.toRadians(8.0), Math.toRadians(22.0), capsOpacity = false),
    }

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
     * @param band 仰角开门的档位：穹顶底图传 [ElevationBand.FAR_BAND]，
     *   云团粒子传 [ElevationBand.NEAR_BAND]（默认，与 P1 之前一致）
     * @param elevationStepRad 该顶点在**仰角方向**上的格间距（弧度）：远云带做覆盖度面积平均时
     *   用半格做子样本偏移。默认取经线方向的角足迹（**调用方传真实行距**时更准：
     *   地平线附近 0.45°、天顶 3.6°，见 `domeVertexElevationRad`）
     * @return `true` = 这个方向有云（[Scratch.opacity] > 0）；`false` = 晴空或地平线以下
     */
    fun sample(
        sampler: CloudField.Sampler,
        frame: SurfaceFrame,
        elevationRad: Double,
        azimuthRad: Double,
        coverage: Double,
        scratch: Scratch,
        band: ElevationBand = ElevationBand.NEAR_BAND,
        elevationStepRad: Double = CloudLayer.DOME_VERTEX_FOOTPRINT_RAD,
    ): Boolean {
        scratch.opacity = 0.0
        scratch.brightness = 1.0
        if (coverage <= 0.0 || !elevationRad.isFinite() || !azimuthRad.isFinite()) return false
        val sinElevation = sin(elevationRad)
        if (sinElevation <= MIN_SIN_ELEVATION) return false
        val envelope = smoothstep(band.lowRad, band.fullRad, elevationRad)
        if (envelope <= 0.0) return false

        // 当地 ENU 方向 → 天体坐标系方向（云场只认天体坐标系）
        val direction = frame.directionOf(elevationRad, azimuthRad)
        val dirX = direction.x
        val dirY = direction.y
        val dirZ = direction.z

        // 覆盖度：**远云带**按顶点格面积平均（软边抗锯齿，见 [PRESENCE_FADE_DENSITY]）；
        // **近带**保持原来的"晴空早退"（先 1 次面积平均的 `proxyDensity` 筛掉完全晴空的方向），
        // 行为与 P1 之前逐值一致 —— 粒子层的不透明度没有饱和问题，不需要换判据。
        val presence =
            if (band.capsOpacity) {
                footprintPresence(
                    sampler = sampler,
                    frame = frame,
                    elevationRad = elevationRad,
                    azimuthRad = azimuthRad,
                    coverage = coverage,
                    elevationStepRad = elevationStepRad,
                )
            } else {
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
                1.0
            }
        if (presence <= 0.0) return false

        // 眼睛在锚点高度（贴地时几米），云带在 2–13 km：这个高度差就是"从地面看云"的全部视差来源。
        // 这里的锚点高度是**地形高**（相对平均球面，盆地里为负），不是眼高：
        // 云带与"地面遮挡"都必须以这层真实地表为基准，否则盆地里仰望会让
        // `slabSpan` 把整片天空判成"在地下"（BUG-0167 §17：云穹顶全透明、云团 0 顶点）。
        val groundRadiusM = frame.bodyRadiusM + frame.anchorAltitudeM
        val camX = frame.up.x * groundRadiusM
        val camY = frame.up.y * groundRadiusM
        val camZ = frame.up.z * groundRadiusM

        // 一个顶点在云带中高处的足迹（米）：斜距 × 顶点角间隔
        val footprintM = vertexFootprintM(elevationRad, sampler.deck)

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

        val cappedAlpha =
            if (band.capsOpacity) {
                // 远云带：贴地平线时视线在云带里走几十到几百公里，积分必然饱和。
                // 封顶而不是跳变 —— 曲线随仰角单调升到 1.0（24° 起不封顶）。
                val cap = farBandOpacityCap(elevationRad)
                if (alpha < cap) alpha else cap
            } else {
                alpha
            }
        scratch.opacity = (cappedAlpha * envelope * presence).coerceIn(0.0, 1.0)
        val shaded = Math.pow(normalized, SELF_SHADOW_GAMMA)
        scratch.brightness = SHADED_BRIGHTNESS_SHARE + (1.0 - SHADED_BRIGHTNESS_SHARE) * shaded
        return scratch.opacity > MIN_OPACITY
    }

    /**
     * 一个顶点格内的**云覆盖度**（0–1，远云带专用）：软边抗锯齿的唯一入口。
     *
     * ## 为什么不能直接用步进的不透明度
     *
     * 贴地平视时视线在云带里走 30–300 km，光学厚度极大，`compositeVolumeInto` 的返回值
     * 在云带内部与"刚有一点云"的边缘**都是饱和的**（2026-11-28 实测：同一行 128 个方位
     * 里 0.72–0.83，而代理密度已经在 0.18 处）。饱和量没有中间值，任何边界都退化成一格宽的台阶。
     * 覆盖度是**面积量**：这一格有几成是云。它天然连续，而且正是"顶点色插值能表达"的尺度
     * （BUG-0156 根因 B 的同一条做法）。
     *
     * ## 面积平均
     *
     * 取 4 个对角子方向（±0.5 格），把 `smoothstep(0, [PRESENCE_FADE_DENSITY], proxyDensity)`
     * 求平均 —— 相当于对这个顶点格做 box filter。子样本都走 [CloudField.Sampler.proxyDensity]
     * （包络面积平均，不含步进），代价 4 次代理噪声，不起体积步进。
     *
     * @param elevationRad 顶点仰角（弧度）
     * @param azimuthRad 顶点方位角（弧度）
     * @param elevationStepRad 该处的**行距**（弧度）：子样本在仰角方向偏移 ±半步
     * @return `[0, 1]`；0 = 这一格（含半格邻域）完全没有云
     */
    private fun footprintPresence(
        sampler: CloudField.Sampler,
        frame: SurfaceFrame,
        elevationRad: Double,
        azimuthRad: Double,
        coverage: Double,
        elevationStepRad: Double,
    ): Double {
        val azimuthHalfStep = 0.5 * CloudLayer.DOME_VERTEX_FOOTPRINT_RAD
        val elevationHalfStep = 0.5 * elevationStepRad.coerceAtLeast(0.0)
        var sum = 0.0
        for (offset in PRESENCE_SAMPLE_OFFSETS) {
            val subElevation = (elevationRad + offset.first * elevationHalfStep).coerceAtLeast(0.0)
            val subAzimuth = azimuthRad + offset.second * azimuthHalfStep
            val sub = frame.directionOf(subElevation, subAzimuth)
            val density =
                sampler.proxyDensity(
                    sub.x,
                    sub.y,
                    sub.z,
                    CloudLayer.DOME_VERTEX_FOOTPRINT_RAD,
                    coverage,
                )
            sum += smoothstep(0.0, PRESENCE_FADE_DENSITY, density)
        }
        return sum / PRESENCE_SAMPLE_OFFSETS.size
    }

    /**
     * 一个穹顶顶点的地面足迹（米）：斜距 × [CloudLayer.DOME_VERTEX_FOOTPRINT_RAD]，夹在
     * [MIN_FOOTPRINT_M]–[MAX_FOOTPRINT_M]。
     *
     * 抽成公开纯函数只为让单测能锁"天顶足迹 < 地平线足迹"这条方向性：
     * 频带权重靠它决定，反过来会让天顶出斑点、地平线糊成一片。
     *
     * @param elevationRad 仰角（弧度）
     * @param deck 该天体的云带高度表（默认地球档）。足迹取带中高处的斜距 × 顶点角间隔，
     *   所以云带抬到 15–25 km 的火星上足迹自然更大一档（频带选择跟着变）
     */
    fun vertexFootprintM(elevationRad: Double, deck: CloudDeck = CloudDeck.EARTH): Double {
        val sinElevation = max(sin(elevationRad), MIN_SIN_ELEVATION)
        val midAltitudeM = 0.5 * (deck.baseAltitudeM + deck.topAltitudeM)
        return (midAltitudeM / sinElevation * CloudLayer.DOME_VERTEX_FOOTPRINT_RAD)
            .coerceIn(MIN_FOOTPRINT_M, MAX_FOOTPRINT_M)
    }
}
