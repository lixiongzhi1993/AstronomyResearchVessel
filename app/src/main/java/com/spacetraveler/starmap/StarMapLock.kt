package com.spacetraveler.starmap

import kotlin.math.max

/**
 * 瞄准圈当前咬住的东西。
 *
 * 四项可以同时有值：星系团区域、它中心那颗星系、其下的行星系、相对中央天体的系内坐标。
 * 还没放大到的那一项是 `null`。
 *
 * @param level 视半径决定的层级（与锁定对象差一档分辨率）
 * @param clusterPgc 星系团区域的 PGC。星表里**一个群就是一个星系团区域**
 * @param galaxyPgc 圈正下方那颗星系的 PGC。宽视野时就是该群的主星系
 * @param planetarySystemOrdinal 行星系序号（= 星系星场里的光点下标）
 * @param inSystemOffsetAu 焦点相对中央天体的偏移（AU）。只在 [StarMapLevel.PLANETARY_SYSTEM] 填
 */
data class StarMapLock(
    val level: StarMapLevel,
    val clusterPgc: Int?,
    val galaxyPgc: Int?,
    val planetarySystemOrdinal: Int?,
    val inSystemOffsetAu: ChartVector?,
) {

    /** 圈里是否真的咬住了某个可锁定对象（决定「锁定」按钮是否可用）。 */
    val isLockable: Boolean get() = clusterPgc != null

    /**
     * 一行说明。**只写可核对的量**：PGC 是星表原值，行星系序号是星场下标。
     * 不写"某某星云"这种从星表里推不出来的名字。
     */
    fun describe(): String {
        val cluster = clusterPgc ?: return "空域"
        val system = planetarySystemOrdinal
        return if (system == null) {
            "星系群 PGC $cluster"
        } else {
            "星系群 PGC $cluster · 行星系 #$system"
        }
    }
}

/**
 * 由「瞄准圈位置 + 视半径」读锁定，**纯函数**，不画任何字、不读全局状态。
 *
 * 从子项目 `UniverseLockReader` 移植。之所以能这么干净：瞄准圈钉在画面中心，
 * 它的世界位置就是 [StarMapView.focusMpc]，放大不改变这个点，
 * 所以"圈里是什么"只取决于"这个点落到了谁身上"和"现在放得够不够近"。
 */
object StarMapLockReader {

    /**
     * 读取当前锁定。
     *
     * @param catalog 星系群表
     * @param view 当前视角
     */
    fun read(catalog: ChartCatalog, view: StarMapView): StarMapLock {
        val level = StarMapScale.level(view.viewRadiusMpc)
        val group = nearestGroup(
            groups = catalog.groups,
            focusMpc = view.focusMpc,
            maxDistanceMpc = groupCaptureMpc(level, view.viewRadiusMpc),
        ) ?: return StarMapLock(level, null, null, null, null)

        if (level == StarMapLevel.CLUSTER_REGION) {
            // 圈大约占半幅的 8%：只有落在圈心附近才把"那一颗星系"也记上
            val onThePoint = (view.focusMpc - group.positionMpc).length() <= view.viewRadiusMpc * 0.08
            return StarMapLock(
                level = level,
                clusterPgc = group.pgc,
                galaxyPgc = if (onThePoint) group.pgc else null,
                planetarySystemOrdinal = null,
                inSystemOffsetAu = null,
            )
        }

        val star = ChartStarField.of(group.pgc).nearest(view.focusMpc - group.positionMpc)
            ?: return StarMapLock(level, group.pgc, group.pgc, null, null)
        val starWorld = group.positionMpc + star.offsetMpc
        val distance = (view.focusMpc - starWorld).length()
        val framing = StarMapScale.systemFramingRadiusMpc(
            ChartPlanetarySystem.of(group.pgc, star.index),
        )
        // 视半径收到取景半径、焦点还在这一系里面时，即使大于固定的 80 AU，也按行星系读
        val atSystemFrame = view.viewRadiusMpc <= framing * 1.02 && distance <= framing * 1.15
        val reported = if (atSystemFrame) StarMapLevel.PLANETARY_SYSTEM else level
        // 星系尺度下，只有光点进到圈附近才记这颗行星系（圈占半幅的 8%）
        if (reported == StarMapLevel.GALAXY && distance > view.viewRadiusMpc * 0.08) {
            return StarMapLock(reported, group.pgc, group.pgc, null, null)
        }
        val offsetAu = if (reported == StarMapLevel.PLANETARY_SYSTEM) {
            (view.focusMpc - starWorld) * StarMapScale.AU_PER_MPC
        } else {
            null
        }
        return StarMapLock(reported, group.pgc, group.pgc, star.index, offsetAu)
    }

    /**
     * 这一档里焦点离群中心多远还算落在它上面（Mpc）。
     *
     * 放得越大捕获半径越大，否则开局那一档（视半径 17000 Mpc）永远对不准任何一个点。
     *
     * @param level 当前层级
     * @param viewRadiusMpc 视半径（Mpc）
     */
    fun groupCaptureMpc(level: StarMapLevel, viewRadiusMpc: Double): Double = when (level) {
        StarMapLevel.CLUSTER_REGION -> max(8.0, viewRadiusMpc * 0.05)
        StarMapLevel.GALAXY -> max(0.5, viewRadiusMpc * 0.85)
        StarMapLevel.PLANETARY_SYSTEM -> 1.0
    }

    /**
     * 捕获半径内离焦点最近的星系群。
     *
     * 线性扫描 38k 条：一次约 0.2 ms，只在改变视角时调用，不进每帧循环。
     *
     * @param groups 星系群表
     * @param focusMpc 瞄准圈位置（Mpc）
     * @param maxDistanceMpc 捕获半径（Mpc）
     * @return 最近的群；半径内没有时返回 `null`
     */
    fun nearestGroup(
        groups: List<GalaxyGroupRecord>,
        focusMpc: ChartVector,
        maxDistanceMpc: Double,
    ): GalaxyGroupRecord? {
        var best: GalaxyGroupRecord? = null
        var bestDistance2 = maxDistanceMpc * maxDistanceMpc
        for (group in groups) {
            val dx = group.positionMpc.x - focusMpc.x
            val dy = group.positionMpc.y - focusMpc.y
            val dz = group.positionMpc.z - focusMpc.z
            val distance2 = dx * dx + dy * dy + dz * dz
            if (distance2 < bestDistance2) {
                bestDistance2 = distance2
                best = group
            }
        }
        return best
    }
}
