package com.spacetraveler.universe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log

/**
 * 真实银河全景（ESO / Serge Brunier，CC BY 4.0）的运行时加载器。
 *
 * ## 为什么改用真实照片
 *
 * 程序化银河带只能做出"一条均匀的雾带"，永远没有观测影像里的暗尘埃带、
 * 星云与银心凸起（见 [docs/architecture/ADR-0007-realistic-starfield.md]）。
 * 这张图是 360° 真实拍摄 + 重投影后的赤道等距柱面，
 * 与星表恒星、[GalacticAim] 用的是同一套赤道坐标，所以不会错位。
 *
 * ## 尺寸与内存（实测约束）
 *
 * - 资产是 2048×1024 的 JPEG（约 0.9 MB）。**先用这个尺寸**：工程里已知
 *   4096 宽的程序化贴图会把进程 RSS 顶到 539 MB 并被模拟器 lowmemorykiller 杀掉。
 * - 想换更大尺寸时：先用 `python tools/eso/build_milkyway_panorama.py --width 3072`
 *   生成，再把 [DEFAULT_ASSET_PATH] 改成对应文件，并**实测** RSS 与是否被杀。
 *
 * ## 失败行为
 *
 * 资产缺失 / 解码失败一律返回 `null`，由调用方退回程序化星空 ——
 * 星空是画面元素，不该因为一张素材让整个 Stage 起不来。
 *
 * @param context 用于打开 assets
 * @param assetPath 相对 assets 根的路径
 * @return 已解码的位图（ARGB_8888，调用方负责在 GPU 上传后 `recycle()`）；
 *   失败时为 null
 */
fun loadMilkyWayPanorama(
    context: Context,
    assetPath: String = DEFAULT_MILKYWAY_ASSET_PATH,
): Bitmap? =
    try {
        val options =
            BitmapFactory.Options().apply {
                // ARGB_8888：JPEG 解码成 RGB_565 会让暗部出现明显色带
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
        context.assets.open(assetPath).use { stream ->
            val bitmap = BitmapFactory.decodeStream(stream, null, options)
            if (bitmap == null) {
                Log.w(TAG_MILKYWAY, "MILKYWAY: 解码失败 $assetPath")
            } else {
                Log.i(
                    TAG_MILKYWAY,
                    "MILKYWAY: 已加载真实银河 $assetPath ${bitmap.width}x${bitmap.height}",
                )
            }
            bitmap
        }
    } catch (t: Throwable) {
        Log.w(TAG_MILKYWAY, "MILKYWAY: 读取失败 $assetPath -> ${t.message}")
        null
    }

private const val TAG_MILKYWAY = "SpaceTraveler"

/**
 * 真实银河贴图在 assets 里的默认路径。
 *
 * 由 `tools/eso/build_milkyway_panorama.py` 生成；换分辨率时同步改这里。
 */
const val DEFAULT_MILKYWAY_ASSET_PATH = "stars/milkyway_equirect_2048.jpg"
