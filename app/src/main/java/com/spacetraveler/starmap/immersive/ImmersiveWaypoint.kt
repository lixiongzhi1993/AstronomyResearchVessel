package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3

/**
 * 沉浸星图的**航点草稿 / 航点 / 飞船贴天体**（需求第 6、9、10 条）。
 *
 * ## 放置规则（需求第 6、10 条）
 *
 * | 选中结构的层级 | 航点能放哪 | 为什么 |
 * | --- | --- | --- |
 * | 恒星团 / 星系 / 行星系（高于行星系） | **只能贴在结构表面上**（球面投影） | 需求第 10 条："高于行星系层级的天文结构设置航点只能设置在此天文结构模型上" |
 * | 行星系 / 天体 | 立方体内自由拖动；靠近天体表面 [ATTACH_DISTANCE_M] 内自动吸附到球面 | 需求第 6 条："也可以放在当前选中的天体表面(靠近天体表面自动附着)" |
 * | 微波背景辐射 | **不能创建航点** | 需求第 10 条明确排除 |
 *
 * ## 两个状态
 *
 * 1. **草稿**（黄色小球）：可以拖动；按钮显示"确定航点"；
 * 2. **已确认**（绿色光球）：不允许再拖，按钮回到"创建航点"。
 *
 * 草稿与已确认是同一份几何数据，只是确认后不再接受拖动；这样"重新创建"不需要另存一套坐标。
 */

/** 航点附着在哪里。 */
enum class ImmersiveWaypointAttachment {

    /** 自由悬浮在立方体里（只有行星系 / 天体层允许）。 */
    FREE,

    /** 贴在某个天文结构的球面上（高于行星系层级的唯一合法位置）。 */
    STRUCTURE_SURFACE,

    /** 贴在某颗天体的球面上（靠近表面自动吸附）。 */
    BODY_SURFACE,
}

/**
 * 一个已经确认的航点。
 *
 * @param id 航点 id（航线站点的 id）
 * @param tier 航点所在层级
 * @param name 玩家可见名
 * @param coordinatesLabel 具体坐标
 * @param positionM 航点位置（立方体本地坐标，米）
 * @param attachment 附着方式
 * @param hostId 宿主结构 / 天体的 id；[ImmersiveWaypointAttachment.FREE] 时为 `null`
 */
data class ImmersiveWaypoint(
    val id: String,
    val tier: ImmersiveTier,
    val name: String,
    val coordinatesLabel: String,
    val positionM: Vec3,
    val attachment: ImmersiveWaypointAttachment,
    val hostId: String? = null,
) {

    /** 转成航线站点（`ImmersiveRoute` 的输入）。 */
    fun toRouteStop(): ImmersiveRouteStop = ImmersiveRouteStop(
        id = id,
        tier = tier,
        name = name,
        coordinatesLabel = coordinatesLabel,
        positionM = positionM,
    )
}

/**
 * 未确认的航点草稿（黄色小球）。
 *
 * @param tier 航点所在层级
 * @param positionM 当前位置（立方体本地坐标，米）
 * @param attachment 当前附着方式
 * @param hostId 宿主结构 / 天体 id
 */
data class ImmersiveWaypointDraft(
    val tier: ImmersiveTier,
    val positionM: Vec3,
    val attachment: ImmersiveWaypointAttachment,
    val hostId: String? = null,
) {

    /** 确认成正式航点（变绿）。 */
    fun confirm(
        id: String,
        name: String,
        coordinatesLabel: String,
    ): ImmersiveWaypoint = ImmersiveWaypoint(
        id = id,
        tier = tier,
        name = name,
        coordinatesLabel = coordinatesLabel,
        positionM = positionM,
        attachment = attachment,
        hostId = hostId,
    )
}

/**
 * 航点放置器（纯函数）。
 *
 * 所有长度单位米，坐标是立方体本地坐标。
 */
object ImmersiveWaypointPlacement {

    /**
     * 靠近天体表面多少米以内自动吸附（米）。
     *
     * 3 cm：在 0.2 m 半径的天体模型上，手指 / 射线指到"快贴上"时吸附，
     * 又不会在离表面还有一大截时就把点吸走。
     */
    const val ATTACH_DISTANCE_M: Double = 0.03

    /**
     * 能不能在这个层级创建航点。
     *
     * 微波背景辐射是唯一不能创建航点的层级（需求第 10 条）。
     *
     * @param tier 选中结构层级
     */
    fun canCreate(tier: ImmersiveTier): Boolean =
        tier != ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND

    /**
     * 开始一个航点草稿。
     *
     * 起始位置：
     * - 高于行星系 ⇒ 结构表面、朝向 +Z（经度 0）的点；
     * - 行星系 / 天体 ⇒ 结构中心（后续拖动决定自由位置或贴表面）。
     *
     * @param structure 当前选中的结构
     * @param params 几何参数
     */
    fun begin(structure: ImmersiveStructure, params: ImmersiveChartParams): ImmersiveWaypointDraft? {
        if (!canCreate(structure.tier)) return null
        return if (requiresStructureSurface(structure.tier)) {
            ImmersiveWaypointDraft(
                tier = structure.tier,
                positionM = ImmersiveGeometry.surfacePoint(
                    centerM = structure.centerM,
                    radiusM = structure.radiusM,
                    latitudeRad = 0.0,
                    longitudeRad = 0.0,
                ),
                attachment = ImmersiveWaypointAttachment.STRUCTURE_SURFACE,
                hostId = structure.id,
            )
        } else {
            ImmersiveWaypointDraft(
                tier = structure.tier,
                positionM = structure.centerM,
                attachment = ImmersiveWaypointAttachment.FREE,
                hostId = structure.id,
            )
        }
    }

    /**
     * 拖动草稿到新位置，并按层级 / 天体表面决定吸附。
     *
     * @param draft 当前草稿
     * @param targetM 射线落点（立方体本地坐标，米）
     * @param params 几何参数
     * @param hostStructure 草稿所属的选中结构（提供球心 / 半径）
     * @param body 当前行星系里、离落点最近的天体；`null` = 本层没有可吸附天体
     * @return 新草稿
     */
    fun dragTo(
        draft: ImmersiveWaypointDraft,
        targetM: Vec3,
        params: ImmersiveChartParams,
        hostStructure: ImmersiveStructure,
        body: ImmersiveStructure? = null,
        panM: Vec3 = Vec3.ZERO,
    ): ImmersiveWaypointDraft {
        if (requiresStructureSurface(draft.tier)) {
            val onSurface = ImmersiveGeometry.projectOntoSphere(
                pointM = targetM,
                centerM = hostStructure.centerM,
                radiusM = hostStructure.radiusM,
            )
            return draft.copy(
                positionM = onSurface,
                attachment = ImmersiveWaypointAttachment.STRUCTURE_SURFACE,
                hostId = hostStructure.id,
            )
        }
        if (body != null) {
            val distance = ImmersiveGeometry.distanceToSphereSurface(
                pointM = targetM,
                centerM = body.centerM,
                radiusM = body.radiusM,
            )
            if (distance <= ATTACH_DISTANCE_M) {
                return draft.copy(
                    positionM = ImmersiveGeometry.projectOntoSphere(
                        pointM = targetM,
                        centerM = body.centerM,
                        radiusM = body.radiusM,
                    ),
                    attachment = ImmersiveWaypointAttachment.BODY_SURFACE,
                    hostId = body.id,
                )
            }
        }
        return draft.copy(
            positionM = ImmersiveGeometry.clipPointToCube(targetM + panM, params.cubeEdgeM) - panM,
            attachment = ImmersiveWaypointAttachment.FREE,
            hostId = null,
        )
    }

    /**
     * 高于行星系层级的结构是否只能贴表面。
     *
     * 判据用层级深度：微波背景（0）与天体（5）都不会走到这里（前者不能建航点，
     * 后者是终点）；可建航点的非表层是深度 1–3。
     *
     * @param tier 层级
     */
    fun requiresStructureSurface(tier: ImmersiveTier): Boolean =
        tier.depth < ImmersiveTier.PLANETARY_SYSTEM.depth
}

/**
 * 飞船标志贴在**天体表面**的换算（需求第 6 条）。
 *
 * 选中天体后，天体从小球放大到"边界 − 1 cm"，飞船标志从球心（与小天体模型重合）
 * 逐渐移到球面的对应经纬度；取消选中时缩回球心。
 */
object ImmersiveShipOnBody {

    /**
     * 飞船标志这一帧的位置。
     *
     * @param body 天体（球心 / 半径；选中后半径 = 边界 − 1 cm）
     * @param latitudeRad 飞船在该天体上的纬度（弧度）
     * @param longitudeRad 飞船在该天体上的经度（弧度）
     * @param attachFraction 贴附进度（0 = 球心，1 = 球面）；未选中传 0
     */
    fun markerPosition(
        body: ImmersiveStructure,
        latitudeRad: Double,
        longitudeRad: Double,
        attachFraction: Double,
    ): Vec3 {
        val surface = ImmersiveGeometry.surfacePoint(
            centerM = body.centerM,
            radiusM = body.radiusM,
            latitudeRad = latitudeRad,
            longitudeRad = longitudeRad,
        )
        val t = attachFraction.coerceIn(0.0, 1.0).toFloat()
        return body.centerM + (surface - body.centerM) * t
    }

    /**
     * 由飞船位置反算在天体上的经纬度；位置与球心重合时返回 `null`。
     *
     * @param body 天体
     * @param shipPositionM 飞船在立方体本地坐标里的位置
     */
    fun latitudeLongitudeOf(
        body: ImmersiveStructure,
        shipPositionM: Vec3,
    ): ImmersiveSphereCoordinate? =
        ImmersiveGeometry.latitudeLongitudeOf(shipPositionM, body.centerM)

    /**
     * 飞船是否"在这颗天体上"的粗略判据：离表面不超过 [ON_SURFACE_TOLERANCE_M]。
     *
     * 精确的降落判定在 `landing` / `surface` 域；星图只决定"要不要把标志贴到球面"。
     *
     * @param body 天体
     * @param shipPositionM 飞船位置
     */
    fun isShipOnBody(body: ImmersiveStructure, shipPositionM: Vec3): Boolean =
        ImmersiveGeometry.distanceToSphereSurface(
            pointM = shipPositionM,
            centerM = body.centerM,
            radiusM = body.radiusM,
        ) <= ON_SURFACE_TOLERANCE_M

    /** "在天体上"的容差（米）：1 cm，比航点吸附更严格。 */
    const val ON_SURFACE_TOLERANCE_M: Double = 0.01
}
