package com.spacetraveler.starmap.adapter

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.starmap.StarMapScale
import com.spacetraveler.design.detectPanelDrag
import com.spacetraveler.readout.ReadoutTexts

/**
 * 星图桌**自带斜屏**上的那块触摸面板：星图的全部手动操作都在这里。
 *
 * ## 控件与需求的对应
 *
 * | 需求 | 控件 |
 * | --- | --- |
 * | 放大 / 缩小 | 左侧「＋ / －」按钮（锁定后禁用） |
 * | 移动星图 | 左下平移盘拖拽（跟手：往哪拖，画面往哪走；锁定后禁用） |
 * | 「模拟鼠标旋转星图」 | 右侧旋转轮拖拽（左右 = 方位，上下 = 俯仰） |
 * | 锁定 / 取消锁定 | 「锁定 / 解锁」按钮（锁定后星图不能缩放 / 平移 / 定位 / 复位，只能旋转） |
 * | 定位飞船 | 「定位」按钮（未锁定时可用） |
 * | 一键复位 | 「复位」按钮（回到可观测宇宙 + 微波背景壳） |
 *
 * 所有"能不能点"都问 [StarMapSandboxHost]（最终由 `StarMapControls` 判定），
 * 面板不自己攒一套规则 —— 两套规则必然漂移。
 *
 * ## 为什么版式是"紧凑"的（不要按平板尺寸改回去）
 *
 * 面板物理尺寸由**模型斜屏的真实大小**定死：斜屏 0.239 × 0.114 m（世界尺度），
 * 按 1 dp = 0.8 mm 换算只有 **296 × 140 dp**。原版版式要 218 dp 高，会溢出斜屏
 * 上沿 6 cm、压到全息球上。所以这里把标题/状态压成一行、平移盘缩到
 * [PAN_PAD_DP]、按钮高度用本文件的 [COMPACT_BUTTON_HEIGHT]（不改
 * `TabletMetrics.buttonHeight`，那是平板的规格）。
 *
 * @param host 星图组合根（状态与动作都在它那儿）
 */
@Composable
fun StarMapTabletPanel(host: StarMapSandboxHost) {
    val controls = host.controls
    // 面板在 `attachments` 作用域里单独组合，拿不到平板那份 `LocalContext`；
    // 语言由组合根写进 `host.panelTexts`（state），读它即可在切语言时重组。
    val texts = host.panelTexts
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TabletColors.appBackground)
            .padding(horizontal = 6.dp, vertical = 5.dp),
    ) {
        // 标题与锁定状态同一行：省下 12 dp，正是"面板塞进斜屏"的关键
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = texts.starMapPanelTitle, fontSize = TabletMetrics.caption, color = TabletColors.textPrimary)
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = texts.starMapLockState(controls.isLocked),
                fontSize = TabletMetrics.caption,
                color = if (controls.isLocked) TabletColors.success else TabletColors.stateConfirmed,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(modifier = Modifier.width(PAN_PAD_DP.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PanelButton("＋", enabled = controls.canZoom && host.catalogReady) { host.zoomIn() }
                    PanelButton("－", enabled = controls.canZoom && host.catalogReady) { host.zoomOut() }
                }
                PanPad(host, enabled = controls.canPan && host.catalogReady, texts = texts)
            }
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OrbitPad(host, hint = texts.starMapOrbitHint)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PanelButton(
                        text = texts.starMapLockAction(controls.isLocked),
                        enabled = host.catalogReady && (controls.isLocked || host.canLock()),
                        emphasis = !controls.isLocked,
                    ) { host.toggleLock() }
                    PanelButton(texts.starMapLocate, enabled = host.canLocateShip()) { host.locateShip() }
                    PanelButton(texts.starMapReset, enabled = host.canReset()) { host.resetMap() }
                }
                Text(
                    text = texts.starMapMessage(host.status),
                    fontSize = TabletMetrics.caption,
                    color = TabletColors.textTertiary,
                )
            }
        }
    }
}

/**
 * 通用按钮（面板里没有 Material 主题，自己画一个）。
 *
 * @param text 标题
 * @param enabled 是否可点（不可点时颜色压暗，且点击无效）
 * @param emphasis 强调色（锁定按钮未锁定时用）
 * @param onClick 点击回调
 */
@Composable
private fun PanelButton(
    text: String,
    enabled: Boolean,
    emphasis: Boolean = false,
    onClick: () -> Unit,
) {
    val background =
        when {
            !enabled -> TabletColors.surface
            emphasis -> TabletColors.accent
            else -> TabletColors.surfaceElevated
        }
    val labelColor = if (enabled) TabletColors.textPrimary else TabletColors.textTertiary
    Box(
        modifier = Modifier
            .height(COMPACT_BUTTON_HEIGHT)
            .clip(RoundedCornerShape(TabletMetrics.buttonCorner))
            .background(background)
            .border(1.dp, TabletColors.hairline, RoundedCornerShape(TabletMetrics.buttonCorner))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, fontSize = TabletMetrics.buttonLabel, color = labelColor)
    }
}

/**
 * 平移盘：往哪拖，画面往哪走（跟手）。
 *
 * @param enabled 锁定目标后为 false：不吞拖拽、盘面写「已锁定」。
 *   规则真值在 `StarMapControls.pan`（那里也会拒绝），这里只是不让玩家白拖。
 * @param texts 当前语言的文案（盘面提示用）
 */
@Composable
private fun PanPad(host: StarMapSandboxHost, enabled: Boolean, texts: ReadoutTexts) {
    var lastPosition by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = Modifier
            .size(PAN_PAD_DP.dp)
            .clip(RoundedCornerShape(TabletMetrics.cardCorner))
            .background(TabletColors.spaceInside)
            .border(1.dp, TabletColors.cardStroke, RoundedCornerShape(TabletMetrics.cardCorner))
            .pointerInput(host, enabled) {
                if (!enabled) return@pointerInput
                detectPanelDrag(
                    onStart = { lastPosition = it },
                    onMove = { position ->
                        val dx = position.x - lastPosition.x
                        val dy = position.y - lastPosition.y
                        lastPosition = position
                        // 拖右 → 内容往右滑 → 焦点往左：所以右方向位移取负
                        host.panBy(
                            rightM = -dx * PAN_METERS_PER_PIXEL,
                            upM = dy * PAN_METERS_PER_PIXEL,
                            forwardM = 0.0,
                        )
                    },
                    onEnd = {},
                    onCancel = {},
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        // 十字准线：给"往哪拖"一个几何参照
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(PAN_CROSS_LENGTH_DP.dp)
                .background(TabletColors.hairline),
        )
        Box(
            modifier = Modifier
                .width(PAN_CROSS_LENGTH_DP.dp)
                .height(1.dp)
                .background(TabletColors.hairline),
        )
        Text(
            text = if (enabled) texts.starMapPadIdle else texts.starMapPadBlocked,
            fontSize = TabletMetrics.caption,
            color = TabletColors.textTertiary,
        )
    }
}

/**
 * 旋转轮：左右拖 = 方位角，上下拖 = 俯仰角（模拟鼠标绕星图转）。
 *
 * @param hint 轮面上的提示语（当前语言；中文 `拖拽旋转星图`）
 */
@Composable
private fun OrbitPad(host: StarMapSandboxHost, hint: String) {
    var lastPosition by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(ORBIT_PAD_DP.dp)
            .clip(CircleShape)
            .background(TabletColors.spaceInside)
            .border(1.dp, TabletColors.cardStroke, CircleShape)
            .pointerInput(host) {
                detectPanelDrag(
                    onStart = { lastPosition = it },
                    onMove = { position ->
                        val dx = position.x - lastPosition.x
                        val dy = position.y - lastPosition.y
                        lastPosition = position
                        host.orbitBy(
                            deltaYawRadians = dx * ORBIT_RADIANS_PER_PIXEL,
                            deltaPitchRadians = dy * ORBIT_RADIANS_PER_PIXEL,
                        )
                    },
                    onEnd = {},
                    onCancel = {},
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = hint,
            fontSize = TabletMetrics.caption,
            color = TabletColors.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 平移盘边长（dp）。
 *
 * 面板总高只有 140 dp（模型斜屏 0.114 m），留给平移盘的就这么多：
 * 140 − 缩略标题行 − 按钮行 − 间距 = 76 dp ≈ 6.1 cm。再小手指按不住。
 */
private const val PAN_PAD_DP = 76

/** 旋转轮高度（dp）：横向铺满右列，竖向 44 dp ≈ 3.5 cm，够拖出 33° 方位。 */
private const val ORBIT_PAD_DP = 44

/** 本面板自己的按钮高度（dp）。36 dp 是平板规格，塞不进斜屏。 */
private val COMPACT_BUTTON_HEIGHT = 26.dp

/** 平移盘里十字准线的长度（dp）：留出边距，不顶到盘边。 */
private const val PAN_CROSS_LENGTH_DP = 48

/**
 * 平移盘一个像素对应多少沙盘米。
 *
 * 面板 1 px = 0.8 mm（平台常数）；这里再乘 0.25，让"拖过整个盘面"约等于
 * 沙盘半径的四分之一（0.05 m @ 76 dp 盘面）：拖动方向容易控制，又不会一碰就飞出模型边界。
 * 视半径越小，同样的米数在宇宙里跨的距离越小 —— 缩放后手感自动变细，这是对的。
 */
private const val PAN_METERS_PER_PIXEL = 0.0008 * 0.25

/**
 * 旋转轮一个像素对应多少弧度。
 *
 * 0.006 rad/px ≈ 拖过 200 px（整块面板宽度的一半）转 69°，
 * 目视大约是"把星图翻过去"的手感；再大就变成甩。
 */
private const val ORBIT_RADIANS_PER_PIXEL = 0.006
