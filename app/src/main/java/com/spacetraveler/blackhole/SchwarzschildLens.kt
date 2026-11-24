package com.spacetraveler.blackhole

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 史瓦西时空中**零测地线**（光线）的数值积分：黑洞引力透镜的唯一算法入口。
 *
 * ## 单位约定（全文件统一）
 *
 * 几何单位制 `G = c = 1`，长度以**史瓦西半径** `R_s` 为单位 —— 于是质量 `M = 0.5`。
 * 代码里所有带 `Rs` 后缀的量都是"多少个史瓦西半径"，不带后缀的 `impactParameterRs`
 * 同理。真实长度只在适配层用 `2GM/c²` 换算，这里一个米数都不出现。
 *
 * ## 为什么用 u = 1/r 的轨道方程，而不是三维坐标积分
 *
 * 光子轨迹一定在"初始位置 × 初始方向"张成的平面内，平面内用
 * `u'' + u = 3 M u²`（`u = 1/r`，对 φ 求导）描述，二阶标量 ODE 就够：
 * 每步 4 次加速度求值、十几个浮点运算。三维版每步要维护 6 个状态量并额外做
 * 归一化，成本是它的 3–4 倍 —— 而贴图烘焙是**逐像素**跑，差 3 倍就是几秒的量级。
 *
 * 这个方程是史瓦西度规下光子轨道方程的精确形式（不是弱场近似）：
 * 弱场展开 `u'' + u ≈ 0` 给出直线，一阶修正 `3Mu²` 给出偏折角 `α ≈ 4GM/(c²b) = 2R_s/b`；
 * 临界碰撞参数由"有效势的极大点"给出 `b_crit = 3√3 M = 2.598 R_s`，
 * 单测 [com.spacetraveler.blackhole.SchwarzschildLensTest] 用二分法复核这两个值。
 *
 * 算法来源：Schutz, *A First Course in General Relativity* 第 11 章（光子轨道 / 偏折角）
 * 与标准的 Binet 型轨道方程推导；自写实现，未移植任何第三方代码，无许可负担
 * （`algorithm-provenance.mdc` 第 0–1 档）。
 *
 * ## 命中判定（盘面遮挡）
 *
 * 盘面是一个**无限薄的几何平面**，射线每穿过它一次就有一次"盘面命中"，命中点半径落在
 * `[r_in, r_out]` 时才算真正打在盘上。真实薄盘在光学厚的前提下会挡住后面的所有内容，
 * 所以这里**遇到第一个有效命中就停**：这正是"盘的前缘 + 阴影边缘上方卷起来的次级像"
 * 那张经典构图的成因，不需要额外区分主像 / 次级像。
 */
object SchwarzschildLens {

    /** 视界半径（史瓦西半径的倍数）：`r ≤ 1 R_s` 的光子再也出不来。 */
    const val HORIZON_RADIUS_RS = 1.0

    /** 光子球半径（史瓦西半径的倍数）：`1.5 R_s`，不稳定圆轨道所在处。 */
    const val PHOTON_SPHERE_RADIUS_RS = 1.5

    /** 最内稳定圆轨道（ISCO）半径：`6GM/c² = 3 R_s`，薄盘的内缘。 */
    const val ISCO_RADIUS_RS = 3.0

    /**
     * 临界碰撞参数（史瓦西半径的倍数）：`3√3/2 ≈ 2.598076`。
     *
     * 碰撞参数小于它的光线全部落入视界 —— 这就是**黑洞阴影**的角半径来源。
     * 阴影比光子球（1.5 R_s）大得多，正是引力透镜把"背后"的光也吞掉的结果。
     * 单测用二分法从 [traceRay] 反推它，允许 1e-4 的误差。
     */
    val CRITICAL_IMPACT_PARAMETER_RS: Double = 3.0 * sqrt(3.0) / 2.0

    /** 每步推进的轨道角（弧度）。0.02 rad ≈ 1.1°，RK4 在这个步长下偏折角误差 < 1e-4。 */
    const val PHI_STEP_RADIANS = 0.02

    /** 最多推进的轨道角：6π = 绕黑洞三圈。再外侧的多次像亮度已经低于 8 位色深。 */
    const val PHI_LIMIT_RADIANS = 6.0 * PI

    /** 判定"已经逃逸"的半径（史瓦西半径的倍数）。4000 R_s 处偏折残余 < 1e-4 rad。 */
    const val ESCAPE_RADIUS_RS = 4_000.0

    /**
     * 一条光线的积分结果（**复用实例**，每像素重填，避免 26 万个短命对象）。
     *
     * 由 [traceRay] 写入。字段语义：
     *
     * | 字段 | escaped 时 | captured 时 | 命中盘面时 |
     * | --- | --- | --- | --- |
     * | [captured] | false | true | false |
     * | [hitRadiusRs] | 0 | 0 | 命中点半径 |
     * | [hitOrbitalCosine] | 0 | 0 | 盘面轨道速度方向 · 光子传播方向 |
     * | [sweptAngleRadians] | 扫过的轨道角 φ | 扫过的 φ（落视界） | 命中时的 φ |
     */
    class RayPath {
        /** 光线是否落入视界（`r ≤ R_s`）。 */
        var captured: Boolean = false

        /** 光线是否逃逸到远场（`r > ESCAPE_RADIUS_RS`）。 */
        var escaped: Boolean = false

        /** 盘面命中半径（史瓦西半径的倍数）；没打到盘上时为 0。 */
        var hitRadiusRs: Double = 0.0

        /** 盘面命中点的方位角（弧度，盘面基下的 `atan2`，0..2π）。 */
        var hitAzimuthRadians: Double = 0.0

        /**
         * 命中点处的 `β̂ · n̂_photon`（无量纲，-1..1）。
         *
         * `β̂` 是盘面物质的开普勒速度方向（顺行），`n̂_photon` 是光子**离开盘面**的传播方向。
         * 正 = 光源朝观察者运动（蓝移），负 = 远离（红移）。
         */
        var hitOrbitalCosine: Double = 0.0

        /** 从起点算起扫过的轨道角（弧度）。偏折角要用它加 [initialAsymptoteAngleRadians] 再减 π。 */
        var sweptAngleRadians: Double = 0.0

        /**
         * 起点处的**入射渐近线夹角** δ（弧度）：`tan δ = u₀ / u'₀`。
         *
         * 为什么需要它：从有限半径 `r_obs` 出发的光线，其渐近线并不在 φ = 0，
         * 而在 φ = −δ。偏折角必须按 `α = φ_end + δ − π` 算，否则会把
         * "起点不在无穷远"这一项当成引力偏折（`r_obs = 60 R_s` 时这一项可达 0.017 rad，
         * 与 `b = 60 R_s` 处的真实偏折同量级）。
         */
        var initialAsymptoteAngleRadians: Double = 0.0

        /** 逃逸渐近方向（单位向量，Stage 无关的几何坐标）；未逃逸时为 0。 */
        var escapeDirectionX: Double = 0.0
        var escapeDirectionY: Double = 0.0
        var escapeDirectionZ: Double = 0.0

        /** 清空为"什么都没发生"的初始态。 */
        fun reset() {
            captured = false
            escaped = false
            hitRadiusRs = 0.0
            hitAzimuthRadians = 0.0
            hitOrbitalCosine = 0.0
            sweptAngleRadians = 0.0
            initialAsymptoteAngleRadians = 0.0
            escapeDirectionX = 0.0
            escapeDirectionY = 0.0
            escapeDirectionZ = 0.0
        }
    }

    /**
     * 沿零测地线积分一条光线，结果写进 [path]。
     *
     * ## 几何输入
     *
     * 光线所在平面由 `(e1, e2)` 正交基给出：`e1` 是**起点处的外向径向单位向量**，
     * `e2` 是平面内与前进方向同侧的切向单位向量。盘面法向 `normal` 只需是单位向量，
     * 它的方位（盘面绕法向转多少）由调用方用 [diskAzimuthRadians] 保持一致即可。
     *
     * ## 数值细节
     *
     * - `u'₀ = +√(1/b² − u² + u³)`：取正号 = 光子朝黑洞飞（半径减小）。
     * - RK4 积分 `u'' = −u + 1.5u²`，步长 [PHI_STEP_RADIANS]。
     * - 盘面高度函数 `s(φ) = e1·n·cosφ + e2·n·sinφ`，符号翻转即穿越盘面；
     *   命中半径在翻转区间内线性插值。
     *
     * @param observerRadiusRs 观察者半径（史瓦西半径的倍数，必须 > [HORIZON_RADIUS_RS]）
     * @param e1 起点外向径向单位向量（x, y, z）
     * @param e2 平面内切向单位向量（x, y, z），与 `e1` 正交
     * @param normal 盘面法向单位向量（x, y, z）
     * @param impactParameterRs 碰撞参数 b（史瓦西半径的倍数，必须 > 0）
     * @param path 复用的结果实例
     * @param diskOuterRadiusRs 盘的半径上限（史瓦西半径的倍数）。给了有限值时启用
     *   **盘外提前退出**：光线在 `r ≥ 它` 且正在远离时直接判逃逸 —— 此后半径单调增，
     *   不可能再穿过盘面。烘焙贴图（[com.spacetraveler.blackhole.BlackHoleImage]）会开它，
     *   省掉"飞到 4000 R_s"那一段（实测约省 30% 时间）。**偏折角断言不要开**：
     *   提前退出会让渐近方向停留在 8.5 R_s 处，偏折角的尾项精度不够。
     *   默认 [Double.POSITIVE_INFINITY] = 不启用（与引入该参数之前逐位一致）。
     * @return 同一个 [path]（写入完毕）
     */
    fun traceRay(
        observerRadiusRs: Double,
        e1x: Double,
        e1y: Double,
        e1z: Double,
        e2x: Double,
        e2y: Double,
        e2z: Double,
        normalX: Double,
        normalY: Double,
        normalZ: Double,
        impactParameterRs: Double,
        path: RayPath,
        diskOuterRadiusRs: Double = Double.POSITIVE_INFINITY,
    ): RayPath {
        path.reset()
        val u0 = 1.0 / observerRadiusRs
        val radicand = 1.0 / (impactParameterRs * impactParameterRs) - u0 * u0 + u0 * u0 * u0
        if (radicand <= 0.0) {
            // 数值上只可能出现在极端参数上：按"落进视界"处理，宁可少画一点不能画出 NaN
            path.captured = true
            return path
        }
        var u = u0
        var du = sqrt(radicand)
        path.initialAsymptoteAngleRadians = atan2(u, du)

        val c1 = e1x * normalX + e1y * normalY + e1z * normalZ
        val c2 = e2x * normalX + e2y * normalY + e2z * normalZ
        val uEscape = 1.0 / ESCAPE_RADIUS_RS
        // 盘外提前退出的阈值：+∞ 时取 0，条件永远不成立（等于关闭）
        val uDiskOuter = if (diskOuterRadiusRs.isFinite()) 1.0 / diskOuterRadiusRs else 0.0

        var phi = 0.0
        var sPrevious = c1
        while (phi < PHI_LIMIT_RADIANS) {
            // ── RK4：u'' = −u + 1.5u² ────────────────────────────────────────
            val k1u = du
            val k1d = acceleration(u)
            val k2u = du + 0.5 * PHI_STEP_RADIANS * k1d
            val k2d = acceleration(u + 0.5 * PHI_STEP_RADIANS * k1u)
            val k3u = du + 0.5 * PHI_STEP_RADIANS * k2d
            val k3d = acceleration(u + 0.5 * PHI_STEP_RADIANS * k2u)
            val k4u = du + PHI_STEP_RADIANS * k3d
            val k4d = acceleration(u + PHI_STEP_RADIANS * k3u)
            val uNext = u + PHI_STEP_RADIANS * (k1u + 2.0 * k2u + 2.0 * k3u + k4u) / 6.0
            val duNext = du + PHI_STEP_RADIANS * (k1d + 2.0 * k2d + 2.0 * k3d + k4d) / 6.0
            val phiNext = phi + PHI_STEP_RADIANS

            val sNext = c1 * cos(phiNext) + c2 * sin(phiNext)
            if (sPrevious * sNext < 0.0) {
                val t = sPrevious / (sPrevious - sNext)
                val uCross = u + t * (uNext - u)
                if (uCross > 1.0e-9) {
                    val radius = 1.0 / uCross
                    val duCross = du + t * (duNext - du)
                    if (radius >= AccretionDiskLight.INNER_RADIUS_RS &&
                        radius <= AccretionDiskLight.OUTER_RADIUS_RS
                    ) {
                        val phiCross = phi + t * PHI_STEP_RADIANS
                        fillDiskHit(
                            path = path,
                            phi = phiCross,
                            radius = radius,
                            u = uCross,
                            du = duCross,
                            e1x = e1x,
                            e1y = e1y,
                            e1z = e1z,
                            e2x = e2x,
                            e2y = e2y,
                            e2z = e2z,
                            normalX = normalX,
                            normalY = normalY,
                            normalZ = normalZ,
                        )
                        return path
                    }
                }
            }

            phi = phiNext
            u = uNext
            du = duNext
            sPrevious = sNext

            if (u >= HORIZON_RADIUS_RS) {
                path.captured = true
                path.sweptAngleRadians = phi
                return path
            }
            // 出射（du < 0 = 半径在增大）且已经不可能再回到盘上：判逃逸。
            // 两个条件：
            //   ① r ≥ ESCAPE_RADIUS_RS —— 常规逃逸判据；
            //   ② r ≥ 盘外半径 —— 盘外提前退出（见参数说明）。开启后②先成立，半径只会更大。
            val outbound = du < 0.0
            if (outbound && (u <= uEscape || u <= uDiskOuter)) {
                path.escaped = true
                // 渐近尾修正：从当前位置到 u = 0 还有一段角度（线性近似下 u = A sin(φ+δ)，
                // 下一次过零在 ψ = π）。不做这一步时 b = 20 R_s 的偏折角会差 20% ——
                // 因为停止半径本身贡献了 √(b/r_esc) 量级的剩余角。
                val psi = atan2(u, du)
                path.sweptAngleRadians = phi + (PI - psi)
                // 渐近方向 = 该处的平面方向 e(φ)
                path.escapeDirectionX = e1x * cos(phi) + e2x * sin(phi)
                path.escapeDirectionY = e1y * cos(phi) + e2y * sin(phi)
                path.escapeDirectionZ = e1z * cos(phi) + e2z * sin(phi)
                return path
            }
        }
        // 绕满 PHI_LIMIT 还没出去也没落下来：只可能是贴着光子球打转，按"被吞"处理
        path.captured = true
        path.sweptAngleRadians = phi
        return path
    }

    /**
     * 光子的**偏折角**（弧度）：从无穷远来、到无穷远去，直线的偏折量。
     *
     * `α = φ_end + δ − π`，其中 δ 是起点处入射渐近线与径向的夹角（见
     * [RayPath.initialAsymptoteAngleRadians]）。弱场下应为 `2/b`（史瓦西半径为单位）。
     * 只给单测与调参用 —— 贴图烘焙不需要它。
     *
     * @param impactParameterRs 碰撞参数（史瓦西半径的倍数）
     * @param observerRadiusRs 起点半径；越大越接近"从无穷远来"
     * @return 偏折角（弧度）；落进视界时返回 [Double.POSITIVE_INFINITY]
     */
    fun deflectionAngleRadians(
        impactParameterRs: Double,
        observerRadiusRs: Double,
    ): Double {
        val path = RayPath()
        traceRay(
            observerRadiusRs = observerRadiusRs,
            e1x = 1.0,
            e1y = 0.0,
            e1z = 0.0,
            e2x = 0.0,
            e2y = 1.0,
            e2z = 0.0,
            normalX = 0.0,
            normalY = 0.0,
            normalZ = 1.0,
            impactParameterRs = impactParameterRs,
            path = path,
        )
        if (path.captured) return Double.POSITIVE_INFINITY
        return path.sweptAngleRadians + path.initialAsymptoteAngleRadians - PI
    }

    /**
     * 盘面方位角（弧度）：把盘面内的一条位置方向投影到"以 [normal] 为法向"的基上。
     *
     * 基的取法是确定性的（法向不平行于 Z 时用 Z×n，否则用 X×n），所以同一个法向
     * 永远给同一套方位 —— 盘面湍流纹理因此可复现。
     *
     * @param normalX 盘面法向（单位向量）
     * @param positionX 盘面上的位置方向（不必单位化）
     * @return 方位角 0..2π
     */
    fun diskAzimuthRadians(
        normalX: Double,
        normalY: Double,
        normalZ: Double,
        positionX: Double,
        positionY: Double,
        positionZ: Double,
    ): Double {
        val axisX = diskAxisX(normalX, normalY, normalZ)
        val axisYx = normalY * axisX[2] - normalZ * axisX[1]
        val axisYy = normalZ * axisX[0] - normalX * axisX[2]
        val axisYz = normalX * axisX[1] - normalY * axisX[0]
        val along = positionX * axisX[0] + positionY * axisX[1] + positionZ * axisX[2]
        val across = positionX * axisYx + positionY * axisYy + positionZ * axisYz
        return atan2(across, along).let { if (it < 0.0) it + 2.0 * PI else it }
    }

    /** 盘面基的 X 轴（单位向量，落在盘面内，确定性选取）。 */
    private fun diskAxisX(normalX: Double, normalY: Double, normalZ: Double): DoubleArray {
        // 法向与 Z 夹角足够大时用 Z×n，否则（极区视角）退回 X×n：两支都正交且确定
        val referenceX: Double
        val referenceY: Double
        val referenceZ: Double
        if (kotlin.math.abs(normalZ) < 0.9) {
            referenceX = 0.0
            referenceY = 0.0
            referenceZ = 1.0
        } else {
            referenceX = 1.0
            referenceY = 0.0
            referenceZ = 0.0
        }
        var x = normalY * referenceZ - normalZ * referenceY
        var y = normalZ * referenceX - normalX * referenceZ
        var z = normalX * referenceY - normalY * referenceX
        val length = sqrt(x * x + y * y + z * z)
        if (length <= 1e-12) {
            return doubleArrayOf(1.0, 0.0, 0.0)
        }
        x /= length
        y /= length
        z /= length
        return doubleArrayOf(x, y, z)
    }

    /** 轨道方程右端：`u'' = −u + 1.5u²`（`M = 0.5` 已代入）。 */
    private fun acceleration(u: Double): Double = -u + 1.5 * u * u

    /** 把一次盘面命中写进 [path]：半径、方位角、多普勒余弦。 */
    private fun fillDiskHit(
        path: RayPath,
        phi: Double,
        radius: Double,
        u: Double,
        du: Double,
        e1x: Double,
        e1y: Double,
        e1z: Double,
        e2x: Double,
        e2y: Double,
        e2z: Double,
        normalX: Double,
        normalY: Double,
        normalZ: Double,
    ) {
        val cosPhi = cos(phi)
        val sinPhi = sin(phi)
        // 命中点方向（单位）与其平面内的垂向
        val directionX = e1x * cosPhi + e2x * sinPhi
        val directionY = e1y * cosPhi + e2y * sinPhi
        val directionZ = e1z * cosPhi + e2z * sinPhi
        path.hitRadiusRs = radius
        path.sweptAngleRadians = phi
        path.hitAzimuthRadians = diskAzimuthRadians(
            normalX = normalX,
            normalY = normalY,
            normalZ = normalZ,
            positionX = directionX,
            positionY = directionY,
            positionZ = directionZ,
        )

        // ── 光子离开盘面时的传播方向（局部静态观测者基）─────────────────
        // 坐标基下的切向量：dr/dφ · e_r + r · e_φ；径向分量要除以 lapse 才变成本地分量
        val radial = -du / (u * u)
        val tangential = 1.0 / u
        val lapse = sqrt((1.0 - HORIZON_RADIUS_RS / radius).coerceAtLeast(1.0e-6))
        var photonX = directionX * (radial / lapse) + (e2x * cosPhi - e1x * sinPhi) * tangential
        var photonY = directionY * (radial / lapse) + (e2y * cosPhi - e1y * sinPhi) * tangential
        var photonZ = directionZ * (radial / lapse) + (e2z * cosPhi - e1z * sinPhi) * tangential
        val photonLength = sqrt(photonX * photonX + photonY * photonY + photonZ * photonZ)
        if (photonLength > 1e-12) {
            photonX /= photonLength
            photonY /= photonLength
            photonZ /= photonLength
        }

        // 顺行开普勒速度方向：n × r̂
        val orbitX = normalY * directionZ - normalZ * directionY
        val orbitY = normalZ * directionX - normalX * directionZ
        val orbitZ = normalX * directionY - normalY * directionX
        val orbitLength = sqrt(orbitX * orbitX + orbitY * orbitY + orbitZ * orbitZ)
        path.hitOrbitalCosine =
            if (orbitLength <= 1e-12) {
                0.0
            } else {
                (orbitX * photonX + orbitY * photonY + orbitZ * photonZ) / orbitLength
            }
    }
}
