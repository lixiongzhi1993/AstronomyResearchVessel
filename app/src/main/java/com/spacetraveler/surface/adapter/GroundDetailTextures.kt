package com.spacetraveler.surface.adapter

import android.util.Log
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource

/**
 * 随 APK 打包的**照片地表细节贴图**（T4，2026-11-29）：3 m 见方的细土 + 碎石（实拍扫描）。
 *
 * ## 为什么是"细节层"而不是"地表贴图"
 *
 * T3 的地面底色由天体决定（生物群系色板 / 地球顶点色 / 地貌省）。同一套地表要在暖沙、
 * 冷岩、赭红火星上都成立，所以贴图只贡献**相对起伏**：片元里做
 * `albedo *= mix(1.0, texLum / MEAN_LUMINANCE, weight)`。带色相的原图会把火星染成灰地球。
 *
 * ## 两个尺度
 *
 * | 层 | 平铺边长 | 作用 |
 * | --- | --- | --- |
 * | 细节层（[TILE_M]） | 3.0 m | 颗粒、石缝、细土结构 |
 * | 宏观层（[MACRO_TILE_M]） | 11.1 m = 3.7 × 细节层 | 打散 3 m 网格在 30 m 外的重复感（同一张图的第二次取样，不引入第二份资产） |
 *
 * ## 三张常量为什么写死在这里
 *
 * | 常量 | 依据 |
 * | --- | --- |
 * | [TILE_M] = 3.0 | 资产物理边长（ambientCG Ground 系列惯例 3 m；API 对该系列不返回 `dimensionX`），必须与 `.usda` 里 `TexEastDot.in2 = 1/3.0` 一致，否则贴图会被拉伸 / 压缩 |
 * | [MACRO_TILE_M] = 11.1 | 3.7 × [TILE_M]。取非整数倍（3.7）是刻意的：整数倍会让两层的颗粒对齐，反而更像"同一张图放大了" |
 * | [MEAN_LUMINANCE] = 0.1483 | `tools/asset/make-ground-detail.py` 的输出（线性空间均值）；贴图按 sRGB 解码（[TextureEncoding.SRGB]），片元看到的是线性值。两层共用这一个均值（同源文件） |
 * | [ALBEDO_ASSET] / [NORMAL_ASSET] | `app/src/main/assets/ground/`，来源与许可见同目录 `SOURCE.md`（CC0） |
 *
 * ## 线程
 *
 * [load] 会走平台贴图加载（模拟器实测 `TextureResource.create(Bitmap)` 单次 800–919 ms，
 * KB C50），**只能在后台线程调**。加载一次后整个进程复用（两张 512² 图约 1 MB）。
 */
object GroundDetailTextures {
    private const val TAG = "GroundDetailTextures"

    /** 细节层贴图在世界里的物理边长（米）。与 `.usda` 的 `1/3.0` 必须一致。 */
    const val TILE_M = 3.0

    /**
     * 宏观层的平铺边长（米）= 3.7 × [TILE_M]。
     *
     * 3.7 是经验值：约 11 m 的明暗斑块在 5–40 m 视距里表现为"这片土略深 / 略浅"，
     * 而不是可数出的斑点。改成接近 1 的倍数会让两层纹理对齐、失去打散作用。
     */
    const val MACRO_TILE_M = 11.1

    /**
     * 宏观层的产品强度（0–1）。
     *
     * 0.55 的依据：宏观层的振幅乘上它之后，全场亮度标准差只增加约 3%（`surface macro`
     * 同机位 A/B 可测），但 30 m 外的网格感被压掉大半 —— 再往上就变成大块斑驳，
     * 比规则网格更假。
     */
    const val MACRO_STRENGTH = 0.55f

    /** 反照率贴图的亮度均值（**线性**空间；见 `ground/detail.txt` 与 [TextureEncoding.SRGB]）。 */
    const val MEAN_LUMINANCE = 0.1483f

    private const val ALBEDO_ASSET = "ground/detail_albedo_512.png"
    private const val NORMAL_ASSET = "ground/detail_normal_512.png"

    /**
     * 一对已创建的平台贴图。
     *
     * 生命周期 = 进程（`TerrainMeshPool` 不关它，见那里的注释）；进程退出由平台回收。
     */
    data class Bundle(val albedo: TextureResource, val normal: TextureResource)

    /**
     * 从 `assets/` 加载两张贴图并创建平台资源。
     *
     * @return `null` = 任一张加载失败（调用方降级为"没有细节层"，不抛异常）
     */
    fun load(): Bundle? {
        val albedo =
            create(ALBEDO_ASSET, TextureEncoding.SRGB)
                ?: run {
                    Log.w(TAG, "T4: 反照率贴图加载失败（$ALBEDO_ASSET），细节层不启用")
                    return null
                }
        val normal =
            create(NORMAL_ASSET, TextureEncoding.LINEAR)
                ?: run {
                    Log.w(TAG, "T4: 法线贴图加载失败（$NORMAL_ASSET），细节层不启用")
                    runCatching { albedo.close() }
                    return null
                }
        return Bundle(albedo = albedo, normal = normal)
    }

    /**
     * 建一张贴图资源。
     *
     * `mipmapMode = GENERATE_ALL` 是硬要求：3 m 贴图 512² ⇒ 5.9 mm/纹素，屏幕 1137 px/rad，
     * 10 m 处一个纹素只占 0.16 px。没有 mip 就是满屏摩尔纹（比豹纹更糟）。
     *
     * @param path `assets/` 下的相对路径
     * @param encoding 反照率走 sRGB 解码，法线必须是线性（解码过的法线方向全错）
     */
    private fun create(path: String, encoding: TextureEncoding): TextureResource? =
        runCatching {
            val option =
                TextureCreateOption().apply {
                    name = path
                    textureEncoding = encoding
                    mipmapMode = TextureMipmapMode.GENERATE_ALL
                }
            val created = TextureResource.load(path, LoadType.FROM_ASSETS, option)
            // **必须钉成全局资源**（BUG-0352，与 BUG-0112/0115/0199 同一机制）：
            // 本对象是进程级缓存，而槽位材质的 `close()` 会让平台连带关掉挂在它上面的贴图。
            // "启动游戏"重建世界、或换载体路径拆 rig 时都会关一次材质 ⇒ 少了这一句，
            // 下一次 `bindDetailToMaterial` 必然抛 `closed TextureResource`，
            // 细节层静默消失（每次 300+ 行警告）。
            runCatching { created.toGlobal() }
                .onFailure { Log.w(TAG, "T4: 贴图转全局资源失败($path) -> ${it.message}") }
            created
        }
            .onFailure { Log.w(TAG, "T4: TextureResource.load($path) 失败 -> ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
}
