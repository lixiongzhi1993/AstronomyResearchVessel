package com.spacetraveler.surface.adapter

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ImageBasedLightSource
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.StageEnvironmentLightingComponent
import com.pico.spatial.core.ecs.resource.ImageBasedLightingGenerationOption
import com.pico.spatial.core.ecs.resource.ImageBasedLightingSampleQuality
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.math.sRgbByteOfLinear
import com.spacetraveler.surface.SurfaceAmbientLight
import java.io.File
import java.io.FileOutputStream

/**
 * 把 [SurfaceAmbientLight] 落成地表 Stage 的**环境光**（`StageEnvironmentLightingComponent` + IBL 贴图）。
 *
 * ## 为什么需要它（与 [SystemLightRig] 的分工）
 *
 * `DirectionalLightComponent` 只照到法线朝向太阳的面。机腹朝下、背光壳板、夜侧
 * 只能靠**整个上半球的辐照**（IBL）。2026-11-24 实测：太阳 45°/2000 lx 时，
 * 机腹像素 `10.5/255` 与关灯时逐像素相同 —— 再加强平行光只会把受光面烧白。
 *
 * ## 贴图怎么来
 *
 * 平台只接受 `TextureResource`，而项目里没有可读回的辐照图，所以这里把纯函数
 * `SurfaceAmbientLight.equirectPixels` 产出的 ARGB 写进一张 PNG（`cacheDir`），
 * 再用 `TextureResource.load(..., FROM_STORAGE, ImageBasedLightingGenerationOption)` 让平台
 * 自己生成 cubemap（`desiredCubemapFaceSize` = 32）。**不**在运行时反复渲染天空。
 *
 * ## 为什么重建要节流
 *
 * 太阳在几分钟里几乎不动，而每次重建要走一次 PNG 编码 + 文件写 + GPU 上传。
 * 所以只在地平线色**量化后**真的变了、且距上次重建超过 [MIN_REBUILD_INTERVAL_NANOS] 时才重建。
 * 首帧必建（`lastSignature` 初值不可能命中）。
 *
 * ## 失败时怎么办
 *
 * 整条链路（写文件 / 加载 / 挂组件）都可能失败（平台版本差异、存储权限、IBL 生成器不支持）。
 * 失败只记一行日志并把本 rig 标记为不可用：画面退回"没有环境光"的既有观感，
 * **不**抛给 Stage，也**不**每帧重试（那会把日志刷满、还会卡帧）。
 *
 * ## 已实测（2026-11-24，模拟器）
 *
 * 1. 贴图下限 **128×64**（`INVALID_ARGS: Equirectangular map size insufficient`，见 [BITMAP_WIDTH]）。
 * 2. `intensityExponent` 是**强增益**、不是 0–1 比例；`1.0` 时几乎全黑（见
 *    [com.spacetraveler.surface.SurfaceAmbientLightModel.INTENSITY_EXPONENT] 的实测表）。
 * 3. 挂上组件是**替换**平台默认环境光，不是叠加：指数过低时画面比不挂更暗。
 * 4. 拆掉组件后再 `set` 同一实例**不生效**，重新打开必须重建（见 [lastLight]）。
 *
 * ## 仍未验证
 *
 * - 等距柱状贴图的**上下方向**：`EQUIRECT_TOP_IS_ZENITH` 一处开关。
 * - 真机是否同行为（当前只有模拟器数据）。
 */
class SurfaceAmbientRig private constructor(
    private val content: SpatialViewContent,
    private val entity: Entity,
    private val cacheFile: File,
) {

    /** 当前 IBL 贴图；重建时先关旧的，避免 GPU 内存泄漏。 */
    private var texture: TextureResource? = null

    /** 当前挂在实体上的组件；`null` = 已关（或还没建）。 */
    private var component: StageEnvironmentLightingComponent? = null

    /** 调试图层开关（`surface world env on|off`）。关掉 = 摘组件，不改贴图。 */
    private var enabled = true

    /** 上次重建用的量化签名；`0` 初值不可能由真实颜色命中（真实颜色至少亮一个通道）。 */
    private var lastSignature = 0

    /** 上次重建时刻（`System.nanoTime`）。 */
    private var lastRebuildNanos = Long.MIN_VALUE

    /** 整条链路是否已经判定不可用（失败后不再重试）。 */
    private var failed = false

    /** 一次性日志标记：挂上 / 关闭 / 失败各只记一次。 */
    private var loggedAttach = false

    /**
     * 每帧喂一次（廉价：签名没变就直接返回）。
     *
     * @param light 本帧的环境光参数（由 `SurfaceAmbientLightModel.of` 从穹顶地平线色算出）
     */
    fun update(light: SurfaceAmbientLight) {
        if (failed) return
        if (!enabled) return
        if (!light.isVisible) {
            setEnabled(false)
            Log.i(TAG_AMBIENT, "SURFACE-WORLD: 环境光关闭（天空辐照低于可见阈值，夜面 / 真空）")
            return
        }
        val signature = signatureOf(light)
        if (signature == lastSignature) return
        val now = System.nanoTime()
        if (lastRebuildNanos != Long.MIN_VALUE && now - lastRebuildNanos < MIN_REBUILD_INTERVAL_NANOS) return
        lastRebuildNanos = now
        if (!rebuild(light)) return
        lastLight = light
        lastSignature = signature
    }

    /**
     * 调试图层开关。
     *
     * @param value `true` = 挂上组件（按当前贴图）；`false` = 摘掉组件
     */
    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) {
            if (component != null) {
                runCatching { entity.components.remove(StageEnvironmentLightingComponent::class.java) }
                component = null
            }
            return
        }
        if (component != null) return
        val restoreLight = lastLight ?: return
        // 不复用旧组件实例：拆挂之后再 `set` 同一实例实测无效果（见 [lastLight] 注释）。
        rebuild(restoreLight)
    }

    /**
     * 最近一次喂进来的环境光参数。
     *
     * 用于"关掉再打开"：拆掉组件后平台不再持有它，同一实例重挂不保证生效
     * （2026-11-24 实测：`env off` → `env on` 后画面逐像素差 `0.000`），
     * 所以重新打开必须按这份参数**重建**组件与贴图。
     */
    private var lastLight: SurfaceAmbientLight? = null

    /** 当前环境光的强度指数；`null` = 还没建过（`surface world` 状态行用）。 */
    val intensityExponent: Float?
        get() = lastLight?.intensityExponent

    /** 当前下半球的地面反弹份额；`null` = 还没建过（`surface world` 状态行用）。 */
    val groundBounceShare: Float?
        get() = lastLight?.groundBounceShare

    /**
     * 调试用：改下半球的地面反弹份额并按新参数重建（`surface world env bounce <0…1>`）。
     *
     * 为什么要它：机腹朝下，理论上只吃下半球，而"下半球到底有没有在起作用"只能靠
     * **把这一半设成 0 前后对比**才能回答（2026-11-24 实测：机腹增益偏蓝，更像上半球渗下来）。
     * 与 [setIntensityExponent] 同一条实现路径：改参数 → 重建贴图 + 组件，不试图改既有实例。
     *
     * @param value 新的反弹份额（0–1，解析层已校验）
     * @return 是否重建成功；环境光还没喂过参数时返回 `false`
     */
    fun setGroundBounceShare(value: Float): Boolean {
        val current = lastLight ?: return false
        val updated = current.copy(groundBounceShare = value)
        failed = false
        if (!rebuild(updated)) return false
        lastLight = updated
        lastSignature = signatureOf(updated)
        lastRebuildNanos = System.nanoTime()
        enabled = true
        return true
    }

    /**
     * 调试用：改 `intensityExponent` 并按新参数重建（`surface world env exponent <f>`）。
     *
     * 平台无文档，只能实测标定。重建而不只是改字段：组件与贴图是**一起**提交的，
     * 只改 `component.intensityExponent` 不保证下一帧传到原生侧（与重新打开同一条教训）。
     *
     * @param value 新的强度指数（已验证过的语义待定，见 [SurfaceAmbientLight.intensityExponent]）
     * @return 是否重建成功；`null` 环境光还没喂过参数时返回 `false`
     */
    fun setIntensityExponent(value: Float): Boolean {
        val current = lastLight ?: return false
        val updated = current.copy(intensityExponent = value)
        failed = false
        if (!rebuild(updated)) return false
        lastLight = updated
        lastSignature = signatureOf(updated)
        lastRebuildNanos = System.nanoTime()
        enabled = true
        return true
    }

    /** Stage 拆除时调：摘实体、关贴图（幂等）。 */
    fun release() {
        runCatching { content.removeEntity(entity) }
            .onFailure { Log.w(TAG_AMBIENT, "SURFACE-WORLD: 环境光摘除失败 -> ${it.message}") }
        runCatching { texture?.close() }
        texture = null
        component = null
        lastLight = null
    }

    private fun rebuild(light: SurfaceAmbientLight): Boolean {
        val bitmap =
            runCatching { bitmapOf(light) }
                .onFailure { Log.w(TAG_AMBIENT, "SURFACE-WORLD: 环境光贴图生成失败 -> ${it.message}") }
                .getOrNull()
                ?: run {
                    failed = true
                    return false
                }
        val written =
            runCatching {
                FileOutputStream(cacheFile).use { stream -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream) }
            }
                .onFailure { Log.w(TAG_AMBIENT, "SURFACE-WORLD: 环境光贴图写盘失败 -> ${it.message}") }
                .getOrDefault(false)
        bitmap.recycle()
        if (!written) {
            failed = true
            return false
        }
        val loaded = runCatching { loadIblTexture() }
            .onFailure { Log.w(TAG_AMBIENT, "SURFACE-WORLD: 环境光 IBL 加载失败 -> ${it.message}") }
            .getOrNull()
        if (loaded == null) {
            failed = true
            return false
        }
        val previous = texture
        texture = loaded
        runCatching { previous?.close() }
        val built =
            runCatching {
                StageEnvironmentLightingComponent(
                    ImageBasedLightSource.Single(loaded),
                    light.intensityExponent,
                )
            }
                .onFailure { Log.w(TAG_AMBIENT, "SURFACE-WORLD: 环境光组件构造失败 -> ${it.message}") }
                .getOrNull()
        if (built == null) {
            failed = true
            return false
        }
        component = built
        val attached =
            runCatching { entity.components.set(built) }
                .onFailure { Log.w(TAG_AMBIENT, "SURFACE-WORLD: 环境光组件挂载失败 -> ${it.message}") }
                .isSuccess
        if (!attached) {
            failed = true
            return false
        }
        if (!loggedAttach) {
            loggedAttach = true
            Log.i(
                TAG_AMBIENT,
                "SURFACE-WORLD: 环境光已挂 天空=(${"%.3f".format(light.horizonSky.red)}, " +
                    "${"%.3f".format(light.horizonSky.green)}, ${"%.3f".format(light.horizonSky.blue)}) " +
                    "地面=(${"%.3f".format(light.groundBounce.red)}, ${"%.3f".format(light.groundBounce.green)}, " +
                    "${"%.3f".format(light.groundBounce.blue)}) 指数=${"%.2f".format(light.intensityExponent)} " +
                    "贴图=${BITMAP_WIDTH}×${BITMAP_HEIGHT} 面=${CUBEMAP_FACE_SIZE}",
            )
        }
        return true
    }

    private fun bitmapOf(light: SurfaceAmbientLight): Bitmap {
        val pixels = light.equirectPixels(BITMAP_WIDTH, BITMAP_HEIGHT, EQUIRECT_TOP_IS_ZENITH)
        return Bitmap.createBitmap(pixels, BITMAP_WIDTH, BITMAP_HEIGHT, Bitmap.Config.ARGB_8888)
    }

    /**
     * 用 IBL 生成通道加载贴图。
     *
     * `ImageBasedLightingGenerationOption` 让平台把等距柱状图烤成 cubemap：
     * 面尺寸 32 够用（环境光是低频项），`FAST` 采样质量在移动端足够。
     * `TextureEncoding.SRGB` 与写入的字节一致（写的是 sRGB 编码后的字节，见 `sRgbByteOfLinear`）。
     */
    private fun loadIblTexture(): TextureResource {
        val option =
            ImageBasedLightingGenerationOption().apply {
                name = "SurfaceAmbient"
                textureEncoding = TextureEncoding.SRGB
                colorSpace = TextureColorSpace.SRGB
                desiredCubemapFaceSize = CUBEMAP_FACE_SIZE.toLong()
                sampleQuality = ImageBasedLightingSampleQuality.FAST
            }
        return TextureResource.load(cacheFile.absolutePath, LoadType.FROM_STORAGE, option)
    }

    /**
     * 量化签名：地平线色与地面反弹色各 3 个 sRGB 字节。
     *
     * 用 sRGB 字节而不是线性浮点，是因为"8 位贴图分不出的差别"不值得重建一次贴图
     * （贴图本身就是按 sRGB 字节写的）。
     */
    private fun signatureOf(light: SurfaceAmbientLight): Int {
        var hash = 17
        hash = hash * 31 + sRgbByteOfLinear(light.horizonSky.red)
        hash = hash * 31 + sRgbByteOfLinear(light.horizonSky.green)
        hash = hash * 31 + sRgbByteOfLinear(light.horizonSky.blue)
        hash = hash * 31 + sRgbByteOfLinear(light.groundBounce.red)
        hash = hash * 31 + sRgbByteOfLinear(light.groundBounce.green)
        hash = hash * 31 + sRgbByteOfLinear(light.groundBounce.blue)
        // 天顶逐通道份额（V3）：它决定贴图上半球的色相，漏进签名会在换天体后
        // 继续用旧天顶色（"船体还带着上一颗行星的天顶蓝"）
        hash = hash * 31 + sRgbByteOfLinear(light.zenithShares.red)
        hash = hash * 31 + sRgbByteOfLinear(light.zenithShares.green)
        hash = hash * 31 + sRgbByteOfLinear(light.zenithShares.blue)
        return hash
    }

    companion object {

        /** 日志标签（与项目其它模块同一串）。 */
        private const val TAG_AMBIENT = "SpaceTraveler"

        /**
         * 等距柱状贴图宽（2:1，故高为宽的一半）。
         *
         * **下限由平台 IBL 生成器决定**：`TextureResource.load(..., ImageBasedLightingGenerationOption)`
         * 对小于 128×64 的等距柱状图直接返回
         * `INVALID_ARGS: Equirectangular map size insufficient. Minimum required dimensions: 128x64`
         * （2026-11-24 实测，首轮 64×32 加载失败）。环境光是低频项，128×64 已经远超需要。
         */
        private const val BITMAP_WIDTH = 128

        /** 等距柱状贴图高（= 宽的一半，满足平台 128×64 下限）。 */
        private const val BITMAP_HEIGHT = 64

        /** 生成的 cubemap 单面尺寸（像素）。 */
        private const val CUBEMAP_FACE_SIZE = 32

        /** 等距柱状贴图行 0 是否天顶（平台无文档，实测项，见类注释）。 */
        private const val EQUIRECT_TOP_IS_ZENITH = true

        /**
         * 两次重建的最小间隔。
         *
         * 2 s：太阳移动 2 s 内的天顶角变化小于 0.01°，量化后签名通常不变；
         * 这里兜住"签名抖动"（云 / 地平线色在晨昏段变化快）导致的频繁重建。
         */
        private const val MIN_REBUILD_INTERVAL_NANOS = 2_000_000_000L

        /**
         * 在 Stage 世界里建一个**没有组件**的环境光实体。
         *
         * 实体先建、组件后挂：这样"关灯"只需摘组件，不必删实体（删了再建要走一次实体创建）。
         *
         * @param context 应用上下文（写 `cacheDir` 用）
         * @param content Stage 世界
         * @return 装配好的 rig；实体建不出来时返回 `null`（画面退回没有环境光）
         */
        fun attach(context: Context, content: SpatialViewContent): SurfaceAmbientRig? =
            runCatching {
                val entity =
                    Entity().apply {
                        setName("SurfaceAmbientLight")
                    }
                content.addEntity(entity)
                val cacheFile = File(context.cacheDir, "surface-ambient-equirect.png")
                SurfaceAmbientRig(content, entity, cacheFile)
            }
                .onFailure {
                    Log.w(TAG_AMBIENT, "SURFACE-WORLD: 环境光实体建不出来（画面无环境光）-> ${it.message}")
                }
                .getOrNull()
    }
}
