package com.spacetraveler.companion

import com.spacetraveler.math.Vec3
import com.spacetraveler.room.HorizontalSurface

/**
 * 蜂鸟与房间水平面之间的几何（**纯函数**，零 SDK，JVM 可测）。
 *
 * ## 它回答的三个问题
 *
 * 1. **放哪**：把"眼前一点"投影到房间里真实存在的水平面上，并夹在面内（`snapToSurface`）；
 * 2. **能不能落**：一个世界点是否真的贴在某个水平面上（花是否"放平整了"的判据）；
 * 3. **去哪逛**：航点由种子决定、落在面内、离开眼睛一段距离（`waypoint`）。
 *
 * 巡视时另用 [CompanionAirspace] 检查实际三角网格、墙和船内物体。
 *
 * 坐标系一律 **Stage**，长度米。
 */
object CompanionRoam {

    /**
     * 把一个世界点投影到给定的水平面（保留水平位置，取平面高度）。
     *
     * @param pointM 想放的点（米，Stage；Y 不参与，落在哪一层由面决定）
     * @param surface 目标水平面；`null` 时返回 `null`
     * @param marginM 距离面边缘至少留多少（米）：花盆边缘悬空会被判成"没放平"
     * @return 面上（含边距）的点；`null` = 面太小，留不出这个边距
     */
    fun snapToSurface(pointM: Vec3, surface: HorizontalSurface?, marginM: Float = 0f): Vec3? {
        if (surface == null) return null
        val usableHalfWidth = surface.halfWidth - marginM
        val usableHalfDepth = surface.halfHeight - marginM
        if (usableHalfWidth <= 0f || usableHalfDepth <= 0f) return null
        val delta = Vec3(pointM.x - surface.center.x, 0f, pointM.z - surface.center.z)
        val alongRight = Vec3.dot(delta, surface.rightAxis).coerceIn(-usableHalfWidth, usableHalfWidth)
        val alongUp = Vec3.dot(delta, surface.upAxis).coerceIn(-usableHalfDepth, usableHalfDepth)
        return surface.center + surface.rightAxis * alongRight + surface.upAxis * alongUp
    }

    /**
     * 找出离给定点最近的水平面，并把点吸附上去。
     *
     * @param pointM 世界点（米，Stage）
     * @param surfaces 房间里的水平面（地板 / 天花板）
     * @param marginM 边缘留白（米）
     * @return 吸附点；`null` = 没有可用面
     */
    fun snapToNearestSurface(
        pointM: Vec3,
        surfaces: List<HorizontalSurface>,
        marginM: Float = 0f,
    ): Vec3? =
        surfaces
            .mapNotNull { surface -> snapToSurface(pointM, surface, marginM)?.let { it to it.distanceTo(pointM) } }
            .minByOrNull { it.second }
            ?.first

    /**
     * 放**道具**时用的吸附：只认眼睛**下方**的平面（地板 / 桌面），再取最近的一块。
     *
     * ## 为什么不能直接用 [snapToNearestSurface]
     *
     * 房间扫描在 2026-12-11 模拟器上给出 `FLOOR@0.39 m` 与 `CEILING@3.69 m` 两块水平面。
     * 只按"离目标点最近"选面时，眼睛 + 1 m 的那个点在某些头姿下离天花板更近，
     * 结果是**花被放到天花板上**（实测日志：`天星花蜜已取出 @ (0.00, 3.69, -1.26)`）。
     * 道具必须落在低于眼睛的承载面上，所以这里先按高度过滤，再按水平距离取最近。
     *
     * @param pointM 想放的点（米，Stage）
     * @param eyeM 眼睛（米，Stage）：高度基准
     * @param surfaces 房间水平面
     * @param marginM 边缘留白（米）
     * @param minDropM 至少低于眼睛多少米才算"能放道具"（默认见 [CompanionSpec.PLACE_MIN_DROP_BELOW_EYE_M]）
     * @return 吸附点；没有低于眼睛的面时返回 `null`
     */
    fun snapBelowEye(
        pointM: Vec3,
        eyeM: Vec3,
        surfaces: List<HorizontalSurface>,
        marginM: Float = 0f,
        minDropM: Float = CompanionSpec.PLACE_MIN_DROP_BELOW_EYE_M,
    ): Vec3? =
        surfaces
            .filter { it.center.y <= eyeM.y - minDropM }
            .mapNotNull { surface -> snapToSurface(pointM, surface, marginM)?.let { it to it.distanceTo(pointM) } }
            .minByOrNull { it.second }
            ?.first

    /**
     * 视线落点：眼睛沿前向射线与水平面求交。
     *
     * 只往下看时才成立（`forward.y < 0`）；平视 / 抬头没有落点，返回 `null`
     * —— 这时"去那边"该由上层拒绝并说明原因，而不是把它送到无穷远处。
     *
     * @param eyeM 眼睛（米，Stage）
     * @param forward 视线前向（不必归一）
     * @param surfaces 房间水平面
     * @param maxDistanceM 最远看多少米（超出视为"看的是墙 / 窗外"）
     * @param marginM 边缘留白（米）
     */
    fun gazeOnSurface(
        eyeM: Vec3,
        forward: Vec3,
        surfaces: List<HorizontalSurface>,
        maxDistanceM: Float = 4f,
        marginM: Float = 0f,
    ): Vec3? {
        if (forward.lengthSquared() < 1e-6f) return null
        val direction = forward.normalized()
        if (direction.y > -1e-4f) return null
        var best: Vec3? = null
        var bestDistance = Float.MAX_VALUE
        surfaces.forEach { surface ->
            val height = surface.center.y
            val distance = (height - eyeM.y) / direction.y
            if (distance <= 0f || distance > maxDistanceM) return@forEach
            val hit = eyeM + direction * distance
            val snapped = snapToSurface(hit, surface, marginM) ?: return@forEach
            // 夹到面内后仍要在射线上（只允许"横向没跑出面"这一点误差）：
            // 面外的命中点不算这一面的落点，否则会落在面的延长线上、悬空。
            val lateral = (snapped - surface.center).length()
            if (lateral > maxOf(surface.halfWidth, surface.halfHeight) + marginM) return@forEach
            if (distance < bestDistance) {
                bestDistance = distance
                best = snapped
            }
        }
        return best
    }

    /**
     * 一个世界点是否贴在水平面上（"花放平整没有"的判据）。
     *
     * @param pointM 被检查的点（花盆底面中心，米，Stage）
     * @param surfaces 房间水平面
     * @param toleranceM 允许的高度误差（米）：超过它说明花悬空 / 埋在桌面里 / 放在斜面上
     * @param marginM 边缘留白（米）：底面中心离面边缘太近也算没放好
     * @return 是否落在某个面内且高度吻合
     */
    fun isFlatOnSurface(
        pointM: Vec3,
        surfaces: List<HorizontalSurface>,
        toleranceM: Float = CompanionSpec.FLOWER_FLAT_TOLERANCE_M,
        marginM: Float = 0f,
    ): Boolean =
        surfaces.any { surface ->
            val inPlane = kotlin.math.abs(pointM.y - surface.center.y) <= toleranceM
            inPlane &&
                snapToSurface(pointM, surface, marginM)?.let { snapped ->
                    // 水平位置也必须本来就在面内：吸附会把它拉进面里，那样"桌外"也会被判成平整
                    (snapped.x - pointM.x) * (snapped.x - pointM.x) +
                        (snapped.z - pointM.z) * (snapped.z - pointM.z) <
                        CompanionSpec.FLOWER_FLAT_MAX_DRIFT_M * CompanionSpec.FLOWER_FLAT_MAX_DRIFT_M
                } == true
        }

    /**
     * 航点：确定性的伪随机点（同种子同序列，可复现）。
     *
     * 用整数散列而不是 `Random`：测试里要能断言"第 7 个航点在哪"，
     * 而且换设备 / 换帧率都不会让航点漂移。
     *
     * @param seed 会话种子（通常取召唤时刻）
     * @param index 第几个航点
     * @param surface 房间地面（航点只在地板上取）
     * @param eyeM 玩家眼睛（米，Stage）：航点要离它至少 [CompanionSpec.ROAM_MIN_EYE_DISTANCE_M]
     * @param marginM 边缘留白（米）
     * @return 航点（米，Stage，贴在面高度上）；面太小 / 找不到合适点返回 `null`
     */
    fun waypoint(
        seed: Long,
        index: Int,
        surface: HorizontalSurface?,
        eyeM: Vec3,
        marginM: Float = CompanionSpec.ROAM_EDGE_MARGIN_M,
    ): Vec3? {
        if (surface == null) return null
        val usableHalfWidth = surface.halfWidth - marginM
        val usableHalfDepth = surface.halfHeight - marginM
        if (usableHalfWidth <= 0f || usableHalfDepth <= 0f) return null
        repeat(ATTEMPTS) { attempt ->
            val hash =
                mix(seed + index.toLong() * GOLDEN_STEP_L + attempt.toLong() * MIX_STEP_L)
            val x = unitFrom(hash) * 2f - 1f
            val y = unitFrom(mix(hash)) * 2f - 1f
            val point =
                surface.center +
                    surface.rightAxis * (x * usableHalfWidth) +
                    surface.upAxis * (y * usableHalfDepth)
            if (point.distanceTo(eyeM) >= CompanionSpec.ROAM_MIN_EYE_DISTANCE_M) return point
        }
        return null
    }

    /** 不同地板、不同高度轮换。缺少地板时在眼位附近尝试短航段。 */
    internal fun flightPoint(
        seed: Long, index: Int, from: Vec3, previous: Vec3?, space: CompanionAirspace,
    ): Vec3? {
        val floors = space.room?.horizontalSurfaces.orEmpty().filter { it.kind == com.spacetraveler.room.HorizontalKind.FLOOR }
        val eye = space.eye
        repeat(10) { attempt ->
            val n = index * 11 + attempt
            val phase = mix(seed + n * GOLDEN_STEP_L)
            val height = unitFrom(phase)
            val candidate = if (floors.isEmpty()) {
                val angle = unitFrom(mix(phase)) * 6.2831855f
                eye + Vec3(kotlin.math.cos(angle), height * .8f - .45f, kotlin.math.sin(angle)) * 1.15f
            } else {
                val surface = floors[n.mod(floors.size)]
                val base = waypoint(seed, n, surface, eye) ?: return@repeat
                val high = (eye.y + .25f - base.y).coerceIn(.65f, 2.1f)
                base + Vec3.UP * (.42f + height * (high - .42f))
            }
            if (candidate.distanceTo(eye) !in .8f..4.5f || candidate.distanceTo(from) < .68f ||
                (previous != null && candidate.distanceTo(previous) < .7f)) return@repeat
            if (space.via(from, candidate) != null) return candidate
        }
        return null
    }

    /** 把 64 位散列映射到 [0,1) 的浮点。 */
    private fun unitFrom(hash: Long): Float = ((hash ushr 11).toDouble() / (1L shl 53).toDouble()).toFloat()

    /** splitmix64 的一轮（统计性质够好，且完全确定）。 */
    private fun mix(value: Long): Long {
        var z = value.toULong() + 0x9E3779B97F4A7C15uL
        z = (z xor (z shr 30)) * 0xBF58476D1CE4E5B9uL
        z = (z xor (z shr 27)) * 0x94D049BB133111EBuL
        return (z xor (z shr 31)).toLong()
    }

    /** 每个航点最多试几次：房间太小 / 玩家站在角落时允许放弃（不无限循环）。 */
    private const val ATTEMPTS: Int = 12

    /**
     * splitmix64 的黄金步长（`0x9E3779B97F4A7C15` 的**有符号**写法）。
     *
     * Kotlin 的 `Long` 字面量放不下 `0x9E37…` 这种超过 [Long.MAX_VALUE] 的十六进制，
     * 所以这里直接写补码等价值；它与无符号十六进制按位完全相同。
     */
    private const val GOLDEN_STEP_L: Long = -7046029254386353131L

    /** splitmix64 的另一条步长（`0xBF58476D1CE4E5B9` 的有符号写法）。 */
    private const val MIX_STEP_L: Long = -4658895280553007687L
}
