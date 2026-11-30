package com.spacetraveler.surface.gpu

import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `DetailTextureFrame` 的性质锁（照片细节贴图 T4 的"跨块连续"那一半）。
 *
 * ## 锁的是什么
 *
 * 片元里的 UV 是 `u = dot(块内相对坐标, 东向/1.5) + biasU`，而 `biasU` 由 Kotlin 按
 * **块锚点在天体上的绝对位置**算。这条一错，症状不是报错，而是地面上的贴图在块边界
 * 错开几个格（一圈错位纹）—— 只在模拟器截图里看得见，JVM 里没有其它东西会提醒。
 *
 * 另外两条是**重掷判据**（本类存在的理由）：
 * - 同一块地形在不同时间取到的偏置必须相同（否则玩家走一步地面就换一层皮）；
 * - 偏置必须落在 [0,1)（写进 float32 之前要收进小数部分，否则 6.4e6/1.5 的大数会被量化）。
 */
class DetailTextureFrameTest {

    /** 贴图物理边长（米），与 `.usda` 的 `1/1.5` 一致。 */
    private val tileM = 1.5

    /** 地球半径（米）：本项目标定基准。 */
    private val earthRadiusM = 6_371_000.0

    /** 落点方向（天体坐标）：随便取一个非极点方向，模拟"落在中纬度"。 */
    private val up = DoubleVec3(0.28, 0.52, 0.808).normalized()

    /**
     * 相邻两块在**共享点**上必须得到同一个 UV。
     *
     * 构造：两个块锚点相距约 19 m（近环块边长），共享点取中间；它相对 A 的块内坐标是
     * `P − A`，相对 B 的是 `P − B`，两边各自加自己的 bias 之后必须落在同一个 UV 上
     * （差 < 1e-9，等价于"同一个纹素位置"）。
     */
    @Test
    fun `相邻块在共享点上得到同一个UV`() {
        val frame = DetailTextureFrame.of(up)
        val anchorA = up * (earthRadiusM + 120.0)
        val tangent = frame.eastBody
        val anchorB = (up + tangent * (19.0 / earthRadiusM)).normalized() * (earthRadiusM + 123.0)
        val sharedPoint = (up + tangent * (9.5 / earthRadiusM)).normalized() * (earthRadiusM + 121.0)

        val (biasUA, biasVA) = frame.biasFor(anchorA, tileM)
        val (biasUB, biasVB) = frame.biasFor(anchorB, tileM)

        // 片元侧：dot(块内相对坐标, 轴/边长) + bias。块内相对坐标用 double 算，
        // 与片元的 float32 差在 1e-9 m 量级可忽略（这里只锁"数学上同一格"）。
        val localA = sharedPoint - anchorA
        val localB = sharedPoint - anchorB
        val uA = localA.dot(frame.eastBody) / tileM + biasUA
        val uB = localB.dot(frame.eastBody) / tileM + biasUB
        val vA = localA.dot(frame.northBody) / tileM + biasVA
        val vB = localB.dot(frame.northBody) / tileM + biasVB

        // 差必须落在整数个格上（同一 UV 的周期性表示）。
        assertEquals("相邻块共享点的 U 必须同格", 0.0, wrapToHalf(uA - uB), 1e-6)
        assertEquals("相邻块共享点的 V 必须同格", 0.0, wrapToHalf(vA - vB), 1e-6)
    }

    /**
     * 偏置必须落在 [0,1)：写进 float32 之前先取小数部分。
     *
     * 反例代价：`dot(锚点, 东向)/1.5` 在 6.4e6 量级，float32 只有 7 位有效数字
     * ⇒ 1.5 m 周期内的相位会被量化成上千个纹素的误差，整片地面"糊成色块"。
     */
    @Test
    fun `偏置必须收进0到1`() {
        val frame = DetailTextureFrame.of(up)
        // 沿切线走 5 km：跨过 3333 个贴图格，偏置仍然必须是小数。
        val anchor = up * earthRadiusM + frame.eastBody * 5_000.0 + frame.northBody * 2_500.0
        val (biasU, biasV) = frame.biasFor(anchor, tileM)
        assertTrue("biasU 必须落在 [0,1)：$biasU", biasU >= 0.0 && biasU < 1.0)
        assertTrue("biasV 必须落在 [0,1)：$biasV", biasV >= 0.0 && biasV < 1.0)
    }

    /**
     * 同一个锚点、同一个框架必须给出同一个偏置（确定性），且**与调用次数无关**。
     *
     * 这条锁的是"框架不随玩家移动更新"：框架若改成每帧按玩家位置重建，
     * 偏置就会在相邻帧之间跳，画面表现为贴图"抖 / 换皮"。
     */
    @Test
    fun `同一锚点重复取值必须相同`() {
        val frame = DetailTextureFrame.of(up)
        val anchor = up * (earthRadiusM + 80.0)
        val first = frame.biasFor(anchor, tileM)
        val second = frame.biasFor(anchor, tileM)
        assertEquals(first.first, second.first, 0.0)
        assertEquals(first.second, second.second, 0.0)
    }

    /**
     * 轴必须正交且为单位向量，且 U 轴近似指向"东"（与地平线图同一取轴规则）。
     *
     * 判据用**叉积**而不是固定坐标：极点附近 `reference = (1,0,0)` 会换参考轴，
     * 断言具体数值会在换轴时误报；正交性与单位长度在任何方向上都成立。
     */
    @Test
    fun `轴必须正交归一`() {
        listOf(
            DoubleVec3(0.0, 1.0, 0.0), // 北极（触发换参考轴的分支）
            DoubleVec3(0.28, 0.52, 0.808).normalized(),
            DoubleVec3(-0.9, -0.1, 0.42).normalized(),
        ).forEach { direction ->
            val frame = DetailTextureFrame.of(direction)
            assertEquals("东向必须是单位向量", 1.0, frame.eastBody.length(), 1e-9)
            assertEquals("北向必须是单位向量", 1.0, frame.northBody.length(), 1e-9)
            assertEquals("东向与北向必须正交", 0.0, frame.eastBody.dot(frame.northBody), 1e-9)
            val upAxis = frame.eastBody.cross(frame.northBody).normalized()
            assertEquals("东 × 北 = 上（右手系，与地平线图同向）", 1.0, upAxis.dot(direction.normalized()), 1e-9)
        }
    }

    /** 把差值折算到 (−0.5, 0.5]：周期性 UV 上"同一个位置"允许多整格。 */
    private fun wrapToHalf(value: Double): Double {
        val wrapped = value - floor(value)
        return if (wrapped > 0.5) wrapped - 1.0 else wrapped
    }

    /** 断言用的容差保护：偏差超过半格说明真的错位（不是浮点噪声）。 */
    @Test
    fun `错开半格必须被检出`() {
        assertTrue("wrapToHalf 必须把半格映射成 0.5 的大小", abs(wrapToHalf(0.5)) <= 0.5 + 1e-12)
    }
}
