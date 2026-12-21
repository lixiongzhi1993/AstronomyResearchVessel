package com.spacetraveler.surface

/**
 * 地表世界**天空层几何半径**的唯一口径（BUG-0217）。
 *
 * ## 它回答什么
 *
 * 贴地那一帧，大气穹顶 / 云穹顶 / 云团壳 / 太阳盘这些"天空层"必须放在**多远处**。
 *
 * ## 为什么必须有这条口径（而不是沿用天球半径）
 *
 * 这些层都是**加法或半透明**、且 `depthWrite = false` + `depthTest = true`
 * （`universe/SkyDome.kt` 的材质配置）。它们的不变式是"地形必须比天空层近" ——
 * 靠深度测试让地形自己遮住地平线以下的部分。
 *
 * 舱内舷窗那条链的天球半径是 **10 m**（`PORTHOLE_SKY_RADIUS_M`），穹顶因此是 **9.8 m**；
 * 而地表地形画到 **≈1948 m**。半径反了两个数量级 ⇒ 加法天空层**通过深度测试压在地面上**，
 * 只在 `√(R² − 眼高²) ≈ 9.7 m` 以内被地形挡掉 ⇒ 脚下出现一圈硬边圆弧（用户 2026-11-28 报的
 * "一定范围内雾没有覆盖"）。所以地表这一档必须**按地形真实画到多远**反算天空层半径。
 *
 * ## 为什么是 1.5 倍
 *
 * 覆盖半径是"从锚点量"的，而天空层球心跟着**眼睛**走。玩家走动会让地形最远端与眼睛的
 * 距离在 `覆盖半径 ± 位移` 之间变化；1.5 倍留出"走出半程仍在球内"的余量，
 * 又不会把球推到远平面（KB C69：1e12 m 才裁切，2.9 km 远不是门槛）。
 * 取更大（例如 10 倍）没有收益：远近只影响排序，不影响角度。
 *
 * ## 上下限
 *
 * - 下限 [MIN_LAYER_RADIUS_M] = 10 m：地形还没就绪（`terrainReachM = 0`）时不要建出零半径球；
 * - 上限 [MAX_LAYER_RADIUS_M] = `1.5 × 地面视距上限`（当前 150 km）：**由上限派生**，
 *   不是另一个独立常数 —— 两处各写一个数必然漂移（2026-11-30 抬上限时差点踩到）。
 *
 * ## 纯逻辑
 *
 * 不 import 平台 SDK、不读全局状态 —— 所以"半径够不够远"这件事能在 JVM 里判死
 * （`SurfaceSkyDistanceTest`）。**唯一的调用者**是 `SurfaceWorldRig.applySky`。
 */
object SurfaceSkyDistance {

    /**
     * 天空层半径相对地形覆盖半径的倍数（无量纲）。
     *
     * 见文件头的"为什么是 1.5 倍"。调小到 1.0 也能在"玩家站在锚点上"时成立，
     * 但一走动就有远端地面跑到球外；调大到 3 以上不会更安全（上下限已经覆盖）。
     */
    const val OVER_TERRAIN_SCALE: Double = 1.5

    /**
     * 天空层半径下限（米）：10 m。
     *
     * 与舱内那条链同一个量级（`PORTHOLE_SKY_RADIUS_M`）。只在"地形这一帧还没报出覆盖半径"
     * 时生效 —— 此时宁可先按 10 m 建，下一帧再按真实覆盖放大（缩放是实体变换，不重建网格）。
     */
    const val MIN_LAYER_RADIUS_M: Double = 10.0

    /**
     * 天空层半径上限（米）：`1.5 × 地面视距上限` = **150 km**（由上限派生，不另立一个数）。
     *
     * ## 为什么派生而不是写死
     *
     * 不变式只有一条：**天空层必须在地形之外**（[layerRadiusM] > 本帧地形覆盖半径），
     * 否则加法天空层会压在地面上（BUG-0217）。地形覆盖半径受 `GROUND_DRAW_CEILING_M`
     * 约束，所以"1.5 倍"的上限必须跟着那个常量走 —— 两处各写一个数必然漂移
     * （2026-11-30 把上限从 40 km 抬到 100 km 时，如果这里仍留 40 km，穹顶就会落到
     * 地形里面，而且只在 > 26.7 km 覆盖时才暴露）。
     *
     * ## 为什么派生值正好也是深度可靠线的边缘
     *
     * `1.5 × 100 km = 150 km`，与 `changes/2026-11-17-depth-buffer-measured.md` §2.4 的
     * "~150 km 以上深度不再遮挡"同档。两条约束**同时**卡在 150 km，这不是巧合而是选
     * `GROUND_DRAW_CEILING_M` 时按它反推的结果（那条 KDoc 有完整推导）。
     */
    const val MAX_LAYER_RADIUS_M: Double = SurfaceDrawDistance.GROUND_DRAW_CEILING_M * OVER_TERRAIN_SCALE

    /**
     * 贴着这片地面时，天空层该放多远（米）。
     *
     * @param terrainReachM 本帧地形**真实画到多远**（米，`TerrainSurfaceRig.viewDistanceM`
     *   即传给着色器的雾饱和距离）。`≤ 0` / 非有限值 = 地形还没报（首帧）⇒ 退 [MIN_LAYER_RADIUS_M]
     * @return 天空层半径（米），恒在 `[MIN_LAYER_RADIUS_M, MAX_LAYER_RADIUS_M]` 内
     */
    fun layerRadiusM(terrainReachM: Double): Double {
        if (!terrainReachM.isFinite() || terrainReachM <= 0.0) return MIN_LAYER_RADIUS_M
        // ==== 临时实验 B（BUG-0373 取证用：回到 1.5× / 150 km 上限）====
        val wanted = terrainReachM * OVER_TERRAIN_SCALE
        return wanted.coerceIn(MIN_LAYER_RADIUS_M, MAX_LAYER_RADIUS_M)
    }

    /**
     * 这个覆盖半径是不是已经顶到上限（再远就**不能**保证"天空层在地形之外"）。
     *
     * 只用于日志：顶到上限时必须能看见一次告警，而不是让不变式静默失效。
     *
     * 判据是 `1.5 × 覆盖 > 上限`：那时 1.5 倍的走动余量已经吃掉，但**硬不变式**
     * （穹顶 > 覆盖）在 `覆盖 ≤ GROUND_DRAW_CEILING_M` 时仍成立 —— 而后者由
     * `TerrainSurfaceRig` 的 `min(drawDistanceM, coverageM)` 保证。所以这里告警的是
     * "余量没了"，不是"已经错了"。
     *
     * @param terrainReachM 同 [layerRadiusM]
     * @return `true` = `1.5 × 覆盖半径` 超过 [MAX_LAYER_RADIUS_M]
     */
    fun exceedsCeiling(terrainReachM: Double): Boolean =
        terrainReachM.isFinite() && terrainReachM > MAX_LAYER_RADIUS_M / OVER_TERRAIN_SCALE
}
