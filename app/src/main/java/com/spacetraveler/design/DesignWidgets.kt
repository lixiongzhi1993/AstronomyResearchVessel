package com.spacetraveler.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text

/**
 * 平板设计语言复用的基础控件（导航栏 / 分组卡片 / 设置行 / 按钮 / 发丝线）。
 *
 * ## 为什么在 `design/` 而不是 `tablet/`
 *
 * 平板外壳与"平板上运行的应用页面"共用这套控件。放在 `tablet/` 下会让
 * `window/pages` 反向依赖 `tablet`，形成循环；放在 `design/` 后依赖是单向的。
 *
 * ## 为什么不用 SDK 的 `Button` / `ListItem`
 *
 * 平台设计系统是给 2D 窗口的浅色主题用的，圆角、字重、颜色都跟这里的深色平板不一致；
 * 而"按下反馈"在 SDK 组件上要用它的 `indication`，没核实过能不能在空间面板里工作。
 * 这里只用 Compose 基础件自绘，行为可预测：按下 = 换底色，不依赖任何平台主题。
 */

/**
 * 顶部导航栏：左返回、中标题、右附加文字。
 *
 * 三段用 `Box` 对齐而不是 `Row` + `weight`：标题要**真的居中**，
 * 左右两侧文字长度不同时，`weight` 会把标题挤偏（iOS 的导航栏就是绝对居中）。
 *
 * @param title 页面标题
 * @param onBack 点返回时执行；`null` 表示这一页没有返回（主屏）
 * @param backLabel 返回按钮上的文字，默认「返回」
 * @param trailing 右侧的次要文字（例如「共 5 扇」），可为 null
 */
@Composable
fun TabletNavBar(
    title: String,
    onBack: (() -> Unit)?,
    backLabel: String = "返回",
    trailing: String? = null,
) {
    Box(
        modifier = Modifier.fillMaxWidth().height(TabletMetrics.navBarHeight),
        contentAlignment = Alignment.Center,
    ) {
        if (onBack != null) {
            // 可点区域做成胶囊，比一个光秃秃的「‹」好点中（面板上手指/射线都不精确）
            Row(
                modifier =
                    Modifier.align(Alignment.CenterStart)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onBack)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "‹", fontSize = TabletMetrics.navBackGlyph, color = TabletColors.accent)
                Spacer(modifier = Modifier.width(2.dp))
                Text(text = backLabel, fontSize = TabletMetrics.buttonLabel, color = TabletColors.accent)
            }
        }
        Text(
            text = title,
            fontSize = TabletMetrics.titlePage,
            fontWeight = FontWeight(600),
            color = TabletColors.textPrimary,
        )
        if (trailing != null) {
            Text(
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp),
                text = trailing,
                fontSize = TabletMetrics.rowValue,
                color = TabletColors.textSecondary,
            )
        }
    }
}

/**
 * 分组卡片：把若干设置行装进一个圆角块（iOS 的 inset grouped list）。
 *
 * @param content 行；行之间由调用方自己插 [TabletHairline]（不是每行都有分隔线，
 *   例如最后一行下面不需要）
 */
@Composable
fun TabletGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(TabletMetrics.cardCorner)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(TabletColors.surface)
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape),
        content = content,
    )
}

/**
 * 一行设置项：左标题、右当前值、可选箭头。
 *
 * @param title 行标题
 * @param value 右侧的当前值（灰色）；`null` 表示不显示
 * @param onClick 点击动作；`null` 表示这一行只是展示，不给点击反馈
 * @param showChevron 是否画「›」（有下一级页面时才画，否则会骗玩家去点）
 */
@Composable
fun TabletSettingsRow(
    title: String,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = onClick != null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val background =
        when {
            onClick == null -> Color.Transparent
            pressed -> TabletColors.surfacePressed
            else -> Color.Transparent
        }
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowHeight)
                .background(background)
                .let { base ->
                    if (onClick == null) base
                    else base.clickable(interactionSource = interaction, onClick = onClick)
                }
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
        Spacer(modifier = Modifier.weight(1f))
        if (value != null) {
            Text(
                text = value,
                fontSize = TabletMetrics.rowValue,
                color = TabletColors.textSecondary,
            )
        }
        if (showChevron) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = "›", fontSize = TabletMetrics.navChevron, color = TabletColors.textTertiary)
        }
    }
}

/** 分组卡片里的分隔线：左右留出 14 dp 缩进（与行文字对齐）。 */
@Composable
fun TabletHairline() {
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .padding(start = TabletMetrics.cardPadding, end = TabletMetrics.cardPadding)
                .height(1.dp)
                .background(TabletColors.hairline),
    )
}

/**
 * 平板上的按钮。
 *
 * 三种形态，语义不同，不要混用：
 * - [TabletButtonStyle.PROMINENT]：这一页的主要动作（新建、融合保存）；
 * - [TabletButtonStyle.SECONDARY]：次要动作（叠加、取消确定）；
 * - [TabletButtonStyle.DESTRUCTIVE]：会丢数据的动作（取消保存）。
 *
 * @param label 按钮文字
 * @param style 形态
 * @param enabled 是否可点；不可点时整块变暗且不响应，**不隐藏按钮**
 *   （隐藏会让玩家以为"功能不存在"，变暗才说明"条件没满足"）
 */
@Composable
fun TabletButton(
    label: String,
    style: TabletButtonStyle = TabletButtonStyle.SECONDARY,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(TabletMetrics.buttonCorner)

    val background =
        when (style) {
            TabletButtonStyle.PROMINENT ->
                when {
                    !enabled -> TabletColors.surfaceElevated
                    pressed -> TabletColors.accentPressed
                    else -> TabletColors.accent
                }
            TabletButtonStyle.SECONDARY ->
                when {
                    !enabled -> TabletColors.surface
                    pressed -> TabletColors.surfacePressed
                    else -> TabletColors.surfaceElevated
                }
            TabletButtonStyle.DESTRUCTIVE ->
                when {
                    !enabled -> TabletColors.surface
                    pressed -> TabletColors.surfacePressed
                    else -> TabletColors.surfaceElevated
                }
        }
    val labelColor =
        when {
            !enabled -> TabletColors.textTertiary
            style == TabletButtonStyle.PROMINENT -> TabletColors.textPrimary
            style == TabletButtonStyle.DESTRUCTIVE -> TabletColors.danger
            else -> TabletColors.textPrimary
        }

    Box(
        modifier =
            modifier
                .height(TabletMetrics.buttonHeight)
                .clip(shape)
                .background(background)
                .border(
                    width = 1.dp,
                    color = if (enabled) TabletColors.cardStroke else Color.Transparent,
                    shape = shape,
                )
                .clickable(
                    enabled = enabled,
                    interactionSource = interaction,
                    onClick = onClick,
                )
                .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, fontSize = TabletMetrics.buttonLabel, color = labelColor)
    }
}

/** 按钮形态，见 [TabletButton]。 */
enum class TabletButtonStyle {
    /** 主要动作，填充系统蓝。 */
    PROMINENT,

    /** 次要动作，浅色块。 */
    SECONDARY,

    /** 会丢数据的动作，文字为红色。 */
    DESTRUCTIVE,
}

/**
 * 小圆点 + 文字的状态徽标（如「● 编辑中」）。
 *
 * @param text 徽标文字
 * @param color 圆点与文字的颜色（由状态决定）
 */
@Composable
fun TabletStatusBadge(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(7.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Text(text = text, fontSize = TabletMetrics.caption, color = color)
    }
}

/**
 * 页脚说明文字，页面最下方一行（不参与布局弹簧，永远贴着底部）。
 *
 * @param text 说明文字（一句话讲清这一页的规则或代价，不要把按钮行为写在这里）
 * @param color 文字颜色；默认三级文字色，需要强调某条警告时由调用方传强调色
 */
@Composable
fun TabletFooterNote(text: String, color: Color = TabletColors.textTertiary) {
    Text(text = text, fontSize = TabletMetrics.caption, color = color)
}
