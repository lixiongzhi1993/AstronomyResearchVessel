package com.spacetraveler.tablet.flight

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.spacetraveler.design.TabletColors
import com.spacetraveler.flight.ThrottleLever
import com.spacetraveler.flight.ThrottleTier

/**
 * 推力杆旁边的**行程色带**：把"哪一段是后退 / 行程 / 越界"直接画出来。
 *
 * ## 为什么要有它
 *
 * 滑块本身只是一根灰轨道 —— 玩家看不出"往上推多少算满"，也看不出正中是零速。
 * 四段分区是需求里的硬语义（降档 / 后退 / 行程 / 越界），不可能靠说明文字记住，
 * 所以必须在杆旁边常驻一条带子。
 *
 * ## 坐标约定
 *
 * 与 [AxisSlider] 的纵向约定一致：**0 在底、1 在顶**。
 * 屏幕坐标的 y 向下，所以画每段时要先算"顶边 y"再占高度。
 *
 * @param tier 当前档位（跃迁档没有后退区，色带要跟着变）
 * @param modifier 尺寸；宽度建议 6–10 dp
 */
@Composable
fun ThrottleZoneRail(tier: ThrottleTier, modifier: Modifier = Modifier) {
    val hasReverse = ThrottleLever.hasReverseSpeed(tier)
    val travelStart = ThrottleLever.travelStartPosition(tier)

    Canvas(modifier = modifier) {
        /** 把"行程比例区间"画成一条竖带；`from`/`to` 都是 0..1 的杆位。 */
        fun band(from: Float, to: Float, color: Color) {
            val top = size.height * (1f - to.coerceIn(0f, 1f))
            val bottom = size.height * (1f - from.coerceIn(0f, 1f))
            val height = (bottom - top).coerceAtLeast(1f)
            drawRect(color = color, topLeft = Offset(0f, top), size = Size(size.width, height))
        }

        // 降档档位：最底下那一条，永远存在（亚光速下它是"后退尽头"）
        band(0f, ThrottleLever.DOWNSHIFT_ZONE_END, TabletColors.warning.copy(alpha = 0.55f))
        if (hasReverse) {
            // 后退区：只有亚光速 / 超巡有真实后退速度
            band(
                ThrottleLever.DOWNSHIFT_ZONE_END,
                ThrottleLever.ZERO_SPEED_POSITION,
                TabletColors.stateEditing.copy(alpha = 0.45f),
            )
        }
        // 前进行程：本档主力区间
        band(travelStart, ThrottleLever.TRAVEL_ZONE_END, TabletColors.accent.copy(alpha = 0.55f))
        // 越界档：最上面一小段，升档就是从这里触发
        band(ThrottleLever.TRAVEL_ZONE_END, 1f, TabletColors.stateConfirmed.copy(alpha = 0.75f))

        // 零速刻线：正中那道白线，一眼看出"停在这儿"
        val zeroY = size.height * (1f - ThrottleLever.ZERO_SPEED_POSITION)
        if (hasReverse) {
            drawRect(
                color = Color.White.copy(alpha = 0.85f),
                topLeft = Offset(0f, zeroY - 1f),
                size = Size(size.width, 2f),
            )
        }
    }
}
