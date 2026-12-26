package com.spacetraveler.navigation

import com.spacetraveler.math.AngularSize
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.SkyToBodyFrame
import com.spacetraveler.math.Vec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.SurfaceProximity
import com.spacetraveler.universe.adapter.BodyDiscSkin
import com.spacetraveler.universe.BodyDiscSkinRules
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.VirtualDesignation
import com.spacetraveler.universe.centerDesignationOf
import com.spacetraveler.universe.centerKindToSkyBodyKind
import com.spacetraveler.math.fnv1a64
import com.spacetraveler.universe.kelvinToRgb
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 由 [SystemCruiseState] 把行星系摊成窗外 [SkyBody]（方向与半角随船位变）。
 *
 * ## 与 [SystemSkyLayout] 的分工
 *
 * `SystemSkyLayout` 用于跃迁预加载 / 到站第一眼的显示约定排布。
 * 超巡开始后改走本对象：行星在黄道面按半长轴摆（方位角确定性哈希），
 * 半角用物理 `atan(R/d)`，远距自然成点。
 */
object SystemSkyFromCruise {

    /**
     * 行星 / 卫星中心的几何缓存。
     *
     * 这些位置只依赖不可变的 [PlanetarySystem]（本项目没有时间演化：轨道相位由哈希定），
     * 而调用点每帧有十来个、并且同一帧里常常对同一个 system 重复计算。
     * 缓存按**实例引用**失效（抵达新星系时组合根换的是整个实例）。
     *
     * 线程约束：只在主线程使用，不加锁（见 [SystemGeometryCache] 的说明）。
     */
    private val geometry = SystemGeometryCache()

    /**
     * 1 AU 含多少地球半径（平均半径 6 371 km）。
     *
     * ## 为什么不再写 23 455
     *
     * 23 455 是**赤道半径**（6 378 km）的换算值；而 `surface` 包的 `BodyScale`
     * 用平均半径 6 371 km。两者差 0.11% —— 地球上是 7 km，正好落在
     * `PlanetLanding` 注释警告过的"差 0.2% 就自查不出来"那一档：
     * 窗外角径与近域最低带半径会各按一个口径算，贴地时表现为"球比地表大一圈"。
     *
     * 现在从**唯一真值**派生（IAU 2012 的 AU 与 `BodyScale.EARTH_RADIUS_M`），
     * 两边不再可能各算一次。
     */
    val EARTH_RADII_PER_AU: Double =
        SurfaceProximity.METERS_PER_AU / BodyScale.EARTH_RADIUS_M

    /** 主星顶点亮度倍率（与 SystemSkyLayout 一致）。 */
    private const val STAR_BRIGHTNESS = 1.0f

    /** 行星基础亮度。 */
    private const val PLANET_BRIGHTNESS_BASE = 0.30f

    /** 行星反照率对亮度的贡献。 */
    private const val PLANET_BRIGHTNESS_PER_ALBEDO = 0.55f

    /**
     * 由船位生成窗外天体列表。
     *
     * @param system 行星系
     * @param cruise 船位（相对主星，AU）
     * @param starStageDirection 主星在天球上的方向（到站船头）
     */
    fun bodiesOf(
        system: PlanetarySystem,
        cruise: SystemCruiseState,
        starStageDirection: Vec3,
    ): List<SkyBody> {
        val starForward =
            starStageDirection.normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        val basis = localBasisOf(starForward)
        val shipLocal = cruise.positionAuDouble()

        val star =
            bodyAt(
                localPositionAu = DoubleVec3.ZERO,
                shipLocalAu = shipLocal,
                radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU,
                kind = centerKindToSkyBodyKind(system.centerKind),
                label = VirtualDesignation.centerNameOf(system, starForward),
                starForward = starForward,
                basis = basis,
                temperatureK = system.centerTemperatureK.toFloat(),
                planet = null,
                bodyId = centerDesignationOf(system.id),
            )

        val planets =
            system.planets.mapIndexed { index, planet ->
                val azimuthRad = planetAzimuthRadians(system.id, index, system.planets.size)
                val a = planet.semiMajorAxisAu
                // 用**双精度**摆点：行星中心是"真值"，Float 化只留给方向（见 bodyAt 的说明）。
                // 30 AU 处 Float 的 ULP ≈ 540 km，直接相减会让远日行星的角径抖动。
                val local =
                    DoubleVec3(
                        a * cos(azimuthRad),
                        0.0,
                        a * sin(azimuthRad),
                    )
                // 行星 → 主星：主星在系内局部原点，所以就是 `−行星中心` 的方向。
                // 用它画昼夜相位（`PlanetPhase`）——"恒星是这个系统的光源"必须能看出来。
                //
                // ⚠️ 这里的模长等于**轨道半径 AU**（调用方不要以为它是单位向量）：
                // 方向归一化由 `localToStage` 统一负责。历史缺陷（BUG-0066）就是
                // 直接把未归一化的向量传下去，导致 `sunDirectionStage` 的模长随 AU 变，
                // 三个点积被同一个半径缩放 ⇒ 远日行星全亮、近日行星全黑。
                val toStarLocal = Vec3((-local.x).toFloat(), (-local.y).toFloat(), (-local.z).toFloat())
                bodyAt(
                    localPositionAu = local,
                    shipLocalAu = shipLocal,
                    radiusAu = planet.radiusEarth / EARTH_RADII_PER_AU,
                    kind = SkyBodyKind.PLANET,
                    // 名字的坐标段用**系统方向**（starForward），不是行星此刻在天球上的位置：
                    // 行星会在系内移动，用它算坐标会让同一颗行星飞一圈就换名字。
                    label = VirtualDesignation.planetNameOf(system, planet, index, starForward),
                    starForward = starForward,
                    basis = basis,
                    temperatureK = null,
                    planet = planet,
                    sunDirectionStage = localToStage(toStarLocal, starForward, basis),
                    bodyId = planet.name,
                )
            }
        // 卫星：摆在母行星旁（`moonsWithCentersLocalAu` 与母行星中心的算法同源）。
        // SkyBodyKind 仍用 PLANET —— 渲染路径（impostor 小圆盘）与行星完全相同，
        // 玩家看到的类型文案来自 `WarpTargetKind.MOON`（HUD / 导航页），不来自 SkyBody。
        val moons =
            moonsWithCentersLocalAu(system).map { (moon, center) ->
                val local = center
                // 卫星 → 母行星 → 主星：光源仍是中心天体，方向用卫星中心指向原点
                // （模长 = 卫星到恒星的距离 AU，同样由 `localToStage` 归一化）
                val toStarLocal =
                    Vec3((-local.x).toFloat(), (-local.y).toFloat(), (-local.z).toFloat())
                val (parentIndex, moonIndex) = moonDesignationIndices(system, moon)
                bodyAt(
                    localPositionAu = local,
                    shipLocalAu = shipLocal,
                    radiusAu = moon.radiusEarth / EARTH_RADII_PER_AU,
                    kind = SkyBodyKind.PLANET,
                    // 坐标段同样用系统方向（理由同行星）。
                    label = VirtualDesignation.moonNameOf(system, moon, parentIndex, moonIndex, starForward),
                    starForward = starForward,
                    basis = basis,
                    temperatureK = null,
                    planet = null,
                    moon = moon,
                    sunDirectionStage = localToStage(toStarLocal, starForward, basis),
                    bodyId = moon.name,
                )
            }
        // 伴生致密天体（中子星 / 白矮星）：摆在黄道面半长轴处，与行星同一套确定性方位角。
        // 它们**自身发光**，所以 `sunDirectionStage = null`（不画昼夜相位）、颜色走温度拟合；
        // 角半径用物理半径（km 级），远距自然成点。`SkyBodyKind` 走 `centerKindToSkyBodyKind`
        // （NEUTRON_STAR / WHITE_DWARF），但**不是** lead（index 0），所以永不进真球 / 逼近分支，
        // 一律按 impostor 光点画 —— 这正是"伴生星"该有的样子。
        val companions =
            system.companions.mapIndexed { index, companion ->
                // 与行星同一套"均匀扇格 + 抖动"的方位角：两颗伴星的方位差 ≥ 一半扇格，
                // 不会出现"中子星与白矮星同一条视线"（BUG-0129 的成因是名称哈希取值）。
                val azimuthRad =
                    bodyAzimuthRadians(system.id, index, system.companions.size)
                val a = companion.semiMajorAxisAu
                val local =
                    DoubleVec3(
                        a * cos(azimuthRad),
                        0.0,
                        a * sin(azimuthRad),
                    )
                bodyAt(
                    localPositionAu = local,
                    shipLocalAu = shipLocal,
                    radiusAu = companion.radiusSolar * PlanetModel.SUN_RADIUS_IN_AU,
                    kind = centerKindToSkyBodyKind(companion.kind),
                    label = VirtualDesignation.companionNameOf(system, companion, index, starForward),
                    starForward = starForward,
                    basis = basis,
                    temperatureK = companion.temperatureK.toFloat(),
                    planet = null,
                    moon = null,
                    sunDirectionStage = null,
                    bodyId = companion.name,
                )
            }
        return listOf(star) + planets + moons + companions
    }

    /**
     * 卫星在虚拟名字里的两个序号：母行星序号（决定 `-b` 那一段）与同母行星下的卫星序号（罗马数字）。
     *
     * ## 为什么不用"已画出的卫星"计数
     *
     * [moonsWithCentersLocalAu] 会跳过母行星找不到的卫星。若拿循环下标当序号，
     * 一旦有一颗被跳过，它后面所有卫星的罗马数字都往前挤一位（月球变成 "II"）。
     * 这里改为从 [PlanetarySystem.moons] 的原顺序里数，与"天空里画了几颗"无关。
     *
     * @param system 行星系
     * @param moon 要取序号的卫星（必须是 `system.moons` 里的同一个实例）
     * @return `母行星序号 to 卫星序号`；母行星缺失时返回 `(-1, 0)`
     */
    private fun moonDesignationIndices(system: PlanetarySystem, moon: Moon): Pair<Int, Int> {
        val parentIndex = system.planets.indexOfFirst { it.name == moon.parentName }
        var moonIndex = 0
        for (candidate in system.moons) {
            if (candidate === moon) break
            if (candidate.parentName == moon.parentName) moonIndex++
        }
        return parentIndex to moonIndex
    }

    private fun bodyAt(
        localPositionAu: DoubleVec3,
        shipLocalAu: DoubleVec3,
        radiusAu: Double,
        kind: SkyBodyKind,
        label: String,
        starForward: Vec3,
        basis: Triple<Vec3, Vec3, Vec3>,
        temperatureK: Float?,
        planet: Planet?,
        moon: Moon? = null,
        sunDirectionStage: Vec3? = null,
        bodyId: String? = null,
    ): SkyBody {
        // 相减与模长都走**双精度**：30 AU 处 Float 的 ULP ≈ 540 km，
        // 直接相减会让远日天体的角径出现几百公里级的抖动（缺口 #33）。
        val dx = localPositionAu.x - shipLocalAu.x
        val dy = localPositionAu.y - shipLocalAu.y
        val dz = localPositionAu.z - shipLocalAu.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-9)
        val localDir = Vec3((dx / dist).toFloat(), (dy / dist).toFloat(), (dz / dist).toFloat())
        val stageDir = localToStage(localDir, starForward, basis)
        // 真实角径是 asin(R/d)，不是 atan(R/d)：后者天花板 45°，会让"贴近天体"永远
        // 长不满视野（见 CelestialDepthCompression 的对照表）。
        // 算法只留一份在 `AngularSize`：远处（30 AU）的 Float 相减误差已达 540 km，
        // 这条路径必须全程双精度，只在最后投影成 Float（缺口 #33）。
        val physicalHalfAngle = AngularSize.degreesOf(dist, radiusAu).toFloat()
        val halfAngle =
            physicalHalfAngle
                .coerceIn(0.001f, SystemSkyLayout.MAX_HALF_ANGLE_DEG)
        val (red, green, blue) =
            when {
                temperatureK != null -> {
                    val rgb = kelvinToRgb(temperatureK)
                    Triple(rgb.first * STAR_BRIGHTNESS, rgb.second * STAR_BRIGHTNESS, rgb.third * STAR_BRIGHTNESS)
                }
                planet != null -> {
                    val tint = SystemSkyLayout.tintOf(planet)
                    val brightness =
                        (PLANET_BRIGHTNESS_BASE + PLANET_BRIGHTNESS_PER_ALBEDO * planet.albedo.toFloat())
                            .coerceIn(0f, 1f)
                    Triple(tint.red * brightness, tint.green * brightness, tint.blue * brightness)
                }
                // 卫星按"岩石行星 + 无大气"上色：月球是灰的，不该借用母行星的蓝色 tint
                moon != null -> {
                    val tint = SystemSkyLayout.tintOf(PlanetKind.TERRESTRIAL, moon.equilibriumTemperatureK)
                    val brightness =
                        (PLANET_BRIGHTNESS_BASE + PLANET_BRIGHTNESS_PER_ALBEDO * moon.albedo.toFloat())
                            .coerceIn(0f, 1f)
                    Triple(tint.red * brightness, tint.green * brightness, tint.blue * brightness)
                }
                else -> Triple(1f, 1f, 1f)
            }
        return SkyBody(
            direction = stageDir,
            halfAngleDegrees = halfAngle,
            physicalHalfAngleDegrees = physicalHalfAngle,
            red = red,
            green = green,
            blue = blue,
            kind = kind,
            label = label,
            sunDirectionStage = sunDirectionStage,
            bodyId = bodyId,
            // 圆面槽位：真实地球走 EARTH；行星按类型 / 气候选条带或荒漠；卫星按无大气岩质。
            // 判定入口只有一个（`BodyDiscSkinRules`），与到站布局路径同源。
            discSkin =
                when {
                    planet != null -> BodyDiscSkinRules.of(planet)
                    moon != null -> BodyDiscSkinRules.ofMoon()
                    else -> BodyDiscSkin.GENERIC
                },
        )
    }

    /**
     * 系内局部**方向** → 天球方向。
     *
     * ## 入参必须按"方向"对待（这里统一归一化）
     *
     * 基 `(right, up, starForward)` 是正交单位基，所以 `Σ 分量 × 基` 是**等距**变换：
     * 输入模长多少，输出模长就是多少。而 `bodiesOf` 传进来的 `−行星中心` 模长等于
     * **轨道半径（AU）** —— 不归一化就把它原样带进 `SkyBody.sunDirectionStage`，
     * `BodyImpostorMesh` 的三个点积被同一个 AU 数缩放，`PlanetPhase.brightnessAt`
     * 再 `coerceIn(0,1)`：5.2 AU 的木星全亮、0.39 AU 的水星全黑（BUG-0066）。
     *
     * 归一化放在这里而不是各个调用点：`stageDirectionOf` / `bodyAt` / 相位方向
     * 三条路径共用同一个入口，"只修了其中一处"这类回归在结构上就不可能发生。
     *
     * @param localDir 系内局部方向（**不要求归一化**）
     * @param starForward 主星在天球上的方向（到站船头）
     * @param basis [localBasisOf] 给出的正交单位基
     * @return 天球方向（单位向量；入参退化时返回 `starForward`）
     */
    private fun localToStage(
        localDir: Vec3,
        starForward: Vec3,
        basis: Triple<Vec3, Vec3, Vec3>,
    ): Vec3 {
        val (right, up, _) = basis
        val dir =
            localDir.normalized().let {
                // 零向量没有方向可言：用船头兜底，至少不会把零向量交给 SDK 的 normalize
                if (it.lengthSquared() < 0.5f) starForward else it
            }
        return (right * dir.x) + (up * dir.y) + (starForward * dir.z)
    }

    /**
     * 把**系内局部方向**换成天球方向（公开包装，供导航辅助线用）。
     *
     * 与 [bodiesOf] 用的是同一个基：`starForward` 为 +Z、`right / up` 由它叉乘
     * `Vec3.UP` 得到。这样"背离某颗行星"的方向与那颗行星在窗外的方向严格反向，
     * 圈不会与天体错位。
     *
     * @param localDirection 系内局部方向（不需要归一化）
     * @param starStageDirection 主星在天球上的方向（到站船头）
     */
    fun stageDirectionOf(localDirection: Vec3, starStageDirection: Vec3): Vec3 =
        StageProjection(starStageDirection).directionOf(localDirection)

    /** 同一次轨道投影中的所有采样共享正交基。保留单点路径的归一化顺序与退化方向。 */
    internal class StageProjection(starStageDirection: Vec3) {
        private val forward = starStageDirection.normalized().let {
            if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
        }
        private val basis = localBasisOf(forward)

        fun directionOf(localDirection: Vec3): Vec3 {
            val direction = localDirection.normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
            return localToStage(direction, forward, basis).normalized()
        }
    }

    /**
     * [stageDirectionOf] 的逆：**天球方向 → 系内局部方向**。
     *
     * ## 为什么必须有它
     *
     * 凡是要拿"船头"和"系内局部量"做点积的地方（逃逸锥：船头 · 背离天体），
     * 两边必须在**同一个坐标系**。船头来自姿态，是**天球方向**；
     * 而"背离天体"来自系内局部坐标（`船位 − 天体中心`）。直接点积是跨坐标系比较，
     * 只有在 `starStageDirection` 恰好等于 `Vec3.FORWARD`（天球 −Z）时两边的分量才碰巧对齐 ——
     * 一旦主星方向换个值，符号就会翻（实测：面向行星却判成"背对"，见 BUG-0018）。
     *
     * 与 [stageDirectionOf] 共用同一个基（`localBasisOf`），所以两条公式永远互为逆，
     * 不会出现"画圈用一套、判锥用另一套"。
     *
     * @param skyDirection 天球方向（不需要归一化）
     * @param starStageDirection 主星在天球上的方向（与 [stageDirectionOf] 传入同一个）
     * @return 系内局部方向（单位向量）
     */
    fun localDirectionOf(skyDirection: Vec3, starStageDirection: Vec3): Vec3 {
        val starForward =
            starStageDirection.normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        val dir =
            skyDirection.normalized().let {
                if (it.lengthSquared() < 0.5f) starForward else it
            }
        return SkyToBodyFrame(starForward.toDoubleVec3()).toBody(dir.toDoubleVec3()).toVec3().normalized()
    }

    /**
     * 系内局部 → 天球的旋转。与 [localDirectionOf] 互逆；零向量仍由 [SkyToBodyFrame] 退回 −Z。
     * 三根轴都取同一份基，不能只对齐 +Z，否则斜向或近极区到站会丢滚转。
     */
    internal fun localToSkyRotation(starStageDirection: Vec3): FlightQuat {
        val (right, up, forward) = localBasisOf(starStageDirection.normalized())
        return FlightQuat.quatFromBasis(right, up, forward)
    }

    /**
     * 系内局部基 → 天球的三个轴。
     *
     * 实现**委托给 [SkyToBodyFrame]**：那三轴的构造只有一份，
     * 圆面 / 球面代理（`universe`）与这里的导航换算才不会各搭一套基（BUG-0149 根因 C）。
     * 精度差（单精度 `Vec3` ↔ 双精度 `DoubleVec3`）在"方向"这一层可以忽略：
     * 1 ulp ≈ 1e-7 弧度，相当于地球上 0.6 m。
     *
     * @param starForward 主星在天球上的方向（到站船头）
     */
    private fun localBasisOf(starForward: Vec3): Triple<Vec3, Vec3, Vec3> {
        val frame = SkyToBodyFrame(starForward.toDoubleVec3())
        return Triple(frame.right.toVec3(), frame.up.toVec3(), frame.forward.toVec3())
    }

    /** 单精度方向 → 双精度（只在本文件的基换算里用；不做单位化）。 */
    private fun Vec3.toDoubleVec3(): DoubleVec3 =
        DoubleVec3(x.toDouble(), y.toDouble(), z.toDouble())

    /** 双精度方向 → 单精度（只在本文件的基换算里用；量级是 1，不存在精度问题）。 */
    private fun DoubleVec3.toVec3(): Vec3 = Vec3(x.toFloat(), y.toFloat(), z.toFloat())

    /**
     * 行星在系内局部坐标的中心位置（AU；黄道面 y=0）。
     *
     * 与 [bodiesOf] 同一套方位角哈希，供近域逼停 / 刷回使用。
     *
     * @param system 行星系
     * @return 与 [PlanetarySystem.planets] 等长的局部位置列表
     */
    fun planetCentersLocalAu(system: PlanetarySystem): List<Vec3> =
        geometry.planetCentersFloat(system, ::computePlanetCentersLocalAuDouble)

    /**
     * 行星在系内局部坐标的中心位置（AU，**双精度**）。
     *
     * ## 为什么必须单独给一个 Double 版本
     *
     * [Vec3] 的分量是 `Float`：在 1 AU（≈1.5×10¹¹ m）附近，它的 ULP 约 **9 km**。
     * 近域接触判定要在"离地 5 m"的尺度上比较（`SurfaceContact`），
     * 用 Float 中心点等于在 9 km 的噪声里找 5 m 的信号 —— 会得到随机撞停高度。
     *
     * 渲染侧（球面代理摆位）用 Float 足够，因为那里的误差是 9 km / 1 AU ≈ 1.3×10⁻⁵ 弧度，
     * 远小于一个像素。所以**两套都要有**，不要为了省一份而把近域判据拖回 Float。
     *
     * @param system 行星系
     * @return 与 [PlanetarySystem.planets] 等长的双精度局部位置列表
     */
    fun planetCentersLocalAuDouble(system: PlanetarySystem): List<DoubleVec3> =
        geometry.planetCenters(system, ::computePlanetCentersLocalAuDouble)

    /**
     * 行星中心的**原始算法**（不查缓存）。
     *
     * 单独拆出来是为了让 [SystemGeometryCache] 的回调与「卫星位置」的回调都能直接用它：
     * 若卫星那条路径走缓存版，会在「缓存正在为同一个 system 计算卫星」时读到
     * 还没填好的行星列表（重入），得到空列表。
     */
    private fun computePlanetCentersLocalAuDouble(system: PlanetarySystem): List<DoubleVec3> =
        system.planets.mapIndexed { index, planet ->
            val azimuthRad = planetAzimuthRadians(system.id, index, system.planets.size)
            val a = planet.semiMajorAxisAu
            DoubleVec3(
                a * cos(azimuthRad),
                0.0,
                a * sin(azimuthRad),
            )
        }

    /**
     * 卫星在系内局部坐标的中心位置（AU，**双精度**）。
     *
     * ## 位置 = 母行星中心 + 绕母行星的偏移
     *
     * 偏移**不按真实轨道相位**算（本项目没有时间演化），而是由
     * `fnv1a64("<系统 id>/moon/<卫星名>")` 定一个固定方位角、并且**落在黄道面内**：
     * 同一个系统每次看到的卫星位置完全一样，且不会出现在母行星的"下方"这种无法解释的位置。
     *
     * 真实月球轨道对黄道面倾斜 5.145°，这里忽略 —— 0.0026 AU 的轨道在系内视角下
     * 与母行星的张角只差千分之几度，倾斜看不出来（ADR-0018 的"外观用种子、测位用数据"口径）。
     *
     * **会跳过**母行星找不到的卫星，所以这条返回值与 [PlanetarySystem.moons] 只是
     * "前缀对齐"而不是等长：需要把卫星与位置配对的调用方请用 [moonsWithCentersLocalAu]。
     *
     * @param system 行星系
     * @return 可安置卫星的双精度局部位置列表（顺序与 [PlanetarySystem.moons] 一致，跳过项除外）
     */
    fun moonCentersLocalAuDouble(system: PlanetarySystem): List<DoubleVec3> =
        moonsWithCentersLocalAu(system).map { (_, center) -> center }

    /**
     * 卫星 + 它们在系内局部坐标的中心（AU，双精度），**只含母行星存在的那些**。
     *
     * ## 为什么返回 Pair 而不是两条平行列表
     *
     * `moons` 与"中心列表"一旦用 `zip` 拼，只要有一颗卫星被跳过（母行星名打错、
     * 或将来做多级卫星），后面**所有**卫星就会错位一格：窗外画的是月球，
     * 近域判撞却在拿火星的位置算。返回 Pair 从类型上消掉这种错配。
     *
     * @param system 行星系
     * @return `(卫星, 中心 AU)`，顺序与 [PlanetarySystem.moons] 一致（跳过的除外）
     */
    fun moonsWithCentersLocalAu(system: PlanetarySystem): List<Pair<Moon, DoubleVec3>> {
        if (system.moons.isEmpty()) return emptyList()
        return geometry.moonsWithCenters(
            system,
            ::computePlanetCentersLocalAuDouble,
            ::computeMoonsWithCentersLocalAu,
        )
    }

    /**
     * 卫星位置的**原始算法**（不查缓存）。
     *
     * 行星中心走 [computePlanetCentersLocalAuDouble] 而不是公开的缓存版：
     * 后者在「缓存正在为同一个 system 算卫星」这一刻会返回空列表（重入）。
     */
    private fun computeMoonsWithCentersLocalAu(
        system: PlanetarySystem,
    ): List<Pair<Moon, DoubleVec3>> {
        val planetCenters = computePlanetCentersLocalAuDouble(system)
        // 母行星名 → 下标：一次建成 Map，避免每颗卫星都做一次字符串线性查找。
        // 卫星数与行星数都很小，但这段代码每帧被调用十来次（见 `SystemGeometryCache` 注释），
        // O(行星 × 卫星) 的字符串比较在 40 fps 场景里是实打实的主线程成本。
        val indexByPlanetName = HashMap<String, Int>(system.planets.size * 2)
        system.planets.forEachIndexed { index, planet -> indexByPlanetName.putIfAbsent(planet.name, index) }
        return system.moons.mapNotNull { moon ->
            val parentIndex = indexByPlanetName[moon.parentName] ?: return@mapNotNull null
            val parent = planetCenters[parentIndex]
            val azimuthRad = moonAzimuthRadians(system.id, moon.name)
            val r = moon.orbitRadiusAu
            moon to
                DoubleVec3(
                    parent.x + r * cos(azimuthRad),
                    parent.y,
                    parent.z + r * sin(azimuthRad),
                )
        }
    }

    /**
     * 卫星绕母行星的**方位角**（弧度，从局部 +X 量向 +Z）。
     *
     * 用 `fnv1a64` 而不是 `hashCode`：与 ADR-0018 §2.1 的种子规则同一族算法，
     * 预研工程能用 Python 复算出同一张排布。
     *
     * @param systemId 行星系 id（抖动种子）
     * @param moonName 卫星名（同一系统里唯一）
     * @return `[0, 2π)` 的方位角
     */
    fun moonAzimuthRadians(systemId: String, moonName: String): Double {
        val unit = (fnv1a64("$systemId/moon/$moonName") ushr 11).toDouble() / (1L shl 53).toDouble()
        return unit * 2.0 * PI
    }

    /**
     * 伴生致密天体在系内黄道面上的**方位角**（弧度，从局部 +X 量向 +Z）。
     *
     * ## 走"均匀扇格 + 抖动"，不再用名称哈希（BUG-0129）
     *
     * 旧实现取 `fnv1a64("<系统 id>/companion/<名>")` 的高 53 位。FNV-1a 的**高位雪崩很弱**：
     * 两个只差最后一个字符的名字（`BH-Test B` / `BH-Test C`）算出来的高位几乎相同 ——
     * 实测方位角 24.2642° vs 24.2642°，中子星（0.5 AU）与白矮星（2.0 AU）落在同一条视线上，
     * 从船上只看得到一颗光点，另一颗被挡住。
     *
     * 现在与行星共用 [bodyAzimuthRadians]：扇格 = 2π/数量，抖动 ≤ 扇格的 35%，
     * 任意两颗伴星的方位差 ≥ **30% 的扇格**（两颗时 ≥ 108°），从构造上排除重合。
     *
     * @param systemId 行星系 id（抖动种子）
     * @param index 伴生天体在 `system.companions` 里的下标（0 起）
     * @param count 伴生天体总数；≤ 0 时返回 0
     * @return 方位角（弧度）
     */
    fun companionAzimuthRadians(systemId: String, index: Int, count: Int): Double =
        bodyAzimuthRadians(systemId, index, count)

    /**
     * 伴生致密天体在系内局部坐标的中心位置（AU，**双精度**；黄道面 y=0）。
     *
     * 与 [companionAzimuthRadians] 同一套方位角，供将来近域逼停 / 轨道线复用；
     * 渲染侧（[bodiesOf]）用的是它的 Float 投影（伴生天体只作光点，误差无碍）。
     *
     * @param system 行星系
     * @return 与 [PlanetarySystem.companions] 等长的双精度局部位置列表
     */
    fun companionCentersLocalAuDouble(system: PlanetarySystem): List<DoubleVec3> =
        system.companions.mapIndexed { index, companion ->
            val azimuthRad = companionAzimuthRadians(system.id, index, system.companions.size)
            val a = companion.semiMajorAxisAu
            DoubleVec3(a * cos(azimuthRad), 0.0, a * sin(azimuthRad))
        }

    /**
     * 行星在系内黄道面上的**方位角**（弧度，从局部 +X 量向 +Z）。
     *
     * 均匀分布 + 由 `systemId` 哈希出来的确定性抖动：同一个系统每次都摆成同一张天图，
     * 不同系统的排布不一样。抖动幅度只有扇格的 35%，所以不会出现两颗行星几乎重合。
     *
     * **公开**的理由：轨道线（`SystemOrbitRings`）必须与窗外行星用同一个相位，
     * 否则线会从行星旁边空过去。这是本项目里"同一份数据两处消费"的最小暴露面 ——
     * 复制一份公式就等于制造一处必然漂移的重复。
     *
     * @param systemId 行星系 id（抖动种子）
     * @param index 行星序号（0 = 最内侧）
     * @param count 行星总数；≤ 0 时返回 0
     * @return 方位角（弧度，0–2π 附近，允许超出后由 sin/cos 吸收）
     */
    fun planetAzimuthRadians(systemId: String, index: Int, count: Int): Double =
        bodyAzimuthRadians(systemId, index, count)

    /**
     * 同一系统里第 [index] 个天体（行星 / 伴星）的**方位角**（弧度）。
     *
     * ## 为什么是"均匀扇格 + 抖动"而不是名称哈希
     *
     * 名称哈希（`fnv1a64(...) ushr 11`）对**只差最后一个字符**的名字雪崩很弱：
     * FNV-1a 的最后一次乘法只会把低位差推上去几格，取值的高 53 位几乎不变
     * （BUG-0129：`BH-Test B` 与 `BH-Test C` 都落在 24.2642°，两颗伴星重叠成一颗光点）。
     *
     * 扇格法从构造上保证分离：任意两颗相邻天体的方位差 ≥ 扇格的 30%
     * （抖动各 ≤ 35%，合计 ≤ 70%），两颗天体时 ≥ 108°。
     *
     * **适用范围**：一个方位角流只服务一个集合。行星与伴星各用各的 `count`，
     * 若将来某个系统同时有行星与伴星，两套扇格之间仍可能重合 —— 那时要给
     * 两套集合分配互不重叠的扇格区（或合并成一个列表再算），不要直接叠加。
     *
     * ## 相位恒定（2026-11-22 A8-② 拍板）
     *
     * 这里算出来的是**布局常量**，不是时间函数：同一 `(systemId, index, count)` 永远同一角度，
     * 游戏时间推进不会让行星沿轨道走。原因与"什么时候必须改成真星历"写在
     * `docs/design/planetary-orbit-model.md` §5；当年从子项目迁入的开普勒求解
     * （`celestial/orbit/OrbitalElements.kt`、`SolarSystemCatalog.kt`）因只被测试引用，
     * 已按该决策移除。**不要**为了"看起来在动"在这里加时间项。
     *
     * @param systemId 行星系 id（抖动种子；同一系统每次摆成同一张天图）
     * @param index 天体序号（0 = 最内侧）
     * @param count 天体总数；≤ 0 时返回 0
     * @return 方位角（弧度，0–2π 附近，允许超出后由 sin/cos 吸收）
     */
    fun bodyAzimuthRadians(systemId: String, index: Int, count: Int): Double {
        if (count <= 0) return 0.0
        val base = (index.toDouble() / count) * (Math.PI * 2.0)
        val jitter = (systemId.hashCode().toLong() xor (index.toLong() * 0x9E3779B9L))
        val frac = ((jitter ushr 1) % 1000L) / 1000.0
        return base + (frac - 0.5) * (Math.PI * 2.0 / count.coerceAtLeast(1)) * 0.35
    }
}
