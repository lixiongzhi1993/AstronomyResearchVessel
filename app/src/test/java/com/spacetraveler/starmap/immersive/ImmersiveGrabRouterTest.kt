package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [ImmersiveGrabRouter]：握持抓取目标的纯几何锁。
 *
 * 判据只有一条：**选中态、且射线与选中球相交 ⇒ 抓到结构；其余一律抓空**。
 * 抓错这一条的用户可见后果很重 —— 抓空会取消选中（需求第 7 条），
 * 所以边界（球在身后 / 起点在球内 / 射线退化）都要单独锁住。
 */
class ImmersiveGrabRouterTest {

    /** 单位球：中心在有选中、半径 0.2 m 的常见家位。 */
    private val center = Vec3(0f, 0f, 0f)
    private val radius = 0.2

    /** 从 −Z 方向指向球心（Stage 约定 −Z 是玩家正前方）。 */
    private fun rayTowardCenter(origin: Vec3 = Vec3(0f, 0f, 1f)) =
        ImmersivePickRay(originM = origin, direction = Vec3(0f, 0f, -1f))

    @Test
    fun `射线穿过球心就算抓到选中结构`() {
        val target = ImmersiveGrabRouter.targetOf(
            phase = ImmersivePhase.SELECTED,
            selectionCenterM = center,
            selectionRadiusM = radius,
            ray = rayTowardCenter(),
        )
        assertEquals(ImmersiveGrabTarget.SELECTED_STRUCTURE, target)
    }

    @Test
    fun `射线擦过球面以内仍算抓到`() {
        // 偏移 0.19 m（球半径 0.2）：仍在球内
        val target = ImmersiveGrabRouter.targetOf(
            phase = ImmersivePhase.SELECTED,
            selectionCenterM = center,
            selectionRadiusM = radius,
            ray = rayTowardCenter(origin = Vec3(0.19f, 0f, 1f)),
        )
        assertEquals(ImmersiveGrabTarget.SELECTED_STRUCTURE, target)
    }

    @Test
    fun `射线从球外擦过算抓空`() {
        // 偏移 0.21 m：差 1 cm，不属于球体
        val target = ImmersiveGrabRouter.targetOf(
            phase = ImmersivePhase.SELECTED,
            selectionCenterM = center,
            selectionRadiusM = radius,
            ray = rayTowardCenter(origin = Vec3(0.21f, 0f, 1f)),
        )
        assertEquals(ImmersiveGrabTarget.EMPTY, target)
    }

    @Test
    fun `球在射线背后算抓空`() {
        // 起点在球心 +Z 侧、朝 +Z 指：球在身后
        val ray = ImmersivePickRay(originM = Vec3(0f, 0f, 1f), direction = Vec3(0f, 0f, 1f))
        val target = ImmersiveGrabRouter.targetOf(
            phase = ImmersivePhase.SELECTED,
            selectionCenterM = center,
            selectionRadiusM = radius,
            ray = ray,
        )
        assertEquals(ImmersiveGrabTarget.EMPTY, target)
    }

    @Test
    fun `起点已经在球内时即使球心在背后也算抓到`() {
        // 手伸进球里：起点距离球心 0.05 m < 0.2 m，方向背离球心
        val ray = ImmersivePickRay(originM = Vec3(0f, 0f, 0.05f), direction = Vec3(0f, 0f, 1f))
        val target = ImmersiveGrabRouter.targetOf(
            phase = ImmersivePhase.SELECTED,
            selectionCenterM = center,
            selectionRadiusM = radius,
            ray = ray,
        )
        assertEquals(ImmersiveGrabTarget.SELECTED_STRUCTURE, target)
    }

    @Test
    fun `展开态没有可抓的选中球`() {
        val target = ImmersiveGrabRouter.targetOf(
            phase = ImmersivePhase.EXPANDED,
            selectionCenterM = center,
            selectionRadiusM = radius,
            ray = rayTowardCenter(),
        )
        assertEquals(ImmersiveGrabTarget.EMPTY, target)
    }

    @Test
    fun `壳态没有可抓的选中球`() {
        val target = ImmersiveGrabRouter.targetOf(
            phase = ImmersivePhase.SHELL,
            selectionCenterM = center,
            selectionRadiusM = radius,
            ray = rayTowardCenter(),
        )
        assertEquals(ImmersiveGrabTarget.EMPTY, target)
    }

    @Test
    fun `没有射线时算抓空`() {
        val target = ImmersiveGrabRouter.targetOf(
            phase = ImmersivePhase.SELECTED,
            selectionCenterM = center,
            selectionRadiusM = radius,
            ray = null,
        )
        assertEquals(ImmersiveGrabTarget.EMPTY, target)
    }

    @Test
    fun `半径退化时算抓空而不是抓满屏`() {
        listOf(0.0, -0.2, Double.NaN, Double.POSITIVE_INFINITY).forEach { badRadius ->
            val target = ImmersiveGrabRouter.targetOf(
                phase = ImmersivePhase.SELECTED,
                selectionCenterM = center,
                selectionRadiusM = badRadius,
                ray = rayTowardCenter(),
            )
            assertEquals("半径 $badRadius 应算抓空", ImmersiveGrabTarget.EMPTY, target)
        }
    }

    @Test
    fun `中心退化时算抓空`() {
        val target = ImmersiveGrabRouter.targetOf(
            phase = ImmersivePhase.SELECTED,
            selectionCenterM = Vec3(Float.NaN, 0f, 0f),
            selectionRadiusM = radius,
            ray = rayTowardCenter(),
        )
        assertEquals(ImmersiveGrabTarget.EMPTY, target)
    }

    @Test
    fun `斜向射线按垂距判定而不是按落点`() {
        // 从 (1,0,1) 指向原点：垂距 0（穿过球心），方向需归一化
        val length = sqrt(2.0).toFloat()
        val ray = ImmersivePickRay(
            originM = Vec3(1f, 0f, 1f),
            direction = Vec3(-1f / length, 0f, -1f / length),
        )
        val target = ImmersiveGrabRouter.targetOf(
            phase = ImmersivePhase.SELECTED,
            selectionCenterM = center,
            selectionRadiusM = radius,
            ray = ray,
        )
        assertEquals(ImmersiveGrabTarget.SELECTED_STRUCTURE, target)
    }
}
