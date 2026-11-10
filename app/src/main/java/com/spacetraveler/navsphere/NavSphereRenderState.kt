package com.spacetraveler.navsphere

import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 一帧导航球要画成什么样（**只含渲染需要的东西**，不含"谁写它"）。
 *
 * 组合根每帧把飞行状态、设置、干扰圈算成这个对象，两个渲染端照着写 ECS：
 *
 * | 渲染端 | 在哪 | 谁看得见 |
 * | --- | --- | --- |
 * | 房间侧 | Stage 场景（`adapter/NavSphereRig`） | 半径落在房间里的那部分，直接看见 |
 * | 窗外侧 | 每扇舷窗的 Portal 世界（`adapter/NavSpherePortalLayer`） | 半径超出房间的那部分，只能透过舷窗看见 |
 *
 * 放在领域层（不在 `adapter/`）是因为**两端共用同一份数据**：一旦各存一份，
 * 房间里的准星与窗外的准星就会对不上（姿态/半径/圈的轴各写一套是最典型的漂移来源）。
 *
 * ## 一场两旋（ADR-0015 §4.3）
 *
 * 球面上的东西分两类，**不要用同一个旋转**：
 *
 * | 元素 | 绑定谁 | 用哪个 |
 * | --- | --- | --- |
 * | 准星、锚点模型（飞船自身位姿） | 飞船 / 锚点模型 | [modelAttitude]（`Δ`） |
 * | 逃逸圈（宇宙方位） | 宇宙方位 | [skyRotation]（`R`） |
 *
 * 圈用 `Δ` 会跟着船转（"往哪逃"就不成立了）；准星用 `R` 会让模型在房间里乱拧。
 * 旧的单一 `attitude` 让两者只能选一个，于是圈漏乘了天球旋转（BUG-0034）。
 *
 * @property centerM 球心（米，Stage）：= 飞船锚点模型的位置
 * @property modelAttitude 模型姿态 `Δ`（船体 → 房间）：准星与锚点模型用
 * @property skyRotation 天球旋转 `R`（天球 → 房间）：逃逸圈用（圈轴在天球坐标里）
 * @property radiusM 球半径（米），会被 [NavSphereSpec.clampRadius] 钳制
 * @property anchorVisible 是否显示锚点模型（设置项；隐藏时也不能抓）
 * @property linesVisible 是否画球面线条（准星 / 逃逸圈）；`hud hide` 或整层隐藏时 `false`
 * @property escapeAxisUniverseDirection 逃逸圈轴（**天球坐标**）；`null` = 不在干扰范围，不画圈
 * @property escapeHalfAngleDegrees 逃逸圈半角（度）
 * @property escapeAligned 船头是否已经落进圈内（决定圈的颜色）
 * @property targetMarkers 本帧要画光点的目标（天球方向 + 距离）；空 = 不画光点
 * @property targetBadges 本帧要画的指向箭头（已按权重分档、已剔除可见区内的目标）
 * @property targetVisibleHalfAngleDegrees 目标可见范围（半角，度）；只用于预览圆与状态行
 * @property targetVisiblePreviewActive 是否正在拖"目标可见范围"滑块（拖时画出预览圆）
 */
data class NavSphereRenderState(
    val centerM: Vec3,
    val modelAttitude: FlightQuat,
    val skyRotation: FlightQuat,
    val radiusM: Float,
    val anchorVisible: Boolean,
    val linesVisible: Boolean,
    val escapeAxisUniverseDirection: Vec3?,
    val escapeHalfAngleDegrees: Float,
    val escapeAligned: Boolean,
    val targetMarkers: List<NavTargetMarker> = emptyList(),
    val targetBadges: List<NavTargetBadge> = emptyList(),
    val targetVisibleHalfAngleDegrees: Float = NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_DEFAULT_DEGREES,
    val targetVisiblePreviewActive: Boolean = false,
)

/**
 * 导航球各层这一帧各自画不画（纯数据，可在 JVM 里断言）。
 *
 * @property reticle 准星：跟 [NavSphereRenderState.linesVisible]
 * @property anchorModel 锚点模型：**只看 [NavSphereRenderState.anchorVisible]**
 * @property escapeRing 逃逸圈：线条可见 **且** 有圈轴才画
 * @property targetArrows 目标指向箭头：线条可见 **且** 至少有一支箭头
 * @property targetDots 目标光点：线条可见 **且** 至少有一个目标
 * @property targetVisiblePreview 可见范围预览圆：线条可见 **且** 正在拖滑块
 */
data class NavSphereLayerVisibility(
    val reticle: Boolean,
    val anchorModel: Boolean,
    val escapeRing: Boolean,
    val targetArrows: Boolean = false,
    val targetDots: Boolean = false,
    val targetVisiblePreview: Boolean = false,
)

/**
 * 由渲染态算出三层可见性。**两端渲染器都走这里**，不要各自再写一份 `&&`。
 *
 * ## 为什么必须抽成纯函数（BUG-0025）
 *
 * 锚点模型是**房间里的实体**（位姿刚性绑定飞船本体，但它不是本体本身），不是叠加层：`hud hide` 的用途是"拍一张干净的
 * 场景图"，把它和球面线条一起收掉，正好拍不成。这条区别曾经写在注释里、也写在
 * `design/nav-sphere.md` §10 的降级表里，但门控代码仍然写着
 * `linesVisible && anchorVisible` —— 注释对、代码错，且埋在两处 SDK 调用里没法测。
 * 现在把门控收到一个纯函数：
 * `linesVisible = false, anchorVisible = true` ⇒ `anchorModel = true`。
 *
 * @param state 本帧渲染态；`null`（整层不画）时各层全 `false`
 */
fun navSphereLayerVisibility(state: NavSphereRenderState?): NavSphereLayerVisibility {
    if (state == null) {
        return NavSphereLayerVisibility(
            reticle = false,
            anchorModel = false,
            escapeRing = false,
            targetArrows = false,
            targetDots = false,
            targetVisiblePreview = false,
        )
    }
    return NavSphereLayerVisibility(
        reticle = state.linesVisible,
        // 与 linesVisible 解耦：隐藏球面线条不该把锚点模型（飞船位姿的替身）一起藏掉
        anchorModel = state.anchorVisible,
        escapeRing = state.linesVisible && state.escapeAxisUniverseDirection != null,
        targetArrows = state.linesVisible && state.targetBadges.isNotEmpty(),
        targetDots = state.linesVisible && state.targetMarkers.isNotEmpty(),
        targetVisiblePreview = state.linesVisible && state.targetVisiblePreviewActive,
    )
}
