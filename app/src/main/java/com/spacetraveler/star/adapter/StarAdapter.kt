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
import com.spacetraveler.star.StarCorona
import com.spacetraveler.star.StarMeshData
import com.spacetraveler.star.StarSphere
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
 * | 光球 | `OPAQUE` | **是** | 恒星是实心光源，必须挡住背景星。此前的天体层是加法混合，背景星会**透过太阳** |
 * | 日冕 / 日珥 | `ADD` | 否 | 发光叠加，不参与遮挡；写深度会把后面的日珥互相挡掉 |
 *
 * ## 贴图为什么是 1024 而不是 64
 *
 * 64×64 铺到 25° 半角（约 1000 px 直径）上是**一个纹素 10 像素** ——
 * 这正是负责人 2026-11-02 反馈"看起来像一个像素光球"的直接原因。
 * 1024² 约 1 纹素/像素，4 MB 显存；KB 05 C18 的红线是 4096×2048 级会 OOM，
 * 1024² 远在安全区。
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
        // uv0 只有公告板需要；光球没有 UV，传空列表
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
 * @param boundingBox 包围盒（单位球给 1.05，公告板按半边长给）
 * @param name 资源名（出现在平台日志里，便于排查泄漏）
 */
fun createStarMeshResource(mesh: StarMeshData, boundingBox: BoundingBox, name: String): MeshResource =
    MeshResource.createWithMeshModel(createStarMeshModel(mesh), boundingBox, name)

/**
 * 单位球的包围盒。
 *
 * 光球网格建的是**单位球**，实际尺寸靠 `setScaleVector` 放大，所以包围盒也必须是
 * 单位量级。取 1.05 倍留一点余量：包围盒只参与视锥剔除，不影响绘制。
 */
fun unitStarBoundingBox(): BoundingBox =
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
 * 光球材质：**不透明 + 写深度**。
 *
 * 基色必须显式设成白色（`UnlitMaterial` 的默认基色不保证是白，不是白时顶点色会被
 * 乘成接近黑 —— `surface/adapter` 踩过同一条）。
 */
fun createPhotosphereMaterial(): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColor(Color4(1f, 1f, 1f, 1f))
        setCullingMode(MaterialCullingMode.BACK)
        setDepthTest(true)
        setDepthWrite(true)
        setApplyToneMapping(false)
        setOpacity(1f)
    }

/**
 * 发光层材质（日冕 / 日珥）：加法混合、不写深度。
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
 * 生成**日冕**贴图（灰度，强度写在 RGB、alpha 恒为 255）。
 *
 * alpha 恒为 255 是两条理由的叠加：加法混合下两种实现结果一致；且**几乎全透明的
 * 位图 `TextureResource.create` 会报 `INVALID_CONTENT`**（`StarGlareTexture.kt` 有记录）。
 *
 * @param sizePx 边长（纹素）。1024 供 25° 半角使用，约 1 纹素/屏幕像素
 * @param seed 冕流相位种子
 * @param discEdgeRatio 圆面在这张图里的归一化半径
 */
fun createCoronaTexture(
    sizePx: Int = CORONA_TEXTURE_SIZE_PX,
    seed: Long,
    discEdgeRatio: Float = StarCorona.DISC_EDGE_RATIO,
): TextureResource {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(sizePx * sizePx)
    val center = (sizePx - 1) * 0.5f
    val invCenter = 1f / center
    for (y in 0 until sizePx) {
        val dy = (y - center) * invCenter
        for (x in 0 until sizePx) {
            val dx = (x - center) * invCenter
            val radius = sqrt(dx * dx + dy * dy)
            val angle = atan2(dy.toDouble(), dx.toDouble())
            val level = (StarCorona.intensityAt(radius, angle, seed, discEdgeRatio) * 255f)
                .toInt()
                .coerceIn(0, 255)
            pixels[y * sizePx + x] = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
        }
    }
    bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
    val texture = TextureResource.create(bitmap)
    bitmap.recycle()
    Log.i(TAG_STAR_ADAPTER, "STAR: 日冕贴图 ${sizePx}x${sizePx} 已创建")
    return texture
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
 * @param sizePx 边长（纹素）。1024 与日冕一致：14° 半角下约 1 纹素/屏幕像素
 * @param seed 盘面条纹的相位种子（由天体名派生）
 */
fun createAccretionRingTexture(
    sizePx: Int = CORONA_TEXTURE_SIZE_PX,
    seed: Long,
): TextureResource {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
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
    bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
    val texture = TextureResource.create(bitmap)
    bitmap.recycle()
    Log.i(TAG_STAR_ADAPTER, "STAR: 吸积盘贴图 ${sizePx}x${sizePx} 已创建")
    return texture
}

/**
 * 生成**日珥弧**贴图（灰度，强度在 RGB）。
 *
 * @param sizePx 边长（纹素）。512 足够：一条弧在窗面上只有一两百像素
 * @param thickness 弧线宽（归一化）
 * @param apexHeight 弧顶高度（归一化）
 * @param tilt 横向偏移（-1..1）
 */
fun createProminenceTexture(
    sizePx: Int = PROMINENCE_TEXTURE_SIZE_PX,
    thickness: Float = PROMINENCE_THICKNESS,
    apexHeight: Float = StarCorona.PROMINENCE_APEX_DEFAULT,
    tilt: Float = 0.15f,
): TextureResource {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(sizePx * sizePx)
    val invLast = 1f / (sizePx - 1).toFloat()
    for (y in 0 until sizePx) {
        // 位图的 y 向下，而 UV 的 v 向上：翻转以保证"弧从下边升起"
        val v = 1f - y * invLast
        for (x in 0 until sizePx) {
            val u = x * invLast
            val level = (StarCorona.prominenceIntensityAt(u, v, thickness, apexHeight, tilt) * 255f)
                .toInt()
                .coerceIn(0, 255)
            pixels[y * sizePx + x] = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
        }
    }
    bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
    val texture = TextureResource.create(bitmap)
    bitmap.recycle()
    Log.i(TAG_STAR_ADAPTER, "STAR: 日珥贴图 ${sizePx}x${sizePx} 已创建")
    return texture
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
 * 由恒星颜色推出日珥（耀斑）的发光色：比日冕更亮更白，因为它是最热的等离子体。
 *
 * @param photosphereColor 光球基色（线性 RGB）
 */
fun prominenceGlowColor(photosphereColor: LinearRgb): LinearRgb =
    photosphereColor.lerp(LinearRgb(1f, 1f, 1f), PROMINENCE_WHITENING).withBrightness(PROMINENCE_BRIGHTNESS)

/** 日冕贴图边长（纹素）。1024² = 4 MB，红字风险见文件头。 */
const val CORONA_TEXTURE_SIZE_PX = 1024

/** 日珥贴图边长（纹素）。 */
const val PROMINENCE_TEXTURE_SIZE_PX = 512

/** 日冕向白色的插值比例。 */
private const val CORONA_WHITENING = 0.55f

/** 日冕整体亮度（加法层的峰值增量）。0.85：冕流要能在窗面上压过背景星，又不把窗糊白。 */
private const val CORONA_BRIGHTNESS = 0.85f

/** 日珥向白色的插值比例。 */
private const val PROMINENCE_WHITENING = 0.80f

/** 日珥整体亮度。比日冕亮，但面积小得多，不会压过圆面。 */
private const val PROMINENCE_BRIGHTNESS = 0.85f

/** 日珥弧的线宽（归一化）。0.05 约等于贴图的 1/20，看起来是一条"环"而不是一条带。 */
private const val PROMINENCE_THICKNESS = 0.05f

