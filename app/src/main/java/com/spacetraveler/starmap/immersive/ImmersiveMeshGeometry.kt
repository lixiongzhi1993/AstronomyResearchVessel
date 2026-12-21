package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 沉浸星图的**纯三角网格几何**（米），供实体层直接转成 SDK 的 `MeshModel`。
 *
 * 为什么不直接在这里建网格：`MeshModel` 是平台类型，领域层不许 import
 * `com.pico.spatial.*`（见 `modular-decoupling.mdc`）。这里只产出"顶点 + 索引"，
 * 适配层做一次 `MeshModel(vertices, indices, ...)` 即可；于是"圈是不是正对玩家""边线
 * 有没有出立方体""虚线数对不对"全部能在 JVM 单测里钉死。
 *
 * ## 坐标系
 *
 * 全部是**立方体本地坐标**（米）：原点在立方体中心，+X 右、+Y 上、−Z 面向玩家。
 *
 * ## 朝向与双面
 *
 * 平台材质是否单面未在全部路径上确认过，所以除球体外的片状图元都**同时写正反两个
 * 绕序**；多花的三角形数在几十到几百量级，比"换个材质就整块消失"便宜。
 */
object ImmersiveMeshGeometry {

    /** 顶点的最小有效半宽（米）：0.1 mm。小于它的片状图元投影后不足一像素，直接丢弃。 */
    private const val MIN_HALF_WIDTH_M: Float = 1e-4f

    /** 圆环最少段数：低于 3 段不构成环。 */
    private const val MIN_RING_SEGMENTS: Int = 3

    /** 单次建网格的段数上限：防止把 [segments] 误传成极大值导致一次分配爆内存。 */
    private const val MAX_SEGMENTS: Int = 2048

    /** 球体最少经线段数。 */
    private const val MIN_SPHERE_SEGMENTS: Int = 3

    /** 球体最少纬圈数（不含两极）。 */
    private const val MIN_SPHERE_RINGS: Int = 2

    /** 立方体顶点直角的默认线段长度（米）：需求第 12 条"线段长度取 5cm"。 */
    const val CORNER_SEGMENT_LENGTH_M: Double = 0.05

    /**
     * 圆角矩形每个圆角的默认段数。
     *
     * 6 段 ⇒ 每段 15°：0.28 m 宽的 HUD 背板上，单段弦高误差约 0.2 mm，肉眼看不出折线；
     * 再加密只会多三角形（背板是静态网格，不影响帧率，但没有收益）。
     */
    const val DEFAULT_ROUNDED_CORNER_SEGMENTS: Int = 6

    /**
     * 一块三角网格。
     *
     * 用普通类而不是 `data class`：两个 `FloatArray` 字段的 `equals` 是引用比较，
     * 生成出来的值语义会误导调用方（看起来能比较，其实永远不相等）。
     *
     * @property positionsM 顶点坐标，按 `x, y, z` 连续排列（立方体本地坐标，米）
     * @property indices 三角形索引，每三个一组；绕序在片状图元里正反各一份
     */
    class ImmersiveMeshData(
        val positionsM: FloatArray,
        val indices: IntArray,
    ) {
        /** 顶点数。 */
        val vertexCount: Int get() = positionsM.size / 3

        /** 三角形数。 */
        val triangleCount: Int get() = indices.size / 3

        /** 没有任何三角形时视为"这一帧不画"。 */
        fun isEmpty(): Boolean = indices.isEmpty()
    }

    /**
     * 立方体的 12 条棱，每条做成一圈方形截面的细杆（不是平面片）。
     *
     * 用方形截面而不是"正对相机的片"：玩家会**走进立方体**并绕到侧面看，
     * 单面片在侧视时会缩成一条线（甚至完全消失）。
     *
     * @param edgeM 立方体边长（米），≤ 0 返回空网格
     * @param halfWidthM 细杆的半宽（米，默认 3.5 mm ≈ 2 m 立方体上的 1.75‰），≤ 0.1 mm 返回空
     * @return 12 条棱 × 4 个侧面 × 正反绕序 = 192 个三角形
     */
    fun cubeEdgeBars(edgeM: Double, halfWidthM: Float = 0.0035f): ImmersiveMeshData {
        if (!edgeM.isFinite() || edgeM <= 0.0) return empty()
        if (!halfWidthM.isFinite() || halfWidthM < MIN_HALF_WIDTH_M) return empty()
        val half = (edgeM * 0.5).toFloat()
        val corners = arrayOf(
            Vec3(-half, -half, -half), Vec3(half, -half, -half),
            Vec3(half, -half, half), Vec3(-half, -half, half),
            Vec3(-half, half, -half), Vec3(half, half, -half),
            Vec3(half, half, half), Vec3(-half, half, half),
        )
        // 12 条棱：底面 4、顶面 4、竖棱 4。
        val edges = arrayOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 0,
            4 to 5, 5 to 6, 6 to 7, 7 to 4,
            0 to 4, 1 to 5, 2 to 6, 3 to 7,
        )
        val sink = MeshSink()
        for ((startIndex, endIndex) in edges) {
            sink.appendBar(corners[startIndex], corners[endIndex], halfWidthM)
        }
        return sink.build()
    }

    /**
     * 立方体的**8 个顶点直角**：每个顶点沿三条棱各伸出一小段（2026-12-04 需求星图第 12 条）。
     *
     * 需求原话："6 条边线不再显示，改为 8 个顶点各自延伸出一小段线段，形成两两垂直的直角顶点，
     * 每个线段即原来立方体边线的位置；线段长度取 5cm"。
     *
     * 每段用方形截面细杆（与旧棱同一种画法），顶点与轴线都由立方体边长推出来，
     * 参数改了也不会错位。
     *
     * @param edgeM 立方体边长（米）
     * @param segmentLengthM 每个顶点每根线段的长度（米），默认 5 cm
     * @param halfWidthM 细杆半宽（米）
     * @return 8 顶点 × 3 段 × 4 侧面 × 正反绕序
     */
    fun cubeCornerBrackets(
        edgeM: Double,
        segmentLengthM: Double = CORNER_SEGMENT_LENGTH_M,
        halfWidthM: Float = 0.0035f,
    ): ImmersiveMeshData {
        if (!edgeM.isFinite() || edgeM <= 0.0) return empty()
        if (!segmentLengthM.isFinite() || segmentLengthM <= 0.0) return empty()
        if (!halfWidthM.isFinite() || halfWidthM < MIN_HALF_WIDTH_M) return empty()
        val half = (edgeM * 0.5).toFloat()
        // 线段不能长过棱的一半，否则相邻顶点的线段会在棱中间撞上
        val length = segmentLengthM.toFloat().coerceAtMost(half)
        val sink = MeshSink()
        for (signX in intArrayOf(-1, 1)) {
            for (signY in intArrayOf(-1, 1)) {
                for (signZ in intArrayOf(-1, 1)) {
                    val corner = Vec3(signX * half, signY * half, signZ * half)
                    sink.appendBar(corner, corner - Vec3(signX * length, 0f, 0f), halfWidthM)
                    sink.appendBar(corner, corner - Vec3(0f, signY * length, 0f), halfWidthM)
                    sink.appendBar(corner, corner - Vec3(0f, 0f, signZ * length), halfWidthM)
                }
            }
        }
        return sink.build()
    }

    /**
     * 正对玩家的细圆环（天文结构展开边界的黄圈）。
     *
     * 环在 [frame] 的 `right` / `up` 张成的平面内，几何上不闭合到法线方向；
     * [frame] 由 `ImmersiveGeometry.billboardFacing` 给出时，环面自动正对玩家。
     *
     * @param centerM 环心（立方体本地坐标，米）
     * @param frame 环所在平面的正交基（法线朝玩家）
     * @param innerRadiusM 内半径（米），必须 > 0 且 < [outerRadiusM]
     * @param outerRadiusM 外半径（米）
     * @param segments 圆周段数，≥ 3；72 段在 21 cm 半径下每段弧长 ≈ 1.8 cm
     * @return 每段 2 个三角形 × 正反绕序；非法参数返回空网格
     */
    fun billboardRing(
        centerM: Vec3,
        frame: ImmersiveBillboardFrame,
        innerRadiusM: Float,
        outerRadiusM: Float,
        segments: Int = 72,
    ): ImmersiveMeshData {
        if (!isValidFrame(frame)) return empty()
        if (!innerRadiusM.isFinite() || !outerRadiusM.isFinite()) return empty()
        if (innerRadiusM <= 0f || outerRadiusM <= innerRadiusM) return empty()
        if (segments < MIN_RING_SEGMENTS) return empty()
        val safeSegments = min(segments, MAX_SEGMENTS)
        val sink = MeshSink()
        for (index in 0 until safeSegments) {
            val angle0 = 2.0 * PI * index / safeSegments
            val angle1 = 2.0 * PI * (index + 1) / safeSegments
            val inner0 = ringPoint(centerM, frame, innerRadiusM, angle0)
            val inner1 = ringPoint(centerM, frame, innerRadiusM, angle1)
            val outer0 = ringPoint(centerM, frame, outerRadiusM, angle0)
            val outer1 = ringPoint(centerM, frame, outerRadiusM, angle1)
            sink.appendDoubleSidedQuad(outer0, outer1, inner1, inner0)
        }
        return sink.build()
    }

    /**
     * 一块正对玩家的矩形片（描述文字、按钮、光点都用它）。
     *
     * 四个角由 `center ± right×halfWidth ± up×halfHeight` 给出，**不做**任何裁剪；
     * 超出立方体的部分由适配层按六个平面裁。
     *
     * @param centerM 片心（立方体本地坐标，米）
     * @param frame 片所在平面的正交基（法线朝玩家）
     * @param halfWidthM 半宽（米）
     * @param halfHeightM 半高（米）
     */
    fun billboardQuad(
        centerM: Vec3,
        frame: ImmersiveBillboardFrame,
        halfWidthM: Float,
        halfHeightM: Float,
    ): ImmersiveMeshData {
        if (!isValidFrame(frame)) return empty()
        if (!halfWidthM.isFinite() || !halfHeightM.isFinite()) return empty()
        if (halfWidthM < MIN_HALF_WIDTH_M || halfHeightM < MIN_HALF_WIDTH_M) return empty()
        val sink = MeshSink()
        val right = frame.right * halfWidthM
        val up = frame.up * halfHeightM
        sink.appendDoubleSidedQuad(
            centerM - right + up,
            centerM + right + up,
            centerM + right - up,
            centerM - right - up,
        )
        return sink.build()
    }

    /**
     * 一块**圆角矩形**片（米），躺在局部 XY 平面、法线 +Z。
     *
     * 用途：沉浸星图 HUD 的半透明黑灰背板（2026-12-04 用户需求）。为什么不用
     * [billboardQuad]：HUD 贴图上的外框是圆角的，方形背板会在四个角上露出四小块
     * 方角（半径 18 px / 768 px ⇒ 实心部分每角伸出约 6.5 mm），一眼能看出"两层轮廓"。
     *
     * 顶点布局：中心点 + 顺时针一圈周界（每个角 [segmentsPerCorner] 段），
     * 用三角扇填充；正反绕序各一份，从背面看也是实心的。
     *
     * @param widthM 宽（米），必须 > 0
     * @param heightM 高（米），必须 > 0
     * @param cornerRadiusM 圆角半径（米）；超过短边一半时按短边一半截断
     * @param segmentsPerCorner 每个圆角的段数（≥ 1）
     * @return 网格；参数非法返回空网格
     */
    fun roundedRect(
        widthM: Double,
        heightM: Double,
        cornerRadiusM: Double,
        segmentsPerCorner: Int = DEFAULT_ROUNDED_CORNER_SEGMENTS,
    ): ImmersiveMeshData {
        if (!widthM.isFinite() || !heightM.isFinite() || !cornerRadiusM.isFinite()) return empty()
        if (widthM <= 0.0 || heightM <= 0.0) return empty()
        if (segmentsPerCorner < 1) return empty()
        val halfWidth = (widthM * 0.5).toFloat()
        val halfHeight = (heightM * 0.5).toFloat()
        // 半径不能超过短边一半，否则圆角会互相吃掉、周界自交
        val radius = cornerRadiusM.coerceIn(0.0, min(widthM, heightM) * 0.5).toFloat()
        val segments = min(segmentsPerCorner, MAX_SEGMENTS / 4).coerceAtLeast(1)
        val cornerCenters = arrayOf(
            Vec3(halfWidth - radius, halfHeight - radius, 0f), // 右上，0° → 90°
            Vec3(-halfWidth + radius, halfHeight - radius, 0f), // 左上，90° → 180°
            Vec3(-halfWidth + radius, -halfHeight + radius, 0f), // 左下，180° → 270°
            Vec3(halfWidth - radius, -halfHeight + radius, 0f), // 右下，270° → 360°
        )
        val perimeter = ArrayList<Vec3>(4 * (segments + 1))
        for ((index, center) in cornerCenters.withIndex()) {
            val startDegrees = 90.0 * index
            for (step in 0..segments) {
                val degrees = startDegrees + 90.0 * step / segments
                val radians = Math.toRadians(degrees)
                perimeter += Vec3(
                    center.x + (radius * cos(radians)).toFloat(),
                    center.y + (radius * sin(radians)).toFloat(),
                    0f,
                )
            }
        }
        val sink = MeshSink()
        sink.appendDoubleSidedFan(Vec3.ZERO, perimeter)
        return sink.build()
    }

    /**
     * 一条**贴在同一平面内**的虚线（航线虚线、航点连线）。
     *
     * 虚线沿 `from → to` 排列，宽度方向取 `cross(法线, 方向)`，所以整条虚线平铺在
     * [frame] 的法线平面上；同一平面的多条虚线不会互相穿插。
     *
     * @param fromM 起点（立方体本地坐标，米）
     * @param toM 终点（立方体本地坐标，米）
     * @param frame 虚线所在平面的正交基
     * @param halfWidthM 线宽的一半（米）
     * @param dashLengthM 每一段的长度（米），必须 > 0
     * @param gapLengthM 段间隔（米），0 表示连续实线
     * @return 每段 2 个三角形 × 正反绕序；零长度 / 非法参数返回空网格
     */
    fun dashedLine(
        fromM: Vec3,
        toM: Vec3,
        frame: ImmersiveBillboardFrame,
        halfWidthM: Float,
        dashLengthM: Float,
        gapLengthM: Float,
    ): ImmersiveMeshData {
        if (!isValidFrame(frame)) return empty()
        if (!halfWidthM.isFinite() || !dashLengthM.isFinite() || !gapLengthM.isFinite()) return empty()
        if (halfWidthM < MIN_HALF_WIDTH_M || dashLengthM <= 0f || gapLengthM < 0f) return empty()
        val span = toM - fromM
        val length = span.length()
        if (length < MIN_HALF_WIDTH_M) return empty()
        val direction = span / length
        val side = Vec3.cross(frame.normal, direction)
        val sideLength = side.length()
        if (sideLength < MIN_HALF_WIDTH_M) return empty()
        val halfWidthVector = side / sideLength * halfWidthM
        val sink = MeshSink()
        val step = dashLengthM + gapLengthM
        var start = 0f
        var dashCount = 0
        while (start < length && dashCount < MAX_SEGMENTS) {
            val end = min(start + dashLengthM, length)
            val startCenter = fromM + direction * start
            val endCenter = fromM + direction * end
            sink.appendDoubleSidedQuad(
                startCenter - halfWidthVector,
                endCenter - halfWidthVector,
                endCenter + halfWidthVector,
                startCenter + halfWidthVector,
            )
            start += step
            dashCount++
        }
        return sink.build()
    }

    /**
     * 一颗低模球（航点小光球、天体缩略球）。
     *
     * UV 球的顶点数 = `(rings + 1) × (segments + 1)`；接缝与两极有重合顶点，
     * 换取索引简单、不用特殊处理极点三角形。
     *
     * @param centerM 球心（立方体本地坐标，米）
     * @param radiusM 半径（米），≤ 0 返回空
     * @param segments 经线段数，≥ 3
     * @param rings 纬圈数，≥ 2
     */
    fun sphereMarker(
        centerM: Vec3,
        radiusM: Float,
        segments: Int = 12,
        rings: Int = 8,
    ): ImmersiveMeshData {
        if (!radiusM.isFinite() || radiusM <= 0f) return empty()
        if (segments < MIN_SPHERE_SEGMENTS || rings < MIN_SPHERE_RINGS) return empty()
        val safeSegments = min(segments, MAX_SEGMENTS)
        val safeRings = min(rings, MAX_SEGMENTS)
        val sink = MeshSink()
        val grid = Array(safeRings + 1) { ring ->
            val latitude = PI * ring / safeRings - PI / 2.0
            Array(safeSegments + 1) { segment ->
                val longitude = 2.0 * PI * segment / safeSegments
                val cosLatitude = cos(latitude)
                Vec3(
                    centerM.x + (radiusM * cosLatitude * cos(longitude)).toFloat(),
                    centerM.y + (radiusM * sin(latitude)).toFloat(),
                    centerM.z + (radiusM * cosLatitude * sin(longitude)).toFloat(),
                )
            }
        }
        for (ring in 0 until safeRings) {
            for (segment in 0 until safeSegments) {
                sink.appendDoubleSidedQuad(
                    grid[ring][segment],
                    grid[ring][segment + 1],
                    grid[ring + 1][segment + 1],
                    grid[ring + 1][segment],
                )
            }
        }
        return sink.build()
    }

    /** 环上角度 [angleRad] 处、半径为 [radiusM] 的点（环平面内）。 */
    private fun ringPoint(
        centerM: Vec3,
        frame: ImmersiveBillboardFrame,
        radiusM: Float,
        angleRad: Double,
    ): Vec3 {
        val cosine = cos(angleRad).toFloat()
        val sine = sin(angleRad).toFloat()
        return centerM + frame.right * (radiusM * cosine) + frame.up * (radiusM * sine)
    }

    /** 正交基必须三个分量都有限、且法线不是零向量，否则整块图元会退化成 NaN。 */
    private fun isValidFrame(frame: ImmersiveBillboardFrame): Boolean {
        return frame.normal.isFiniteVector() &&
            frame.right.isFiniteVector() &&
            frame.up.isFiniteVector() &&
            frame.normal.lengthSquared() > 1e-12f
    }

    /** 分量全部有限（排除 NaN / Infinity 进到网格里）。 */
    private fun Vec3.isFiniteVector(): Boolean =
        x.isFinite() && y.isFinite() && z.isFinite()

    /** 空网格：顶点与索引都为空，适配层据此跳过建网格。 */
    private fun empty(): ImmersiveMeshData = ImmersiveMeshData(FloatArray(0), IntArray(0))

    /**
     * 网格累加器：只追加四边形（正反绕序）与方形截面细杆。
     *
     * 顶点不去重：这些图元顶点数在千级，去重的代码与测试成本更高。
     */
    private class MeshSink {
        private val positions = ArrayList<Float>(1024)
        private val indices = ArrayList<Int>(1024)

        /** 追加一个顶点，返回它的索引。 */
        private fun vertex(point: Vec3): Int {
            val index = positions.size / 3
            positions.add(point.x)
            positions.add(point.y)
            positions.add(point.z)
            return index
        }

        /** 追加一个三角形（单绕序）。 */
        private fun triangle(a: Vec3, b: Vec3, c: Vec3) {
            val base = vertex(a)
            vertex(b)
            vertex(c)
            indices.add(base)
            indices.add(base + 1)
            indices.add(base + 2)
        }

        /** 追加一个三角形，正反绕序各一份。 */
        private fun doubleSidedTriangle(a: Vec3, b: Vec3, c: Vec3) {
            triangle(a, b, c)
            triangle(a, c, b)
        }

        /** 追加一个四边形（按顺序给出四个角），正反绕序各一份。 */
        fun appendDoubleSidedQuad(a: Vec3, b: Vec3, c: Vec3, d: Vec3) {
            doubleSidedTriangle(a, b, c)
            doubleSidedTriangle(a, c, d)
        }

        /**
         * 以 [centerM] 为扇心，把一串**按顺序循环**的周界点铺成三角扇，正反绕序各一份。
         *
         * @param centerM 扇心
         * @param perimeter 周界点（首尾自动相连，不要重复第一个点）
         */
        fun appendDoubleSidedFan(centerM: Vec3, perimeter: List<Vec3>) {
            if (perimeter.size < 3) return
            for (index in perimeter.indices) {
                doubleSidedTriangle(
                    centerM,
                    perimeter[index],
                    perimeter[(index + 1) % perimeter.size],
                )
            }
        }

        /**
         * 追加一根方形截面的细杆：从 [startM] 到 [endM]，截面半宽 [halfWidthM]。
         *
         * 截面的两个基向量由轴线与一个不平行于轴的参考向量叉出来；轴线近似竖直时
         * 参考向量换成 +X，避免叉积退化。
         */
        fun appendBar(startM: Vec3, endM: Vec3, halfWidthM: Float) {
            val axis = endM - startM
            val axisLength = axis.length()
            if (axisLength < MIN_HALF_WIDTH_M) return
            val direction = axis / axisLength
            val reference = if (abs(direction.y) < 0.9f) Vec3.UP else Vec3(1f, 0f, 0f)
            val first = Vec3.cross(reference, direction).normalized() * halfWidthM
            val second = Vec3.cross(direction, first).normalized() * halfWidthM
            val offsets = arrayOf(first, second, -first, -second)
            for (index in offsets.indices) {
                val next = offsets[(index + 1) % offsets.size]
                appendDoubleSidedQuad(
                    startM + offsets[index],
                    endM + offsets[index],
                    endM + next,
                    startM + next,
                )
            }
        }

        /** 收口成不可变网格。 */
        fun build(): ImmersiveMeshData {
            val positionArray = FloatArray(positions.size)
            for (index in positions.indices) {
                positionArray[index] = positions[index]
            }
            val indexArray = IntArray(indices.size)
            for (index in indices.indices) {
                indexArray[index] = indices[index]
            }
            return ImmersiveMeshData(positionArray, indexArray)
        }
    }
}
