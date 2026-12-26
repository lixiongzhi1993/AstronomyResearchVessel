package com.spacetraveler.surface

import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.celestial.shading.PlanetSurfaceShader
import com.spacetraveler.celestial.shading.SurfaceScratch
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceStyle
import com.spacetraveler.skin.EarthDiscBake
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * 星图与离线高清图共用的球面反照率。只按单位方向采样，投影、分块和线程数不参与分型。
 * 每个工作线程各持一份输出暂存，不能跨线程共享。实时贴图限频，高清烘焙保留十层地貌。
 */
class PlanetTextureSampler(body: BodyScale, kind: PlanetSurfaceKind, private val hd: Boolean) {
    private val appearance = PlanetAppearanceSource.appearanceOf(kind, body)
    private val field = if (kind == PlanetSurfaceKind.ROCKY) TerrainHeightField.forBody(body) else null
    private val ground = field?.let { RockyAlbedo(body, appearance, if (hd) 10 else 4) }
    private val noise = ValueNoise3(appearance.seed)
    private val scratch = SurfaceScratch()
    private val color = MutableLinearRgb()
    private val style = body.surface?.style
    private val stormX = (noise.value(1.3, 5.6, 2.1) - 0.5) * 0.94

    /** 全球图和球冠不预烘光照。星图在写入 sRGB 前叠加缩略球光照。 */
    fun rgb(x: Double, y: Double, z: Double, light: Double): Int {
        sampleInto(x, y, z, color)
        color.scale(light.toFloat())
        return (EarthDiscBake.srgbByteOf(color.red) shl 16) or
            (EarthDiscBake.srgbByteOf(color.green) shl 8) or EarthDiscBake.srgbByteOf(color.blue)
    }

    /** 体固坐标上的线性反照率。暗斑或巨涡先扭曲局部云带，再叠层云丝。 */
    internal fun sampleInto(x: Double, y: Double, z: Double, out: MutableLinearRgb) {
        if (field != null && ground != null) {
            ground.sampleOrbitalInto(field, x, y, z, out)
            return
        }
        var u = x
        var v = y
        var eye = 0.0
        if (z > 0.0 && (style == SurfaceStyle.G2 || style == SurfaceStyle.G4)) {
            val dx = (x - stormX) * 4.5
            val dy = (y + 0.32) * 9.0
            val distance = dx * dx + dy * dy
            val angle = 3.9 * exp(-distance * 0.86)
            u = stormX + (dx * cos(angle) - dy * sin(angle)) / 4.5
            v = -0.32 + (dy * cos(angle) + dx * sin(angle)) / 9.0
            eye = exp(-distance * 2.5)
        }
        PlanetSurfaceShader.sampleInto(appearance, noise, u, v, z, 1.0, scratch)
        if (eye > 0.0) {
            val dark = if (style == SurfaceStyle.G2) appearance.palette[3] else appearance.palette[0]
            scratch.color.mixToward(dark, eye)
        }
        val c = scratch.color
        PlanetAppearanceSource.writeLinearColor(out, c.r, c.g, c.b)
        if (hd) {
            val shear = noise.fbm(11 * u, 14 * v, 11 * z, octaves = 4)
            val wisps = noise.fbm(39 * u + shear, 124 * v + 5 * shear, 39 * z, octaves = 6, gain = 0.76)
            out.scale((0.5 + wisps).toFloat())
        }
    }
}
