package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3

/**
 * 沉浸星图里的**一个可点选的天文结构**（纯领域，不含 SDK 与星表类型）。
 *
 * ## 谁产出它
 *
 * 适配层把星表 / 程序化宇宙翻译成这个类型，再交给状态机与渲染层：
 * 微波背景壳、星系团、星系、行星系、天体都长成同一个形状。领域层不认识
 * `ChartCatalog`，也不认识 `WarpTarget` —— 这样层级状态机可以在 JVM 上完整测。
 *
 * ## 坐标
 *
 * [centerM] 是**立方体本地坐标**（原点在立方体中心，单位米，跟随玩家当前看到的构图）。
 * 它由适配层按当前层的投影算好；状态机只做"夹进立方体"与"居中"两类几何操作。
 *
 * ## 半径的两个含义（不要混）
 *
 * | 字段 | 是什么 | 什么时候用 |
 * | --- | --- | --- |
 * | [radiusM] | 这个结构在**父层构图**里的显示半径（米） | 点选判定、圆环内的预览尺寸 |
 * | `ImmersiveChartParams.markedStructureRadiusM` | 被选中后统一放大到的半径 | 选中 / 边界圈 / 坍缩回退 |
 *
 * 被选中之后**不再**使用 [radiusM]：需求第 8 条要求所有被选中的结构半径都等于
 * "边界半径 − 1 cm"，否则同一个边界圈里会出现大小不一的球。
 *
 * @param id 结构 id（星图 id 或程序化 id；日志与航线反查用）
 * @param tier 结构自身的层级
 * @param name 玩家可见名
 * @param centerM 结构中心（立方体本地坐标，米）
 * @param radiusM 父层构图里的显示半径（米）
 * @param spectrumKelvin 光谱色温（开尔文）；`null` = 没有可用的光谱，雾用层级基色
 * @param expandable 是否有可展开的详细结构（需求第 11 条：无详细数据且未开虚拟天体时为 false）
 * @param coordinatesLabel 具体坐标读数（航线信息页显示）；没有时为空串
 * @param orbitFraction 天体在母行星系里的轨道半径比例（0..1，最外层 = 1）；
 *   非天体层恒为 0。2026-12-04 需求星图第 6 条：轨道环与天体小球按它排。
 * @param parentId 母结构 id（搜索"查看"要回到上级尺度）；最外层为空串
 */
data class ImmersiveStructure(
    val id: String,
    val tier: ImmersiveTier,
    val name: String,
    val centerM: Vec3,
    val radiusM: Double,
    val spectrumKelvin: Float? = null,
    val expandable: Boolean = true,
    val coordinatesLabel: String = "",
    val orbitFraction: Double = 0.0,
    val parentId: String = "",
    /** 行星系的真实轨道面与天体类型，中心星及不稳定轨道同样携带外观。 */
    val body: ImmersiveBody? = null,
    val flightTarget: com.spacetraveler.universe.WarpTarget? = null,
    /** 局部轨道圆心（m）。卫星填写母行星中心，其余天体绕本层原点。 */
    val moonOrbitCenterM: Vec3? = null,
    /** 共用分带缩尺时的真实系内坐标（AU），用于飞船插值。 */
    val orbitSourceAu: Vec3? = null,
) {

    /**
     * 现在能不能被展开。
     *
     * 两条同时成立：**有内部**（天体是终点）且 [expandable]（有详细数据或开了虚拟天体）。
     * 这是"展开按钮置灰 / 拉伸回弹"的唯一判据（需求第 11 条）。
     */
    val canExpand: Boolean get() = expandable && tier.hasInterior

    /** 换一个中心（保持其它字段不变）。 */
    fun movedTo(centerM: Vec3): ImmersiveStructure = copy(centerM = centerM)

    /** 调试 / 日志一行。 */
    fun describe(): String =
        "${tier.displayName}「$name」中心=${centerM.describe()} 半径=%.3fm".format(radiusM)

    companion object {

        /** 微波背景壳的固定 id：它不在星表里，由状态机自己造出来。 */
        const val MICROWAVE_BACKGROUND_ID: String = "immersive:cmb"

        /**
         * 可观测宇宙的固定 id。
         *
         * 2026-12-04 需求星图第 3 条：微波背景球展开之后进入的**不是**一堆光点，
         * 而是"可观测宇宙"这一层（紫色絮状雾 + 星光光点）。它是一次真实的结构展开，
         * 所以必须有自己的 id（航线 / 搜索回查都靠它），不能只把父层的 id 借过来。
         */
        const val OBSERVABLE_UNIVERSE_ID: String = "immersive:universe"

        /**
         * 由微波背景球展开出来的"可观测宇宙"容器。
         *
         * 半径沿用父层的选中半径（边界 − 1 cm）：展开动画从这个半径长大到立方体半边长，
         * 中间不出现"突然换了一个尺寸"的跳变。
         *
         * @param params 当前几何参数
         * @param parent 微波背景壳（展开它的那一个）
         */
        fun observableUniverse(
            params: ImmersiveChartParams,
            parent: ImmersiveStructure,
        ): ImmersiveStructure = ImmersiveStructure(
            id = OBSERVABLE_UNIVERSE_ID,
            tier = ImmersiveTier.OBSERVABLE_UNIVERSE,
            name = ImmersiveTier.OBSERVABLE_UNIVERSE.displayName,
            centerM = parent.centerM,
            radiusM = params.markedStructureRadiusM,
            spectrumKelvin = null,
            expandable = true,
            coordinatesLabel = "—",
            parentId = parent.id,
        )

        /**
         * 初始的微波背景球壳。
         *
         * 半径取 [ImmersiveChartParams.markedStructureRadiusM]（默认 20 cm），
         * 与"被选中结构半径 = 边界半径 − 1 cm"同源；中心在立方体中心。
         *
         * @param params 当前几何参数
         * @param spectrumKelvin 微波背景没有可见光光谱，默认 `null`（雾走紫色基色）
         */
        fun microwaveBackground(
            params: ImmersiveChartParams,
            spectrumKelvin: Float? = null,
        ): ImmersiveStructure = ImmersiveStructure(
            id = MICROWAVE_BACKGROUND_ID,
            tier = ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND,
            name = ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND.displayName,
            centerM = Vec3.ZERO,
            radiusM = params.markedStructureRadiusM,
            spectrumKelvin = spectrumKelvin,
            // 微波背景壳本身可以展开（展开后就是可观测宇宙）；它的"详细数据"
            // 是宇宙网本身，不依赖虚拟天体开关。
            expandable = true,
            coordinatesLabel = "—",
        )
    }
}
