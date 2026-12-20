package com.spacetraveler.blackhole

/**
 * 黑洞贴图的**逐像素烘焙**（纯函数，零平台依赖）。
 *
 * 从 [BlackHoleImage] 取辐射度、从 [AccretionDiskLight] 取色温与频移，最后按
 * [BlackHoleImage.toDisplayByte] 做曝光 + sRGB 编码，产出可直接交给贴图 API 的
 * `ARGB_8888` 像素数组。
 *
 * ## 为什么单独成一层（而不是在适配层里边算边写位图）
 *
 * 一次 512² 烘焙在模拟器上实测 **≈ 5.6 s**（2026-11-25，`BLACKHOLE:` 日志）。
 * 放在帧循环里就是一帧卡 5.6 s —— 抵达动画会被硬生生冻住，违反"逐帧渐变"的要求。
 * 所以像素计算搬到**后台线程**（[com.spacetraveler.blackhole.adapter.BlackHoleLensBakeJob]），
 * 贴图由独占后台任务逐张创建，空间线程在整组可用后切换。
 *
 * 分层之后两边都能测：像素数组在 JVM 上断言（阴影区纯黑、有亮环、可复算），
 * 平台那一侧只负责搬运。
 *
 * ## 为什么拆成"几何 + 着色"两步（2026-11-26，吸积盘流转）
 *
 * 光线路径**与时间无关**，只有盘面花纹在动。所以：
 *
 * | 步骤 | 做什么 | 成本 | 何时 |
 * | --- | --- | --- | --- |
 * | [bakeGeometry] | 逐像素跑零测地线，存下 `(半径, 多普勒余弦, 方位角)` | 一次 ODE 全量（模拟器 ≈5.6 s @512²） | 抵达黑洞时一次 |
 * | [shade] | 按存下来的三个量重新着色（含时间项） | 一次 fBm 全量（几十到几百 ms） | 每个动画帧一次 |
 *
 * 每帧重跑 ODE 的方案在模拟器上要 5.6 s/帧，只能放弃；"只重新着色"让 6 帧动画
 * 的额外成本约等于一次 ODE 的量级（见 [com.spacetraveler.blackhole.BlackHoleGlowPaths]）。
 *
 * ## 取消
 *
 * 每个像素本来就要跑几百步 RK4，逐行检查取消标记足够及时（512 行 ≈ 11 ms/行）。
 * 换天体 / 关场景时调用方传 `isCancelled`，避免白烧 CPU。
 */
object BlackHoleLensPixels {
    /** 亚像素光路随六帧共用。只在光子环与不连续边缘保存额外命中。 */
    internal class Edge(val index: Int, val samples: FloatArray)


    /**
     * 一张贴图的**几何缓冲**：每个像素光线打中盘面时留下的三个量。
     *
     * 为什么用 `FloatArray` 而不是 `DoubleArray`：三张 384² 的 Float 数组约 1.7 MB，
     * 换成 Double 就是 3.4 MB；而 `1.19e-7` 的相对精度对贴图坐标绰绰有余。
     *
     * 未命中盘面（阴影 / 逃逸 / 打在盘外）的像素**三个量都是 0**，[shade] 直接写黑。
     */
    class GeometryBuffer internal constructor(
        /** 边长（纹素）。 */
        val sizePx: Int,
        /** 命中半径（史瓦西半径的倍数）；0 = 未命中。 */
        val hitRadiusRs: FloatArray,
        /** 命中点的 `β̂ · n̂_photon`（-1..1）；未命中时为 0。 */
        val orbitalCosine: FloatArray,
        /** 命中点的盘面方位角（弧度）；未命中时为 0。 */
        val azimuthRadians: FloatArray,
        internal val edges: List<Edge> = emptyList(),
    ) {
        /** 像素总数。 */
        val pixelCount: Int get() = sizePx * sizePx

        /** 打中盘面的像素数（用来算命中率，日志与预算核对用）。 */
        fun hitCount(): Int = hitRadiusRs.count { it > 0f }
    }

    /**
     * 只跑**零测地线**，产出几何缓冲（不含任何颜色 / 时间）。
     *
     * @param sizePx 边长（纹素）
     * @param inclinationDegrees 盘面倾角（度）
     * @param isCancelled 每行开始时询问一次；返回 `true` 就放弃并返回 `null`
     * @return 几何缓冲；被取消时返回 `null`
     */
    fun bakeGeometry(
        sizePx: Int,
        inclinationDegrees: Double = BlackHoleGlowPaths.BAKED_INCLINATION_DEGREES,
        isCancelled: () -> Boolean = { false },
    ): GeometryBuffer? {
        require(sizePx >= MIN_TEXTURE_SIZE_PX) { "黑洞贴图至少 $MIN_TEXTURE_SIZE_PX 像素：$sizePx" }
        val camera = BlackHoleImage.Camera(inclinationDegrees)
        val path = SchwarzschildLens.RayPath()
        val pixelCount = sizePx * sizePx
        val hitRadius = FloatArray(pixelCount)
        val orbitalCosine = FloatArray(pixelCount)
        val azimuth = FloatArray(pixelCount)
        val center = (sizePx - 1) * 0.5
        val invCenter = 1.0 / center
        for (row in 0 until sizePx) {
            if (isCancelled()) return null
            // 第 0 行 = 像平面 y=+1（板的上边），见 [bake] 的返回值说明
            val normalizedY = -(row - center) * invCenter
            val rowOffset = row * sizePx
            for (column in 0 until sizePx) {
                val normalizedX = (column - center) * invCenter
                if (!BlackHoleImage.traceAt(normalizedX, normalizedY, camera, path)) continue
                val index = rowOffset + column
                hitRadius[index] = path.hitRadiusRs.toFloat()
                orbitalCosine[index] = path.hitOrbitalCosine.toFloat()
                azimuth[index] = path.hitAzimuthRadians.toFloat()
            }
        }
        val edges = ArrayList<Edge>()
        val ring = center * BlackHoleImage.SHADOW_RATIO_IN_IMAGE
        for (row in 1 until sizePx - 1) {
            if (isCancelled()) return null
            for (column in 1 until sizePx - 1) {
                val i = row * sizePx + column
                val dx = column - center
                val dy = center - row
                val r2 = dx * dx + dy * dy
                val hit = hitRadius[i] > 0f
                if (kotlin.math.abs(r2 - ring * ring) > 4 * ring &&
                    (hitRadius[i - 1] > 0f) == hit && (hitRadius[i + 1] > 0f) == hit &&
                    (hitRadius[i - sizePx] > 0f) == hit && (hitRadius[i + sizePx] > 0f) == hit
                ) continue
                val samples = FloatArray(12)
                repeat(4) { s ->
                    val u = (dx + if (s % 2 == 0) -0.25 else 0.25) * invCenter
                    val v = (dy + if (s < 2) -0.25 else 0.25) * invCenter
                    if (BlackHoleImage.traceAt(u, v, camera, path)) {
                        samples[3 * s] = path.hitRadiusRs.toFloat()
                        samples[3 * s + 1] = path.hitOrbitalCosine.toFloat()
                        samples[3 * s + 2] = path.hitAzimuthRadians.toFloat()
                    }
                }
                edges += Edge(i, samples)
            }
        }
        return GeometryBuffer(sizePx, hitRadius, orbitalCosine, azimuth, edges)
    }

    /**
     * 按几何缓冲 + 时间**重新着色**一帧（不做光线追踪）。
     *
     * @param geometry [bakeGeometry] 的产物
     * @param seed 盘面湍流种子
     * @param timeRs 动画时间（`R_s/c`；0 = 静态帧，与历史基线逐位相同）
     * @param exposure 色调映射曝光
     * @param isCancelled 每行开始时询问一次；返回 `true` 就放弃并返回 `null`
     * @return `sizePx × sizePx` 的 ARGB 像素；被取消时返回 `null`
     */
    fun shade(
        geometry: GeometryBuffer,
        seed: Long,
        timeRs: Double = 0.0,
        exposure: Double = BlackHoleImage.DEFAULT_EXPOSURE,
        isCancelled: () -> Boolean = { false },
    ): IntArray? {
        val sizePx = geometry.sizePx
        val pixels = IntArray(geometry.pixelCount)
        val radiance = HdrRgb()
        fun shadeRay(radius: Float, orbital: Float, azimuth: Float): Int {
            if (radius <= 0f) return 0
            AccretionDiskLight.radiance(
                radiusRs = radius.toDouble(), orbitalCosine = orbital.toDouble(),
                azimuthRadians = azimuth.toDouble(), seed = seed, out = radiance, timeRs = timeRs,
            )
            val red = BlackHoleImage.toDisplayByte(radiance.red, exposure)
            val green = BlackHoleImage.toDisplayByte(radiance.green, exposure)
            val blue = BlackHoleImage.toDisplayByte(radiance.blue, exposure)
            return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        }
        var edgeIndex = 0
        for (row in 0 until sizePx) {
            if (isCancelled()) return null
            val rowOffset = row * sizePx
            for (column in 0 until sizePx) {
                val index = rowOffset + column
                val edge = geometry.edges.getOrNull(edgeIndex)
                if (edge?.index != index) {
                    pixels[index] = shadeRay(geometry.hitRadiusRs[index], geometry.orbitalCosine[index],
                        geometry.azimuthRadians[index])
                    continue
                }
                edgeIndex++
                var red = 0
                var green = 0
                var blue = 0
                val rays = edge.samples
                for (j in 0..9 step 3) {
                    val rgb = shadeRay(rays[j], rays[j + 1], rays[j + 2])
                    red += (rgb ushr 16) and 255
                    green += (rgb ushr 8) and 255
                    blue += rgb and 255
                }
                // ADD 层用 RGB 表达覆盖率。未命中部分贡献零，不能只除以命中的光线数。
                if (red + green + blue > 0) {
                    pixels[index] = (255 shl 24) or (((red + 2) / 4) shl 16) or
                        (((green + 2) / 4) shl 8) or ((blue + 2) / 4)
                }
            }
        }
        return pixels
    }

    /**
     * 烘一张**静态**贴图的像素数组（= [bakeGeometry] 之后 [shade] 在 `timeRs = 0`）。
     *
     * 保留这个入口是为了：单测 / 预览工具的调用方式不变，输出的像素与
     * "引入几何缓冲之前"逐位相同（时间项默认 0）。
     *
     * @param sizePx 边长（纹素）
     * @param seed 盘面湍流种子（由天体名派生）
     * @param inclinationDegrees 盘面倾角（度）
     * @param exposure 色调映射曝光
     * @param isCancelled 每行开始时询问一次；返回 `true` 就放弃并返回 `null`
     * @return `sizePx × sizePx` 的 ARGB 像素（行优先，第 0 行是**像平面上边**，
     *   与本项目的位图约定一致，见 `createBlackHoleLensTexture`）；
     *   被取消时返回 `null`
     */
    fun bake(
        sizePx: Int,
        seed: Long,
        inclinationDegrees: Double = BlackHoleGlowPaths.BAKED_INCLINATION_DEGREES,
        exposure: Double = BlackHoleImage.DEFAULT_EXPOSURE,
        isCancelled: () -> Boolean = { false },
    ): IntArray? {
        val geometry =
            bakeGeometry(
                sizePx = sizePx,
                inclinationDegrees = inclinationDegrees,
                isCancelled = isCancelled,
            ) ?: return null
        return shade(
            geometry = geometry,
            seed = seed,
            timeRs = 0.0,
            exposure = exposure,
            isCancelled = isCancelled,
        )
    }

    /**
     * 贴图的最小边长（纹素）。
     *
     * 64² 时阴影只有 0.28×32 ≈ 9 像素、光子环不到 1 像素，画出来是一个"糊掉的亮点"。
     * 128 是"能看出环形结构"的下限，再小就没有意义了。
     */
    private const val MIN_TEXTURE_SIZE_PX = 128
}
