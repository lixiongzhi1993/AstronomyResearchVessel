package com.spacetraveler.landing

/**
 * **自动降落**的下沉速度剖面（纯函数）。
 *
 * ## 2026-11-21 起换成「反应时间限速」
 *
 * 旧剖面是 `v = 2 + 18 × (h / 200)`（线性），手调出来的、与"能不能穿模"无关。
 * 现在与起飞共用 [ReactionSpeedLaw]：**速度上限 = max(h / 5 s, 1 m/s)**，
 * 也就是任何时刻都留 5 秒反应时间 —— 这是用户 2026-11-20 拍板的口径，
 * 让自动驾驶在"看不见接触面"时也不会撞上去。
 *
 * | 距 5 m 停靠高度 | 速度 | 说明 |
 * | --- | --- | --- |
 * | 195 m | 39 m/s | 远距离快下，200 m 段约 23 s |
 * | 100 m | 20 m/s | |
 * | 20 m | 4 m/s | |
 * | 5 m | 1 m/s | 最后 5 m 用 5 s，轻放 |
 *
 * 总时长约 23.4 s（`5·ln(200/5) + 5`，见 [ReactionSpeedLaw.secondsToCoverM]）。
 *
 * ## 为什么下限是 1 m/s 而不是 0
 *
 * 速度为 0 时下沉会停住（`h` 再也不减），必须靠"到达判据"收拾。留 1 m/s 让
 * [nextAltitudeM] 单调收敛到 0，再由宿主按 `≤ 0` 判"已落到悬停高度"。
 */
object LandingDescent {

    /**
     * 剖面顶端（[PROFILE_HEIGHT_M] = 200 m）处的速度（米/秒）。
     *
     * 不是独立常量：它就是 `200 / REACTION_SECONDS`，写成常量只为让日志与测试好读。
     */
    const val TOP_SPEED_M_PER_SECOND: Double = 40.0

    /** 贴到悬停高度时的速度（米/秒），即 [ReactionSpeedLaw.MIN_SPEED_M_PER_SECOND]。 */
    const val TOUCHDOWN_SPEED_M_PER_SECOND: Double = ReactionSpeedLaw.MIN_SPEED_M_PER_SECOND

    /** 速度剖面的参考高度（米）：需求给的评估上限 200 m，正好是剖面起点。 */
    const val PROFILE_HEIGHT_M: Double = LandingSite.MAX_ALTITUDE_M

    /**
     * 距悬停还有 [heightAboveTargetM] 米时的下沉速度（米/秒）。
     *
     * @param heightAboveTargetM 距目标悬停高度的剩余高度（米；负值按 0 处理）
     * @return 下沉速度，恒 ≥ [TOUCHDOWN_SPEED_M_PER_SECOND] 且随高度单调增
     */
    fun speedAtHeightM(heightAboveTargetM: Double): Double = ReactionSpeedLaw.speedM(heightAboveTargetM)

    /**
     * 一步下沉之后的剩余高度。
     *
     * @param heightAboveTargetM 当前距目标悬停高度的剩余高度（米）
     * @param deltaSeconds 帧时长（秒）；非有限或 ≤ 0 时原样返回
     * @return 新的剩余高度（米，不小于 0）
     */
    fun nextHeightM(heightAboveTargetM: Double, deltaSeconds: Double): Double =
        ReactionSpeedLaw.nextHeightM(heightAboveTargetM, deltaSeconds)

    /**
     * 一步下沉之后的**离地高度**（米）：`max(当前高度 − 本帧下沉距离, 悬停高度)`。
     *
     * ## 为什么这一步要有纯函数（2026-11-20 实测的缺陷）
     *
     * 第一版把下界写成**平均球面**（"地形起伏由下一帧的 5 m 地板收拾"），实现在宿主里、
     * 只有模拟器能跑。地球落点实测 `地形高 = −3686.4 m`（地表在平均球面**以下** 3.7 km）：
     * 船降完第一段 150 m 就贴在平均球面上，每帧下沉被夹成 0 —— 读数一直是
     * `下降中=true`、离地 3686 m，**永远到不了 5 m**，T3 地形也就永远接不上。
     *
     * 现在下界就是悬停高度本身，与地形高度无关 ⇒ 盆地 / 高原 / 海面走同一条路径。
     * 地形只影响"球心距 ↔ 离地高度"的换算（由调用方用 `平均半径 + 地形高 + 离地` 算）。
     *
     * @param currentAltitudeM 当前离地高度（米）
     * @param dropM 本帧计划下沉的距离（米；负值按 0 处理）
     * @param hoverM 悬停高度（米，产品口径 5 m）
     * @return 下沉之后的离地高度（米）；恒 ≥ [hoverM]
     */
    fun nextAltitudeM(currentAltitudeM: Double, dropM: Double, hoverM: Double): Double {
        if (!currentAltitudeM.isFinite()) return hoverM
        val wantedM = currentAltitudeM - dropM.coerceAtLeast(0.0)
        return wantedM.coerceAtLeast(hoverM)
    }
}
