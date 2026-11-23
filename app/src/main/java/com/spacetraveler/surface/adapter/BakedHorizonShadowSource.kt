package com.spacetraveler.surface.adapter

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.HorizonGrid
import com.spacetraveler.surface.HorizonMap
import com.spacetraveler.surface.HorizonMapFrame
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.TerrainHeightField
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * **真烘焙**的地平线图数据源：按玩家位移烘一张 512² × 8 方位的地平线图，打包成 3 张 RGB 贴图。
 *
 * ## 时序（三段，跨两个线程）
 *
 * ```
 * 主线程 ensure()：判据（换天体 / 首帧 / 位移 ≥ 512 m）→ 起一个后台协程 → 返回 null（这次没新图）
 * 后台线程        ：采 512² 个方向的高程 → HorizonMap.bake（上凸包，O(N)）
 * 主线程 ensure()：取到烘好的字节流 → 打包 3 张 ARGB → TextureResource → 返回 HorizonShadowUpdate
 * ```
 *
 * 中间那一步不占主线程（2.1 M 次单调栈操作），所以位移跨阈值的那一帧不会掉帧；
 * 代价是"跨阈值后要等一帧才有新图"，期间画面继续用旧图（设计文档 §5 L2：不闪、不空）。
 *
 * ## 为什么不在这里造 `TextureResource`
 *
 * SDK 的资源创建要与渲染侧同一线程时序，后台线程造容易撞上"资源还没注册就被绑定"。
 * 所以后台只算**字节**，`ensure`（主线程）里才 `Bitmap.createBitmap` + `TextureResource.create`。
 *
 * ## 降级（四条都指向"没有阴影"，设计文档 §5）
 *
 * | 情形 | 行为 |
 * | --- | --- |
 * | 还没烘过 / 正在烘 | 返回 `null`，材质保持占位图（全 0 ⇒ 阴影项 1） |
 * | 采样 / 烘焙抛异常 | 打日志、清掉"上次中心"（下次重试），返回 `null` |
 * | 贴图创建失败（OOM） | 返回 `null`，下一个阈值再试 |
 * | 强制常量仰角（[HorizonShadowControls]） | 走常量分支，不烘图 |
 *
 * @param controls 运行期控制面（强制仰角 / 烘焙读数）。只读，不在这里改强制值
 * @param scope 烘焙协程的作用域，跟着 rig / 组合根的生命周期走
 * @param resolution 栅格边长（纹素数）。产品 512；测试可调小，但**必须与着色器的
 *   `SPAN / cellM` 约定一致**（[HorizonMap.CELL_M] 由它派生）
 */
class BakedHorizonShadowSource(
    private val controls: HorizonShadowControls,
    private val scope: CoroutineScope,
    private val resolution: Int = HorizonMap.RESOLUTION,
) : HorizonShadowSource {

    /** 烘焙序号：每起一次烘焙 +1，写进 [HorizonMapFrame.bakedAtSerial]（只用于日志与读数）。 */
    private var serial = 0L

    /** 上一次**成功**烘焙（或正在烘）的观察者位置；`null` = 还没烘过 / 被强制常量覆盖过。 */
    private var lastCenterBodyM: DoubleVec3? = null

    /** 上一次烘焙对应的天体种子；`null` = 还没烘过。换天体必须重烘（高度场换了）。 */
    private var lastBodySeed: Long? = null

    /** 是否有烘焙在跑。主线程写、后台读完写，所以要 `@Volatile`。 */
    @Volatile
    private var inFlight = false

    /** 后台烘完、等主线程取走的结果。后台写、主线程读，所以要 `@Volatile`。 */
    @Volatile
    private var pending: BakeResult? = null

    /** 上一次发出的强制仰角；`null` + [forcedEmittedValid] = false 表示"当前不是常量模式"。 */
    private var forcedEmittedDeg: Float? = null

    /** [forcedEmittedDeg] 是否有效（用来区分"没发过"与"发过 0°"）。 */
    private var forcedEmittedValid = false

    override fun ensure(
        observerBodyM: DoubleVec3,
        body: BodyScale,
        field: TerrainHeightField,
    ): HorizonShadowUpdate? {
        val forced = controls.forcedElevationDeg
        if (forced != null) return ensureForced(forced)
        forcedEmittedValid = false

        pending?.let { result ->
            pending = null
            val textures = createTextures(result.channels) ?: return null
            // 最高仰角 = 这张图里最小的「太阳要低到什么程度才可能出现阴影」。
            // 它把两类"没有阴影"分开：图全 0（地形本来就平 / 取样基错）与图非 0 但太阳还太高。
            val maxEncoded = result.channels.maxOf { it.toInt() and 0xFF }
            val maxElevationDeg = HorizonMap.decodeElevationDeg(maxEncoded)
            // 图中心（= 观察者脚下）八个方位的仰角：判"8° 太阳下这个落点本来就该没有山影"用。
            // 若这八个值都远低于太阳仰角，画面不变是正确地形的结果，不是取样基坏了。
            val centerTexel = (resolution / 2) * resolution + resolution / 2
            val centerDegrees =
                (0 until HorizonMap.AZIMUTH_COUNT).joinToString(",") { azimuth ->
                    val encoded =
                        result.channels[azimuth * resolution * resolution + centerTexel].toInt() and 0xFF
                    "%.1f".format(HorizonMap.decodeElevationDeg(encoded))
                }
            Log.i(
                TAG,
                "HORIZON: 贴图就绪 序号=${result.frame.bakedAtSerial} 张数=${textures.size} " +
                    "用时=${"%.1f".format(controls.lastBakeMillis)}ms " +
                    "最高仰角=${"%.2f".format(maxElevationDeg)}°（字节=$maxEncoded）" +
                    " 中心八方位=[$centerDegrees]",
            )
            return HorizonShadowUpdate(textures, result.frame)
        }

        if (inFlight) return null
        if (!HorizonGrid.shouldRebake(lastCenterBodyM, lastBodySeed, observerBodyM, body.seed)) return null
        startBake(observerBodyM, body, field)
        return null
    }

    /**
     * 常量分支：仰角变了才重新出图。
     *
     * 为什么必须每次都清 [lastCenterBodyM]：从"常量 90°"切回真烘焙时，如果中心还留着，
     * `shouldRebake` 会以为"刚烘过"而不动 —— 画面会一直停在常量图上，看起来像"切不回去"。
     *
     * 为什么不复用上一次的常量贴图：旧图在换值时已经被池子关掉（`TerrainMeshPool` 在绑新图后
     * 释放旧图），复用一个已释放的资源会拿到一张**全黑**贴图，表现为"切到常量反而没有阴影"。
     */
    private fun ensureForced(elevationDeg: Float): HorizonShadowUpdate? {
        if (forcedEmittedValid && forcedEmittedDeg == elevationDeg) return null
        forcedEmittedDeg = elevationDeg
        forcedEmittedValid = true
        lastCenterBodyM = null
        lastBodySeed = null
        val texture = createConstantTexture(elevationDeg) ?: return null
        return HorizonShadowUpdate(List(HORIZON_TEXTURE_SLOTS) { texture }, frame = null)
    }

    private fun startBake(observerBodyM: DoubleVec3, body: BodyScale, field: TerrainHeightField) {
        val centerDirection = observerBodyM.normalized()
        val centerHeightM = field.heightM(centerDirection)
        val frame =
            HorizonMapFrame.of(
                centerDirection = centerDirection,
                radiusM = body.radiusM,
                heightM = centerHeightM,
                serial = ++serial,
            )
        val cellM = HorizonMap.SPAN_M / resolution
        // 有液态水海洋时把水下压平（海面是平的，不制造仰角）；干天体保留盆地边缘的遮挡
        val seaFloorM = if (body.climate.hasLiquidWater) 0f else Float.NEGATIVE_INFINITY
        lastCenterBodyM = observerBodyM
        lastBodySeed = body.seed
        inFlight = true
        scope.launch(Dispatchers.Default) {
            try {
                val started = System.nanoTime()
                val heights = FloatArray(resolution * resolution)
                // 采样是瓶颈：`heightM` 单次约 60 µs（**模拟器**实测 512² ≈ 15 s，
                // 桌面 JVM 单纹素 2.6 µs，即模拟器 CPU 比宿主慢一个量级，不能当真机预算），
                // 行与行互不依赖，按行切带并行；结果与单线程逐位相同（每行只写自己的下标）。
                // 带数取"核数 − 1"：留一个核给建块 / 上传，不能让烘焙把流式线程饿死。
                // 模拟器上实测并行**没有**加速（guest vCPU 被宿主时间片串行化），
                // 真机多核才有意义 —— 这条结论按"模拟器已验证 / 真机未验证"记档。
                val bands = bakeBandCount()
                val heightAt = { direction: DoubleVec3 -> field.heightM(direction) }
                coroutineScope {
                    (0 until bands).map { band ->
                        async(Dispatchers.Default) {
                            HorizonGrid.sampleRowsInto(
                                heights = heights,
                                resolution = resolution,
                                rowStart = resolution * band / bands,
                                rowEnd = resolution * (band + 1) / bands,
                                cellM = cellM,
                                bodyRadiusM = body.radiusM,
                                centerDirection = frame.centerDirection,
                                eastBody = frame.eastBody,
                                northBody = frame.northBody,
                                heightAt = heightAt,
                            )
                        }
                    }.awaitAll()
                }
                val sampledNanos = System.nanoTime()
                val channels = HorizonMap.bake(heights, resolution, cellM, seaFloorM)
                val bakedNanos = System.nanoTime()
                val sampleMillis = (sampledNanos - started) / 1_000_000.0
                val bakeMillis = (bakedNanos - sampledNanos) / 1_000_000.0
                val millis = (bakedNanos - started) / 1_000_000.0
                controls.recordBake(millis, frame.bakedAtSerial, observerBodyM)
                pending = BakeResult(channels = channels, frame = frame)
                Log.i(
                    TAG,
                    "HORIZON: 烘焙 ${resolution}x$resolution 8方位 用时=${"%.1f".format(millis)}ms " +
                        "（采样=${"%.1f".format(sampleMillis)}ms/${bands}带 凸包=${"%.1f".format(bakeMillis)}ms）" +
                        "序号=${frame.bakedAtSerial}",
                )
            } catch (t: Throwable) {
                // 失败不留"上次中心"，下一个阈值会重试；画面继续用旧图（没有旧图 = 无阴影）
                lastCenterBodyM = null
                Log.w(TAG, "HORIZON: 烘焙失败 -> ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                inFlight = false
            }
        }
    }

    /** 把方位优先的字节流打包成 3 张不透明 ARGB 贴图；任一张失败就整批放弃（L0 降级）。 */
    private fun createTextures(channels: ByteArray): List<TextureResource>? =
        runCatching {
            (0 until HorizonMap.TEXTURE_COUNT).map { index ->
                val pixels = HorizonMap.packArgb(channels, resolution, index)
                val bitmap = Bitmap.createBitmap(pixels, resolution, resolution, Bitmap.Config.ARGB_8888)
                TextureResource.create(bitmap)
            }
        }.onFailure {
            Log.w(TAG, "HORIZON: 贴图创建失败 退：无自阴影 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()

    /** 一张填满 [elevationDeg] 的常量图（取证用）。失败返回 `null`（= 这一次不出图）。 */
    private fun createConstantTexture(elevationDeg: Float): TextureResource? {
        val encoded = HorizonMap.encodeElevationDeg(elevationDeg).toInt() and 0xFF
        return runCatching {
            val bitmap =
                Bitmap.createBitmap(resolution, resolution, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.argb(0xFF, encoded, encoded, encoded))
                }
            TextureResource.create(bitmap)
        }.onFailure {
            Log.w(TAG, "HORIZON: 常量图创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    /** 后台烘好的一批字节 + 它对应的世界位置（两者必须一起换，见 [HorizonShadowUpdate]）。 */
    private class BakeResult(val channels: ByteArray, val frame: HorizonMapFrame)

    /**
     * 采样并行带数：核数 − 1（至少 1，至多 [MAX_BAKE_BANDS]）。
     *
     * 为什么减一：烘焙与地形建块 / 贴图上传共用 `Dispatchers.Default`，
     * 把核全占了会让"跨阈值那一帧"的建块排到烘焙后面（这一步本来是后台的，不该抢前台）。
     */
    private fun bakeBandCount(): Int {
        val cores = Runtime.getRuntime().availableProcessors()
        return (cores - 1).coerceIn(1, MAX_BAKE_BANDS)
    }

    private companion object {
        /** 与其它地形模块同一个 tag，`adb logcat -s SpaceTraveler` 能一次收全。 */
        const val TAG = "SpaceTraveler"

        /** 贴图张数：8 个方位 / 每张 3 个 = 3 张。 */
        const val HORIZON_TEXTURE_SLOTS = 3

        /** 并行带数上限：再多也只是多几次任务切换，采样是纯 CPU 循环。 */
        const val MAX_BAKE_BANDS = 8
    }
}
