package com.spacetraveler.window.pages

import androidx.compose.ui.graphics.Color
import com.spacetraveler.design.TabletColors
import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.PortholeState

/**
 * 页面上**共用的语义映射与参数区间**。
 *
 * 这些函数原本散在 `PortholeAppScreens.kt` 里（一个 1121 行的文件装六个页面），
 * 拆页时集中到这里 —— 它们是多个页面同时要用的东西，放回任一页都会让别人反向依赖它。
 */

// ────────────────────────── 语义映射 ──────────────────────────

/** 舷窗状态 → 界面颜色（与 3D 场景里的状态色语义一致）。 */
internal fun PortholeState.uiColor(): Color =
    when (this) {
        PortholeState.EDITING -> TabletColors.stateEditing
        PortholeState.CONFIRMED -> TabletColors.stateConfirmed
        PortholeState.REAL -> TabletColors.stateReal
    }

/**
 * 边框颜色 → 界面颜色。
 *
 * 与渲染层（`FrameMaterialPalette`）同一套基色，但**黑色在深色面板上会被提亮**：
 * 3D 里 0.09 的黑框靠环境光能看出来，界面上一块纯黑方块就是"没画"。
 */
internal fun FrameColor.uiColor(): Color =
    when (this) {
        FrameColor.RED -> Color(0xFF9E2B2B)
        FrameColor.BLACK -> Color(0xFF3D444E)
        FrameColor.BLUE -> Color(0xFF2A4C97)
        FrameColor.WHITE -> Color(0xFFD8DDE3)
            FrameColor.GOLD -> Color(0xFFEDBC57)
            FrameColor.SILVER -> Color(0xFFBCCAD7)
            FrameColor.WALNUT -> Color(0xFF774431)
            FrameColor.OAK -> Color(0xFFD39B62)
            FrameColor.CERAMIC -> Color(0xFFFFF4DE)
            FrameColor.COPPER -> Color(0xFFBD6846)
    }

/** 色块上的勾用什么颜色：亮底用深色，暗底用白。 */
internal fun FrameColor.contrastTextColor(): Color =
    when (this) {
        FrameColor.WHITE, FrameColor.GOLD, FrameColor.SILVER, FrameColor.CERAMIC, FrameColor.OAK -> Color(0xFF10141C)
        else -> TabletColors.textPrimary
    }

/** 图元名：3–8 正多边形 / 圆。`sideCount <= 0` 表示圆。 */
internal fun pendingShapeLabel(sideCount: Int): String =
    if (sideCount <= 0) "圆" else "$sideCount 边"

// ────────────────────────── 参数区间 ──────────────────────────

// 尺寸区间（单个图元的外接半径）不在这一层定义：它是**领域规则**，
// 由 `window/model/PortholeShapeLimits.kt` 的 MIN_SHAPE_RADIUS_M / MAX_SHAPE_RADIUS_M 唯一给出，
// 会话层夹取用的就是那两个值（缺口 #31）。页面只读、不改。

/** 旋转滑块上限（度）：一圈。 */
internal const val MAX_ROTATION_DEG = 360f

/** 归一化到 0..1（平台 `Slider` 只接受归一化值，区间映射放在这里）。 */
internal fun toFraction(value: Float, min: Float, max: Float): Float =
    ((value - min) / (max - min)).coerceIn(0f, 1f)

/** 把 0..1 映射回区间内的实际值。 */
internal fun fromFraction(fraction: Float, min: Float, max: Float): Float =
    min + fraction.coerceIn(0f, 1f) * (max - min)
