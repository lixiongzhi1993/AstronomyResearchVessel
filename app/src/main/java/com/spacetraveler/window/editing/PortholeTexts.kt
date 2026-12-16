package com.spacetraveler.window.editing

import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.shape.EllipseShape
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.RegularPolygonShape
import com.spacetraveler.window.shape.Shape2D
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 界面上要显示的**文字**（不含任何 Compose 类型）。
 *
 * 单独拆出来是为了能单测：这些字符串出现在按钮与状态行里，
 * 写错一个字比画错一个像素更容易误导玩家（例如把"真实窗"写成"已确定"）。
 */

/** 边框颜色的中文名。 */
internal fun FrameColor.label(): String =
    when (this) {
        FrameColor.RED -> "红"
        FrameColor.BLACK -> "黑"
        FrameColor.BLUE -> "蓝"
        FrameColor.WHITE -> "白"
            FrameColor.GOLD -> "黄金"
            FrameColor.SILVER -> "银"
            FrameColor.WALNUT -> "胡桃木"
            FrameColor.OAK -> "橡木"
            FrameColor.CERAMIC -> "白瓷"
            FrameColor.COPPER -> "红铜"
    }

/** 舷窗状态的中文名（与 `PortholeState` 的三档一一对应）。 */
internal fun PortholeState.label(): String =
    when (this) {
        PortholeState.EDITING -> "编辑中"
        PortholeState.CONFIRMED -> "图形已确定"
        PortholeState.REAL -> "真实窗"
    }

/** 单个图元的中文名（形状类型，不含尺寸）。 */
internal fun Shape2D.label(): String =
    when (this) {
        is RegularPolygonShape -> "${sideCount} 边形"
        is EllipseShape -> if (isNearlyCircle()) "圆" else "椭圆"
        is HullShape -> "自由轮廓"
    }

/**
 * 椭圆是否"就是圆"。
 *
 * 判据取半长轴与半短轴相差 < 2%：拖焦点时两个焦点会短暂重合，
 * 这时把它显示成「椭圆」会让玩家以为形状坏了。
 */
private fun EllipseShape.isNearlyCircle(): Boolean {
    val longer = effectiveSemiMajorM
    if (longer <= 0f) return true
    return abs(longer - semiMinorM) / longer < 0.02f
}

/**
 * 一扇窗的形状摘要：单图元给形状名，多图元给块数，真实窗给轮廓点数。
 *
 * 例：`六边形`、`2 块图元`、`真实轮廓 27 点`。
 */
internal fun PortholeRecord.shapeSummary(): String =
    when {
        state == PortholeState.REAL -> "真实轮廓 ${outline.size} 点"
        shapes.isEmpty() -> "空"
        shapes.size == 1 -> shapes.first().label()
        else -> "${shapes.size} 块图元"
    }

/** 吸附状态摘要：只区分"在墙上/悬浮"，具体哪面墙不在列表里展开。 */
internal fun PortholeRecord.attachmentLabel(): String =
    if (isAttachedToWall) "已吸附" else "悬浮"

/**
 * 米 → 厘米的文字（面板上不显示小数）。
 *
 * 取整到 1 cm：平板的滑块本来就只能量到这个精度，多写一位小数是假精度。
 */
internal fun formatCentimeters(meters: Float): String = "${(meters * 100f).roundToInt()} cm"
