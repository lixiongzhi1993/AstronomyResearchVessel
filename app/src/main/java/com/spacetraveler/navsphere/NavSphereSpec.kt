package com.spacetraveler.navsphere

import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * 导航球面（第三层虚拟空间数据）的尺寸参数与**角径 → 物理尺寸**换算。
 *
 * ## 这一层是什么
 *
 * 以**飞船锚点模型**为球心的一个"全透明"球面。球本身不画（没有面），
 * 只画落在球面上的**有角宽的线**：船头准星、逃逸圈虚线。
 *
 * ## 球面不绑房间（负责人 2026-11-04 明确）
 *
 * 房间被理解成飞船内部的「异空间舱室」：房间尺寸与飞船尺寸无关，
 * 所以球半径可以大于房间。球心 / 朝向由**锚点模型位姿**决定，
 * 而锚点模型位姿代表**房间外那艘飞船**的位姿 —— 房间不是坐标基准。
 *
 * ## 为什么角宽是唯一稳定的量
 *
 * 球半径可在平板上调（[MIN_RADIUS_M]..[MAX_RADIUS_M]）。若线宽按"米"定死，
 * 半径一变，玩家眼里的线就跟着变粗变细（半径翻倍 → 线宽看起来减半）。
 * 所以本层的所有几何参数都用**角度（度）**描述，落地时再按
 * 单位球面换算（见 [unitSphereWidth]）：网格顶点建在**单位球**上，
 * 实体整体按半径缩放，角宽就自动守恒了。
 *
 * 这条换算也是后续**球面文本**的唯一入口（[metersAt]）：字高给定的永远是"看多大的字"，
 * 不是"几厘米的字"。
 */
object NavSphereSpec {

    /**
     * 默认球半径（米）。
     *
     * 5 m 是负责人 2026-11-04 定的：默认球要**大于普通房间**，所以它的大部分球面在墙外，
     * 只能透过舷窗看到（见本文件"球面不绑房间"）。正式版会在启动初始化阶段按房间数据
     * 自动给一个默认值，这里只是那之前的固定值。
     */
    const val DEFAULT_RADIUS_M = 5.0f

    /**
     * 允许的最小半径（米）。
     *
     * 再小的话 60° 圈的整圈周长只有 2π·0.5·sin30° ≈ 1.57 m，短划会挤成一团，
     * 而 0.15° 的准星线宽只剩 1.3 mm —— 低于屏幕上的一像素，看不出是条线。
     */
    const val MIN_RADIUS_M = 0.5f

    /**
     * 允许的最大半径（米）。
     *
     * 6 m 时 0.15° 的线宽是 1.6 cm、准星单臂 21 cm：再大就超出"一次转头能看全"的范围，
     * 而且会穿出普通房间的墙（概念上允许，但玩家会失去"这是舱内标定物"的空间感）。
     */
    const val MAX_RADIUS_M = 6.0f

    /** 平板调节半径时的步长（米）。0.1 m 一档，0.5–6 m 共 55 档，够密也够快。 */
    const val RADIUS_STEP_M = 0.1f

    /**
     * 准星**中空半径**（度，从球心看向船头方向的夹角）。
     *
     * 1.2° 在默认 5 m 球上是 10.5 cm 的洞：留出足够空隙把前方光点（恒星 / 行星 / 信标）
     * 套进洞里，同时又不至于大得像一个框。
     */
    const val RETICLE_GAP_DEGREES = 1.2f

    /**
     * 准星**单臂长度**（度，从 [RETICLE_GAP_DEGREES] 的外沿算起）。
     *
     * 2.0° → 准星总张角 2×(1.2+2.0) = 6.4°。四条臂加起来不到视野的 1/10，
     * 不会挡住球面后方的其他标注。
     *
     * 2026-11-04 从 3.0° 收到 2.0°（负责人要求"长度改为 2/3"）：5 m 球上原长度是 26 cm，
     * 在房间尺度下像一块牌子；6.4° 的总张角才回到"细准星"的观感。
     */
    const val RETICLE_ARM_DEGREES = 2.0f

    /**
     * 准星线宽（度）。
     *
     * 0.15° 与 HUD 门框竖线的视觉重量相当（见 [com.spacetraveler.hud.HudDeckSpec] 的竖线宽）。
     * 在 5 m 球上是 1.3 cm 宽的条带：够亮、但不至于糊掉中空的那个洞。
     *
     * 2026-11-04 从 0.30° 收到 0.15°（负责人要求"粗细改为 1/2"）：默认半径同时从
     * 2 m 提到 5 m，不跟着收细会变成一条 2.6 cm 的色带、把中空的洞填掉一半。
     */
    const val RETICLE_LINE_DEGREES = 0.15f

    /**
     * 逃逸圈虚线线宽（度）。
     *
     * 0.25° 比准星略细：圈是"边界"，准星是"当前朝向"，主次要分得开。
     */
    const val RING_LINE_DEGREES = 0.25f

    /**
     * 逃逸圈整圈采样段数。
     *
     * 192 段（与天球上的虚线同一画法，但那里是 128 段）—— 球面上每段张角
     * 360/192 ≈ 1.9°，30° 圈在默认 5 m 球上的段长约 8.2 cm，读起来是细虚线而不是"一串块"。
     */
    const val RING_SEGMENTS = 192

    /**
     * 抓握判定容差（度）。
     *
     * 锚点模型长 20 cm，站在 1.2 m 外看张角约 9.5°；取 6° 的半角容差，
     * 让"指向机身"命中、但"指向机身外 20 cm 的空气"不命中。
     * 与 HUD 中央球（`HudDeckSpec.HUB_HIT_TOLERANCE_DEGREES`）同一种判法。
     */
    const val ANCHOR_HIT_TOLERANCE_DEGREES = 6.0f

    // ---- 目标指示：指向环 / 指向箭头 / 目标光点 / 可见范围预览圆（2026-11-06）----

    /**
     * 指向环的**内半径**（度，从球心看向船头的夹角）。
     *
     * = 准星外沿（[RETICLE_GAP_DEGREES] + [RETICLE_ARM_DEGREES] = 3.2°）。
     * 环带必须从准星之外起算：压在准星臂上会把"船头在哪"这条首要读数盖掉。
     */
    const val TARGET_ARROW_BAND_INNER_DEGREES = RETICLE_GAP_DEGREES + RETICLE_ARM_DEGREES

    /**
     * 指向环的**带厚**（度）。= 需求里的 `C`。
     *
     * 2.0° 在默认 5 m 球上是 17.5 cm 的径向空间：够放一支 1.0° 长的箭头，
     * 并且留出 0.2° 内缩 / 0.8° 外余量，箭头不会贴着准星或环带外沿。
     */
    const val TARGET_ARROW_BAND_WIDTH_DEGREES = 2.0f

    /**
     * 指向环的**外半径**（度）。
     *
     * = 内半径 + 带厚 = 5.2°。它同时是**目标可见范围的硬下限**
     * （[TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES]）：可见区比环带外沿还小的话，
     * 同一个目标会同时"有箭头"又"在可见区内"，语义自相矛盾。
     */
    const val TARGET_ARROW_BAND_OUTER_DEGREES =
        TARGET_ARROW_BAND_INNER_DEGREES + TARGET_ARROW_BAND_WIDTH_DEGREES

    /** 箭头尾端离准星外沿的内缩量（度）：留一点空隙，读起来才是"环带上的箭头"而不是准星的一部分。 */
    const val TARGET_ARROW_TAIL_INSET_DEGREES = 0.2f

    /** 箭头长度（度，径向）：从尾端指向**外圈**。 */
    const val TARGET_ARROW_LENGTH_DEGREES = 1.0f

    /**
     * 箭头的**半宽**（度，球面弧长而不是方位角）。
     *
     * 0.28° → 全宽 0.56°。需求要求"做窄一些，环带里能容纳更多清晰箭头"：
     * 默认 5 m 球上全宽约 4.9 cm，在 2.0° 的环带里读起来是一条细箭，
     * 同带宽可以塞下十几支互不重叠的箭头。
     */
    const val TARGET_ARROW_HALF_WIDTH_DEGREES = 0.28f

    /**
     * 第 6 档箭头的尺寸系数。
     *
     * 0.6 = 需求里的"3/5"。前 5 档箭头**尺寸相同、只有亮度不同**；
     * 第 6 档额外缩到 3/5，让"不重要的一堆目标"在视觉上退到背景。
     */
    const val TARGET_MINOR_ARROW_SIZE_SCALE = 0.6f

    /**
     * 目标可见范围（半角，度）的**默认值**。
     *
     * 15°（全角 30°）：负责人 2026-11-06 定的口径 —— 需求里的 `B` 默认 30 是**全角**。
     * 含义：目标离船头小于这个角就直接画光点、不再画指向箭头（玩家一眼能看见）。
     */
    const val TARGET_VISIBLE_HALF_ANGLE_DEFAULT_DEGREES = 15f

    /**
     * 目标可见范围的**下限**（度）= 指向环带外沿。
     *
     * 再小就会让"箭头"和"可见区"重叠（见 [TARGET_ARROW_BAND_OUTER_DEGREES]）。
     */
    const val TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES = TARGET_ARROW_BAND_OUTER_DEGREES

    /**
     * 目标可见范围的**上限**（度，半角）。
     *
     * 60° = 全角 120°，与跃迁的"确认锥"（前方 120° 空域）同一个口径：
     * 再大就等于"半个球都算直接可见"，箭头几乎再也不出现。
     */
    const val TARGET_VISIBLE_HALF_ANGLE_MAX_DEGREES = 60f

    /**
     * 目标可见范围的滑块步长（度）。
     *
     * 0.5°：面板约 12 Hz、指针落点误差 1–2°，1° 太粗（拖一下跳 2°）读不出变化，
     * 0.25° 又细到在这块面板上对不准。5.2–60° 共 110 档。
     */
    const val TARGET_VISIBLE_HALF_ANGLE_STEP_DEGREES = 0.5f

    /**
     * 目标光点的**外半径**（度）。
     *
     * = 准星中空半径 [RETICLE_GAP_DEGREES]。需求要求"光点大小正好贴合十字准星的中心空缺"，
     * 所以外径 = 2 × 1.2° = 2.4°，光点边缘正好落在准星四条臂的根部。
     */
    const val TARGET_DOT_OUTER_RADIUS_DEGREES = RETICLE_GAP_DEGREES

    /**
     * 目标光点外圈那根**细线光圈**的宽度（度）。
     *
     * 0.12°：与轨道弧同档（2K 舷窗上约 2.4 px）。需求要求"清晰可见的细线"，
     * 再细就到了抗锯齿的下限，再粗就变成"甜甜圈"而不是光圈。
     */
    const val TARGET_DOT_RING_WIDTH_DEGREES = 0.12f

    /**
     * 目标光点**内盘**的半径（度）。
     *
     * 1.02° = 外半径 − 光圈宽度 − 0.06° 缝隙。留缝隙是为了让光圈在暗内盘上
     * 仍然读得出是"一圈线"，而不是与内盘糊成一块。
     */
    const val TARGET_DOT_INNER_RADIUS_DEGREES = 1.02f

    /** 目标光点的圆周采样段数（光圈与内盘共用）。20 段在 2.4° 的直径上已看不出多边形。 */
    const val TARGET_DOT_SEGMENTS = 20

    /**
     * 可见范围预览圆的线宽（度）。
     *
     * 0.20°：比逃逸圈（0.25°）略细、比准星（0.15°）略粗 —— 它是"临时量具"，
     * 既要看得清，也不能读成一条常驻的读数线。
     */
    const val TARGET_PREVIEW_LINE_DEGREES = 0.20f

    /**
     * 可见范围预览圆的采样段数。
     *
     * 32 段而不是逃逸圈的 192：拖滑块时可见范围每动一档（0.5°）就要重建一次网格，
     * 32 段的顶点量只有逃逸圈的 1/6（KB：`replaceWithMeshModel` 约 2.7 ms/次）。
     */
    const val TARGET_PREVIEW_SEGMENTS = 32

    /**
     * 指向箭头的**总条数上限**。
     *
     * 24：每支箭头 3 个顶点，24 支只有 72 个顶点，成本可忽略；
     * 但球面上同时出现十几支以上箭头就糊成一片，"哪支更重要"反而读不出来。
     * 超出按权重截断（第 6 档先被丢）。
     */
    const val TARGET_ARROW_LIMIT = 24

    /**
     * 参与"1–5 档"排名的目标数上限。
     *
     * 5 = 需求里的"前 5 档分别指向权重最高的 5 个目标"。并列权重按 id 定序取满为止
     * （随机取会让同一批目标每帧换档、箭头闪）。
     */
    const val TARGET_TOP_LEVEL_COUNT = 5

    /**
     * 判"目标在正后方"的角距阈值（度）。
     *
     * ≥178° 时该目标的方位角在数值上失去意义（绕船头轴旋转对朝向同一个点的角度几乎无影响），
     * 此时箭头固定指向**正上方**（方位 0°）—— 负责人 2026-11-06 明确的要求。
     */
    const val TARGET_DEGENERATE_OFF_ANGLE_DEGREES = 178f

    /** 半径钳制到 [MIN_RADIUS_M]..[MAX_RADIUS_M]；`NaN` 退回默认值。 */
    fun clampRadius(radiusM: Float): Float =
        if (!radiusM.isFinite()) DEFAULT_RADIUS_M else radiusM.coerceIn(MIN_RADIUS_M, MAX_RADIUS_M)

    /**
     * 目标可见范围（半角）钳制到 [TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES]..[TARGET_VISIBLE_HALF_ANGLE_MAX_DEGREES]。
     *
     * `NaN` 退回默认值而不是最小值：非法输入应当回到"能用的默认"，不该悄悄变成"箭头几乎常驻"。
     *
     * @param degrees 玩家给的半角（度）
     */
    fun clampTargetVisibleHalfAngle(degrees: Float): Float =
        if (!degrees.isFinite()) {
            TARGET_VISIBLE_HALF_ANGLE_DEFAULT_DEGREES
        } else {
            degrees.coerceIn(
                TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES,
                TARGET_VISIBLE_HALF_ANGLE_MAX_DEGREES,
            )
        }

    /**
     * 目标可见范围吸附到 [TARGET_VISIBLE_HALF_ANGLE_STEP_DEGREES] 的整数倍。
     *
     * 网格**从 0 起算**（`n · STEP`）而不是从下限起算：默认值 15.0° 必须正好落在网格上，
     * 否则读出来会是 15.2°（`5.2 + n·0.5` 的网格上没有 15.0），"默认 15 度"就成了假话。
     * 从 0 起算的代价是下限 5.2° 不在网格上 —— 但它是**钳制**的产物，
     * 拖到最左端时 `5.2 → 吸附 5.0 → 钳回 5.2`，端点仍然精确可达。
     *
     * @param degrees 期望半角（度，未钳制）
     * @return 钳制 + 吸附后的半角
     */
    fun snapTargetVisibleHalfAngle(degrees: Float): Float {
        if (!degrees.isFinite()) return TARGET_VISIBLE_HALF_ANGLE_DEFAULT_DEGREES
        val clamped = clampTargetVisibleHalfAngle(degrees)
        val steps = (clamped / TARGET_VISIBLE_HALF_ANGLE_STEP_DEGREES).roundToInt()
        return clampTargetVisibleHalfAngle(steps * TARGET_VISIBLE_HALF_ANGLE_STEP_DEGREES)
    }

    /**
     * **单位球面**上张出指定角宽的弦长。
     *
     * 推导：一条长度 `w`、垂直于视线、距眼睛 `d` 的线段，张角 = `2·atan(w / 2d)`。
     * 取 `d = 1`（单位球）解出 `w = 2·tan(角宽 / 2)`。
     *
     * 于是"网格建在单位球上、实体按半径 R 缩放"这条管线天然保角：
     * 缩放后 `w' = R·w`、距离 `d' = R`，`w'/d' = w` → 张角不变。
     *
     * @param angleDegrees 期望的角宽（度）；≤0 时按 [MIN_ANGLE_DEGREES] 兜底，避免退化面片
     */
    fun unitSphereWidth(angleDegrees: Float): Float {
        val clamped = angleDegrees.coerceAtLeast(MIN_ANGLE_DEGREES)
        return 2f * tan(Math.toRadians((clamped * 0.5f).toDouble())).toFloat()
    }

    /**
     * 把角径换算成给定球半径下的**物理尺寸**（米）。
     *
     * 球面文本 / 图标这类**不能**靠缩放网格实现的元素走这里：
     * 字高 = `角高 · R · tan` 同一条规律，半径变了字也要跟着变大，
     * 玩家眼里的字号才不会变（负责人 2026-11-04 的第 3 条要求）。
     *
     * @param radiusM 当前球半径（米）
     * @param angleDegrees 期望角径（度）
     */
    fun metersAt(radiusM: Float, angleDegrees: Float): Float = radiusM * unitSphereWidth(angleDegrees)

    /** 角宽的下限：0.01° 在 6 m 球上仍有 1 mm，够渲染器画出一个面片。 */
    private const val MIN_ANGLE_DEGREES = 0.01f
}
