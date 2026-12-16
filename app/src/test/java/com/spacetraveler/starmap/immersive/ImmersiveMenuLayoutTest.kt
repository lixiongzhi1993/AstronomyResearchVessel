package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImmersiveMenuLayoutTest {
    private val eye = Vec3(0.35f, 0.25f, 1.2f)
    private val scene = ImmersiveChartSession().let { session ->
        session.dragChartBy(Vec3(0.17f, -0.03f, 0.08f))
        session.select(session.microwaveBackground)
        ImmersiveSceneBuilder.build(session.state, emptyList(), eye)
    }

    private fun galaxy(expand: Boolean = true, draft: Boolean = false): ImmersiveChartScene {
        val buttons = ImmersiveMenu.buttonsFor(ImmersiveTier.GALAXY, expand, draft)
        return scene.copy(selection = requireNotNull(scene.selection).copy(buttons = buttons))
    }

    /** 根据实际画布像素构造视线，覆盖图层平移、面板朝向和立方体偏航。 */
    private fun ray(x: Int, y: Int = 187): ImmersivePickRay {
        val selection = requireNotNull(scene.selection)
        val target = scene.panM + ImmersiveMenuLayout.centerOf(selection) +
            selection.frame.right * ((x / 512f - 0.5f) * 0.16f) +
            selection.frame.up * ((0.5f - y / 288f) * 0.09f)
        val anchor = ImmersiveAnchor(Vec3(0.4f, 1.2f, -0.5f), 1.3f)
        val stageEye = anchor.centerM + anchor.rotation.rotate(eye)
        val direction = anchor.rotation.rotate((target - eye).normalized())
        return anchor.localRay(ImmersivePickRay(stageEye, direction))
    }

    @Test fun twoAndThreeButtonLayoutsFollowTheRenderedMenu() {
        fun action(chart: ImmersiveChartScene, x: Int) = requireNotNull(ImmersiveMenuLayout.hit(chart, ray(x))).action
        assertEquals(ImmersiveAction.EXPAND, action(scene, 134))
        assertEquals(ImmersiveAction.CANCEL_SELECTION, action(scene, 378))
        assertEquals(ImmersiveAction.EXPAND, action(galaxy(), 93))
        assertEquals(ImmersiveAction.CREATE_WAYPOINT, action(galaxy(), 256))
        assertEquals(ImmersiveAction.CONFIRM_WAYPOINT, action(galaxy(draft = true), 256))
        assertEquals(ImmersiveAction.CANCEL_SELECTION, action(galaxy(), 419))
    }

    @Test fun titleGapAndDisabledButtonCapturePinchWithoutAction() {
        assertNull(requireNotNull(ImmersiveMenuLayout.hit(scene, ray(134, 50))).action)
        assertNull(requireNotNull(ImmersiveMenuLayout.hit(scene, ray(256))).action)
        assertNull(requireNotNull(ImmersiveMenuLayout.hit(galaxy(expand = false), ray(93))).action)
        assertNull(requireNotNull(ImmersiveMenuLayout.hit(scene.copy(interactionEnabled = false), ray(134))).action)
    }

    @Test fun absentMenuOrGazeOutsideDoesNotInterceptStructureSelection() {
        assertNull(ImmersiveMenuLayout.hit(scene.copy(selection = null), ray(134)))
        assertNull(ImmersiveMenuLayout.hit(scene, ray(-5)))
        assertNull(ImmersiveMenuLayout.hit(scene, ray(134, 296)))
        val forward = ray(134)
        assertNull(ImmersiveMenuLayout.hit(scene, forward.copy(direction = -forward.direction)))
    }
}
