package com.spacetraveler.starmap

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 光点层的"要不要重建"判据（BUG-0210 的锁）。
 *
 * 背景：光点层有两个出口 —— 建（`createWithMeshModel`）与换（`replaceWithMeshModel`）。
 * 旧实现只在"换"那一侧记 `buildZoom / buildFocusMpc / …`，于是
 *
 * 1. 开局视半径下光点全部被像素下限筛掉 ⇒ 云为空 ⇒ 实体不建；
 * 2. `maybeRebuild` 第一行 `if (dotsMesh == null) return` ⇒ 此后放大也没有任何一次创建。
 *
 * 这里锁的是恢复判据本身：**"还没建过"必须判成需要重建**，而"同一份取景"必须判成不需要，
 * 否则要么永不出现、要么每一帧都重建。
 */
class StarMapRebuildGateTest {

    /** 一个群在原点，成员数 500（足够亮，任何视半径下都能过像素下限）。 */
    private val catalog =
        ChartCatalog(
            groups = listOf(GalaxyGroupRecord(1, 500, ChartVector.ZERO)),
            linkFrom = IntArray(0),
            linkTo = IntArray(0),
        )

    /**
     * 星系档（视半径 0.3 Mpc）：锁定捕获半径 `max(0.5, 0.85 × r)` 远大于焦点容差，
     * 所以焦点漂移只会由"焦点容差"这一条判据触发 —— 不会混进 `galaxyPgc` 的变化。
     */
    private val galaxyWide = StarMapView.HOME.copy(viewRadiusMpc = 0.3)

    @Test
    fun `还没建过网格时一次创建必须被允许`() {
        val current = starMapSignature(catalog, StarMapView.HOME, fillRevision = 0)
        assertTrue(
            "dotsMesh == null 时必须允许补建，否则光点层永不出现",
            starMapNeedsRebuild(built = null, current = current, viewRadiusMpc = 17_370.0),
        )
    }

    @Test
    fun `开局空云之后放大四倍必须判成需要重建`() {
        val built = starMapSignature(catalog, StarMapView.HOME, fillRevision = 0)
        val zoomedView = StarMapView.HOME.copy(viewRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC / 4.0)
        val current = starMapSignature(catalog, zoomedView, fillRevision = 0)
        assertTrue(
            "放大 4 倍后光点会从「全部被筛掉」变成「画得出来」，必须重建",
            starMapNeedsRebuild(built, current, zoomedView.viewRadiusMpc),
        )
    }

    @Test
    fun `同一取景的下一帧不重建`() {
        val built = starMapSignature(catalog, galaxyWide, fillRevision = 0)
        val current = starMapSignature(catalog, galaxyWide, fillRevision = 0)
        assertFalse(starMapNeedsRebuild(built, current, galaxyWide.viewRadiusMpc))
    }

    @Test
    fun `焦点在视半径一成二以内不重建`() {
        val built = starMapSignature(catalog, galaxyWide, fillRevision = 0)
        // 0.02 Mpc / 0.3 Mpc ≈ 6.7%，小于 12% 容差
        val shifted = galaxyWide.copy(focusMpc = ChartVector(0.02, 0.0, 0.0))
        val current = starMapSignature(catalog, shifted, fillRevision = 0)
        assertFalse(starMapNeedsRebuild(built, current, shifted.viewRadiusMpc))
    }

    @Test
    fun `焦点漂出容差必须重建`() {
        val built = starMapSignature(catalog, galaxyWide, fillRevision = 0)
        // 0.1 Mpc / 0.3 Mpc ≈ 33%，超过 12% 容差；仍在 0.5 Mpc 捕获半径内 ⇒ 只有焦点这一条成立
        val shifted = galaxyWide.copy(focusMpc = ChartVector(0.1, 0.0, 0.0))
        val current = starMapSignature(catalog, shifted, fillRevision = 0)
        assertTrue(starMapNeedsRebuild(built, current, shifted.viewRadiusMpc))
    }

    @Test
    fun `放大倍数漂移超过百分之五必须重建`() {
        val built = starMapSignature(catalog, galaxyWide, fillRevision = 0)
        val zoomedView = galaxyWide.copy(viewRadiusMpc = galaxyWide.viewRadiusMpc / 1.1)
        val current = starMapSignature(catalog, zoomedView, fillRevision = 0)
        assertTrue(starMapNeedsRebuild(built, current, zoomedView.viewRadiusMpc))
    }

    @Test
    fun `示踪补齐之后必须重建`() {
        val built = starMapSignature(catalog, StarMapView.HOME, fillRevision = 0)
        val current = starMapSignature(catalog, StarMapView.HOME, fillRevision = 1)
        assertTrue(starMapNeedsRebuild(built, current, StarMapView.HOME.viewRadiusMpc))
    }

    @Test
    fun `跨层级必须重建`() {
        val built = starMapSignature(catalog, StarMapView.HOME, fillRevision = 0)
        val galaxyView = StarMapView.HOME.copy(viewRadiusMpc = 0.2)
        val current = starMapSignature(catalog, galaxyView, fillRevision = 0)
        assertTrue(starMapNeedsRebuild(built, current, galaxyView.viewRadiusMpc))
    }
}
