package com.spacetraveler.galaxy

import kotlin.math.exp
import kotlin.math.sqrt

/**
 * 把「星系底盘贴片」与「星点 PSF」拼成**一张**图集（纯像素运算，无平台类型）。
 *
 * ## 为什么要拼成一张
 *
 * 星系模型 = 一张底盘面（弥散光 + 尘埃 + 核球，来自 [GalaxyBake]）+ 5–6 k 颗星点。
 * 平台的一次绘制只能挂**一个**贴图，而 `createWithMeshModel` 的主要成本是"调用次数"
 * 而不是顶点数（KB 06 §7.4.1），所以两类像素必须进同一张 `TextureResource`：
 * 底盘采样左方块、星点采样右方块，一个 mesh + 一个材质 + 一次建件。
 *
 * ## 布局
 *
 * ```
 * 列 0                p-1  p+gap        p+gap+s-1
 *  ┌──────────────────┬───┬───────────┐
 *  │   底盘（p × p）   │gap│ PSF（s²） │  行 0
 *  │   GalaxyPlate    │   │  径向衰减 │
 *  └──────────────────┴───┴───────────┘  行 p-1
 * ```
 *
 * `gap` 不是装饰：双线性采样在方块边缘会把隔壁像素带进来，底盘边缘会出现一条
 * 星点 PSF 的亮边（`DeepSkyAtlas` 踩过同一个坑）。留 2 像素后即使采样溢出半像素也落在透明区。
 *
 * ## UV 为什么向内缩半个纹素
 *
 * 与 [DeepSkyAtlas] 同一约定：四边形角点正好落在纹素边界上时，双线性会取到
 * 「方块外」的那一列/行。缩半个纹素之后角点落在**最外一个纹素的中心**，采到的
 * 就是本方块自己的像素。
 *
 * ## 为什么 PSF 用灰度而不是白色 + alpha
 *
 * 材质的混合是**加法**（`BlendingMode.ADD`），alpha 在加法混合里通常不参与，
 * 强度必须编码在 RGB 里（与 `StarPointMesh` 的星点同一约定）。
 * 灰度 + 顶点色相乘 ⇒ 每颗星的颜色由顶点色给、软边由 PSF 给。
 */
object GalaxyModelAtlas {

    /** PSF 方块边长（像素）。 */
    const val PSF_SIZE_PIXELS = 32

    /** 底盘与 PSF 之间的隔离带（像素），见类注释的"为什么留 gap"。 */
    const val GAP_PIXELS = 2

    /**
     * PSF 的衰减锐度：`gray = 255 · exp(−(k·d)²)`，`d` 是到中心的归一化半径。
     *
     * 2.2 的取法：`d = 0.5`（半径一半处）还剩 30% 亮度、`d = 1`（角落）≈ 0.8%。
     * 再小会让星点看起来像"小圆盘"（有硬边），再大会让 1–2 像素的星点整颗消失。
     */
    private const val PSF_FALLOFF = 2.2

    /**
     * 一张模型图集的像素与 UV。
     *
     * @param widthPx 图集宽（像素）
     * @param heightPx 图集高（像素）
     * @param argb 行优先 ARGB，长度 = `widthPx × heightPx`
     * @param diskUv 底盘方块在 UV 空间里的矩形（已向内缩半个纹素）
     * @param starUv PSF 方块在 UV 空间里的矩形（已向内缩半个纹素）
     */
    data class AtlasPixels(
        val widthPx: Int,
        val heightPx: Int,
        val argb: IntArray,
        val diskUv: GalaxyModelUvRect,
        val starUv: GalaxyModelUvRect,
        val detailUv: GalaxyModelUvRect? = null,
    )

    /**
     * 拼一张模型图集。
     *
     * 底盘必须是**正方形**贴片（`GalaxyBake.impostor` 的产物就是），否则底盘方块会被
     * 拉伸成非正方形、星系看起来是扁的。非正方形直接拒绝，而不是悄悄拉伸。
     *
     * @param plate 底盘贴片（`GalaxyBake.impostor` 的 `plate`）
     * @param psfSizePixels PSF 方块边长（像素），必须 ≥ 8
     * @return 图集像素与两块 UV 矩形
     */
    fun compose(
        plate: GalaxyPlate,
        psfSizePixels: Int = PSF_SIZE_PIXELS,
        detail: GalaxyPlate? = null,
    ): AtlasPixels {
        require(plate.widthPx == plate.heightPx) {
            "底盘贴片必须是正方形，收到 ${plate.widthPx}x${plate.heightPx}"
        }
        require(psfSizePixels >= MINIMUM_PSF_SIZE_PIXELS) {
            "PSF 边长太小：$psfSizePixels（最小值 $MINIMUM_PSF_SIZE_PIXELS）"
        }

        val plateSize = plate.widthPx
        val psfSize = psfSizePixels
        val detailColumn = plateSize + GAP_PIXELS + psfSize + GAP_PIXELS
        require(detail == null || (detail.widthPx == plateSize && detail.heightPx == plateSize))
        val width = if (detail == null) plateSize + GAP_PIXELS + psfSize else detailColumn + plateSize
        val height = maxOf(plateSize, psfSize)
        val argb = IntArray(width * height)

        // 底盘：整块搬到左侧（隔行拷贝，比逐像素索引快一个量级）
        val plateRowLength = plateSize
        for (row in 0 until plateSize) {
            if (detail != null) {
                System.arraycopy(detail.argb, row * plateSize, argb, row * width + detailColumn, plateSize)
            }
            System.arraycopy(
                plate.argb,
                row * plateRowLength,
                argb,
                row * width,
                plateRowLength,
            )
        }

        // PSF：右侧顶部
        val psf = psfPixels(psfSize)
        val psfColumn = plateSize + GAP_PIXELS
        for (row in 0 until psfSize) {
            System.arraycopy(psf, row * psfSize, argb, row * width + psfColumn, psfSize)
        }

        return AtlasPixels(
            widthPx = width,
            heightPx = height,
            argb = argb,
            diskUv = uvRectOf(0, plateSize, 0, plateSize, width, height),
            starUv = uvRectOf(psfColumn, psfColumn + psfSize, 0, psfSize, width, height),
            detailUv = detail?.let { uvRectOf(detailColumn, width, 0, plateSize, width, height) },
        )
    }

    /**
     * 只拼**星点 PSF** 一块的图集（底盘由片元着色器现画时用）。
     *
     * ## 为什么还需要它
     *
     * 底盘搬去着色器之后（ADR-0022 §2.1），星点仍是 6 k 个 CPU 四边形，材质是
     * `UnlitMaterial` —— 它只能采样贴图，画不出解析的径向衰减。所以 PSF 留在 CPU，
     * 图集从「底盘 + gap + PSF」缩成「PSF」。**留 gap 没有意义**：只有一块时不会串色。
     *
     * ## `diskUv` 是无意义的占位
     *
     * 调用方必须同时传 `includeDiskPlate = false`（那条路不画底盘四边形）。
     * 这里给一个零面积矩形而不是抛异常：让 `AtlasPixels` 这个类型继续能表达
     * "只有星点"的图集，而不用为它再造一个类型。
     *
     * @param psfSizePixels PSF 方块边长（像素），必须 ≥ 8
     * @return 只有星点块的图集
     */
    fun psfOnly(psfSizePixels: Int = PSF_SIZE_PIXELS): AtlasPixels {
        require(psfSizePixels >= MINIMUM_PSF_SIZE_PIXELS) {
            "PSF 边长太小：$psfSizePixels（最小值 $MINIMUM_PSF_SIZE_PIXELS）"
        }
        val size = psfSizePixels
        return AtlasPixels(
            widthPx = size,
            heightPx = size,
            argb = psfPixels(size),
            // 零面积：任何四边形都不该用它（调用方传 includeDiskPlate = false）
            diskUv = GalaxyModelUvRect(u0 = 0f, v0 = 0f, u1 = 0f, v1 = 0f),
            starUv = uvRectOf(0, size, 0, size, widthPx = size, heightPx = size),
        )
    }

    /**
     * 生成一块径向衰减的灰度 PSF。
     *
     * 采样点在**纹素中心**（`(i + 0.5) / size`），所以图案关于中心对称、
     * 不会因为偶数边长而偏半格。
     *
     * @param size 边长（像素），必须 ≥ 8
     * @return 行优先 ARGB，alpha 恒为 255（加法混合下不参与）
     */
    fun psfPixels(size: Int): IntArray {
        require(size >= MINIMUM_PSF_SIZE_PIXELS) {
            "PSF 边长太小：$size（最小值 $MINIMUM_PSF_SIZE_PIXELS）"
        }
        val pixels = IntArray(size * size)
        val center = size * 0.5
        for (row in 0 until size) {
            for (column in 0 until size) {
                val dx = (column + 0.5 - center) / center
                val dy = (row + 0.5 - center) / center
                val distance = sqrt(dx * dx + dy * dy)
                val falloff = exp(-((PSF_FALLOFF * distance) * (PSF_FALLOFF * distance)))
                val gray = (255.0 * falloff).toInt().coerceIn(0, 255)
                pixels[row * size + column] = (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
            }
        }
        return pixels
    }

    /**
     * 把「列区间 × 行区间」换算成 UV 矩形。
     *
     * 行号从 0（图片顶部）算，而 UV 的 v 轴向上，所以这里要翻一次：
     * `v1 = 1 − 首行`、`v0 = 1 − 末行`。**这是本项目里唯一做翻转的地方**，
     * 调用方拿到的矩形直接可按 `(u0,v1) (u1,v1) (u1,v0) (u0,v0)` 贴到四边形的
     * 左下 / 右下 / 右上 / 左上（与 `VoidGalaxyMesh` / `DeepSkyMesh` 一致）。
     *
     * @param columnStart 起始列（含）
     * @param columnEnd 结束列（不含）
     * @param rowStart 起始行（含）
     * @param rowEnd 结束行（不含）
     * @param widthPx 图集宽
     * @param heightPx 图集高
     */
    private fun uvRectOf(
        columnStart: Int,
        columnEnd: Int,
        rowStart: Int,
        rowEnd: Int,
        widthPx: Int,
        heightPx: Int,
    ): GalaxyModelUvRect {
        // 半个纹素：让角点落在最外一个纹素的中心（见类注释）
        val u0 = (columnStart + 0.5f) / widthPx
        val u1 = (columnEnd - 0.5f) / widthPx
        val v1 = 1f - (rowStart + 0.5f) / heightPx
        val v0 = 1f - (rowEnd - 0.5f) / heightPx
        return GalaxyModelUvRect(u0 = u0, v0 = v0, u1 = u1, v1 = v1)
    }

    /** PSF 方块的最小边长：再小就看不出"中心亮、边缘暗"，星点会退化成方点。 */
    private const val MINIMUM_PSF_SIZE_PIXELS = 8
}

/**
 * UV 空间里的一个矩形（`v0` 是下边、`v1` 是上边，与图片行号相反）。
 *
 * 与 `star.StarSphereMesh.UvRect` 结构相同但**不复用**：那个类型属于星体层，
 * 让星系模型去 import 它是反向依赖（`docs/index/modules.md` 的依赖方向）。
 *
 * @param u0 左边
 * @param v0 下边
 * @param u1 右边
 * @param v1 上边
 */
data class GalaxyModelUvRect(
    val u0: Float,
    val v0: Float,
    val u1: Float,
    val v1: Float,
) {
    /** 矩形中心（星点 PSF 是中心对称的，调试画十字时用得上）。 */
    val centerU: Float get() = (u0 + u1) * 0.5f

    /** 矩形中心（同上）。 */
    val centerV: Float get() = (v0 + v1) * 0.5f
}
