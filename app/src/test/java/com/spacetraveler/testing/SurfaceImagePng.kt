package com.spacetraveler.testing

import com.spacetraveler.surface.SurfaceViewImage
import java.io.File

/**
 * **窗面图像 → PNG 产物**（预览测试用）。
 *
 * ## 为什么需要它
 *
 * 模拟器的 `screencap` 拿不到舷窗里那一层（KB C20），而 T2 窗面在运行时就是
 * `SurfaceViewRasterizer` + `TerrainSurfacePainter` 烘出来的一张图。所以在 JVM 里
 * 用**同一条管线**再烘一遍、落成 PNG，就是"窗内到底画成什么样"的取证手段，
 * 而且不必和模拟器的舱室取景搏斗（模拟器相机没有设置 API）。
 *
 * 编码本身走 [writeRgbPng]（本项目唯一的 PNG 写实现）；这里只负责
 * 「窗面像素 → RGB 字节」与配套读数。
 */

/** 未命中（透明）像素写成的颜色：深空蓝。纯 alpha=0 在多数看图器里会显示成一片白。 */
private const val EMPTY_PIXEL_RGB = 0x10203A

/**
 * 把一张窗面图像写成 PNG，并打印一行读数（路径 / 尺寸 / 覆盖 / 纹素地距 / 通道范围）。
 *
 * @param image 光栅器输出（尺寸由调用方渲染时给定）
 * @param fileName 文件名（不含目录）
 * @param directory 目标目录，默认 `<仓库>/artifacts/t2`（相对 `app/` 模块工作目录向上一级）
 * @return 写出的文件
 */
fun writeSurfaceImagePng(
    image: SurfaceViewImage,
    fileName: String,
    directory: File = File("../artifacts/t2"),
): File {
    val rgb = ByteArray(image.widthPx * image.heightPx * 3)
    for (index in image.argb.indices) {
        val argb = image.argb[index]
        val opaque = (argb ushr 24) and 0xFF != 0
        val packed = if (opaque) argb else EMPTY_PIXEL_RGB
        rgb[index * 3] = ((packed shr 16) and 0xFF).toByte()
        rgb[index * 3 + 1] = ((packed shr 8) and 0xFF).toByte()
        rgb[index * 3 + 2] = (packed and 0xFF).toByte()
    }
    directory.mkdirs()
    val file = File(directory, fileName)
    writeRgbPng(file, rgb, image.widthPx, image.heightPx)
    println("[T2-ARTIFACT] ${file.absolutePath} ${image.describe()} ${channelStatsOf(image)}")
    return file
}

/**
 * 两张同尺寸窗面图像的**逐通道最大差**统计（A/B 用）。
 *
 * 判据是"**任一**通道差 > [threshold]"，不是"平均差"：平均差会把小面积的高对比
 * （一颗坑的阴影）平均掉，而人眼恰恰先看到那一条边。
 *
 * @param first 第一张（通常是"未叠地貌 / 旧实现"）
 * @param second 第二张
 * @param threshold 单通道差的门槛（0..255，**严格大于**才算变化）
 * @return 变化像素数与该数占全部像素的比例
 */
fun pixelDiffStat(first: SurfaceViewImage, second: SurfaceViewImage, threshold: Int = 8): Pair<Int, Double> {
    require(first.widthPx == second.widthPx && first.heightPx == second.heightPx) {
        "两张图尺寸必须一致：${first.widthPx}x${first.heightPx} vs ${second.widthPx}x${second.heightPx}"
    }
    var changed = 0
    for (index in first.argb.indices) {
        val a = first.argb[index]
        val b = second.argb[index]
        val delta = maxOf(
            kotlin.math.abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)),
            kotlin.math.abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)),
            kotlin.math.abs((a and 0xFF) - (b and 0xFF)),
        )
        if (delta > threshold) changed++
    }
    return changed to changed.toDouble() / first.argb.size
}

/**
 * 逐通道取值范围（只统计命中像素），用来判断"细节是不是被压成一条平线"。
 *
 * @param image 窗面图像
 * @return 一行读数；全部未命中时返回 `无命中像素`
 */
fun channelStatsOf(image: SurfaceViewImage): String {
    var minRed = 255
    var maxRed = 0
    var minGreen = 255
    var maxGreen = 0
    var minBlue = 255
    var maxBlue = 0
    for (argb in image.argb) {
        if ((argb ushr 24) and 0xFF == 0) continue
        val red = (argb shr 16) and 0xFF
        val green = (argb shr 8) and 0xFF
        val blue = argb and 0xFF
        minRed = minOf(minRed, red)
        maxRed = maxOf(maxRed, red)
        minGreen = minOf(minGreen, green)
        maxGreen = maxOf(maxGreen, green)
        minBlue = minOf(minBlue, blue)
        maxBlue = maxOf(maxBlue, blue)
    }
    if (maxRed == 0) return "无命中像素"
    return "RGB范围 R=$minRed..$maxRed G=$minGreen..$maxGreen B=$minBlue..$maxBlue"
}
