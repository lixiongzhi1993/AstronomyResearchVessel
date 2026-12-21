package com.spacetraveler.starmap.adapter

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.companion.adapter.LocalAstronomy
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.SkySearchIndex
import com.spacetraveler.universe.WarpTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 两个入口共享同一份索引、查询与选中状态。只在输入或数据源变化时查询。 */
class SkySearchController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val catalog: () -> ChartCatalog?,
    val catalogReady: () -> Boolean,
    val catalogFailed: () -> Boolean,
    val bodies: () -> List<WarpTarget>,
    val virtual: () -> Boolean,
    private val flightLockId: () -> String?,
    private val onSelect: (SkySearchIndex.Match) -> String,
    private val onLocate: () -> String,
) {
    private val index = scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
        runCatching { LocalAstronomy.searchIndex(context) }.getOrElse {
            Log.w("SpaceTraveler", "星图资料库读取失败，使用星表与本系目录", it)
            SkySearchIndex(emptyList())
        }
    }
    // 不同搜索行可能共用飞控目标，例如系外行星和宿主、远程的地球和太阳系。
    private var selectedRowId by mutableStateOf<String?>(null)

    fun lockedId(): String? = flightLockId()?.let { selectedRowId ?: it }

    fun rememberRow(id: String?) {
        selectedRowId = id
    }

    private var job: Job? = null
    private var detail: Job? = null
    var query by mutableStateOf("")
        private set
    var results by mutableStateOf(emptyList<SkySearchIndex.Match>())
        private set
    var pending by mutableStateOf(false)
        private set
    var notice by mutableStateOf("")
        private set
    var summary by mutableStateOf("")
        private set
    // 输入条可见时，捏合请求系统输入焦点；其它控件由 HUD 网格处理。
    var hudInput by mutableStateOf(0)
        private set

    fun beginHudInput() { hudInput++ }
    fun endHudInput() { hudInput = 0 }

    private data class Source(val ready: Boolean, val system: String?, val count: Int, val virtual: Boolean)
    private var searched: Source? = null
    private fun source() = Source(catalogReady(), bodies().firstOrNull()?.parentId, bodies().size, virtual())

    fun refreshIfChanged() {
        if (query.isNotBlank() && searched != source()) submit()
    }

    fun edit(text: String) {
        if (query == text) return
        query = text.take(160)
        submit(immediate = false)
    }

    fun submit(text: String = query, immediate: Boolean = true) {
        query = text.take(160)
        job?.cancel()
        detail?.cancel()
        summary = ""
        notice = ""
        results = emptyList()
        pending = query.isNotBlank()
        if (!pending) return
        searched = source()
        val input = query
        job = scope.launch {
            if (!immediate) delay(120)
            val chart = catalog()
            val local = bodies().toList()
            val includeVirtual = virtual()
            try {
                val loaded = index.await()
                results = withContext(Dispatchers.Default) {
                    loaded.search(input, chart, local, includeVirtual)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("SpaceTraveler", "星图搜索失败", error)
                notice = "暂时无法搜索，请重试"
            }
            pending = false
        }
    }

    fun report(): String = when {
        pending -> "正在搜索「$query」"
        results.isEmpty() -> "没有匹配「$query」的结构"
        else -> results.mapIndexed { i, hit -> "$i. " + hit.label + " (" + hit.id + ")" }.joinToString("\n")
    }

    fun select(hit: SkySearchIndex.Match): String {
        endHudInput()
        if (results.none { it === hit }) return "结果已更新"
        detail?.cancel()
        summary = ""
        notice = onSelect(hit)
        hit.card?.let { card ->
            detail = scope.launch {
                summary = withContext(Dispatchers.IO) {
                    runCatching { LocalAstronomy.summary(context, card.uid) }.getOrNull().orEmpty()
                }
            }
        }
        return notice
    }

    fun locate(): String {
        endHudInput()
        detail?.cancel()
        summary = ""
        notice = onLocate()
        return notice
    }
}
