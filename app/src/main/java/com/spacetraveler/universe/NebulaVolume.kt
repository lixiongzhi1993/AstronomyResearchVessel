package com.spacetraveler.universe

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * 异星系的近景发光气体与尘埃。沿球面方向在三维场内从近到远积分，结果一次性烘进天图。
 * 坐标为无量纲的渲染距离。参考 PBRT 4e §11.2 的分段透射率，参数不代表实测光深。
 */
internal object NebulaVolume {
    // 两个固定星系与 48 步参考比较，盘面中心 1280 × 396 区域的通道绝对误差 p99 为 1/255。
    const val STEPS = 12

    /** 仅程序化的异星系使用。母星系的参考全景及其离线叠加图保持原样。 */
    fun enabled(seed: Long, band: SkyNebulaBand): Boolean =
        band === SkyNebulaBand.GALACTIC && seed != 0L && seed != homeSeed

    private val homeSeed = SkyNebula.seedOf(HomeGalaxy.ID)

    /**
     * 返回沿视线的透射率。原有远景云在气体后方，前景尘埃同时衰减它和远处盘面。
     * 前向合成按 T · (1 − exp(−τ)) 累积源项，独立的几何星核不参与这次烘焙。
     */
    fun integrate(
        grid: SkyNebulaOverlay.NebulaColorGrid,
        index: Int,
        x: Float,
        y: Float,
        z: Float,
        weight: Float,
        steps: Int,
    ): Float {
        // 附加云团集中在盘面两侧，平滑归零。略宽于远景带，保留高纬暗空。
        val envelope = (1f - ramp(0.26f, 0.56f, abs(z))) * sqrt(weight)
        if (envelope == 0f) return 1f
        val seed = grid.seed xor 0x514B37E9L
        // 用球面三维坐标作扰动，经度首尾自然相接。各采样层共享扰动，避免丝状结构被平均掉。
        val warp = SkyNebula.valueNoise(x * 4f, y * 4f, z * 4f, seed) - 0.5f
        // 旋转正交基，避免视线朝向核球时晶格轴和画面水平线重合。
        val dx = (2f * x - 2f * y + z) / 3f + 0.105f * warp
        val dy = (x + 2f * y + 2f * z) / 3f - 0.135f * warp
        val dz = (-2f * x - y + 2f * z) / 3f + 0.09f * warp
        val step = 1f / steps
        var transmittance = 1f
        var emission = 0f
        var litEdge = 0f
        for (i in 0 until steps) {
            val depth = 0.80f + 0.40f * ((i + 0.5f) * step)
            val px = dx * depth
            val py = dy * depth
            val pz = dz * depth
            val body = SkyNebula.valueNoise(px * 8.3f, py * 8.3f, pz * 8.3f, seed + 131)
            if (body < 0.42f) continue
            val detail = SkyNebula.valueNoise(px * 21f, py * 21f, pz * 21f, seed + 317)
            val gas = ramp(0.605f, 0.89f, body + 0.31f * (detail - 0.5f))
            val dust = ramp(0.42f, 0.70f, body) * (1f - ramp(0.01f, 0.16f, abs(detail - 0.43f)))
            val extinction = 0.24f * gas + 0.42f * dust
            if (extinction <= 0f) continue
            val segment = exp(-extinction * envelope * step)
            // 受照气体在尘带旁形成窄亮边，给弥散云保留内部的明暗起伏。
            val rim = 1f - ramp(0.01f, 0.14f, abs(detail - 0.64f))
            val light = transmittance * (1f - segment) * gas * gas / extinction
            emission += light * (1f + 1.15f * rim)
            litEdge += light * rim
            transmittance *= segment
        }
        // 远云与前景共享局部色场。保留远云的谱色和遮挡，亮部一起软压缩，避免重叠泛白。
        val farR = grid.red[index] * transmittance
        val farG = grid.green[index] * transmittance
        val farB = grid.blue[index] * transmittance
        val far = maxOf(farR, farG, farB)
        if (far + emission > 0f) {
            // 借鉴 SkyboxEditor 的独立色相场和双色受光边缘，改为球面连续采样。
            // 低频决定整片云的色系，较细的场和沿途可见亮边决定同一朵云内的变色。
            val field = SkyNebula.valueNoise(dx * 3.6f, dy * 3.6f, dz * 3.6f, seed + 541)
            val hue = SkyNebula.valueNoise(dx * 12f, dy * 12f, dz * 12f, seed + 997)
            val edge = ramp(0.23f, 0.81f, hue + 1.8f * litEdge - 0.12f)
            val cool = ramp(0.32f, 0.57f, field)
            val teal = ramp(0.55f, 0.75f, field)
            // 暖云由莓红到珊瑚，冷云由蓝紫到冰蓝，青色只留给局部受光区域。
            val red = 1f - cool * (0.49f + 0.29f * edge) - 0.10f * teal
            val green = 0.17f + 0.22f * edge + cool * (0.10f + 0.18f * edge) + 0.31f * teal
            val blue = 1f - (1f - cool) * (0.30f + 0.41f * edge)
            val strength = emission * (0.15f + 0.12f * emission) + far * 0.72f
            val gain = 0.98f / (1f + 1.6f * (strength + far * 0.28f))
            grid.red[index] = (red * strength + farR * 0.28f) * gain
            grid.green[index] = (green * strength + farG * 0.28f) * gain
            grid.blue[index] = (blue * strength + farB * 0.28f) * gain
        }
        return transmittance
    }

    /**
     * 仅在异星系天图烘焙时调用。先扣去未分辨星光的灰底，暗场留深蓝，盘面从靛蓝
     * 过渡到淡紫和暖核。保留辐射源的通道比例，给前方发光气体与独立星点预留亮度。
     */
    fun diskArgb(level: Float, red: Float, green: Float, blue: Float): Int {
        val light = (level - 0.050f).coerceAtLeast(0f) * 150f
        val inner = ramp(0.22f, 0.68f, level)
        val core = ramp(0.48f, 0.92f, level)
        val r = 3 + (red * light * (0.45f + 0.56f * inner)).toInt()
        val g = 4 + (green * light * (0.52f + 0.36f * core)).toInt()
        val b = 10 + (blue * light * (1.05f - 0.29f * core)).toInt()
        return (255 shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun ramp(low: Float, high: Float, value: Float): Float {
        val t = ((value - low) / (high - low)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
