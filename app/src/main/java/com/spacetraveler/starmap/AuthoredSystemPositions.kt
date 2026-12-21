package com.spacetraveler.starmap

import com.spacetraveler.math.AstronomicalScale
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.universe.CompactRemnantCatalog
import com.spacetraveler.universe.SolarSystem

/**
 * **手写行星系的全局位置**（光年，原点 = 星图原点 = 银河系中心）。
 *
 * ## 为什么需要它
 *
 * [StarMapTargets.positionOf] 只认星表产出的 id（`chart:group/…`）与母星系
 * （`galaxy:Milky Way`）。手写来源的行星系 —— `Sol` 与 `remnant:*` —— 在它的眼里
 * 全都解析成 `null`，于是组合根在写盘 / 算返航目标时退回"原点"：
 *
 * - 存档算"在母星系里"，返航目标（银河系 / 太阳系）永远不登记；
 * - 玩家飞到 936 ly 外的船帆座脉冲星之后，`target find 太阳` / `target lock Sol`
 *   查不到任何东西，**回不了家**（2026-11-30 实测）。
 *
 * 这不是"星图上没有位置"的问题：具名致密天体有真实的赤经赤纬与距离，
 * 太阳系本身就是星图原点的约定基准。本对象把这两类 id 换成 [UniversalPosition]，
 * 让存档、返航目标、飞船标记能用同一套全局坐标。
 *
 * ## 口径
 *
 * | id | 位置 |
 * | --- | --- |
 * | `Sol` | 原点（星图把整个银河系压缩成一个点，太阳系是基准） |
 * | `remnant:<key>` | 沿该天体的天球方向 × 观测距离（距离是日心距，与原点基准一致） |
 * | 其余 | `null`（交给调用方降级） |
 */
object AuthoredSystemPositions {

    /**
     * 行星系 id → 全局位置。
     *
     * @param systemId 当前层级的行星系 id（可能为 `null`）
     * @return 全局位置（光年）；不是手写来源的行星系时 `null`
     */
    fun of(systemId: String?): UniversalPosition? {
        if (systemId == null) return null
        if (systemId == SolarSystem.ID) return UniversalPosition.ORIGIN
        val remnant = CompactRemnantCatalog.remnantOf(systemId) ?: return null
        val world = ChartDirection.worldFromStageDirection(
            direction = remnant.direction,
            distanceMpc = remnant.distanceLightYears / AstronomicalScale.LY_PER_MPC,
        )
        return UniversalPosition.ofMegaparsecs(world.x, world.y, world.z)
    }
}
