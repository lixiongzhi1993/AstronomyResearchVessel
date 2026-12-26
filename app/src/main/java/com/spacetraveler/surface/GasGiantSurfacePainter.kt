package com.spacetraveler.surface

import com.spacetraveler.atmosphere.DeepAtmosphereProfile
import com.spacetraveler.atmosphere.GasGiantDescent
import com.spacetraveler.atmosphere.GasGiantSeaSkin
import com.spacetraveler.atmosphere.LocalEnu
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind

/**
 * T2 曲壳带的**气巨 / 冰巨**着色器：脚下是光谱液态水面、头顶是全云天空、身边是贴身云团。
 *
 * ## 2026-11-23 第二次改口径（用户：当前效果很差）
 *
 * 上一版按"超临界流体、无液面、软边界"画，物理正确但画面是一片灰蓝霾。
 * 现在的口径是用户直给的：**液面 + 全云 + 云团**，颜色跟天体走。
 * 配方本体在 [`GasGiantSeaSkin`]（纯函数），本类只做三件事：
 *
 * | 职责 | 做法 |
 * | --- | --- |
 * | 投影 → 天体方向 | 三行点积（与 `toBodyDirection` 同一个表达式） |
 * | 视线 → 当地 ENU | [`LocalEnu`]：天顶 = 眼 → 球心的反向 |
 * | 写颜色 | 海面 / 天空都交给 skin（零分配容器） |
 *
 * ## 与 GPU 窗面的一致性
 *
 * 同一份色板（`GasGiantSeaSkin.palette` → 着色器 `p0..p4`）同时喂给
 * `planetSurface.glsl` 的气巨分支，公式在 GLSL 里手写镜像（`psGasSea` / `psGasSky`）。
 * **不要**在本类里另起一套配色常量：那会让"贴地走 CPU 光栅、稍高走 GPU 窗面"时换色。
 *
 * ## 太阳方向不再参与
 *
 * 天空被云墙完全挡住、液面在云下：没有直射光可算。参数保留只是为了与
 * `PlanetSurfaceView.painter` 的签名一致（其余天体还在用），本类内部不读它。
 *
 * @param kind 表面类别（只影响深度轴的 1 bar 高程；配色由种子决定）
 * @param body 天体尺度（半径 = **流体层顶**半径 / 大气 / 种子）
 * @param toBodyX 投影坐标 → 天体坐标的行向量 X（投影坐标 = 天球坐标；默认单位基）
 * @param toBodyY 同上，天体 Y
 * @param toBodyZ 同上，天体 Z
 * @param centerDirectionUnit 眼睛 → 天体中心的单位方向（**天球坐标**）
 * @param eyeDistanceM 眼睛到天体中心的距离（米）；减 [radiusM] 即相对流体层顶的高程
 */
class GasGiantSurfacePainter(
    private val kind: PlanetSurfaceKind = PlanetSurfaceKind.GAS_GIANT,
    private val body: BodyScale,
    private val toBodyX: DoubleVec3,
    private val toBodyY: DoubleVec3,
    private val toBodyZ: DoubleVec3,
    @Suppress("UNUSED_PARAMETER") sunDirectionBody: DoubleVec3,
    override val centerDirectionUnit: DoubleVec3,
    override val eyeDistanceM: Double,
) : SurfaceViewPainter {

    /** 半径直接取 [BodyScale]：这里已经是**流体层顶**（10 bar）半径，不是名义 1 bar 半径。 */
    override val radiusM: Double get() = body.radiusM

    /** 深度轴：1 bar 高程与标高，同时也是 [GasGiantDescent] 的唯一输入。 */
    private val atmosphere: DeepAtmosphereProfile = DeepAtmosphereProfile.forPlanet(kind)

    /** 光谱海 / 云墙 / 云团格子 + 下降剖面（与 GPU 窗面同一份色板）。 */
    private val skin: GasGiantSeaSkin = GasGiantSeaSkin.of(body.appearanceSeed, GasGiantDescent.of(atmosphere))

    /** 云墙噪声（与配方同一颗种子；构造一次，热循环里只读）。 */
    private val noise = ValueNoise3(body.appearanceSeed)

    /** 相对流体层顶的眼睛高程（米，≥ 0）；构造时算一次。 */
    private val eyeAltitudeM: Double = (eyeDistanceM - radiusM).coerceAtLeast(0.0)

    /** 眼 → 球心方向在天体坐标系的三个分量（天顶 = 它的反向）。 */
    private val centerBodyX: Double =
        centerDirectionUnit.x * toBodyX.x + centerDirectionUnit.y * toBodyX.y + centerDirectionUnit.z * toBodyX.z
    private val centerBodyY: Double =
        centerDirectionUnit.x * toBodyY.x + centerDirectionUnit.y * toBodyY.y + centerDirectionUnit.z * toBodyY.z
    private val centerBodyZ: Double =
        centerDirectionUnit.x * toBodyZ.x + centerDirectionUnit.y * toBodyZ.y + centerDirectionUnit.z * toBodyZ.z

    /** 眼位的局部 ENU 基（天体坐标系）：云团格子与涟漪都在这个系里算。 */
    private val enu: LocalEnu = LocalEnu.of(-centerBodyX, -centerBodyY, -centerBodyZ)

    override fun colorInto(sample: SurfaceSample, out: MutableLinearRgb) {
        // Stage → 天体坐标：三行点积
        val rayBodyX =
            sample.rayX * toBodyX.x + sample.rayY * toBodyX.y + sample.rayZ * toBodyX.z
        val rayBodyY =
            sample.rayX * toBodyY.x + sample.rayY * toBodyY.y + sample.rayZ * toBodyY.z
        val rayBodyZ =
            sample.rayX * toBodyZ.x + sample.rayY * toBodyZ.y + sample.rayZ * toBodyZ.z
        // 天体坐标 → 当地 ENU（东 / 北 / 天顶）
        val rayEast = rayBodyX * enu.east.x + rayBodyY * enu.east.y + rayBodyZ * enu.east.z
        val rayNorth = rayBodyX * enu.north.x + rayBodyY * enu.north.y + rayBodyZ * enu.north.z
        val rayUp = rayBodyX * enu.up.x + rayBodyY * enu.up.y + rayBodyZ * enu.up.z

        skin.seaColorInto(
            rayEast = rayEast,
            rayNorth = rayNorth,
            rayUp = rayUp,
            distanceM = sample.distanceM,
            eyeAltitudeM = eyeAltitudeM,
            timeSeconds = sample.timeSeconds,
            out = out,
        )
    }

    /**
     * 地平线以上（射线没有命中流体层顶）画什么：**完全不透明的云墙 + 贴身云团**。
     *
     * 不画太阳盘、不画星空：云墙的 alpha 就是 1，抬头只有云。
     *
     * @param rayX 从眼睛出发的单位射线 X 分量（天球坐标，与 [colorInto] 收到的射线同一系）
     * @param rayY 同上，Y 分量
     * @param rayZ 同上，Z 分量
     * @param out 写入线性 RGB（0–1）；由光栅器负责 `clamp`
     * @param timeSeconds 天气演化时间（秒）：云墙明暗与云团位置都随它变化
     * @return `true` = 已写入（该像素不透明）；`false` = 保持透明（无大气天体）
     */
    override fun skyColorInto(
        rayX: Double,
        rayY: Double,
        rayZ: Double,
        out: MutableLinearRgb,
        timeSeconds: Double,
    ): Boolean {
        if (!body.hasAtmosphere) return false
        val rayBodyX = rayX * toBodyX.x + rayY * toBodyX.y + rayZ * toBodyX.z
        val rayBodyY = rayX * toBodyY.x + rayY * toBodyY.y + rayZ * toBodyY.z
        val rayBodyZ = rayX * toBodyZ.x + rayY * toBodyZ.y + rayZ * toBodyZ.z
        val rayEast = rayBodyX * enu.east.x + rayBodyY * enu.east.y + rayBodyZ * enu.east.z
        val rayNorth = rayBodyX * enu.north.x + rayBodyY * enu.north.y + rayBodyZ * enu.north.z
        val rayUp = rayBodyX * enu.up.x + rayBodyY * enu.up.y + rayBodyZ * enu.up.z
        skin.skyColorInto(
            directionBodyX = rayBodyX,
            directionBodyY = rayBodyY,
            directionBodyZ = rayBodyZ,
            rayEast = rayEast,
            rayNorth = rayNorth,
            rayUp = rayUp,
            eyeAltitudeM = eyeAltitudeM,
            noise = noise,
            timeSeconds = timeSeconds,
            out = out,
        )
        return true
    }

    /** 诊断读数：这颗天体的光谱色 / 云色 / 云团格子（截不到空间层时靠日志取证）。 */
    internal fun describeAtmosphere(): String = "${atmosphere.describe()} ${skin.describe()}"

    /** 诊断读数：光谱色（测试与日志都从这里读，避免第二个来源）。 */
    internal fun spectralColorOfSkin(): com.spacetraveler.celestial.color.LinearColor = skin.spectralColor
}
