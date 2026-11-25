package com.spacetraveler.surface

/**
 * 一片地表的**可站立性**（脚下能不能站人 / 能不能落点）。
 *
 * 三个消费者共用同一个判据，各写一遍就会出现"能落不能站""能站不能走"的倒挂：
 * - 出舱：`EgressPlacement.standability`（决定 `EgressAvailability.BLOCKED_TERRAIN`）；
 * - 地表移动：`Holoport` 的全息落点（推杆后落点必须站得住）；
 * - 降落：`LandingSite` 用自己的 30°（**降落**比**站立**更严，见下）。
 *
 * 放在 `surface` 而不是某个消费者里：它是"地面"的属性，不是"出舱"或"移动"的属性；
 * 两个消费者都本来就依赖 `surface`（`TerrainHeightField` / `SurfaceHandover`）。
 */
enum class TerrainStandability {
    /** 坡度在门槛内，可以站。 */
    STANDABLE,

    /** 坡度超过 35°：拒绝出舱 / 拒绝落点，提示换个位置。 */
    TOO_STEEP,

    /** 没有解析高度场（不应发生在有地表的降落后，留作防御）。 */
    NO_TERRAIN,
}

/**
 * "能不能站在这块地上"的**唯一门槛**（纯函数，JVM 可测）。
 *
 * ## 为什么是 35° 而不是降落的 30°
 *
 * `LandingSite.MAX_SLOPE_DEGREES = 30°` 是**降落判定**：飞船整机要压在地形上，
 * 30° 以上起落架会悬空。**站立**没有这个约束，所以出舱与行走放宽到 35°
 * （`design/egress.md` §6 的独立门槛）。
 *
 * 两者的关系是"降落 ⇒ 可站"（30° < 35°，不会出现"能落不能站"）；
 * 反向不成立，所以不要用本判据去放行降落。
 */
object GroundStandability {

    /**
     * 可站立的最大坡度（度）。
     *
     * 35° 的来历：出舱设计 §6 定的独立门槛（比降落的 30° 宽 5°，给"能落的地方一定站得住"
     * 留余量）。改它要同时改 `design/egress.md` §6 与 `design/avatar-and-locomotion.md` §2.3.1。
     */
    const val MAX_SLOPE_DEGREES: Double = 35.0

    /**
     * 按坡度与"有没有地形"给可站立性。
     *
     * @param slopeDegrees 该点的地表坡度（度，0 = 水平）；非有限值按"没有地形"处理
     * @param hasTerrain 是否解析到了高度场（`false` = 悬空 / 水面以下没有接触面）
     * @return 三态可站立性
     */
    fun of(slopeDegrees: Double, hasTerrain: Boolean): TerrainStandability {
        if (!hasTerrain) return TerrainStandability.NO_TERRAIN
        if (!slopeDegrees.isFinite()) return TerrainStandability.NO_TERRAIN
        return if (slopeDegrees > MAX_SLOPE_DEGREES) {
            TerrainStandability.TOO_STEEP
        } else {
            TerrainStandability.STANDABLE
        }
    }
}
