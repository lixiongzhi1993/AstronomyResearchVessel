package com.spacetraveler.starmap.immersive.adapter.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder
import com.spacetraveler.starmap.adapter.STAR_MAP_PANEL_KEY
import com.spacetraveler.starmap.adapter.SkySearchController
import com.spacetraveler.starmap.immersive.ImmersiveHudLayout

/** 只挂长条形输入框。文字、光标、中文组合和键盘连接由平台文本框维护。 */
internal fun AttachmentPanelBuilder.chartInputStrip(search: SkySearchController) {
    AttachmentPanel(
        STAR_MAP_PANEL_KEY,
        IntSize(ImmersiveHudLayout.INPUT_WIDTH_PX, ImmersiveHudLayout.INPUT_HEIGHT_PX),
        AttachmentPanelComponent.Alignment.CENTER,
    ) {
        CompositionLocalProvider(LocalDensity provides Density(1f)) {
            val requester = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            val focus = LocalFocusManager.current
            val request = search.hudInput
            val amber = Color(0xFFFFCE54)
            val shape = RoundedCornerShape(11.dp)
            val style = TextStyle(color = Color(0xFFFFF0BB), fontSize = 26.sp)
            fun submit() {
                search.endHudInput()
                search.submit()
            }
            BasicTextField(
                value = search.query,
                onValueChange = search::edit,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }, onDone = { submit() }),
                cursorBrush = SolidColor(amber),
                textStyle = style,
                modifier = Modifier.fillMaxSize()
                    .background(amber.copy(alpha = if (request == 0) 0.22f else 0.34f), shape)
                    .border(2.dp, amber.copy(alpha = if (request == 0) 0.7f else 1f), shape)
                    .focusRequester(requester)
                    .onFocusChanged {
                        if (it.isFocused && search.hudInput == 0) search.beginHudInput()
                        if (!it.isFocused && request != 0) search.endHudInput()
                    }
                    .padding(horizontal = 16.dp),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        if (search.query.isEmpty()) BasicText("名称或编号", style = style.copy(color = amber))
                        inner()
                    }
                },
            )
            LaunchedEffect(request) {
                if (request != 0) {
                    requester.requestFocus()
                    keyboard?.show()
                } else {
                    focus.clearFocus()
                }
            }
        }
    }
}
