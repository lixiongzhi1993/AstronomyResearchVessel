package com.spacetraveler.universe.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import kotlinx.coroutines.delay
import kotlin.math.sqrt

/**
 * R5 探针：**空间渲染资源池的容量、`close()` 是否归还、以及它会不会自愈**。
 *
 * ## 问题背景
 *
 * 空间渲染资源（`TextureResource` / `MeshResource`）不在应用堆里，而在系统服务
 * `com.pico.spatial.runtime` 的**独立内存池**里。池子满时 `TextureResource.create`
 * 抛 `ResourceLoadingException{NO_MEMORY}`，应用随即崩（KB C30）。
 *
 * 「应用启动时清理一下」这个思路不成立：池子在**另一个进程**里，
 * 应用既没有 API 读它、也不能调它清空（`am force-stop com.pico.spatial.runtime` 无效，
 * `kill` 需要 root，模拟器是 production build 拿不到）。应用侧唯一能做的动作是
 * **自己建的资源用完调 `close()`**，以及**少建、复用**。
 *
 * 所以必须实测三件事，否则"加 close"只是安慰剂：
 *
 * 1. 池子容量多大？
 * 2. `close()` 之后池子里的账是不是真的减了？
 * 3. 应用进程死掉后，池子会不会自己回收？（决定"反复装包"到底等多久）
 *
 * ## 方法：填满 → 全关 → 再填满
 *
 * 池子只在**分配失败时**报数（异常消息里带 `Y MB of remaining memory`），
 * 平时完全静默。于是：
 *
 * | 阶段 | 做法 | 判读 |
 * | --- | --- | --- |
 * | A | 用同一张位图反复建 [PROBE_TEXTURE_MEGABYTES] MB 的贴图，**全部留着**，直到失败（或到上限） | 成功张数 × 单张大小 ≈ 池子可用容量；失败消息给出当时余量 |
 * | B | 把 A 段全 `close()` 之后再填一遍 | 张数 ≈ A → `close()` **归还**；明显更少 → 不归还 |
 *
 * 用同一张位图反复建，是为了把**应用堆**占用压到一张，只让池子被填满。
 * 单张 24 MB 时 mipmap 会再乘 4/3（实测 `required` 是名义值的 1.33 倍）。
 *
 * ## 注意
 *
 * 本探针会**故意把池子填满**，跑完必须冷启动模拟器再继续开发。
 * 只有 `DEBUG_RESOURCE_POOL_PROBE` 打开时才跑。
 *
 * ## 已经测到了什么（2026-11-01）
 *
 * | 观察 | 结论 |
 * | --- | --- |
 * | 48 张 × 24 MB（名义 1152 MB）连续建立全部成功 | 池子容量远大于日志里出现过的 `Usage 1130 MB`；**单靠这个探针压不到能判读的区间**，所以 `close()` 是否立刻减账仍记为「未验证」（ADR-0009 §6） |
 * | 同一进程内 `TextureResource.create` 请求 128 MB 失败时，消息里报 `Available 73.76 MB` | 读数方法可用；且 `required` 比名义值大 1.33 倍（mipmap） |
 * | 停手约 10 min 后（同一次开机）申请 128 MB 成功 | 池子**会**回收，只是滞后 —— 这是修正 C30 的关键证据 |
 *
 * 因此本探针的定位是**诊断工具**，不是"通过 / 不通过"的自检。
 *
 * @param maxTextures 每阶段最多尝试多少张（防止池子异常大时跑太久）
 */
suspend fun SpatialViewContent.runResourcePoolProbe(maxTextures: Int = MAX_TEXTURES_PER_PHASE) {
    Log.i(TAG_POOL_PROBE, "POOL-PROBE: 开始（单张 ${PROBE_TEXTURE_MEGABYTES} MB，每阶段上限 $maxTextures 张）")

    // 先等启动期的一次性分配与**上一个进程**的资源回收结束。
    // 为什么不早测：实测进程刚起时读数会在 30 s 内涨 100 MB+（空间运行时在异步回收）。
    delay(SETTLE_SECONDS * 1000L)

    val edge = sqrt(PROBE_TEXTURE_MEGABYTES.toFloat() * 1024f * 1024f / 4f).toInt()
    val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
    bitmap.eraseColor(0xFF204060.toInt())

    val before = fillUntilFailure(bitmap, maxTextures, phase = "A 首次填满")
    Log.i(
        TAG_POOL_PROBE,
        "POOL-PROBE: A 段 成功=${before.count} 张 ≈ ${before.count * PROBE_TEXTURE_MEGABYTES} MB，失败原因=${before.failureMessage}",
    )

    // 全关，给回收一点时间
    before.held.forEach { texture -> runCatching { texture.close() } }
    before.held.clear()
    delay(CLOSE_SETTLE_MILLIS)

    val after = fillUntilFailure(bitmap, maxTextures, phase = "B 关闭后再填")
    after.held.forEach { texture -> runCatching { texture.close() } }
    after.held.clear()
    bitmap.recycle()

    val verdict =
        when {
            before.count == 0 -> "池子一开始就是满的，本轮无法判定（先冷启动模拟器再跑）"
            after.count >= before.count * CLOSE_RETURN_RATIO -> "close() 会归还（B 段能重新填到 A 段水平）"
            else -> "close() 不归还（B 段明显填不回去了）"
        }
    Log.i(
        TAG_POOL_PROBE,
        "POOL-PROBE: 结论 A=${before.count} 张 B=${after.count} 张 " +
            "（单张 ${PROBE_TEXTURE_MEGABYTES} MB，A 段失败原文=${before.failureMessage}）→ $verdict",
    )
}

/** 一次"填满"的结果。 */
private class FillResult(
    /** 成功建出、且**尚未关闭**的贴图（调用方负责 close）。 */
    val held: MutableList<TextureResource>,
    var failureMessage: String? = null,
) {
    /** 成功张数。 */
    val count: Int get() = held.size
}

/**
 * 反复建贴图直到失败或到上限。
 *
 * 每张都从**同一张位图**创建（GPU 上传会复制像素），所以应用堆只占一张。
 */
private suspend fun fillUntilFailure(bitmap: Bitmap, limit: Int, phase: String): FillResult {
    val result = FillResult(ArrayList(limit))
    val startedAt = System.nanoTime()
    for (index in 0 until limit) {
        val outcome = runCatching { TextureResource.create(bitmap) }
        val texture = outcome.getOrNull()
        if (texture == null) {
            result.failureMessage = outcome.exceptionOrNull()?.message
            Log.w(TAG_POOL_PROBE, "POOL-PROBE: [$phase] 第 ${index + 1} 张失败 -> ${result.failureMessage}")
            break
        }
        result.held += texture
        delay(8)
    }
    val seconds = (System.nanoTime() - startedAt) / 1_000_000_000.0
    Log.i(
        TAG_POOL_PROBE,
        "POOL-PROBE: [$phase] ${result.count} 张，耗时 ${
            String.format(java.util.Locale.US, "%.1f", seconds)
        } s",
    )
    return result
}

/**
 * 网格资源是否也受同一个池子约束（同一套"占用 → 关闭"的量法）。
 *
 * 为什么单独量：`MeshResource` 与 `TextureResource` 是两个不同的注册入口，
 * 池子的记账粒度可能不同（网格按顶点 buffer、贴图按像素）。
 * 若只有其中一种不归还，修复优先级就要分开定。
 */
suspend fun SpatialViewContent.runMeshPoolProbe(rounds: Int = 2) {
    repeat(rounds) { round ->
        val batch = ArrayList<MeshResource>(MESH_BATCH)
        var failure: String? = null
        for (index in 0 until MESH_BATCH) {
            val mesh =
                runCatching { MeshResource.createSphere(PROBE_SPHERE_RADIUS_M) }
                    .onFailure { problem -> failure = problem.message }
                    .getOrNull()
            if (mesh == null) break
            batch += mesh
        }
        batch.forEach { mesh -> runCatching { mesh.close() } }
        Log.i(TAG_POOL_PROBE, "POOL-PROBE: 网格第 ${round + 1} 轮 占用=${batch.size} 个 失败原因=$failure")
        delay(300)
    }
}

private const val TAG_POOL_PROBE = "SpaceTraveler"

/**
 * 单张探针贴图的名义大小（MB）。
 *
 * 24 MB（2508²，ARGB_8888）：足够大，几十张就能把池子填满；
 * 又足够小，单张上传耗时在 1 s 量级，不至于让一次探针跑十几分钟。
 */
private const val PROBE_TEXTURE_MEGABYTES = 24

/** 每阶段尝试上限。48 张 ≈ 1.15 GB（含 mipmap），已超过池子容量。 */
private const val MAX_TEXTURES_PER_PHASE = 48

/** 关闭之后等多久再填。1.5 s：给服务端一个处理释放的机会，又不至于拖慢探针。 */
private const val CLOSE_SETTLE_MILLIS = 1500L

/** `close()` 判定"归还了"的比例阈值：B 段能填回 A 段的 80% 就算归还。 */
private const val CLOSE_RETURN_RATIO = 0.8f

/** 测量前先等多少秒（等上一个进程的资源被异步回收）。 */
private const val SETTLE_SECONDS = 10

/** 网格段每轮批量个数。 */
private const val MESH_BATCH = 16

/** 探针球半径（米）。够大，顶点 buffer 才不至于小到看不出差别。 */
private const val PROBE_SPHERE_RADIUS_M = 0.5f
