package com.spacetraveler.navsphere

import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.PI

/**
 * 锚点模型（`assets/starship/shipfly.glb`）的**尺度与朝向**规格。
 *
 * ## 为什么需要这一层
 *
 * GLB 是外部资产，它的坐标约定与本项目的船体坐标不一致：
 *
 * | 项 | GLB 里的事实 | 项目要求 | 处理 |
 * | --- | --- | --- | --- |
 * | 长度轴 | 本地 **+X**（包围盒 `X = 1.000`） | 船头 = 本地 `−Z` | 绕 Y 轴 **+90°** |
 * | 机头 | 截面积在 **+X** 端收窄到 0.09 m | 同上 | 同一旋转 |
 * | 尺度 | 全长 **1.000 m** | 长 ≈ [TARGET_LENGTH_M] | 整体缩放 [uniformScale] |
 * | 轴心 | 包围盒中心在 `(0, +0.019, 0)` | 位置 = 飞船几何中心 | Y 上偏 1.8 mm，忽略（见下） |
 *
 * 这几条都是**资产事实**（`tools/tripo3d/validate_glb.py` 量的包围盒），不是猜的；
 * 换成别的 GLB 时必须重新量一遍并改这里，否则模型会侧着、倒着或者 1 m 大。
 *
 * ## Y 上偏为什么可以忽略
 *
 * 缩放后包围盒中心比实体原点高 `0.019 × 0.095 ≈ 1.8 mm`。它在 1 m 外对应 0.1°，
 * 小于锚点模型自身 6° 的抓握容差，也小于球面线宽，肉眼不可分辨 —— 所以不补偿，
 * 免得平白多一层"父实体偏移"。
 *
 * ## 为什么要放在领域层
 *
 * 姿态合成是纯数学。放在适配层的后果是这条换算只能靠模拟器验证，
 * 而"机头朝反"这种错误在单测里一句话就能锁住（见 `ShipAnchorModelSpecTest`）。
 */
object ShipAnchorModelSpec {

    /**
     * 资产里模型的全长（米，本地 X 轴）。
     *
     * 来自 `validate_glb.inspect("shipfly.glb").size_m[0] = 1.0`。
     * GLB 是归一化导出的：任何一份该船资产都恰好 1 m，所以这个值是资产的约定值，
     * 不是"我们想要的尺寸"。
     */
    const val MODEL_LENGTH_M = 1.0f

    /**
     * 锚点模型在舱内的目标全长（米）。
     *
     * **2026-11-06 第二次调整：19 cm → 9.5 cm（长度减半，包围盒体积变成 1/8）**。
     * 负责人反馈 19 cm 在画面里仍然太大、挤占场景；半长后：
     *
     * | 量 | 19 cm 版 | 9.5 cm 版 |
     * | --- | --- | --- |
     * | 全长 | 0.190 m | 0.095 m |
     * | 翼展 | 0.155 m | 0.077 m |
     * | 高 | 0.059 m | 0.029 m |
     * | 包围盒体积 | 1.7 L | 0.21 L（**1/8**） |
     * | 0.8 m 处张角 | ≈ 13° | ≈ 6.8° |
     *
     * 9.5 cm 仍在"一眼能读出朝向"的下限之上（准星中空角宽 1.2°、逃逸圈线宽远小于它），
     * 抓握容差 6° 与它无关（容差判的是**眼→模型连线和射线的夹角**，不是模型角径）。
     * 改这里等于改"标定物多大"这一条设计，要同时改 `design/nav-sphere.md` §6。
     */
    const val TARGET_LENGTH_M = 0.095f

    /**
     * 模型本地机头方向到项目船头方向的修正角（弧度，绕 +Y，右手定则）。
     *
     * `+90°` 把 GLB 的 `+X`（机头）转到船体 `−Z`（前）。方向若写反，模型会**倒着飞**
     * 且准星指着机尾 —— 这是单测里第一条断言锁住的东西。
     */
    const val MODEL_YAW_RADIANS = (PI / 2).toFloat()

    /**
     * 模型（经旋转修正后）到房间的完整姿态：`Δ * Ry(+90°)`。
     *
     * 右乘的含义是"先在模型自己的坐标系里把机头摆正，再由船体姿态 `Δ` 把它带到房间"。
     * 左乘会把 `Δ` 的滚转/俯仰错当成模型自身的修正，转向时机头会甩。
     *
     * @param modelAttitude 船体姿态 `Δ`（船体 → 房间；见 `NavSphereRenderState`）
     * @return 可以直接写进实体 `TransformComponent` 的姿态（局部 → 房间）
     */
    fun attitudeFor(modelAttitude: FlightQuat): FlightQuat =
        (modelAttitude * yawCorrection()).normalized()

    /**
     * 实体缩放系数：把 1 m 的资产放到 [TARGET_LENGTH_M]。
     *
     * 三个分量同值（等比缩放）：非等比会让机翼/机身比例走样，而且包围盒不再对应
     * `validate_glb` 量到的尺寸。
     */
    fun uniformScale(): Float = TARGET_LENGTH_M / MODEL_LENGTH_M

    /**
     * 断言用：模型本地机头在"摆正后"应指向的船体方向。
     *
     * 与 [attitudeFor] 一起构成不变式：`attitudeFor(q).rotate(MODEL_NOSE_LOCAL)` 必须等于
     * `q.rotate(SHIP_FORWARD_LOCAL)`。写成常量而不是散在测试里，是为了让"机头是哪根轴"
     * 只有一个出处在维护。
     */
    val MODEL_NOSE_LOCAL = Vec3(1f, 0f, 0f)

    /** 断言用：项目船体坐标的正前方。 */
    val SHIP_FORWARD_LOCAL = Vec3(0f, 0f, -1f)

    /** 绕 +Y 转 [MODEL_YAW_RADIANS] 的四元数。 */
    private fun yawCorrection(): FlightQuat = FlightQuat.fromAxisAngle(Vec3.UP, MODEL_YAW_RADIANS)
}
