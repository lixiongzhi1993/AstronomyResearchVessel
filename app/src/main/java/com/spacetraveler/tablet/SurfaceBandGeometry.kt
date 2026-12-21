package com.spacetraveler.tablet

import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.LandingBodyClass
import com.spacetraveler.universe.Moon
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.PlanetLanding
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SystemSkyLayout

/**
 * 当前生效的**近域分带几何**：眼到天体的距离、方向、物理半角。
 *
 * ## 为什么单独成文件
 *
 * 它是组合根算出来、分带 / 贴地 / 地表着色器三处共读的一小组只读量；从
 * `PortholeEditorHost`（15 k 行）里搬出来之后，分带判据可以脱离宿主阅读，
 * 也不必为了看一个 `asin` 去翻 15 k 行。
 *
 * ## 球心 → 眼 的方向
 *
 * @param body 天体（星表行）
 * @param planet 行星；与 [moon] 互斥（两者都为 `null` = 中心天体）
 * @param moon 卫星；与 [planet] 互斥（两者都为 `null` = 中心天体）
 * @param radiusAu 天体半径（AU）
 * @param distanceAu 眼到球心的距离（AU）
 * @param centerDirection 眼 → 球心 的单位方向（天体固定系 / 双精度）
 * @param outwardDirectionUnit **球心 → 眼**的单位方向（**天体固定系**，双精度算出来）。
 *   T3 的 `anchorDirection`、`heightM(...)`、`SurfaceGeo.enuOf`、经纬度读数都用它；
 *   它与 `SurfaceContact.sample` 的方向取法（船位 − 球心）**严格同一个**。
 * @param contactHeightM 脚下**接触面**相对平均球面的高度（米，海面 / 盆地以下为负）。
 *   由组合根按本帧地形高度场取；没有高度场的天体（恒星 / 黑洞 / 还没建场）为 `0`。
 */
internal class SurfaceBandGeometry(
    val body: SkyBody,
    val planet: Planet?,
    /** 卫星；与 [planet] 互斥（两者都为 `null` = 中心天体） */
    val moon: Moon?,
    val radiusAu: Double,
    val distanceAu: Double,
    val centerDirection: DoubleVec3,
    val outwardDirectionUnit: DoubleVec3,
    val contactHeightM: Double = 0.0,
) {

    /**
     * **物理**半角（度）：`asin(R / d)`。
     *
     * 与 `SystemSkyLayout.bodiesOf` 里算显示角径用的是同一个函数，区别只是这里**不截**
     * 到 `MAX_HALF_ANGLE_DEG` —— 判据要的是"天体真的占多大"，不是"能画到多大"。
     */
    val halfAngleDegrees: Double =
        SystemSkyLayout.physicalHalfAngleDegrees(radiusAu, distanceAu).toDouble()

    /**
     * T2 该画的**球面半径**（米）：平均球面 + 脚下接触面高度。
     *
     * ## 为什么不能直接用平均球面
     *
     * 盆地 / 海沟里 "离地 838 m" 的船，离**平均球面**会是 **−1491 m**。光栅器
     * （`SurfaceViewRasterizer.SliceJob`）把 `eyeDistanceM <= radiusM` 判成"眼在天体内"
     * 而整幅跳过 ⇒ 窗面覆盖 0%、纹素地距 0 m、GPU 足迹判据也归零 ⇒ 窗外只剩一帧旧贴图
     * 或退回球面代理（2026-11-26 火星 −2336 m 盆地实测）。
     *
     * 抬高到**脚下接触面**之后，"眼在球外 838 m" 与玩家的读数一致，射线求交、地平线与
     * 纹素地距全部回到正常尺度。
     */
    val paintingRadiusM: Double
        get() = radiusAu * AstronomicalUnit.METERS_PER_AU + contactHeightM

    /**
     * 这颗天体在**登陆许可**里的类别（`LandingPermission` 的输入）。
     *
     * 三类身份各走各的唯一映射，不在这里按名字 / 半径猜：
     * - 行星 → `PlanetLanding.landingClassOf`（岩质 / 气巨 / 冰巨）
     * - 卫星 → 一律岩质（太阳系没有气态卫星）
     * - 其余 → 系中心天体（黑洞单独一类，恒星 / 中子星 / 白矮星同为恒星体）
     */
    val landingBodyClass: LandingBodyClass
        get() =
            when {
                planet != null -> PlanetLanding.landingClassOf(planet)
                moon != null -> LandingBodyClass.TERRESTRIAL
                else -> PlanetLanding.landingClassOfCenter(body.kind)
            }

    /**
     * 复制一份并写入脚下接触面高度；其余字段不变。
     *
     * 组合根拿到的几何是 `SurfaceBandAssembly.geometryOf` 算的（那里没有高度场），
     * 高度场只有宿主才缓存得到，所以在宿主里补这一笔。
     *
     * @param heightM 接触面高度（米，相对平均球面）
     */
    fun withContactHeightM(heightM: Double): SurfaceBandGeometry =
        SurfaceBandGeometry(
            body = body,
            planet = planet,
            moon = moon,
            radiusAu = radiusAu,
            distanceAu = distanceAu,
            centerDirection = centerDirection,
            outwardDirectionUnit = outwardDirectionUnit,
            contactHeightM = heightM,
        )
}
