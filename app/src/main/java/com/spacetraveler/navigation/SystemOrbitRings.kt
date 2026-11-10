package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.OrbitRingPath
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.orbitRingStyleOf
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * **行星系轨道线的天文尺度投影**：把每颗行星的轨道按"船位 + 半长轴"投到天球上。
 *
 * ## 与旧实现（`OrbitProjection` / `OrbitArcMesh`）的区别
 *
 * | 项 | 旧 | 现在 |
 * | --- | --- | --- |
 * | 几何依据 | `SystemSkyLayout` 的**显示约定**角距（1.6°–34° 均分） | 真实半长轴 `a`（AU）+ 船位 `SystemCruiseState` |
 * | 形状 | 84° 弧段，两端渐隐 | 整圈闭合轨道（360°），只在本船掠过处断开 |
 * | 与行星的关系 | 只在到站第一眼重合 | **永远穿过行星本身**（同一份方位角函数） |
 * | 画哪些 | 锁定 + 最近 3 颗 | 全部行星（样本系统 8 条） |
 *
 * 旧实现的缺陷是结构性的：超巡时行星按 AU 摆位（`SystemSkyFromCruise`），
 * 而轨道弧按显示约定画，两者从第一帧起就不在同一套坐标里 ——
 * 实测现象是"黄线从行星旁边空过去"。
 *
 * ## 坐标与单位
 *
 * - 系内局部坐标：原点 = 主星中心，单位 AU，黄道面 = `y = 0`
 * - 行星轨道按**正圆**处理（半长轴 = 半径）：本项目不做轨道演化，
 *   偏心率只影响"行星此刻在哪"而不影响"轨道线画在哪"，
 *   现在的位置由 `planetAzimuthRadians` 的确定性方位角给出，圆与之一致。
 * - 投影方向由 `SystemSkyFromCruise.stageDirectionOf` 换算到天球，
 *   与窗外行星用的是同一个基 —— 所以线不会错位。
 *
 * ## 一个必须承认的几何事实：共面轨道会投成**同一个大圆**
 *
 * 八条轨道都在黄道面上，船也几乎在平面上（开局离面 0.0002 AU ≈ 3 万 km）。
 * 于是每条线的每个采样点投到天球上都在**同一个大圆**附近（实测最大偏角 0.04°）：
 * 从平面内部看，所有轨道天然叠成"绕着船的一圈"。这不是投影算错，
 * 也不能靠改公式消掉。能做的只有两件事，本对象都做了：
 *
 * 1. **重合归一**（[bandWeightOf]）：船在某条轨道圆**里面**时那条线的投影覆盖整圈，
 *    太阳系开局这类线有 5 条，完全重合。逐条压到 `1 / 重合条数` ⇒ 屏幕上的总亮度
 *    等于"一条线"的亮度，不会因为叠了 5 遍而饱和（实测修复前最亮像素 `(255,254,87)`，
 *    R/G 双双裁到 255）。
 * 2. **行星就近高亮**（[PLANET_HIGHLIGHT_HALF_DEG]）：每条线在自己行星附近满亮度，
 *    离得越远越压到重合归一那一档。于是"哪条线属于哪颗行星"重新可读，
 *    而整圈几何没有放弃。
 *
 * ## 近弧细分：为什么"贴着自己轨道飞"时必须加密采样
 *
 * 船在黄道面上方 `h`、投影又几乎落在轨道圆上时，最近的采样点就在**船的正下方**
 * （开局 `h = 0.0002 AU` = 3 万 km，地球轨道线从脚下 3 万 km 处经过）。
 * 那一段的方向变化极快：240 段均分（每段 1.5° 相位）时相邻两点方向能差 165°，
 * 按断线判据会被整段丢弃 —— 而地球正好落在被丢掉的那一段里，
 * 现象就是用户报的「**地球不在任何轨道线上**」。旧实现用
 * `0.15% × a`（1 AU 上 22 万 km）的近距剔除把这个缺口又放大到把整颗地球吞掉。
 *
 * 现在的做法：先按 240 点均分，再把**相邻方向差超过 [SUBDIVIDE_STEP_DEGREES] 的段**
 * 二分加密（最多 [NEAR_ARC_MAX_EXTRA_SAMPLES] 个额外采样、[SUBDIVIDE_MAX_PASSES] 轮）。
 * 只有"船贴着某条轨道"的那一条会多出采样（实测开局多 30–60 个），
 * 其余七条点数不变；加密后的近弧能被画出来，地球重新落在一条**可见的**线上。
 */
object SystemOrbitRings {

    /**
     * 每条轨道线的**粗**采样数（整圈）。
     *
     * 240 段 ⇒ 平均 1.5° 一段，与 0.12° 的线宽相比折线误差远小于一个像素。
     * 8 条线 = 1920 段，单次重建 2–3 ms，只在船位明显变化时发生（见 `OrbitRingRefreshGate`）。
     */
    const val SAMPLES_PER_RING = 240

    /**
     * 二分细分的触发角（度）：相邻采样方向差超过它就在中间插一个点。
     *
     * 4° 比断线判据（[MAX_SAMPLE_STEP_DEGREES] = 6°）低一档，给"插点之后仍然偏大"
     * 留一点余量：加密到 4° 以下的段在渲染层一定不会被当成异常段丢掉。
     */
    const val SUBDIVIDE_STEP_DEGREES = 4f

    /**
     * 允许画出的最大相邻夹角（度）。超过这个角的段两端亮度压到 0。
     *
     * 比渲染层的 `MAX_RING_SEGMENT_DEGREES`（6°）一致：先把过长的段断开成渐隐端点，
     * 渲染层那条兜底就几乎不会触发，断口看起来是"渐隐"而不是"被剪掉"。
     */
    const val MAX_SAMPLE_STEP_DEGREES = 6f

    /**
     * 近弧细分允许额外插入的采样数上限（每条线）。
     *
     * 开局实测只需要 30–60 个；上限 240（= 粗采样的两倍）是给"船压在某条轨道面上飞行"
     * 这种极端情形留的保险，同时把单条线的顶点数钉在 2 000 以内，
     * 免得一次重建从 2 ms 涨到 20 ms。
     */
    const val NEAR_ARC_MAX_EXTRA_SAMPLES = 240

    /**
     * 细分的最大轮数。
     *
     * 每轮把超限段一分为二：7 轮足以把 90° 的跳变压到 0.7°，
     * 而"跨过船舷"的那一对采样永远不会小于 6°（它们收敛到同一个方向），
     * 由 [MAX_SAMPLE_STEP_DEGREES] 负责断开。
     */
    private const val SUBDIVIDE_MAX_PASSES = 7

    /**
     * 行星就近高亮的角半径（度）。
     *
     * 14°：2K 舷窗上约 280 px，足够读出"这条线连着那颗行星"；再大就会与相邻行星的
     * 高亮区连成一片（太阳系相邻轨道的方位差约 45°）。
     */
    const val PLANET_HIGHLIGHT_HALF_DEG = 14f

    /**
     * "采样点就在船上"的距离阈值（AU）：1.5 万 km 的千分之一，纯数值保险。
     *
     * 这一点方向无意义（旧实现给 `Vec3.FORWARD` 兜底），必须连同左右两段一起压暗，
     * 否则会有一条线从"正下方"突然折向正前方。
     */
    internal const val SINGULAR_DISTANCE_AU = 1e-6

    /** 一圈的角度（弧度）。 */
    private const val FULL_TURN_RADIANS = Math.PI * 2.0

    /**
     * 生成整片行星系轨道线。
     *
     * @param system 行星系
     * @param cruise 船位（相对主星，AU）
     * @param starStageDirection 主星在天球上的方向（与 `SystemSkyFromCruise.bodiesOf` 传入同一个）
     * @param lockedPlanetName 锁定行星的名字；`null` = 无锁定（该条走普通样式）
     * @return 与 `system.planets` 等长的轨道线；行星数为 0 时为空列表
     */
    fun pathsOf(
        system: PlanetarySystem,
        cruise: SystemCruiseState,
        starStageDirection: Vec3,
        lockedPlanetName: String?,
    ): List<OrbitRingPath> {
        if (system.planets.isEmpty()) return emptyList()
        val count = system.planets.size
        val shipRadiusAu = sqrt(cruise.xAu * cruise.xAu + cruise.zAu * cruise.zAu)
        val wrappingWeight = bandWeightOf(system, cruise)
        return system.planets.mapIndexed { index, planet ->
            val locked = planet.name == lockedPlanetName
            // 只有"船在这条轨道圆里面"的线才投成覆盖整圈的大圆、才互相重合；
            // 圆外的行星（船外移到 30 AU 后的内行星）投出的是主星方向附近的一个小闭环，
            // 不参与叠加，不能跟着压暗，否则它们会凭空变暗成"没画"。
            val wrapsAroundShip = planet.semiMajorAxisAu >= shipRadiusAu
            ringOf(
                semiMajorAxisAu = planet.semiMajorAxisAu,
                azimuthRad = SystemSkyFromCruise.planetAzimuthRadians(system.id, index, count),
                cruise = cruise,
                starStageDirection = starStageDirection,
                locked = locked,
                // 锁定的那条整圈都亮（"我正在去这里"），不参与重合归一；
                // 其余覆盖整圈的压到 1/重合条数，保证叠起来的总亮度 = 单条线的亮度。
                farFade = when {
                    locked -> 1f
                    wrapsAroundShip -> wrappingWeight
                    else -> 1f
                },
            )
        }
    }

    /**
     * 重合归一系数：`1 / 投影覆盖整圈的轨道线条数`。
     *
     * 船在某条轨道圆**里面**（`a ≥ 船到主星的水平距离`）时，那条半径 `a` 的圆在船周围
     * 绕一整圈，投到天球上覆盖 **360° 方位**；圆外的行星只投出一段弧。
     * 所以"同一个大圆上叠了几条"= 覆盖整圈的条数，用它的倒数当远景亮度，
     * 屏幕上的合计亮度就与条数无关（加法混合下这是唯一能稳住亮度的做法）。
     *
     * 注意：这个系数只该用在**覆盖整圈**的那些轨道上（见 [pathsOf]）。
     *
     * @param system 行星系
     * @param cruise 船位（AU）
     * @return 0 < 系数 ≤ 1；行星数为 0 时返回 1
     */
    internal fun bandWeightOf(system: PlanetarySystem, cruise: SystemCruiseState): Float {
        if (system.planets.isEmpty()) return 1f
        val shipRadiusAu = sqrt(cruise.xAu * cruise.xAu + cruise.zAu * cruise.zAu)
        val wrapping = system.planets.count { it.semiMajorAxisAu >= shipRadiusAu }
        return 1f / max(1, wrapping).toFloat()
    }

    /**
     * 单条轨道线的投影。
     *
     * @param semiMajorAxisAu 半长轴（AU，> 0）
     * @param azimuthRad 行星此刻的方位角（弧度，与 `SystemSkyFromCruise` 同源）
     * @param cruise 船位
     * @param starStageDirection 主星天球方向
     * @param locked 是否用锁定样式（更亮更粗）
     * @param farFade 远景亮度（重合归一系数；锁定时为 1）
     */
    private fun ringOf(
        semiMajorAxisAu: Double,
        azimuthRad: Double,
        cruise: SystemCruiseState,
        starStageDirection: Vec3,
        locked: Boolean,
        farFade: Float,
    ): OrbitRingPath {
        val style = orbitRingStyleOf(locked)
        val samples = SAMPLES_PER_RING
        val points = ArrayList<RingSample>(samples + 1 + NEAR_ARC_MAX_EXTRA_SAMPLES)
        for (i in 0..samples) {
            points += sampleOf(
                theta = azimuthRad + (i.toDouble() / samples) * FULL_TURN_RADIANS,
                semiMajorAxisAu = semiMajorAxisAu,
                cruise = cruise,
                starStageDirection = starStageDirection,
            )
        }
        subdivideNearArc(points, semiMajorAxisAu, cruise, starStageDirection)

        val count = points.size
        val steps = FloatArray(count)
        for (i in 0 until count) {
            val toPrevious = if (i > 0) angleDegrees(points[i - 1].direction, points[i].direction) else 0f
            val toNext = if (i < count - 1) angleDegrees(points[i].direction, points[i + 1].direction) else 0f
            steps[i] = max(toPrevious, toNext)
        }
        // 第 0 个采样就是行星自己此刻的位置（θ = 方位角）⇒ 它的方向 = 行星的天球方向
        val planetDirection = points.first().direction

        val directions = ArrayList<Vec3>(count)
        val fades = ArrayList<Float>(count)
        for (i in 0 until count) {
            val point = points[i]
            val singular =
                point.distanceAu < SINGULAR_DISTANCE_AU ||
                    (i > 0 && points[i - 1].distanceAu < SINGULAR_DISTANCE_AU) ||
                    (i < count - 1 && points[i + 1].distanceAu < SINGULAR_DISTANCE_AU)
            val stepFade = 1f - smoothStep(SUBDIVIDE_STEP_DEGREES, MAX_SAMPLE_STEP_DEGREES, steps[i])
            val toPlanet = angleDegrees(point.direction, planetDirection)
            val near = 1f - smoothStep(0f, PLANET_HIGHLIGHT_HALF_DEG, toPlanet)
            val brightness = stepFade * (farFade + (1f - farFade) * near)
            directions += point.direction
            fades += if (singular) 0f else brightness
        }

        return OrbitRingPath(
            directions = directions,
            fades = fades,
            tint = style.tint,
            halfWidthDegrees = style.halfWidthDegrees,
        )
    }

    /**
     * 在"相邻方向跳变过大"的地方二分加密采样（就近修改 [points]）。
     *
     * ## 为什么必须加密而不是丢弃
     *
     * 船贴着自己那条轨道飞时，最近的采样点就在正下方，方向从"正下方"一路扫到"贴着黄道面"。
     * 240 段均分只能采到这条扫程的两端，中间一段的方向差能到 160° 以上 ——
     * 既不能画（弦会横穿天球），又会把**行星所在的那一段**一起丢掉。
     * 加密后扫程被拆成 4° 以下的小段，行星就落在一条真正画出来的线上。
     *
     * 只影响"船贴着"的那一条：其余轨道最近点都在 0.5 AU 以上，一段都不会插。
     *
     * @param points 采样点（按 θ 升序，首尾同向；本函数原地插入中点）
     * @param semiMajorAxisAu 半长轴（AU）
     * @param cruise 船位
     * @param starStageDirection 主星天球方向
     */
    private fun subdivideNearArc(
        points: MutableList<RingSample>,
        semiMajorAxisAu: Double,
        cruise: SystemCruiseState,
        starStageDirection: Vec3,
    ) {
        var extra = 0
        var pass = 0
        var changed = true
        while (changed && pass < SUBDIVIDE_MAX_PASSES && extra < NEAR_ARC_MAX_EXTRA_SAMPLES) {
            changed = false
            var i = 0
            while (i < points.size - 1 && extra < NEAR_ARC_MAX_EXTRA_SAMPLES) {
                if (angleDegrees(points[i].direction, points[i + 1].direction) > SUBDIVIDE_STEP_DEGREES) {
                    val middleTheta = (points[i].theta + points[i + 1].theta) * 0.5
                    points.add(
                        i + 1,
                        sampleOf(middleTheta, semiMajorAxisAu, cruise, starStageDirection),
                    )
                    extra++
                    changed = true
                    // 跳过刚插入的点：本轮不再对它的右半段插点，下一轮（pass+1）继续
                    i++
                }
                i++
            }
            pass++
        }
    }

    /**
     * 取轨道上 `theta` 处的一个采样点的**天球方向**。
     *
     * @param theta 轨道参数角（弧度，从局部 +X 量向 +Z）
     * @param semiMajorAxisAu 半长轴（AU）
     * @param cruise 船位（AU）
     * @param starStageDirection 主星天球方向
     * @return 采样点（方向 + 到船的距离）
     */
    private fun sampleOf(
        theta: Double,
        semiMajorAxisAu: Double,
        cruise: SystemCruiseState,
        starStageDirection: Vec3,
    ): RingSample {
        // 轨道采样点的局部 y 恒为 0（黄道面），所以 dy = 0 − 船位 y
        val dx = semiMajorAxisAu * cos(theta) - cruise.xAu
        val dy = -cruise.yAu
        val dz = semiMajorAxisAu * sin(theta) - cruise.zAu
        val distanceAu = sqrt(dx * dx + dy * dy + dz * dz)
        val localDirection =
            if (distanceAu > 1e-12) {
                Vec3((dx / distanceAu).toFloat(), (dy / distanceAu).toFloat(), (dz / distanceAu).toFloat())
            } else {
                // 采样点就在船上：方向无意义，亮度会被压到 0，随便给一个方向保住数组长度
                Vec3.FORWARD
            }
        return RingSample(
            theta = theta,
            direction = SystemSkyFromCruise.stageDirectionOf(localDirection, starStageDirection),
            distanceAu = distanceAu,
        )
    }
}

/**
 * 一个轨道采样点。
 *
 * @param theta 轨道参数角（弧度）：二分加密时用它插中点
 * @param direction 天球方向（单位向量）
 * @param distanceAu 该点到船的距离（AU，用于"就在船上"的奇异点判定）
 */
private data class RingSample(
    val theta: Double,
    val direction: Vec3,
    val distanceAu: Double,
)

/**
 * 两个**单位**方向之间的夹角（度）。
 *
 * 用 `acos` 而不是 `atan2(|叉积|, 点积)`：这里的输入都只差几度，
 * `acos` 在该区间精度足够，而且调用频率低（每条线 300 次上下）。
 */
private fun angleDegrees(first: Vec3, second: Vec3): Float {
    val dot = Vec3.dot(first, second).coerceIn(-1f, 1f)
    return Math.toDegrees(acos(dot.toDouble())).toFloat()
}

/**
 * 平滑阶跃：`value ≤ edge0` 返回 0，`value ≥ edge1` 返回 1，中间三次平滑。
 *
 * @param edge0 下沿（含）
 * @param edge1 上沿（含，必须 > edge0，否则退化成硬阶跃）
 * @param value 输入
 */
private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
    if (!(edge1 > edge0)) return if (value >= edge1) 1f else 0f
    val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
