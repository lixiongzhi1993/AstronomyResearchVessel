package com.spacetraveler.telescope

import java.util.Locale

/**
 * 支架屏中央准星的**两种状态**。
 *
 * | 状态 | 颜色 | 什么条件 |
 * | --- | --- | --- |
 * | [AIMING] | 黄色 | 默认；锁被解除 / 导航拒绝 / 导航改锁了别处 |
 * | [LOCKED] | 绿色 | 导航系统回执"锁定成功"，且目标仍是它 |
 *
 * 状态本身不含时间与动画：绿 / 黄是**导航回执的镜像**，不是"按下去就绿"。
 * 这条区分是本轮需求的核心（单向通知 + 结果反馈）：
 * 望远镜发请求，导航判定，回执决定颜色；望远镜**不跟随**导航改锁后的新目标。
 */
enum class TelescopeCrosshairState {

    /** 未锁定（黄色）：可以点，点了会请求锁定。 */
    AIMING,

    /** 已锁定（绿色）：再点一次是"解除锁定"。 */
    LOCKED,
}

/**
 * 准星附近（或点击时选中的）一个光点。
 *
 * @param label 显示名（天体名 / 星等代号）
 * @param distanceFromCenter 到像面中心（= 准星）的归一化距离，圆盘半径 = 1
 * @param spotIndex 在 `TelescopeFrame.spots` 里的下标（调试读数用）
 * @param bodyId 可锁定的 `WarpTarget.id`；`null` = 这个光点没有跃迁目标
 * @param isBody 是否是 `SkyBody`（用于区分"天体"与"星表恒星"的日志）
 */
data class TelescopeAimPick(
    val label: String,
    val distanceFromCenter: Double,
    val spotIndex: Int,
    val bodyId: String?,
    val isBody: Boolean,
) {

    /** 这个光点能不能被锁定。 */
    val lockable: Boolean get() = bodyId != null

    /** 一行读数。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "%s%s 偏离准星 %.1f%%",
            label,
            if (isBody) "（天体）" else "（恒星）",
            distanceFromCenter * 100.0,
        )
}

/**
 * 准星的两条**纯逻辑**：瞄准谁（显示名字）与点谁（锁定）。
 *
 * ## 为什么"瞄准"和"锁定"不是同一件事
 *
 * 用户 2026-12-02 原话：
 * > 望远镜瞄准目标后，准星旁边会显示此目标的名称（注意这里是瞄准，不是锁定，
 * > 即其他光点进入准星中心区域时，也需要显示此目标名称）。
 *
 * 所以名字走 [aimedSpot]（中心一个小圆里最近的那颗，任何时候都算），
 * 而锁定走 [nearestLockableSpot]（点在准星上时，整幅画面里离中心最近**能锁定**的那颗）。
 * 两者半径不同、判定不同，不要合并成一个函数。
 *
 * ## 为什么锁定要跳过不可锁定的光点
 *
 * 星表恒星（HYG）只是光点，没有对应的 `WarpTarget`；天体才有（`bodyId`）。
 * "点准星锁最近的光点"如果严格取最近，玩家点在一颗亮星上就永远锁不上，
 * 而这颗亮星旁边 0.2° 就是土星。所以规则是：按距离从近到远找**第一颗能锁的**，
 * 并在日志里说明跳过了哪些（不静默改目标）。
 */
object TelescopeCrosshair {

    /**
     * "准星中心区域"的半径（归一化像面坐标，圆盘半径 = 1）。
     *
     * 0.10 ≈ 像面半径的 10%，在 30° 档是 1.5°、在 0.1° 档是 0.005° ——
     * 恒为视场的 5%，与画出来的准星（臂长 6 mm / 视场半径 108 mm ≈ 5.6%）同一量级。
     * 再大就会"整幅画面都在显示名字"，再小则手一抖名字就没了。
     */
    const val AIM_RADIUS_NORMALIZED: Double = 0.10

    /**
     * 瞄准：像面中心区域里离中心最近的光点。
     *
     * @param frame 本帧求值结果；`null` = 还没有画面
     * @param radius 中心区域半径（归一化；默认 [AIM_RADIUS_NORMALIZED]）
     * @return 命中的光点；中心区域为空时 `null`
     */
    fun aimedSpot(frame: TelescopeFrame?, radius: Double = AIM_RADIUS_NORMALIZED): TelescopeAimPick? {
        // 天体铺满视场：整幅画面就是它 —— 中心必然被它覆盖，名字与锁定都该是它
        frame?.fullFrameSpot?.let { return pickOfFullFrame(it) }
        val spots = frame?.spots ?: return null
        if (spots.isEmpty()) return null
        val limit = if (radius.isFinite() && radius > 0.0) radius else AIM_RADIUS_NORMALIZED
        var bestIndex = -1
        var bestDistance = Double.MAX_VALUE
        spots.forEachIndexed { index, spot ->
            val distance = spot.distanceFromCenter
            if (distance.isFinite() && distance <= limit && distance < bestDistance) {
                bestDistance = distance
                bestIndex = index
            }
        }
        return if (bestIndex < 0) null else pickOf(spots, bestIndex)
    }

    /**
     * 锁定：整幅画面里离准星最近、**且有跃迁目标**的光点。
     *
     * 光点按"离中心多远"比较，不按光点大小：用户口径是"距离准心最近的光点"，
     * 不是"最亮的光点"（最亮的往往在视场边缘）。
     *
     * @param frame 本帧求值结果
     * @param maxRadius 只在这个半径内找（归一化；默认整个圆盘）
     * @return 选中的光点；没有可锁定目标时 `null`
     */
    fun nearestLockableSpot(
        frame: TelescopeFrame?,
        maxRadius: Double = 1.0,
    ): TelescopeAimPick? {
        // 铺满视场的天体：画面里没有比它"更近"的光点了
        frame?.fullFrameSpot?.let { spot ->
            return if (!spot.bodyId.isNullOrEmpty()) pickOfFullFrame(spot) else null
        }
        val spots = frame?.spots ?: return null
        if (spots.isEmpty()) return null
        val limit = if (maxRadius.isFinite() && maxRadius > 0.0) maxRadius else 1.0
        var bestIndex = -1
        var bestDistance = Double.MAX_VALUE
        spots.forEachIndexed { index, spot ->
            val id = spot.bodyId ?: return@forEachIndexed
            if (id.isEmpty()) return@forEachIndexed
            val distance = spot.distanceFromCenter
            if (!distance.isFinite() || distance > limit) return@forEachIndexed
            if (distance < bestDistance) {
                bestDistance = distance
                bestIndex = index
            }
        }
        return if (bestIndex < 0) null else pickOf(spots, bestIndex)
    }

    /**
     * 被跳过的不可锁定光点（日志用）：距离比 [pick] 更近、但没有 `bodyId` 的那些。
     *
     * 只用于说清"为什么锁到的不是最亮的那颗"，不参与任何判定。
     */
    fun skippedSpots(frame: TelescopeFrame?, pick: TelescopeAimPick?): List<String> {
        val chosen = pick ?: return emptyList()
        val spots = frame?.spots ?: return emptyList()
        return spots
            .filterIndexed { index, spot ->
                index != chosen.spotIndex && spot.bodyId == null && spot.distanceFromCenter < chosen.distanceFromCenter
            }
            .map { it.label ?: "光点" }
    }

    /** 光点的显示名：天体用真名，恒星用星等代号（星表没有星名）。 */
    fun labelOf(spot: TelescopeSkySpot): String =
        spot.label ?: if (spot.isBody) "天体" else String.format(Locale.US, "%.1f等星", spot.intensity)

    /** 下标 → 结果对象。 */
    private fun pickOf(spots: List<TelescopeSkySpot>, index: Int): TelescopeAimPick {
        val spot = spots[index]
        return TelescopeAimPick(
            label = labelOf(spot),
            distanceFromCenter = spot.distanceFromCenter,
            spotIndex = index,
            bodyId = spot.bodyId,
            isBody = spot.isBody,
        )
    }

    /**
     * 铺满视场的天体 → 结果对象。
     *
     * `spotIndex = -1`：它不在 `frame.spots` 里（铺满时不单画圆盘），
     * 所以 [skippedSpots] 不会把它当成"被跳过的光点"。
     */
    private fun pickOfFullFrame(spot: TelescopeSkySpot): TelescopeAimPick =
        TelescopeAimPick(
            label = labelOf(spot),
            distanceFromCenter = 0.0,
            spotIndex = -1,
            bodyId = spot.bodyId,
            isBody = true,
        )
}
