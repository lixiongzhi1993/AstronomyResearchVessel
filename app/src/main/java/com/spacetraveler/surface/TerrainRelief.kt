package com.spacetraveler.surface

import com.spacetraveler.celestial.terrain.LandformRecipe
import com.spacetraveler.celestial.terrain.SurfaceTerrain
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.skin.EarthSkin

/**
 * 地表起伏的**一条生成途径**：`球面方向 → 相对振幅的归一化高程`。
 *
 * ## 为什么要有这个接口（2026-11-20）
 *
 * 负责人原话：「不是把天体地形生成全部推倒重来，而是**增加一条根据天体表面贴图做地形生成的新增途径**，
 * 后续需要多条生成途径效果做交叉对比，甚至混合使用。」
 *
 * 于是把"高度从哪来"这一步抽成接口，而**把高度变成几何**（网格 / 碰撞 / 地平线 / 光照）
 * 仍然只有 `TerrainHeightField` 一处。这样加一条途径 = 加一个类 + 组合根一行，
 * 既有程序化途径 [ProceduralTerrainRelief] 的行为**逐位不变**（它是默认值）。
 *
 * ## 契约（三条都不能破）
 *
 * 1. **单位**：返回值 `[-1, 1]`，`±1` = 达到该天体的振幅（`TerrainHeightField.amplitudeM`）。
 *    `TerrainHeightField` 只做 `× amplitudeM` 与夹紧，不再解释别的量纲。
 *    实现方要自己把米换算成这个比例,换算基准由实现自己声明（见 [preferredAmplitudeM]）。
 * 2. **零值 = 本途径的海平面**。真实 DEM 的 0 m 就是海平面；程序化途径的 0 也是
 *    （`SurfaceTerrain.heightMeters` 已经减掉了 `seaLevelMeters`）。
 *    两者对"海平面在色板里的位置"要求不同，所以还要看 [seaLevel01Override]。
 * 3. **纯函数**：同输入同输出，与调用顺序、缓存、LOD、块地址都无关。
 *    这是 `TerrainHeightField` "高度是位置的纯函数"的全部前提（§5.1），
 *    破一条就会同时坏掉 LOD 拼接、碰撞一致性与"绕一圈回来地形不变"。
 *
 * ## 线程与分配
 *
 * `TerrainHeightField` 的标量重载在逐顶点 / 逐纹素热循环里被调用（T2 曲壳带每帧数千次），
 * 所以实现**不得每次采样新建对象**：只允许用现成的标量 API（`EarthSkin.elevationMetersAt(x, y, z)`
 * 这类），不要构造 `DoubleVec3`。
 */
interface TerrainRelief {

    /**
     * 归一化高程（`[-1, 1]`，`±1` = 达到振幅）。
     *
     * @param x 天体坐标系下的方向 X 分量（**不要求**单位长度；实现自己要归一化）
     * @param y 方向 Y 分量
     * @param z 方向 Z 分量
     * @param footprintM 本次采样覆盖的地表米数；实现应据此淡出比它更细的频带，
     *   否则远处会出现"噪声墙"或"随机花斑"（`SurfaceTerrain.bandWeightFor` 是既有做法）
     */
    fun heightPerAmplitude(x: Double, y: Double, z: Double, footprintM: Double): Double

    /**
     * 该点的**高程米数**（正 = 陆地，负 = 水下），按调用方的换算基准 [baseAmplitudeM] 换算。
     *
     * 默认实现就是 `heightPerAmplitude × (preferredAmplitudeM ?: baseAmplitudeM)`，
     * 即"比例 × 本途径自己声明的振幅" —— 单条途径（程序化 / 真实高程）都不需要覆盖它。
     *
     * **为什么需要这个默认方法**：比例 `[-1, 1]` 只在本途径自己的振幅下有量纲意义。
     * 混合途径如果把比例直接相加、再乘一个统一的振幅，那么"60% 程序化 + 40% 真实高程"
     * 里那 60% 的起伏会被 DEM 的 11.5 km 量程整体拉伸 1.9 倍 ——
     * 实测（2026-11-20，撒哈拉 23°N 10°E）`blend:60:40` 给出 −2 748.8 m，
     * 而按米线性叠加应是 −1 169 m，差 1.6 km（`TerrainReliefContractTest` 里有锁）。
     * 混合途径必须先在**米**里相加，所以它覆盖本方法（见 [BlendedTerrainRelief.heightMetersAt]）。
     *
     * @param x 天体坐标系下的方向 X 分量
     * @param y 方向 Y 分量
     * @param z 方向 Z 分量
     * @param footprintM 本次采样覆盖的地表米数
     * @param baseAmplitudeM 调用方的换算基准（米）。没声明 [preferredAmplitudeM] 的途径用它
     */
    fun heightMetersAt(
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
        baseAmplitudeM: Double,
    ): Double = heightPerAmplitude(x, y, z, footprintM) * (preferredAmplitudeM ?: baseAmplitudeM)

    /**
     * 途径标识（日志 / 索引 / 缓存键用）。
     *
     * **必须稳定且不重复**：`PortholeEditorHost` 把它拼进高度场缓存键，
     * 两条途径共用同一个键会让切换途径后仍拿到旧地形（"改了没效果"的经典假象）。
     */
    val id: String

    /** 人类可读名字（只用于日志）。 */
    val label: String

    /**
     * 本途径建议的基准振幅（米）；`null` = 用调用方给的基准（程序化口径，6 km / 卫星 3 km）。
     *
     * 真实 DEM 途径用它声明"我需要 ±11 km 才装得下珠峰与马里亚纳海沟"。
     * 它仍然会被 `TerrainHeightField` 按 `0.004 × 半径` 再压一次（小天体上必须压）。
     */
    val preferredAmplitudeM: Double? get() = null

    /**
     * 本途径的海平面在色板归一化位置（0 = 最低、1 = 最高）上的覆盖值；`null` = 不改。
     *
     * 为什么必须能覆盖：程序化的 `EarthSkin` 色板把水位放在 `PlanetAppearance.seaLevel = 0.46`
     * （调出来的海陆比），而 DEM 的零高程就是真实海平面、落在 0.5。
     * 不覆盖的后果是**陆地判成海洋**：`h01 = 0.46` 对应 DEM 的 −440 m，整个黑龙江流域都会变海。
     */
    val seaLevel01Override: Double? get() = null

    /**
     * 本途径是否读真实高程数据。
     *
     * 用途只有一个：**禁止 GPU 着色器路径**。`planetSurface.glsl` 里的高度是程序化公式，
     * 与真实 DEM 天然对不上；让两者并存会重演 BUG-0149 那类"换带时地貌跳变"。
     * 等 ADR-0023 的 E1/E2（着色器采样真实贴图）做完，这里才可能放开。
     */
    val usesRealElevation: Boolean get() = false

    /** 几何中真实高程的份额（0..1）；混合途径要传比例，不能把“含 DEM”当成“全 DEM”。 */
    val realElevationShare: Double get() = if (usesRealElevation) 1.0 else 0.0

    /**
     * 本途径是否有**真实反照率**（`albedoInto` 会返回 `true`）。
     *
     * 与 [usesRealElevation] 分开：两者在真实数据途径上同时为真，但用途完全不同 ——
     * 前者禁 GPU 着色器（公式对不上），后者决定 T3 片元要不要用顶点色里的原色当底色
     * （`TerrainChunkShaderParams.usesVertexAlbedo`）。
     *
     * 为什么需要这个布尔而不是逐块试采样：T3 的底端口是**每块写一次**的常量参数，
     * 而 `albedoInto` 是逐顶点采样；拿一个顶点的结果去决定整块开关会在海岸线附近来回翻。
     */
    val usesRealAlbedo: Boolean get() = false

    /**
     * 本途径叠的**地貌配方**（空表 = 没有地貌，见 [LandformTerrainRelief]）。
     *
     * 用途：GPU 着色器按**槽位**把它写进五个 `vec3` 端口（`PlanetSurfaceLandformPorts`）。
     * 2026-11-23（P2-B5b）之前这里只有一个特征尺度，用来把"地貌还看得见"的距离段
     * 整段退回 CPU 光栅 —— 那时着色器里没有这四类公式。现在着色器有同一套公式
     * （`planetSurface.glsl` 的地貌块与 `TerrainLandform.kt` 逐位同源），
     * 配方本身就要传下去，闸门只剩"五槽装不下这份配方时退回 CPU"。
     *
     * @see LandformTerrainRelief
     */
    val landformRecipes: List<LandformRecipe> get() = emptyList()

    /**
     * 本途径的**反照率（线性 RGB）**；返回 `false` = 没有真实反照率，调用方用程序化色板。
     *
     * ## 为什么颜色也挂在途径上
     *
     * 一条途径的身份是「**这颗天体长什么样、从哪来**」，形状与颜色是同一份数据源的两种用法：
     * 真实地球的高程与反照率来自同一张皮肤（`EarthSkin`），拆成两个接口后组合根要同时喂两个对象，
     * 而"几何用 DEM、颜色用程序化色板"恰恰是当前那个别扭现象（海岸线对了、山的颜色没对）——
     * 把两者放在同一个契约上，"切途径"才是一次原子的动作。
     *
     * ## 契约
     *
     * - 写进 [out] 的是**线性**反照率（`[0, 1]`），已乘过任何需要的 sRGB 解码；
     * - 与 [heightPerAmplitude] 一样必须**零分配**、纯函数（同输入同输出）；
     * - `footprintM` 是本次采样覆盖的地表米数，实现方要据此选 mip，否则远处会花斑；
     * - 返回 `false` 时**不许**写 [out]（调用方可能复用同一个容器）。
     *
     * @param x 天体坐标系下的方向 X 分量（不要求单位长度）
     * @param y 方向 Y 分量
     * @param z 方向 Z 分量
     * @param footprintM 采样覆盖的地表米数
     * @param out 写入线性反照率（复用容器，调用方自备）
     * @return 是否写入了真实反照率
     */
    fun albedoInto(
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
        out: MutableLinearRgb,
    ): Boolean = false
}

/**
 * **程序化途径**：迁入的 15 段自仿射频带（`SurfaceTerrain`），即本接口出现之前的唯一行为。
 *
 * 数值等价性：抽取前是 `h × amplitudeM / (3σ)`，现在是 `(h / 3σ) × amplitudeM`。
 * 两条表达式在同一台机器上可能差最后一位，所以**不锁逐位相等**，只锁
 * [TerrainReliefContractTest] 里的性质（复现性、上界、与 `SurfaceTerrain` 的一致性容差）。
 *
 * @param seed 地形种子（`BodyScale.seed`）；同种子必须给同一地形
 */
class ProceduralTerrainRelief(seed: Long) : TerrainRelief {

    /** 形状来源：项目里唯一一份程序化高度场公式（ADR-0021 迁入）。 */
    private val terrain = SurfaceTerrain(seed = seed)

    override val id: String get() = ID

    override val label: String get() = "程序化频带"

    override fun heightPerAmplitude(x: Double, y: Double, z: Double, footprintM: Double): Double =
        (terrain.heightMeters(x, y, z, footprintM) * (1.0 / RELIEF_PEAK_SIGMAS_M)).coerceIn(-1.0, 1.0)

    companion object {
        /** 途经标识。改了会让所有既有高度场缓存失效一次，除此之外无副作用。 */
        const val ID: String = "procedural"

        /**
         * `3σ` 对应的米数：把 [SurfaceTerrain] 的 1σ 高程放大到"几乎不会再高"的峰值。
         *
         * 与 `TerrainHeightField.PEAK_SIGMAS` 必须同值（那个是私有常量，这里是它的米制形式）。
         * 用 3 而不是 2 是因为高斯分布下 3σ 覆盖 99.7%，超出的部分靠 `TerrainHeightField` 夹紧。
         */
        /**
         * [SurfaceTerrain] 的 1σ 高程对应的米数 × 3（`±3σ` 覆盖 99.7% 的样本）。
         *
         * 公开给 `surface` 包内的其它途径用（`ElevationDemTerrainRelief` 要把"短波细节项"
         * 从归一化还原成米才能与 DEM 相加）。**不要在外面另算一个** —— 两边用不同基准，
         * 混合途径的权重就不是线性可调的了。
         */
        internal val RELIEF_PEAK_SIGMAS_M: Double = 3.0 * SurfaceTerrain.reliefSigmaMeters
    }
}

/**
 * **平坦伪高度场**：任何方向都返回 0，用来给**非岩质天体**（气巨 / 冰巨 / 恒星 / 黑洞）
 * 一个"有接触面、没有地形"的高度场（[`landing-and-terrain.md` §11 #10 / #22]，
 * 2026-11-21 拍板）。
 *
 * ## 为什么需要它
 *
 * 降落链（`SurfaceContact` / `LandingSite`）只认 `TerrainHeightField`：
 * 没有场就没有离地读数、没有落点判定，降落评估也不会挑中这颗天体
 * （BUG-0172 里气巨被拒的直接原因就是 `terrain == null`）。设计口径是
 * "所有天体都可地表停靠"，所以非岩质天体需要一个**恒 0** 的场：
 * 接触面 = 云顶 / 光球 / 视界球，落点倾角 0°、起伏 0 m ⇒ 判定恒 `READY`。
 *
 * ## 它不负责画
 *
 * 平坦场只参与碰撞与判定。画面仍走 T2（气巨条带 / 光球 / 吸积盘），
 * **不进 T3**（`advanceTerrainBand` 对非岩质直接退回 T2），所以这里不需要振幅、
 * 频带或反照率，也不应被 `PlanetSurfaceView` 当成地形去建网格。
 *
 * ## 与"零振幅"的区别
 *
 * `TerrainHeightField` 要求振幅为正（它参与夹紧与带限），所以平坦场仍声明一个
 * **占位振幅**（[TerrainHeightField.FLAT_PSEUDO_AMPLITUDE_M]），而
 * [heightPerAmplitude] 恒 0 —— 振幅取多少，高度都是 0。
 */
object FlatTerrainRelief : TerrainRelief {

    /** 途径标识：拼进高度场缓存键（与程序化 / 真实高程的场互不串用）。 */
    const val ID: String = "flat"

    override val id: String get() = ID

    override val label: String get() = "平坦伪高度场"

    /** 任何方向都是 0：这就是"没有地形"的定义。 */
    override fun heightPerAmplitude(x: Double, y: Double, z: Double, footprintM: Double): Double =
        0.0

    /**
     * 直接给 0 m（不经振幅乘法）。
     *
     * 覆盖默认实现的理由：将来若有人调整 [TerrainHeightField.FLAT_PSEUDO_AMPLITUDE_M]，
     * 平坦场的高度必须**仍然**是 0 —— 那是个只为通过构造器断言存在的占位数。
     */
    override fun heightMetersAt(
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
        baseAmplitudeM: Double,
    ): Double = 0.0
}

/**
 * **真实高程途径**：以真实地球 DEM 为基座，只补 DEM 表达不了的那一层细节。
 *
 * ## 数据来源
 *
 * 高程来自 [EarthSkin]（`assets/earth/` 下的 Terrarium 高程，2048×1024，约 10 km/纹素）。
 * 它已经被 T1 球面代理用来判断海陆，这里让**同一个数**长出地形 —— 这就是
 * ADR-0023「一份数据源」在几何这一侧的落点：太空中看到的撒哈拉，落地还是撒哈拉。
 *
 * ## 为什么还要叠加程序化细节
 *
 * DEM 的纹素是 10 km，米级起伏它根本没有。只拿它当高度，降落后地面是**一块被拉平的布**
 * （实测观感：山脊变成缓坡，海岸线附近完全没有砂砾与沟壑）。
 * 所以叠加短波频带 —— 但**只取 < [DETAIL_CUTOFF_FOOTPRINT_M] 的部分**，理由如下：
 *
 * | 尺度 | 由谁负责 | 为什么 |
 * | --- | --- | --- |
 * | > 30 km（大洲 / 海盆 / 山脉走向） | **DEM** | 真实数据在这里是对的，程序化会给出"另一片大陆" |
 * | 30 km – 1.8 m（丘陵 / 山脊 / 沟壑） | 程序化 | DEM 采不到，而且这一层不影响"这是不是同一颗星" |
 *
 * 提取短波的办法是**两个足迹相减**：`h(fp) − h(30 km)`。`SurfaceTerrain` 会按足迹淡出
 * 比它细的频带，所以差值里只剩 < 30 km 的成分，且不需要给它加一套"频带白名单"API。
 *
 * ## 振幅对齐（最容易错的一步）
 *
 * [preferredAmplitudeM] = `−EarthSkin.ELEVATION_MIN_M` = 11 500 m。这不是拍出来的：
 * 高程图把 `−11 500 … +9 500 m` 线性编码进 0–255（`bake_earth.py` 的量程），
 * 所以 `demMeters / 11 500` 必然落在 `[−0.951, 0.769]`，`× amplitudeM` 之后正好还原成米。
 * 换成别的基准都能画，但"珠峰 8.8 km"会变成别的数字 —— 而 [EarthSkin] 里那条
 * "珠峰 > 4 000 m、马里亚纳 < −5 000 m"的定点断言正是按真实量程写的。
 *
 * @param skin 真实地球皮肤（高程的唯一来源）
 * @param detail 短波细节来源。**必须由调用方给**（通常是与该天体种子一致的程序化途径）：
 *   在这里自己编一个种子，会让"同一颗行星换条途径后细节也跟着变"，A/B 对比就不是单变量了。
 * @param bodyRadiusM 天体半径（米）。**只用于反照率采样**：`EarthSkin` 的 mip 选择按弧度
 *   而不是米，所以 `footprintM / bodyRadiusM` 是唯一的换算。给错只会让远处的取色偏粗或偏细
 *   （花斑或糊），不影响高度、碰撞与地平线。
 *   默认值是**地球平均半径**，只有当这条途径确实基于 `EarthSkin` 时才成立；
 *   加第二颗真实天体时必须显式传它的半径。
 */
class ElevationDemTerrainRelief(
    private val skin: EarthSkin,
    private val detail: TerrainRelief,
    private val bodyRadiusM: Double = EARTH_MEAN_RADIUS_M,
) : TerrainRelief {

    override val id: String get() = ID

    override val label: String get() = "真实高程 + 程序化细节"

    override val preferredAmplitudeM: Double get() = -EarthSkin.ELEVATION_MIN_M

    override val seaLevel01Override: Double get() = SEA_LEVEL_01

    override val usesRealElevation: Boolean get() = true

    override fun heightPerAmplitude(x: Double, y: Double, z: Double, footprintM: Double): Double {
        val demMeters = skin.elevationMetersAt(x, y, z).toDouble()
        val detailMeters = detailMetersAt(x, y, z, footprintM, demMeters)
        return ((demMeters + detailMeters) / -EarthSkin.ELEVATION_MIN_M).coerceIn(-1.0, 1.0)
    }

    /**
     * 反照率直接取同一张皮肤（`albedo_4096.png` 的四级 mip）。
     *
     * 这是"海岸线对了、山的颜色没对"这个缺口的堵法：几何已经由 DEM 决定，
     * 底色若还按 `heightRatio` 查程序化色板，同一座山在太空是褐色、落地变灰绿
     * —— 与 ADR-0023「一脉相承」是同一个验收点。
     *
     * 足迹换算成弧度再交给 [EarthSkin.albedoLinearInto]：它会同时完成"选 mip"与
     * "sRGB → 线性"，所以远处不会花斑、近处不会偏暗。
     */
    override fun albedoInto(
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
        out: MutableLinearRgb,
    ): Boolean {
        val footprintRad = if (bodyRadiusM > 0.0) footprintM / bodyRadiusM else 0.0
        skin.albedoLinearInto(x, y, z, footprintRad, out)
        return true
    }

    /** 真实反照率来自皮肤，T3 片元可以用顶点色里的原色当底色（端口 30 写 1）。 */
    override val usesRealAlbedo: Boolean get() = true

    /**
     * 只含 `< [DETAIL_CUTOFF_FOOTPRINT_M]` 的那一层，单位米（程序化口径）。
     *
     * 足迹已经大于截止尺度时直接返回 0：那时两个足迹的带限结果相同，相减必然是 0，
     * 省掉两次噪声求和（T2 全环视时几乎总是这一条）。
     *
     * ## 海岸线护栏（为什么必须传 [demMeters] 进来）
     *
     * 短波细节的 1σ 约 600 m（26 km 频带 550 m + 6 km 频带 200 m + …），与沿海平原、
     * 大陆架的高差是**同一个量级**。直接相加会出现两种破坏「表面贴图决定地貌」的现象：
     *
     * 1. **海陆判反**：DEM 说 −40 m（海），细节 +300 m ⇒ 几何变成 +260 m 的陆地。
     *    画色方（T2 `TerrainSurfacePainter` / T3 `terrainChunk.glsl` 的水面分支）
     *    一律按 `heightM < 0` 判海，于是"贴图上明明是海"的地方被画成陆地（或反过来）。
     *    两块贴图（高程 / 反照率）来自同一次烘焙、海岸线本来是对齐的，
     *    细节一越界就把这份对齐破坏掉。
     * 2. **海岸线被推走**：1:100 的缓坡上，600 m 的细节能把水线平移 60 km ——
     *    落地点附近"地图上是海岸、脚下却是内陆（或深海）"。
     *
     * 所以细节项按「占该处 DEM 高差的比例」让位：`d' = d · |dem| / (|dem| + |d|)`。
     * 这个式子有三个刚好需要的性质：
     *
     * - `|d'| < |dem|` **严格成立** ⇒ `sign(dem + d') = sign(dem)`，海陆符号永不翻转
     *   （用严格小于而不是 `≤`：DEM = −1 m 时 `d' = +1 m` 会得到 0 m，而 0 m 被判成陆地）；
     * - `|d| ≪ |dem|` 时 `d' ≈ d` ⇒ 远离海岸的地面细节一分不少（深海 −4 000 m 处衰减 13%）；
     * - 对 `dem` 与 `d` 都连续可微（`|dem| = 0` 处一阶导为 0）⇒ 不会在海岸线上留一道折痕。
     *
     * 没有选"把 |dem| 小于某个阈值的整段细节压平"：那会把荷兰、亚马孙、孟加拉这类
     * **低海拔但大陆地**的地面细节全部抹掉，而它们恰恰是最该有细节的落点。
     *
     * @param x 方向 X 分量（天体坐标系）
     * @param y 方向 Y 分量
     * @param z 方向 Z 分量
     * @param footprintM 本次采样足迹（米）
     * @param demMeters 同一方向的 DEM 高程（米，相对真实海平面）
     */
    private fun detailMetersAt(
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
        demMeters: Double,
    ): Double {
        if (footprintM >= DETAIL_CUTOFF_FOOTPRINT_M) return 0.0
        val fine = detail.heightPerAmplitude(x, y, z, footprintM)
        val coarse = detail.heightPerAmplitude(x, y, z, DETAIL_CUTOFF_FOOTPRINT_M)
        val rawDetailMeters = (fine - coarse) * ProceduralTerrainRelief.RELIEF_PEAK_SIGMAS_M
        return taperDetailToDemSide(demMeters, rawDetailMeters)
    }

    companion object {
        /** 途径标识（缓存键用，见 [TerrainRelief.id]）。 */
        const val ID: String = "earth-dem"

        /**
         * 把短波细节项压到「不越过 DEM 的海陆符号」的范围内（海岸线护栏）。
         *
         * `d' = d · |dem| / (|dem| + |d|)`：见 [detailMetersAt] 的注释，三条性质都在那里。
         * 抽成独立函数是为了让 `TerrainReliefContractTest` 直接对**纯函数**做断言，
         * 不必为了测这一步去搭一份完整的皮肤。
         *
         * @param demMeters 该方向的 DEM 高程（米，相对真实海平面）
         * @param detailMeters 未加护栏的短波细节（米）
         * @return 加过护栏的细节（米）；`demMeters == 0.0` 时恒为 0（海平面本身不造岛）
         */
        internal fun taperDetailToDemSide(demMeters: Double, detailMeters: Double): Double {
            if (!demMeters.isFinite() || !detailMeters.isFinite()) return 0.0
            val demAbs = kotlin.math.abs(demMeters)
            val detailAbs = kotlin.math.abs(detailMeters)
            if (demAbs <= 0.0 || detailAbs <= 0.0) return 0.0
            return detailMeters * (demAbs / (demAbs + detailAbs))
        }

        /**
         * DEM 与程序化的分界足迹（米）。
         *
         * 30 km ≈ 地球 0.27°，与 `TerrainHeightField.CONTINENT_FOOTPRINT_M` 同一个量级，
         * 也是"T1 球面代理一个顶点覆盖 4.3° 时该看到的内容"的下界 —— 两条路径因此看到同一片大洲。
         * 取更小（如 5 km）会把 DEM 已经画出来的山脉再叠一遍，山脊高得离谱。
         */
        const val DETAIL_CUTOFF_FOOTPRINT_M: Double = 30_000.0

        /**
         * 本途径的海平面在色板上的位置：**0.5 = 归一化高程的零点**。
         *
         * 必须是 0.5 而不是 `PlanetAppearance.seaLevel`（0.46）：DEM 的 0 m 是真实海平面，
         * 而 `height01 = (h/amp + 1) / 2` 在 `h = 0` 处正好是 0.5。写 0.46 会让海平面
         * 判定位置比真实海平面低 460 m，沿海平原整片变海（见接口注释）。
         */
        const val SEA_LEVEL_01: Double = 0.5

        /**
         * 地球平均半径（米），只作为 `bodyRadiusM` 的默认值。
         *
         * 用途唯一：把反照率的采样足迹从米换成弧度（`EarthSkin` 的 mip 按弧度选级）。
         * **加第二颗真实天体时不要复用这个值** —— 换成那颗天体自己的半径。
         */
        const val EARTH_MEAN_RADIUS_M: Double = 6_371_008.8
    }
}

/**
 * **混合途径**：把多条途径按权重线性叠加。
 *
 * 负责人要求的"甚至混合使用"就是它：`w = 0.6` 的程序化 + `w = 0.4` 的真实高程，
 * 可以在"真实大洲"与"程序化的理想地形"之间连续滑动，用来做观感对比。
 *
 * ## 权重不必和为 1
 *
 * 实现按 `Σw` 归一化，所以 `(0.6, 0.4)` 与 `(6, 4)` 等价。**但允许和为 0 是错误输入**
 * （构造时 `require` 拒绝）—— 那会输出恒 0 的平面，看起来像"地形生成坏了"。
 *
 * ## 海平面的取法
 *
 * 取**声明了覆盖值**的成员的加权平均（`null` 的成员不参与），全为 `null` 时返回 `null`。
 *
 * 程序化途径不声明覆盖值（它依赖 `PlanetAppearance.seaLevel`，那属于外观配方），
 * 所以只要混入真实高程，水位就按真实高程那一份走（0.5）。
 * 这是刻意的：两套水位同时存在会让"海陆判定"自相矛盾 ——
 * 一半的地面按 0.46 判海、一半按 0.5 判海，海岸线会碎成两圈。
 *
 * @param members 成员与权重（至少一个；权重为负会被拒绝）
 */
class BlendedTerrainRelief(
    private val members: List<WeightedRelief>,
) : TerrainRelief {

    /** 一位混合成员：途径 + 权重。 */
    data class WeightedRelief(val relief: TerrainRelief, val weight: Double)

    /**
     * 权重和。**必须在 init 之前声明**：Kotlin 按声明顺序初始化，
     * 放在 init 之后会让校验读到 0.0 而永远抛异常（这个坑踩过一次）。
     */
    private val totalWeight: Double = members.sumOf { it.weight }

    /**
     * 逐成员取色的复用容器。
     *
     * 单线程热循环专用（[albedoInto] 逐顶点 / 逐纹素调用），**不要**往外传 —— 下一个采样就会覆盖。
     */
    private val colorScratch = MutableLinearRgb()

    init {
        require(members.isNotEmpty()) { "混合途径至少要有一个成员" }
        require(members.all { it.weight >= 0.0 && it.weight.isFinite() }) {
            "混合权重必须是非负有限值：${members.map { it.weight }}"
        }
        require(totalWeight > 0.0) { "混合权重之和必须为正：$totalWeight" }
    }

    /**
     * 途径标识：**成员 id 与权重都要进来**。
     *
     * 权重不是装饰：`TerrainRelief.id` 的契约是"稳定且不重复"，它被拼进
     * `PortholeEditorHost` 的高度场缓存键。只拼成员 id 时，`blend:60:40` 与
     * `blend:40:60` 会得到同一个键 —— 现场表现是"改了权重没效果"，
     * 而切换指令里那一行"清缓存"只是把这个问题藏起来（别处再建一次就复现）。
     */
    override val id: String get() =
        members.joinToString(prefix = "blend(", postfix = ")") { "${it.relief.id}×${it.weight}" }

    override val label: String get() = "混合（" + members.joinToString { "${it.relief.label}×${it.weight}" } + "）"

    override val preferredAmplitudeM: Double? get() =
        members.mapNotNull { it.relief.preferredAmplitudeM }.maxOrNull()

    override val seaLevel01Override: Double? get() {
        var weighted = 0.0
        var weightSum = 0.0
        for (member in members) {
            val level = member.relief.seaLevel01Override ?: continue
            weighted += level * member.weight
            weightSum += member.weight
        }
        return if (weightSum <= 0.0) null else weighted / weightSum
    }

    override val usesRealElevation: Boolean get() = members.any { it.relief.usesRealElevation }

    /** 与 heightMetersAt 相同的米制加权，含零权重成员也不会误启用贴图。 */
    override val realElevationShare: Double =
        members.sumOf { it.relief.realElevationShare * it.weight } / totalWeight

    /** 任一成员有真实反照率 ⇒ 顶点色里可能混进了原色（按成员权重混合，见 [albedoInto]）。 */
    override val usesRealAlbedo: Boolean get() = members.any { it.relief.usesRealAlbedo }

    /**
     * 任一带地貌的成员都要把配方传上去（取全部成员的并集）。
     *
     * 当前组合根不会把 `LandformTerrainRelief` 放进混合（地貌只包程序化途径），
     * 但这里是"装饰器可以自由嵌套"的契约：漏掉这一条时，将来出现
     * `blend(procedural+地貌, dem)` 就会在 T2 静默换成没有坑的画面。
     */
    override val landformRecipes: List<LandformRecipe> get() =
        members.flatMap { it.relief.landformRecipes }

    override fun heightPerAmplitude(x: Double, y: Double, z: Double, footprintM: Double): Double {
        // 基准取最大成员振幅（与 `preferredAmplitudeM` 的取法一致）；全都没声明时取 1.0 ——
        // 那种情况下所有成员共用同一个乘数，比例混合与基准无关（可约掉），结果逐位不变。
        val basis = preferredAmplitudeM ?: 1.0
        return heightMetersAt(x, y, z, footprintM, basis) / basis
    }

    /**
     * **先在米里相加**，再让 [heightPerAmplitude] 除以基准折回比例。
     *
     * 为什么不能在比例上直接加权：[heightPerAmplitude] 的 `±1` 是"本途径自己的振幅"，
     * 程序化是 6 km、真实高程是 11.5 km，同一份比例在两套基准下差 1.9 倍。
     * 在比例上相加再乘一个统一振幅，等价于"把程序化的山放大到 DEM 的量程"，
     * 那不是混合，是变形（实测差 1.6 km，见 [TerrainRelief.heightMetersAt] 的注释）。
     *
     * 每个成员用自己的 [TerrainRelief.preferredAmplitudeM]（没声明时用调用方的
     * [baseAmplitudeM]），所以权重 `w` 的含义是"这些米数里有多少来自这一条途径"。
     */
    override fun heightMetersAt(
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
        baseAmplitudeM: Double,
    ): Double {
        var sum = 0.0
        for (member in members) {
            if (member.weight <= 0.0) continue
            sum += member.relief.heightMetersAt(x, y, z, footprintM, baseAmplitudeM) * member.weight
        }
        return sum / totalWeight
    }

    /**
     * 反照率按**同权重**混合，但只统计"有真实反照率"的成员。
     *
     * 为什么权重在颜色上要重新归一：程序化成员没有反照率可混，若把它的权重也留在分母里，
     * 剩下的真实颜色会被整体压暗（`0.6 × 0 + 0.4 × 真实` 除以 1.0）。
     * 高度那一侧不重新归一 —— 程序化高度是**真实存在**的一项，颜色却不是。
     *
     * 全部成员都没有反照率时返回 `false`，调用方照常走程序化色板。
     */
    override fun albedoInto(
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
        out: MutableLinearRgb,
    ): Boolean {
        var red = 0.0
        var green = 0.0
        var blue = 0.0
        var weightSum = 0.0
        for (member in members) {
            if (member.weight <= 0.0) continue
            if (!member.relief.albedoInto(x, y, z, footprintM, colorScratch)) continue
            red += colorScratch.red * member.weight
            green += colorScratch.green * member.weight
            blue += colorScratch.blue * member.weight
            weightSum += member.weight
        }
        if (weightSum <= 0.0) return false
        out.set((red / weightSum).toFloat(), (green / weightSum).toFloat(), (blue / weightSum).toFloat())
        return true
    }
}

/**
 * 造一条途径的**唯一入口**（组合根只调这里，不直接 `new` 具体实现）。
 *
 * 集中在这里的理由与 `DebugSwitches` 相同：加一条途径时，要改的只有这个函数与它的常量，
 * 而不是散落在 `PortholeEditorHost` 里的 `if/else` 链。
 *
 * ## 支持的标识
 *
 * | 标识 | 结果 |
 * | --- | --- |
 * | `procedural` | 程序化频带 |
 * | `earth-dem` | 真实高程 + 程序化短波细节 |
 * | `blend:60:40` | 程序化 ×60% + 真实高程 ×40%（权重不必和为 100，按和归一化） |
 * | 其它 / 格式错 | 程序化（**不抛异常**：调试开关写错不该让游戏起不来） |
 *
 * @param id 途径标识
 * @param seed 天体种子（程序化途径的形状来源）
 * @param skin 真实地球皮肤；`null` 时**任何需要真实数据的途径都退回程序化**
 *   （这就是 `gpu-dual-path` 要求的"可选能力用默认降级实现"）
 * @param bodyRadiusM 天体半径（米），只用于反照率的足迹换算（米 → 弧度）。
 *   默认是地球平均半径；给 `0.0` 等价于"永远取最细一级"（颜色会花，但不会崩）
 * @return 途径实例（永不为 `null`）
 */
fun terrainReliefOf(
    id: String,
    seed: Long,
    skin: EarthSkin?,
    bodyRadiusM: Double = ElevationDemTerrainRelief.EARTH_MEAN_RADIUS_M,
): TerrainRelief {
    val procedural = ProceduralTerrainRelief(seed)
    val dem = skin?.let { ElevationDemTerrainRelief(it, procedural, bodyRadiusM) }
    if (id == ElevationDemTerrainRelief.ID) return dem ?: procedural
    val blendWeights = blendWeightsOf(id) ?: return procedural
    if (dem == null) return procedural
    return BlendedTerrainRelief(
        listOf(
            BlendedTerrainRelief.WeightedRelief(procedural, blendWeights.first),
            BlendedTerrainRelief.WeightedRelief(dem, blendWeights.second),
        ),
    )
}

/**
 * 解析 `blend:<程序化权重>:<真实高程权重>`。
 *
 * @param id 途径标识
 * @return `(程序化权重, 真实高程权重)`；不是混合格式或权重不合法时返回 `null`
 *   （交给调用方退回程序化 —— 调试开关写错不该抛异常让游戏起不来）
 */
fun blendWeightsOf(id: String): Pair<Double, Double>? {
    if (!id.startsWith(BLEND_PREFIX)) return null
    val parts = id.removePrefix(BLEND_PREFIX).split(':')
    if (parts.size != 2) return null
    val first = parts[0].toDoubleOrNull() ?: return null
    val second = parts[1].toDoubleOrNull() ?: return null
    if (!first.isFinite() || !second.isFinite()) return null
    // 负权重没有物理意义，和为 0 会让归一化除零 —— 两者都当"格式错"
    if (first < 0.0 || second < 0.0 || first + second <= 0.0) return null
    return Pair(first, second)
}

/** 混合途径标识的前缀（`blend:60:40`）。 */
const val BLEND_PREFIX: String = "blend:"

/**
 * 某个途径标识是不是"需要真实数据"的。
 *
 * 组合根用它决定要不要为这条途径去读 8 MB 资产：不需要时连 `EarthSkinLoader.load` 都不该调
 * （与 `DEBUG_EARTH_REAL_SKIN` 同一个降级口径）。
 *
 * @param id 途径标识
 */
fun terrainReliefNeedsRealData(id: String): Boolean =
    id == ElevationDemTerrainRelief.ID || blendWeightsOf(id) != null
