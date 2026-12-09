package com.spacetraveler.tablet

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 眼追位姿的可用判据（BUG-0307 的第一条纯函数锁）。
 *
 * 真机读数出现过 `EYE-RAY 起点=(0,0,0)`：平台在"还没有数据"时给的是全零位姿，
 * 照直用会得到一条离眼睛两米开外的假注视射线，高亮与落点就会来回跳。
 *
 * 这里锁四件事：
 * 1. 占位零值起点（`(0,0,0)`）必须拒绝；
 * 2. 到量零向量 / NaN 必须拒绝；
 * 3. 正常的眼球位姿必须放行（不能因为加锁把真数据也挡掉）；
 * 4. 容差是毫米级 —— 玩家恰好站在 Stage 原点附近（x/z 接近 0，眼高 1 m 以上）不能被误杀。
 */
class EyeRayUsableTest {

    @Test
    fun `占位零值位姿被拒绝`() {
        assertFalse(
            "平台首帧给的就是这个：起点全零 + 单位四元数算出的 (0,0,-1)",
            eyeRayUsable(Vec3.ZERO, Vec3(0f, 0f, -1f)),
        )
    }

    @Test
    fun `正常眼球位姿被放行`() {
        assertTrue(
            "站着看正前方：眼球在脚上方 1.6 m",
            eyeRayUsable(Vec3(0f, 1.6f, 0f), Vec3(0f, 0f, -1f)),
        )
    }

    @Test
    fun `玩家站在原点附近但眼高正常时 仍然可用`() {
        assertTrue(
            "x/z 接近 0 不代表占位值：判据看的是三个分量同时为零",
            eyeRayUsable(Vec3(0.00002f, 1.55f, -0.00003f), Vec3(0f, 0f, -1f)),
        )
    }

    @Test
    fun `方向退化时被拒绝`() {
        assertFalse(
            "四元数坏掉时 normalized 返回零向量",
            eyeRayUsable(Vec3(0f, 1.6f, 0f), Vec3.ZERO),
        )
    }

    @Test
    fun `分量不是有限数时被拒绝`() {
        assertFalse(
            "NaN 起点是换算出错，不是位姿",
            eyeRayUsable(Vec3(Float.NaN, 1.6f, 0f), Vec3(0f, 0f, -1f)),
        )
        assertFalse(
            "Inf 方向不能当射线",
            eyeRayUsable(Vec3(0f, 1.6f, 0f), Vec3(Float.POSITIVE_INFINITY, 0f, 0f)),
        )
    }

    @Test
    fun `注视方向本身算得出来时才有意义`() {
        // 单位四元数 → 局部 −Z 就是世界 −Z（与 `eyeGazeDirection` 的约定一致）
        val direction = eyeGazeDirection(com.spacetraveler.math.FlightQuat(0f, 0f, 0f, 1f))

        assertTrue("单位四元数不该退化成零向量", direction.length() > 0.9f)
        assertTrue(eyeRayUsable(Vec3(0f, 1.6f, 0f), direction))
    }
}
