package com.spacetraveler.window.render

import com.pico.spatial.core.math.Quat
import com.spacetraveler.math.Vec3
import com.spacetraveler.room.HorizontalSurface
import com.spacetraveler.room.WallPlane
import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.shape.Point2
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 一面墙的「平面坐标 ↔ Stage 世界坐标」换算器。
 *
 * ## 为什么单独一层
 *
 * `window/shape` 与 `window/session` 全都在**平面坐标**里算（原点在墙面中心、`x` 右、`y` 上，米），
 * 那里不出现任何三维类型，所以能脱离模拟器单测。真正把结果摆进场景只有这一处换算，
 * 换算写错也只需要查这一个文件。
 *
 * 本类用本项目的 `Vec3`（纯 Kotlin），交给 ECS 时才在渲染层转成 SDK 的 `Vector3`
 * （见 `platform/VectorBridge.kt`）。
 *
 * 平面坐标里的 `Point2(x, y)` 对应世界坐标
 * `originM + rightAxis·x + upAxis·y`；`normalAxis` 指向**房间内侧**（墙朝玩家的那一面）。
 *
 * @param originM 墙面中心（米，Stage 坐标：原点在玩家脚下、Y 向上、−Z 为正前方）
 * @param rightAxis 墙面内水平轴（单位向量，右手系，`y` 分量恒为 0）
 * @param upAxis 墙面内竖直轴（单位向量；竖直墙时就是 `UP`，斜墙时由 `normal × right` 得到）
 * @param normalAxis 墙面法线（单位向量，指向房间内侧，也就是舷窗朝向）
 * @param halfWidthM 墙面沿 [rightAxis] 的半宽（米），由房间扫描给出
 * @param halfHeightM 墙面沿 [upAxis] 的半高（米）
 */
data class PlaneFrame(
    val originM: Vec3,
    val rightAxis: Vec3,
    val upAxis: Vec3,
    val normalAxis: Vec3,
    val halfWidthM: Float,
    val halfHeightM: Float,
) {

    /** 平面坐标 → 世界坐标（米，Stage 坐标）。 */
    fun toWorld(planePoint: Point2, offsetAlongNormalM: Float = 0f): Vec3 =
        originM
            .plus(rightAxis.times(planePoint.x))
            .plus(upAxis.times(planePoint.y))
            .plus(normalAxis.times(offsetAlongNormalM))

    /** 世界坐标 → 平面坐标（投到墙面上，丢掉离面距离）。 */
    fun toPlane(world: Vec3): Point2 {
        val delta = world.minus(originM)
        return Point2(Vec3.dot(delta, rightAxis), Vec3.dot(delta, upAxis))
    }

    /**
     * 把实体局部坐标（`+X` 右、`+Y` 上、`+Z` 法线）转到世界坐标的旋转。
     *
     * 不能用 `quatFromTo(FORWARD, normal)`：那只是"最短弧"，斜墙时局部 `+Y` 会歪，
     * 窗框会绕视线轴拧一个角度。这里直接用基向量构造矩阵再转四元数，任意朝向都无扭转。
     */
    val rotation: Quat
        get() = quatFromBasis(rightAxis, upAxis, normalAxis)

    /**
     * 转成领域层的墙面描述。
     *
     * @param planeId 平面标识（同一面墙每次扫描必须得到同一个值，见 [planeIdOf]）
     */
    fun toHostPlane(planeId: PlaneId): HostPlane =
        HostPlane(planeId = planeId, halfWidthM = halfWidthM, halfHeightM = halfHeightM)

    companion object {

        /**
         * 由房间扫描的墙面数据构造。
         *
         * @param wall 房间扫描得到的一面墙
         * @param planeId 平面标识；不传时按 [planeIdOf] 从法线与偏移量算出
         */
        fun fromWall(wall: WallPlane, planeId: PlaneId = planeIdOf(wall.normal, wall.center)): PlaneFrame =
            PlaneFrame(
                originM = wall.center,
                rightAxis = wall.right,
                upAxis = wall.surfaceUp,
                normalAxis = wall.normal,
                halfWidthM = wall.halfWidth,
                halfHeightM = wall.halfHeight,
            )

        /**
         * 由水平承载面（地板 / 天花板）构造。
         *
         * 面内两轴由 [HorizontalSurface] 显式给出，**不能**像墙那样用 `UP × normal` 现算：
         * 水平面的法线就是 ±`UP`，叉积为零向量，窗会转不出来（见 `HorizontalSurface` 注释）。
         */
        fun fromHorizontalSurface(surface: HorizontalSurface): PlaneFrame =
            PlaneFrame(
                originM = surface.center,
                rightAxis = surface.rightAxis,
                upAxis = surface.upAxis,
                normalAxis = surface.normal,
                halfWidthM = surface.halfWidth,
                halfHeightM = surface.halfHeight,
            )

        /**
         * 由「法线 + 平面上一点」算一个稳定的平面标识。
         *
         * 法线量化到 1 cm 精度、平面偏移量化到 1 cm，再拼成一个 64 位值。同一面墙在同一次
         * 房间扫描里这几项都不变，所以同一个 id 稳定；不同的墙法线或偏移不同，id 必然不同。
         *
         * 量化而不是直接用浮点：浮点误差会让"同一面墙"在两次调用里算出不同 id，
         * 融合条件（ADR-0006 D9）就会莫名其妙地不成立。
         */
        fun planeIdOf(normal: Vec3, pointOnPlane: Vec3): PlaneId {
            val normalX = normal.x.normalQuantized()
            val normalY = normal.y.normalQuantized()
            val normalZ = normal.z.normalQuantized()
            val offset = Vec3.dot(pointOnPlane, normal).normalQuantized()
            var hash = PLANE_ID_SEED
            for (component in intArrayOf(normalX, normalY, normalZ, offset)) {
                hash = hash * PLANE_ID_PRIME + component
            }
            return PlaneId(hash)
        }
    }
}

/** 由三个基向量构造旋转四元数（列向量 = 基向量）。 */
private fun quatFromBasis(right: Vec3, up: Vec3, normal: Vec3): Quat {
    // 3×3 旋转矩阵元素：m[row][col]，基向量按列排。
    val m00 = right.x
    val m10 = right.y
    val m20 = right.z
    val m01 = up.x
    val m11 = up.y
    val m21 = up.z
    val m02 = normal.x
    val m12 = normal.y
    val m22 = normal.z

    val trace = m00 + m11 + m22
    return if (trace > 0f) {
        val s = kotlin.math.sqrt(trace + 1f) * 2f
        Quat((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s).normalize()
    } else if (m00 > m11 && m00 > m22) {
        val s = kotlin.math.sqrt(1f + m00 - m11 - m22) * 2f
        Quat(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s).normalize()
    } else if (m11 > m22) {
        val s = kotlin.math.sqrt(1f + m11 - m00 - m22) * 2f
        Quat((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s).normalize()
    } else {
        val s = kotlin.math.sqrt(1f + m22 - m00 - m11) * 2f
        Quat((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s).normalize()
    }
}

/**
 * 量化精度对应的每米刻度数。
 *
 * 100 = 1 cm 刻度。再细没必要（房间扫描本身有厘米级误差），再粗会把两面相近的墙混成一个 id。
 */
private const val PLANE_ID_SCALE = 100f

/** 把浮点分量量化成 1 cm 刻度的整数（四舍五入，避免两端抖动）。 */
private fun Float.normalQuantized(): Int = (this * PLANE_ID_SCALE).roundToInt()

/** 平面 id 哈希的初始值（任意固定值，只要求跨进程稳定）。 */
private const val PLANE_ID_SEED = 17L

/** 平面 id 哈希的乘子（取 31 这类小质数即可，不需要加密性质）。 */
private const val PLANE_ID_PRIME = 31L

/** 把浮点米数四舍五入成厘米整数（给日志与调试用）。 */
internal fun Float.toCentimeters(): Long = (this * 100f).roundToLong()
