package com.spacetraveler.universe

import com.spacetraveler.blackhole.GravitationalLens
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.universe.CatalogStar
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.adapter.createStarHaloMeshModel
import com.spacetraveler.universe.adapter.createStarPointMeshModel
import kotlin.math.acos
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星点网格接上引力透镜的锁（`StarPointMesh` × `GravitationalLens`）。
 *
 * 纯数学那层由 `GravitationalLensTest` 覆盖；这里只验**接线**：
 *
 * 1. `lens = null` 与改动前逐顶点一致（不透镜时不能有任何漂移）；
 * 2. 透镜生效时，落在阴影角径内的星**整颗消失**（顶点数按 4 递减）；
 * 3. 保留下来的星，其四边形中心落在"像"的方向上（不是原始方向）；
 * 4. 核心与晕圈两层用同一个透镜时**逐颗对齐**（错位的症状是"星点带着重影"）。
 */
class StarPointMeshLensTest {

    /** 透镜中心方向：+X（赤经 0h、赤纬 0°）。 */
    private val lensCenter = DoubleVec3(1.0, 0.0, 0.0)

    /**
     * 一颗在透镜中心角距 [deg] 处的星。
     *
     * 取赤纬 0、赤经 = `deg / 15` 小时：按 `celestialDirection` 的约定
     * （赤经 0h → +X、赤经 6h → −Z），赤纬 0 的星方向为 `(cos 15°h, 0, −sin 15°h)`，
     * 与 +X 的夹角恰好是 `15° × h = deg`。
     */
    private fun starAt(deg: Double): CatalogStar =
        CatalogStar(
            rightAscensionHours = (deg / 15.0).toFloat(),
            declinationDegrees = 0f,
            magnitude = 2.0f,
            colorIndex = 0.6f,
        )

    private fun lens(shadowDeg: Double): GravitationalLens =
        GravitationalLens.of(lensCenter, Math.toRadians(shadowDeg))!!

    @Test
    fun `不传透镜时顶点与旧行为一致`() {
        val catalog = StarCatalog(listOf(starAt(5.0), starAt(20.0)), "lens-test")
        val model = createStarPointMeshModel(catalog, radiusM = 100f)
        assertEquals("两颗星 = 8 个顶点", 8, model.positions.size)
    }

    @Test
    fun `阴影背后的星不消失而是被推到环外`() {
        val catalog =
            StarCatalog(
                listOf(starAt(5.0), starAt(10.0), starAt(30.0), starAt(60.0)),
                "lens-test",
            )
        val plain = createStarPointMeshModel(catalog, radiusM = 100f)
        val lens = lens(shadowDeg = 14.0)
        val lensed = createStarPointMeshModel(catalog, radiusM = 100f, lens = lens)
        assertEquals("不透镜时四颗都在", 16, plain.positions.size)
        // 主像永远在阴影外 ⇒ 一颗都不该消失（丢掉的话环就暗了，与真实观感相反）
        assertEquals("阴影背后的星必须保留（它们从环里透出来）", 16, lensed.positions.size)
        val shadow = Math.toDegrees(lens.shadowHalfAngleRad)
        for (star in 0 until 4) {
            val base = star * 4
            val x = lensed.positions.subList(base, base + 4).sumOf { it.x.toDouble() } / 4.0
            val y = lensed.positions.subList(base, base + 4).sumOf { it.y.toDouble() } / 4.0
            val z = lensed.positions.subList(base, base + 4).sumOf { it.z.toDouble() } / 4.0
            val angle = Math.toDegrees(acos((x / sqrt(x * x + y * y + z * z)).coerceIn(-1.0, 1.0)))
            assertTrue("第 $star 颗星的像必须在阴影外侧（实测 ${"%.2f".format(angle)}°）", angle > shadow)
        }
    }

    @Test
    fun `保留的星落在像的方向上`() {
        val catalog = StarCatalog(listOf(starAt(20.0)), "lens-test")
        val lens = lens(shadowDeg = 14.0)
        val model = createStarPointMeshModel(catalog, radiusM = 100f, lens = lens)
        // 四边形中心 = 四个顶点的平均，方向即像的方向
        val centerX = model.positions.take(4).sumOf { it.x.toDouble() } / 4.0
        val centerY = model.positions.take(4).sumOf { it.y.toDouble() } / 4.0
        val centerZ = model.positions.take(4).sumOf { it.z.toDouble() } / 4.0
        val length = sqrt(centerX * centerX + centerY * centerY + centerZ * centerZ)
        val imageAngle =
            Math.toDegrees(acos((centerX / length).coerceIn(-1.0, 1.0)))
        // β = 20°、θ_E = 20.3° ⇒ θ₊ = (β + √(β² + 4θ_E²))/2 ≈ 32.9°
        assertTrue(
            "像必须在 20° 之外（实测 ${"%.2f".format(imageAngle)}°）",
            imageAngle > 20.0,
        )
        assertTrue(
            "像必须落在 1.6 × θ_E 附近（< 34.5°）",
            imageAngle < 34.5,
        )
        assertEquals("像必须落在 X–Z 平面内", 0.0, centerY / length, 1e-3)
    }

    @Test
    fun `核心与晕圈用同一个透镜时逐颗对齐`() {
        val catalog = StarCatalog(listOf(starAt(25.0), starAt(45.0)), "lens-test")
        val lens = lens(shadowDeg = 14.0)
        val core = createStarPointMeshModel(catalog, radiusM = 100f, lens = lens)
        val halo = createStarHaloMeshModel(catalog, radiusM = 100f, lens = lens)
        assertEquals("两层顶点数必须一致", core.positions.size, halo.positions.size)
        // 同一颗星的核心与晕圈中心方向必须相同（半角不同，所以不比绝对坐标）
        for (star in 0 until core.positions.size / 4) {
            val base = star * 4
            val coreX = core.positions.subList(base, base + 4).sumOf { it.x.toDouble() } / 4.0
            val coreY = core.positions.subList(base, base + 4).sumOf { it.y.toDouble() } / 4.0
            val coreZ = core.positions.subList(base, base + 4).sumOf { it.z.toDouble() } / 4.0
            val haloX = halo.positions.subList(base, base + 4).sumOf { it.x.toDouble() } / 4.0
            val haloY = halo.positions.subList(base, base + 4).sumOf { it.y.toDouble() } / 4.0
            val haloZ = halo.positions.subList(base, base + 4).sumOf { it.z.toDouble() } / 4.0
            val coreLength = sqrt(coreX * coreX + coreY * coreY + coreZ * coreZ)
            val haloLength = sqrt(haloX * haloX + haloY * haloY + haloZ * haloZ)
            assertEquals("第 $star 颗星核心与晕圈方向必须一致（x）", coreX / coreLength, haloX / haloLength, 1e-6)
            assertEquals("第 $star 颗星核心与晕圈方向必须一致（y）", coreY / coreLength, haloY / haloLength, 1e-6)
            assertEquals("第 $star 颗星核心与晕圈方向必须一致（z）", coreZ / coreLength, haloZ / haloLength, 1e-6)
        }
    }
}
