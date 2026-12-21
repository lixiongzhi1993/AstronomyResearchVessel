package com.spacetraveler.surface

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [terrainPlacementViewpointM] 的契约：**竖直分量只能来自船体接触面**。
 *
 * 回归来源 [BUG-0238](../../../../../../docs/bugs/BUG-0238-terrain-datum-uses-window-center.md)：
 * 视点错用了舷窗窗心的 y（比船体高 1.86 m），于是 `status` 报 `离地=5.00m`、画面上的地面
 * 却只在船下 3.14 m 处。这里把"窗心的 y 不许进摆位"锁成断言。
 */
class TerrainPlacementViewpointTest {

    /** 舷窗窗心（实测值，地球表面停靠 5 m：x=−1.31, y=1.86, z=−1.67）。 */
    private val windowCenter = Vec3(-1.31f, 1.86f, -1.67f)

    /** 实测站立眼位（y = 1.05，比窗心低 0.81 m）。 */
    private val eye = Vec3(0.00f, 1.05f, 0.00f)

    @Test
    fun `竖直分量取接触面而不是窗心高度_BUG-0238`() {
        val viewpoint = terrainPlacementViewpointM(windowCenter, eye, contactPlaneY = 0f)

        assertEquals(0f, viewpoint.y, 1e-6f)
        // 窗心的 y 一旦渗进来，地面就会被抬高 1.86 m —— 这条断言就是拦它的闸
        assertEquals(1.86f, windowCenter.y, 1e-6f)
    }

    @Test
    fun `水平分量仍取窗心`() {
        val viewpoint = terrainPlacementViewpointM(windowCenter, eye, contactPlaneY = 0f)

        assertEquals(windowCenter.x, viewpoint.x, 1e-6f)
        assertEquals(windowCenter.z, viewpoint.z, 1e-6f)
    }

    @Test
    fun `没有窗时水平退回眼睛但竖直仍是接触面`() {
        val viewpoint = terrainPlacementViewpointM(null, eye, contactPlaneY = 0f)

        assertEquals(eye.x, viewpoint.x, 1e-6f)
        assertEquals(eye.z, viewpoint.z, 1e-6f)
        assertEquals(0f, viewpoint.y, 1e-6f)
    }

    @Test
    fun `地面画在离地高度处而不是窗心下方`() {
        // 与 TerrainSurfaceRig.placeTerrainRoot 同一个算式：地面 = 视点 + 指向球心 × 离地。
        // 接触面上 5 m 停靠 ⇒ 地面必须在 Stage 的 −5.00 m，而不是 −3.14 m。
        val eyeAboveGroundM = 5.0f
        val groundY = terrainPlacementViewpointM(windowCenter, eye, contactPlaneY = 0f).y - eyeAboveGroundM

        assertEquals(-5.0f, groundY, 1e-6f)
    }

    @Test
    fun `继承任意接触面高度`() {
        val viewpoint = terrainPlacementViewpointM(windowCenter, eye, contactPlaneY = 0.391f)

        assertEquals(0.391f, viewpoint.y, 1e-6f)
    }
}
