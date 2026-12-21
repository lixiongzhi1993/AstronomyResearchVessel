package com.spacetraveler.starmap.adapter

import android.content.Context
import android.util.Log
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.SkyPositions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 从 APK 资产里读出 Cosmicflows-4 星系群表（**后台线程**）。
 *
 * ## 为什么必须离开主线程
 *
 * 表 1.78 MB / 38 053 行，`ChartCatalog.parse` 要逐行 split + 解析三角函数，
 * 还要跑一遍 `linkNearest`（38k 个点 × 27 个邻格）建宇宙网连线。
 * 这是**秒级**的纯 CPU 活，放在组合根里会直接把首帧卡住。
 *
 * 解析失败（资产缺失 / 格式变了）返回 `null`：星图与星表宇宙**一起降级**成
 * "没有星图"的旧行为，而不是让整个场景起不来。
 */
object ChartCatalogLoader {

    // APK 内的群表、最近邻连线和位置索引只读。渲染实体和选择状态仍由各宿主构造。
    private val loading = Mutex()
    @Volatile private var ready: ChartCatalog? = null

    /** 星系群表在 APK 里的路径。 */
    const val GROUPS_ASSET: String = "starmap/cosmicflows4-groups.tsv"

    /**
     * 读表。
     *
     * @param context 任意 Context（内部取 applicationContext，避免泄漏 Activity）
     * @return 解析好的星表；读不到或解析失败时为 `null`
     */
    suspend fun load(context: Context): ChartCatalog? {
        ready?.let {
            Log.i(TAG, "STARMAP: 复用星表 ${it.groups.size} 群")
            return it
        }
        return loading.withLock {
            ready ?: readCatalog(context.applicationContext)?.also {
                if (it.groups.isNotEmpty() && it.positions !== SkyPositions.EMPTY) ready = it
            }
        }
    }

    private suspend fun readCatalog(context: Context): ChartCatalog? = withContext(Dispatchers.IO) {
        val startedAtNanos = System.nanoTime()
        val catalog =
            runCatching {
                    val positions = runCatching {
                        context.assets.open("astronomy/positions.tsv").bufferedReader().useLines(SkyPositions::parse)
                    }.getOrElse {
                        Log.w(TAG, "资料位置表读取失败", it)
                        SkyPositions.EMPTY
                    }
                    context.applicationContext.assets.open(GROUPS_ASSET).bufferedReader().use { reader ->
                        ChartCatalog.parse(reader.readText(), positions)
                    }
                }
                .onFailure { Log.w(TAG, "STARMAP: 星系群表读取失败 -> ${it.message}") }
                .getOrNull()
        if (catalog != null) {
            val costMs = (System.nanoTime() - startedAtNanos) / 1_000_000.0
            Log.i(
                TAG,
                "STARMAP: 星表就绪 ${catalog.groups.size} 群 · 连线 ${catalog.linkFrom.size} 条 · " +
                    "最远 ${"%.1f".format(catalog.maxDistanceMpc)} Mpc · 解析耗时 ${"%.0f".format(costMs)} ms",
            )
        }
        catalog
    }

    /** 日志标签（与全局一致）。 */
    private const val TAG = "SpaceTraveler"
}
