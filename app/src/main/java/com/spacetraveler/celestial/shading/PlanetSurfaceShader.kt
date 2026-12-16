// ─── 迁入来源（ADR-0021 阶段 A：纯函数落地）──────────────────────────────
// 原始实现：E:\pico\labs\pre_dev_celestial_lab（独立仓库，**不**并入本仓库）
//   提交：e56fa02e68c17250faf8c6378f32d4488e4d6928（2026-11-13）
//   原文件：src/main/kotlin/com/spacetraveler/predev/celestial/planet/PlanetSurfaceShader.kt
// 迁入方式：手工拷贝 + 包名与类型名改写（子项目的双精度 Vec3 → 父项目 com.spacetraveler.math.DoubleVec3）；
//   除类型名外公式与参数逐字一致。**外观参数与公式不要在这里调**，否则与子项目的参考出图失去对照价值。
//
// 2026-11-16 增加零分配入口 [PlanetSurfaceShader.sampleInto]（ADR-0021 阶段 B 直接替换时所需）：
//   公式、参数、运算顺序与 `sample` 完全一致，只是把「返回一个新 LinearColor」改成「写进调用方容器」。
//   实测依据：T2 曲壳带一帧 7,552 纹素，每纹素分配一个颜色对象约 1 MB/帧（`SurfaceViewAllocationTest`）。
//   这一改动应上推回子项目；上推前父项目与子项目的 `sample` 数值仍然逐位一致。
// 算法来源：子项目内自研（值噪声 / 黑体色 / 轨道力学 / 环光学均为公开教科书做法），
//   太阳系数值来自 JPL Table 1 等公开数据；按 `algorithm-provenance.mdc` 第 0–3 档，无第三方许可负担。
package com.spacetraveler.celestial.shading

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.SurfaceKind
import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.celestial.color.MutableLinearColor
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.smoothstep
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/**
 * 与几何无关的**程序化表面配色**。
 *
 * 输入是"天体本地坐标系里的单位法向"，输出是反照率颜色与"是否水面"。
 * 光照、阴影、大气边缘光、镜面高光由调用方负责（父项目是 `SurfaceColorizer`）——
 * 这样同一个配方既能用于整颗球的顶点色，也能用于曲壳带的逐纹素光栅。
 *
 * ## 两个入口
 *
 * | 入口 | 分配 | 用在哪 |
 * | --- | --- | --- |
 * | [sample] | 每调用一次一个结果对象 | 顶点色、测试、冷路径 |
 * | [sampleInto] | **零**（除调用方自备的 [SurfaceScratch]） | 光栅热循环（T2 逐纹素） |
 *
 * 两条入口共用同一份公式实现，所以不会出现"顶点一套、近景一套"。
 */
object PlanetSurfaceShader {

    /** 表面着色结果：颜色 + 是否水面（决定要不要镜面高光）。 */
    data class SurfaceSample(
        /** 反照率颜色（线性光，通常 0–1）。 */
        val color: LinearColor,
        /** 是否水面；只有岩石行星的海洋会返回 true。 */
        val isWater: Boolean,
    )

    /**
     * 按天体类型分派表面配色（分配结果的版本）。
     *
     * @param appearance 外观配方（只读）。
     * @param noise 与 `appearance.seed` 绑定的确定性噪声。
     * @param normal 天体本地坐标系里的单位法向；极点方向由调用方的本体基决定。
     * @param detailFrequencyScale 噪声采样频率的**额外倍数**，默认 1.0（= 子项目的参考出图）。
     *   父项目在贴到云顶 / 地表时会把它放大：同一个公式在"整颗球"与"12 km 视场"两种尺度下
     *   都要有结构，否则近景是一片平涂（旧实现实测：R 通道 0 级差）。
     *   它只缩放**细节噪声**（及其域扭曲）的采样坐标，不改纬度、不改色板，
     *   所以大尺度形态与子项目一致。
     */
    fun sample(
        appearance: PlanetAppearance,
        noise: ValueNoise3,
        normal: DoubleVec3,
        detailFrequencyScale: Double = 1.0,
    ): SurfaceSample {
        val scratch = SurfaceScratch()
        sampleInto(appearance, noise, normal.x, normal.y, normal.z, detailFrequencyScale, scratch)
        return SurfaceSample(scratch.color.toLinearColor(), scratch.isWater)
    }

    /**
     * [sample] 的**零分配版本**：先把结果写进 [scratch] 的 `color`，水面标志写进 `isWater`。
     *
     * @param appearance 外观配方（只读）。
     * @param noise 与 `appearance.seed` 绑定的确定性噪声。
     * @param normalX 天体本地坐标系里的单位法向 X
     * @param normalY 单位法向 Y（纬度 / 极冠用）
     * @param normalZ 单位法向 Z
     * @param detailFrequencyScale 细节噪声的频率倍数（见 [sample]）
     * @param scratch 调用方持有的复用容器（着色器实例一个，单线程使用）
     */
    @Suppress("LongParameterList")
    fun sampleInto(
        appearance: PlanetAppearance,
        noise: ValueNoise3,
        normalX: Double,
        normalY: Double,
        normalZ: Double,
        detailFrequencyScale: Double,
        scratch: SurfaceScratch,
    ) {
        scratch.isWater = false
        when (appearance.kind) {
            SurfaceKind.ROCKY ->
                rockySurfaceInto(appearance, noise, normalX, normalY, normalZ, detailFrequencyScale, scratch)
            SurfaceKind.GAS ->
                gasSurfaceInto(appearance, noise, normalX, normalY, normalZ, detailFrequencyScale, scratch)
            SurfaceKind.ICE ->
                iceSurfaceInto(appearance, noise, normalX, normalY, normalZ, detailFrequencyScale, scratch)
        }
    }

    /** 岩石行星：大陆 / 海洋 / 极冠 / 云。 */
    private fun rockySurfaceInto(
        appearance: PlanetAppearance,
        noise: ValueNoise3,
        normalX: Double,
        normalY: Double,
        normalZ: Double,
        detailFrequencyScale: Double,
        scratch: SurfaceScratch,
    ) {
        val palette = appearance.palette
        val out = scratch.color
        // 域扭曲后的"大陆场"：扭曲让海岸线不呈球面噪声那种圆斑。
        noise.warpInto(
            normalX * appearance.continentScale,
            normalY * appearance.continentScale,
            normalZ * appearance.continentScale,
            appearance.continentWarp,
            1.0,
            scratch.warp,
        )
        val continents = noise.fbm(scratch.warp[0], scratch.warp[1], scratch.warp[2], octaves = 6)
        val detail =
            noise.fbm(
                normalX * 7.3 * detailFrequencyScale,
                normalY * 7.3 * detailFrequencyScale,
                normalZ * 7.3 * detailFrequencyScale,
                octaves = 5,
            )
        val mountains =
            noise.ridged(
                normalX * 5.1 * detailFrequencyScale,
                normalY * 5.1 * detailFrequencyScale,
                normalZ * 5.1 * detailFrequencyScale,
                octaves = 4,
            )

        var height = continents * 0.78 + detail * 0.16
        height -= (1.0 - detail) * 0.04
        // 极冠：|y| 大时并入白色。
        val polar = smoothstep(0.70, 0.93, abs(normalY))

        scratch.relief = max(height, appearance.seaLevel)
        val isWater = height < appearance.seaLevel
        if (isWater) {
            val depth = ((appearance.seaLevel - height) / max(1e-6, appearance.seaLevel)).coerceIn(0.0, 1.0)
            mixInto(out, palette[0], palette[1], 1.0 - depth)
        } else {
            val elevation =
                ((height - appearance.seaLevel) / max(1e-6, 1.0 - appearance.seaLevel)).coerceIn(0.0, 1.0)
            val ridge = mountains * appearance.ridgeStrength
            // 低地 → 高地 → 峰顶三段；山脊让高地更"硬"。
            if (elevation < 0.55) {
                mixInto(out, palette[2], palette[3], elevation / 0.55)
            } else {
                mixInto(out, palette[3], palette[4], ((elevation - 0.55) / 0.45).coerceIn(0.0, 1.0))
            }
            out.mixToward(palette[4], (ridge * 0.55).coerceIn(0.0, 1.0))
        }

        // 极冠覆盖（把海也压成冰盖）。
        out.mixToward(palette[4], polar * 0.92)

        // 云层：独立频率的噪声。`cloudCoverage` 是**云量**（0 = 无云、1 = 全云），
        // 于是"晴空阈值"必须取反 —— 早先直接拿云量当阈值，火星（0.07）反而近满云，
        // 与 T2 着色器的口径也不一致（2026-11-18）。
        // 阈值按纬度分区（`CloudLatitudeBands`）：赤道与中纬多云、副热带干，否则整颗
        // 行星是一层均匀云毯（用户 2026-11-26 反馈）。
        if (appearance.cloudCoverage > 0.001) {
            noise.warpInto(
                normalX * appearance.cloudScale,
                normalY * appearance.cloudScale,
                normalZ * appearance.cloudScale,
                0.6,
                1.0,
                scratch.warp,
            )
            val density = noise.fbm(scratch.warp[0], scratch.warp[1], scratch.warp[2], octaves = 6)
            val threshold = appearance.cloudClearThresholdAt(normalY)
            val clouds = smoothstep(threshold, threshold + 0.22, density)
            scratch.relief += clouds * 0.18
            out.mixToward(appearance.cloudColor, clouds * 0.72)
        }

        scratch.isWater = isWater && polar < 0.5
    }

    /** 气态巨行星：纬向带纹 + 湍流 + 涡旋，无固体表面。 */
    private fun gasSurfaceInto(
        appearance: PlanetAppearance,
        noise: ValueNoise3,
        normalX: Double,
        normalY: Double,
        normalZ: Double,
        detailFrequencyScale: Double,
        scratch: SurfaceScratch,
    ) {
        val out = scratch.color
        val palette = appearance.palette
        // 湍流：让带纹"流动"而不是水平直线。
        val turbulence =
            noise.fbm(
                normalX * 3.1 * detailFrequencyScale,
                normalY * 2.4 * detailFrequencyScale,
                normalZ * 3.1 * detailFrequencyScale,
                octaves = 5,
            ) - 0.5
        val latitude = normalY + turbulence * appearance.bandTurbulence * 0.16

        val band = (sin(latitude * appearance.bandFrequency * PI) * 0.5 + 0.5).coerceIn(0.0, 1.0)
        scratch.relief = band
        when {
            band < 0.35 -> mixInto(out, palette[0], palette[1], band / 0.35)
            band < 0.75 -> mixInto(out, palette[1], palette[2], (band - 0.35) / 0.40)
            else -> mixInto(out, palette[2], palette[1], (band - 0.75) / 0.25)
        }

        // 涡旋：噪声极值处一个偏暖的斑，模拟大红斑那类结构。
        if (appearance.stormStrength > 0.0) {
            val stormNoise =
                noise.fbm(
                    normalX * 4.6 * detailFrequencyScale + 13.1,
                    normalY * 9.2 * detailFrequencyScale,
                    normalZ * 4.6 * detailFrequencyScale,
                    octaves = 4,
                )
            val storm = smoothstep(0.62, 0.80, stormNoise) * appearance.stormStrength
            scratch.relief += storm * 0.2
            out.mixToward(palette[3], storm)
        }

        // 临边昏暗必须由渲染器按**真实视线**乘（全景与特写的相机不同），
        // 这里只返回反照率，否则全景里会把某个固定方向当成视线。
    }

    /** 冰质天体：冰壳 / 裂隙 / 极冠。 */
    private fun iceSurfaceInto(
        appearance: PlanetAppearance,
        noise: ValueNoise3,
        normalX: Double,
        normalY: Double,
        normalZ: Double,
        detailFrequencyScale: Double,
        scratch: SurfaceScratch,
    ) {
        val palette = appearance.palette
        val out = scratch.color
        noise.warpInto(
            normalX * appearance.continentScale,
            normalY * appearance.continentScale,
            normalZ * appearance.continentScale,
            appearance.continentWarp,
            1.0,
            scratch.warp,
        )
        val shell = noise.fbm(scratch.warp[0], scratch.warp[1], scratch.warp[2], octaves = 6)
        // 裂隙：脊状噪声的等值面 → 细长的线。
        val cracks =
            1.0 - abs(
                noise.ridged(
                    normalX * 9.4 * detailFrequencyScale,
                    normalY * 9.4 * detailFrequencyScale,
                    normalZ * 9.4 * detailFrequencyScale,
                    octaves = 5,
                ) * 2.0 - 1.0,
            )
        val height = shell * 0.82 + cracks * 0.18 * appearance.ridgeStrength
        scratch.relief = height

        when {
            height < appearance.seaLevel -> mixInto(out, palette[0], palette[1], height / appearance.seaLevel)
            height < 0.68 ->
                mixInto(out, palette[1], palette[2], (height - appearance.seaLevel) / (0.68 - appearance.seaLevel))
            height < 0.88 -> mixInto(out, palette[2], palette[3], (height - 0.68) / 0.20)
            else -> mixInto(out, palette[3], palette[4], (height - 0.88) / 0.12)
        }

        // 裂隙处露出更深的冰蓝色。
        out.mixToward(palette[0], smoothstep(0.55, 0.85, cracks) * 0.55)
        val polar = smoothstep(0.78, 0.96, abs(normalY))
        out.mixToward(palette[4], polar * 0.7)
    }

    /**
     * 两段色板之间插值后写入 [out]（零分配；与 `LinearColor.mix` 同定义、同钳位）。
     *
     * @param out 写入目标
     * @param from `t = 0` 的颜色
     * @param to `t = 1` 的颜色
     * @param t 插值比例（会被钳到 `[0,1]`）
     */
    private fun mixInto(out: MutableLinearColor, from: LinearColor, to: LinearColor, t: Double) {
        val clamped = t.coerceIn(0.0, 1.0)
        out.set(
            from.r + (to.r - from.r) * clamped,
            from.g + (to.g - from.g) * clamped,
            from.b + (to.b - from.b) * clamped,
        )
    }

    /*
     * `smoothstep` 已于 2026-12-05 迁到 `com.spacetraveler.math.Smoothstep`。
     */
}
