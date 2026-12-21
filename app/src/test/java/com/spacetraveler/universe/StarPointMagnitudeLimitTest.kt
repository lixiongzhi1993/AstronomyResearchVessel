package com.spacetraveler.universe

import com.spacetraveler.universe.CatalogStar
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.adapter.GEOMETRIC_STAR_MAGNITUDE_LIMIT
import com.spacetraveler.universe.adapter.PERIPHERAL_STAR_MAGNITUDE_LIMIT
import com.spacetraveler.universe.adapter.createStarPointMeshModel
import com.spacetraveler.universe.adapter.createStarHaloMeshModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星点限额的锁（ADR-0017 §6.5）。
 *
 * 只验"轻量档真的少了一大批星、而且亮星一颗不少"这两件事 ——
 * 网格的顶点布局由几何测试覆盖（`StarPointMesh` 的既有用例不在本文件里）。
 *
 * 为什么不测"顶点数正好等于 X"：星表内容会随数据更新变化，钉死数字等于每换一次
 * 星表就要改测试。比例关系才是这条限额真正的不变式。
 */
class StarPointMagnitudeLimitTest {

    /** 造一条覆盖 -1.5 … 6.0 等的合成星表，每 0.1 等一颗。 */
    private fun syntheticCatalog(): StarCatalog {
        val stars = ArrayList<CatalogStar>()
        var magnitude = -1.5f
        var rightAscension = 0f
        var declination = -80f
        while (magnitude <= 6.0f) {
            stars +=
                CatalogStar(
                    rightAscensionHours = rightAscension % 24f,
                    declinationDegrees = declination,
                    magnitude = magnitude,
                    colorIndex = 0.6f,
                )
            magnitude += 0.1f
            rightAscension += 0.7f
            declination += 1.3f
            if (declination > 80f) declination = -80f
        }
        return StarCatalog(stars, "synthetic")
    }

    @Test
    fun `无星底图上暗星仍有独立星核且只有亮星有晕圈`() {
        val magnitudes = listOf(1f, 3.8f, 3.9f, 5f, 6.5f, 6.6f)
        val sample = syntheticCatalog().stars.first()
        val catalog = StarCatalog(magnitudes.map { sample.copy(magnitude = it) }, "limits")
        val cores = createStarPointMeshModel(catalog, radiusM = 100f)
        assertEquals(5 * 4, cores.positions.size)
        assertEquals(2 * 4, createStarHaloMeshModel(catalog, radiusM = 100f).positions.size)
        val red = cores.colors!!.map { it.red }
        assertTrue(red.last() > 0f && red.last() < red[12])
    }

    @Test
    fun `轻量档的星数严格少于全质量档`() {
        val catalog = syntheticCatalog()
        val full = createStarPointMeshModel(catalog, radiusM = 100f)
        val light =
            createStarPointMeshModel(
                catalog = catalog,
                radiusM = 100f,
                magnitudeLimit = PERIPHERAL_STAR_MAGNITUDE_LIMIT,
            )
        assertTrue("轻量档必须更少顶点", light.positions.size < full.positions.size)
    }

    @Test
    fun `轻量档只保留亮于等于上限的星`() {
        val catalog = syntheticCatalog()
        val expectedCount = catalog.stars.count { it.magnitude <= PERIPHERAL_STAR_MAGNITUDE_LIMIT }
        val light =
            createStarPointMeshModel(
                catalog = catalog,
                radiusM = 100f,
                magnitudeLimit = PERIPHERAL_STAR_MAGNITUDE_LIMIT,
            )
        // 每颗星 4 个顶点
        assertEquals(expectedCount * 4, light.positions.size)
    }

    @Test
    fun `轻量档上限必须比全质量档更严`() {
        // 写反（4.0 > 5.0）时降档会变成升档，且不会有任何报错 —— 钉死方向
        assertTrue(
            "PERIPHERAL_STAR_MAGNITUDE_LIMIT 必须小于 GEOMETRIC_STAR_MAGNITUDE_LIMIT",
            PERIPHERAL_STAR_MAGNITUDE_LIMIT < GEOMETRIC_STAR_MAGNITUDE_LIMIT,
        )
    }
}
