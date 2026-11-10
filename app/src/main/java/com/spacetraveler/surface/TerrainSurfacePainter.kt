package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.MutableVec3
import kotlin.math.sqrt

/**
 * T2 曲壳带的**岩质 / 冰质天体**着色器：把一个命中点变成"那里长什么样"。
 *
 * ## 与 T1（`SphereProxy`）的关系
 *
 * 同一个高度场、同一套 `SurfaceColorizer`、同一个光照约定 —— 换的只是**采样密度**。
 * T1 的顶点间距约 4.3°，采不到山脉层（0.18° 的特征），所以只能取大陆层；
 * T2 的纹素地距可以小到几十米，这时才把山脉与山脊层放回来。
 *
 * ## 近景细节 / 天空（2026-11-03 起走开源移植，禁止自研替代）
 *
 * | 能力 | 实现 | 来源 |
 * | --- | --- | --- |
 * | 近景 albedo | [NearSurfaceDetail] | FastNoiseLite MIT（ADR-0002） |
 * | 天空 + 太阳盘 + 云 | [AtmosphericSky] | Nishita 相位 + opengl_sky MIT |
 *
 * @param body 天体尺度（半径 / 大气 / 种子）
 * @param field 高度场（高度与法线的唯一来源）
 * @param toBodyX 投影坐标 → 天体坐标的行向量（投影坐标 = **天球坐标**）
 * @param toBodyY 同上，天体 Y
 * @param toBodyZ 同上，天体 Z
 * @param sunDirectionBody 指向主星的方向（天体坐标系，单位）
 * @param centerDirectionUnit 眼睛 → 天体中心的单位方向（**天球坐标**）
 * @param eyeDistanceM 眼睛到天体中心的距离（米）
 */
class TerrainSurfacePainter(
    private val body: BodyScale,
    private val field: TerrainHeightField,
    private val toBodyX: DoubleVec3,
    private val toBodyY: DoubleVec3,
    private val toBodyZ: DoubleVec3,
    private val sunDirectionBody: DoubleVec3,
    override val centerDirectionUnit: DoubleVec3,
    override val eyeDistanceM: Double,
) : SurfaceViewPainter {

    /** 半径直接取 [BodyScale]：整个项目里"这是多大一颗球"只有这一个来源。 */
    override val radiusM: Double get() = body.radiusM

    /** 细节法线的复用容器（逐纹素复用；本类只被光栅循环在单线程里调用）。 */
    private val normalScratch = MutableVec3()

    /** 底色的复用容器（同上）。 */
    private val biomeScratch = MutableLinearRgb()

    /**
     * FastNoiseLite 近景细节（按天体种子建一次；热循环里只调 [NearSurfaceDetail.albedoMultiplier]）。
     */
    private val nearDetail = NearSurfaceDetail(body.seed)

    override fun colorInto(sample: SurfaceSample, out: MutableLinearRgb) {
        val dx = sample.normalX * toBodyX.x + sample.normalY * toBodyX.y + sample.normalZ * toBodyX.z
        val dy = sample.normalX * toBodyY.x + sample.normalY * toBodyY.y + sample.normalZ * toBodyY.z
        val dz = sample.normalX * toBodyZ.x + sample.normalY * toBodyZ.y + sample.normalZ * toBodyZ.z
        val heightM = field.heightForTexelM(dx, dy, dz, sample.texelGroundM)
        val detailWeight = field.detailWeightForTexel(sample.texelGroundM)
        var normalX = dx
        var normalY = dy
        var normalZ = dz
        if (detailWeight > 0.0) {
            field.normalAtInto(dx, dy, dz, body.radiusM, normalScratch)
            val fraction = detailWeight.coerceIn(0.0, 1.0)
            val mixedX = dx + (normalScratch.x - dx) * fraction
            val mixedY = dy + (normalScratch.y - dy) * fraction
            val mixedZ = dz + (normalScratch.z - dz) * fraction
            val mixedLength = sqrt(mixedX * mixedX + mixedY * mixedY + mixedZ * mixedZ)
            if (mixedLength < NORMAL_ZERO_LENGTH_EPSILON) {
                normalX = 0.0
                normalY = 0.0
                normalZ = 0.0
            } else {
                normalX = mixedX / mixedLength
                normalY = mixedY / mixedLength
                normalZ = mixedZ / mixedLength
            }
        }
        SurfaceColorizer.biomeColorInto(
            heightRatio = heightM / field.amplitudeM,
            hasAtmosphere = body.hasAtmosphere,
            out = biomeScratch,
        )
        // FastNoiseLite 域扭曲 ridged：只改颜色，不动高度（碰撞/地平线仍只看高度场）
        val texture =
            nearDetail.albedoMultiplier(
                directionX = dx,
                directionY = dy,
                directionZ = dz,
                radiusM = body.radiusM,
                texelGroundM = sample.texelGroundM,
            )
        biomeScratch.red = (biomeScratch.red * texture).coerceIn(0f, 1f)
        biomeScratch.green = (biomeScratch.green * texture).coerceIn(0f, 1f)
        biomeScratch.blue = (biomeScratch.blue * texture).coerceIn(0f, 1f)
        SurfaceColorizer.shadeInto(
            biome = biomeScratch,
            normalX = normalX,
            normalY = normalY,
            normalZ = normalZ,
            sunX = sunDirectionBody.x,
            sunY = sunDirectionBody.y,
            sunZ = sunDirectionBody.z,
            distanceM = 0.0,
            viewDistanceM = 0.0,
            hasAtmosphere = body.hasAtmosphere,
            out = out,
        )
    }

    /**
     * 地平线以上：有大气 → [AtmosphericSky]（太阳盘 + 散射 + 云）；无大气 → 透明。
     */
    override fun skyColorInto(
        rayX: Double,
        rayY: Double,
        rayZ: Double,
        out: MutableLinearRgb,
    ): Boolean {
        if (!body.hasAtmosphere) return false
        val centerBodyX =
            centerDirectionUnit.x * toBodyX.x + centerDirectionUnit.y * toBodyX.y +
                centerDirectionUnit.z * toBodyX.z
        val centerBodyY =
            centerDirectionUnit.x * toBodyY.x + centerDirectionUnit.y * toBodyY.y +
                centerDirectionUnit.z * toBodyY.z
        val centerBodyZ =
            centerDirectionUnit.x * toBodyZ.x + centerDirectionUnit.y * toBodyZ.y +
                centerDirectionUnit.z * toBodyZ.z
        val rayBodyX = rayX * toBodyX.x + rayY * toBodyX.y + rayZ * toBodyX.z
        val rayBodyY = rayX * toBodyY.x + rayY * toBodyY.y + rayZ * toBodyZ.z
        val rayBodyZ = rayX * toBodyZ.x + rayY * toBodyZ.y + rayZ * toBodyZ.z
        // 天顶 = 背离球心
        val upX = -centerBodyX
        val upY = -centerBodyY
        val upZ = -centerBodyZ
        AtmosphericSky.sampleInto(
            viewX = rayBodyX,
            viewY = rayBodyY,
            viewZ = rayBodyZ,
            sunX = sunDirectionBody.x,
            sunY = sunDirectionBody.y,
            sunZ = sunDirectionBody.z,
            upX = upX,
            upY = upY,
            upZ = upZ,
            out = out,
        )
        return true
    }

    private companion object {
        private const val NORMAL_ZERO_LENGTH_EPSILON = 1e-12
    }
}
