package com.spacetraveler.surface

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * **地表天空朝向**（切片 H 的纯逻辑一半，`t3-terrain-implementation-plan.md` §6.7 / R-T3-4）。
 *
 * ## 它解决什么
 *
 * `PortholeSpace.followEye` 只平移不旋转天球根，KDoc 写的是"天空层方向不随玩家走动变化
 * —— 无限远应有行为"。这话在**惯性系**成立，在**当地地平线系**不成立：站在地表走 111.2 km
 * （地球 1°），星空必须相对地平线转 1°，否则"走了一段路，星星一动不动"。
 *
 * ## 两个正交的量（不许混）
 *
 * | 量 | 定义 | 谁决定 |
 * | --- | --- | --- |
 * | **表面角位移 `σ`** | 两个时刻当地 `up` 的夹角（弧度） | 双精度天体坐标，与渲染尺度无关 |
 * | **天空转角** | 当地基里星空整体转过的角 | **等于 `σ`**，与天体半径无关 |
 *
 * ## 朝向是三层复合（顺序不能换）
 *
 * ```
 * R_ground = StageFromENU ∘ ENUFromBody ∘ BodyFromSky
 * ```
 *
 * - `StageFromENU`：与 `terrainRoot` 的旋转**同一个**（切片 D 的 `skyRotation`），
 *   各算一份会让天空与地形各转一半；
 * - `ENUFromBody`：当地东/北/天顶（[SurfaceFrame] 的 `east/north/up`，本身就是天体坐标）；
 * - `BodyFromSky`：天体基准姿态（叙事用，由种子确定性派生，**不是**真实自转轴）。
 *
 * ## 为什么角度用 `DoubleVec3` 算、旋转用 float 算
 *
 * `σ` 是"6.4e6 m 量级坐标上的两个单位向量夹角"，float 在该量级的分辨率约 0.76 m：
 * 走 100 m 的地球表面 σ = 1.6e-5 rad，直接拿 float 算会被抹成 0。
 * 所以夹角先在双精度里算，只把**结果**交给单精度四元数。
 */
object GroundSkyOrientation {

    /**
     * 半球裁切的最小仰角（度，负数 = 地平线**以下** `1.5°`）。
     *
     * 取值依据（§6.7）：贴地时地形最外缘落在地平线以下 `0.5°–1.2°` 量级，裁到 `0°`
     * 会在"地形的边"与"星的边"之间留缝；`−1.5°` 让星空的边藏在地形后面。
     * 再往下压会把近地平线的银河带切掉。
     */
    const val HEMISPHERE_MIN_ELEVATION_DEG: Double = -1.5

    /** 仰角下限（弧度）。几何裁切统一用这个值，**不要**在各处自己换单位。 */
    val hemisphereMinElevationRad: Double = Math.toRadians(HEMISPHERE_MIN_ELEVATION_DEG)

    /** 半球网格经线（仰角）段数；`64` 段 ⇒ 约 `1.4°/段`，地平线在 64° 视场里是曲线不是折线。 */
    const val HEMISPHERE_MERIDIAN_SEGMENTS: Int = 64

    /** 半球网格纬线（整圈）段数；`96` 段 ⇒ 约 `3.75°/段`，足够让地平线弯曲自然。 */
    const val HEMISPHERE_PARALLEL_SEGMENTS: Int = 96

    /** 天体基准姿态的最大倾角（度）：见 [bodyBaseAttitude] 的取值理由。 */
    private const val MAX_BODY_TILT_DEG: Double = 35.0

    /**
     * 表面角位移 `σ`（弧度）：两个时刻的当地天顶夹角。
     *
     * 数值上等于弧长 / 半径，但**不要**用 `s / R` 去算：两个单位向量直接求夹角更稳
     * （`s` 在双精度里还要先累加，误差会滚进角度）。
     *
     * @param previousUp 上一帧的当地天顶（天体坐标；未归一化也可以）
     * @param currentUp 本帧的当地天顶（天体坐标；未归一化也可以）
     * @return `σ` ∈ [0, π]（弧度）；任一输入退化时返回 0
     */
    fun surfaceAngularDisplacementRad(previousUp: DoubleVec3, currentUp: DoubleVec3): Double {
        if (previousUp.length() < 1e-9 || currentUp.length() < 1e-9) return 0.0
        val dot = DoubleVec3.dot(previousUp.normalized(), currentUp.normalized()).coerceIn(-1.0, 1.0)
        return acos(dot)
    }

    /**
     * 地表天空的朝向：`StageFromENU ∘ ENUFromBody ∘ BodyFromSky`。
     *
     * @param stageFromEnu 当地 ENU → Stage（**与 `terrainRoot` 同一个旋转**）
     * @param enuFromBody 天体 → 当地 ENU（见 [enuFromBody]）
     * @param bodyFromSky 天空 → 天体（天体基准姿态，见 [bodyBaseAttitude]）
     * @return 天空 → Stage 的旋转
     */
    fun rotation(
        stageFromEnu: FlightQuat,
        enuFromBody: FlightQuat,
        bodyFromSky: FlightQuat,
    ): FlightQuat = (stageFromEnu * enuFromBody * bodyFromSky).normalized()

    /**
     * 由当地 ENU 基构造 `天体 → ENU` 的旋转。
     *
     * 三个轴**必须**来自同一个 [SurfaceFrame]：它们已经是正交单位基
     * （`east × north = up`，行列式 +1），这里只负责装进四元数，不重新正交化。
     *
     * @param east 当地东（天体坐标，单位向量）
     * @param north 当地北（天体坐标，单位向量）
     * @param up 当地天顶（天体坐标，单位向量）
     * @return `天体 → ENU` 的旋转（局部 x = 东、y = 北、z = 上）
     */
    fun enuFromBody(east: DoubleVec3, north: DoubleVec3, up: DoubleVec3): FlightQuat =
        FlightQuat
            .quatFromBasis(
                Vec3(east.x.toFloat(), east.y.toFloat(), east.z.toFloat()),
                Vec3(north.x.toFloat(), north.y.toFloat(), north.z.toFloat()),
                Vec3(up.x.toFloat(), up.y.toFloat(), up.z.toFloat()),
            )
            // `quatFromBasis` 把三个轴装成**列向量**（＝"局部轴 → 世界方向"），所以上面的
            // 结果其实是 **ENU → 天体**；本函数的契约是天体 → ENU，必须取共轭才是它。
            //
            // 少了这一层共轭为什么以前没被发现：在极点（`up = +Z`）两者都返回 `(0,0,1)`，
            // 旧的锁看不出差别；越远离极点差得越多，23°N/10°E 实测差 **49.9°**
            // （`上Stage` 与 `地法线Stage`，见 BUG-0145 第 2 次复现）。
            .conjugate()
            .normalized()

    /**
     * 贴地摆位用的**船体姿态** `A`（船体 → 天球）：使 `R = A⁻¹` 把当地天顶送到 Stage +Y。
     *
     * ## 为什么要单独一个函数（BUG-0148 第 2 次复现）
     *
     * 地形块与星空**都**按 `R = Δ·A⁻¹` 摆（`TerrainSurfaceRig.placeTerrainRoot`），
     * 所以"当地天顶在 Stage 里朝哪儿"= `R·upBody = A⁻¹·upBody`。要它等于 `+Y`，
     * 必须 `A·(+Y) = upBody`，即 `aligning(+Y → upBody)`。
     *
     * 写成 `aligning(upBody → +Y)` 是它的**逆**（`A⁻¹·upBody ≠ +Y`）：
     * 2026-11-20 实测 `T3-DIAG 地法线Stage=(0,−0.99,−0.13)`，地形翻到眼睛上方、
     * 星空在下方，窗内只剩一片"云状"天空。两个方向的差别只在谁被转：`+Y` 还是天顶。
     *
     * **判据**（可断言）：`Aligning(+Y → upBody)⁻¹ · upBody ≈ (0, 1, 0)`，见
     * `GroundSkyOrientationTest.摆平姿态必须把当地天顶送到Stage正上方`。
     *
     * @param upBody 当地天顶（天体固定系，单位外法线 = 子点方向）
     * @return 船体姿态 `A`（船体 → 天球）；`upBody` 退化时返回 [FlightQuat.IDENTITY]
     */
    fun leveledShipAttitude(upBody: DoubleVec3): FlightQuat =
        FlightQuat.aligning(
            from = Vec3.UP,
            to = Vec3(upBody.x.toFloat(), upBody.y.toFloat(), upBody.z.toFloat()),
        )

    /**
     * 接管带插值：`slerp(R_flight, R_ground, t)`。
     *
     * ## 为什么单独一个函数、而不直接调 `FlightQuat.slerp`
     *
     * 两条契约要在这里一次性锁住：
     * 1. `t` 必须夹到 [0, 1]（组合根给的 `t` 来自"可见极限"插值，边界上会出现 1.0000001）；
     * 2. `t = 0 / 1` 必须**逐分量等于**两端（差一个 ulp 就会让接管带边缘每帧微抖，
     *    表现为地平线"呼吸"）。
     *
     * @param flightRotation 接管带起点：真空里的天空朝向（跟随飞行姿态）
     * @param groundRotation 接管带终点：[rotation] 算出的地表朝向
     * @param fraction 插值位置（0 = 真空、1 = 地表），会被夹到 [0, 1]
     * @return 插值后的旋转
     */
    fun blend(flightRotation: FlightQuat, groundRotation: FlightQuat, fraction: Double): FlightQuat {
        val t = fraction.toFloat().coerceIn(0f, 1f)
        if (t <= 0f) return flightRotation
        if (t >= 1f) return groundRotation
        return FlightQuat.slerp(flightRotation, groundRotation, t)
    }

    /**
     * 天体基准姿态 `BodyFromSky`：由 [seed] 确定性派生的一层固定旋转。
     *
     * ## 为什么是"叙事"而不是真实自转轴
     *
     * 本项目没有自转时间轴（ADR-0002：程序化宇宙，种子决定一切）。地表天空若完全按当地
     * ENU 装，每颗行星的银河带朝向会一模一样；加一层种子派生的固定旋转，让"这颗行星的
     * 星空长这样"成为种子的函数 —— 稳定、可复现、不引入时间。
     *
     * ## 实现
     *
     * 两个互相独立的角度：`yaw ∈ [0, 2π)`、`tilt ∈ [−35°, +35°]`，都从 [seed] 位散列取。
     * `tilt` 不取更大：再大就会让"南天极"出现在低纬度天空里，与星表的银道坐标冲突。
     *
     * @param seed 天体种子（`BodyScale.seed`）
     * @return `天空 → 天体` 的旋转（单位四元数）
     */
    fun bodyBaseAttitude(seed: Long): FlightQuat {
        val yaw = hash01(seed, 0x9E3779B9L) * (2.0 * Math.PI)
        var tilt = hash01(seed, 0x85EBCA6BL) * 2.0 - 1.0
        tilt *= Math.toRadians(MAX_BODY_TILT_DEG)
        val yawQ = FlightQuat.fromAxisAngle(Vec3(0f, 1f, 0f), yaw.toFloat())
        val tiltQ = FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), tilt.toFloat())
        return (yawQ * tiltQ).normalized()
    }

    /**
     * 半球网格上某一点的单位方向（天顶系）。
     *
     * `v = 0` 时仰角 = [hemisphereMinElevationRad]；`v = 1` 时仰角 = 90°（天顶）。
     * 顶点按"经线 × 纬线"铺开，网格数见 [HEMISPHERE_MERIDIAN_SEGMENTS] / [HEMISPHERE_PARALLEL_SEGMENTS]。
     *
     * @param parallelIndex 整圈段号（`0..HEMISPHERE_PARALLEL_SEGMENTS`）
     * @param meridianIndex 仰角段号（`0..HEMISPHERE_MERIDIAN_SEGMENTS`）
     * @return 天顶系单位向量 `(x = 东, y = 北, z = 上)`
     */
    fun hemisphereDirection(parallelIndex: Int, meridianIndex: Int): DoubleVec3 {
        val u = parallelIndex.toDouble() / HEMISPHERE_PARALLEL_SEGMENTS * 2.0 * Math.PI
        val vFraction = meridianIndex.toDouble() / HEMISPHERE_MERIDIAN_SEGMENTS
        val elevation = hemisphereMinElevationRad + (Math.PI / 2.0 - hemisphereMinElevationRad) * vFraction
        val horizontal = cos(elevation)
        return DoubleVec3(
            x = horizontal * sin(u),
            y = horizontal * cos(u),
            z = sin(elevation),
        )
    }

    /**
     * 把一个 64 位种子散列成 `[0, 1)` 的小数。
     *
     * 用 SplitMix64 的最后三步（xor-shift + 乘常数）：种子相邻（`n` 与 `n+1`）时输出也必须
     * 完全不相干，否则同一颗行星的相邻区域会拿到几乎一样的姿态。
     *
     * @param seed 种子
     * @param salt 盐（让同一个种子派生多个**互不相关**的量）
     * @return `[0, 1)`
     */
    private fun hash01(seed: Long, salt: Long): Double {
        // 全程 ULong：SplitMix64 的常数都大于 Long.MAX，写成有符号字面量会"Value out of range"，
        // 混用 Long / ULong 又会让 `ushr` 解析失败 —— 统一成无符号最省事。
        var z = seed.toULong() * 0x9E3779B97F4A7C15uL + salt.toULong()
        z = (z xor (z shr 30)) * 0xBF58476D1CE4E5B9uL
        z = (z xor (z shr 27)) * 0x94D049BB133111EBuL
        z = z xor (z shr 31)
        return (z shr 11).toDouble() / (1uL shl 53).toDouble()
    }
}
