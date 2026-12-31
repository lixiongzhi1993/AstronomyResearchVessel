package com.spacetraveler.windows.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.spacetraveler.R
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.tablet.ui.tabletString
import com.spacetraveler.windows.GameNativeAccess
import com.spacetraveler.windows.adapter.WindowsDesktop
import com.spacetraveler.windows.steamAppId

/** 在应用商城说明设备内的 GameNative 与普通单文件程序的区别。 */
@Composable
internal fun GameNativeCard(desktop: WindowsDesktop) {
    if (desktop.includesGameNative) return
    val access = desktop.gameNativeAccess
    val available = desktop.task == null && !desktop.active
    var expanded by remember(access) { mutableStateOf(false) }
    var digits by remember(access) { mutableStateOf("") }
    if (access.spatial) ProgramCard {
        Column(Modifier.weight(1f)) {
            ProgramText(tabletString(R.string.gn_psp), strong = true)
            ProgramText(tabletString(R.string.gn_psp_hint), lines = 3)
        }
        TabletButton(tabletString(R.string.gn_local), TabletButtonStyle.PROMINENT, enabled = available) {
            desktop.openGameNative(spatial = true)
        }
    }
    ProgramCard {
        Column(Modifier.weight(1f)) {
            ProgramText(tabletString(R.string.gn_title), strong = true)
            ProgramText(tabletString(when (access) {
                GameNativeAccess.ABSENT, GameNativeAccess.SPATIAL -> R.string.gn_install
                GameNativeAccess.UNVERIFIED -> R.string.gn_mismatch
                GameNativeAccess.READY, GameNativeAccess.BOTH -> R.string.gn_hint
            }), lines = 3)
        }
        if (access.official) {
            TabletButton(tabletString(R.string.gn_direct), enabled = available) { expanded = !expanded }
            TabletButton(tabletString(R.string.gn_library), TabletButtonStyle.PROMINENT, enabled = available) {
                desktop.openGameNative()
            }
        } else {
            TabletButton(tabletString(R.string.gn_release), enabled = available) { desktop.gameNativeRelease() }
        }
    }
    if (expanded && access.official) ProgramCard {
        val appId = steamAppId(digits)
        ProgramText(tabletString(R.string.gn_id_help), Modifier.weight(1f), lines = 3)
        BasicTextField(
            value = digits, onValueChange = { text ->
                if (text.length <= 10 && text.all { it in '0'..'9' }) digits = text
            },
            modifier = Modifier.width(145.dp).height(42.dp)
                .border(1.dp, TabletColors.cardStroke, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = TextStyle(color = TabletColors.textPrimary, fontSize = TabletMetrics.rowTitle),
            cursorBrush = SolidColor(TabletColors.accent),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (digits.isEmpty()) ProgramText("App ID")
                    inner()
                }
            },
        )
        TabletButton(tabletString(R.string.gn_play), TabletButtonStyle.PROMINENT,
            enabled = available && appId != null) {
            appId?.let { desktop.openGameNative(it) }
        }
    }
}
