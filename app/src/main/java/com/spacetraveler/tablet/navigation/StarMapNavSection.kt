package com.spacetraveler.tablet.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.R
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletGroup
import com.spacetraveler.design.TabletHairline
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.starmap.adapter.SkySearchController
import com.spacetraveler.tablet.ui.LocalReadoutTexts
import com.spacetraveler.tablet.ui.tabletString

/** 真实的可聚焦文本控件由平台提供输入连接，捏合整行即可选取。 */
@Composable
fun StarMapNavSection(search: SkySearchController) {
    val focus = LocalFocusManager.current
    val texts = LocalReadoutTexts.current
    val ready = search.catalogReady()
    val failed = search.catalogFailed()
    val lockedId = search.lockedId()
    val system = search.bodies().firstOrNull()?.parentId
    val count = search.bodies().size
    LaunchedEffect(ready, system, count, search.virtual()) {
        search.refreshIfChanged()
    }
    fun submit() {
        focus.clearFocus()
        search.submit()
    }
    Text(tabletString(R.string.starmap_section), fontSize = TabletMetrics.caption, color = TabletColors.textSecondary)
    TabletGroup {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = search.query,
                onValueChange = search::edit,
                modifier = Modifier.weight(1f).height(40.dp).onFocusChanged { if (it.isFocused) search.endHudInput() }
                    .border(1.dp, TabletColors.cardStroke, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                textStyle = TextStyle(color = TabletColors.textPrimary, fontSize = TabletMetrics.rowTitle),
                cursorBrush = SolidColor(TabletColors.accent),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (search.query.isEmpty()) Text(tabletString(R.string.starmap_status_hint),
                            fontSize = TabletMetrics.rowTitle, color = TabletColors.textSecondary, maxLines = 1)
                        inner()
                    }
                },
            )
            TabletButton(tabletString(R.string.starmap_search), TabletButtonStyle.PROMINENT, onClick = ::submit)
            TabletButton(tabletString(R.string.starmap_locate)) {
                focus.clearFocus()
                search.locate()
            }
        }
        val message = when {
            search.notice.isNotEmpty() -> search.notice
            search.pending -> tabletString(R.string.starmap_pending)
            failed -> tabletString(R.string.starmap_status_unavailable)
            !ready -> tabletString(R.string.starmap_status_loading)
            search.query.isNotBlank() && search.results.isEmpty() -> tabletString(R.string.starmap_status_no_hits, search.query)
            else -> ""
        }
        if (message.isNotBlank()) Text(message, modifier = Modifier.padding(horizontal = 10.dp),
            fontSize = TabletMetrics.caption, color = TabletColors.textSecondary, maxLines = 2)
        if (search.summary.isNotEmpty()) Text(search.summary, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            fontSize = TabletMetrics.caption, color = TabletColors.textPrimary, maxLines = 4,
            overflow = TextOverflow.Ellipsis)
        Column {
            for (hit in search.results) key(hit.id) {
                val selected = lockedId == hit.id
                TabletHairline()
                Row(Modifier.fillMaxWidth().height(40.dp).clickable {
                    focus.clearFocus()
                    search.select(hit)
                }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(texts.displayName(hit.label), modifier = Modifier.weight(1f),
                        fontSize = TabletMetrics.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (selected) TabletColors.success else TabletColors.textPrimary)
                    val caption = when {
                        selected -> tabletString(R.string.starmap_locked)
                        hit.position?.estimated == true -> tabletString(R.string.starmap_estimated)
                        hit.card?.uid == hit.id -> tabletString(R.string.starmap_card_only)
                        else -> texts.displayName(hit.kind)
                    }
                    Text(caption, fontSize = TabletMetrics.caption, color = TabletColors.textSecondary)
                }
            }
        }
    }
}
