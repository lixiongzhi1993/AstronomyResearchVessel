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
 * 帧线程只做 `Bitmap.setPixels` + `TextureResource.create`。
 *
 * 分层之后两边都能测：像素数组在 JVM 上断言（阴影区纯黑、有亮环、可复算），
 * 平台那一侧只负责搬运。
 *
 * ## 取消
 *
 * 每个像素本来就要跑几百步 RK4，逐行检查取消标记足够及时（512 行 ≈ 11 ms/行）。
 * 换天体 / 关场景时调用方传 `isCancelled`，避免白烧 5 s CPU。
 */
object BlackHoleLensPixels {

    /**
     * 烘一张贴图的像素数组。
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
        require(sizePx >= MIN_TEXTURE_SIZE_PX) { "黑洞贴图至少 $MIN_TEXTURE_SIZE_PX 像素：$sizePx" }
        val camera = BlackHoleImage.Camera(inclinationDegrees)
        // 三个复用实例：逐像素新建对象会在 26 万次循环里制造几十万个短命对象（GC 抖动）
        val path = SchwarzschildLens.RayPath()
        val radiance = HdrRgb()
        val pixels = IntArray(sizePx * sizePx)
        val center = (sizePx - 1) * 0.5
        val invCenter = 1.0 / center
        for (row in 0 until sizePx) {
            if (isCancelled()) return null
            // 第 0 行 = 像平面 y=+1（板的上边），见返回值说明
            val normalizedY = -(row - center) * invCenter
            val rowOffset = row * sizePx
            for (column in 0 until sizePx) {
                val normalizedX = (column - center) * invCenter
                BlackHoleImage.radianceAt(
                    normalizedX = normalizedX,
                    normalizedY = normalizedY,
                    camera = camera,
                    seed = seed,
                    path = path,
                    out = radiance,
                )
                val red = BlackHoleImage.toDisplayByte(radiance.red, exposure)
                val green = BlackHoleImage.toDisplayByte(radiance.green, exposure)
                val blue = BlackHoleImage.toDisplayByte(radiance.blue, exposure)
                pixels[rowOffset + column] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
        return pixels
    }

    /**
     * 贴图的最小边长（纹素）。
     *
     * 64² 时阴影只有 0.28×32 ≈ 9 像素、光子环不到 1 像素，画出来是一个"糊掉的亮点"。
     * 128 是"能看出环形结构"的下限，再小就没有意义了。
     */
    private const val MIN_TEXTURE_SIZE_PX = 128
}
