package com.spacetraveler.cockpit

import com.spacetraveler.math.DoubleVec3
import kotlin.math.sqrt

/**
 * 托盘小飞船的**半透明实体壳资产**（由 `tools/asset/build_ship_shell.py` 生成）。
 *
 * ## 与 [ShipWireframe] 的关系
 *
 * 同一份源资产（`starship_v1_rigged.glb`）、同一套骨权重分组，只是一个输出边、一个输出三角形。
 * 2026-12-03 用户改口："换成半透明黄色素体模型" —— 线框读不出体积，壳才读得出。
 * 两份资产共用 `scaleReferenceM` 与髋部口径，所以换实现不会让模型跳位。
 *
 * ## 为什么资产里只有"朝外"的面
 *
 * 源网格含舱内装潢与发动机内壁（7 515 面里 2 100 面法线朝内）。半透明壳会把它们全透出来，
 * 读起来是一坨脏色块。生成脚本按"凸性近似"只留径向朝外的面（4 515 面），
 * 凹处正好透过去 —— 半透明本来就该透。
 *
 * @param scaleReferenceM 整机原始长度（米，机头到机尾）：运行时按它算显示缩放
 * @param hull 机身壳（静止）
 * @param gears 三组起落架（前 / 左 / 右）
 */
data class ShipShell(
    val scaleReferenceM: Double,
    val hull: ShellPart,
    val gears: List<ShellGear>,
) {

    /** 全部三角形数（日志 / 自检用）。 */
    fun triangleCount(): Int = hull.triangles.size / 3 + gears.sumOf { it.part.triangles.size / 3 }
}

/**
 * 一组壳体：顶点（米）+ 三角形下标（扁平，每 3 个是一个面）。
 *
 * 顶点用 `Double`：托盘模型只有 14.7 cm，但它来自 17 m 的整机，中间量仍在米量级；
 * 用 `Float` 会让 0.1 mm 的取整误差在缩放后放大成可见抖动。
 */
data class ShellPart(
    val vertices: List<DoubleVec3>,
    val triangles: List<Int>,
)

/**
 * 一组起落架壳体。
 *
 * @param name `front` / `left` / `right`（日志用）
 * @param hipM 髋部在飞船局部坐标里的位置（米）：收起时绕它转
 * @param part 以**髋部为原点**的壳
 */
data class ShellGear(
    val name: String,
    val hipM: DoubleVec3,
    val part: ShellPart,
)

/**
 * 壳体资产的最小 JSON 读取器。
 *
 * 与 [CockpitWireAsset] 共用 [CockpitWireAsset.MiniJson]：两份资产是同一个生成器的兄弟，
 * schema 完全对齐，没必要维护第二个解析器。失败一律返回 `null`（调用方降级到线框）。
 */
object CockpitShellAsset {

    /** 资产的资源路径（`asset://` 根 = `app/src/main/assets/`）。 */
    const val ASSET_PATH: String = "cockpit/ship_shell.json"

    /**
     * 解析资产文本。
     *
     * @param text 整个 JSON 文件
     * @return 壳体资产；结构不对时返回 `null`（调用方降级成线框，不崩）
     */
    fun parse(text: String): ShipShell? =
        runCatching {
                val root = CockpitWireAsset.MiniJson(text).parseValue() as? Map<*, *> ?: return null
                val reference = (root["scale_reference_m"] as? Double) ?: return null
                if (reference <= 0.0) return null
                val hullRaw = root["hull"] as? Map<*, *> ?: return null
                val hull = shellPartOf(hullRaw) ?: return null
                val gears =
                    (root["gears"] as? List<*>)
                        ?.mapNotNull { raw ->
                            val gear = raw as? Map<*, *> ?: return@mapNotNull null
                            val name = gear["name"] as? String ?: return@mapNotNull null
                            val hip = vectorOf(gear["hip"]) ?: return@mapNotNull null
                            val part = shellPartOf(gear) ?: return@mapNotNull null
                            ShellGear(name = name, hipM = hip, part = part)
                        }
                        ?: emptyList()
                ShipShell(scaleReferenceM = reference, hull = hull, gears = gears)
            }
            .getOrNull()

    /** 单组壳体：顶点全部合法、三角形下标全部在范围内，才算解析成功（不做部分降级）。 */
    private fun shellPartOf(raw: Map<*, *>): ShellPart? {
        val verticesRaw = raw["vertices"] as? List<*> ?: return null
        val indicesRaw = raw["indices"] as? List<*> ?: return null
        if (indicesRaw.size % 3 != 0) return null
        val vertices = verticesRaw.mapNotNull { vectorOf(it) }
        if (vertices.size != verticesRaw.size) return null
        val indices =
            indicesRaw.mapNotNull { value ->
                val index = (value as? Double)?.toInt() ?: return@mapNotNull null
                if (index !in vertices.indices) return@mapNotNull null
                index
            }
        if (indices.size != indicesRaw.size) return null
        return ShellPart(vertices = vertices, triangles = indices)
    }

    private fun vectorOf(raw: Any?): DoubleVec3? {
        val list = raw as? List<*> ?: return null
        if (list.size != 3) return null
        val x = list[0] as? Double ?: return null
        val y = list[1] as? Double ?: return null
        val z = list[2] as? Double ?: return null
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
        return DoubleVec3(x, y, z)
    }

    /** 面数与顶点数的自检读数：调参 / 换资产后用得上。 */
    fun describe(shell: ShipShell): String {
        val gears = shell.gears.joinToString(" / ") { "${it.name} ${it.part.triangles.size / 3} 面" }
        return "壳体 机身=${shell.hull.triangles.size / 3} 面 顶点=${shell.hull.vertices.size} 起落架[$gears]"
    }
}

/**
 * 壳体几何：把三角形缩放后补上**顶点法线与假光照亮度**。
 *
 * ## 为什么需要"假光照"
 *
 * 材质是 `UnlitMaterial`：平台不给光照，一片均匀的黄色半透明壳在暗托盘上读成"一块黄糊"，
 * 看不出机身朝上的面、机翼侧面、机腹。这里按顶点法线的 **+Y 分量**给一档亮度
 * （朝上最亮、朝下最暗），写进顶点色 —— 平台会把顶点色乘进基色，零着色器代价。
 *
 * 它不是真正的明暗（没有光源方向、没有镜面），只是"让体积读得出来"的最低成本近似。
 * 换托盘朝向时要记得：这里的 +Y 是**飞船自己的上方**（局部坐标），不是 Stage 的 +Y。
 *
 * ## 为什么输出扁平 Float 数组
 *
 * 平台 `MeshModel` 吃 `Vector3` 列表；但领域层不能 import SDK 类型。这里给与
 * `LandingDiskGeometry.Geometry` 同形的扁平数组，由适配层转 `Vector3` / `Color4`。
 */
object CockpitShellGeometry {

    /** 一份可以直接喂给 `MeshResource` 的几何（与 `CockpitWireGeometry.Geometry` 同形）。 */
    data class Geometry(
        val positions: List<Float>,
        val normals: List<Float>,
        val shades: List<Float>,
        val indices: List<Int>,
    )

    /**
     * 朝下的面最暗的亮度。
     *
     * 2026-12-03 从 0.42 降到 0.24：模拟器实测 0.42 时腹面与侧面只差两成亮度，
     * 在亮托盘上整块读成一片黄糊，看不出机身/机翼/机腹的转折。0.24 让朝下的面
     * 明显压暗，体积感才出来；不再往下压是因为太暗会与托盘的暗坑混在一起。
     */
    private const val SHADE_FLOOR = 0.24f

    /** 朝上的面最亮的亮度：1.0 = 基色原样（黄）。 */
    private const val SHADE_CEILING = 1.0f

    /**
     * 把一组壳体转成可绘制的几何。
     *
     * @param part 壳体（米）
     * @param scale 均匀缩放（无单位）：整机 → 托盘尺度
     * @return 几何；缩放非法或没有有效三角形时返回空几何（调用方跳过，不崩）
     */
    fun build(part: ShellPart, scale: Double): Geometry {
        if (!scale.isFinite() || scale <= 0.0) return emptyGeometry()
        val vertexCount = part.vertices.size
        if (vertexCount == 0 || part.triangles.size < 3) return emptyGeometry()

        val scaled = DoubleArray(vertexCount * 3)
        for (index in 0 until vertexCount) {
            val vertex = part.vertices[index]
            scaled[index * 3] = vertex.x * scale
            scaled[index * 3 + 1] = vertex.y * scale
            scaled[index * 3 + 2] = vertex.z * scale
        }

        // 顶点法线 = 相邻面法线之和。用**未归一化**的叉积累加 ⇒ 大面权重大，小碎面不吵。
        val normals = DoubleArray(vertexCount * 3)
        val keptIndices = ArrayList<Int>(part.triangles.size)
        var triangleStart = 0
        while (triangleStart + 2 < part.triangles.size) {
            val a = part.triangles[triangleStart]
            val b = part.triangles[triangleStart + 1]
            val c = part.triangles[triangleStart + 2]
            triangleStart += 3
            if (a !in 0 until vertexCount || b !in 0 until vertexCount || c !in 0 until vertexCount) continue
            val nx = (scaled[b * 3 + 1] - scaled[a * 3 + 1]) * (scaled[c * 3 + 2] - scaled[a * 3 + 2]) -
                (scaled[b * 3 + 2] - scaled[a * 3 + 2]) * (scaled[c * 3 + 1] - scaled[a * 3 + 1])
            val ny = (scaled[b * 3 + 2] - scaled[a * 3 + 2]) * (scaled[c * 3] - scaled[a * 3]) -
                (scaled[b * 3] - scaled[a * 3]) * (scaled[c * 3 + 2] - scaled[a * 3 + 2])
            val nz = (scaled[b * 3] - scaled[a * 3]) * (scaled[c * 3 + 1] - scaled[a * 3 + 1]) -
                (scaled[b * 3 + 1] - scaled[a * 3 + 1]) * (scaled[c * 3] - scaled[a * 3])
            // 退化面（面积 0）不参与法线累加，也不进索引表
            if (nx == 0.0 && ny == 0.0 && nz == 0.0) continue
            for (vertex in intArrayOf(a, b, c)) {
                normals[vertex * 3] += nx
                normals[vertex * 3 + 1] += ny
                normals[vertex * 3 + 2] += nz
            }
            keptIndices.add(a)
            keptIndices.add(b)
            keptIndices.add(c)
        }
        if (keptIndices.isEmpty()) return emptyGeometry()

        val positions = ArrayList<Float>(vertexCount * 3)
        val outNormals = ArrayList<Float>(vertexCount * 3)
        val shades = ArrayList<Float>(vertexCount)
        for (index in 0 until vertexCount) {
            positions.add(scaled[index * 3].toFloat())
            positions.add(scaled[index * 3 + 1].toFloat())
            positions.add(scaled[index * 3 + 2].toFloat())
            val length = sqrt(
                normals[index * 3] * normals[index * 3] +
                    normals[index * 3 + 1] * normals[index * 3 + 1] +
                    normals[index * 3 + 2] * normals[index * 3 + 2],
            )
            // 没有面用到的孤立顶点：法线给 +Y，亮度按"朝上"处理（它不会被画出来）
            val normalizedY = if (length > 1e-12) normals[index * 3 + 1] / length else 1.0
            outNormals.add(if (length > 1e-12) (normals[index * 3] / length).toFloat() else 0f)
            outNormals.add(if (length > 1e-12) normalizedY.toFloat() else 1f)
            outNormals.add(if (length > 1e-12) (normals[index * 3 + 2] / length).toFloat() else 0f)
            shades.add(shadeOf(normalizedY))
        }
        return Geometry(
            positions = positions,
            normals = outNormals,
            shades = shades,
            indices = keptIndices,
        )
    }

    /** 法线的 +Y 分量 → 亮度：−1 → [SHADE_FLOOR]，0 → 中值，+1 → [SHADE_CEILING]。 */
    private fun shadeOf(normalizedY: Double): Float {
        val upper = (0.5 + 0.5 * normalizedY.coerceIn(-1.0, 1.0)).toFloat()
        return SHADE_FLOOR + (SHADE_CEILING - SHADE_FLOOR) * upper
    }

    private fun emptyGeometry(): Geometry =
        Geometry(positions = emptyList(), normals = emptyList(), shades = emptyList(), indices = emptyList())
}
