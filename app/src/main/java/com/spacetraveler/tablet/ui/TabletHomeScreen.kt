package com.spacetraveler.tablet.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.spacetraveler.design.TabletButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.logPanelSize
import com.spacetraveler.platform.DeviceStatus
import com.spacetraveler.R
import kotlin.random.Random

/**
 * 平板主屏（参照 iPadOS 桌面）：壁纸 + 顶部状态条 + 应用图标网格。
 *
 * ## 布局为什么是"网格"而不是列表
 *
 * 桌面与"应用列表"的区别只有两点：**图标是格子里的固定大小图标**、**格子之间没有行卡片**。
 * 所以这里既没有大标题，也没有"应用"分组标题和页脚说明 —— 那三样都会把界面读成列表。
 * 图标尺寸固定在 [TabletMetrics.iconSize]，格子变宽不会让图标变大。
 *
 * ## 为什么主屏上不放小组件卡片
 *
 * 主屏只表达"装了什么应用"。桌面上任何一块比图标大的常驻面板都会被读成"应用的第二个入口"，
 * 与图标重复；而且它盖住壁纸，桌面就变成了列表。要展示舷窗状态，进应用看。
 * （2026-10-31 按反馈删掉了原先左上角的 2×2 舷窗卡片。）
 *
 * 内置应用和已安装的 [shortcuts] 共用布局，管理权限由各自的安装源决定。
 *
 * @param apps 已安装的应用
 * @param appBadges 图标右上角角标文字（按应用 id 取，没有就不画）
 * @param onOpenApp 点图标
 * @param deviceStatus 顶部状态条显示的电量与 WiFi 信号（由装配层从平台读出来）
 */
@Composable
internal fun TabletHomeScreen(
    apps: List<TabletAppId>,
    appBadges: Map<TabletAppId, String>,
    onOpenApp: (TabletAppId) -> Unit,
    deviceStatus: DeviceStatus,
    shortcuts: List<HomeTile> = emptyList(),
    status: @Composable () -> Unit = {},
) {
    Box(
        modifier =
            Modifier.fillMaxSize()
                .logPanelSize("主屏")
                .background(
                    Brush.verticalGradient(
                        listOf(
                            TabletColors.wallpaperTop,
                            TabletColors.wallpaperGlow.copy(alpha = 0.35f),
                            TabletColors.wallpaperBottom,
                        ),
                    ),
                ),
    ) {
        // 壁纸：深空 + 星点 + 行星弧（程序化生成，见 `drawHomeWallpaper`）。
        // 用固定种子：每次进入主屏都是同一张图，不闪。
        Canvas(modifier = Modifier.fillMaxSize()) { drawHomeWallpaper() }

        Column(
            modifier =
                Modifier.fillMaxSize()
                    .padding(
                        start = TabletMetrics.pagePadding,
                        end = TabletMetrics.pagePadding,
                        top = 8.dp,
                        bottom = TabletMetrics.pagePadding,
                    ),
        ) {
            HomeStatusBar(deviceStatus)
            Spacer(modifier = Modifier.height(12.dp))
            val system = apps.map { app ->
                HomeTile("system/$app", tabletString(app.titleRes), glyphOf(app), appBadges[app]) { onOpenApp(app) }
            }
            HomeGrid(system + shortcuts)
            status()
        }
    }
}

/**
 * 主屏上的一个图标位。
 *
 * 用数据描述而不是直接内联 `AppIconTile`：网格要按行列切分（自动换行、补齐空位），
 * 先把它们排成列表再切块，比在布局里写两层 `if` 清楚。
 *
 * @param title 图标下与导航栏上的名字
 * @param glyph 图标图案（美术素材到位后由 `image` 取代）
 * @param badge 右上角角标，`null` 不画
 * @param enabled `false` 表示该位尚未实现（变暗、不响应点击）
 * @param onClick 点图标执行
 */
internal class HomeTile(
    val id: String,
    val title: String,
    val glyph: AppGlyph,
    val badge: String? = null,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** 应用 → 占位图案。新增应用时补一条（美术素材到位后这里就只剩兜底）。 */
private fun glyphOf(app: TabletAppId): AppGlyph =
    when (app) {
        TabletAppId.PORTHOLE -> AppGlyph.Porthole
        TabletAppId.FLIGHT -> AppGlyph.Helm
        TabletAppId.NAVIGATION -> AppGlyph.Compass
        TabletAppId.SETTINGS -> AppGlyph.Gear
        TabletAppId.MEDIA -> AppGlyph.Media
        TabletAppId.MUSICBOX -> AppGlyph.MusicBox
        TabletAppId.STORE -> AppGlyph.Store
        TabletAppId.HELP -> AppGlyph.Help
    }

/** 所有图标共用同一组六列网格。只在超过三行时提供翻页。 */
@Composable
private fun HomeGrid(tiles: List<HomeTile>) {
    val columns = TabletMetrics.homeGridColumns
    var requested by remember { mutableIntStateOf(0) }
    val page = homePage(tiles, columns, requested)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(TabletMetrics.homeRowGap),
    ) {
        page.items.chunked(columns).forEach { row -> TileRow(row, columns, TabletMetrics.iconCellGap) }
        if (page.last > 0) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                TabletButton(tabletString(R.string.win_prev), enabled = page.index > 0) { requested = page.index - 1 }
                com.spacetraveler.windows.ui.ProgramText("${page.index + 1} / ${page.last + 1}")
                TabletButton(tabletString(R.string.win_next), enabled = page.index < page.last) { requested = page.index + 1 }
            }
        }
    }
}

/**
 * 一行图标：等宽平分，不足一行时右侧补空位（保持列对齐）。
 *
 * @param tiles 这一行要画的图标（可以少于 [columns]）
 * @param columns 这一行的列数（决定补齐几个空位）
 * @param gap 列间距
 */
@Composable
private fun TileRow(tiles: List<HomeTile>, columns: Int, gap: Dp) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        tiles.forEach { tile ->
            key(tile.id) {
                AppIconTile(
                    modifier = Modifier.weight(1f),
                    title = tile.title,
                    glyph = tile.glyph,
                    badge = tile.badge,
                    enabled = tile.enabled,
                    onClick = tile.onClick,
                )
            }
        }
        repeat((columns - tiles.size).coerceAtLeast(0)) { Spacer(modifier = Modifier.weight(1f)) }
    }
}

/**
 * 主屏壁纸：**程序化画的深空照片**（不是纯色 + 几个点，那样看起来像"没加载出来"）。
 *
 * 六层，从远到近：
 * 1. 竖直线性渐变：深蓝 → 紫蓝 → 近黑；
 * 2. 银河带：沿左上 → 右下的斜向光带（一串柔光叠出来的，中段最宽）；
 * 3. 四团不同色的星云柔光（蓝 / 紫 / 青 / 深蓝）；
 * 4. 右下角一颗行星的弧面：受光面 + 大气边缘 + 外发光；
 * 5. 星点（固定种子）：亮星带淡晕和四射光芒；
 * 6. 暗角：四周压暗，视线收到中间。
 *
 * 为什么全程序化：项目不许引入来源不明的贴图（见 asset-sourcing 规则第 1 档），
 * 而这张图只在重组时画一次（约 40 次 draw 调用），比加载一张 2 MB 位图便宜得多。
 *
 * 星点只铺上半部分（`y` 乘 0.66）：下半部分是行星的弧面，星点压在那里会显脏；
 * 图标区（右上与下方）靠暗角压暗，保证白字图标名的对比度。
 */
private fun DrawScope.drawHomeWallpaper() {
    val width = size.width
    val height = size.height

    // 1) 底色：中段抬到偏紫蓝，上方星云才有层次
    drawRect(
        brush =
            Brush.verticalGradient(
                0.00f to Color(0xFF0A1830),
                0.34f to Color(0xFF17234C),
                0.66f to Color(0xFF0B1224),
                1.00f to TabletColors.wallpaperBottom,
            ),
        size = size,
    )

    // 2) 银河带：纯径向渐变做不出斜带，用一串同心柔光沿对角线叠出来
    val bandStartX = -0.08f * width
    val bandStartY = 0.00f * height
    val bandEndX = 1.08f * width
    val bandEndY = 0.86f * height
    for (index in 0..9) {
        val progress = index / 9f
        val centerX = bandStartX + (bandEndX - bandStartX) * progress
        val centerY = bandStartY + (bandEndY - bandStartY) * progress
        // 中段最宽：|progress−0.5| 越小半径越大，带子才有"肚皮"
        val bandRadius = width * (0.30f - 0.16f * kotlin.math.abs(progress - 0.5f) * 2f)
        drawCircle(
            brush =
                Brush.radialGradient(
                    colors = listOf(Color(0x2E93BEEC), Color(0x00000000)),
                    center = Offset(centerX, centerY),
                    radius = bandRadius,
                ),
            radius = bandRadius,
            center = Offset(centerX, centerY),
        )
    }

    // 3) 四团星云柔光：错开位置，避免"正中间一坨高光"
    drawBloom(Offset(0.16f * width, 0.08f * height), 0.66f * width, Color(0x553FA0F0))
    drawBloom(Offset(0.86f * width, 0.30f * height), 0.58f * width, Color(0x4AB55CE0))
    drawBloom(Offset(0.52f * width, 0.56f * height), 0.46f * width, Color(0x3333D6C8))
    drawBloom(Offset(0.02f * width, 0.70f * height), 0.40f * width, Color(0x2E2F6FB5))

    // 4) 行星：右下角露出大半个弧面
    val planetCenter = Offset(1.02f * width, 1.04f * height)
    val planetRadius = 0.52f * width
    // 受光方向从左上来：高光圆心相对行星圆心往左上偏，暗部自然落到右下
    drawCircle(
        brush =
            Brush.radialGradient(
                colorStops =
                    arrayOf(
                        0.00f to Color(0xFF8FB4DC),
                        0.35f to Color(0xFF3B5883),
                        0.72f to Color(0xFF132039),
                        1.00f to Color(0xFF080D17),
                    ),
                center =
                    Offset(
                        planetCenter.x - 0.42f * planetRadius,
                        planetCenter.y - 0.42f * planetRadius,
                    ),
                radius = 1.35f * planetRadius,
            ),
        radius = planetRadius,
        center = planetCenter,
    )
    // 外发光：宽而暗的一圈，让行星"嵌"在星云里，而不是贴上去
    drawCircle(
        color = Color(0x2E7FC0FF),
        radius = planetRadius + 0.012f * width,
        center = planetCenter,
        style = Stroke(width = 0.024f * width),
    )
    // 大气边缘：细亮线
    drawCircle(
        color = Color(0x998FD2FF),
        radius = planetRadius,
        center = planetCenter,
        style = Stroke(width = 1.6f),
    )

    // 5) 星点：亮星带淡晕 + 十字光芒（两条细线比再叠一个圆便宜）
    HOME_STARFIELD.forEach { star ->
        val center = Offset(star.x * width, star.y * height * 0.66f)
        val starRadius = star.radiusDp.dp.toPx()
        drawCircle(
            color = Color.White.copy(alpha = star.alpha),
            radius = starRadius,
            center = center,
        )
        if (star.radiusDp > 1.05f) {
            drawCircle(color = Color(0x3DFFFFFF), radius = starRadius * 2.8f, center = center)
            val spikeLength = starRadius * 4.5f
            val spikeStroke = 0.6f.dp.toPx()
            drawLine(
                color = Color(0x66FFFFFF),
                start = Offset(center.x - spikeLength, center.y),
                end = Offset(center.x + spikeLength, center.y),
                strokeWidth = spikeStroke,
            )
            drawLine(
                color = Color(0x66FFFFFF),
                start = Offset(center.x, center.y - spikeLength),
                end = Offset(center.x, center.y + spikeLength),
                strokeWidth = spikeStroke,
            )
        }
    }

    // 6) 暗角：四周压暗，视线收进中间，同时保证图标名的对比度
    drawRect(
        brush =
            Brush.radialGradient(
                colors = listOf(Color(0x00000000), Color(0x66000000)),
                center = Offset(0.5f * width, 0.46f * height),
                radius = 0.78f * width,
            ),
        size = size,
    )
}

/**
 * 一团星云柔光：中心色 → 全透明的径向渐变。
 *
 * 用铺满整块画布的方式画（而不是 `drawCircle`），光晕才能溢出画面边缘，
 * 不会在四角留下可见的硬圆边。
 *
 * @param center 光晕中心（像素）
 * @param radius 光晕半径（像素，衰减到全透明的距离）
 * @param color 中心色（含 alpha）
 */
private fun DrawScope.drawBloom(center: Offset, radius: Float, color: Color) {
    drawRect(
        brush =
            Brush.radialGradient(
                colors = listOf(color, Color(0x00000000)),
                center = center,
                radius = radius,
            ),
        size = size,
    )
}

/** 一颗主屏星点的归一化位置（0..1）与外观。 */
private data class HomeStar(
    val x: Float,
    val y: Float,
    val radiusDp: Float,
    val alpha: Float,
)

/**
 * 固定种子的星点表：同一版本每次进入主屏星图完全一致（换种子会让壁纸"变脸"）。
 *
 * 数量与亮度分布：120 颗里约 1/5 是亮星（半径 > 1.05 dp，会额外画晕和十字光芒），
 * 其余是背景细砂。整体比最初版本更亮（alpha 上限 0.55），因为反馈壁纸"不够强"。
 */
private val HOME_STARFIELD: List<HomeStar> =
    run {
        val random = Random(20261031)
        List(120) {
            HomeStar(
                x = random.nextFloat(),
                y = random.nextFloat(),
                // 2 次方让大星稀少：均匀分布会让亮星多到像噪点
                radiusDp = 0.4f + random.nextFloat() * random.nextFloat() * 1.5f,
                alpha = 0.12f + random.nextFloat() * 0.43f,
            )
        }
    }
