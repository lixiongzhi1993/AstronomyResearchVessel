package com.spacetraveler.surface.gpu

import com.spacetraveler.planet.SurfaceStyle
import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.SurfaceKind
import com.spacetraveler.celestial.terrain.LandformRecipe
import com.spacetraveler.celestial.terrain.SurfaceTerrain
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.GroundSkyPalette
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.celestial.photometry.SunAngularSize

/**
 * 行星表面着色器（`planetSurface.glsl`）的**全部参数**，纯数据、零平台类型。
 *
 * ## 为什么要有这一层
 *
 * 着色器的 31 个端口不能散在调用点里：端口顺序写错一位不会报错，只会画错一颗星
 * （`inputs:Default_N` 是按**声明顺序**mapping 到 GLSL 形参的，见 KB 06 §4.0.4）。
 * 所以参数先在这里定型，再由 `PlanetSurfaceShaderSurface` 按固定顺序写进材质。
 * 领域层只看这个数据类，不 import 任何 `com.pico.spatial.*`。
 *
 * ## 同源约定（硬约束）
 *
 * [amplitudeM] / [metersPerNormalizedUnit] / [seaLevelM] / [seed] 必须与
 * [TerrainHeightField]（碰撞用的那一份）**是同一组数**，否则"看得见的山"与
 * "撞得到的山"会分家（`landing-and-terrain.md` §5.5 第 1 条）。
 *
 * ## GPU 路径的适用范围
 *
 * [texelGroundM] < [GPU_MIN_FOOTPRINT_M] 时**不许走 GPU**：着色器里 float32 在
 * `direction × (6 371 000 / 波长)` 这个量级上没有小数位（0.035 m 的频带 k ≈ 1.8e8），
 * 采出来是随机噪声。见 [supportsGpuPath]。
 *
 * @param centerDirectionUnit 眼睛 → 天体中心的**单位**方向（Stage 坐标系）
 * @param eyeDistanceM 眼睛到天体中心的距离（米）。必须是 `> radiusM`（眼睛在球外）
 * @param toBodyX 投影坐标（Stage）→ 天体坐标 的行向量 X
 * @param toBodyY 同上，天体 Y
 * @param toBodyZ 同上，天体 Z
 * @param sunDirectionBody 指向主星的方向（天体坐标系，单位）
 * @param radiusM 天体半径（米，与 [TerrainHeightField] 同一份 [BodyScale]）
 * @param texelGroundM 一个窗面像素覆盖的地表米数（米）
 * @param amplitudeM 高程振幅（米，3σ），来自 `TerrainHeightField.forBody`
 * @param metersPerNormalizedUnit 归一化高程 → 米 的系数（= amplitudeM / (3·reliefSigma)）
 * @param seaLevel01 海平面在色板里的归一化位置（0–1），来自 [PlanetAppearance.seaLevel]
 * @param seaLevelM 海平面相对高程场零点的偏移（米），来自 [SurfaceTerrain.seaLevelMeters]
 * @param cloudCoverage 云量（0 = 无云），来自 [PlanetAppearance.cloudCoverage]
 * @param palette 外观色板（线性光，通常 5 段；不足 5 段时由 [of] 补齐）
 * @param seed 天体种子（64 位，按 4 × 16 位拆进端口）
 * @param kind 天体类型（决定着色器走气巨分支还是岩质分支）
 * @param bandFrequency 气巨带频（0 = 不是气巨）
 * @param bandTurbulence 气巨带纹湍流强度
 * @param stormStrength 气巨涡旋强度
 * @param hasAtmosphere 是否有大气（影响环境光、天空色与雾色）
 * @param hazeColor 临边大气散射色（线性光，按气层取 `GroundSkyPalette.daySkyOf`）：
 *   火星是暖尘、类地是青蓝。夜面加权在着色器的 `psApplyLimbHaze` 里做，
 *   所以这里传**满白昼**色。写死地球蓝的后果：火星整圈临边发蓝（2026-11-18）。
 */
data class PlanetSurfaceRecipe(
    val centerDirectionUnit: DoubleVec3,
    val eyeDistanceM: Double,
    val toBodyX: DoubleVec3,
    val toBodyY: DoubleVec3,
    val toBodyZ: DoubleVec3,
    val sunDirectionBody: DoubleVec3,
    val radiusM: Double,
    val texelGroundM: Double,
    val amplitudeM: Double,
    /**
     * 该天体的地形途径是否读**真实高程**（DEM）。
     *
     * 2026-11-20 起不再禁止 GPU 路径：着色器收到 `demRealElevation = 1` 时走
     * 「DEM 米 + 26 km 细节」的高度与「四向邻域差分」的法线（ADR-0024 的 P3 · N1），
     * 与 CPU 光栅同一套高程来源，两侧不会换脸。
     */
    val usesRealElevation: Boolean = false,
    /**
     * 该途径叠的地貌，**已经装成着色器的五槽**（`PlanetSurfaceLandformPorts`）。
     *
     * 2026-11-23（P2-B5b）之前这里只有一个特征尺度、用来把"地貌还看得见"的距离段
     * 整段退回 CPU 光栅（那时着色器里没有坑 / 谷 / 锥 / 丘的公式）。
     * 现在着色器有同一套公式（与 `TerrainLandform.kt` 逐位同源），所以足迹再小也照画；
     * 只有"五槽装不下这份配方"（多余的同类配方 / 未知的盐）时才退回 CPU，见 [supportsGpuPath]。
     */
    val landforms: LandformPorts = LandformPorts.NONE,
    val metersPerNormalizedUnit: Double,
    val seaLevel01: Double,
    val seaLevelM: Double,
    val cloudCoverage: Double,
    /**
     * 该天体的**云带高度表**（四层壳的绝对海拔 + 垂直剖面尺度）。
     *
     * V1（2026-11-27）：两份 GLSL 早先把云带写死成地球的 2–13 km，火星 / 金星这种
     * 云在 15–70 km 的天体，云会被画在低空。这里把它送进着色器（端口 48–49），
     * 与 T1 / T2-CPU / T3 三条路径共用同一份 `CloudDeck`。
     */
    val cloudDeck: CloudDeck = CloudDeck.EARTH,
    /**
     * 该天体的臭氧垂直光学厚度（Chappuis 带，R/G/B，`AtmosphereProfile.tauOzoneRgb`）。
     *
     * V1（2026-11-27）：`SkyOptics` 早就在 CPU 天空里扣这一项（长斜程抽掉红 ⇒ 天顶更蓝），
     * 但 GLSL 的天空完全没扣，于是同一个夹角的 GPU 天空比 CPU 天空更"奶白"。
     * 全 0 = 没有臭氧层，行为与 V1 之前逐位相同。
     */
    val ozoneTau: DoubleVec3 = DoubleVec3.ZERO,
    /**
     * 主星在该天体处看到的**物理半角**（度）：T2 片元日盘的圆面半径。
     *
     * V7（2026-11-28）：旧版把角径写死在 `smoothstep(0.9990, 0.9997, mu)` 里
     * （满亮 1.404°、归零 2.562°），与 T1 / T3 的物理角径差 5.3–9.6 倍（BUG-0168）。
     * 现在由组合根按 `asin(R★ / d)` 现算（[com.spacetraveler.universe.SunAngularSize]），
     * 地球 0.2666°、火星 0.1752°。
     *
     * 默认值取太阳在 1 AU 处的物理半角：构造点漏传时画面是"地球档"，不是"一个没有日盘的天"。
     */
    val sunHalfAngleDeg: Double = SunAngularSize.HALF_ANGLE_AT_ONE_AU_DEG.toDouble(),
    val palette: List<PaletteColor>,
    val seed: Long,
    val kind: SurfaceKind,
    val bandFrequency: Double,
    val bandTurbulence: Double,
    val stormStrength: Double,
    val hasAtmosphere: Boolean,
    val hazeColor: PaletteColor,
    val limbStrength: Float = 1f,
    val surfaceStyle: SurfaceStyle? = null,
) {

    /** 着色器是否吃气巨分支（`kind > 0.5`）。 */
    val isGasGiant: Boolean get() = kind == SurfaceKind.GAS

    /**
     * 围绕行星等距飞行并保持球心居中时，窗内方向和体固系太阳向量都可以不变。
     * 着色器用三轴还原可见半球的法线，必须对比上一次实际写入的轴，才能跟上昼夜和滚转。
     */
    internal fun discDirectionsChangedSince(applied: PlanetSurfaceRecipe): Boolean =
        centerDirectionUnit.movedFrom(applied.centerDirectionUnit, DISC_DIRECTION_DELTA_SQ) ||
            toBodyX.movedFrom(applied.toBodyX, DISC_DIRECTION_DELTA_SQ) ||
            toBodyY.movedFrom(applied.toBodyY, DISC_DIRECTION_DELTA_SQ) ||
            toBodyZ.movedFrom(applied.toBodyZ, DISC_DIRECTION_DELTA_SQ) ||
            sunDirectionBody.movedFrom(applied.sunDirectionBody, DISC_SUN_DELTA_SQ)

    private fun DoubleVec3.movedFrom(other: DoubleVec3, thresholdSq: Double): Boolean {
        val dx = x - other.x
        val dy = y - other.y
        val dz = z - other.z
        return dx * dx + dy * dy + dz * dz > thresholdSq
    }

    /**
     * 这一份参数能不能走 GPU 路径。
     *
     * 判据是**两条**，都是实测 / 数学上的硬边界，不是风格偏好：
     * 1. 像素足迹必须 ≥ [minFootprintM]（float32 在细频带的采样坐标上没有精度）；
     * 2. 眼睛必须在球外（`eyeDistanceM > radiusM`）：球内求交会退化成"整屏地面"，
     *   CPU 侧走的是另一条分支（`SurfaceSample` 的贴地语义）。
     *
     * 2026-11-20（ADR-0024 的 P3）起**不再**排除 [usesRealElevation]：着色器已经接了
     * DEM 高程 + 四向邻域法线（`demRealElevation` 端口 ≤ 0.5 时才走程序化公式），
     * 所以真实高程天体也能上图，两条路径的地貌一致。
     *
     * 门槛按着色器变体取（`gpu-dual-path.mdc` 斜切只在组合根）：
     * 真机版 9 段（最细 85 m）保持 [GPU_MIN_FOOTPRINT_M]；
     * 模拟器 Lite 版 3 段（最细 26 km）在片元改锚点相对坐标后放宽到
     * [GPU_MIN_FOOTPRINT_LITE_M]。
     *
     * ## 第三条判据：五槽装不下这份地貌配方时不许 GPU 接管
     *
     * [landforms] 为 `LandformPorts.NONE`（没有地貌）时这条判据不起作用。
     * 有地貌时看 `landforms.exact`：着色器只有大坑 / 中坑 / 峡谷 / 火山 / 沙丘五个槽，
     * 且每类的盐是常量。配方里出现第二个峡谷、盐不符的坑等形态时，GPU 会**少算**一类地貌，
     * 那就是"画出来是平的、撞上去有坑"（BUG-0149 同形态），必须退回 CPU 光栅。
     *
     * 足迹本身**不再**是地貌的判据：着色器的 `psLfBandWeight` 与 CPU 的
     * `SurfaceTerrain.bandWeightFor` 是同一条曲线，两边在同一个足迹下算同样的淡出。
     */
    fun supportsGpuPath(minFootprintM: Double = GPU_MIN_FOOTPRINT_M): Boolean {
        if (texelGroundM < minFootprintM) return false
        if (eyeDistanceM <= radiusM) return false
        if (!landforms.exact) return false
        return true
    }

    /** 种子的 4 × 16 位拆分（高位在前）：float32 能精确表示 ≤ 2²⁴ 的整数。 */
    val seedWords: List<Float>
        get() = listOf(
            ((seed ushr 48) and 0xFFFF).toFloat(),
            ((seed ushr 32) and 0xFFFF).toFloat(),
            ((seed ushr 16) and 0xFFFF).toFloat(),
            (seed and 0xFFFF).toFloat(),
        )

    companion object {
        // 单位向量的弦长平方 = 2(1 - cos θ)。直接比较分量差可分辨 0.02° 的小角度。
        private val DISC_DIRECTION_DELTA_SQ = 2.0 * (1.0 - kotlin.math.cos(Math.toRadians(0.02)))
        private val DISC_SUN_DELTA_SQ = 2.0 * (1.0 - kotlin.math.cos(Math.toRadians(0.3)))


        /**
         * GPU 路径允许的最小像素足迹（米）。
         *
         * 推导：着色器里最细参与求值的频带是 85 m（`psHeightM` 的第 9 段），
         * 它的采样坐标量级 `k = 6 371 000 / 85 ≈ 7.5e4`；float32 在该量级的 ulp ≈ 0.0078 格，
         * 相当于 0.66 m 的地表误差 —— 在 85 m 波长的频带上可以忽略。
         * 再细一段（21 m，k ≈ 3.0e5）ulp 就涨到 0.031 格 ≈ 0.66 m 仍是 3%，已经会闪。
         *
         * 取 **64 m** 作为门槛：它同时保证第 9 段（85 m）权重 `smoothstep(0.6,2.4, 85/64) = 1`、
         * 第 10 段起已经被带限压成 0 —— 也就是"GPU 砍掉的那些频带，在这个视距下本来就是 0"。
         */
        const val GPU_MIN_FOOTPRINT_M = 64.0

        /**
         * 模拟器 Lite 版（`planetSurfaceLite.glsl`，3 段、最细 26 km）允许的最小足迹（米）。
         *
         * 真机版保持 [GPU_MIN_FOOTPRINT_M]，因为它最细参与的高度带是 85 m，
         * 采样坐标 `k = R/85 ≈ 7.5e4`，float32 ulp ≈ 0.0078 格 —— 再细会闪。
         * Lite 版高度带最细只有 26 km（`k = R/26000 ≈ 245`），float32 余量极大；
         * 唯一会崩的是 `psLandDetail`（`direction × radius/footprint`）与
         * `psWaveNormal`（`planeX × 2π/波长`）这类随足迹变小而放大的高频项。
         * 这两项在片元改锚点相对坐标（`hitLocalM / λ`，量级 ≤ 视距）之后，
         * 足迹小到 1 m 也安全，所以 Lite 版门槛只防"除零/退化"，取 1.0。
         *
         * 门槛按着色器变体在组合根选，见 [supportsGpuPath]。
         */
        const val GPU_MIN_FOOTPRINT_LITE_M = 1.0

        /**
         * GPU 窗面「一个屏幕像素」的参考水平分辨率（像素）。
         *
         * ## 为什么需要它（2026-12-05，T7 根因 A）
         *
         * `footprintM` 一直是用 `SURFACE_VIEW_BASE_WIDTH_PX = 128`（CPU 光栅的贴图宽）
         * 算出来的**纹素**尺寸。CPU 光栅确实只有 128 列，所以那个数对它是正确的；
         * 但 GPU 窗面是**逐屏幕像素**着色 —— 同一个窗面在 1920 px 宽时，一个屏幕像素
         * 覆盖的地表只有「CPU 纹素」的 1/15。把纹素尺寸当像素尺寸喂进去，后果是所有
         * 按足迹带限的细节（`psLandDetail` / `psLfBandWeight` / 泡沫 / 云 LOD）都以为
         * "一个像素覆盖 4 km"，于是在屏上被摊成 40–50 px 的软斑：
         * 这正是用户报的「从太空看天体表面贴图模糊」。
         *
         * ## 为什么是常量而不是实测
         *
         * 着色器侧拿不到屏幕分辨率（`dFdx` 方案 2026-12-05 实测**冻住模拟器渲染线程**，
         * 与 KB C73 同一个失败形态，不能用）。域层也拿不到显示分辨率。
         * 所以按参考分辨率标定：2160×2160 的显示、整墙舷窗约占 1900 px 宽，取 1920。
         *
         * 换显示分辨率或窗面明显不再铺满视野时，这个数要重标 —— 判据是
         * `tools/debug/disc-grain-stats.py` 的 `meanAbsDx` 不再随分辨率变。
         */
        const val GPU_REFERENCE_WIDTH_PX = 1920

        /**
         * 把「CPU 光栅纹理素的足迹」换成「GPU 屏幕像素的足迹」。
         *
         * 只做比例换算，不改其它任何一项：入射余弦、地面距离的口径都由调用方算好。
         *
         * @param cpuTexelGroundM 按 CPU 光栅宽度（128）算出的纹素足迹（米）
         * @return 同一个窗面在 [GPU_REFERENCE_WIDTH_PX] 宽屏幕上的一像素足迹（米）
         */
        fun gpuTexelGroundM(cpuTexelGroundM: Double): Double {
            if (!cpuTexelGroundM.isFinite() || cpuTexelGroundM <= 0.0) return cpuTexelGroundM
            return cpuTexelGroundM * 128.0 / GPU_REFERENCE_WIDTH_PX.toDouble()
        }

        /**
         * 着色器带限用的足迹**下限**（米）。
         *
         * 判据是着色器里的**坐标精度**，不是风格偏好：产品着色器仍用绝对方向做坐标
         * （`direction × k`，最细频带 85 m ⇒ `k ≈ 7.5e4`），float32 在该量级的 ulp 约为
         * `0.0078` 格 ≈ **0.66 m** 地表。足迹小到 5 m 时，0.66 m 已经是 13% 像素，会闪。
         *
         * 取 **8 m**：误差 0.66 / 8 ≈ 8%，仍在一个像素的抖动预算内；
         * 同时把 30 km 处的带限从 109 m 提到 8 m（细节细 13.6 倍），
         * 消掉「从太空看天体表面一片平涂」（2026-12-05 用户报的现象）。
         *
         * 要再往下（1 m 量级）必须先做锚点相对坐标改造（perf 文档的 O6），
         * 那时这个下限可以降到 [GPU_MIN_FOOTPRINT_LITE_M] 同档。
         */
        const val SHADING_FOOTPRINT_FLOOR_M = 8.0

        /**
         * **着色器带限**该用的足迹（米）：屏幕像素口径，并钳到 [SHADING_FOOTPRINT_FLOOR_M]。
         *
         * ## 为什么不能直接把 [texelGroundM] 给着色器
         *
         * 那个数是按 CPU 光栅的 **128 列**贴图算的纹素尺寸。GPU 窗面是**逐屏幕像素**着色，
         * 同一个窗面在 1920 px 宽时一个像素只覆盖 1/15 的地表。喂纹素尺寸进去，
         * 着色器会以为"一个像素覆盖 109 m"，把所有按足迹带限的细节压平 15 倍 ——
         * 这正是 `GPU_REFERENCE_WIDTH_PX` 当初被引入的原因，但它一直没接上。
         *
         * ## 为什么闸**不**跟着换成这个值
         *
         * 闸问的是"着色器还有没有 float32 精度"，与"屏上该画多细"是两个问题。
         * 若闸也用屏幕足迹，真机 64 m 门槛会在约 **264 km** 高度就破（而不是 17.6 km），
         * GPU 反而更早被关掉。所以两条保持分开：闸吃纹素足迹，带限吃屏幕足迹。
         *
         * @param texelGroundM 纹素足迹（米，按 128 列算出的那个）
         * @return 着色器带限用的足迹（米）；入参非法时原样返回
         */
        fun shadingFootprintM(texelGroundM: Double): Double {
            if (!texelGroundM.isFinite() || texelGroundM <= 0.0) return texelGroundM
            return gpuTexelGroundM(texelGroundM).coerceAtLeast(SHADING_FOOTPRINT_FLOOR_M)
        }

        /**
         * 地貌淡出的足迹判据下界（与 `SurfaceTerrain.bandWeightFor` 的 `smoothstep(0.6, …)` 同值）。
         *
         * 那里是 `smoothstep(0.6, 2.4, λ / footprint)`：`λ / footprint ≤ 0.6`（即
         * `footprint ≥ λ / 0.6`）时权重**精确为 0**。着色器的 `psLfBandWeight` 用的就是同一条
         * 曲线、同一个足迹，所以 2026-11-23 起 `supportsGpuPath` **不再**用它当闸门
         * （地貌由 GPU 自己按同一曲线淡出）。保留这个常量给 CPU 侧的文档与测试做交叉引用。
         */
        const val LANDFORM_FADE_BEGIN_SHARE = 0.6

        /**
         * 入射余弦的下限 = `1 / MAX_GRAZING_STRETCH`（CPU 光栅同值 12）。
         *
         * 掠射角下足迹随 `1/cos` 发散，`cos < 1/12` 时按 12 倍拉伸封顶，
         * 避免地平线旁的单像素足迹把判据判成"不许走 GPU"。
         */
        private const val MIN_INCIDENCE_COS = 1.0 / 12.0

        /** 色板段数上限（着色器按 5 段写死：`p0..p4`）。 */
        private const val PALETTE_SLOTS = 5

        /**
         * 窗心处**一个像素**覆盖的地表米数（米），**近表面足迹**（非眼到天体中心）。
         *
         * ## 为什么是"眼到地面"而不是"眼到天体中心"（BUG-0123 根因 B）
         *
         * 旧实现用 `eyeDistanceM`（眼到天体中心，贴地时 1.35e7 m）乘像素角宽，报出
         * 207 025 m 的足迹，把 85 m 以下的高频频带全压成 0 —— 贴地时地面一片平涂。
         * 真正的足迹是"眼到**命中点**"（贴地 9 m）再除以入射角余弦（越掠越长）：
         * `groundDistanceM × 像素角宽 / cosIncidence`。
         *
         * 与 CPU 版 `SurfaceViewRasterizer.sampleRayInto` 的估法同形
         * （那里 `sample.distanceM × angularTexelRad / cosIncidence × texelScale`，
         * 逐纹素算；这里取窗心一次）：
         * 一个像素在窗平面上跨 `窗宽 / 像素数`，除以眼到窗距离得到**角宽（弧度）**，
         * 再乘眼到地面的距离并除以入射余弦得到地表弧长。
         *
         * 抽成纯函数是为了让"GPU 判据的输入"可测：`supportsGpuPath` 的门槛
         * 完全取决于这个数，估法换了等于门槛换了。
         *
         * @param groundDistanceM 眼睛 → 命中点（米），贴地 ≈ `eyeDistanceM - radiusM`；
         *   非正或非有限时返回 0
         * @param windowWidthM 窗面宽（米，渲染米）
         * @param windowDistanceM 眼睛 → 窗平面（米，渲染米）；非正或非有限时按 1 m 兜底
         * @param widthPx 窗面横向像素数；非正时返回 0（判据会判成"不许走 GPU"）
         * @param incidenceCos 窗心入射余弦 = |dot(指向天体中心方向, 指向窗心方向)|，
         *   夹到 `[MIN_INCIDENCE_COS, 1]` 防止掠射时足迹发散（与 CPU 的
         *   `MAX_GRAZING_STRETCH = 12` 同一下限）
         * @return 像素足迹（米）；参数不合法时返回 `0.0`
         */
        fun footprintM(
            groundDistanceM: Double,
            windowWidthM: Double,
            windowDistanceM: Double,
            widthPx: Int,
            incidenceCos: Double,
        ): Double {
            if (widthPx <= 0) return 0.0
            if (!groundDistanceM.isFinite() || groundDistanceM <= 0.0) return 0.0
            if (!windowWidthM.isFinite() || windowWidthM <= 0.0) return 0.0
            val planeM = if (windowDistanceM.isFinite() && windowDistanceM > 0.0) {
                windowDistanceM
            } else {
                1.0
            }
            val angularTexelRad = (windowWidthM / widthPx.toDouble()) / planeM
            val cos = incidenceCos.coerceIn(MIN_INCIDENCE_COS, 1.0)
            return groundDistanceM * angularTexelRad / cos
        }

        /**
         * 由外观配方 + 天体尺度构造一份着色器参数。
         *
         * @param appearance 外观配方（色板 / 海平面 / 带纹参数的唯一来源）
         * @param body 天体尺度（半径 / 种子 / 大气）
         * @param centerDirectionUnit 眼睛 → 天体中心的单位方向（Stage）
         * @param eyeDistanceM 眼睛到天体中心的距离（米）
         * @param toBodyX/Y/Z Stage → 天体 的行向量
         * @param sunDirectionBody 指向主星的方向（天体坐标系，单位）
         * @param texelGroundM 一个像素覆盖的地表米数
         * @param amplitudeM 高程振幅（米，3σ）；调用方传 `TerrainHeightField.forBody(body).amplitudeM`
         * @param usesRealElevation 地形途径是否读真实高程（DEM）；`true` 时着色器走 DEM 分支（不禁止 GPU）
         * @param seaLevel01Override 途径的海平面覆盖值；`null` = 用外观配方
         * @param landformRecipes 途径叠的地貌配方（空表 = 没有地貌）；这里按五槽装好
         */
        @Suppress("LongParameterList")
        fun of(
            appearance: PlanetAppearance,
            body: BodyScale,
            centerDirectionUnit: DoubleVec3,
            eyeDistanceM: Double,
            toBodyX: DoubleVec3,
            toBodyY: DoubleVec3,
            toBodyZ: DoubleVec3,
            sunDirectionBody: DoubleVec3,
            texelGroundM: Double,
            amplitudeM: Double = TerrainHeightField.forBody(body).amplitudeM,
            usesRealElevation: Boolean = false,
            seaLevel01Override: Double? = null,
            landformRecipes: List<LandformRecipe> = emptyList(),
            sunHalfAngleDeg: Double = SunAngularSize.HALF_ANGLE_AT_ONE_AU_DEG.toDouble(),
        ): PlanetSurfaceRecipe {
            // 剖面只在这里取一次：云壳上下沿与臭氧柱是**同一个** AtmosphereProfile 的两项，
            // 分两处各取一次会在 g / 气候档改动时悄悄发散。
            val atmosphere = AtmosphereProfile.of(body)
            return PlanetSurfaceRecipe(
                centerDirectionUnit = centerDirectionUnit,
                eyeDistanceM = eyeDistanceM,
                toBodyX = toBodyX,
                toBodyY = toBodyY,
                toBodyZ = toBodyZ,
                sunDirectionBody = sunDirectionBody,
                radiusM = body.radiusM,
                texelGroundM = texelGroundM,
                amplitudeM = amplitudeM,
                usesRealElevation = usesRealElevation,
                landforms = landformPortsOf(landformRecipes),
                // 与 `TerrainHeightField.metersPerNormalizedUnit` 同一个表达式（那里是 private，
                // 所以在这里按注释里写的定义重算一次；`PlanetSurfaceRecipeTest` 用高度值反查校验）。
                metersPerNormalizedUnit = amplitudeM / (PEAK_SIGMAS * SurfaceTerrain.reliefSigmaMeters),
                // 海平面：途径有覆盖值就用它（真实 DEM 的零高程就是海平面），否则用外观配方
                seaLevel01 = seaLevel01Override ?: appearance.seaLevel,
                seaLevelM = SurfaceTerrain.seaLevelMeters,
                cloudCoverage = appearance.cloudCoverage,
                palette = padPalette(appearance),
                // 岩质 GPU 高度仍须对齐 CPU 地形；气体带纹与代理共用外观种子。
                seed = if (appearance.kind == SurfaceKind.GAS) body.appearanceSeed else body.seed,
                kind = appearance.kind,
                bandFrequency = appearance.bandFrequency,
                bandTurbulence = appearance.bandTurbulence,
                stormStrength = appearance.stormStrength,
                hasAtmosphere = body.hasAtmosphere,
                // V1（2026-11-27）：云带高度与臭氧柱都来自同一份大气剖面，不再让着色器
                // 自己去猜地球常数（火星 15–25 km / 金星 45–70 km 的云曾全被画在 2–13 km）。
                cloudDeck = CloudDeck.of(atmosphere),
                sunHalfAngleDeg = sunHalfAngleDeg,
                ozoneTau =
                    DoubleVec3(
                        atmosphere.tauOzoneRgb[0],
                        atmosphere.tauOzoneRgb[1],
                        atmosphere.tauOzoneRgb[2],
                    ),
                // 外圈强度与内部大气色分开，低气柱的天空不能生成和浓霾一样厚的边。
                limbStrength = if (body.hasAtmosphere) body.scattering?.strength ?: 1f else 0f,
                surfaceStyle = body.surface?.style,
                hazeColor =
                    GroundSkyPalette.daySkyOf(body).let {
                        PaletteColor(it.red.toDouble(), it.green.toDouble(), it.blue.toDouble())
                    },
            )
        }

        /** 3σ 覆盖高斯分布 99.7% 的样本（与 `TerrainHeightField.PEAK_SIGMAS` 同一个数）。 */
        private const val PEAK_SIGMAS = 3.0

        /**
         * 把外观色板补齐 / 截断到 [PALETTE_SLOTS] 段。
         *
         * 色板少于 5 段时复制最后一段：着色器的 `psBiome` 按 5 段写死，
         * 少一段会读到未初始化的端口（`.usda` 里端口必须有值，运行时就只能给常数）。
         * 多于 5 段时丢掉末尾 —— 当前所有预置都是 5 段，这条只是兜底。
         */
        private fun padPalette(appearance: PlanetAppearance): List<PaletteColor> {
            val source = appearance.palette.map { PaletteColor(it.r, it.g, it.b) }
            if (source.isEmpty()) {
                return List(PALETTE_SLOTS) { PaletteColor(0.5, 0.5, 0.5) }
            }
            val padded = source.take(PALETTE_SLOTS).toMutableList()
            while (padded.size < PALETTE_SLOTS) padded.add(padded.last())
            return padded
        }
    }
}

/**
 * 色板的一段（线性光，0–1）。
 *
 * 单独定义而不是复用 `celestial.color.LinearColor`：那个类是双精度的领域类型，
 * 而着色器端口是 float32，转换点放在适配层更容易看出"精度在哪里丢的"。
 *
 * @param red 红（线性光，0–1）
 * @param green 绿（线性光，0–1）
 * @param blue 蓝（线性光，0–1）
 */
data class PaletteColor(val red: Double, val green: Double, val blue: Double)
