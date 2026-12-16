package com.spacetraveler.starmap

import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.Vec3
import kotlin.math.max

/**
 * 三维星图**下方白桌**的凸体近似壳（Stage 米）：桌面圆盘 + 中央立柱两段圆柱。
 *
 * ## 为什么不是盒 / 球
 *
 * - **球**：半径 0.34 m 的球会把"手悬在桌面上方 30 cm"也算贴住，是旧实现抓空气的来源之一；
 * - **盒**：0.68 m 见方的盒把四个角外扩到 0.48 m，站到桌角外侧半米也能搬桌；
 * - **胶囊**：半径 0.34 m 的胶囊两端是半球，桌面上方那圈球冠又把空气算进来。
 *
 * 桌是圆的、桌面是平的、下面是细立柱 —— 圆柱正好是它的形状（§2.1 清单：星图桌 = 圆柱）。
 *
 * ## 两段怎么摆（全部由 [anchorStageM] 反推，不额外存地板高度）
 *
 * 沙盘锚点是**全息球中心**，它与桌面的关系是恒等式：
 * `桌面高 = 锚点高 − 模型半径 − 悬浮间隙`（见 [StarMapSandbox.CENTER_HEIGHT_M]）。
 * 于是：
 *
 * | 段 | 中心 | 半高 | 半径 |
 * | --- | --- | --- | --- |
 * | 桌面圆盘 | `桌面高 − 半厚` | [STARMAP_TABLE_TOP_HALF_HEIGHT_M] | [StarMapSandbox.TABLE_RADIUS_M] |
 * | 中央立柱 | `(桌面底 + 地面) / 2` | `(桌面底 − 地面) / 2` | [STARMAP_COLUMN_RADIUS_M] |
 *
 * 地面 = 桌面高 − [StarMapSandbox.TABLE_HEIGHT_M]。用反推而不是读宿主的 `floorHeightM`：
 * 玩家把桌子抬高之后，模型是整件跟着锚点走的，读房间地板会让壳留在原地。
 * 立柱退化（桌面被压到地面）时只留桌面圆盘 —— 宁可少一段，不要一段半高为负的壳。
 *
 * @param anchorStageM 沙盘锚点（全息球中心，Stage 米）
 * @return 复合壳（1–2 段圆柱）
 */
fun starMapTableShellOf(anchorStageM: Vec3, up: Vec3 = Vec3.UP): GrabShell {
    val tableTopY =
        anchorStageM.y - (StarMapSandbox.MODEL_RADIUS_M + StarMapSandbox.HOLOGRAM_FLOAT_GAP_M)
    val floorY = tableTopY - StarMapSandbox.TABLE_HEIGHT_M
    val diskCenterY = tableTopY - STARMAP_TABLE_TOP_HALF_HEIGHT_M
    val columnTopY = tableTopY - STARMAP_TABLE_TOP_HALF_HEIGHT_M * 2f
    val columnHalfHeightM = max((columnTopY - floorY) * 0.5f, 0f)

    val disk =
        GrabShell.Cylinder(
            centerM = anchorStageM + up * (diskCenterY - anchorStageM.y),
            axisM = up,
            halfHeightM = STARMAP_TABLE_TOP_HALF_HEIGHT_M,
            radiusM = StarMapSandbox.TABLE_RADIUS_M,
        )
    if (columnHalfHeightM <= 0f) return GrabShell.Compound(listOf(disk))
    val columnCenterY = (columnTopY + floorY) * 0.5f
    val column =
        GrabShell.Cylinder(
            centerM = anchorStageM + up * (columnCenterY - anchorStageM.y),
            axisM = up,
            halfHeightM = columnHalfHeightM,
            radiusM = STARMAP_COLUMN_RADIUS_M,
        )
    return GrabShell.Compound(listOf(disk, column))
}

/**
 * 桌面圆盘半厚（米）：桌面本体约 10 cm 厚的一半。
 *
 * 用来把"贴到桌面这一层"与"悬在桌面上方"分开：再厚就会把上方空间算进抓握区。
 */
const val STARMAP_TABLE_TOP_HALF_HEIGHT_M: Float = 0.05f

/**
 * 中央立柱半径（米）：取自 `starmap/hologram_table_v2.glb` 的径向切片。
 *
 * 量测（`tools/asset/measure_grab_assets.py`）：立柱段原始半径 ≈ 0.090 m，
 * 引擎把模型按 `0.34 / 0.411 ≈ 0.827` 缩小 ⇒ ≈ 0.074 m。取 0.08 m 把装饰环那一圈也包进来
 * （宁可立柱粗 6 mm，不要"捏着立柱却判不到"）。
 */
const val STARMAP_COLUMN_RADIUS_M: Float = 0.08f
