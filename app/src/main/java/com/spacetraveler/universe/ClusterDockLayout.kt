package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.math.fnv1a64

/**
 * 停靠在**星系团 / 星系群**旁时，60° 视场里画什么（纯数据）。
 *
 * ## 负责人原话
 *
 * 2026-11-16 10:05（第一版）：
 *
 * > 光点加大量大小不一的星系贴图集合，以及大面积与星系团光谱对应的体积雾
 *
 * 2026-11-16 11:56（**第二版修正**，模拟器截图之后）：
 *
 * > 星系贴图太统一了，应该形象各异，角度不同，并且只有少数几个距离飞船近的才能看清，
 * > 其他大多数都是光点，从宇宙真实尺度看全角 60 度观察星系团，更多的应该是稀薄的体积雾
 * > 以及很多星系光点，极少数距离较近的星系可勉强看清星系贴图，星系团不应该如图所示那样的密集
 *
 * 2026-11-16 12:20（**第三版：只调雾**）：
 *
 * > 雾再薄一档：不透明度压到 0.03–0.10，并把雾片做得更大更软，消掉"团块"感
 *
 * 所以一屏里有**四件**东西，从"看得最清"到"只提供底色"：
 *
 * | 层 | 数量 | 角径 | 视觉作用 |
 * | --- | --- | --- | --- |
 * | 核心光点 | 1（列表第 0 项） | [CORE_HALF_ANGLE_DEG] | 团中心那团叠加光 |
 * | **近邻星系**（可辨形态） | [MIN_NEAR_SPRITE_COUNT]–[MAX_NEAR_SPRITE_COUNT] | 0.30°–0.95° | 极少数"贴着看"的星系，能认出旋臂 / 椭圆 |
 * | **星系光点** | [MIN_POINT_COUNT]–[MAX_POINT_COUNT] | 0.045°–0.12° | 绝大多数成员：1–3 px 的点，读作亮度而不是形状 |
 * | 体积雾 | [FOG_PUFF_COUNT] 片 | 12°–22° | 团内弥漫光：稀薄、铺满包络、看不出单片的边 |
 *
 * ## 为什么第二版要拆成"近邻 + 光点"
 *
 * 第一版把 120–300 片、每片最大 4.5° 的贴图一起撒进 60°，得到的是"一屏星系贴纸"：
 * 每一片都够大、都看得清、都朝同一个方向（切平面基固定），一眼就看出是复制的。
 * 而真实尺度下**团的成员几乎全部小到不可分辨**，能量集中在两处：少数近邻的形态，
 * 以及大量成员叠加出的弥漫光。拆成两层之后，片数总量上去了（更像"团"）、
 * 单片的角径下来了（不再是贴纸墙）。
 *
 * ## 角位置是显示约定，不是物理位置
 *
 * 星表里没有团的逐成员坐标（群表只有成员数），所以这里**不假装**算真实分布：
 *
 * | 量 | 约定 | 为什么 |
 * | --- | --- | --- |
 * | 包络 | 默认 [SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG]（半角 30° = 全角 60°） | 与行星系停靠同一条构图（负责人同日定） |
 * | 近邻角距 | 6.5° … 15°（× 包络缩放），按 `u^0.9` 取 | 最内侧要落在 6° 核心光点之外，"距离较近"才读得出来 |
 * | 光点角距 | 1.5° … 包络 − 1°，按 `u^0.85` 取 | 中心密、边缘疏；线性取会得到一张均匀的网 |
 * | 方位 | 黄金角 137.5° 递增 + 小抖动 | 黄金角在 900 项之后仍不会叠出辐条；抖动避免"像算出来的" |
 * | 近邻尺寸 | 幂律（`u^2.0`）：少数大、多数小 | 一律同尺寸会立刻被看出是复制粘贴 |
 * | 光点尺寸 | 均匀取 0.045°–0.12° | 都是"不可分辨"，尺寸差异没有视觉意义，只求不呆板 |
 * | **转角** | 0–360° 均匀取（[VoidGalaxy.rollDegrees]） | 星系在天上的位置角是随机的；朝向一致 = "同一张图旋转 0°" |
 *
 * ## 颜色 / 形态从哪来
 *
 * 星表**没有**团的分光测光，也没有成员形态。所以：
 *
 * - **形态与色调**走 [GalacticSkyLayout.morphologyOfGalaxy] / [tintOfGalaxy]（与虚空档同一个函数）：
 *   同一个 id 是旋涡还是椭圆、偏蓝还是偏橙，两处必须一致 —— 否则会出现
 *   "在团外看是蓝色旋涡、贴到团前面变成橙色椭圆"。
 *   该函数**按 id 分派形态大类与阶段码**（8 旋涡 + 8 棒旋 + 8 椭圆），
 *   所以同一屏里不会只有两种贴图。
 * - **整体色温**由 [spectrumOf] 按成员数给（富团偏黄白、稀疏群偏蓝白）。
 *   这是**渲染印象**，不是实测色指数；资料区只允许写 [VirtualDesignation.NO_DATA_NOTE] 那一句。
 *
 * ## 纯函数
 *
 * 不碰 SDK、不读时钟、不用全局 `Random`（种子一律 `fnv1a64("<团 id>/dock<序号>")`）。
 * 同一个团在任何设备、任何启动顺序下都是同一张构图，回访不会变成另一次随机。
 */
object ClusterDockLayout {

    /** 能看清形态的近邻星系数下限。4 片已经足够读出"大小不一"，再多就回到贴纸墙。 */
    const val MIN_NEAR_SPRITE_COUNT = 4

    /** 近邻星系数上限：这是"极少数"的硬指标，超过 7 片就不再是"少数"。 */
    const val MAX_NEAR_SPRITE_COUNT = 7

    /**
     * 每多一个星表成员加几片近邻星系。
     *
     * 0.01：500 个成员的富团 → `4 + 5 = 9` → 被 [MAX_NEAR_SPRITE_COUNT] 夹到 7。
     * 只让富团多一两片，**不允许**成员数把这一层推回"贴纸墙"。
     */
    private const val NEAR_SPRITES_PER_MEMBER = 0.01f

    /** 星系光点数下限：少于 320 片读不出"很多"，只像零星几颗。 */
    const val MIN_POINT_COUNT = 320

    /** 星系光点数上限：900 片已铺满 60°，再多只是重复填充同一片像素。 */
    const val MAX_POINT_COUNT = 900

    /** 每多一个星表成员加几个光点（1.4：500 成员的富团直接到上限）。 */
    private const val POINTS_PER_MEMBER = 1.4f

    /**
     * 近邻星系的最内侧角距（度）。
     *
     * 6.5° 而不是 0：核心光点的半角是 6°（[CORE_HALF_ANGLE_DEG]），可辨星系压在核心上
     * 会被那团叠加光洗掉旋臂，玩家只会看到"中心一团亮" —— 而这一层的存在意义就是
     * "极少数距离较近的星系**可勉强看清贴图**"。6.5° 让最内侧那一片刚好落在核心之外。
     */
    const val NEAR_INNERMOST_OFFSET_DEG = 6.5f

    /**
     * 近邻星系的最外侧角距（度）。
     *
     * 15°：再往外就与"远处光点"混在一起，读不出"这几片离得近"。
     * 包络缩到 25°（滑行起点）时按比例缩，构图不会先大后小。
     */
    const val NEAR_OUTERMOST_OFFSET_DEG = 15f

    /** 近邻星系的最小半角（度）：0.30° ≈ 16 px 全宽，再小就认不出旋臂。 */
    const val NEAR_MIN_HALF_ANGLE_DEG = 0.30f

    /** 近邻星系的最大半角（度）：0.95° ≈ 50 px 全宽，再大会把核心光点盖住。 */
    const val NEAR_MAX_HALF_ANGLE_DEG = 0.95f

    /** 星系光点的最小半角（度）：0.045° ≈ 1.2 px（26 px/°），低到只剩一个点。 */
    const val POINT_MIN_HALF_ANGLE_DEG = 0.045f

    /** 星系光点的最大半角（度）：0.12° ≈ 3 px，再大就开始"像小星系"而不是点。 */
    const val POINT_MAX_HALF_ANGLE_DEG = 0.12f

    /**
     * 光点最内侧的角距（度）。
     *
     * 1.5° 而不是 0：核心光点的半角是 6°，点进核心只会被它吞掉，
     * 白白吃掉片数且让"中心最密"读成"中心一片糊"。
     */
    private const val POINT_CENTER_OFFSET_DEG = 1.5f

    /** 最外侧贴图与包络之间的余量（度）：外边缘正好抵到包络，不越界。 */
    const val OUTERMOST_MARGIN_DEG = 1f

    /**
     * 核心光点的半角（度）。
     *
     * 6°（全角 12°）：玩家**贴在团前面**，核心要读出"团中心那一大团叠加光"的体积，
     * 又不能吃满 60°（吃满就没有成员的位置了）。
     */
    const val CORE_HALF_ANGLE_DEG = 6f

    /** 近邻角距分布的指数 `u^0.9`：略偏中心，但不至于全挤在核心上。 */
    private const val NEAR_RADIUS_POWER = 0.9f

    /** 近邻尺寸分布的指数 `u^2.0`（少数大、多数小）。 */
    private const val NEAR_SIZE_POWER = 2.0f

    /** 光点角距分布的指数 `u^0.85`（中心密、边缘疏）。 */
    private const val POINT_RADIUS_POWER = 0.85f

    /** 方位角的黄金角步进（度）：约 `360 / φ²`，900 项之后仍不叠辐条。 */
    private const val GOLDEN_ANGLE_DEG = 137.50776f

    /** 方位抖动幅度（度）：黄金角本身已不规则，这里只打散"严格递推"的痕迹。 */
    private const val AZIMUTH_JITTER_DEG = 6f

    /**
     * 雾团数：72 片大而暗的柔边贴图，重叠起来读作一团弥漫光。
     *
     * 48 → 96（第二版）→ **72（第三版）**：第二版靠"片数多"铺满，结果是 96 个亮核叠出
     * 一堆可见的云团（负责人 2026-11-16 12:20：雾要**更薄、更软**）。
     * 第三版反过来走**少而大**：单片角径从 9°–16° 抬到 12°–22°，片数降到 72，
     * 每一片都超过云团间距，重叠处连成一片而不是一坨一坨。
     */
    const val FOG_PUFF_COUNT = 72

    /** 雾团的最小角距（度）：中心留给核心光点，否则雾会把"团中心那一点"糊平。 */
    private const val FOG_CENTER_OFFSET_DEG = 2f

    /** 雾团的角距分布指数：`u^0.8`，比第一版的 `0.55` 更均匀 —— 雾要铺满，不是堆在中心。 */
    private const val FOG_RADIUS_POWER = 0.8f

    /** 雾团的最小半角（度）：12° × 2 = 24°，单片就覆盖 1/3 个包络，边缘不再读成"一坨云"。 */
    private const val FOG_MIN_HALF_ANGLE_DEG = 12f

    /**
     * 雾团的最大半角（度）：22° × 2 = 44°，单片跨过 2/3 个包络。
     *
     * 再大就会把**整个团糊成一块**（负责人要的是"铺满"而不是"一块板"），
     * 且四边形越接近切平面极限，边缘畸变越明显。
     */
    private const val FOG_MAX_HALF_ANGLE_DEG = 22f

    /**
     * 雾的亮度系数：`不透明度 × 0.40`。
     *
     * 不透明度是 0.03–0.10（见 [fogOf]），乘完 0.012–0.040，比近邻星系（0.6–0.78）
     * **低一个数量级以上**。实测依据（模拟器，2026-11-16）：第二版 96 片 × 0.05–0.17
     * 时雾区中位亮度 76/255（sRGB），已经读成"棕色烟"；第三版把重叠量（片数 × 立体角）
     * 提到约 1.4 倍，系数从 0.9 压到 0.40，合成后约为第二版的 0.55 倍，
     * 目标是中位亮度 30–50/255 —— 一层能看出形状、但挡不住任何贴图的薄雾。
     */
    private const val FOG_BRIGHTNESS_PER_OPACITY = 0.40f

    /** 近邻星系的基础亮度（与 `VoidSkyLayout.GALAXY_BRIGHTNESS` 同一个量级）。 */
    private const val NEAR_BRIGHTNESS = 0.78f

    /** 由中心到边缘的亮度衰减比例：0.35 表示最外圈只剩 65%。 */
    private const val NEAR_EDGE_DIMMING = 0.35f

    /**
     * 星系光点的基础亮度。
     *
     * 0.42：点只有 1–3 px，单个太暗就看不见、太亮会连成一片噪声。
     * 它比近邻星系暗（0.78），保证"能看清的那几片"始终是画面的视觉主体。
     */
    private const val POINT_BRIGHTNESS = 0.42f

    /** 光点由中心到边缘的衰减比例：0.55（外圈只剩 45%）。 */
    private const val POINT_EDGE_DIMMING = 0.55f

    /** 核心光点的亮度：大量星系的叠加光是"暗而大"，不能像单颗恒星那样亮。 */
    private const val CORE_BRIGHTNESS = 0.38f

    /** 富团（成员多）的积分星光色：偏黄白（早型椭圆占多数）。 */
    private val RICH_CLUSTER_RED = 1.0f
    private val RICH_CLUSTER_GREEN = 0.90f
    private val RICH_CLUSTER_BLUE = 0.76f

    /** 稀疏群的积分星光色：偏蓝白（晚型旋涡占比高）。 */
    private val SPARSE_GROUP_RED = 0.82f
    private val SPARSE_GROUP_GREEN = 0.90f
    private val SPARSE_GROUP_BLUE = 1.0f

    /**
     * 成员数达到多少算"富团"（色温取富团那一档）。
     *
     * 50：Cosmicflows-4 的群表里绝大多数群只有个位数成员，超过 50 的已经算密集；
     * 拿它当分界能让"两个团颜色不一样"一眼看出来，又不至于把普通群都染成蓝色。
     */
    const val RICH_CLUSTER_MEMBER_COUNT = 50

    /**
     * 近邻星系的色调里掺多少"团整体色温"。
     *
     * 0.35：让富团整体偏暖、稀疏群整体偏冷，同时保留单个星系的旋涡蓝 / 椭圆橙。
     * 取 1.0 就全都一样（看不出谁是谁），取 0 就完全读不出"这个团的颜色"。
     */
    private const val SPECTRUM_BLEND = 0.35f

    /** 星系光点的色调里掺多少"团整体色温"（0.75：点太小，读不出单星系的颜色）。 */
    private const val POINT_SPECTRUM_BLEND = 0.75f

    /**
     * 停靠构图里"能看清形态"的近邻星系数。
     *
     * @param memberCount 星表 / 目标表给出的成员数（`<= 0` 时取下限）
     * @return `[MIN_NEAR_SPRITE_COUNT, MAX_NEAR_SPRITE_COUNT]` 之间的片数
     */
    fun nearSpriteCountOf(memberCount: Int): Int {
        val extra = (memberCount.coerceAtLeast(0) * NEAR_SPRITES_PER_MEMBER).toInt()
        return (MIN_NEAR_SPRITE_COUNT + extra).coerceIn(MIN_NEAR_SPRITE_COUNT, MAX_NEAR_SPRITE_COUNT)
    }

    /**
     * 停靠构图里"只当光点"的星系数。
     *
     * @param memberCount 星表 / 目标表给出的成员数（`<= 0` 时取下限）
     * @return `[MIN_POINT_COUNT, MAX_POINT_COUNT]` 之间的片数
     */
    fun pointCountOf(memberCount: Int): Int {
        val extra = (memberCount.coerceAtLeast(0) * POINTS_PER_MEMBER).toInt()
        return (MIN_POINT_COUNT + extra).coerceIn(MIN_POINT_COUNT, MAX_POINT_COUNT)
    }

    /**
     * 团的积分星光色（渲染印象，不是实测色指数）。
     *
     * @param memberCount 成员数
     * @return 色温档；富团偏黄白、稀疏群偏蓝白
     */
    fun spectrumOf(memberCount: Int): SkyTint =
        if (memberCount >= RICH_CLUSTER_MEMBER_COUNT) {
            SkyTint(RICH_CLUSTER_RED, RICH_CLUSTER_GREEN, RICH_CLUSTER_BLUE)
        } else {
            SkyTint(SPARSE_GROUP_RED, SPARSE_GROUP_GREEN, SPARSE_GROUP_BLUE)
        }

    /**
     * 把一整个团摊成停靠构图。
     *
     * 返回顺序固定：**核心 → 近邻星系 → 星系光点**。调用方只按顺序整表交给渲染层，
     * 不需要分辨哪一片是"能看清的"（这一点由角径与亮度自己表达）。
     *
     * @param cluster 星系团 / 星系群目标（提供中心方向、id 与显示名）
     * @param memberCount 成员数（星表值；只影响片数与色温，不影响包络）
     * @param envelopeHalfAngleDeg 包络半角（度）：停稳 30°、滑行起点 25°（见 [DockingSweep]）
     * @return 核心在前、其后近邻与光点的 [VoidGalaxy] 列表；包络非正 / 方向退化时返回空列表
     */
    fun galaxiesOf(
        cluster: WarpTarget,
        memberCount: Int,
        envelopeHalfAngleDeg: Float = SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG,
    ): List<VoidGalaxy> {
        if (!envelopeHalfAngleDeg.isFinite() || envelopeHalfAngleDeg <= 0f) return emptyList()
        val forward = forwardOf(cluster)
        val basis = tangentBasisOf(forward)
        val spectrum = spectrumOf(memberCount)
        val core = coreOf(cluster, forward, envelopeHalfAngleDeg, spectrum)
        val near =
            nearSpritesOf(
                cluster = cluster,
                forward = forward,
                basis = basis,
                memberCount = memberCount,
                envelopeHalfAngleDeg = envelopeHalfAngleDeg,
                spectrum = spectrum,
            )
        val points =
            pointsOf(
                cluster = cluster,
                forward = forward,
                basis = basis,
                memberCount = memberCount,
                envelopeHalfAngleDeg = envelopeHalfAngleDeg,
                spectrum = spectrum,
            )
        return listOf(core) + near + points
    }

    /**
     * 停靠时那片体积雾的参数（纯数据，网格由渲染层建）。
     *
     * @param cluster 团目标
     * @param memberCount 成员数（决定色温档与不透明度）
     * @param envelopeHalfAngleDeg 包络半角（度）
     * @return 雾的色与不透明度；包络非法时返回 `null`
     */
    fun fogOf(
        cluster: WarpTarget,
        memberCount: Int,
        envelopeHalfAngleDeg: Float = SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG,
    ): ClusterDockFog? {
        if (!envelopeHalfAngleDeg.isFinite() || envelopeHalfAngleDeg <= 0f) return null
        val spectrum = spectrumOf(memberCount)
        // 不透明度随成员数增长但有上限：雾只是"团的弥漫光"，不该盖住任何贴图。
        // 0.03 + 0.07 × min(成员数 / 200, 1) ⇒ 稀疏群 0.03、200 个成员以上 0.10
        //
        // 三版沿革（负责人三次反馈）：
        // - 第一版 0.10–0.35、48 片 → "一块棕色板子"
        // - 第二版 0.05–0.17、96 片 → 片数多但每片带亮核，读成一堆褐色云团（实测中位 RGB(152,60,5)）
        // - **第三版 0.03–0.10、72 片**、单片角径抬到 12°–22°、换柔边格：要的是"能看出形状、
        //   挡不住任何贴图"的一层薄雾
        val opacity = 0.03f + 0.07f * (memberCount.coerceAtLeast(0) / 200f).coerceIn(0f, 1f)
        return ClusterDockFog(
            direction = forwardOf(cluster),
            halfAngleDegrees = envelopeHalfAngleDeg,
            red = spectrum.red,
            green = spectrum.green,
            blue = spectrum.blue,
            opacity = opacity,
            label = "${cluster.name} 弥漫光",
        )
    }

    /**
     * 把体积雾摊成一组**又大又暗**的贴图，与成员贴图同一次提交（一个 mesh、一次 draw call）。
     *
     * ## 为什么不用"顶点色渐变的一张盘"（2026-11-16 决定）
     *
     * 顶点色渐变的盘要求一条"无贴图 + 顶点色"的材质通道，而本项目的加法天体层全部
     * 走「形态图集 + 顶点色当亮度」这一条已验通道。为了雾再开一条没验过的渲染路径，
     * 代价是"模拟器里可能整层看不见"，收益只是边缘更柔一点。
     *
     * 改用**少量大角径、极低亮度的柔边贴图彼此重叠**：重叠处自然更亮、边缘自然更淡，
     * 径向的"中心浓、边缘稀"由角距分布（`u^0.8`）给。它们读起来是一团弥漫光，
     * 而不是几十个星系 —— 亮度只有近邻星系的约 1/20，且尺寸远大于它们。
     *
     * ## 为什么雾的贴图**不用** `morphologyOfGalaxy`，也不用椭圆星系格
     *
     * `morphologyOfGalaxy` 按 id 分派形态大类（旋涡 / 棒旋 / 椭圆），给雾用会撒出一堆小漩涡 ——
     * 雾的语义是"没有天体身份的一片光"。
     * 第二版退一步用了"椭圆星系格"，仍然不对：椭圆格中心是**核球**（全格最亮），
     * 72–96 个亮核叠出来是一堆可见的褐色云团，且核球色度偏红（实测 RGB(152,60,5)）。
     * 第三版改用 [fogTileOf] 选出的"柔边格组合"（冷 3 : 暖 1），见该函数的说明。
     *
     * ## 为什么单独一个函数，而不并进 [galaxiesOf]
     *
     * [galaxiesOf] 的契约是"核心 + 近邻 + 光点"，片数被测试钉在
     * `nearSpriteCountOf + pointCountOf + 1`。
     * 雾是**另一层语义**（没有天体身份、不参与"这是哪个星系"的读法），
     * 所以调用方拿到两份列表、拼起来一起交给渲染层（`showVoidGalaxies(galaxies + puffs)`）。
     *
     * @param cluster 团目标
     * @param memberCount 成员数（只影响色温与浓度，不影响包络）
     * @param envelopeHalfAngleDeg 包络半角（度）：雾的角距与单片角径**都按它等比缩放**，
     *   边缘同样不许越出它（停靠期真实位移会把包络压到 1° 以下，雾必须跟着缩）
     * @return 雾的贴图列表；包络非法时返回空列表
     */
    fun fogPuffsOf(
        cluster: WarpTarget,
        memberCount: Int,
        envelopeHalfAngleDeg: Float = SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG,
    ): List<VoidGalaxy> {
        val fog = fogOf(cluster, memberCount, envelopeHalfAngleDeg) ?: return emptyList()
        val forward = forwardOf(cluster)
        val basis = tangentBasisOf(forward)
        // **整层随包络等比收缩**（与近邻 / 光点同一套规则）：停靠时包络可能被真实位移压到 1°
        // 以下，若雾的角距与单片角径仍按 30° 那套绝对值铺，画面里就会留下一个 28° 宽的
        // 淡光晕 —— 结构已经缩成一个点，雾却还是原来那么大（实测 2026-11-16 14:09）。
        val scale = envelopeHalfAngleDeg / SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG
        val centerOffset = FOG_CENTER_OFFSET_DEG * scale
        val minHalfAngle = FOG_MIN_HALF_ANGLE_DEG * scale
        val maxHalfAngle = FOG_MAX_HALF_ANGLE_DEG * scale
        val outermostOffset =
            (envelopeHalfAngleDeg - OUTERMOST_MARGIN_DEG)
                .coerceAtMost(envelopeHalfAngleDeg - minHalfAngle)
                .coerceAtLeast(centerOffset)
        val span = outermostOffset - centerOffset
        return (0 until FOG_PUFF_COUNT).map { index ->
            val random = SplitMix64(fnv1a64("${cluster.id}/fog$index"))
            val radiusSample = random.nextDouble().toFloat()
            val sizeSample = random.nextDouble().toFloat()
            val azimuthJitter = (random.nextDouble().toFloat() * 2f - 1f) * AZIMUTH_JITTER_DEG
            val rollDegrees = random.nextDouble().toFloat() * FULL_TURN_DEG
            val offsetDegrees = centerOffset + span * radiusSample.pow(FOG_RADIUS_POWER)
            val azimuthDegrees =
                ((index * GOLDEN_ANGLE_DEG + azimuthJitter) % 360f + 360f) % 360f
            val budget = (envelopeHalfAngleDeg - offsetDegrees).coerceAtLeast(minHalfAngle)
            val halfAngleDegrees =
                (minHalfAngle + (maxHalfAngle - minHalfAngle) * sizeSample)
                    .coerceIn(minHalfAngle, budget)
            // 色温 = 团的光谱色；亮度 = 雾的不透明度 × 一档基础亮度（远低于近邻星系）
            val luminance = fog.opacity * FOG_BRIGHTNESS_PER_OPACITY
            VoidGalaxy(
                direction = offsetDirectionOf(forward, basis, offsetDegrees, azimuthDegrees),
                halfAngleDegrees = halfAngleDegrees,
                tileIndex = fogTileOf(index),
                red = fog.red * luminance,
                green = fog.green * luminance,
                blue = fog.blue * luminance,
                label = "${cluster.name} 雾 ${index + 1}",
                rollDegrees = rollDegrees,
            )
        }
    }

    /**
     * 雾第 `index` 片用图集哪一格。
     *
     * ## 为什么不用星系格（第二版的写法）
     *
     * 第二版用 `galaxyTileOf(ELLIPTICAL 0..3)`。那两个问题都是实测出来的（模拟器截图取色）：
     *
     * 1. **格心太亮**：椭圆星系的核球是全格最亮处，96 个亮核叠出来就是 96 团可见的云，
     *    读起来像褐色烟团，而不是"弥漫光"。
     * 2. **色度太红**：星系格的色度由 `GalaxySpectrum` 烘，富星系核球偏红；
     *    实测雾区中位色 **RGB(152, 60, 5)** —— 蓝通道几乎为 0，是一片砖红色。
     *
     * ## 现在的组合（3 冷 : 1 暖）
     *
     * - 冷：[TILE_REFLECTION_HAZE]（反射星云晕，12000 K 照明星连续谱），径向轮廓在
     *   图集里最平（`中心 129 / 半程 59 / 边缘 20`），是把"一片"摊成"一层"的唯一一格。
     * - 暖：[FOG_WARM_TILE]（E2 椭圆，径向轮廓 `207/90/15`，是椭圆格里最平的一格）。
     *
     * 按 3:1 相加的色度约 `(0.82, 0.74, 0.74)`（≈ 5200 K 的暖白），既不是砖红也不是纯蓝；
     * 两格都是**已烘色**格，所以顶点色只承担亮度 —— 与近邻星系 / 光点同一条通道。
     *
     * @param index 雾片序号（0 起）
     * @return 图集格号
     */
    private fun fogTileOf(index: Int): Int =
        if (index % FOG_WARM_TILE_EVERY == FOG_WARM_TILE_EVERY - 1) FOG_WARM_TILE else FOG_COOL_TILE

    /**
     * 目标方向归一化；退化（零向量 / NaN）时退回 [Vec3.FORWARD]。
     *
     * @param cluster 团目标
     */
    private fun forwardOf(cluster: WarpTarget): Vec3 =
        cluster.direction.normalized().let { if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it }

    /** 核心光点：方向就是团中心（= 停靠时的船头），永远排在列表第一项。 */
    private fun coreOf(
        cluster: WarpTarget,
        forward: Vec3,
        envelopeHalfAngleDeg: Float,
        spectrum: SkyTint,
    ): VoidGalaxy {
        // 核心半角跟着包络一起缩：滑行起点（25°）那一刻核心也必须小一圈，
        // 否则"长到 30°"的那 4 s 里只有成员在动、核心不动，看起来像两层东西错位。
        val scale = envelopeHalfAngleDeg / SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG
        val halfAngle = (CORE_HALF_ANGLE_DEG * scale).coerceAtLeast(NEAR_MIN_HALF_ANGLE_DEG)
        return VoidGalaxy(
            direction = forward,
            halfAngleDegrees = halfAngle,
            // 核心是"叠加光"，不是某个星系：固定椭圆格，别把旋臂画到团心上
            tileIndex = galaxyTileOf(GalaxyMorphology(GalaxyClass.ELLIPTICAL, CORE_STAGE)),
            red = spectrum.red * CORE_BRIGHTNESS,
            green = spectrum.green * CORE_BRIGHTNESS,
            blue = spectrum.blue * CORE_BRIGHTNESS,
            label = "${cluster.name} 核心",
        )
    }

    /**
     * 近邻星系：**极少数**能看清形态的贴片（[nearSpriteCountOf] 片）。
     *
     * 角距、尺寸、方位、转角与色调全部由团 id 确定性派生。
     */
    private fun nearSpritesOf(
        cluster: WarpTarget,
        forward: Vec3,
        basis: SkyTangentBasis,
        memberCount: Int,
        envelopeHalfAngleDeg: Float,
        spectrum: SkyTint,
    ): List<VoidGalaxy> {
        val count = nearSpriteCountOf(memberCount)
        // 包络缩到 25° 时整层等比收缩：滑行的 4 s 里"长出来"的必须是同一张构图
        val scale = envelopeHalfAngleDeg / SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG
        val innermost = NEAR_INNERMOST_OFFSET_DEG * scale
        val outermost =
            (NEAR_OUTERMOST_OFFSET_DEG * scale)
                .coerceAtMost(envelopeHalfAngleDeg - NEAR_MAX_HALF_ANGLE_DEG)
                .coerceAtLeast(innermost)
        val span = outermost - innermost
        return (0 until count).map { index ->
            val key = "${cluster.id}/dock$index"
            val random = SplitMix64(fnv1a64(key))
            val radiusSample = random.nextDouble().toFloat()
            val sizeSample = random.nextDouble().toFloat()
            val azimuthJitter = (random.nextDouble().toFloat() * 2f - 1f) * AZIMUTH_JITTER_DEG
            val rollDegrees = random.nextDouble().toFloat() * FULL_TURN_DEG
            val offsetDegrees = innermost + span * radiusSample.pow(NEAR_RADIUS_POWER)
            val azimuthDegrees =
                ((index * GOLDEN_ANGLE_DEG + azimuthJitter) % 360f + 360f) % 360f
            // 外边缘不许越过包络：越界的那一片会让"停稳 60° 全角"变成 62°，构图对不上
            val budget =
                (envelopeHalfAngleDeg - offsetDegrees).coerceAtLeast(NEAR_MIN_HALF_ANGLE_DEG)
            val halfAngleDegrees =
                scale *
                    (NEAR_MIN_HALF_ANGLE_DEG +
                        (NEAR_MAX_HALF_ANGLE_DEG - NEAR_MIN_HALF_ANGLE_DEG) *
                        sizeSample.pow(NEAR_SIZE_POWER))
            val dimming = 1f - NEAR_EDGE_DIMMING * (offsetDegrees / envelopeHalfAngleDeg)
            val tint = blend(GalacticSkyLayout.tintOfGalaxy(key), spectrum, SPECTRUM_BLEND)
            VoidGalaxy(
                direction = offsetDirectionOf(forward, basis, offsetDegrees, azimuthDegrees),
                halfAngleDegrees = halfAngleDegrees.coerceIn(NEAR_MIN_HALF_ANGLE_DEG * scale, budget),
                tileIndex = galaxyTileOf(GalacticSkyLayout.morphologyOfGalaxy(key)),
                red = tint.red * NEAR_BRIGHTNESS * dimming,
                green = tint.green * NEAR_BRIGHTNESS * dimming,
                blue = tint.blue * NEAR_BRIGHTNESS * dimming,
                label = "${cluster.name} 近邻 ${index + 1}",
                rollDegrees = rollDegrees,
            )
        }
    }

    /**
     * 星系光点：**绝大多数**成员，1–3 px，读作亮度而不是形状（[pointCountOf] 片）。
     *
     * 尺寸与亮度都远小于 [nearSpritesOf]：这一层的作用是把"团的成员很多"这件事
     * 用像素密度表达出来，而不是让人去看它们的形状。
     */
    private fun pointsOf(
        cluster: WarpTarget,
        forward: Vec3,
        basis: SkyTangentBasis,
        memberCount: Int,
        envelopeHalfAngleDeg: Float,
        spectrum: SkyTint,
    ): List<VoidGalaxy> {
        val count = pointCountOf(memberCount)
        val scale = envelopeHalfAngleDeg / SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG
        val innermost = POINT_CENTER_OFFSET_DEG * scale
        val outermost =
            (envelopeHalfAngleDeg - OUTERMOST_MARGIN_DEG)
                .coerceAtMost(envelopeHalfAngleDeg - POINT_MAX_HALF_ANGLE_DEG)
                .coerceAtLeast(innermost)
        val span = outermost - innermost
        return (0 until count).map { index ->
            val key = "${cluster.id}/pt$index"
            val random = SplitMix64(fnv1a64(key))
            val radiusSample = random.nextDouble().toFloat()
            val sizeSample = random.nextDouble().toFloat()
            val azimuthJitter = (random.nextDouble().toFloat() * 2f - 1f) * AZIMUTH_JITTER_DEG
            val rollDegrees = random.nextDouble().toFloat() * FULL_TURN_DEG
            val offsetDegrees = innermost + span * radiusSample.pow(POINT_RADIUS_POWER)
            val azimuthDegrees =
                ((index * GOLDEN_ANGLE_DEG + azimuthJitter) % 360f + 360f) % 360f
            val budget =
                (envelopeHalfAngleDeg - offsetDegrees).coerceAtLeast(POINT_MIN_HALF_ANGLE_DEG)
            val halfAngleDegrees =
                scale *
                    (POINT_MIN_HALF_ANGLE_DEG +
                        (POINT_MAX_HALF_ANGLE_DEG - POINT_MIN_HALF_ANGLE_DEG) * sizeSample)
            val dimming = 1f - POINT_EDGE_DIMMING * (offsetDegrees / envelopeHalfAngleDeg)
            val tint =
                blend(GalacticSkyLayout.tintOfGalaxy(key), spectrum, POINT_SPECTRUM_BLEND)
            VoidGalaxy(
                direction = offsetDirectionOf(forward, basis, offsetDegrees, azimuthDegrees),
                halfAngleDegrees = halfAngleDegrees.coerceIn(POINT_MIN_HALF_ANGLE_DEG * scale, budget),
                tileIndex = galaxyTileOf(GalacticSkyLayout.morphologyOfGalaxy(key)),
                red = tint.red * POINT_BRIGHTNESS * dimming,
                green = tint.green * POINT_BRIGHTNESS * dimming,
                blue = tint.blue * POINT_BRIGHTNESS * dimming,
                label = "${cluster.name} 光点 ${index + 1}",
                rollDegrees = rollDegrees,
            )
        }
    }

    /** 浮点幂：`base^power`，`base` 已夹在 `0..1`。 */
    private fun Float.pow(power: Float): Float =
        Math.pow(toDouble(), power.toDouble()).toFloat()


    /** 两个色调按比例混合（`0` = 全用 [tint]，`1` = 全用 [other]）。 */
    private fun blend(tint: SkyTint, other: SkyTint, ratio: Float): SkyTint {
        val r = ratio.coerceIn(0f, 1f)
        return SkyTint(
            red = tint.red * (1f - r) + other.red * r,
            green = tint.green * (1f - r) + other.green * r,
            blue = tint.blue * (1f - r) + other.blue * r,
        )
    }

    /** 一整圈（度）：转角在这个区间内均匀取。 */
    private const val FULL_TURN_DEG = 360f

    /**
     * 雾的**冷色**柔边格：`TILE_REFLECTION_HAZE`（图集第 31 格，反射星云晕）。
     *
     * 选它的唯一理由是**径向轮廓最平**（图集实测：中心 129 / 半程 59 / 边缘 20），
     * 叠起来是一条连续的光，而不是每片一个亮核。色度是 12000 K 的照明星连续谱（冷白）。
     */
    private const val FOG_COOL_TILE = TILE_REFLECTION_HAZE

    /**
     * 雾的**暖色**柔边格：椭圆星系格里的 E2（`TILE_ELLIPTICAL_BASE + 2`）。
     *
     * 椭圆格里径向轮廓最平的一格（中心 207 / 半程 90 / 边缘 15）。单独用会偏砖红
     * （实测 RGB(152, 60, 5)），所以只掺 1/4，把冷白的雾拉回"暖白"。
     */
    private const val FOG_WARM_TILE = TILE_ELLIPTICAL_BASE + 2

    /**
     * 每隔几片掺一片暖格（4 = 三冷一暖）。
     *
     * 3:1 按色度相加约 `(0.82, 0.74, 0.74)`（≈5200 K）：够暖，但不会回到第二版那片砖红色。
     */
    private const val FOG_WARM_TILE_EVERY = 4

    /** 核心光点用的椭圆阶段码（E0，最圆）。 */
    private const val CORE_STAGE = 0
}

/**
 * 停靠时那片**体积雾**的纯参数（网格与材质在渲染层建）。
 *
 * @param direction 雾的中心方向（= 团中心，必须与核心光点同向，否则雾会偏出团外）
 * @param halfAngleDegrees 雾的包络半角（度）：与停靠构图同一个包络
 * @param red 色红分量（0–1）
 * @param green 色绿分量（0–1）
 * @param blue 色蓝分量（0–1）
 * @param opacity 不透明度（0–1）：加法混合下同时当"亮度"用
 * @param label 显示名（日志用）
 *
 * 具体怎么画成贴图见 [ClusterDockLayout.fogPuffsOf]。
 */
data class ClusterDockFog(
    val direction: Vec3,
    val halfAngleDegrees: Float,
    val red: Float,
    val green: Float,
    val blue: Float,
    val opacity: Float,
    val label: String,
)
