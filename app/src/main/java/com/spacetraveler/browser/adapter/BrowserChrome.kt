package com.spacetraveler.browser.adapter

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import com.spacetraveler.browser.BrowserMode
import com.spacetraveler.browser.BrowserSnapshot
import com.spacetraveler.browser.BrowserTile
import com.spacetraveler.browser.WebVideoOffer
import com.spacetraveler.media.MediaProjection

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.alpha
import com.spacetraveler.browser.BrowserHomeTiles

@Composable
internal fun Action(
    label: String,
    active: Boolean = false,
    enabled: Boolean = true,
    danger: Boolean = false,
    click: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        Modifier.height(48.dp).widthIn(min = 48.dp).alpha(if (enabled) 1f else 0.42f)
            .clip(RoundedCornerShape(15.dp))
            .background(when {
                pressed -> BrowserTheme.ink
                active -> BrowserTheme.accent
                danger -> Color(0xFFFFEFED)
                else -> BrowserTheme.sunken
            })
            .clickable(interaction, null, enabled = enabled, onClick = click)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Medium,
            color = when {
                active || pressed -> Color.White
                danger -> BrowserTheme.danger
                else -> BrowserTheme.ink
            })
    }
}

@Composable
fun BrowserChrome(
    snapshot: BrowserSnapshot,
    onAddressChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onHome: () -> Unit,
    onTileClick: (BrowserTile) -> Unit,
    onAddTile: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    val web = snapshot.mode == BrowserMode.WEB
    Row(Modifier.fillMaxWidth().height(BrowserTheme.toolbarHeight).background(BrowserTheme.surface)
        .padding(horizontal = 24.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Action("首页", snapshot.mode == BrowserMode.HOME, click = onHome)
        Action(BrowserHomeTiles.STREAMING_LABEL, snapshot.mode == BrowserMode.HUB) {
            onTileClick(BrowserHomeTiles.STREAMING_TILE)
        }
        if (web) {
            Action("后退", enabled = snapshot.canGoBack, click = onBack)
            Action("前进", enabled = snapshot.canGoForward, click = onForward)
            Action("刷新", click = onReload)
            Box(Modifier.weight(1f)) {
                SearchField(value = snapshot.addressText, onValueChange = onAddressChange,
                    onSearch = onSearch, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("搜索或输入网址", color = BrowserTheme.inkTertiary) })
            }
            Action("前往", true, snapshot.addressText.isNotBlank()) { onSearch(snapshot.addressText) }
            val saved = snapshot.userTiles.any { it.id == snapshot.currentUrl }
            Action(if (saved) "已收藏" else "收藏", enabled = !saved && snapshot.currentUrl != null, click = onAddTile)
            Action("全屏", click = onToggleFullscreen)
        } else {
            Spacer(Modifier.weight(1f))
            snapshot.lastWebUrl?.let { url -> Action("返回网页") { onSearch(url) } }
            Text("电脑模式", color = BrowserTheme.inkSecondary, fontSize = 16.sp, modifier = Modifier.padding(end = 30.dp))
        }
    }
    Box(Modifier.fillMaxWidth().height(2.dp).background(BrowserTheme.divider)) {
        if (web && snapshot.isLoading) {
            Box(Modifier.fillMaxWidth(snapshot.progress / 100f).height(2.dp).background(BrowserTheme.accent))
        }
    }
}

internal val viewingModes = listOf(
    "平面" to MediaProjection.FLAT_MONO,
    "左右 3D" to MediaProjection.FLAT_SBS,
    "上下 3D" to MediaProjection.FLAT_TB,
    "180°" to MediaProjection.PANORAMA_180,
    "180° 3D" to MediaProjection.PANORAMA_180_SBS,
    "360°" to MediaProjection.PANORAMA_360,
)

@Composable
fun BrowserVideoOverlay(snapshot: BrowserSnapshot, onPlay: (WebVideoOffer, MediaProjection) -> Unit) {
    val offers = snapshot.takeableOffers
    val blocked = snapshot.blockedOffer
    if (offers.isEmpty() && blocked == null) return
    var expanded by remember(snapshot.currentUrl) { mutableStateOf(false) }
    var index by remember(offers) { mutableStateOf(0) }
    val offer = offers.getOrNull(index)
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomEnd) {
        Column(Modifier.clip(RoundedCornerShape(20.dp)).background(BrowserTheme.surface).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End) {
            if (expanded) {
                if (offer != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        viewingModes.forEach { (label, mode) -> Action(label) { onPlay(offer, mode) } }
                    }
                } else {
                    Text(blocked?.blockReason ?: "当前视频仅支持网页播放", color = BrowserTheme.ink)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (expanded && offer != null) {
                    Text(offer.displayName.take(32), color = BrowserTheme.inkSecondary)
                    if (offers.size > 1) Action("换源  ${index + 1}/${offers.size}") { index = (index + 1) % offers.size }
                }
                Action(if (expanded) "收起" else if (offer != null) "空间播放" else "播放说明", true) { expanded = !expanded }
            }
        }
    }
}

@Composable
fun BrowserChromeSummonChip(onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.End) {
        Action("退出全屏", click = onClick)
    }
}

/** 一行提示（加载失败 / 引擎不可用 / 不能接管的原因），贴在页面左上角。 */
@Composable
fun BrowserNoticeBar(notice: String) {
    Box(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
        Row(
            modifier =
                Modifier.clip(RoundedCornerShape(BrowserTheme.controlCorner))
                    .background(BrowserTheme.surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier.width(4.dp)
                        .height(16.dp)
                        .background(BrowserTheme.warning),
            )
            Text(
                text = notice,
                color = BrowserTheme.ink,
                fontSize = BrowserTheme.caption,
            )
        }
    }
}
