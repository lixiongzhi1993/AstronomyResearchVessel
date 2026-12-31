package com.spacetraveler.star.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.star.AccretionRing
import com.spacetraveler.star.StarAppearance
import com.spacetraveler.star.StarCorona
import com.spacetraveler.star.StarLimbStructures
import com.spacetraveler.star.StarMeshData
import com.spacetraveler.star.StarSurfaceDisc
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * `star` 域的 **SDK 适配层**：把纯网格数据与程序化强度函数交给平台。
 *
 * 与 `surface/adapter` 同一个理由（`modular-decoupling.mdc`）：领域层不得 import
 * `com.pico.spatial.*`，否则星体的几何与着色就没法在 JVM 单测里断言，
 * 也不能脱离模拟器复用。
 *
 * ## 三种材质的取舍（都有实测依据）
 *
 * | 层 | 混合 | 写深度 | 为什么 |
 * | --- | --- | --- | --- |
 * | 光球圆盘 | `OPAQUE` | **是** | 恒星是实心光源，必须挡住背景星。此前的天体层是加法混合，背景星会**透过太阳** |
 * | 日冕 | `ADD` | 否 | 发光叠加，不参与遮挡；写深度会把后面的日冕互相挡掉 |
 *
 * ## 贴图为什么是 512 而不是 64
 *
 * 64×64 铺到 25° 半角（约 1000 px 直径）上是**一个纹素 10 像素** ——
 * 这正是负责人 2026-11-02 反馈"看起来像一个像素光球"的直接原因。
 * 512² 是 2 纹素/像素、1 MB 显存；1024²（1 纹素/像素）2026-11-26 实测在模拟器上
 * 光圆面就要烘焙 2.5–3.7 s + 上传 1 s，把主线程卡到不可用，所以退回 512。
 * KB 05 C18 的红线是 4096×2048 级会 OOM，512² 与 1024² 都在安全区。
 */
private const val TAG_STAR_ADAPTER = "SpaceTraveler"

/**
 * 星体网格 → `MeshModel`。
 *
 * @param mesh 领域层产出的纯网格
 */
fun createStarMeshModel(mesh: StarMeshData): MeshModel {
    val vertexCount = mesh.vertexCount
    val positions = ArrayList<Vector3>(vertexCount)
    val normals = ArrayList<Vector3>(vertexCount)
    val colors = ArrayList<Color4>(vertexCount)
    val uvs = if (mesh.uvs.isNotEmpty()) ArrayList<Vector2>(vertexCount) else null

    for (vertex in 0 until vertexCount) {
        val base = vertex * 3
        positions += Vector3(mesh.positions[base], mesh.positions[base + 1], mesh.positions[base + 2])
        normals += Vector3(mesh.normals[base], mesh.normals[base + 1], mesh.normals[base + 2])
        // alpha 恒为 1：强度全在 RGB 里（加法混合下按 src×a 还是 src 实现都成立）
        colors += Color4(mesh.colors[base], mesh.colors[base + 1], mesh.colors[base + 2], 1f)
        uvs?.add(Vector2(mesh.uvs[vertex * 2], mesh.uvs[vertex * 2 + 1]))
    }

    return MeshModel(
        positions = positions,
        triangleIndices = mesh.indices.toList(),
        normals = normals,
        uv0 = uvs ?: emptyList(),
        colors = colors,
    )
}

/**
 * 建星体某一层的网格资源。
 *
 * `createWithMeshModel` 实测约 0.5–1.0 s（KB 06 §7.4.1），**只在装/换星体时调一次**，
 * 换张角只改 `TransformComponent.setScaleVector`，不重建网格。
 *
 * @param mesh 纯网格
 * @param boundingBox 包围盒（单位圆盘给 1.05，公告板按半边长给）
 * @param name 资源名（出现在平台日志里，便于排查泄漏）
 */
fun createStarMeshResource(mesh: StarMeshData, boundingBox: BoundingBox, name: String): MeshResource =
    MeshResource.createWithMeshModel(createStarMeshModel(mesh), boundingBox, name)

/**
 * 单位圆盘的包围盒。
 *
 * 圆盘建的是**半径 1**，实际尺寸靠 `setScaleVector` 放大，所以包围盒也必须是
 * 单位量级。取 1.05 倍留一点余量：包围盒只参与视锥剔除，不影响绘制。
 * Z 也按 1.05 给（圆盘自身 z = 0，但公告板会被整体旋转，给厚一点更稳）。
 */
fun unitStarDiscBoundingBox(): BoundingBox =
    BoundingBox(Vector3.ZERO, Vector3(1.05f, 1.05f, 1.05f))

/**
 * 公告板网格的包围盒（**按实际半边长给**）。
 *
 * 公告板的几何已经按米建好（不像光球那样再缩放），所以包围盒必须覆盖真实的半边长
 * 加上板心偏移。偏小会被当成"不在视锥内"整体剔除，症状是"日冕装上了但看不见"。
 *
 * @param mesh 公告板网格
 */
fun starBillboardBoundingBox(mesh: StarMeshData): BoundingBox {
    var maxX = 0f
    var maxY = 0f
    var maxZ = 0f
    for (vertex in 0 until mesh.vertexCount) {
        maxX = maxOf(maxX, kotlin.math.abs(mesh.positions[vertex * 3]))
        maxY = maxOf(maxY, kotlin.math.abs(mesh.positions[vertex * 3 + 1]))
        maxZ = maxOf(maxZ, kotlin.math.abs(mesh.positions[vertex * 3 + 2]))
    }
    // 1.15 倍余量：公告板会被飞行姿态整体旋转，包围盒是局部的，这一层不需要额外余量，
    // 但留一点可以防止浮点比较把边缘顶点判出界
    val extent = maxOf(maxX, maxY, maxZ) * 1.15f
    // 盒心必须在实体原点：`BoundingBox(中心, 半尺寸)` 的第一个参数是中心，不是 min 角点
    // （旧写法传 `(-extent,-extent,-extent)` 会得到 `(-2e..0)³`，KB C77 / BUG-0164）。
    return BoundingBox(Vector3.ZERO, Vector3(extent, extent, extent))
}

/**
 * 光球材质：**不透明 + 写深度 + 圆面贴图**。
 *
 * 基色显式设成白色：`UnlitMaterial` 的默认基色不保证是白，不是白时贴图会被乘成
 * 接近黑（`surface/adapter` 踩过同一条）。所有颜色都烘在贴图里（见
 * `StarSurfaceDisc`），材质只负责"原样画出来"。
 *
 * @param surfaceTexture 圆面贴图（`createStarSurfaceTexture`）。`null` = 纯色圆盘
 *   （致密残骸的降级路径，颜色由 [baseColor] 给）
 * @param baseColor 没有贴图时的圆盘颜色（线性 RGB）
 */
fun createPhotosphereMaterial(
    surfaceTexture: TextureResource? = null,
    baseColor: LinearRgb = LinearRgb(1f, 1f, 1f),
): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColor(Color4(baseColor.red, baseColor.green, baseColor.blue, 1f))
        if (surfaceTexture != null) setBaseColorTexture(surfaceTexture)
        setCullingMode(MaterialCullingMode.BACK)
        setDepthTest(true)
        setDepthWrite(true)
        setApplyToneMapping(false)
        setOpacity(1f)
    }

/**
 * 发光层材质（日冕）：加法混合、不写深度。
 *
 * `setCullingMode(NONE)`：公告板可能被姿态旋转到背面，剔除会让它在某些角度整块消失
 * （星点 / 深空层同样用 NONE）。
 *
 * @param intensity 整体亮度（0–1）。加法层的亮度写进基色，纹理只表达形状
 */
fun createGlowMaterial(intensity: Float): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.ADD).apply {
        setBaseColor(Color4(intensity, intensity, intensity, 1f))
        setCullingMode(MaterialCullingMode.NONE)
        setDepthTest(true)
        setDepthWrite(false)
        setApplyToneMapping(false)
        setOpacity(1f)
    }

/**
 * **日冕**贴图的逐纹素 ARGB（灰度，强度写在 RGB、alpha 恒为 255）。
 *
 * 抽成纯 Kotlin 是为了让后台烘焙线程（[StarSurfaceBakeJob]）与 JVM 单测
 * 共用同一份光栅：这里不碰 `Bitmap` / `TextureResource`。
 *
 * alpha 恒为 255 是两条理由的叠加：加法混合下两种实现结果一致；且**几乎全透明的
 * 位图 `TextureResource.create` 会报 `INVALID_CONTENT`**（`StarGlareTexture.kt` 有记录）。
 *
 * @param sizePx 边长（纹素）
 * @param seed 冕流相位种子
 * @param discEdgeRatio 圆面在这张图里的归一化半径
 */
fun coronaArgbPixels(
    sizePx: Int,
    seed: Long,
    discEdgeRatio: Float = StarCorona.DISC_EDGE_RATIO,
    photosphereGlow: Boolean = true,
): IntArray = StarCorona.renderArgb(sizePx, seed, discEdgeRatio, photosphereGlow)

/**
 * 生成**日冕**贴图（灰度，强度写在 RGB、alpha 恒为 255）。
 *
 * 逐纹素的光栅在 [coronaArgbPixels]；这里只包上平台贴图并记一行耗时。
 * **主线程调用会阻塞**（模拟器 512² 约 400 ms）：产品路径只在换星占位时用小尺寸
 * 同步调一次，完整的 512² 走 [StarSurfaceBakeJob]。
 *
 * @param sizePx 边长（纹素）。512 供 25° 半角使用；日冕是柔和的加法渐变，
 *   512 纹素铺在板上已远高于可分辨尺度（见 [CORONA_TEXTURE_SIZE_PX] 的实测）
 * @param seed 冕流相位种子
 * @param discEdgeRatio 圆面在这张图里的归一化半径
 */
fun createCoronaTexture(
    sizePx: Int = CORONA_TEXTURE_SIZE_PX,
    seed: Long,
    discEdgeRatio: Float = StarCorona.DISC_EDGE_RATIO,
    photosphereGlow: Boolean = true,
): TextureResource {
    val startedAtNanos = System.nanoTime()
    val pixels = coronaArgbPixels(sizePx, seed, discEdgeRatio, photosphereGlow)
    val bakedAtNanos = System.nanoTime()
    val texture = textureFromArgbPixels(pixels, sizePx)
    val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000
    val bakeMs = (bakedAtNanos - startedAtNanos) / 1_000_000
    Log.i(
        TAG_STAR_ADAPTER,
        "STAR: 日冕贴图 ${sizePx}x${sizePx} 已创建 ${elapsedMs}ms（烘焙 ${bakeMs}ms）",
    )
    return texture
}

/**
 * 逐纹素 ARGB → 平台贴图（`Bitmap` + `TextureResource.create`）。
 *
 * **可以在后台线程调用**（KB C50：`TextureResource.create` 没有 `@MainThread`，
 * 模拟器实测后台创建正常渲染）。星面 / 日冕的 512² 贴图正是靠这一点搬出主线程：
 * 模拟器上烘焙 605 ms + 上传 305 ms 全部落在后台（BUG-0203 / KB C87）。
 *
 * 背景线程建图若被平台拒绝，调用方会保留像素数组、退回主线程再建一次
 * （见 [com.spacetraveler.star.adapter.StarSurfaceBakeJob]）。
 *
 * @param pixels 行优先 ARGB（长度必须 ≥ `sizePx²`）
 * @param sizePx 边长（纹素）
 */
internal fun textureFromArgbPixels(pixels: IntArray, sizePx: Int): TextureResource {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
    return try {
        TextureResource.create(bitmap)
    } finally {
        bitmap.recycle()
    }
}

/**
 * **恒星圆面贴图**的逐纹素 ARGB（颜色已含基色 / 临边昏暗 / 米粒 / 黑子）。
 *
 * 纯 Kotlin：不碰 `Bitmap` / SDK，后台烘焙线程（[StarSurfaceBakeJob]）与 JVM 单测
 * 共用这一份光栅。
 *
 * ## 为什么一次烘一张，而不是逐帧算
 *
 * 圆面是**球面的一个视角**：贴图里每个纹素的颜色只取决于"该方向长什么样"，
 * 与时间无关。所以一颗星只烘一次，之后每帧只是一次贴图采样。
 *
 * ## 颜色空间
 *
 * 8 位贴图按 **sRGB** 编码写入（[SURFACE_TEXTURE_SRGB]）：`UnlitMaterial` 的
 * 基色贴图按 sRGB 解码，这样"线性亮度 0.8"在屏幕上就是 0.8 而不是被二次压暗。
 * 若真机上发现圆面整体偏亮/偏暗，先改这一个常量，不要改配方。
 *
 * @param sizePx 边长（纹素）。512 = 圆面直径 512 纹素（见 [StarSurfaceDisc.TEXTURE_SIZE_PX]）
 * @param appearance 外观参数（基色 / 种子 / 米粒幅度 / 黑子覆盖率）
 */
fun starSurfaceArgbPixels(sizePx: Int, appearance: StarAppearance): IntArray =
    StarSurfaceDisc.renderArgb(sizePx, appearance, srgbEncoded = SURFACE_TEXTURE_SRGB)

/**
 * 生成**恒星圆面贴图**（ARGB，颜色已含基色 / 临边昏暗 / 米粒 / 黑子）。
 *
 * 逐纹素的光栅在 [starSurfaceArgbPixels]；这里只包上平台贴图并记一行耗时。
 * **主线程调用会阻塞**（模拟器 512² 约 910 ms = 烘焙 605 + 上传 305，KB C87）：
 * 产品路径只用它烘 96² 占位，完整的 512² 走 [StarSurfaceBakeJob]。
 *
 * @param sizePx 边长（纹素）
 * @param appearance 外观参数
 */
fun createStarSurfaceTexture(
    sizePx: Int = StarSurfaceDisc.TEXTURE_SIZE_PX,
    appearance: StarAppearance,
): TextureResource {
    val startedAtNanos = System.nanoTime()
    val pixels = starSurfaceArgbPixels(sizePx, appearance)
    val bakedAtNanos = System.nanoTime()
    val texture = textureFromArgbPixels(pixels, sizePx)
    val nowNanos = System.nanoTime()
    val bakeMs = (bakedAtNanos - startedAtNanos) / 1_000_000
    val uploadMs = (nowNanos - bakedAtNanos) / 1_000_000
    val elapsedMs = (nowNanos - startedAtNanos) / 1_000_000
    // CPU 烘焙与纹理上传分开记：两者差一个数量级，合成一个数就看不出该优化哪一边
    // （2026-11-26 模拟器实测 1024² 合计约 3.3 s，拆分见这条日志）。
    Log.i(
        TAG_STAR_ADAPTER,
        "STAR: 圆面贴图 ${sizePx}x${sizePx} 已创建 ${elapsedMs}ms" +
            "（烘焙 ${bakeMs}ms + 上传 ${uploadMs}ms）${appearance.describe()}",
    )
    return texture
}

/**
 * 生成**圆面外立体结构**（日珥 / 针状体）贴图（灰度，强度写在 RGB、alpha 恒为 255）。
 *
 * 逐纹素的生成器在 [com.spacetraveler.star.StarLimbStructures]；这里只包上平台贴图
 * 并记一行耗时。**主线程调用会阻塞**：产品路径只用它烘 96² 占位，
 * 1024² 成品走 [StarSurfaceBakeJob]。
 *
 * @param sizePx 边长（纹素）
 * @param appearance 外观参数（种子 / 活动度）
 */
fun createLimbStructureTexture(
    sizePx: Int = StarLimbStructures.TEXTURE_SIZE_PX,
    appearance: StarAppearance,
): TextureResource {
    val startedAtNanos = System.nanoTime()
    val pixels = StarLimbStructures.renderArgb(sizePx, appearance, includeActiveGlow = true)
    val rasterMs = (System.nanoTime() - startedAtNanos) / 1_000_000
    val texture = textureFromArgbPixels(pixels, sizePx)
    val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000
    Log.i(
        TAG_STAR_ADAPTER,
        "STAR: 日珥贴图 ${sizePx}x${sizePx} 已创建 ${elapsedMs}ms（烘焙 ${rasterMs}ms）",
    )
    return texture
}

/**
 * 日珥 / 针状体的发光色：光球色向白色插一点，再压亮度。
 *
 * 为什么不像日冕那样大幅提白（[coronaGlowColor] 是 0.55）：日珥是**色球的延伸**，
 * 温度比日冕低，谱线偏暖（太阳上就是 Hα 的粉红 / 参考图上的暖白）。
 * 提白 0.22 保留温度色相，又不至于像"一圈橙色火焰"。
 *
 * @param photosphereColor 光球基色（线性 RGB）
 */
fun limbGlowColor(photosphereColor: LinearRgb): LinearRgb =
    photosphereColor.lerp(LinearRgb(1f, 1f, 1f), LIMB_WHITENING).withBrightness(LIMB_BRIGHTNESS)

/**
 * 圆面外结构层的材质：加法混合、不写深度、不剔除背面。
 *
 * 与日冕同一条通道（[createGlowMaterial]），但基色单独给 —— 日冕偏白、日珥偏暖，
 * 共用一份基色会让两者在色相上糊成一团。
 *
 * @param texture 日珥贴图（灰度，强度在 RGB）
 * @param color 发光色（[limbGlowColor]）
 */
fun createLimbGlowMaterial(texture: TextureResource, color: LinearRgb): UnlitMaterial =
    createGlowMaterial(1f).apply {
        setBaseColor(Color4(color.red, color.green, color.blue, 1f))
        setBaseColorTexture(texture)
    }

/**
 * 生成**吸积盘亮环**贴图（灰度，强度写在 RGB、alpha 恒为 255）。
 *
 * 与 [createCoronaTexture] 同一套约定（同样的板、同样的归一化半径），
 * 差别只在逐纹素的强度函数来自 [com.spacetraveler.star.AccretionRing]：
 * 阴影内部为 0、轮廓处一圈细亮环、环外是逐渐变暗的盘面。
 *
 * 不能复用日冕贴图：日冕是放射状冕流，套到黑洞上会读成"会喷火的黑色圆点"
 * （见 `AccretionRing` 的文件头）。
 *
 * @param sizePx 边长（纹素）。1024：盘面在 14° 半角下约 1 纹素/屏幕像素，
 *   且吸积盘有细密的开普勒湍流条纹，降档会读成"糊掉的环"（与日冕的柔和渐变不同，
 *   所以两者分辨率不再共用一个常量）
 * @param seed 盘面条纹的相位种子（由天体名派生）
 */
fun createAccretionRingTexture(
    sizePx: Int = ACCRETION_RING_TEXTURE_SIZE_PX,
    seed: Long,
): TextureResource {
    val pixels = IntArray(sizePx * sizePx)
    val center = (sizePx - 1) * 0.5f
    val invCenter = 1f / center
    for (y in 0 until sizePx) {
        val dy = (y - center) * invCenter
        for (x in 0 until sizePx) {
            val dx = (x - center) * invCenter
            val radius = sqrt(dx * dx + dy * dy)
            val angle = atan2(dy.toDouble(), dx.toDouble())
            val level = (AccretionRing.intensityAt(radius, angle, seed) * 255f)
                .toInt()
                .coerceIn(0, 255)
            pixels[y * sizePx + x] = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
        }
    }
    val bitmap = Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
    return try {
        TextureResource.create(bitmap).also {
            Log.i(TAG_STAR_ADAPTER, "STAR: 吸积盘贴图 ${sizePx}x${sizePx} 已创建 线程=${Thread.currentThread().name}")
        }
    } finally {
        bitmap.recycle()
    }
}

/**
 * 由恒星颜色推出日冕的发光色。
 *
 * 日冕比光球**偏白偏冷**：光球是黑体谱，日冕是电子散射光球辐射再加上高温等离子体
 * 谱线，肉眼看更接近白。这里把基色向白色插值 [CORONA_WHITENING] 后再压亮度，
 * 避免日冕看起来像"一圈橙黄色的火"。
 *
 * @param photosphereColor 光球基色（线性 RGB）
 */
fun coronaGlowColor(photosphereColor: LinearRgb): LinearRgb =
    photosphereColor.lerp(LinearRgb(1f, 1f, 1f), CORONA_WHITENING).withBrightness(CORONA_BRIGHTNESS)

/**
 * 换星占位贴图的边长（纹素）。96² = 9 216 纹素，是 512² 的 3.5%。
 *
 * 为什么需要占位：贴图烘焙已搬出主线程（[StarSurfaceBakeJob]），但**作业不会在
 * 挂上星体的那一帧就绪**。若这期间用"无贴图的纯色圆盘"，换星会看到一次
 * "平饼 → 有米粒"的跳变；用 96² 的同一配方则只差清晰度，形状 / 颜色 / 临边昏暗
 * 全都在，观感上是"先糊后清"而不是"先错后对"。
 *
 * 96 的取值：模拟器实测烘焙约 605 ms × 3.5% ≈ 21 ms、上传约 305 ms × 3.5% ≈ 11 ms，
 * 合计约 30 ms（一帧量级）；而到达角径 0.7°–2° 时圆面在窗上只有几十像素，
 * 96 纹素已够 1 纹素/像素以上，看不出是低清版。
 */
const val PLACEHOLDER_TEXTURE_SIZE_PX = 96

/**
 * 日冕贴图边长（纹素）。512² = 1 MB。
 *
 * 2026-11-26 从 1024 降到 512：1024² 的 `TextureResource.create` 在模拟器上约 1 s
 * （4 MB 上传 + mip 链），而日冕是**横向缓变的加法渐变**，512 纹素铺在 1.72 R☉ 的板上
 * 已远超屏幕上可分辨的尺度（板最小时约 300 px，512 纹素仍有 1.7 纹素/像素）。
 */
const val CORONA_TEXTURE_SIZE_PX = 512

/**
 * 吸积盘亮环贴图边长（纹素）。1024² = 4 MB。
 *
 * 与 [CORONA_TEXTURE_SIZE_PX] 分开：吸积盘画在**同一块板上**，但盘面有细密的
 * 开普勒湍流条纹（每圈几十条纹），512 会读成"糊掉的环"；日冕是缓变渐变，
 * 可以用 512 省一半上传时间。两者不共用常量，改一个不会顺手改坏另一个。
 */
const val ACCRETION_RING_TEXTURE_SIZE_PX = 1024

/** 日冕向白色的插值比例。 */
private const val CORONA_WHITENING = 0.55f

/** 日珥向白色的插值比例（比日冕低：色球结构保留更多温度色相）。 */
private const val LIMB_WHITENING = 0.22f

/** 日珥整体亮度（加法层的峰值增量）。0.78：薄于日冕，但要能在暗背景上读成"结构"。 */
private const val LIMB_BRIGHTNESS = 0.78f

/** 日冕整体亮度（加法层的峰值增量）。0.85：冕流要能在窗面上压过背景星，又不把窗糊白。 */
private const val CORONA_BRIGHTNESS = 0.85f

/**
 * 圆面贴图是否按 sRGB 编码写入。
 *
 * `true`（默认）：`UnlitMaterial` 的基色贴图按 sRGB 解码，写入时做同样的编码，
 * 屏幕上拿到的就是配方里的线性亮度。
 * 若真机实测发现圆面整体偏亮（说明引擎把位图当线性用），把这里改 `false`。
 * **只改这一个开关，不要改配方**（否则贴图与预览会各说各话）。
 */
private const val SURFACE_TEXTURE_SRGB = true
