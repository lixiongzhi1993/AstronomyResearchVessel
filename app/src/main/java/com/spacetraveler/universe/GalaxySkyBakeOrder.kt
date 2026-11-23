package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalacticOdometry
import com.spacetraveler.galaxy.InteriorSkyParameters

/**
 * 一次天图烘焙的**订单**：缓存键 + 星系 id + 观察者参数。
 *
 * ## 为什么把三样捆在一起
 *
 * 天图不再只由"哪颗星系"决定，还由"站在星系里哪一点"决定（方案
 * [`approach-pacing-and-sky-follow.md`](../../../../../../docs/design/approach-pacing-and-sky-follow.md) §3）。
 * 若调用方分别传 `galaxyId` 与 `InteriorSkyParameters`，就很容易出现
 * "请求用了新参数、取图仍按星系 id"这种错配：缓存命中一张**站在别处**的天图，
 * 画面不报错、只是带的位置不对 —— 这种错最难查。
 *
 * 所以把键与参数绑成一个不可变订单，缓存只认订单、不认裸 id。
 *
 * ## 键的构成
 *
 * 键 = `星系id|r<半径桶>|h<高度桶>`，量化公式唯一来源是
 * [GalacticOdometry.bucketKeyOf]（与跟随侧 `GalacticOdometry.bucketKey()` 共用）。
 * **方位角不进键**：它靠转天球实体免费实现，重烘只为半径与高度。
 *
 * @param key 缓存键（见上）
 * @param galaxyId 星系稳定 id（配方种子，决定这颗星系长什么样）
 * @param parameters 观察者与积分参数（半径 / 高度 / 步数）
 */
data class GalaxySkyBakeOrder(
    val key: String,
    val galaxyId: String,
    val parameters: InteriorSkyParameters,
) {
    companion object {

        /**
         * **抵达时**的订单：观察者取配方默认位置（太阳位置，8.15 kpc、盘面高度 0）。
         *
         * 与跟随侧 [GalacticOdometry.enter] 的基线是同一个点，所以抵达那张图
         * 天然就是"进入点桶"的那一张 —— 进去之后不会立刻再烘一次。
         *
         * @param galaxyId 星系稳定 id
         */
        fun entry(galaxyId: String): GalaxySkyBakeOrder =
            following(
                galaxyId = galaxyId,
                radiusKpc = InteriorSkyParameters.DEFAULT_OBSERVER_RADIUS_KPC,
                heightKpc = 0.0,
            )

        /**
         * **跟随**时的订单：观察者在星系盘内的径向 / 纵向位置。
         *
         * 步数固定取 [InteriorSkyParameters.BAKE_MARCH_STEPS]（64）：重烘要 9.3 s 后台时间，
         * 跟着位移换图时用 192 步会把"飞行中"变成"一直在烘"。
         *
         * @param galaxyId 星系稳定 id
         * @param radiusKpc 观察者半径（kpc，调用方负责夹紧到盘内）
         * @param heightKpc 观察者高度（kpc，正值朝北银极）
         */
        fun following(
            galaxyId: String,
            radiusKpc: Double,
            heightKpc: Double,
        ): GalaxySkyBakeOrder =
            GalaxySkyBakeOrder(
                key = GalacticOdometry.bucketKeyOf(galaxyId, radiusKpc, heightKpc),
                galaxyId = galaxyId,
                parameters =
                    InteriorSkyParameters(
                        observerRadiusKpc = radiusKpc,
                        observerHeightKpc = heightKpc,
                        marchSteps = InteriorSkyParameters.BAKE_MARCH_STEPS,
                    ),
            )
    }
}
