package com.spacetraveler.surface

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.sRgbByteOfLinear

/**
 * 地表 Stage 的**环境光**参数（域数据，**不含 SDK 类型**）。
 *
 * ## 它解决的是一条和平行光不同的问题
 *
 * 平行光只照到**法线朝向太阳**的面。机腹朝下、背光壳板、夜侧这三种面，
 * 无论平行光多强都不会变亮（2026-11-24 实测：太阳 45°、2000 lx 时，机腹像素
 * `10.5/255` 与关灯时逐像素相同）。它们需要的是**整个上半球辐照**——
 * 天空散射光 + 地面反弹，也就是 IBL。
 *
 * ## 为什么用"地平线辐照色 + 地面反弹色"两段常数，而不是一张真实天空图
 *
 * 1. 大气穹顶本身是 8 行顶点色 + 着色器渐变（`AtmosphereSky.brightnessShare` / `shareAt`），
 *    没有可以一次读回的辐照图；
 * 2. 环境光在 PBR 里是**低频**项，几个像素的等距柱状贴图就够 ——
 *    高频信息（太阳盘、云影）已经在平行光与穹顶里了，重复一遍只会让画面变脏；
 * 3. 两段常数能写成纯函数、JVM 可测，也能在模拟器上一帧看出变化。
 *
 * 因此 [SurfaceAmbientLight] 只描述"上半球多亮、下半球多亮"，真正的贴图由适配层
 * 用 [equirectPixels] 生成。
 *
 * @param horizonSky 地平线处的天空辐照（线性光，已含昼夜 / 大气衰减）
 * @param groundBounceShare 下半球的**地面反弹份额**（0–1，无单位）：下半球亮度 = 地平线亮度 × 它。
 *   这里放的是**本帧有效值** —— 已经乘过"直射阳光份额"（见
 *   [SurfaceAmbientLightModel.effectiveBounceShare]），所以夜面 / 真空里它是 `0`，
 *   与"晚上地面没有直射光可反弹"这条物理口径一致。白天基准值见
 *   [SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE]；调试入口
 *   `surface world env bounce <0…1>` 改的是**基准**，不是这个有效值。
 * @param groundAlbedo 落点地表的**未受光底色**（线性光，来自地形色板）。它只决定下半球的
 *   **色相**，不决定亮度；`null` = 拿不到地形色（真空 / 未装配），下半球退回天空色。
 *   为什么要它：下半球原来是 `地平线色 × 份额`，于是一片被太阳照亮的褐色地面
 *   在船底反射出来的仍是天空蓝（2026-11-24 实测机腹 `(17,25,36)`）。
 * @param intensityExponent 交给 `StageEnvironmentLightingComponent` 的强度指数（引擎增益，实测语义见
 *   [SurfaceAmbientLightModel.INTENSITY_EXPONENT]）
 * @param isVisible `false` = 这套环境下没有值得画的间接光（真空夜面），适配层应关掉组件
 * @param zenithShares 天顶相对地平线的**逐通道**份额（与穹顶顶点色同一组值）。
 *   没有它时上半球是"地平线色同色相压暗"，穹顶却是深蓝天顶 ⇒ 船体与环境光偏灰
 *   （`I2` 不变量的另一半：天空看起来是什么色，辐照就该是什么色）
 */
data class SurfaceAmbientLight(
    val horizonSky: LinearRgb,
    val groundBounceShare: Float,
    val groundAlbedo: LinearRgb?,
    val intensityExponent: Float,
    val isVisible: Boolean,
    val zenithShares: LinearRgb = AtmosphereSky.uniformZenithShares(),
) {

    /**
     * 地面反弹的辐照（线性光）。
     *
     * 派生而不是独立字段：份额、底色、天空色是三个输入，分成多个字段时，
     * 改了一个忘了另一个就会出现"日志里说反弹 0.5、贴图还是按 0.22 画的"这种错位。
     *
     * 计算规则见 [SurfaceAmbientLightModel.bounceOf]：**亮度由天空 × 份额决定，
     * 色相由地形底色决定**（地形底色归一到同亮度）。
     */
    val groundBounce: LinearRgb
        get() = SurfaceAmbientLightModel.bounceOf(horizonSky, groundAlbedo, groundBounceShare)

    /**
     * 生成**等距柱状投影**（equirectangular）的 ARGB 像素，行优先。
     *
     * 行 `0` 是 `+90°`（天顶），最后一行是 `−90°`（天底）；列方向对每个仰角都同色
     * （方位均匀 —— 方位信息在平行光与太阳盘里，见类注释）。
     *
     * @param width 像素宽（≥ 1）
     * @param height 像素高（≥ 1）；建议 2:1
     * @param topIsZenith 行 `0` 是否对应天顶。
     *   平台的等距柱状贴图是否"上为天"没有文档，首轮用 `true`，若 A/B 出现
     *   "机腹被照亮而机背变暗"就把它翻成 `false`（只有一个开关，不要在两处改）。
     * @return 长度 `width × height` 的 ARGB 整数（alpha 恒 255）
     */
    fun equirectPixels(width: Int, height: Int, topIsZenith: Boolean = true): IntArray {
        val columns = width.coerceAtLeast(1)
        val rows = height.coerceAtLeast(1)
        val pixels = IntArray(columns * rows)
        for (row in 0 until rows) {
            // 行中心对应的仰角：从上往下扫过 +90° → −90°（或反过来）
            val fraction = (row + 0.5) / rows
            val elevationDeg = if (topIsZenith) 90.0 - 180.0 * fraction else -90.0 + 180.0 * fraction
            val color = colorAtElevationRad(Math.toRadians(elevationDeg))
            val argb = packArgb(color)
            val offset = row * columns
            for (column in 0 until columns) pixels[offset + column] = argb
        }
        return pixels
    }

    /**
     * 某一仰角处的辐照色（线性光）。
     *
     * 地平线以上按 [AtmosphereSky.shareAt] 的**逐通道**份额往天顶压暗
     * （与穹顶顶点色用同一份曲线与同一组份额，否则"天空看起来在变暗、物体却没变暗"，
     * 而且天顶的蓝色也渗不到船体上）；地平线以下恒为 [groundBounce]。
     *
     * @param elevationRad 仰角（弧度，地平线以上为正；允许超出 ±90° 的调用，会落在端点值上）
     */
    fun colorAtElevationRad(elevationRad: Double): LinearRgb =
        if (elevationRad >= 0.0) {
            horizonSky.modulate(AtmosphereSky.shareAt(elevationRad, zenithShares))
        } else {
            groundBounce
        }

    private fun packArgb(color: LinearRgb): Int =
        (ALPHA_OPAQUE shl 24) or
            (sRgbByteOfLinear(color.red) shl 16) or
            (sRgbByteOfLinear(color.green) shl 8) or
            sRgbByteOfLinear(color.blue)

    private companion object {

        /** 不透明的 alpha 通道。位图必须完全不透明：IBL 生成器会读 alpha。 */
        const val ALPHA_OPAQUE = 0xFF
    }
}

/**
 * 由天空参数算出地表环境光（纯函数）。
 *
 * @see SurfaceAmbientLight
 */
object SurfaceAmbientLightModel {

    /**
     * 地面反弹占天空辐照的份额（0–1，无单位）。
     *
     * **0.15 的依据（2026-11-24 深夜用户反馈）**：这一轮曾把默认值抬到 `0.40`
     * （现场扫值：机腹 ≈ `1.6 + 50.3 × 份额`，0.22 → 14.17、0.40 → 24.12、0.90 → 46.79），
     * 目的是让朝下的机腹不再是一块黑。但用户看到的是**地面附近整体发亮**：
     * 全局 IBL 的下半球与玩家位置无关，抬多少就整船、整片 PBR 面一起亮，没有空间感。
     *
     * 所以这一轮把它降回 `0.15`（≈ 机腹 9/255 的"轮廓可见但不发光"档），
     * 把"照亮玩家四周"改由形象随身的点光源承担（[com.spacetraveler.avatar.AvatarLamp]）：
     * 走过去才亮、走开就暗，因果留在玩家身上。
     *
     * 它只影响**下半球**：偏大时船底会显得"浮"起来，偏小时船底仍是黑块；
     * 雪地这类高反照率地表以后要更亮，应按 `SurfaceKind` 分档，不要全局再调大
     * （那会让草地也发光）。现场扫值仍可用 `surface world env bounce <0…1>`。
     */
    const val GROUND_BOUNCE_SHARE = 0.15f

    /**
     * 可见阈值（线性亮度，Rec.709 权重）。
     *
     * 低于它的辐照在 8 位贴图里只剩 1–2 个灰度级，画面上与"关掉"无法区分，
     * 而挂一个 0 辐照的 IBL 仍会付采样成本。真空夜面（`NIGHT_SKY ≈ 0.001`）就落在这一档。
     */
    const val MIN_VISIBLE_LUMINANCE = 0.004f

    /**
     * 交给 `StageEnvironmentLightingComponent` 的强度指数。
     *
     * ## 平台没有文档，这个值是**实测标定**出来的
     *
     * 2026-11-24 模拟器实测（地表 Stage，太阳仰角 45°、天空 `(0.520, 0.620, 0.780)`，
     * 取飞船船体覆盖的 219 万像素做船体均值）：
     *
     * | 指数 | 船体均值（0–255） | 说明 |
     * | --- | --- | --- |
     * | 不挂组件 | 15.58（中性灰） | 平台默认环境光（由房间光估计给出） |
     * | 0 / 1 | 3.13 / 3.14 | 几乎全黑 —— **1.0 不是"中性值"** |
     * | 2 / 4 / 6 | 3.53 / 4.64 / 10.14 | 增长极慢 |
     * | 6.5 / 7 / 8 | 13.24 / 17.93 / 31.29 | 从 6 起每 0.5 大约 ×1.3 |
     *
     * 两条结论：
     *
     * 1. **挂上组件是"替换"平台默认环境光，不是叠加** —— 指数低时画面比不挂还暗；
     * 2. 指数是**档位式增益**（数量级），不是 0–1 的比例。
     *
     * ## 为什么从 7.0 改到 10.0（2026-11-29，用户报"飞船在人偶旁边暗淡无光"）
     *
     * 7.0 那一轮的标定目标是"**与平台默认环境光持平**"（船体 `15.58`）。那个目标本身太低：
     * 它只保证"不比不挂暗"，不保证"阴影面与受光面的对比与旁边地形一致"。地形用的是自定义
     * 着色器（`terrainChunk.glsl`）：`lightFactor = 0.30 + 0.70 × lambert`，即**阴影面 = 受光面的
     * 30%**。船体在 7.0 时这个比值只有 **4%**（机腹 `12.80` / 受光面 `94.13`，线性比 `0.040`），
     * 于是船在明亮地表旁边像一块黑剪影。本轮按**同一条地形口径**重标。
     *
     * 2026-11-29 模拟器实测（地表 Stage，`sun phase 45°`、`bounce 0.15`、云冻结，
     * 出舱机位抬头看机腹：轮廓 2 850 656 px、受光面 80 655 px、机腹 998 400 px）：
     *
     * | 指数 | 机腹亮度 | 受光面亮度 | 机腹/受光（线性） | 整船（15 m 机位） |
     * | --- | --- | --- | --- | --- |
     * | 7 | 12.80 | 94.13 | 0.040 | 48.39 |
     * | 8 | 23.71 | 102.17 | 0.075 | 58.84 |
     * | 9 | 41.86 | 116.24 | 0.132 | 76.54 |
     * | **10** | **71.50** | **138.51** | **0.262** | **104.35** |
     * | 11 | 115.40 | 167.82 | 0.454 | 141.63 |
     * | 12 | 166.35 | 197.59 | 0.83 | — |
     *
     * 取 10.0 的两条依据同时落在这一档：
     *
     * 1. **受光面对齐地形**：15 m 机位下受光船体 `138.5`，同一帧地形 `151.5`（7.0 时只有 `94.1`，
     *    船比它踩着的地面暗 38%）；
     * 2. **阴影比对对齐地形**：机腹/受光 = `0.262`，地形着色器是 `0.30`（11.0 的 `0.454` 已经反过来
     *    把机腹打得比地形亮，属于"发光"）。
     *
     * ## 三条不变量（改这个数之前先看）
     *
     * - **不改变昼夜**：贴图已按 `horizonSky` 编码（白天 `0.52`、夜面 `0.14`）。夜面实测
     *   （`sun phase -20°`，反弹有效值 0）指数 7→10 只把船体从 `19.24` 抬到 `20.35`。
     * - **不外溢到地形 / 穹顶**：同一组 A/B 里指数 7→11 时非船像素亮度 `93.647 → 93.672`
     *   （Δ `+0.025/255`，逐像素低于阈值 8）。地形与穹顶用自定义着色器 / `UnlitMaterial`，
     *   不吃这层 IBL。**不要再拿"调指数会影响天空"当理由**。
     * - **不替换直射光**：受光面的抬升来自"受光面也吃环境光"（物理上如此），但主光仍是
     *   `DirectionalLightComponent`；关掉太阳平行光时船体仍会掉回暗部。
     *
     * 换设备 / 换 SDK 版本若观感整体偏亮偏暗，只改这一个常量（调试入口
     * `surface world env exponent <f>` 可现场扫值，不必重编译；上限见
     * `DebugCommandParser.AMBIENT_EXPONENT_MAX = 12`）。
     *
     * 完整标定过程与四张对照帧见 `docs/changes/2026-11-29-surface-ambient-exponent-10.md`。
     */
    const val INTENSITY_EXPONENT = 10f

    /**
     * 由地平线天空色算环境光。
     *
     * 昼夜 / 大气衰减**不需要**再传进来：`horizon` 已经由 `AtmosphereSky.horizonColor`
     * 按 `hasAtmosphere` 与 `sunUp` 算好了。这里再收一份就会变成"同一件事两个输入"，
     * 迟早出现"穹顶是夜面、环境光还是白昼"的错位。
     *
     * @param horizon 地平线处的天空色（线性光）—— 与穹顶基色**同一个值**，
     *   所以"天空看起来是什么色，环境光就是什么色"（I2 不变量在光照上的延伸）
     * @param groundBounceShare 地面反弹的**白天基准**份额（0–1）。产品值 = [GROUND_BOUNCE_SHARE]；
     *   只有调试入口 `surface world env bounce <0…1>` 会传别的值（用于分离"朝下的面吃的是哪半个半球"）
     * @param groundAlbedo 落点地表的未受光底色（线性光，见 [bounceOf]）。只改下半球色相，不改亮度；
     *   `null` = 拿不到地形色，下半球退回"天空色 × 份额"
     * @param sunlightShare 直射阳光份额（0–1，`SurfaceSunLightModel.daylightShare` 的结果）。
     *   地面反弹按它衰减：太阳落到地平线以下时是 `0` ⇒ 下半球退回"天空色 × 0"，不是"用白天的
     *   地面色给夜里的机腹打暖光"。默认 `1` = 白天满直射（既有调用点与既有标定都落在这一档）
     * @param zenithShares 天顶的逐通道份额（`GroundSkyLook.zenithShares`）。
     *   默认三通道相等 = V3 之前的"同色相压暗"（旧标定与单测逐值不变）
     * @return 本帧的环境光参数（[SurfaceAmbientLight.groundBounceShare] 是**有效值**）
     */
    fun of(
        horizon: LinearRgb,
        groundBounceShare: Float = GROUND_BOUNCE_SHARE,
        groundAlbedo: LinearRgb? = null,
        sunlightShare: Float = 1f,
        zenithShares: LinearRgb = AtmosphereSky.uniformZenithShares(),
    ): SurfaceAmbientLight {
        val luminance = luminanceOf(horizon)
        return SurfaceAmbientLight(
            horizonSky = horizon,
            groundBounceShare = effectiveBounceShare(groundBounceShare, sunlightShare),
            groundAlbedo = groundAlbedo,
            intensityExponent = INTENSITY_EXPONENT,
            isVisible = luminance > MIN_VISIBLE_LUMINANCE,
            zenithShares = zenithShares,
        )
    }

    /**
     * 本帧**有效**的地面反弹份额 = 白天基准份额 × 直射阳光份额。
     *
     * ## 为什么要这一层
     *
     * 地面反弹的能量来自**太阳直射到地面再反射**。没有直射（夜面、真空里的背光半球）就没有
     * 这部分；而地平线色里的气辉 / 星光属于**天空**辐照，已经在贴图上半球里了。
     * 2026-11-24 实测的问题就是：`sun phase -58°` 时天空走气辉底色（`(0.14,0.16,0.20)`，
     * 高于可见阈值 ⇒ IBL 仍挂着），下半球还按白天的 `0.40` 份额给出**带暖色相**的辐照，
     * 于是夜里的机腹"被地面照亮"，属于用画面掩盖模拟缺失（`first-principles.mdc` §三）。
     *
     * ## 为什么直接乘直射份额，而不是另定一条暮光曲线
     *
     * 直射份额（`SurfaceSunLightModel.daylightShare`）本身就是"太阳照到地面多少"，
     * 反弹是它的下一跳。共用一条曲线 ⇒ **不可能出现"灯已经关了、反弹还在"**的错位
     * （同一件事两个数据源必然漂移，BUG-0057 的教训）。它也是 smoothstep，
     * 所以暮光段（仰角 −5.7°…+2.9°）里反弹是连续衰减的，不会在日落那一秒硬切。
     *
     * @param baseShare 白天基准份额（0–1）；产品值 [GROUND_BOUNCE_SHARE]
     * @param sunlightShare 直射份额（0–1）；非有限值按 `0` 处理（宁可没有反弹，不要 NaN 贴图）
     * @return 有效份额（0–1）；`sunlightShare = 1` 时**逐位等于** `baseShare`
     */
    fun effectiveBounceShare(baseShare: Float, sunlightShare: Float): Float {
        if (!sunlightShare.isFinite()) return 0f
        return baseShare * sunlightShare.coerceIn(0f, 1f)
    }

    /**
     * 下半球辐照：**亮度**取"地平线亮度 × 份额"，**色相**取地形底色。
     *
     * ## 为什么不是 `地形底色 × 份额`
     *
     * 那样会把亮度也乘上反照率（典型 `0.2`），机腹立刻回到黑块 —— 而刚才的标定
     * （`changes/2026-11-24-ground-bounce-default.md`）是按"下半球这一档亮度"量出来的，
     * 换成乘法就得整体重标。这里把两件事**分开**表达：
     *
     * | 量 | 由什么决定 | 依据 |
     * | --- | --- | --- |
     * | 亮度 | 地平线亮度 × 份额 | 现场扫值（机腹 ≈ `1.6 + 50.3 × 份额`） |
     * | 色相 | 地形未受光底色 | 物理上反弹来自地面本身，不是天空 |
     *
     * 也就是说这里假设"份额已经包含了地面接收并再发射的总量"，只借用底色的**色度**。
     * 真要做完整辐射传输（太阳直照项 + 天空项分别乘反照率）要另立一轮标定，
     * 本轮只解决"机腹反射的是天空蓝而不是地面褐"。
     *
     * @param horizonSky 地平线天空色（线性光）
     * @param groundAlbedo 地形底色（线性光）；`null` 或亮度低于 [MIN_ALBEDO_LUMINANCE] 时退回天空色
     * @param share 下半球份额（0–1）
     * @return 下半球辐照（线性光），亮度 = `luminanceOf(horizonSky) × share`
     */
    fun bounceOf(horizonSky: LinearRgb, groundAlbedo: LinearRgb?, share: Float): LinearRgb {
        val skyOnly = horizonSky * share
        if (groundAlbedo == null) return skyOnly
        val albedoLuminance = luminanceOf(groundAlbedo)
        if (albedoLuminance < MIN_ALBEDO_LUMINANCE) return skyOnly
        // 把底色归一到"和天空色乘份额同样的亮度"：色度来自地面，亮度仍按已标定的份额
        return groundAlbedo * (luminanceOf(skyOnly) / albedoLuminance)
    }

    /** Rec.709 亮度权重（线性光），与 `SurfaceColorizer` / `AtmosphereSky` 同一组权重。 */
    fun luminanceOf(color: LinearRgb): Float =
        0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue

    /**
     * 判定"地形底色可不可用"的最低亮度。
     *
     * 低于它（约 1/255 的线性量级）说明底色要么是纯黑占位、要么是真空没有地形；
     * 用它做色度归一会被放大成噪声（除一个接近 0 的数），所以退回天空色。
     */
    const val MIN_ALBEDO_LUMINANCE = 0.004f
}
