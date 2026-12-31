package com.spacetraveler.companion.adapter

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.spacetraveler.browser.adapter.BrowserWindowOwner
import com.spacetraveler.companion.AstronomyCard
import com.spacetraveler.media.MediaPanelSpec
import org.json.JSONArray
import com.spacetraveler.companion.AstronomyArchive
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One tagged system window. Repeated questions replace its contents. */
object AstronomyWindow {
    const val ID = "AstronomyGuide"
    internal const val TAG = "reference"
    private var current by mutableStateOf<AstronomyCard?>(null)

    fun read(json: String): List<AstronomyCard> {
        val data = JSONArray(json)
        return List(data.length()) { i ->
            val row = data.getJSONObject(i)
            val names = row.getJSONArray("names")
            AstronomyCard(List(names.length()) { names.getString(it) }, row.getString("kind"),
                row.getString("body"), row.getString("url"), row.getString("domestic"), row.getString("keyword"))
        }
    }

    fun show(card: AstronomyCard, navigator: SpatialNavigator) {
        current = card
        navigator.openWindowContainer(ID, TAG)
        android.util.Log.i("SpaceTraveler", "BIRD-CARD: ${card.names.first()}")
    }

    @Composable
    fun Page() {
        val card = current ?: return
        val nav = LocalSpatialNavigator.current
        val domesticName = if (card.domestic.startsWith("https://nao.cas.cn/")) "国家天文台" else "北京天文馆"
        val context = LocalContext.current
        val archive = remember { AstronomyArchive(java.io.File(context.filesDir, "astronomy-v1")) }
        var entry by remember(card) { mutableStateOf<AstronomyArchive.Entry?>(null) }
        LaunchedEffect(card) {
            if (card.localCredit != null) return@LaunchedEffect
            val saved = withContext(Dispatchers.IO) { archive.cached(card) }
            entry = saved
            if (saved == null || System.currentTimeMillis() - saved.time > java.util.concurrent.TimeUnit.DAYS.toMillis(7)) {
                val fresh = withContext(Dispatchers.IO) {
                    runCatching { archive.update(card) }.onFailure {
                        android.util.Log.w("SpaceTraveler", "BIRD-CARD: 更新失败", it)
                    }.getOrNull()
                }
                entry = fresh ?: saved
            }
            android.util.Log.i("SpaceTraveler", "BIRD-CARD: cached=${saved != null} available=${entry != null}")
        }
        val mint = Color(0xFF85E5CF)
        var failed by remember(card) { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().background(Color(0xFF0C192B)).padding(horizontal = 18.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(card.names.first(), Modifier.weight(1f), style = TextStyle(Color.White, 21.sp, FontWeight.Bold))
                BasicText(card.kind, style = TextStyle(mint, 12.sp))
            }
            key(card) {
                Column(Modifier.weight(1f).padding(top = 8.dp).verticalScroll(rememberScrollState())) {
                    BasicText(card.body, style = TextStyle(Color(0xFFE4ECF7), 14.sp, lineHeight = 21.sp))
                    card.localCredit?.let {
                        BasicText(it, Modifier.padding(vertical = 6.dp), style = TextStyle(mint, 12.sp))
                    }
                    entry?.let {
                        val source = if (it.source == card.url) "NASA" else domesticName
                        BasicText("$source · 资料摘录", Modifier.padding(vertical = 6.dp), style = TextStyle(mint, 12.sp))
                        val plain = android.text.Html.fromHtml(it.description, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
                        BasicText(plain, style = TextStyle(Color.White, 13.sp, lineHeight = 18.sp))
                    }
                    if (failed) BasicText("浏览器打开失败，请重试", style = TextStyle(mint, 12.sp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val links = if (card.localCredit != null) listOf("查看原始资料 ↗" to card.url)
                    else listOf("NASA 资料 ↗" to card.url, "$domesticName ↗" to card.domestic)
                for ((label, url) in links) {
                    if (url.isBlank()) continue
                    Box(Modifier.weight(1f).height(36.dp).background(Color(0xFF17384A), RoundedCornerShape(12.dp))
                        .clickable {
                            failed = runCatching {
                                nav.openWindowContainer(MediaPanelSpec.WINDOW_ID, MediaPanelSpec.WINDOW_TAG)
                                BrowserWindowOwner.state.navigateTo(url)
                            }.isFailure
                        }, contentAlignment = Alignment.Center) {
                        BasicText(label, style = TextStyle(mint, 13.sp, FontWeight.Medium))
                    }
                }
            }
        }
    }
}
