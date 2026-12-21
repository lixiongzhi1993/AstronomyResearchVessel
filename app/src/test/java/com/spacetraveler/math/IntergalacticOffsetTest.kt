package com.spacetraveler.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 团外深空位移向量的锁（BUG-0198 的位置积分部分）。
 *
 * 只锁三件事：
 * 1. **逐帧沿当帧方向累加**（拐弯不能把轨迹折成直线）；
 * 2. 负值 / 非有限不推进（不允许把船"拉回去"或写成 NaN）；
 * 3. 加回锚点时逐分量相加、不丢精度（1e9 ly 量级仍能分辨一帧的位移）。
 */
class IntergalacticOffsetTest {

    @Test
    fun `沿同一个方向累加等价于标量累加`() {
        val direction = Vec3(1f, 0f, 0f)
        val offset =
            IntergalacticOffset.ZERO
                .advancedBy(direction, 2.5)
                .advancedBy(direction, 1.5)
        assertEquals("X 分量应是 4 ly", 4.0, offset.xLy, 1e-12)
        assertEquals("没有侧向位移", 0.0, offset.yLy, 0.0)
        assertEquals(0.0, offset.zLy, 0.0)
    }

    @Test
    fun `先向前再向右是折线而不是射线`() {
        // 前 = −Z（与 Vec3.FORWARD 同向），右 = +X
        val offset =
            IntergalacticOffset.ZERO
                .advancedBy(Vec3(0f, 0f, -1f), 3.0)
                .advancedBy(Vec3(1f, 0f, 0f), 4.0)
        assertEquals(4.0, offset.xLy, 1e-12)
        assertEquals(-3.0, offset.zLy, 1e-12)
        assertEquals("折线的长度必须是 5（3-4-5），不是 7", 5.0, offset.lengthLy, 1e-12)
    }

    @Test
    fun `负值与非有限的里程不推进`() {
        val offset = IntergalacticOffset(1.0, 2.0, 3.0)
        assertEquals(offset, offset.advancedBy(Vec3(1f, 0f, 0f), -5.0))
        assertEquals(offset, offset.advancedBy(Vec3(1f, 0f, 0f), Double.NaN))
        assertEquals(offset, offset.advancedBy(Vec3(1f, 0f, 0f), Double.POSITIVE_INFINITY))
        assertEquals(offset, offset.advancedBy(Vec3(1f, 0f, 0f), 0.0))
    }

    @Test
    fun `零位移加回锚点就是锚点本身`() {
        val anchor = UniversalPosition(1000.0, -250.0, 12.5)
        assertEquals(anchor, IntergalacticOffset.ZERO.from(anchor))
    }

    @Test
    fun `一亿光年外仍能分辨一帧的位移`() {
        val anchor = UniversalPosition(1.0e8, 0.0, 0.0)
        val moved = IntergalacticOffset(1.0e-4, 0.0, 0.0).from(anchor)
        assertEquals(
            "1e8 ly 上 Float 的间隔约 8 ly，Double 必须能分辨 1e-4 ly（容差取 1e-7 = 该量级 ULP 的几倍）",
            1.0e-4,
            moved.xLy - anchor.xLy,
            1e-7,
        )
    }

    @Test
    fun `方向向量不必归一化也能按分量累加`() {
        // 调用方保证单位向量，这里只锁"按分量乘"这一条：长度 2 的方向乘 1 ly 得 2 ly
        val offset = IntergalacticOffset.ZERO.advancedBy(Vec3(2f, 0f, 0f), 1.0)
        assertTrue("不做隐式归一化（那是调用方的职责）", offset.xLy > 1.999)
    }
}
