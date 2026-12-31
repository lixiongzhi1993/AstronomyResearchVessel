package com.spacetraveler.starmap

import com.spacetraveler.math.Vec3

/**
 * 星图坐标 ⇄ 银道坐标 ⇄ Stage 天球方向 的固定旋转。
 *
 * ## 为什么需要三层旋转
 *
 * | 坐标系 | 用途 | 定义来源 |
 * | --- | --- | --- |
 * | 星图坐标（超星系直角） | 星表位置、沙盘点云 | Cosmicflows 表 + `pre_dev_sky_lab` 的轴序 |
 * | 银道坐标 | 微波背景贴图（Planck 全天图是**银道**等距圆柱） | 贴图自身 |
 * | Stage 天球 | 窗外星空、`WarpTarget.direction`、导航球 | 项目约定：RA 0h → +X，Dec +90° → +Y，RA 6h → −Z |
 *
 * 三层都写成**固定旋转**而不是"大概对上就行"：星图上的点在银河系方向必须与窗外
 * 微波背景、真实银河位置一致，否则玩家会看到"星图说星系在这边、窗外却在另一边"。
 *
 * ## 常数来源
 *
 * - 超星系北极（银道）：(l, b) = (47.37°, +6.32°)
 * - 超星系经度零点：(l, b) = (137.37°, 0°)
 *   —— de Vaucouleurs 超星系坐标系的定义，与子项目 `SupergalacticFrame` 相同
 * - 银河北极（赤道 J2000）：RA 192.85948°，Dec +27.12825°
 * - 银心方向（赤道 J2000）：RA 266.40500°，Dec −28.93617°
 *   —— IAU 1958 银道坐标系的 J2000 取值
 */
object ChartDirection {

    /** 超星系 +X 在银道直角坐标里的方向。 */
    private val supergalacticX: ChartVector

    /** 超星系 +Y 在银道直角坐标里的方向。 */
    private val supergalacticY: ChartVector

    /** 超星系 +Z（北极）在银道直角坐标里的方向。 */
    private val supergalacticZ: ChartVector

    /** 银道 +X（银心）在赤道直角坐标里的方向，单位向量。 */
    private val galacticX: ChartVector

    /** 银道 +Y（l = 90°）在赤道直角坐标里的方向，单位向量。 */
    private val galacticY: ChartVector

    /** 银道 +Z（北银极）在赤道直角坐标里的方向，单位向量。 */
    private val galacticZ: ChartVector

    init {
        val north = galacticCartesian(47.37, 6.32)
        val rawOrigin = galacticCartesian(137.37, 0.0)
        val origin = (rawOrigin - north * rawOrigin.dot(north)).normalized()
        supergalacticZ = north
        supergalacticX = origin
        supergalacticY = north.cross(origin).normalized()

        galacticZ = equatorialUnit(192.85948, 27.12825)
        galacticX = equatorialUnit(266.40500, -28.93617)
        // 让 Y 与 X、Z 正交：观测值本身有 0.001° 级误差，直接用叉积消掉
        galacticY = galacticZ.cross(galacticX).normalized()
    }

    /**
     * 星图坐标 → 银道直角坐标（长度保持不变）。
     *
     * @param world 星图坐标。Y 必须是超星系北，否则银纬会偏
     */
    fun worldToGalactic(world: ChartVector): ChartVector {
        val sgx = world.x
        val sgy = -world.z
        val sgz = world.y
        return ChartVector(
            supergalacticX.x * sgx + supergalacticY.x * sgy + supergalacticZ.x * sgz,
            supergalacticX.y * sgx + supergalacticY.y * sgy + supergalacticZ.y * sgz,
            supergalacticX.z * sgx + supergalacticY.z * sgy + supergalacticZ.z * sgz,
        )
    }

    /**
     * 银道直角坐标 → 星图坐标（长度保持不变）。[worldToGalactic] 的转置（两者都是正交旋转）。
     *
     * 用途：把银道坐标里的已知方向（银心、北银极、贴图取样点）放回星图上，
     * 单测靠它做"去 → 回"的闭环校验。
     *
     * @param galactic 银道直角坐标
     */
    fun galacticToWorld(galactic: ChartVector): ChartVector {
        val sgx = supergalacticX.dot(galactic)
        val sgy = supergalacticY.dot(galactic)
        val sgz = supergalacticZ.dot(galactic)
        // worldToGalactic 里 sgy = -world.z、sgz = world.y，所以反解时 Z 取反
        return ChartVector(sgx, sgz, -sgy)
    }

    /**
     * 星图坐标 → 银经银纬（度），供微波背景贴图取样与"银河在哪"的判断用。
     *
     * @param world 星图坐标（不必归一化）
     * @return 第一项银经 l（0–360°），第二项银纬 b（−90°–+90°）；零向量返回 (0, 0)
     */
    fun galacticLongitudeLatitude(world: ChartVector): Pair<Double, Double> {
        val galactic = worldToGalactic(world.normalized())
        if (galactic.lengthSquared() < 1e-18) return 0.0 to 0.0
        val longitude = Math.toDegrees(kotlin.math.atan2(galactic.y, galactic.x))
        val latitude = Math.toDegrees(kotlin.math.asin(galactic.z.coerceIn(-1.0, 1.0)))
        return (if (longitude < 0.0) longitude + 360.0 else longitude) to latitude
    }

    /**
     * 星图坐标 → Stage 天球方向（**项目约定**：RA 0h → +X，Dec +90° → +Y，RA 6h → −Z）。
     *
     * 这个方向可以直接塞进 `WarpTarget.direction`，窗外星空、导航球与星图于是共用同一套方位。
     *
     * @param worldMpc 星图坐标（不必归一化）
     */
    fun stageDirection(worldMpc: ChartVector): Vec3 {
        val unit = worldMpc.normalized()
        if (unit.lengthSquared() < 1e-18) return Vec3.FORWARD
        val galactic = worldToGalactic(unit)
        val equatorial = ChartVector(
            galacticX.x * galactic.x + galacticY.x * galactic.y + galacticZ.x * galactic.z,
            galacticX.y * galactic.x + galacticY.y * galactic.y + galacticZ.y * galactic.z,
            galacticX.z * galactic.x + galacticY.z * galactic.y + galacticZ.z * galactic.z,
        )
        // 赤道直角坐标 (X = RA 0h, Y = RA 6h, Z = 北天极) → Stage (X, Z, −Y)
        return Vec3(
            equatorial.x.toFloat(),
            equatorial.z.toFloat(),
            (-equatorial.y).toFloat(),
        ).normalized()
    }

    /**
     * Stage 天球方向 + 距离 → 星图坐标（Mpc）。[stageDirection] 的**逆变换**。
     *
     * 用途：具名天体（`remnant:*`）只有"赤经赤纬 + 距离"这份天文数据，没有星表条目；
     * 要把它写成飞船的全局位置（存档 / 返航目标），必须回到星图坐标系。
     * 直接用 Stage 轴当星图轴会得到"偏了一个银道旋转"的位置 —— 返航方向会指错，
     * 所以这里逐层反解（Stage → 赤道 → 银道 → 星图），与 [stageDirection] 共用同一组基向量。
     *
     * @param direction Stage 天球方向（`WarpTarget.direction` / `Remnant.direction`；不必归一化）
     * @param distanceMpc 沿该方向的星图距离（Mpc）
     * @return 星图坐标（长度 = `distanceMpc`）；零方向返回 [ChartVector.ZERO]
     */
    fun worldFromStageDirection(direction: Vec3, distanceMpc: Double): ChartVector {
        val unit = direction.normalized()
        if (unit.length() < 1e-6f || !distanceMpc.isFinite()) return ChartVector.ZERO
        // Stage (X, Y, Z) → 赤道 (X = Stage.X, Y = −Stage.Z, Z = Stage.Y)，[stageDirection] 的反解
        val equatorial = ChartVector(
            unit.x.toDouble(),
            -unit.z.toDouble(),
            unit.y.toDouble(),
        )
        // 赤道 → 银道：三个基向量在赤道系里的分量，取转置（正交旋转的逆 = 转置）
        val galactic = ChartVector(
            galacticX.dot(equatorial),
            galacticY.dot(equatorial),
            galacticZ.dot(equatorial),
        )
        return galacticToWorld(galactic).normalized() * distanceMpc
    }

    /** 银经银纬（度）→ 银道直角坐标的单位向量。银经从 X 轴起、银纬从 XY 平面起。 */    /** 盘外锚点和逐帧位移都沿星图轴。和位置变换分开，零方向保持为零。 */
    fun chartAxis(directionSky: Vec3): Vec3 {
        val axis = worldFromStageDirection(directionSky, 1.0)
        return Vec3(axis.x.toFloat(), axis.y.toFloat(), axis.z.toFloat())
    }

    private fun galacticCartesian(longitudeDeg: Double, latitudeDeg: Double): ChartVector {
        val longitude = Math.toRadians(longitudeDeg)
        val latitude = Math.toRadians(latitudeDeg)
        val planar = kotlin.math.cos(latitude)
        return ChartVector(
            planar * kotlin.math.cos(longitude),
            planar * kotlin.math.sin(longitude),
            kotlin.math.sin(latitude),
        )
    }

    /** 赤经赤纬（度）→ 赤道直角坐标的单位向量（X = RA 0h，Y = RA 6h，Z = 北天极）。 */
    private fun equatorialUnit(rightAscensionDeg: Double, declinationDeg: Double): ChartVector {
        val ra = Math.toRadians(rightAscensionDeg)
        val dec = Math.toRadians(declinationDeg)
        val planar = kotlin.math.cos(dec)
        return ChartVector(
            planar * kotlin.math.cos(ra),
            planar * kotlin.math.sin(ra),
            kotlin.math.sin(dec),
        )
    }
}
