package com.spacetraveler.cockpit

import com.spacetraveler.landing.LandingDiskGeometry
import com.spacetraveler.landing.LandingSite
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 中央仪表台**左托盘**上的地形六边形（用户 2026-12-03 要求）。
 *
 * ## 为什么是六边形
 *
 * 同一份地形只在舱内显示一处：中央仪表台**左托盘**上的这一块六边形。
 * 2026-12-03 之前舱里还有一块凌空的圆形全息盘，用户要求删掉（"悬空的额外降落地形显示面"），
 * 现在地形读数只有托盘这一个物理落点。所以这里把同一份**采样**按 6 个方位重新取点：
 * 每一环 6 个顶点连起来就是正六边形（环数不变 ⇒ 起伏剖面与圆盘一致）。
 *
 * 取点而不是重新采样：`LandingSite.samplesOf` 一次要采 37 个点（每点一次 15 频带 fBm），
 * 判定、圆盘、六边形**必须共用同一份高度**，否则"盘上看着平、判定说太陡"。
 *
 * ## 尺度
 *
 * 托盘上的六边形外接圆默认半径 [DEFAULT_DISPLAY_RADIUS_M] = 7.4 cm：仪表台托盘圆
 * 半径实测 7.2 cm（模型局部）→ 乘导入缩放 1.0944 得 7.88 cm，7.4 cm 让六个角顶到盘沿
 * 而留 6% 边距（用户 2026-12-03："俯视图面积应该与托盘圆面内切"）。
 * 旧值 4.5 cm 是按"托盘 12–13 cm"估的，实测只有一半，所以显示件显得"太小"。
 */
object CockpitTerrainHex {

    /** 托盘上六边形的外接圆半径（米）。 */
    const val DEFAULT_DISPLAY_RADIUS_M: Float = CockpitLayout.TERRAIN_HEX_RADIUS_M

    /** 六边形的边数 / 每环方位数。 */
    const val SECTORS: Int = 6

    /**
     * 从圆盘采样里取六边形采样（**不重新采样**，只取点）。
     *
     * 取法：每一环取 `sectors / 6` 的整数倍位置（12 → 步长 2），这样方位正好落在
     * 0° / 60° / … / 300°，六条边是直线、六个角在采样点上。
     *
     * @param patch `LandingSite.samplesOf` 的结果（中心点在第 0 个）
     * @return 六边形采样；采样数不足（`sectors < 6` 或不是 6 的倍数）时返回 `null`
     */
    fun hexPatchOf(patch: LandingSite.Patch): LandingSite.Patch? {
        val sectors = patch.sectors
        if (sectors < SECTORS || sectors % SECTORS != 0) return null
        if (patch.points.size < 1 + patch.rings * sectors) return null
        val step = sectors / SECTORS
        val points = ArrayList<LandingSite.PatchPoint>(1 + patch.rings * SECTORS)
        points.add(patch.points[0])
        for (ring in 1..patch.rings) {
            val base = 1 + (ring - 1) * sectors
            for (corner in 0 until SECTORS) {
                val index = base + corner * step
                points.add(patch.points.getOrElse(index) { patch.points.last() })
            }
        }
        return LandingSite.Patch(
            points = points,
            rings = patch.rings,
            sectors = SECTORS,
            footprintRadiusM = patch.footprintRadiusM,
        )
    }

    /**
     * 圆盘采样 → 可直接喂给 `MeshResource` 的六边形几何。
     *
     * @param patch 圆盘采样
     * @param displayRadiusM 六边形外接圆显示半径（米）
     * @return 几何；采样不足时返回 `null`
     */
    fun build(
        patch: LandingSite.Patch,
        displayRadiusM: Float = DEFAULT_DISPLAY_RADIUS_M,
    ): LandingDiskGeometry.Geometry? = hexPatchOf(patch)?.let { LandingDiskGeometry.build(it, displayRadiusM) }

    /**
     * 一块**平坦**的六边形（还没有任何降落评估时的占位）。
     *
     * 托盘从 Stage 一起来就在那里，不能因为"船还没降过落"就留一个空气托盘。
     * 高度全 0 ⇒ `LandingDiskGeometry` 的纵向缩放取 0，画出来是一块平的网格面。
     *
     * @param displayRadiusM 外接圆半径（米）
     * @param footprintRadiusM 真实足迹半径（米），只影响 `Patch` 的元数据
     */
    fun flat(
        displayRadiusM: Float = DEFAULT_DISPLAY_RADIUS_M,
        footprintRadiusM: Double = 1.0,
    ): LandingDiskGeometry.Geometry {
        val points = ArrayList<LandingSite.PatchPoint>(1 + RINGS * SECTORS)
        points.add(LandingSite.PatchPoint(0.0, 0.0, 0.0))
        for (ring in 1..RINGS) {
            val radius = footprintRadiusM * ring / RINGS
            for (corner in 0 until SECTORS) {
                val azimuth = 2.0 * PI * corner / SECTORS
                points.add(
                    LandingSite.PatchPoint(
                        eastM = cos(azimuth) * radius,
                        northM = sin(azimuth) * radius,
                        heightM = 0.0,
                    ),
                )
            }
        }
        val patch =
            LandingSite.Patch(
                points = points,
                rings = RINGS,
                sectors = SECTORS,
                footprintRadiusM = footprintRadiusM,
            )
        return LandingDiskGeometry.build(patch, displayRadiusM)
            ?: LandingDiskGeometry.Geometry(emptyList(), emptyList(), emptyList())
    }

    /** 占位 / 真实采样共用的环数：与 `LandingSite.RING_COUNT` 一致（3 环 + 中心）。 */
    private const val RINGS: Int = LandingSite.RING_COUNT
}
