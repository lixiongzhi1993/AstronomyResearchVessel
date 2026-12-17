package com.spacetraveler.starmap

import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind

/**
 * **返航目标**：离开母星系之后，把「银河系 → 太阳系」这一对目标算成可跃迁目标。
 *
 * ## 为什么不能在目标表里预先放一条"银河系"
 *
 * `WarpTarget` 的几何是"天球方向 + 从**原点**算的距离"。母星系就在原点：
 * 在银河系里时它的距离恒为 0（倒计时算不出来），在别的星系里时"从原点算的方向"
 * 恰好与玩家眼里的方向**相反**。所以它只能是**动态目标**：
 * 用飞船当前的全局位置反推方向与距离（这就是 `UniversalPosition` 的第一个实际用途）。
 *
 * ## 为什么返回两条（星系 + 太阳系）
 *
 * 抵达星系是**航点**，不是终点：`WarpDescent` 会降一档转向它的成员行星系
 * （见 `WarpDescent.planDescent` 的规则 1）。母星系里唯一有内容的行星系就是太阳系，
 * 所以把 `Sol` 作为子目标一起登记，抵达银河系之后下潜链就能自然落到太阳系 ——
 * 不需要在 `FlightSession` 或组合根里写任何"回母星系特判"。
 *
 * 两条目标的方向相同、距离相同：航段行程会退化成
 * `WarpDescent.legDistanceLightYears` 的**下限**（约几秒），这正好是"已经到门口了"的语义。
 *
 * ## 什么时候不建
 *
 * 飞船在母星系里（全局位置落在原点容差内）时不返回任何目标：
 * 距离 0 的目标无法算跃迁时间，而且"从家里返航到家里"没有意义。
 */
object HomeReturnTargets {

    /** 未编目的临时行星系只有来向。给它稳定的近邻距离，避免把未登记地址当成已在太阳系。 */
    fun estimatedOrigin(id: String, direction: com.spacetraveler.math.Vec3): UniversalPosition {
        val ly = 4.0 + (id.hashCode() and 0x3ff)
        val p = ChartDirection.worldFromStageDirection(direction, ly / StarMapScale.LY_PER_MPC)
        return UniversalPosition.ofMegaparsecs(p.x, p.y, p.z)
    }

    /**
     * 航点是否在太阳系方向（判定"这是不是返航对"用，日志与 HUD 只读）。
     *
     * @param id 目标 id
     */
    fun isReturnTarget(id: String): Boolean = id == HomeGalaxy.ID || id == SolarSystem.ID

    /**
     * 由飞船的**全局位置**算返航目标对。
     *
     * @param shipPositionLy 飞船当前全局位置（光年，原点 = 银河系中心）。
     *   不在母星系里时 `lengthLy` 必须大于 [UniversalPosition.ORIGIN_TOLERANCE_LY]。
     * @return `[银河系, 太阳系]`；在母星系里（或位置非有限）时返回空列表
     */
    fun of(shipPositionLy: UniversalPosition): List<WarpTarget> {
        if (!shipPositionLy.isFinite) return emptyList()
        val distanceLy = shipPositionLy.lengthLy
        if (!(distanceLy > UniversalPosition.ORIGIN_TOLERANCE_LY)) return emptyList()
        // 从飞船指向原点 = 负的当前位置。星图旋转是线性的，所以直接取反分量即可
        // （不必先换成 Mpc 再换回来：`stageDirection` 只关心方向，长度会被归一化）。
        val direction =
            ChartDirection.stageDirection(
                ChartVector(-shipPositionLy.xLy, -shipPositionLy.yLy, -shipPositionLy.zLy),
            )
        val home =
            WarpTarget(
                id = HomeGalaxy.ID,
                name = HomeGalaxy.NAME,
                kind = WarpTargetKind.GALAXY,
                direction = direction,
                distanceLightYears = distanceLy,
            )
        val sol =
            WarpTarget(
                id = SolarSystem.ID,
                name = SolarSystem.CENTER_NAME,
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = direction,
                // 与母星系同距：这一段行程没有"额外的光年"可飞，只剩下降档后的下限
                distanceLightYears = distanceLy,
                parentId = HomeGalaxy.ID,
            )
        return listOf(home, sol)
    }
}
