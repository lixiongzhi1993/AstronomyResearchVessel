package com.spacetraveler.window.pages

import com.spacetraveler.room.RoomScanPhase
import com.spacetraveler.room.RoomScanStatus

/**
 * 过渡页上一个按钮要做的事。
 *
 * 只表示**语义**（重扫 / 进演示房间），不表示画法：按钮的长相仍由 `TabletButton` 决定，
 * 这样这个枚举可以脱离 Compose 单测。
 */
enum class ScanGateAction {
    /** 让房间扫描重来一次（清掉失败态，回到 [RoomScanPhase.SCANNING]）。 */
    RETRY_SCAN,

    /** 进入程序生成的演示房间（不读不写舷窗存档）。 */
    USE_DEMO_ROOM,
}

/**
 * 房间扫描过渡页的全部文案与出口。
 *
 * @property title 一行标题（大字）
 * @property subtitle 两行以内的说明：为什么停在这里、接下来能做什么
 * @property actions 可点的出口，按展示顺序排列；空表示这一态没有出口（只能等）
 */
data class ScanGateCopy(
    val title: String,
    val subtitle: String,
    val actions: List<ScanGateAction>,
)

/**
 * 把扫描四态翻成过渡页文案与出口（纯函数，JVM 可测）。
 *
 * ## 为什么只给失败态出口
 *
 * - [RoomScanPhase.SCANNING]：扫描自带超时（权限等待 10 s、网格/平面等待有限），
 *   必然收敛到某个结论，所以这里只显示"正在扫描"而不给按钮 —— 给了反而让人以为卡住了。
 * - [RoomScanPhase.READY]：正常路径上编辑器已经建好、根本走不到过渡页；
 *   留一行防御文案，不提供出口（此时重扫只会打断已经在跑的编辑器）。
 * - [RoomScanPhase.NO_WALL] / [RoomScanPhase.NO_PERMISSION]：扫描**已经结束**在失败态，
 *   必须给「重新扫描」与「使用演示房间」两条路，否则玩家没有任何自救手段。
 *
 * @param status 当前扫描状态
 * @return 标题、说明与出口列表
 */
fun scanGateCopy(status: RoomScanStatus): ScanGateCopy {
    val recovery = listOf(ScanGateAction.RETRY_SCAN, ScanGateAction.USE_DEMO_ROOM)
    return when (status.phase) {
        RoomScanPhase.SCANNING ->
            ScanGateCopy(
                title = "正在扫描房间…",
                subtitle = "墙面就绪后会自动出现编辑界面",
                actions = emptyList(),
            )
        RoomScanPhase.NO_PERMISSION ->
            ScanGateCopy(
                title = "缺少空间数据权限",
                subtitle =
                    status.detail.ifEmpty { "没有权限时网格与平面检测都不会出数据" } +
                        "。允许「空间数据」权限后点重新扫描；开发期也可用 `room retry`。",
                actions = recovery,
            )
        RoomScanPhase.NO_WALL ->
            ScanGateCopy(
                title = "没有找到可用的墙面",
                subtitle =
                    status.detail.ifEmpty { "扫描完成，但没有墙能装下舷窗" } +
                        "。可以重新扫描，或先用演示房间看编辑界面。",
                actions = recovery,
            )
        RoomScanPhase.READY ->
            ScanGateCopy(
                title = "房间已就绪",
                subtitle = "编辑界面正在建…",
                actions = emptyList(),
            )
    }
}
