package com.spacetraveler.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.ui.foundation.content.AttachmentPanelBuilder
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.spacetraveler.tablet.TabletPanelDensity
import com.spacetraveler.tutorial.registerTutorialTablet
import com.spacetraveler.tutorial.registerTutorialConsole
import com.spacetraveler.tutorial.TutorialPanel
import kotlin.random.Random

internal const val INTRO_PANEL = "LaunchCopyright"
private const val WIDTH_DP = 820
private val gold = Color(0xFFFFD34D)

/** 作为空间附件挂在玩家前方，平台直接向 Compose 按钮分派点击。 */
internal fun AttachmentPanelBuilder.registerLaunchPanel(scene: LaunchScene) {
    registerTutorialTablet(scene)
    registerTutorialConsole(scene)
    AttachmentPanel(INTRO_PANEL, IntSize(WIDTH_DP, 540), AttachmentPanelComponent.Alignment.CENTER) {
        val widthM = LocalPhysicalLengthConverter.current?.dpToLength(WIDTH_DP.dp, LengthUnit.Meters)
            ?.takeIf { it > 0f } ?: WIDTH_DP * .0008f
        TabletPanelDensity {
            when {
                scene.teaching -> scene.tutorial?.let { TutorialPanel(it) }
                scene.ringVisible -> LoadingRing(scene, widthM)
                scene.panelAmount > 0f -> CopyrightPanel(scene)
            }
        }
    }
}

@Composable
private fun CopyrightPanel(scene: LaunchScene) {
    val shape = RoundedCornerShape(24.dp)
    val enter = remember { MutableInteractionSource() }
    val credits = remember { MutableInteractionSource() }
    val enterHover by enter.collectIsHoveredAsState()
    val linkHover by credits.collectIsHoveredAsState()
    Column(
        Modifier.fillMaxSize().graphicsLayer {
            alpha = scene.panelAmount
            scaleY = .05f + .95f * scene.panelAmount
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.width(800.dp).height(330.dp)
                .background(Brush.verticalGradient(listOf(Color(0xF0181C24), Color(0xF706080C))), shape)
                .border(2.dp, gold, shape),
            contentAlignment = Alignment.Center,
        ) {
            // 低对比度固定微粒给半透明底板磨砂质感，不对透视画面做采样。
            Canvas(Modifier.fillMaxSize().padding(12.dp)) {
                val rng = Random(716)
                repeat(2400) {
                    drawCircle(Color(0x0AFFFFFF), .8f, Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height))
                }
                val y = 92f
                val mid = center.x
                drawLine(gold.copy(alpha = .45f), Offset(mid - 186f, y), Offset(mid - 14f, y), 1.5f)
                drawLine(gold.copy(alpha = .45f), Offset(mid + 14f, y), Offset(mid + 186f, y), 1.5f)
                drawCircle(gold, 4f, Offset(mid, y))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText("版权说明", style = TextStyle(gold, 36.sp, FontWeight.Bold, letterSpacing = 5.sp))
                Spacer(Modifier.height(48.dp))
                BasicText("© 2026  个人开发者李雄志版权所有", style = TextStyle(Color.White, 30.sp))
                Spacer(Modifier.height(14.dp))
                BasicText("bug反馈：10061215332@qq.com", style = TextStyle(Color(0xFFE0E4EA), 28.sp))
                Spacer(Modifier.height(14.dp))
                BasicText(
                    if (scene.linkError) "打开失败，点击重试" else "资源引用鸣谢  ↗",
                    Modifier.clickable(credits, null, enabled = scene.panelAmount >= .999f) { scene.credits() }
                        .padding(horizontal = 44.dp, vertical = 14.dp),
                    style = TextStyle(if (linkHover) Color.White else gold, 27.sp, textDecoration = TextDecoration.Underline),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        TutorialOption(scene)
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier.size(342.dp, 90.dp)
                .background(if (enterHover) Color(0xFFFFED9B) else gold, RoundedCornerShape(45.dp))
                .clickable(enter, null, enabled = scene.panelAmount >= .999f) { scene.enter() },
            contentAlignment = Alignment.Center,
        ) {
            BasicText("开始探索", style = TextStyle(Color(0xFF12100B), 34.sp, FontWeight.Bold, letterSpacing = 4.sp))
        }
    }
}

@Composable
private fun TutorialOption(scene: LaunchScene) {
    val input = remember { MutableInteractionSource() }
    val hover by input.collectIsHoveredAsState()
    val pressed by input.collectIsPressedAsState()
    val checked = scene.startTutorial
    val shape = RoundedCornerShape(34.dp)
    val ink = if (pressed) Color.Black else if (checked || hover) gold else Color.White
    Row(
        Modifier.size(382.dp, 72.dp)
            .background(if (pressed) gold else Color(0xEC101720), shape)
            .border(if (hover) 3.dp else 1.dp, if (hover) gold else Color(0xFF68707A), shape)
            .toggleable(checked, input, null, enabled = scene.panelAmount >= .999f, role = Role.Checkbox) {
                scene.toggleTutorial()
            },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(32.dp).border(3.dp, ink, RoundedCornerShape(7.dp))) {
            if (checked) {
                val mid = Offset(.42f * size.width, .71f * size.height)
                drawLine(ink, Offset(.22f * size.width, center.y), mid, 3.5f, StrokeCap.Round)
                drawLine(ink, mid, Offset(.79f * size.width, .28f * size.height), 3.5f, StrokeCap.Round)
            }
        }
        Spacer(Modifier.width(16.dp))
        BasicText("从新手教程开始", style = TextStyle(ink, 28.sp, FontWeight.Medium))
    }
}

@Composable
private fun LoadingRing(scene: LaunchScene, widthM: Float) {
    Canvas(Modifier.fillMaxSize()) {
        // 5 cm 为弧线中线半径，换算基于附件的实测物理宽度，不随显示密度变化。
        val r = size.width * .05f / widthM
        val stroke = Stroke(width = r * .08f, cap = StrokeCap.Round)
        val white = Color.White.copy(alpha = scene.ringAlpha)
        drawCircle(Color.Black.copy(alpha = .8f * scene.ringAlpha), r * 1.14f)
        drawCircle(white.copy(alpha = .23f * scene.ringAlpha), r, style = stroke)
        drawArc(white, -90f, scene.progress * 360f, false,
            center - Offset(r, r), Size(2 * r, 2 * r), style = stroke)
        // 资源暂未就绪时，内侧的光点仍在转动，外圈只表示实际进度。
        if (scene.progress < 1f) {
            val angle = Math.toRadians(scene.ringAngle.toDouble())
            drawCircle(gold.copy(alpha = scene.ringAlpha), r * .055f,
                center + Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()) * (r * .78f))
        }
    }
}
