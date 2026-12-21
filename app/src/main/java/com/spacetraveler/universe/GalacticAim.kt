package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.universe.adapter.celestialDirection
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天球坐标工具：把银道坐标（银经 / 银纬）换算成 Stage 坐标里的方向。
 *
 * ## 为什么需要它
 *
 * 窗外星空是**真实赤道坐标**的一层球：星点、银河带贴图、深空天体都按
 * J2000 赤经赤纬摆。而"银心在哪"用的是银道坐标（l = 0, b = 0），
 * 两者相差一个绕北银极的旋转，不能靠平移或"大概朝那边"来凑。
 *
 * 换算结果有两个用途：
 * 1. **飞行初始朝向**：`navigation/adapter/SkyFlightRig` 用银心方向构造对准旋转，
 *    开局就能看到银河带横穿舷窗；
 * 2. **目标指示**：以后做"导航到某天体"时，按同一套函数算屏幕方向。
 *
 * ## 单位与坐标系
 *
 * 返回的是 Stage 坐标（原点在玩家脚下、+Y 向上、−Z 为正前方）里的**单位方向**，
 * 其中 +Y = 北天极、RA 0h → +X、RA 6h → −Z。
 * 这不是"天文惯例"，而是本项目星点 mesh 的摆放约定（见 `celestialDirection`）。
 */

/**
 * 银道坐标（银经 l、银纬 b）→ 天球单位方向（**Stage 坐标**）。
 *
 * 用的是标准银道—赤道变换（北银极 α = [NORTH_GALACTIC_POLE_RIGHT_ASCENSION_DEG]、
 * δ = [NORTH_GALACTIC_POLE_DECLINATION_DEG]，北天极的银经 =
 * [NORTH_CELESTIAL_POLE_GALACTIC_LONGITUDE_DEG]）。公式来自公开的天球坐标变换定义，
 * 不是从任何软件里逆出来的。
 *
 * 自检：`(l=0, b=0)` 应得到 RA ≈ 266.40°、Dec ≈ −28.94°（银心 / 人马 A*），
 * 见 [GalacticAimTest]。
 *
 * @param galacticLongitudeDeg 银经（度，0 = 指向银心）
 * @param galacticLatitudeDeg 银纬（度，+90 = 北银极）
 * @return 单位方向向量（Stage 坐标）
 */
fun galacticToEquatorialDirection(galacticLongitudeDeg: Float, galacticLatitudeDeg: Float): Vec3 {
    val longitude = Math.toRadians(galacticLongitudeDeg.toDouble())
    val latitude = Math.toRadians(galacticLatitudeDeg.toDouble())
    val poleDeclination = Math.toRadians(NORTH_GALACTIC_POLE_DECLINATION_DEG)
    val nodeLongitude = Math.toRadians(NORTH_CELESTIAL_POLE_GALACTIC_LONGITUDE_DEG)

    val cosLatitude = cos(latitude)
    val sinLatitude = sin(latitude)
    val sinPoleDeclination = sin(poleDeclination)
    val cosPoleDeclination = cos(poleDeclination)
    val deltaLongitude = nodeLongitude - longitude

    val sinDeclination =
        sinLatitude * sinPoleDeclination + cosLatitude * cosPoleDeclination * cos(deltaLongitude)
    val declinationDeg =
        Math.toDegrees(kotlin.math.asin(sinDeclination.coerceIn(-1.0, 1.0)))

    // 赤经 = 北银极赤经 + atan2(分子, 分母)，见变换公式
    val numerator = cosLatitude * sin(deltaLongitude)
    val denominator =
        sinLatitude * cosPoleDeclination - cosLatitude * sinPoleDeclination * cos(deltaLongitude)
    val rawRightAscensionDeg =
        NORTH_GALACTIC_POLE_RIGHT_ASCENSION_DEG + Math.toDegrees(atan2(numerator, denominator))
    val rightAscensionDeg = ((rawRightAscensionDeg % 360.0) + 360.0) % 360.0

    // `celestialDirection` 属于星点 mesh 的适配层（返回 SDK 类型），这里转成本项目的 Vec3
    return celestialDirection(
        raHours = (rightAscensionDeg / HOURS_TO_DEGREES).toFloat(),
        decDegrees = declinationDeg.toFloat(),
    ).toVec3()
}

/**
 * 玩家眼睛位置的近似值（米，Stage 坐标）。
 *
 * Stage 原点在**玩家脚下**（Y 向上），所以眼睛取身高 1.6 m。
 * 只用于算"眼睛 → 窗心"的视线方向，不参与任何几何摆放，
 * 所以成年人的身高差异（±0.15 m）对结果没有可见影响。
 */
fun playerEyePositionM(): Vec3 = Vec3(0f, PLAYER_EYE_POSITION_HEIGHT_M, 0f)

/** 每 1 小时赤经等于 15°。 */
private const val HOURS_TO_DEGREES = 15.0

/** 北银极的赤经（度，J2000）。 */
private const val NORTH_GALACTIC_POLE_RIGHT_ASCENSION_DEG = 192.85948

/** 北银极的赤纬（度，J2000）。 */
private const val NORTH_GALACTIC_POLE_DECLINATION_DEG = 27.12825

/** 北天极的银经（度）：银道—赤道变换的第三个常数。 */
private const val NORTH_CELESTIAL_POLE_GALACTIC_LONGITUDE_DEG = 122.93192

/** 玩家眼睛离地高度（米）。Stage 原点在脚下，成人眼高取 1.6 m。 */
private const val PLAYER_EYE_POSITION_HEIGHT_M = 1.6f
