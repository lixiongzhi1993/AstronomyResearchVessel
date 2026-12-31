package com.spacetraveler.tutorial

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val gold = Color(0xFFFFD36A)

@Composable
internal fun TutorialPanel(scene: TutorialScene) {
    val state = scene.panel ?: return
    val item = state.cue.lesson
    val shape = RoundedCornerShape(24.dp)
    val accent = if (state.ready) Color(0xFF69F6B1) else gold
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(790.dp).background(Color(0xF20B121F), shape)
            .border(2.dp, Color(0xFF53647A), shape).padding(horizontal = 24.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText("极光号   /   ${item.ordinal + 1} · ${Lesson.entries.size}    ${item.title}",
                    style = TextStyle(gold, 25.sp, FontWeight.Bold))
                Spacer(Modifier.weight(1f))
                BasicText(state.hint, style = TextStyle(accent, 22.sp, FontWeight.Medium))
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Lesson.entries.forEach { part ->
                    Box(Modifier.height(4.dp).weight(1f).background(Color(0xFF38465A))) {
                        val fill = when {
                            part < item -> 1f
                            part > item -> 0f
                            else -> maxOf(.14f, state.percent / 100f)
                        }
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fill).background(accent))
                    }
                }
            }
            Box(Modifier.height(92.dp), contentAlignment = Alignment.CenterStart) {
                BasicText(state.subtitle, style = TextStyle(Color.White, 28.sp, lineHeight = 38.sp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TutorialButton("再听一遍", scene::repeatVoice)
                TutorialButton("移到面前", scene::recenter)
                TutorialButton(if (item == Lesson.INTERFACE) "进入座舱" else "快进下一项", scene::next)
                TutorialButton("跳过教程", scene::exit)
            }
        }
    }
}

@Composable
internal fun TutorialButton(label: String, click: () -> Unit) {
    val input = remember { MutableInteractionSource() }
    val hover by input.collectIsHoveredAsState()
    val pressed by input.collectIsPressedAsState()
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.size(172.dp, 58.dp)
        .background(if (pressed) gold else if (hover) Color(0xFF344153) else Color(0xFF192538), shape)
        .border(if (hover) 3.dp else 1.dp, if (hover || pressed) gold else Color(0xFF596C88), shape)
        .clickable(input, null, onClick = click), contentAlignment = Alignment.Center) {
        BasicText(label, style = TextStyle(if (pressed) Color.Black else Color.White, 24.sp))
    }
}
