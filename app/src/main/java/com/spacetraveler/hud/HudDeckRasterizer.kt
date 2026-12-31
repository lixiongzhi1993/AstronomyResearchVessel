package com.spacetraveler.hud

import com.spacetraveler.universe.MoonDiagram

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.spacetraveler.pointer.PointerCursorBitmap
import kotlin.math.cos
import kotlin.math.sin

/**
 * 把 [HudPanelContent] 画成一张 **640 × 512** 的位图（CPU 侧，不碰任何 SDK 类型）。
 *
 * ## 一张贴图，四种页
 *
 * 2026-12-03 起四屏的内容形态完全不同（见 [HudPage]）：hud-1 是文字 + 航线点阵、
 * hud-2 是图形页、hud-3 是两行读数、hud-4 是物品清单。
 * 分派只在这里的 `when (page)` 一处 —— 每加一种页面 = 加一个 `draw*` 函数，
 * 不在别处散落 `if (slot == ...)`。
 *
 * ## 为什么仍然是"黑底 + 加法混合"
 *
 * 设计稿要求无背景发光；而**几乎全透明的贴图 `TextureResource.create` 会报
 * `INVALID_CONTENT`**（KB C30）。加法混合下黑色 ⇔ 透明，所以 alpha 恒 255、亮度写进 RGB。
 *
 * ## 线程
 *
 * 只在渲染线程或 `hud-texture-upload` 后台线程调用：产出的位图会被立刻注册成 GPU 贴图
 * （调用方负责回收）。所有 `render*` 都是 `@Synchronized`：它们复用同一组可变 `Paint`
 * （字号 / 颜色每行重设），没有这把锁，主线程顺手重画一次就会让后台正在画的那一张串味。
 */
class HudDeckRasterizer(private val typeface: Typeface = HudPanelRasterizer.chooseTypeface()) {

    /** 主文字画笔；颜色 / 字号每次绘制前重设。 */
    private val textPaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = this@HudDeckRasterizer.typeface
            color = HudPanelSpec.PRIMARY_COLOR_ARGB
        }

    /** 线条 / 描边画笔（分隔线、航线虚线、轨道圈、按钮框）。 */
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /** 实心图形画笔（点、飞船标志、天体）。 */
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    /**
     * 画一块面板。
     *
     * @param content 该槽位的内容
     * @return 640 × 512 的位图（**调用方负责 `recycle()`**）
     */
    @Synchronized
    fun render(content: HudPanelContent): Bitmap {
        val bitmap =
            Bitmap.createBitmap(
                HudDeckSpec.PANEL_TEXTURE_WIDTH_PX,
                HudDeckSpec.PANEL_TEXTURE_HEIGHT_PX,
                Bitmap.Config.ARGB_8888,
            )
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        drawHeader(canvas, content.page.title)
        // 分派只有这一处：新增页面类型 = 新增一个 draw 函数
        when (val page = content.page) {
            is HudLocationPage -> drawLocationPage(canvas, page)
            is HudFlightPage -> drawFlightPage(canvas, page)
            is HudInventoryPage -> drawInventoryPage(canvas, page)
            is HudCelestialPage -> drawCelestialPage(canvas, page)
        }
        return bitmap
    }

    // ---- 公共装饰 ---------------------------------------------------------

    /**
     * 标题 + 标题下分隔线。
     *
     * 分隔线**不横贯整块**（横贯会像"一条表格线"），只在标题宽度内画。
     *
     * @param canvas 画布
     * @param title 标题
     */
    private fun drawHeader(canvas: Canvas, title: String) {
        val baseColor = HudPanelSpec.PRIMARY_COLOR_ARGB
        textPaint.textSize = TITLE_TEXT_PX
        textPaint.color = scaled(baseColor, 1f)
        canvas.drawText(
            fitText(title, CONTENT_RIGHT_PX - HudDeckLayout.CONTENT_LEFT_PX, TITLE_TEXT_PX),
            HudDeckLayout.CONTENT_LEFT_PX,
            HudDeckLayout.TITLE_BASELINE_PX,
            textPaint,
        )
        linePaint.color = scaled(baseColor, 0.35f)
        linePaint.strokeWidth = 1f
        linePaint.pathEffect = null
        canvas.drawLine(
            HudDeckLayout.CONTENT_LEFT_PX,
            HudDeckLayout.RULE_Y_PX,
            CONTENT_RIGHT_PX,
            HudDeckLayout.RULE_Y_PX,
            linePaint,
        )
    }

    // ---- hud-1：位置 / 目标 / 航线链 ---------------------------------------

    /**
     * hud-1 整页。
     *
     * 行序与用户需求原文一一对应（0 起）：位置链 / 位置坐标 / 目标链 / 目标坐标 /
     * 航线三行 / 航点信息。
     *
     * @param canvas 画布
     * @param page 页面
     */
    private fun drawLocationPage(canvas: Canvas, page: HudLocationPage) {
        val primary = HudPanelSpec.PRIMARY_COLOR_ARGB
        drawLabeledRow(canvas, 0, "位置", page.currentChain, primary)
        drawLabeledRow(canvas, 1, "坐标", page.currentCoordinates, scaled(primary, 0.78f))
        val targetColor =
            if (page.targetEmphasis == HudEmphasis.LOCKED) {
                HudPanelSpec.LOCKED_COLOR_ARGB
            } else {
                primary
            }
        drawLabeledRow(canvas, 2, page.targetState, page.targetChain, targetColor)
        drawLabeledRow(canvas, 3, "坐标", page.targetCoordinates, scaled(targetColor, 0.78f))

        page.route?.let { route -> drawRouteChain(canvas, route) }
        page.waypointInfo?.let { info ->
            drawLabeledRow(canvas, 7, "航点", info, HudPanelSpec.LOCKED_COLOR_ARGB)
        }
    }

    /**
     * 画"标签 + 主读数"一行。
     *
     * @param canvas 画布
     * @param rowIndex 行号（0 起）
     * @param label 左侧标签
     * @param value 主读数
     * @param valueColor 主读数颜色（已按语义选好）
     */
    private fun drawLabeledRow(
        canvas: Canvas,
        rowIndex: Int,
        label: String,
        value: String,
        valueColor: Int,
    ) {
        val top = HudDeckLayout.rowTopPx(rowIndex)
        textPaint.textSize = LABEL_TEXT_PX
        textPaint.color = scaled(HudPanelSpec.PRIMARY_COLOR_ARGB, HudPanelSpec.LABEL_BRIGHTNESS)
        canvas.drawText(label, HudDeckLayout.CONTENT_LEFT_PX, top + ROW_BASELINE_PX, textPaint)
        val valueLeft = HudDeckLayout.CONTENT_LEFT_PX + HudDeckLayout.LABEL_COLUMN_PX
        textPaint.textSize = ROW_TEXT_PX
        textPaint.color = valueColor
        canvas.drawText(
            fitText(value, CONTENT_RIGHT_PX - valueLeft, ROW_TEXT_PX),
            valueLeft,
            top + ROW_BASELINE_PX,
            textPaint,
        )
    }

    /**
     * 画航线链（第 5–7 行的蛇形点阵）。
     *
     * 连线用虚线、每格用不同图元：飞船标志 / 空心圆环 / 实心绿点 / 暗淡灰点。
     * 图元种类是 [HudRouteStopKind]（数据），这里只负责"怎么画"，不判任何状态。
     *
     * @param canvas 画布
     * @param route 航线链
     */
    private fun drawRouteChain(canvas: Canvas, route: HudRouteChain) {
        val points =
            route.stops.mapIndexedNotNull { index, _ -> HudRouteChainLayout.pointOf(index) }
        if (points.isEmpty()) return
        val primary = HudPanelSpec.PRIMARY_COLOR_ARGB

        // 相邻格位之间的虚线：先画线再画点，点会盖住线头，看起来是"串起来"的
        linePaint.strokeWidth = 2f
        linePaint.pathEffect = DashPathEffect(floatArrayOf(DASH_ON_PX, DASH_OFF_PX), 0f)
        linePaint.color = scaled(primary, 0.55f)
        points.zipWithNext { from, to ->
            canvas.drawLine(
                from.u * TEXTURE_WIDTH_PX,
                from.v * TEXTURE_HEIGHT_PX,
                to.u * TEXTURE_WIDTH_PX,
                to.v * TEXTURE_HEIGHT_PX,
                linePaint,
            )
        }
        linePaint.pathEffect = null

        points.forEachIndexed { index, point ->
            val stop = route.stops.getOrNull(index) ?: return@forEachIndexed
            val x = point.u * TEXTURE_WIDTH_PX
            val y = point.v * TEXTURE_HEIGHT_PX
            when (stop.kind) {
                HudRouteStopKind.SHIP -> drawShipMarker(canvas, x, y, primary)
                HudRouteStopKind.NEXT -> {
                    linePaint.strokeWidth = 3f
                    linePaint.color = HudPanelSpec.LOCKED_COLOR_ARGB
                    canvas.drawCircle(x, y, ROUTE_STOP_RADIUS_PX, linePaint)
                }
                HudRouteStopKind.AHEAD -> {
                    fillPaint.color = HudPanelSpec.LOCKED_COLOR_ARGB
                    canvas.drawCircle(x, y, ROUTE_STOP_RADIUS_PX, fillPaint)
                }
                HudRouteStopKind.PASSED -> {
                    fillPaint.color = HudPanelSpec.VISITED_COLOR_ARGB
                    canvas.drawCircle(x, y, ROUTE_STOP_RADIUS_PX, fillPaint)
                }
            }
        }
    }

    /**
     * 飞船标志：实心三角 + 短尾（与三维星图上的标志同构，缩到 20 px 以内）。
     *
     * @param canvas 画布
     * @param x 中心 x（像素）
     * @param y 中心 y（像素）
     * @param color 颜色
     */
    private fun drawShipMarker(canvas: Canvas, x: Float, y: Float, color: Int) {
        val half = ROUTE_STOP_RADIUS_PX
        val path =
            Path().apply {
                moveTo(x + half, y)
                lineTo(x - half * 0.6f, y - half * 0.8f)
                lineTo(x - half * 0.15f, y)
                lineTo(x - half * 0.6f, y + half * 0.8f)
                close()
            }
        fillPaint.color = color
        canvas.drawPath(path, fillPaint)
    }

    // ---- hud-3：载具状态 ---------------------------------------------------

    /**
     * hud-3：第一行速度、第二行距目标、**最后一行（第 8 行）驾驶模式**，其余留空。
     *
     * 驾驶模式的颜色是这一页唯一的语义色：自动驾驶绿、手动黄（用户 2026-12-04 补充需求 2）。
     *
     * @param canvas 画布
     * @param page 页面
     */
    private fun drawFlightPage(canvas: Canvas, page: HudFlightPage) {
        val primary = HudPanelSpec.PRIMARY_COLOR_ARGB
        drawLabeledRow(canvas, 0, "速度", "${page.vehicleLabel} · ${page.speedText}", primary)
        drawLabeledRow(canvas, 1, "距目标", page.distanceText, scaled(primary, 0.85f))
        val modeColor = if (page.drivingMode.isAutopilot) HudPanelSpec.LOCKED_COLOR_ARGB else primary
        drawLabeledRow(canvas, HUD_FLIGHT_MODE_ROW, "驾驶", page.drivingMode.label, modeColor)
    }

    // ---- hud-4：物品清单 ---------------------------------------------------

    /**
     * hud-4：**双列格位**，每格只写物品名，状态只用颜色表达（2026-12-08 R10）。
     *
     * | 状态 | 描边 / 字色 |
     * | --- | --- |
     * | 已放出 | 绿色（`LOCKED_COLOR_ARGB`，亮） |
     * | 未放出 | 琥珀色（`PRIMARY_COLOR_ARGB`，暗） |
     *
     * 不再写「已放出 / 已收起」：那是注释不是信息，用户明确要求去掉。
     * 格位几何只从 `HudInventoryLayout.cellRect` 取，与命中判定同一份。
     *
     * @param canvas 画布
     * @param page 页面
     */
    private fun drawInventoryPage(canvas: Canvas, page: HudInventoryPage) {
        val primary = HudPanelSpec.PRIMARY_COLOR_ARGB
        if (page.exitWindowsLabel != null) {
            page.windowButtons.forEach { button ->
                val area = button.bounds
                val rect = RectF(
                    area.u0 * TEXTURE_WIDTH_PX, area.v0 * TEXTURE_HEIGHT_PX,
                    area.u1 * TEXTURE_WIDTH_PX, area.v1 * TEXTURE_HEIGHT_PX,
                )
                val restore = button.hit is HudPageHit.RestoreWindow
                val color = if (restore) HudPanelSpec.LOCKED_COLOR_ARGB else primary
                linePaint.strokeWidth = if (restore) 3f else 2f
                linePaint.color = scaled(color, if (restore) .95f else .70f)
                canvas.drawRoundRect(rect, BUTTON_CORNER_PX, BUTTON_CORNER_PX, linePaint)
                val room = rect.width() - BUTTON_PADDING_PX * 2f
                val size = fittedCellTextPx(button.label, room)
                val text = fitText(button.label, room, size)
                textPaint.color = scaled(color, 1f)
                textPaint.textSize = size
                canvas.drawText(text, rect.centerX() - textPaint.measureText(text) / 2f,
                    rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f, textPaint)
            }
            return
        }
        page.entries.forEachIndexed { index, entry ->
            val rect = HudInventoryLayout.cellRect(index)
            if (rect.u1 < rect.u0) return@forEachIndexed
            val color = if (entry.deployed) HudPanelSpec.LOCKED_COLOR_ARGB else primary
            val left = rect.u0 * TEXTURE_WIDTH_PX + CELL_INSET_PX
            val right = rect.u1 * TEXTURE_WIDTH_PX - CELL_INSET_PX
            val top = rect.v0 * TEXTURE_HEIGHT_PX + BUTTON_INSET_PX
            val bottom = rect.v1 * TEXTURE_HEIGHT_PX - BUTTON_INSET_PX
            linePaint.strokeWidth = if (entry.deployed) 3f else 2f
            linePaint.color = scaled(color, if (entry.deployed) 0.95f else 0.45f)
            canvas.drawRoundRect(RectF(left, top, right, bottom), BUTTON_CORNER_PX, BUTTON_CORNER_PX, linePaint)

            // 字号按格宽缩：双列后单格只有原来整行的一半宽，写死 ROW_TEXT_PX 会溢出
            val innerWidth = right - left - BUTTON_PADDING_PX * 2f
            val fontSize = fittedCellTextPx(entry.label, innerWidth)
            textPaint.textSize = fontSize
            textPaint.color = scaled(color, 1f)
            canvas.drawText(
                fitText(entry.label, innerWidth, fontSize),
                left + BUTTON_PADDING_PX,
                (top + bottom) / 2f + fontSize * 0.36f,
                textPaint,
            )
        }
        textPaint.textSize = NOTE_TEXT_PX
        textPaint.color = scaled(primary, HudPanelSpec.NOTE_BRIGHTNESS)
        val footerTop = HudDeckLayout.rowTopPx(HudInventoryLayout.ROWS_PER_COLUMN) + ROW_BASELINE_PX
        canvas.drawText(
            page.footerHint ?: "语境：${page.contextLabel} · 点按召唤 / 再点收起",
            HudDeckLayout.CONTENT_LEFT_PX,
            footerTop.coerceAtMost(TEXTURE_HEIGHT_PX - NOTE_TEXT_PX),
            textPaint,
        )
    }

    /**
     * 单格文字字号（像素）：能放下就用 [ROW_TEXT_PX]，放不下按比例缩，下限 [MIN_CELL_TEXT_PX]。
     *
     * 为什么要缩：双列后单格内容宽约 270 px，而「多媒体浏览器」7 字在 30 px 下约 210 px，
     * 够用；但 8 字以上的物品名或窄格会溢出。给下限是为了"缩到看不清"之前先截断
     * （`fitText` 会加省略号）。
     *
     * @param label 物品名
     * @param availableWidthPx 可用宽度（像素，已扣内边距）
     */
    private fun fittedCellTextPx(label: String, availableWidthPx: Float): Float {
        if (availableWidthPx <= 0f) return MIN_CELL_TEXT_PX
        textPaint.textSize = ROW_TEXT_PX
        val measured = textPaint.measureText(label)
        if (measured <= availableWidthPx) return ROW_TEXT_PX
        return (ROW_TEXT_PX * availableWidthPx / measured).coerceAtLeast(MIN_CELL_TEXT_PX)
    }

    // ---- hud-2：天文结构 ---------------------------------------------------

    /**
     * hud-2：按档位分派（星系团文字 / 星系示意 / 行星系轨道图 / 天体球面）。
     *
     * @param canvas 画布
     * @param page 页面
     */
    private fun drawCelestialPage(canvas: Canvas, page: HudCelestialPage) {
        val primary = HudPanelSpec.PRIMARY_COLOR_ARGB
        if (page.use3dModel) {
            drawCelestial3dChrome(canvas, page, primary)
            return
        }
        when (page.mode) {
            HudCelestialMode.CLUSTER -> drawClusterText(canvas, page, primary)
            HudCelestialMode.GALAXY -> drawGalaxy(canvas, page, primary)
            HudCelestialMode.SYSTEM -> drawSystemDiagram(canvas, page, primary)
            HudCelestialMode.BODY -> drawBodySphere(canvas, page, primary)
        }
    }

    /**
     * hud-2 混合显示的文字层：中间让给真实 3D 模型，只画名称 / 读数 / 按钮。
     *
     * @param canvas 画布
     * @param page 页面
     * @param primary 主色
     */
    private fun drawCelestial3dChrome(canvas: Canvas, page: HudCelestialPage, primary: Int) {
        when (page.mode) {
            HudCelestialMode.CLUSTER -> drawCenteredName(canvas, page.name, primary, NAME_BASELINE_PX)
            HudCelestialMode.SYSTEM -> {
                drawCenteredName(canvas, page.name, primary, NAME_BASELINE_PX)
                if (page.lockedIndex != null) drawLockedStatus(canvas)
            }
            HudCelestialMode.GALAXY, HudCelestialMode.BODY ->
                drawCenteredName(canvas, page.name, primary, TEXTURE_HEIGHT_PX - NAME_BOTTOM_MARGIN_PX)
        }
        drawInfoLinesAtBottom(canvas, page, primary)
    }

    /**
     * 星系团页：纯文字资料（自动按像素宽度折行）。
     *
     * @param canvas 画布
     * @param page 页面
     * @param primary 主色
     */
    private fun drawClusterText(canvas: Canvas, page: HudCelestialPage, primary: Int) {
        drawCenteredName(canvas, page.name, primary, NAME_BASELINE_PX)
        textPaint.textSize = ROW_TEXT_PX
        textPaint.color = scaled(primary, 0.9f)
        val wrapped = wrapText(page.lines, CONTENT_RIGHT_PX - HudDeckLayout.CONTENT_LEFT_PX, ROW_TEXT_PX)
        wrapped.take(HudDeckLayout.MAX_LINE_COUNT).forEachIndexed { index, line ->
            canvas.drawText(
                line,
                HudDeckLayout.CONTENT_LEFT_PX,
                HudDeckLayout.rowsTopPxForText() + index * INFO_LINE_GAP_PX,
                textPaint,
            )
        }
    }

    /**
     * 星系页：旋臂 / 棒 / 椭圆 / 不规则示意图 + 名称。
     *
     * 示意图是**画法**，不是模拟数据（真实形态来自 `GalacticSkyLayout.morphologyOfGalaxy`，
     * 由组合根映射成 [HudGalaxyVisual]）。
     *
     * @param canvas 画布
     * @param page 页面
     * @param primary 主色
     */
    private fun drawGalaxy(canvas: Canvas, page: HudCelestialPage, primary: Int) {
        val centerX = TEXTURE_WIDTH_PX * 0.5f
        val centerY = TEXTURE_HEIGHT_PX * 0.56f
        val maxRadiusPx = TEXTURE_HEIGHT_PX * 0.30f
        fillPaint.shader =
            RadialGradient(
                centerX,
                centerY,
                maxRadiusPx * 0.42f,
                intArrayOf(scaled(primary, 1f), scaled(primary, 0.35f), Color.BLACK),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(centerX, centerY, maxRadiusPx * 0.30f, fillPaint)
        fillPaint.shader = null

        linePaint.strokeWidth = 3f
        when (page.visual.galaxy) {
            HudGalaxyVisual.IRREGULAR -> {
                // 不规则：两团偏心亮斑
                fillPaint.color = scaled(primary, 0.28f)
                canvas.drawCircle(centerX - maxRadiusPx * 0.35f, centerY, maxRadiusPx * 0.34f, fillPaint)
                canvas.drawCircle(centerX + maxRadiusPx * 0.30f, centerY + 12f, maxRadiusPx * 0.22f, fillPaint)
            }
            HudGalaxyVisual.ELLIPTICAL -> {
                // 椭圆：同心椭圆，越外越暗
                for (step in 0 until ELLIPSE_RING_COUNT) {
                    val t = (step + 1f) / ELLIPSE_RING_COUNT
                    linePaint.color = scaled(primary, 0.55f * (1f - t) + 0.08f)
                    val radius = maxRadiusPx * t
                    canvas.drawOval(
                        RectF(centerX - radius, centerY - radius * 0.62f, centerX + radius, centerY + radius * 0.62f),
                        linePaint,
                    )
                }
            }
            HudGalaxyVisual.SPIRAL, HudGalaxyVisual.BARRED_SPIRAL -> {
                drawSpiralArms(canvas, page, primary, centerX, centerY, maxRadiusPx)
                if (page.visual.galaxy == HudGalaxyVisual.BARRED_SPIRAL) {
                    linePaint.color = scaled(primary, 0.85f)
                    canvas.drawLine(
                        centerX - maxRadiusPx * 0.36f,
                        centerY,
                        centerX + maxRadiusPx * 0.36f,
                        centerY,
                        linePaint,
                    )
                }
            }
            HudGalaxyVisual.NONE -> Unit
        }
        drawCenteredName(canvas, page.name, primary, TEXTURE_HEIGHT_PX - NAME_BOTTOM_MARGIN_PX)
        drawInfoLinesAtBottom(canvas, page, primary)
    }

    /**
     * 旋臂：两条（或四条）对数螺旋折线。
     *
     * @param canvas 画布
     * @param page 页面（用 `seed` 决定起始相位，同一天体每次画出来一样）
     * @param primary 主色
     * @param centerX 圆心 x（像素）
     * @param centerY 圆心 y（像素）
     * @param maxRadiusPx 最大半径（像素）
     */
    private fun drawSpiralArms(
        canvas: Canvas,
        page: HudCelestialPage,
        primary: Int,
        centerX: Float,
        centerY: Float,
        maxRadiusPx: Float,
    ) {
        val armCount = 2
        val phaseOffset = (page.visual.seed % 360L) / 360f * (Math.PI * 2).toFloat()
        linePaint.strokeWidth = 4f
        for (arm in 0 until armCount) {
            val path = Path()
            val phase = phaseOffset + arm * Math.PI.toFloat()
            for (step in 0..SPIRAL_STEPS) {
                val t = step.toFloat() / SPIRAL_STEPS
                val radius = maxRadiusPx * t
                val angle = phase + t * SPIRAL_TURNS * Math.PI.toFloat() * 2f
                val x = centerX + cos(angle) * radius
                val y = centerY + sin(angle) * radius * SPIRAL_SQUASH
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            linePaint.color = scaled(primary, 0.45f)
            canvas.drawPath(path, linePaint)
        }
    }

    /**
     * 行星系轨道图：中心天体 + 轨道圈 + 天体点 + 选中环 + 锁定状态。
     *
     * @param canvas 画布
     * @param page 页面
     * @param primary 主色
     */
    private fun drawSystemDiagram(canvas: Canvas, page: HudCelestialPage, primary: Int) {
        val centerX = HudSystemDiagramLayout.CENTER_U * TEXTURE_WIDTH_PX
        val centerY = HudSystemDiagramLayout.CENTER_V * TEXTURE_HEIGHT_PX
        // 中心天体
        fillPaint.color = scaled(primary, 0.95f)
        canvas.drawCircle(centerX, centerY, CENTER_STAR_RADIUS_PX, fillPaint)

        val bodyPoints = page.bodies.map { HudSystemDiagramLayout.pointOf(it) }
        // 轨道圈：每个天体一条
        page.bodies.forEach { body ->
            if (body.isCenter) return@forEach
            val origin = HudSystemDiagramLayout.originOf(body)
            val radiusPx = HudSystemDiagramLayout.radiusOf(body) * TEXTURE_WIDTH_PX
            linePaint.strokeWidth = if (body.moon == null) 1.5f else 1.5f * MoonDiagram.WIDTH_RATIO
            linePaint.color = if (body.moon == null) scaled(primary, ORBIT_BRIGHTNESS) else MoonDiagram.ORBIT_ARGB
            canvas.drawCircle(origin.u * TEXTURE_WIDTH_PX, origin.v * TEXTURE_HEIGHT_PX, radiusPx, linePaint)
        }

        // 天体点
        page.bodies.forEachIndexed { index, body ->
            val point = bodyPoints.getOrNull(index) ?: return@forEachIndexed
            val x = point.u * TEXTURE_WIDTH_PX
            val y = point.v * TEXTURE_HEIGHT_PX
            fillPaint.color = body.tintArgb
            val scale = minOf(1f, HudSystemDiagramLayout.bodyRadiusOf(body) * TEXTURE_WIDTH_PX / BODY_DOT_RADIUS_PX) *
                if (body.moon == null) 1f else MoonDiagram.RADIUS_RATIO
            canvas.drawCircle(x, y, BODY_DOT_RADIUS_PX * scale, fillPaint)
            // 选中 / 锁定环
            val ringColor =
                when {
                    index == page.lockedIndex -> HudPanelSpec.LOCKED_COLOR_ARGB
                    index == page.selectedIndex -> HudPanelSpec.PRIMARY_COLOR_ARGB
                    else -> null
                }
            if (ringColor != null) {
                linePaint.strokeWidth = 2.5f
                linePaint.color = ringColor
                canvas.drawCircle(
                    x,
                    y,
                    HudSystemDiagramLayout.SELECT_RING_U * TEXTURE_WIDTH_PX * scale,
                    linePaint,
                )
                textPaint.textSize = NOTE_TEXT_PX
                textPaint.color = ringColor
                canvas.drawText(
                    body.name,
                    (x + SELECT_LABEL_OFFSET_PX).coerceAtMost(CONTENT_RIGHT_PX - LABEL_RESERVE_PX),
                    y - SELECT_LABEL_OFFSET_PX,
                    textPaint,
                )
            }
        }

        drawCenteredName(canvas, page.name, primary, NAME_BASELINE_PX)
        if (page.lockedIndex != null) drawLockedStatus(canvas)
    }

    /**
     * 右下角「已锁定」文字。
     *
     * @param canvas 画布
     * @param page 页面
     * @param primary 主色
     */
    private fun drawLockedStatus(canvas: Canvas) {
        val rect = HudSystemDiagramLayout.lockedStatusRect()
        val left = rect.u0 * TEXTURE_WIDTH_PX
        val top = rect.v0 * TEXTURE_HEIGHT_PX
        val right = rect.u1 * TEXTURE_WIDTH_PX
        val bottom = rect.v1 * TEXTURE_HEIGHT_PX
        textPaint.textSize = ROW_TEXT_PX
        textPaint.color = HudPanelSpec.LOCKED_COLOR_ARGB
        val text = "已锁定"
        val width = textPaint.measureText(text)
        canvas.drawText(
            text,
            (left + right) / 2f - width / 2f,
            (top + bottom) / 2f + ROW_TEXT_PX * 0.36f,
            textPaint,
        )
    }

    /**
     * 天体页：球面示意（径向渐变 + 条带）+ 名称。
     *
     * @param canvas 画布
     * @param page 页面
     * @param primary 主色
     */
    private fun drawBodySphere(canvas: Canvas, page: HudCelestialPage, primary: Int) {
        val centerX = TEXTURE_WIDTH_PX * 0.5f
        val centerY = TEXTURE_HEIGHT_PX * 0.54f
        val radiusPx = TEXTURE_HEIGHT_PX * 0.28f
        val tint = page.visual.bodyTintArgb ?: primary
        fillPaint.shader =
            RadialGradient(
                centerX - radiusPx * 0.32f,
                centerY - radiusPx * 0.32f,
                radiusPx * 1.5f,
                intArrayOf(scaled(tint, 1f), scaled(tint, 0.62f), scaled(tint, 0.22f), Color.BLACK),
                floatArrayOf(0f, 0.35f, 0.72f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(centerX, centerY, radiusPx, fillPaint)
        fillPaint.shader = null

        if (page.visual.banded) {
            linePaint.strokeWidth = 6f
            for (band in 0 until BODY_BAND_COUNT) {
                val offset = (band + 1f) / (BODY_BAND_COUNT + 1f) * 2f - 1f
                val y = centerY + offset * radiusPx * 0.78f
                val halfWidth = radiusPx * kotlin.math.sqrt((1f - offset * offset).coerceAtLeast(0f))
                linePaint.color = scaled(tint, 0.35f)
                canvas.drawLine(centerX - halfWidth * 0.92f, y, centerX + halfWidth * 0.92f, y, linePaint)
            }
        }
        drawCenteredName(canvas, page.name, primary, TEXTURE_HEIGHT_PX - NAME_BOTTOM_MARGIN_PX)
        drawInfoLinesAtBottom(canvas, page, primary)
    }

    /**
     * 名称：水平居中、大字号（图形页的主角）。
     *
     * @param canvas 画布
     * @param name 名称
     * @param color 颜色
     * @param baselinePx 基线 y（像素）
     */
    private fun drawCenteredName(canvas: Canvas, name: String, color: Int, baselinePx: Float) {
        if (name.isBlank()) return
        textPaint.textSize = NAME_TEXT_PX
        textPaint.color = color
        val fitted = fitText(name, CONTENT_RIGHT_PX - HudDeckLayout.CONTENT_LEFT_PX, NAME_TEXT_PX)
        val width = textPaint.measureText(fitted)
        canvas.drawText(
            fitted,
            (TEXTURE_WIDTH_PX - width) / 2f,
            baselinePx,
            textPaint,
        )
    }

    /**
     * 图形页底部的辅助读数（最多两行，写不下就不画）。
     *
     * @param canvas 画布
     * @param page 页面
     * @param primary 主色
     */
    private fun drawInfoLinesAtBottom(canvas: Canvas, page: HudCelestialPage, primary: Int) {
        val lines = page.lines.take(BOTTOM_INFO_LINE_COUNT)
        if (lines.isEmpty()) return
        textPaint.textSize = NOTE_TEXT_PX
        textPaint.color = scaled(primary, HudPanelSpec.NOTE_BRIGHTNESS)
        lines.forEachIndexed { index, line ->
            canvas.drawText(
                fitText(line, CONTENT_RIGHT_PX - HudDeckLayout.CONTENT_LEFT_PX, NOTE_TEXT_PX),
                HudDeckLayout.CONTENT_LEFT_PX,
                TEXTURE_HEIGHT_PX - BOTTOM_INFO_MARGIN_PX + index * NOTE_LINE_GAP_PX,
                textPaint,
            )
        }
    }

    // ---- 文本工具 ----------------------------------------------------------

    /**
     * 按像素宽度折行（中英混排按字符宽度累积，不做词典级断词）。
     *
     * @param lines 原始行（每个元素内部再折行）
     * @param maxWidthPx 可用宽度（像素）
     * @param textSizePx 字号（像素）
     */
    private fun wrapText(lines: List<String>, maxWidthPx: Float, textSizePx: Float): List<String> {
        val previous = textPaint.textSize
        textPaint.textSize = textSizePx
        val result = ArrayList<String>()
        lines.forEach { line ->
            if (line.isBlank()) return@forEach
            var start = 0
            while (start < line.length) {
                var end = start + 1
                while (end < line.length && textPaint.measureText(line.substring(start, end + 1)) <= maxWidthPx) {
                    end++
                }
                result.add(line.substring(start, end))
                start = end
            }
        }
        textPaint.textSize = previous
        return result
    }

    /**
     * 把一行字裁到可用宽度内（超宽先缩字号，仍放不下再截断加省略号）。
     *
     * @param text 原始文本
     * @param maxWidthPx 可用宽度（像素）
     * @param textSizePx 起始字号（像素）
     */
    private fun fitText(text: String, maxWidthPx: Float, textSizePx: Float): String {
        if (text.isEmpty()) return text
        val previous = textPaint.textSize
        textPaint.textSize = textSizePx
        var fitted = text
        if (textPaint.measureText(text) > maxWidthPx) {
            var size = textSizePx
            while (size > MIN_TEXT_PX && textPaint.measureText(text) > maxWidthPx) {
                size -= 2f
                textPaint.textSize = size
            }
            if (textPaint.measureText(text) > maxWidthPx) {
                var end = text.length
                while (end > 1 && textPaint.measureText(text.substring(0, end) + "…") > maxWidthPx) {
                    end--
                }
                fitted = text.substring(0, end) + "…"
            }
        }
        textPaint.textSize = previous
        return fitted
    }

    /**
     * 由"亮度"缩放一个基色（alpha 恒 255，亮度写进 RGB）。
     *
     * @param baseColor 基色（只用 RGB）
     * @param factor 亮度倍率（0..1）
     */
    private fun scaled(baseColor: Int, factor: Float): Int {
        val scale = factor.coerceIn(0f, 1f)
        val red = (Color.red(baseColor) * scale).toInt().coerceIn(0, 255)
        val green = (Color.green(baseColor) * scale).toInt().coerceIn(0, 255)
        val blue = (Color.blue(baseColor) * scale).toInt().coerceIn(0, 255)
        return Color.argb(255, red, green, blue)
    }

    // ---- 中央球 / 光标 -----------------------------------------------------

    /**
     * 画中央那颗球的贴图（径向渐变：中心亮、边缘黑）。
     *
     * 因为叠加在加法混合上，边缘为黑就等价于"边缘透明"，
     * 不需要也不允许真的用 alpha（见类注释的 `INVALID_CONTENT` 坑）。
     *
     * @return 128 × 128 的位图（**调用方负责 `recycle()`**）
     */
    @Synchronized
    fun renderHubBall(): Bitmap {
        val sizePx = HUB_TEXTURE_PX
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val centerX = sizePx / 2f
        val centerY = sizePx / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader =
            RadialGradient(
                centerX,
                centerY,
                sizePx / 2f,
                intArrayOf(
                    scaled(HudPanelSpec.PRIMARY_COLOR_ARGB, 1f),
                    scaled(HudPanelSpec.PRIMARY_COLOR_ARGB, 0.85f),
                    scaled(HudPanelSpec.PRIMARY_COLOR_ARGB, 0.25f),
                    Color.BLACK,
                    Color.BLACK,
                ),
                floatArrayOf(0f, 0.34f, 0.46f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(centerX, centerY, sizePx / 2f, paint)
        return bitmap
    }

    /**
     * 画**指向光标**的贴图：中心实心点 + 一圈细环。
     *
     * 样式（比例 / 颜色 / 角直径）的唯一权威是 [PointerCursorStyle]，
     * 这里是所有贴图型光标共用的那一份绘制（四屏 HUD / 沉浸星图 HUD / 仪表台中间屏）。
     *
     * @return 见方的位图（**调用方负责 `recycle()`**）
     */
    @Synchronized
    fun renderPointerDot(): Bitmap = PointerCursorBitmap.render()

    /**
     * 画「隐藏 HUD / 显示 HUD」切换按钮的贴图。
     *
     * ## 视觉规则（`docs/design/interaction-affordance.md`）
     *
     * - **常态**：琥珀细描边 + 文字，亮度 0.45 / 0.80；
     * - **悬停**：描边加粗变亮（0.85 / 1.0），玩家能看出"指到它了"；
     * - **按下**：整块淡填充 + 最亮描边，给一次明确反馈。
     *
     * 没有"停留进度条"：切换只由点击触发（2026-12-07 用户要求操作手势直接开关）。
     *
     * 背景恒黑：这块贴图与四屏一样走加法混合，黑色等价于透明（见类注释）。
     *
     * @param label 文案（`隐藏 HUD` / `显示 HUD`）
     * @param hovered 射线是否落在按钮上
     * @param pressed 是否刚被按下（一帧级）
     * @return 512 × 144 的位图（**调用方负责 `recycle()`**）
     */
    @Synchronized
    fun renderToggleChip(
        label: String,
        hovered: Boolean,
        pressed: Boolean,
    ): Bitmap {
        val widthPx = CHIP_TEXTURE_WIDTH_PX
        val heightPx = CHIP_TEXTURE_HEIGHT_PX
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val base = HudPanelSpec.PRIMARY_COLOR_ARGB
        val rect = RectF(CHIP_INSET_PX, CHIP_INSET_PX, widthPx - CHIP_INSET_PX, heightPx - CHIP_INSET_PX)
        if (pressed) {
            fillPaint.color = scaled(base, 0.22f)
            canvas.drawRoundRect(rect, CHIP_CORNER_PX, CHIP_CORNER_PX, fillPaint)
        }
        linePaint.color = scaled(base, if (pressed) 1f else if (hovered) 0.85f else 0.45f)
        linePaint.strokeWidth = if (hovered || pressed) 5f else 3f
        linePaint.pathEffect = null
        canvas.drawRoundRect(rect, CHIP_CORNER_PX, CHIP_CORNER_PX, linePaint)

        textPaint.color = scaled(base, if (hovered) 1f else 0.8f)
        textPaint.textSize = CHIP_TEXT_PX
        val fitted = fitText(label, widthPx - 2f * CHIP_TEXT_MARGIN_PX, CHIP_TEXT_PX)
        val textWidth = textPaint.measureText(fitted)
        canvas.drawText(
            fitted,
            (widthPx - textWidth) / 2f,
            heightPx / 2f + CHIP_BASELINE_OFFSET_PX,
            textPaint,
        )
        return bitmap
    }

    companion object {

        /** hud-3 驾驶模式所在行：8 行网格的最后一行（用户："最下面一行显示当前驾驶模式"）。 */
        private const val HUD_FLIGHT_MODE_ROW = 7

        /** 贴图宽度（像素）。 */
        private const val TEXTURE_WIDTH_PX = 640f

        /** 贴图高度（像素）。 */
        private const val TEXTURE_HEIGHT_PX = 512f

        /** 内容右边界（像素）。 */
        private const val CONTENT_RIGHT_PX = TEXTURE_WIDTH_PX - HudDeckLayout.PANEL_RIGHT_PADDING_PX

        /** 标题字号（像素）。 */
        private const val TITLE_TEXT_PX = 24f

        /** 标签字号（像素）。 */
        private const val LABEL_TEXT_PX = 18f

        /** 行主字号（像素）。 */
        private const val ROW_TEXT_PX = 21f

        /** 次字号（像素）。 */
        private const val NOTE_TEXT_PX = 15f

        /** 行内文字的基线相对行顶的偏移（像素）：行高 57，偏 38 大致垂直居中。 */
        private const val ROW_BASELINE_PX = 38f

        /** 收缩字号的下限（像素）。 */
        private const val MIN_TEXT_PX = 13f

        /** 切换按钮贴图宽（像素）：512 × 144 与实体 0.30 × 0.0844 m 同比例。 */
        private const val CHIP_TEXTURE_WIDTH_PX = 512

        /** 切换按钮贴图高（像素）。 */
        private const val CHIP_TEXTURE_HEIGHT_PX = 144

        /** 切换按钮描边与贴图边缘的留白（像素）。 */
        private const val CHIP_INSET_PX = 5f

        /** 切换按钮圆角（像素）：与 HUD 物品按钮同一档（圆角 22 ≈ 0.013 m）。 */
        private const val CHIP_CORNER_PX = 22f

        /** 切换按钮文字字号（像素）：144 高的贴图里 46 px 约三分之一高。 */
        private const val CHIP_TEXT_PX = 46f

        /** 切换按钮文字左右留白（像素）：超宽时先缩字号再截断。 */
        private const val CHIP_TEXT_MARGIN_PX = 46f

        /** 文字基线相对贴图中线的下移（像素）：约字号的 1/3，视觉居中。 */
        private const val CHIP_BASELINE_OFFSET_PX = 16f

        /** 航线格位图元半径（像素）。 */
        private const val ROUTE_STOP_RADIUS_PX = 8f

        /** 航线虚线的实线段长（像素）。 */
        private const val DASH_ON_PX = 8f

        /** 航线虚线的空白段长（像素）。 */
        private const val DASH_OFF_PX = 6f

        /** 物品按钮在行内上下各留的空白（像素）。 */
        private const val BUTTON_INSET_PX = 7f

        /** 物品按钮圆角（像素）。 */
        private const val BUTTON_CORNER_PX = 8f

        /** 物品按钮内文字左右留白（像素）。 */
        private const val BUTTON_PADDING_PX = 12f

        /** 物品格位内容相对格边的水平缩进（像素）：双列后两格之间要有可见的缝。 */
        private const val CELL_INSET_PX = 3f

        /** 单格文字的下限字号（像素）：再小就不如截断加省略号。 */
        private const val MIN_CELL_TEXT_PX = 13f

        /** 图形页名称字号（像素）。 */
        private const val NAME_TEXT_PX = 30f

        /** 图形页名称的基线（距顶，像素）。 */
        private const val NAME_BASELINE_PX = 92f

        /** 底部名称距贴图底边的距离（像素）。 */
        private const val NAME_BOTTOM_MARGIN_PX = 40f

        /** 星系团文字的附加行距（像素）。 */
        private const val INFO_LINE_GAP_PX = 30f

        /** 图形页底部辅助读数的行距（像素）。 */
        private const val NOTE_LINE_GAP_PX = 20f

        /** 图形页底部辅助读数距贴图底边的距离（像素）。 */
        private const val BOTTOM_INFO_MARGIN_PX = 18f

        /** 图形页底部最多画几行辅助读数。 */
        private const val BOTTOM_INFO_LINE_COUNT = 1

        /** 行星系中心天体的半径（像素）。 */
        private const val CENTER_STAR_RADIUS_PX = 9f

        /** 行星系天体点半径（像素）。 */
        private const val BODY_DOT_RADIUS_PX = 7f

        /** 选中 / 锁定环旁名称相对环心的偏移（像素）。 */        private const val SELECT_LABEL_OFFSET_PX = 12f

        /** 名称右侧预留宽度（像素），防止贴图右边缘溢出。 */
        private const val LABEL_RESERVE_PX = 90f

        /** 轨道圈的亮度：太亮会盖住天体点。 */
        private const val ORBIT_BRIGHTNESS = 0.22f

        /** 椭圆星系画几条同心环。 */
        private const val ELLIPSE_RING_COUNT = 5

        /** 旋臂折线采样点数。 */
        private const val SPIRAL_STEPS = 48

        /** 旋臂绕几圈。 */
        private const val SPIRAL_TURNS = 1.35f

        /** 旋臂纵向压扁（俯视星系是斜看的圆盘）。 */
        private const val SPIRAL_SQUASH = 0.42f

        /** 天体球面画几条条带。 */
        private const val BODY_BAND_COUNT = 5

        /** 中央球贴图边长（像素）。 */
        private const val HUB_TEXTURE_PX = 128
    }
}

/**
 * 第一行文字的基线 y（像素）：与 [HudDeckLayout.rowTopPx] 同一份行高。
 *
 * 为什么单独一个扩展而不是直接写 `rowsTopPx + 40`：像素排版与命中判定共用行高，
 * 多一处手写的 40 就是下一次"字画偏了半行"的来源。
 */
private fun HudDeckLayout.rowsTopPxForText(): Float = rowTopPx(0) + 40f
