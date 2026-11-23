package com.spacetraveler.navsphere

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.surface.EscapeConeGuide
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 导航球面上所有线条的**纯几何**：船头准星、逃逸圈虚线、船体姿态读数。
 *
 * ## 统一表示：单位球面上的"细带"
 *
 * 球面不画面，只画线。每条线（准星的一根臂、虚线的每一小段）都表示成
 * [SphereRibbon]：四个角点，坐标在**单位球**的船体局部坐标里
 * （`+X` 右、`+Y` 上、`−Z` 前，见 [FlightQuat] 的约定）。
 *
 * 适配层把 [SphereRibbon] 直接三角化成网格，实体按球半径缩放 ——
 * 角宽因此与半径无关（推导见 [NavSphereSpec.unitSphereWidth]）。
 *
 * ## 为什么分两个函数
 *
 * - 准星在**船体坐标**里是常量（永远在正前方），一次建好永不重建；
 * - 逃逸圈在**世界坐标**里是常量（永远背离最近天体），但玩家转向时
 *   它相对球面的位置会变。所以它按世界轴建网格、实体**不跟着船体转**，
 *   只在"轴变了 / 进出锥"时重建 —— 每帧重建 96 个四边形是纯浪费。
 */
object NavSphereGeometry {

    /** 一整圈的弧度：2π（写成字面量是为了能当 `const`，PI 不能直接参与 const 表达式）。 */
    private const val TWO_PI_FLOAT = 6.2831855f

    /** 粗判两个方向"几乎是同一个轴"的余弦阈值（≈1.15°）：小于它才值得重建虚线网格。 */
    private const val AXIS_SAME_COSINE = 0.9998f

    /** 退化方向兜底：调用方给了零向量时，宁可用正前方，也不要在球心生成 NaN 顶点。 */
    private val FALLBACK_AXIS = Vec3.FORWARD

    /**
     * 生成船头准星：**3/4 圆弧 + 四根内指刻度**（单位球、船体局部坐标）。
     *
     * ## 形状（2026-11-19 改型，负责人第 4 条 + 参考图）
     *
     * 1. **圆弧**：以船头（局部 `−Z`）为圆心、半径
     *    [NavSphereSpec.RETICLE_ARC_RADIUS_DEGREES]，跨 [NavSphereSpec.RETICLE_ARC_DEGREES]，
     *    缺口中心朝 [NavSphereSpec.RETICLE_ARC_GAP_CENTER_DEGREES]（右上角 45°）。
     * 2. **内指刻度**：[NavSphereSpec.RETICLE_TICK_AZIMUTHS_DEGREES] 的四个方向（上 / 右 / 下 / 左），
     *    各一根从弧内侧指向圆心的短直线（见 [reticleTickRibbons]）。
     *
     * 两者的**线宽与颜色完全相同**：宽度都取 [NavSphereSpec.RETICLE_LINE_DEGREES]，
     * 颜色由同一份材质给（[com.spacetraveler.navsphere.adapter.NavSphereRig] 的准星材质）。
     * 参考图里刻度是手绘的、有粗细色差 —— 需求要求实现时抹平这一点。
     *
     * 旧实现是四条中空短线（十字）：那组臂现在**不画**，但它的外沿仍决定圆弧半径
     * （直径取旧十字直径的 1/2），见 [NavSphereSpec.LEGACY_CROSSHAIR_OUTER_DEGREES]。
     *
     * ## 为什么按"方位角"而不是四条轴
     *
     * 圆弧上的点不再落在任何一条正交轴上，所以逐点按极角 + 方位角构造方向；
     * 相邻两点之间复用 [ribbonBetween] 得到一条等宽细带，角宽规律与逃逸圈同一套
     * （推导见 [NavSphereSpec.unitSphereWidth]）。
     *
     * @return 圆弧 [NavSphereSpec.RETICLE_ARC_SEGMENTS] 条 + 刻度 [NavSphereSpec.RETICLE_TICK_COUNT] 条
     *   （圆弧逆时针，缺口处断开；刻度按方位表顺序）
     */
    fun reticleRibbons(): List<SphereRibbon> =
        reticleArcRibbons() + reticleTickRibbons()

    /**
     * 准星圆弧那 270° 的细带（逆时针，缺口处断开）。
     *
     * `internal` 不是为了隐藏 API，而是为了让单测能**只**检查圆弧：
     * [reticleRibbons] 把圆弧与刻度拼在一起，混着测会把"缺口在哪"算偏。
     *
     * @return [NavSphereSpec.RETICLE_ARC_SEGMENTS] 条细带
     */
    internal fun reticleArcRibbons(): List<SphereRibbon> {
        val segments = NavSphereSpec.RETICLE_ARC_SEGMENTS.coerceAtLeast(4)
        val halfWidth = NavSphereSpec.unitSphereWidth(NavSphereSpec.RETICLE_LINE_DEGREES) * 0.5f
        val polarRad = toRadians(NavSphereSpec.RETICLE_ARC_RADIUS_DEGREES)
        val spanRad = toRadians(NavSphereSpec.RETICLE_ARC_DEGREES)
        val gapCenterRad = toRadians(NavSphereSpec.RETICLE_ARC_GAP_CENTER_DEGREES)
        // 从缺口的一侧起算，再走满 span：末点与起点之间正好留下 (360° − span) 的缺口，
        // 且缺口以 `gapCenterRad` 为中点
        val startRad = gapCenterRad + (TWO_PI_FLOAT - spanRad) * 0.5f
        val ribbons = ArrayList<SphereRibbon>(segments)
        for (index in 0 until segments) {
            val firstAzimuth = startRad + spanRad * index.toFloat() / segments.toFloat()
            val secondAzimuth = startRad + spanRad * (index + 1).toFloat() / segments.toFloat()
            val first = arcDirection(polarRad, firstAzimuth)
            val second = arcDirection(polarRad, secondAzimuth)
            // 缺口的两个端点之间不生成细带：`ribbonBetween` 会把它连成一条弦，把 3/4 填成整圈
            ribbonBetween(first, second, halfWidth)?.let { ribbons.add(it) }
        }
        return ribbons
    }

    /**
     * 准星的四根**内指刻度**（径向短线，上 / 右 / 下 / 左）。
     *
     * ## 为什么不能用 [ribbonBetween]
     *
     * 那个函数取 `中点 × 弦方向` 当宽度方向；径向短线的"弦"也指向圆心，
     * 两者几乎平行 ⇒ 叉积退化成零向量，会返回 `null`（刻度全丢）。
     * 这里改为沿**方位角的切向**偏移：切线天然垂直于径向，球面上的线宽因此不被拉伸。
     *
     * ## 宽度必须与圆弧相同
     *
     * 半宽同样取 [NavSphereSpec.RETICLE_LINE_DEGREES] 的弦长一半。刻度与圆弧都在半径
     * 1.1°–1.6° 之间，顶点到眼睛的距离几乎相同，所以同样的三维宽度就是同样的视觉粗细
     * —— 需求"弧与刻度颜色、粗细相同"正是靠这一条成立的。
     *
     * @return 每个方位一条四边形细带（共 [NavSphereSpec.RETICLE_TICK_COUNT] 条）
     */
    internal fun reticleTickRibbons(): List<SphereRibbon> {
        val halfWidth = NavSphereSpec.unitSphereWidth(NavSphereSpec.RETICLE_LINE_DEGREES) * 0.5f
        val outerPolar = NavSphereSpec.RETICLE_ARC_RADIUS_DEGREES - NavSphereSpec.RETICLE_TICK_GAP_DEGREES
        val innerPolar =
            (outerPolar - NavSphereSpec.RETICLE_TICK_LENGTH_DEGREES)
                .coerceAtLeast(NavSphereSpec.RETICLE_LINE_DEGREES)
        return NavSphereSpec.RETICLE_TICK_AZIMUTHS_DEGREES.map { azimuthDegrees ->
            val azimuthRad = toRadians(azimuthDegrees)
            val outer = arcDirection(toRadians(outerPolar), azimuthRad)
            val inner = arcDirection(toRadians(innerPolar), azimuthRad)
            // 方位角的切向（单位向量）：arcDirection 对 azimuth 的导数方向
            val side = (-Vec3.UP * sin(azimuthRad) + Vec3.RIGHT * cos(azimuthRad)).normalized()
            val offset = side * halfWidth
            SphereRibbon(listOf(outer + offset, outer - offset, inner - offset, inner + offset))
        }
    }

    /** 单位球上"极角 [polarRad]、方位角 [azimuthRad]"的方向（船体局部坐标，0 = 上、+90 = 右）。 */
    private fun arcDirection(polarRad: Float, azimuthRad: Float): Vec3 {
        val side = Vec3.UP * cos(azimuthRad) + Vec3(1f, 0f, 0f) * sin(azimuthRad)
        return (Vec3.FORWARD * cos(polarRad) + side * sin(polarRad)).normalized()
    }

    /**
     * 生成逃逸圈虚线（单位球、**世界坐标**）。
     *
     * 圆的定义与天球上那条虚线完全一致（同一套虚实节奏常量，见 [EscapeConeGuide]）：
     * 轴 = 背离最近天体的方向，半角 = `SurfaceProximity.ESCAPE_CONE_HALF_ANGLE_RAD`。
     * 差别只在**画在哪**：这里画在以飞船为球心的导航球面上。
     *
     * @param axis 圆轴（世界坐标，Stage；不必单位化）
     * @param halfAngleDegrees 圆半角（度）
     * @param segments 整圈采样段数；会被向下取整到虚实周期的整数倍，避免最后一段被截短
     * @return 虚线小段（每段一条细带）；轴退化时返回空表（不画，而不是画歪）
     */
    fun ringRibbons(
        axis: Vec3,
        halfAngleDegrees: Float,
        segments: Int = NavSphereSpec.RING_SEGMENTS,
    ): List<SphereRibbon> {
        val forward = axis.normalized().let { if (it.lengthSquared() < 0.5f) FALLBACK_AXIS else it }
        if (forward.lengthSquared() < 0.5f) return emptyList()
        val right = perpendicularOnSphere(forward)
        val up = Vec3.cross(forward, right).normalized()
        val offsetRad = toRadians(halfAngleDegrees)
        val cosOffset = cos(offsetRad)
        val sinOffset = sin(offsetRad)
        val period = EscapeConeGuide.DASH_SEGMENTS + EscapeConeGuide.GAP_SEGMENTS
        // 取整到周期：`usable` 是周期的整数倍，最后一个周期的 `k + 1` 也能安全取到端点
        val usable = (segments.coerceAtLeast(8) / period) * period
        if (usable <= 0) return emptyList()
        val halfWidth = NavSphereSpec.unitSphereWidth(NavSphereSpec.RING_LINE_DEGREES) * 0.5f
        val ribbons = ArrayList<SphereRibbon>(usable / period * EscapeConeGuide.DASH_SEGMENTS)
        for (base in 0 until usable step period) {
            // 每个周期在 `base … base+DASH_SEGMENTS-1` 上各出一条细带，即"开 2 段、空 2 段"。
            //
            // 2026-11-04 审查（BUG-0029）：这里原来写 `0 until DASH_SEGMENTS - 1`，注释给的理由是
            // "`i + 1` 可能跨出表尾" —— 但 `k + 1 ≤ DASH_SEGMENTS < period`，永远不会跨出周期，
            // 那个 `- 1` 纯粹把一段吃掉，实:空 变成 1:3，与天球上那条 2:2 的虚线节奏不一致。
            for (k in 0 until EscapeConeGuide.DASH_SEGMENTS) {
                val first = ringDirection(forward, right, up, cosOffset, sinOffset, base + k, usable)
                val second = ringDirection(forward, right, up, cosOffset, sinOffset, base + k + 1, usable)
                ribbonBetween(first, second, halfWidth)?.let { ribbons.add(it) }
            }
        }
        return ribbons
    }

    /**
     * 虚线段数（与 [ringRibbons] 的返回值一一对应；日志 / 断言用）。
     *
     * 必须与 [ringRibbons] 用**同一个**每周期段数：两边各写一份 `DASH_SEGMENTS - 1`
     * 会让"数量等于期望"的断言永远为真，锁不住漏画（BUG-0029）。
     */
    fun ringRibbonCount(segments: Int = NavSphereSpec.RING_SEGMENTS): Int {
        val period = EscapeConeGuide.DASH_SEGMENTS + EscapeConeGuide.GAP_SEGMENTS
        val usable = (segments.coerceAtLeast(8) / period) * period
        return usable / period * EscapeConeGuide.DASH_SEGMENTS
    }

    /**
     * 船头方向是否已经落进逃逸圈内（即"船头对准了可升档的方向"）。
     *
     * 与飞行动力学的锥判定同一条判据（方向夹角 ≤ 半角），但这里**只用于显示**
     * （准星 / 圈高亮），不参与任何可以升档的决策 —— 那个判据在 `SurfaceProximity`。
     *
     * @param shipForward 船头方向（世界坐标）
     * @param axis 逃逸圈轴（世界坐标）
     * @param halfAngleDegrees 圈半角（度）
     */
    fun isAimedAtRing(shipForward: Vec3, axis: Vec3, halfAngleDegrees: Float): Boolean {
        val a = shipForward.normalized()
        val b = axis.normalized()
        if (a.lengthSquared() < 0.5f || b.lengthSquared() < 0.5f) return false
        val limit = cos(toRadians(halfAngleDegrees.coerceAtLeast(0f)))
        return Vec3.dot(a, b) >= limit
    }

    /**
     * 两个轴是否"基本没变"（判定要不要重建虚线网格）。
     *
     * 浮点抖动不该触发重建：虚线网格每秒重建 60 次会白白吃主线程。
     *
     * @param previous 上一次建网格用的轴
     * @param current 本帧的轴
     */
    fun axisUnchanged(previous: Vec3, current: Vec3): Boolean {
        val a = previous.normalized()
        val b = current.normalized()
        if (a.lengthSquared() < 0.5f || b.lengthSquared() < 0.5f) return false
        return Vec3.dot(a, b) >= AXIS_SAME_COSINE
    }

    /**
     * 从姿态里读出**给人看**的三轴角度（度）：方位角 / 俯仰 / 滚转。
     *
     * 这三者是"相对世界"的读数，不是严格的 Tait-Bryan 分解：
     * - 方位角：船头在水平面上的方位，`0` = Stage 正前方（`−Z`），`+90` = 右手边；
     * - 俯仰：船头抬起的角度，`+` = 抬头；
     * - 滚转：船体 +Y 相对"世界竖直在船头垂直面上的投影"的转角，
     *   与 [FlightQuat.fromLocalEuler] 的 `rollRadians` **同号**（调试指令可原样回填）。
     *
     * 船头接近竖直（±Y）时"世界向上"的投影退化，改用世界正前方兜底，
     * 保证任何姿态都能给出一个连续读数。
     *
     * @param attitude 船体姿态（局部 → 世界）
     */
    fun shipEulerDegrees(attitude: FlightQuat): ShipEulerDegrees {
        val forward = attitude.rotate(Vec3.FORWARD).normalized()
        if (forward.lengthSquared() < 0.5f) return ShipEulerDegrees(0f, 0f, 0f)
        val up = attitude.rotate(Vec3.UP).normalized()
        val azimuth = toDegrees(atan2(forward.x.toDouble(), (-forward.z).toDouble()))
        val pitch = toDegrees(asin(forward.y.coerceIn(-1f, 1f).toDouble()))
        val referenceUp =
            referenceUpFor(forward) ?: return ShipEulerDegrees(azimuth, pitch, 0f)
        val referenceRight = Vec3.cross(forward, referenceUp).normalized()
        val projectedUp = (up - forward * Vec3.dot(up, forward)).normalized()
        if (projectedUp.lengthSquared() < 0.5f) return ShipEulerDegrees(azimuth, pitch, 0f)
        val roll =
            toDegrees(
                atan2(
                    -Vec3.dot(projectedUp, referenceRight).toDouble(),
                    Vec3.dot(projectedUp, referenceUp).toDouble(),
                ),
            )
        return ShipEulerDegrees(azimuth, pitch, roll)
    }

    /**
     * 由"方位角 / 俯仰 / 滚转"构造姿态（与 [shipEulerDegrees] 互逆）。
     *
     * 调试指令用：`nav anchor rot <方位> <俯仰> <滚转>` 说的就是这套角度。
     * **方位角取反**再交给 [FlightQuat.fromLocalEuler]：那里的 `yawRadians` 正向绕 +Y，
     * 而绕 +Y 正转会把船头从 `−Z` 转向 `−X`（左手边），与本层"方位角 +90 = 右手边"相反。
     *
     * @param azimuthDegrees 方位角（度，0 = 正前方，+90 = 右手边）
     * @param pitchDegrees 俯仰（度，正 = 抬头）
     * @param rollDegrees 滚转（度，正负与 [shipEulerDegrees] 的读数一致）
     */
    fun attitudeFromEulerDegrees(
        azimuthDegrees: Float,
        pitchDegrees: Float,
        rollDegrees: Float,
    ): FlightQuat =
        FlightQuat.fromLocalEuler(
            yawRadians = -toRadians(azimuthDegrees),
            pitchRadians = toRadians(pitchDegrees),
            rollRadians = toRadians(rollDegrees),
        )

    /**
     * 顺着 `forward × axis` 的弧，从船头方向量到 [axis] 的角度（度，0..180）。
     *
     * 状态行用它回答"还差多少度转进逃逸圈"，比只给"锥内 / 锥外"更好判断下一步。
     */
    fun angleBetweenDegrees(a: Vec3, b: Vec3): Float {
        val ua = a.normalized()
        val ub = b.normalized()
        if (ua.lengthSquared() < 0.5f || ub.lengthSquared() < 0.5f) return 0f
        return toDegrees(acos(Vec3.dot(ua, ub).coerceIn(-1f, 1f).toDouble()))
    }

    // ---- 内部 ----

    /** 圆周上第 [index] 个采样方向（世界坐标）。 */
    private fun ringDirection(
        forward: Vec3,
        right: Vec3,
        up: Vec3,
        cosOffset: Float,
        sinOffset: Float,
        index: Int,
        total: Int,
    ): Vec3 {
        val azimuth = index.toFloat() / total.toFloat() * (PI * 2.0).toFloat()
        return ((forward * cosOffset) +
            (right * (sinOffset * cos(azimuth))) +
            (up * (sinOffset * sin(azimuth)))).normalized()
    }

    /**
     * 两点之间的一条细带（四个角点，逆时针）。
     *
     * 宽度方向取 `中点 × 弦方向`：它同时垂直于半径和弦，正好是"球面上的横向"，
     * 所以线宽在任何方位上都不被拉伸。
     */
    private fun ribbonBetween(start: Vec3, end: Vec3, halfWidth: Float): SphereRibbon? {
        val mid = (start + end).normalized()
        val tangent = end - start
        if (tangent.lengthSquared() < 1e-12f) return null
        val side = Vec3.cross(mid, tangent).normalized()
        if (side.lengthSquared() < 0.5f) return null
        val offset = side * halfWidth
        return SphereRibbon(listOf(start + offset, start - offset, end - offset, end + offset))
    }

    /** 与 [forward] 垂直的参考上方向；正前方竖直朝上 / 下时返回 `null`（几何退化）。 */
    private fun referenceUpFor(forward: Vec3): Vec3? {
        val fromWorldUp = Vec3.UP - forward * Vec3.dot(Vec3.UP, forward)
        if (fromWorldUp.lengthSquared() > 1e-4f) return fromWorldUp.normalized()
        val fromForward = Vec3.FORWARD - forward * Vec3.dot(Vec3.FORWARD, forward)
        if (fromForward.lengthSquared() > 1e-4f) return fromForward.normalized()
        return null
    }

    /** 与 [axis] 垂直的单位方向（取 Y 轴叉乘，退化时换 X 轴）。 */
    private fun perpendicularOnSphere(axis: Vec3): Vec3 {
        val fromY = Vec3.cross(Vec3.UP, axis).normalized()
        if (fromY.lengthSquared() > 0.5f) return fromY
        return Vec3.cross(Vec3(1f, 0f, 0f), axis).normalized()
    }

    private fun toRadians(degrees: Float): Float = (degrees * PI / 180.0).toFloat()

    private fun toDegrees(radians: Double): Float = (radians * 180.0 / PI).toFloat()
}

/**
 * 球面上的一条细带（单位球坐标）。
 *
 * 四个角点按**绕行顺序**给出（`片0-1-2` + `片0-2-3` 组成两个三角形），
 * 因此三角化时不需要再判环绕方向。
 *
 * @property corners 四个角点（单位球面附近，长度 ≈ 1）
 */
data class SphereRibbon(val corners: List<Vec3>)

/**
 * 船体姿态的**人读**三轴角度（度）。
 *
 * @property azimuthDegrees 方位角（0 = 正前方，+90 = 右手边，范围 −180..180）
 * @property pitchDegrees 俯仰（正 = 抬头，范围 −90..90）
 * @property rollDegrees 滚转（与 `FlightQuat.fromLocalEuler` 的 roll 同号）
 */
data class ShipEulerDegrees(
    val azimuthDegrees: Float,
    val pitchDegrees: Float,
    val rollDegrees: Float,
)
