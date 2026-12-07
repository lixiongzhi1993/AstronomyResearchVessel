package com.spacetraveler.cockpit

/**
 * 中央仪表台中间屏改用**平台托管面板**（`AttachmentPanel`）之后的尺寸口径（纯数字，可 JVM 测）。
 *
 * ## 为什么是这个尺寸
 *
 * 平台面板只能是**矩形**，而仪表台玻璃是上宽下窄的等腰梯形
 * （上底 0.398 / 下底 0.347 / 高 0.297 m，见 [ConsoleScreenLayout]）。
 * 面板**载体**取**梯形外接矩形**（宽度 = 上底），面板里的底色再裁成梯形
 * （`ConsoleScreenLayout.visibleWidthRatioAt`）⇒ 屏的暗色区域铺满整块玻璃，
 * 四角露出的就是玻璃 / 边框本身。
 *
 * 2026-12-04 第一版取的是**内接矩形**（宽度 = 下底）：屏只占玻璃面积 93.2%，
 * 上缘两侧各留 2.8 cm 宽的暗色三角，用户判"屏太小、没填满显示区"。
 *
 * ## 为什么声明 2 倍 dp，以及**不需要**再缩实体
 *
 * 平台面板的像素面只按声明的 dp 数分配（KB C32：760 dp 的面板就是 760 px），
 * 而它的**世界尺寸**是 `声明 dp × 平台每 dp 毫米数`。后者没有官方口径，只能实测
 * （2026-12-04 标定，见 [PANEL_MM_PER_DP]）：**本机是 0.4 mm/dp**。
 *
 * 所以"声明 1 倍、直接挂上去"的清晰度上限只有 **1.25 px/mm**（0.427 m 的屏 533 px，
 * 比原来那张 512 px 贴图还糊）；这里声明 **2 倍 dp**（1067 × 797）就同时拿到
 * **0.427 × 0.318 m 的世界尺寸**与 **2.5 px/mm 的像素密度** —— 不需要再乘 0.5。
 *
 * ⚠️ 2026-12-04 之前 [CARRIER_SCALE] 取 `1 / SUPERSAMPLE` = 0.5，依据是
 * "平台按 1 dp = 0.8 mm 定尺寸"（`LocalPhysicalLengthConverter` 的读数）。
 * 实测**面板四边形只有 `dpToLength` 报的一半**，于是屏被缩小成 0.213 m（玻璃的一半），
 * 表现就是"屏太小、只占了梯形显示区中间一小块"。标定方法与判据见
 * `docs/bugs/BUG-0274-console-panel-world-size-half.md`。
 *
 * 代价：面板里 1 dp 对应 [MM_PER_DP]（0.4 mm），所以**排版一律用毫米写**，
 * 再由 [dpFromMm] / [spFromMm] 换回 dp / sp。
 */
object ConsolePanelSpec {

    /**
     * 超采样倍数：声明的 dp 是"物理尺寸对应 dp"的几倍。
     *
     * 1 = 平台原生（1.25 px/mm，与平板同一档）；2 = 2.5 px/mm。
     * 改这个值只需同步 [MM_PER_DP]（它由倍数派生），排版用的毫米数一律不动。
     */
    const val SUPERSAMPLE: Int = 2

    /**
     * 平台面板**实测**的每 dp 世界毫米数：0.4 mm/dp。
     *
     * ## 怎么量的（2026-12-04，模拟器 6.1.9）
     *
     * 1. 用 `cockpit screen shift 0.10 0 0` 把屏沿自身右轴平移 0.10 m，
     * 平台面板的画面中心在空间截图里移动 68.5 px ⇒ **685 px/m**（0.9 m 视距）；
     * 2. 同一机位量面板的暗色区域宽度 = 146 px ⇒ **0.213 m**，
     * 而声明是 1067 dp × 实体缩放 0.5 ⇒ 0.213 m 反解出 `0.4 mm/dp × 0.5`；
     * 3. 把 `cockpit screen scale` 调到 2.0（实体缩放 1.0）后同一量法得 282 px
     * ⇒ 0.412 m，与 1067 dp × 0.4 mm = 0.427 m 在透视误差内一致（线性，不是平方）。
     *
     * ⚠️ 同一个面板上 `LocalPhysicalLengthConverter.dpToLength(1067.dp)` 报 **0.854 m**
     * （0.8 mm/dp），是**实测四边形尺寸的两倍**。两者不能混用：世界尺寸以本常量（实测）为准，
     * `dpToLength` 只能用来判断"平台认为多大"，不能拿来定缩放。
     */
    const val PANEL_MM_PER_DP: Float = 0.4f

    /**
     * 承载实体（面板的父实体）的缩放：**1.0**（不再补偿）。
     *
     * 面板四边形的世界尺寸 = `声明 dp × PANEL_MM_PER_DP`，而声明 dp 已经按
     * [MM_PER_DP] 从目标米数反解出来，所以这里乘 1 就正好落在玻璃梯形外接矩形上。
     * 早期版本乘 0.5 会把屏缩成一半（见 [PANEL_MM_PER_DP] 的标定说明）。
     *
     * 父实体缩放必须是**均匀**的 —— 非均匀缩放会把面板里的圆形拉成椭圆。
     */
    const val CARRIER_SCALE: Float = 1f

    /** 面板里 1 dp 对应的**世界**毫米数（= [PANEL_MM_PER_DP]，命名保留给排版侧用）。 */
    const val MM_PER_DP: Float = PANEL_MM_PER_DP

    /**
     * 面板宽度（dp）：梯形外接矩形宽度（= 玻璃上底）按 [MM_PER_DP] 反解。
     *
     * 反解系数和面板四边形的实际系数是**同一个**（[PANEL_MM_PER_DP]），
     * 所以这个 dp 数既决定世界尺寸、也决定像素面宽度，两个方向都不会漂。
     */
    val WIDTH_DP: Int = Math.round(ConsoleScreenLayout.panelWidthM() / (MM_PER_DP / 1000f)).toInt()

    /** 面板高度（dp）：玻璃梯形高度，按同一个 [MM_PER_DP] 反解。 */
    val HEIGHT_DP: Int = Math.round(ConsoleScreenLayout.panelHeightM() / (MM_PER_DP / 1000f)).toInt()

    /** 面板实际世界宽度（米）：`WIDTH_DP × MM_PER_DP`（= 玻璃上底 × [ConsoleScreenLayout.SCREEN_FILL_RATIO]）。 */
    fun widthM(): Float = WIDTH_DP * MM_PER_DP / 1000f

    /** 面板实际世界高度（米）：`HEIGHT_DP × MM_PER_DP`（= 玻璃梯形高 × 填充比）。 */
    fun heightM(): Float = HEIGHT_DP * MM_PER_DP / 1000f

    /** 面板像素密度（px/mm）：排版清晰度的判据，`cockpit status` 会打出来。 */
    fun pixelsPerMillimeter(): Float = WIDTH_DP / (widthM() * 1000f)

    /**
     * 毫米 → dp（面板内排版用）。
     *
     * @param millimeters 世界毫米；`0` 是合法输入（返回 0）
     */
    fun dpFromMm(millimeters: Float): Float = millimeters / MM_PER_DP

    /** 毫米 → sp（与 [dpFromMm] 同一口径：面板密度固定为 1，sp 与 dp 同值）。 */
    fun spFromMm(millimeters: Float): Float = millimeters / MM_PER_DP
}
