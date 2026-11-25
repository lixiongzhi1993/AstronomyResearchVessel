package com.spacetraveler.egress

import com.spacetraveler.landing.ShipLandingGear

/**
 * 一个出舱口在**飞船局部坐标**里的锚点（米）。
 *
 * @param slot 槽位：0 左 / 1 中 / 2 右；联机时按玩家序号分配，单机恒用 [HatchAnchors.DEFAULT_SLOT]
 * @param label 中文名，只用于日志与调试回执
 * @param xM 局部 X（米，+X 为右翼方向）
 * @param yM 局部 Y（米，机背甲板表面；光柱从这里向外打）
 * @param zM 局部 Z（米，机头在 −Z；三个口都在后半部 z ≈ +5 m）
 */
data class HatchAnchor(
    val slot: Int,
    val label: String,
    val xM: Double,
    val yM: Double,
    val zM: Double,
) {
    /**
     * 按**整机显示缩放**放大后的锚点（仍以飞船原点为基准，单位米）。
     *
     * 为什么需要：本数据类装的是模型局部米（`scale = 1` 的实测值），而地表世界里
     * 整机按 `ShipLandingGear.DISPLAY_SCALE` 放大摆放，出舱口的真实位置因此变成
     * `局部 × scale`。凡是"锚点 → 世界位置"的换算（飞船原点反解、光柱、光环）
     * 都必须走这个函数，不要在两处各乘一次。
     *
     * @param factor 显示缩放（无单位；1.0 = 模型原始米制）
     * @return 放大后的锚点（`slot` / `label` 不变）
     */
    fun scaledBy(factor: Double): HatchAnchor =
        copy(xM = xM * factor, yM = yM * factor, zM = zM * factor)
}

/**
 * 三个出舱口 + 单机默认口。
 *
 * ## 数值状态：**临时几何锚点，待视觉校准**
 *
 * 负责人 2026-11-24 附图里的三个蓝色圆是画在贴图上的装饰，几何里没有独立物体；
 * 本机没有可用的图像目视通道，贴图颜色阈值探测也不可行（饱和度 > 0.5 时 0 像素，
 * 见 `docs/resources/starship_v1_rigged/tools/measure_hatch_anchors.py` 文件头）。
 *
 * 所以这里取**几何规则**：`x = −2.4 / 0 / +2.4 m`、`z = +5.0 m`，
 * `y` 取该 XZ 半径 0.7 m 内顶点的最高值（机背三个凸台的顶面）：
 *
 * | 槽位 | x（米） | y（米） | z（米） |
 * | --- | --- | --- | --- |
 * | 左 0 | −2.400 | 4.438 | +5.000 |
 * | 中 1 | 0.000 | 4.463 | +5.000 |
 * | 右 2 | +2.400 | 4.301 | +5.000 |
 *
 * **校准判据**：在模拟器截图里看接引光柱是否落在蓝圈中心；不落在中心就改
 * `measure_hatch_anchors.py` 的候选 XZ，重跑并把 JSON 抄回本文件。
 * 在完成校准前，单机行为（用中间口）不受影响 —— 光柱竖直、落点是中间口的 XZ 投影。
 *
 * ## 为什么接地点不在这里
 *
 * 三个**接地点**在 [ShipLandingGear]（`landing` 包）：`LandingFootprint` 已经存在、
 * 且降落判定必须复用同一份数值。若把它们搬进 `egress`，`landing` 就要反向依赖 `egress`，
 * 违反 `modular-decoupling.mdc` 的依赖方向。出舱侧通过 [ShipLandingGear] 读，不复制。
 */
object HatchAnchors {

    /** 单机固定使用中间出舱口（负责人 2026-11-24）。 */
    const val DEFAULT_SLOT: Int = 1

    /** 联机预留的槽位数（3 人各一个）；单机只点亮中间。 */
    const val SLOT_COUNT: Int = 3

    /**
     * 锚点是否已经过视觉校准。
     *
     * 现在恒为 `false`：接引光柱与蓝圈的屏幕对齐还没做（`P4-D6d` 的验收项）。
     * 适配层可据此在调试回执里打一行"锚点未校准"，避免把临时值当成已定值。
     */
    const val VISUALLY_CALIBRATED: Boolean = false

    /** 左出舱口（局部 −X）。 */
    val left: HatchAnchor = HatchAnchor(slot = 0, label = "左", xM = -2.400, yM = 4.4378, zM = 5.000)

    /** 中间出舱口：单机默认。 */
    val middle: HatchAnchor = HatchAnchor(slot = 1, label = "中", xM = 0.000, yM = 4.4634, zM = 5.000)

    /** 右出舱口（局部 +X）。 */
    val right: HatchAnchor = HatchAnchor(slot = 2, label = "右", xM = 2.400, yM = 4.3015, zM = 5.000)

    /** 三个锚点，下标即槽位。 */
    val all: List<HatchAnchor> = listOf(left, middle, right)

    /**
     * 按玩家槽位取锚点；越界一律回退到中间口。
     *
     * 回退而不是抛异常：联机槽位来自网络 / 配置，越界时"单机用中间口"仍是一个可用状态，
     * 崩溃没有收益；调用方应从日志看到回退（适配层打 `槽位=` 与 `回退=`）。
     *
     * @param playerSlot 玩家槽位（0 / 1 / 2）
     */
    fun forSlot(playerSlot: Int): HatchAnchor = all.getOrNull(playerSlot) ?: middle
}
