package com.spacetraveler.window.pages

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Text
import com.spacetraveler.design.TabletButton
import com.spacetraveler.design.TabletButtonStyle
import com.spacetraveler.design.TabletColors
import com.spacetraveler.design.TabletMetrics
import com.spacetraveler.design.TabletNavBar
import com.spacetraveler.design.logPanelSize
import com.spacetraveler.room.RoomScanPhase
import com.spacetraveler.room.RoomScanStatus
import com.spacetraveler.window.editing.PortholeEditorState

/**
 * 舷窗应用的页面装配：分发到六个子页，外加"房间扫描四态"的过渡页。
 *
 * ## 页面清单
 *
 * | 页面 | 回答一个问题 |
 * | --- | --- |
 * | 概览 | 现在在编辑哪扇？五个功能区分别在哪？ |
 * | 形状与尺寸 | 这扇窗是什么形状、多大、转多少度？ |
 * | 边框样式 | 框多粗、什么颜色？ |
 * | 保存与融合 | 现在是哪一档状态、能不能融？ |
 * | 全部舷窗 | 一共有哪些窗？继续编辑哪一扇？ |
 * | 复制真实窗 | 把哪扇真窗复制成可编辑的？ |
 *
 * ## 边界
 *
 * 这里只做「分发 + 把点击转成 [PortholeEditorState] 的动作」。
 * 所有规则（能不能融合、能不能确定、复制会不会被简化）都在状态机与几何层，
 * 界面不重复实现。
 */

/**
 * 舷窗应用主入口。
 *
 * @param state 编辑器状态（唯一数据源）
 * @param page 当前页
 * @param onNavigate 切到另一页
 * @param onBack 返回上一级（由外壳决定是回概览还是回主屏）
 * @param onExitToHome 直接回主屏（概览页的返回）
 */
@Composable
fun PortholeApp(
    state: PortholeEditorState,
    page: PortholePage,
    onNavigate: (PortholePage) -> Unit,
    onBack: () -> Unit,
    onExitToHome: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize().logPanelSize("舷窗-${page.title}")) {
        when (page) {
            PortholePage.OVERVIEW -> PortholeOverviewPage(state, onNavigate, onExitToHome)
            PortholePage.SHAPE -> PortholeShapePage(state, onBack) { onNavigate(PortholePage.POINTS) }
            PortholePage.POINTS -> PointWindowPage(state, onBack)
            PortholePage.FRAME -> PortholeFramePage(state, onBack)
            PortholePage.SAVE -> PortholeSavePage(state, onNavigate, onBack)
            PortholePage.LIST -> PortholeListPage(state, onNavigate, onBack)
            PortholePage.COPY -> PortholeCopyPage(state, onNavigate, onBack)
        }
    }
}

/**
 * 房间扫描四态的过渡页（缺口 #3）：扫描中 / 无墙 / 无权限各有自己的文案与出口。
 *
 * ## 为什么不再是一个「正在扫描房间…」
 *
 * 旧版只有扫描中一种画面：扫描失败（权限被拒 / 房间没扫 / 墙放不下窗）时编辑器永远不会建，
 * 玩家看到的就是永久「正在扫描房间…」，既分不清"还在扫"还是"扫完了但用不了"，
 * 也没有任何重试入口。
 *
 * | 态 | 标题 | 出口 |
 * | --- | --- | --- |
 * | [RoomScanPhase.SCANNING] | 正在扫描房间… | 无（扫描自带超时，不会无限等） |
 * | [RoomScanPhase.NO_WALL] | 没有找到可用的墙面 | 重新扫描 / 使用演示房间 |
 * | [RoomScanPhase.NO_PERMISSION] | 缺少空间数据权限 | 重新扫描 / 使用演示房间 |
 *
 * @param status 当前扫描状态（四态）
 * @param onRetry 点「重新扫描」
 * @param onUseDemoRoom 点「使用演示房间」
 * @param onExitToHome 回主屏
 */
@Composable
fun PortholeScanGate(
    status: RoomScanStatus,
    onRetry: () -> Unit,
    onUseDemoRoom: () -> Unit,
    onExitToHome: () -> Unit,
) {
    // 文案与出口由纯函数给出（[scanGateCopy]），这里只负责画与把点击接回去。
    val copy = scanGateCopy(status)
    val title = copy.title
    val subtitle = copy.subtitle
    Box(modifier = Modifier.fillMaxSize().background(TabletColors.appBackground)) {
        Column(
            modifier =
                Modifier.fillMaxSize()
                    .padding(horizontal = TabletMetrics.pagePadding, vertical = 10.dp),
        ) {
            TabletNavBar(title = "舷窗", onBack = onExitToHome, backLabel = "主屏")
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = title,
                        fontSize = TabletMetrics.titlePage,
                        fontWeight = FontWeight(600),
                        color = TabletColors.textPrimary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = subtitle,
                        fontSize = TabletMetrics.caption,
                        color = TabletColors.textTertiary,
                    )
                    if (copy.actions.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            copy.actions.forEach { action ->
                                when (action) {
                                    ScanGateAction.RETRY_SCAN ->
                                        TabletButton(
                                            label = "重新扫描",
                                            style = TabletButtonStyle.PROMINENT,
                                            onClick = onRetry,
                                        )
                                    ScanGateAction.USE_DEMO_ROOM ->
                                        TabletButton(label = "使用演示房间", onClick = onUseDemoRoom)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "演示房间是程序生成的 6.0 × 5.2 × 2.6 m 房间，不读不写舷窗存档",
                            fontSize = TabletMetrics.caption,
                            color = TabletColors.textTertiary,
                        )
                    }
                }
            }
        }
    }
}
