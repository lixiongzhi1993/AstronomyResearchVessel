package com.spacetraveler.universe

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.TILE_SOFT_GLOW
import com.spacetraveler.universe.VoidGalaxy
import com.spacetraveler.universe.adapter.VOID_GALAXY_RADIUS_RATIO
import com.spacetraveler.universe.adapter.createVoidGalaxyMeshModel
import com.spacetraveler.universe.adapter.deepSkyTileUvRect
import com.spacetraveler.universe.adapter.voidGalaxyBoundingBox
import com.spacetraveler.universe.adapter.voidGalaxyRadiusM
import com.spacetraveler.universe.encodedLuminance
import com.spacetraveler.universe.isDeepSkyTileColorBaked
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「虚空星系的四边形建得对不对」的回归锁（BDD / TDD）。
 *
 * ## 为什么这条必须单测
 *
 * 这一层的错误**在日志里完全看不出来**：顶点数对、网格建成功、实体挂上了，
 * 只是车窗外那几个星系是错的。模拟器截不到空间层（KB C20），真机上看错一次也很难归因。
 * 能在 JVM 里钉住的是几何与 UV 的**数值事实**：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 每颗星系 4 顶点 / 6 索引 | 索引写漏一个三角形，星系变成半块 |
 * | UV 落在它自己那一格的矩形内 | 所有星系都采样格子 0（全变成同一种形态） |
 * | UV 已向内缩半个纹素 | 双线性采样取到隔壁格，星系边上来一道"别人的旋臂" |
 * | 顶点到球心的距离 ≈ 球半径 | 半径写错 → 星系跑到背景球之外（整层看不见） |
 * | 顶点色只给亮度（烘了色的格是灰阶） | 颜色乘错 / 乘两遍，团成员的亮度与色温就不对了 |
 * | 包围盒大于球半径 | 包围盒偏小会被视锥整体剔除（层装上了、什么也看不见） |
 * | 退化方向被跳过 | 零向量归一化会得到 NaN 顶点，整块网格报错或渲染成花屏 |
 */
class VoidGalaxyMeshTest {

    /** 天球方向样本：一个朝前、一个朝上（后者走切平面退化分支）。 */
    private fun sampleGalaxies(): List<VoidGalaxy> =
        listOf(
            VoidGalaxy(
                direction = Vec3.FORWARD,
                halfAngleDegrees = 1.2f,
                tileIndex = 12,
                red = 0.5f,
                green = 0.6f,
                blue = 0.8f,
                label = "团成员甲",
            ),
            VoidGalaxy(
                direction = Vec3.UP,
                halfAngleDegrees = 0.7f,
                tileIndex = 4,
                red = 0.78f,
                green = 0.64f,
                blue = 0.48f,
                label = "团成员乙",
            ),
        )

    @Test
    fun `每颗星系四个顶点六个索引`() {        val galaxies = sampleGalaxies()
        val model = createVoidGalaxyMeshModel(galaxies, 9.8f)
        assertEquals(galaxies.size * 4, model.positions.size)
        assertEquals(galaxies.size * 4, uvs(model).size)
        assertEquals(galaxies.size * 4, colors(model).size)
        assertEquals(galaxies.size * 6, model.triangleIndices.size)
    }

    @Test
    fun `UV 落在各自那一格的矩形内`() {
        val galaxies = sampleGalaxies()
        val model = createVoidGalaxyMeshModel(galaxies, 9.8f)
        galaxies.forEachIndexed { index, galaxy ->
            val rect = deepSkyTileUvRect(galaxy.tileIndex)
            // 这颗星系的 4 个 UV
            val quad = (index * 4 until index * 4 + 4).map { uvs(model)[it] }
            quad.forEach { uv ->
                assertTrue(
                    "「${galaxy.label}」的 u=${uv.x} 跑出了格 ${galaxy.tileIndex} 的 [${
                        "%.4f".format(rect.u0)
                    }, ${"%.4f".format(rect.u1)}]",
                    uv.x >= rect.u0 - 1e-6f && uv.x <= rect.u1 + 1e-6f,
                )
                assertTrue(
                    "「${galaxy.label}」的 v=${uv.y} 跑出了格 ${galaxy.tileIndex} 的 [${
                        "%.4f".format(rect.v0)
                    }, ${"%.4f".format(rect.v1)}]",
                    uv.y >= rect.v0 - 1e-6f && uv.y <= rect.v1 + 1e-6f,
                )
            }
        }
    }

    @Test
    fun `两颗星系的 UV 不同`() {
        val model = createVoidGalaxyMeshModel(sampleGalaxies(), 9.8f)
        // 格 12 与格 4 的 u 区间不相交，所以第一颗的 u 必须大于第二颗的 u
        assertTrue(
            "所有星系都采样同一格：形态全变成一样",
            uvs(model)[0].x > uvs(model)[4].x,
        )
    }

    @Test
    fun `顶点到球心的距离等于球半径`() {
        val radiusM = 9.8f
        val model = createVoidGalaxyMeshModel(sampleGalaxies(), radiusM)
        model.positions.forEachIndexed { index, position ->
            val distance = kotlin.math.sqrt(position.x * position.x + position.y * position.y + position.z * position.z)
            // 四边形的顶点在切平面里偏出去 tan(半角)×半径，所以距离略大于半径
            assertTrue("第 $index 个顶点到球心 $distance m，与球半径 $radiusM m 不符", distance > radiusM * 0.99f)
            assertTrue(
                "第 $index 个顶点到球心 $distance m，偏出球面太多（半角算错了）",
                distance < radiusM * 1.05f,
            )
        }
    }

    @Test
    fun `顶点色只给亮度：烘了色的格是灰阶`() {
        val galaxies = sampleGalaxies()
        val model = createVoidGalaxyMeshModel(galaxies, 9.8f)
        galaxies.forEachIndexed { index, galaxy ->
            val expected =
                if (isDeepSkyTileColorBaked(galaxy.tileIndex)) {
                    // 色度已经烘进形态图集（核球偏红 / 旋臂偏蓝），顶点色再带颜色就会染两遍
                    val gray = encodedLuminance(galaxy.red, galaxy.green, galaxy.blue)
                    Color4(gray, gray, gray, 1f)
                } else {
                    Color4(galaxy.red, galaxy.green, galaxy.blue, 1f)
                }
            repeat(4) { vertexOffset ->
                assertEquals(
                    "「${galaxy.label}」第 $vertexOffset 个顶点的颜色与约定不一致（乘错 / 乘了两遍）",
                    expected,
                    colors(model)[index * 4 + vertexOffset],
                )
            }
        }
    }

    @Test
    fun `没烘色的格仍用输入的色度`() {
        // 格 26（弥散辉光）被"形态未知的星系"共用，贴图是灰阶，颜色只能由顶点色给
        val galaxy =
            VoidGalaxy(
                direction = Vec3.FORWARD,
                halfAngleDegrees = 1f,
                tileIndex = TILE_SOFT_GLOW,
                red = 0.7f,
                green = 0.8f,
                blue = 0.9f,
                label = "形态未知",
            )
        val model = createVoidGalaxyMeshModel(listOf(galaxy), 9.8f)
        assertEquals(
            "灰阶格应原样使用输入的色度",
            Color4(0.7f, 0.8f, 0.9f, 1f),
            colors(model)[0],
        )
    }

    @Test
    fun `法线朝球心`() {
        val model = createVoidGalaxyMeshModel(sampleGalaxies(), 9.8f)
        val normal = normals(model)[0]
        // 第一颗朝 `Vec3.FORWARD`：法线必须与它反向（朝球心），
        // 这样从房间内部任何角度看都是正面（与星点 / 深空同一约定）
        val forward = Vec3.FORWARD.normalized()
        val dot = normal.x * forward.x + normal.y * forward.y + normal.z * forward.z
        assertEquals("法线必须与方向反向（dot = −1），实际 dot = $dot", -1f, dot, 1e-4f)
    }

    @Test
    fun `退化方向被跳过`() {
        val galaxies =
            listOf(
                VoidGalaxy(
                    direction = Vec3(0f, 0f, 0f),
                    halfAngleDegrees = 1f,
                    tileIndex = 12,
                    red = 1f,
                    green = 1f,
                    blue = 1f,
                    label = "坏方向",
                ),
            )
        val model = createVoidGalaxyMeshModel(galaxies, 9.8f)
        assertEquals("零向量方向必须整颗跳过，不能画出 NaN 顶点", 0, model.positions.size)
    }

    @Test
    fun `包围盒比球半径大且以原点为中心`() {
        val radiusM = 9.8f
        val box = voidGalaxyBoundingBox(radiusM)
        // `javap` 确认构造器是 `(center, halfExtent)`，min/max = center ∓ halfExtent。
        // 中心必须是原点：传 (−e,−e,−e) 会得到 [−2e, 0] 这样一个偏一侧的盒子
        assertTrue(
            "包围盒偏小会被视锥整体剔除：层装上了、什么也看不见",
            box.max.x > radiusM && box.max.y > radiusM && box.max.z > radiusM,
        )
        assertTrue(
            "包围盒必须关于原点对称：中心给错了会只盖住半个天球",
            box.min.x < -radiusM && box.min.y < -radiusM && box.min.z < -radiusM,
        )
    }

    @Test
    fun `虚空星系层比深空层靠内`() {
        // 团成员在物理上比"背景里的遥远星系"近，所以半径必须略小
        assertTrue(
            "虚空星系层不能跑到深空层外面：${voidGalaxyRadiusM(9.8f)}",
            voidGalaxyRadiusM(9.8f) < 9.8f,
        )
        assertEquals(9.8f * VOID_GALAXY_RADIUS_RATIO, voidGalaxyRadiusM(9.8f), 1e-6f)
    }
}

/**
 * 取模型里的 UV 列表。
 *
 * `MeshModel.uv0` 是**可空**的（有些网格不带 UV），而本层没有 UV 就采不到形态图集、
 * 星系会变成一块纯色方块 —— 所以这里直接断言它存在，而不是在测试里写 `!!`。
 *
 * @param model 被检查的模型
 * @return UV 列表（每个顶点一个）
 */
private fun uvs(model: MeshModel): List<Vector2> =
    model.uv0 ?: throw AssertionError("虚空星系网格必须带 UV：没有 UV 就采不到形态图集")

/**
 * 取模型里的顶点色列表。
 *
 * @param model 被检查的模型
 * @return 顶点色（每个顶点一个）
 */
private fun colors(model: MeshModel): List<Color4> =
    model.colors ?: throw AssertionError("虚空星系网格必须带顶点色：颜色决定星系的亮度与色温")

/**
 * 取模型里的法线列表。
 *
 * @param model 被检查的模型
 * @return 法线（每个顶点一个）
 */
private fun normals(model: MeshModel): List<Vector3> =
    model.normals ?: throw AssertionError("虚空星系网格必须带法线：四边形要朝球心才在任何角度都是正面")

