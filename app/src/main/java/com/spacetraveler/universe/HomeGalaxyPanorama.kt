package com.spacetraveler.universe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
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
 * ## 星云叠的是**预先烘好的叠加层**（2026-12-06 需求 3b，当日改法）
 *
 * 离线烘的这张图里几乎没有彩色星云：2048×1024 上饱和度 > 0.35 且亮度 > 40 的像素
 * 只占 **0.03%**（2026-12-06 实测，见 `docs/changes/2026-12-06-...`），
 * 所以窗外母星系档本来只有一条灰白色的带，需要 [SkyNebula] 那一层补上。
 *
 * 第一版是**运行时逐像素**生成（`SkyNebulaOverlay.applyAdditive`），当场被实测否掉：
 * 模拟器冷启动走主线程，512×256 的星云网格要 2–3 s、4096×2048 的加法遍历约 6 s，
 * 合计 **9.5 s** 加在首帧上；而且 `BitmapFactory` 解出来的位图不可写，
 * `setPixels` 直接抛 `IllegalStateException`（message 为 null），
 * 整段被 catch 掉 —— 也就是说那一版**从来没生效过**，窗外一直是没有星云的底图。
 *
 * 现在改成两级：
 *
 * 1. **烘焙期**（JVM，`HomeNebulaOverlayAssetTest`）用产品同一份 `SkyNebula` +
 *    `SkyNebulaOverlay` 生成 `stars/nebula_home_equirect_1024.png`（[HOME_NEBULA_OVERLAY_ASSET_PATH]），
 *    增益已在生成时乘好（[SkyNebulaOverlay.HOME_GAIN]）；
 * 2. **运行时**只做一次 `Canvas.drawBitmap` + `BlendMode.PLUS`：把这张 1024×512 的
 *    叠加层放大铺到天图上。星云本身是低频结构（网格每格 0.70°），放大不丢细节，
 *    成本量级 **0.1 s**，且不改天图的像素数据（星点原样保留）。
 *
 * 为什么不是把星云直接烤进 JPEG：那等于把"叠加层"和"底图"焊死，改一次星云参数
 * 要重烤三档资产（2K / 4K / 8K）并让底图失去"原始渲染结果"的身份；
 * 叠加层更小、可单独重烘，也保住了"两条天图入口用同一份星云实现"这条不变量。
 *
 * 叠加只做**加法**：星云是发光体，不该擦掉背后的银河带与尘埃。
 *
 * ## 失败行为
 *
 * 底图资产缺失 / 解码失败一律返回 `null`，由调用方退回程序化星空 ——
 * 星空是画面元素，不该因为一张素材让整个 Stage 起不来。
 * 叠加层缺失**不影响**出图：catch 住、记一行日志、继续用未叠的底图。
 *
 * @param context 用于打开 assets
 * @param assetPath 底图相对 assets 根的路径
 * @return 已解码的位图（ARGB_8888、**可写**，因为要往上画叠加层；
 *   调用方负责在 GPU 上传后 `recycle()`）；失败时为 null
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
                // 必须可写：叠星云要用 Canvas 往上画。第一版漏了这一项，
                // 表现为 setPixels 抛 IllegalStateException(null)，星云被静默丢弃。
                inMutable = true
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
                applyNebulaOverlay(context, bitmap, assetPath)
            }
            bitmap
        }
    } catch (t: Throwable) {
        Log.w(TAG_HOME_SKY, "HOME-SKY: 读取失败 $assetPath -> ${t.message}")
        null
    }

/**
 * 把预烘的星云叠加层就地画到已解码的母星系天图上（内部用；失败只记日志）。
 *
 * 叠加层是一张与天图同口径的等距柱面图（黑底 + 星云颜色），用 `BlendMode.PLUS`
 * 放大铺满整张天图：加法保证星云是"发光体叠在背景上"，不会擦掉银河带与尘埃。
 * 放大用双线性（`isFilterBitmap`）：叠加层的网格每格 0.70°，铺到 8K 天图上也只是
 * 平滑过渡，不会出现方格。
 *
 * 天图必须**可写**（解码时 `inMutable = true`），否则 `Canvas` 构造直接失败。
 *
 * @param context 用于读叠加层资产
 * @param bitmap 已解码的天图（ARGB_8888、可写）；本函数就地改写它
 * @param assetPath 底图路径（只进日志）
 */
private fun applyNebulaOverlay(context: Context, bitmap: Bitmap, assetPath: String) {
    val startedAt = System.nanoTime()
    runCatching {
        val overlay =
            context.assets.open(HOME_NEBULA_OVERLAY_ASSET_PATH).use { stream ->
                BitmapFactory.decodeStream(
                    stream,
                    null,
                    BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                        inScaled = false
                    },
                )
            } ?: error("叠加层解码失败 $HOME_NEBULA_OVERLAY_ASSET_PATH")
        try {
            val canvas = Canvas(bitmap)
            val paint =
                Paint().apply {
                    // 加法混合：星云只加不减。minSdk 35 ⇒ BlendMode 可用（PorterDuff 已弃用）
                    blendMode = BlendMode.PLUS
                    isFilterBitmap = true
                    isAntiAlias = false
                }
            canvas.drawBitmap(
                overlay,
                null,
                Rect(0, 0, bitmap.width, bitmap.height),
                paint,
            )
        } finally {
            if (!overlay.isRecycled) overlay.recycle()
        }
    }.onSuccess {
        Log.i(
            TAG_HOME_SKY,
            "HOME-SKY: 星云叠加层已画上 $assetPath（叠加层=$HOME_NEBULA_OVERLAY_ASSET_PATH" +
                " 耗时=${(System.nanoTime() - startedAt) / 1_000_000}ms）",
        )
    }.onFailure { error ->
        // 打类名与栈顶：`IllegalStateException` 的 message 是 null，
        // 只打 message 会得到一行"-> null"，等于没有信息（2026-12-06 就踩过）。
        Log.w(
            TAG_HOME_SKY,
            "HOME-SKY: 星云叠加层失败（继续用原图）-> ${error::class.java.name}: ${error.message}" +
                " 栈顶=${error.stackTrace.firstOrNull()?.let { "${it.className}.${it.methodName}:${it.lineNumber}" }}",
        )
    }
}

private const val TAG_HOME_SKY = "SpaceTraveler"

/**
 * 母星系天球贴图在 assets 里的默认路径（2K 档，模拟器默认）。
 *
 * 由 `tools/sky/bake_home_sky.py` 生成；换分辨率时同步改这里与 [SkyPanoramaQuality]。
 */
const val DEFAULT_HOME_SKY_ASSET_PATH = "stars/home_galaxy_equirect_2048.jpg"

/**
 * 母星系星云**叠加层**在 assets 里的路径（1024×512 等距柱面，黑底 + 星云颜色）。
 *
 * 增益已按 [SkyNebulaOverlay.HOME_GAIN] 乘好，运行时只负责放大 + 加法混合。
 * 由 `HomeNebulaOverlayAssetTest` 用产品同一份 `SkyNebula` / `SkyNebulaOverlay`
 * 生成（`$env:HOME_NEBULA_BAKE=1` 时重写）：**改了星云参数就必须重烘这张图**，
 * 否则窗外还是旧云 —— 同算法的指纹锁在同名 `.txt` 里，忘重烘会让单测失败。
 */
const val HOME_NEBULA_OVERLAY_ASSET_PATH = "stars/nebula_home_equirect_1024.png"
