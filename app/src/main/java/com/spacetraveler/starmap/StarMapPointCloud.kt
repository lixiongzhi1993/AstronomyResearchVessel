package com.spacetraveler.starmap

import com.spacetraveler.universe.fnv1a64
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 沙盘上的一团光点与连线，**已经换算成沙盘米**，可以直接展开成顶点。
 *
 * @param positionsM 每个光点的 xyz 交错位置（米，相对沙盘中心、**旋转前**）
 * @param colorsM 每个光点的 rgb（0–1，线性）
 * @param radiiM 每个光点的半径（米）。亮点略大，让密网更容易读
 * @param count 光点数
 * @param linkPointsM 每条连线 6 个浮点（a 的 xyz + b 的 xyz，米）；空数组 = 不画线
 * @param linkCount 连线数
 * @param alphas 每个光点的覆盖度（0–1）。空数组表示调用方没写，网格按 1 画
 */
class StarMapCloud(
    val positionsM: FloatArray,
    val colorsM: FloatArray,
    val radiiM: FloatArray,
    val count: Int,
    val linkPointsM: FloatArray = FloatArray(0),
    val linkCount: Int = 0,
    val alphas: FloatArray = FloatArray(0),
) {
    /** 光点顶点需要的内存规模（每点 1 个带贴图的四边形）。 */
    val dotVertexCount: Int get() = count * VERTICES_PER_DOT

    /** 连线顶点规模（每条线 1 个细四边形）。 */
    val linkVertexCount: Int get() = linkCount * VERTICES_PER_LINK

    companion object {
        /**
         * 每个光点 1 个朝向径向的四边形 = 4 个顶点。
         *
         * 软边由光点贴图的 alpha 提供，不再叠第二片扇。第二片扇在加法混合下会把
         * 中心加亮一倍，透明混合下则会把同一块颜色画两遍。
         */
        const val VERTICES_PER_DOT = 4

        /** 每条连线 1 个四边形（细长条，法向朝沙盘中心）。 */
        const val VERTICES_PER_LINK = 4
    }
}

/**
 * 沙盘点云的**唯一**构建者（纯函数，零 SDK 依赖）。
 *
 * ## 为什么必须有点数预算
 *
 * 平台 `replaceWithMeshModel` 实测约 **11.5 ms / 1000 顶点**（KB 06 §7.4.1）。
 * 星表有 38053 个星系群、一个星系有 6500 颗光点；若全画，
 * 簇尺度 = 38k × 8 = 30 万顶点 ≈ **3.5 秒**，每次缩放都卡死。
 * 所以这里按层给固定预算，超出的按**稳定哈希**等概率抽稀（同一份数据每次抽到同一批点，
 * 不会"缩放一下就换了一批星星"）。
 *
 * ## 抽稀为什么不用"取最近的"
 *
 * 取最近会让视野边缘永远是空的、中心永远是亮的，看起来像一盏聚光灯而不是宇宙网。
 * 稳定哈希与位置无关，抽出来的子集仍保持空间分布。
 */
object StarMapPointCloud {

    /**
     * 可观测宇宙层的光点预算。
     *
     * 800 个群 × 4 顶点，再加上类星体与统计延续（另见 [StarMapObservableFill]），
     * 一次重建大约 2 万顶点 ≈ **230 ms**。
     * 38053 个群只画约 2%，近处的团与纤维仍认得出；更远的尺度由另外两层填。
     */
    const val UNIVERSE_DOT_BUDGET: Int = 800

    /** 可观测宇宙层的连线预算。0 = 不画连线（当前：连线会让重建再贵 60 ms）。 */
    const val UNIVERSE_LINK_BUDGET: Int = 0

    /**
     * 星系层的光点预算。
     *
     * 2000 × 4 = 8k 顶点 ≈ **90 ms**。一个星系有 6500 颗光点，
     * 抽到 2000 颗仍能看出旋臂走向（旋臂是长结构，抽稀不会把它打散）。
     */
    const val GALAXY_DOT_BUDGET: Int = 2000

    /**
     * 沙盘球在竖屏上 1 像素对应的半径（米）。
     *
     * 球直径 0.68 m，约占 700 px，所以 1 px ≈ 1 mm（BUG-0078 根因 C）。
     * 这是取景估计，不是平台给的像素尺寸。
     */
    const val SANDBOX_METERS_PER_PIXEL: Float = 0.001f

    /**
     * 还画出来的最小半径（米）= 1 px，按参考眼距标定。
     *
     * 星图再缩小就会小于这个值，点从点云里拿掉。摄像机远近不改这个数，
     * 网格建造时再按眼距放大，见 [StarMapDotSize.distanceScale]。
     */
    const val MIN_DOT_RADIUS_M: Float = StarMapDotSize.FLOOR_PIXELS.toFloat() * SANDBOX_METERS_PER_PIXEL

    /**
     * 星系层光点覆盖度。盘内为 1，外盘仍乘 [galaxyStarCover] 变淡。
     *
     * 0.90 再乘软边贴图之后，亮房间里旋臂仍然看不清（用户 2026-11-14）。
     * 顶点不再打折，软边只留在贴图核以外。
     */
    private const val GALAXY_ALPHA_MIN: Double = 1.0

    /** 光度不再改覆盖度。明暗留给点的大小，避免暗星被乘成几乎透明。 */
    private const val GALAXY_ALPHA_SPAN: Double = 0.0

    /** 外盘亮度低于这个值就不画，和子项目 splat 的 0.02 同一条门槛。 */
    private const val GALAXY_COVER_MIN: Double = 0.02

    /**
     * 一条圆轨道的分段数。
     *
     * 72 段与子项目 `paintOrbit` 相同：取景时最外圈大约占满模型球，
     * 每段约 5°，线还是圆的。
     */
    private const val ORBIT_STEPS: Int = 72

    /** 轨道线颜色（sRGB），与子项目笔画 (186, 214, 255) 一致。 */
    private const val ORBIT_RED: Int = 186
    private const val ORBIT_GREEN: Int = 214
    private const val ORBIT_BLUE: Int = 255

    /** 轨道线覆盖度。线要亮，软边由贴图中心的不透明像素提供。 */
    private const val ORBIT_ALPHA: Float = 0.95f

    /**
     * 类星体光点的 sRGB。
     *
     * 光学连续谱偏蓝（绿高于红），不用星系群曾经共用的那组淡紫，
     * 也和体积雾的 (0.46, 0.09, 0.68) 分开。
     */
    private const val QUASAR_RED: Int = 150

    /** 类星体光点的 sRGB 绿。 */
    private const val QUASAR_GREEN: Int = 196

    /** 类星体光点的 sRGB 蓝。 */
    private const val QUASAR_BLUE: Int = 255

    /** 类星体覆盖度。和星系群一样接近不透明，软边仍由贴图收掉。 */
    private const val QUASAR_ALPHA: Float = 1f

    /**
     * 类星体的质量档。取满档：开局就是 1 像素，放大到上限后停。
     * 它们是外层的实测点，不能像最小的星系群那样在开局直接消失。
     */
    private const val QUASAR_SIZE_GRADE: Double = 1.0

    /**
     * 可观测宇宙层：星系群与类星体 → 光点。
     *
     * 位置是超星系直角坐标（Mpc），不是按半径堆出的壳。
     * 星系群的颜色来自 [GalaxyIntegratedLight]（形态 → 星族），亮度来自成员数。
     * 统计延续不在这里画成光点，它进 [StarMapDensityField]，否则会变成绕球心的紫斑。
     *
     * @param catalog 星系群表
     * @param view 当前视角
     * @param buildFocusMpc 顶点重建时的焦点（Mpc）
     * @param budget 星系群光点预算（类星体用自己的预算，不占这一份）
     * @param linkBudget 连线预算（0 = 不画）
     * @param fill 类星体抽样。统计延续不画成光点。还没读完时为 null
     */
    fun universeCloud(
        catalog: ChartCatalog,
        view: StarMapView,
        buildFocusMpc: ChartVector,
        budget: Int = UNIVERSE_DOT_BUDGET,
        linkBudget: Int = UNIVERSE_LINK_BUDGET,
        fill: StarMapFillSample? = null,
    ): StarMapCloud {
        val groups = catalog.groups
        val hasFill = fill != null && fill.quasarCount > 0
        if ((groups.isEmpty() && !hasFill) || (budget <= 0 && !hasFill)) return EMPTY_CLOUD

        val boundaryM = StarMapSandbox.MODEL_RADIUS_M
        val limit2 = boundaryM * boundaryM
        val offset = StarMapSandbox.contentOffsetM(buildFocusMpc, view)
        val pending = PendingDots()

        if (groups.isNotEmpty() && budget > 0) {
            val candidates = ArrayList<Int>(groups.size)
            for (index in groups.indices) {
                val local = StarMapSandbox.localPointM(groups[index].positionMpc, buildFocusMpc, view)
                if (!insideBall(local, offset, limit2)) continue
                candidates += index
            }
            val picked = thin(candidates, budget) { groups[it].pgc }
            for (index in picked) {
                val group = groups[index]
                val local = StarMapSandbox.localPointM(group.positionMpc, buildFocusMpc, view)
                val pixels = StarMapDotSize.pixels(
                    StarMapScale.mapZoom(view),
                    GalaxyIntegratedLight.grade(group.memberCount),
                )
                if (pixels <= 0.0) continue
                val color = GalaxyIntegratedLight.srgb(group.pgc)
                pending.add(
                    local,
                    offset,
                    limit2,
                    color[0],
                    color[1],
                    color[2],
                    GalaxyIntegratedLight.alpha(group.memberCount),
                    pixels.toFloat() * SANDBOX_METERS_PER_PIXEL,
                )
            }
        }

        if (fill != null) {
            val quasarPixels = StarMapDotSize.pixels(StarMapScale.mapZoom(view), QUASAR_SIZE_GRADE)
            if (quasarPixels > 0.0) {
                addPacked(
                    pending,
                    fill.quasarMpc,
                    view,
                    buildFocusMpc,
                    offset,
                    limit2,
                    QUASAR_RED,
                    QUASAR_GREEN,
                    QUASAR_BLUE,
                    QUASAR_ALPHA,
                    quasarPixels.toFloat() * SANDBOX_METERS_PER_PIXEL,
                )
            }
        }

        val links =
            if (linkBudget > 0 && groups.isNotEmpty()) {
                linkSegments(catalog, view, buildFocusMpc, linkBudget)
            } else {
                LinkSegments(FloatArray(0), 0)
            }
        if (pending.count == 0) return EMPTY_CLOUD
        return pending.toCloud(links)
    }

    /**
     * 星系层：一颗星系的光点（一个光点 = 一个行星系）。
     *
     * @param pgc 宿主星系
     * @param groupPositionMpc 该星系在宇宙里的位置（Mpc）
     * @param view 当前视角
     * @param buildFocusMpc 顶点重建时的焦点（Mpc）
     * @param budget 光点预算
     */
    fun galaxyCloud(
        pgc: Int,
        groupPositionMpc: ChartVector,
        view: StarMapView,
        buildFocusMpc: ChartVector,
        budget: Int = GALAXY_DOT_BUDGET,
    ): StarMapCloud {
        val field = ChartStarField.of(pgc)
        if (field.stars.isEmpty() || budget <= 0) return EMPTY_CLOUD
        val boundaryM = StarMapSandbox.MODEL_RADIUS_M
        val limit2 = boundaryM * boundaryM
        val offset = StarMapSandbox.contentOffsetM(buildFocusMpc, view)
        val candidates = ArrayList<Int>(field.stars.size)
        for (index in field.stars.indices) {
            val star = field.stars[index]
            if (galaxyStarCover(star.offsetMpc.length(), field.radiusMpc, view.viewRadiusMpc) < GALAXY_COVER_MIN) {
                continue
            }
            val local = StarMapSandbox.localPointM(groupPositionMpc + star.offsetMpc, buildFocusMpc, view)
            val dx = (local.x + offset.x).toFloat()
            val dy = (local.y + offset.y).toFloat()
            val dz = (local.z + offset.z).toFloat()
            if (dx * dx + dy * dy + dz * dz > limit2) continue
            candidates += index
        }
        val picked = thin(candidates, budget) { field.stars[it].index }

        val positions = FloatArray(picked.size * 3)
        val colors = FloatArray(picked.size * 3)
        val alphas = FloatArray(picked.size)
        val radii = FloatArray(picked.size)
        picked.forEachIndexed { slot, starIndex ->
            val star = field.stars[starIndex]
            val local = StarMapSandbox.localPointM(groupPositionMpc + star.offsetMpc, buildFocusMpc, view)
            positions[slot * 3] = local.x.toFloat()
            positions[slot * 3 + 1] = local.y.toFloat()
            positions[slot * 3 + 2] = local.z.toFloat()
            val cover = galaxyStarCover(star.offsetMpc.length(), field.radiusMpc, view.viewRadiusMpc)
            val chroma = chromaRgb(star.red, star.green, star.blue)
            colors[slot * 3] = chroma[0]
            colors[slot * 3 + 1] = chroma[1]
            colors[slot * 3 + 2] = chroma[2]
            alphas[slot] = ((GALAXY_ALPHA_MIN + GALAXY_ALPHA_SPAN * star.flux) * cover).toFloat()
            val pixels = StarMapDotSize.pixels(StarMapScale.mapZoom(view), star.flux.toDouble())
            radii[slot] = (pixels * SANDBOX_METERS_PER_PIXEL).toFloat()
        }
        return StarMapCloud(positions, colors, radii, picked.size, alphas = alphas)
    }

    /**
     * 把显示用 sRGB 收成色相：最高通道归一成 1，另外两个通道保持比例。
     *
     * 透明混合的顶点色是「这块像素是什么颜色」，覆盖度另走 alpha。
     * 若再乘一个小于 1 的能量，三个通道一起变暗，亮房间里看起来仍接近白。
     *
     * @param red 显示用 sRGB 红（0–255）
     * @param green 显示用 sRGB 绿
     * @param blue 显示用 sRGB 蓝
     * @return 长度 3 的 rgb，最高通道为 1
     */
    fun chromaRgb(red: Int, green: Int, blue: Int): FloatArray {
        val redUnit = red / 255f
        val greenUnit = green / 255f
        val blueUnit = blue / 255f
        val peak = max(redUnit, max(greenUnit, blueUnit)).coerceAtLeast(1e-4f)
        return floatArrayOf(redUnit / peak, greenUnit / peak, blueUnit / peak)
    }

    /**
     * 把已经抽好的 xyz（Mpc）写进点云。落在模型球外的丢掉。
     *
     * @param packed xyz 交替，单位 Mpc；长度不是 3 的倍数时尾部丢弃
     */
    private fun addPacked(
        pending: PendingDots,
        packed: FloatArray,
        view: StarMapView,
        buildFocusMpc: ChartVector,
        offset: ChartVector,
        limit2: Float,
        red: Int,
        green: Int,
        blue: Int,
        alpha: Float,
        radiusM: Float,
    ) {
        var index = 0
        while (index + 2 < packed.size) {
            val world = ChartVector(
                packed[index].toDouble(),
                packed[index + 1].toDouble(),
                packed[index + 2].toDouble(),
            )
            val local = StarMapSandbox.localPointM(world, buildFocusMpc, view)
            pending.add(local, offset, limit2, red, green, blue, alpha, radiusM)
            index += 3
        }
    }

    /** 沙盘位置加上内容平移后是否还在模型球里。非有限坐标一律丢掉。 */
    private fun insideBall(local: ChartVector, offset: ChartVector, limit2: Float): Boolean {
        val dx = (local.x + offset.x).toFloat()
        val dy = (local.y + offset.y).toFloat()
        val dz = (local.z + offset.z).toFloat()
        if (!dx.isFinite() || !dy.isFinite() || !dz.isFinite()) return false
        return dx * dx + dy * dy + dz * dz <= limit2
    }

    /** 重建过程中的光点缓冲。数量要等剔除之后才知道，所以先用列表。 */
    private class PendingDots {
        val positions = ArrayList<Float>()
        val colors = ArrayList<Float>()
        val alphas = ArrayList<Float>()
        val radii = ArrayList<Float>()

        val count: Int get() = radii.size

        /**
         * 追加一个已经换成沙盘局部坐标的光点。球外的不写。
         *
         * @param radiusM 外接半径（米）
         * @param alpha 覆盖度（0–1）
         */
        fun add(
            local: ChartVector,
            offset: ChartVector,
            limit2: Float,
            red: Int,
            green: Int,
            blue: Int,
            alpha: Float,
            radiusM: Float,
        ) {
            if (!insideBall(local, offset, limit2)) return
            val chroma = chromaRgb(red, green, blue)
            positions.add(local.x.toFloat())
            positions.add(local.y.toFloat())
            positions.add(local.z.toFloat())
            colors.add(chroma[0])
            colors.add(chroma[1])
            colors.add(chroma[2])
            alphas.add(alpha.coerceIn(0f, 1f))
            radii.add(radiusM)
        }

        /** 收成不可变的点云。 */
        fun toCloud(links: LinkSegments): StarMapCloud = StarMapCloud(
            positionsM = positions.toFloatArray(),
            colorsM = colors.toFloatArray(),
            radiiM = radii.toFloatArray(),
            count = count,
            linkPointsM = links.points,
            linkCount = links.count,
            alphas = alphas.toFloatArray(),
        )
    }

    /**
     * 星系外盘光点还剩多少亮度（0–1）。
     *
     * 盘心 1/3 半径以内始终是 1。再往外，跟 [StarMapScale.galaxyMapOpacity] 一起淡：
     * 视半径从盘半径的 1/3 收到 1/9 时，外盘从 1 收到 0。低于 [GALAXY_COVER_MIN] 的不画。
     *
     * @param offsetLengthMpc 光点到宿主中心的距离（Mpc）
     * @param diskRadiusMpc 盘半径（Mpc）
     * @param viewRadiusMpc 当前视半径（Mpc）
     */
    fun galaxyStarCover(offsetLengthMpc: Double, diskRadiusMpc: Double, viewRadiusMpc: Double): Double {
        val opacity = StarMapScale.galaxyMapOpacity(viewRadiusMpc, diskRadiusMpc)
        val inner = diskRadiusMpc / 3.0
        return if (offsetLengthMpc <= inner) 1.0 else opacity
    }

    /**
     * 行星系取景：恒星、行星，以及单星 / 双星的圆轨道。
     *
     * 只在 [StarMapScale.showsWholeSystem] 为真时有内容。天体留在那颗恒星的世界位置上，
     * 瞄准圈移到空隙时行星系滑出中心，不跟着画到空隙里。三星的 `orbitRadiusAu` 为 0，不画环。
     *
     * @param catalog 星系群表（用来找焦点附近那颗能取景的系）
     * @param view 当前视角
     * @param buildFocusMpc 重建那一刻的焦点（Mpc）
     */
    fun systemCloud(
        catalog: ChartCatalog,
        view: StarMapView,
        buildFocusMpc: ChartVector,
    ): StarMapCloud {
        if (!StarMapScale.showsWholeSystem(catalog, view.focusMpc, view.viewRadiusMpc)) {
            return EMPTY_CLOUD
        }
        val framed = StarMapScale.framedSystem(catalog, view.focusMpc) ?: return EMPTY_CLOUD
        val system = ChartPlanetarySystem.of(framed.pgc, framed.starIndex)
        return systemCloud(system, framed.starWorldMpc, view, buildFocusMpc)
    }

    /**
     * 把一颗已经确定的行星系画成沙盘点云。
     *
     * 公开出来是为了单测能指定单星或三星，不必先在星场里把那一颗找出来。
     *
     * @param system 行星系（轨道面、天体、是否画环都在这里）
     * @param originMpc 宿主恒星的世界位置（Mpc）。不是瞄准圈
     * @param view 当前视角（只用放大倍数）
     * @param buildFocusMpc 重建那一刻的焦点（Mpc）
     */
    fun systemCloud(
        system: ChartPlanetarySystem,
        originMpc: ChartVector,
        view: StarMapView,
        buildFocusMpc: ChartVector,
    ): StarMapCloud {
        val boundaryM = StarMapSandbox.MODEL_RADIUS_M.toDouble()
        val limit2 = (boundaryM * boundaryM).toFloat()
        val offset = StarMapSandbox.contentOffsetM(buildFocusMpc, view)
        val pending = PendingDots()
        val metersPerAu = StarMapScale.MPC_PER_AU *
            StarMapScale.mapZoom(view) *
            StarMapSandbox.sandboxMetersPerMpc()
        for (body in system.bodies) {
            val world = originMpc + system.offsetMpc(body.positionAu)
            val local = StarMapSandbox.localPointM(world, buildFocusMpc, view)
            val trueMeters = body.radiusAu * metersPerAu
            val minPixels = if (body.radiusAu >= 0.012) 5.0 else 3.0
            val pixels = (trueMeters / SANDBOX_METERS_PER_PIXEL).coerceIn(minPixels, 16.0)
            pending.add(
                local,
                offset,
                limit2,
                body.color[0],
                body.color[1],
                body.color[2],
                1f,
                (pixels * SANDBOX_METERS_PER_PIXEL).toFloat(),
            )
        }
        return pending.toCloud(orbitLinks(system, originMpc, view, buildFocusMpc, limit2, offset))
    }

    /**
     * 单星和双星的圆轨道，每条 72 段。
     *
     * 半径相同的只画一圈（双星两条半长轴相同）。三星没有正的轨道半径，结果是空的。
     * 圆在轨道面上（Y = 0），不跟相机贴死。
     */
    private fun orbitLinks(
        system: ChartPlanetarySystem,
        originMpc: ChartVector,
        view: StarMapView,
        buildFocusMpc: ChartVector,
        limit2: Float,
        offset: ChartVector,
    ): LinkSegments {
        val drawn = HashSet<Long>()
        val points = ArrayList<Float>()
        var kept = 0
        for (body in system.bodies) {
            if (body.orbitRadiusAu <= 0.0) continue
            val key = (body.orbitRadiusAu * 1000.0).toLong()
            if (!drawn.add(key)) continue
            var previous: ChartVector? = null
            for (step in 0..ORBIT_STEPS) {
                val angle = step.toDouble() / ORBIT_STEPS * PI * 2.0
                val localAu = ChartVector(
                    cos(angle) * body.orbitRadiusAu,
                    0.0,
                    sin(angle) * body.orbitRadiusAu,
                )
                val world = originMpc + system.offsetMpc(localAu)
                val local = StarMapSandbox.localPointM(world, buildFocusMpc, view)
                val prior = previous
                previous = local
                if (prior == null) continue
                if (!insideBall(prior, offset, limit2) || !insideBall(local, offset, limit2)) continue
                points.add(prior.x.toFloat())
                points.add(prior.y.toFloat())
                points.add(prior.z.toFloat())
                points.add(local.x.toFloat())
                points.add(local.y.toFloat())
                points.add(local.z.toFloat())
                kept++
            }
        }
        return LinkSegments(points.toFloatArray(), kept)
    }

    /** 空点云（没有内容可画时用，避免调用方到处判空）。 */
    val EMPTY_CLOUD = StarMapCloud(FloatArray(0), FloatArray(0), FloatArray(0), 0)

    /**
     * 按稳定哈希等概率抽稀到 [budget] 个。
     *
     * 用 `fnv1a64(key)` 排序取前 budget 个：与位置、迭代顺序都无关，
     * 所以同一份星表在任何缩放档位下抽出的**相对顺序**一致，
     * 重新出现的光点不会"跳位置"。
     *
     * @param candidates 候选下标
     * @param budget 保留多少个
     * @param keyOf 下标 → 稳定 key（星表用 PGC，星场用光点序号）
     */
    /**
     * 抽稀。
     *
     * 用 `fnv1a64(key)` 排序取前 budget 个：与位置、迭代顺序都无关，
     * 所以同一份星表在任何缩放档位下抽出的**相对顺序**一致，
     * 重新出现的光点不会"跳位置"。
     *
     * ## 为什么先算一遍哈希数组
     *
     * 旧写法是 `candidates.sortedBy { fnv1a64("dot/${keyOf(it)}") }`。`sortedBy` 等价于
     * `sortedWith(compareBy(selector))`，而 `compareBy` **每次比较都会重算选择器**
     * ⇒ 38 053 个候选要算约 120 万次字符串拼接（每次两个新字符串）。跨档重建实测被这一行
     * 拖到 **1.3–2.6 s**（BUG-0049 第 20 次）。先把键算成数组、排序时只读数组，
     * 次数降到 n 次。
     *
     * **结果完全一致**：键值与比较顺序都没变，`sortedBy` 稳定 ⇒ 等键仍按原候选顺序，
     * 所以抽出来的子集与旧实现逐项相同（这条不变式由
     * `StarMapPointCloudTest.抽稀结果与逐次重算哈希一致` 锁住）。
     *
     * @param candidates 候选下标
     * @param budget 保留多少个
     * @param keyOf 下标 → 稳定 key（星表用 PGC，星场用光点序号）
     */
    internal fun thin(candidates: List<Int>, budget: Int, keyOf: (Int) -> Int): List<Int> {
        if (candidates.size <= budget) return candidates
        val hashes = LongArray(candidates.size) { fnv1a64("dot/${keyOf(candidates[it])}") }
        val order = candidates.indices.sortedBy { hashes[it] }
        return order.take(budget).map { candidates[it] }
    }

    /** 抽稀后的连线：两端都落在边界里才画。 */
    private fun linkSegments(
        catalog: ChartCatalog,
        view: StarMapView,
        buildFocusMpc: ChartVector,
        budget: Int,
    ): LinkSegments {
        val boundaryM = StarMapSandbox.MODEL_RADIUS_M.toDouble()
        val limit2 = boundaryM * boundaryM
        val count = minOf(budget, catalog.linkFrom.size)
        if (count <= 0) return LinkSegments(FloatArray(0), 0)
        val points = FloatArray(count * 6)
        var kept = 0
        for (index in 0 until catalog.linkFrom.size) {
            if (kept >= budget) break
            val fromGroup = catalog.groups.getOrNull(catalog.linkFrom[index]) ?: continue
            val toGroup = catalog.groups.getOrNull(catalog.linkTo[index]) ?: continue
            val from = StarMapSandbox.sandboxPositionM(fromGroup.positionMpc, view)
            val to = StarMapSandbox.sandboxPositionM(toGroup.positionMpc, view)
            if (from.dot(from) > limit2 || to.dot(to) > limit2) continue
            val fromLocal = StarMapSandbox.localPointM(fromGroup.positionMpc, buildFocusMpc, view)
            val toLocal = StarMapSandbox.localPointM(toGroup.positionMpc, buildFocusMpc, view)
            points[kept * 6] = fromLocal.x.toFloat()
            points[kept * 6 + 1] = fromLocal.y.toFloat()
            points[kept * 6 + 2] = fromLocal.z.toFloat()
            points[kept * 6 + 3] = toLocal.x.toFloat()
            points[kept * 6 + 4] = toLocal.y.toFloat()
            points[kept * 6 + 5] = toLocal.z.toFloat()
            kept++
        }
        return LinkSegments(points, kept)
    }

    /** 连线顶点缓冲与其条数。 */
    private class LinkSegments(val points: FloatArray, val count: Int)
}
