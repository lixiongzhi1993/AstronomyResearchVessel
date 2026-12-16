package com.spacetraveler.universe

import com.spacetraveler.universe.adapter.clusterApproachBoundingBox
import com.spacetraveler.universe.adapter.createClusterApproachMeshModel
import com.spacetraveler.universe.adapter.deepSkyTileUvRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 「星系团成员贴片网格」的回归锁（2026-12-11）。
 *
 * ## 这一层错了会长什么样
 *
 * 设备上只能看到"团好像不太对"：网格建成功、实体也在场景里，但贴片是斜的、
 * 采到了隔壁图集格、或者整片颜色被推成饱和的白。所以这里钉的是**数值事实**：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 顶点 = 4·片数 / 索引 = 6·片数 | 少写一段索引 → 网格破洞 |
 * | 每片贴片是**正方形**（对角线相等、四条边等长） | 副切线算错 → 贴片被拉成菱形 / 平行四边形 |
 * | UV 落在该图集格内 | 双线性采样取到隔壁格的图案（"别人的旋臂"） |
 * | 顶点色各通道 ≤ 1、alpha = 1 | HDR 颜色被截断成白块 / 加法把 alpha 乘两遍 |
 * | 位置都在包围盒内 | 视锥整体剔除（层建好了、画面里什么都没有） |
 * | 转角真的把贴片转开了 | 整屏"正着摆"（一眼读出复制粘贴） |
 *
 * 布局本身（片数 / 半径带 / 模糊层）由 `GalaxyClusterApproachLayoutTest` 锁。
 */
class GalaxyClusterMeshTest {

    /** 团半径 3 m：与 `WarpApproachTimeline.MODEL_DISK_RADIUS_M` 同一个渲染半径。 */
    private val clusterRadiusM = 3f

    /** 一层测试贴片：两片，转角不同（0° 与 30°）。 */
    private fun shellOf(sprites: List<ClusterApproachSprite>, blurred: Boolean = false) =
        ClusterApproachShell(sprites = sprites, blurred = blurred)

    /** 一片贴片：位置与尺寸都给一个可核对的整数。 */
    private fun spriteOf(
        x: Float = 0f,
        y: Float = 0f,
        z: Float = 0f,
        halfSize: Float = 0.05f,
        tileIndex: Int = TILE_ELLIPTICAL_BASE,
        rollDegrees: Float = 0f,
        isPoint: Boolean = false,
    ) = ClusterApproachSprite(
        x = x,
        y = y,
        z = z,
        halfSize = halfSize,
        tileIndex = tileIndex,
        red = 0.5f,
        green = 0.4f,
        blue = 0.3f,
        rollDegrees = rollDegrees,
        isPoint = isPoint,
    )

    @Test
    fun `顶点与索引数必须是每片四个顶点六个索引`() {
        val model = createClusterApproachMeshModel(shellOf(listOf(spriteOf(), spriteOf(x = 0.5f))), clusterRadiusM)
        assertEquals(8, positionsOf(model).size)
        assertEquals(12, model.triangleIndices.size)
        assertEquals(positionsOf(model).size, colorsOf(model).size)
        assertEquals(positionsOf(model).size, uvsOf(model).size)
        assertEquals(positionsOf(model).size, model.normals?.size)
    }

    @Test
    fun `每片贴片必须是正方形 不因转角被拉歪`() {
        // 30° 是最容易把副切线算错的角度（两条轴不等长 / 不正交都会露出来）
        val model = createClusterApproachMeshModel(shellOf(listOf(spriteOf(halfSize = 0.05f, rollDegrees = 30f))), clusterRadiusM)
        val corners = positionsOf(model).take(4)
        val side01 = distance(corners[0], corners[1])
        val side12 = distance(corners[1], corners[2])
        val side23 = distance(corners[2], corners[3])
        val side30 = distance(corners[3], corners[0])
        // 半边长 0.05 × 团半径 3 m = 0.15 m ⇒ 边长 0.3 m
        assertEquals(0.3f, side01, 1e-4f)
        assertEquals(side01, side12, 1e-4f)
        assertEquals(side01, side23, 1e-4f)
        assertEquals(side01, side30, 1e-4f)
        // 对角线² = 2 × 边长²（正方形）。菱形 / 平行四边形在这里会露馅
        assertEquals(2f * side01 * side01, distance(corners[0], corners[2]) * distance(corners[0], corners[2]), 1e-3f)
        // 转角必须真的发生：30° 下横轴不再是 ±X
        val tangentX = (corners[1].x - corners[0].x) / (2f * 0.15f)
        assertTrue("转角没生效（横轴 X 分量 $tangentX 应约为 cos30°=0.866）", abs(tangentX - 0.866f) < 0.01f)
    }

    @Test
    fun `UV 必须落在该图集格里`() {
        val tileIndex = 5
        val model = createClusterApproachMeshModel(shellOf(listOf(spriteOf(tileIndex = tileIndex))), clusterRadiusM)
        val rect = deepSkyTileUvRect(tileIndex)
        uvsOf(model).forEach { uv ->
            assertTrue("u 越界：${uv.x}", uv.x >= rect.u0 - 1e-5f && uv.x <= rect.u1 + 1e-5f)
            assertTrue("v 越界：${uv.y}", uv.y >= rect.v0 - 1e-5f && uv.y <= rect.v1 + 1e-5f)
        }
    }

    @Test
    fun `烘了色的图集格 顶点色必须是灰阶`() {
        // 星系格（0–25）的色度已经烘进像素；顶点色再带色相会叠成一块饱和的色板
        val bakedTile = galaxyTileOf(GalaxyMorphology(GalaxyClass.SPIRAL, 2))
        val model = createClusterApproachMeshModel(shellOf(listOf(spriteOf(tileIndex = bakedTile))), clusterRadiusM)
        val color = colorsOf(model).first()
        assertEquals(color.red, color.green, 1e-4f)
        assertEquals(color.green, color.blue, 1e-4f)
        assertEquals(1f, color.alpha, 1e-6f)
        assertTrue("亮度必须 > 0（否则整层看不见）", color.red > 0f)
    }

    @Test
    fun `柔边层只是布局标记 不改顶点色规则`() {
        val sprites = listOf(spriteOf(tileIndex = TILE_REFLECTION_HAZE))
        val sharp = createClusterApproachMeshModel(shellOf(sprites, blurred = false), clusterRadiusM)
        val blurred = createClusterApproachMeshModel(shellOf(sprites, blurred = true), clusterRadiusM)
        // 边缘模糊是"布局层换更暗更柔的格"，不是网格层改色：两层顶点色必须逐位相同
        assertEquals(colorsOf(sharp), colorsOf(blurred))
        val color = colorsOf(blurred).first()
        // 反射星云晕格已烘色 ⇒ 顶点色只剩亮度（灰阶），色相由贴图像素承担
        assertEquals(color.red, color.green, 1e-4f)
        assertEquals(color.green, color.blue, 1e-4f)
    }

    @Test
    fun `光点保留色相 只承担亮度`() {
        val model =
            createClusterApproachMeshModel(
                shellOf(listOf(spriteOf(tileIndex = TILE_STAR_GRAINS, isPoint = true))),
                clusterRadiusM,
            )
        val color = colorsOf(model).first()
        // 星团颗粒格没烘色 ⇒ 顶点色仍带色相（红 > 绿 > 蓝 的暖白）
        val glow = deepSkyTileUvRect(TILE_SOFT_GLOW)
        val uv = uvsOf(model)
        val width = (uv.maxOf { it.x } - uv.minOf { it.x }) / (glow.u1 - glow.u0)
        assertTrue("小于几像素的光点只采样光核", width in 0.12f..0.25f)
        assertTrue(uv.all { it.x in glow.u0..glow.u1 && it.y in 0.35f..0.65f })
        assertTrue("光点不该被压成灰阶", color.red > color.blue)
        assertTrue(color.red <= 1f && color.green <= 1f && color.blue <= 1f)
    }

    @Test
    fun `所有顶点必须在包围盒内`() {
        val sprites =
            listOf(
                spriteOf(x = 0.9f, y = -0.2f, z = 0.3f, halfSize = 0.06f),
                spriteOf(x = -0.5f, y = 0.7f, z = -0.4f, halfSize = 0.04f),
            )
        val model = createClusterApproachMeshModel(shellOf(sprites), clusterRadiusM)
        val box = clusterApproachBoundingBox(clusterRadiusM)
        positionsOf(model).forEach { position ->
            assertTrue(
                "顶点 ${position.x},${position.y},${position.z} 越出包围盒",
                position.x in box.min.x..box.max.x &&
                    position.y in box.min.y..box.max.y &&
                    position.z in box.min.z..box.max.z,
            )
        }
    }

    @Test
    fun `坏数据被跳过 而不是把整块网格写成 NaN`() {
        val bad = spriteOf().copy(x = Float.NaN, halfSize = Float.NaN)
        val model = createClusterApproachMeshModel(shellOf(listOf(bad, spriteOf())), clusterRadiusM)
        // 只留下那一片好的
        assertEquals(4, positionsOf(model).size)
        positionsOf(model).forEach { assertTrue(it.x.isFinite() && it.y.isFinite() && it.z.isFinite()) }
    }

    @Test
    fun `同输入逐位相同`() {
        val sprites = listOf(spriteOf(x = 0.2f, rollDegrees = 120f), spriteOf(x = -0.3f, rollDegrees = 240f))
        val first = createClusterApproachMeshModel(shellOf(sprites), clusterRadiusM)
        val second = createClusterApproachMeshModel(shellOf(sprites), clusterRadiusM)
        assertEquals(positionsOf(first), positionsOf(second))
        assertEquals(colorsOf(first), colorsOf(second))
        assertEquals(uvsOf(first), uvsOf(second))
    }

    /** 取顶点位置（`MeshModel.positions` 可空：没顶点就没有网格）。 */
    private fun positionsOf(model: com.pico.spatial.core.ecs.resource.MeshModel): List<com.pico.spatial.core.math.Vector3> =
        model.positions ?: throw AssertionError("团贴片网格必须带顶点位置")

    /** 取顶点色（`MeshModel.colors` 可空：没顶点色就采不到任何颜色，直接判失败）。 */
    private fun colorsOf(model: com.pico.spatial.core.ecs.resource.MeshModel): List<com.pico.spatial.core.math.Color4> =
        model.colors ?: throw AssertionError("团贴片网格必须带顶点色：亮度全靠它")

    /** 取 UV（`MeshModel.uv0` 可空：没 UV 就采不到形态图集，星系会变成纯色方块）。 */
    private fun uvsOf(model: com.pico.spatial.core.ecs.resource.MeshModel): List<com.pico.spatial.core.math.Vector2> =
        model.uv0 ?: throw AssertionError("团贴片网格必须带 UV：没有 UV 就采不到形态图集")

    /** 两个顶点之间的直线距离（米）。 */
    private fun distance(a: com.pico.spatial.core.math.Vector3, b: com.pico.spatial.core.math.Vector3): Float =
        hypot(hypot(a.x - b.x, a.y - b.y).toDouble(), (a.z - b.z).toDouble()).toFloat()
}
