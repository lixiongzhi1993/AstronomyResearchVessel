package com.spacetraveler.starmap

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 瞄准圈锁定的那一颗行星系。
 *
 * 移植自子项目 `LocalPlanetarySystem`：Cosmicflows-4 没有行星表，
 * 恒星个数、轨道半径全部由 **宿主 PGC + 行星系序号** 决定，没有用户 seed。
 * 单星与双星画圆轨道；三星的轨迹不稳定，只画天体、不画环。
 *
 * ## 单位
 *
 * 天体坐标在**本系轨道平面**里，单位是 **AU**；Y 是轨道面法向。
 * 换算到世界时乘 [StarMapScale.MPC_PER_AU]（1 AU ≈ 4.85×10⁻¹² Mpc）。
 *
 * @param multiplicity 恒星个数（1 / 2 / 3）
 * @param bodies 恒星与行星，坐标在轨道平面内
 * @param axisX 轨道面在世界上的一根轴（单位向量）
 * @param axisZ 轨道面在世界上的一根轴（单位向量），与 [axisX] 正交
 */
class ChartPlanetarySystem(
    val multiplicity: Int,
    val bodies: List<ChartOrbitingBody>,
    val axisX: ChartVector,
    val axisZ: ChartVector,
) {

    /** 轨道面法向（世界坐标，单位向量）。 */
    val axisY: ChartVector = axisX.cross(axisZ).normalized()

    /**
     * 最外层天体到质心的距离（AU）。
     *
     * 取"当前位置半径"和"轨道半径"里更大的那个，用来把画面放到刚好包住整个系。
     * 恒星的缩略半径只有百分之几 AU，不拿它当真实巨星尺寸。
     */
    fun outerRadiusAu(): Double {
        var outer = 0.0
        for (body in bodies) {
            val radial = hypot(body.positionAu.x, body.positionAu.z)
            if (radial > outer) outer = radial
            if (body.orbitRadiusAu > outer) outer = body.orbitRadiusAu
        }
        return outer
    }

    /**
     * 系内坐标（AU）→ 相对宿主星系的偏移（Mpc）。
     *
     * @param positionAu 轨道平面内的位置（AU）
     */
    fun offsetMpc(positionAu: ChartVector): ChartVector {
        val scale = StarMapScale.MPC_PER_AU
        return axisX * (positionAu.x * scale) +
            axisY * (positionAu.y * scale) +
            axisZ * (positionAu.z * scale)
    }

    companion object {

        /**
         * 展开这一系（确定性）。
         *
         * @param pgc 宿主星系的 PGC
         * @param ordinal 行星系序号（= 星系星场里的光点下标）。0 是星系中心那一个
         */
        fun of(pgc: Int, ordinal: Int): ChartPlanetarySystem {
            val multiplicity = multiplicity(pgc, ordinal)
            val spin = mix(pgc, ordinal + 11) * PI * 2.0
            val tilt = 0.25 + mix(pgc, ordinal + 12) * 1.1
            val normal = ChartVector(
                sin(tilt) * cos(spin),
                cos(tilt),
                sin(tilt) * sin(spin),
            ).normalized()
            val rawX = ChartVector(-sin(spin), 0.0, cos(spin))
            val correctedX = (rawX - normal * rawX.dot(normal)).normalized()
            val axisZ = normal.cross(correctedX).normalized()
            return ChartPlanetarySystem(
                multiplicity = multiplicity,
                bodies = bodies(pgc, ordinal, multiplicity),
                axisX = correctedX,
                axisZ = axisZ,
            )
        }

        /**
         * 恒星个数：约七成单星、两成双星、一成三星。
         *
         * 太阳系走的是 `authored` 来源，不经过这里；这里是星图里"任意一颗星"的分布。
         */
        fun multiplicity(pgc: Int, ordinal: Int): Int {
            val roll = mix(pgc, ordinal + 9)
            return when {
                roll < 0.72 -> 1
                roll < 0.90 -> 2
                else -> 3
            }
        }

        private fun bodies(pgc: Int, ordinal: Int, multiplicity: Int): List<ChartOrbitingBody> {
            val result = ArrayList<ChartOrbitingBody>()
            val starColor = intArrayOf(255, 228, 186)
            // 恒星位置先摊出来：行星轨道画不画要按"系统的平均分离度"判（[OrbitStability]）。
            // 旧实现在这里对三星一刀切 `drawOrbits = false`，于是三星系统的**所有**轨道线
            // 都消失；负责人 2026-11-16 的要求是"能算出来的那部分照画"。
            val starOffsets = ArrayList<ChartVector>(multiplicity)
            if (multiplicity == 1) {
                starOffsets.add(ChartVector.ZERO)
                result.add(ChartOrbitingBody(ChartVector.ZERO, starColor, 0.02, orbitRadiusAu = 0.0))
            } else if (multiplicity == 2) {
                val separation = 0.35 + mix(pgc, ordinal + 21) * 1.4
                starOffsets.add(ChartVector(-separation * 0.5, 0.0, 0.0))
                starOffsets.add(ChartVector(separation * 0.5, 0.0, 0.0))
                result.add(
                    ChartOrbitingBody(
                        starOffsets[0],
                        starColor,
                        0.016,
                        // 互绕轨道是一条半径 s/2 的圆：两颗星共用同一个圆，各画一次会叠亮
                        orbitRadiusAu = separation * 0.5,
                    ),
                )
                result.add(
                    ChartOrbitingBody(
                        starOffsets[1],
                        intArrayOf(255, 210, 160),
                        0.012,
                        orbitRadiusAu = separation * 0.5,
                    ),
                )
            } else {
                val radius = 0.6 + mix(pgc, ordinal + 22) * 0.8
                for (star in 0 until 3) {
                    val angle = star * PI * 2.0 / 3.0
                    val position = ChartVector(cos(angle) * radius, 0.0, sin(angle) * radius)
                    starOffsets.add(position)
                    result.add(
                        ChartOrbitingBody(
                            position,
                            starColor,
                            0.014,
                            // 三体的互绕轨道不是"一条圆"（层级要看内外周期比）：
                            // 这里没有分离度数据，按"不可判定"处理，不画恒星轨道
                            orbitRadiusAu = 0.0,
                        ),
                    )
                }
            }
            val separationAu = OrbitStability.separationAu(starOffsets)
            // 行星个数 4–6：数量再多，行星系取景时最外圈会被挤到画面边缘之外
            val planetCount = 4 + (mix(pgc, ordinal + 30) * 3.0).toInt()
            var orbit = if (multiplicity == 1) 0.45 else 3.2
            for (planet in 0 until planetCount) {
                orbit *= 1.55 + mix(pgc, ordinal + 40 + planet) * 0.35
                val angle = mix(pgc, ordinal + 50 + planet) * PI * 2.0
                // 轨道面内的抬升最多 4% 轨道半径，否则"共面"看起来像散开的
                val lifted = (mix(pgc, ordinal + 60 + planet) - 0.5) * orbit * 0.04
                result.add(
                    ChartOrbitingBody(
                        positionAu = ChartVector(cos(angle) * orbit, lifted, sin(angle) * orbit),
                        color = PLANET_COLORS[planet % PLANET_COLORS.size],
                        radiusAu = 0.004 + mix(pgc, ordinal + 70 + planet) * 0.006,
                        // 环双星 / 环多星的行星必须有足够远的轨道才稳定；
                        // 站不住的那些**只画天体、不画轨道线**（负责人 2026-11-16）
                        orbitRadiusAu =
                            if (OrbitStability.planetOrbitDrawable(orbit, separationAu)) orbit else 0.0,
                    ),
                )
            }
            return result
        }

        /**
         * PGC + 序号 → 0–1 的确定性伪随机。
         *
         * 用的是整数哈希而不是 `Random(seed)`：同一个 PGC 在 JVM 与 Android 上必须给出
         * 同一条轨道，换实现会静默改变"上次锁定的那颗星"。
         */
        private fun mix(pgc: Int, index: Int): Double {
            var hash = pgc * 374761393 + index * 668265263
            hash = (hash xor (hash ushr 13)) * 1274126177
            return (hash and 0xFFFFFF) / 16777215.0
        }

        /** 行星配色（sRGB）。顺序固定，第 n 颗行星用第 n mod 6 个。 */
        private val PLANET_COLORS = arrayOf(
            intArrayOf(186, 170, 150),
            intArrayOf(120, 160, 210),
            intArrayOf(210, 170, 110),
            intArrayOf(230, 210, 170),
            intArrayOf(150, 190, 200),
            intArrayOf(190, 140, 120),
        )
    }
}

/**
 * 行星系里的一颗天体。
 *
 * @param positionAu 相对质心（AU）。Y 是轨道面法向
 * @param color 显示色（sRGB，0–255）
 * @param radiusAu 缩略半径（AU）。比真实半径大得多，否则 80 AU 的视场里看不见
 * @param orbitRadiusAu 要画的圆轨道半径（AU）。0 = 不画环（三星，或单星系统的中心）
 */
class ChartOrbitingBody(
    val positionAu: ChartVector,
    val color: IntArray,
    val radiusAu: Double,
    val orbitRadiusAu: Double,
)
