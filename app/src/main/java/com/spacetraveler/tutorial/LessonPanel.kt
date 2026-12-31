package com.spacetraveler.tutorial

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder
import com.spacetraveler.tablet.CabinLessons
import com.spacetraveler.tablet.TabletPanelDensity

internal const val LESSON_PANEL = "HummingbirdLesson"
internal const val LESSON_WIDTH = 888
internal const val LESSON_HEIGHT = 254

internal fun answerTitle(id: String) = HudTopic.forKey(id)?.lesson?.title ?: when {
    id.startsWith("chart") || id == "getchart" || id == "howsettingsitemx" -> "沉浸式星图"
    id == "discreturn" -> "收回天体唱片"
    id == "discdismiss" -> "收起唱片机"
    id == "seedisc" -> "天体唱片"
    id.startsWith("disc") || id == "record" || id.startsWith("howplayback") -> "天体唱片机"
    id == "seetablet" || id == "gettablet" -> "平板电脑"
    id == "seewindow" || id.endsWith("window") || id == "scan" -> "舷窗"
    id == "seestick" -> "飞行摇杆"
    id == "seelever" -> "速度推杆"
    id == "seeconsole" -> "中央仪表台"
    id == "seebird" -> "蜂鸟助手"
    id == "seeperch" -> "休息支架"
    id == "seeflower" -> "天星花蜜"
    id == "shipanchor" || id == "turnanchor" || id == "showanchor" -> "锚点模型"
    id == "sword" || id.endsWith("hud") -> "剑指控制四屏"
    id == "navview" || id == "expand" -> "抬头显示四屏"
    id == "near" -> "附近天体"
    id == "navgaze" -> "点选并锁定天体"
    id == "progress" || id == "navauto" || id == "skip" -> "平板导航"
    id == "findinventory" -> "物品栏"
    id.startsWith("grip") -> "抓握驾驶组件"
    else -> "操作说明"
}

/** 每一段都保留独立操作区，读完一句后仍有时间点重听。 */
internal fun AttachmentPanelBuilder.registerLessonPanel(lessons: CabinLessons) {
    AttachmentPanel(LESSON_PANEL, IntSize(LESSON_WIDTH, LESSON_HEIGHT), AttachmentPanelComponent.Alignment.CENTER) {
        val card = lessons.card
        if (card != null) TabletPanelDensity {
            val page = card.page
            val edge = RoundedCornerShape(26.dp)
            val accent = Color(0xFFFFD77B)
            val outline = Color(0xFF587289)
            val background = Brush.horizontalGradient(listOf(Color(0xFF10273B), Color(0xFF091424)))
            LaunchedEffect(card.generation) { lessons.presented(card) }
            Row(Modifier.fillMaxSize().background(background, edge).border(2.dp, outline, edge)
                .padding(horizontal = 22.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                LessonIllustration(card.generation, page.key, Modifier.size(208.dp))
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(if (page.requested) "蜂鸟问答" else "跟我试试",
                            style = TextStyle(Color(0xFF89D5DF), 22.sp, FontWeight.Medium))
                        Spacer(Modifier.width(18.dp))
                        BasicText(page.title, style = TextStyle(accent, 28.sp, FontWeight.Bold))
                        Spacer(Modifier.weight(1f))
                        BasicText("${page.index + 1} / ${page.clips.size}",
                            style = TextStyle(Color(0xFFA8B9D0), 22.sp, FontWeight.Medium))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        page.clips.indices.forEach { i ->
                            Box(Modifier.weight(1f).height(4.dp).background(if (i <= page.index) accent else outline))
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        BasicText(card.caption, style = TextStyle(Color.White, 26.sp, lineHeight = 33.sp))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TutorialButton("再听一遍", lessons::replay)
                        TutorialButton(if (page.index < page.clips.lastIndex) "快进下一句" else "快进", lessons::next)
                        TutorialButton("跳过本段", lessons::skip)
                    }
                }
            }
        }
    }
}
