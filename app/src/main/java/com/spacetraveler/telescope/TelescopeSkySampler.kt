package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.CatalogStar
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.celestialUnitDirection
import com.spacetraveler.universe.starDisplaySrgb
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 像面上一个光点的**位置与颜色**（已归一到像面圆盘坐标）。
 *
 * 坐标系：像面圆盘中心 = `(0, 0)`，右 = `+x`、上 = `+y`，圆盘边缘 = 半径 1。
 * 适配层按 `像面半径 × (x, y)` 在平面上摆四边形，所以这里**不出现任何像素 / 米**。
 *
 * @param x 像面横向坐标（归一化，圆盘半径 = 1）
 * @param y 像面纵向坐标（归一化，圆盘半径 = 1）
 * @param radius 光点半径（归一化；恒为正）
 * @param red 显示编码红分量（0–1；已含亮度）
 * @param green 显示编码绿分量（0–1；已含亮度）
 * @param blue 显示编码蓝分量（0–1；已含亮度）
 * @param intensity 这个点的光强（0–1）。星点用 ADD 混合时乘在颜色上；
 *   天体圆面用它做"盘面亮度"，与颜色分开是为了让适配层能给天体换材质
 * @param isBody `true` = 是 `SkyBody`（行星 / 恒星 / 星系），`false` = 星表恒星
 * @param label 显示名：天体用 `SkyBody.label`（"太阳" / "地球"），星表恒星用星等代号
 *   （星表二进制里没有星名，见 `docs/astronomy/star-catalog.md`）；准星旁的名字直接读它
 * @param bodyId 这个光点对应的可锁定目标 `WarpTarget.id`（`SkyBody.bodyId`）；
 *   `null` = 只是光点，点了也锁不上（星表恒星没有跃迁目标）
 */
data class TelescopeSkySpot(
    val x: Double,
    val y: Double,
    val radius: Double,
    val red: Double,
    val green: Double,
    val blue: Double,
    val intensity: Double,
    val isBody: Boolean,
    val label: String? = null,
    val bodyId: String? = null,
) {
    /** 到像面中心的归一化距离；用于"是否落在圆盘内"与准星附近判定。 */
    val distanceFromCenter: Double get() = sqrt(x * x + y * y)
}

/**
 * 一帧望远镜视角的**求值结果**。
 *
 * 这是纯函数 `TelescopeSkySampler.sample` 的输出，也是像面 rig 的唯一输入：
 * 适配层不认识星表、不认识天体表，只把 [spots] 摆成几何。
 *
 * @param spots 圆盘内的全部光点（星表恒星 + 视场内的天体）
 * @param fullFrame 若某颗天体已经铺满整个视场，这里是它的显示色（`[r,g,b]`，0–1）；
 *   `null` = 正常星场
 * @param fullFrameSpot 铺满视场的那颗天体（像面中心的一个圆盘，`radius = 1`）。
 *   它**不在** [spots] 里（铺满时不再单画圆盘），但准星仍要能瞄准 / 锁定它 ——
 *   否则"对准太阳时准星旁边没有名字、也锁不上太阳"。`null` = 没有铺满的天体
 * @param fieldDegrees 本帧视场全角（度），用于日志与读数
 * @param magnification 本帧倍率（`30 / F`）
 * @param starCount 圆盘内的星表恒星数
 * @param bodyCount 圆盘内的天体数
 * @param signature 结果指纹（量化后的轴 + 视场 + 点位置 / 颜色哈希）。
 *   适配层用它判断"这一帧要不要重建网格"：相同就零写入
 */
data class TelescopeFrame(
    val spots: List<TelescopeSkySpot>,
    val fullFrame: DoubleArray?,
    val fullFrameSpot: TelescopeSkySpot? = null,
    val fieldDegrees: Double,
    val magnification: Double,
    val starCount: Int,
    val bodyCount: Int,
    val signature: Long,
) {
    /** 一行日志（`TELESCOPE-IMAGE:`）。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "视场=%.3f° 倍率=%.1f× 星=%d 天体=%d%s 指纹=%08x",
            fieldDegrees,
            magnification,
            starCount,
            bodyCount,
            if (fullFrame != null) "（${fullFrameSpot?.label ?: "天体"}铺满）" else "",
            signature and 0xFFFFFFFFL,
        )
}

/**
 * 望远镜视角的**纯函数求值器**：把"往哪个方向看、视场多大"变成像面上一组光点。
 *
 * ## 它代替了什么
 *
 * 真实光学里，像面上的亮度分布由入瞳、衍射、探测器的卷积决定。本平台没有可编程的
 * 后处理（`docs/knowledge-base/pico-emulator/06-api-surface.md` §1），所以这里实现
 * 的是**能算对的那一部分**：
 *
 * 1. **位置**：天球方向经"虚拟相机前移"投影到像面（`tan(θ) / tan(F/2)`）。
 *    等价于 `d_v = d·F/30` 处、半角 `F/2` 的锥里看到的东西 —— 与方案 §5.3 同义；
 * 2. **角径放大**：天体半角乘 `M = 30/F`（小角精确；> 80° 截住，避免 tan 爆炸）；
 * 3. **衍射**：点源半径取 `max(0.9 px, Airy 半径)`。`F ≤ 0.1°` 时 Airy 半径 > 1 px，
 *    星点随放大**变大变淡**（能量守恒），这就是方案 §5.4 的"空放大段必须变糊"；
 * 4. **星等阈值**：`m_lim = 6.5 + 5·log10(M)`，与读数同一个公式 ——
 *    放大后能看到更多暗星，是"同一份星表、不同的可见极限"，不是"换一套内容"。
 *
 * ## 不做什么（诚实的边界）
 *
 * - 不做银河带 / 星云的表面亮度（那是贴图的事，像面盘只放点与天体圆盘）；
 * - 不做光行差、大气折射、消光（星表已经是观测位置）；
 * - 不做行星的相位与表面细节：`SkyBody` 只带方向、角径、颜色，像面先画**同色圆盘**，
 *   细节留给捕获路（`SceneCaptureComponent`）或后续的 impostor 贴图。
 *
 * ## 单位
 *
 * 全部输入输出要么是**方向向量**、要么是**归一化像面坐标**；没有米、没有像素。
 * 像素只出现在 `AIRY_*` 常量与 `m_lim` 的推导里（512² 是方案定下的像面基准）。
 */
object TelescopeSkySampler {

    /**
     * 星点**最小可见半径**（像面像素）。
     *
     * 1.6 px 是"512² 圆盘上仍能光栅化出一块看得见的小点"的下限。真实恒星在 30° 档是
     * 亚像素点，这里不把它画成 0：低于 1 px 的四边形会被光栅化漏掉，结果就是
     * "1× 档一颗星都没有"（2026-12-02 用户截图：目镜里一片黑）。
     *
     * 2026-12-02 由 0.9 提到 1.6：0.9 px 在模拟器截图里几乎看不到，
     * 目镜内径只有 36 mm，星点必须比"理论像素"再粗一档才读得出。
     */
    const val MIN_SPOT_RADIUS_PX: Double = 1.6

    /** 像面圆盘直径（像素）：与 [TelescopeObservation.IMAGE_DISK_PIXELS] 同源。 */
    const val IMAGE_DISK_PIXELS: Double = TelescopeObservation.IMAGE_DISK_PIXELS.toDouble()

    /**
     * 星点 Airy 半径的经验系数（px·度）：`R_px = COEFFICIENT / F`。
     *
     * 由 `1.22·λ/D = 0.728″` 与 `0.703″/px @ F=0.1°` 反解：`0.728/0.703 ≈ 1.036`，
     * 而 `1.036 × 0.1 = 0.1036`。**不要**改成"按档查表"—— 空放大段是连续的。
     */
    const val AIRY_RADIUS_PX_PER_DEGREE: Double = 0.1036

    /** 星等→强度映射的参照星等（与 `StarPointMesh` 同一个锚点：4.0 等 ≈ 0.5 亮度）。 */
    private const val REFERENCE_STAR_MAGNITUDE: Double = 4.0

    /** 最大辐照度倍数（天狼星相对 4 等星，`2.512^5.46 ≈ 160`）。 */
    private const val MAX_RELATIVE_IRRADIANCE: Double = 160.0

    /** 天体铺满视场的判据：视半角 ≥ 90°（相机已经穿进去 / 完全被圆盘覆盖）。 */
    private const val FULL_FRAME_HALF_ANGLE_DEGREES: Double = 90.0

    /**
     * 求值一帧。
     *
     * @param observation 逻辑视向 + 视场 + 转轴距离（`d` 只用于虚距读数，采样不用它）
     * @param stars 星表（`SkyBody` 之外的全部点源）；`null` / 空 = 只有天体
     * @param bodies 视场可能覆盖到的天体（方向在**天球坐标系**，与星表同一套）
     * @return 像面上的一帧（[TelescopeFrame]）
     */
    fun sample(
        observation: TelescopeObservation,
        stars: List<CatalogStar>,
        bodies: List<SkyBody>,
    ): TelescopeFrame {
        val axis = observation.unitAxis
        val fieldDegrees = observation.fieldDegrees
        val halfFieldDegrees = fieldDegrees / 2.0
        val halfFieldRadians = Math.toRadians(halfFieldDegrees)
        val tanHalfField = tan(halfFieldRadians)
        val magnification = observation.magnification
        val magnitudeLimit = observation.limitingMagnitude

        val basis = ImagePlaneBasis.of(axis)
        val spots = ArrayList<TelescopeSkySpot>(stars.size.coerceAtMost(MAX_SPOTS) + bodies.size)

        // ---- ① 星表恒星：方向 → 像面 ----
        var starCount = 0
        val spotRadius = spotRadiusNormalized(observation)
        val spotIntensity = spotIntensityScale(observation)
        for (star in stars) {
            if (star.magnitude > magnitudeLimit) continue
            val direction = celestialUnitDirection(star.rightAscensionHours, star.declinationDegrees)
            val projected = basis.project(direction, tanHalfField) ?: continue
            val color = starDisplaySrgb(star.colorIndex)
            val intensity = displayIntensityOf(star.magnitude) * spotIntensity
            spots +=
                TelescopeSkySpot(
                    x = projected.first,
                    y = projected.second,
                    radius = spotRadius,
                    red = color[0].toDouble() * intensity,
                    green = color[1].toDouble() * intensity,
                    blue = color[2].toDouble() * intensity,
                    intensity = intensity,
                    isBody = false,
                    // 星表二进制没有星名字段（每颗 9 字节：RA/Dec/星等/色指数/距离/光谱），
                    // 所以恒星只能给"星等代号"。有名字的天体走 SkyBody.label。
                    label = String.format(Locale.US, "%.1f等星", star.magnitude),
                )
            starCount++
            if (spots.size >= MAX_SPOTS) break
        }

        // ---- ② 天体：角径按倍率放大，铺满则整帧同色 ----
        var bodyCount = 0
        var fullFrame: DoubleArray? = null
        var fullFrameSpot: TelescopeSkySpot? = null
        for (body in bodies) {
            val apparentHalfAngle = apparentHalfAngleDegrees(body, magnification)
            val separationDegrees = angularDistanceDegrees(axis, body.direction)
            if (separationDegrees - apparentHalfAngle > halfFieldDegrees) continue
            if (apparentHalfAngle >= FULL_FRAME_HALF_ANGLE_DEGREES || apparentHalfAngle >= halfFieldDegrees) {
                fullFrame = doubleArrayOf(body.red.toDouble(), body.green.toDouble(), body.blue.toDouble())
                fullFrameSpot =
                    TelescopeSkySpot(
                        x = 0.0,
                        y = 0.0,
                        radius = 1.0,
                        red = body.red.toDouble(),
                        green = body.green.toDouble(),
                        blue = body.blue.toDouble(),
                        intensity = 1.0,
                        isBody = true,
                        label = body.label,
                        bodyId = body.bodyId,
                    )
                bodyCount++
                continue
            }
            val projected = basis.project(body.direction, tanHalfField) ?: continue
            val radius = (tan(Math.toRadians(apparentHalfAngle)) / tanHalfField).coerceAtMost(1.2)
            spots +=
                TelescopeSkySpot(
                    x = projected.first,
                    y = projected.second,
                    radius = radius,
                    red = body.red.toDouble(),
                    green = body.green.toDouble(),
                    blue = body.blue.toDouble(),
                    intensity = 1.0,
                    isBody = true,
                    label = body.label,
                    bodyId = body.bodyId,
                )
            bodyCount++
        }

        return TelescopeFrame(
            spots = spots,
            fullFrame = fullFrame,
            fullFrameSpot = fullFrameSpot,
            fieldDegrees = fieldDegrees,
            magnification = magnification,
            starCount = starCount,
            bodyCount = bodyCount,
            signature = signatureOf(observation, spots, fullFrame),
        )
    }

    /**
     * 点源在像面上的**归一化半径**（圆盘半径 = 1）。
     *
     * `R_px = max(MIN, AIRY_COEFF / F)`；再除以圆盘半径像素数（512/2）。
     */
    fun spotRadiusNormalized(observation: TelescopeObservation): Double {
        val airyPx = AIRY_RADIUS_PX_PER_DEGREE / observation.fieldDegrees
        val radiusPx = maxOf(MIN_SPOT_RADIUS_PX, airyPx)
        return radiusPx / (IMAGE_DISK_PIXELS / 2.0)
    }

    /**
     * 衍射摊薄后的**峰值强度**系数（0.06–1）。
     *
     * 能量守恒的近似：同样的光摊到更大的圆面上，峰值按面积反比下降。
     * 下限 0.06 不是物理值，而是"再暗就看不出像面上有东西"的显示下限。
     */
    fun spotIntensityScale(observation: TelescopeObservation): Double {
        val airyPx = AIRY_RADIUS_PX_PER_DEGREE / observation.fieldDegrees
        val radiusPx = maxOf(MIN_SPOT_RADIUS_PX, airyPx)
        val ratio = MIN_SPOT_RADIUS_PX / radiusPx
        return (ratio * ratio).coerceIn(0.06, 1.0)
    }

    /**
     * 天体在像面上的**视半角**（度）。
     *
     * 优先用物理半角（`physicalHalfAngleDegrees`），没有时退回显示半角：
     * 显示半角带"恒星 0.6° / 行星 0.35°"的显示下限，乘 3000 会变成 1800° 的假圆盘。
     */
    fun apparentHalfAngleDegrees(body: SkyBody, magnification: Double): Double {
        val physical = body.effectivePhysicalHalfAngleDegrees.toDouble()
        return (physical * magnification).coerceIn(0.0, FULL_FRAME_HALF_ANGLE_DEGREES)
    }

    /**
     * 视星等 → 归一化亮度（0–1）。**物理口径**：`E = 2.512^(m_ref − m)`，
     * 再 `ln(1+E)/ln(1+160)`。
     *
     * 用对数压缩是为了"0 等与 5 等仍有层次"，而不是让 0 等把屏幕烧白。
     * 这个值还会过一道显示伽马（[displayIntensityOf]）才进顶点色 ——
     * 直接拿它当屏幕亮度会让 5–6 等的星低到看不见（2026-12-02 的"目镜太暗"）。
     */
    fun brightnessOf(magnitude: Float): Double {
        val relative = 2.512.pow(REFERENCE_STAR_MAGNITUDE - magnitude.toDouble())
        return (ln(1.0 + relative) / ln(1.0 + MAX_RELATIVE_IRRADIANCE)).coerceIn(0.0, 1.0)
    }

    /**
     * 星等 → **屏幕亮度**（0–1）：`brightnessOf(m)^DISPLAY_GAMMA`。
     *
     * ## 为什么要有这一步
     *
     * 加法混合下的屏幕亮度与"相对辐照度"不是线性关系：显示器的感知亮度约按
     * `亮度^(1/2.2)` 展开，而人眼在暗场里对 5–6 等星的阈值也远低于线性映射。
     * 物理值 6.5 等 = 0.019，乘进顶点色后等于"看不见"（实测：1× 档 218 颗星，
     * 截图里一片纯黑）。开方后 6.5 等 = 0.16、4 等 = 0.37、0 等 = 0.85：
     * 层次还在，但每一档都看得见。
     *
     * 这是**显示编码**，不是物理量：不要把它的输出写进任何辐照度比较。
     */
    fun displayIntensityOf(magnitude: Float): Double =
        brightnessOf(magnitude).pow(DISPLAY_GAMMA).coerceIn(0.0, 1.0)

    /**
     * 显示伽马（无量纲）：`0.45 ≈ 1/2.2`。
     *
     * 只影响"星等 → 顶点色"，不影响位置 / 半径 / 星等阈值，所以同一天区的
     * 恒星顺序与相对亮度关系保持不变（单调映射）。
     */
    const val DISPLAY_GAMMA: Double = 0.45

    /** 两个方向的角距（度）；零向量返回 180（当作"看不见"）。 */
    private fun angularDistanceDegrees(first: DoubleVec3, second: Vec3): Double {
        val a = first.normalized()
        if (a.lengthSquared() < 1e-12) return 180.0
        val b = DoubleVec3(second.x.toDouble(), second.y.toDouble(), second.z.toDouble()).normalized()
        if (b.lengthSquared() < 1e-12) return 180.0
        return Math.toDegrees(kotlin.math.acos(DoubleVec3.dot(a, b).coerceIn(-1.0, 1.0)))
    }

    /**
     * 结果指纹：量化轴（0.01°）与视场（1e-6 度）后与点数据混一次 FNV-1a。
     *
     * 只用于"要不要重建网格"；**不**参与任何画面判定（哈希碰撞最多多画一帧同样的内容）。
     */
    private fun signatureOf(
        observation: TelescopeObservation,
        spots: List<TelescopeSkySpot>,
        fullFrame: DoubleArray?,
    ): Long {
        var hash = FNV_OFFSET
        fun mix(value: Long) {
            hash = (hash xor value) * FNV_PRIME
        }
        val axis = observation.unitAxis
        mix((axis.x * AXIS_QUANTIZATION).toLong())
        mix((axis.y * AXIS_QUANTIZATION).toLong())
        mix((axis.z * AXIS_QUANTIZATION).toLong())
        mix((observation.fieldDegrees * 1_000_000.0).toLong())
        mix(spots.size.toLong())
        for (spot in spots) {
            mix((spot.x * 100_000.0).toLong())
            mix((spot.y * 100_000.0).toLong())
            mix((spot.radius * 100_000.0).toLong())
            mix((spot.red * 255.0).toLong())
            mix((spot.green * 255.0).toLong())
            mix((spot.blue * 255.0).toLong())
        }
        fullFrame?.let { color ->
            mix(1L shl 40)
            color.forEach { mix((it * 255.0).toLong()) }
        }
        return hash
    }

    /** 轴向量量化尺度：1e5 ⇒ 1e-5 的分辨率（约 2″，远小于任何视场档）。 */
    private const val AXIS_QUANTIZATION: Double = 100_000.0

    /** 单帧最多摆多少个光点（防止 30° 档在密集星区把网格撑爆）。 */
    const val MAX_SPOTS: Int = 900

    private const val FNV_OFFSET: Long = -3750763034362895579L // 0xcbf29ce484222325
    private const val FNV_PRIME: Long = 1099511628211L
}

/**
 * 以视线为轴的像面基底（右 / 上 / 前），把天球方向投到切平面上。
 *
 * @param right 像面右方向（单位向量，天球坐标）
 * @param up 像面上方向（单位向量，天球坐标）
 * @param forward 视线（单位向量，天球坐标）
 */
private class ImagePlaneBasis(
    private val right: DoubleVec3,
    private val up: DoubleVec3,
    private val forward: DoubleVec3,
) {
    /**
     * 投影一个天球方向到像面归一化坐标。
     *
     * @param direction 天球方向（不必单位化）
     * @param tanHalfField `tan(F/2)`：把切平面距离换算成"圆盘半径 = 1"的比例
     * @return `(x, y)`，落在圆盘外（半径 > 1）时返回 `null`
     */
    fun project(direction: Vec3, tanHalfField: Double): Pair<Double, Double>? {
        val unit =
            DoubleVec3(direction.x.toDouble(), direction.y.toDouble(), direction.z.toDouble()).normalized()
        if (unit.lengthSquared() < 1e-12) return null
        val depth = DoubleVec3.dot(unit, forward)
        if (depth <= 1e-6) return null
        val x = DoubleVec3.dot(unit, right) / depth / tanHalfField
        val y = DoubleVec3.dot(unit, up) / depth / tanHalfField
        if (x * x + y * y > 1.0 + EDGE_TOLERANCE) return null
        return x to y
    }

    companion object {
        /** 圆盘边缘容差：让"恰好在边缘"的光点画出来（少 1 个点比整圈缺一块更自然）。 */
        private const val EDGE_TOLERANCE: Double = 0.02

        /**
         * 由视线构造基底。
         *
         * 参考轴取 `+Y`（北天极），视线接近天极时改用 `+X` —— 与星点层
         * `StarPointMesh.buildStarQuadModel` 的取舍完全一致，避免叉乘退化。
         */
        fun of(axis: DoubleVec3): ImagePlaneBasis {
            val forward = axis.normalized().let { if (it.lengthSquared() > 1e-12) it else DoubleVec3(0.0, 0.0, -1.0) }
            val reference = if (abs(forward.y) > 0.99) DoubleVec3.AXIS_X else DoubleVec3.NORTH_POLE
            var right = DoubleVec3.cross(reference, forward)
            if (right.lengthSquared() < 1e-12) right = DoubleVec3.AXIS_X
            right = right.normalized()
            val up = DoubleVec3.cross(forward, right).normalized()
            return ImagePlaneBasis(right = right, up = up, forward = forward)
        }
    }
}
