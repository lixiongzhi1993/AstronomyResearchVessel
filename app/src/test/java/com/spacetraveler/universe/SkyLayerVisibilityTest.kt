package com.spacetraveler.universe

import com.spacetraveler.universe.CatalogStar
import com.spacetraveler.universe.SkyLayerRadii
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.adapter.GEOMETRIC_STAR_MAGNITUDE_LIMIT
import com.spacetraveler.universe.celestialUnitDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「窗外的星点要看得见」这件事的回归锁（BDD / TDD）。
 *
 * ## 为什么必须有这一层
 *
 * 负责人反复报告「银河带还在，星点 / 星尘整层消失」。这类缺陷有两条互相独立的成因，
 * 各自都能单独让整层看不见：
 *
 * | 成因 | 归属 | 回归锁 |
 * | --- | --- | --- |
 * | 绘制顺序：背景球进半透明队列，把加法层整层盖掉 | `SkyLayerDrawStyle` | `SkyLayerDrawStyleTest` |
 * | 几何半径：星点球与背景球共面或更远，怎么排序都看不见 | `SkyLayerRadii` | **本文件** |
 *
 * 两条都不是"建出实体就没事"：日志里 `图层=3/3 星点=true` 全通过时画面照样可以没有星点。
 * 真正的验证只能靠人眼（空间层截图不可靠，KB C20），
 * 所以这里把**能用数值表达的前置条件**全部钉住，把"看画面"留给最后一次确认。
 *
 * ## 用真实星表数据当样本
 *
 * 星点层只给 `magnitude <= GEOMETRIC_STAR_MAGNITUDE_LIMIT` 的星建几何，更暗的交给贴图。
 * 如果这个阈值被调到比全天最亮星还暗（层为空），或宽到上万颗（设备内存不够），
 * 画面上就是"没有星点"或"进程被 lowmemorykiller 杀掉"。两头都在这里卡住。
 */
class SkyLayerVisibilityTest {

    /** 项目默认的窗外天球半径（米），与 `PORTHOLE_SKY_RADIUS_M` 一致。 */
    private val defaultSkyRadiusM = 10f

    /**
     * 星点球必须**严格**落在背景球之内。
     *
     * 等号也不行：共面会让深度比较退化，结果是一半星点被背景挡掉、另一半闪成噪点。
     */
    @Test
    fun `星点球在背景球之内`() {
        val starRadius = SkyLayerRadii.starPointRadiusM(defaultSkyRadiusM)
        assertTrue(
            "星点球 ${starRadius}m 必须小于背景球 ${defaultSkyRadiusM}m，否则整层看不见",
            starRadius < defaultSkyRadiusM,
        )
    }

    /**
     * 星点球与背景球的间距要够大，避开 z-fighting。
     *
     * 1 cm：默认 10 m 半径下 0.5% 的比值给出 5 cm，留出一倍余量给球面三角化误差。
     */
    @Test
    fun `星点球与背景球间距够大`() {
        val gap = defaultSkyRadiusM - SkyLayerRadii.starPointRadiusM(defaultSkyRadiusM)
        assertTrue("间距只有 ${gap}m，太近会闪烁", gap >= 0.01f)
    }

    /**
     * 星点球也不能缩得太靠内。
     *
     * 玩家在球心附近移动 1–3 m，视差会让内层星点相对外层背景平移。
     * 比值小于 0.99 时这个平移会明显到"看出两套星空"（星点与银河带亮斑错位）。
     */
    @Test
    fun `星点球不能缩得太靠内`() {
        assertTrue(
            "比值 ${SkyLayerRadii.STAR_POINT_RATIO} 太小，视差会让星点与银河带错位",
            SkyLayerRadii.STAR_POINT_RATIO >= 0.99f,
        )
    }

    /** 晕圈必须与星点核心同半径：否则同一颗星会看成"一明一暗两个点"。 */
    @Test
    fun `晕圈与星点核心同半径`() {
        assertEquals(
            SkyLayerRadii.starPointRadiusM(defaultSkyRadiusM),
            SkyLayerRadii.haloRadiusM(defaultSkyRadiusM),
            0f,
        )
    }

    /** 深空天体在星点之内、但仍在背景球附近（画在星星后面，不贴着玩家）。 */
    @Test
    fun `深空层在星点之内且贴近背景`() {
        val deepSkyRadius = SkyLayerRadii.deepSkyRadiusM(defaultSkyRadiusM)
        val starRadius = SkyLayerRadii.starPointRadiusM(defaultSkyRadiusM)
        assertTrue("深空层 ${deepSkyRadius}m 应在星点层 ${starRadius}m 之内", deepSkyRadius < starRadius)
        assertTrue(
            "深空层 ${deepSkyRadius}m 不应缩到背景球的 0.98 以下（会明显离星点层太远）",
            deepSkyRadius >= defaultSkyRadiusM * 0.98f,
        )
    }

    /**
     * 场景天体（主星 + 行星）必须画在深空层**之内**。
     *
     * 行星是系统内天体，是四层里最近的一层；一旦比例不小于深空层（0.992），
     * 轻则星系盖住行星、重则行星被球外侧的星系挡死 —— 而且只在"抵达行星系"时才看得出来。
     */
    @Test
    fun `场景天体层在深空层之内`() {
        val bodyRadius = SkyLayerRadii.bodyImpostorRadiusM(defaultSkyRadiusM)
        val deepSkyRadius = SkyLayerRadii.deepSkyRadiusM(defaultSkyRadiusM)
        assertTrue("天体层 ${bodyRadius}m 必须小于深空层 ${deepSkyRadius}m", bodyRadius < deepSkyRadius)
        assertTrue(
            "天体层 ${bodyRadius}m 缩得太靠内（< 背景球 0.97），视差会让行星像贴在墙上",
            bodyRadius >= defaultSkyRadiusM * 0.97f,
        )
    }

    /**
     * 几何星点的星等阈值必须落在一个可用的窄区间。
     *
     * - 太大（> 6.0）：几何星数量翻几倍，一体机内存吃紧（每颗星约 10 个 JVM 对象）；
     * - 太小（< 4.0）：窗内可能一颗几何星都没有，"星点层建出来了但看不见"。
     *
     * 5.0 等 ≈ 全天 1638 颗，是"不刻意找就能看见"的分界。
     */
    @Test
    fun `几何星点星等阈值在可用区间`() {
        assertTrue("阈值 ${GEOMETRIC_STAR_MAGNITUDE_LIMIT} 太小，层可能是空的", GEOMETRIC_STAR_MAGNITUDE_LIMIT >= 4.0f)
        assertTrue("阈值 ${GEOMETRIC_STAR_MAGNITUDE_LIMIT} 太大，设备内存吃紧", GEOMETRIC_STAR_MAGNITUDE_LIMIT <= 6.0f)
    }

    /**
     * 给定一份"接近真实分布"的星表，几何星点层必须**非空且稀疏**。
     *
     * 这条是上一条的实物版本：它证明阈值之下的确还能筛出星来，
     * 而不是"阈值看起来合理、实际筛出 0 颗"。
     *
     * 样本按**真实星表的星等分布**造：恒星的累积数量约按 `2.512^m` 增长
     * （暗星远多于亮星），所以 5 等以内的星只占约一成。
     * 这一点很重要 —— 若按星等均匀取样，5 等以内会占 2/3，
     * 筛出来的"几何星"数量会比真实天空多 6 倍，测试就失去意义了。
     */
    @Test
    fun `接近真实的星表能筛出几何星点`() {
        val sample = StarCatalog(stars = buildSampleStars(count = 9000), source = "test://power-law")
        val geometric = sample.stars.count { it.magnitude <= GEOMETRIC_STAR_MAGNITUDE_LIMIT }
        assertTrue("筛出 0 颗几何星 = 窗外没有星点", geometric > 0)
        assertTrue("几何星数量 $geometric 超过真实星表的量级，内存会吃紧", geometric < 3000)
        // 也不能少到"只有几颗孤零零的点"：真实 5 等以内约 1600 颗
        assertTrue("几何星 $geometric 太少，窗外会显得空", geometric > 200)
    }

    /** 星表方向必须覆盖全天（不是只朝一个方向）：否则窗外转一圈只有一小块有星。 */
    @Test
    fun `星表方向覆盖全天`() {
        // 用纯 Vec3 版本（`celestialDirection` 返回 SDK 的 Vector3，单测不碰 SDK 类型）
        val directions =
            listOf(
                celestialUnitDirection(0f, 0f),
                celestialUnitDirection(6f, 0f),
                celestialUnitDirection(12f, 0f),
                celestialUnitDirection(18f, 0f),
                celestialUnitDirection(0f, 89f),
                celestialUnitDirection(0f, -89f),
            )
        directions.forEachIndexed { index, direction ->
            val length = kotlin.math.sqrt(direction.x * direction.x + direction.y * direction.y + direction.z * direction.z)
            assertEquals("方向 $index 不是单位向量", 1f, length, 1e-3f)
        }
        // 赤纬 +90° 应指向 +Y（北天极），赤经 6h 应指向 −Z（与银河带贴图约定一致）
        assertTrue("北天极应指向 +Y", celestialUnitDirection(0f, 89f).y > 0.99f)
        assertTrue("赤经 6h 应指向 -Z", celestialUnitDirection(6f, 0f).z < -0.99f)
    }

    /**
     * 造一份**按真实星等分布**铺开的天球样本。
     *
     * - 星等：按 `2.512^m` 累积（暗星多于亮星），范围 −1.5…8.0，共 [count] 颗；
     * - 方位：赤经 0–24 均匀，赤纬按 `asin` 均匀（球面等面积），保证全天都有星。
     *
     * @param count 恒星数量
     */
    private fun buildSampleStars(count: Int): List<CatalogStar> {
        // 星等在 −1.5…8.0 之间的累积权重；按星等从小到大（亮到暗）铺
        val magnitudeBins = 64
        val minMagnitude = -1.5f
        val maxMagnitude = 8.0f
        val weights =
            (0 until magnitudeBins).map { bin ->
                val m = minMagnitude + (maxMagnitude - minMagnitude) * bin / magnitudeBins
                Math.pow(2.512, m.toDouble()).toFloat()
            }
        val totalWeight = weights.sum()
        return (0 until count).map { index ->
            val fraction = index.toFloat() / count
            // 按权重累积反查星等：fraction 落在哪个 bin 就取哪个星等
            var accumulated = 0f
            var magnitude = maxMagnitude
            for (bin in weights.indices) {
                accumulated += weights[bin] / totalWeight
                if (fraction <= accumulated) {
                    magnitude = minMagnitude + (maxMagnitude - minMagnitude) * bin / magnitudeBins
                    break
                }
            }
            CatalogStar(
                rightAscensionHours = (index * 7f % count) / count * 24f,
                declinationDegrees =
                    Math.toDegrees(kotlin.math.asin(2f * ((index * 13f % count) / count.toFloat()) - 1f).toDouble())
                        .toFloat(),
                magnitude = magnitude,
                colorIndex = 0.6f,
            )
        }
    }
}
