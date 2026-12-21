package com.spacetraveler.browser.adapter

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import com.spacetraveler.browser.BrowserSnapshot
import com.spacetraveler.browser.BrowserTile

@Composable
fun BrowserHomeContent(
    snapshot: BrowserSnapshot,
    onSearch: (String) -> Unit,
    onTileClick: (BrowserTile) -> Unit,
    onRemoveTile: (String) -> Unit,
    onLibrary: (Boolean) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp, 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.fillMaxWidth().height(246.dp).clip(RoundedCornerShape(30.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF101E46), Color(0xFF273880), Color(0xFF5752B7))))) {
            OrbitArt()
            Column(Modifier.align(Alignment.CenterStart).fillMaxWidth(0.66f).padding(start = 40.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("S P A C E    T R A V E L E R", color = Color(0xFF9FE8FF), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("多媒体浏览器", color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        SearchField(value = query, onValueChange = { query = it }, onSearch = onSearch,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("搜索网页或输入网址", color = BrowserTheme.inkSecondary, fontSize = 18.sp) })
                    }
                    Action("前往", true, query.isNotBlank()) { onSearch(query) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            LibraryCard(Modifier.weight(1f), false, onLibrary)
            LibraryCard(Modifier.weight(1f), true, onLibrary)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(48.dp)) {
            Text("我的收藏", color = BrowserTheme.ink, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (snapshot.userTiles.isNotEmpty()) Action(if (editing) "完成" else "管理", editing) { editing = !editing }
        }
        if (snapshot.userTiles.isEmpty()) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(26.dp)) {
                Text("打开网页后，点击工具栏的「收藏」，就能在这里快速访问。", color = BrowserTheme.inkSecondary, fontSize = 17.sp)
            }
        }
        snapshot.userTiles.chunked(3).forEach { group ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                group.forEach { tile ->
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(Color.White)
                        .clickable(enabled = !editing) { onTileClick(tile) }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(BrowserTheme.sunken), Alignment.Center) {
                            Text(tile.label.take(1).uppercase(), color = BrowserTheme.accent, fontSize = 22.sp)
                        }
                        Text(tile.label.take(24), color = BrowserTheme.ink, fontSize = 17.sp, modifier = Modifier.weight(1f))
                        if (editing) Action("移除", danger = true) { onRemoveTile(tile.id) }
                    }
                }
                repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LibraryCard(modifier: Modifier, network: Boolean, open: (Boolean) -> Unit) {
    val base = if (network) Color(0xFF087B79) else BrowserTheme.accent
    Row(modifier.height(132.dp).clip(RoundedCornerShape(24.dp)).background(Color.White)
        .clickable { open(network) }.padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        LibraryIcon(network)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (network) "网络磁盘" else "本机视频", color = BrowserTheme.ink, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Text(if (network) "SMB  /  WebDAV" else "平面  ·  3D  ·  180°  ·  360°", color = BrowserTheme.inkSecondary, fontSize = 16.sp)
        }
        Text("进入  ›", color = base, fontSize = 18.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun OrbitArt() {
    Canvas(Modifier.fillMaxSize()) {
        val r = size.height * .36f
        val c = Offset(size.width * .83f, size.height * .5f)
        val random = kotlin.random.Random(42)
        repeat(160) {
            val p = Offset(random.nextFloat() * size.width, random.nextFloat() * size.height)
            drawCircle(Color.White.copy(alpha = if (p.x < size.width * .64f) .16f else random.nextFloat()), r * .014f, p)
        }
        drawCircle(Brush.radialGradient(listOf(Color(0x997DCFFF), Color.Transparent), c, r*2), r*2, c)
        rotate(-18f, c) {
            val origin = c - Offset(r*1.95f, r*.46f)
            val bounds = Size(r*3.9f, r*.92f)
            drawOval(Color(0x99D9EBFF), origin, bounds, style = Stroke(r*.09f))
            drawCircle(Brush.radialGradient(listOf(Color(0xFFD2FFFF), Color(0xFF69C7FF), Color(0xFF5360DB), Color(0xFF222354)),
                c - Offset(.48f*r, .65f*r), r*1.72f), r, c)
            drawArc(Color(0xFFE5DEFF), 0f, 180f, false, origin, bounds, style = Stroke(r*.09f))
            drawArc(Color(0xAA9CDAFF), 0f, 180f, false, origin - Offset(.1f*r, .06f*r),
                Size(r*4.1f, r*1.04f), style = Stroke(r*.018f))
            drawCircle(Color(0xFFFFD7BC), .095f*r, c + Offset(1.33f*r, .73f*r))
        }
    }
}


@Composable
internal fun LibraryIcon(network: Boolean) {
    val base = if (network) Color(0xFF087B79) else BrowserTheme.accent
    Canvas(Modifier.size(76.dp).clip(RoundedCornerShape(22.dp)).background(
        Brush.linearGradient(listOf(if (network) Color(0xFF27B8AD) else Color(0xFF7899FF), base)))) {
        val u = size.width / 76
        if (network) {
            for (y in listOf(19f, 40f)) {
                drawRoundRect(Color.White, Offset(16*u, y*u), Size(44*u, 17*u), androidx.compose.ui.geometry.CornerRadius(5*u))
                drawCircle(base, 3*u, Offset(51*u, (y+8)*u))
            }
        } else {
            drawPath(Path().apply { moveTo(29*u, 20*u); lineTo(56*u, 38*u); lineTo(29*u, 56*u); close() }, Color.White)
        }
    }
}
