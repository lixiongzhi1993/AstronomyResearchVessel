package com.spacetraveler.surface.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.BodySkinAtlas
import com.spacetraveler.surface.BodySkinAtlasBake
import com.spacetraveler.surface.BodySkinEquirect
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.CubeSphereAtlas

/**
 * [BodySkinAtlas] → 平台贴图，并**按天体缓存**。
 *
 * ## 为什么必须缓存
 *
 * `TextureResource.create(Bitmap)` 在模拟器上单次 **800–919 ms**（KB C50），
 * 而 S 壳与 T1 代理都要用同一张图集。不缓存就会为一个天体上传两次，
 * 进/出 T1 带各一次。
 *
 * ## 为什么升到 `global`
 *
 * 与 `PlanetProxyMeshCache` 同一个坑（BUG-0112）：贴图只被材质间接引用时，
 * 平台可能在实体被摘除后把资源关掉；再进 T1 带就是"贴图已关闭"。
 * `toGlobal()` 把生命周期钉到进程级，代价是这些图集**永不回收** ——
 * 因此缓存只保留最近 [MAX_CACHED_BODIES] 颗，且淘汰时**不 close**
 * （可能仍被某个正在淡出的代理引用；关掉会让画面闪黑）。
 *
 * ## 键为什么只有种子
 *
 * 图集内容 = `(种子, 大气, 气候, 高度场)`。前三个都在 [BodyScale] 里；
 * 高度场在 P1 里随天体唯一（`terrainReliefProvider` 换 `earth-dem` 时**不**换键）。
 * 换地形实现后要新图集，用调试指令 `skin atlas off/on` 触发重建（见 `DebugSwitches`）。
 */
object BodySkinAtlasTextures {

    /** 最多缓存几颗天体（每张约 1.6 MB：1548 × 258 × 4）。 */
    const val MAX_CACHED_BODIES = 4

    private val cache = object : LinkedHashMap<Long, TextureResource>(MAX_CACHED_BODIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, TextureResource>?): Boolean =
            size > MAX_CACHED_BODIES
    }

    /** 等距圆柱皮肤缓存（P1b）：键同为 `body.seed`，与立方球图集**不共用**。 */
    private val equirectCache = object : LinkedHashMap<Long, TextureResource>(MAX_CACHED_BODIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, TextureResource>?): Boolean =
            size > MAX_CACHED_BODIES
    }

    /**
     * 后台烘焙线程（单线程、守护）。
     *
     * ## 为什么必须有这一层（BUG-0377）
     *
     * 真机实测单张立方球图集 **烘焙 19 170 ms**（1548×258 = 39.9 万纹素，每纹素 5 次云场面积平均），
     * 而调用点是球面代理的**每帧**建件路径 ⇒ 主线程被按住 19 s ⇒ `Input dispatching timed out`。
     * 圆面那份（512×256 ≈ 13 万纹素）同理会按住 6 s 左右，一样越线。
     *
     * 与 BUG-0342（圆面图集 5 020 ms）是**同一失效类别、不同生产者**：那条的不变式是
     * 「主线程上不存在每纹素跑噪声的建图」，本条是它漏掉的第二、第三个生产者。
     */
    private val bakeExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "ST-BodySkin").apply { isDaemon = true }
        }

    /** 已排队 / 正在烘的键（`cube:种子:面边` / `eq:种子:宽x高`），用于去重。 */
    private val inFlight = HashSet<String>()

    /** 烘过但失败的键：不再每帧重排（否则失败一次就永久占满这个单线程）。`forget()` 清空。 */
    private val failed = HashSet<String>()

    /**
     * 每颗天体的图集**版本号**：每烘好一次 +1（立方球与等距圆柱各一份，互不影响）。
     *
     * 调用方把它放进建件缓存键里 ⇒ 图集晚到时键自然变化，代理网格 / S 壳 / 圆面会被
     * 重建一次并绑上新图集。没有这个版本号，"先按顶点色建、图集晚到"就永远升不了级
     * （键没变 ⇒ 缓存命中 ⇒ 再也不会读图集）。
     *
     * **为什么两份**：圆面吃等距圆柱、代理 / S 壳吃立方球。共用一个计数器会让"立方球烘好"
     * 白重建一次正在屏上的圆面（圆面重建 = 关掉重建，能省就省）。
     */
    private val cubeVersions = HashMap<Long, Int>()

    /** 等距圆柱（圆面用）的版本号；语义同 [cubeVersions]。 */
    private val equirectVersions = HashMap<Long, Int>()

    /** 该天体**立方球**图集的当前版本（0 = 还没烘好过任何一张）。 */
    fun versionOf(seed: Long): Int = synchronized(cubeVersions) { cubeVersions[seed] ?: 0 }

    /** 该天体**等距圆柱**皮肤的当前版本（0 = 还没烘好过任何一张）。 */
    fun equirectVersionOf(seed: Long): Int = synchronized(equirectVersions) { equirectVersions[seed] ?: 0 }

    /**
     * **主线程入口**：取已烘好的立方球图集；未命中就排一次后台烘焙并返回 `null`。
     *
     * 调用方拿到 `null` 必须走顶点色路径（**不是**黑球），下一帧起把 [versionOf] 放进缓存键，
     * 图集烘好后自动重建升级。
     */
    fun cachedTextureOf(
        field: TerrainHeightField,
        body: BodyScale,
        faceSize: Int = BodySkinAtlasBake.DEFAULT_FACE_SIZE,
    ): TextureResource? {
        synchronized(cache) { cache[body.seed]?.let { return it } }
        requestBake("cube:${body.seed}:$faceSize") { textureOf(field, body, faceSize) }
        return null
    }

    /**
     * **主线程入口**：取已烘好的等距圆柱皮肤；未命中就排一次后台烘焙并返回 `null`。
     *
     * 与 [cachedTextureOf] 同一条纪律（见其 KDoc），差别只在投影与缓存。
     */
    fun cachedEquirectOf(
        field: TerrainHeightField,
        body: BodyScale,
        width: Int = BodySkinAtlasBake.DEFAULT_EQUIRECT_WIDTH,
        height: Int = BodySkinAtlasBake.DEFAULT_EQUIRECT_HEIGHT,
    ): TextureResource? {
        synchronized(equirectCache) {
            equirectCache[body.seed]?.let { cached ->
                if (cached.valid) return cached
                runCatching { cached.close() }
                equirectCache.remove(body.seed)
            }
        }
        requestBake("eq:${body.seed}:${width}x$height") { equirectTextureOf(field, body, width, height) }
        return null
    }

    /**
     * 排一次后台烘焙（同一个键只排一次；失败过的键不再重排）。
     *
     * 线程纪律：`block` 在 `ST-BodySkin` 上跑，**不许**在里面碰 ECS 实体或 Compose 状态；
     * 它只做「算像素 + 建贴图 + 进缓存 + 版本 +1」。
     */
    private fun requestBake(key: String, block: () -> TextureResource?) {
        synchronized(inFlight) {
            if (failed.contains(key)) return
            if (!inFlight.add(key)) return
        }
        bakeExecutor.execute {
            val outcome = runCatching { block() }
            synchronized(inFlight) {
                inFlight.remove(key)
                if (outcome.getOrNull() == null) failed.add(key)
            }
            outcome.exceptionOrNull()?.let {
                // 烘焙线程上漏出去的 Throwable 会让单线程 executor 静默死掉（与 BUG-0342 同一条纪律）
                Log.w(TAG, "SKIN-ATLAS: 后台烘焙异常 键=$key -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
    }

    /**
     * 取一颗天体的图集贴图（首次调用会**阻塞**烘焙 + 上传）。
     *
     * **只能在后台线程调用**（`ST-BodySkin` / 测试）。产品路径一律用 [cachedTextureOf]：
     * 真机实测本方法一次 **19 170 ms**（BUG-0377），放主线程必然 ANR。
     *
     * @param field 高度场（提供大陆层带限高度）
     * @param body 天体尺度
     * @param faceSize 每面边长（纹素）
     * @return 贴图；建件失败返回 `null`（调用方退回顶点色路径）
     */
    fun textureOf(
        field: TerrainHeightField,
        body: BodyScale,
        faceSize: Int = BodySkinAtlasBake.DEFAULT_FACE_SIZE,
    ): TextureResource? {
        synchronized(cache) {
            cache[body.seed]?.let { return it }
        }
        val startedNanos = System.nanoTime()
        val atlas =
            runCatching { BodySkinAtlasBake.bake(field, body, faceSize) }
                .onFailure {
                    Log.w(TAG, "SKIN-ATLAS: 烘焙失败 种子=${body.seed} -> ${it.javaClass.simpleName}: ${it.message}")
                }
                .getOrNull() ?: return null
        val bakeMs = (System.nanoTime() - startedNanos) / 1_000_000.0
        val uploadStartedNanos = System.nanoTime()
        val texture =
            runCatching { upload(atlas) }
                .onFailure {
                    Log.w(TAG, "SKIN-ATLAS: 上传失败 种子=${body.seed} -> ${it.javaClass.simpleName}: ${it.message}")
                }
                .getOrNull() ?: return null
        val uploadMs = (System.nanoTime() - uploadStartedNanos) / 1_000_000.0
        synchronized(cache) {
            val existing = cache[body.seed]
            if (existing != null) {
                // 并发进来两次：用先到的那张，关闭自己这张（还没有材质引用它）
                runCatching { texture.close() }
                return existing
            }
            cache[body.seed] = texture
        }
        synchronized(cubeVersions) { cubeVersions[body.seed] = (cubeVersions[body.seed] ?: 0) + 1 }
        Log.i(
            TAG,
            "SKIN-ATLAS: ${atlas.describe()} 种子=${body.seed} 烘焙=${"%.1f".format(bakeMs)}ms" +
                " 上传=${"%.1f".format(uploadMs)}ms 缓存=${cache.size}/$MAX_CACHED_BODIES" +
                " 纹素=${CubeSphereAtlas.atlasWidth(faceSize)}x${CubeSphereAtlas.atlasHeight(faceSize)}",
        )
        return texture
    }

    /** 清空缓存（**不关闭**贴图：可能仍被材质引用）；同时允许失败过的键重试一次。 */
    fun forget() {
        synchronized(cache) { cache.clear() }
        synchronized(equirectCache) { equirectCache.clear() }
        synchronized(inFlight) { failed.clear() }
    }

    /**
     * 取一颗天体的**等距圆柱**皮肤贴图（P1b，给 `1.2°–60°` 圆面的 `AlbedoImage`）。
     *
     * **只能在后台线程调用**，产品路径用 [cachedEquirectOf]（理由同 [textureOf]）。
     *
     * 与 [textureOf] 分开缓存：两种投影的内容与尺寸都不同（立方球 1548×258 vs 512×256），
     * 不能共用一个键 —— 圆面需要的是 `DemUv` 能直接采的那种。
     *
     * **上传前把行序翻一次**：平台 image 采样是 bottom-up，而烘焙结果是"行 0 = 北极"
     * （与 `assets/earth/albedo_*` 同序）；不翻会把南北半球镜像过来。
     *
     * @param field 高度场（与代理 / S 壳同一份）
     * @param body 天体尺度
     * @param width 图宽（纹素）
     * @param height 图高（纹素）
     * @return 贴图；烘焙 / 上传失败返回 `null`（调用方退回程序化色板）
     */
    fun equirectTextureOf(
        field: TerrainHeightField,
        body: BodyScale,
        width: Int = BodySkinAtlasBake.DEFAULT_EQUIRECT_WIDTH,
        height: Int = BodySkinAtlasBake.DEFAULT_EQUIRECT_HEIGHT,
    ): TextureResource? {
        synchronized(equirectCache) {
            equirectCache[body.seed]?.let { cached ->
                if (cached.valid) return cached
                runCatching { cached.close() }
                equirectCache.remove(body.seed)
            }
        }
        val startedNanos = System.nanoTime()
        val skin =
            runCatching { BodySkinAtlasBake.bakeEquirect(field, body, width, height) }
                .onFailure {
                    Log.w(TAG, "SKIN-EQ: 烘焙失败 种子=${body.seed} -> ${it.javaClass.simpleName}: ${it.message}")
                }
                .getOrNull() ?: return null
        val bakeMs = (System.nanoTime() - startedNanos) / 1_000_000.0
        val texture =
            runCatching { uploadEquirect(skin) }
                .onFailure {
                    Log.w(TAG, "SKIN-EQ: 上传失败 种子=${body.seed} -> ${it.javaClass.simpleName}: ${it.message}")
                }
                .getOrNull() ?: return null
        synchronized(equirectCache) {
            val existing = equirectCache[body.seed]
            if (existing != null) {
                runCatching { texture.close() }
                return existing
            }
            equirectCache[body.seed] = texture
        }
        synchronized(equirectVersions) {
            equirectVersions[body.seed] = (equirectVersions[body.seed] ?: 0) + 1
        }
        Log.i(TAG, "SKIN-EQ: ${skin.describe()} 种子=${body.seed} 烘焙=${"%.1f".format(bakeMs)}ms")
        return texture
    }

    /** 一行读数（调试指令用）。 */
    fun describe(): String {
        val cubeCount = synchronized(cache) { cache.size }
        val equirectCount = synchronized(equirectCache) { equirectCache.size }
        val pendingCount = synchronized(inFlight) { inFlight.size }
        return "图集缓存=$cubeCount/$MAX_CACHED_BODIES 种子=${synchronized(cache) { cache.keys }}" +
            " 圆面皮肤=$equirectCount/$MAX_CACHED_BODIES 烘焙中=$pendingCount"
    }

    /**
     * 等距圆柱皮肤的位图上传（P1b）。
     *
     * 与 [upload] 的唯一差别是**行序翻转**：平台 image 采样是 bottom-up，
     * 而等距圆柱皮肤是"行 0 = 北极"，不翻会把南北半球镜像（纬度符号反了）。
     */
    private fun uploadEquirect(skin: BodySkinEquirect): TextureResource {
        val rowPixels = IntArray(skin.width)
        val flipped = IntArray(skin.width * skin.height)
        for (row in 0 until skin.height) {
            val sourceRow = skin.height - 1 - row
            System.arraycopy(skin.pixels, sourceRow * skin.width, rowPixels, 0, skin.width)
            System.arraycopy(rowPixels, 0, flipped, row * skin.width, skin.width)
        }
        val bitmap = Bitmap.createBitmap(skin.width, skin.height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(flipped, 0, skin.width, 0, 0, skin.width, skin.height)
        val created =
            try {
                TextureResource.create(bitmap)
            } finally {
                bitmap.recycle()
            }
        runCatching { created.toGlobal() }
        return created
    }

    private fun upload(atlas: BodySkinAtlas): TextureResource {
        val bitmap = Bitmap.createBitmap(atlas.width, atlas.height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(atlas.pixels, 0, atlas.width, 0, 0, atlas.width, atlas.height)
        val created =
            try {
                TextureResource.create(bitmap)
            } finally {
                bitmap.recycle()
            }
        // 钉到进程级：与网格代理同一条纪律（BUG-0112）
        runCatching { created.toGlobal() }
        return created
    }

    private const val TAG = "SpaceTraveler"
}
