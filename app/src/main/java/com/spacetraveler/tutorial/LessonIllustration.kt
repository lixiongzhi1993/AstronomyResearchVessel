package com.spacetraveler.tutorial

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.cos
import kotlin.math.sin

private val frost = Color(0xFFDEEEFA)
private val aqua = Color(0xFF6AE0E4)
private val ocean = Color(0xFF276192)
private val night = Color(0xFF071423)
private val honey = Color(0xFFFFD16F)
private val mint = Color(0xFF70ECB4)
private val coral = Color(0xFFFF9595)

private fun phase(t: Float, start: Float, duration: Float) =
    ((t - start) / duration).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

/** 只在卡片出现时重绘插图。以 208 × 208 的局部坐标作画，换句、重听都从头演示。 */
@Composable
internal fun LessonIllustration(generation: Int, key: String, modifier: Modifier) {
    val panel = remember(key) { HudTopic.forKey(key) }
    val time = remember(generation) { mutableFloatStateOf(0f) }
    LaunchedEffect(generation) {
        val start = withFrameMillis { it }
        var last = start
        while (true) withFrameMillis { now ->
            if (now - last >= 42) {
                time.floatValue = (now - start) * .001f
                last = now
            }
        }
    }
    Canvas(modifier) {
        val sec = time.floatValue
        scale(size.width / 208f, size.height / 208f, Offset.Zero) {
            drawRoundRect(night, size = Size(208f, 208f), cornerRadius = CornerRadius(20f))
            for (i in 1..25) {
                val x = 10f + (i * 71) % 188
                val y = 10f + (i * 29) % 188
                drawCircle(frost.copy(alpha = .24f + .14f * sin(sec * 2f + i)), 1.2f, Offset(x, y))
            }
            if (panel != null) {
                hud(sec, panel.cell)
                return@scale
            }
            when (key) {
                "hudopen", "showhud", "sword" -> sword(sec, false)
                "hudclose", "hidehud" -> sword(sec, true)
                "navview", "expand" -> hud(sec, HudTopic.entries[(sec / 1.25f).toInt() % HudTopic.entries.size].cell)
                "findinventory" -> hud(sec, HudTopic.INVENTORY.cell)
                "navgaze" -> hud(sec, HudTopic.CELESTIAL.cell)
                "progress", "navauto", "skip" -> touch(sec)
                "stow", "discreturn", "orbit", "discorbit", "record", "discmake", "discpreview" -> disc(sec, key)
                "bell", "discplay", "seedisc", "discstop", "discpause", "discbell", "discswitch" -> bell(sec, key)
                "chart", "chartuse", "chartselect", "chartmenu", "chartmove", "waypoint", "getchart", "placechart" ->
                    chart(sec)
                "chartplanet", "chartmoon" -> system(sec)
                "throttle", "stick", "seelever", "seestick", "gripnow", "griplock", "lever", "mode" -> lever(sec, key)
                "tablet", "seetablet", "console", "seeconsole", "gettablet", "gear", "gazeui", "tap" -> touch(sec)
                "newwindow", "sky", "scan", "empty", "seewindow", "liftwindow", "pinchwindow", "realwindow" -> window(sec)
                "shipanchor", "turnanchor", "anchor", "showanchor", "sight" -> anchor(sec)
                else -> bird(sec)
            }
        }
    }
}

private fun DrawScope.line(a: Offset, b: Offset, color: Color = aqua, w: Float = 3.5f) {
    drawLine(color, a, b, w, StrokeCap.Round)
}

private fun DrawScope.screen(x: Float, y: Float, w: Float, h: Float, edge: Color) {
    val top = Offset(x, y)
    val size = Size(w, h)
    drawRoundRect(night, top, size, CornerRadius(8f))
    drawRoundRect(edge.copy(alpha = .14f), top, size, CornerRadius(8f))
    drawRoundRect(edge, top, size, CornerRadius(8f), Stroke(3f))
}

private fun DrawScope.orb(center: Offset, r: Float, color: Color) {
    val shine = center - Offset(.35f * r, .4f * r)
    drawCircle(Brush.radialGradient(listOf(frost, color, ocean, night), shine, 1.68f * r), r, center)
    drawCircle(color, r, center, style = Stroke(1.4f))
}

private fun DrawScope.cursor(point: Offset, phase: Float) {
    drawCircle(honey.copy(alpha = .15f), 16f, point)
    drawCircle(honey, 5f, point)
    drawCircle(honey, 21f - 11f * phase, point, style = Stroke(2.5f))
}

/** 食指、中指贴合并伸直，拇指压住其余两指。箭头与整个手掌同向。 */
private fun DrawScope.sword(sec: Float, up: Boolean) {
    val t = phase(sec % 3.1f, .65f, 1.12f)
    val y = if (up) 56f * (1f - t) else 56f * t
    val show = if (up) 1f - t else t
    for (i in 0..3) {
        val x = 11f + (i % 2) * 149f
        val top = 16f + (i / 2) * 142f
        screen(x, top, 35f * show + 9f, 31f, if (show > .5f) aqua else ocean)
    }
    val a = if (up) 60f else 148f
    val d = if (up) 1f else -1f
    line(Offset(163f, 208f - a), Offset(163f, a), honey, 5f)
    for (side in listOf(-1, 1)) line(Offset(163f, a), Offset(163f + side * 11f, a + d * 13f), honey, 5f)
    translate(57f, 15f + y) {
        val palm = Path().apply {
            moveTo(22f, 120f)
            cubicTo(20f, 100f, -2f, 85f, 5f, 66f)
            lineTo(24f, 60f); lineTo(69f, 58f)
            cubicTo(84f, 74f, 71f, 94f, 64f, 111f)
            lineTo(64f, 120f); close()
        }
        drawPath(palm, frost)
        for (i in 0..1) {
            val x = 13f + 17f * i
            line(Offset(x, 69f), Offset(x, 15f - i * 5f), frost, 16f)
            line(Offset(x - 3f, 31f), Offset(x + 3f, 31f), ocean, 1.8f)
            line(Offset(47f + i * 16f, 52f + i * 7f), Offset(46f + i * 16f, 75f), ocean, 18f)
            line(Offset(47f + i * 16f, 52f + i * 7f), Offset(46f + i * 16f, 75f), aqua, 14f)
        }
        line(Offset(12f, 84f), Offset(48f, 69f), ocean, 21f)
        line(Offset(12f, 84f), Offset(48f, 69f), frost, 16f)
    }
}

private fun DrawScope.hud(sec: Float, slot: Int) {
    for (i in 0..3) {
        val x = 20f + (i % 2) * 90f
        val y = 34f + (i / 2) * 78f
        val edge = if (slot == i) honey else ocean
        screen(x, y, 77f, 60f, edge)
        if (i == 2) {
            drawOval(edge, Offset(x + 10f, y + 19f), Size(57f, 21f), style = Stroke(2f))
            orb(Offset(x + 38f, y + 30f), 9f, aqua)
        } else if (i == 3) {
            for (j in 0..2) {
                drawCircle(if (j == 0) mint else edge, 4f, Offset(x + 15, y + 16 + j * 14))
                line(Offset(x + 27, y + 16 + j * 14), Offset(x + 60, y + 16 + j * 14), edge)
            }
        } else {
            line(Offset(x + 12, y + 17), Offset(x + 49, y + 17), edge)
            line(Offset(x + 12, y + 32), Offset(x + 65, y + 32), edge)
            line(Offset(x + 12, y + 44), Offset(x + 38, y + 44), edge)
        }
        if (i == slot) cursor(Offset(x + 57f, y + 36f), .5f + .5f * sin(sec * 4))
    }
}

private fun DrawScope.disc(sec: Float, key: String) {
    val back = key == "stow" || key == "discreturn"
    val t = sec % 3.9f
    val slide = phase(t, .7f, 1.9f)
    screen(13f, 113f, 90f, 63f, if (back && slide > .85f) mint else aqua)
    for (i in 0..2) line(Offset(29f, 129f + 14f * i), Offset(64f, 129f + 14f * i), ocean)
    for (i in 1..3) drawOval(ocean, Offset(145f - 18 * i, 72f - 10 * i),
        Size(36f * i, 20f * i), style = Stroke(2f))
    orb(Offset(145f, 72f), 11f, honey)
    val from = Offset(58f, 144f)
    val to = Offset(112f, 60f)
    val p = if (back) 1f - slide else slide
    val center = from + (to - from) * p - Offset(30f * sin(p * 3.14159f), 0f)
    for (i in 1..7) drawCircle(aqua.copy(alpha = .6f), 2f, from + (to - from) * (i / 8f))
    orb(center, 18f - (if (back) 15f * phase(t, 2.72f, .42f) else 0f), aqua)
    if (t < 2.7f) drawArc(honey, 5f, 167f, false, center - Offset(24f, 24f), Size(48f, 48f), style = Stroke(5f))
    if (back && t >= 2.7f) {
        line(Offset(42f, 142f), Offset(54f, 154f), mint, 5f)
        line(Offset(54f, 154f), Offset(77f, 130f), mint, 5f)
    }
}

private fun DrawScope.bell(sec: Float, key: String) {
    val t = sec % 4f
    val p = phase(t, .6f, 1.82f)
    val c = Offset(104f, 118f)
    orb(c, 67f, ocean)
    for (i in 0..3) drawArc(if (i == 2) mint else aqua, 8f, 164f, false,
        Offset(39f, 65f + i * 24f), Size(130f, 24f), style = Stroke(if (i == 2) 7f else 3f))
    val reverse = key == "discstop" || key == "discpause"
    val q = if (reverse) 1f - p else p
    val at = Offset(104f + 21f * q, 40f + (if (key == "discpause") -15f else 96f) * q)
    drawCircle(night, 17f, at)
    drawCircle(honey, 12f, at)
    drawCircle(frost, 3f, at - Offset(4f, 5f))
    line(at + Offset(-12f, 8f), at + Offset(12f, 8f), honey, 4f)
    if (p >= 1f && !reverse) {
        for (i in 0..2) {
            val x = 158f + i * 11f
            val d = 10f + 7f * sin(sec * 9 + i * 2)
            line(Offset(x, 44f - d), Offset(x, 44f + d), mint, 5f)
        }
    }
}

private fun DrawScope.chart(sec: Float) {
    val angle = .18f + .3f * sin(sec * .74f)
    fun project(x: Float, y: Float, z: Float): Offset {
        val u = x * cos(angle) - z * sin(angle)
        val depth = z * cos(angle) + x * sin(angle)
        val k = 59f / (1f + depth * .12f)
        return Offset(100f + k * u, 106f + k * (.91f * y - .31f * depth))
    }
    for (x in listOf(-1f, 1f)) for (y in listOf(-1f, 1f)) {
        line(project(x, y, -1f), project(x, y, 1f), ocean, 2f)
        line(project(-1f, x, y), project(1f, x, y), ocean, 2f)
        line(project(x, -1f, y), project(x, 1f, y), ocean, 2f)
    }
    for (i in 0..34) {
        val angleRad = i * 2.4f
        val radius = .15f + i * .022f
        drawCircle(if (i % 3 == 0) aqua else frost, 1.7f + i % 3,
            project(radius * cos(angleRad), radius * sin(angleRad), sin(i * 7f)))
    }
    val t = sec % 4f
    val c = project(-.12f, -.2f, -.28f)
    val appear = phase(t, .66f, .38f)
    orb(c, 8f + appear * 6f, aqua)
    drawCircle(honey, 16f + appear * 14f, c, style = Stroke(2f))
    val menu = c + Offset(36f, -14f)
    if (appear > .8f) {
        screen(menu.x, menu.y, 46f, 44f, aqua)
        for (i in 0..1) line(menu + Offset(10f, 14f + 16 * i), menu + Offset(35f, 14f + 16 * i), frost)
    }
    cursor(c + Offset(59f, 1f) * phase(t, 1.36f, .9f), .5f + .5f * sin(4f * t))
}

private fun DrawScope.system(sec: Float) {
    val sun = Offset(29f, 109f)
    drawOval(ocean, Offset(-87f, 36f), Size(232f, 146f), style = Stroke(4f))
    orb(sun, 23f, honey)
    val t = .34f * sin(sec)
    val planet = sun + Offset(116f * cos(t), 73f * sin(t))
    drawOval(coral, planet - Offset(42f, 27f), Size(84f, 54f), style = Stroke(2f))
    orb(planet, 20f, aqua)
    orb(planet + Offset(42f * cos(2 * sec), 27f * sin(2 * sec)), 10f, frost)
}

private fun DrawScope.lever(sec: Float, key: String) {
    val lock = key == "griplock"
    val t = sec % 5.1f
    val shift = if (lock) 29f * phase(t, 3f, 1f) else 0f
    val base = Offset(92f + shift, 140f)
    screen(base.x - 63f, base.y - 10f, 126f, 38f, if (lock && t > 3f) mint else aqua)
    if (key in listOf("seelever", "lever", "throttle")) {
        val y = 87f + 31f * sin(sec * 2.1f)
        for (x in listOf(69f, 121f)) {
            line(Offset(x, 43f), Offset(x, 141f), ocean, 8f)
            line(Offset(x, y - 13f), Offset(x, y + 13f), honey, 20f)
        }
        line(Offset(69f, y), Offset(121f, y), frost, 5f)
    } else {
        rotate(if (lock) 0f else 18f * sin(2.6f * sec), base) {
            line(base, base - Offset(0f, 75f), ocean, 15f)
            line(base - Offset(0f, 57f), base - Offset(0f, 97f), if (lock) frost else honey, 29f)
            drawCircle(aqua, 11f, base)
        }
    }
    if (lock) drawArc(honey, -90f, 360f * (t / 3f).coerceAtMost(1f), false,
        base - Offset(18f, 9f), Size(36f, 36f), style = Stroke(5f))
}

private fun DrawScope.touch(sec: Float) {
    screen(16f, 43f, 176f, 124f, aqua)
    val target = Offset(104f, 86f)
    val progress = phase(sec % 3f, .33f, 1f)
    for (i in 0..5) {
        val c = Offset(58f + 46f * (i % 3), 86f + 42f * (i / 3))
        drawRoundRect(if (i == 1 && progress > .95f) mint else ocean,
            c - Offset(14f, 14f), Size(28f, 28f), CornerRadius(6f))
        drawCircle(frost, 5f, c)
    }
    cursor(target + Offset(43f, 38f) * (1f - progress), phase(sec % 3f, 1.5f, .52f))
}

private fun DrawScope.window(sec: Float) {
    val t = phase(sec % 4f, .9f, 1.8f)
    val edge = if (t > .9f) mint else aqua
    for (i in 0..5) {
        val pos = 44f + 26f * i
        line(Offset(pos, 29f), Offset(pos, 150f), edge.copy(alpha = .6f), 2f)
        line(Offset(37f, 29f + i * 24f), Offset(181f, 29f + i * 24f), edge.copy(alpha = .6f), 2f)
    }
    val c = Offset(81f + t * 28f, 137f - t * 46f)
    screen(c.x - 55f, c.y - 37f, 110f, 74f, if (t > .9f) mint else frost)
    if (t > .9f) {
        orb(c, 19f, ocean)
        drawOval(honey, c - Offset(32f, 10f), Size(64f, 20f), style = Stroke(2f))
    } else cursor(c + Offset(54f, 0f), t)
}

private fun DrawScope.anchor(sec: Float) {
    val c = Offset(104f, 114f)
    val angle = 30f * sin(sec * 1.65f)
    drawCircle(ocean, 68f, c, style = Stroke(2f))
    rotate(angle, c) {
        val tip = c - Offset(0f, 71f)
        line(c, tip, honey, 2f)
        drawCircle(aqua, 11f, tip, style = Stroke(3f))
        line(tip - Offset(17f, 0f), tip + Offset(17f, 0f))
        line(tip - Offset(0f, 17f), tip + Offset(0f, 17f))
        val ship = Path().apply {
            moveTo(104f, 68f)
            lineTo(142f, 146f)
            lineTo(104f, 133f)
            lineTo(66f, 146f)
            close()
        }
        drawPath(ship, honey)
        line(c - Offset(0f, 8f), c + Offset(0f, 13f), night, 6f)
    }
}

private fun DrawScope.bird(sec: Float) {
    translate(0f, 4f * sin(sec * 2f)) {
        val c = Offset(109f, 108f)
        val tail = Offset(43f, 162f)
        val beak = Offset(149f, 88f)
        line(c, tail, ocean, 14f)
        rotate(-31f, c) { drawOval(aqua, Offset(68f, 85f), Size(83f, 46f)) }
        line(beak, Offset(189f, 98f), honey, 4f)
        drawCircle(mint, 21f, beak)
        drawCircle(night, 4.5f, beak + Offset(5f, -4f))
        rotate(20f * sin(sec * 11f), c) {
            val wing = Path().apply {
                moveTo(113f, 107f)
                quadraticTo(54f, 107f, 34f, 42f)
                quadraticTo(104f, 47f, 113f, 107f)
                close()
            }
            drawPath(wing, ocean)
            drawPath(wing, frost, style = Stroke(2.5f))
        }
    }
}
