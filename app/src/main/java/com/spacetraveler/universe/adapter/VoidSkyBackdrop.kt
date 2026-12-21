package com.spacetraveler.universe.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource

/**
 * 虚空档的**纯黑天空底**：一张 1×1 的黑色贴图。
 *
 * ## 为什么用贴图，而不是"把材质基色设成黑色"
 *
 * 背景球是 `createStarfieldEntity` 用**贴图 + 球面网格**建的，没有"空材质"这条路径。
 * 让球面变黑只有两条路：
 *
 * | 做法 | 代价 / 风险 |
 * | --- | --- |
 * | 把 `setBaseColor` 设成黑色 | 基色是否与贴图**相乘**没有文档（KB `06-api-surface.md` 未列），赌错就是"银河带照旧" |
 * | **换一张黑色贴图**（本文件） | 一条已经验证过的路径（`replaceSkyTexture` 与画质切换共用），零新行为 |
 *
 * 所以选后者。1×1 的贴图在球面上被拉伸成整片，采样结果恒为 `(0,0,0)`，
 * 不依赖任何颜色空间或色调映射假设。
 *
 * ## 为什么常驻、不 close
 *
 * 它与 `sharedDeepSkyAtlasTexture` 同一类：全场景共用一份、约 4 字节，
 * 反复创建 / 关闭只会在 `com.pico.spatial.runtime` 的池子上制造无意义的抖动（KB C30）。
 * 进程结束时由运行时统一回收。
 *
 * ## 谁负责换上去
 *
 * 组合根（`PortholeEditorHost.applySkyProfileNow`）在进入虚空档时调用
 * `replaceSkyTexture(sharedVoidSkyTexture())`，并**保留**母星系贴图的所有权 ——
 * 本文件只提供贴图，不管谁在用它。
 *
 * @return 黑色贴图（进程内唯一实例）
 */
fun sharedVoidSkyTexture(): TextureResource = cachedVoidSkyTexture?.takeIf { it.valid } ?: createVoidSkyTexture().also {
    // 进程级共用 ⇒ 必须钉成全局资源：`replaceSkyTexture` 把它挂到球面材质上，
    // 换场景时那份材质一被释放，平台会连带关掉这张贴图，而缓存仍指着它（BUG-0115）
    runCatching { it.toGlobal() }
        .onFailure { error -> Log.w(TAG_VOID_SKY, "VOID-SKY: 纯黑天空底转全局资源失败 -> ${error.message}") }
    cachedVoidSkyTexture = it
}

/** 已缓存的黑色贴图；与形态图集同一生命周期（进程级）。 */
private var cachedVoidSkyTexture: TextureResource? = null

/**
 * 建那张 1×1 黑色贴图。
 *
 * 单独留一个入口给**首次创建**用（日志只打一次）。
 *
 * 线程：`TextureResource.create` 本身**不要求**主线程 —— 官方 api-reference 没有 `@MainThread`
 * 标注，2026-11-10 在模拟器上实测后台线程创建 + 回主线程 `setBaseColorTexture` 正常
 * （见 KB C50、BUG-0065 §4）。仍然只在首次取用路径下调用的原因是**成本**：
 * 模拟器上单次 800–919 ms（KB C49/C50），不能每帧调，与线程约束无关。
 *
 * @return 黑色贴图；调用方负责缓存（不要重复调用）
 */
private fun createVoidSkyTexture(): TextureResource {
    val bitmap = Bitmap.createBitmap(VOID_SKY_TEXTURE_PX, VOID_SKY_TEXTURE_PX, Bitmap.Config.ARGB_8888)
    // 不透明黑：alpha 必须 255，否则这张球会在不透明队列里带透明通道，
    // 背景球一旦半透明就会把后面的加法层（星点 / 深空 / 星系）盖掉（见 `SkyLayerDrawStyle`）
    bitmap.eraseColor(VOID_SKY_COLOR_ARGB)
    val texture = TextureResource.create(bitmap)
    // 上传后位图数据已在 GPU，留着只是白占一份堆内存
    bitmap.recycle()
    Log.i(TAG_VOID_SKY, "VOID-SKY: 纯黑天空底已创建（${VOID_SKY_TEXTURE_PX}×${VOID_SKY_TEXTURE_PX}）")
    return texture
}

/** 黑色贴图的边长（纹素）。1 就够：它只提供"恒为黑"这一个采样结果。 */
private const val VOID_SKY_TEXTURE_PX = 1

/** 不透明黑（ARGB）。见 [createVoidSkyTexture] 里关于 alpha 的说明。 */
private const val VOID_SKY_COLOR_ARGB = 0xFF000000.toInt()

/** 日志标签（与全局 TAG 一致）。 */
private const val TAG_VOID_SKY = "SpaceTraveler"
