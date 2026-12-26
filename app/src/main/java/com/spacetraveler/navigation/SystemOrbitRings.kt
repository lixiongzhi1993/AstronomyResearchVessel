package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.AsteroidBelt
import com.spacetraveler.universe.MoonDiagram
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.adapter.OrbitPathKind
import com.spacetraveler.universe.adapter.OrbitRingPath
import com.spacetraveler.universe.adapter.orbitRingStyleOf
import kotlin.math.abs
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
 * 低高度穿过黄道面时，多条轨道可以在同一像素上重叠。
 * 导航线按 alpha 覆盖，交汇处的颜色受线本身限制。绕船的轨道另按 [bandWeightOf]
 * 分摊远处的覆盖率，行星附近 [PLANET_HIGHLIGHT_HALF_DEG] 范围平滑恢复可见度。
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
 * 现在的做法：先按投影弦高定粗采样数，再把**相邻方向差超过 [SUBDIVIDE_STEP_DEGREES] 的段**
 * 二分加密（最多 [NEAR_ARC_MAX_EXTRA_SAMPLES] 个额外采样、[SUBDIVIDE_MAX_PASSES] 轮）。
 * 只有"船贴着某条轨道"的那一条会多出采样（实测开局多 30–60 个），
 * 其余七条点数不变；加密后的近弧能被画出来，地球重新落在一条**可见的**线上。
 */
object SystemOrbitRings {

    /**
     * 每条轨道线的**粗**采样数（整圈）。
     *
     * ## 为什么从 240 降到 128（2026-11-10，BUG-0065）
     *
     * 一条线 240 段 = 960 顶点，13 条就是 12.5k 顶点；`replaceWithMeshModel` 按
     * **KB 实测 11.5 ms / 1000 顶点** 计，单次就要 140 ms 以上（模拟器实测 201–852 ms）。
     * 这个成本在超巡时会撞上"每帧都想过判据"的位移，于是每帧付一次。
     *
     * 128 段把顶点数压到 6.7k（-46%），而**几何误差仍然远小于线宽**：
     * 128 段 ⇒ 每段 2.81°，弦高 = `R·(1 − cos(1.4°))` ≈ 0.0003 R；
     * 天球半径 10 m 时是 **3 mm**，而线宽 0.12° 在同样半径上是 **21 mm** ——
     * 折线误差只有线宽的 1/7，肉眼不可分。
     *
     * 128 段还有一个副作用是**好的**：它落在 [SUBDIVIDE_STEP_DEGREES]（4°）以下，
     * 于是均匀段不再触发二分加密，细分只发生在"船贴着轨道飞"的近弧上 ——
     * 正是需要加密的那一段。240 段时平均 1.5° 同样不触发，所以这一点行为不变。
     *
     * ## 2026-11-10 晚复查：为什么没有继续往下砍
     *
     * 把成本拆开确认了 `replaceWithMeshModel` 就是 **11.5 ms / 1000 顶点** 的线性成本
     * （13 条 × 128 段 = 6.7k 顶点 ⇒ 单次 **79–95 ms**），Kotlin 侧投影 + 顶点构建合计
     * 只有 20–30 ms ⇒ 唯一有效的降本手段是减顶点或减"每次重传的顶点"。
     *
     * 但 128 段已经贴着细分阈值：64 段（5.63°/段）> [SUBDIVIDE_STEP_DEGREES] 4°，
     * `subdivideNearArc` 会把它再对折回 128 段，**净顶点不降反升**。所以减采样这条路
     * 必须先动细分阈值，而那样近弧的折角会露出来 —— 取舍见 BUG-0065 §12，未拍板前保持 128。
     */
    const val SAMPLES_PER_RING = 128

    const val RING_SAMPLE_STEP_DEGREES = 360f / SAMPLES_PER_RING
    const val MIN_RING_SAMPLES = 12

    // 2K 舷窗约 20 px/°。半径 R 的小圈用 n 条弦，弦高 ≤ R·π²/(2n²)。
    // 按周长 C = 2πR 反推段数，另保留大圈的角步长限制和近弧细分。
    internal const val TARGET_SAG_DEGREES = 0.022f

    internal fun ringSampleCountFor(totalAngleDegrees: Float): Int {
        if (!totalAngleDegrees.isFinite() || totalAngleDegrees <= 0f) return MIN_RING_SAMPLES
        val bySag = sqrt(Math.PI * totalAngleDegrees / (4.0 * TARGET_SAG_DEGREES))
        val byStep = totalAngleDegrees.toDouble() / RING_SAMPLE_STEP_DEGREES
        return Math.ceil(max(bySag, byStep)).toInt().coerceIn(MIN_RING_SAMPLES, SAMPLES_PER_RING)
    }

    /**
     * 二分细分的触发角（度）：相邻采样方向差超过它就在中间插一个点。
     *
     * 4° 比断线判据（[MAX_SAMPLE_STEP_DEGREES] = 6°）低一档，给"插点之后仍然偏大"
     * 留一点余量：加密到 4° 以下的段在渲染层一定不会被当成异常段丢掉。
     */
    const val SUBDIVIDE_STEP_DEGREES = 4f
    private val subdivideDot = cos(Math.toRadians(SUBDIVIDE_STEP_DEGREES.toDouble())).toFloat()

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
        val projection = SystemSkyFromCruise.StageProjection(starStageDirection)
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
                projection = projection,
                locked = locked,
                // 锁定的那条整圈都亮（"我正在去这里"），不参与重合归一；
                // 其余覆盖整圈的压到 1/重合条数，交汇处也不会比单条线更亮。
                farFade = when {
                    locked -> 1f
                    wrapsAroundShip -> wrappingWeight
                    else -> 1f
                },
            )
        }
    }

    /**
     * 在母行星局部系投影真实轨道。后台线程只读不可变参数，不能触碰主线程的几何缓存。
     * 小于线宽的圈会聚成一团亮点，按角径淡出。锁定的轨道保留，并沿用行星锁定色。
     */
    fun moonPathsOf(
        system: PlanetarySystem,
        cruise: SystemCruiseState,
        starStageDirection: Vec3,
        lockedId: String?,
    ): List<OrbitRingPath> {
        if (system.moons.isEmpty()) return emptyList()
        val projection = SystemSkyFromCruise.StageProjection(starStageDirection)
        val minAngle = orbitRingStyleOf(false).halfWidthDegrees * MoonDiagram.WIDTH_RATIO
        val relative = system.planets.mapIndexed { index, planet ->
            val phase = SystemSkyFromCruise.planetAzimuthRadians(system.id, index, system.planets.size)
            planet.name to SystemCruiseState(
                cruise.xAu - planet.semiMajorAxisAu * cos(phase),
                cruise.yAu,
                cruise.zAu - planet.semiMajorAxisAu * sin(phase),
            )
        }.toMap()
        return system.moons.mapNotNull { moon ->
            val eye = relative[moon.parentName] ?: return@mapNotNull null
            val angle = Math.toDegrees(moon.orbitRadiusAu / eye.distanceToStarAu().coerceAtLeast(1e-12)).toFloat()
            val locked = moon.name == lockedId
            val visibility = if (locked) 1f else smoothStep(minAngle, minAngle * 3, angle)
            if (visibility <= 0f) return@mapNotNull null
            val path = ringOf(
                moon.orbitRadiusAu, SystemSkyFromCruise.moonAzimuthRadians(system.id, moon.name),
                eye, projection, locked, farFade = 1f, widthScale = MoonDiagram.WIDTH_RATIO,
            )
            if (visibility == 1f) path else path.copy(fades = path.fades.map { it * visibility })
        }
    }

    /**
     * 重合归一系数：`1 / 投影覆盖整圈的轨道线条数`。
     *
     * 船在某条轨道圆**里面**（`a ≥ 船到主星的水平距离`）时，那条半径 `a` 的圆在船周围
     * 绕一整圈，投到天球上覆盖 **360° 方位**；圆外的行星只投出一段弧。
     * 所以"同一个大圆上叠了几条"= 覆盖整圈的条数，用它的倒数当远景亮度，
     * 作为普通透明混合下的覆盖率，既能透出背景，也能让重合处保持在单线亮度以内。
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
     * @param projection 本次共用的天球投影基
     * @param locked 是否用锁定样式（更亮更粗）
     * @param farFade 远景亮度（重合归一系数；锁定时为 1）
     */
    private fun ringOf(
        semiMajorAxisAu: Double,
        azimuthRad: Double,
        cruise: SystemCruiseState,
        projection: SystemSkyFromCruise.StageProjection,
        locked: Boolean,
        farFade: Float,
        widthScale: Float = 1f,
    ): OrbitRingPath {
        val style = orbitRingStyleOf(locked)
        val (points, steps) = projectRing(semiMajorAxisAu, azimuthRad, cruise, projection)
        // 第 0 个采样就是行星自己此刻的位置（θ = 方位角）⇒ 它的方向 = 行星的天球方向
        val planetDirection = points.first().direction

        val directions = ArrayList<Vec3>(points.size)
        val fades = ArrayList<Float>(points.size)
        for (i in points.indices) {
            val point = points[i]
            val singular =
                point.distanceAu < SINGULAR_DISTANCE_AU ||
                    (i > 0 && points[i - 1].distanceAu < SINGULAR_DISTANCE_AU) ||
                    (i < points.size - 1 && points[i + 1].distanceAu < SINGULAR_DISTANCE_AU)
            val stepFade = 1f - smoothStep(SUBDIVIDE_STEP_DEGREES, MAX_SAMPLE_STEP_DEGREES, steps[i])
            // 远端本来就全亮时，高光混合的系数为零，省去整圈 acos。
            val brightness = if (farFade == 1f) stepFade else {
                val toPlanet = angleDegrees(point.direction, planetDirection)
                val near = 1f - smoothStep(0f, PLANET_HIGHLIGHT_HALF_DEG, toPlanet)
                stepFade * (farFade + (1f - farFade) * near)
            }
            directions += point.direction
            fades += if (singular) 0f else brightness
        }

        return OrbitRingPath(
            directions = directions,
            fades = fades,
            tint = style.tint,
            halfWidthDegrees = style.halfWidthDegrees * widthScale,
        )
    }

    /**
     * 将小行星带投成连续的透明层。所有半径共用方位采样，径向只插值密度，
     * 解决远看多条等宽线覆盖同一像素、近看带内呈条纹的问题。
     *
     * 共面时环面正好退化成线。用单圈薄尘过渡，避免飞进带内时跨过观察点连三角形。
     */
    fun beltPathsOf(
        belt: AsteroidBelt,
        cruise: SystemCruiseState,
        starStageDirection: Vec3,
    ): List<OrbitRingPath> {
        val projection = SystemSkyFromCruise.StageProjection(starStageDirection)
        val width = belt.outerAu - belt.innerAu
        val height = abs(cruise.yAu)
        val distance = cruise.distanceToStarAu()
        // 远处用投影带宽判断是否还能分辨上下边界，带内按离面高度防止奇点。
        val projectedWidth = Math.toDegrees(width * height / max(distance * distance, width * width))
        val face = smoothStep(0.25f, 1f, (projectedWidth / belt.halfWidthDegrees).toFloat()) *
            smoothStep(0.01f, 0.05f, (height / width).toFloat())
        val paths = ArrayList<OrbitRingPath>()
        val shipRadius = sqrt(cruise.xAu * cruise.xAu + cruise.zAu * cruise.zAu)
        val (outer, steps) = projectRing(belt.outerAu, 0.0, cruise, projection)
        if (face < 1f) {
            // 圈外看去前后两段重合，各分一半。圈内则只有一层。
            val weight = (1f - face) * if (shipRadius < belt.outerAu) 1f else 0.5f
            paths += OrbitRingPath(
                directions = outer.map { it.direction },
                fades = steps.map { weight * (1f - smoothStep(SUBDIVIDE_STEP_DEGREES, MAX_SAMPLE_STEP_DEGREES, it)) },
                tint = belt.tint,
                halfWidthDegrees = belt.halfWidthDegrees,
                kind = OrbitPathKind.BELT_EDGE,
            )
        }
        if (face <= 0f) return paths

        // 外缘给出远景弦高上界，近船处再按最接近船的半径补方位采样。
        val nearest = shipRadius.coerceIn(belt.innerAu, belt.outerAu)
        val gridRadius = if (distance < 2.0 * belt.outerAu) nearest else belt.outerAu
        val grid = if (gridRadius < belt.outerAu) {
            outer.mapTo(ArrayList()) { sampleOf(it.theta, nearest, cruise, projection) }.also {
                subdivideNearArc(it, nearest, cruise, projection)
            }
        } else outer
        // 径向密度平坦的区间可跨行连接。最近点处合并后的跨度不超过约 6°，
        // 否则保留原有径向采样。两侧软边不简化。
        val range = kotlin.math.hypot(height, nearest - shipRadius)
        val radii = if (belt.ringCount > 2) belt.radii else listOf(belt.innerAu, belt.innerAu + width / 2, belt.outerAu)
        var previous = belt.innerAu
        for ((index, radius) in radii.withIndex()) {
            val next = radii.getOrNull(index + 1)
            if (next != null && next - previous <= 0.1 * range &&
                belt.densityOf(previous) == 1.0 && belt.densityOf(next) == 1.0
            ) continue
            previous = radius
            val density = belt.densityOf(radius).toFloat() * face
            val directions = if (radius == gridRadius) {
                grid.map { it.direction }
            } else {
                grid.map { sampleOf(it.theta, radius, cruise, projection).direction }
            }
            paths += OrbitRingPath(
                directions = directions,
                fades = List(grid.size) { density },
                tint = belt.tint,
                halfWidthDegrees = belt.halfWidthDegrees,
                kind = OrbitPathKind.BELT_ROW,
            )
        }
        return paths
    }

    /**
     * 把一圈轨道投成天球采样 + 近弧细分，返回采样点与每点超阈值的最大相邻夹角（度，正常段记 0）。
     *
     * @param semiMajorAxisAu 半长轴（AU，> 0）
     * @param azimuthRad 采样起始相位（弧度；行星 = 方位角，带 = 0）
     * @param cruise 船位
     * @param projection 本次共用的天球投影基
     * @return 采样点（首尾同向、已近弧细分）+ 每点超阈值的最大相邻夹角（度，正常段记 0）
     */
    private fun projectRing(
        semiMajorAxisAu: Double,
        azimuthRad: Double,
        cruise: SystemCruiseState,
        projection: SystemSkyFromCruise.StageProjection,
    ): Pair<List<RingSample>, FloatArray> {
        // 正对轨道时投影小圆的球面周长为 360°·a/√(d²+a²)。用 a/d 略高估，
        // 斜看也给长轴留足采样，省掉每圈 33 次试投影和小角度 acos 的精度损失。
        val distance = cruise.distanceToStarAu()
        val share = if (distance > 0.0) (semiMajorAxisAu / distance).coerceIn(0.0, 1.0) else 1.0
        // 侧看时椭圆若已薄到分不出短轴，周长渐近于两倍直径。船在圈内时仍用满采样。
        val minor = if (share < 1.0) Math.toDegrees(share * kotlin.math.abs(cruise.yAu) / distance) else 1.0
        val flat = (1.0 - minor / TARGET_SAG_DEGREES).coerceIn(0.0, 1.0)
        val samples = ringSampleCountFor((360.0 * share * (1.0 - flat * (1.0 - 2.0 / Math.PI))).toFloat())
        val points = ArrayList<RingSample>(samples + 1 + NEAR_ARC_MAX_EXTRA_SAMPLES)
        for (i in 0..samples) {
            points += sampleOf(
                theta = azimuthRad + (i.toDouble() / samples) * FULL_TURN_RADIANS,
                semiMajorAxisAu = semiMajorAxisAu,
                cruise = cruise,
                projection = projection,
            )
        }
        subdivideNearArc(points, semiMajorAxisAu, cruise, projection)

        val steps = FloatArray(points.size)
        for (i in 1 until points.size) {
            val a = points[i - 1].direction
            val b = points[i].direction
            // 正常段的衰减恒为 1，只在近弧加密仍未达标时算精确角距。
            if (Vec3.dot(a, b) < subdivideDot) {
                val step = angleDegrees(a, b)
                steps[i - 1] = max(steps[i - 1], step)
                steps[i] = step
            }
        }
        return points to steps
    }

    private fun subdivideNearArc(
        points: MutableList<RingSample>,
        semiMajorAxisAu: Double,
        cruise: SystemCruiseState,
        projection: SystemSkyFromCruise.StageProjection,
    ) {
        var extra = 0
        var pass = 0
        var changed = true
        while (changed && pass < SUBDIVIDE_MAX_PASSES && extra < NEAR_ARC_MAX_EXTRA_SAMPLES) {
            changed = false
            var i = 0
            while (i < points.size - 1 && extra < NEAR_ARC_MAX_EXTRA_SAMPLES) {
                if (Vec3.dot(points[i].direction, points[i + 1].direction) < subdivideDot) {
                    val middleTheta = (points[i].theta + points[i + 1].theta) * 0.5
                    points.add(
                        i + 1,
                        sampleOf(middleTheta, semiMajorAxisAu, cruise, projection),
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
     * @param projection 本次共用的天球投影基
     * @return 采样点（方向 + 到船的距离）
     */
    private fun sampleOf(
        theta: Double,
        semiMajorAxisAu: Double,
        cruise: SystemCruiseState,
        projection: SystemSkyFromCruise.StageProjection,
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
            direction = projection.directionOf(localDirection),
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
