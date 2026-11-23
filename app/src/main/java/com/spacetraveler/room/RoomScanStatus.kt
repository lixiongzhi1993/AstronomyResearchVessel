package com.spacetraveler.room

/**
 * 房间扫描的**四态**（缺口 #3）。
 *
 * ## 为什么要有这四个态
 *
 * 旧实现只有一个"还没扫到"的隐含状态：`PortholeEditorHost.state == null` 时平板就显示
 * 「正在扫描房间…」。一旦扫描失败（没权限 / 房间没有墙 / 墙放不下窗），这个"正在"
 * 就永远停在那里 —— 玩家看不出"是还在扫"还是"扫完了但这个房间用不了"，
 * 也没有任何重试入口。
 *
 * 四个态各有自己的可观察行为：
 *
 * | 态 | 玩家看到 | 能做 |
 * | --- | --- | --- |
 * | [SCANNING] | 「正在扫描房间…」 | 等 |
 * | [READY] | 舷窗编辑界面 | 编辑 |
 * | [NO_WALL] | 「没有找到可用的墙面」+ 理由 | 重新扫描 / 用演示房间 |
 * | [NO_PERMISSION] | 「缺少空间数据权限」+ 理由 | 重新扫描 / 用演示房间 |
 *
 * 纯数据 + 纯判定，不碰 SDK：适配层把"为什么失败"翻成 [detail] 文本，
 * JVM 单测可以逐条钉住"什么输入落到哪个态"。
 */
enum class RoomScanPhase {
    /** 正在扫（网格 / 平面 / 权限都还没结论）。 */
    SCANNING,

    /** 扫到了能装窗的墙，编辑器可以建了。 */
    READY,

    /** 扫完了，但没有可承载舷窗的墙（或墙太矮 / 太窄放不下窗）。 */
    NO_WALL,

    /** 空间数据运行时权限没拿到，网格与平面都停在 PAUSED。 */
    NO_PERMISSION,
}

/**
 * 一次房间扫描的状态快照。
 *
 * @param phase 四态之一
 * @param wallCount 扫到的墙面数（[RoomScanPhase.SCANNING] 时为 0）。用于把
 *   「一面墙都没有」和「有 7 面墙但放不下窗」区分开 —— 这两件事的修法完全不同
 * @param source 数据来源标识（`mesh://…` / `sense://…` / `demo://…` / `none://…`），只进日志与
 *   `room status` 读数，方便判定"这次用的是真房间还是演示房间"
 * @param detail 给玩家看的一句话理由；[RoomScanPhase.READY] 时为空
 */
data class RoomScanStatus(
    val phase: RoomScanPhase,
    val wallCount: Int = 0,
    val source: String = "",
    val detail: String = "",
) {
    /** 扫到了可承载的墙：编辑器可以建、平板显示编辑界面。 */
    val isReady: Boolean
        get() = phase == RoomScanPhase.READY

    /**
     * 是否该给玩家「重新扫描 / 使用演示房间」两个出口。
     *
     * 只给失败态：扫描中给按钮会让人重复点击（每次都要多等一轮 10–16 s），
     * 就绪态则是"问题已经解决"，不给恢复入口。
     */
    val offersRecovery: Boolean
        get() = phase == RoomScanPhase.NO_WALL || phase == RoomScanPhase.NO_PERMISSION

    /** `room status` 的一行读数。 */
    fun readout(): String =
        "相位=${phase.name} 墙=$wallCount 来源=${source.ifEmpty { "?" }}" +
            if (detail.isEmpty()) "" else " 理由=$detail"

    companion object {

        /** 刚开始扫（或重试刚开始）。 */
        val SCANNING: RoomScanStatus = RoomScanStatus(RoomScanPhase.SCANNING)

        /**
         * 由一份扫描数据判定状态。
         *
         * 只判"有没有**能承载**的墙（[hostWalls]）"：门 / 窗语义与超过 45° 的坡面不算墙
         * （缺口 #32），只剩它们时应该进无墙态、给恢复出口，而不是 READY 之后一脸空白。
         * **能不能装下窗**仍由 `PortholeEditorHost.sync()` 用真实窗尺寸判，
         * 那时会再用 [noHostableWall] 覆写一次。
         *
         * @param scan 扫描结果
         */
        fun of(scan: RoomScan): RoomScanStatus {
            val hosts = scan.hostWalls()
            return when {
                scan.walls.isEmpty() -> noWall(scan, "扫描完成，但没有找到任何墙面")
                hosts.isEmpty() ->
                    noWall(
                        scan,
                        "扫到 ${scan.walls.size} 面墙，但没有一面能装舷窗（门 / 窗 / 坡面不算墙）",
                    )
                else ->
                    RoomScanStatus(
                        phase = RoomScanPhase.READY,
                        wallCount = hosts.size,
                        source = scan.source,
                    )
            }
        }

        /** 没有可用墙（含"有墙但放不下窗"）：[detail] 写清是哪种。 */
        fun noWall(scan: RoomScan, detail: String): RoomScanStatus =
            RoomScanStatus(
                phase = RoomScanPhase.NO_WALL,
                wallCount = scan.walls.size,
                source = scan.source,
                detail = detail,
            )

        /** 有墙，但没有一面放得下这么宽的窗。 */
        fun noHostableWall(scan: RoomScan, windowWidthM: Float, windowHeightM: Float): RoomScanStatus =
            noWall(
                scan,
                "扫到 ${scan.hostWalls().size} 面墙，但没有一面放得下 " +
                    "${windowWidthM}x${windowHeightM} m 的窗",
            )

        /** 权限没拿到：网格与平面检测都不会出数据，重试有意义（玩家可能刚点了允许）。 */
        fun denied(detail: String): RoomScanStatus =
            RoomScanStatus(
                phase = RoomScanPhase.NO_PERMISSION,
                source = DENIED_SOURCE,
                detail = detail,
            )

        /** 权限被拒时的来源标识（与旧实现的 `none://spatial-data-denied` 同一个值）。 */
        const val DENIED_SOURCE: String = "none://spatial-data-denied"
    }
}

/**
 * 一次扫描的**完整产出**：状态 + 成功时的几何。
 *
 * 为什么不让 `loadRoomScan` 只返回 [RoomScan]：失败时返回 `null` 会丢掉"为什么失败"
 * （无权限 vs 无墙），上层只能猜；而返回空 `RoomScan` 又会把"无权限"伪装成"没墙"。
 * 两个字段分开，调用方不可能拿错。
 *
 * @param status 四态状态
 * @param scan 扫描几何；[RoomScanPhase.NO_PERMISSION] 时为 `null`（连环境数据都没有），
 *   [RoomScanPhase.NO_WALL] 时可能非空（有水平面没墙的情形要留给读数用）
 */
data class RoomScanOutcome(val status: RoomScanStatus, val scan: RoomScan?) {

    companion object {
        /** 扫到了可承载的墙。 */
        fun ready(scan: RoomScan): RoomScanOutcome =
            RoomScanOutcome(status = RoomScanStatus.of(scan), scan = scan)

        /** 扫完了但没有墙：保留 [scan] 供读数（水平面 / 来源），上层不会拿它建场景。 */
        fun noWall(scan: RoomScan): RoomScanOutcome =
            RoomScanOutcome(status = RoomScanStatus.noWall(scan, "扫描完成，但没有找到任何墙面"), scan = scan)

        /** 权限被拒：没有几何可给。 */
        fun denied(detail: String): RoomScanOutcome =
            RoomScanOutcome(status = RoomScanStatus.denied(detail), scan = null)
    }
}
