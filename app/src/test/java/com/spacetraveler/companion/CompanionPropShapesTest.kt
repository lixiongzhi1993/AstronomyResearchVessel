package com.spacetraveler.companion

import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 两件可抓放道具的抓握几何（需求 2026-12-11 第 5、8 条）。
 *
 * 锁的是**不变式**，不是当时的数字：
 * 1. 锚点在实物几何中心（不是底面）—— 否则手伸到杆顶 / 花盆口会判不进去；
 * 2. 杆转过 90° 后，壳的长边跟着转到 X 上 —— 这就是"偏航必须参与壳"的全部意义；
 * 3. 壳的半长 = 实物半尺寸 —— 杆端外侧的空气不算贴住。
 */
class CompanionPropShapesTest {

    /** 米级比较容差：单精度在 0.5 m 量级上的残差远小于 1 mm。 */
    private val eps = 1e-4f

    private fun assertVec(expected: Vec3, actual: Vec3, label: String) {
        assertEquals("$label.x", expected.x, actual.x, eps)
        assertEquals("$label.y", expected.y, actual.y, eps)
        assertEquals("$label.z", expected.z, actual.z, eps)
    }

    /** 锚点 = 底座 + 半高（杆 / 花各自按自己的高度算）。 */
    @Test
    fun `anchors sit at geometric centre above base`() {
        val base = Vec3(1f, 0.39f, -2f)

        assertVec(
            Vec3(1f, 0.39f + CompanionSpec.PERCH_SIZE_M.y * 0.5f, -2f),
            CompanionPropShapes.perchAnchorM(base),
            "perch",
        )
        assertVec(
            Vec3(1f, 0.39f + CompanionSpec.FLOWER_SIZE_M.y * 0.5f, -2f),
            CompanionPropShapes.nectarAnchorM(base),
            "nectar",
        )
    }

    /** 偏航 0：长边（0.197 m）沿 Z，短边（0.052 m）沿 X。 */
    @Test
    fun `perch shell at yaw zero keeps long edge on z`() {
        val shell = CompanionPropShapes.perchShell(Vec3.ZERO, yawRadians = 0f) as GrabShell.Box

        assertEquals(CompanionSpec.PERCH_SIZE_M.x * 0.5f, shell.halfExtentsM.x, eps)
        assertEquals(CompanionSpec.PERCH_SIZE_M.y * 0.5f, shell.halfExtentsM.y, eps)
        assertEquals(CompanionSpec.PERCH_SIZE_M.z * 0.5f, shell.halfExtentsM.z, eps)
        assertVec(Vec3.UP, shell.upAxis, "up")
    }

    /** 偏航 90°：**轴跟着转**，不是只转中心点。 */
    @Test
    fun `perch shell rotates its axes with yaw`() {
        val shell =
            CompanionPropShapes.perchShell(Vec3.ZERO, yawRadians = (PI / 2).toFloat()) as GrabShell.Box

        // 绕 +Y 转 90°（右手定则，与 PerchRig.moveTo 同一个四元数口径）：
        // 局部 +X → −Z，局部 +Z → +X。断言的是**轴跟着转**，不是只转中心点。
        assertVec(Vec3(0f, 0f, -1f), shell.rightAxis, "right")
        assertVec(Vec3(1f, 0f, 0f), shell.forwardAxis, "forward")
        // 半长不变：转的是方向，不是尺寸
        assertEquals(CompanionSpec.PERCH_SIZE_M.z * 0.5f, shell.halfExtentsM.z, eps)
    }

    /** 花没有玩家可转的偏航：壳始终轴对齐，中心随底座平移。 */
    @Test
    fun `nectar shell is axis aligned and follows base`() {
        val base = Vec3(0.4f, 0.75f, -1.1f)
        val shell = CompanionPropShapes.nectarShell(base) as GrabShell.Box

        assertVec(Vec3.RIGHT, shell.rightAxis, "right")
        assertVec(Vec3.UP, shell.upAxis, "up")
        assertVec(Vec3(0f, 0f, 1f), shell.forwardAxis, "forward")
        assertVec(CompanionPropShapes.nectarAnchorM(base), shell.centerM, "center")
    }

    /**
     * 壳只覆盖实物 + 容差：杆端再往外 10 cm 的空气不该算"贴住杆"。
     *
     * 硬编码 0.0985 = 2026-12-11 烘焙件的半长（杆全长 0.197 m）。它同时是**尺度守卫**：
     * 谁把 `PERCH_SIZE_M` 改回"家具尺寸"（0.562 m 那版），这条会先红。
     */
    @Test
    fun `perch shell half length matches physical half length`() {
        val shell = CompanionPropShapes.perchShell(Vec3.ZERO, yawRadians = 0f) as GrabShell.Box
        assertTrue(
            "壳半长必须等于实物半长（0.0985 m ≈ 鸟体长 0.75 倍），实测 ${shell.halfExtentsM.z}",
            kotlin.math.abs(shell.halfExtentsM.z - 0.0985f) < 2e-3f,
        )
    }
}
