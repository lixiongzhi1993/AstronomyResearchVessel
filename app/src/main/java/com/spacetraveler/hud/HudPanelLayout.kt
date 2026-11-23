package com.spacetraveler.hud

import com.spacetraveler.navigation.HudPlanetRow

/**
 * 面板贴图上的一点（归一化）。
 *
 * 约定与 [HudPanelRasterizer] 的像素坐标一致：
 * - [u] = 0 是**左边缘**、1 是右边缘；
 * - [v] = 0 是**上边缘**（图像第 0 行）、1 是下边缘。
 *
 * 为什么不在命中判定里直接用像素：面板物理尺寸会随张角 / 距离改，
 * 归一化坐标与"贴图怎么画"解耦，单测也不必先建一张位图。
 *
 * @param u 横向 0..1
 * @param v 纵向 0..1（从上往下）
 */
data class HudPanelPoint(val u: Float, val v: Float)

/**
 * 一块矩形区域（归一化，左上角 + 右下角）。
 *
 * @param u0 左边界（0..1）
 * @param v0 上边界（0..1）
 * @param u1 右边界（0..1）
 * @param v1 下边界（0..1）
 */
data class HudPanelRect(val u0: Float, val v0: Float, val u1: Float, val v1: Float) {

    /**
     * 点是否落在矩形内（含边界）。
     *
     * 不要求 [u0] < [u1]：调用方都是按"先小后大"构造的，这里不做交换以免掩盖构造错误。
     */
    fun contains(point: HudPanelPoint): Boolean =
        point.u in u0..u1 && point.v in v0..v1
}

/**
 * 视线落到面板上的**目标**。
 *
 * 为什么要显式区分这几种：它们的动作完全不同（展开 / 锁定行星 / 拖方位），
 * 而且它们的高亮与"停留多久才生效"也不一样。用一个 `index: Int` 混着表示，
 * 迟早会出现"注视第 2 行星却去拖了滑块"。
 */
sealed interface HudHit {

    /** 收起态图标：注视 0.4 s 展开面板。 */
    data object CollapsedIcon : HudHit

    /** 基础读数行（① 目标 … ⑤ 导航）：只用来显示"在看哪一行"，不触发动作。 */
    data class BaseRow(val index: Int) : HudHit

    /**
     * 本系行星行：注视 0.6 s 锁定该行星。
     *
     * @param index 行号（0 起）
     * @param targetId 该行星的目标 id（锁定判据，**不要用行号**：换系统后行号会重排）
     */
    data class PlanetRow(val index: Int, val targetId: String) : HudHit

    /**
     * 方位滑块：注视 0.3 s 抓住，之后横向位置直接决定方位角。
     *
     * @param fraction 视线在轨道上的归一化位置（0 = 最左 = 方位 −180°，1 = 最右 = +180°）
     */
    data class Slider(val fraction: Float) : HudHit
}

/**
 * 面板排版的**唯一几何来源**：把 [HudPanelSpec] 的像素常量换算成归一化矩形。
 *
 * ## 为什么要单独一层
 *
 * 光栅化按像素画行、注视按归一化判行，两边各写一份"第 3 行在哪个 y"，
 * 就会出现"看着第 2 行、锁到的却是第 3 颗"——这类错在画面上看不出来，
 * 只有真的去点才发现。所以行位置只由本例算，光栅化也从这里取。
 *
 * ## 行与行的分界
 *
 * 基础读数行的可命中范围是**整行**（含标签列与次读数），因为玩家不会去分辨
 * "这行字在哪一列"。行星行同理；滑块是一条**带**而不是一条线（见
 * [HudPanelSpec.SLIDER_TRACK_HALF_HEIGHT_PX] 的注释：头动注视误差 1–2°）。
 */
object HudPanelLayout {

    /** 贴图宽（像素），局部别名只为了让下面的公式短一点。 */
    private const val WIDTH_PX = HudPanelSpec.TEXTURE_WIDTH_PX.toFloat()

    /** 贴图高（像素）。 */
    private const val HEIGHT_PX = HudPanelSpec.TEXTURE_HEIGHT_PX.toFloat()

    /**
     * 第 [index] 个基础读数行的矩形。
     *
     * @param index 0..4（① 目标 … ⑤ 导航）
     * @return 归一化矩形；越界时返回一个空矩形（不命中任何点）
     */
    fun baseRowRect(index: Int): HudPanelRect {
        if (index < 0 || index >= HudPanelSpec.BASE_ROW_COUNT) return EMPTY
        val top = HudPanelSpec.ROWS_TOP_PX + index * HudPanelSpec.ROW_HEIGHT_PX
        return HudPanelRect(
            u0 = 0f,
            v0 = top / HEIGHT_PX,
            u1 = 1f,
            v1 = (top + HudPanelSpec.ROW_HEIGHT_PX) / HEIGHT_PX,
        )
    }

    /**
     * 方位滑块的可注视带矩形（从内容左边界到右侧留白，纵向是轨道上下 16 px）。
     *
     * @return 归一化矩形
     */
    fun sliderRect(): HudPanelRect =
        HudPanelRect(
            u0 = HudPanelSpec.CONTENT_LEFT_PX / WIDTH_PX,
            v0 = (HudPanelSpec.SLIDER_TRACK_Y_PX - HudPanelSpec.SLIDER_TRACK_HALF_HEIGHT_PX) / HEIGHT_PX,
            u1 = (WIDTH_PX - HudPanelSpec.PANEL_RIGHT_PADDING_PX) / WIDTH_PX,
            v1 = (HudPanelSpec.SLIDER_TRACK_Y_PX + HudPanelSpec.SLIDER_TRACK_HALF_HEIGHT_PX) / HEIGHT_PX,
        )

    /**
     * 第 [index] 个本系行星行的矩形。
     *
     * @param index 0..2
     * @return 归一化矩形；越界时返回一个空矩形
     */
    fun planetRowRect(index: Int): HudPanelRect {
        if (index < 0 || index >= HudPanelSpec.MAX_PLANET_ROWS) return EMPTY
        val top = HudPanelSpec.PLANET_ROWS_TOP_PX + index * HudPanelSpec.PLANET_ROW_HEIGHT_PX
        return HudPanelRect(
            u0 = 0f,
            v0 = top / HEIGHT_PX,
            u1 = 1f,
            v1 = (top + HudPanelSpec.PLANET_ROW_HEIGHT_PX) / HEIGHT_PX,
        )
    }

    /**
     * 视线在轨道上的归一化位置（0..1）。
     *
     * @param u 命中点的横向归一化坐标
     * @return 0 = 最左（方位 −180°）、1 = 最右（+180°）；超出轨道两端时被钳住
     */
    fun sliderFractionAt(u: Float): Float {
        val rect = sliderRect()
        val span = rect.u1 - rect.u0
        if (span <= 0f) return 0.5f
        return ((u - rect.u0) / span).coerceIn(0f, 1f)
    }

    /**
     * 命中判定：先滑块（它压在基础行与行星区之间的独立带上），再基础读数行，最后行星行。
     *
     * 顺序不能反：滑块带与行星区互不重叠，但"先判行"会让将来微调间距时把滑块吞掉，
     * 而滑块的优先级必须最高（拖它是唯一会持续改变面板的动作）。
     *
     * @param point 命中点（归一化）
     * @param planetRows 当前实际画出的行星行（顺序与 [planetRowRect] 一致，0..3 条）
     * @return 命中的目标（行星行带上目标 id）；落在空白处返回 `null`
     */
    fun hitTest(point: HudPanelPoint, planetRows: List<HudPlanetRow>): HudHit? {
        if (sliderRect().contains(point)) return HudHit.Slider(sliderFractionAt(point.u))
        for (index in 0 until HudPanelSpec.BASE_ROW_COUNT) {
            if (baseRowRect(index).contains(point)) return HudHit.BaseRow(index)
        }
        val planets = planetRows.take(HudPanelSpec.MAX_PLANET_ROWS)
        for (index in planets.indices) {
            if (planetRowRect(index).contains(point)) {
                return HudHit.PlanetRow(index = index, targetId = planets[index].id)
            }
        }
        return null
    }

    /** 空矩形：越界下标返回它，`contains` 恒为 false。 */
    private val EMPTY = HudPanelRect(u0 = 0f, v0 = 0f, u1 = -1f, v1 = -1f)
}
