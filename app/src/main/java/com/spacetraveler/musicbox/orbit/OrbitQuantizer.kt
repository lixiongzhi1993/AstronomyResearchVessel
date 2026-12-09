package com.spacetraveler.musicbox.orbit

import com.spacetraveler.math.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 一条已解出的**轨道平面**：法线、半径、起始相位、公转方向。
 *
 * 轨道本体由 `(normal, radius)` 决定（画环只需要这两个），位置由
 * `(basisX, basisY, radius, phase)` 决定。`basisX` 取"松手点方向的平面内分量"，
 * 所以 `phase = 0` 就是玩家松手的那一刻位置 —— 放进去不跳。
 *
 * @param normal 轨道平面法线（单位向量，**已规范 `n.y ≥ 0`**，1° 量化）
 * @param radiusM 轨道半径（米）= 第几槽决定，与松手点到核心的距离同一量级
 * @param phaseRad 初始公转相位（弧度，0 = 松手方向）
 * @param directionSign 公转方向：`+1` = 沿 `basisY` 正向，`-1` = 反向
 * @param basisX 平面内基向量 X（单位，指向初始位置）
 * @param basisY 平面内基向量 Y（= `normal × basisX`，单位）
 */
data class OrbitPlane(
    val normal: Vec3,
    val radiusM: Float,
    val phaseRad: Float,
    val directionSign: Float,
    val basisX: Vec3,
    val basisY: Vec3,
) {

    /** 相位推进 [deltaRadians]（带方向）后的位置。 */
    fun positionAt(centerM: Vec3, deltaRadians: Float): Vec3 {
        val angle = phaseRad + deltaRadians * directionSign
        return centerM + basisX * (cos(angle) * radiusM) + basisY * (sin(angle) * radiusM)
    }

    /** 轨道环上一点（角度以 `phaseRad` 为起点，不受方向影响）。 */
    fun ringPointAt(centerM: Vec3, deltaRadians: Float): Vec3 {
        val angle = phaseRad + deltaRadians
        return centerM + basisX * (cos(angle) * radiusM) + basisY * (sin(angle) * radiusM)
    }
}

/**
 * 把"松手点 + 松手速度"解成一条**量化到 1° 步长**的立体轨道。
 *
 * ## 需求原文
 *
 * 「天体放到此范围内根据方位和玩家松手时天体位置与玩家推动的方向确定天体公转轨道线
 * （完全静止不推动，则随机选择一个公转方向），轨道线是立体的，并不是都在同一个平面，
 * 为了降低性能效果，任何轨道面以音乐模型为球心，偏转步长为1度」
 *
 * ## 三步
 *
 * 1. **半径**：按距离取最近空槽（[OrbitSlots]）；
 * 2. **平面**：法线 `n = normalize(rel × v)`；`rel × v` 退化时退到"含 rel 与世界上方向"的平面；
 *    再退化则直接拒绝（说明松手点就在核心上，无法定义平面）；
 * 3. **方向**：`v` 在轨道切线上的分量符号；`|分量|` 过小（完全静止 / 纯径向推）时
 *    用 [stableDirectionSign] 从唱片 id 派生 —— 同一张唱片同一次放置可复现。
 *
 * 量化只作用在**法线的球面角**上（θ 与 φ 各 1°），不量化半径与相位：
 * 半径本来就在 11 cm 的离散槽上；相位跟松手点走，量化它会让唱片"跳一下"。
 */
object OrbitQuantizer {

    /** 轨道面偏转步长（度）：需求"偏转步长为1度"。 */
    const val PLANE_STEP_DEGREES: Float = 1.0f

    /** 切线速度低于这个值（m/s）视为"完全静止不推动"。 */
    const val STILL_SPEED_MPS: Float = 0.02f

    /** 最小平面法线长度（`rel × v` 的模）；低于它认为速度与半径共线。 */
    private const val MIN_CROSS_LENGTH = 1e-5f

    /**
     * 解一条轨道。
     *
     * @param relativeToCenterM 松手点相对核心的位置（米）
     * @param velocityMps 松手时的推动速度（米/秒，世界向）
     * @param slot 选定的槽位（`0..11`）
     * @param stableSeed 退化时用于定方向的稳定种子（唱片 id + 天体 id 的哈希）
     * @return 解出的轨道；`null` = 松手点无法定义平面（离核心太近）
     */
    fun solve(
        relativeToCenterM: Vec3,
        velocityMps: Vec3,
        slot: Int,
        stableSeed: Long,
    ): OrbitPlane? {
        val radius = OrbitSlots.radiusOf(slot)
        val distance = relativeToCenterM.length()
        if (distance < MIN_CROSS_LENGTH) return null

        val radial = relativeToCenterM / distance
        var normal = Vec3.cross(relativeToCenterM, velocityMps)
        if (normal.length() < MIN_CROSS_LENGTH) {
            // 退化一：速度与半径共线（或静止）→ 用"含 rel 与世界上方向"的平面
            normal = Vec3.cross(relativeToCenterM, Vec3.UP)
        }
        if (normal.length() < MIN_CROSS_LENGTH) {
            // 退化二：rel 恰好竖直 → 用"含 rel 与朝向 −Z"的平面（与船的默认前方一致）
            normal = Vec3.cross(relativeToCenterM, Vec3.FORWARD)
        }
        if (normal.length() < MIN_CROSS_LENGTH) return null

        val quantizedNormal = quantizePlane(normal / normal.length())
        // 平面内基：basisX 取松手方向的平面内分量，于是 phase = 0 就是松手位置
        val projected = relativeToCenterM - quantizedNormal * Vec3.dot(relativeToCenterM, quantizedNormal)
        val basisX = if (projected.length() > MIN_CROSS_LENGTH) {
            projected / projected.length()
        } else {
            anyPerpendicular(quantizedNormal)
        }
        val basisY = Vec3.cross(quantizedNormal, basisX)

        val tangent = Vec3.cross(quantizedNormal, radial)
        val tangentialSpeed = Vec3.dot(velocityMps, tangent)
        val direction = when {
            abs(tangentialSpeed) >= STILL_SPEED_MPS -> if (tangentialSpeed >= 0f) 1f else -1f
            else -> stableDirectionSign(stableSeed)
        }

        val phase = atan2(
            Vec3.dot(relativeToCenterM, basisY),
            Vec3.dot(relativeToCenterM, basisX),
        )
        return OrbitPlane(
            normal = quantizedNormal,
            radiusM = radius,
            phaseRad = phase,
            directionSign = direction,
            basisX = basisX,
            basisY = basisY,
        )
    }

    /**
     * 把法线量化到 1° 的球面格点，并规范 `n.y ≥ 0`。
     *
     * ## 为什么规范 `n.y ≥ 0`
     *
     * 同一个平面有两个等价法线（`n` 与 `−n`）。若不规范，两条"物理上相同"的轨道
     * 会在码表里成为两个不同的格子，玩家把唱片放在同一高度两次会得到朝向相反的两条轨道 ——
     * 画面状态不一致（原则 2）。规范后一个平面只有一种表示。
     *
     * 极区（θ → 0 或 π）处 φ 无意义：那里 φ 直接置 0，否则 `atan2(0,0)` 会让
     * 同一平面因浮点误差落进不同格。
     */
    fun quantizePlane(normalInput: Vec3): Vec3 {
        val length = normalInput.length()
        if (length < 1e-6f) return Vec3.UP
        var nx = normalInput.x / length
        var ny = normalInput.y / length
        var nz = normalInput.z / length
        if (ny < 0f) {
            nx = -nx
            ny = -ny
            nz = -nz
        }
        val theta = acos(ny.coerceIn(-1f, 1f))
        val step = PLANE_STEP_DEGREES * PI.toFloat() / 180f
        val thetaQuantized = round(theta / step) * step
        val horizontal = sqrt(nx * nx + nz * nz)
        // 极区（水平分量 < 1e-4）不量化 φ：那里经度没有意义
        val phi = if (horizontal < 1e-4f) 0f else round(atan2(nz, nx) / step) * step
        val sinTheta = sin(thetaQuantized)
        return Vec3(
            x = sinTheta * cos(phi),
            y = cos(thetaQuantized),
            z = sinTheta * sin(phi),
        ).normalized()
    }

    /**
     * 退化时的公转方向：由种子派生，**可复现**。
     *
     * 需求原文是"完全静止不推动，则随机选择一个公转方向"。真随机会让同一张唱片
     * 每次放进同一位置都换方向（玩家会以为坏了），所以用种子哈希取符号：
     * 对玩家是"看起来随机"，对验收是"同一输入同一输出"。
     */
    fun stableDirectionSign(seed: Long): Float {
        var mixed = seed xor 0x9E37_79B9_7F4A_7C15uL.toLong()
        mixed = mixed xor (mixed ushr 33)
        mixed *= -0x40A7_B2D9_9C4C_2A2BL
        mixed = mixed xor (mixed ushr 29)
        return if ((mixed and 1L) == 0L) 1f else -1f
    }

    /**
     * 给定法线的任意一个垂直单位向量（用于"松手点在法线上"的极端情形）。
     */
    private fun anyPerpendicular(normal: Vec3): Vec3 {
        val candidate = if (abs(normal.x) < 0.9f) Vec3.RIGHT else Vec3.UP
        val projected = candidate - normal * Vec3.dot(candidate, normal)
        return if (projected.length() > 1e-5f) projected.normalized() else Vec3.RIGHT
    }
}
