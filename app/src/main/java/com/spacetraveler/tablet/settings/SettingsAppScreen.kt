package com.spacetraveler.tablet.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletHairline
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletNavBar
import com.spacetraveler.navsphere.NavSphereSpec
import com.spacetraveler.settings.FoveationSettings
import com.spacetraveler.settings.GAZE_HALF_ANGLE_MAX_DEG
import com.spacetraveler.settings.GAZE_HALF_ANGLE_MIN_DEG
import com.spacetraveler.settings.GAZE_HALF_ANGLE_STEP_DEG
import com.spacetraveler.settings.NavSphereSettings
import com.spacetraveler.settings.SkyQualitySettings
import com.spacetraveler.tablet.ui.logPanelSize
import com.spacetraveler.universe.SkyPanoramaQuality

/**
 * 系统设置页（齿轮图标）。
 *
 * ## 三组设置
 *
 * 1. **星空贴图**：4K 默认 / 8K 备选；
 * 2. **导航球**：球半径、飞船标定物是否显示；
 * 3. **分级渲染**：注视分区开关与注视区半角（ADR-0017 Phase 4）。
 *
 * 不把还没实现的项目先摆上来 —— 空白开关会让人以为"点了没反应"
 * （与主屏"更多"占位的处理同理）。
 *
 * ## 三种状态必须同时可见（星空组）
 *
 * 切 8K 要解码 134 MB 的贴图，耗时以秒计，而且可能失败（内存不足 / GPU 拒绝注册）。
 * 所以界面显示三件事：
 * 1. 选中的是哪一档（勾）；
 * 2. 已经生效的是哪一档；
 * 3. 失败时的原因（红字），否则玩家只会看到"选了 8K 画面还是 4K"。
 *
 * @param settings 画质设置（唯一写者在这个对象里）
 * @param navSphere 导航球设置（半径 / 标定物可见性）
 * @param foveation 分级渲染设置（注视分区开关 / 注视区半角）
 * @param onBack 返回主屏
 */
@Composable
fun SettingsAppScreen(
    settings: SkyQualitySettings,
    navSphere: NavSphereSettings,
    foveation: FoveationSettings,
    onBack: () -> Unit,
) {
    Column(
        modifier =
            Modifier.fillMaxSize()
                .logPanelSize("设置")
                .background(TabletColors.appBackground)
                .padding(horizontal = TabletMetrics.pagePadding, vertical = 8.dp),
    ) {
        TabletNavBar(
            title = "设置",
            onBack = onBack,
            trailing = settings.appliedQuality?.title ?: "未生效",
        )
        Spacer(modifier = Modifier.height(6.dp))

        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        ) {
            SettingsGroup(title = "导航球") {
                StepperRow(
                    title = "球半径",
                    value = navSphere.radiusLabel(),
                    onMinus = { navSphere.nudgeRadius(-1) },
                    onPlus = { navSphere.nudgeRadius(1) },
                )
                TabletHairline()
                ToggleRow(
                    title = "飞船标定物",
                    value = if (navSphere.anchorVisible) "显示" else "隐藏",
                    checked = navSphere.anchorVisible,
                    onClick = { navSphere.setAnchorVisible(!navSphere.anchorVisible) },
                )
                TabletHairline()
                TargetVisibleRangeRow(navSphere)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text =
                    "半径可调，球面上的线条按「角宽」画，所以变半径不会让线变粗变细" +
                        "（${"%.1f".format(NavSphereSpec.MIN_RADIUS_M)}–" +
                        "${"%.1f".format(NavSphereSpec.MAX_RADIUS_M)} m，每档 " +
                        "${"%.1f".format(NavSphereSpec.RADIUS_STEP_M)} m）。",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    "标定物显示时才可用握持键抓住它移动 / 旋转 —— 那样改的是飞船的位姿（重新标定）。" +
                        "隐藏后导航球照常显示，但模型不可抓。",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    "目标可见范围：目标离船头小于这个半角时，导航球上只画光点、不再画指向箭头" +
                        "（那时它已经在准星附近，一眼能看到）。按住滑块时准星周围会出现同心圆预览，" +
                        "松开即隐藏。",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup(title = "分级渲染") {
                ToggleRow(
                    title = "注视分区",
                    value = if (foveation.gazePartitionEnabled) "开" else "关",
                    checked = foveation.gazePartitionEnabled,
                    onClick = {
                        foveation.setGazePartitionEnabled(!foveation.gazePartitionEnabled)
                    },
                )
                TabletHairline()
                StepperRow(
                    title = "注视区半角",
                    value = foveation.gazeHalfAngleLabel(),
                    onMinus = { foveation.nudgeGazeHalfAngleDeg(-1) },
                    onPlus = { foveation.nudgeGazeHalfAngleDeg(1) },
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    "注视分区：看着的那扇窗用全效果（A 档），注视区之外、视野之内的窗降成 B 档" +
                        "（星尘重烘从 40 Hz 降到 10 Hz），转过头看不见的窗直接停渲染（C 档）。" +
                        "关闭时视野内的窗一律全效果。",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    "半角 ${"%.1f".format(GAZE_HALF_ANGLE_MIN_DEG)}–" +
                        "${"%.1f".format(GAZE_HALF_ANGLE_MAX_DEG)}°，每档 " +
                        "${"%.1f".format(GAZE_HALF_ANGLE_STEP_DEG)}°（全角 = 2 倍半角）。" +
                        "调大 = 更多窗算「看着」，调小更容易看到降档效果。",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.height(8.dp))

            SettingsGroup(title = "星空贴图") {
                SkyPanoramaQuality.entries.forEach { quality ->
                    SkyQualityRow(
                        quality = quality,
                        selected = settings.quality == quality,
                        applied = settings.appliedQuality == quality,
                        onClick = { settings.select(quality) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            StatusLine(settings)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text =
                    "8K 贴图约 134 MB 显存，只建议在真机上使用；" +
                        "模拟器可用内存不足时可能直接退出，属于预期行为。",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        }
    }
}

/**
 * 一行"标题 + − 数值 +"的步进行（半径这类连续量用）。
 *
 * 为什么用步进而不是滑块：面板上的滑块要"按住 - 拖动"，而这里的量需要**精确到 0.1 m**
 * 并且要能被射线 / 注视点中（KB C13：模拟器没有精确指向）。按钮点一下走一档，
 * 读数与吸附值始终一致，验起来也简单（点三次看到 2.30 m）。
 *
 * @param title 行标题
 * @param value 右侧当前值（已格式化）
 * @param onMinus 减一档
 * @param onPlus 加一档
 */
@Composable
private fun StepperRow(
    title: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowHeight)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
        Spacer(modifier = Modifier.weight(1f))
        StepperButton(label = "−", onClick = onMinus)
        Text(
            modifier = Modifier.width(64.dp),
            text = value,
            fontSize = TabletMetrics.rowValue,
            color = TabletColors.textSecondary,
            textAlign = TextAlign.Center,
        )
        StepperButton(label = "+", onClick = onPlus)
    }
}

/**
 * 步进按钮：24×24 dp 的可点方块。
 *
 * 尺寸偏小是刻意的：它在行内，做大了会让"半径"那一行的读数被挤到边缘。
 * 可点区域另加 4 dp 内边距（视觉 24 dp、命中 32 dp）。
 */
@Composable
private fun StepperButton(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier =
            Modifier.size(32.dp)
                .clip(shape)
                .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape)
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, fontSize = TabletMetrics.rowValue, color = TabletColors.accent)
    }
}

/**
 * "目标可见范围"那一行：标题 + 当前值，下面一条滑条。
 *
 * 为什么单独占一个两行块而不是复用 [StepperRow]：这个量要拖（110 档），
 * 用 − / + 连点 30 次才能从 15° 走到 60°，玩家根本不会去调。
 *
 * @param navSphere 导航球设置（读写都走它，与调试指令同一条路径）
 */
@Composable
private fun TargetVisibleRangeRow(navSphere: NavSphereSettings) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .padding(horizontal = TabletMetrics.cardPadding, vertical = 2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(TabletMetrics.rowHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "目标可见范围",
                fontSize = TabletMetrics.rowTitle,
                color = TabletColors.textPrimary,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = navSphere.targetVisibleHalfAngleLabel(),
                fontSize = TabletMetrics.rowValue,
                color = TabletColors.textSecondary,
            )
        }
        SettingSlider(
            value = navSphere.targetVisibleHalfAngleDegrees,
            valueRange =
                NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES..
                    NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MAX_DEGREES,
            step = NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_STEP_DEGREES,
            onValueChange = { navSphere.setTargetVisibleHalfAngle(it) },
            onDragStateChange = { navSphere.setTargetVisiblePreview(it) },
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "${"%.1f".format(NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES)}°",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${"%.1f".format(NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MAX_DEGREES)}°",
                fontSize = TabletMetrics.caption,
                color = TabletColors.textTertiary,
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
    }
}

/**
 * 一行开关（显示 / 隐藏这类二元设置）。
 *
 * 用"✓ 在右侧"而不是系统的 Switch：与星空画质那组的勾选语言一致，
 * 同一个页面里出现两种"选中"的表示法会让人以为它们语义不同。
 *
 * @param title 行标题
 * @param value 右侧当前值说明
 * @param checked 是否打开
 * @param onClick 点整行切换
 */
@Composable
private fun ToggleRow(
    title: String,
    value: String,
    checked: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowHeight)
                .clickable(onClick = onClick)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
        Spacer(modifier = Modifier.weight(1f))
        Text(text = value, fontSize = TabletMetrics.rowValue, color = TabletColors.textSecondary)
        Spacer(modifier = Modifier.width(8.dp))
        Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (checked) {
                Text(text = "✓", fontSize = TabletMetrics.titlePage, color = TabletColors.accent)
            }
        }
    }
}

/**
 * 分组卡片：标题 + 若干行，行之间用发丝线分隔。
 *
 * @param title 分组标题（左对齐的小标题）
 * @param content 行内容
 */
@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = title, fontSize = TabletMetrics.caption, color = TabletColors.textSecondary)
        Spacer(modifier = Modifier.height(6.dp))
        val shape = RoundedCornerShape(TabletMetrics.cardCorner)
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .clip(shape)
                    .background(TabletColors.surface)
                    .border(width = 1.dp, color = TabletColors.cardStroke, shape = shape),
            content = content,
        )
    }
}

/**
 * 一档画质的选择行。
 *
 * 高度 64 dp 而不是 48 dp：每档都有一句代价说明，两行文字塞进 48 dp 会被裁掉。
 *
 * @param quality 这一档的规格
 * @param selected 玩家选中了这一档
 * @param applied GPU 上已经是这一档
 * @param onClick 选中它
 */
@Composable
private fun SkyQualityRow(
    quality: SkyPanoramaQuality,
    selected: Boolean,
    applied: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(TabletMetrics.rowTallHeight)
                .clickable(onClick = onClick)
                .padding(horizontal = TabletMetrics.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = quality.title, fontSize = TabletMetrics.rowTitle, color = TabletColors.textPrimary)
                if (applied) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "使用中", fontSize = TabletMetrics.caption, color = TabletColors.success)
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = quality.detail, fontSize = TabletMetrics.caption, color = TabletColors.textTertiary)
        }
        // 勾选标记：用文字而不是图层，面板上画圆环的成本不值得（且更容易画歪）
        Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Text(text = "✓", fontSize = TabletMetrics.titlePage, color = TabletColors.accent)
            }
        }
    }
}

/**
 * 状态行：当前生效哪一档 / 正在切换 / 失败原因。
 *
 * @param settings 画质设置
 */
@Composable
private fun StatusLine(settings: SkyQualitySettings) {
    val applied = settings.appliedQuality
    val failure = settings.failureMessage
    val pending = applied != settings.quality
    val (text, color) =
        when {
            failure != null -> "切换失败：$failure" to TabletColors.danger
            pending -> "正在切换…（${settings.quality.widthPixels} 像素宽）" to TabletColors.warning
            applied != null -> "已生效：${applied.title}" to TabletColors.success
            else -> "等待首次加载" to TabletColors.textSecondary
        }
    Text(text = text, fontSize = TabletMetrics.caption, color = color)
}
