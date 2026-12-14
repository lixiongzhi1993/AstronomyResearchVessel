package com.spacetraveler.universe

import com.spacetraveler.math.fnv1a64
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 团里的一片**成员**（跃迁逼近表演用，团坐标）。
 *
 * ## 坐标约定
 *
 * 原点 = 团心，**球半径 = 1**（无量纲）。适配层乘上"团的渲染半径（米）"得到实体局部坐标。
 * 局部 **+Z 指向观察者**（与 `createGalaxyModelMeshModel` 的星点四边形同一个朝向约定），
 * 所以 `z` 越大越靠近飞船，`z > `[GalaxyClusterApproachLayout.eyeDistanceRadii] 就到了玩家身后。
 *
 * ## 两种角色：光点 / 星系贴片（2026-12-11 当天第二次反馈）
 *
 * 负责人原话：「星系团放大时候的星系贴片太大了，而且各星系贴片之间挨得太近，不符合天文尺度。
 * 星系贴片应该很小，甚至绝大多数应该是光点，**只有前方 5 度全角视野左右**才有很小的星系贴片出现」。
 *
 * 所以一个团里绝大多数成员只是**光点**（[isPoint] = `true`）：真实天文里它们在当前分辨率下
 * 根本分辨不出结构。只有落在前方视锥里的少数成员才用星系形态图集（[isPoint] = `false`），
 * 且尺寸按"终态角径"反推（见 [GalaxyClusterApproachLayout]）。
 *
 * @property x 团坐标 X（团半径 = 1）
 * @property y 团坐标 Y（团半径 = 1）
 * @property z 团坐标 Z（团半径 = 1，+Z 指向观察者）
 * @property halfSize 四边形**半边长**（团半径 = 1 的比例）：由终态角径 × 眼距反推，
 *   见 [GalaxyClusterApproachLayout.angularHalfSizeRadii]
 * @property tileIndex 深空形态图集格号：光点用星团颗粒格，星系用 [galaxyTileOf]
 * @property red 顶点色红分量（0–1，已乘亮度）
 * @property green 顶点色绿分量（0–1，已乘亮度）
 * @property blue 顶点色蓝分量（0–1，已乘亮度）
 * @property rollDegrees 贴片绕自身视轴的转角（度，0–360）：不给转角时几百片"正着摆"，
 *   一眼就是复制粘贴（与 `ClusterDockLayout` 同一条理由）
 * @property isPoint 是否只是**光点**（`true`）而不是能看出形状的星系贴片（`false`）
 */
data class ClusterApproachSprite(
    val x: Float,
    val y: Float,
    val z: Float,
    val halfSize: Float,
    val tileIndex: Int,
    val red: Float,
    val green: Float,
    val blue: Float,
    val rollDegrees: Float,
    val isPoint: Boolean,
)

/**
 * 团模型的一层（一层 = 一个实体 + 一份网格 + 一份材质）。
 *
 * @property sprites 这一层的贴片（光点 + 少量星系贴片）
 * @property blurred 这一层是否是"边缘模糊层"：团缘远离飞船，只提供弥漫光的那些，
 *   用柔边雾格而不是星系形态格。日志与测试按它判"模糊有没有做"
 */
data class ClusterApproachShell(
    val sprites: List<ClusterApproachSprite>,
    val blurred: Boolean,
) {
    /** 这一层有几片贴图。 */
    val spriteCount: Int get() = sprites.size

    /** 这一层有几个真正的**星系贴片**（其余是光点）。 */
    val galaxyCount: Int get() = sprites.count { !it.isPoint }

    /** 这一层有几个**光点**。 */
    val pointCount: Int get() = sprites.size - galaxyCount
}

/**
 * 星系团**整团**在跃迁逼近表演里的样子（纯数据，JVM 可测）。
 *
 * ## 为什么是一整团，而不是一颗星系（2026-12-11 负责人第一次反馈）
 *
 * 旧实现把团目标也当成一颗星系：`GalaxyModelBake.bake(clusterId)` 现算一个配方，
 * 于是"整个星系团"在窗外表现成**一张单星系贴图在原地放大**。
 * 负责人原话：「应该为星系团整体放大，生成更多星系小贴图，而不是其中一个星系贴图在放大」。
 *
 * ## 为什么绝大多数是光点（2026-12-11 负责人第二次反馈）
 *
 * 第一版虽然摊成了四层成员，但每片都是 0.009–0.070 团半径的半边长大贴片：
 * 终态（×9.73）下团半径 29.2 m，0.03 团半径 = 0.88 m 半边 ⇒ 单片约 11° 全角。
 * 画面上就是"一堆大贴纸挤在一起"，不符合天文尺度。
 *
 * 现在按**终态角径**反推每片的实际大小（[angularHalfSizeRadii]）：
 *
 * | 角色 | 全角（终态） | 典型像素（2064 px / 145°） |
 * | --- | --- | --- |
 * | 光点 [POINT_FULL_ANGLE_DEG] | 0.22° | ≈ 3 px |
 * | 星系贴片 [GALAXY_FULL_ANGLE_DEG] | 0.55° | ≈ 8 px |
 * | 团缘柔边 [HAZE_FULL_ANGLE_DEG] | 0.90° | ≈ 13 px（它代表"一片看不见结构的弥漫光"） |
 *
 * 与"尺寸"同等重要的是**位置**：只有落在前方 [GALAXY_CONE_FULL_ANGLE_DEG] 全角视锥里的成员
 * 才是星系贴片，其余全部是光点。锥体按终态几何取：
 * 眼在团心前方 9.2 m、团半径 29.2 m，于是锥面是"从眼睛向团心方向张开的一条针"，
 * 锥内成员在屏幕上都落在中心那个 ~5° 的小圆里。
 *
 * ## 为什么尺寸由"到眼睛的距离"反推
 *
 * `halfSize` 是团半径的比例，而模型整体乘一个大倍率（终态 ×9.73）。
 * 若按"团半径的固定比例"给尺寸，终态每片都会跟着放大 9.73 倍（第一版就是这样爆掉的）。
 * 用 `角径 × 到眼距离` 反推则得到**终态角径恒定**：无论成员在团里多深，屏幕上都一样小。
 *
 * ## 四层：从"核心里能分辨的几个"到"团缘的一层光"
 *
 * | 层 | 半径带（团半径 = 1） | 光点 | 星系贴片 | 贴图 |
 * | --- | --- | --- | --- | --- |
 * | 0 核心 | 0.00–0.18 | [pointCountOf] | [galaxyCountOf] | 星系格 |
 * | 1 主体 | 0.18–0.45 | [pointCountOf] | [galaxyCountOf] | 星系格 |
 * | 2 晕 | 0.45–0.72 | [pointCountOf] | [galaxyCountOf] | 星系格 |
 * | 3 团缘（模糊） | 0.72–1.00 | [pointCountOf] | [galaxyCountOf] | 柔边雾格 |
 *
 * 层号顺序就是"填充顺序"：`GalaxyPointLod.layerRamp` 按放大进度让第 1、2、3 层依次淡入，
 * 这就是负责人要的「放大过程中不断生成更多星系小贴图」。
 *
 * ## 纯函数
 *
 * 不碰 SDK、不读时钟、不用全局 `Random`：种子一律
 * `fnv1a64("<团 id>/approach<层>/<序号>")`。同一个团在任何设备、任何启动顺序下都是同一张构图。
 */
object GalaxyClusterApproachLayout {

    /** 层数：核心 / 主体 / 晕 / 团缘。再多一层就多一次 `createWithMeshModel`。 */
    const val SHELL_COUNT = 4

    /**
     * 只有落在这个**全角**视锥里的成员才会被画成星系贴片（度）。
     *
     * 5° 是负责人 2026-12-11 给的上限口径：「只有前方 5 度全角视野左右才有很小的星系贴片出现」。
     * 锥面按**终态几何**取（眼在 9.2 m、团半径 29.2 m）：锥内成员在屏幕上都落在中心那个小圆里。
     */
    const val GALAXY_CONE_FULL_ANGLE_DEG = 5f

    /** 光点的终态全角（度）：0.22° ≈ 3 px（2064 px / 145°）。 */
    const val POINT_FULL_ANGLE_DEG = 0.22f

    /** 星系贴片的终态全角（度）：0.55° ≈ 8 px。再大就回到"贴纸"观感。 */
    const val GALAXY_FULL_ANGLE_DEG = 0.55f

    /** 团缘柔边团的终态全角（度）：0.90° ≈ 13 px。它代表"一片分不出结构的弥漫光"。 */
    const val HAZE_FULL_ANGLE_DEG = 0.90f

    /** 团心那团叠加光的终态全角（度）：3° ≈ 一小块亮核，不是一整块大圆盘。 */
    const val CORE_GLOW_FULL_ANGLE_DEG = 3f

    /**
     * 显形距离（米）：与 `WarpApproachTimeline.MODEL_REVEAL_DISTANCE_M` 同一个值。
     *
     * 单测「团半径与眼距的口径与跃迁时间线一致」反向锁着两处相等。
     */
    private const val REVEAL_DISTANCE_M = 9.2f

    /** 模型盘半径（米）：与 `WarpApproachTimeline.MODEL_DISK_RADIUS_M` 同一个值。 */
    private const val DISK_RADIUS_M = 3f

    /**
     * 原地放大终态倍率（≈ 9.73）：145° 全角反推。
     *
     * `= tan(72.5°) × 显形距离 ÷ 盘半径`。同样由上面那条单测与时间线锁在一起。
     */
    private const val IN_FACE_SCALE = 9.7262f

    /**
     * 终态眼距（**团半径 = 1** 的单位）。
     *
     * 推导：显形距离 9.2 m ÷ 终态团半径（3 m × 9.73 ≈ 29.18 m）≈ 0.315。
     *
     * ## 为什么这里是自带一份常量，而不是 import `WarpApproachTimeline`
     *
     * `ADR-0025 §5.1` 把 `universe → warp` 登记成"冻结越界"（只许减少）。
     * 这里改成自带三个常量，并由 [GalaxyClusterApproachLayoutTest] 里的
     * 「团半径与眼距的口径与跃迁时间线一致」反向锁住 —— 时间线一改，那个测试立刻红。
     */
    val eyeDistanceRadii: Float = REVEAL_DISTANCE_M / terminalClusterRadiusM()

    /** 终态 5° 视锥的半角（弧度）。 */
    private val coneHalfAngleRad: Float = Math.toRadians((GALAXY_CONE_FULL_ANGLE_DEG / 2f).toDouble()).toFloat()

    /** 光点 / 星系 / 柔边团的角半高（弧度），由全角推出。 */
    private fun halfAngleRadOf(fullAngleDeg: Float): Float =
        Math.toRadians((fullAngleDeg / 2f).toDouble()).toFloat()

    /** 核心层光点下限（片）：团心那一撮。 */
    private const val CORE_POINTS = 200
    /** 核心层光点上限。 */
    private const val CORE_POINTS_MAX = 320

    /** 主体层光点下限：少于 700 光点读不出"一团成员"。 */
    private const val BODY_POINTS = 700

    private const val BODY_POINTS_MAX = 1400

    /** 晕层光点下限 / 上限。 */
    private const val HALO_POINTS = 900

    private const val HALO_POINTS_MAX = 1800

    /** 团缘层光点下限 / 上限。 */
    private const val RIM_POINTS = 700

    private const val RIM_POINTS_MAX = 1200

    /** 每多一个星表成员加几片光点（各层）。 */
    private const val CORE_POINTS_PER_MEMBER = 0.125f
    private const val BODY_POINTS_PER_MEMBER = 0.5f
    private const val HALO_POINTS_PER_MEMBER = 0.6f
    private const val RIM_POINTS_PER_MEMBER = 0.4f

    /** 核心层星系贴片数（固定）：核心那几颗是"数得出来"的。 */
    private const val CORE_GALAXIES = 6

    /** 主体 / 晕 / 团缘星系贴片的下限与上限。 */
    private const val BODY_GALAXIES = 10
    private const val BODY_GALAXIES_MAX = 16
    private const val HALO_GALAXIES = 12
    private const val HALO_GALAXIES_MAX = 18
    private const val RIM_GALAXIES = 8
    private const val RIM_GALAXIES_MAX = 10

    /** 每多一个星表成员加几个星系贴片。 */
    private const val BODY_GALAXIES_PER_MEMBER = 0.025f
    private const val HALO_GALAXIES_PER_MEMBER = 0.025f
    private const val RIM_GALAXIES_PER_MEMBER = 0.017f

    /** 核心层半径带（团半径 = 1）。 */
    const val CORE_INNER_RADIUS = 0f

    /** 核心层外沿。0.18：够小，读成"团心那一撮"。 */
    const val CORE_OUTER_RADIUS = 0.18f

    /** 主体层内沿（= 核心外沿，两层相接不留空）。 */
    const val BODY_INNER_RADIUS = CORE_OUTER_RADIUS

    /** 主体层外沿。 */
    const val BODY_OUTER_RADIUS = 0.45f

    /** 晕层内沿。 */
    const val HALO_INNER_RADIUS = BODY_OUTER_RADIUS

    /** 晕层外沿。 */
    const val HALO_OUTER_RADIUS = 0.72f

    /** 团缘层内沿（= 晕外沿）。 */
    const val RIM_INNER_RADIUS = HALO_OUTER_RADIUS

    /** 团缘层外沿：团半径 = 1，正好落在"145° 终态视野"的圆上。 */
    const val RIM_OUTER_RADIUS = 1f

    /** 团心光的亮度（与 `ClusterDockLayout.CORE_BRIGHTNESS` 同量级）。 */
    private const val CORE_GLOW_BRIGHTNESS = 0.40f

    /** 团心光用的椭圆阶段码（E0，最圆）：核球是圆的，不是旋涡。 */
    private const val CORE_STAGE = 0

    /** 团成员色里掺多少"团整体色温"（与 `ClusterDockLayout.SPECTRUM_BLEND` 同一个值）。 */
    private const val SPECTRUM_BLEND = 0.35f

    /** 方位角的黄金角步进（度）：Fibonacci 分布用的同一个角，叠再多也不出辐条。 */
    private const val GOLDEN_ANGLE_DEG = 137.50776f

    /** 方位抖动幅度（度）：只打散"严格递推"的痕迹。 */
    private const val AZIMUTH_JITTER_DEG = 6f

    /** 一整圈（度）。 */
    private const val FULL_TURN_DEG = 360f

    /** 光点亮度带（乘在成员色上）：矮一些才不会被加法混合叠成一片白雾。 */
    private const val POINT_MIN_BRIGHTNESS = 0.55f
    private const val POINT_MAX_BRIGHTNESS = 1.0f

    /** 星系贴片亮度带：比光点略暗（它面积大，亮起来会过曝）。 */
    private const val GALAXY_MIN_BRIGHTNESS = 0.50f
    private const val GALAXY_MAX_BRIGHTNESS = 0.85f

    /** 团缘柔边亮度带：一片弥漫光，不该有亮核。 */
    private const val HAZE_MIN_BRIGHTNESS = 0.22f
    private const val HAZE_MAX_BRIGHTNESS = 0.42f

    /**
     * 到眼睛的最小距离（团半径 = 1）：0.02 ≈ 终态 0.58 m。
     *
     * 成员落到眼睛旁边时，`距离 → 0` 会让反推的 halfSize 也趋近 0（退化四边形），
     * 也会让"恒角径"在数值上失去意义。夹一个下限即可，观感上不会有人贴着鼻子数点。
     */
    private const val MINIMUM_EYE_DISTANCE_RADII = 0.02f

    /**
     * 每层的半径分布指数（`r = 内沿 + 跨度 × u^power`）。
     *
     * `> 1` = 往外挤（团缘更空）、`< 1` = 往里挤（核心更密）。
     * 核心 0.7、主体 0.75、晕 0.8、团缘 0.9 —— 越往外越均匀，
     * 与"团心最密、外围稀疏但铺满"的读法一致。
     */
    private const val CORE_RADIUS_POWER = 0.70f
    private const val BODY_RADIUS_POWER = 0.75f
    private const val HALO_RADIUS_POWER = 0.80f
    private const val RIM_RADIUS_POWER = 0.90f

    /**
     * 团缘团块的**冷色**柔边格：`TILE_REFLECTION_HAZE`（图集第 31 格）。
     *
     * 与 `ClusterDockLayout` 的雾用同一格：径向轮廓最平（中心 129 / 半程 59 / 边缘 20），
     * 叠起来是一条连续的光，而不是每片一个亮核。
     */
    private const val RIM_COOL_TILE = TILE_REFLECTION_HAZE

    /** 团缘团块的**暖色**柔边格：椭圆星系格里最平的 E2（见 `ClusterDockLayout.FOG_WARM_TILE`）。 */
    private const val RIM_WARM_TILE = TILE_ELLIPTICAL_BASE + 2

    /** 每隔几片掺一片暖格（3 冷 1 暖，合计约 5200 K）。 */
    private const val RIM_WARM_TILE_EVERY = 4

    /**
     * 终态团半径（米）：盘半径 × 145° 视野反推的倍率。
     *
     * 与 `WarpApproachTimeline.IN_FACE_SCALE` 同一个推导，这里只是复述一遍便于读公式。
     */
    fun terminalClusterRadiusM(): Float = DISK_RADIUS_M * IN_FACE_SCALE

    /**
     * 把"想要的终态角径"换成团坐标里的半边长度。
     *
     * @param distanceFromEyeRadii 该片到眼睛的距离（团半径 = 1）
     * @param fullAngleDeg 想要的终态全角（度）
     * @return 四边形的半边长度（团半径 = 1）
     */
    fun angularHalfSizeRadii(distanceFromEyeRadii: Float, fullAngleDeg: Float): Float {
        if (!distanceFromEyeRadii.isFinite() || !fullAngleDeg.isFinite() || fullAngleDeg <= 0f) return 0f
        val distance = distanceFromEyeRadii.coerceAtLeast(MINIMUM_EYE_DISTANCE_RADII)
        return distance * tan(halfAngleRadOf(fullAngleDeg).toDouble()).toFloat()
    }

    /**
     * 该片到眼睛的距离（团半径 = 1，取终态眼位）。
     *
     * @param x 团坐标 X
     * @param y 团坐标 Y
     * @param z 团坐标 Z（+Z 指向观察者）
     */
    fun distanceFromEyeRadii(x: Float, y: Float, z: Float): Float {
        val dx = x
        val dy = y
        val dz = z - eyeDistanceRadii
        return sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(MINIMUM_EYE_DISTANCE_RADII)
    }

    /**
     * 这一片是否落在那只 5° 视锥里（终态几何）。
     *
     * 判据是"从眼睛看出去的**角偏移**"，不是"离团心多近"：
     * 团心附近的成员若贴着轴线，同样算在锥内（那正是核心那几颗）。
     *
     * @param x 团坐标 X
     * @param y 团坐标 Y
     * @param z 团坐标 Z
     * @return 在锥内返回 `true`
     */
    fun isInsideGalaxyCone(x: Float, y: Float, z: Float): Boolean {
        val depth = eyeDistanceRadii - z
        // 眼睛之后（或正好在眼平面上）的成员永远看不见，不算锥内
        if (depth <= 0f) return false
        val offset = sqrt(x * x + y * y)
        return atan((offset / depth).toDouble()) <= coneHalfAngleRad
    }

    /**
     * 某层的光点数。
     *
     * @param shellIndex 层号（`0..3`；越界按 0 处理）
     * @param memberCount 星表成员数（`< 0` 按 0 处理）
     */
    fun pointCountOf(shellIndex: Int, memberCount: Int): Int {
        val members = memberCount.coerceAtLeast(0)
        return when (shellIndex) {
            0 -> (CORE_POINTS + (members * CORE_POINTS_PER_MEMBER).toInt()).coerceAtMost(CORE_POINTS_MAX)
            1 -> (BODY_POINTS + (members * BODY_POINTS_PER_MEMBER).toInt()).coerceAtMost(BODY_POINTS_MAX)
            2 -> (HALO_POINTS + (members * HALO_POINTS_PER_MEMBER).toInt()).coerceAtMost(HALO_POINTS_MAX)
            else -> (RIM_POINTS + (members * RIM_POINTS_PER_MEMBER).toInt()).coerceAtMost(RIM_POINTS_MAX)
        }
    }

    /**
     * 某层的**星系贴片**数（只占极少数）。
     *
     * @param shellIndex 层号（`0..3`；越界按 3 处理）
     * @param memberCount 星表成员数
     */
    fun galaxyCountOf(shellIndex: Int, memberCount: Int): Int {
        val members = memberCount.coerceAtLeast(0)
        return when (shellIndex) {
            0 -> CORE_GALAXIES
            1 -> (BODY_GALAXIES + (members * BODY_GALAXIES_PER_MEMBER).toInt()).coerceAtMost(BODY_GALAXIES_MAX)
            2 -> (HALO_GALAXIES + (members * HALO_GALAXIES_PER_MEMBER).toInt()).coerceAtMost(HALO_GALAXIES_MAX)
            else -> (RIM_GALAXIES + (members * RIM_GALAXIES_PER_MEMBER).toInt()).coerceAtMost(RIM_GALAXIES_MAX)
        }
    }

    /**
     * 整团一共几片（日志 / 测试用）。
     *
     * @param memberCount 星表成员数
     * @return 四层之和（含团心那一团光）
     */
    fun spriteCountOf(memberCount: Int): Int {
        var total = 1
        for (shellIndex in 0 until SHELL_COUNT) {
            total += pointCountOf(shellIndex, memberCount) + galaxyCountOf(shellIndex, memberCount)
        }
        return total
    }

    /**
     * 整团一共**几个星系贴片**（其余都是光点；日志用）。
     *
     * @param memberCount 星表成员数
     */
    fun totalGalaxyCountOf(memberCount: Int): Int =
        (0 until SHELL_COUNT).sumOf { galaxyCountOf(it, memberCount) }

    /**
     * 整团一共**几个光点**（日志用）。
     *
     * @param memberCount 星表成员数
     */
    fun totalPointCountOf(memberCount: Int): Int =
        (0 until SHELL_COUNT).sumOf { pointCountOf(it, memberCount) }

    /**
     * 把一整个团摊成四层贴片。
     *
     * 返回顺序固定：**核心 → 主体 → 晕 → 团缘（模糊）**，就是逐层淡入的顺序。
     *
     * @param clusterId 团的稳定 id（种子来源；同一个 id 永远同一张构图）
     * @param memberCount 星表成员数（只影响片数，不影响包的体积）
     * @param shellCount 层数（`1..4`；小于 4 时按"核心 + 主体 + 晕 + 团缘"的顺序截断，
     *   让 `shellCount = 2` 得到的是"核心 + 主体"，便于分档调试）
     * @return 从亮到暗的各层；`shellCount <= 0` 时返回空列表
     */
    fun shellsOf(
        clusterId: String,
        memberCount: Int,
        shellCount: Int = SHELL_COUNT,
    ): List<ClusterApproachShell> {
        if (shellCount <= 0) return emptyList()
        val spectrum = ClusterDockLayout.spectrumOf(memberCount)
        val shells = ArrayList<ClusterApproachShell>(shellCount)
        for (index in 0 until shellCount.coerceAtMost(SHELL_COUNT)) {
            val shell = shellOf(clusterId, index, memberCount, spectrum)
            if (shell.sprites.isNotEmpty()) shells += shell
        }
        return shells
    }

    /**
     * 摊出一层。
     *
     * @param clusterId 团 id（种子）
     * @param shellIndex 层号（`0..3`）
     * @param memberCount 成员数（只影响片数）
     * @param spectrum 团的整体色温
     */
    private fun shellOf(
        clusterId: String,
        shellIndex: Int,
        memberCount: Int,
        spectrum: SkyTint,
    ): ClusterApproachShell {
        val spec = specOf(shellIndex)
        val sprites = ArrayList<ClusterApproachSprite>(
            pointCountOf(shellIndex, memberCount) + galaxyCountOf(shellIndex, memberCount) + 1,
        )
        if (shellIndex == 0) sprites += coreGlowOf(clusterId, spectrum)
        val pointCount = pointCountOf(shellIndex, memberCount)
        for (index in 0 until pointCount) {
            sprites += pointOf(clusterId, shellIndex, spec, index, spectrum)
        }
        val galaxyCount = galaxyCountOf(shellIndex, memberCount)
        for (index in 0 until galaxyCount) {
            sprites += galaxyOf(clusterId, shellIndex, spec, index, spectrum)
        }
        return ClusterApproachShell(sprites = sprites, blurred = spec.blurred)
    }

    /**
     * 一片**光点**：在该层的球壳里均匀取一点，尺寸按终态角径反推。
     *
     * @param clusterId 团 id（种子）
     * @param shellIndex 层号
     * @param spec 该层配方
     * @param index 片序号（方位角递推 + 种子）
     * @param spectrum 团整体色温
     */
    private fun pointOf(
        clusterId: String,
        shellIndex: Int,
        spec: ShellSpec,
        index: Int,
        spectrum: SkyTint,
    ): ClusterApproachSprite {
        val key = "$clusterId/approach$shellIndex/p$index"
        val random = SplitMix64(fnv1a64(key))
        val radiusSample = random.nextDouble().toFloat()
        val depthSample = random.nextDouble().toFloat()
        val brightnessSample = random.nextDouble().toFloat()
        val azimuthJitter = (random.nextDouble().toFloat() * 2f - 1f) * AZIMUTH_JITTER_DEG
        val rollDegrees = random.nextDouble().toFloat() * FULL_TURN_DEG

        val radius = spec.innerRadius + (spec.outerRadius - spec.innerRadius) * radiusSample.pow(spec.radiusPower)
        // 球面均匀方向：z 均匀取 [-1,1]、方位按黄金角递推（含抖动）
        val z = depthSample * 2f - 1f
        val radial = sqrt((1f - z * z).coerceAtLeast(0f))
        val azimuthDegrees = ((index * GOLDEN_ANGLE_DEG + azimuthJitter) % 360f + 360f) % 360f
        val azimuthRadians = Math.toRadians(azimuthDegrees.toDouble())
        val x = (radial * cos(azimuthRadians)).toFloat() * radius
        val y = (radial * sin(azimuthRadians)).toFloat() * radius
        val depth = z * radius

        val distance = distanceFromEyeRadii(x, y, depth)
        val halfSize = angularHalfSizeRadii(distance, POINT_FULL_ANGLE_DEG)
        val tint = blend(GalacticSkyLayout.tintOfGalaxy(key), spectrum, SPECTRUM_BLEND)
        val level = POINT_MIN_BRIGHTNESS + (POINT_MAX_BRIGHTNESS - POINT_MIN_BRIGHTNESS) * brightnessSample
        return ClusterApproachSprite(
            x = x,
            y = y,
            z = depth,
            halfSize = halfSize,
            tileIndex = TILE_STAR_GRAINS,
            red = tint.red * level,
            green = tint.green * level,
            blue = tint.blue * level,
            rollDegrees = rollDegrees,
            isPoint = true,
        )
    }

    /**
     * 一片**星系贴片**：只在前方 [GALAXY_CONE_FULL_ANGLE_DEG] 视锥里取，尺寸按终态角径反推。
     *
     * ## 为什么锥体是"针"形
     *
     * 终态时眼睛在团半径的 0.315 处（**在团里面**）。于是 5° 视锥不是"团心附近一团"，
     * 而是从眼睛向团心方向张开的一根细针：`半宽(z) = tan(2.5°) × (眼距 − z)`。
     * 锥内的成员在屏幕上都落在中心那个 5° 小圆里，深度差异带来前后层次。
     *
     * @param clusterId 团 id（种子）
     * @param shellIndex 层号
     * @param spec 该层配方
     * @param index 片序号
     * @param spectrum 团整体色温
     */
    private fun galaxyOf(
        clusterId: String,
        shellIndex: Int,
        spec: ShellSpec,
        index: Int,
        spectrum: SkyTint,
    ): ClusterApproachSprite {
        val key = "$clusterId/approach$shellIndex/g$index"
        val random = SplitMix64(fnv1a64(key))
        val depthSample = random.nextDouble().toFloat()
        val offsetSample = random.nextDouble().toFloat()
        val azimuthSample = random.nextDouble().toFloat()
        val brightnessSample = random.nextDouble().toFloat()
        val rollDegrees = random.nextDouble().toFloat() * FULL_TURN_DEG

        // 沿针轴取深度：核心层允许取到团心前方（眼睛与团心之间）那一小段，
        // 其余各层都取团心之后的正半轴 —— 与"半径带 = 到团心的距离"一致。
        val zNear = if (shellIndex == 0) 0f else -spec.outerRadius
        val zFar = if (shellIndex == 0) frontSpikeLimitRadii() else -spec.innerRadius
        val z = zNear + (zFar - zNear) * depthSample
        // 锥面半宽：z 一定小于眼距（zFar 最远到核心层的前方尖刺）
        val coneRadius = tan(coneHalfAngleRad.toDouble()).toFloat() * (eyeDistanceRadii - z).coerceAtLeast(0f)
        // 圆盘内均匀分布：半径按 sqrt 采样，否则会挤在中心
        val offsetRadius = coneRadius * sqrt(offsetSample)
        val azimuthRadians = Math.toRadians((azimuthSample * FULL_TURN_DEG).toDouble())
        var x = (offsetRadius * cos(azimuthRadians)).toFloat()
        var y = (offsetRadius * sin(azimuthRadians)).toFloat()
        var depth = z

        // 半径带是"到团心的距离"：靠锥边取点时可能略微越界（最多 +0.002 团半径），
        // 按比例收回来，保证测试与"最外层不出团半径"那条判据都成立。
        val radius = sqrt(x * x + y * y + depth * depth)
        if (radius > spec.outerRadius && radius > 0f) {
            val shrink = spec.outerRadius / radius
            x *= shrink
            y *= shrink
            depth *= shrink
        }

        val distance = distanceFromEyeRadii(x, y, depth)
        val halfSize =
            angularHalfSizeRadii(
                distance,
                if (spec.blurred) HAZE_FULL_ANGLE_DEG else GALAXY_FULL_ANGLE_DEG,
            )
        val tint = blend(GalacticSkyLayout.tintOfGalaxy(key), spectrum, SPECTRUM_BLEND)
        val level =
            if (spec.blurred) {
                HAZE_MIN_BRIGHTNESS + (HAZE_MAX_BRIGHTNESS - HAZE_MIN_BRIGHTNESS) * brightnessSample
            } else {
                GALAXY_MIN_BRIGHTNESS + (GALAXY_MAX_BRIGHTNESS - GALAXY_MIN_BRIGHTNESS) * brightnessSample
            }
        return ClusterApproachSprite(
            x = x,
            y = y,
            z = depth,
            halfSize = halfSize,
            tileIndex = if (spec.blurred) rimTileOf(index) else galaxyTileOf(GalacticSkyLayout.morphologyOfGalaxy(key)),
            red = tint.red * level,
            green = tint.green * level,
            blue = tint.blue * level,
            rollDegrees = rollDegrees,
            isPoint = false,
        )
    }

    /**
     * 核心层星系贴片允许取到"团心与眼睛之间"的那一小段深度上限（团半径 = 1）。
     *
     * 取 `0.46 × 眼距`：再往前就贴到眼睛上了（那一带的成员在屏幕上会糊成一片）。
     */
    private fun frontSpikeLimitRadii(): Float = eyeDistanceRadii * FRONT_SPIKE_RATIO

    /** 团心前方尖刺的深度上限相对眼距的比例。 */
    private const val FRONT_SPIKE_RATIO = 0.46f

    /** 团心那一团叠加光：位置固定原点、固定椭圆格（别把旋臂画到团心上）。 */
    private fun coreGlowOf(clusterId: String, spectrum: SkyTint): ClusterApproachSprite {
        val distance = distanceFromEyeRadii(0f, 0f, 0f)
        return ClusterApproachSprite(
            x = 0f,
            y = 0f,
            z = 0f,
            halfSize = angularHalfSizeRadii(distance, CORE_GLOW_FULL_ANGLE_DEG),
            tileIndex = galaxyTileOf(GalaxyMorphology(GalaxyClass.ELLIPTICAL, CORE_STAGE)),
            red = spectrum.red * CORE_GLOW_BRIGHTNESS,
            green = spectrum.green * CORE_GLOW_BRIGHTNESS,
            blue = spectrum.blue * CORE_GLOW_BRIGHTNESS,
            rollDegrees = 0f,
            isPoint = false,
        )
    }

    /** 团缘柔边团的图集格：3 冷 1 暖（与 `ClusterDockLayout` 的雾同一套配比）。 */
    private fun rimTileOf(index: Int): Int =
        if (index % RIM_WARM_TILE_EVERY == 0) RIM_WARM_TILE else RIM_COOL_TILE

    /** 一层的几何配方（只由层号决定）。 */
    private class ShellSpec(
        val innerRadius: Float,
        val outerRadius: Float,
        val radiusPower: Float,
        val blurred: Boolean,
    )

    /** 层号 → 配方。 */
    private fun specOf(shellIndex: Int): ShellSpec =
        when (shellIndex) {
            0 -> ShellSpec(CORE_INNER_RADIUS, CORE_OUTER_RADIUS, CORE_RADIUS_POWER, blurred = false)
            1 -> ShellSpec(BODY_INNER_RADIUS, BODY_OUTER_RADIUS, BODY_RADIUS_POWER, blurred = false)
            2 -> ShellSpec(HALO_INNER_RADIUS, HALO_OUTER_RADIUS, HALO_RADIUS_POWER, blurred = false)
            else -> ShellSpec(RIM_INNER_RADIUS, RIM_OUTER_RADIUS, RIM_RADIUS_POWER, blurred = true)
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
}
