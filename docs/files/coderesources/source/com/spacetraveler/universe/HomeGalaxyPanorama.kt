package com.spacetraveler.universe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log

/**
 * 母星系窗外那张**烘好的天球贴图**的运行时加载器。
 *
 * ## 它是什么
 *
 * 一张 360° 赤道等距柱面图，内容是「站在母星系盘内抬头看到的整片天」：
 * 弥散银河带（密度场沿视线积分）、尘埃带、HII 区与球状星团。
 * 由预研工程 `pre_dev_sky_lab` 的 `SkyRenderer` 离线渲染，
 * 再用 `tools/sky/bake_home_sky.py` 对齐到换天前的朝向并按档导出。
 *
 * ## 为什么是"烘好的"，不是"运行时算的"
 *
 * 同一条视线积分在桌面 JVM 上烘一张 4096×2048 要几分钟（`SkyRenderer` 的实测日志），
 * 一体机上只会更慢 —— 放进启动路径就是几十秒黑屏。所以母星系用**离线烘好的图**，
 * 别的星系用运行时烘的 1024×512（`GalaxySkyTextureCache`，0.3–2 s）。
 * 两者是**同一个模型**的两个分辨率档，不是两套算法。
 *
 * ## 图的每一笔都是生成的，没有观测素材
 *
 * 所以 [docs/design/sky-backdrop-and-approach.md] 里"银河带是真实全景 JPEG"
 * 那条**已作废**：窗外不再有第三方照片，也就没有署名义务。代价是"整片天只有一条带"
 * 的观感变成了模型给的形状，不再是肉眼见过的那张照片。
 *
 * ## 尺寸与内存（实测约束）
 *
 * - 三档资产：2048×1024（约 0.9 MB）/ 4096×2048 / 8192×4096（约 10 MB）。
 *   解码成 ARGB_8888 后分别约 8 MB / 33 MB / 134 MB。
 * - 工程里已知 4096 宽的程序化贴图会把进程 RSS 顶到 539 MB 并被模拟器 lowmemorykiller
 *   杀掉（ADR-0007），所以模拟器默认走 2K 档，见 [SkyPanoramaQuality]。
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
fun loadHomeGalaxyPanorama(
    context: Context,
    assetPath: String = DEFAULT_HOME_SKY_ASSET_PATH,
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
                Log.w(TAG_HOME_SKY, "HOME-SKY: 解码失败 $assetPath")
            } else {
                Log.i(
                    TAG_HOME_SKY,
                    "HOME-SKY: 已加载母星系天球 $assetPath ${bitmap.width}x${bitmap.height}",
                )
            }
            bitmap
        }
    } catch (t: Throwable) {
        Log.w(TAG_HOME_SKY, "HOME-SKY: 读取失败 $assetPath -> ${t.message}")
        null
    }

private const val TAG_HOME_SKY = "SpaceTraveler"

/**
 * 母星系天球贴图在 assets 里的默认路径（2K 档，模拟器默认）。
 *
 * 由 `tools/sky/bake_home_sky.py` 生成；换分辨率时同步改这里与 [SkyPanoramaQuality]。
 */
const val DEFAULT_HOME_SKY_ASSET_PATH = "stars/home_galaxy_equirect_2048.jpg"
