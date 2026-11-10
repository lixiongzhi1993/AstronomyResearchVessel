package com.spacetraveler.navigation

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.centerDesignationOf
import com.spacetraveler.universe.centerKindToSkyBodyKind
import com.spacetraveler.universe.kelvinToRgb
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
     * 1 AU 含多少地球半径（与 `SystemSkyLayout` 私有常量同源：1 AU / R⊕）。
     *
     * 公开在此以免改 SystemSkyLayout 可见性；数值必须与那边一致。
     */
    const val EARTH_RADII_PER_AU = 23_455.0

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
        val shipLocal = cruise.positionAu()

        val star =
            bodyAt(
                localPositionAu = Vec3.ZERO,
                shipLocalAu = shipLocal,
                radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU,
                kind = centerKindToSkyBodyKind(system.centerKind),
                label = centerDesignationOf(system.id),
                starForward = starForward,
                basis = basis,
                temperatureK = system.centerTemperatureK.toFloat(),
                planet = null,
            )

        val planets =
            system.planets.mapIndexed { index, planet ->
                val azimuthRad = planetAzimuthRadians(system.id, index, system.planets.size)
                val a = planet.semiMajorAxisAu
                val local =
                    Vec3(
                        (a * cos(azimuthRad)).toFloat(),
                        0f,
                        (a * sin(azimuthRad)).toFloat(),
                    )
                // 行星 → 主星：主星在系内局部原点，所以就是 `−行星中心` 的方向。
                // 用它画昼夜相位（`PlanetPhase`）——"恒星是这个系统的光源"必须能看出来。
                val toStarLocal = Vec3(-local.x, -local.y, -local.z)
                bodyAt(
                    localPositionAu = local,
                    shipLocalAu = shipLocal,
                    radiusAu = planet.radiusEarth / EARTH_RADII_PER_AU,
                    kind = SkyBodyKind.PLANET,
                    label = planet.name,
                    starForward = starForward,
                    basis = basis,
                    temperatureK = null,
                    planet = planet,
                    sunDirectionStage = localToStage(toStarLocal, starForward, basis),
                )
            }
        return listOf(star) + planets
    }

    private fun bodyAt(
        localPositionAu: Vec3,
        shipLocalAu: Vec3,
        radiusAu: Double,
        kind: SkyBodyKind,
        label: String,
        starForward: Vec3,
        basis: Triple<Vec3, Vec3, Vec3>,
        temperatureK: Float?,
        planet: Planet?,
        sunDirectionStage: Vec3? = null,
    ): SkyBody {
        val dx = localPositionAu.x - shipLocalAu.x
        val dy = localPositionAu.y - shipLocalAu.y
        val dz = localPositionAu.z - shipLocalAu.z
        val dist = sqrt((dx * dx + dy * dy + dz * dz).toDouble()).coerceAtLeast(1e-9)
        val localDir = Vec3(dx, dy, dz).normalized()
        val stageDir = localToStage(localDir, starForward, basis)
        // 真实角径是 asin(R/d)，不是 atan(R/d)：后者天花板 45°，会让"贴近天体"永远
        // 长不满视野（见 CelestialDepthCompression 的对照表）
        val halfAngle =
            Math.toDegrees(asin((radiusAu / dist).coerceIn(0.0, 1.0)))
                .toFloat()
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
                else -> Triple(1f, 1f, 1f)
            }
        return SkyBody(
            direction = stageDir,
            halfAngleDegrees = halfAngle,
            red = red,
            green = green,
            blue = blue,
            kind = kind,
            label = label,
            sunDirectionStage = sunDirectionStage,
        )
    }

    private fun localToStage(
        localDir: Vec3,
        starForward: Vec3,
        basis: Triple<Vec3, Vec3, Vec3>,
    ): Vec3 {
        val (right, up, _) = basis
        return (right * localDir.x) + (up * localDir.y) + (starForward * localDir.z)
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
    fun stageDirectionOf(localDirection: Vec3, starStageDirection: Vec3): Vec3 {
        val starForward =
            starStageDirection.normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        val dir =
            localDirection.normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        return localToStage(dir, starForward, localBasisOf(starForward)).normalized()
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
        val (right, up, _) = localBasisOf(starForward)
        return Vec3(
            Vec3.dot(dir, right),
            Vec3.dot(dir, up),
            Vec3.dot(dir, starForward),
        )
            .normalized()
    }

    private fun localBasisOf(starForward: Vec3): Triple<Vec3, Vec3, Vec3> {        val forward = starForward.normalized()
        val right =
            Vec3.cross(Vec3.UP, forward).normalized().let {
                if (it.lengthSquared() < 0.5f) {
                    Vec3.cross(Vec3(1f, 0f, 0f), forward).normalized()
                } else {
                    it
                }
            }
        val up = Vec3.cross(forward, right).normalized()
        return Triple(right, up, forward)
    }

    /**
     * 行星在系内局部坐标的中心位置（AU；黄道面 y=0）。
     *
     * 与 [bodiesOf] 同一套方位角哈希，供近域逼停 / 刷回使用。
     *
     * @param system 行星系
     * @return 与 [PlanetarySystem.planets] 等长的局部位置列表
     */
    fun planetCentersLocalAu(system: PlanetarySystem): List<Vec3> =
        planetCentersLocalAuDouble(system).map { center ->
            Vec3(center.x.toFloat(), center.y.toFloat(), center.z.toFloat())
        }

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
    fun planetAzimuthRadians(systemId: String, index: Int, count: Int): Double {
        if (count <= 0) return 0.0
        val base = (index.toDouble() / count) * (Math.PI * 2.0)
        val jitter = (systemId.hashCode().toLong() xor (index.toLong() * 0x9E3779B9L))
        val frac = ((jitter ushr 1) % 1000L) / 1000.0
        return base + (frac - 0.5) * (Math.PI * 2.0 / count.coerceAtLeast(1)) * 0.35
    }
}
