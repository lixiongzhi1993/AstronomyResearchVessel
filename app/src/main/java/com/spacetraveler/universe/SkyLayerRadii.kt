package com.spacetraveler.universe

/**
 * 一座窗外宇宙里，各图层所在的**球半径**（相对背景银河带球）。
 *
 * ## 为什么这几条比例要独立成对象，而不是散在 `PortholeSpace` 里
 *
 * 负责人反复报告的「星点 / 星尘整层消失」有两个互相独立的成因：
 *
 * 1. **绘制顺序**：背景球停在半透明队列里，会把加法层整层盖掉 —— 那是
 *    [SkyLayerDrawStyle] 管的事，已有回归锁。
 * 2. **几何半径**：星点与背景**共面或更远**时，无论怎么排序都看不见 ——
 *    要么被背景球包住（星点在球外侧，视线根本穿不过去），要么共面 z-fighting
 *    闪成一片噪点。
 *
 * 第 2 类故障同样**只看画面才发作**，但它的成因是纯数值。所以把比例提出来，
 * 由 `SkyLayerVisibilityTest` 用断言钉住；谁把 [STAR_POINT_RATIO] 调到 1.0
 * 以上，单测先失败，不必等下一次"星星又没了"。
 *
 * ## 为什么是"略小一点"而不是"小很多"
 *
 * 玩家站在球心附近（舷窗到球心 10 m 量级，玩家移动 1–3 m），视差会让内层球面
 * 上的星点相对外层背景**平移**。差距太大就会看到"两套星空"（星点与银河带上的
 * 亮斑错位）；差距太小又会 z-fighting。0.995 是这两者之间的折中：
 * 默认半径 10 m 时相差 5 cm，视差偏移在 1° 量级以内，肉眼对不上位。
 */
object SkyLayerRadii {

    /**
     * 星点（与晕圈）球半径相对背景球的比值。
     *
     * 0.995 → 默认 10 m 半径时星点比背景**近 5 cm**。
     * 上界必须 < 1（否则星点跑到背景球外侧，整层看不见），下界见
     * `SkyLayerVisibilityTest` 里的 0.99（再小就会看出两套星空）。
     */
    const val STAR_POINT_RATIO = 0.995f

    /**
     * 深空天体（星系 / 星云 / 星团）球半径相对**星点球**的比值。
     *
     * 0.992 → 在星点球之内再收 0.8%。深空天体是"比恒星更远的背景"，
     * 画在星点之内才不会让星系盖住前景恒星；但也不能太靠内，否则视差会让
     * 星系贴在近处墙上。
     */
    const val DEEP_SKY_RATIO = 0.992f

    /**
     * 系统天体（抵达行星系后画的主星与行星）球半径相对**星点球**的比值。
     *
     * 0.985 → 比深空层（0.992）再靠内一层。理由：行星是**系统内**的天体，
     * 是这三层里最近的一层，必须盖在星系与恒星前面；但它远在 0.05 AU 之外，
     * 所以仍然画在天球上，而不是在房间里造真实尺度的球（ADR-0003 的远域约定）。
     */
    const val BODY_IMPOSTOR_RATIO = 0.985f

    /**
     * 星点球半径（米）。
     *
     * @param skyRadiusM 背景银河带球半径（米）
     * @return 星点球半径（米）；**恒小于** `skyRadiusM`
     */
    fun starPointRadiusM(skyRadiusM: Float): Float = skyRadiusM * STAR_POINT_RATIO

    /**
     * 晕圈球半径（米）。
     *
     * 必须与 [starPointRadiusM] **完全相同**：同一颗星的核心与晕圈若不在一条视线上，
     * 亮星会看起来"一明一暗两个点"。
     */
    fun haloRadiusM(skyRadiusM: Float): Float = starPointRadiusM(skyRadiusM)

    /**
     * 深空天体球半径（米）。
     *
     * @param skyRadiusM 背景银河带球半径（米）
     * @return 深空球半径（米）；恒小于星点球半径
     */
    fun deepSkyRadiusM(skyRadiusM: Float): Float = starPointRadiusM(skyRadiusM) * DEEP_SKY_RATIO

    /**
     * 系统天体（恒星 + 行星）球半径（米）。
     *
     * @param skyRadiusM 背景银河带球半径（米）
     * @return impostor 球半径（米）；恒小于深空层球半径
     */
    fun bodyImpostorRadiusM(skyRadiusM: Float): Float = starPointRadiusM(skyRadiusM) * BODY_IMPOSTOR_RATIO
}
