package com.spacetraveler.blackhole.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.blackhole.BlackHoleLensPixels

/** 平台日志用的标签（与其余模块一致，模拟器上用 `adb logcat -s SpaceTraveler` 过滤）。 */
private const val TAG_BLACK_HOLE_ADAPTER = "SpaceTraveler"

/**
 * 把**已经算好的**像素数组交给平台，变成一张贴图（模拟器版的产物）。
 *
 * ## 为什么颜色直接烘进 RGB、而不是像日冕那样只烘灰度
 *
 * 日冕是一层单色辉光，颜色由材质基色给就够。黑洞不同：盘面亮度按 `g⁴`、色温按 `g`
 * 变化（`g` 是引力 + 多普勒总频移），朝向侧是蓝白、背离侧偏橙，**颜色本身就是物理量**。
 * 只烘灰度再乘一个基色，两侧会一样白，等于把最容易被认出来的特征抹掉。
 * 所以像素里就是色调映射后的 sRGB 颜色，材质基色传白色（见
 * `CenterBodySurface`：黑洞的 `glowColor` 是中性白）。
 *
 * ## 为什么 alpha 恒为 255
 *
 * 与日冕 / 吸积环同一套约定：加法混合下 alpha 两种实现（`src×a` / 直接 `src`）结果一致；
 * 而且几乎全透明的位图交给 `TextureResource.create` 会报 `INVALID_CONTENT`
 * （`StarGlareTexture.kt` 有记录）。黑色的边缘像素是 RGB=0，加法下不贡献任何亮度。
 *
 * ## 线程约定
 *
 * [BlackHoleLensBakeJob.pollTextures] 在后台串行创建。调用期间独占位图，返回后回收。
 * A12 实测集中注册六帧会占用空间线程约 0.59 秒。转为全局、发布与绑定仍在空间线程。
 *
 * @param pixels [BlackHoleLensPixels.bake] 的产物（行优先 ARGB，行 0 = 板的上边）
 * @param sizePx 边长（纹素）
 * @return 平台贴图资源（调用方负责 `toGlobal()` 与最终 `close()`）
 */
fun createBlackHoleLensTexture(pixels: IntArray, sizePx: Int): TextureResource {
    require(sizePx > 0) { "贴图边长必须为正：$sizePx" }
    require(pixels.size == sizePx * sizePx) {
        "像素数组大小与边长不匹配：${pixels.size} vs ${sizePx}×$sizePx"
    }
    val startedAtNanos = System.nanoTime()
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val texture = try {
        bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        TextureResource.create(bitmap)
    } finally {
        bitmap.recycle()
    }
    val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000
    Log.i(TAG_BLACK_HOLE_ADAPTER, "BLACKHOLE: 透镜贴图上载 ${sizePx}x${sizePx} 耗时=${elapsedMs}ms 线程=${Thread.currentThread().name}")
    return texture
}
