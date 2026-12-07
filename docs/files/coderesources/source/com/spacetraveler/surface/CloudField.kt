package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudLatitudeBands
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.PoleGuard
import com.spacetraveler.planet.BodyScale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 云的**分级细节场**：三层结构叠出来的"越近越细"。
 *
 * ## 为什么要有这个文件（而不是继续在两版着色器里各写一套）
 *
 * 云现在被四条路径画：T1 球面代理（CPU 顶点色）、T2 CPU 光栅、T2 GPU 窗面、
 * T3 贴地天空穹顶。它们以前各用一套噪声（频率 1.4–3.4 / 8.5 / 20 / 2D 仰角方位），
 * 所以换带时云的位置会整体换一次图案。这个对象是**唯一的云场定义**：
 * 同一套频带、同一个种子派生、同一组阈值，四条路径只负责把自己的输入喂进来。
 *
 * ## 三层结构
 *
 * | 层 | 世界尺度（以 R=1 为单位） | 什么时候出现 | 作用 |
 * | --- | --- | --- | --- |
 * | 包络 [BAND_SCALES]`[0]` = 6.0（球面 1/6 弧度一格 ≈ 1 060 km） | 永远 | 云系 / 云块落在哪里（云系尺度） |
 * | 中层 `[1]` = 85 | 该带在屏上 ≥ 4 px | 云系内部撕开缝隙，出现"云块"而不是一整片 |
 * | 细带 `[2..4]` = 850 / 8500 / 85000 | 该带在屏上 ≥ 4 px | **云颗粒**：每格一个圆团，视觉上就是粒子点云 |
 *
 * 包络自己不是"一个频率的噪声"，而是**域扭曲 + 6 层倍频**（[ENVELOPE_OCTAVES]）：
 * 1 060 / 530 / 265 / 132 / 66 / 33 km。位移场（[WARP_STRENGTH]）把这几层的等值面揉成
 * 旋涡与云带 —— 单靠各向同性的值噪声，外部观察视角下云是"一团团糊斑"，没有方向感。
 * 这是照 `E:\pico\labs\pre_dev_celestial_lab`（`PlanetSurfaceShader` / `ValueNoise3.warp`）
 * 的做法重写的（2026-11-21，见 docs/changes/）；2026-12-05 按轨道视角的架崖实测
 * 把基频从 2.35 收到 6.0、层数 5 → 6（参考 `ZyFou/ProceduralPlanets` 的多尺度云场）。
 *
 * 关键量是「这一带的格子在这个视距下有几个像素」：
 *
 * ```
 * cellPx = radiusM / (bandScale × footprintM)
 * ```
 *
 * 推导：噪声采样坐标是 `方向 × scale`，所以一格对应 `1/scale` **弧度**；
 * 天体表面上 `1` 弧度 ≈ `radiusM` 米，而一个像素覆盖 `footprintM` 米 --
 * 于是 `cellPx = (radiusM / scale) / footprintM`，与云壳高度无关（壳上半径与像素足迹同比放大）。
 *
 * ## 为什么是「固定世界尺度 + 按像素淡入」而不是「格子恒定 8 像素」
 *
 * 后者会让云永远只有 8 像素的颗粒，飞船一动整片云就"流光溢彩"地重新洗牌
 * （等价于把噪声坐标锚在屏幕上）。固定世界尺度保证同一朵云在世界里不动，
 * 靠近只是让**更细的那一档**从 0 像素涨到可分辨 -- 与地形 15 个频带
 * （`SurfaceTerrain` + `detailWeightForTexel`）是同一种做法。
 *
 * ## 与 GLSL 的对应
 *
 * `editor-asset/src/main/res3d/probe/Sources/Assets/planetSurface.glsl` 与
 * `planetSurfaceLite.glsl` 的 `psCloud*` 函数逐条镜像本文件的常量与公式；
 * 噪声核同为 `ValueNoise3`（GLSL 侧是 `psHash3` / `psValueNoise` / `psFbm` 的逐位移植）。
 * 包络的域扭曲与多层倍频见 `psCloudWarp` / `psCloudEnvelope`（lite 版的噪声核是 32 位
 * 便宜版，所以只保证常量与公式结构一致，不保证逐像素同值）。
 * **改常量必须两边一起改**，`CloudFieldParityTest` 会核对 GLSL 文本里的数字。
 */
object CloudField {

    // ─── 云壳（同心球） ────────────────────────────────────────────────────

    /**
     * 云壳高度（米，相对天体**平均半径**），从低到高。
     *
     * 为什么是这四层：低云 2 km（层云 / 雾霭，贴近地表的那层细节）、
     * 6 km 主积云、9 km 中高云、13 km 卷云。2 km 与 9 km 是 T2 才开始明显可见的
     * **补层**——远处它们与 6 km 壳的视差不到 1 像素（`11 km / 985 km ≈ 0.01 rad` 量级的千分之一）。
     */
    val SHELL_ALTITUDES_M: DoubleArray = doubleArrayOf(2_000.0, 6_000.0, 9_000.0, 13_000.0)

    /** 各壳的不透明度上限（0–1）。低层更厚、卷云最薄。 */
    val SHELL_ALPHA_MAX: DoubleArray = doubleArrayOf(0.42, 0.92, 0.62, 0.34)

    /** 各壳背光侧的亮度系数：云底灰、云顶亮，给"上下两层"提供明暗差。 */
    val SHELL_BASE_BRIGHT: DoubleArray = doubleArrayOf(0.48, 0.55, 0.68, 0.78)

    /**
     * 云边缘软过渡宽度（噪声值域单位）。
     *
     * 0.06 ≈ **0.4σ**：包络场现在是 6.0 档 + 6 层倍频（gain 0.58），σ ≈ 0.15
     * （旧 2.35 档 + 5 层是 0.118；层数与 gain 变过就必须重算，见下）。
     * 旧值 0.22 在 σ≈0.09 的场上等于 2.4σ，云与晴空之间铺开几百像素的渐变，
     * 整扇窗因此糊成一块淡蓝板（2026-11-19 实测：`density/envelope` 在 52 px 格子上
     * 恒为 0.85，sRGB 空间显示成 0.93，看起来"到处都有云"）。
     *
     * 换包络层数时必须重算这一条（层数变 ⇒ σ 变 ⇒ 同一个软边宽度对应不同的云边硬度）。
     */
    const val EDGE_SOFTNESS: Double = 0.06

    /** 云影压暗地表的比例（0 = 无影，1 = 全黑）。 */
    const val SHADOW_STRENGTH: Double = 0.34

    // 2026-11-28：旧的 `SHADOW_COVERAGE_FACTOR = 0.80`（影子只算最低那层的一部分天）已删。
    // 云影改成与可见云同一个 `coverage` 的太阳方向光程（[Sampler.sunTransmittance]），
    // 再乘一个固定系数会让影子与画出来的云对不上。

    /**
     * 补层（2 km / 9 km）的视差门槛：与**最近的主层**高度差在屏上要有几个像素。
     *
     * 主层是 6 km 与 13 km（T2 之前的既有两层）。补层与主层的高度差 4 km / 3 km，
     * 在 985 km 视距、260 m 足迹下是 15 / 11 个像素 —— 视差看得出来，所以一进 T2 就全开。
     * 这条门槛只防"极高空 / 极大足迹"把四层压成一层（那时补层权重退到 0）。
     */
    const val SHELL_GAP_PRESENCE_MIN_PX: Double = 2.0

    /** 补层权重满值处（像素）。见 [SHELL_GAP_PRESENCE_MIN_PX]。 */
    const val SHELL_GAP_PRESENCE_FULL_PX: Double = 6.0

    // ─── 云频带 ───────────────────────────────────────────────────────────

    /**
     * 云细节频带：单位方向上的噪声频率，`1/scale` 就是一格的角径。
     *
     * 包络 `[0]` = **6.0**（≈1 060 km 一格，云系尺度）。2026-12-05 由 2.35 改来：
     * 2 715 km 一格比整片盘面（12° 半角 ≈ 2 400 km）还大，盘面里只有**一个**包络值，
     * 云量阈值整片同时跨过 ⇒ 云要么全没有要么全铺满（见 [ENVELOPE_OCTAVES] 的实测）。
     * 1 060 km 让盘面容下约 2.3 格，配合 6 层倍频（1 060 → 33 km）才有云系形态。
     *
     * 旧值 22（≈290 km）的问题是另一头：没有更大的尺度托底，云看起来像"撒了一把白斑"。
     *
     * 之后每档 ×10，最长一口气到 8.5e4（地球上一格约 75 m）。
     * 再细一档（×10 = 8.5e5）的采样坐标在 float32 上 ulp 涨到 0.06 格，会闪，
     * 所以最高到 8.5e4 —— 而 75 m 一格在 T2 末段（24 km 高、6 m 足迹）已有 12 像素，
     * 够用。
     */
    val BAND_SCALES: DoubleArray = doubleArrayOf(6.0, 85.0, 850.0, 8_500.0, 85_000.0)

    /** 频带出现门槛：格子小于 1.5 像素完全不参与（避免摩尔纹）。 */
    const val BAND_PRESENCE_MIN_PX: Double = 1.5

    /** 频带满权重处（像素）：4 像素起该档视为"看得清"。 */
    const val BAND_PRESENCE_FULL_PX: Double = 4.0

    /** 颗粒量化的起点（像素）：3 像素以下已经小于一个圆团，量化没有意义。 */
    const val BAND_PARTICLE_FULL_PX: Double = 3.0

    /** 颗粒量化的退场起点（像素）：超过 24 像素时一格已经很大，再画圆点就像波点布。 */
    const val BAND_PARTICLE_FADE_PX: Double = 24.0

    /** 颗粒量化完全退场处（像素）：56 像素以外回到连续云体（体积感）。 */
    const val BAND_PARTICLE_GONE_PX: Double = 56.0

    /**
     * 云团遮罩的**噪声低阈值**（值噪声 0–1）：低于它完全透明。
     *
     * 2026-11-21 起遮罩不再是"单格一个圆团"，而是**跨格连续**的三维值噪声阈值
     * （[BUG-0156](../docs/bugs/BUG-0156-cloud-edge-polygon-cell-aliasing.md) 根因 A）：
     * 圆团半径 0.60–0.95 大于半格宽 0.5，又不跨格求值，格界面上的遮罩从 1 硬跳到 0，
     * 云的轮廓就是"被立方格裁掉的球"——屏幕上是一段段长直线。
     *
     * 两个阈值按**保持旧观感的统计量**定（`.tmp-shots/_puff_tune.py` 用同一份哈希复算
     * 20 万个方向）：均值 0.721、晴空（遮罩 < 0.05）17.3%，与旧圆团遮罩的 0.72 / 17.5% 对齐。
     * 与两份 GLSL 的 `PS_CLOUD_PUFF_NOISE_LOW` 同值（`CloudFieldParityTest` 锁）。
     */
    const val PUFF_NOISE_LOW: Double = 0.27

    /** 云团遮罩的**噪声高阈值**：高于它满密度。与 `PS_CLOUD_PUFF_NOISE_HIGH` 同值。 */
    const val PUFF_NOISE_HIGH: Double = 0.47

    // ─── 成片与风蚀（2026-12-05，T11）────────────────────────────────────

    /**
     * **决定"有没有云"的包络层数**（从最粗一层起算）。
     *
     * 为什么必须切分（实测依据）：整颗行星缩进窗里时（309 km 视距、足迹 4.5 km），
     * 旧实现把 6 层倍频一起过阈值。最细那一层（≈33 km 一格 ≈ 7 像素）于是也在
     * 决定"这一段是不是云" —— 画面读成"一堆 7 像素的小块叠加"，而不是成片的云系。
     * 只用前 3 层（1 060 / 530 / 265 km）过阈值，云系的连通尺度就落在
     * **几百像素**（≈ 1 000 km）这一档；后 3 层改为只调制浓淡（见 [DETAIL_FLOOR]）。
     *
     * 为什么是 3：这 3 层里最细的一层在 4.5 km 足迹下约 59 像素，远大于
     * [BAND_PRESENCE_FULL_PX]；再少一层（2 层）云系边界会太"圆润"，
     * 风的痕迹就全被平均掉了（风蚀要挂在稍细的尺度上，见 [WIND_SHEAR_DIRECTION_UNITS]）。
     *
     * **2026-12-05 晚间回退**：一度改成 4 层（加 132 km 那层）想让近距离云体更有结构，
     * 但负责人实测「体积云效果更差」—— 第 4 层在体积步进里被 8 步的粗采样放大成
     * 一块块的浓淡台阶，比"柔和"更难看。已回退到 3 层，不要再往回加。
     */
    const val ENVELOPE_PRESENCE_OCTAVES: Int = 3

    /**
     * 云系边界的软边宽度（包络值 0–1）：0.16 ≈ 最粗层标准差的 0.6 倍。
     *
     * 旧值 0.06 是给"6 层全开"的包络配的（那个场的逐点方差更大，软边窄一点才不糊）；
     * 现在只剩 3 层，同样的 0.06 会让边界变成一条硬线 —— 云的轮廓读成"剪出来的纸片"。
     *
     * **2026-12-05 晚间回退**：一度收到 0.07（配 4 层 Presence），体积云实测更差，
     * 已随 Presence 一起回退到 0.12。两者必须成对，单独收窄会把体积云的边缘切成硬边。
     */
    const val PRESENCE_EDGE_SOFTNESS: Double = 0.12

    /**
     * 细结构（后 3 层）在云内能压到的最低浓淡（0 = 可以把云压空）。
     *
     * 0.50：只让细结构**调制**浓淡，不允许它决定"有没有云"——
     * 这是"成片但有层次"与"碎成小块"的分界线。取 0 就是旧行为（会碎），
     * 取 1 则完全没有内部纹理（一整块平板）。
     *
     * **2026-12-05 晚间回退**：一度降到 0.38 想加内部层次，但体积云在 8 步粗采样下
     * 变成明暗台阶（负责人实测「更差」）。0.50 时云内明暗差约 2:1，体积步进里足够平顺。
     */
    const val DETAIL_FLOOR: Double = 0.50

    /** 细结构映射的噪声低阈值：低于它取 [DETAIL_FLOOR]（最薄处）。 */
    const val DETAIL_LOW: Double = 0.30

    /** 细结构映射的噪声高阈值：高于它取满浓淡。 */
    const val DETAIL_HIGH: Double = 0.55

    /**
     * 细结构映射后的**平均值**：给不看细节的路径（T1 顶点色代理）换算云量用。
     *
     * 值噪声的均值是 0.5，落在 [DETAIL_LOW]–[DETAIL_HIGH] 正中，
     * 于是 `DETAIL_FLOOR + (1 − DETAIL_FLOOR) × 0.5` 就是平均浓淡（≈0.72）。
     * 不换算会让 T1 → T2 换带时云量跳一次。
     */
    const val DETAIL_MEAN_SHARE: Double = 0.5

    /**
     * 风切位移的方向单位幅度（1 个方向单位 ≈ 天体半径 6 371 km）。
     *
     * 0.02 ≈ 127 km：位移由中层噪声（85 档，≈75 km 一格）决定，
     * 于是相邻一格之间的横向错开 ≈ 一格宽 ⇒ 云块被**沿东向**拉成丝状，
     * 边缘出现"被风吹斜"的撕口。这是"风蚀痕迹"的来源，不是另加一层纹理。
     *
     * 太大（> 0.05）时位移本身就超过云系尺度，云会被揉乱；太小（< 0.008）看不出方向性。
     *
     * **2026-12-05 晚间回退**：一度提到 0.045（≈287 km），体积云被拉成糊状条带、
     * 细部全被抹平（负责人实测「更差」）。回退到 0.02：丝条还在，但体积步进还能读出云体。
     */
    const val WIND_SHEAR_DIRECTION_UNITS: Double = 0.02

    /**
     * 细带云团遮罩能压到的最低浓淡：云团之间不再直接乘成 0。
     *
     * 旧行为 `density *= puff` 在全权重处把云切成一颗颗独立的团块 —— 近距离看就是
     * "全是小块叠加"。0.25 让云团成为**成片云体上的凸起**，而不是彼此断开的珠子。
     */
    const val PUFF_ERODE_MIN: Double = 0.25

    // ─── 体积云（raymarch）────────────────────────────────────────────────

    /**
     * 体积云带的**下沿**高度（米，相对平均半径）：最低那层云壳的高度。
     *
     * 与 [SHELL_ALTITUDES_M] 的第一项同值 —— 体积版与球壳版必须覆盖同一个高度区间，
     * 否则换绘制路径时云会整体升高 / 降低（用户看得到的一次跳变）。
     */
    val VOLUME_BASE_ALTITUDE_M: Double get() = SHELL_ALTITUDES_M.first()

    /** 体积云带的**上沿**高度（米）：最高那层云壳的高度。 */
    val VOLUME_TOP_ALTITUDE_M: Double get() = SHELL_ALTITUDES_M.last()

    /**
     * 单个云层的垂直高斯半宽（米）。
     *
     * 球壳版把每层云压成一张无限薄的球面；体积版要把这四层摊成有厚度的云体。
     * 1.2 km 的依据：地球积云的单层厚度量级（1–2 km），且四层（2 / 6 / 9 / 13 km）
     * 之间至少隔 2.1 个半宽，相邻层不会糊成一条连续厚板。
     */
    const val VOLUME_LOBE_HALF_WIDTH_M: Double = 1_200.0

    /** 云带上下沿的软起落厚度（米）：避免"云底是一块薄板"的硬边。 */
    const val VOLUME_EDGE_RAMP_M: Double = 600.0

    /**
     * 云体的**消光系数**（每米）：`光学厚度 = 密度 × 距离 × 本值`。
     *
     * 1/2000 的依据：垂直穿过整条云带（四层剖面之和的积分 ≈ 4.5 km）在满密度处
     * 给出 `tau ≈ 2.25`、透过率 ≈ 0.11 —— 与球壳版"6 km 层 alpha 0.92"的浓淡同档。
     * 调这一个数就能整体改云的厚薄；`CloudFieldVolumeTest` 锁住它的上下限。
     */
    const val EXTINCTION_PER_M: Double = 1.0 / 2_000.0

    /**
     * 单次步进的最大视线长度（米）。
     *
     * 掠射（贴着云带切线看）时视线在带内的长度可以到几百公里：不限长就要么步数爆炸、
     * 要么单步长度到几十公里（云全被一步吃掉）。120 km 处透过率已经饱和
     * （`exp(−120 km × 1/2000) ≈ 0`），截断不影响观感。
     */
    const val MARCH_MAX_LENGTH_M: Double = 120_000.0

    /**
     * 太阳方向的**自阴影**步长（米）。
     *
     * 只用来给云体"云顶亮、云底暗"的立体感，不需要精确：三步跨 3.6 km，
     * 正好是主积云层的量级。与 GLSL `PS_CLOUD_LIGHT_STEP_M` 同值。
     */
    const val LIGHT_STEP_M: Double = 1_200.0

    /**
     * CPU 光栅档的**云影**光程步数。
     *
     * GPU 两档是 3 / 2 步（`CloudLayer.LIGHT_STEPS_FULL/LITE`，自阴影与云影共用同一段代码），
     * CPU 光栅档每像素已经付了 5 步视线积分，再付 3 步影子会把那条降级路拖得更慢，
     * 所以取 2 步 —— 影子因此比 GPU 档略淡，这是**降级档接受的差异**，不是缺陷。
     * 几何（偏移方向）两档一致，不会出现"CPU 影子在云下、GPU 影子在背光侧"的切换跳变。
     */
    const val SHADOW_STEPS_CPU: Int = 2

    /**
     * 顶点色路径（T1 球面代理 / 贴地云穹顶）的**面积平均半径系数**。
     *
     * 顶点间距对应一个角度，顶点色应当代表该角度内的**平均**云密度而不是单点采样 ——
     * 与地形"带限高度"同一条理由（单点采样在 4.3° 间距上采 2 700 km 的云系 = 花斑）。
     * 0.5 = 取半径为半个顶点间距的圆盘；见 [Sampler.proxyDensity]。
     */
    const val PROXY_AVERAGE_RADIUS_FACTOR: Double = 0.5

    /**
     * 顶点色路径的**平均采样点数**（中心 + 4 个方位）。
     *
     * 5 点在 10k 顶点上是 5 万次包络采样，建一次网格约几毫秒；再多就只是在
     * 平滑一个本来就要被三角形插值糊掉的量。
     */
    const val PROXY_AVERAGE_SAMPLES: Int = 5

    /**
     * **低分辨率表达**（T0 圆面贴图 / T1 球面代理顶点色 / 贴地云穹顶）的云最大混入比例。
     *
     * 0.72：比 T2 体积云的满不透明度略淡，于是 12° 交接时观感是"云变清楚"而不是"云变亮"。
     *
     * **必须是同一个数**：T0 圆面（`universe/BodyImpostorTexture`）与 T1 顶点色
     * （`surface/SphereProxy`）都读它。两边取不同的值会让 12° 交接处整颗星球的云量
     * 跳一次 —— 这正是 [BUG-0156](../docs/bugs/BUG-0156-cloud-edge-polygon-cell-aliasing.md)
     * 复现 #4 里"远看没云 → 靠近突变"的一半来源（另一半是 T0 以前根本不画云）。
     */
    const val LOW_RES_CLOUD_ALPHA: Double = 0.72

    // ─── 种子 ─────────────────────────────────────────────────────────────

    /** 云域 64 位种子的**高 32 位**，与 GLSL `uvec2(0x51ED270B, 0x9E3779B9)` 的 `.x` 一致。 */
    const val CLOUD_DOMAIN_HI: Long = 0x51ED270B

    /** 云域 64 位种子的**低 32 位**，与 GLSL 同一处的 `.y` 一致。 */
    const val CLOUD_DOMAIN_LO: Long = 0x9E3779B9

    /**
     * 包络带的倍频层数：**6**（1 060 / 530 / 265 / 132 / 66 / 33 km）。
     *
     * 2026-12-05 由 5 层改为 6 层，依据是**轨道视角的实测塌陷**：旧的 5 层
     * （2 715 → 170 km）里，第 2 层起振幅只剩 0.25 / 0.125…，整片盘面（地球 12° 半角
     * ≈ 2 400 km）实际只由第一层（2 715 km）一个值支配，于是
     * `cloud coverage 0.0…0.5` 与 `0.6…1.0` 两组帧**逐像素相同**（两组之间是悬崖）：
     * 阈值整片盘面同时跨过，云要么全没有、要么全铺满（实测云像素占比 1.7% → 81.8%）。
     *
     * 参考实现（`ZyFou/ProceduralPlanets` 的 `cloudsV2` / `leoawen` 的体积云）都把
     * 覆盖场做成**多尺度可分**的：大尺度决定"哪片天是阴的"，中尺度（100–400 km）
     * 决定"云系长什么样"。盘面里必须容得下 2–4 个中尺度格，视觉上才有云系而不是一块板。
     *
     * 代价：每步进一次多 1 次噪声采样（5 → 6）。所以 [Sampler] 里把**域扭曲**提到
     * 每个像素只算一次（见 [WARP_OCTAVES]），步进内不再重算位移场。
     */
    const val ENVELOPE_OCTAVES: Int = 6

    /**
     * 包络每层的振幅衰减（与 `ValueNoise3.fbm` 的 gain 同值）。
     *
     * 2026-12-05 由 0.5 改为 0.58：0.5 时第 3 层起振幅 ≤ 0.25，盘面尺度看不出结构；
     * 0.58 让 265 km / 132 km 两层仍带 0.34 / 0.20 的振幅，云系边缘才有"团块"轮廓。
     */
    const val ENVELOPE_OCTAVE_GAIN: Double = 0.58

    /**
     * 包络每层采样坐标的偏移量（与 `ValueNoise3.fbm` 的 `octave * 17.13` 同值）。
     *
     * 不能省：不加偏移时所有层在原点附近共享同一套格点相位，云团会沿三轴对齐。
     * 与两份 GLSL 的 `PS_CLOUD_ENVELOPE_OCTAVE_OFFSET` 同值（`CloudFieldParityTest` 锁）。
     */
    const val ENVELOPE_OCTAVE_OFFSET: Double = 17.13

    /**
     * 包络的**域扭曲强度**（单位：包络基础格，即 1/2.35 弧度）。
     *
     * 0.6 时代入 `ValueNoise3.warp` 的位移量是 `±0.6 × 2 × 0.39 rad ≈ ±0.47 rad`
     * （正负各 0.6 格）—— 约 3 000 km，与最大一层云系的尺度同档：
     * 于是等值面被推出旋涡与云带，而不是各向同性的糊斑。
     * 与 lab 参考 `PlanetSurfaceShader` 的 `warp(strength = 0.6)` 同值。
     *
     * 与两份 GLSL 的 `PS_CLOUD_WARP_STRENGTH` 同值（`CloudFieldParityTest` 锁）。
     */
    const val WARP_STRENGTH: Double = 0.6

    /**
     * 域扭曲自身的层数（2）。比包络少是有意的：位移场只需要大尺度骨架，
     * 多加一层只是把大旋涡揉成细噪声，而且每层都是 3 次噪声（三轴各一次）。
     * 与两份 GLSL 的 `PS_CLOUD_WARP_OCTAVES` 同值（`CloudFieldParityTest` 锁）。
     */
    const val WARP_OCTAVES: Int = 2

    /** 中层带的八度数。 */
    const val CLUSTER_OCTAVES: Int = 2

    /**
     * 中层侵蚀的下限（乘子）。
     *
     * 侵蚀是"把云系撕出缝隙"的唯一手段，所以它必须能压到接近 0：
     * 0.30 在 85 档（30–500 px 的云块）上给出可见的云缝。
     * 旧值 0.55 配合 0.55 的幅度只有 0.55–1.10，压不出晴空。
     */
    const val CLUSTER_EROSION_MIN: Double = 0.30

    /** 中层侵蚀的幅度：乘子 = MIN + GAIN × smoothstep(…)，范围 0.30–1.00。 */
    const val CLUSTER_EROSION_GAIN: Double = 0.70

    /**
     * 中层侵蚀的噪声区间：低于 LOW 压到最狠、高于 HIGH 回到 1.00。
     *
     * **上限必须是 1.00**：旧值 1.10 会把包络 / 细带压出来的对比度原样抵回去，
     * 这是 BUG-0136 根因 B 的原文（"中层侵蚀的放大最高 1.10"）。
     */
    const val CLUSTER_EROSION_NOISE_LOW: Double = 0.30

    /** 见 [CLUSTER_EROSION_NOISE_LOW]。 */
    const val CLUSTER_EROSION_NOISE_HIGH: Double = 0.80

    /**
     * "实心云核"从哪个足迹开始生效（米）。
     *
     * 近景（贴地 / T2 主用区，足迹 < 800 m）**必须保持** `density × κ` 的老写法：
     * 那里体积步进会沿射线累积好几层，单层密度本就有浓淡，再填实会把云压成整片白板
     * （单测 `密度 > 0.6 的占比` 实测 28.8%，门槛 15%）。
     */
    const val CORE_FILL_RAMP_NEAR_M: Double = 800.0

    /**
     * "实心云核"满档处的足迹（米）：3 000 km 轨道（18 482 m/px）早已满档。
     *
     * 为什么远景要单独一条规则：整颗行星缩进窗里时，一片云在屏幕上只剩几个像素，
     * 射线穿过云带的采样数被压到 1–2 个，单层密度**就是**屏幕上那个像素的不透明度。
     * 这时"密度 0.5"画出来就是掺了洋面颜色的灰白，而真地球的积云是**实心亮核**
     * （2026-11-21 实测：实心比例 2.6%、中间 40.9%、均值 0.217 ⇒ 用户说的"糊斑"）。
     */
    const val CORE_FILL_RAMP_FULL_M: Double = 4_000.0

    /** 云色：白，但往大气散射色拉一截 —— 火星的尘云是暖白，不是地球那种纯白。 */
    const val CLOUD_WHITE_R: Double = 0.94
    const val CLOUD_WHITE_G: Double = 0.95
    const val CLOUD_WHITE_B: Double = 0.97

    /** 云色向散射色混合的比例。 */
    const val HAZE_MIX: Double = 0.35

    /** 散射色放大与抬升（`haze × 1.5 + 0.25`），让小行星的暗天空也能给出可见的云。 */
    const val HAZE_GAIN: Double = 1.5
    const val HAZE_LIFT: Double = 0.25

    /** 晴空阈值上限：云量 0 时阈值 1.0（永不出云），但夹到 0.98 避免除零式硬边。 */
    const val CLOUD_CLEAR_THRESHOLD_MAX: Double = 0.98

    // ─── 云的形状核（2026-11-27，参考 Petalwake 的密度场结构） ────────────────
    //
    // 来源：`github.com/jjcm/petalwake` 的 `src/world/clouds.js`（MIT）。
    // 只借**方法**（反相 worley + 每格塔高 + 垂直剖面收顶），常量按本项目云带
    // （2–13 km）与"输出线性色、无后处理"重新标定，不是照抄它的数值。

    /**
     * 云塔高度噪声的格尺度（米）：一格 3.4 km。
     *
     * 为什么是这个量级：它要落在"云团"与"云块"之间 —— 比 850 档（≈7.5 km）细一档，
     * 比 8 500 档（≈750 m）粗一档。太粗会变成"整片云一起高"，太细则每个顶点一个高度。
     */
    const val TOWER_CELL_M: Double = 3_400.0

    /**
     * 塔高下限占云带厚度的比例：`0.24 × (13 − 2) km + 2 km ≈ 4.6 km`。
     *
     * 低于它，低层云（2 km）也还完整；高于它，云塔才有可见的起伏。
     */
    const val TOWER_TOP_SHARE_MIN: Double = 0.24

    /** 塔顶软边厚度（米）：云塔顶部在 800 m 内收到 0，避免"被刀切平的顶"。 */
    const val TOWER_TOP_SOFT_M: Double = 800.0

    // ─── 柱体与"按覆盖定塔高"（2026-12-05，T9）──────────────────────────────
    //
    // 为什么要有这一组：四层高斯在 2/6/9/13 km 上各是一张厚 1.2 km 的薄片，
    // 而带边软起落（600 m）把 2 km 与 13 km 两层直接乘成 0 —— 实际只剩 6 km 与 9 km
    // 两片，中间 7.5 km 处的密度只剩 8%。画面上读成"两块平云板"，不是积云。
    // 参考 `ZyFou/ProceduralPlanets`（`prof = smoothstep(0, 0.07, hf) × (1 − smoothstep(topH·0.45, topH, hf))`，
    // 见 `src/engine/surfaceGLSL.js` 的 `cloudV2Density`）与
    // `leoawen/volumetric_cloud_atmosphere_scattering`（`localCloudHeight = max × pow(mapCoverage, curve)`，
    // 见其 `index.html` 的 `sampleCloud`）：真实积云是**一根连续的柱**，
    // 且**密的地方长得高、稀的地方被压扁**。

    /**
     * 连续柱体从云底起满所占的厚度比例：`0.06 × 11 km ≈ 660 m`。
     *
     * 与带边软起落（600 m）同量级：柱体和剖面的底边必须在同一段高度里起落，
     * 否则云底会出现第二道折线。
     */
    const val BODY_BASE_RAMP_SHARE: Double = 0.06

    /**
     * 连续柱体开始上收的厚度比例：`0.62 × 11 km ≈ 8.8 km`。
     *
     * 0.62 ≈ 9 km 层的位置：柱体撑住 6–9 km 这一段，让上层薄片有"底下的身体"。
     */
    const val BODY_TOP_START_SHARE: Double = 0.62

    /**
     * 柱体中段的密度（相对满密度）。
     *
     * 0.62 取主积云层 alpha（0.92）的 2/3：柱体只负责"不要漏空"，
     * 浓淡的层次仍由四层高斯的峰值给（否则柱体会把 alpha 层次抹平）。
     */
    const val BODY_SHARE: Double = 0.0

    /**
     * "这一列有多密"到塔高的下限：形状值低于它就按 [TOWER_TOP_SHARE_MIN] 压扁。
     *
     * 形状值（`shapeDensity`）在云边缘是 0–0.4，云心是 0.8–1.0。
     * 0.35 ≈ 云体真正立起来的位置（低于它就是侵蚀削过的薄边）。
     */
    const val TOWER_CORE_LOW: Double = 0.35

    /** 形状值到这个高度就长到满塔高（1.0 = 云带顶）。 */
    const val TOWER_CORE_HIGH: Double = 0.95

    /**
     * 塔高由"这一列多密"决定的比例（其余由塔高噪声决定）。
     *
     * 0.75：主判据是密度（积云的"密处成塔"），保留 1/4 噪声当作同一片云里的
     * 高度抖动 —— 纯密度会让同一片云的所有列顶在一条等值线上，看起来像被削平。
     */
    const val TOWER_COVERAGE_MIX: Double = 0.75

    /** 塔高噪声的独立层号：与四层壳共用 [shellSeed] 的混洗链，但不与任何一层重合。 */
    const val TOWER_SEED_LAYER: Int = 4

    /**
     * 反相 worley 在云团遮罩里的权重（0 = 旧的值噪声，1 = 纯 worley）。
     *
     * 0.32 是"形状"与"不破坏现有云量"之间的折中：值噪声保证云系的低频走向，
     * worley 只把云块**内部**改成圆润凸起。1.0 会让云的分布整片换掉（换带时看得见）。
     *
     * 为什么不是 0.55（2026-11-27 实测）：反相 worley 经 `smoothstep` 之后的均值明显低于
     * 值噪声遮罩，混 0.55 会把 `密度/包络` 中位数从约 0.44 压到 0.254 —— 低于
     * `CloudFieldParityTest` 的 0.30 下限，云会整体变稀（BUG-0136 的回归形态）。
     * 0.32 时实测中位数回到 0.33 附近，形状核仍然可见。
     */
    const val WORLEY_WEIGHT: Double = 0.32

    /** worley 遮罩的下阈值：反相 worley 的分布与值噪声不同，不能沿用值噪声那对阈值。 */
    const val WORLEY_LOW: Double = 0.16

    /** worley 遮罩的上阈值：见 [WORLEY_LOW]。 */
    const val WORLEY_HIGH: Double = 0.58

    // ─── 云的受光模型（2026-11-27） ──────────────────────────────────────────
    //
    // 旧式 `0.30 + 0.70·T` 只有一个透射项，厚云顶最多 0.62、云底一律 0.30 的灰。
    // 下面三项分开：多散射（厚处的下限）、高度环境光（底蓝紫、顶亮白）、相位（银边）。
    // 方法出处同 Petalwake；多次散射近似的口径同 Hillaire 2020。

    /** 多散射下限：厚处按 `0.62 × T^0.22` 衰减，而不是直接归零。 */
    const val MULTI_SCATTER_FLOOR: Double = 0.62

    /** 多散射衰减指数：0.22 让 T=0.05 时仍有 0.32，而不是 0.05。 */
    const val MULTI_SCATTER_DECAY: Double = 0.22

    /** 前向散射 HG 的 g：0.8 = 强前向，靠近太阳的云边会被提亮。 */
    const val HG_G_FORWARD: Double = 0.80

    /** 后向散射 HG 的 g：−0.3 = 弱后向，给背光面一点轮廓。 */
    const val HG_G_BACK: Double = -0.30

    /** 相位的常数底：三叶相位在无前向 / 后向时的基准。 */
    const val PHASE_BASE: Double = 0.74

    /** 前向叶权重。 */
    const val PHASE_FORWARD: Double = 2.30

    /** 后向叶权重。 */
    const val PHASE_BACK: Double = 0.50

    /**
     * 相位归一化基准：`mu = 0`（视线与太阳垂直）处的相位值。
     *
     * Petalwake 有 HDR + bloom + ACES，能把 9 倍的相位峰值吃掉；我们**输出线性色、无后处理**，
     * 所以必须把相位归一到 1 附近再夹上限，否则正对太阳的云会直接过曝。
     */
    const val PHASE_REFERENCE: Double = 0.79

    /** 相位下限：背光面不至于比旧实现更黑。 */
    const val PHASE_MIN: Double = 0.75

    /**
     * 相位上限：**1.35**，不是 Petalwake 的 9。
     *
     * 本项目输出线性色、没有 bloom / ACES 兜底，相位峰值直接乘到云色上；
     * 2.2 倍就会让 `CloudDomeShading` 的归一化亮度被 `coerceIn(0, 1)` 全部钳到 1.0
     * （2026-11-27 实测：`云底比云顶暗` 与 `云团明暗跨度` 两条锁同时变成"最暗 1.0 / 最亮 1.0"）。
     * 1.35 只保留"银边"这一档，配合多散射把云底抬起来，量级与旧实现（0.30–1.0）持平。
     */
    const val PHASE_MAX: Double = 1.35

    /** 环境光在云底（`hf = 0`）的相对亮度。 */
    const val AMBIENT_BOTTOM: Double = 0.55

    /** 环境光在云顶（`hf = 1`）的相对亮度。 */
    const val AMBIENT_TOP: Double = 1.00

    /** 云底的环境光蓝色偏置（天空散射偏蓝）：只加在蓝通道，量随 `1 − hf` 衰减。 */
    const val AMBIENT_BLUE_BIAS: Double = 0.18

    /** 太阳项在最终系数里的份额：与 [LIGHT_AMB_SHARE] 相加为 1。 */
    const val LIGHT_SUN_SHARE: Double = 0.62

    /** 环境项在最终系数里的份额。 */
    const val LIGHT_AMB_SHARE: Double = 0.38

    // ─── 云顶起伏（T10，2026-12-05） ──────────────────────────────────────

    /**
     * 朝太阳侧密度对比的分母下限（密度和）。
     *
     * 两边的密度和越接近 0，比值就越被噪声主导：薄雾边缘（密度 0.01 对 0.02）
     * 会算出 ±0.5 的"坡度"，画面上就是白云边缘一圈黑白噪点。0.12 让
     * "两边都低于 0.06 的云丝"基本不产生明暗（0.03 的差值只给出 0.2 的对比），
     * 而真正的云体（密度和 > 0.4）几乎不受影响。
     */
    const val TOP_SHADE_CONTRAST_EPS: Double = 0.12

    /**
     * 云顶明暗的幅度：受光系数乘 `1 + 本值 × 明暗增量`，夹在 `[1−本值, 1+本值]`。
     *
     * 0.55 的依据：正视轨道上 0.55 能把"云顶朝太阳的坡"与"背向太阳的坡"
     * 拉到约 1.55 : 0.45 的亮度比（≈3.4 倍），足以读成起伏；再大时
     * 假法线的噪声会读成脏点（不是起伏）。**这个值必须与 GLSL 同名常量逐值相同。**
     */
    const val TOP_SHADE_GAIN: Double = 0.55

    /**
     * 只给"还没被自己挡住"的那几层加云顶明暗（透射率门槛）。
     *
     * 云内部深处本来就是环境光主导，在那里叠假法线只会让体积读成"一堆球"；
     * 0.55 ≈ 前 1–3 个不透明步长，正是眼睛能看到的云顶。
     */
    const val TOP_SHADE_GATE: Double = 0.55

    /**
     * 求对比时的采样偏移 = 本值 × 像素足迹，并夹到 [{@link TOP_SHADE_MIN_OFFSET_M}] 以上。
     *
     * 按足迹取偏移是**带限**：比一个像素还细的起伏看不见，只会变成闪烁。
     * 2 个足迹：309 km 视距下 ≈ 9 km，正是积云影子的尺度（云高 5–10 km、太阳仰角 20–30°），
     * 比这更大的偏移（旧值 6 ≈ 27 km）会把几个云团平均掉，对比反而变小。
     */
    const val TOP_SHADE_OFFSET_FOOTPRINTS: Double = 2.0

    /** 求梯度时的最小采样偏移（米）：贴地时足迹很小，太小的偏移会把噪声当梯度。 */
    const val TOP_SHADE_MIN_OFFSET_M: Double = 120.0

    /**
     * 平地受光余弦的下限：`delta = 切向倾斜 / max(cos, 本值)`。
     *
     * 不设下限时，晨昏线附近（cos → 0）一点点坡度就会给出满幅明暗，白云边缘会烧成黑白条纹。
     * 0.25 ≈ 太阳仰角 14°，比这更低时本来就整片暗，不需要更长的对比度。
     */
    const val TOP_SHADE_MIN_SUN_NORMAL: Double = 0.25

    /**
     * 球壳版用密度近似透射率的系数：`T ≈ 1 − density × 0.6`。
     *
     * 为什么是 0.6：球壳路径没有朝太阳的步进（那是体积版才付得起的代价），
     * 但云色不能因此换一套。0.6 让 `density = 1` 的云顶落到 `T = 0.4`，
     * 与体积版在高云量下实测的 T 分布中位数接近（`BUG-0167` §18 的 4 层净 19 级那一轮）。
     */
    const val SHELL_DENSITY_TRANSMITTANCE_LOSS: Double = 0.6

    /**
     * 天体的云噪声种子：`bodySeed xor (CLOUD_DOMAIN_HI << 32 | CLOUD_DOMAIN_LO)`。
     *
     * 云必须与地形/色板用**不同**的种子，否则山脉与云系会长在同一处（一眼假）。
     * 与 GLSL 里 `psXor64(seed, uvec2(0x51ED270B, 0x9E3779B9))` 逐位相同。
     */
    fun cloudSeed(bodySeed: Long): Long =
        bodySeed xor ((CLOUD_DOMAIN_HI shl 32) or CLOUD_DOMAIN_LO)

    /**
     * 某一层壳的种子：与 GLSL `psXor64(cloudSeed, uvec2(layer + 1, 0x9E3779B9))` 一致。
     *
     * 每层一个种子才不会四层云位置完全重合（重合会让加层只变亮、不变厚）。
     */
    fun shellSeed(cloudSeed: Long, shellIndex: Int): Long =
        cloudSeed xor (((shellIndex + 1).toLong()) shl 32) xor CLOUD_DOMAIN_LO

    // ─── 分级权重（纯函数，单测的主要目标） ────────────────────────────────

    /**
     * 一个细节频带的一格在屏幕上占几个像素。
     *
     * @param bandScale 频带频率（[BAND_SCALES] 的一项）
     * @param radiusM 天体半径（米）
     * @param footprintM 一个像素覆盖的地表米数（米）；非正时返回 0（调用方会把它当"不可见"）
     */
    fun cellPixels(bandScale: Double, radiusM: Double, footprintM: Double): Double {
        if (bandScale <= 0.0 || radiusM <= 0.0 || footprintM <= 0.0) return 0.0
        return radiusM / (bandScale * footprintM)
    }

    /**
     * 频带的**出现权重**：1.5 像素以下不画，4 像素以上全权重。
     *
     * 这条是"细节逐渐加载"的连续量：同一档在接近过程中从 0 涨到 1，没有换档跳变。
     */
    fun presenceWeight(cellPx: Double): Double =
        smoothstep(BAND_PRESENCE_MIN_PX, BAND_PRESENCE_FULL_PX, cellPx)

    /**
     * 频带的**颗粒量化权重**：该档的格子该不该画成"一颗颗圆团"。
     *
     * 3 像素以下开始满权重（小格子上圆团就是点），24 像素以后开始退，
     * 56 像素以外完全退成连续云体 —— 这正是用户要的
     * 「远处是粒子点云，越近越细，进大气以后是体积云」的同一条曲线的两个方向。
     */
    fun particleWeight(cellPx: Double): Double =
        presenceWeight(cellPx) * (1.0 - smoothstep(BAND_PARTICLE_FADE_PX, BAND_PARTICLE_GONE_PX, cellPx))

    /**
     * **实心云核**的权重（0 = 老写法，1 = 中层侵蚀不封顶云顶）。
     *
     * 纯函数，单测直接测；与两份 GLSL 的 `psCloudCoreFill` 逐字同构。
     * 近景保持 0：「体积步进沿射线累积多层的浓淡」与「单像素只有一层」是两件事，
     * 用同一条密度链会二选一地坏掉其中一边（见 [CORE_FILL_RAMP_NEAR_M]）。
     *
     * @param footprintM 一个像素覆盖的地表米数（米）；`<= 0` / 非有限 = 不知道视距 ⇒ 0（近景口径）
     * @return `[0, 1]`
     */
    fun coreFill(footprintM: Double): Double {
        if (!footprintM.isFinite() || footprintM <= CORE_FILL_RAMP_NEAR_M) return 0.0
        val t =
            ((footprintM - CORE_FILL_RAMP_NEAR_M) / (CORE_FILL_RAMP_FULL_M - CORE_FILL_RAMP_NEAR_M))
                .coerceIn(0.0, 1.0)
        return smoothstep(0.0, 1.0, t)
    }

    /**
     * 补层（下标 0 = 2 km、2 = 9 km）的权重：与最近主层的高度差在屏上要够几个像素。
     *
     * 主层（下标 1 = 6 km、3 = 13 km）恒为 1。补层权重在极高空/极大足迹时退到 0，
     * 免得四层云叠成一层还白付三次求交。
     *
     * @param shellIndex 壳下标（0..3）
     * @param footprintM 一个像素覆盖的地表米数（米）
     */
    fun shellAltitudeWeight(
        shellIndex: Int,
        footprintM: Double,
        deck: CloudDeck = CloudDeck.EARTH,
    ): Double {
        if (shellIndex !in deck.altitudesM.indices) return 0.0
        // 主层：索引 1 与 3
        if (shellIndex == 1 || shellIndex == 3) return 1.0
        if (footprintM <= 0.0) return 0.0
        val altitudeM = deck.altitudesM[shellIndex]
        val nearestPrimaryM =
            if (shellIndex == 0) deck.altitudesM[1] else deck.altitudesM[3]
        val gapM = kotlin.math.abs(nearestPrimaryM - altitudeM)
        val gapPx = gapM / footprintM
        return smoothstep(SHELL_GAP_PRESENCE_MIN_PX, SHELL_GAP_PRESENCE_FULL_PX, gapPx)
    }

    /** 云量 → 晴空阈值（`1 − 云量`）。云量 0.07 的火星得到 0.93，是"稀薄云"而不是满云。 */
    fun clearThreshold(coverage: Double): Double =
        (1.0 - coverage).coerceIn(0.0, CLOUD_CLEAR_THRESHOLD_MAX)

    /**
     * 某个**纬度**上的晴空阈值：云量先按 [CloudLatitudeBands] 分区，再取反。
     *
     * 四条绘制路径（T1 球面代理 / T2 CPU 光栅 / T2 GPU 窗面 / T3 天空穹顶）与
     * T0 圆面的 CPU 着色器（`PlanetSurfaceShader` → `PlanetAppearance.cloudClearThresholdAt`）
     * 共用这一条规则，所以同一纬度上的云量在任何视距下都一致。
     *
     * @param directionY 天体坐标系单位方向的 y 分量（极轴 +Y），即 `sin(纬度)`。
     *   体积云路径传的是 `方向 × (1 + h/R)`，半径放大误差 ≤ 0.2%（纬度 0.13°），
     *   远小于云带宽度，所以不做归一化。
     * @param coverage 标称云量（`PlanetAppearance.cloudCoverage`）
     */
    fun clearThresholdAt(directionY: Double, coverage: Double): Double =
        clearThreshold(CloudLatitudeBands.coverageAt(directionY, coverage))

    // ─── 体积云的垂直剖面（纯函数，单测的主要目标） ────────────────────────

    /**
     * 体积云的**垂直密度剖面**（0–1）：四层云壳摊成有厚度的四团高斯。
     *
     * 中心取 [SHELL_ALTITUDES_M]、峰值取 [SHELL_ALPHA_MAX]、半宽取
     * [VOLUME_LOBE_HALF_WIDTH_M]，所以"哪几层云、哪层最厚"与球壳版是同一份数据 ——
     * 换绘制路径时云的高度与浓淡都不跳，只是从"四张薄片"变成"四团有厚度的云"。
     *
     * @param altitudeM 相对平均半径的高度（米）
     * @param deck 该天体的云带高度表（默认地球档，见 [CloudDeck]）
     * @return 0 = 不在云带内；1 = 主积云层中心
     */
    fun verticalProfile(altitudeM: Double, deck: CloudDeck = CloudDeck.EARTH): Double {
        if (!altitudeM.isFinite()) return 0.0
        if (altitudeM <= deck.baseAltitudeM || altitudeM >= deck.topAltitudeM) return 0.0
        var peak = 0.0
        for (shell in deck.altitudesM.indices) {
            val normalized = (altitudeM - deck.altitudesM[shell]) / deck.lobeHalfWidthM
            val lobe = deck.alphaMax[shell] * exp(-normalized * normalized)
            if (lobe > peak) peak = lobe
        }
        // 带边软起落：不然下沿与上沿处的密度会从 0 直接跳到一个非零值。
        val ramp = smoothstep(deck.baseAltitudeM, deck.baseAltitudeM + deck.edgeRampM, altitudeM) *
            (1.0 - smoothstep(deck.topAltitudeM - deck.edgeRampM, deck.topAltitudeM, altitudeM))
        // 连续柱体（2026-12-05，T9）：四层高斯之间只有约 8% 的密度，画面读成"两张平云板"。
        // 柱体把 2–13 km 这一段撑起来（中段 0.62），云顶在 62% 厚度之后上收。
        // 取 `max` 而不是相加：相加会让 6 km 主层的峰值冲破 1.0（alpha 层次被削平）。
        val thickness = deck.topAltitudeM - deck.baseAltitudeM
        val heightShare = ((altitudeM - deck.baseAltitudeM) / thickness).coerceIn(0.0, 1.0)
        val topTaper = 1.0 - smoothstep(BODY_TOP_START_SHARE, 1.0, heightShare)
        val body = smoothstep(0.0, BODY_BASE_RAMP_SHARE, heightShare) * topTaper * BODY_SHARE
        // 高斯峰值**不**乘顶收：13 km 那一层是卷云档（alpha 0.34），保留它云带顶才有
        // "积云上方还有一层薄云"的深度；`CloudDeckTest` 也锁着"每层壳都有自己的密度峰"。
        return (maxOf(peak, body) * ramp).coerceIn(0.0, 1.0)
    }

    /**
     * 这一列的塔高份额：**主要由这一列自己的形状决定**，其余由塔高噪声抖动。
     *
     * T9（2026-12-05）：旧式塔高只读独立噪声，于是"高"与"密"不相关，云读成
     * "被随机刀切过的板"。真实积云是密处成塔、稀处压扁，参考
     * `ZyFou/ProceduralPlanets` 的 `topH = mix(TopMin, 1, sat(cov·0.85 + …))`
     * 与 `leoawen/volumetric_cloud_atmosphere_scattering` 的
     * `localCloudHeight = max × pow(mapCoverage, curve)`。
     *
     * 与 GLSL `psCloudVolumeDensity` 里的 `coreTop` / `towerTopShare` 逐值同一条式子。
     *
     * @param shape 这一列的 `shapeDensity`（0–1；云心 ≈1，侵蚀削过的薄边 0–0.35）
     * @param noiseShare `towerTopShare` 的噪声值（`[TOWER_TOP_SHARE_MIN, 1]`）
     * @return 塔顶占云带厚度的比例（`[TOWER_TOP_SHARE_MIN, 1]`）
     */
    fun columnTopShare(shape: Double, noiseShare: Double): Double {
        val coreTop = mix(TOWER_TOP_SHARE_MIN, 1.0, smoothstep(TOWER_CORE_LOW, TOWER_CORE_HIGH, shape))
        return mix(noiseShare, coreTop, TOWER_COVERAGE_MIX)
    }

    /**
     * 一段云样本的**受光系数**（线性光，未乘云色）。
     *
     * 与旧式 `0.30 + 0.70·T` 的差别，就是 BUG-0167 §18.5「云色偏暗」的另外一半原因：
     *
     * | 项 | 旧式 | 现在 | 解决什么 |
     * | --- | --- | --- | --- |
     * | 透射 | `0.30 + 0.70·T` | `max(T, 0.62·T^0.22)`（多散射） | 厚云顶不会一路压到 0.30 的灰 |
     * | 环境 | 灰度 | 底 0.55 偏蓝紫 → 顶 1.0 亮白 | 云底不再是一块无彩度的灰 |
     * | 相位 | 无 | 归一化 HG 三叶，夹 `[0.70, 2.20]` | 太阳在云后时云边有"银边" |
     *
     * 方法出处：Petalwake `src/world/clouds.js`（MIT）的多散射 / 高度环境光 / 三叶相位；
     * 多次散射近似同 Hillaire 2020 的口径。**常量是本项目重新标定的**，不是它的数值
     * （它的环境光按 `uSkyZenith` 那套解析天空给，我们是 Rayleigh + Mie）。
     *
     * 为什么要把相位**归一化**：Petalwake 有 HDR + bloom + ACES，能吃掉 9 倍的相位峰值；
     * 本项目输出线性色、无后处理，照搬会让正对太阳的云直接过曝。
     *
     * @param sunTransmittance 沿太阳方向的透射率（0 = 全挡，1 = 无遮挡）
     * @param altitudeShare 采样点在云带内的归一化高度（0 = 2 km，1 = 13 km）
     * @param sunDot 太阳方向 · 视线方向（−1 = 背对，+1 = 正对）
     * @param out 长度 ≥ 3 的复用数组，写入 rgb 系数（可乘到云色上）
     */
    fun cloudLight(
        sunTransmittance: Double,
        altitudeShare: Double,
        sunDot: Double,
        out: DoubleArray,
    ) {
        require(out.size >= 3) { "云受光输出数组至少 3 个元素，收到 ${out.size}" }
        val transmission = sunTransmittance.coerceIn(0.0, 1.0)
        // 多散射：厚处不是归零，而是按 0.22 倍的光学厚度继续衰减。
        val beer = max(transmission, MULTI_SCATTER_FLOOR * transmission.pow(MULTI_SCATTER_DECAY))
        val heightShare = altitudeShare.coerceIn(0.0, 1.0)
        val phaseRaw = PHASE_BASE +
            PHASE_FORWARD * hgPhase(sunDot, HG_G_FORWARD) +
            PHASE_BACK * hgPhase(sunDot, HG_G_BACK)
        val phase = (phaseRaw / PHASE_REFERENCE).coerceIn(PHASE_MIN, PHASE_MAX)
            // 峰值必须 ≤ 1：本函数输出的是**乘到云白上的受光系数**，超过 1 就只是过曝。
            // 2026-11-27 实测：不钳时薄云方向的系数可达 1.21，`CloudDomeShading` 的归一化亮度
            // 被 `coerceIn(0, 1)` 全部压成 1.0 ⇒ 云穹顶与云团都读成"一片纯白"，明暗层次归零。
            val sunTerm = minOf(beer * phase, 1.0)
        // 环境光：底暗顶亮；云底蓝通道多给一点（天空散射偏蓝），量随高度衰减。
        val ambientBase = mix(AMBIENT_BOTTOM, AMBIENT_TOP, heightShare)
        val lowShare = 1.0 - heightShare
        out[0] = LIGHT_SUN_SHARE * sunTerm + LIGHT_AMB_SHARE * ambientBase
        out[1] = LIGHT_SUN_SHARE * sunTerm + LIGHT_AMB_SHARE * ambientBase
        out[2] = LIGHT_SUN_SHARE * sunTerm +
            LIGHT_AMB_SHARE * (ambientBase + AMBIENT_BLUE_BIAS * lowShare)
    }

    /**
     * 云顶假法线的**朝太阳侧密度对比**（无量纲，范围约 `[-1, 1]`）。
     *
     * 为什么不用"每米梯度"（2026-12-05 实测教训）：309 km 视距下足迹 ≈ 4.5 km，
     * 采样偏移取 6 个足迹 ≈ 27 km，云的密度差被 27 km 一除就只剩 1e-6 /m 量级；
     * 再乘任何"米"量纲的增益都不够。A/B（增益 0.55 vs 0）在同一机位取到
     * **逐像素相同**的帧 —— 那版模型对画面完全无效，等于没做。
     *
     * 改为"左右两点的密度差除以它们的和"：这是**跨步长的无量纲坡度**，
     * 天然落在 `[-1, 1]`，与视距 / 足迹无关（远处看大结构、近处看小结构，形状一样）。
     * 分母加 [TOP_SHADE_CONTRAST_EPS] 是为了压住"两边都是极稀薄云丝"时的相对噪声 ——
     * 否则薄雾边缘会被放大成满幅黑白。
     *
     * @param towardSunDensity 朝太阳一侧采样点的体积密度（0–1）
     * @param awayFromSunDensity 背太阳一侧采样点的体积密度（0–1）
     * @return 正 = 朝太阳一侧更厚（云顶朝太阳抬升）
     */
    fun topShadeContrast(towardSunDensity: Double, awayFromSunDensity: Double): Double {
        if (!towardSunDensity.isFinite() || !awayFromSunDensity.isFinite()) return 0.0
        val sum = max(towardSunDensity + awayFromSunDensity, 0.0)
        return ((towardSunDensity - awayFromSunDensity) / (sum + TOP_SHADE_CONTRAST_EPS))
            .coerceIn(-1.0, 1.0)
    }

    /**
     * 云顶假法线的**明暗增量**（相对"完全平坦的云顶"），范围 `[-1, 1]`。
     *
     * 为什么需要它（T10，2026-12-05）：从 309 km 正视地球时，云的顶面在画面里是
     * **一整片同亮度的白** —— 体积步进算的是密度，密度在云顶变化很慢，
     * `cloudLight` 的透射项与环境项也就跟着变化很慢。眼睛读不到起伏，只能读成"糊"。
     * 这里用 [topShadeContrast] 构造一个假法线，只取"倾斜在太阳方向上的投影"，
     * 平坦处（对比 0）严格返回 0，所以不会改变云的**整体亮度**。
     *
     * 几何口径（切平面二维坐标，`x` 沿太阳方向的切向投影，`z` 沿球面外法线）：
     * ```
     * tilt  = contrast × sinv          // 云顶朝太阳抬升 ⇒ 这个面更朝太阳
     * delta = tilt / max(sunDot, TOP_SHADE_MIN_SUN_NORMAL)
     * ```
     *
     * **只取切向部分**是有意的：法向项会让起伏整体压暗（等效一个方向反照率损失），
     * 正视白云会整片变灰；眼睛要的是"亮面 / 暗面"，不是"整体变暗"。
     * 除以平地受光余弦 = 让"太阳越低、起伏明暗越强"，与真实云在晨昏线附近反差更大一致。
     *
     * @param contrast [topShadeContrast] 的返回值（正 = 朝太阳一侧更厚）
     * @param sunTangentShare 太阳方向在切向的分量（= √(1 − sunNormalShare²)，0–1）
     * @param sunNormalShare 太阳方向在法向的分量（= 该点朝太阳的余弦）
     * @return 明暗增量：正值 = 这个面比平地更朝太阳（更亮）
     */
    fun topShadeDelta(
        contrast: Double,
        sunTangentShare: Double,
        sunNormalShare: Double,
    ): Double {
        if (!contrast.isFinite()) return 0.0
        val tiltLight = contrast * sunTangentShare
        val baseline = max(sunNormalShare, TOP_SHADE_MIN_SUN_NORMAL)
        return (tiltLight / baseline).coerceIn(-1.0, 1.0)
    }

    /**
     * 把 [topShadeDelta] 变成受光系数的乘子（平坦处严格为 1）。
     *
     * 上下夹对称：`[1 − GAIN, 1 + GAIN]`。下界不夹到 0 是有意的 ——
     * 夹到 0 时背光面会变成纯黑斑，从轨道看就是白云上撒了一把脏点。
     *
     * @param delta [topShadeDelta] 的返回值
     * @return `1 + TOP_SHADE_GAIN × delta`
     */
    fun topShadeFactor(delta: Double): Double =
        (1.0 + TOP_SHADE_GAIN * delta).coerceIn(1.0 - TOP_SHADE_GAIN, 1.0 + TOP_SHADE_GAIN)

    /**
     * Henyey–Greenstein 相位函数（归一化到 `1/(4π)` 口径）。
     *
     * @param mu 入射方向与出射方向的余弦（−1–1）
     * @param g 各向异性系数（0 = 各向同性，正 = 前向）
     */
    private fun hgPhase(mu: Double, g: Double): Double {
        val g2 = g * g
        val denominator = 1.0 + g2 - 2.0 * g * mu.coerceIn(-1.0, 1.0)
        return (1.0 - g2) / (12.566 * denominator.pow(1.5))
    }

    /**
     * 受太阳照亮后的云色（线性光），写入调用方的三元素数组。
     *
     * 与球壳版 [Sampler.compositeInto] 里那条 `mix(白, haze × 1.5 + 0.25, 0.35)` 同一条口径
     * （火星暖白、类地青白），所以两条路径的云色不会在换带时变。
     *
     * @param hazeRed/Green/Blue 大气散射色（线性光）
     * @param out 写入目标，长度至少 3
     */
    fun litCloudColor(hazeRed: Double, hazeGreen: Double, hazeBlue: Double, out: DoubleArray) {
        require(out.size >= 3) { "云色输出数组至少 3 个元素，收到 ${out.size}" }
        out[0] = mix(CLOUD_WHITE_R, hazeRed * HAZE_GAIN + HAZE_LIFT, HAZE_MIX)
        out[1] = mix(CLOUD_WHITE_G, hazeGreen * HAZE_GAIN + HAZE_LIFT, HAZE_MIX)
        out[2] = mix(CLOUD_WHITE_B, hazeBlue * HAZE_GAIN + HAZE_LIFT, HAZE_MIX)
    }

    // ─── 采样器（持有噪声实例，热循环里零分配） ────────────────────────────

    /**
     * 一颗天体的云采样器。构造一次，之后逐顶点 / 逐纹素复用。
     *
     * 线程：与既有 painter 一样，只由光栅循环在单线程里调用；内部只有两个三元素复用数组
     * （[scratch] / [warpScratch]），不跨调用保留任何语义。
     *
     * @param bodySeed 天体种子（`BodyScale.seed`）
     * @param deck 该天体的云带高度表（`CloudDeck.of(AtmosphereProfile.of(body))`）。
     *   默认地球档 ⇒ 既有调用点与单测的行为逐值不变。
     */
    class Sampler(
        bodySeed: Long,
        val deck: CloudDeck = CloudDeck.EARTH,
    ) {

        /** 云域种子（四条路径共用的唯一派生点）。 */
        val seed: Long = cloudSeed(bodySeed)

        /** 每层壳一个噪声实例（种子不同 ⇒ 云层位置不重合）。 */
        private val shellNoise: Array<ValueNoise3> =
            Array(deck.altitudesM.size) { index -> ValueNoise3(shellSeed(seed, index)) }

        /** 云影用最低那层（2 km）的覆盖 —— 影子落在地表上，最近的一层最有遮挡力。 */
        private val shadowNoise: ValueNoise3 = ValueNoise3(shellSeed(seed, 0))

        /**
         * 体积云用的噪声：与**最低那层壳**同一个种子。
         *
         * 为什么不是每层一个：体积场只有一个连续密度，不能按高度换种子（会出水平接缝）。
         * 选第 0 层是为了与 T1 顶点色路径（[proxyDensity] 走 `shellNoise[0]` 的包络）
         * 共用同一片云系 —— 12° 换到 T2 时云的位置不变。
         */
        private val volumeNoise: ValueNoise3 = shellNoise[0]

        /**
         * 云塔高度的噪声：独立一层（[TOWER_SEED_LAYER]），与包络 / 细带不相关。
         *
         * 用同一个种子会让"云塔最高的地方"正好落在"云最厚的地方"，起伏被云量掩掉；
         * 独立种子才能看到"一片云里有一两座塔"。
         */
        private val towerNoise: ValueNoise3 = ValueNoise3(shellSeed(seed, TOWER_SEED_LAYER))

        /** 视线求交等中间量的复用容器（逐纹素复用）。 */
        private val scratch = DoubleArray(3)

        /** 球壳版受光系数的复用容器（[compositeInto] 逐壳写、逐壳读）。 */
        private val lightScratch = DoubleArray(3)

        /**
         * 包络域扭曲的位移量（三元素，基础格单位），逐纹素复用。
         *
         * 只有 [envelopeField] 写、紧接着自己读，**不跨调用**保留语义；
         * 依赖"单线程逐纹素调用"这条既有约定（见类注释），不要在多线程里共享同一个 [Sampler]。
         */
        private val warpScratch = DoubleArray(3)

        /**
         * 包络场的两个分量，复用容器：`[0]` = Presence（有没有云）、`[1]` = 细结构（浓淡）。
         *
         * 只有 [envelopeFields] 写、紧接着调用方读，**不跨调用**保留语义；
         * 同样是单线程逐纹素调用的约定。
         */
        private val envelopeScratch = DoubleArray(2)

        /**
         * 风切位移的复用容器（三元素）：[windShearDisplacement] 写入、调用方立刻读。
         *
         * 为什么不能返回新数组：这条路径在体积步进的每一次形状采样里都会走到，
         * 每帧上万次 ⇒ 每帧上兆字节分配（`SurfaceViewAllocationTest` 预算 64 KB/帧）。
         */
        private val shearScratch = DoubleArray(3)

        /**
         * 一层云壳在那条视线上的覆盖度（0–1）。
         *
         * @param dirX/Y/Z 壳上交点的单位方向（天体坐标系）
         * @param radiusM 天体半径（米）
         * @param footprintM 一个像素覆盖的地表米数（米）
         * @param coverage 云量（0–1）
         * @param shellIndex 壳下标（0..3）
         */
        fun shellDensity(
            dirX: Double,
            dirY: Double,
            dirZ: Double,
            radiusM: Double,
            footprintM: Double,
            coverage: Double,
            shellIndex: Int,
        ): Double {
            if (coverage <= 0.0 || shellIndex !in shellNoise.indices) return 0.0
            return shapeDensity(dirX, dirY, dirZ, radiusM, footprintM, coverage, shellNoise[shellIndex])
        }

        /**
         * 云**形状**（0–1）：包络 → 中层侵蚀 → 细带云团。所有路径共用这一份公式。
         *
         * 抽出来的理由：球壳版每层一个种子（[shellDensity]），体积版只有一个连续场
         * （[volumeDensity]），但两者的"哪里算有云"必须是同一套门限，否则换绘制方式时
         * 云的形状会换一次。`planes` 不是平面，而是**噪声采样坐标**：球壳版传单位方向，
         * 体积版传「半径按高度放大后的方向」（见 [volumeDensity]）。
         *
         * @param dirX/Y/Z 噪声采样坐标（单位方向，或 `方向 × (1 + h/R)`）
         * @param noise 该层 / 该体积场的噪声实例
         */
        private fun shapeDensity(
            dirX: Double,
            dirY: Double,
            dirZ: Double,
            radiusM: Double,
            footprintM: Double,
            coverage: Double,
            noise: ValueNoise3,
        ): Double {
            if (coverage <= 0.0) return 0.0
            // 云量按纬度分区（ITCZ / 副热带干旱 / 中纬风暴带），见 `CloudLatitudeBands`
            val threshold = clearThresholdAt(dirY, coverage)

            // 中层噪声（85 档）：先于包络算，因为它同时要决定风切位移（见下）。
            val clusterPx = cellPixels(BAND_SCALES[1], radiusM, footprintM)
            val clusterWeight = presenceWeight(clusterPx)
            val cluster =
                if (clusterWeight > 0.0) {
                    noise.fbm(
                        dirX * BAND_SCALES[1],
                        dirY * BAND_SCALES[1],
                        dirZ * BAND_SCALES[1],
                        octaves = CLUSTER_OCTAVES,
                    )
                } else {
                    0.5
                }

            // 风切：把包络的采样方向沿东向推开，幅度由中层噪声决定 ⇒ 云被剪成沿东向拉长的丝。
            // 幅度乘 `clusterWeight`：这一档在屏上看不清时（超大足迹 / 高轨）自动退化成各向同性，
            // 位移连续地收到 0，不是硬切 —— 换带时云的形状只会缓变，不会换一张图案。
            val shearUnits = WIND_SHEAR_DIRECTION_UNITS * clusterWeight * (cluster * 2.0 - 1.0)
            val sampleLength = sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ)
            var sampleX = dirX
            var sampleY = dirY
            var sampleZ = dirZ
            if (sampleLength > 1.0e-9) {
                val unitX = dirX / sampleLength
                val unitY = dirY / sampleLength
                val unitZ = dirZ / sampleLength
                windShearDisplacement(unitX, unitY, unitZ, shearUnits, shearScratch)
                sampleX = dirX + shearScratch[0] * sampleLength
                sampleY = dirY + shearScratch[1] * sampleLength
                sampleZ = dirZ + shearScratch[2] * sampleLength
            }

            // 包络：云系落在哪里（域扭曲 + 倍频，见 `envelopeFields`）。
            // Presence 三层决定"有没有云"，其余三层只调制浓淡。
            envelopeField(sampleX, sampleY, sampleZ, radiusM, footprintM, noise)
            var density = smoothstep(threshold, threshold + PRESENCE_EDGE_SOFTNESS, envelopeScratch[0])
            if (density <= 0.0) return 0.0
            // 细结构只调制浓淡（下限 DETAIL_FLOOR），不允许把云压空 —— 这是"成片"的关键。
            density *= sheetDetailFactor(envelopeScratch[1])

            // 中层：把云系撕出缝隙。只在"这一档看得见"时参与。
            if (clusterWeight > 0.0) {
                // 侵蚀只改云内部浓淡（0.30–1.00，只压不抬），不改"有没有云" —— 云量语义仍由包络决定。
                // 上限 1.00：旧值 1.10 会把细带压出来的对比度抵回去（BUG-0136 根因 B）。
                val erosion = CLUSTER_EROSION_MIN +
                    CLUSTER_EROSION_GAIN * smoothstep(CLUSTER_EROSION_NOISE_LOW, CLUSTER_EROSION_NOISE_HIGH, cluster)
                // 侵蚀只削"边"，不封顶"云顶"：`density×(κ + (1−κ)·density·fill)`。
                // fill=0（近景）时逐位等于旧式 `density×κ`；fill=1（轨道）时 density=1 处恒为 1，
                // 于是整颗行星缩进窗里的时候云有实心亮核，而不是一层灰白薄纱。
                val blend = 1.0 + (erosion - 1.0) * clusterWeight
                density *= blend + (1.0 - blend) * density * coreFill(footprintM)
            }

            // 细带：把云块改成一颗颗云团。三档按各自像素宽度依次接上。
            // 遮罩**不再直接相乘**（旧行为会把云切成彼此断开的珠子，近距离看就是"小块叠加"）：
            // 云团之间保留 [PUFF_ERODE_MIN] 的底色，成为成片云体上的凸起。
            for (band in 2 until BAND_SCALES.size) {
                val weight = particleWeight(cellPixels(BAND_SCALES[band], radiusM, footprintM))
                if (weight <= 0.0) continue
                val puff = puffMask(dirX, dirY, dirZ, BAND_SCALES[band], noise)
                density *= puffErodeFactor(puff, weight)
            }
            return density.coerceIn(0.0, 1.0)
        }

        /**
         * 云团遮罩折算成密度乘子（**纯函数**）：`puff = 0`（格边）时不低于 [PUFF_ERODE_MIN]。
         *
         * 旧式是 `density *= 1 + (puff − 1) × weight`，全权重处云团之间直接乘成 0 ——
         * 一片云被切成一颗颗彼此断开的珠子，近距离读成"全是小块叠加"。
         * 现在云团只是**成片云体上的凸起**：格边保留 25% 底色，云系不断开。
         *
         * @param puff 云团遮罩（0 = 格边 / 凹槽，1 = 团心 / 凸起）
         * @param weight 该频带的颗粒权重（0 = 看不见这一档，1 = 完全参与）
         */
        fun puffErodeFactor(puff: Double, weight: Double): Double {
            if (!puff.isFinite() || !weight.isFinite()) return 1.0
            val puffDepth = PUFF_ERODE_MIN + (1.0 - PUFF_ERODE_MIN) * puff
            return 1.0 + (puffDepth - 1.0) * weight
        }

        /**
         * 任意方向上的"云顶覆盖"（不考虑视差）：给云影、T1 球面代理与贴地天空穹顶用。
         *
         * @param dirX/Y/Z 单位方向（天体坐标系；穹顶用自己的局部系）
         * @param radiusM 天体半径（米）
         * @param footprintM 一个像素覆盖的地表米数（米）
         * @param coverage 云量（0–1）
         */
        fun deckDensity(
            dirX: Double,
            dirY: Double,
            dirZ: Double,
            radiusM: Double,
            footprintM: Double,
            coverage: Double,
        ): Double = shellDensity(dirX, dirY, dirZ, radiusM, footprintM, coverage, shellIndex = 0)

        /**
         * **体积云**在一点上的密度（0–1）：连续垂直剖面 × 三维形状场。
         *
         * ## 为什么不是"球壳 + 单点采样"
         *
         * 球壳版把云压成四张零厚度的球面：沿一条视线只有四个采样点，云的边缘因此是
         * "四个离散交点"决定的，云体本身也没有厚度（看不到云底与云顶的差别）。
         * 体积版沿视线积分（见 [com.spacetraveler.surface.GpuCloudMarch]），
         * 每一点的高度都参与，云于是有真正的上下沿、内部自阴影与柔软的轮廓。
         *
         * ## 为什么采样坐标要乘 `1 + h/R`
         *
         * 噪声是三维的，而"方向 × 频率"这种采法在垂直方向上是**常量** ——
         * 直接沿高度积分会得到一根上下同密度的柱子（没有云顶 / 云底）。
         * 把采样点放在 `方向 × (半径 + 高度) / 半径` 上，细频带（850 / 8500 / 85000）
         * 就真的带上了垂直结构：85 000 档一格 75 m，11 km 的云带跨 147 格。
         * 最粗两层（2 715 / 1 358 km）在这个厚度上仍然看不出垂直变化 —— 这是物理上的正确结果。
         *
         * @param dirX/Y/Z 单位方向（天体坐标系）
         * @param altitudeM 采样点相对平均半径的高度（米）
         * @param radiusM 天体半径（米）
         * @param footprintM 一个像素覆盖的地表米数（米）：决定哪些频带参与
         * @param coverage 云量（0–1）
         * @return 0 = 晴空，1 = 云体中心
         */
        fun volumeDensity(
            dirX: Double,
            dirY: Double,
            dirZ: Double,
            altitudeM: Double,
            radiusM: Double,
            footprintM: Double,
            coverage: Double,
        ): Double {
            if (coverage <= 0.0 || radiusM <= 0.0 || !altitudeM.isFinite()) return 0.0
            val profile = verticalProfile(altitudeM, deck)
            if (profile <= 0.0) return 0.0
            val radiusScale = (radiusM + altitudeM) / radiusM
            val shape =
                shapeDensity(
                    dirX * radiusScale,
                    dirY * radiusScale,
                    dirZ * radiusScale,
                    radiusM,
                    footprintM,
                    coverage,
                    volumeNoise,
                )
            if (shape <= 0.0) return 0.0
            // 云塔：这一格自己有一个"能长多高"的上限（W1，Petalwake 的 per-cell top）。
            // 没有它，四层壳各自是常数高度，同一片云看起来像一块等厚的板。
            //
            // 2026-12-05（T9）：塔高改为**主要由这一列自己的形状决定** —— 密处成塔、
            // 稀处压扁。旧式只读独立的塔高噪声，于是"高"与"密"不相关，云读成
            // "被随机刀切过的板"而不是积云。参考 `ZyFou/ProceduralPlanets` 的
            // `topH = mix(TopMin, 1, sat(cov·0.85 + …))` 与
            // `leoawen/volumetric_cloud_atmosphere_scattering` 的
            // `localCloudHeight = max × pow(mapCoverage, curve)`。
            val towerTopShare =
                CloudField.columnTopShare(
                    shape = shape,
                    noiseShare = towerTopShare(dirX, dirY, dirZ, radiusM),
                )
            val towerTopM = deck.baseAltitudeM + deck.thicknessM * towerTopShare
            val towerCut = 1.0 - smoothstep(towerTopM - deck.towerSoftM, towerTopM, altitudeM)
            if (towerCut <= 0.0) return 0.0
            return (shape * profile * towerCut).coerceIn(0.0, 1.0)
        }

        /**
         * 云影的太阳方向透过率（0–1）：1 = 这段光程上没有云。
         *
         * 与 GLSL `psCloudSunTransmittance` 同一条式子：从地表点沿太阳方向走 `steps` 步，
         * 每步按 [LIGHT_STEP_M] 的（按仰角放大后的）步长积分 [volumeDensity]。
         * 这条路给出的是**斜投影**：低日角时影子落在云的背光侧，位移 ≈ 云高 / tan(仰角)。
         * 2026-11-28 之前 CPU 侧用的是 `deckDensity(surfaceDir)` 的垂直投影，与云形逐像素同形。
         *
         * @param surfaceDirX/Y/Z 地表命中点的单位方向（天体坐标系，即当地天顶）
         * @param sunDirX/Y/Z 指向主星的方向（天体坐标系，单位）
         * @param radiusM 天体平均半径（米）
         * @param footprintM 一个像素覆盖的地表米数（米）
         * @param coverage 云量（0–1；用与可见云**同一个**数，影子才对得上画出来的云）
         * @param steps 光程步数（CPU 档取 [SHADOW_STEPS_CPU]，GPU 两档 3 / 2）
         * @return `exp(−τ)`：0 = 完全挡住、1 = 一路晴空
         */
        fun sunTransmittance(
            surfaceDirX: Double,
            surfaceDirY: Double,
            surfaceDirZ: Double,
            sunDirX: Double,
            sunDirY: Double,
            sunDirZ: Double,
            radiusM: Double,
            footprintM: Double,
            coverage: Double,
            steps: Int,
        ): Double {
            if (coverage <= 0.0 || radiusM <= 0.0 || steps <= 0) return 1.0
            val sunUp = surfaceDirX * sunDirX + surfaceDirY * sunDirY + surfaceDirZ * sunDirZ
            // 步长按 1/sin(仰角) 放大（封顶 3 倍）：低日角时 3 步才够升到云底。
            // 0.08 的下限 ≈ 4.6°，再低时直射项本来就接近 0，影子淡出即可。
            val stepM = LIGHT_STEP_M * (1.0 / maxOf(sunUp, 0.08)).coerceIn(1.0, 3.0)
            var opticalDepth = 0.0
            for (step in 0 until steps) {
                val distanceM = (step + 0.5) * stepM
                val px = surfaceDirX * radiusM + sunDirX * distanceM
                val py = surfaceDirY * radiusM + sunDirY * distanceM
                val pz = surfaceDirZ * radiusM + sunDirZ * distanceM
                val sampleRadiusM = sqrt(px * px + py * py + pz * pz)
                if (sampleRadiusM <= 0.0) continue
                val density =
                    volumeDensity(
                        px / sampleRadiusM,
                        py / sampleRadiusM,
                        pz / sampleRadiusM,
                        sampleRadiusM - radiusM,
                        radiusM,
                        footprintM,
                        coverage,
                    )
                if (density <= 0.0) continue
                opticalDepth += density * EXTINCTION_PER_M * stepM
            }
            return exp(-opticalDepth)
        }

        /**
         * 这一格的云塔顶占云带厚度的比例（[TOWER_TOP_SHARE_MIN]–1）。
         *
         * 纯函数：同一 `(天体, 方向)` 在 T1 / T2 / T3 上得到同一个塔高，
         * 所以换带时云的起伏不会重洗（与云系位置同一条不变式）。
         *
         * @param dirX/Y/Z 单位方向（天体坐标系）
         * @param radiusM 天体半径（米）：把 3.4 km 换成"一格多少弧度"（`radiusM / TOWER_CELL_M`）
         * @return `[TOWER_TOP_SHARE_MIN, 1]`
         */
        fun towerTopShare(dirX: Double, dirY: Double, dirZ: Double, radiusM: Double): Double {
            if (radiusM <= 0.0) return 1.0
            val scale = radiusM / TOWER_CELL_M
            val sample = towerNoise.value(dirX * scale, dirY * scale, dirZ * scale)
            return mix(TOWER_TOP_SHARE_MIN, 1.0, sample)
        }

        /**
         * 顶点色路径（T1 球面代理、贴地云穹顶）上的云密度：包络场的**面积平均**。
         *
         * ## 为什么必须平均（BUG-0156 根因 B）
         *
         * 这两条路径只有顶点色，顶点间距 2–4°。包络最细一层 ≈170 km，而地球表面 4.3° ≈478 km ——
         * **顶点间距比云系的格子还大**，逐顶点单点采样等于把云系当噪声采，结果是
         * 每个三角形一片随机浓淡（看起来就是"多边形云"）。
         * 地形早就用了同一条做法（[TerrainHeightField.continentHeightM] 的带限），
         * 云这里补上：顶点色取**该顶点足迹内的平均**，云于是被平滑到"三角形插值能表达"的尺度，
         * 边缘是一条柔和的渐变，而不是三角形边。
         *
         * ## 为什么不是"降低频率"
         *
         * 把 [BAND_SCALES]`[0]` 的层数裁掉也能让云变平滑，但那会**换掉云系的位置**，
         * T1 与 T2 交接时云会整体挪一次（BUG-0134 之后一直在防的正是这类突变）。
         * 面积平均只衰减高频、不动低频骨架，换带时云系仍在原处。
         *
         * @param dirX/Y/Z 单位方向（天体坐标系）
         * @param footprintRad 顶点的**角足迹**（弧度，顶点间距）
         * @param coverage 云量（0–1）
         */
        fun proxyDensity(
            dirX: Double,
            dirY: Double,
            dirZ: Double,
            footprintRad: Double,
            coverage: Double,
        ): Double {
            if (coverage <= 0.0) return 0.0
            val length = sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ)
            if (length <= 0.0) return 0.0
            val unitX = dirX / length
            val unitY = dirY / length
            val unitZ = dirZ / length
            val radiusRad = footprintRad * PROXY_AVERAGE_RADIUS_FACTOR
            if (!radiusRad.isFinite() || radiusRad <= 0.0) {
                return envelopeDensity(unitX, unitY, unitZ, coverage) * sheetDetailFactor(DETAIL_MEAN_SHARE)
            }
            // 切向基：与 `phaseBasisOf` 同一条参考轴规则 —— **参考轴与方向平行时叉积退化**，
            // 所以判据必须比"方向与参考轴的夹角"，不是"离赤道多近"：
            // |dir·+Y| ≥ PoleGuard.PARALLEL_DOT（距极点约 1.8°）时才换成 +X，其余一律用 +Y。
            // 2026-11-21 修：旧判据写反了（`|y| < 0.24` 就走 +X 分支），
            // 在 dir≈(1,0,0) 处 `cross((1,0,0), dir)` 退化成零向量 ⇒ 整个面积平均
            // 静默退回单点采样（云在赤道上又变成花斑，正是 BUG-0156 根因 B）。
            // 2026-11-22 起阈值统一到 `PoleGuard`（改前是独立的 0.97），三处极区判据只有一份。
            val eastX: Double
            val eastY: Double
            val eastZ: Double
            if (PoleGuard.isParallel(DoubleVec3(unitX, unitY, unitZ), DoubleVec3.NORTH_POLE)) {
                // 极区：cross((1,0,0), dir) = (0, −z, y)，长度 = √(y²+z²) ≈ 0.032（双精度足够）
                eastX = 0.0
                eastY = -unitZ
                eastZ = unitY
            } else {
                // cross((0,1,0), dir) = (z, 0, −x)，长度 = √(x²+z²) ≈ 0.032（只在近极点变小）
                eastX = unitZ
                eastY = 0.0
                eastZ = -unitX
            }
            val eastLength = sqrt(eastX * eastX + eastY * eastY + eastZ * eastZ)
            if (eastLength <= 0.0) {
                return envelopeDensity(unitX, unitY, unitZ, coverage) * sheetDetailFactor(DETAIL_MEAN_SHARE)
            }
            val eastUnitX = eastX / eastLength
            val eastUnitY = eastY / eastLength
            val eastUnitZ = eastZ / eastLength
            // north = dir × east（右手系，与 east、dir 正交）
            val northX = unitY * eastUnitZ - unitZ * eastUnitY
            val northY = unitZ * eastUnitX - unitX * eastUnitZ
            val northZ = unitX * eastUnitY - unitY * eastUnitX

            var sum = envelopeDensity(unitX, unitY, unitZ, coverage)
            for (sample in 0 until PROXY_AVERAGE_SAMPLES - 1) {
                val azimuth = PROXY_SAMPLE_AZIMUTHS[sample]
                val offsetEast = kotlin.math.cos(azimuth) * radiusRad
                val offsetNorth = kotlin.math.sin(azimuth) * radiusRad
                var sampleX = unitX + eastUnitX * offsetEast + northX * offsetNorth
                var sampleY = unitY + eastUnitY * offsetEast + northY * offsetNorth
                var sampleZ = unitZ + eastUnitZ * offsetEast + northZ * offsetNorth
                val sampleLength = sqrt(sampleX * sampleX + sampleY * sampleY + sampleZ * sampleZ)
                if (sampleLength <= 0.0) continue
                sampleX /= sampleLength
                sampleY /= sampleLength
                sampleZ /= sampleLength
                sum += envelopeDensity(sampleX, sampleY, sampleZ, coverage)
            }
            // 细结构在顶点色路径上无法表达，按它的**平均值**（[DETAIL_MEAN_SHARE]）折算浓淡，
            // 这样 T1 → T2 换带时云量不会跳一次；同时让"密度 / 包络"的比值仍以 1.0 为上界。
            return (sum / PROXY_AVERAGE_SAMPLES * sheetDetailFactor(DETAIL_MEAN_SHARE)).coerceIn(0.0, 1.0)
        }

        /**
         * 只用**包络带**的覆盖度（不铺中层与云团）。
         *
         * 用在哪：T1 球面代理只有顶点色（顶点间距 1–4°）、贴地天空穹顶只有 2.8° 的
         * 网格分辨率 —— 它们都画不出 0.67° 的云块，硬叠只会摩尔纹。
         * 于是"包络"就是这两条路径能表达的全部，同时也是 T2 那份云场的
         * **低频骨架**，所以换带时云系的位置不会整体换一次图案。
         *
         * @param dirX/Y/Z 单位方向（T1 是天体坐标系；穹顶先用当地 ENU 换基再进来，
         *   见 `CloudLayer.coverage2D`）
         * @param coverage 云量（0–1）
         */
        fun envelopeDensity(dirX: Double, dirY: Double, dirZ: Double, coverage: Double): Double {
            if (coverage <= 0.0) return 0.0
            val threshold = clearThresholdAt(dirY, coverage)
            // 顶点色路径没有"像素足迹"，所以 Presence 三层全开：面积平均（[proxyDensity]）已经把
            // 比顶点间距细的层平滑掉了，这里再按像素淡入只会把大尺度云带也一起压掉。
            val presence = envelopeField(dirX, dirY, dirZ, radiusM = 0.0, footprintM = 0.0, shellNoise[0])
            return smoothstep(threshold, threshold + PRESENCE_EDGE_SOFTNESS, presence)
        }

        /**
         * 包络场（0–1）：域扭曲 + 多层倍频，逐层按"这一档在屏上几个像素"淡入。
         *
         * ## 与 lab 参考同构
         *
         * ```
         * p = dir × 2.35                  ← 行星天气尺度
         * p += warp(p, 0.6, octaves = 2)  ← 位移场，把等值面揉成旋涡 / 云带
         * n = Σ wₖ · 0.5ᵏ · value(p · 2ᵏ + 17.13k) / Σ wₖ · 0.5ᵏ
         * ```
         *
         * 唯一的差别是 `wₖ`：lab 只有一种视距，这里同一份场要被 T0 贴图（几百像素的整颗行星）
         * 到 T2 窗面（145 m/px）共用，所以比顶点足迹细的层必须淡出，否则远景闪、近景糊。
         * 淡出是**加权归一**的：`wₖ → 0` 时该层从分子分母同时退出，场的均值（0.5）不变，
         * 于是"细节消失"不会变成"云量变多"。
         *
         * @param dirX/Y/Z 噪声采样坐标（单位方向；体积版已按高度放大）
         * @param radiusM 天体半径（米）；与 [footprintM] 一起决定每层的像素宽度
         * @param footprintM 一个像素覆盖的地表米数（米）；`<= 0` = 不知道视距，5 层全开
         * @param noise 该层 / 该体积场的噪声实例
         * @return 0–1 的形状场（均值 ≈ 0.5，与 [clearThreshold] 比较）
         */
        private fun envelopeField(
            dirX: Double,
            dirY: Double,
            dirZ: Double,
            radiusM: Double,
            footprintM: Double,
            noise: ValueNoise3,
        ): Double {
            val baseScale = BAND_SCALES[0]
            // 位移场在**基础格空间**里算一次（与 GLSL 的 `psCloudWarp` 同口径）：
            // 步进循环里的每个采样点共用同一份位移（每像素只算 3 次噪声，不是每步 3 次）。
            noise.warpInto(
                dirX * baseScale,
                dirY * baseScale,
                dirZ * baseScale,
                WARP_STRENGTH,
                scale = 1.0,
                out = warpScratch,
                octaves = WARP_OCTAVES,
            )
            val knownFootprint = footprintM > 0.0 && radiusM > 0.0
            var presenceSum = 0.0
            var presenceWeightSum = 0.0
            var detailSum = 0.0
            var detailWeightSum = 0.0
            var amplitude = 1.0
            var scale = 1.0
            for (octave in 0 until ENVELOPE_OCTAVES) {
                val weight =
                    if (knownFootprint) presenceWeight(cellPixels(baseScale * scale, radiusM, footprintM)) else 1.0
                if (weight > 0.0) {
                    val offset = octave * ENVELOPE_OCTAVE_OFFSET
                    val sample =
                        noise.value(
                            warpScratch[0] * scale + offset,
                            warpScratch[1] * scale + offset,
                            warpScratch[2] * scale + offset,
                        )
                    // 前 [ENVELOPE_PRESENCE_OCTAVES] 层决定"有没有云"（成片的骨架），
                    // 其余只调制浓淡 —— 让最细的那一层也去决定云的存在，就是把云切成小块。
                    if (octave < ENVELOPE_PRESENCE_OCTAVES) {
                        presenceSum += weight * amplitude * sample
                        presenceWeightSum += weight * amplitude
                    } else {
                        detailSum += weight * amplitude * sample
                        detailWeightSum += weight * amplitude
                    }
                }
                amplitude *= ENVELOPE_OCTAVE_GAIN
                scale *= 2.0
            }
            envelopeScratch[0] = if (presenceWeightSum <= 0.0) 0.5 else presenceSum / presenceWeightSum
            envelopeScratch[1] = if (detailWeightSum <= 0.0) 0.5 else detailSum / detailWeightSum
            return envelopeScratch[0]
        }

        /**
         * 细结构（[ENVELOPE_PRESENCE_OCTAVES] 之后的包络层）折算成浓淡乘子。
         *
         * 这是"成片"的关键一环：细结构只能在 [[DETAIL_FLOOR], 1] 之间**调制**，
         * 永远不能把云压成 0 —— 否则 33 km 一格的细层会在云系内部打出许多小孔，
         * 远看就是"一堆小块叠加"。
         *
         * @param detail 细结构包络值（0–1，均值 0.5）
         * @return 浓淡乘子，范围 `[DETAIL_FLOOR, 1]`
         */
        fun sheetDetailFactor(detail: Double): Double {
            if (!detail.isFinite()) return 1.0
            val share = smoothstep(DETAIL_LOW, DETAIL_HIGH, detail)
            return DETAIL_FLOOR + (1.0 - DETAIL_FLOOR) * share
        }

        /**
         * 风切位移（**纯函数**，单测直接测）：在切平面里沿东向推开一点采样方向。
         *
         * 为什么这样能得到"风蚀痕迹"：位移量由中层噪声（85 档）决定，相邻两格之间
         * 的错开量约为半格 ⇒ 云块被剪成**沿东向拉长**的丝状，边缘出现被风吹斜的撕口。
         * 这是对**采样坐标**做剪切，不是再叠一层纹理，所以不会增加画面上的高频噪点。
         *
         * 东向切向取自自转轴（天体坐标系的 Y）：`east = normalize(Y × dir)`。
         * 极点处 `|Y × dir| → 0`（没有东向），此时写回零位移 —— 极区云本来就该成片，
         * 归一化到零长度会得到 NaN，必须显式挡掉。
         *
         * 写入调用方给的 `out`（三元素）**而不是返回新数组**：这条函数在体积步进的
         * 每一次形状采样里都会走到，返回 `DoubleArray` 会让每帧多分配上兆字节
         * （`SurfaceViewAllocationTest` 的预算只有 64 KB/帧）。
         *
         * @param dirX/Y/Z 单位方向（天体坐标系）
         * @param shearUnits 位移幅度（方向单位；典型 ±[WIND_SHEAR_DIRECTION_UNITS]）
         * @param out 写入目标（三元素，可复用）
         */
        fun windShearDisplacement(
            dirX: Double,
            dirY: Double,
            dirZ: Double,
            shearUnits: Double,
            out: DoubleArray,
        ) {
            out[0] = 0.0
            out[1] = 0.0
            out[2] = 0.0
            if (!shearUnits.isFinite() || shearUnits == 0.0) return
            // east = Y × dir = (dirZ, 0, −dirX)
            val eastX = dirZ
            val eastZ = -dirX
            val eastLength = sqrt(eastX * eastX + eastZ * eastZ)
            if (eastLength <= 1.0e-9) return
            val scale = shearUnits / eastLength
            out[0] = eastX * scale
            out[2] = eastZ * scale
        }

        /**
         * 把云合成到**已经受过光**的地表色上（含云影），结果写进 [out]（线性光）。
         *
         * 顺序与 GLSL 一致：先按该点上空的低云覆盖压暗地表，再沿视线由低到高叠壳。
         * 从球外看，高壳更近，后画就自然在前 —— 所以壳按高度升序遍历。
         *
         * @param baseRed/Green/Blue 地表（或水面）已受光后的颜色（线性光，0–1）
         * @param surfaceDirX/Y/Z 地表命中点的单位方向（天体坐标系）
         * @param eyeBodyX/Y/Z 眼睛在天体坐标系下的位置（米）
         * @param radiusM 天体平均半径（米）
         * @param footprintM 一个像素覆盖的地表米数（米）
         * @param coverage 云量（0 = 无云）
         * @param sunDirX/Y/Z 指向主星的方向（天体坐标系，单位）
         * @param hazeRed/Green/Blue 大气散射色（线性光）
         * @param out 写入目标（复用容器）
         */
        @Suppress("LongParameterList")
        fun compositeInto(
            baseRed: Float,
            baseGreen: Float,
            baseBlue: Float,
            surfaceDirX: Double,
            surfaceDirY: Double,
            surfaceDirZ: Double,
            eyeBodyX: Double,
            eyeBodyY: Double,
            eyeBodyZ: Double,
            radiusM: Double,
            footprintM: Double,
            coverage: Double,
            sunDirX: Double,
            sunDirY: Double,
            sunDirZ: Double,
            hazeRed: Double,
            hazeGreen: Double,
            hazeBlue: Double,
            out: MutableLinearRgb,
        ) {
            if (coverage <= 0.001 || radiusM <= 0.0) {
                out.set(baseRed, baseGreen, baseBlue)
                return
            }

            // 云色：白，往该天体的大气散射色拉一截（火星暖、地球青白）。
            val litR = mix(CLOUD_WHITE_R, hazeRed * HAZE_GAIN + HAZE_LIFT, HAZE_MIX)
            val litG = mix(CLOUD_WHITE_G, hazeGreen * HAZE_GAIN + HAZE_LIFT, HAZE_MIX)
            val litB = mix(CLOUD_WHITE_B, hazeBlue * HAZE_GAIN + HAZE_LIFT, HAZE_MIX)

            // 云影：从地表点沿**太阳方向**求云带的透过率（与 GLSL `psCloudSunTransmittance`
            // 同一式，2026-11-28 起）。旧式是 `deckDensity(surfaceDir)` 的垂直投影：
            // 影子永远在云正下方、与云形逐像素同形，见
            // `docs/plans/2026-11-28-cloud-shadow-option-analysis.md`。
            val sunT =
                sunTransmittance(
                    surfaceDirX,
                    surfaceDirY,
                    surfaceDirZ,
                    sunDirX,
                    sunDirY,
                    sunDirZ,
                    radiusM,
                    footprintM,
                    coverage,
                    SHADOW_STEPS_CPU,
                )
            val shadow = 1.0 - SHADOW_STRENGTH * (1.0 - sunT)
            var accumulatedR = baseRed * shadow
            var accumulatedG = baseGreen * shadow
            var accumulatedB = baseBlue * shadow

            // 视线：眼睛 → 这颗地表点。壳求交与 GLSL 用同一个二次方程。
            var rayX = surfaceDirX * radiusM - eyeBodyX
            var rayY = surfaceDirY * radiusM - eyeBodyY
            var rayZ = surfaceDirZ * radiusM - eyeBodyZ
            val rayLength = sqrt(rayX * rayX + rayY * rayY + rayZ * rayZ)
            if (rayLength <= 0.0 || !rayLength.isFinite()) {
                out.set(accumulatedR.toFloat(), accumulatedG.toFloat(), accumulatedB.toFloat())
                return
            }
            rayX /= rayLength
            rayY /= rayLength
            rayZ /= rayLength

            for (shellIndex in deck.altitudesM.indices) {
                val shellWeight = shellAltitudeWeight(shellIndex, footprintM, deck)
                if (shellWeight <= 0.0) continue
                val shellRadiusM = radiusM + deck.altitudesM[shellIndex]
                val hitDistance =
                    shellHit(eyeBodyX, eyeBodyY, eyeBodyZ, rayX, rayY, rayZ, shellRadiusM)
                if (hitDistance < 0.0) continue

                var cloudX = eyeBodyX + rayX * hitDistance
                var cloudY = eyeBodyY + rayY * hitDistance
                var cloudZ = eyeBodyZ + rayZ * hitDistance
                val cloudLength = sqrt(cloudX * cloudX + cloudY * cloudY + cloudZ * cloudZ)
                if (cloudLength <= 0.0) continue
                cloudX /= cloudLength
                cloudY /= cloudLength
                cloudZ /= cloudLength

                val density =
                    shellDensity(cloudX, cloudY, cloudZ, radiusM, footprintM, coverage, shellIndex)
                if (density <= 0.0) continue

                // 受光（W2）：球壳版没有朝太阳的步进，用"密度越高越透不过去"近似透射率，
                // 其余（多散射 / 高度环境光 / 相位）与体积版同一条 `cloudLight`，
                // 这样 T1/T2 球壳路径与 T2 体积路径换绘制方式时云色不跳。
                val sunDot = cloudX * sunDirX + cloudY * sunDirY + cloudZ * sunDirZ
                val altitudeShare = deck.altitudeShareAt(deck.altitudesM[shellIndex])
                CloudField.cloudLight(
                    sunTransmittance = 1.0 - density * SHELL_DENSITY_TRANSMITTANCE_LOSS,
                    altitudeShare = altitudeShare,
                    sunDot = sunDot,
                    out = lightScratch,
                )
                val cloudR = litR * lightScratch[0]
                val cloudG = litG * lightScratch[1]
                val cloudB = litB * lightScratch[2]

                val alpha = (density * deck.alphaMax[shellIndex] * shellWeight).coerceIn(0.0, 1.0)
                accumulatedR += (cloudR - accumulatedR) * alpha
                accumulatedG += (cloudG - accumulatedG) * alpha
                accumulatedB += (cloudB - accumulatedB) * alpha
            }
            out.set(accumulatedR.toFloat(), accumulatedG.toFloat(), accumulatedB.toFloat())
        }

        /**
         * 云团遮罩：**跨格连续**的三维值噪声阈值场。
         *
         * 旧实现（2026-11-20 及以前）是"一个格子里画一个中心略偏、半径 0.60–0.95 的圆团"。
         * 半径大于半格宽 0.5 意味着球面探进邻格，而邻格只用自己的哈希、看不见这颗团，
         * 于是格界面上的遮罩从满密度硬跳到零 —— 云的轮廓全是**被立方格裁掉的直线段**
         * （[BUG-0156](../docs/bugs/BUG-0156-cloud-edge-polygon-cell-aliasing.md) 根因 A）。
         *
         * 现在改成 [ValueNoise3.value]：它在晶格点之间做 smootherstep 插值，格界面两侧
         * 是**同一条等值面**，遮罩处处连续（跨格一阶差 < 0.05，单测锁）。
         *
         * @param dirX/Y/Z 单位方向
         * @param scale 该频带的频率（[BAND_SCALES] 的一项）
         * @param noise 该壳的噪声实例（与包络、中层共用同一条混洗链，但频率不同 ⇒ 互不相关）
         * @return 0 = 晴空，1 = 云团中心
         */
        private fun puffMask(dirX: Double, dirY: Double, dirZ: Double, scale: Double, noise: ValueNoise3): Double {
            val sample = noise.value(dirX * scale, dirY * scale, dirZ * scale)
            val valueMask = smoothstep(PUFF_NOISE_LOW, PUFF_NOISE_HIGH, sample)
            if (WORLEY_WEIGHT <= 0.0) return valueMask
            // 形状核（W1）：值噪声保证云系的低频走向，worley 只把云块内部改成圆润凸起。
            // 两者用**不同的阈值**：反相 worley 的分布均值比值噪声低（格边多、团心少），
            // 沿用同一对阈值会让遮罩整体偏空，云量悄悄变少。
            val cellular = worleyMask(dirX * scale, dirY * scale, dirZ * scale, noise)
            val cellularMask = smoothstep(WORLEY_LOW, WORLEY_HIGH, cellular)
            return mix(valueMask, cellularMask, WORLEY_WEIGHT)
        }

        /**
         * 反相 worley（cellular）遮罩：0 = 格边（凹槽），1 = 团心（凸起）。
         *
         * 为什么需要它：值噪声的等值面在 2–3 个倍频之后仍是"云絮"，没有明确的团边界；
         * 反相 worley 的等值面天然是球状凸起 —— 人眼读成"积云"的正是这个形状。
         *
         * 方法出处：Steven Worley, *A Cellular Texture Basis Function*, SIGGRAPH 1996
         * （公开文献，按 `algorithm-provenance.mdc` 第 1 档就地实现）。
         *
         * @param sampleX/Y/Z 已乘频率的采样坐标（格单位）
         * @param noise 提供 3×3×3 邻域的晶格哈希（[ValueNoise3.cellHash]）
         * @return `[0, 1]`
         */
        private fun worleyMask(sampleX: Double, sampleY: Double, sampleZ: Double, noise: ValueNoise3): Double {
            val baseX = kotlin.math.floor(sampleX)
            val baseY = kotlin.math.floor(sampleY)
            val baseZ = kotlin.math.floor(sampleZ)
            val cellX = baseX.toInt()
            val cellY = baseY.toInt()
            val cellZ = baseZ.toInt()
            val fractionalX = sampleX - baseX
            val fractionalY = sampleY - baseY
            val fractionalZ = sampleZ - baseZ
            var nearest = Double.MAX_VALUE
            for (offsetZ in -1..1) {
                for (offsetY in -1..1) {
                    for (offsetX in -1..1) {
                        val x = cellX + offsetX
                        val y = cellY + offsetY
                        val z = cellZ + offsetZ
                        // 三次排列取三个独立分量：同一 64 位混洗的三个不同投影，
                        // 相关性远低于"三个分量都用同一个值"。零分配，热循环里可直接调。
                        val jitterX = noise.cellHash(x, y, z)
                        val jitterY = noise.cellHash(y, z, x)
                        val jitterZ = noise.cellHash(z, x, y)
                        val deltaX = offsetX + jitterX - fractionalX
                        val deltaY = offsetY + jitterY - fractionalY
                        val deltaZ = offsetZ + jitterZ - fractionalZ
                        val distance = deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ
                        if (distance < nearest) nearest = distance
                    }
                }
            }
            return (1.0 - sqrt(nearest)).coerceIn(0.0, 1.0)
        }

        /**
         * 视线与一张云壳的最近交点距离（米）；眼睛在壳内或没打到时返回 -1。
         *
         * 解 `|eye + t·ray|² = shellRadius²`，取近根（`-b - sqrt(discriminant)`）。
         */
        private fun shellHit(
            eyeX: Double,
            eyeY: Double,
            eyeZ: Double,
            rayX: Double,
            rayY: Double,
            rayZ: Double,
            shellRadiusM: Double,
        ): Double {
            val b = eyeX * rayX + eyeY * rayY + eyeZ * rayZ
            val c = eyeX * eyeX + eyeY * eyeY + eyeZ * eyeZ - shellRadiusM * shellRadiusM
            val discriminant = b * b - c
            if (discriminant <= 0.0) return -1.0
            val t = -b - sqrt(discriminant)
            return if (t > 0.0) t else -1.0
        }
    }
}

/** 平滑阶跃（两端斜率 0），与 GLSL `smoothstep` 同一语义。 */
internal fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
    if (edge0 == edge1) return if (x < edge0) 0.0 else 1.0
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}

/** 线性插值。 */
internal fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t

/**
 * 切向参考轴的退化判据**已统一到 [PoleGuard]**（`cos 1.81° ≈ 0.9995`）。
 *
 * 2026-11-21 这里曾有一份独立的 `0.97`，与 `phaseBasisOf` 同值、与 `SurfaceGeo` 的
 * 1.8° 不同值 ⇒ 纬度 75.9°–88.2° 的东向出现两套答案（2026-11-22 实测 76.5° 夹角 126.2°）。
 * 现在云场只调用 `PoleGuard.isParallel(...)`，**不要在本文件重新定义阈值**。
 */

/** 面积平均的四个方位角（弧度）：正交十字，避免任意方向的采样偏置。 */
private val PROXY_SAMPLE_AZIMUTHS = doubleArrayOf(0.0, Math.PI / 2.0, Math.PI, Math.PI * 1.5)

