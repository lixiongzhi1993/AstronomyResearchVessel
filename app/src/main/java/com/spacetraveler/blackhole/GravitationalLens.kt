package com.spacetraveler.blackhole

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * 背景星点绕过黑洞的**引力透镜偏折**（纯几何，不依赖任何 SDK 类型）。
 *
 * ## 它解决什么
 *
 * 用户 2026-11-26 反馈：黑洞只有阴影 + 吸积盘，**周围的环境（星空）没有扭曲**，
 * 看起来像"一张贴在星空上的黑圆片"。真实黑洞会把背后的星空推开并在阴影外侧
 * 压出一圈爱因斯坦环 —— 这一层就是把那个现象落到星点位置上。
 *
 * ## 为什么只动星点、不动吸积盘
 *
 * 吸积盘是**前景**（离黑洞几个到几十个史瓦西半径），它的光不经过强引力区，
 * 本来就不该被透镜化；被扭曲的是**背景**（恒星、银河带）。
 * 所以偏折只作用在星点网格上，盘仍由 `BlackHoleImage` 的测地线烘出来。
 *
 * ## 映射（点透镜 + 强场修正）
 *
 * 点质量透镜的标准透镜方程（角量）：`β = θ − θ_E²/θ`，
 * 其中 `β` = 源的真实角距、`θ` = 像的角距、`θ_E` = 爱因斯坦半径。
 * 取主像（阴影外侧那一支）：
 *
 * ```
 * θ₊ = (β + √(β² + 4θ_E²)) / 2
 * ```
 *
 * 于是 `β ≪ θ_E` 的星（藏在黑洞正后方那一批）被推到 `θ_E` 附近**堆成一圈**
 * —— 这就是爱因斯坦环；`β ≫ θ_E` 的星位移按 `θ_E²/β` 衰减，
 * 60° 处仍有几度的可见扭曲，正好是"周围环境被拽向黑洞"的观感。
 *
 * ## 阴影与像的关系（**容易搞反**）
 *
 * 主像解 `θ₊ ≥ θ_E` 恒成立，而本项目取 `θ_E = 1.45 × θ_sh > θ_sh`，
 * 所以主像**永远在阴影外侧**。落在阴影角径内的源不是"看不见"，
 * 而是从阴影边缘的环里透出来 —— 真实黑洞背后的星空正是这样出现的。
 * （次像 `θ₋ < 0` 落在中心另一侧、且在阴影内，本项目不画。）
 *
 * ## 为什么 `θ_E` 是**显示参数**而不是从质量算出来的
 *
 * 严格算，`θ_E² = 4GM/c² · D_ls/(D_l·D_s)`；本项目的背景星在**天球上**（`D_s = ∞`），
 * 于是 `θ_E² = 2R_s/D_l`，与阴影半角 `θ_sh = 3√3/2 · R_s/D_l` 之比固定为
 * `θ_E/θ_sh = √(2/(3√3/2)) ≈ 0.877` —— **爱因斯坦环落在阴影里面，根本看不见**。
 * 真实可见的是光子环（绕行 1 圈以上的光），要逐星跑测地线才能算。
 *
 * 所以这里把 `θ_E = `[EINSTEIN_OVER_SHADOW]` × θ_sh` 当作**显示比例**：
 * 环落在阴影外侧、肉眼能看见，且环外区域的位置与真实弱场偏折同阶。
 * 这条取舍是"看得见的近似"，不是精确解 —— 写在这里，免得下次被当成物理真值引用。
 *
 * ## 亮度
 *
 * 像的放大率（点透镜主像）：`μ₊ = (u²+2)/(2u√(u²+4)) + 1/2`，`u = β/θ_E`。
 * 环上的星因此亮 1.5–5 倍（被拉成弧），与"爱因斯坦环更亮"的观感一致；
 * 上限夹在 [MAX_MAGNIFICATION]，避免 `β → 0` 时出现一个刺眼的白点。
 */
class GravitationalLens private constructor(
    /** 透镜中心的天球方向（单位向量，天球坐标）。 */
    private val centerX: Double,
    private val centerY: Double,
    private val centerZ: Double,
    /**
     * 阴影半角（弧度）：黑洞圆面的可见半径。主像永远在它外侧（见类注释），
     * 它的用途是**显示**（阴影球半径）与日志读数，不是"丢弃源"的判据。
     */
    val shadowHalfAngleRad: Double,
    /** 爱因斯坦半径（弧度）：源被推到这一圈附近堆成环。 */
    val einsteinHalfAngleRad: Double,
) {

    /**
     * 与中心方向垂直的**稳定**单位向量：只在 β ≈ 0 的退化分支用。
     *
     * 为什么需要它：源正对中心时"源→中心"的大圆方向不存在，若直接落到中心方向，
     * 那颗星会出现在阴影正中（被黑球挡住，白丢一颗）。这里给一条固定垂线，
     * 把它放到环上 —— 与其它星在环上合并成一圈。
     */
    private val ringAxisX: Double
    private val ringAxisY: Double
    private val ringAxisZ: Double

    init {
        // 参考轴取 Y 或 Z 中与中心夹角更大的那条，避免叉乘退化
        val useY = kotlin.math.abs(centerY) < 0.9
        val refX = if (useY) 0.0 else 1.0
        val refY = if (useY) 1.0 else 0.0
        val ax = refY * centerZ
        val ay = -refX * centerZ
        val az = refX * centerY - refY * centerX
        val length = sqrt(ax * ax + ay * ay + az * az)
        if (length < MIN_SINE) {
            ringAxisX = 0.0
            ringAxisY = 0.0
            ringAxisZ = 1.0
        } else {
            ringAxisX = ax / length
            ringAxisY = ay / length
            ringAxisZ = az / length
        }
    }

    /**
     * 把一个源方向映射成**主像**的方向（阴影外侧那一支）。
     *
     * 结果写进 [out]：`[0..2]` 是像的单位方向，`[3]` 是亮度放大率。
     * 方向只在"源→像"的大圆上往外移，所以像与源、中心三者在同一大圆上 ——
     * 星点不会被拧到侧面去（那是把透镜当成了旋涡）。
     *
     * ## 阴影**不**吞掉源（重要）
     *
     * 主像的角距 `θ₊ ≥ θ_E` 恒成立，而本项目取 `θ_E = 1.45 × θ_sh > θ_sh`，
     * 所以主像**永远落在阴影外侧**：落在阴影角径内的源不是"看不见"，
     * 而是被推到环上（真实黑洞背后的星空正是这样从环里透出来的）。
     * 只有次像（`θ₋ < 0`，在中心另一侧）会落进阴影，本项目不画次像。
     *
     * @param x/y/z 源方向（单位向量，天球坐标）
     * @param out 长度 ≥ 4 的输出数组（复用，避免每个顶点分配）
     * @return 恒为 `true`（保留返回值是为了让"将来真有被吞的情况"不必改签名）
     */
    fun imageOf(x: Double, y: Double, z: Double, out: DoubleArray): Boolean {
        require(out.size >= 4) { "输出数组至少 4 个元素，收到 ${out.size}" }
        val cosBeta = (x * centerX + y * centerY + z * centerZ).coerceIn(-1.0, 1.0)
        // 角距用 acos：星点建一次网格就固定下来，这里是**离线**成本（1638 颗 × 一次）
        val beta = acos(cosBeta)

        val einsteinSquared = einsteinHalfAngleRad * einsteinHalfAngleRad
        val theta = 0.5 * (beta + sqrt(beta * beta + 4.0 * einsteinSquared))
        // 放大率：u = β/θ_E（θ_E = 0 时透镜退化成"没有透镜"）
        val magnification =
            if (einsteinHalfAngleRad <= 0.0) {
                1.0
            } else {
                val u = beta / einsteinHalfAngleRad
                val mu = (u * u + 2.0) / (2.0 * u * sqrt(u * u + 4.0)) + 0.5
                mu.coerceIn(1.0, MAX_MAGNIFICATION)
            }

        // 把源方向沿着"源 → 中心"的大圆**继续往外**推到角距 θ（不是朝中心推）：
        // out = (sin θ · u + sin(β − θ) · c) / sin β
        // 检验：out·c = cos θ（β = 10°、θ = 20° 时得 0.941 = cos 20°）
        val excess = theta - beta
        if (excess <= 1e-12) {
            out[0] = x
            out[1] = y
            out[2] = z
            out[3] = magnification
            return true
        }
        val sinBeta = kotlin.math.sin(beta)
        if (sinBeta < MIN_SINE) {
            // β ≈ 0（源几乎正对中心）：大圆方向退化成"任意方向"，沿一条稳定的垂线
            // 放到环上。点采样下这是 0 测度事件，但要保证不会出现 NaN 顶点
            out[0] = centerX * kotlin.math.cos(einsteinHalfAngleRad) + ringAxisX * kotlin.math.sin(einsteinHalfAngleRad)
            out[1] = centerY * kotlin.math.cos(einsteinHalfAngleRad) + ringAxisY * kotlin.math.sin(einsteinHalfAngleRad)
            out[2] = centerZ * kotlin.math.cos(einsteinHalfAngleRad) + ringAxisZ * kotlin.math.sin(einsteinHalfAngleRad)
            out[3] = magnification
            return true
        }
        val weightSource = kotlin.math.sin(theta) / sinBeta
        val weightCenter = kotlin.math.sin(beta - theta) / sinBeta
        var movedX = x * weightSource + centerX * weightCenter
        var movedY = y * weightSource + centerY * weightCenter
        var movedZ = z * weightSource + centerZ * weightCenter
        val length = sqrt(movedX * movedX + movedY * movedY + movedZ * movedZ)
        if (length < MIN_SINE) {
            out[0] = centerX
            out[1] = centerY
            out[2] = centerZ
            out[3] = magnification
            return true
        }
        movedX /= length
        movedY /= length
        movedZ /= length
        out[0] = movedX
        out[1] = movedY
        out[2] = movedZ
        out[3] = magnification
        return true
    }

    /**
     * 连续背景使用主像方程的平滑版本。轴心保留有限斜率，避免一片连续三角形被撕到环上。
     * 在环外逐渐回到原位，背向视线逐位不变。输入是原始天球顶点，始终从它算，避免累积漂移。
     */
    internal fun warpPositions(source: FloatArray, out: FloatArray) {
        require(source.size == out.size && source.size % 3 == 0 && source !== out)
        source.copyInto(out)
        var i = 0
        while (i < source.size) {
            val x = source[i].toDouble()
            val y = source[i + 1].toDouble()
            val z = source[i + 2].toDouble()
            val radius = sqrt(x * x + y * y + z * z)
            val dot = (x * centerX + y * centerY + z * centerZ) / radius
            if (dot > minDot && dot < 1.0 && radius > 0.0) {
                val beta = acos(dot)
                val bend = deflection(beta)
                val along = kotlin.math.sin(bend) / sqrt(1.0 - dot * dot)
                val scale = kotlin.math.cos(bend) + dot * along
                val away = radius * along
                out[i] = (x * scale - centerX * away).toFloat()
                out[i + 1] = (y * scale - centerY * away).toFloat()
                out[i + 2] = (z * scale - centerZ * away).toFloat()
            }
            i += 3
        }
    }

    private val ring = minOf(einsteinHalfAngleRad, shadowHalfAngleRad + 0.24)
    private val limit = minOf(4.5 * ring, Math.PI)
    internal val minDot = kotlin.math.cos(limit)
    private val core = ring * 0.24
    private val strength = 4.0 * ring * ring
    internal val axis = DoubleVec3(centerX, centerY, centerZ)

    /** 连续天图与离散星心必须弯过相同的角度，远端一阶连续地回到原位。 */
    internal fun deflection(beta: Double): Double {
        if (beta >= limit) return 0.0
        val u = beta / limit
        val fade = 1.0 - u * u * (3.0 - 2.0 * u)
        return 0.5 * (sqrt(beta * beta + strength) - beta) *
            fade * (beta / sqrt(beta * beta + core * core))
    }

    /**
     * 两个透镜是否**足够等价**（不必重建星点网格）：方向 2°、角径 10% 以内视为同一个。
     *
     * 为什么带容差：上游（`setStarApproachProgress`）每帧都会拿当下的中心天体方向 / 角径
     * 调一次，逐位比较会让"星际超巡时天体方向漂 0.01°"触发整层星点重建。
     * 容差比人眼能看出环位置变化的量（约 2°）小一档，所以不会漏掉真正的变化。
     *
     * @param other 另一个透镜（`null` = 没有透镜）
     */
    fun matches(other: GravitationalLens?): Boolean {
        if (other == null) return false
        val dot =
            (centerX * other.centerX + centerY * other.centerY + centerZ * other.centerZ)
                .coerceIn(-1.0, 1.0)
        if (dot < DIRECTION_MATCH_COS) return false
        val bigger = maxOf(shadowHalfAngleRad, other.shadowHalfAngleRad)
        return kotlin.math.abs(shadowHalfAngleRad - other.shadowHalfAngleRad) <=
            bigger * ANGLE_MATCH_RATIO
    }

    /** 把同一黑洞的光轴转到弥散天图或程序星场的局部坐标，角半径保持不变。 */
    internal fun inLayer(layerToSky: FlightQuat): GravitationalLens {
        if (layerToSky == FlightQuat.IDENTITY) return this
        val local = layerToSky.conjugate().rotate(Vec3(centerX.toFloat(), centerY.toFloat(), centerZ.toFloat()))
        return requireNotNull(of(DoubleVec3(local.x.toDouble(), local.y.toDouble(), local.z.toDouble()), shadowHalfAngleRad))
    }

    companion object {

        /**
         * 爱因斯坦半径相对阴影半径的比例：**1.45**。
         *
         * 依据：真实弱场的比值 0.877（环在阴影里，看不见，见类注释），
         * 取 1.45 让环落在阴影外侧约 45% 处 —— 舷窗里阴影半角 10°–30° 时，
         * 环在 14.5°–43.5°，正好压在"阴影外一圈"，不会被阴影吃掉也不会远到看不见。
         * 调到 1.2 以下环会贴进阴影边缘（只剩一圈细线，看不出是环）；
         * 调到 2.0 以上环离阴影太远，观感变成"外圈多了一圈星"。
         */
        const val EINSTEIN_OVER_SHADOW = 1.45

        /** 放大率上限：`β → θ_sh` 时 μ₊ 会发散，夹住避免一个过曝白点。 */
        const val MAX_MAGNIFICATION = 5.0

        /** 阴影半角下限（弧度）：比这更小的黑洞在舷窗里只有几个像素，透镜化没意义。 */
        const val MIN_SHADOW_HALF_ANGLE_RAD = 1e-6

        /** 正弦值下限：大圆方向退化时的判据（双精度下 1e-9 足够）。 */
        private const val MIN_SINE = 1e-9

        /**
         * 方向判等用的余弦阈：`cos 2° ≈ 0.999391`。
         *
         * 2° 的依据是"爱因斯坦环的位置在舷窗里挪 2° 已经看得出来"（窗面视场约 12°），
         * 比它更小的漂移不需要重建。
         */
        private const val DIRECTION_MATCH_COS = 0.999391

        /** 角径判等的相对容差：10%（14° 阴影 ≈ 1.4°，环位置挪动不到 2°）。 */
        private const val ANGLE_MATCH_RATIO = 0.10

        /**
         * 建一个透镜；参数非法时返回 `null`（调用方退回"不透镜"，绝不画错位星空）。
         *
         * @param center 黑洞在天球坐标下的方向（任意长度，内部归一化）
         * @param shadowHalfAngleRad 阴影半角（弧度，> 0）
         */
        fun of(center: DoubleVec3, shadowHalfAngleRad: Double): GravitationalLens? {
            if (!shadowHalfAngleRad.isFinite()) return null
            if (shadowHalfAngleRad < MIN_SHADOW_HALF_ANGLE_RAD) return null
            if (!center.x.isFinite() || !center.y.isFinite() || !center.z.isFinite()) return null
            val length = sqrt(center.x * center.x + center.y * center.y + center.z * center.z)
            if (length < MIN_SINE) return null
            return GravitationalLens(
                centerX = center.x / length,
                centerY = center.y / length,
                centerZ = center.z / length,
                shadowHalfAngleRad = shadowHalfAngleRad,
                einsteinHalfAngleRad = shadowHalfAngleRad * EINSTEIN_OVER_SHADOW,
            )
        }
    }
}
