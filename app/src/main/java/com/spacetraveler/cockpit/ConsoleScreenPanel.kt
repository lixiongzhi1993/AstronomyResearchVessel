package com.spacetraveler.cockpit

import com.spacetraveler.universe.MoonDiagram
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot

/**
 * 中央仪表台中间屏的**平台面板内容**（Compose）。
 *
 * ## 与之前那张贴图的关系
 *
 * 2026-12-04 之前这块屏是"CPU 光栅化一张 512×438 贴图 + 加法混合四边形"：
 * 1 张贴图 1.20 px/mm，每次内容变化都要重建一次贴图（模拟器 700–900 ms，KB C50）。
 * 现在改成平台托管面板：内容是真的 Compose，文字是真矢量，点击由平台派发，
 * 指向点也由平台绘制（不再需要自绘光标）。
 *
 * ## 版面口径：UV 矩形绝对定位 + 物理毫米字号
 *
 * 标签栏、按钮、星球的矩形都来自 [ConsoleScreenLayout]（`TAB_RECTS` / `START_BUTTON_RECT` …），
 * 和 `hitTest` 是同一份常量 —— "画在哪"与"点得中哪"不可能各说各话，
 * 调试通道 `cockpit screen tap <u> <v>` 也与真实点击走同一条判定。
 *
 * 字号与内边距一律写**物理毫米**（见 [mmDp] / [mmSp]）：旧贴图 512 px 铺在 372 mm 玻璃上，
 * 1 版式 px ≈ 0.73 mm，所以旧版面 19 px 的正文 ≈ 13 mm —— 这里按同比例取值，
 * 换来的只是同一版面变清晰，不是"字突然变大/变小"。
 *
 * ## density 必须重置成 1
 *
 * 平台给面板注入的 density 是 2.0，而面板像素面只按声明的 dp 数分配（KB C32）：
 * 不重置的话 1 dp 变成 2 px，版面整体缩成一半。这里固定 density = 1、fontScale = 1，
 * 于是 1 dp = 1 px，而 [ConsolePanelSpec] 已经把 dp 数按 2 倍超采样算好。
 */
@Composable
fun ConsoleScreenPanel(actions: ConsolePanelActions) {
    CompositionLocalProvider(
        LocalDensity provides Density(density = 1f, fontScale = 1f),
    ) {
        val page = actions.consolePanelPage.value
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .pointerInput(actions) {
                        // 一次点击 → 面板 UV → 宿主用 ConsoleScreenLayout.hitTest 判语义。
                        // 不用逐控件 clickable 是有意的：命中必须与调试通道同一条，
                        // 否则"调试点得动、手柄点不动"这类分叉会藏在两个实现之间。
                        detectTapGestures { offset ->
                            val width = size.width.toFloat()
                            val height = size.height.toFloat()
                            if (width <= 0f || height <= 0f) return@detectTapGestures
                            actions.onConsolePanelTap(
                                (offset.x / width).coerceIn(0f, 1f),
                                (offset.y / height).coerceIn(0f, 1f),
                            )
                        }
                    },
        ) {
            // 底色是**梯形**（第一层，压在内容之下）：面板载体是玻璃梯形的外接矩形，
            // 四角留空 ⇒ 露出的就是玻璃 / 边框本身，屏的暗色区域正好铺满显示区。
            TrapezoidBackdrop()
            if (page == null) {
                WaitingContent()
            } else {
                TabBar(page)
                when (page.tab) {
                    ConsoleScreenTab.INFO -> InfoContent(page.info)
                    ConsoleScreenTab.NAVIGATION -> NavigationContent(page.navigation)
                    ConsoleScreenTab.AUTOPILOT -> AutopilotContent(page)
                }
            }
        }
    }
}

/**
 * 面板底色：上缘满宽、下缘收窄到 [ConsoleScreenLayout.visibleWidthRatioAt] 的梯形。
 *
 * 未填充的四角**保持透明**（Compose 面天然带 alpha），所以玩家看到的是
 * "屏填满玻璃梯形"，而不是"矩形屏压在玻璃上"。
 */
@Composable
private fun TrapezoidBackdrop() {
    val bottomRatio = ConsoleScreenLayout.visibleWidthRatioAt(1f)
    Canvas(Modifier.fillMaxSize()) {
        val halfBottom = size.width * bottomRatio * 0.5f
        val halfTop = size.width * 0.5f
        val path =
            Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(halfTop + halfBottom, size.height)
                lineTo(halfTop - halfBottom, size.height)
                close()
            }
        drawPath(path, PANEL_BACKGROUND)
    }
}

// ---------------------------------------------------------------------------
// 三个页
// ---------------------------------------------------------------------------

/** 数据还没组出来时的占位（会话未就绪 / 刚进场景的那一两帧）。 */
@Composable
private fun WaitingContent() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        BasicText(
            text = "仪表台屏启动中…",
            style = TextStyle(fontSize = mmSp(TYPE_SMALL), color = TEXT_TERTIARY),
        )
    }
}

/** 顶部三个标签：位置与命中区都取 [ConsoleScreenLayout.TAB_RECTS]。 */
@Composable
private fun TabBar(page: ConsoleScreenPage) {
    // 玩家不在「驾驶」页、而此刻可以起飞 / 降落 ⇒ 那一格标签底色慢闪（2026-12-05 需求）
    val hintTab = page.autopilotTabHint()
    ConsoleScreenLayout.TAB_RECTS.forEach { (tab, rect) ->
        val active = page.tab == tab
        val blinking = hintTab && tab == ConsoleScreenTab.AUTOPILOT
        GuidePulseBox(
            modifier =
                Modifier.offset(x = uxDp(rect.u0), y = vyDp(rect.v0))
                    .size(width = wDp(rect.u0, rect.u1), height = hDp(rect.v0, rect.v1)),
            active = blinking,
            base = if (active) TAB_BACKGROUND_ACTIVE else TAB_BACKGROUND,
            peak = TAB_HINT_GREEN,
            shape = TAB_CORNER,
        ) {
            BasicText(
                text = tab.label,
                style =
                    TextStyle(
                        fontSize = mmSp(TYPE_TAB),
                        color = if (active || blinking) ACCENT else TEXT_SECONDARY,
                        fontWeight = if (active || blinking) FontWeight.Medium else FontWeight.Normal,
                    ),
            )
            if (active) {
                // 选中下划线贴着标签底边：与平板标签栏同一套"亮线表示在哪一页"
                Box(
                    Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth(0.60f)
                        .height(mmDp(2.2f))
                        .background(ACCENT, RoundedCornerShape(50)),
                )
            }
        }
    }
}

/** 「信息」页：结构资料 + 位置链 + 速度大数字 + 驾驶模式。 */
@Composable
private fun InfoContent(info: ConsoleInfoPage) {
    val rect = ConsoleScreenLayout.CONTENT_RECT
    Column(
        modifier =
            Modifier.offset(x = uxDp(rect.u0), y = vyDp(rect.v0))
                .size(width = wDp(rect.u0, rect.u1), height = hDp(rect.v0, rect.v1)),
    ) {
        BasicText(
            text = info.structureTitle,
            style = TextStyle(fontSize = mmSp(TYPE_TITLE), color = TEXT_PRIMARY, fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(mmDp(GAP_LINE)))
        info.structureLines.take(MAX_INFO_STRUCTURE_LINES).forEach { line ->
            BasicText(
                text = line,
                style = TextStyle(fontSize = mmSp(TYPE_BODY), color = TEXT_SECONDARY),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(mmDp(GAP_TIGHT)))
        }
        Spacer(Modifier.height(mmDp(GAP_BLOCK)))
        Hairline()
        Spacer(Modifier.height(mmDp(GAP_BLOCK)))
        LabeledLine(label = "位置", value = info.positionChain, valueColor = TEXT_PRIMARY)
        LabeledLine(label = "经纬", value = info.coordinates, valueColor = TEXT_SECONDARY)
        Spacer(Modifier.height(mmDp(GAP_BLOCK)))
        BasicText(text = "速度", style = TextStyle(fontSize = mmSp(TYPE_LABEL), color = TEXT_TERTIARY))
        BasicText(
            text = info.speedText,
            style = TextStyle(fontSize = mmSp(TYPE_SPEED), color = TEXT_PRIMARY, fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(mmDp(GAP_BLOCK)))
        BasicText(
            text = info.driveStatus.label,
            style =
                TextStyle(
                    fontSize = mmSp(TYPE_MODE),
                    color = driveStatusColor(info.driveStatus),
                ),
        )
    }
}

/**
 * 「定位」页：行星系示意图（左）+ 选中目标信息（右）。
 *
 * 圆点位置与命中圈都来自 [ConsoleScreenLayout.planetPixelOf] / [planetAt]：
 * 绘制时用同一个尺度把版式像素换成面板像素 —— 版式画布宽 [ConsoleScreenLayout.TEXTURE_WIDTH_PX]，
 * 面板宽 [ConsolePanelSpec.WIDTH_DP] px，比值就是 `Canvas` 里要乘的那个数。
 */
@Composable
private fun NavigationContent(nav: ConsoleNavigationPage) {
    val diagramScale = ConsolePanelSpec.WIDTH_DP.toFloat() / ConsoleScreenLayout.TEXTURE_WIDTH_PX
    Canvas(Modifier.fillMaxSize()) {
        val (centerX, centerY) = ConsoleScreenLayout.navDiagramCenterPx()
        val center = Offset(centerX * diagramScale, centerY * diagramScale)
        // 中心天体（主星）
        drawCircle(color = ACCENT, radius = mmToPx(3.2f), center = center)
        nav.bodies.forEach { body ->
            val (px, py) = ConsoleScreenLayout.planetPixelOf(body)
            val point = Offset(px * diagramScale, py * diagramScale)
            val (hx, hy) = ConsoleScreenLayout.parentPixelOf(body)
            val origin = if (body.moon == null) center else Offset(hx * diagramScale, hy * diagramScale)
            val orbitRadius = (point - origin).getDistance()
            val scale = ConsoleScreenLayout.navBodyRadiusPx(body) * diagramScale / mmToPx(2.4f) *
                if (body.moon == null) 1f else MoonDiagram.RADIUS_RATIO
            if (orbitRadius > 0f) {
                drawCircle(
                    color = if (body.moon == null) ORBIT_COLOR else Color(MoonDiagram.ORBIT_ARGB),
                    radius = orbitRadius,
                    center = origin,
                    style = Stroke(width = mmToPx(0.5f) * if (body.moon == null) 1f else MoonDiagram.WIDTH_RATIO),
                )
            }
            drawCircle(
                color = if (body.selected) ACCENT else BODY_COLOR,
                radius = mmToPx(2.4f) * scale,
                center = point,
            )
            if (body.selected) {
                drawCircle(
                    color = ACCENT,
                    radius = mmToPx(5.0f) * scale,
                    center = point,
                    style = Stroke(width = mmToPx(0.7f)),
                )
            }
        }
    }
    // 左上角标题
    val header = ConsoleScreenLayout.CONTENT_RECT
    BasicText(
        text = "${nav.tierLabel} · ${nav.structureName}",
        modifier = Modifier.offset(x = uxDp(header.u0), y = vyDp(header.v0)),
        style = TextStyle(fontSize = mmSp(TYPE_NAV_HEADER), color = TEXT_PRIMARY, fontWeight = FontWeight.Medium),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    // 右侧说明：选中目标 / 空态提示 / 操作提示
    Column(
        modifier = Modifier.offset(x = uxDp(NAV_SIDE_U0), y = vyDp(0.30f)).width(wDp(NAV_SIDE_U0, 0.96f)),
    ) {
        BasicText(text = "锁定目标", style = TextStyle(fontSize = mmSp(TYPE_LABEL), color = TEXT_TERTIARY))
        Spacer(Modifier.height(mmDp(GAP_LINE)))
        BasicText(
            text = nav.selectedName ?: "未选中",
            style =
                TextStyle(
                    fontSize = mmSp(TYPE_NAV_SELECTED),
                    color = if (nav.selectedName != null) ACCENT else TEXT_SECONDARY,
                    fontWeight = FontWeight.Medium,
                ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(mmDp(GAP_BLOCK)))
        BasicText(
            text = nav.emptyHint ?: "点示意图上的星球可锁定或解除锁定",
            style = TextStyle(fontSize = mmSp(TYPE_SMALL), color = TEXT_TERTIARY),
        )
    }
}

/**
 * 「驾驶」页：航线列表 + 开始 / 停止 / 起飞降落按钮 + 上一次操作的回执 + 屏底状态行。
 *
 * 右下角那一格是**唯一**且**互斥**的起降按钮（天体世界里才画）：
 * 谁出现、是否可点、要不要慢闪全由 [ConsoleScreenPage.surfaceButton] 决定，
 * 这里不再按 `docked` / 高度各判一次 —— 判据只有一份，屏与调试通道才会同一条。
 */
@Composable
private fun AutopilotContent(page: ConsoleScreenPage) {
    val autopilot = page.autopilot
    val rect = ConsoleScreenLayout.CONTENT_RECT
    Column(
        modifier =
            Modifier.offset(x = uxDp(rect.u0), y = vyDp(rect.v0))
                .size(width = wDp(rect.u0, rect.u1), height = hDp(rect.v0, AUTOPILOT_LIST_V1)),
    ) {
        if (autopilot.previewTarget != null) {
            LabeledLine(autopilot.phaseText, autopilot.previewTarget, ACCENT)
            autopilot.remaining?.let { LabeledLine("距离", it, TEXT_SECONDARY) }
        } else if (autopilot.stops.isEmpty()) {
            BasicText("瞄准或锁定目标后即可开始", style = TextStyle(fontSize = mmSp(TYPE_TITLE), color = TEXT_PRIMARY))
            Spacer(Modifier.height(mmDp(GAP_LINE)))
            BasicText("在星图或平板导航中添加后续航点", style = TextStyle(fontSize = mmSp(TYPE_BODY), color = TEXT_SECONDARY))
        } else {
            val focus = autopilot.focus
            BasicText(
                text = "${autopilot.phaseText}  ${focus + 1}/${autopilot.stops.size}     ${autopilot.remaining.orEmpty()}",
                style = TextStyle(fontSize = mmSp(TYPE_TITLE), color = ACCENT, fontWeight = FontWeight.Medium),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(mmDp(GAP_TIGHT)))
            for (index in autopilot.visibleStops) {
                val active = index == focus
                val marker = when {
                    index in autopilot.skipped -> "跳过"
                    index < focus -> "已到"
                    active -> "▶"
                    else -> "·"
                }
                val color = when {
                    active -> ACCENT
                    index < focus -> TEXT_TERTIARY
                    else -> TEXT_SECONDARY
                }
                val style = TextStyle(fontSize = mmSp(TYPE_BODY), color = color)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(marker, modifier = Modifier.width(mmDp(39f)), style = style)
                    BasicText(
                        "${index + 1}   ${autopilot.stops[index]}",
                        modifier = Modifier.weight(1f), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    BasicText(autopilot.actions.getOrNull(index).orEmpty(), style = style)
                }
            }
        }
    }
    autopilot.notice?.let { notice ->
        BasicText(
            text = notice,
            modifier =
                Modifier.offset(x = uxDp(rect.u0), y = vyDp(NOTICE_V0))
                    .width(wDp(rect.u0, ConsoleScreenLayout.SURFACE_BUTTON_RECT.u1)),
            style = TextStyle(fontSize = mmSp(TYPE_SMALL), color = TEXT_SECONDARY),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    // 状态行：贴着屏底（0.905..0.96，17.5 mm），一行 11 mm 的字放得下，不会被裁掉
    BasicText(
        text = autopilot.driveStatus.label,
        modifier = Modifier.offset(x = uxDp(rect.u0), y = vyDp(ConsoleScreenLayout.STATUS_V0)),
        style =
            TextStyle(
                fontSize = mmSp(TYPE_SMALL),
                color = driveStatusColor(autopilot.driveStatus),
            ),
    )
    ConsoleButton(rect = ConsoleScreenLayout.START_BUTTON_RECT, label = "开始自动驾驶", enabled = autopilot.canStart, filled = true)
    ConsoleButton(rect = ConsoleScreenLayout.STOP_BUTTON_RECT, label = "停止", enabled = autopilot.canStop, filled = false)
    // 右下角：起飞 / 降落（天体世界里才有；两种按钮互斥）
    page.surfaceButton?.let { button ->
        SurfaceActionButton(
            rect = ConsoleScreenLayout.SURFACE_BUTTON_RECT,
            label = button.action.label,
            enabled = button.enabled,
            blink = page.surfaceButtonHint(),
        )
    }
}

/**
 * 起降按钮：可点时是绿色，不可点时置灰；需要引导时底色在绿色与亮绿之间**慢闪**。
 *
 * 与 [ConsoleButton]（琥珀色的航线启停）刻意分开：绿色是起降判定的既定色，
 * 与平板驾驶页的绿按钮同一支，玩家低头看到的是同一件事。
 */
@Composable
private fun SurfaceActionButton(
    rect: ConsoleScreenLayout.Rect,
    label: String,
    enabled: Boolean,
    blink: Boolean,
) {
    GuidePulseBox(
        modifier =
            Modifier.offset(x = uxDp(rect.u0), y = vyDp(rect.v0))
                .size(width = wDp(rect.u0, rect.u1), height = hDp(rect.v0, rect.v1)),
        active = enabled && blink,
        base = if (enabled) ACTION_GREEN else BUTTON_DISABLED,
        peak = ACTION_GREEN_BRIGHT,
        shape = BUTTON_CORNER,
    ) {
        BasicText(
            text = label,
            style =
                TextStyle(
                    fontSize = mmSp(TYPE_BODY),
                    color = if (enabled) TEXT_PRIMARY else TEXT_TERTIARY,
                    fontWeight = FontWeight.Medium,
                ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 会慢闪的底色盒子：`active` 时底色在 [base] 与 [peak] 之间往复渐变（周期 [GUIDE_PULSE_HALF_MS] × 2）。
 *
 * 只有它自己重组（脉冲值只在这里被读到），所以一块面板里两处慢闪不会把整页表情重画。
 * 不闪时底色恒为 [base]，与普通 `Box(background(...))` 完全等价。
 */
@Composable
private fun GuidePulseBox(
    modifier: Modifier,
    active: Boolean,
    base: Color,
    peak: Color,
    shape: Shape = RectangleShape,
    content: @Composable BoxScope.() -> Unit,
) {
    val pulse = rememberGuidePulse(active)
    val color = if (active) lerp(base, peak, pulse) else base
    Box(modifier.background(color, shape), contentAlignment = Alignment.Center, content = content)
}

/**
 * 慢闪脉冲（0..1 三角波）。
 *
 * 用 [animate] 手动往返而不是 `rememberInfiniteTransition`：项目里平板滑杆 / 摇杆
 * 已经用同一套 API（`StickPad` / `AxisSlider`），动画时钟在本平台是验证过的。
 *
 * @param active `false` 时立刻归零并停手（不闪就不该有每帧重组）
 * @return 本帧的脉冲值（未激活时 0）
 */
@Composable
private fun rememberGuidePulse(active: Boolean): Float {
    val pulse = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (!active) {
            pulse.floatValue = 0f
            return@LaunchedEffect
        }
        while (true) {
            animate(0f, 1f, animationSpec = GUIDE_PULSE_SPEC) { value, _ -> pulse.floatValue = value }
            animate(1f, 0f, animationSpec = GUIDE_PULSE_SPEC) { value, _ -> pulse.floatValue = value }
        }
    }
    return pulse.floatValue
}

/** 状态行 / 信息页那一行驾驶状态的颜色。 */
private fun driveStatusColor(status: ConsoleDriveStatus): Color =
    when (status) {
        ConsoleDriveStatus.MANUAL -> TEXT_TERTIARY
        ConsoleDriveStatus.AUTOPILOT -> ACCENT
        ConsoleDriveStatus.AUTOPILOT_LANDING, ConsoleDriveStatus.AUTOPILOT_TAKEOFF -> ACTION_GREEN_BRIGHT
        ConsoleDriveStatus.LANDED -> ACTION_GREEN_BRIGHT
    }

/** 一个按 UV 矩形摆放的按钮（位置与命中区都由 [ConsoleScreenLayout] 给出）。 */
@Composable
private fun ConsoleButton(
    rect: ConsoleScreenLayout.Rect,
    label: String,
    enabled: Boolean,
    filled: Boolean,
) {
    Box(
        modifier =
            Modifier.offset(x = uxDp(rect.u0), y = vyDp(rect.v0))
                .size(width = wDp(rect.u0, rect.u1), height = hDp(rect.v0, rect.v1))
                .background(
                    when {
                        !enabled -> BUTTON_DISABLED
                        filled -> ACCENT
                        else -> BUTTON_OUTLINE
                    },
                    BUTTON_CORNER,
                ),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style =
                TextStyle(
                    fontSize = mmSp(TYPE_BODY),
                    color = if (enabled) TEXT_PRIMARY else TEXT_TERTIARY,
                    fontWeight = if (filled) FontWeight.Medium else FontWeight.Normal,
                ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------------------------------------------------------------------------
// 小部件
// ---------------------------------------------------------------------------

/** 「标签：值」一行（值在右侧，超长省略）。 */
@Composable
private fun LabeledLine(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(text = label, style = TextStyle(fontSize = mmSp(TYPE_LABEL), color = TEXT_TERTIARY))
        Spacer(Modifier.width(mmDp(GAP_LINE)))
        BasicText(
            text = value,
            modifier = Modifier.weight(1f),
            style = TextStyle(fontSize = mmSp(TYPE_BODY), color = valueColor),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(mmDp(GAP_TIGHT)))
}

/** 一条发丝分隔线。 */
@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(mmDp(0.5f)).background(HAIRLINE))
}

// ---------------------------------------------------------------------------
// 单位换算（毫米 → dp / sp）
// ---------------------------------------------------------------------------

/** 毫米 → dp（面板内排版；density 固定 1 ⇒ dp 与 px 同值）。 */
private fun mmDp(millimeters: Float): Dp = ConsolePanelSpec.dpFromMm(millimeters * CockpitLayout.CONSOLE_RATIO).dp

/** 毫米 → sp（fontScale 固定 1，与 dp 同值）。 */
private fun mmSp(millimeters: Float): TextUnit = ConsolePanelSpec.spFromMm(millimeters * CockpitLayout.CONSOLE_RATIO).sp

/** 版式横向 UV → dp（面板宽度 = [ConsolePanelSpec.WIDTH_DP]）。 */
private fun uxDp(u: Float): Dp = (u * ConsolePanelSpec.WIDTH_DP).dp

/** 版式纵向 UV → dp。 */
private fun vyDp(v: Float): Dp = (v * ConsolePanelSpec.HEIGHT_DP).dp

/** 一段横向 UV 的宽度（dp）。 */
private fun wDp(u0: Float, u1: Float): Dp = ((u1 - u0) * ConsolePanelSpec.WIDTH_DP).dp

/** 一段纵向 UV 的高度（dp）。 */
private fun hDp(v0: Float, v1: Float): Dp = ((v1 - v0) * ConsolePanelSpec.HEIGHT_DP).dp

/** 毫米 → 绘制像素（`Canvas` 的 `size` 已是 px；面板 density = 1 ⇒ 1 dp = 1 px）。 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.mmToPx(millimeters: Float): Float =
    ConsolePanelSpec.dpFromMm(millimeters * CockpitLayout.CONSOLE_RATIO)

// ---------------------------------------------------------------------------
// 配色与版面常量
// ---------------------------------------------------------------------------

/**
 * 字号为原版毫米值，转换时跟随仪表台等比缩放。
 *
 * 取值依据：旧贴图 512 px 铺满 372 mm 宽玻璃（1 px ≈ 0.73 mm），旧版面正文 19 px、
 * 标题 26 px、速度 34 px、标签 24 px。乘 0.73 后取整得到下面这组 ——
 * 版面比例与玩家看惯的那块屏一致，只是像素密度从 1.2 px/mm 提到 2.5 px/mm。
 */
private const val TYPE_TITLE: Float = 19f
private const val TYPE_NAV_HEADER: Float = 15f
private const val TYPE_BODY: Float = 14f
private const val TYPE_TAB: Float = 17f
private const val TYPE_LABEL: Float = 12f
private const val TYPE_SMALL: Float = 11f
private const val TYPE_MODE: Float = 13f
private const val TYPE_SPEED: Float = 25f
private const val TYPE_NAV_SELECTED: Float = 15f

/** 行间距（毫米）。 */
private const val GAP_TIGHT: Float = 3.5f
private const val GAP_LINE: Float = 7f
private const val GAP_BLOCK: Float = 12f

/** 「定位」页右侧信息栏的起始 U（画布左半留给示意图）。 */
private const val NAV_SIDE_U0 = 0.66f

/** 「驾驶」页航线列表的下边界（再往下是回执行与按钮）。 */
private const val AUTOPILOT_LIST_V1 = 0.70f

/** 「驾驶」页回执行的 V（按钮上方一行；只放一行，第二行会和按钮行重叠）。 */
private const val NOTICE_V0 = 0.735f

/**
 * 慢闪的半周期（毫秒）：0 → 1 与 1 → 0 各 900 ms，一个完整呼吸 1.8 s。
 *
 * 取 1.8 s 的理由：**慢闪**是提醒而不是警报。1 s 以内会读成"警告灯"，
 * 3 s 以上在一个起降流程里可能只闪一次，玩家容易错过。
 */
private const val GUIDE_PULSE_HALF_MS = 900

/** 慢闪的动画规格（线性，配合手动往返 ⇒ 三角波）。 */
private val GUIDE_PULSE_SPEC = tween<Float>(durationMillis = GUIDE_PULSE_HALF_MS, easing = LinearEasing)

/** 面板底色：比仪表台玻璃亮一档的深蓝黑（与平板 `appBackground` 同一族，但不发蓝光）。 */
private val PANEL_BACKGROUND = Color(0xFF0B1119)

/** 标签栏未选中的底色（几乎与面板同色，只用来分出可点区域）。 */
private val TAB_BACKGROUND = Color(0xFF111A26)

/** 标签栏选中的底色。 */
private val TAB_BACKGROUND_ACTIVE = Color(0xFF16243A)

/**
 * 「驾驶」标签慢闪时的峰值底色（浅绿）。
 *
 * 它是"提醒"而不是"选中"：亮度压在 [ACTION_GREEN] 与 [ACTION_GREEN_BRIGHT] 之间，
 * 与琥珀色的选中下划线不抢，玩家一眼能分出"这一页在提醒我"而不是"这一页被选中了"。
 */
private val TAB_HINT_GREEN = Color(0xFF2F7A57)

/** 起降按钮的绿色（可点、不闪时的底色）。 */
private val ACTION_GREEN = Color(0xFF1F7A4C)

/** 起降按钮慢闪时的峰值绿色（更亮，呼吸的"吸气"那一端）。 */
private val ACTION_GREEN_BRIGHT = Color(0xFF3ED68E)

/** 主文字。 */
private val TEXT_PRIMARY = Color(0xFFF3F6FB)

/** 次要文字。 */
private val TEXT_SECONDARY = Color(0xFF9AA5B8)

/** 三级文字（标签、提示）。 */
private val TEXT_TERTIARY = Color(0xFF68748A)

/** 强调色：与 HUD / 指向点同一支琥珀黄，跨屏视觉一致。 */
private val ACCENT = Color(0xFFFFD84A)

/** 轨道圈 / 未选中圆点。 */
private val ORBIT_COLOR = Color(0xFF2C3A4E)

/** 未选中的天体圆点。 */
private val BODY_COLOR = Color(0xFF8FA0B8)

/** 发丝线。 */
private val HAIRLINE = Color(0x1FFFFFFF)

/** 按钮（描边态）的底色。 */
private val BUTTON_OUTLINE = Color(0xFF16243A)

/** 按钮禁用态底色。 */
private val BUTTON_DISABLED = Color(0xFF121A26)

/** 标签圆角（2 mm，与平板同一档）。 */
private val TAB_CORNER = RoundedCornerShape((2f * CockpitLayout.CONSOLE_RATIO).dp)

/** 按钮圆角。 */
private val BUTTON_CORNER = RoundedCornerShape((2f * CockpitLayout.CONSOLE_RATIO).dp)

/** 「信息」页最多显示几行结构资料（再多会把下面的速度挤出屏）。 */
private const val MAX_INFO_STRUCTURE_LINES = 4
