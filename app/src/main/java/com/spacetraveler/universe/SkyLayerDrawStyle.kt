package com.spacetraveler.universe

/**
 * 一个星空图层该用哪种混合方式（**与平台无关**，可在 JVM 单测里断言）。
 *
 * ## 为什么需要这张表，而不是到处写 `BlendingMode.ADD`
 *
 * 实测缺陷（负责人反复报告）：**银河带贴图还在，星点与星尘整层消失**。
 * 图层实体都建出来了（日志 `图层=3/3` 全通过），所以问题不在"没建"，
 * 而在**谁先画**：平台的半透明实体按"与相机的距离"从远到近排序
 * （官方《实体渲染顺序》），而一座窗外宇宙里**所有图层的世界坐标完全相同**
 * （都挂在这个世界的根实体上，局部位置都是 0），距离是并列的 ——
 * 并列时谁先谁后由实现决定，同一份代码换一次启动就可能换一个顺序。
 *
 * 背景银河带球是**整张贴图不透明**（ESM 全景是 JPEG，没有 alpha），
 * 一旦被排到加法层之后，就会用不透明的像素把它们整层盖掉：
 * 看到的是"银河带在、星点星尘全没"，正好是复现出来的样子。
 *
 * 所以定一条**结构上不依赖排序**的规则：
 *
 * | 层 | 混合 | 理由 |
 * | --- | --- | --- |
 * | 背景银河带球 | [SkyLayerBlending.OPAQUE] | 不透明队列**永远先画**，加法层必然叠在它上面 |
 * | 星点 / 晕圈 / 深空 / 星尘 | [SkyLayerBlending.ADD] | 光源相加，彼此与顺序无关（可交换） |
 * | 轨道线 / 小行星带 | [SkyLayerBlending.ALPHA] | 重合处按覆盖率混合，限制亮度 |
 * | 系统天体（恒星 / 行星圆面） | [SkyLayerBlending.ALPHA] | 实体必须遮挡背景，见 [BODY_SOLID_DRAW_STYLE] |
 *
 * 这条规则写成数据而不是注释，是为了能被 `SkyLayerDrawStyleTest` 卡住：
 * 谁把背景改回 `TRANSPARENT`，单测直接失败，不用等下一次"星星又没了"。
 */
enum class SkyLayerBlending {

    /**
     * 不透明：进**不透明队列**。
     *
     * 官方文档：不透明实体从近到远绘制，且**先于**所有半透明实体绘制。
     * 背景球用它是唯一能保证"永远在最底下"的方式。
     */
    OPAQUE,

    /**
     * 加法：进半透明队列。
     *
     * 加法 `dst + src` 与绘制顺序无关，所以同一队列里的多个加法层怎么排都不影响结果。
     */
    ADD,

    /**
     * alpha over：进半透明队列，按**覆盖度**盖住后面的东西。
     *
     * `dst × (1−a) + src × a`。与 [ADD] 的区别是**能遮挡**：`a = 1` 的像素后面
     * 什么都看不见。所以有实体的东西（天体圆面）必须用它，光源（星点 / 晕圈）用 [ADD]。
     */
    ALPHA,
}

/**
 * 一个星空图层的绘制策略。
 *
 * @param blending 混合方式，见 [SkyLayerBlending]
 * @param depthWrite 是否写入深度。**背景层必须为 false**：它离相机最远，
 *   一旦写深度就会把同一位置的加法层（星点只比它近 5 cm）挡掉；
 *   加法层也不写，这样尘埃之间不会互相遮挡
 * @param reason 为什么是这个策略（写日志与文档时直接引用，避免两处说法漂移）
 */
data class SkyLayerDrawStyle(
    val blending: SkyLayerBlending,
    val depthWrite: Boolean,
    val reason: String,
)

/**
 * 窗外宇宙**背景银河带球**的绘制策略。
 *
 * 必须 [SkyLayerBlending.OPAQUE]：贴图是真实银河全景（JPEG，alpha 恒为 1），
 * 停在半透明队列里就等于"一张不透明的大图参与半透明排序"，
 * 排到加法层之后就把星点整层盖掉 —— 这就是"星星又消失"的根因。
 */
val SKY_BACKGROUND_DRAW_STYLE: SkyLayerDrawStyle =
    SkyLayerDrawStyle(
        blending = SkyLayerBlending.OPAQUE,
        depthWrite = false,
        reason = "背景不进半透明队列，避免与同一位置的加法层排序并列时被排到后面整层盖掉",
    )

/**
 * 星点 / 晕圈 / 深空 / 星尘四层的绘制策略。
 *
 * 加法混合：它们是**光源**，密集处应该叠得更亮（ADR-0007 R2），
 * 且加法可交换 —— 四层之间的先后完全不影响观感。
 */
val SKY_ADDITIVE_DRAW_STYLE: SkyLayerDrawStyle =
    SkyLayerDrawStyle(
        blending = SkyLayerBlending.ADD,
        depthWrite = false,
        reason = "恒星与尘埃是光源，相加而不是遮挡；不写深度因此层间互不遮挡",
    )

/**
 * **系统天体**（恒星圆面 / 行星圆面）的绘制策略。
 *
 * ## 为什么这一层不能用加法（2026-11-03 修）
 *
 * 天体是**有实体的东西**，不是光源。加法混合的语义是 `dst + src`：它只会变亮、
 * 永远不会遮挡后面的东西。挂在加法层上的行星于是有两个可观察的后果：
 *
 * 1. 银河带与星点会**透过行星**继续画出来 —— 玩家看到的是一个半透明的球，不是天体；
 * 2. 圆面本身的亮度叠在黑底上像"一层薄光"，边缘那圈更亮的光晕把它读成气泡。
 *
 * 所以天体层改用 alpha over（[SkyLayerBlending.ALPHA]），贴图的 alpha 承担**覆盖度**
 * （圆面内 1、临边平滑落到 0），圆面内部就能真正挡住背景。
 *
 * ## 为什么这一层**不**写深度（尽管写深度更"稳"）
 *
 * 半透明材质写深度时，**alpha = 0 的像素也会写深度**（除非用 alpha test，而那会把
 * 抗锯齿的过渡带一起裁掉、重新变成硬边）。天体四边形比圆面大 [BODY_HALO_SCALE] 倍，
 * 于是"写深度"等于在每个行星周围钉一块**看不见的方板**，把方板范围内的星点与深空天体
 * 全剔掉 —— 12° 的行星会挖掉 62° 见方的星空。
 *
 * 不写深度也安全，因为天体层的球半径（`SkyLayerRadii.BODY_IMPOSTOR_RATIO = 0.985`）
 * 严格小于所有加法图层（星点 0.995、深空 0.992）：半透明队列按"由远到近"绘制，
 * 天体层**必然排在最后**，alpha over 时正好盖在星点上面。这个结论由
 * `SkyLayerRadii` 的比值关系保证，不是靠运气。
 */
val BODY_SOLID_DRAW_STYLE: SkyLayerDrawStyle =
    SkyLayerDrawStyle(
        blending = SkyLayerBlending.ALPHA,
        depthWrite = false,
        reason = "天体是实体，alpha over 才能遮挡背后的星点；不写深度是因为 alpha=0 的像素也会写深度，" +
            "会在行星周围挖掉一块方形星空（球半径比值保证天体层最后画）",
    )

/** 舷窗轨道线与小行星带共用。星点、恒星晕光和视界线仍各自发光。 */
val ORBIT_RING_DRAW_STYLE: SkyLayerDrawStyle =
    SkyLayerDrawStyle(
        blending = SkyLayerBlending.ALPHA,
        depthWrite = false,
        reason = "导航轨道按覆盖率混合，交汇处亮度不累加，尘带能透出背景",
    )
