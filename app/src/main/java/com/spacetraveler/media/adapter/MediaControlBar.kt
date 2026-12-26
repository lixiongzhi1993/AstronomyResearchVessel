package com.spacetraveler.media.adapter

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletColors
import com.spacetraveler.media.MediaPlaybackPhase
import com.spacetraveler.media.MediaProjection
import com.spacetraveler.media.MediaSessionSnapshot

/**
 * 显示屏下方的**播放器控制条**。
 *
 * ## 为什么要自己画这一条
 *
 * 平台的 `Toolbar` 是"窗口容器底部那条系统风格工具条"，它排布的是系统控件；本项目需要的
 * 六个动作（播放 / 进度 / 音量 / 投影 / 隐藏 / 关闭）在平台设计库里没有现成组合件，
 * 而且播放态是**由 `MediaPlayer` 回调驱动**的（不是普通 Compose 状态）。
 * 所以这里用 foundation 自绘一条：视觉跟平板同一套颜色（`TabletColors`），
 * 交互语义照 PICO 带 UI 的播放器（一个播放/暂停键、一条进度、音量加减、一个投影循环键、
 * 隐藏与关闭各一键）。
 *
 * ## 隐藏 / 关闭是谁做的
 *
 * 这里只**发请求**（`onHide` / `onClose`），真正的动作由页面转给
 * `SpatialNavigator.minimizeWindowContainer` / `closeWindowContainer` ——
 * 也就是系统窗口的"最小化 / 关闭"，不自造一套。
 *
 * @param snapshot 当前播放快照（决定按钮图标与进度）
 * @param onTogglePlay 播放 / 暂停
 * @param onSeek 进度拖动，参数是 0..1 的比例
 * @param onVolumeDelta 音量加减（-10 / +10 个百分点）
 * @param onCycleProjection 投影循环切换
 * @param onToggleImmersive 进入 / 退出沉浸 Stage（只有全景投影可用）
 * @param onHide 隐藏（系统最小化）
 * @param onClose 关闭（系统关闭）
 */
@Composable
fun MediaControlBar(
    snapshot: MediaSessionSnapshot,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit,
    onVolumeDelta: (Int) -> Unit,
    onCycleProjection: () -> Unit,
    onToggleImmersive: () -> Unit,
    onHide: () -> Unit,
    onClose: () -> Unit,
) {
    // 首帧之前（PREPARING / ERROR）只留投影和关闭可用：先在没画面的窗口里点"播放"只会得到疑惑。
    val playEnabled =
        snapshot.phase == MediaPlaybackPhase.PLAYING ||
            snapshot.phase == MediaPlaybackPhase.PAUSED ||
            snapshot.phase == MediaPlaybackPhase.READY ||
            snapshot.phase == MediaPlaybackPhase.ENDED
    val seekEnabled = snapshot.durationMs > 0L && snapshot.phase != MediaPlaybackPhase.ERROR

    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(72.dp)
                .background(TabletColors.surface)
                .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MediaBarButton(
            label = if (snapshot.isPlaying) "暂停" else "播放",
            enabled = playEnabled,
            emphasis = true,
            onClick = onTogglePlay,
        )

        // 进度：点一下跳到该位置，按住横向拖连续 seek。
        MediaProgressTrack(
            modifier = Modifier.weight(1f),
            fraction = snapshot.positionFraction,
            enabled = seekEnabled,
            onSeek = onSeek,
        )

        Text(
            text = "${formatClock(snapshot.positionMs)} / ${formatClock(snapshot.durationMs)}",
            color = TabletColors.textSecondary,
            fontSize = 16.sp,
        )

        MediaBarButton(label = "音量−", enabled = true, onClick = { onVolumeDelta(-10) })
        Text(
            text = "${snapshot.volumePercent}%",
            color = TabletColors.textSecondary,
            fontSize = 16.sp,
            modifier = Modifier.width(52.dp),
        )
        MediaBarButton(label = "音量＋", enabled = true, onClick = { onVolumeDelta(10) })

        MediaBarButton(
            label = "投影 ${snapshot.projection.logName}",
            enabled = true,
            onClick = onCycleProjection,
        )

        // 沉浸开关：只有全景投影才有"球面"可进；平面投影下禁用，避免点了没反应。
        MediaBarButton(
            label = if (snapshot.immersive) "退出沉浸" else "沉浸",
            enabled = snapshot.projection.isPanoramic,
            onClick = onToggleImmersive,
        )

        // 右侧两个：隐藏（保留状态）与关闭（清缓存）。语义见 docs/design/media-player-app.md §3.5。
        MediaBarButton(label = "隐藏", enabled = true, onClick = onHide)
        MediaBarButton(label = "关闭", enabled = true, emphasis = true, onClick = onClose)
    }
}

/**
 * 一格控制按钮：圆角块 + 一行字。
 *
 * 用文字而不是图标：本项目没有图标资源，而"播放/暂停/隐藏/关闭"用两个字比
 * 一个可能画错的符号更容易核对（截图取证时能直接读出当前状态）。
 */
@Composable
private fun MediaBarButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    emphasis: Boolean = false,
) {
    val background =
        when {
            !enabled -> TabletColors.surface
            emphasis -> TabletColors.accent
            else -> TabletColors.surfaceElevated
        }
    val textColor = if (enabled) TabletColors.textPrimary else TabletColors.textTertiary
    Box(
        modifier =
            Modifier.height(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(background)
                .clickable(enabled = enabled) { onClick() }
                .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, color = textColor, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

/** 进度条：已播部分用强调色，未播部分用深色槽。 */
@Composable
private fun MediaProgressTrack(
    modifier: Modifier = Modifier,
    fraction: Float,
    enabled: Boolean,
    onSeek: (Float) -> Unit,
) {
    // 拖动时按手指位置算比例，需要当前像素宽度。
    var trackWidthPx by remember { mutableStateOf(1f) }
    Box(
        modifier =
            modifier
                .height(28.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .semantics {
                    contentDescription = "播放进度"
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    if (enabled) {
                        setProgress { target ->
                            if (!target.isFinite()) return@setProgress false
                            onSeek(target.coerceIn(0f, 1f))
                            true
                        }
                    } else {
                        disabled()
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset -> onSeek(offset.x / trackWidthPx) }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures { change, _ ->
                        onSeek(change.position.x / trackWidthPx)
                    }
                },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(TabletColors.surfacePressed),
        )
        Box(
            modifier =
                Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (enabled) TabletColors.accent else TabletColors.textTertiary),
        )
    }
}

/**
 * 毫秒 → `分:秒`（片长为 0 时显示 `0:00`）。
 *
 * 不显示小时：本项目样例片都是分钟级；真出现一小时以上的片子时这里会给成 `60:00` 这种
 * 可读但不标准的写法，够用且不会溢出布局。
 */
private fun formatClock(milliseconds: Long): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0L) / 1000L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

/** 投影枚举在按钮文案里用到的名字（与领域 [MediaProjection.logName] 同源）。 */
internal fun MediaProjection.barLabel(): String = logName
