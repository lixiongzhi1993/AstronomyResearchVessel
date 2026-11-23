package com.spacetraveler.surface

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb

/**
 * **地面天空的颜色与亮度**（切片 H 的领域一半，`t3-terrain-implementation-plan.md` §6.7）。
 *
 * ## 它解决什么
 *
 * 贴地时地形块的片元雾会向"天空色"插值（`terrainChunk.glsl` / [SurfaceColorizer]），
 * 但**窗内没有天空本体** —— 雾把地面拉向浅蓝，地面边缘以外仍是纯黑的天球。
 * 结果就是用户看到的"一堵发亮的墙贴在一块黑布上"：既没有地平线，也谈不上天空。
 *
 * 本对象给出两样东西，两者必须来自同一份公式：
 *
 * | 量 | 谁用 | 作用 |
 * | --- | --- | --- |
 * | [horizonColor] | 地形雾的饱和色（GLSL 里有一份逐值镜像）、穹顶基色 | 地面边缘与天空**同色** |
 * | [brightnessShare] | 穹顶顶点色 | 地平线亮、天顶暗，形成"地平线"这条视觉线索 |
 *
 * ## 为什么昼/夜只用一个数
 *
 * 天空亮度只由**太阳高度角**决定（`sunUp = sin(仰角)`），与方位角无关。这是本项目的
 * **有意省略**：真实天空朝阳一侧更亮（前向散射），要那张图就得每帧重建穹顶网格顶点色，
 * 而平台建网格一次约 0.5 s（KB 06 §7.4）。均匀天顶 + 地平线亮带已经能给出"这是天空"的判读，
 * 朝阳侧的亮斑由主星的星斑层（`showStarGlare`）负责。
 *
 * ## 与 GLSL 的关系
 *
 * `terrainChunk.glsl` 里的 `TC_SKY_DAY` / `TC_SKY_NIGHT` / `TC_SKY_SUN_LOW` /
 * `TC_SKY_SUN_FULL` 是本文常量的**逐值镜像**（着色器不能读 Kotlin 常量，加端口要走
 * USDA 重建回合）。`AtmosphereSkyGlslConstantsTest` 会解析那份 .glsl 逐个比对，
 * 改一边不同步另一边，测试就红。
 */
object AtmosphereSky {

    /**
     * **温带天体**的白昼地平线色（线性光，0–1）：地球量级的青蓝天光。
     *
     * 它是 [GroundSkyPalette.TEMPERATE_DAY_SKY] 的同一个值，也是本模块所有"白昼天空色"
     * 参数的**默认值**（不带参数调用 [horizonColor] / [groundSkyLook] 时用它）。
     * GLSL 的 `TC_SKY_DAY` 只作为该默认值的兜底镜像保留，真正生效的颜色由
     * `TC_*_SKY_COLOR` 端口逐帧传入（见 [GroundSkyPalette] 的类注释：写死地球蓝会让
     * 火星地面被雾压成青绿色）。
     *
     * 地面雾饱和色必须与穹顶基色完全相同，否则地形边缘会出现一条"色阶缝"
     * （地面被雾拉成 A 色，天空是 B 色，交界处看得见一条线）。
     */
    val DAY_SKY: LinearRgb = LinearRgb(0.52f, 0.62f, 0.78f)

    /**
     * **真空天体**（无大气）天空的底色（线性光）：屏幕上必须是黑的。
     *
     * 值 `(0.0008, 0.0009, 0.0012)` ⇒ sRGB ≈ (1, 1, 2)/255，即"看不出有光"。
     * 依据与判定：
     *
     * - 无大气的白天 / 夜晚都是真空，天空不该有任何散射或气辉；
     * - [BUG-0161](../../../docs/bugs/BUG-0161-night-ground-sky-looks-airless.md) 的判据是
     *   "真空夜面 < 2/255"：线性 0.001 恰好落在 sRGB 1/255，0.002 就已经是 6/255；
     * - 旧值 `0.02`（sRGB ≈ 39）亮到与"有大气夜面"无法区分，是那条判据永远无法通过的直接原因。
     *
     * 保留非 0 而不是纯 0：地形块边缘的雾要收敛到一个**可测的**底色，
     * 纯 0 会让"雾没画完"与"天空本来黑"在画面上无法区分（同一条判据的另一侧）。
     */
    val NIGHT_SKY: LinearRgb = LinearRgb(0.0008f, 0.0009f, 0.0012f)

    /**
     * **有大气天体夜面**天空的底色（线性光，0–1）。
     *
     * `(0.140, 0.160, 0.200)` ⇒ 按"基色 × 255"约 `(36, 41, 51)`，是"暗蓝灰、但一眼看得出不是黑"。
     *
     * ## 取值依据
     *
     * 日面基色 `DAY_SKY = (0.52, 0.62, 0.78)` 曾在窗内实测到 `(133, 158, 199)`，
     * 即该路径上"屏幕读数 ≈ 基色 × 255"、中间没有 gamma 往返。按这个口径定档：
     *
     * | 基色 | 预期读数 | 读起来 |
     * | --- | --- | --- |
     * | 旧值 0.02 | 5/255 | 黑（BUG-0161 实测 3–6/255） |
     * | 中间值 0.030 | 8/255 | 仍然接近黑（2026-11-21 复测 10/255） |
     * | **0.140–0.200** | **36–51/255** | 暗蓝灰，星点仍在，读得出"有空气" |
     *
     * ⚠️ **这个口径只在日面对照帧上成立过**：同一机位改成夜面后，基色已是 0.140 而窗内仍读
     * `(3,4,6)`，说明窗内那块区域当时画的不是这层穹顶（`BUG-0164`）。所以上表是**设计目标**，
     * 不是已验证的画面结果；不要再用窗口绝对色反推本常量。
     *
     * ## 为什么不能更高
     *
     * 同一个穹顶也画白昼（基色 0.52–0.78）。夜面停在 36–51，与白昼差 **3–5 倍**，
     * 既不会把夜晚读成黄昏，也不会被压成黑。再往上（0.30 ⇒ 76/255）会和黄昏档撞在一起。
     *
     * ## 色度
     *
     * 蓝分量最高：夜空的主贡献是星光被空气散射（偏天顶蓝）加上 OI 557.7 nm 气辉；
     * 红分量最低，避免读成"发紫"。
     *
     * ## 与真空档的关系
     *
     * 只用于**有大气**的夜面。真空仍用 [NIGHT_SKY]（≈0.2/255），两档差 170 倍以上
     * —— 这是"有空气"唯一的证据（`BUG-0161` 的不变式）。
     */
    val NIGHT_SKY_AIRGLOW: LinearRgb = LinearRgb(0.140f, 0.160f, 0.200f)

    /**
     * 该天体夜面的天空底色。
     *
     * @param hasAtmosphere 有没有大气：有 ⇒ [NIGHT_SKY_AIRGLOW]（气辉），无 ⇒ [NIGHT_SKY]（近黑）
     * @return 线性光夜空底色；**同一份值**必须同时喂给穹顶基色与地形雾（GLSL 有一份镜像，
     *   `AtmosphereSkyGlslConstantsTest` 拦住漂移）
     */
    fun nightSkyOf(hasAtmosphere: Boolean): LinearRgb =
        if (hasAtmosphere) NIGHT_SKY_AIRGLOW else NIGHT_SKY

    /**
     * 昼夜过渡的下端（`sin(太阳仰角)`）：太阳低于约 `-10.4°` 时全天按夜面处理。
     *
     * `-10.18°`（`asin(-0.18)`）是民用暮光结束前一刻：再低就没有可辨的大气散射，
     * 天空该退成星空。
     */
    const val SUN_UP_LOW: Double = -0.18

    /**
     * 昼夜过渡的上端（`sin(太阳仰角)`）：太阳高于约 `5.7°` 时按"白昼"满亮度。
     *
     * 取小值（而不是 30°）是为了让**晨昏线附近**也有明亮的天空：本项目落地点常落在
     * 晨昏线一侧（`sun·view ≈ 0.24`），若按正午才满亮，那一片区域的天空永远是灰的。
     */
    const val SUN_UP_FULL: Double = 0.10

    /**
     * 天顶亮度占"地平线亮度"的份额（无单位，0–1）。
     *
     * 0.18 的依据：线性光下白昼天顶亮度约为地平线的 1/5–1/8（Rayleigh 散射沿视线
     * 的路径长度在地平线方向约为天顶方向的 5–6 倍）。取 0.18 落在这一档内，
     * 天顶仍能看出蓝，而地平线明显更亮 —— 这正是"有地平线"的判读依据。
     */
    const val ZENITH_BRIGHTNESS_SHARE: Double = 0.18

    /**
     * 地平线亮带的角宽（度）：仰角 `0°` 处满亮，`HORIZON_BAND_DEG` 处降到天顶份额。
     *
     * **12° 的来历（2026-11-17 晚改，原值 25°）**：舷窗竖直半视场只有 **5°**，
     * 25° 的亮带意味着窗内整幅都卡在带顶端（份额 0.92–1.0）—— 天空在窗里是一块均匀亮色，
     * "地平线"这条线索反而看不见了。设计意图是收到 12° 之后 ±5° 的窗内走完 1.0 → 0.66。
     *
     * ⚠️ **这个意图尚未被证实**（2026-11-21）：同一机位把 `sun phase` 从夜面 −30° 换到日面 45°，
     * 窗内像素逐点相同，说明该窗内画的不是这层穹顶（见 `docs/bugs/BUG-0164-window-sky-ignores-dome-color.md`）。
     * 常量本身仍按设计保留 —— 修好取证路径后才谈得上"窗内看得出来"，别把它当已验证。
     *
     * 天顶份额仍是 [ZENITH_BRIGHTNESS_SHARE]（0.18）：真实天空地平线方向的光学路径
     * 约为天顶方向的 5–6 倍（Rayleigh 散射），0.18 落在这一档内。
     */
    const val HORIZON_BAND_DEG: Double = 12.0

    /**
     * 太阳相对当地地平线的高度（`sin(仰角)`，无单位，`[-1, 1]`）。
     *
     * @param sunDirectionBody 指向主星的方向（天体坐标；长度不要求为 1）
     * @param upBody 当地天顶（天体坐标；长度不要求为 1）
     * @return `sin(仰角)`；任一输入退化时返回 `-1`（按夜面处理，不会误亮）
     */
    fun sunUp(sunDirectionBody: DoubleVec3, upBody: DoubleVec3): Double {
        if (sunDirectionBody.length() < 1e-9 || upBody.length() < 1e-9) return -1.0
        val sun = sunDirectionBody.normalized()
        val up = upBody.normalized()
        return (sun.x * up.x + sun.y * up.y + sun.z * up.z).coerceIn(-1.0, 1.0)
    }

    /**
     * 白昼程度（0 = 夜面 / 无大气，1 = 白昼满亮）。
     *
     * 用 smoothstep 而不是线性：线性的两端在画面上是"亮得发闷"，而天空亮度对太阳高度
     * 的响应本来就集中在暮光那一段（`SUN_UP_LOW`–`SUN_UP_FULL`）。
     *
     * @param hasAtmosphere 该天体有没有大气；`false` 时恒为 0（真空中没有散射）
     * @param sunUp [sunUp] 的结果
     * @return `[0, 1]`
     */
    fun dayFactor(hasAtmosphere: Boolean, sunUp: Double): Double {
        if (!hasAtmosphere) return 0.0
        val t = ((sunUp - SUN_UP_LOW) / (SUN_UP_FULL - SUN_UP_LOW)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    /**
     * 地平线处的天空色（线性光）。
     *
     * 夜面目标色按天体的**大气有无**分两档（[nightSkyOf]）：有大气 → 气辉底色
     * [NIGHT_SKY_AIRGLOW]，无大气 → 真空底色 [NIGHT_SKY]。这分成两档是本对象唯一
     * "有大气的证据" —— 加法混合的穹顶在夜面只剩这一条底光（BUG-0161 根因 A）。
     *
     * @param hasAtmosphere 有没有大气
     * @param sunUp [sunUp] 的结果
     * @param daySky 白昼天空色，按天体的气候档取 [GroundSkyPalette.daySkyOf]；
     *   默认 [DAY_SKY]（温带）—— 只有"还不知道是哪颗天体"的调用点才该省略它
     * @return 夜面色 → 白昼色的插值；无大气时 `dayFactor` 恒为 0，结果恒为 [NIGHT_SKY]
     */
    fun horizonColor(
        hasAtmosphere: Boolean,
        sunUp: Double,
        daySky: LinearRgb = DAY_SKY,
    ): LinearRgb = nightSkyOf(hasAtmosphere).lerp(daySky, dayFactor(hasAtmosphere, sunUp).toFloat())

    /**
     * 穹顶顶点色（灰度份额）：本仰角处的叠加亮度相对地平线的比例。
     *
     * - 仰角 ≤ 0（地平线及以下）：1.0（与地面的雾饱和色**逐分量相等**，交界无缝）；
     * - 仰角 ≥ [HORIZON_BAND_DEG]：降到 [ZENITH_BRIGHTNESS_SHARE]；
     * - 中间用 smoothstep，端点斜率为 0 —— 线性插值会在 `0°` 与带顶各留一道折痕
     *   （顶点色插值是线性的，折痕在宽视场里看得出来）。
     *
     * @param elevationRad 仰角（弧度，地平线以上为正）
     * @return `[ZENITH_BRIGHTNESS_SHARE, 1]`
     */
    fun brightnessShare(elevationRad: Double): Float {
        if (elevationRad <= 0.0) return 1f
        val bandRad = Math.toRadians(HORIZON_BAND_DEG)
        val position = (elevationRad / bandRad).coerceIn(0.0, 1.0)
        val smooth = position * position * (3.0 - 2.0 * position)
        return (1.0 - (1.0 - ZENITH_BRIGHTNESS_SHARE) * smooth).toFloat()
    }
}

/**
 * 一帧的地面天空穹顶参数（域数据，**不含 SDK 类型**）。
 *
 * @param enuToStage 当地 ENU → Stage 的旋转，直接写成穹顶实体的四元数。
 *   穹顶网格的顶点就生成在这个 ENU 系里（`x = 东, y = 北, z = 上`），
 *   所以**只能**乘这一层；再乘飞行姿态会让地平线跟着船头歪。
 * @param horizon 地平线处的天空色（线性光）；穹顶基色与地形雾饱和色都用它，
 *   天顶色 = 该色 × [AtmosphereSky.brightnessShare]
 */
data class GroundSkyLook(
    val enuToStage: FlightQuat,
    val horizon: LinearRgb,
)

/**
 * 由锚点系与天体姿态算出这一帧的穹顶参数。
 *
 * ## 为什么 ENU → Stage 要反解
 *
 * [SurfaceFrame] 的 `east/north/up` 是**天体坐标**，而 [skyToStage] 是"天体 → Stage"
 * （`flight.state.value.skyRotation`，见 `TerrainSurfaceRig.placeTerrainRoot` 的注释：
 * 地形块顶点与块偏移都是天体坐标，旋转只能乘一次）。
 * 穹顶网格生成在 ENU 系，所以要的是 `skyToStage ∘ (天体 → ENU)⁻¹`。
 *
 * ## 为什么不用 `GroundSkyOrientation.rotation`
 *
 * 那一份是给**星空层**用的（含 `BodyFromSky` 这层叙事姿态，让每颗行星的银河带朝向不同）。
 * 大气是轴对称的，没有"朝向"可言；把它也乘上叙事姿态，只会让地平线亮带跟着随机姿态歪。
 *
 * @param frame 锚点系（提供当地 ENU 基）
 * @param sunDirectionBody 指向主星的方向（天体坐标）
 * @param skyToStage 天体 → Stage 的旋转
 * @param hasAtmosphere 该天体有没有大气
 * @param daySky 白昼天空色（按气候档取 [GroundSkyPalette.daySkyOf]）；
 *   默认 [AtmosphereSky.DAY_SKY]（温带）
 * @return 本帧穹顶参数
 */
fun groundSkyLook(
    frame: SurfaceFrame,
    sunDirectionBody: DoubleVec3,
    skyToStage: FlightQuat,
    hasAtmosphere: Boolean,
    daySky: LinearRgb = AtmosphereSky.DAY_SKY,
): GroundSkyLook {
    val bodyToEnu = GroundSkyOrientation.enuFromBody(frame.east, frame.north, frame.up)
    // 逆旋转 = 共轭（单位四元数）；再归一化，避免连乘累积的浮点漂移。
    // 这两个字**不能省**：`enuFromBody` 的契约是天体 → ENU，穹顶网格却长在 ENU 系里，
    // 所以要的是它的逆。取反了在极点上完全看不出（`(0,0,1)` 转过去还是自己），
    // 但在 23°N/10°E 会让穹顶、云、太阳盘、逃逸圈整体偏 49.9°（BUG-0145）。
    val enuToStage = (skyToStage * bodyToEnu.conjugate()).normalized()
    val sunUp = AtmosphereSky.sunUp(sunDirectionBody, frame.up)
    return GroundSkyLook(
        enuToStage = enuToStage,
        horizon = AtmosphereSky.horizonColor(hasAtmosphere, sunUp, daySky),
    )
}
