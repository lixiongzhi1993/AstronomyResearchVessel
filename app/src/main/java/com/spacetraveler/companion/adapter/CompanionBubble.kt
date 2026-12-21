package com.spacetraveler.companion.adapter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.companion.CompanionBubblePlacement
import com.spacetraveler.companion.CompanionBubbleText
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudPanelRasterizer
import com.spacetraveler.hud.adapter.HudPanelEntity
import com.spacetraveler.math.Vec3
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 啾啾说话时的那块**文本气泡**（尖角朝鸟头、面朝玩家、10 秒后自动关）。
 *
 * ## 分层
 *
 * | 一件事 | 在哪 |
 * | --- | --- |
 * | 折几行 / 尖角钉在哪 / 几秒后关 | `companion/CompanionBubbleText`（纯函数，JVM 测） |
 * | 画成位图 | **本文件**（Android Canvas） |
 * | 当贴图挂进世界 | `HudPanelEntity`（同一套四边形 + 加法材质，见 `hud/adapter/HudPanelAdapter`） |
 *
 * ## 为什么复用 HUD 的四边形，而不是新建一套
 *
 * 气泡与 HUD 面板是同一类东西：一张随时可换的贴图 + 一块面朝玩家的四边形。
 * 自己再建一套就要重写"先绑新图再关旧图的显存所有权"（写反会让画面变白、漏关会吃满
 * 空间渲染池，KB C30），而这段坑已经在 `HudPanelEntity` 里踩完了。
 *
 * ## 为什么背景是黑而不是透明
 *
 * 材质是**加法混合**：黑色不发光，于是黑底等价于透明，同时避开"几乎全透明的位图
 * `TextureResource.create` 报 `INVALID_CONTENT`"这条实测坑（`HudPanelRasterizer` 类注释）。
 *
 * ## 线程
 *
 * [advance] / [show] / [close] 只能在渲染线程调；位图的绘制与 `TextureResource.create`
 * 都在本类自己的单线程执行器上（模拟器实测单张 700–900 ms，主线程做就是掉帧）。
 */
class CompanionBubble private constructor(
    private val panel: HudPanelEntity,
    private val executor: ExecutorService,
) {

    /** 当前想显示的文本（`null` = 不显示）。与贴图实际内容是两件事。 */
    private var desired: String? = null

    /** 已经提交给后台光栅化的文本（`null` = 还没提交过任何一句）。 */
    private var submitted: String? = null

    /** 是否已经打过一次"贴图就绪"日志（诊断"气泡到底画出来没有"）。 */
    private var loggedReady = false

    /** 是否已经打过一次"已经摆位"日志（含实体回读，用来排除"写了但没画"）。 */
    private var loggedPose = false

    /**
     * 要显示一句话（同一句话重复调用不重新光栅化）。
     *
     * @param message 文本；空白时等价于 [hide]
     */
    fun show(message: String) {
        val trimmed = message.trim()
        desired = trimmed.ifEmpty { null }
        panel.setVisible(desired != null)
    }

    /** 收起气泡（不改文本，下次 [show] 同一句会重新画）。 */
    fun hide() {
        desired = null
        panel.setVisible(false)
    }

    /**
     * 每帧摆位（尖角钉在鸟头上方、正面朝向眼睛）。
     *
     * @param headM 蜂鸟头部（米，内容空间）
     * @param eyeM 玩家眼睛（米，内容空间）
     * @param visible 本帧是否该显示（生命周期由调用方按剩余时长决定）
     */
    fun advance(headM: Vec3, eyeM: Vec3, visible: Boolean) {
        // 后台建好的贴图必须在主线程换绑；失败时保留上一张（气泡不会突然变白）
        panel.pumpPendingUpload()
        val wanted = desired
        if (!visible || wanted == null) {
            panel.setVisible(false)
            return
        }
        panel.setVisible(true)
        // 想显示的那句还没画过（或上次提交被"上一张还在建"挡掉了）→ 现在再提交一次
        if (submitted != wanted && panel.uploadAsync({ rasterize(wanted) }, executor)) {
            submitted = wanted
        }
        val pose = CompanionBubblePlacement.pose(headM, eyeM)
        panel.applyPose(
            pose = HudPanelPose(centerM = pose.centerM, toEye = pose.toEye, upAxis = pose.upAxis),
            widthM = CompanionBubbleText.WIDTH_M,
            heightM = CompanionBubbleText.HEIGHT_M,
        )
        if (!loggedReady && panel.textureSize != null) {
            loggedReady = true
            Log.i(TAG_BIRD_BUBBLE, "BIRD: 气泡贴图已就绪 ${panel.textureSize}")
        }
        if (!loggedPose) {
            loggedPose = true
            Log.i(
                TAG_BIRD_BUBBLE,
                "BIRD: 气泡摆位 头=(${fmt(headM)}) 眼=(${fmt(eyeM)}) " +
                    "芯=(${fmt(pose.centerM)}) 实体=${panel.describeTransform()}",
            )
        }
    }

    /** 释放贴图、材质与执行器（幂等）。 */
    fun close() {
        panel.close()
        executor.shutdownNow()
    }

    companion object {

        /**
         * 建一块气泡并挂进场景。
         *
         * @param content 场景内容容器（与蜂鸟同一个）
         * @param name 实体名（日志用）
         * @return 句柄；四边形建不出来时返回 `null`（气泡不显示，鸟与音效照常）
         */
        fun create(content: SpatialViewContent, name: String = "bird-bubble"): CompanionBubble? {
            val panel =
                HudPanelEntity.create(
                    content = content,
                    name = name,
                    widthM = CompanionBubbleText.WIDTH_M,
                    heightM = CompanionBubbleText.HEIGHT_M,
                ) ?: return null
            panel.setVisible(false)
            val executor = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "bird-bubble").apply { isDaemon = true }
            }
            Log.i(TAG_BIRD_BUBBLE, "BIRD: 气泡已挂上（$name）")
            return CompanionBubble(panel, executor)
        }

        /**
         * 把一段文本画成位图（纯 Android Canvas，不碰平台类型）。
         *
         * @param message 文本（已 trim）
         * @return 512 × 256 的位图；**调用方负责回收**
         */
        private fun rasterize(message: String): Bitmap {
            val bitmap =
                Bitmap.createBitmap(
                    CompanionBubbleText.TEXTURE_WIDTH_PX,
                    CompanionBubbleText.TEXTURE_HEIGHT_PX,
                    Bitmap.Config.ARGB_8888,
                )
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.BLACK)
            val widthPx = bitmap.width.toFloat()
            val heightPx = bitmap.height.toFloat()
            val tailPx = heightPx * (CompanionBubbleText.TAIL_HEIGHT_M / CompanionBubbleText.HEIGHT_M)
            val box = RectF(PADDING_PX, PADDING_PX, widthPx - PADDING_PX, heightPx - tailPx)

            // 气泡本体：极暗的填充（加法混合下只是让字背后稍微亮一点，不挡房间）
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FILL_ARGB; style = Paint.Style.FILL }
            canvas.drawRoundRect(box, CORNER_PX, CORNER_PX, bodyPaint)

            // 尖角：底边在框底，尖端朝下（指向鸟头）。用与填充同色，再单独描边
            val tail = Path().apply {
                moveTo(widthPx * 0.5f - TAIL_HALF_WIDTH_PX, box.bottom - 2f)
                lineTo(widthPx * 0.5f, heightPx - 2f)
                lineTo(widthPx * 0.5f + TAIL_HALF_WIDTH_PX, box.bottom - 2f)
                close()
            }
            canvas.drawPath(tail, bodyPaint)

            // 边框：只有亮度，没有额外颜色（加法混合 = 发光轮廓）
            val strokePaint =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = STROKE_ARGB
                    style = Paint.Style.STROKE
                    strokeWidth = STROKE_PX
                }
            canvas.drawRoundRect(box, CORNER_PX, CORNER_PX, strokePaint)
            canvas.drawPath(tail, strokePaint)

            // 正文：先按固定字宽折行，再用 measureText 做一次兜底截断
            val textPaint =
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                    typeface = HudPanelRasterizer.chooseTypeface()
                    textSize = TEXT_PX
                    color = TEXT_ARGB
                }
            val lines = CompanionBubbleText.wrap(message)
            if (lines.isEmpty()) return bitmap
            val lineHeight = TEXT_PX * LINE_SPACING
            val firstBaseline = box.centerY() - lineHeight * (lines.size - 1) / 2f + TEXT_PX * 0.35f
            lines.forEachIndexed { index, line ->
                val fitted = fit(line, textPaint, box.width() - TEXT_SIDE_PADDING_PX * 2f)
                val x = widthPx * 0.5f - textPaint.measureText(fitted) * 0.5f
                canvas.drawText(fitted, x, firstBaseline + lineHeight * index, textPaint)
            }
            return bitmap
        }

        /** 一行太长时按 `measureText` 截断并补省略号（中文按字数折行只是近似）。 */
        private fun fit(line: String, paint: Paint, maxWidthPx: Float): String {
            if (paint.measureText(line) <= maxWidthPx) return line
            var end = line.length
            while (end > 1 && paint.measureText(line.substring(0, end) + CompanionBubbleText.ELLIPSIS) > maxWidthPx) {
                end -= 1
            }
            return line.substring(0, end) + CompanionBubbleText.ELLIPSIS
        }

        /** 框内边距（像素）。 */
        private const val PADDING_PX = 8f

        /** 圆角半径（像素）。 */
        private const val CORNER_PX = 28f

        /** 尖角半宽（像素）。 */
        private const val TAIL_HALF_WIDTH_PX = 26f

        /** 边框线宽（像素）。 */
        private const val STROKE_PX = 3f

        /** 正文字号（像素）。 */
        private const val TEXT_PX = 44f

        /** 行距倍数（相对字号）。 */
        private const val LINE_SPACING = 1.25f

        /** 正文左右留白（像素）。 */
        private const val TEXT_SIDE_PADDING_PX = 22f

        /** 填充色：极暗的暖白（加法混合，叠在房间上几乎看不出来）。 */
        private const val FILL_ARGB = 0xFF141210.toInt()

        /** 边框色：暖白轮廓。 */
        private const val STROKE_ARGB = 0xFFB99A6A.toInt()

        /** 文字色：与 HUD 主色同一族（暖白，够亮）。 */
        private const val TEXT_ARGB = 0xFFFFEBC8.toInt()
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_BIRD_BUBBLE = "SpaceTraveler"

/** 坐标读数（日志用）。 */
private fun fmt(point: Vec3): String =
    String.format(java.util.Locale.US, "%.2f, %.2f, %.2f", point.x, point.y, point.z)
