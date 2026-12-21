package com.spacetraveler.navigation

import com.spacetraveler.math.Vec3

/** 轨道线和小行星带测试的黄道外远景，保持测量条件独立于游戏出生点。 */
internal object OuterSolarView {
    val cruise = SystemCruiseState(0.0, 70.0, -70.0)
    val viewDirectionToStar = SystemSkyFromCruise.stageDirectionOf(Vec3(0f, -1f, 1f), Vec3.FORWARD)
}
