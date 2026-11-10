package com.spacetraveler.window.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletNavBar
import com.spacetraveler.window.editing.PortholeEditorState

/**
 * 六个页面共用的排版零件：页面骨架、预览块、带标签滑块、空状态卡片。
 *
 * 为什么集中在一个文件：这些东西与"哪一页"无关，散进各页会出现
 * 六份不一致的间距与滚动写法。
 */

/**
 * 页面骨架：**固定**的顶部导航栏 + **可滚动**的内容区。
 *
 * ## 为什么内容区必须能滚
 *
 * 面板只有 760 × 520 dp，一页放不下时 Compose 不会报错，而是把超出部分直接裁掉。
 * 实测「形状与尺寸」页的固定内容加起来约 470–510 dp，可用高度只有约 470 dp
 * （520 − 上下 8 − 导航栏 36 − 间距 6），底部两颗动作按钮会被裁出可视区 ——
 * 表现为"按钮消失了"，比排版挤一点难查得多。滚动是这里唯一不会静默丢内容的选择。
 *
 * ## 为什么页面里的 `Spacer(weight(1f))` 要换成固定间距
 *
 * 可滚动列的高度约束是无穷大，带 weight 的子项拿不到剩余空间（Compose 在这种情形
 * 下按 0 处理），"把页脚顶到底部"的写法因此失效。所有页面统一改成固定间距，
 * 页脚紧跟内容 —— 这也更接近 iOS 设置页的排版。
 *
 * @param title 导航栏中间的标题
 * @param backLabel 返回按钮上的文字
 * @param onBack 返回上一级
 * @param trailing 导航栏右侧的次要信息
 * @param content 页面内容
 */
@Composable
internal fun PortholeScaffold(
    title: String,
    backLabel: String,
    onBack: () -> Unit,
    trailing: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(TabletColors.appBackground)
                .padding(horizontal = TabletMetrics.pagePadding, vertical = 8.dp),
    ) {
        TabletNavBar(title = title, onBack = onBack, backLabel = backLabel, trailing = trailing)
        Spacer(modifier = Modifier.height(6.dp))
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 4.dp),
            content = content,
        )
    }
}

/**
 * 大预览块：深色玻璃底 + 轮廓。
 *
 * @param state 编辑器状态（取当前轮廓与边框样式）
 * @param heightDp 预览高度（dp）；各页按 0.85 缩放后给 112，保证不挤掉下面的控件
 */
@Composable
internal fun PreviewPanel(state: PortholeEditorState, heightDp: Int) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .height(heightDp.dp)
                .clip(shape)
                .background(
                    Brush.verticalGradient(listOf(Color(0xFF101B2B), Color(0xFF070C14))),
                )
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape)
                .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        PortholeSilhouettePreview(
            outline = state.previewOutline,
            bandWidthM = state.currentStyle.thickness.bandWidthM,
            frameColor = state.currentStyle.color.uiColor(),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * 带标签的滑块：左标题、中滑块、右数值。
 *
 * @param label 左侧标题
 * @param valueText 右侧数值文字（已格式化，例如「26 cm」）
 * @param fraction 归一化值 0..1（区间映射由调用方用 [toFraction] / [fromFraction] 做）
 * @param onValueChange 拖动回调，参数同样是 0..1
 */
@Composable
internal fun LabeledSlider(
    label: String,
    valueText: String,
    fraction: Float,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(34.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            modifier = Modifier.width(30.dp),
            text = label,
            fontSize = TabletMetrics.rowTitle,
            color = TabletColors.textSecondary,
        )
        // 只喂 0..1 的归一化值：SDK `Slider` 是否支持 valueRange 未核实，
        // 区间映射放在调用方，换组件时不用改参数语义。
        Slider(
            modifier = Modifier.weight(1f).height(30.dp),
            value = fraction.coerceIn(0f, 1f),
            onValueChange = onValueChange,
        )
        Box(modifier = Modifier.width(48.dp), contentAlignment = Alignment.CenterEnd) {
            Text(text = valueText, fontSize = TabletMetrics.rowValue, color = TabletColors.textPrimary)
        }
    }
}

/**
 * 空状态卡片：标题 + 一句去哪儿做。
 *
 * @param title 空状态标题（例如「还没有舷窗」）
 * @param hint 引导文字（去哪个页面做什么）
 */
@Composable
internal fun EmptyStateCard(title: String, hint: String) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .height(94.dp)
                .clip(shape)
                .background(TabletColors.surface)
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = title, fontSize = TabletMetrics.rowTitle, color = TabletColors.textSecondary)
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = hint, fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        }
    }
}
