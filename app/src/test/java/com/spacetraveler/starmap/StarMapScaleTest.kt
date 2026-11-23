package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星图视角与沙盘变换的事实锁。
 *
 * 这几条断言对应**负责人明确要求过的可见行为**：
 * - 开局壳不透明、一移动/放大就变半透明、装不下就隐藏；
 * - 超出模型边界的世界点不画（"不能在地图外面留一个孤零零的点"）；
 * - 锁定只由"焦点落在谁身上 + 放得够不够近"决定（纯函数）。
 */
class StarMapScaleTest {

    /** 20 Mpc 处的一个群（沿超星系 +X），加一个 5 Mpc 处的近群。 */
    private fun catalog(): ChartCatalog = ChartCatalog(
        groups = listOf(
            GalaxyGroupRecord(
                pgc = 1000,
                memberCount = 12,
                positionMpc = ChartVector(20.0, 0.0, 0.0),
            ),
            GalaxyGroupRecord(
                pgc = 2000,
                memberCount = 3,
                positionMpc = ChartVector(0.0, 5.0, 0.0),
            ),
        ),
        linkFrom = IntArray(0),
        linkTo = IntArray(0),
    )

    /**
     * 开局：壳不透明，内部光点与絮状结构不可见；整颗壳在边界里。
     *
     * 贴图绑上之后，不透明壳是微波背景，不是没贴图的奶白实心球。
     */
    @Test
    fun `开局微波背景壳不透明且挡住内部`() {
        val home = StarMapView.HOME
        assertEquals(1.0, home.cmbOpacity(), 1e-12)
        assertFalse(StarMapScale.interiorVisible(home))
        assertTrue(StarMapScale.shellFitsModel(home))
        assertEquals(StarMapView.HOME_VIEW_RADIUS_MPC, home.viewRadiusMpc, 1e-9)
        assertEquals(1.0, StarMapScale.mapZoom(home), 1e-12)
    }

    /** 平移 2 Mpc：壳还在边界里，改为半透明，内部结构可见。 */
    @Test
    fun `平移后壳半透明且内部可见`() {
        val shifted = StarMapView.HOME.panned(rightMpc = 2.0, upMpc = 0.0, forwardMpc = 0.0)
        assertEquals(0.50, shifted.cmbOpacity(), 1e-12)
        assertTrue(StarMapScale.interiorVisible(shifted))
        assertTrue(StarMapScale.shellFitsModel(shifted))
    }

    /** 放大到几百 Mpc：整颗壳装不下了，壳必须消失（不能缩成一颗小球继续占画面）。 */
    @Test
    fun `放大到行星系尺度后壳装不下`() {
        var view = StarMapView.HOME
        repeat(6) { view = view.zoomedBy(-1) }
        assertEquals(0.0, view.cmbOpacity(), 1e-12)
        assertTrue(StarMapScale.interiorVisible(view))
        assertFalse(StarMapScale.shellFitsModel(view))
    }

    /** 缩放上限是开局视半径：往外滚不能把星图缩得比全景还小。 */
    @Test
    fun `缩放上限钳在开局视半径`() {
        var view = StarMapView.HOME
        repeat(10) { view = view.zoomedBy(1) }
        assertEquals(StarMapView.HOME_VIEW_RADIUS_MPC, view.viewRadiusMpc, 1e-9)
    }

    /** 缩放下限是虚空兜底：没有行星系可取景时停在约 1 万 km。 */
    @Test
    fun `虚空缩放下限是一万千米`() {
        var view = StarMapView.HOME
        repeat(80) { view = view.zoomedBy(-1) }
        assertEquals(StarMapScale.MIN_VIEW_MPC, view.viewRadiusMpc, StarMapScale.MIN_VIEW_MPC * 1e-9)
    }

    /** 沙盘变换：焦点落到锚点、其它点按放大倍数散开。 */
    @Test
    fun `沙盘变换把焦点钉在锚点并按倍数放大`() {
        val view = StarMapView.HOME.copy(viewRadiusMpc = StarMapView.HOME_VIEW_RADIUS_MPC / 2.0)
        val halfZoom = StarMapScale.mapZoom(view)
        assertEquals(2.0, halfZoom, 1e-12)
        val focusSandbox = StarMapScale.sandboxPoint(view.focusMpc, view)
        assertEquals(view.anchorFocusMpc.x, focusSandbox.x, 1e-12)
        val other = StarMapScale.sandboxPoint(ChartVector(100.0, 0.0, 0.0), view)
        assertEquals(100.0 * halfZoom, other.x, 1e-9)
    }

    /** 模型边界：1.10 × 壳半径，边界内画、边界外不画。 */
    @Test
    fun `模型边界是壳半径的一点一倍`() {
        assertEquals(
            StarMapView.SHELL_RADIUS_MPC * StarMapScale.MODEL_BOUNDARY_FRACTION,
            StarMapScale.modelBoundaryRadiusMpc(),
            1e-9,
        )
        val boundary = StarMapScale.modelBoundaryRadiusMpc()
        assertTrue(StarMapScale.insideModel(ChartVector(boundary * 0.99, 0.0, 0.0), StarMapView.HOME))
        assertFalse(StarMapScale.insideModel(ChartVector(boundary * 1.01, 0.0, 0.0), StarMapView.HOME))
        // 边界上算在里面：浮点边界不该把正好落在球面上的点判成"外面"
        assertTrue(StarMapScale.insideModel(ChartVector(boundary, 0.0, 0.0), StarMapView.HOME))
    }

    /** 放大之后，原本在边界内的银河系附近的点会被推出边界（地图放大了，边界没放大）。 */
    @Test
    fun `放大后银河系会走出模型边界`() {
        val zoomed = StarMapView.HOME.copy(focusMpc = ChartVector(1.0, 0.0, 0.0), viewRadiusMpc = 1.0)
        assertFalse(StarMapScale.insideModel(ChartVector.ZERO, zoomed))
    }

    /** 层级分界：0.40 Mpc 与 80 AU。 */
    @Test
    fun `层级按视半径分三档`() {
        assertEquals(StarMapLevel.CLUSTER_REGION, StarMapScale.level(1.0))
        assertEquals(StarMapLevel.CLUSTER_REGION, StarMapScale.level(0.41))
        assertEquals(StarMapLevel.GALAXY, StarMapScale.level(0.40))
        assertEquals(StarMapLevel.GALAXY, StarMapScale.level(StarMapScale.SYSTEM_VIEW_MPC * 2))
        assertEquals(StarMapLevel.PLANETARY_SYSTEM, StarMapScale.level(StarMapScale.SYSTEM_VIEW_MPC))
    }

    /** 星场确定性：同一个 PGC 必须给出同一批光点（比较的是逐分量相等）。 */
    @Test
    fun `星场对同一 PGC 完全确定`() {
        val first = ChartStarField.of(12345)
        val second = ChartStarField.of(12345)
        assertEquals(first.stars.size, second.stars.size)
        assertEquals(first.radiusMpc, second.radiusMpc, 0.0)
        val a = first.stars[777]
        val b = second.stars[777]
        assertEquals(a.offsetMpc.x, b.offsetMpc.x, 0.0)
        assertEquals(a.offsetMpc.y, b.offsetMpc.y, 0.0)
        assertEquals(a.offsetMpc.z, b.offsetMpc.z, 0.0)
        assertEquals(a.index, b.index)
    }

    /** 不同 PGC 不能给出同一颗星系（否则星图上所有群会长得一模一样）。 */
    @Test
    fun `不同 PGC 的星场不同`() {
        val first = ChartStarField.of(1)
        val second = ChartStarField.of(2)
        assertTrue(
            first.radiusMpc != second.radiusMpc || first.stars[0].offsetMpc != second.stars[0].offsetMpc,
        )
    }

    /** 光点都在盘半径的量级附近：不允许出现"一颗光点离盘心 1 Mpc"这种越界数据。 */
    @Test
    fun `星场光点不超出盘半径的一点二倍`() {
        val field = ChartStarField.of(987_654)
        val limit = field.radiusMpc * 1.2
        for (star in field.stars) {
            assertTrue("光点 ${star.index} 偏离 ${star.offsetMpc.length()} Mpc", star.offsetMpc.length() <= limit)
        }
    }

    /** 行星系：同一个 (PGC, 序号) 必须给出同一套轨道，且最外层半径为正。 */
    @Test
    fun `行星系对同一序号完全确定`() {
        val first = ChartPlanetarySystem.of(4242, 7)
        val second = ChartPlanetarySystem.of(4242, 7)
        assertEquals(first.bodies.size, second.bodies.size)
        assertEquals(first.multiplicity, second.multiplicity)
        assertTrue(first.outerRadiusAu() > 0.0)
        assertEquals(first.bodies.last().positionAu.x, second.bodies.last().positionAu.x, 0.0)
    }

    /** 星系尺度上：焦点落在群中心可锁定；离得比捕获半径远就不锁。 */
    @Test
    fun `星系尺度下群中心可锁定`() {
        val catalog = catalog()
        val view = StarMapView.HOME.copy(
            focusMpc = ChartVector(20.0, 0.0, 0.0),
            viewRadiusMpc = StarMapScale.GALAXY_VIEW_MPC,
        )
        val reading = StarMapLockReader.read(catalog, view)
        assertEquals(1000, reading.clusterPgc)
        assertTrue(reading.isLockable)
        assertNotNull(reading.planetarySystemOrdinal)

        val far = view.copy(focusMpc = ChartVector(60.0, 0.0, 0.0))
        assertNull(StarMapLockReader.read(catalog, far).clusterPgc)
    }

    /** 可观测宇宙尺度：捕获半径随视半径放大，否则开局 17000 Mpc 时永远对不准。 */
    @Test
    fun `可观测宇宙尺度下捕获半径随视半径增长`() {
        val catalog = catalog()
        val home = StarMapView.HOME.copy(focusMpc = ChartVector(20.0, 0.0, 0.0))
        val reading = StarMapLockReader.read(catalog, home)
        assertEquals(StarMapLevel.CLUSTER_REGION, reading.level)
        assertEquals(1000, reading.clusterPgc)
        // 开局视半径 17000 Mpc 时捕获半径约 868 Mpc，圈心正好压在群上 ⇒ 连"那顆星系"一起记
        assertEquals(1000, reading.galaxyPgc)

        // 结论性事实：捕获半径（视半径的 5%）永远小于"圈心附近"（8%），
        // 所以只要星系团被捕获，它的中心星系就一定同时被记上。
        // 想验证的是"换成小视半径之后捕获半径真的收窄了"：
        val tight = StarMapView.HOME.copy(
            focusMpc = ChartVector(20.0, 0.0, 0.0),
            viewRadiusMpc = 900.0,
        )
        assertEquals(1000, StarMapLockReader.read(catalog, tight).clusterPgc)
        val outside = tight.copy(focusMpc = ChartVector(26.0, 0.0, 0.0))
        // 900 Mpc 視半径 ⇒ 捕获半径 45 Mpc；偏 6 Mpc 仍在里面
        assertEquals(1000, StarMapLockReader.read(catalog, outside).clusterPgc)
        val farOutside = tight.copy(focusMpc = ChartVector(80.0, 0.0, 0.0))
        assertNull("偏出捕获半径就不该锁定", StarMapLockReader.read(catalog, farOutside).clusterPgc)
    }

    /** 在群与群之间的空洞里：什么都不锁（按钮应当置灰，而不是锁一个离你 800 Mpc 的群）。 */
    @Test
    fun `空洞里不锁定任何对象`() {
        val catalog = catalog()
        val view = StarMapView.HOME.copy(
            focusMpc = ChartVector(5000.0, 5000.0, 0.0),
            viewRadiusMpc = 10.0,
        )
        val reading = StarMapLockReader.read(catalog, view)
        assertNull(reading.clusterPgc)
        assertFalse(reading.isLockable)
        assertEquals("空域", reading.describe())
    }

    /** 行星系档：锁定读到行星系序号与系内偏移（"精确抵达行星系内部"的依据）。 */
    @Test
    fun `行星系档读到序号与系内偏移`() {
        val catalog = catalog()
        val group = catalog.groups.first()
        val star = ChartStarField.of(group.pgc).nearest(ChartVector.ZERO)!!
        val starWorld = group.positionMpc + star.offsetMpc
        val framing = StarMapScale.systemFramingRadiusMpc(ChartPlanetarySystem.of(group.pgc, star.index))
        val view = StarMapView.HOME.copy(focusMpc = starWorld, viewRadiusMpc = framing)
        val reading = StarMapLockReader.read(catalog, view)
        assertEquals(StarMapLevel.PLANETARY_SYSTEM, reading.level)
        assertEquals(star.index, reading.planetarySystemOrdinal)
        assertNotNull(reading.inSystemOffsetAu)
        // 焦点就在恒星上 ⇒ 偏移约等于 0 AU
        assertEquals(0.0, reading.inSystemOffsetAu!!.length(), 1e-6)
    }
}
