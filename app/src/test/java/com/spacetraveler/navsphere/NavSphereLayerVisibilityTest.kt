package com.spacetraveler.navsphere

import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导航球三层可见性门控的锁（BUG-0025）。
 *
 * ## 为什么必须在 JVM 上锁死
 *
 * 这条门控原来埋在 SDK 调用里（`anchorGate.apply(anchor, state.linesVisible && state.anchorVisible)`），
 * 注释与 `design/nav-sphere.md` §10 都写着"`hud hide` 不隐藏标定物"，代码却把锚点模型一起藏掉。
 * 在设备上它只表现为"执行 `hud hide` 之后飞船模型不见了"，而这正好毁掉 `hud hide`
 * 本来的用途（拍一张干净的场景图），却没有任何日志会报错。
 *
 * 把门控抽成纯函数 [navSphereLayerVisibility] 之后，这条区别可以被断言。
 */
class NavSphereLayerVisibilityTest {

    /** 一帧的渲染态；只关心可见性相关的字段，其余给中性值。 */
    private fun state(
        anchorVisible: Boolean = true,
        linesVisible: Boolean = true,
        escapeAxis: Vec3? = Vec3.FORWARD,
    ) = NavSphereRenderState(
        centerM = Vec3(0f, 1.2f, -0.8f),
        modelAttitude = FlightQuat.IDENTITY,
        skyRotation = FlightQuat.IDENTITY,
        radiusM = NavSphereSpec.DEFAULT_RADIUS_M,
        anchorVisible = anchorVisible,
        linesVisible = linesVisible,
        escapeAxisUniverseDirection = escapeAxis,
        escapeHalfAngleDegrees = 30f,
        escapeAligned = true,
    )

    @Test
    fun `hud hide 只收球面线条不收锚点模型`() {
        val visible = navSphereLayerVisibility(state(anchorVisible = true, linesVisible = false))
        assertFalse("准星属于叠加层，必须一起隐藏", visible.reticle)
        assertFalse("逃逸圈属于叠加层，必须一起隐藏", visible.escapeRing)
        assertTrue("锚点模型是房间里的实体，`hud hide` 不能把它一起藏掉", visible.anchorModel)
    }

    @Test
    fun `设置里关掉锚点模型时它必须隐藏`() {
        val visible = navSphereLayerVisibility(state(anchorVisible = false, linesVisible = true))
        assertFalse("设置项关掉时必须隐藏（与线条无关）", visible.anchorModel)
        assertTrue("线条仍按自己的开关", visible.reticle)
    }

    @Test
    fun `没有圈轴时不画逃逸圈`() {
        val visible = navSphereLayerVisibility(state(escapeAxis = null))
        assertFalse("不在干扰范围 / 没有轴时不画圈", visible.escapeRing)
        assertTrue("准星与圈轴无关", visible.reticle)
    }

    @Test
    fun `整层不画时三层全关`() {
        val visible = navSphereLayerVisibility(null)
        assertFalse(visible.reticle)
        assertFalse(visible.anchorModel)
        assertFalse(visible.escapeRing)
        assertFalse(visible.targetArrows)
        assertFalse(visible.targetDots)
        assertFalse(visible.targetVisiblePreview)
    }

    @Test
    fun `hud hide 同时收掉目标箭头光点与预览圆`() {
        val visible =
            navSphereLayerVisibility(
                state(linesVisible = false).copy(
                    targetMarkers = listOf(NavTargetMarker("a", "a", Vec3.FORWARD, 1.0)),
                    targetBadges =
                        listOf(
                            NavTargetBadge("a", "a", 30f, 0f, 41f, 1, 1f, 1f),
                        ),
                    targetVisiblePreviewActive = true,
                ),
            )
        assertFalse("箭头是叠加层，`hud hide` 必须一起收", visible.targetArrows)
        assertFalse("光点是叠加层", visible.targetDots)
        assertFalse("预览圆是叠加层", visible.targetVisiblePreview)
    }

    @Test
    fun `没有目标时箭头与光点都不画`() {
        val visible = navSphereLayerVisibility(state())
        assertFalse(visible.targetArrows)
        assertFalse(visible.targetDots)
        assertFalse("不拖滑块时预览圆不出现", visible.targetVisiblePreview)
    }

    @Test
    fun `有目标时箭头与光点各自按自己的数据判定`() {
        val marker = NavTargetMarker("a", "a", Vec3.FORWARD, 1.0)
        val badge = NavTargetBadge("a", "a", 30f, 0f, 41f, 1, 1f, 1f)
        // 只有光点（目标在可见区内 ⇒ 没有箭头）
        val dotsOnly = navSphereLayerVisibility(state().copy(targetMarkers = listOf(marker)))
        assertTrue(dotsOnly.targetDots)
        assertFalse(dotsOnly.targetArrows)
        // 只有箭头（数据上也给了光点，但这里只验箭头那一半是独立判定的）
        val arrowsOnly = navSphereLayerVisibility(state().copy(targetBadges = listOf(badge)))
        assertTrue(arrowsOnly.targetArrows)
        assertFalse(arrowsOnly.targetDots)
    }

    @Test
    fun `拖可见范围滑块时才画预览圆`() {
        val visible = navSphereLayerVisibility(state().copy(targetVisiblePreviewActive = true))
        assertTrue(visible.targetVisiblePreview)
        assertTrue("预览圆与目标无关", visible.reticle)
    }
}
