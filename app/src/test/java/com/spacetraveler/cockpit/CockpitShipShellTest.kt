package com.spacetraveler.cockpit

import com.spacetraveler.math.DoubleVec3
import java.io.File
import kotlin.math.hypot
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 托盘小飞船**半透明壳体**的纯函数判据。
 *
 * 这一层只验"资产与几何对不对"：解析、面数、朝外、法线、亮度、尺寸内切。
 * "画出来是不是半透明" 属于平台观感，只能在模拟器上看（见 changes 报告的验证表）。
 */
class CockpitShipShellTest {

    @Test
    fun `最小 JSON 能解析出机身与起落架`() {
        val text =
            """
            {
              "scale_reference_m": 17.5,
              "hull": {
                "vertices": [[0,0,0],[1,0,0],[0,1,0]],
                "indices": [0,1,2]
              },
              "gears": [
                {"name":"front","hip":[0,1,0],"vertices":[[0,0,0],[0,0,1],[1,0,0]],"indices":[0,1,2]}
              ]
            }
            """.trimIndent()
        val shell = CockpitShellAsset.parse(text)
        assertNotNull(shell)
        shell!!
        assertEquals(17.5, shell.scaleReferenceM, 1e-9)
        assertEquals(1, shell.hull.triangles.size / 3)
        assertEquals(1, shell.gears.size)
        assertEquals("front", shell.gears[0].name)
        assertEquals(2, shell.triangleCount())
    }

    @Test
    fun `结构不对时返回 null 而不是抛`() {
        assertNull(CockpitShellAsset.parse("{}"))
        assertNull(CockpitShellAsset.parse("not json"))
        assertNull(CockpitShellAsset.parse("""{"scale_reference_m":0,"hull":{"vertices":[],"indices":[]}}"""))
        // 三角形下标个数不是 3 的倍数
        assertNull(
            CockpitShellAsset.parse(
                """{"scale_reference_m":17.5,"hull":{"vertices":[[0,0,0]],"indices":[0,1]}}""",
            ),
        )
        // 下标越界：不做部分降级，整份资产判失败（否则会出现"缺一块壳"这种查不到的形态）
        assertNull(
            CockpitShellAsset.parse(
                """{"scale_reference_m":17.5,"hull":{"vertices":[[0,0,0],[1,0,0],[0,1,0]],"indices":[0,1,7]}}""",
            ),
        )
    }

    @Test
    fun `真实资产能被解析且面数与生成脚本一致`() {
        val shell = loadRealShell()
        assertEquals(17.4413, shell.scaleReferenceM, 1e-4)
        // 与 `build_ship_shell.py` 的输出对齐：机身 4 515 面，三条腿各 320–325 面。
        assertEquals(4515, shell.hull.triangles.size / 3)
        assertTrue("机身顶点数应过千（说明不是线框降采样）", shell.hull.vertices.size > 1000)
        assertEquals(3, shell.gears.size)
        assertEquals(5484, shell.triangleCount())
        assertTrue(CockpitShellAsset.describe(shell).contains("壳体"))
    }

    @Test
    fun `真实资产的面全部朝外`() {
        // 生成脚本的判据：以包围盒中心为原点，面法线必须径向朝外（删掉舱内 / 喷口内壁）。
        // 半透明壳只画正面，留下朝内的面会读成"洞里翻出一块色"。
        val shell = loadRealShell()
        var total = 0
        var outward = 0
        val center = boundingCenter(shell.hull)
        var start = 0
        val indices = shell.hull.triangles
        while (start + 2 < indices.size) {
            val a = shell.hull.vertices[indices[start]]
            val b = shell.hull.vertices[indices[start + 1]]
            val c = shell.hull.vertices[indices[start + 2]]
            start += 3
            val ab = b - a
            val ac = c - a
            val normal =
                DoubleVec3(
                    ab.y * ac.z - ab.z * ac.y,
                    ab.z * ac.x - ab.x * ac.z,
                    ab.x * ac.y - ab.y * ac.x,
                )
            val centroid = DoubleVec3((a.x + b.x + c.x) / 3, (a.y + b.y + c.y) / 3, (a.z + b.z + c.z) / 3)
            val radial = centroid - center
            val dot = normal.x * radial.x + normal.y * radial.y + normal.z * radial.z
            if (dot == 0.0) continue
            total++
            if (dot > 0.0) outward++
        }
        assertTrue("测到的面太少，说明循环没跑对（$total）", total > 4000)
        val ratio = outward.toDouble() / total
        // 不用 1.0：这里的中心是**去重取整后**顶点的包围盒中心，生成脚本用的是原始 accessor 的
        // min/max 中心，两者相差 1 mm 量级 ⇒ 贴着边界的那批面符号会翻。实测 0.978。
        assertTrue("朝外比例 = $ratio，应当接近 1（生成脚本已按此过滤）", ratio > 0.95)
    }

    @Test
    fun `几何的法线是单位长度且亮度落在设计区间`() {
        val shell = loadRealShell()
        val scale = CockpitLayout.SHIP_SHELL_LENGTH_M / shell.scaleReferenceM
        val geometry = CockpitShellGeometry.build(shell.hull, scale)
        assertTrue(geometry.positions.isNotEmpty())
        assertEquals(shell.hull.triangles.size, geometry.indices.size)

        val vertexCount = geometry.positions.size / 3
        for (index in 0 until vertexCount) {
            val nx = geometry.normals[index * 3].toDouble()
            val ny = geometry.normals[index * 3 + 1].toDouble()
            val nz = geometry.normals[index * 3 + 2].toDouble()
            val length = sqrt(nx * nx + ny * ny + nz * nz)
            assertEquals("第 $index 个顶点法线不是单位长度", 1.0, length, 1e-4)

            val shade = geometry.shades[index]
            assertTrue("亮度 $shade 越界", shade in 0.24f..1.0f)
            // 假光照的核心判据：法线越朝上越亮（±0.02 容差防浮点抖动）
            val expected = 0.24f + 0.76f * (0.5f + 0.5f * ny.toFloat())
            assertEquals("法线 $ny 的亮度应当单调跟 Y 走", expected, shade, 0.02f)
        }
    }

    @Test
    fun `缩放后俯视外接圆与托盘圆内切`() {
        val shell = loadRealShell()
        val scale = CockpitLayout.SHIP_SHELL_LENGTH_M / shell.scaleReferenceM
        assertTrue("缩放应在毫米级（整机 17 m → 14.7 cm）", scale > 0.0 && scale < 0.01)

        var planformRadius = 0.0
        for (vertex in shell.hull.vertices) {
            planformRadius = maxOf(planformRadius, hypot(vertex.x * scale, vertex.z * scale))
        }
        val trayRadius = CockpitLayout.TRAY_RADIUS_LOCAL_M * CockpitLayout.CONSOLE_SCALE
        assertTrue("俯视半径=$planformRadius 超出盘面=$trayRadius", planformRadius <= trayRadius + 1e-4)
        assertTrue("俯视半径=$planformRadius 太小（应≈$trayRadius）", planformRadius >= trayRadius * 0.9)
    }

    @Test
    fun `壳体与线框来自同一艘船`() {
        // 两份资产是同一个生成器的兄弟：缩放基准必须逐位相同，否则切换形态时模型会跳尺寸。
        val shell = loadRealShell()
        val frame =
            CockpitWireAsset.parse(locateAsset(CockpitWireAsset.ASSET_PATH)!!.readText())
        assertNotNull(frame)
        assertEquals(frame!!.scaleReferenceM, shell.scaleReferenceM, 1e-9)
        assertEquals(frame.gears.size, shell.gears.size)
        for (index in frame.gears.indices) {
            assertEquals(frame.gears[index].name, shell.gears[index].name)
            val wireHip = frame.gears[index].hipM
            val shellHip = shell.gears[index].hipM
            assertEquals("${frame.gears[index].name} 髋部 X 不一致", wireHip.x, shellHip.x, 1e-3)
            assertEquals("${frame.gears[index].name} 髋部 Y 不一致", wireHip.y, shellHip.y, 1e-3)
            assertEquals("${frame.gears[index].name} 髋部 Z 不一致", wireHip.z, shellHip.z, 1e-3)
        }
    }

    private fun loadRealShell(): ShipShell {
        val file = locateAsset(CockpitShellAsset.ASSET_PATH)
        assertNotNull("找不到 ${CockpitShellAsset.ASSET_PATH}（工作目录=${File(".").absolutePath}）", file)
        val shell = CockpitShellAsset.parse(file!!.readText())
        assertNotNull("真实壳体资产解析失败", shell)
        return shell!!
    }

    private fun boundingCenter(part: ShellPart): DoubleVec3 {
        var minX = Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var minZ = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        var maxZ = -Double.MAX_VALUE
        for (vertex in part.vertices) {
            minX = minOf(minX, vertex.x)
            minY = minOf(minY, vertex.y)
            minZ = minOf(minZ, vertex.z)
            maxX = maxOf(maxX, vertex.x)
            maxY = maxOf(maxY, vertex.y)
            maxZ = maxOf(maxZ, vertex.z)
        }
        return DoubleVec3((minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2)
    }

    /** 资产在工作目录（`app/`）或仓库根下都能找到。 */
    private fun locateAsset(relative: String): File? =
        listOf(File("src/main/assets/$relative"), File("app/src/main/assets/$relative"))
            .firstOrNull { it.isFile }
}
