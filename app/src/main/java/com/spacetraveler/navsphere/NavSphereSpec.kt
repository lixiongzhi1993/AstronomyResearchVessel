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
     * **旧十字准星**的中空半径（度，从球心看向船头方向的夹角）。
     *
     * 2026-11-19 起十字准星**不再绘制**（负责人改要 3/4 圆弧），但这个数仍然保留：
     * 它与 [RETICLE_ARM_DEGREES] 一起是 [LEGACY_CROSSHAIR_OUTER_DEGREES] 的唯一来源，
     * 而后者决定了圆弧直径与目标指向环带的内沿。改这两个数会同时移动圆弧与箭头环。
     *
     * 历史：1.2° 在默认 5 m 球上是 10.5 cm 的洞，用来把前方光点套进洞里。
     */
    const val RETICLE_GAP_DEGREES = 1.2f

    /**
     * **旧十字准星**的单臂长度（度，从 [RETICLE_GAP_DEGREES] 的外沿算起）。
     *
     * 2.0° → 旧准星总张角 2×(1.2+2.0) = 6.4°。2026-11-19 起只作为派生量的来源
     * （见 [RETICLE_GAP_DEGREES]），本身不再画成一条臂。
     *
     * 历史：2026-11-04 从 3.0° 收到 2.0°（负责人要求"长度改为 2/3"）。
     */
    const val RETICLE_ARM_DEGREES = 2.0f

    /**
     * **旧十字准星的外半径**（度）= 中空 1.2° + 单臂 2.0° = 3.2°。
     *
     * 它是两条现行量的唯一来源，改它就同时改这两处：
     * 1. [RETICLE_ARC_RADIUS_DEGREES]：新圆弧的半径 = 它的一半（需求：直径取旧准星直径的 1/2）；
     * 2. [TARGET_ARROW_BAND_INNER_DEGREES]：目标指向环带的内沿（箭头位置**不变**，
     *    免得一次准星改型把所有箭头一起挪位、又要重拍一轮对比截图）。
     */
    const val LEGACY_CROSSHAIR_OUTER_DEGREES = RETICLE_GAP_DEGREES + RETICLE_ARM_DEGREES

    /**
     * 船头准星的**圆弧半径**（度）：3/4 圆的半径。
     *
     * = [LEGACY_CROSSHAIR_OUTER_DEGREES] / 2 = 1.6°（直径 3.2° = 旧准星直径 6.4° 的 1/2，
     * 负责人 2026-11-19 第 4 条）。在默认 5 m 球上半径 14 cm：一条细弧，不再是一块牌子。
     */
    const val RETICLE_ARC_RADIUS_DEGREES = LEGACY_CROSSHAIR_OUTER_DEGREES / 2f

    /**
     * 圆弧跨过的角度（度）：270° = 3/4 整圈，剩下 90° 是缺口。
     *
     * 需求原文"3/4 圆弧"。缺口留给前方目标的连读（不闭合的圈不会把洞里的光点框死）。
     */
    const val RETICLE_ARC_DEGREES = 270f

    /**
     * 缺口**中心**的方位（度，0 = 正上方、+90 = 右手边）。
     *
     * 2026-11-19 起是 **45° = 右上角**（负责人给的参考图：1/4 缺口在右上）。
     * 缺口跨 0°–90°，正好覆盖"上 → 右"那一个象限，左上 / 左下 / 右下三段弧等长。
     *
     * 历史：旧值是 180°（缺口朝正下方）。那时也没有内指刻度，整圈视觉重心靠弧自己平衡；
     * 加了四方向刻度之后再朝下会让顶部空出一大块，改成右上与参考图一致。
     */
    const val RETICLE_ARC_GAP_CENTER_DEGREES = 45f

    /**
     * 准星**内指刻度**的方位（度，0 = 正上方、+90 = 右手边）。
     *
     * 四个"十字方向"各一根短直线，从圆弧内侧指向圆弧圆心（负责人 2026-11-19 的参考图）。
     * 0° / 90° 两根正好落在缺口的两个端点上：缺口只在弧上开口，刻度仍然画 —— 于是
     * "上、右、下、左"四个方向在任何时候都有同一套读数，读起来不会觉得缺了一根。
     *
     * ⚠️ 不要在运行期改这个数组的内容：它是准星网格的唯一方位来源（网格只建一次）。
     */
    val RETICLE_TICK_AZIMUTHS_DEGREES: FloatArray = floatArrayOf(0f, 90f, 180f, 270f)

    /** 内指刻度的条数（= [RETICLE_TICK_AZIMUTHS_DEGREES] 的长度；测试与日志用）。 */
    val RETICLE_TICK_COUNT: Int
        get() = RETICLE_TICK_AZIMUTHS_DEGREES.size

    /**
     * 刻度外端与圆弧之间的**留白**（度，径向）。
     *
     * 0.10°：参考图里刻度与弧是分开的两笔。贴着弧画会被读成"弧上的毛刺"，
     * 留一点点空隙才有"在四个方向上标出一段"的意思。5 m 球上 9 mm，靠得近才看得见。
     */
    const val RETICLE_TICK_GAP_DEGREES = 0.10f

    /**
     * 刻度长度（度，径向）。
     *
     * 0.40°：参考图里约是半径的 1/4（1.6° 的 1/4 = 0.4°）。
     * 刻度内端因此落在 1.10°，圆心那个洞（0.3° 的目标光点）仍然完整。
     */
    const val RETICLE_TICK_LENGTH_DEGREES = 0.40f

    /**
     * 圆弧的采样段数。
     *
     * 48 段 → 每段 5.6°，在半径 1.6° 的圆上是 2.4 mm 的弦长（默认 5 m 球，圆心角换算后约 0.16°）：
     * 肉眼读成一条连续弧，顶点量（48×4=192）可忽略。段数在**建网格时**用一次，
     * 圆弧不随姿态重建（见 `NavSphereGeometry.reticleRibbons`）。
     */
    const val RETICLE_ARC_SEGMENTS = 48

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
     * = [LEGACY_CROSSHAIR_OUTER_DEGREES]（3.2°，沿用旧准星的外沿）。
     * 环带必须从准星之外起算：压在准星臂上会把"船头在哪"这条首要读数盖掉。
     * 2026-11-19 准星改成 3/4 圆弧后**没有跟着收**：箭头位置保持不变，
     * 免得一次改型把所有箭头一起挪位。
     */
    const val TARGET_ARROW_BAND_INNER_DEGREES = LEGACY_CROSSHAIR_OUTER_DEGREES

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
     * 2026-11-19 起 = **0.3°**（负责人第 4 条：半径缩到原来的 1/4，原值 1.2°）。
     * 直径 0.6° 在默认 5 m 球上是 2.6 cm —— 一颗"能看见但不挡视线"的标记点。
     *
     * 它与准星**不再绑定**：旧值恰好等于准星中空半径（1.2°），那是十字准星时代的巧合；
     * 现在准星是 1.6° 半径的圆弧，光点留在弧心洞里绰绰有余。
     */
    const val TARGET_DOT_OUTER_RADIUS_DEGREES = 0.3f

    /**
     * 目标光点外圈那根**细线光圈**的宽度（度）。
     *
     * 2026-11-19 起 = **0.06°**（负责人第 4 条：边线粗细降为原来的 1/2，原值 0.12°）。
     * 0.06° 在默认 5 m 球上是 5 mm、2K 舷窗上约 1.2 px：这是抗锯齿能画出"一条线"的下限，
     * 再细就会闪成断续的点。
     */
    const val TARGET_DOT_RING_WIDTH_DEGREES = 0.06f

    /**
     * 目标光点**内盘**的半径（度）。
     *
     * 0.225° = 外半径 − 光圈宽度 − 0.015° 缝隙（缝隙按外半径的 5% 取整到 0.015°）。
     * 留缝隙是为了让光圈在暗内盘上仍然读得出是"一圈线"，而不是与内盘糊成一块。
     * 三个数一起缩放（半径 1/4、线宽 1/2），所以缝隙也跟着缩到 1/8 量级。
     */
    const val TARGET_DOT_INNER_RADIUS_DEGREES = 0.225f

    /** 目标光点的圆周采样段数（光圈与内盘共用）。20 段在 2.4° 的直径上已看不出多边形。 */
    const val TARGET_DOT_SEGMENTS = 20

    /**
     * 虚拟目标（绕行途中的"先飞这里"）**虚线圆环**的半径（度）。
     *
     * 1.0°：比真目标光点（外半径 0.3°）大一圈，读起来是"空心的、还没到达的标记"；
     * 与准星圆弧半径（1.6°）之间留 0.6°，对准虚拟目标时两个圈不会叠在一起。
     */
    const val DETOUR_RING_RADIUS_DEGREES = 1.0f

    /**
     * 虚拟目标虚线圆环的**线宽**（度）。
     *
     * 0.08°：与真目标光圈（0.06°）同量级、略粗一点 —— 它是"正在飞的方向"，
     * 该比静态标记更抓眼，但不能粗到像逃逸圈（0.25°，那条是边界）。
     */
    const val DETOUR_RING_WIDTH_DEGREES = 0.08f

    /**
     * 虚拟目标圆环的采样段数与"实 / 空"节奏（每 [DETOUR_RING_PERIOD] 段里前
     * [DETOUR_RING_ON] 段画实线）。
     *
     * 64 / 2 / 2：圆周 6.28° 分成 64 段（每段 0.098°），开 2 空 2 ⇒ 一圈 16 段虚线，
     * 每段约 0.2°。与逃逸圈同一套节奏（开 2 空 2），所以两种虚线读起来是同一种"虚"。
     */
    const val DETOUR_RING_SEGMENTS = 64
    const val DETOUR_RING_ON = 2
    const val DETOUR_RING_PERIOD = 4

    /**
     * 虚拟目标 → 真目标那条**虚线**的线宽（度）。
     *
     * 0.06°：与真目标光圈同宽。它是辅助线，不该比两端任何标记更重。
     */
    const val DETOUR_LINK_WIDTH_DEGREES = 0.06f

    /**
     * 虚线的单段长度与间隙（度，沿大圆量）。
     *
     * 0.40° 实 + 0.28° 空：默认 5 m 球上每段 3.5 cm，像一条手绘虚线；
     * 太密会在球面上糊成实线，太疏就读不出"这条线连着两个点"。
     */
    const val DETOUR_LINK_DASH_DEGREES = 0.40f
    const val DETOUR_LINK_GAP_DEGREES = 0.28f

    /**
     * 两端夹角小于这个值时**不画**连线（度）。
     *
     * 2.0°：虚拟目标与真目标几乎重合时，虚线只有几段、读起来像"圆环上长的毛"，
     * 不如不画（此时"先飞这里"与"真目标"本来就是同一个方向）。
     */
    const val DETOUR_LINK_MIN_SEPARATION_DEGREES = 2.0f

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

    // ---- 锁定读数：准星右侧的两行文本（2026-11-19）----

    /**
     * 锁定读数贴图的宽度（像素）。
     *
     * 512：15 个等宽字符（坐标段 `J183742+422911` 是 14 个）在 52 px 字号下仍然放得下，
     * 再把字号缩一档就能容纳 18 个。贴图比面板小一个量级，`TextureResource.create` 的
     * 成本按对象算（KB C50），所以不为省像素再拆小。
     */
    const val TARGET_READOUT_TEXTURE_WIDTH_PX = 512

    /** 锁定读数贴图的高度（像素）：两行 52 px 文字 + 上下留白。宽高比 3.2 = 面片的角宽比。 */
    const val TARGET_READOUT_TEXTURE_HEIGHT_PX = 160

    /**
     * 读数**左边缘**离准星圆心的角距（度，沿右手边方向）。
     *
     * 2.0° = 圆弧半径 1.6° + 0.4° 留白。读数从弧外起排，不压住弧、也不贴脸。
     */
    const val TARGET_READOUT_LEFT_POLAR_DEGREES = 2.0f

    /**
     * 读数面片的角宽（度）。
     *
     * 6.4° = 贴图宽高比 3.2 × 角高 2.0°。默认 5 m 球上宽 56 cm：
     * 与准星（直径 3.2°）并排时，读起来是"准星右边挂了一条读数"而不是"另一块面板"。
     */
    const val TARGET_READOUT_WIDTH_DEGREES = 6.4f

    /**
     * 读数面片的角高（度）。
     *
     * 2.0°：两行字各 0.8°、行间 0.4°。0.8° 与 HUD 面板的主读数字号（≈0.83°）同一档，
     * 两个系统里的字看起来才一样大（[com.spacetraveler.hud.HudPanelSpec] 的距离 / 字号换算）。
     */
    const val TARGET_READOUT_HEIGHT_DEGREES = 2.0f

    /**
     * 读数内容**最短重传间隔**（纳秒）。
     *
     * 0.5 s：贴图创建在模拟器上 0.8–0.9 s（KB C50），比这更密只会让后台队列堆积。
     * 距离读数本来就在小数点后跳动，2 Hz 已经足够读出"在接近"。
     */
    const val TARGET_READOUT_REUPLOAD_NANOS = 500_000_000L

    // ---- 准星下方提示：跃迁准备 / 跃迁升级（2026-11-25）----

    /**
     * 提示块**上边缘**离准星圆心的角距（度）。
     *
     * 2.6° = 圆弧半径 1.6° + 1.0° 留白（`nav-sphere.md` §14.2）：
     * 贴在弧外起排，既不压弧、也不至于离准星太远要低头找。
     */
    const val WARP_HINT_TOP_POLAR_DEGREES = 2.6f

    /**
     * 提示块的角高（度）。
     *
     * 1.4°：单行字，与锁定读数的单行高度同档（两行 2.0° 的一半），
     * 在默认 5 m 球上约 12 cm 高，读起来是"准星下方一行小字"。
     */
    const val WARP_HINT_HEIGHT_DEGREES = 1.4f

    /**
     * 提示块的角宽（度）。
     *
     * 5.0°：比锁定读数（6.4°）窄，因为文字最多八个字（`跃迁升级 3 秒`）；
     * 比指向环带外沿（5.2°）略窄一点点，视觉上正好落在环带以内。
     */
    const val WARP_HINT_WIDTH_DEGREES = 5.0f

    /**
     * "准星圈"半径（度）= **指向环外沿** 5.2°（负责人 2026-11-25 拍板）。
     *
     * 为什么不用准星弧 1.6°：圈内等于已经对准，提示"推到底我来转"没有意义；
     * 为什么不用目标可见范围（默认 15°）：那是可调设置，做成触发条件会让手感随设置漂移。
     */
    const val WARP_HINT_RING_DEGREES = TARGET_ARROW_BAND_OUTER_DEGREES

    /**
     * 提示贴图的宽度（像素）。
     *
     * 512：与锁定读数同一档。文字最多八个汉字，56 px 字号下 8 字约 448 px，放得下。
     */
    const val WARP_HINT_TEXTURE_WIDTH_PX = 512

    /**
     * 提示贴图的高度（像素）。
     *
     * 144 ≈ 宽高比 3.56 = 5.0° ÷ 1.4° 的角宽比，字不会被拉扁。
     */
    const val WARP_HINT_TEXTURE_HEIGHT_PX = 144

    /**
     * 提示内容最短重传间隔（纳秒）。
     *
     * 0.5 s 与锁定读数共用同一量级：倒计时按整秒变化（`3 / 2 / 1`），
     * 2 Hz 足够，也不会让后台贴图线程堆积（`TextureResource.create` 模拟器 0.8–0.9 s，KB C50）。
     */
    const val WARP_HINT_REUPLOAD_NANOS = 500_000_000L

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
