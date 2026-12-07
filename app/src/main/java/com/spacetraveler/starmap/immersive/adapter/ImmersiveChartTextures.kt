package com.spacetraveler.starmap.immersive.adapter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Log
import com.pico.spatial.core.ecs.resource.TextureResource
import java.io.File
import java.io.FileOutputStream
import com.spacetraveler.platform.TextureBinding
import com.spacetraveler.pointer.PointerCursorBitmap
import com.spacetraveler.starmap.StarMapDotSprite
import com.spacetraveler.starmap.StarMapFogSprite
import com.spacetraveler.starmap.StarMapStarGlareSprite
import com.spacetraveler.starmap.immersive.ImmersiveActionButton
import com.spacetraveler.starmap.immersive.ImmersiveChartScene
import com.spacetraveler.starmap.immersive.ImmersiveHudAction
import com.spacetraveler.starmap.immersive.ImmersiveHudLayout
import com.spacetraveler.starmap.immersive.ImmersiveHudTab
import com.spacetraveler.starmap.immersive.ImmersiveSceneSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive

/**
 * 沉浸星图的**贴图**：光点 / 雾团的程序化精灵、边界圈菜单、立方体外 HUD、微波背景球壳。
 *
 * ## 为什么全部自己画
 *
 * `TextureResource.create(Bitmap)` 在模拟器上单次 **0.8–0.9 s**（KB **C50**，与像素数无关），
 * 所以贴图必须**按内容变化才重建**，而且要和建网格错开：
 *
 * | 贴图 | 什么时候建 | 尺寸 |
 * | --- | --- | --- |
 * | 光点精灵 / 雾精灵 | 开机一次 | 32² ×2 |
 * | 微波背景球壳 | 开机一次（后台线程） | 3000×1500 解码 + 后台上传 |
 * | 边界圈菜单 | 选中层级 / 按钮可用性变化时 | 512×288 |
 * | 立方体外 HUD | 玩家靠近某面 + 内容变化时 | 768×512 |
 *
 * 菜单与 HUD 的**排版**也在这里（字号、行距、按钮框），但"有哪些按钮、按钮能不能点"
 * 来自领域层（`ImmersiveMenu` / `ImmersiveHud`）。本类不判断业务可用性。
 */
internal class ImmersiveChartTextures(
    private val appContext: Context,
    private val scope: CoroutineScope,
) {

    /** 光点精灵（白色带软边，色相在顶点色里）。 */
    var dotTexture: TextureResource? = null
        private set

    /** 雾团精灵（软边 + 内部絮状结构；没有实心核）。 */
    var fogTexture: TextureResource? = null
        private set

    /** 星光贴图（十字芒 + 光晕）：给"这一层最亮的那颗 / 选中目标"用。 */
    var starGlareTexture: TextureResource? = null
        private set

    /** 手柄指向光标（环形 + 中心点，白色，色相由材质给）。 */
    var cursorTexture: TextureResource? = null
        private set

    /** 星系贴片（螺旋星系，白色 + alpha；星系团预览与 HUD-2 共用）。 */
    var galaxyTexture: TextureResource? = null
        private set

    /** 微波背景球壳贴图；`null` = 还没读完（壳先按顶点色画）。 */
    var cmbTexture: TextureResource? = null
        private set

    /** 微波背景解码任务：`dispose` 时取消。 */
    private var cmbJob: Job? = null

    /** 复用的画笔：字号每次渲染时重设，省一次对象分配。 */
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = chooseTypeface()
        isSubpixelText = true
        color = Color.WHITE
    }

    /** 按钮框画笔（描边）。 */
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    /** 按钮底画笔（半透明填充）。 */
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    /** 建两张精灵贴图 + 光标 + 星系贴片（各一次 `create`，必须排在开机后第一批建件里）。 */
    fun createSprites() {
        dotTexture = createDotSprite()
        fogTexture = createFogSprite()
        starGlareTexture = createStarGlareSprite()
        cursorTexture = createCursorSprite()
        galaxyTexture = createGalaxySprite()
    }

    /**
     * 确保精灵贴图都可用（`null` 或已被平台关闭时重建）。
     *
     * 为什么需要：平台的纹理池是我们看不到余量的独立内存池（KB C30），
     * 池子紧张 / 容器重建时，早先注册的小贴图可能已经 `valid=false`。
     * 建光点 / 雾材质前调一次，避免把一张已关闭的图交给材质
     * （那会抛 `closed TextureResource` 直接杀进程，见 BUG-0237 同族）。
     */
    fun ensureSprites() {
        if (dotTexture?.valid != true) {
            TextureBinding.retire(dotTexture, "沉浸星图-光点精灵重建")
            dotTexture = createDotSprite()
        }
        if (fogTexture?.valid != true) {
            TextureBinding.retire(fogTexture, "沉浸星图-雾精灵重建")
            fogTexture = createFogSprite()
        }
        if (starGlareTexture?.valid != true) {
            TextureBinding.retire(starGlareTexture, "沉浸星图-星光贴图重建")
            starGlareTexture = createStarGlareSprite()
        }
        if (cursorTexture?.valid != true) {
            TextureBinding.retire(cursorTexture, "沉浸星图-光标精灵重建")
            cursorTexture = createCursorSprite()
        }
        if (galaxyTexture?.valid != true) {
            TextureBinding.retire(galaxyTexture, "沉浸星图-星系贴片重建")
            galaxyTexture = createGalaxySprite()
        }
    }

    /** 建光点精灵（64² 软边圆盘）；失败返回 `null`，光点退化成纯顶点色四边形。 */
    private fun createDotSprite(): TextureResource? = runCatching {
        val side = StarMapDotSprite.SIDE_PX
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(StarMapDotSprite.argb(side), 0, side, 0, 0, side, side)
        val texture = TextureResource.create(bitmap)
        bitmap.recycle()
        texture
    }.onFailure { Log.w(TAG, "IMMERSIVE: 光点精灵创建失败 -> ${it.message}") }
        .getOrNull()

    /**
     * 建雾精灵（32² 软边 + 内部絮状结构）。
     *
     * 需求 3b：把窗外那片星云的噪声形态**带进星图的体积雾**，
     * 所以用 [StarMapFogSprite.argbNebula]（同一套 [com.spacetraveler.universe.SkyNebula] 分形）
     * 而不是各向同性圆盘。失败返回 `null`，雾退化成纯色半透明片。
     */
    private fun createFogSprite(): TextureResource? = runCatching {
        val side = StarMapFogSprite.SIDE_PX
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(StarMapFogSprite.argbNebula(side), 0, side, 0, 0, side, side)
        val texture = TextureResource.create(bitmap)
        bitmap.recycle()
        texture
    }.onFailure { Log.w(TAG, "IMMERSIVE: 雾精灵创建失败 -> ${it.message}") }
        .getOrNull()

    /**
     * 建星光贴图（64² 核心 + 光晕 + 四道衍射芒）。
     *
     * 用在"选中结构 / 雾内最亮的那颗"：那里只有一片四边形，
     * 正好把"亮星该有的样子"表达完整（需求 3b 的"星光贴图用在立体空间"）。
     */
    private fun createStarGlareSprite(): TextureResource? = runCatching {
        val side = StarMapStarGlareSprite.SIDE_PX
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(StarMapStarGlareSprite.argb(side), 0, side, 0, 0, side, side)
        val texture = TextureResource.create(bitmap)
        bitmap.recycle()
        texture
    }.onFailure { Log.w(TAG, "IMMERSIVE: 星光贴图创建失败 -> ${it.message}") }
        .getOrNull()

    /** 建指向光标（统一样式：环 + 心点）；失败返回 `null`，光标退化成纯色小方片。 */
    private fun createCursorSprite(): TextureResource? = runCatching {
        // 琥珀色**烘进贴图**：材质挂上贴图后基色不参与输出（2026-12-04 实测：这里画白色
        // 就出白环，与四屏 HUD / 仪表台中间屏的琥珀环成为两套样式）。形状 / 比例来自
        // PointerCursorStyle，四处共用同一份。
        val bitmap = PointerCursorBitmap.render()
        val texture = TextureResource.create(bitmap)
        bitmap.recycle()
        texture
    }.onFailure { Log.w(TAG, "IMMERSIVE: 光标精灵创建失败 -> ${it.message}") }
        .getOrNull()

    /**
     * 建星系贴片（128² 的螺旋星系剪影，白色 + alpha）。
     *
     * 只画"亮核 + 两条旋臂 + 少量亮斑"：星系团预览里每片只有 1–2 cm，
     * 再细的结构在光圈里也分辨不出来。
     */
    private fun createGalaxySprite(): TextureResource? = runCatching {
        val side = GALAXY_SIDE_PX
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val center = side * 0.5f
        // 亮核：中心白、向外快速衰减
        val core = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.RadialGradient(
                center, center, side * 0.20f,
                intArrayOf(Color.WHITE, Color.argb(120, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(center, center, side * 0.20f, core)
        // 旋臂：两条对数螺旋的点阵
        val arm = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        for (armIndex in 0 until 2) {
            val phase = if (armIndex == 0) 0.0 else Math.PI
            for (step in 0 until 90) {
                val t = step / 90.0
                val radius = side * (0.06 + 0.40 * t)
                val angle = phase + t * 3.4
                val x = center + (radius * kotlin.math.cos(angle)).toFloat()
                val y = center + (radius * kotlin.math.sin(angle)).toFloat()
                val fade = (1.0 - t * 0.85).coerceIn(0.0, 1.0)
                arm.color = Color.argb((150 * fade).toInt(), 255, 255, 255)
                canvas.drawCircle(x, y, (side * 0.014f).toFloat(), arm)
            }
        }
        val texture = TextureResource.create(bitmap)
        bitmap.recycle()
        texture
    }.onFailure { Log.w(TAG, "IMMERSIVE: 星系贴片创建失败 -> ${it.message}") }
        .getOrNull()

    /**
     * 后台解码微波背景图并注册纹理。
     *
     * 两段都在后台：解码 3000×1500 要 200–400 ms，`create` 要 0.8 s（C50 允许后台调用）。
     * 主线程只负责在回调里换材质贴图。
     */
    fun startCmbLoad(onReady: (TextureResource) -> Unit) {
        cmbJob?.cancel()
        cmbJob = scope.launch {
            val texture = withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap = appContext.assets.open(CMB_ASSET).use { stream ->
                        BitmapFactory.decodeStream(stream)
                    } ?: return@runCatching null
                    try {
                        TextureResource.create(bitmap)
                    } finally {
                        bitmap.recycle()
                    }
                }.onFailure { Log.w(TAG, "IMMERSIVE: 微波背景贴图注册失败 -> ${it.message}") }
                    .getOrNull()
            }
            if (texture == null) {
                Log.w(TAG, "IMMERSIVE: 微波背景贴图读取失败（壳走顶点色）")
                return@launch
            }
            // 取消发生在"创建完成"与"赋值"之间时不能把图丢掉不管（平台对象要显式关），
            // 也不能立刻 close（可能已交给材质），走退役队列。
            if (!isActive) {
                TextureBinding.retire(texture, "沉浸星图-CMB 取消")
                return@launch
            }
            cmbTexture = texture
            onReady(texture)
            Log.i(TAG, "IMMERSIVE: 微波背景贴图已就绪（$CMB_ASSET）")
        }
    }

    /**
     * 画边界圈旁边的菜单：标题 + 副行 + 一排按钮。
     *
     * @param selection 选中的结构（标题 / 副行 / 按钮清单都在里面）
     * @return 新位图（调用方负责回收）；空选中返回 `null`
     */
    fun renderMenu(selection: ImmersiveSceneSelection?): Bitmap? {
        if (selection == null) return null
        val width = MENU_WIDTH_PX
        val height = MENU_HEIGHT_PX
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val frame = RectF(2f, 2f, width - 2f, height - 2f)
        framePaint.color = AMBER
        canvas.drawRoundRect(frame, CORNER_RADIUS_PX, CORNER_RADIUS_PX, framePaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = MENU_TITLE_PX
        textPaint.color = AMBER
        canvas.drawText(fit(selection.title, width - 2f * MENU_PADDING_PX), MENU_PADDING_PX, MENU_TITLE_BASELINE_PX, textPaint)

        textPaint.textSize = MENU_SUBTITLE_PX
        textPaint.color = AMBER_DIM
        canvas.drawText(
            fit(selection.subtitle, width - 2f * MENU_PADDING_PX),
            MENU_PADDING_PX,
            MENU_SUBTITLE_BASELINE_PX,
            textPaint,
        )

        drawButtonRow(canvas, selection.buttons, width)
        return bitmap
    }

    /**
     * 画立方体外 HUD 的当前标签页。
     *
     * @param scene 当前场景（读航线图与选中站信息）
     * @param tab 当前页
     * @param selectedStopId 选中的航线站点 id（决定「删除航点」是否可点）
     * @param searchMode 搜索页的键盘 / 结果态
     * @param searchQuery 搜索页的查询文字
     * @param searchResults 结果行文字（最多 5 行）
     * @param resultCount 结果条数（与 [searchResults] 同源，用于画"共 N 条"）
     * @param zoomThumb 缩放滑块位置（0..1，画在轨道上）
     * @return 新位图（调用方负责回收）
     */
    fun renderHud(
        scene: ImmersiveChartScene,
        tab: ImmersiveHudTab,
        selectedStopId: String?,
        searchMode: ImmersiveHudLayout.SearchMode = ImmersiveHudLayout.SearchMode.KEYBOARD,
        searchQuery: String = "",
        searchResults: List<String> = emptyList(),
        resultCount: Int = 0,
        zoomThumb: Double = 0.5,
    ): Bitmap {
        val width = HUD_WIDTH_PX
        val height = HUD_HEIGHT_PX
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // 背景保持**全透明**（2026-12-04 修订）：星图要从面板后面透出来。
        // 只留一圈细边框标出面板范围，不再铺深色底。
        // 边框 3 px（不是 2 px）：走 alpha test 后没有抗锯齿过渡，细线会断成一截一截。
        framePaint.color = AMBER_DIM
        framePaint.strokeWidth = 3f
        canvas.drawRoundRect(RectF(2f, 2f, width - 2f, height - 2f), HUD_CORNER_PX, HUD_CORNER_PX, framePaint)
        // 没有底板之后，字要靠阴影从星空 / 雾里拎出来。阴影用**不透明黑**（alpha 255）：
        // 半透明阴影在 alpha test 下会被整块丢掉，等于没有（见 BUG-0262）。
        textPaint.setShadowLayer(HUD_TEXT_SHADOW_PX, 0f, 0f, Color.BLACK)

        // 标签页：位置取自 ImmersiveHudLayout，与命中判定共用同一份 UV
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = HUD_TAB_PX
        val tabAnchors = ImmersiveHudLayout.tabAnchorsU()
        for ((index, entry) in ImmersiveHudTab.entries.withIndex()) {
            textPaint.color = if (entry == tab) AMBER else AMBER_DIM
            val left = (tabAnchors.getOrElse(index) { 0.0 } * width).toFloat()
            canvas.drawText(entry.displayName, left, HUD_TAB_BASELINE_PX, textPaint)
        }
        framePaint.color = AMBER_DIM
        canvas.drawLine(HUD_PADDING_PX, HUD_TAB_BASELINE_PX + 8f, width - HUD_PADDING_PX, HUD_TAB_BASELINE_PX + 8f, framePaint)

        when (tab) {
            ImmersiveHudTab.SETTINGS -> drawSettingsPage(canvas, zoomThumb)
            ImmersiveHudTab.ROUTE -> drawRoutePage(canvas, scene, selectedStopId)
            ImmersiveHudTab.SEARCH -> drawSearchPage(canvas, searchMode, searchQuery, searchResults, resultCount)
        }
        textPaint.clearShadowLayer()
        return bitmap
    }

    /**
     * 把一张 HUD / 菜单位图落盘成 PNG（`adb pull` 出来看贴图本身）。
     *
     * 为什么需要：空间层截图只能看到"贴图 × 材质 × 场景合成"之后的结果，
     * 没法回答"空白处的 alpha 到底是不是 0"。调试指令 `chart hud dump` 调这里。
     *
     * @param bitmap 刚光栅化好的位图（本函数只读，不回收）
     * @param name 文件名前缀（例：`hud`）
     * @return 落盘路径；失败返回 `null`
     */
    fun dumpBitmap(bitmap: Bitmap, name: String): String? = runCatching {
        val directory = File(appContext.getExternalFilesDir(null), "immersive-chart").apply { mkdirs() }
        val file = File(directory, "$name.png")
        FileOutputStream(file).use { stream -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream) }
        Log.i("IMMERSIVE-CHART", "HUD 贴图已导出 ${file.absolutePath}")
        file.absolutePath
    }.onFailure {
        Log.w("IMMERSIVE-CHART", "HUD 贴图导出失败 -> ${it.message}")
    }.getOrNull()

    /** 设置页：平移十字 + 缩放滑块 + 两个按钮（2026-12-04 需求第 9 条）。 */
    private fun drawSettingsPage(canvas: Canvas, zoomThumb: Double) {
        drawPanPad(canvas)
        drawZoomTrack(canvas, zoomThumb)
        drawHudButtons(canvas, ImmersiveHudTab.SETTINGS, listOf(true, true))
    }

    /** 平移十字：四个箭头 + 中心点，位置与命中区域同源。 */
    private fun drawPanPad(canvas: Canvas) {
        val rect = ImmersiveHudLayout.panPadRect()
        val width = HUD_WIDTH_PX.toFloat()
        val height = HUD_HEIGHT_PX.toFloat()
        val left = (rect.minU * width).toFloat()
        val right = (rect.maxU * width).toFloat()
        val top = ((1.0 - rect.maxV) * height).toFloat()
        val bottom = ((1.0 - rect.minV) * height).toFloat()
        val frame = RectF(left, top, right, bottom)
        buttonPaint.color = BUTTON_FILL
        canvas.drawRoundRect(frame, BUTTON_CORNER_PX, BUTTON_CORNER_PX, buttonPaint)
        framePaint.color = AMBER_DIM
        framePaint.strokeWidth = 2f
        canvas.drawRoundRect(frame, BUTTON_CORNER_PX, BUTTON_CORNER_PX, framePaint)
        val centerX = frame.centerX()
        val centerY = frame.centerY()
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = PAN_ARROW_TEXT_PX
        textPaint.color = AMBER
        canvas.drawText("▲", centerX, top + PAN_ARROW_TEXT_PX * 1.2f, textPaint)
        canvas.drawText("▼", centerX, bottom - PAN_ARROW_TEXT_PX * 0.35f, textPaint)
        canvas.drawText("◀", left + PAN_ARROW_TEXT_PX * 0.7f, centerY + PAN_ARROW_TEXT_PX * 0.35f, textPaint)
        canvas.drawText("▶", right - PAN_ARROW_TEXT_PX * 0.7f, centerY + PAN_ARROW_TEXT_PX * 0.35f, textPaint)
        buttonPaint.color = AMBER_DIM
        canvas.drawCircle(centerX, centerY, PAN_ARROW_TEXT_PX * 0.22f, buttonPaint)
        textPaint.textSize = PAN_LABEL_TEXT_PX
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = AMBER_DIM
        canvas.drawText("平移星图", left, top - 10f, textPaint)
    }

    /** 缩放滑块：竖槽 + 上下提示；手柄由实体层单独画（拖动时不重画贴图）。 */
    private fun drawZoomTrack(canvas: Canvas, zoomThumb: Double) {
        val rect = ImmersiveHudLayout.zoomTrackRect()
        val width = HUD_WIDTH_PX.toFloat()
        val height = HUD_HEIGHT_PX.toFloat()
        val left = (rect.minU * width).toFloat()
        val right = (rect.maxU * width).toFloat()
        val top = ((1.0 - rect.maxV) * height).toFloat()
        val bottom = ((1.0 - rect.minV) * height).toFloat()
        val frame = RectF(left, top, right, bottom)
        buttonPaint.color = BUTTON_FILL
        canvas.drawRoundRect(frame, BUTTON_CORNER_PX, BUTTON_CORNER_PX, buttonPaint)
        framePaint.color = AMBER_DIM
        framePaint.strokeWidth = 2f
        canvas.drawRoundRect(frame, BUTTON_CORNER_PX, BUTTON_CORNER_PX, framePaint)
        // 中央基准线：滑块松手后回到这里，但缩放不回退
        framePaint.color = AMBER
        framePaint.strokeWidth = 3f
        val centerY = frame.centerY()
        canvas.drawLine(left + 4f, centerY, right - 4f, centerY, framePaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = PAN_LABEL_TEXT_PX
        textPaint.color = AMBER_DIM
        canvas.drawText("放大", frame.centerX(), top - 10f, textPaint)
        canvas.drawText("缩小", frame.centerX(), bottom + PAN_LABEL_TEXT_PX * 1.3f, textPaint)
        // 当前滑块位置用一个短刻度提示（真正的手柄是实体，不受 alpha test 影响）
        val thumbY = bottom - (bottom - top) * zoomThumb.coerceIn(0.0, 1.0).toFloat()
        buttonPaint.color = AMBER
        canvas.drawRect(left + 2f, thumbY - 3f, right - 2f, thumbY + 3f, buttonPaint)
    }

    /**
     * 搜索页：查询行 + 键盘（或结果列表）+ 功能按钮（需求星图第 10 条）。
     *
     * @param mode 键盘 / 结果态
     * @param query 当前查询
     * @param results 结果行文字
     * @param resultCount 结果条数
     */
    private fun drawSearchPage(
        canvas: Canvas,
        mode: ImmersiveHudLayout.SearchMode,
        query: String,
        results: List<String>,
        resultCount: Int,
    ) {
        // 查询行
        val field = ImmersiveHudLayout.searchFieldRect()
        val width = HUD_WIDTH_PX.toFloat()
        val height = HUD_HEIGHT_PX.toFloat()
        val fieldFrame = RectF(
            (field.minU * width).toFloat(),
            ((1.0 - field.maxV) * height).toFloat(),
            (field.maxU * width).toFloat(),
            ((1.0 - field.minV) * height).toFloat(),
        )
        buttonPaint.color = BUTTON_FILL
        canvas.drawRoundRect(fieldFrame, BUTTON_CORNER_PX, BUTTON_CORNER_PX, buttonPaint)
        framePaint.color = AMBER
        framePaint.strokeWidth = 2.5f
        canvas.drawRoundRect(fieldFrame, BUTTON_CORNER_PX, BUTTON_CORNER_PX, framePaint)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = SEARCH_FIELD_TEXT_PX
        textPaint.color = AMBER
        val fieldText = if (query.isBlank()) "输入天体名称…" else query
        canvas.drawText(
            fit(fieldText, fieldFrame.width() - 24f),
            fieldFrame.left + 10f,
            fieldFrame.centerY() + SEARCH_FIELD_TEXT_PX * 0.35f,
            textPaint,
        )
        if (mode == ImmersiveHudLayout.SearchMode.KEYBOARD) {
            drawSearchKeyboard(canvas)
        } else {
            drawSearchResults(canvas, results, resultCount)
            drawHudButtons(canvas, ImmersiveHudTab.SEARCH, listOf(true, true))
        }
    }

    /** 虚拟键盘：按领域版式的区域逐键画框与字符。 */
    private fun drawSearchKeyboard(canvas: Canvas) {
        val width = HUD_WIDTH_PX.toFloat()
        val height = HUD_HEIGHT_PX.toFloat()
        val context = ImmersiveHudLayout.Context(mode = ImmersiveHudLayout.SearchMode.KEYBOARD)
        for (region in ImmersiveHudLayout.regions(ImmersiveHudTab.SEARCH, context)) {
            val target = region.target
            val rect = region.rect
            val left = (rect.minU * width).toFloat()
            val right = (rect.maxU * width).toFloat()
            val top = ((1.0 - rect.maxV) * height).toFloat()
            val bottom = ((1.0 - rect.minV) * height).toFloat()
            if (bottom - top < 8f) continue
            val frame = RectF(left, top, right, bottom)
            buttonPaint.color = BUTTON_FILL
            canvas.drawRoundRect(frame, KEY_CORNER_PX, KEY_CORNER_PX, buttonPaint)
            framePaint.color = AMBER_DIM
            framePaint.strokeWidth = 1.5f
            canvas.drawRoundRect(frame, KEY_CORNER_PX, KEY_CORNER_PX, framePaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = KEY_TEXT_PX
            textPaint.color = AMBER
            val label = when (target) {
                is ImmersiveHudLayout.Target.Key -> target.character.toString()
                is ImmersiveHudLayout.Target.Button -> when (target.action) {
                    ImmersiveHudAction.SEARCH_BACKSPACE -> "⌫"
                    ImmersiveHudAction.SEARCH_CLEAR -> "清空"
                    ImmersiveHudAction.SEARCH_RUN -> "搜索"
                    else -> target.action.displayName
                }
                else -> continue
            }
            canvas.drawText(
                fit(label, frame.width() - 6f),
                frame.centerX(),
                frame.centerY() + textPaint.textSize * 0.35f,
                textPaint,
            )
        }
    }

    /** 搜索结果：逐行画层级 + 名称 + 右侧「查看」。 */
    private fun drawSearchResults(canvas: Canvas, results: List<String>, resultCount: Int) {
        val width = HUD_WIDTH_PX.toFloat()
        val height = HUD_HEIGHT_PX.toFloat()
        textPaint.textAlign = Paint.Align.LEFT
        if (resultCount <= 0) {
            textPaint.textSize = HUD_INFO_PX
            textPaint.color = AMBER_DIM
            canvas.drawText("没有匹配的天体结构", HUD_PADDING_PX, 160f, textPaint)
            return
        }
        textPaint.textSize = SEARCH_RESULT_TEXT_PX
        for (index in 0 until resultCount.coerceAtMost(ImmersiveHudLayout.SEARCH_RESULT_ROWS)) {
            val rect = ImmersiveHudLayout.searchResultRowRect(index)
            val left = (rect.minU * width).toFloat()
            val right = (rect.maxU * width).toFloat()
            val top = ((1.0 - rect.maxV) * height).toFloat()
            val bottom = ((1.0 - rect.minV) * height).toFloat()
            val frame = RectF(left, top, right, bottom)
            buttonPaint.color = BUTTON_FILL
            canvas.drawRoundRect(frame, KEY_CORNER_PX, KEY_CORNER_PX, buttonPaint)
            framePaint.color = AMBER_DIM
            framePaint.strokeWidth = 1.5f
            canvas.drawRoundRect(frame, KEY_CORNER_PX, KEY_CORNER_PX, framePaint)
            textPaint.color = AMBER
            val label = results.getOrElse(index) { "结果 ${index + 1}" }
            canvas.drawText(
                fit(label, frame.width() - SEARCH_VIEW_WIDTH_PX - 24f),
                left + 10f,
                frame.centerY() + SEARCH_RESULT_TEXT_PX * 0.35f,
                textPaint,
            )
            // 「查看」按钮
            val viewLeft = right - SEARCH_VIEW_WIDTH_PX - 8f
            val viewFrame = RectF(viewLeft, top + 4f, right - 8f, bottom - 4f)
            buttonPaint.color = BUTTON_FILL_DISABLED
            canvas.drawRoundRect(viewFrame, KEY_CORNER_PX, KEY_CORNER_PX, buttonPaint)
            framePaint.color = AMBER
            canvas.drawRoundRect(viewFrame, KEY_CORNER_PX, KEY_CORNER_PX, framePaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = AMBER
            canvas.drawText(
                "查看",
                viewFrame.centerX(),
                viewFrame.centerY() + SEARCH_RESULT_TEXT_PX * 0.35f,
                textPaint,
            )
            textPaint.textAlign = Paint.Align.LEFT
        }
    }

    /**
     * 航线页：弓形站点图 + 两个按钮 + 左下角选中站信息。
     *
     * 弓形是**示意排版**（与实体层 `ImmersiveRouteLayout` 同一套形状）：
     * 用「第 i 站的奇偶」决定左右列，纵向一律向下推进 —— 读起来像公交线路图。
     */
    private fun drawRoutePage(canvas: Canvas, scene: ImmersiveChartScene, selectedStopId: String?) {
        val nodes = scene.route.nodes
        val segments = scene.route.segments
        val originX = HUD_PADDING_PX + ROUTE_AREA_LEFT_PX
        val originY = HUD_TAB_BASELINE_PX + ROUTE_AREA_TOP_PX
        val columnWidth = ROUTE_COLUMN_PX
        val rowHeight = ROUTE_ROW_PX

        // 虚线：逐段画，跃迁段用红色
        val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        for (segment in segments) {
            dashed.color = if (segment.inTransit) ROUTE_RED else ROUTE_GREEN
            val fromX = originX + if (segment.fromIndex % 2 == 0) 0f else columnWidth
            val fromY = originY + segment.fromIndex * rowHeight
            val toX = originX + if (segment.toIndex % 2 == 0) 0f else columnWidth
            val toY = originY + segment.toIndex * rowHeight
            drawDashed(canvas, fromX, fromY, toX, toY, dashed)
        }
        // 站点
        for ((index, node) in nodes.withIndex()) {
            val x = originX + if (index % 2 == 0) 0f else columnWidth
            val y = originY + index * rowHeight
            val color = when {
                node.transitTarget -> ROUTE_RED
                node.state == com.spacetraveler.starmap.immersive.ImmersiveRouteStopState.VISITED -> ROUTE_GREY
                node.state == com.spacetraveler.starmap.immersive.ImmersiveRouteStopState.CURRENT -> ROUTE_GREEN
                else -> ROUTE_GREEN
            }
            buttonPaint.color = color
            if (node.state == com.spacetraveler.starmap.immersive.ImmersiveRouteStopState.NEXT) {
                framePaint.color = color
                canvas.drawCircle(x, y, ROUTE_NEXT_RADIUS_PX, framePaint)
            } else {
                canvas.drawCircle(x, y, ROUTE_DOT_RADIUS_PX, buttonPaint)
            }
            textPaint.textSize = ROUTE_LABEL_PX
            textPaint.color = color
            canvas.drawText(
                fit(node.stop.name, columnWidth - 8f),
                if (index % 2 == 0) x + ROUTE_LABEL_GAP_PX else x + ROUTE_LABEL_GAP_PX,
                y + ROUTE_LABEL_PX * 0.35f,
                textPaint,
            )
        }
        // 飞船标志（起点）
        buttonPaint.color = if (scene.route.startSegmentInTransit) ROUTE_RED else ROUTE_GREEN
        canvas.drawRect(
            scene.route.shipPointM.xM.toFloat() + originX - ROUTE_DOT_RADIUS_PX,
            originY - ROUTE_ROW_PX - ROUTE_DOT_RADIUS_PX,
            scene.route.shipPointM.xM.toFloat() + originX + ROUTE_DOT_RADIUS_PX,
            originY - ROUTE_ROW_PX + ROUTE_DOT_RADIUS_PX,
            buttonPaint,
        )

        // 左下角：选中站信息
        val selectedNode = scene.route.nodes.firstOrNull { it.stop.id == selectedStopId }
        val selected = selectedNode?.stop
        textPaint.textSize = HUD_INFO_PX
        textPaint.color = AMBER
        textPaint.textAlign = Paint.Align.LEFT
        if (selected == null) {
            canvas.drawText("未选中航点", HUD_PADDING_PX, HUD_HEIGHT_PX - HUD_INFO_BOTTOM_PX, textPaint)
        } else {
            canvas.drawText(
                "${selected.tier.displayName} / ${selected.name}",
                HUD_PADDING_PX,
                HUD_HEIGHT_PX - HUD_INFO_BOTTOM_PX * 2f,
                textPaint,
            )
            textPaint.color = AMBER_DIM
            canvas.drawText(
                selected.coordinatesLabel,
                HUD_PADDING_PX,
                HUD_HEIGHT_PX - HUD_INFO_BOTTOM_PX,
                textPaint,
            )
        }

        val hasSelection = selectedStopId != null
        // 正在跃迁的航点不可删（需求第 9 条）：`transitTarget` 就是跃迁目标
        val canDelete = selectedNode != null && !selectedNode.transitTarget
        drawHudButtons(
            canvas = canvas,
            page = ImmersiveHudTab.ROUTE,
            enabledFlags = listOf(true, hasSelection && canDelete),
        )
    }

    /**
     * 按 `ImmersiveHudLayout` 的版式画按钮横排。
     *
     * 位置 / 尺寸全部来自领域层那份 UV（命中判定读同一份），本类只负责"UV → 像素"，
     * 这样画出来的框和手柄点得中的区域永远对得上。
     *
     * @param canvas 目标画布
     * @param page 当前页（决定按钮顺序与数量）
     * @param enabledFlags 与按钮同序的可用性；缺省按"可点"
     */
    private fun drawHudButtons(
        canvas: Canvas,
        page: ImmersiveHudTab,
        enabledFlags: List<Boolean> = emptyList(),
    ) {
        val width = HUD_WIDTH_PX.toFloat()
        val height = HUD_HEIGHT_PX.toFloat()
        val actions = ImmersiveHudLayout.actionsOf(page)
        val regions = ImmersiveHudLayout.buttonRegions(page)
        if (actions.isEmpty()) return
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = HUD_BUTTON_TEXT_PX
        for ((index, action) in actions.withIndex()) {
            val rect = regions.getOrNull(index)?.rect ?: continue
            val enabled = enabledFlags.getOrNull(index) ?: true
            val left = (rect.minU * width).toFloat()
            val right = (rect.maxU * width).toFloat()
            val top = ((1.0 - rect.maxV) * height).toFloat()
            val bottom = ((1.0 - rect.minV) * height).toFloat()
            val frame = RectF(left, top, right, bottom)
            buttonPaint.color = if (enabled) BUTTON_FILL else BUTTON_FILL_DISABLED
            canvas.drawRoundRect(frame, BUTTON_CORNER_PX, BUTTON_CORNER_PX, buttonPaint)
            framePaint.color = if (enabled) AMBER else AMBER_DIM
            framePaint.strokeWidth = 2.5f
            canvas.drawRoundRect(frame, BUTTON_CORNER_PX, BUTTON_CORNER_PX, framePaint)
            textPaint.color = if (enabled) AMBER else AMBER_DIM
            val baseline = frame.centerY() + textPaint.textSize * 0.36f
            canvas.drawText(fit(action.displayName, frame.width() - 8f), frame.centerX(), baseline, textPaint)
        }
    }

    /** 边界圈菜单的按钮行。 */
    private fun drawButtonRow(canvas: Canvas, buttons: List<ImmersiveActionButton>, width: Int) {
        if (buttons.isEmpty()) return
        val gap = MENU_BUTTON_GAP_PX
        val buttonWidth = (width - 2f * MENU_PADDING_PX - gap * (buttons.size - 1)) / buttons.size
        val top = MENU_BUTTON_TOP_PX
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = MENU_BUTTON_TEXT_PX
        for ((index, button) in buttons.withIndex()) {
            val left = MENU_PADDING_PX + index * (buttonWidth + gap)
            val rect = RectF(left, top, left + buttonWidth, top + MENU_BUTTON_HEIGHT_PX)
            buttonPaint.color = if (button.enabled) BUTTON_FILL else BUTTON_FILL_DISABLED
            canvas.drawRoundRect(rect, BUTTON_CORNER_PX, BUTTON_CORNER_PX, buttonPaint)
            framePaint.color = if (button.enabled) AMBER else AMBER_DIM
            canvas.drawRoundRect(rect, BUTTON_CORNER_PX, BUTTON_CORNER_PX, framePaint)
            textPaint.color = if (button.enabled) AMBER else AMBER_DIM
            canvas.drawText(
                fit(button.label, buttonWidth - 8f),
                rect.centerX(),
                rect.centerY() + textPaint.textSize * 0.36f,
                textPaint,
            )
        }
    }

    /** 虚线：步进 = 段长 + 间隔。 */
    private fun drawDashed(canvas: Canvas, fromX: Float, fromY: Float, toX: Float, toY: Float, paint: Paint) {
        val dx = toX - fromX
        val dy = toY - fromY
        val length = kotlin.math.sqrt(dx * dx + dy * dy)
        if (length < 1e-3f) return
        val steps = (length / (ROUTE_DASH_PX + ROUTE_GAP_PX)).toInt().coerceAtLeast(1)
        val stepX = dx / steps
        val stepY = dy / steps
        var x = fromX
        var y = fromY
        for (index in 0 until steps) {
            val nextX = x + stepX
            val nextY = y + stepY
            val ratio = ROUTE_DASH_PX / (ROUTE_DASH_PX + ROUTE_GAP_PX)
            canvas.drawLine(x, y, x + (nextX - x) * ratio, y + (nextY - y) * ratio, paint)
            x = nextX
            y = nextY
        }
    }

    /** 字号缩到放得下；再放不下从尾部截断（名字的有效信息在开头）。 */
    private fun fit(text: String, maxWidth: Float): String {
        if (textPaint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && textPaint.measureText(text.substring(0, end) + "…") > maxWidth) end--
        return text.substring(0, end) + "…"
    }

    /** 释放贴图（`TextureResource` 是平台对象，必须显式关）。 */
    fun dispose() {
        cmbJob?.cancel()
        cmbJob = null
        // 走退役队列（延迟 200 ms）：平台可能还有 `setBaseColorTexture` 的写入在排队，
        // 立刻 close 会抛 `closed TextureResource` 并杀掉进程（BUG-0237 同族）。
        TextureBinding.retire(cmbTexture, "沉浸星图-CMB收尾")
        TextureBinding.retire(dotTexture, "沉浸星图-光点精灵收尾")
        TextureBinding.retire(fogTexture, "沉浸星图-雾精灵收尾")
        TextureBinding.retire(starGlareTexture, "沉浸星图-星光贴图收尾")
        TextureBinding.retire(cursorTexture, "沉浸星图-光标精灵收尾")
        TextureBinding.retire(galaxyTexture, "沉浸星图-星系贴片收尾")
        cmbTexture = null
        dotTexture = null
        fogTexture = null
        starGlareTexture = null
        cursorTexture = null
        galaxyTexture = null
    }

    private companion object {

        /** 日志前缀。 */
        const val TAG = "IMMERSIVE-CHART"

        /** 微波背景贴图（与旧沙盘同一份资产）。 */
        const val CMB_ASSET = "starmap/cmb-planck2013.jpg"

        /** 菜单贴图宽（像素）：与 0.16 m 的片同宽高比。 */
        const val MENU_WIDTH_PX = 512

        /** 菜单贴图高。 */
        const val MENU_HEIGHT_PX = 288

        /** 菜单左右留白。 */
        const val MENU_PADDING_PX = 20f

        /** 标题字号。 */
        const val MENU_TITLE_PX = 30f

        /** 副行字号。 */
        const val MENU_SUBTITLE_PX = 22f

        /** 按钮文字字号。 */
        const val MENU_BUTTON_TEXT_PX = 24f

        /** 标题基线。 */
        const val MENU_TITLE_BASELINE_PX = 52f

        /** 副行基线。 */
        const val MENU_SUBTITLE_BASELINE_PX = 88f

        /** 按钮行顶部。 */
        const val MENU_BUTTON_TOP_PX = 150f

        /** 按钮高度。 */
        const val MENU_BUTTON_HEIGHT_PX = 74f

        /** 按钮间隔。 */
        const val MENU_BUTTON_GAP_PX = 16f

        /** 圆角。 */
        const val CORNER_RADIUS_PX = 14f

        /** 按钮圆角。 */
        const val BUTTON_CORNER_PX = 12f

        /** HUD 贴图宽：0.42 m 的面片，768 px ≈ 1.8 mm / px。 */
        const val HUD_WIDTH_PX = 768

        /** HUD 贴图高。 */
        const val HUD_HEIGHT_PX = 512

        /** HUD 左右留白。 */
        const val HUD_PADDING_PX = 22f

        /** HUD 圆角。 */
        const val HUD_CORNER_PX = 18f

        /** 标签页字号。 */
        const val HUD_TAB_PX = 28f

        /** 标签页基线。 */
        const val HUD_TAB_BASELINE_PX = 46f

        /** 文字阴影半径（像素）：没有底板时靠它把字从星空 / 雾里拎出来。 */
        const val HUD_TEXT_SHADOW_PX = 6f

        /** 按钮文字字号。 */
        const val HUD_BUTTON_TEXT_PX = 26f

        /** 左下角信息字号。 */
        const val HUD_INFO_PX = 22f

        /** 星系贴片边长（像素）。 */
        const val GALAXY_SIDE_PX = 128

        /** 平移面板箭头字号。 */
        const val PAN_ARROW_TEXT_PX = 44f

        /** 平移 / 缩放的小标题字号。 */
        const val PAN_LABEL_TEXT_PX = 18f

        /** 搜索框字号。 */
        const val SEARCH_FIELD_TEXT_PX = 26f

        /** 键盘键字号。 */
        const val KEY_TEXT_PX = 24f

        /** 键盘键圆角。 */
        const val KEY_CORNER_PX = 8f

        /** 搜索结果行字号。 */
        const val SEARCH_RESULT_TEXT_PX = 20f

        /** 搜索结果行右侧「查看」按钮的宽度（像素）。 */
        const val SEARCH_VIEW_WIDTH_PX = 110f

        /** 左下角信息距底边。 */
        const val HUD_INFO_BOTTOM_PX = 96f

        /** 航线图左边距。 */
        const val ROUTE_AREA_LEFT_PX = 40f

        /** 航线图顶部偏移（相对标签页基线）。 */
        const val ROUTE_AREA_TOP_PX = 60f

        /** 两列之间的横向距离。 */
        const val ROUTE_COLUMN_PX = 260f

        /** 相邻站点的纵向距离。 */
        const val ROUTE_ROW_PX = 56f

        /** 站点光点半径。 */
        const val ROUTE_DOT_RADIUS_PX = 8f

        /** 下一站圆圈半径。 */
        const val ROUTE_NEXT_RADIUS_PX = 13f

        /** 站点标签与光点的距离。 */
        const val ROUTE_LABEL_GAP_PX = 18f

        /** 站点标签字号。 */
        const val ROUTE_LABEL_PX = 20f

        /** 虚线段长。 */
        const val ROUTE_DASH_PX = 10f

        /** 虚线间隔。 */
        const val ROUTE_GAP_PX = 7f

        /** 琥珀色（按钮 / 边框 / 标题）。 */
        val AMBER: Int = Color.rgb(255, 206, 84)

        /** 暗琥珀（副行 / 置灰）。 */
        val AMBER_DIM: Int = Color.rgb(148, 120, 56)

        /**
         * 按钮底色（**不透明**近黑暗琥珀）。
         *
         * 为什么不是半透明：面板走加法混合（`HUD_BLENDING_MODE = ADD`），alpha 根本不参与，
         * 像素的 RGB 会被**直接加到背景上**。原来的 (46,36,12) 在实拍里把背后整块抬亮
         * Δ≈+36/255，面板轮廓仍然看得出来（BUG-0262 §5.2 实测）。压到 (12,9,3) 后按钮
         * 只比背景亮约 4%，既能看出可点区域，又不至于让"透明"变回"一块暗板"。
         */
        val BUTTON_FILL: Int = Color.rgb(12, 9, 3)

        /** 置灰按钮底色（不透明，低饱和；同样压到近黑，理由同上）。 */
        val BUTTON_FILL_DISABLED: Int = Color.rgb(10, 10, 9)

        // HUD 背景不再有不透明底色（2026-12-04 修订）：面板要全透明，让星图透出来。

        /** 航线绿色。 */
        val ROUTE_GREEN: Int = Color.rgb(64, 255, 138)

        /** 航线灰色（已飞）。 */
        val ROUTE_GREY: Int = Color.rgb(140, 148, 158)

        /** 跃迁红。 */
        val ROUTE_RED: Int = Color.rgb(255, 62, 56)

        /** 等宽字体：读数类文本对齐不抖。 */
        fun chooseTypeface(): Typeface {
            val mono = Typeface.create("monospace", Typeface.NORMAL)
            val probe = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = mono }
            probe.textSize = 40f
            return if (probe.measureText("星图") > 0f) mono else Typeface.create("sans-serif", Typeface.NORMAL)
        }
    }
}
