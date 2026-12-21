package com.spacetraveler.surface

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.SunPathOptics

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
 * | [zenithShares] + [shareAt] | 穹顶顶点色、环境光贴图 | 地平线亮、天顶暗，且**天顶更蓝**（逐通道） |
 *
 * ## 为什么天顶份额是三个通道而不是一个数
 *
 * 真实天空的天顶与地平线**不是同一色相的亮度差**：天顶的视线斜程短，Rayleigh 散射
 * （∝ λ⁻⁴）把蓝留了下来，所以天顶是深蓝；地平线的长斜程被多次散射拉平，是发白的浅蓝。
 * 只用一个标量份额（旧实现）等于"把地平线色调暗五倍"，落地抬头看到的天顶与地平线同色相
 * —— 臭氧的"天顶更蓝"在落地视角完全不生效（V3）。
 *
 * 逐通道份额按**该天体的散射效率**给（`τRayleigh + τMie`，见 [zenithShares]），
 * 所以地球得到深蓝天顶、火星得到"同色相只是暗"（尘埃主导，τ 三通道几乎相等）、
 * 真空档逐值退回旧的标量份额。份额是**会话级常量**（按天体剖面），不随太阳高度变化 ——
 * 逐帧变化的那一部分（暮光臭氧增强）见 `docs/changes/2026-11-28-t3-dome-per-channel-shares.md` §5。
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
    val DAY_SKY: LinearRgb = LinearRgb(0.60f, 0.71f, 0.88f)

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
     * ## 为什么从 0.18 改到 0.55（2026-11-28 模拟器实测）
     *
     * 0.18 是按**线性辐射亮度**的物理比例定的（地平线方向的 Rayleigh 光程约为天顶的
     * 5–6 倍）。但本平台把 `setBaseColor` / 顶点色当成**显示值**直接乘 255
     * （同一份注释里"基色 0.52 → 133/255"就是这条口径），于是 0.18 在画面上是
     * "天顶只有地平线的 18%"，而不是"亮度差 5 倍"。
     *
     * 实测（地球，太阳仰角 16.4°，云量 0.44，纬度 −15.9° 经度 −74.1°）：
     * 天顶读到 `(33, 58, 91)`，而同一帧的地面读到 `(135, 131, 128)` —— **天空比地面还暗**，
     * 读起来是黄昏 / 夜晚，不是白昼。改到 0.55 后按同一帧的基色算：
     * 天顶 ≈ `(40, 102, 224)`、地平线 ≈ `(153, 181, 224)`，天空才成为画面里最亮的部分。
     *
     * 取 0.55 而不是 1.0：地平线仍必须比天顶亮（这是"有地平线"的判读线索），
     * 0.55 下两者差约 2 倍。**这是"亮度锚"，实际上限可能由 [ZENITH_SHARE_CEILING] 决定**：
     * 地球的蓝通道权重最大，按亮度锚算要 1.245，被单通道上限压到 0.80 ⇒ 地球天顶的
     * 实际亮度份额约 **0.354**（= 0.55 × 0.80 / 1.245）。这不是 bug，是必需的：
     * 蓝通道一旦到 1.0 就从地平线到天顶一路不变，天空会读成一块饱和蔚蓝（2026-11-29 实测）。
     * 单测按两条同时判（上限 + 亮度不低于 0.30），见 `AtmosphereSkyTest`。
     */
    const val ZENITH_BRIGHTNESS_SHARE: Double = 0.55

    /**
     * 单个通道的**天顶份额上限**（0–1）：任何一通道都不许贴着 1.0。
     *
     * ## 为什么必须有这条上限（2026-11-29，负责人「天空太蔚蓝、应该更深」）
     *
     * 份额是"天顶色 = 地平线色 × 份额"的**乘子**：份额 1.0 意味着这个通道从地平线到天顶
     * **完全不变**。地球的散射权重是 `R:G:B = 0.069 : 0.135 : 0.301`（Rayleigh + Mie），
     * 按亮度锚到 0.55 时蓝通道算出 **1.245**，被 `coerceIn` 硬截到 1.0 ⇒ 蓝通道全程 248/255
     * 不变，只有红绿在降。
     *
     * 实测后果（2026-11-29 贴地无云帧）：天顶 `(109,173,248)`、地平线 `(158,196,245)`，
     * **蓝−红 = +140**、蓝通道 245–251 几乎贴顶 ⇒ 天空读成一块饱和的"蔚蓝"而不是深蓝，
     * 且天顶再亮也亮不出层次（蓝已经到顶）。这正是"看起来有点假"的量化形态。
     *
     * ## 0.80 的来历
     *
     * 留 20% 的余量之后，蓝通道在 30° 仰角处落到份额 ≈ 0.85，天顶 0.80 ⇒ 蓝色真的随仰角
     * 变深；同时地球天顶亮度份额从 0.55 降到约 **0.354**（`0.55` 那条"天顶比地平线暗"
     * 的意图仍然成立，只是不再靠"蓝撞上限"实现）。火星的权重三通道几乎相等，
     * 上限不起作用、亮度仍逐值锚在 [ZENITH_BRIGHTNESS_SHARE] 上（见 `AtmosphereSkyTest`）。
     */
    const val ZENITH_SHARE_CEILING: Double = 0.80

    /**
     * 天空渐变的角宽（度）：仰角 `0°` 处是地平线色，`HORIZON_BAND_DEG` 处降到天顶份额。
     *
     * **45° 的来历（2026-11-28 改，原值 12°；中间试过 90°）**：
     * - 12°：贴地实测里仰角 12° 以上整片天只剩一个常数色 `(101,162,235)`、逐行标准差 < 1，
     *   画面上是一堵**平的蓝墙**；
     * - 90°：渐变铺满半球，但屏幕顶部只覆盖约 40° 仰角（实测把顶部像素反解成线性色
     *   `(0.41,0.59,0.87)`，等于只走了 0.44 的 smoothstep），整片天仍是接近地平线的浅蓝，
     *   像阴天；
     * - 45°：40° 仰角处已走完 0.97，顶部接近天顶的深蓝，地平线一带仍是浅蓝 ——
     *   与真实晴空"抬头即深蓝"的一眼判读一致。
     *
     * 12° 是给"舷窗竖直半视场只有 5°"那个场景定的，而舷窗的天空走
     * `planetSurface.glsl` 的 `psSky`，与这层穹顶**不是同一条通道**；贴地世界（T3）没有那个视场约束。
     *
     * 渐变仍是 smoothstep（与 GLSL 的 `ssSkyGradient` 逐项一致，见
     * `SurfaceSkyShaderParityTest`）：地平线三通道 1，天顶落到 [zenithShares]。
     *
     * ⚠️ 舷窗那条通道的旧结论（`BUG-0164`：窗内像素不跟这层穹顶变）仍然有效，
     * 这里改的是 T3 贴地世界的穹顶与空气透视层，不要把两者混为一谈。
     */
    const val HORIZON_BAND_DEG: Double = 45.0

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
    ): LinearRgb {
        val factor = dayFactor(hasAtmosphere, sunUp).toFloat()
        // 两端必须**逐位**返回源色：地形片元里的 `TC_SKY_DAY` 是编译期常量，
        // 若这里走一次 lerp，`night + (day − night) × 1.0` 会差一个 ulp，
        // 地平线上就出现一条随时辰闪烁的错位色带（实测 0.71 → 0.7099999）。
        if (factor >= 1f) return daySky
        val night = nightSkyOf(hasAtmosphere)
        if (factor <= 0f) return night
        return night.lerp(daySky, factor)
    }

    /**
     * **统一天顶份额**：三通道都取 [ZENITH_BRIGHTNESS_SHARE] 的旧行为。
     *
     * 只有两种调用该用它：① 无大气 / 拿不到大气剖面（真空里没有散射，不该出现蓝色天顶）；
     * ② 单测里复现 V3 之前的行为。产品路径一律走 [zenithShares]。
     *
     * @return 三通道相等的份额（线性，0–1）
     */
    fun uniformZenithShares(): LinearRgb {
        val share = ZENITH_BRIGHTNESS_SHARE.toFloat()
        return LinearRgb(share, share, share)
    }

    /**
     * 天顶相对地平线的**逐通道亮度份额**（0–1），由该天体自己的大气剖面决定。
     *
     * ## 公式与依据（`algorithm-provenance.mdc` 档 1：公开算法 / 公开数据）
     *
     * 每个通道取"这层大气对这一波长的散射效率"作为权重：
     *
     * ```
     * w_c = τRayleigh_c + τMie            // 该通道的垂直光学厚度（散射效率的一阶代理）
     * share_c = ZENITH_BRIGHTNESS_SHARE × w_c / luminance(w)   // 锚在同一亮度份额上
     * ```
     *
     * - **为什么是 τ**：单次散射进入视线的能量 ∝ 该波长的散射系数。Rayleigh 的 λ⁻⁴ 已经
     *   体现在剖面自己的 R/G/B 比值里（地球 R:G:B = 0.049 : 0.115 : 0.281），不必在这里
     *   再写一次幂律；火星的 Mie（尘埃 0.90）远大于它的 Rayleigh，于是三通道几乎相等
     *   ⇒ 火星天顶**保持奶油色**，不会被染成地球蓝。
     * - **为什么按亮度归一**：地平线份额必须是 1（与地面雾逐分量相等，见 [shareAt]），
     *   天顶的**亮度**仍应是地平线的 1/5–1/6（[ZENITH_BRIGHTNESS_SHARE]）；归一化只改
     *   色相，不改"天顶比地平线暗多少"。`luminance` 用 [SkyOptics.luminanceOf]，
     *   与环境光 / 太阳光同一组 Rec.709 权重。
     * - **这不是辐射传输积分**：没有做散射相函数、多次散射与臭氧斜程的逐像素积分（那些在
     *   T2 CPU 与深空窗面是逐像素算的）。这里只要"天顶比地平线蓝"这一条色相关系，
     *   量级与地心天顶/地平线的目视比例同档即可。
     *
     * ## 不随太阳高度变化（有意）
     *
     * 份额被烘进穹顶顶点色，而 `MeshResource` 新建一次 0.5–1 s（KB 06 §7.4），
     * **不能按帧重建**。臭氧的逐帧部分（暮光沿太阳长斜程抽掉红）因此不在本函数里，
     * 见修改报告的「没覆盖的」。
     *
     * @param hasAtmosphere 该天体有没有大气；`false` ⇒ 退回 [uniformZenithShares]
     * @param profile 该天体的大气剖面（`AtmosphereProfile.of(body)`）；
     *   `null` 或缺散射厚度 ⇒ 退回 [uniformZenithShares]（旧行为）
     * @return 逐通道份额（线性，0–1），亮度（Rec.709）== [ZENITH_BRIGHTNESS_SHARE]
     */
    fun zenithShares(hasAtmosphere: Boolean, profile: AtmosphereProfile?): LinearRgb {
        if (!hasAtmosphere || profile == null) return uniformZenithShares()
        val rayleigh = profile.tauRayleighRgb
        val mie = profile.tauMie
        val weights =
            LinearRgb(
                (rayleigh[0].coerceAtLeast(0.0) + mie.coerceAtLeast(0.0)).toFloat(),
                (rayleigh[1].coerceAtLeast(0.0) + mie.coerceAtLeast(0.0)).toFloat(),
                (rayleigh[2].coerceAtLeast(0.0) + mie.coerceAtLeast(0.0)).toFloat(),
            )
        val luminance = SkyOptics.luminanceOf(weights)
        // 全 0（无散射）/ NaN ⇒ 旧行为；不做除以零的"补一个极小值"（那会把色相放大成噪声）
        if (!(luminance > MIN_SHARE_LUMINANCE)) return uniformZenithShares()
        // 两个上限取更严的那个：
        //  ① 亮度锚：天顶整体要比地平线暗（[ZENITH_BRIGHTNESS_SHARE]）；
        //  ② 单通道余量：任何一个通道都不许到 1.0，否则那个通道**不随仰角变深**
        //     （地球的蓝正是这一条，2026-11-29 实测天空因此读成一块饱和蔚蓝）。
        val scaleByLuminance = ZENITH_BRIGHTNESS_SHARE / luminance
        val maxWeight = maxOf(weights.red, weights.green, weights.blue).toDouble()
        val scaleByCeiling = if (maxWeight > 0.0) ZENITH_SHARE_CEILING / maxWeight else Double.MAX_VALUE
        val scale = minOf(scaleByLuminance, scaleByCeiling).toFloat()
        return LinearRgb(
            (weights.red * scale).coerceIn(0f, 1f),
            (weights.green * scale).coerceIn(0f, 1f),
            (weights.blue * scale).coerceIn(0f, 1f),
        )
    }

    /**
     * 某一仰角处的**逐通道亮度份额**（穹顶顶点色与环境光贴图共用这一条曲线）。
     *
     * - 仰角 ≤ 0（地平线及以下）：三通道都是 1.0（与地面的雾饱和色**逐分量相等**，交界无缝）；
     * - 仰角 ≥ [HORIZON_BAND_DEG]：降到 [zenithShares]（逐通道）；
     * - 中间用 smoothstep，端点斜率为 0 —— 线性插值会在 `0°` 与带顶各留一道折痕。
     *
     * 三通道共用同一条**仰角**曲线、各自的**端点值**不同：这是"地平线亮带"与"天顶更蓝"
     * 两件事在同一份顶点色里的表达，不需要第二个穹顶层。
     *
     * @param elevationRad 仰角（弧度，地平线以上为正）
     * @param zenithShares 天顶处的三通道份额（[zenithShares] 或 [uniformZenithShares]）
     * @return 逐通道份额（线性）；地平线处恒为 `(1,1,1)`
     */
    fun shareAt(elevationRad: Double, zenithShares: LinearRgb): LinearRgb {
        if (elevationRad <= 0.0) return LinearRgb(1f, 1f, 1f)
        val bandRad = Math.toRadians(HORIZON_BAND_DEG)
        val position = (elevationRad / bandRad).coerceIn(0.0, 1.0)
        val smooth = position * position * (3.0 - 2.0 * position)
        return LinearRgb(
            channelShareAt(zenithShares.red, smooth),
            channelShareAt(zenithShares.green, smooth),
            channelShareAt(zenithShares.blue, smooth),
        )
    }

    /**
     * 单通道的仰角份额：地平线 1 → 天顶 [zenithShare]，中间按 smoothstep 走。
     *
     * 抽出来是为了让 [shareAt] 的三行不各写一遍同一个插值（三处各写一次就一定会漂）。
     *
     * @param zenithShare 该通道的天顶份额（0–1）
     * @param smooth 已平滑过的归一化仰角（0 = 地平线，1 = 带顶）
     * @return 该通道在本仰角处的份额
     */
    private fun channelShareAt(zenithShare: Float, smooth: Double): Float =
        (1.0 - (1.0 - zenithShare) * smooth).toFloat()

    /**
     * 穹顶顶点色的**标量**份额（地平线 1.0 → 天顶 [ZENITH_BRIGHTNESS_SHARE]）。
     *
     * 保留这条入口给"只要亮度、不关心色相"的调用点与既有锁；产品路径的穹顶顶点色
     * 已改用 [shareAt]（逐通道）。等价于 [shareAt] 在 [uniformZenithShares] 下的红通道。
     *
     * @param elevationRad 仰角（弧度，地平线以上为正）
     * @return `[ZENITH_BRIGHTNESS_SHARE, 1]`
     */
    fun brightnessShare(elevationRad: Double): Float = shareAt(elevationRad, uniformZenithShares()).red

    /** 份额亮度（Rec.709）的下限：低于它按"这层大气不散射"处理，避免除以近 0。 */
    private const val MIN_SHARE_LUMINANCE = 1e-6f
}

/**
 * 一帧的地面天空穹顶参数（域数据，**不含 SDK 类型**）。
 *
 * @param enuToStage 当地 ENU → Stage 的旋转，直接写成穹顶实体的四元数。
 *   穹顶网格的顶点就生成在这个 ENU 系里（`x = 东, y = 北, z = 上`），
 *   所以**只能**乘这一层；再乘飞行姿态会让地平线跟着船头歪。
 * @param horizon 地平线处的天空色（线性光）；穹顶基色与地形雾饱和色都用它
 * @param zenithShares 天顶相对地平线的**逐通道**亮度份额（[AtmosphereSky.zenithShares]）。
 *   顶点色 / 环境光贴图按 [AtmosphereSky.shareAt] 用它，于是天顶比地平线蓝
 *   （不是"同色相压暗五倍"）；无大气 / 缺剖面时三通道相等 = 旧行为
 */
data class GroundSkyLook(
    val enuToStage: FlightQuat,
    val horizon: LinearRgb,
    val zenithShares: LinearRgb,
    /**
     * **不含阴天压暗**的地平线色（线性光）：晴天基色 × 太阳路径色偏，没有 `W7` 的过cast 处理。
     *
     * 为什么要单独一份：GPU 天空穹顶（`surfaceSky`）自己画真实的体积云，云会遮住天空、
     * 压暗由"透射率"给出。若再叠一层 W7 的压暗去饱和，天空就**暗两次**（实测阴天 44% 云量
     * 时地平线色被压到 `(0.28,0.47,0.73)`，云再亮也提不回来）。
     * 顶点色穹顶（CPU 路径）没有真实云，仍用压暗后的 [horizon]。
     */
    val clearHorizon: LinearRgb = horizon,
) {

    /**
     * 天顶处的天空色（线性光）= 地平线色 × 逐通道份额。
     *
     * 派生而不是独立字段：两个独立字段迟早出现"穹顶顶点色一套、日志一套"的错位
     * （与 `SurfaceAmbientLight.groundBounce` 同一条理由）。阴天已经在地平线色里了，
     * 份额只承担色相，所以这里不需要再传一遍云量。
     */
    val zenith: LinearRgb get() = horizon.modulate(zenithShares)
}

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
 * @param cloudCoverage01 该天体的典型云量（0–1，`AtmosphereProfile.cloudCoverage01`）。
 *   非 0 时按 [SkyOptics.overcastOf] 把地平线色**压暗并去饱和** —— 穹顶基色、地表雾色、
 *   环境光三者都读这一个返回值，所以"云多 ⇒ 天更灰、地面更暗"是同一条因果。
 *   默认 0 = 逐值退回"不看云量"的旧行为（无大气档与单测不受影响）。
 * @param profile 该天体的大气剖面（`AtmosphereProfile.of(body)`），只用来取**逐通道**
 *   天顶份额（[AtmosphereSky.zenithShares]）。`null` = 三通道相等 = V3 之前的旧行为。
 * @return 本帧穹顶参数
 */
fun groundSkyLook(
    frame: SurfaceFrame,
    sunDirectionBody: DoubleVec3,
    skyToStage: FlightQuat,
    hasAtmosphere: Boolean,
    daySky: LinearRgb = AtmosphereSky.DAY_SKY,
    cloudCoverage01: Double = 0.0,
    profile: AtmosphereProfile? = null,
): GroundSkyLook {
    val bodyToEnu = GroundSkyOrientation.enuFromBody(frame.east, frame.north, frame.up)
    // 逆旋转 = 共轭（单位四元数）；再归一化，避免连乘累积的浮点漂移。
    // 这两个字**不能省**：`enuFromBody` 的契约是天体 → ENU，穹顶网格却长在 ENU 系里，
    // 所以要的是它的逆。取反了在极点上完全看不出（`(0,0,1)` 转过去还是自己），
    // 但在 23°N/10°E 会让穹顶、云、太阳盘、逃逸圈整体偏 49.9°（BUG-0145）。
    val enuToStage = (skyToStage * bodyToEnu.conjugate()).normalized()
    val sunUp = AtmosphereSky.sunUp(sunDirectionBody, frame.up)
    val clearSky = AtmosphereSky.horizonColor(hasAtmosphere, sunUp, daySky)
    // 候选 A（太阳方向光学厚度）：天顶为 1 的逐通道相对透过率。
    // 乘在"晴天基色"上而不是最外层：阴天压暗 / 去饱和只承担亮度，
    // 暮光的色相比例（红 > 绿 > 蓝）是这条物理因果，不该被云量改写。
    // `profile == null` ⇒ 白 (1,1,1)，逐值退回 V7 之前的行为。
    val sunTint =
        if (hasAtmosphere && profile != null) {
            SunPathOptics.transmittanceRatioOf(profile, sunUp)
        } else {
            LinearRgb(1f, 1f, 1f)
        }
    // 云感知（W7）：云量按"天空这一半的辐照"折算成压暗 + 去饱和。
    // 放在最外层而不是改调色板：调色板是"这颗天体晴天是什么色"，阴天是那一刻的状态。
    val overcast = if (hasAtmosphere) SkyOptics.overcastOf(cloudCoverage01) else SkyOptics.Overcast(0.0, 0.0)
    val clearSkyTinted = clearSky.modulate(sunTint)
    return GroundSkyLook(
        enuToStage = enuToStage,
        horizon = SkyOptics.applyOvercast(clearSkyTinted, overcast),
        // 份额只看"这层气对哪个波长散射得多"，与昼夜 / 云量无关（它们是亮度，不是色相比例）
        zenithShares = AtmosphereSky.zenithShares(hasAtmosphere, profile),
        // GPU 天空穹顶用这一份：云自己会压暗天空（透射率），不能再叠 W7
        clearHorizon = clearSkyTinted,
    )
}
