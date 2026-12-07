package com.spacetraveler.surface.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.platform.TextureBinding
import com.spacetraveler.surface.CloudDeck
import com.spacetraveler.surface.SurfaceFrame
import com.spacetraveler.surface.cloud.CloudDomeTexture
import com.spacetraveler.surface.cloud.cloudDomeAnchorKeyOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * **贴图云穹顶**的载体：一张预烘好的云位图 + 一个铺满 `uv0` 的球面网格。
 *
 * ## 为什么单独一层
 *
 * 顶点色云穹顶（[cloudDomeMeshModel]）把不透明度与亮度烘在 12k 个顶点上，细节由插值给出；
 * 贴图版把同样的两个量烘进 768×193 个像素，屏幕上每像素直接采样。两者的几何**逐位一致**
 * （[buildCloudDomeGeometry] 唯一来源），所以切换实现时云的角位置不跳，
 * 变的只有清晰度与帧率。
 *
 * ## 时机
 *
 * 烘焙（逐像素体积步进）与 `TextureResource.create`（实测 800–900 ms，KB C50）
 * 都在**后台线程**上跑：主线程每帧只问一句"好了没"。落地那一刻屏幕上先没有云，
 * 烘完才出现 —— 与顶点色路径的行为一致（[SurfaceBandAssembly.ensureCloudDome]
 * 烘焙没完成时同样返回 `null`）。
 *
 * ## 键与失效
 *
 * 键 = (半径, 种子, 云量档, 落点格, 云带表)。云量按 1/100 量化：调云量的调试动作会重建，
 * 但飞行中 `cloudCoverage` 的末位抖动不会每帧重烘。
 *
 * @param scope 生命周期作用域（本 rig 的 `buildScope`；`release()` 时整体取消）
 */
internal class CloudDomeTextureLayer(private val scope: CoroutineScope) {

    /**
     * 一张可用的贴图云穹顶。
     *
     * @param mesh 球面网格（顶点色恒白，`uv0` 铺满）
     * @param texture 云位图（A = 不透明度、RGB = 相对亮度）
     */
    data class Ready(val mesh: MeshModel, val texture: TextureResource)

    /** 当前可用的那一份（`null` = 还没烘好 / 已释放）。 */
    private var ready: Ready? = null

    /** [ready] 对应的键（用来判断"这一份是不是本帧要的"）。 */
    private var readyKey: Key? = null

    /** 正在后台烘的那一份的键（`null` = 没有在烘）。 */
    private var pendingKey: Key? = null

    /** 正在后台烘的任务（换键 / 释放时取消）。 */
    private var pendingJob: Job? = null

    /** 已建的球面网格（半径不变就复用；`MeshResource` 的建件在调用方）。 */
    private var mesh: MeshModel? = null
    private var meshRadiusM: Float = Float.NaN

    /** 最近一次请求的键（`null` = 本帧不该有云）。 */
    private var requestedKey: Key? = null

    /**
     * 取本帧可用的贴图云穹顶：命中直接返回，否则起一次后台烘焙并返回 `null`。
     *
     * @param radiusM 球半径（米）
     * @param seed 天体种子
     * @param coverage 云量（0–1）
     * @param frame 落点当地 ENU 基（决定"天上这一片云是哪一片"）
     * @param deck 该天体的云带高度表
     * @return 可用的一份；烘焙未完成时 `null`（调用方应把云穹顶藏起来）
     */
    fun ensure(
        radiusM: Float,
        seed: Long,
        coverage: Double,
        frame: SurfaceFrame,
        deck: CloudDeck,
    ): Ready? {
        val key =
            Key(
                radiusM = radiusM,
                seed = seed,
                coverageBucket = Math.round(coverage * COVERAGE_BUCKETS_PER_UNIT),
                anchorKey = cloudDomeAnchorKeyOf(frame.anchorDirection),
                deckSource = deck.source,
            )
        requestedKey = key
        if (meshRadiusM != radiusM || mesh == null) {
            mesh = cloudTextureDomeMeshModel(radiusM)
            meshRadiusM = radiusM
        }
        val current = ready
        if (current != null && readyKey == key) return current
        if (pendingKey != key) startBake(key, seed, coverage, frame, deck)
        return null
    }

    /**
     * 本帧没有云（无大气 / 调试关云 / 预装期图层还没可见）：只是"本帧不请求"。
     *
     * ## 为什么不取消正在烘的任务（2026-12-06 修正）
     *
     * 原来这里会 `pendingJob?.cancel()`。预装期（停靠、还没穿门）恰好是
     * "pumpTerrainCover 起烘 → update 因图层不可见而 idle"交替跑，
     * 于是**每一次预烘都在起跑后几秒被取消**，真机日志里能看到同一份贴图反复
     * "开始后台烘焙"却永远到不了"已就绪"（一次烘 17 s，取消一次等于白付 17 s）。
     *
     * 烘完的贴图留着没有任何代价（没人用时它只是一张纹理），而取消的价格是
     * 重烘一次。所以这里只清 `requestedKey`，让任务自己跑完并落在 `ready` 上；
     * 真正"这份不要了"的判定由 `startBake` 在**完成时**用 `pendingKey != key` 做，
     * 那时才知道参数是不是已经变了。
     */
    fun idle() {
        requestedKey = null
    }

    /** 释放：取消未完成的任务 → 退役贴图 → 放掉引用。 */
    fun release() {
        pendingJob?.cancel()
        pendingJob = null
        pendingKey = null
        TextureBinding.retire(ready?.texture, "云贴图-释放")
        ready = null
        readyKey = null
        mesh = null
        meshRadiusM = Float.NaN
        requestedKey = null
    }

    /** 起一次后台烘焙（同一个键只起一次）。 */
    private fun startBake(
        key: Key,
        seed: Long,
        coverage: Double,
        frame: SurfaceFrame,
        deck: CloudDeck,
    ) {
        pendingJob?.cancel()
        pendingKey = key
        val describe =
            "种子=$seed 云量=${"%.2f".format(coverage)} 半径=${"%.1f".format(key.radiusM)}m " +
                "像素=${CloudDomeTexture.DEFAULT_WIDTH}×${CLOUD_DOME_MERIDIAN_SEGMENTS * CloudDomeTexture.HEIGHT_ROW_MULTIPLIER + 1}"
        Log.i(TAG, "T3-SKY: 贴图云开始后台烘焙 $describe")
        pendingJob =
            scope.launch(Dispatchers.Default) {
                val startedNanos = System.nanoTime()
                val bake =
                    CloudDomeTexture.bake(
                        widthPx = CloudDomeTexture.DEFAULT_WIDTH,
                        meridianSegments = CLOUD_DOME_MERIDIAN_SEGMENTS,
                        seed = seed,
                        coverage = coverage,
                        frame = frame,
                        deck = deck,
                    )
                val bakeMs = (System.nanoTime() - startedNanos) / NANOS_PER_MILLISECOND
                // 位图与贴图都在后台建：`TextureResource.create` 实测 800–900 ms（KB C50），
                // 留在主线程就是降落那一帧卡一秒。
                val bitmap = Bitmap.createBitmap(bake.argb, bake.widthPx, bake.heightPx, Bitmap.Config.ARGB_8888)
                val texture =
                    runCatching { TextureResource.create(bitmap) }
                        .onFailure {
                            Log.w(TAG, "T3-SKY: 贴图云建贴图失败 -> ${it.javaClass.simpleName}: ${it.message}")
                        }
                        .getOrNull()
                bitmap.recycle()
                if (texture == null) {
                    // 失败就清掉 pending：下一帧会再试一次（不刷屏，只在失败时打一行）
                    pendingKey = null
                    pendingJob = null
                    return@launch
                }
                if (pendingKey != key) {
                    // 参数已经变了（转场 / 换落点）：这一份没人要，直接退役
                    TextureBinding.retire(texture, "云贴图-过期")
                    return@launch
                }
                val totalMs = (System.nanoTime() - startedNanos) / NANOS_PER_MILLISECOND
                Log.i(
                    TAG,
                    "T3-SKY: 贴图云已就绪 $describe 烘焙=${bakeMs}ms 总=${totalMs}ms " +
                        "有云像素=${"%.1f".format(bake.opaqueShare * 100)}% " +
                        "最大不透明度=${"%.3f".format(bake.maxAlpha)}",
                )
                val previous = ready
                ready = Ready(mesh = mesh ?: cloudTextureDomeMeshModel(key.radiusM), texture = texture)
                readyKey = key
                pendingKey = null
                pendingJob = null
                // 换下来的旧图延迟关：平台可能还有一次写入在排队（BUG-0237）
                TextureBinding.retire(previous?.texture, "云贴图-换图")
            }
    }

    /**
     * 烘焙键：决定"这张贴图对应哪一片天空"。
     *
     * @param radiusM 球半径（米）
     * @param seed 天体种子
     * @param coverageBucket 云量（乘以 [COVERAGE_BUCKETS_PER_UNIT] 后取整）
     * @param anchorKey 落点格（[cloudDomeAnchorKeyOf]）
     * @param deckSource 云带高度表的来源标签（不同天体不同；不要用 `CloudDeck` 本体做键 ——
     *   它的字段含 `DoubleArray`，`data class` 的 `equals` 对数组是**引用比较**，
     *   每帧新建的档位对象会让键永远不命中、每帧重烘）
     */
    private data class Key(
        val radiusM: Float,
        val seed: Long,
        val coverageBucket: Long,
        val anchorKey: Long,
        val deckSource: String,
    )

    /** 云量量化：1/100 档（0.01 的云量差在画面上看不出来，但会让键每帧变一次）。 */
    private companion object {
        const val TAG = "SpaceTraveler"
        const val COVERAGE_BUCKETS_PER_UNIT = 100.0
        const val NANOS_PER_MILLISECOND = 1_000_000L
    }
}
