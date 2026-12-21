package com.spacetraveler.cockpit

import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs

/**
 * 托盘小飞船的**线框资产**（由 `tools/asset/build_ship_wireframe.py` 生成）。
 *
 * ## 为什么是"边的集合"而不是三角面
 *
 * 用户要求黄色**细线条**画三角面轮廓，并允许省略小三角。把 7 515 面的整机搬进 10 cm 的托盘，
 * 线密度会糊成一块黄面；离线按 1.5 m 格距聚类后退化成 353 条机身边，
 * 既保住剪影（机身收腰 / 机翼 / 三台发动机），又读得出是线框。
 *
 * ## 起落架为什么单独一组
 *
 * 整机是单网格单材质，几何上分不出"机身"与"起落架"；用**主导权重骨**
 * （`land.front` / `land01.*` / `land02.*`）拆出三组。每组顶点已平移到**髋部为原点**，
 * 运行时挂在一个位于髋部的子实体下，绕本地 X 转一个角度就是收放。
 *
 * @param scaleReferenceM 整机原始长度（米，机头到机尾）：运行时按它算显示缩放
 * @param hull 机身边（静止）
 * @param gears 三组起落架（前 / 左 / 右）
 */
data class ShipWireframe(
    val scaleReferenceM: Double,
    val hull: WirePart,
    val gears: List<WireGear>,
) {
    /** 全部边数（日志 / 自检用）。 */
    fun edgeCount(): Int = hull.edges.size + gears.sumOf { it.part.edges.size }
}

/**
 * 一组线框：顶点（米）+ 边的下标对。
 *
 * 顶点是 `Double`：托盘模型只有 10 cm，但它是**缩放后的整机**，中间量仍在 17 m 量级；
 * 用 `Float` 会让 0.3 mm 的线宽在聚类后丢精度。
 */
data class WirePart(
    val vertices: List<DoubleVec3>,
    val edges: List<WireEdge>,
)

/** 一条线框边（两个顶点下标）。 */
data class WireEdge(val from: Int, val to: Int)

/**
 * 一组起落架。
 *
 * @param name `front` / `left` / `right`（日志用）
 * @param hipM 髋部在飞船局部坐标里的位置（米）：收起时绕它转
 * @param part 以**髋部为原点**的线框
 */
data class WireGear(
    val name: String,
    val hipM: DoubleVec3,
    val part: WirePart,
)

/**
 * 线框几何：把边展开成**两条互相垂直的薄带**（cross ribbon）。
 *
 * 为什么不是一条带：单条带在侧面看是一条零宽度的线，转个角度就消失。
 * 两条正交带在任意视角至少有一条可见，代价只有 2 倍（每边 4 个三角形）。
 * 也不用三棱柱：同样"全向可见"，但三角形数是它的 1.5 倍，而这里线宽只有 1 mm 量级。
 */
object CockpitWireGeometry {

    /** 一份可以直接喂给 `MeshResource` 的几何（与 `LandingDiskGeometry.Geometry` 同形）。 */
    data class Geometry(
        val positions: List<Float>,
        val indices: List<Int>,
    )

    /**
     * 把一组线框展开成薄带几何。
     *
     * @param part 线框（米）
     * @param scale 均匀缩放（无单位）：整机 → 托盘尺度
     * @param halfWidthM 线半宽（米，**缩放后**的世界尺寸）
     */
    fun build(part: WirePart, scale: Double, halfWidthM: Double): Geometry {
        val positions = ArrayList<Float>(part.edges.size * 8 * 3)
        val indices = ArrayList<Int>(part.edges.size * 4 * 3)
        if (!scale.isFinite() || scale <= 0.0 || !halfWidthM.isFinite() || halfWidthM <= 0.0) {
            return Geometry(emptyList(), emptyList())
        }
        for (edge in part.edges) {
            val from = part.vertices.getOrNull(edge.from) ?: continue
            val to = part.vertices.getOrNull(edge.to) ?: continue
            val a = from * scale
            val b = to * scale
            val direction = (b - a).normalized()
            if (direction.lengthSquared() < 1e-12) continue
            // 参考轴：与边不平行的那根世界轴
            val reference = if (abs(direction.y) < 0.9) DoubleVec3.AXIS_Y else DoubleVec3.AXIS_X
            val n1 = cross(direction, reference).normalized()
            if (n1.lengthSquared() < 1e-12) continue
            val n2 = cross(direction, n1).normalized()
            addQuad(positions, indices, a, b, n1, halfWidthM)
            addQuad(positions, indices, a, b, n2, halfWidthM)
        }
        return Geometry(positions = positions, indices = indices)
    }

    /**
     * 一条边 → 一个四边形（两个三角形），宽度沿 [normal] 展开。
     */
    private fun addQuad(
        positions: ArrayList<Float>,
        indices: ArrayList<Int>,
        from: DoubleVec3,
        to: DoubleVec3,
        normal: DoubleVec3,
        halfWidthM: Double,
    ) {
        val offset = normal * halfWidthM
        val base = positions.size / 3
        addVertex(positions, from + offset)
        addVertex(positions, from - offset)
        addVertex(positions, to - offset)
        addVertex(positions, to + offset)
        indices.add(base)
        indices.add(base + 1)
        indices.add(base + 2)
        indices.add(base)
        indices.add(base + 2)
        indices.add(base + 3)
    }

    private fun addVertex(positions: ArrayList<Float>, point: DoubleVec3) {
        positions.add(point.x.toFloat())
        positions.add(point.y.toFloat())
        positions.add(point.z.toFloat())
    }

    /** 叉积（`DoubleVec3` 没有公开的 cross 实例方法，这里只用来求正交基）。 */
    private fun cross(a: DoubleVec3, b: DoubleVec3): DoubleVec3 =
        DoubleVec3(
            a.y * b.z - a.z * b.y,
            a.z * b.x - a.x * b.z,
            a.x * b.y - a.y * b.x,
        )
}

/**
 * 托盘小飞船的**姿态口径**。
 *
 * 三个角都是"显示角"（由 [CockpitAttitudeDisplay] 给），不是飞船真实姿态：
 * 用户要的是"转向时模型跟着仰俯 / 左右偏，停止后回正前方"。
 *
 * ## 符号必须与飞行动力学同一套（2026-12-03 第三轮修正）
 *
 * 输入来自 `FlightAxis`，语义是 **`+yaw` = 右转、`+roll` = 右翻滚、`+pitch` = 抬头**。
 * 飞船的本体轴是"机头 −Z、右手 +X、向上 +Y"，而四元数绕 **+Y** 正转是**左转**、
 * 绕 **+Z** 正转是**左滚**，所以 yaw / roll 必须取负；pitch 绕 +X 正转本来就是抬头，不取负。
 *
 * 旧实现直接用了 `+yaw` / `+roll`，画面读成"往右推、模型往左倒"（与实体摇杆的
 * `lateralTiltRadians` 反号、也与 `FlightDynamics` 的 `targetYawRate = -yawInput` 相反）。
 * 这类错位在单帧截图里看不出来，只有把"输入方向"与"画面旋转方向"写成同一条断言才会被抓住。
 *
 * ## 合成顺序
 *
 * `q = qY(−yaw) · qX(pitch) · qZ(−roll)`：先滚转（内环）、再俯仰、最后偏航。
 * 顺序对应"内环跟着外环走"的二轴/三轴万向节，不能换。
 */
object CockpitShipPose {

    /** 合成顺序 `q = qY(−yaw) · qX(pitch) · qZ(−roll)`；角度单位是度。 */
    fun rotation(pitchDegrees: Float, yawDegrees: Float, rollDegrees: Float): DoubleQuat {
        val pitch = Math.toRadians(if (pitchDegrees.isFinite()) pitchDegrees.toDouble() else 0.0)
        val yaw = Math.toRadians(if (yawDegrees.isFinite()) yawDegrees.toDouble() else 0.0)
        val roll = Math.toRadians(if (rollDegrees.isFinite()) rollDegrees.toDouble() else 0.0)
        // 右转 = 绕 +Y 负角；右翻滚 = 绕 +Z 负角（见类注释）。
        return (DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, -yaw) *
            DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_X, pitch) *
            DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Z, -roll)).normalized()
    }

    /** 收起时的最大折角（度）：腿从竖直转到贴住机腹，78° 在 10 cm 模型上读得出"收起来了"。 */
    const val GEAR_FOLD_DEGREES: Float = 78f

    /**
     * 起落架的折角（弧度）：`deploy = 1` → 0（放下），`deploy = 0` → 78°（收起）。
     *
     * 绕本地 **+X** 正角把腿朝 +Z（机尾）折；这样收起时腿贴向机腹后方，
     * 不会从机头探出去（机头是 −Z，探出去会破坏剪影）。
     */
    fun gearFoldRadians(deploy: Float): Double {
        val fraction = if (deploy.isFinite()) deploy.coerceIn(0f, 1f) else 1f
        return Math.toRadians((1f - fraction) * GEAR_FOLD_DEGREES.toDouble())
    }
}

/**
 * 线框资产的最小 JSON 读取器。
 *
 * ## 为什么自己写
 *
 * 单元测试跑在 JVM 上，`org.json` 是 Android 桩（`isReturnDefaultValues = true` 时返回
 * `null` / `0`），读出来会静默变成空资产 —— 那会让"托盘里没有飞船"变成一个查不到的失败。
 * 资产的 schema 由我们自己的生成脚本固定（对象 + 数组 + 数字 + 字符串），
 * 一个 100 行的递归下降解析器足够，而且**能被单测覆盖**。
 *
 * 不追求通用 JSON 兼容：不支持 `\uXXXX` 之外的花活，不支持深层嵌套的注释 —— 资产里也没有。
 */
object CockpitWireAsset {

    /** 资产的资源路径（`asset://` 根 = `app/src/main/assets/`）。 */
    const val ASSET_PATH: String = "cockpit/ship_wireframe.json"

    /**
     * 解析资产文本。
     *
     * @param text 整个 JSON 文件
     * @return 线框资产；结构不对时返回 `null`（调用方降级成"托盘里没有飞船"，不崩）
     */
    fun parse(text: String): ShipWireframe? =
        runCatching {
                val root = MiniJson(text).parseValue() as? Map<*, *> ?: return null
                val reference = (root["scale_reference_m"] as? Double) ?: return null
                val hull = root["hull"] as? Map<*, *> ?: return null
                val hullPart = wirePartOf(hull) ?: return null
                val gears =
                    (root["gears"] as? List<*>)
                        ?.mapNotNull { raw ->
                            val gear = raw as? Map<*, *> ?: return@mapNotNull null
                            val name = gear["name"] as? String ?: return@mapNotNull null
                            val hip = doubleVecOf(gear["hip"]) ?: return@mapNotNull null
                            val part = wirePartOf(gear) ?: return@mapNotNull null
                            WireGear(name = name, hipM = hip, part = part)
                        }
                        ?: emptyList()
                if (reference <= 0.0) return null
                ShipWireframe(scaleReferenceM = reference, hull = hullPart, gears = gears)
            }
            .getOrNull()

    private fun wirePartOf(raw: Map<*, *>): WirePart? {
        val verticesRaw = raw["vertices"] as? List<*> ?: return null
        val edgesRaw = raw["edges"] as? List<*> ?: return null
        val vertices = verticesRaw.mapNotNull { doubleVecOf(it) }
        if (vertices.size != verticesRaw.size) return null
        val edges =
            edgesRaw.mapNotNull { edge ->
                val pair = edge as? List<*> ?: return@mapNotNull null
                if (pair.size != 2) return@mapNotNull null
                val from = (pair[0] as? Double)?.toInt() ?: return@mapNotNull null
                val to = (pair[1] as? Double)?.toInt() ?: return@mapNotNull null
                if (from !in vertices.indices || to !in vertices.indices) return@mapNotNull null
                WireEdge(from = from, to = to)
            }
        if (edges.size != edgesRaw.size) return null
        return WirePart(vertices = vertices, edges = edges)
    }

    private fun doubleVecOf(raw: Any?): DoubleVec3? {
        val list = raw as? List<*> ?: return null
        if (list.size != 3) return null
        val x = list[0] as? Double ?: return null
        val y = list[1] as? Double ?: return null
        val z = list[2] as? Double ?: return null
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
        return DoubleVec3(x, y, z)
    }

    /** 递归下降的最小 JSON 解析器（见 [CockpitWireAsset] 的说明；壳体资产也用它）。 */
    internal class MiniJson(private val text: String) {
        private var index = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (index >= text.length) return null
            return when (val ch = text[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> if (ch == '-' || ch.isDigit()) parseNumber() else null
            }
        }

        private fun parseObject(): Map<String, Any?>? {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                index++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString() ?: return null
                skipWhitespace()
                expect(':')
                val value = parseValue() ?: return null
                map[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return map
                    }
                    else -> return null
                }
            }
        }

        private fun parseArray(): List<Any?>? {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                index++
                return list
            }
            while (true) {
                val value = parseValue() ?: return null
                list.add(value)
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return list
                    }
                    else -> return null
                }
            }
        }

        private fun parseString(): String? {
            if (peek() != '"') return null
            index++
            val builder = StringBuilder()
            while (index < text.length) {
                when (val ch = text[index++]) {
                    '"' -> return builder.toString()
                    '\\' -> {
                        if (index >= text.length) return null
                        when (val escaped = text[index++]) {
                            '"', '\\', '/' -> builder.append(escaped)
                            'b' -> builder.append('\b')
                            'f' -> builder.append('\u000C')
                            'n' -> builder.append('\n')
                            'r' -> builder.append('\r')
                            't' -> builder.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) return null
                                val code = text.substring(index, index + 4).toIntOrNull(16) ?: return null
                                builder.append(code.toChar())
                                index += 4
                            }
                            else -> return null
                        }
                    }
                    else -> builder.append(ch)
                }
            }
            return null
        }

        private fun parseNumber(): Double? {
            val start = index
            if (peek() == '-') index++
            while (index < text.length && (text[index].isDigit() || text[index] in ".eE+-")) index++
            return text.substring(start, index).toDoubleOrNull()
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            if (!text.startsWith(literal, index)) return null
            index += literal.length
            return value
        }

        private fun expect(ch: Char) {
            if (peek() == ch) index++
        }

        private fun peek(): Char? = if (index < text.length) text[index] else null

        private fun skipWhitespace() {
            while (index < text.length && text[index].isWhitespace()) index++
        }
    }

    /** 边与顶点的自检读数：调参 / 换资产后用得上。 */
    fun describe(frame: ShipWireframe): String {
        val gears = frame.gears.joinToString(" / ") { "${it.name} ${it.part.edges.size} 边" }
        return "线框 机身边=${frame.hull.edges.size} 顶点=${frame.hull.vertices.size} 起落架[$gears]"
    }
}
