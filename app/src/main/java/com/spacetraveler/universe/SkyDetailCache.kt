package com.spacetraveler.universe

/**
 * 缓存底图已有的整数合成结果。星点单独绘制，摄影全景不经过这里。
 * 星系配方、积分器、噪声、星云、调色或投影算法变化时递增版本。
 */
internal object SkyDetailCache {
    private const val VERSION = "sky:1/argb/equirect"
    private const val WIDTH = DETAIL_MAX_WIDTH_PX
    private const val HEIGHT = WIDTH / 2
    const val COUNT = WIDTH * HEIGHT

    fun key(order: GalaxySkyBakeOrder, envelopeWidth: Int, envelopeHeight: Int): String {
        val p = order.parameters
        return "$VERSION|${order.key}|${SkyNebula.seedOf(order.galaxyId)}|" +
            "${p.poleTiltDegrees}|${p.poleRollDegrees}|${p.marchSteps}|${p.diffuseGain}|" +
            "${p.dustOpacityScale}|${p.bandContrastGamma}|${p.minimumTransmission}|" +
            "${p.deepSpaceColor.r}|${p.deepSpaceColor.g}|${p.deepSpaceColor.b}|" +
            "${envelopeWidth}x$envelopeHeight|${WIDTH}x$HEIGHT|${GALAXY_SKY_TEXTURE_WIDTH_PX}x$GALAXY_SKY_TEXTURE_HEIGHT_PX"
    }

    fun render(
        order: GalaxySkyBakeOrder,
        envelopeWidth: Int,
        envelopeHeight: Int,
        buffers: SkyBakeBuffers,
        report: (String) -> Unit,
        obtain: (String, () -> IntArray) -> IntArray,
    ): IntArray {
        val key = key(order, envelopeWidth, envelopeHeight)
        val detail = obtain(key) {
            val pixels = renderGalaxySkyPixels(
                InteriorSkyRadianceSource.of(order.galaxyId, order.parameters),
                WIDTH, HEIGHT, envelopeWidth, envelopeHeight, SkyNebula.seedOf(order.galaxyId),
                report = report, buffers = buffers,
            )
            // 后台写盘可能跨越下一张天图，切断与工作区的别名。
            if (pixels === buffers.detail) pixels.copyOf() else pixels
        }
        require(detail.size == COUNT)
        val w = GALAXY_SKY_TEXTURE_WIDTH_PX
        val h = GALAXY_SKY_TEXTURE_HEIGHT_PX
        return if (w == WIDTH * 2 && h == HEIGHT * 2) {
            upscaleDouble(detail, WIDTH, HEIGHT, buffers.pixels)
        } else {
            upscaleBilinearArgb(detail, WIDTH, HEIGHT, w, h)
        }
    }
}
