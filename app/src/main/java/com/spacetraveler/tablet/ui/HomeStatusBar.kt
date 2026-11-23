package com.spacetraveler.tablet.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.R
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.platform.DeviceStatus
import com.spacetraveler.platform.WIFI_SIGNAL_LEVELS

/**
 * 主屏顶部状态条（参照 iPadOS）：左边是位置身份，右边是 **真实的 WiFi 信号与电量**。
 *
 * ## 两个图标的数据来源
 *
 * [DeviceStatus] 由 `platform/DeviceStatusMonitor` 从 Android 平台读出来
 * （电池广播 + `ConnectivityManager`），装配层 `TabletShell` 订阅后传进来。
 * 面板本身不碰任何平台 API —— 因此这里可以直接在预览 / 测试里喂假数据。
 *
 * ## 为什么还是没有时钟
 *
 * 面板只在状态变化时重组，写一个"当前时间"会停在面板打开的那一刻，变成看得见的 bug。
 * 电量与信号都是**事件驱动**的（广播 / 回调），会自己更新，不会过期。
 *
 * @param status 当前设备状态；字段为 `null` / 0 时画空状态（不撒谎）
 */
@Composable
internal fun HomeStatusBar(status: DeviceStatus) {
    Row(
        modifier = Modifier.fillMaxWidth().height(TabletMetrics.statusBarHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Text(
            text = tabletString(R.string.home_status_deck),
            fontSize = TabletMetrics.statusBar,
            fontWeight = FontWeight(500),
            color = TabletColors.textSecondary,
        )
        Spacer(modifier = Modifier.weight(1f))
        // 百分比用文字写出来：状态条上的电池只有 ~8 dp 高，光靠填充宽度读不出准数
        Text(
            text = status.batteryPercent?.let { "$it%" } ?: "--",
            fontSize = TabletMetrics.statusBar,
            color = TabletColors.textSecondary,
        )
        Spacer(modifier = Modifier.size(4.dp))
        DeviceGlyphs(status)
    }
}

/** 一组设备图标（WiFi + 电池）的宽度，见 [drawDeviceGlyphs]。 */
private val GLYPH_ROW_WIDTH = 30.dp

/** 状态条图标的高度：与 [TabletMetrics.statusBarHeight] 相称，不额外撑高状态条。 */
private val GLYPH_ROW_HEIGHT = 9.dp

/**
 * 状态条右侧的两个图标：Wi-Fi 弧线（按格数点亮）+ 电池（按百分比填充）。
 *
 * 全部按画布尺寸的比例画：换面板分辨率时不需要改数值。
 * 电池画成"外壳 + 内填充 + 右侧正极凸点"，填充宽度就是电量百分比 ——
 * 这是唯一一个能在 8 dp 高度里读出"剩多少"的画法。
 *
 * @param status 设备状态
 */
@Composable
private fun DeviceGlyphs(status: DeviceStatus) {
    Canvas(modifier = Modifier.size(GLYPH_ROW_WIDTH, GLYPH_ROW_HEIGHT)) {
        drawWifiGlyph(level = status.wifiSignalLevel)
        drawBatteryGlyph(percent = status.batteryPercent, charging = status.batteryCharging)
    }
}

/**
 * WiFi 图标：4 条向上张开的同心弧，点亮 `level` 条，其余画得很暗。
 *
 * 为什么画暗而不是不画：只画 2 条弧的图标会被读成"另一个符号"，
 * 保留全部弧的轮廓才认得出这是 WiFi，暗弧同时表达"还能更强"。
 *
 * @param level 0..4 格；0 表示未连接（全部弧都暗）
 */
private fun DrawScope.drawWifiGlyph(level: Int) {
    val lit = Color(0xE6FFFFFF)
    val unlit = Color(0x33FFFFFF)
    val stroke = 1.1.dp.toPx()
    // 圆心落在画布左下角，四条弧从下往上张成扇形
    val center = Offset(6.dp.toPx(), size.height)
    listOf(1.9f, 3.1f, 4.3f, 5.5f).forEachIndexed { index, radiusDp ->
        // index 0 是最内圈那条（最低的一档），格数 >= index+1 才点亮
        val radius = radiusDp.dp.toPx()
        drawArc(
            color = if (level >= index + 1) lit else unlit,
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = stroke),
        )
    }
    // 圆心那个点：WiFi 图标整体的一部分，始终点亮（否则断网时整个图标看起来是空的）
    drawCircle(
        color = if (level > 0) lit else unlit,
        radius = 0.9.dp.toPx(),
        center = Offset(center.x, center.y - 0.5.dp.toPx()),
    )
}

/**
 * 电池图标：外壳 + 内填充 + 正极凸点。
 *
 * 颜色语义：充电中 → 绿（[TabletColors.success]）；≤20% → 橙（[TabletColors.warning]）；
 * 其余 → 白。填充宽度按百分比算，最小留 0（0% 时只剩外壳）。
 *
 * @param percent 0..100；`null` 表示还没读到，只画外壳
 * @param charging 是否在充电
 */
private fun DrawScope.drawBatteryGlyph(percent: Int?, charging: Boolean) {
    val outline = Color(0x99FFFFFF)
    val stroke = 1.1.dp.toPx()
    val batteryWidth = 16.dp.toPx()
    val batteryHeight = 8.dp.toPx()
    val nubWidth = 1.2.dp.toPx()
    val nubHeight = batteryHeight * 0.4f
    // 贴着画布右边缘放：凸点向外，不与 WiFi 抢位置
    val left = size.width - batteryWidth - nubWidth - 1.dp.toPx()
    val top = (size.height - batteryHeight) / 2f
    val shellCorner = CornerRadius(2.2.dp.toPx(), 2.2.dp.toPx())

    drawRoundRect(
        color = outline,
        topLeft = Offset(left, top),
        size = Size(batteryWidth, batteryHeight),
        cornerRadius = shellCorner,
        style = Stroke(width = stroke),
    )
    drawRoundRect(
        color = outline,
        topLeft = Offset(left + batteryWidth + 0.6.dp.toPx(), top + (batteryHeight - nubHeight) / 2f),
        size = Size(nubWidth, nubHeight),
        cornerRadius = CornerRadius(0.6.dp.toPx(), 0.6.dp.toPx()),
    )

    if (percent == null) return

    val inset = 1.6.dp.toPx()
    val innerWidth = batteryWidth - inset * 2f
    val innerHeight = batteryHeight - inset * 2f
    val fillWidth = innerWidth * (percent.coerceIn(0, 100) / 100f)
    if (fillWidth <= 0f) return

    val fillColor =
        when {
            charging -> TabletColors.success
            percent <= 20 -> TabletColors.warning
            else -> Color(0xE6FFFFFF)
        }
    drawRoundRect(
        color = fillColor,
        topLeft = Offset(left + inset, top + inset),
        size = Size(fillWidth, innerHeight),
        cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
    )
    if (charging) {
        drawChargingBolt(centerX = left + batteryWidth / 2f, centerY = top + batteryHeight / 2f)
    }
}

/**
 * 充电中叠在电池上的小闪电。
 *
 * 用深色画在填充上（填充是绿的亮色，深色闪电才看得见）；
 * 高度压到电池内高的 80%，8 dp 的图标里再大就会糊成一团。
 */
private fun DrawScope.drawChargingBolt(centerX: Float, centerY: Float) {
    val height = size.height * 0.62f
    val halfHeight = height / 2f
    val width = height * 0.42f
    val path =
        Path().apply {
            moveTo(centerX, centerY - halfHeight)
            lineTo(centerX + width / 2f, centerY - halfHeight)
            lineTo(centerX - width * 0.1f, centerY + height * 0.08f)
            lineTo(centerX + width * 0.45f, centerY + height * 0.08f)
            lineTo(centerX - width * 0.35f, centerY + halfHeight)
            lineTo(centerX - width * 0.05f, centerY - height * 0.06f)
            lineTo(centerX - width / 2f, centerY - height * 0.06f)
            close()
        }
    drawPath(path = path, color = Color(0xFF0B1526))
}
