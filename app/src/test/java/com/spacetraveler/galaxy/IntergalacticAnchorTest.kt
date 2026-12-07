package com.spacetraveler.galaxy

import com.spacetraveler.math.UniversalPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 越界锚点的锁（BUG-0198）：把"盘内径向飞出去的距离"折到星图坐标上。
 *
 * 核心不变式：**缩放后到中心的距离必须正好等于越界半径**（与 `GalacticOdometry`
 * 判越界用的是同一个数），方向保持原样。
 */
class IntergalacticAnchorTest {

    /** 太阳系在星图上的位置量级：8.15 kpc ≈ 26.6 kly。 */
    private val homePosition = UniversalPosition(26_582.0, 0.0, 0.0)

    @Test
    fun `锚点半径等于越界半径且方向不变`() {
        val boundaryKpc = 18.0
        val anchor = IntergalacticAnchor.of(homePosition, boundaryKpc)
        val expectedLy = boundaryKpc * GalacticOdometry.LIGHT_YEARS_PER_KPC
        assertEquals("到银心的距离必须等于越界半径", expectedLy, anchor.lengthLy, 1e-6)
        assertEquals("方向不许变（仍沿 +X）", 0.0, anchor.yLy, 0.0)
        assertEquals(0.0, anchor.zLy, 0.0)
        assertTrue("必须是向外推，不是往里缩", anchor.xLy > homePosition.xLy)
    }

    @Test
    fun `越界半径小于当前位置时按半径缩回`() {
        // 理论上不该发生（越界半径 > 母星系半径），但函数必须自洽：永远是"缩放到目标半径"
        val anchor = IntergalacticAnchor.of(homePosition, 4.0)
        assertEquals(
            4.0 * GalacticOdometry.LIGHT_YEARS_PER_KPC,
            anchor.lengthLy,
            1e-6,
        )
    }

    @Test
    fun `半径非正或非有限时原样返回`() {
        assertEquals(homePosition, IntergalacticAnchor.of(homePosition, 0.0))
        assertEquals(homePosition, IntergalacticAnchor.of(homePosition, -3.0))
        assertEquals(homePosition, IntergalacticAnchor.of(homePosition, Double.NaN))
    }

    @Test
    fun `位置在原点时原样返回`() {
        // 原点没有方向可缩放：**且不给方向**时原样返回，让调用方按"没有锚点"处理，而不是除零
        val origin = UniversalPosition(0.0, 0.0, 0.0)
        assertEquals(origin, IntergalacticAnchor.of(origin, 18.0))
    }

    @Test
    fun `母星系在原点时按航向补边界半径`() {
        // 2026-12-05 实测形态：母星系的星图坐标就是原点，越界后锚点被算成 0 →
        // 存档写成"在银心"→ 重启判坏数据丢掉（BUG-0198）。补航向后必须落在边界半径上。
        val origin = UniversalPosition(0.0, 0.0, 0.0)
        val boundaryKpc = 18.0
        val heading = com.spacetraveler.math.Vec3(0f, 0f, -1f)
        val anchor = IntergalacticAnchor.of(origin, boundaryKpc, heading)
        val expectedLy = boundaryKpc * GalacticOdometry.LIGHT_YEARS_PER_KPC
        assertEquals("到银心的距离等于边界半径", expectedLy, anchor.lengthLy, 1e-6)
        assertEquals("方向取航向（−Z）", -expectedLy, anchor.zLy, 1e-6)
        assertEquals(0.0, anchor.xLy, 1e-9)
    }

    @Test
    fun `原点加零向量航向仍原样返回`() {
        // 拿不到航向时不许编方向：保持旧行为（调用方按无锚点处理）
        val origin = UniversalPosition(0.0, 0.0, 0.0)
        assertEquals(origin, IntergalacticAnchor.of(origin, 18.0, com.spacetraveler.math.Vec3.ZERO))
    }

    @Test
    fun `位置含非有限分量时原样返回`() {
        val broken = UniversalPosition(Double.NaN, 0.0, 0.0)
        assertEquals(broken, IntergalacticAnchor.of(broken, 18.0))
    }

    @Test
    fun `盘面外的位置按比例缩放保持高度比例`() {
        // 越界点未必贴盘面：y 分量要按同一个比例缩放，不能单独置 0
        val above = UniversalPosition(20_000.0, 1_000.0, 0.0)
        val anchor = IntergalacticAnchor.of(above, 18.0)
        val ratio = anchor.yLy / anchor.xLy
        assertEquals("x/y 比例必须保持", 1_000.0 / 20_000.0, ratio, 1e-12)
    }
}
