package com.spacetraveler.starmap

import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min

/**
 * 星图联动要放大的**那一个天文结构**（行星系 / 星系 / 星系团）。
 *
 * 与 [StarMapLevel] 的关系：层级是"视半径落在哪一档"，本类是"放大到哪一个实体"。
 * 两者不一一对应 —— 放大一颗富星系团时视半径还有几 Mpc，层级仍是
 * [StarMapLevel.CLUSTER_REGION]，但被放大的对象是那个团。
 *
 * 与 [StarMapTargets] 的三层 id 一一对应（`chart:group/<PGC>[/g0[/s<n>]]`），
 * 所以"从锁定目标推出要放大谁"不需要另存一份状态。
 *
 * @param kind 结构层级
 * @param pgc 宿主星系群的主星系 PGC（三级都有这一项）
 * @param starIndex 行星系序号（只有 [Kind.PLANETARY_SYSTEM] 用；其余为 `null`）
 */
data class StarMapStructureRef(
    val kind: Kind,
    val pgc: Int,
    val starIndex: Int? = null,
    val galaxyIndex: Int = 0,
) {

    /** 结构层级。顺序即"由大到小"，用于"飞船在哪一层"的比较。 */
    enum class Kind {

        /** 星系团区域（星表里一个星系群就是一个团区域）。 */
        GALAXY_CLUSTER,

        /** 一颗星系（盘）。 */
        GALAXY,

        /** 一个行星系。 */
        PLANETARY_SYSTEM,
    }
}

/**
 * **把一颗结构放大到刚好占满星图**要用的视半径。
 *
 * ## 为什么不能直接用结构的"半径"
 *
 * 瞄准圈钉在画面中心，而联动时它瞄准的是**下一个航点**（例如"团里那颗星系的中心"），
 * 那个点通常**不在结构中心**。要"整颗结构都进画面并且至少一点贴到边界"，
 * 视半径必须取结构边界上离瞄准点最远的那一点：
 *
 * ```
 * R_view = max over 结构边界点 p of |p − 瞄准点|
 * ```
 *
 * 球/盘近似下就是 `|中心 − 瞄准点| + 结构半径`。行星系直接对每颗天体取最大值
 * （轨道不是正圆，用外接球会大一圈、看起来"没放大到"）。
 *
 * 这条判据同时解释了需求原文的"由于锁定的目标往往不是星系团正中心……星图放大到
 * 此星系团边界任意一点触及星图显示边界时则停止放大"。
 */
object StarMapFraming {

    /**
     * 取景再留的边：结构最外点落在视半径的 1/这个值 处。
     *
     * 1.12 = 最外点离画面边缘还有 12% 视半径，与行星系取景的
     * [StarMapScale.SYSTEM_FRAME_MARGIN] 同量级 —— 贴着边界会让人以为"被裁掉了"。
     */
    const val FRAME_MARGIN: Double = 1.12

    /**
     * Abell 半径（Mpc）：富星系团的常用边界，1.5 h⁻¹ Mpc，取 h = 0.7 ⇒ 2.1 Mpc。
     *
     * 星表只有"一个群一个位置 + 成员星系数（Ngal）"，没有成员几何，
     * 所以团的边界只能由 Ngal 反推，锚点就是这一条。
     */
    const val ABELL_RADIUS_MPC: Double = 2.1

    /** [ABELL_RADIUS_MPC] 对应的成员星系数（Abell 富团量级）。 */
    const val ABELL_MEMBER_COUNT: Double = 1000.0

    /**
     * 团边界半径的下限（Mpc）。
     *
     * 稀疏散群 Ngal 只有 3–10，按 Ngal∝r³ 外推会掉到 0.3 Mpc 以下；
     * 0.35 Mpc ≈ 1.1 Mly，仍比单颗星系的盘（8–30 kpc）大一个量级，不会缩成"一个点"。
     */
    const val MIN_CLUSTER_RADIUS_MPC: Double = 0.35

    /**
     * 团级取景半径的下限（Mpc）。
     *
     * 必须**严格大于** [StarMapScale.GALAXY_VIEW_MPC]（0.40）：否则视半径落进星系档，
     * 点云会从"全宇宙的团"换成"这一颗星系的盘"，画面层级自己跳了一档。
     * 1.02 是给浮点与"层级判据用 `>` 比较"留的余量。
     */
    private val CLUSTER_FLOOR_MPC: Double = StarMapScale.GALAXY_VIEW_MPC * 1.02

    /**
     * 星系级取景半径的上限（Mpc）。
     *
     * 与 [CLUSTER_FLOOR_MPC] 对称：超过 0.40 就掉进团档。上限压到 0.98 倍，
     * 让"瞄准点离盘心很远"的极端情况也不会把层级顶上去。
     */
    private val GALAXY_CEILING_MPC: Double = StarMapScale.GALAXY_VIEW_MPC * 0.98

    /**
     * 星系级取景半径的下限（Mpc）。
     *
     * 必须大于 [StarMapScale.SYSTEM_VIEW_MPC]（80 AU），否则层级掉进行星系档。
     * 取 3 倍：盘半径最小 8 kpc 时取景仍有 0.024 Mpc，远大于 80 AU，只是给退化情形兜底。
     */
    private val GALAXY_FLOOR_MPC: Double = StarMapScale.SYSTEM_VIEW_MPC * 3.0

    /**
     * 星系团区域的**边界半径**（Mpc），由成员星系数反推。
     *
     * 星系数密度大致相同 ⇒ `Ngal ∝ r³` ⇒ `r = R_A · (Ngal / 1000)^(1/3)`。
     * `Ngal = 0`（星表缺列）按 1 个成员处理，落到下限。
     *
     * @param memberCount 星表 `Ngal` 列；`<= 0` 视为未知
     */
    fun clusterRadiusMpc(memberCount: Int): Double {
        val members = memberCount.coerceAtLeast(1).toDouble()
        val scaled = ABELL_RADIUS_MPC * cbrt(members / ABELL_MEMBER_COUNT)
        return scaled.coerceIn(MIN_CLUSTER_RADIUS_MPC, ABELL_RADIUS_MPC)
    }

    /**
     * 这一颗星系盘上离 [fromPointMpc] 最远的点（Mpc，绝对距离）。
     *
     * 用**实际光点**取最大值而不是"盘心 + 盘半径"：星场是不规则盘（旋臂 + 核球），
     * 外接圆会把视半径放大一成，看起来就像"没放大到"。空星场退回盘半径。
     *
     * @param pgc 宿主星系
     * @param fromPointMpc 瞄准点（Mpc）
     */
    fun galaxyExtentMpc(
        pgc: Int,
        fromPointMpc: ChartVector,
        centerMpc: ChartVector,
    ): Double {
        val field = ChartStarField.of(pgc)
        var farthest = field.radiusMpc
        // 4 200 盘的循环里取最大值：一次约 1 ms，只在"层级切换"那一刻算，不进每帧。
        for (star in field.stars) {
            val distance = (centerMpc + star.offsetMpc - fromPointMpc).length()
            if (distance > farthest) farthest = distance
        }
        return farthest
    }

    /**
     * 把 [structure] 放大到刚好占满星图所需的视半径（Mpc）。
     *
     * 三个层级各自夹在自己的档位里（见 [CLUSTER_FLOOR_MPC] / [GALAXY_CEILING_MPC]）：
     * 取景半径一旦跨档，点云会换成另一层的几何，"放大到这一层"就名不副实了。
     *
     * @param catalog 星系群表
     * @param structure 要放大的结构
     * @param fromPointMpc 瞄准点（= 下一个航点的世界位置，Mpc）
     * @return 视半径（Mpc）；结构在星表里查不到时返回 `null`（调用方保持当前视半径）
     */
    fun framingRadiusMpc(
        catalog: ChartCatalog,
        structure: StarMapStructureRef,
        fromPointMpc: ChartVector,
    ): Double? {
        val group = catalog.groupOf(structure.pgc)
        return when (structure.kind) {
            StarMapStructureRef.Kind.GALAXY_CLUSTER -> {
                val members = group?.memberCount ?: 0
                val offset = group?.let { (it.positionMpc - fromPointMpc).length() } ?: 0.0
                val extent = offset + clusterRadiusMpc(members)
                (extent * FRAME_MARGIN).coerceIn(CLUSTER_FLOOR_MPC, StarMapView.HOME_VIEW_RADIUS_MPC)
            }

            StarMapStructureRef.Kind.GALAXY -> {
                if (group == null) return null
                val extent = galaxyExtentMpc(structure.pgc, fromPointMpc, group.positionMpc + StarMapTargets.galaxyOffset(structure.pgc, structure.galaxyIndex))
                (extent * FRAME_MARGIN).coerceIn(GALAXY_FLOOR_MPC, GALAXY_CEILING_MPC)
            }

            StarMapStructureRef.Kind.PLANETARY_SYSTEM -> {
                if (group == null) return null
                val ordinal = structure.starIndex ?: return null
                val star = ChartStarField.headStars(structure.pgc, ordinal + 1).getOrNull(ordinal)
                    ?: return null
                val center = group.positionMpc + StarMapTargets.galaxyOffset(structure.pgc, structure.galaxyIndex) + star.offsetMpc
                val system = ChartPlanetarySystem.of(structure.pgc, ordinal)
                // 取"最外层天体到质心的距离"（含当前位置半径，见 outerRadiusAu 的注释）
                val inscribed = max(system.outerRadiusAu() * StarMapScale.MPC_PER_AU, StarMapScale.MIN_VIEW_MPC)
                val offset = (center - fromPointMpc).length()
                (offset + inscribed * StarMapScale.SYSTEM_FRAME_MARGIN).coerceIn(
                    StarMapScale.MIN_VIEW_MPC,
                    min(StarMapScale.SYSTEM_VIEW_MPC * 4.0, StarMapView.HOME_VIEW_RADIUS_MPC),
                )
            }
        }
    }

    /** 结构在星图上的中文名（日志 / 调试读数用，不画在画面上）。 */
    fun describe(structure: StarMapStructureRef): String = when (structure.kind) {
        StarMapStructureRef.Kind.GALAXY_CLUSTER -> "星系团 PGC ${structure.pgc}"
        StarMapStructureRef.Kind.GALAXY -> "星系 PGC ${structure.pgc}"
        StarMapStructureRef.Kind.PLANETARY_SYSTEM ->
            "行星系 PGC ${structure.pgc} 星 #${structure.starIndex ?: -1}"
    }
}
