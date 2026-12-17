package com.spacetraveler.tablet.help

import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spacetraveler.R
import com.spacetraveler.tablet.ui.tabletString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Cyan = Color(0xFF80F0DE)
private val Gold = Color(0xFFFFCA80)
private val Ink = Color(0xFFEBF6FF)
private val Paper = Color(0xFF0A1929)
private val Panel = Color(0xFF142C41)
private val Radius = RoundedCornerShape(8.dp)

/**
 * 平板是 760 × 520 的 AttachmentPanel。用原生点击和滚动显示 HTML 的导出内容，
 * 避免把另一个空间窗口嵌到平板上。大屏版直接打开内置 HTML 的同一页。
 */
@Composable
fun HelpAppScreen(onBack: () -> Unit, onOpenHtml: (String) -> Unit) {
    val assets = LocalContext.current.assets
    val loaded by produceState<Result<HelpManual>?>(null, assets) {
        value = withContext(Dispatchers.IO) { runCatching { HelpManual(assets) } }
    }
    var selected by remember { mutableStateOf("grip") }
    var quick by remember { mutableStateOf(false) }
    val manual = loaded?.getOrNull()
    val page = manual?.byId?.get(selected)
    val go: (String) -> Unit = { selected = it; quick = false }
    LaunchedEffect(page, quick, loaded) {
        // @probe 平板帮助的入口、翻页和速查状态，可在模拟器聚焦困难时核对。
        loaded?.onFailure { Log.e("SpaceTraveler", "HELP: 手册读取失败", it) }
        if (page != null) Log.i("SpaceTraveler", "HELP: page=${page.id} quick=$quick")
    }
    Column(
        Modifier.fillMaxSize().background(Paper).padding(horizontal = 11.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab("‹ " + tabletString(R.string.help_tablet_back_name), Modifier.width(73.dp)) {
                if (quick) quick = false else onBack()
            }
            Label(if (quick) "组件手势速查" else "手势与操作手册", Modifier.weight(1f), 15, Ink)
            Tab(if (quick) "回到图解" else "组件手势速查", Modifier.width(116.dp), quick) { quick = !quick }
            Tab("大屏阅读 ↗", Modifier.width(103.dp)) { onOpenHtml(selected) }
        }
        if (manual == null || page == null) {
            Label(if (loaded == null) "正在打开手册…" else "暂时无法加载图解，请点「大屏阅读」。")
        } else if (quick) {
            QuickReference(manual, go)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                manual.chapters.forEach {
                    Tab(it.chapter, Modifier.weight(1f), page.chapter == it.chapter) { go(it.id) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                manual.topics.getValue(page.chapter).forEach { item ->
                    val scope = manual.scope(item.topic)
                    val selectedTopic = page.topic == item.topic
                    if (scope == null) {
                        Tab(item.title, Modifier.weight(1f), selectedTopic) { go(item.id) }
                    } else {
                        Column(
                            Modifier.weight(1f).clip(Radius).background(if (selectedTopic) Color(0xFF1A525B) else Panel)
                                .clickable { go(item.id) }.padding(vertical = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Label(scope, size = 10, color = if (scope == "通用") Cyan else Gold)
                            Diagram("pose-${item.topic}", item.title, Modifier.size(50.dp))
                            Label(item.title, size = 12, color = if (selectedTopic) Cyan else Ink)
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(page.heading, Modifier.weight(1f), 14)
                val actions = manual.actions.getValue(page.topic)
                if (actions.size > 1) actions.forEach {
                    Tab(it.action, Modifier.width(112.dp), page.id == it.id) { go(it.id) }
                }
            }
            // 切页后从第一步开始读。字号调大时只滚动正文，保留上下页和返回键。
            key(page.id) {
                Row(Modifier.fillMaxWidth().weight(1f).clip(Radius).background(Panel)) {
                    Column(
                        Modifier.width(314.dp).align(Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Diagram(page.diagram, page.caption, Modifier.fillMaxWidth().height(161.dp))
                        Label(page.caption, Modifier.padding(horizontal = 5.dp), 11, Cyan, center = true)
                    }
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(9.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        page.steps.forEachIndexed { i, step ->
                            Row {
                                Label("0${i + 1}", Modifier.width(26.dp), 13, Cyan)
                                Label(step)
                            }
                        }
                        Label("提示　${page.tip}", size = 12, color = Gold)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                page.gestures.forEach { id ->
                    Tab(manual.byId.getValue(id).title, Modifier.width(76.dp)) { go(id) }
                }
                Label("相关", size = 11)
                page.links.forEach { id ->
                    val target = manual.byId.getValue(id)
                    Tab(target.action.ifEmpty { target.title }, Modifier.weight(1f)) { go(id) }
                }
            }
            val index = manual.pages.indexOf(page)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tab("‹ 上一页", Modifier.width(110.dp), enabled = index > 0) { go(manual.pages[index - 1].id) }
                Label("${index + 1}  /  ${manual.pages.size}", Modifier.weight(1f), 12, Cyan, center = true)
                val next = manual.pages.getOrNull(index + 1)
                Tab(if (next == null) "回到首页" else "下一页 ›", Modifier.width(110.dp)) { go(next?.id ?: "grip") }
            }
        }
    }
}

/** 点操作名称跳转到具体动作，例如底座搬动，而非笼统地跳回驾驶章节。 */
@Composable
private fun QuickReference(manual: HelpManual, go: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("按部位选操作，点开查看图解。自锁定部位要原地握满 3 秒，松手后重新固定。", color = Gold)
        manual.shortcuts.forEach { shortcut ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label(shortcut.component, Modifier.width(132.dp), 12)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    shortcut.targets.chunked(3).forEach { group ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            group.forEach { (id, label) -> Tab(label, Modifier.weight(1f)) { go(id) } }
                        }
                    }
                }
            }
        }
    }
}

/** 插图随所在页面释放，避免在渲染线程解码或同时驻留整本手册。 */
@Composable
private fun Diagram(name: String, description: String, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val image by produceState<ImageBitmap?>(null, name, assets) {
        value = withContext(Dispatchers.IO) {
            assets.open("help/$name.png").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        image?.let { Image(bitmap = it, contentDescription = description, modifier = Modifier.fillMaxSize()) }
    }
}

/** 同一行的按钮共享高度，在 115% 平板字号下仍留出指向余量。 */
@Composable
private fun Tab(
    label: String,
    modifier: Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier.height(33.dp).clip(Radius).background(if (selected) Cyan else Panel)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Label(label, size = 12, color = if (!enabled) Color(0xFF8494A5) else if (selected) Paper else Ink, center = true)
    }
}

/** HTML 中的双星号只表示强调，平板用同一组文字绘制重点。 */
@Composable
private fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: Int = 13,
    color: Color = Ink,
    center: Boolean = false,
) {
    val styled = remember(text) {
        buildAnnotatedString {
            text.split("**").forEachIndexed { index, part ->
                if (index % 2 == 0) append(part)
                else withStyle(SpanStyle(color = Cyan, fontWeight = FontWeight.Bold)) { append(part) }
            }
        }
    }
    BasicText(
        text = styled,
        modifier = modifier,
        style = TextStyle(color = color, fontSize = size.sp, lineHeight = (size + 4).sp,
            textAlign = if (center) TextAlign.Center else TextAlign.Start),
    )
}

