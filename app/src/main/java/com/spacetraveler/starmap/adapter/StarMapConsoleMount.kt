package com.spacetraveler.starmap.adapter

import com.pico.spatial.core.math.Vector3
import com.spacetraveler.starmap.StarMapSandbox
import kotlin.math.cos
import kotlin.math.sin

/**
 * 桌沿外那块**承载虚拟操作面板的凸台**（下称"控制台"）：位置、朝向、尺寸。
 *
 * ## 为什么不贴在模型自带的斜屏上
 *
 * 原始 Tripo 模型确实带一块上仰的斜屏，但它**立在桌面中圈正上方**（离桌轴 0.10 m、
 * 比桌面高 7 cm，量测见 [TABLE_MODEL_CONSOLE_CENTER]）。把它当面板底座会得到两个后果：
 *
 * 1. 用户看到的是「小控制屏在桌子正中间」（2026-11-14 反馈第 2 条）；
 * 2. 全息球浮到桌面上方之后，那块立屏从球心穿出来。
 *
 * 所以这张 GLB 里的斜屏已经切掉（`tools/tripo3d/strip_console.py`），
 * 改由本对象给出凸台几何：**从桌沿向外挑出、上仰 15°、正对玩家**。
 *
 * ## 坐标
 *
 * 全部是**沙盘坐标**（米，原点 = 沙盘中心 = 全息球心，+Z 朝玩家、+Y 向上），
 * 与 `StarMapRig.rigRoot` 的子实体同一套局部坐标。桌面在 `y = [tableTopLocalY]`。
 *
 * ## 桌面、面板、支臂三者的相对关系
 *
 * ```
 *                    面板上缘（桌面 +10 cm）   ← 上仰 15°，法线朝玩家
 *                    ┌──────────┐
 *    桌面 y=-0.39 ───┼──────────┼─── 面板心（桌面 +4.8 cm）
 *                    └──────────┘  ← 面板下缘（桌面 -0.6 cm）
 *                 支臂（桌面 -1.7 cm，从桌沿挑出 10 cm）
 *     桌沿 r=0.34 ───┘
 * ```
 */
internal object StarMapConsoleMount {

    /** 面板逻辑尺寸（dp）：**由模型斜屏的真实尺寸倒推**，不是设计值。1 dp = 0.8 mm（平台实测）。 */
    const val PANEL_WIDTH_DP: Int = 296
    const val PANEL_HEIGHT_DP: Int = 140

    /** 面板物理尺寸（米）。296 × 140 dp 换算而来。 */
    const val PANEL_WIDTH_M: Float = PANEL_WIDTH_DP * DP_TO_METERS
    const val PANEL_HEIGHT_M: Float = PANEL_HEIGHT_DP * DP_TO_METERS

    /** 背板厚度（米）：18 mm 够装下一块屏，又不至于显得笨重。 */
    const val PANEL_THICKNESS_M: Float = 0.018f

    /**
     * 面板与背板之间的间隙（米）：1 mm 防 z-fighting，与设置平板同一做法。
     *
     * **这不是毫米档的薄壳让位**：这里是 Room 容器内的装置间隙（眼距 ≤ 2.5 m，该处深度量子
     * < 1 µm），和"贴着行星地表、眼距几十米"的薄壳不是一个深度预算。
     * 行星表面的贴地薄壳必须走 `MillimeterTier.placementFor`（见 `docs/design/millimeter-tier.md` §4.4）。
     */
    const val PANEL_SURFACE_GAP_M: Float = 0.001f

    /** 背板圆角（米）。 */
    const val PANEL_CORNER_RADIUS_M: Float = 0.006f

    /**
     * 面板后仰角（弧度）：15°。
     *
     * 上仰的面板在坐 / 站两种高度上都读得清；再平（>25°）会像一块桌面，
     * 再立（<8°）在玩家俯视时字会被透视压扁。
     */
    const val PANEL_TILT_RADIANS: Float = 0.2618f

    /** 面板**中心**离桌轴的距离（米）：桌沿再向外 5.5 cm，即"从桌沿突出"。 */
    const val PANEL_PROTRUDE_M: Float = StarMapSandbox.CONSOLE_PROTRUDE_M

    /** 面板下缘比桌面低多少（米）：-0.6 cm，让面板像"挂在桌沿上"而不是浮着。 */
    const val PANEL_DROP_BELOW_TOP_M: Float = 0.006f

    /** 支臂尺寸（米）：从桌沿向外挑出的那块板。 */
    const val ARM_WIDTH_M: Float = 0.10f
    const val ARM_THICKNESS_M: Float = 0.022f
    const val ARM_LENGTH_M: Float = 0.105f

    /** 支臂外端离桌轴的距离（米）：停在面板下缘后面 5 mm，不穿出屏面。 */
    const val ARM_OUTER_RADIUS_M: Float = 0.405f

    /** 面板法线（单位向量）：朝玩家（+Z）且上仰 15°。`Quat` 由它构造。 */
    val FACING: Vector3 = Vector3(0f, sin(PANEL_TILT_RADIANS), cos(PANEL_TILT_RADIANS)).normalize()

    /** 面板"向上"方向（单位向量）：贴在面板平面内，从下缘指向上缘。 */
    val PANEL_UP: Vector3 = Vector3(0f, cos(PANEL_TILT_RADIANS), -sin(PANEL_TILT_RADIANS)).normalize()

    /**
     * 面板中心的沙盘坐标（米）。
     *
     * 由"面板下缘贴着支臂上表面"反推：下缘 = 中心 − 半高 × [PANEL_UP]。
     */
    fun panelCenterLocal(): Vector3 {
        val halfHeight = PANEL_HEIGHT_M * 0.5f
        val bottomOffset = PANEL_UP.times(halfHeight)
        val bottomY = tableTopLocalY() - PANEL_DROP_BELOW_TOP_M
        return Vector3(
            0f,
            bottomY + bottomOffset.y,
            StarMapSandbox.TABLE_RADIUS_M + PANEL_PROTRUDE_M,
        )
    }

    /** 支臂中心的沙盘坐标（米）。 */
    fun armCenterLocal(): Vector3 {
        val outer = ARM_OUTER_RADIUS_M
        return Vector3(
            0f,
            tableTopLocalY() - PANEL_DROP_BELOW_TOP_M - ARM_THICKNESS_M * 0.5f,
            outer - ARM_LENGTH_M * 0.5f,
        )
    }

    /** 支臂半长（米），`MeshResource.createBox` 的入参。 */
    fun armHalfExtents(): Vector3 = Vector3(ARM_WIDTH_M * 0.5f, ARM_THICKNESS_M * 0.5f, ARM_LENGTH_M * 0.5f)

    /** 背板面心沿法线外移多少，面板才贴在背板前面（米）。 */
    const val PANEL_STANDOFF_M: Float = PANEL_THICKNESS_M * 0.5f + PANEL_SURFACE_GAP_M
}

/** 面板逻辑尺寸对应的物理尺寸（1 dp = 0.8 mm，平台实测常数）。 */
internal const val DP_TO_METERS: Float = 0.0008f
