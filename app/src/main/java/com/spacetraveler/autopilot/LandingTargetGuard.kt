package com.spacetraveler.autopilot

/**
 * 把关「这一趟落的那颗天体」是否就是导航要落的那颗。
 *
 * ## 为什么需要它
 *
 * 降落评估（`updateLandingAssessment`）挑的是**全系里离地最低的岩质天体**，
 * 与「航线这一站要去哪颗」完全无关。航点落在气巨（海王星、木星这类没有高度场的天体）时，
 * 判据里没有一颗天体"在脚下"，于是它只能挑到几 AU 之外某颗岩石天体（模拟器实测：
 * 抵达海王星后候选是 14 AU 外的冥王星）。
 *
 * 不接受这层把关时，`requestLanding` 会受理这次评估，`advanceSurfaceApproach`
 * 随后按那颗岩石天体的中心推进高度剖面 —— 船从海王星被**一步拖到冥王星**
 * （2026-11-22 模拟器实测位移约 9.5 AU）。这是原则 1 的硬伤（伪造到达），
 * 不是画面问题，所以必须在契约层挡掉，而不是调 UI 参数。
 *
 * ## 判据
 *
 * 只是"两个标签相同"这一条纯判定：不给标签就放行（调试摆位、无航线的单手降落都属这类），
 * 有导航目标时**必须**一致。拆成纯函数是为了能脱离 Stage 单测。
 */
object LandingTargetGuard {

    /**
     * 判定给定的降落候选天体能否服务当前导航目标。
     *
     * @param navigationTargetLabel 导航目标天体名（`waypointArrivedLabel` / `waypointApproachLabel`）；
     *   为 `null` 表示当前不是航线导航（手动降落 / 调试摆位），一律放行
     * @param landingCandidateLabel 降落评估挑中的天体名；为 `null`（没有评估/没记名字）时放行，
     *   由调用方先走"还没有降落评估"的分支
     * @return 拒绝原因；`null` 表示可以继续
     */
    fun rejectionFor(
        navigationTargetLabel: String?,
        landingCandidateLabel: String?,
    ): LandingRejectReason? {
        if (navigationTargetLabel == null) return null
        if (landingCandidateLabel == null) return null
        return if (landingCandidateLabel == navigationTargetLabel) {
            null
        } else {
            LandingRejectReason.TARGET_HAS_NO_TERRAIN
        }
    }
}
