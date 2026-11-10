package com.spacetraveler.window.shape

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 参与拼叠的一个**二维图元**（平面局部坐标，单位米）。
 *
 * 三类实现（ADR-0006 D1）全部是凸的，这是刻意设计的：凸图元的并集、
 * 等宽偏移、三角化都能用简单而稳的算法，不需要通用多边形布尔库。
 *
 * 契约：
 * - [outlinePolygon] 返回**逆时针**闭合点串（首尾不重复），可用于并集；
 * - [centroid] 是图元自身的面积重心，也是等比缩放的支点；
 * - 所有实现都不可变，编辑操作返回新实例。
 */
sealed interface Shape2D {
    /** 图元面积重心（米，平面局部坐标）。等比缩放以它为支点。 */
    val centroid: Point2

    /** 离散成逆时针多边形（米）。圆/椭圆在这里被采样成多边形。 */
    fun outlinePolygon(): List<Point2>

    /**
     * 等比缩放。
     *
     * 只有等比（ADR-0006 D4）：形状比例不变，所以边框粗细也不需要补偿。
     *
     * @param factor 缩放系数，必须 > 0
     */
    fun scaled(factor: Float): Shape2D

    /** 平移 [delta]（米）。 */
    fun translated(delta: Point2): Shape2D

    /**
     * 可拖的控制点（米，平面局部坐标）。
     *
     * 只包含"玩家真能拖"的点：正多边形与凸包是它们的顶点，椭圆是两个焦点
     * （半径由平板输入，不在这里出控制点）。渲染层按它摆小球，输入层按它的下标
     * 对应 [DragPoint.pointIndex]，两边必须用同一份定义，否则会"看到的小球拖不动"。
     */
    val controlPoints: List<Point2>
}

/**
 * 正 3–8 边形。
 *
 * 初始朝向：**一条边水平且位于最下方**，与"窗装在墙上"的视觉一致。
 * 允许绕中心旋转（旋转不改面积、不改边框宽度）。
 *
 * @param sideCount 边数，限制在 3–8（负责人的需求：正三角形到正八边形为止）
 * @param center 外接圆圆心（米）
 * @param circumradiusM 外接圆半径（米），决定大小
 * @param rotationRad 绕中心旋转角（弧度），0 表示底边水平朝下
 */
data class RegularPolygonShape(
    val sideCount: Int,
    val center: Point2,
    val circumradiusM: Float,
    val rotationRad: Float = 0f,
) : Shape2D {
    init {
        require(sideCount in MIN_SIDE_COUNT..MAX_SIDE_COUNT) {
            "正多边形边数必须在 $MIN_SIDE_COUNT..$MAX_SIDE_COUNT，收到 $sideCount"
        }
        require(circumradiusM > 0f) { "外接圆半径必须为正，收到 $circumradiusM" }
    }

    override val centroid: Point2 get() = center

    override fun outlinePolygon(): List<Point2> {
        // 顶点角度：让 k=0 与 k=1 关于"正下方"对称，那两个顶点之间的边就是水平底边
        val firstAngle = -PI.toFloat() / 2f - PI.toFloat() / sideCount + rotationRad
        return List(sideCount) { index ->
            val angle = firstAngle + 2f * PI.toFloat() * index / sideCount
            Point2(center.x + circumradiusM * cos(angle), center.y + circumradiusM * sin(angle))
        }
    }

    override fun scaled(factor: Float): Shape2D {
        requirePositiveScale(factor)
        return copy(circumradiusM = circumradiusM * factor)
    }

    override fun translated(delta: Point2): Shape2D = copy(center = center + delta)

    /** 控制点就是顶点：拖顶点等价于改外接圆半径与旋转角，输入层负责换算。 */
    override val controlPoints: List<Point2> get() = outlinePolygon()
}

/**
 * 圆 / 椭圆，用**两个焦点 + 半长轴**定义（ADR-0006 D2）。
 *
 * ## 语义
 *
 * 圆心可以被拖成两个点：原来的位置是 [focusA]（固定，成为"初始圆心"），
 * 被拖走的是 [focusB]。两焦点重合时就是圆。
 * 椭圆上任一点到两焦点的距离之和恒为 `2 × 半长轴`。
 *
 * ## 为什么两个焦点都必须满足 `c < a`
 *
 * `c` 是半焦距（两焦点距离的一半）。若 `c ≥ a`，椭圆退化成一条线段，
 * 采样出来面积为零、边框带无法生成。所以有效半长轴取
 * `max(semiMajorM, c / 0.98)`：拖焦点时半径会自动跟着长大，而不是崩掉。
 *
 * @param focusA 焦点 A（米）。新建圆时它就是圆心
 * @param focusB 焦点 B（米）。新建圆时与 [focusA] 重合
 * @param semiMajorM 半长轴 a（米）。等于圆半径时是圆
 * @param segmentCount 离散段数；见 [DEFAULT_ELLIPSE_SEGMENT_COUNT]
 */
data class EllipseShape(
    val focusA: Point2,
    val focusB: Point2,
    val semiMajorM: Float,
    val segmentCount: Int = DEFAULT_ELLIPSE_SEGMENT_COUNT,
) : Shape2D {
    init {
        require(semiMajorM > 0f) { "半长轴必须为正，收到 $semiMajorM" }
        require(segmentCount >= 8) { "椭圆至少采样 8 段，收到 $segmentCount" }
    }

    /** 中心 = 两焦点中点。 */
    override val centroid: Point2 get() = Point2((focusA.x + focusB.x) / 2f, (focusA.y + focusB.y) / 2f)

    /** 半焦距 c = 两焦点距离的一半（米）。 */
    val focalHalfDistanceM: Float get() = focusA.distanceTo(focusB) / 2f

    /** 实际用于生成轮廓的半长轴（米）：不小于 `c / 0.98`，保证不变线段。 */
    val effectiveSemiMajorM: Float
        get() = max(semiMajorM, focalHalfDistanceM / MAX_FOCUS_TO_SEMI_MAJOR_RATIO)

    /** 半短轴 b（米）。 */
    val semiMinorM: Float
        get() {
            val semiMajor = effectiveSemiMajorM
            val square = semiMajor * semiMajor - focalHalfDistanceM * focalHalfDistanceM
            return sqrt(max(square, 0f))
        }

    override fun outlinePolygon(): List<Point2> {
        val axis = (focusB - focusA).normalized().let {
            // 两焦点重合（圆）时没有长轴方向，用 +x 轴，保证采样仍然是逆时针
            if (it.length() <= GEOMETRY_EPSILON_M) Point2(1f, 0f) else it
        }
        val minorAxis = axis.rotatedLeft()
        val semiMajor = effectiveSemiMajorM
        val semiMinor = semiMinorM
        val centerPoint = centroid
        return List(segmentCount) { index ->
            val angle = 2f * PI.toFloat() * index / segmentCount
            val alongMajor = cos(angle) * semiMajor
            val alongMinor = sin(angle) * semiMinor
            centerPoint + axis * alongMajor + minorAxis * alongMinor
        }
    }

    override fun scaled(factor: Float): Shape2D {
        requirePositiveScale(factor)
        val pivot = centroid
        return copy(
            focusA = pivot + (focusA - pivot) * factor,
            focusB = pivot + (focusB - pivot) * factor,
            semiMajorM = semiMajorM * factor,
        )
    }

    override fun translated(delta: Point2): Shape2D =
        copy(focusA = focusA + delta, focusB = focusB + delta)

    /**
     * 两个焦点就是控制点。
     *
     * 圆（两焦点重合）时返回同一个点两次会画出两个重叠小球，所以重合时只给一个：
     * 拖它等于整体移动，语义上也没歧义。
     */
    override val controlPoints: List<Point2>
        get() =
            if (focusA.distanceTo(focusB) <= GEOMETRY_EPSILON_M) {
                listOf(focusA)
            } else {
                listOf(focusA, focusB)
            }

    companion object {
        /**
         * 用圆心与半径建一个圆（两焦点重合）。
         *
         * @param center 圆心（米）
         * @param radiusM 半径（米）
         */
        fun circle(center: Point2, radiusM: Float): EllipseShape =
            EllipseShape(focusA = center, focusB = center, semiMajorM = radiusM)

        /**
         * 把 [movedFocus] 夹到"半焦距不超过有效半长轴的 98%"。
         *
         * 编辑期拖动焦点时调用：拖太远自动停在极限位置，而不是让形状退化。
         *
         * @param fixedFocus 不动的那个焦点（米）
         * @param movedFocus 想拖到的位置（米）
         * @param semiMajorM 当前半长轴（米）
         */
        fun clampFocus(fixedFocus: Point2, movedFocus: Point2, semiMajorM: Float): Point2 {
            val maximumHalfDistance = semiMajorM * MAX_FOCUS_TO_SEMI_MAJOR_RATIO
            val offset = movedFocus - fixedFocus
            val halfDistance = offset.length()
            if (halfDistance <= maximumHalfDistance) return movedFocus
            return fixedFocus + offset.normalized() * (maximumHalfDistance * 2f)
        }
    }
}

/**
 * 标点凸包图元（ADR-0006 D3）。
 *
 * `points` **必须是**已按逆时针排好序的凸包；请用 [fromPoints] 构造，
 * 它会把任意点集（含内部点）规约成凸包并丢掉内部点。
 */
data class HullShape(val points: List<Point2>) : Shape2D {
    init {
        require(points.size >= 3) { "凸包至少 3 个顶点，收到 ${points.size}" }
    }

    override val centroid: Point2 get() = polygonCentroid(points)

    override fun outlinePolygon(): List<Point2> = points

    override fun scaled(factor: Float): Shape2D {
        requirePositiveScale(factor)
        val pivot = centroid
        return HullShape(points.map { pivot + (it - pivot) * factor })
    }

    override fun translated(delta: Point2): Shape2D = HullShape(points.map { it + delta })

    /** 控制点就是凸包顶点（内部点已在 [fromPoints] 时丢弃）。 */
    override val controlPoints: List<Point2> get() = points

    companion object {
        /**
         * 由任意点集构造凸包。
         *
         * @return 有效点少于 3 个（或全部共线）时返回 null —— 调用方应提示"至少三个不在同一直线上的点"
         */
        fun fromPoints(points: List<Point2>): HullShape? {
            val hull = convexHull(points)
            return if (hull.size >= 3) HullShape(hull) else null
        }
    }
}

/** 正多边形的边数下限。 */
const val MIN_SIDE_COUNT = 3

/** 正多边形的边数上限（需求：到正八边形为止）。 */
const val MAX_SIDE_COUNT = 8

/**
 * 椭圆离散段数的默认值。
 *
 * 96 段：外接 1.0 m 的椭圆时，每段弦长 ≈ 33 mm，弦高（弓形高度）约 0.9 mm，
 * 远小于边框最小宽度 40 mm，肉眼看不出来。更大的窗由调用方按周长提高段数。
 */
const val DEFAULT_ELLIPSE_SEGMENT_COUNT = 96

/**
 * 半焦距与半长轴的上限比。
 *
 * 0.98：留 2% 余量。等于 1 时半短轴为 0（退化成线段），
 * 边框带与三角化都会失败；0.98 时半短轴约为半长轴的 20%，仍是可辨的椭圆。
 */
const val MAX_FOCUS_TO_SEMI_MAJOR_RATIO = 0.98f

/**
 * 校验缩放系数。
 *
 * 允许缩放时必须为正：0 会把图元压成一点，负数会翻转绕向（逆时针变顺时针），
 * 两者都会让并集与边框生成的假设失效。
 */
private fun requirePositiveScale(factor: Float) {
    require(factor > 0f) { "缩放系数必须为正，收到 $factor" }
}
