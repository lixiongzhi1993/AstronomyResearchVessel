package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyTint
import com.spacetraveler.universe.adapter.createClosedSkyLineMeshModel
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 世界视界线（闭合细线）的网格锁。
 *
 * ## 为什么这条需要锁
 *
 * 线宽与闭合这两件事**都不会报错**，只会表现为画面里读不出来：
 *
 * - 漏闭合 ⇒ 环上少一段，缺口落在正后方时在截图里几乎看不见（最典型的"以为画对了"）；
 * - 线宽算成"米"而不是"角" ⇒ 贴着地平线时是一根几十像素的粗带，飞高之后又细成一条丝，
 *   而这两帧之间没有任何日志能说明它变了。
 *
 * 所以这里直接量**顶点相对环方向的角偏移**：它必须恒等于 `halfWidthDegrees`，
 * 与天球半径、与环的角半径都无关。
 */
class ClosedSkyLineMeshTest {

    /** 一圈闭合采样方向：赤道面上，半径方向 XZ，轴 = Y。 */
    private fun ring(segments: Int = 64): List<Vec3> =
        (0 until segments).map { index ->
            val azimuth = index.toDouble() / segments * Math.PI * 2.0
            Vec3(
                cos(azimuth).toFloat(),
                0f,
                Math.sin(azimuth).toFloat(),
            )
        }

    /** 单位向量的夹角（度）。 */
    private fun angleDegrees(from: Vec3, to: Vec3): Float {
        val length = sqrt(to.x * to.x + to.y * to.y + to.z * to.z)
        val dot = (Vec3.dot(from, to) / length).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(dot.toDouble())).toFloat()
    }

    @Test
    fun `闭合细线把最后一段也接上`() {
        // 与生产同一个段数（`WORLD_HORIZON_SEGMENTS = 128`，每段 2.81°）
        val directions = ring(segments = 128)
        val model = createClosedSkyLineMeshModel(directions, radiusM = 100f, halfWidthDegrees = 0.10f, tint = TINT)
        // 128 个方向 ⇒ 128 段（含首尾相接那一段）；漏闭合时只有 127 段
        assertEquals("段数必须等于方向数", 128 * 2, model.positions.size)
        assertEquals(128 * 6, model.triangleIndices.size)
        assertEquals("法线与顶点一一对应", model.positions.size, model.normals?.size ?: 0)
        assertEquals("顶点色与顶点一一对应", model.positions.size, model.colors?.size ?: 0)
    }

    @Test
    fun `段数太少时整圈会被丢段阈值吃掉`() {
        // `createOrbitRingMeshModel` 会丢掉"两端夹角 > 6°"的段（防止弦切进天球）。
        // 360/6 = 60 ⇒ 少于 60 段的整圈会一段不剩，画面上就是"这条线没画出来"。
        // 生产用 128 段（2.81°），这条锁是为了防止有人为了省顶点把它调到 32/48。
        assertTrue(
            "32 段的环必须被整圈丢掉（说明阈值真的在起作用）",
            createClosedSkyLineMeshModel(ring(segments = 32), 100f, 0.10f, TINT).positions.isEmpty(),
        )
        assertEquals(
            "60 段以上必须完整画出",
            64 * 2,
            createClosedSkyLineMeshModel(ring(segments = 64), 100f, 0.10f, TINT).positions.size,
        )
    }

    @Test
    fun `顶点角偏移恒等于线宽半角 与天球半径无关`() {
        val segments = 64
        val directions = ring(segments)
        val halfWidth = 0.10f
        // 同一个半角、两个差 100 倍的半径：屏幕上的角宽度必须一样（细线 = 玩家视角）
        for (radiusM in listOf(1f, 100f)) {
            val model = createClosedSkyLineMeshModel(directions, radiusM, halfWidth, TINT)
            assertEquals(segments * 2, model.positions.size)
            for (segment in 0 until segments) {
                val start = directions[segment]
                val end = directions[(segment + 1) % segments]
                val base = segment * 6
                val indices = model.triangleIndices
                listOf(indices[base], indices[base + 5]).forEach { index ->
                    val position = model.positions[index]
                    assertEquals(
                        "r=$radiusM 段 $segment 顶点 $index：线宽半角必须是 $halfWidth°",
                        halfWidth,
                        angleDegrees(start, Vec3(position.x, position.y, position.z)),
                        0.01f,
                    )
                }
                listOf(indices[base + 1], indices[base + 2]).forEach { index ->
                    val position = model.positions[index]
                    assertEquals(
                        "r=$radiusM 段 $segment 顶点 $index：终点侧半角必须是 $halfWidth°",
                        halfWidth,
                        angleDegrees(end, Vec3(position.x, position.y, position.z)),
                        0.01f,
                    )
                }
            }
        }
    }

    @Test
    fun `顶点色是给定色调 且亮度恒为一`() {
        val model = createClosedSkyLineMeshModel(ring(segments = 64), 100f, 0.10f, TINT)
        val colors = requireNotNull(model.colors)
        assertTrue("段数不足时这条会空转，所以先确认真的建出网格了", colors.isNotEmpty())
        // 视界线没有"近距剔除渐隐"（只有轨道线有 fades）：每一颗顶点的颜色都必须与给定色调逐位相同，
        // 且 alpha = 1。写错成 0.45 一档时这条会立刻红。
        val expected = com.pico.spatial.core.math.Color4(TINT.red, TINT.green, TINT.blue, 1f)
        colors.forEach { color -> assertEquals(expected, color) }
    }

    @Test
    fun `退化输入返回空网格而不是崩`() {
        val empty = createClosedSkyLineMeshModel(emptyList(), 100f, 0.10f, TINT)
        assertEquals(0, empty.positions.size)
        assertEquals(0, empty.triangleIndices.size)

        // 只有一个方向：闭合需要至少两个不同的点，画不出线，但也不能抛异常
        val single = createClosedSkyLineMeshModel(listOf(Vec3.UP), 100f, 0.10f, TINT)
        assertEquals(0, single.positions.size)

        // 半径为 0 / 半角为 0：整圈退化，返回空网格（不能出现 NaN 顶点）
        assertEquals(0, createClosedSkyLineMeshModel(ring(), 0f, 0.10f, TINT).positions.size)
        assertEquals(0, createClosedSkyLineMeshModel(ring(), 100f, 0f, TINT).positions.size)
    }

    @Test
    fun `重复方向只丢那一段 不产生 NaN`() {
        // 采样点重合时切线为零向量：只跳过这一段，其余段照画（否则整圈会消失）
        val directions = ArrayList(ring(segments = 64))
        directions.add(4, directions[3])
        val model = createClosedSkyLineMeshModel(directions, 100f, 0.10f, TINT)
        assertTrue("只该丢一段，不是整圈", model.positions.size >= 60 * 2)
        model.positions.forEach { position ->
            assertTrue(
                "不能出现 NaN / 原点顶点",
                position.x.isFinite() && position.y.isFinite() && position.z.isFinite() &&
                    abs(position.x) + abs(position.y) + abs(position.z) > 1e-3f,
            )
        }
    }

    private companion object {
        /** 与被测的视界线同一个色相（导航黄）。 */
        val TINT = SkyTint(1.0f, 0.86f, 0.24f)
    }
}
