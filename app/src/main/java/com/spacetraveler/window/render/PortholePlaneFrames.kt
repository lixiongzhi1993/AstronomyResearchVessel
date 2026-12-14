package com.spacetraveler.window.render

import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import kotlin.math.abs

/**
 * 一扇舷窗**画在哪面墙上**的坐标系：画（`PortholeScene`）与遮挡判定（`PortholeApertures`）
 * 共用这一个函数，两边不允许各算一套。
 *
 * ## 为什么要抽出来
 *
 * 2026-12-03 用户报告"舷窗被附着的墙挡住"，查下来是**两边对同一扇窗的落面判断不一致**：
 * 渲染侧对"找不到记录里的墙面"的窗退回默认面（前墙）并把窗画在那面墙上，
 * 而遮挡侧的挖孔区只看 `record.host`，`host == null` 就整扇跳过 —— 于是墙上明明画着一扇窗，
 * 却没有人在那面墙上挖洞，玻璃被墙的深度整块盖掉。
 *
 * 用户最终给的口径是：**只有吸附在墙上的舷窗才有"防墙壁遮挡"区间**（以边框轮廓为截面、
 * 两侧各 0.5 m 的柱体，见 `room/occlusion/PortholeAperture.kt`）；离墙的窗按普通虚拟物体
 * 被所有物体与房间网格正常遮挡。所以：
 *
 * - 渲染侧对每一扇窗都要能回答"画在哪面墙"（本文件）；
 * - 挖孔侧只对**吸附着**的窗问同一个问题（`PortholeApertures.aperturesOfPortholes`），
 *   保证"画上去的那面墙"与"被挖开的那面墙"永远是同一面。
 *
 * ## 三条规则（渲染侧口径）
 *
 * 1. 贴墙的窗（`host != null`）：用那面墙的坐标系；这次扫描里找不到这面墙时退回 [defaultFrame]。
 * 2. 离墙的窗（`host == null`）：用 [detachedFrames] 给它的"空中坐标系"（多舷窗测试布置用）。
 * 3. 两者都没有：退回 [defaultFrame]。**总会落在一面墙上** —— 没有坐标系就画不出窗。
 *
 * @param record 要落面的舷窗记录
 * @param framesByPlane 平面 id → 平面坐标 ↔ Stage 坐标换算器（本次房间扫描的承载面表）
 * @param detachedFrames 离墙窗 id → 空中坐标系（没有条目时退回 [defaultFrame]）
 * @param defaultFrame 默认面（前墙）的坐标系
 * @return 该扇窗实际被画上去的那面墙的坐标系
 */
fun frameOfPorthole(
    record: PortholeRecord,
    framesByPlane: Map<PlaneId, PlaneFrame>,
    detachedFrames: Map<Long, PlaneFrame>,
    defaultFrame: PlaneFrame,
): PlaneFrame {
    val host = record.host ?: return detachedFrames[record.id] ?: defaultFrame
    return host.spatialFrame ?: framesByPlane[host.planeId] ?: defaultFrame
}

/**
 * 恢复存档时，把**坐标本来就属于前墙**的离墙窗重新吸附回前墙（纯函数）。
 *
 * ## 为什么需要这一步
 *
 * `PortholeRegistryCodec.reconcileHosts` 只用 `planeId` 对齐墙面：房间重扫后量化后的
 * 法线 / 偏移变了，`planeId` 就变了，窗被判成"房间变了 → 悬浮"，而且**这条悬浮状态会被落盘**
 * （`host` 行不写），此后每次启动都恢复成悬浮 ⇒ 渲染侧一直走 `DETACHED_GLASS`
 * （`Portal=未挂`），玩家看到的是玻璃而不是窗外星空（2026-12-05 用户报告的大舷窗）。
 *
 * 渲染侧对离墙窗的处理是"画在默认面（前墙）上"（见 [frameOfPorthole]）。既然它本来
 * 就画在那面墙上，把它吸附回那面墙**不会让窗移动**，也就不会违反
 * "绝不把窗硬吸到另一面墙上" —— 只有轮廓真的落在该面矩形内（含 [FOOTPRINT_OVERFLOW_SLACK_M]
 * 容差，用来吸收房间扫描的层高漂移）的窗才会被吸附；被玩家推出墙外的窗轮廓在外，仍保持悬浮。
 *
 * ## 只处理"前墙坐标"的窗（2026-12-05 实测补的判据）
 *
 * `anchor` / `outline` 是**某一面墙的平面坐标**，换一面墙解释就会整块挪位。
 * 一扇原本挂在**左 / 右 / 后墙**、失配后轮廓又超出那面墙的窗，坐标属于侧墙；
 * 如果只看"轮廓是否落在前墙矩形内"，它会恰好落进前墙并被吸过去 —— 实测出现
 * `按存档墙 0 + 前墙兜底 1`、窗从侧墙跳到前墙（玩家布置"自己跑了"）。
 *
 * 所以本函数只接受两类来源：
 * 1. 存档里**本来就没有墙**（`host == null`）的悬浮窗 —— 渲染时它就用默认面前墙，坐标属于前墙；
 * 2. 存档里那面墙的**宽度与前墙一致**（容差 [slackM]）—— 就是前墙，只是 `planeId` 变了。
 *
 * 侧墙窗（宽度不同）一律不进这个兜底：它要么被 [attachFloatingToStoredWall] 按尺寸找回，
 * 要么保持悬浮（宁可留玻璃，也不挪到另一面墙）。
 *
 * ## 为什么只比宽度
 *
 * 同一间屋所有墙的高度相同（层高），高度没有任何区分力；实测前墙高度会随扫描在
 * 3.21 / 3.40 m 之间变（差 19 cm），用高度匹配反而把真正的前墙窗判成"不是前墙"。
 * 宽度是区分前墙与侧墙的主特征（实测前墙 6.55 m、左墙 4.54 m）。
 *
 * @param beforeReconcile 解码出来、**尚未** reconcile 的记录（用它的 `host` 判来源）
 * @param reconciled 同序的恢复记录（失配的已置 `host = null`）
 * @param frontSurface 这次扫描的前墙（离墙窗被画上去的那一面）
 * @param slackM **宽度匹配**的容差（米）：判定这扇窗的坐标是否属于前墙。
 *   轮廓出墙的允许量固定取 [FOOTPRINT_OVERFLOW_SLACK_M]（要吸收层高漂移，比宽度容差大）。
 * @return 吸附后的记录表；没有任何变化时返回**同一个列表实例**
 * @throws IllegalArgumentException 两个列表长度不一致（调用方配错来源）
 */
fun attachFloatingToFrontWall(
    beforeReconcile: List<PortholeRecord>,
    reconciled: List<PortholeRecord>,
    frontSurface: HostSurface,
    slackM: Float = DEFAULT_WALL_SLACK_M,
): List<PortholeRecord> {
    require(beforeReconcile.size == reconciled.size) {
        "恢复记录必须一一对应：before=${beforeReconcile.size} reconciled=${reconciled.size}"
    }
    if (reconciled.none { it.host == null }) return reconciled
    var changed = false
    val result =
        reconciled.mapIndexed { index, record ->
            if (record.host != null) return@mapIndexed record
            val stored = beforeReconcile[index].host
            // 坐标是否属于前墙：真悬浮窗（无 host 行）或宽度对得上前墙
            if (stored != null && abs(stored.halfWidthM - frontSurface.hostPlane.halfWidthM) > slackM) {
                return@mapIndexed record
            }
            if (!footprintFits(record, frontSurface.hostPlane, FOOTPRINT_SIDE_SLACK_M, FOOTPRINT_OVERFLOW_SLACK_M)) {
                return@mapIndexed record
            }
            changed = true
            record.copy(host = frontSurface.hostPlane)
        }
    return if (changed) result else reconciled
}

/**
 * 一扇被「按存档墙面尺寸找回」的窗，只用于日志（不参与几何）。
 *
 * @param id 舷窗 id
 * @param kind 找回的是哪一个方位（前 / 后 / 左 / 右）
 * @param planeId 本次扫描给这面墙的平面 id
 */
data class WallReattach(val id: Long, val kind: SurfaceKind, val planeId: PlaneId)

/**
 * [attachFloatingToStoredWall] 的结果。
 *
 * @param records 处理后的记录表；没有任何变化时是**同一个列表实例**（便于测试断言）
 * @param reattached 被吸回原墙的窗，逐条打印到日志
 * @param ambiguousIds 存档尺寸同时对上多面墙、因此**没有**吸附的窗 id（保守：保持悬浮）
 */
data class WallReattachResult(
    val records: List<PortholeRecord>,
    val reattached: List<WallReattach>,
    val ambiguousIds: List<Long>,
)

/**
 * 一扇"自动铺的整墙窗"放不进本次墙面时，恢复阶段要丢弃并按当前墙重铺（纯函数）。
 *
 * ## 为什么需要它（2026-12-10 真机，BUG-0279 根因 D）
 *
 * 真机房间只扫到一面 **1.14 × 2.23 m** 的墙，而存档里的自动整墙窗是更早那间房留下的
 * **1.72 × 1.65 m** 轮廓。`attachFloatingToFrontWall` 的判据是"原地吸附"，只要轮廓
 * 超出一厘米就不吸 ⇒ 窗保持悬浮 ⇒ 渲染退回默认面 ⇒ 1.72 m 的窗画在 1.14 m 的墙上、
 * 左右各伸出 29 cm 悬在空中（用户原话「舷窗未贴合墙壁」）。
 *
 * 自动铺的窗**不代表玩家作品**：它的意义就是"这面墙的观察口"，房间变小了就应该跟着重铺。
 * 玩家自己画 / 融合的窗形状不可被程序改写（ADR-0006 D10），所以只处理 `autoInstalled`。
 *
 * ## v1 存档的兜底
 *
 * v1 存档没有 `autoInstalled` 标记（全部读成 `false`）。但"一扇窗放不进**任何**一面墙"
 * 这件事只有一种来源：它原本属于另一间更大房间的同一面墙（玩家画的窗在融合那一刻必然
 * 落在墙上）。所以 v1 且**整份存档只有这一扇窗**时，也按自动窗处理 —— 同时要求
 * `legacyUnmarked = true`（调用方从 `PortholeSnapshot.version` 得来），v2 存档不走这条。
 *
 * ## 判据
 *
 * 同时成立才算：
 * 1. `state == REAL`（虚拟窗还在编辑，不归本函数管）；
 * 2. `host == null`（还挂在墙上的窗不需要重铺）；
 * 3. `autoInstalled`，或"v1 存档 + 整份只有这一扇"；
 * 4. 轮廓（含 [FOOTPRINT_OVERFLOW_SLACK_M] 容差）**放不进本次扫描的任何一面承载面**。
 *
 * @param records 恢复出来的记录（已过 `reconcileHosts`）
 * @param surfaces 本次扫描的全部承载面
 * @param legacyUnmarked 存档是 v1（没有自动窗标记）
 * @return 需要丢弃重铺的窗；空表表示不需要重铺
 */
fun staleAutoWindows(
    records: List<PortholeRecord>,
    surfaces: List<HostSurface>,
    legacyUnmarked: Boolean,
): List<StaleAutoWindow> {
    // 只有**墙**能承载舷窗。地板 / 天花板也算进"放得下"是错的：一块 2.3×2.3 m 的天花板
    // 能容下任何小窗 ⇒ 自动窗永远不会被判定重铺，而 `attachFloatingToFrontWall` 只看前墙
    // ⇒ 窗永久悬浮、渲染退回玻璃（2026-12-10 真机：地板上那 0.79×1.41 m 的碎面与
    // 2.31×2.33 m 的天花板把两扇自动窗都"救"了下来，结果一扇都没挂上墙）。
    val walls = surfaces.filter { it.kind.isWall }
    if (records.isEmpty() || walls.isEmpty()) return emptyList()
    val legacySingle = legacyUnmarked && records.size == 1
    return records
        .filter { record ->
            record.state == PortholeState.REAL &&
                record.host == null &&
                (record.autoInstalled || legacySingle) &&
                walls.none { surface ->
                    footprintFits(record, surface.hostPlane, FOOTPRINT_SIDE_SLACK_M, FOOTPRINT_OVERFLOW_SLACK_M)
                }
        }
        .map { record ->
            val xs = record.outline.map { it.x }
            val ys = record.outline.map { it.y }
            StaleAutoWindow(
                id = record.id,
                widthM = if (xs.isEmpty()) 0f else xs.max() - xs.min(),
                heightM = if (ys.isEmpty()) 0f else ys.max() - ys.min(),
            )
        }
}

/**
 * 一扇"放不进当前房间"的自动整墙窗，只用于日志与状态（不参与几何）。
 *
 * @param id 舷窗 id
 * @param widthM 存档轮廓的宽度（米，仅日志用）
 * @param heightM 存档轮廓的高度（米，仅日志用）
 */
data class StaleAutoWindow(
    val id: Long,
    val widthM: Float,
    val heightM: Float,
)

/**
 * 恢复存档时，把「按平面 id 失配、但存档尺寸仍对得上某一面墙」的窗吸回那面墙（纯函数）。
 *
 * ## 与 [attachFloatingToFrontWall] 的分工
 *
 * 后者只服务**前墙**：离墙窗渲染时本来就画在默认面（前墙）上，所以按前墙矩形吸附
 * 不会挪动它。但**侧墙窗**（左 / 右 / 后）没有这个前提 —— 它的 `anchor` / `outline`
 * 是**原那面侧墙**的平面坐标，用前墙矩形去判会把它错误地挂到前墙上（坐标含义直接变了）。
 *
 * 所以侧墙窗需要另一条证据链：**存档里 `host` 记录的半宽 / 半高**。
 * `reconcileHosts` 按 id 对不上就把 `host` 置空，但**解析出来的原始记录还留着尺寸**；
 * 本次扫描里恰好只有一面墙的尺寸与它一致（容差 [DEFAULT_WALL_SLACK_M]，与
 * `RESTORE_WALL_SLACK_M` 同量级），且轮廓仍落在那面墙矩形内 ⇒ 认定是同一面墙，
 * 把窗挂回去。位置（`anchor` / `outline`）逐点不变。
 *
 * ## 为什么必须"唯一命中"
 *
 * 尺寸相同的两面墙（对称房间的左 / 右墙、被切成同样大的两段前墙）无法用尺寸区分。
 * 这时候**不吸附**比猜一个更安全：猜错等于把玩家的窗挪到别的墙上，比"暂时只剩玻璃"更难解释。
 * 这些窗的 id 进 [WallReattachResult.ambiguousIds]，日志里明说"没有吸附"。
 *
 * ## 没覆盖的
 *
 * - 墙面重扫后**尺寸变化超过容差**的窗仍会保持悬浮（宁可留玻璃，也不按错误证据挂墙）；
 * - 原本就悬浮的窗（存档里没有 `host` 行）不进入本函数，仍由
 *   [attachFloatingToFrontWall] 兜底。
 *
 * @param beforeReconcile 解码出来、**尚未** `PortholeRegistryCodec.reconcileHosts` 的记录（带原 `host` 尺寸）
 * @param reconciled `reconcileHosts` 之后的同序记录（失配的已置 `host = null`）
 * @param surfaces 本次扫描的全部承载面
 * @param sizeSlackM 墙面尺寸匹配容差（米）
 * @throws IllegalArgumentException 两个列表长度不一致（说明调用方把不同来源的记录配错了）
 */
fun attachFloatingToStoredWall(
    beforeReconcile: List<PortholeRecord>,
    reconciled: List<PortholeRecord>,
    surfaces: List<HostSurface>,
    sizeSlackM: Float = DEFAULT_WALL_SLACK_M,
): WallReattachResult {
    require(beforeReconcile.size == reconciled.size) {
        "恢复记录必须一一对应：before=${beforeReconcile.size} reconciled=${reconciled.size}"
    }
    if (surfaces.isEmpty()) return WallReattachResult(reconciled, emptyList(), emptyList())
    // 舷窗只挂在墙上；地板 / 天花板尺寸对得上也不算（它们不是"窗外"）
    val walls = surfaces.filter { it.isWall }
    if (walls.isEmpty()) return WallReattachResult(reconciled, emptyList(), emptyList())
    var changed = false
    val result = ArrayList<PortholeRecord>(reconciled.size)
    val reattached = ArrayList<WallReattach>()
    val ambiguous = ArrayList<Long>()
    reconciled.forEachIndexed { index, record ->
        val stored = beforeReconcile[index].host
        // 只处理"原来有墙、这次 id 对不上"的窗：原本就悬浮的交给前墙兜底
        if (stored == null || record.host != null) {
            result += record
            return@forEachIndexed
        }
        val fitting =
            walls.filter { surface ->
                sizeMatches(stored, surface.hostPlane, sizeSlackM) &&
                    footprintFits(record, surface.hostPlane, FOOTPRINT_SIDE_SLACK_M, FOOTPRINT_OVERFLOW_SLACK_M)
            }
        when {
            fitting.size == 1 -> {
                changed = true
                val target = fitting.single()
                result += record.copy(host = target.hostPlane)
                reattached += WallReattach(record.id, target.kind, target.planeId)
            }
            fitting.size > 1 -> {
                ambiguous += record.id
                result += record
            }
            else -> result += record
        }
    }
    return WallReattachResult(
        records = if (changed) result else reconciled,
        reattached = reattached,
        ambiguousIds = ambiguous,
    )
}

/**
 * 存档墙面尺寸与本次扫描的某面墙是否一致。
 *
 * 两个方向都比：只比一个方向时，一段 3 × 1.5 m 的墙会和整面 6 × 1.5 m 的墙"同高"，
 * 从而把整墙窗吸到半面墙上（正好是 2026-12-05 望远镜装到床头板那类错误）。
 */
private fun sizeMatches(stored: HostPlane, current: HostPlane, slackM: Float): Boolean =
    abs(stored.halfWidthM - current.halfWidthM) <= slackM &&
        abs(stored.halfHeightM - current.halfHeightM) <= slackM

/**
 * 窗的轮廓（没有轮廓时用重心）是否整块落在墙面矩形内。
 *
 * 与 `reconcileHosts` 的重心判据**不重复**：那条只判重心（D10 的"脱离墙面"），
 * 这里判整块轮廓 —— 恢复时宁可少吸一扇（保持玻璃），也不把出墙的窗硬按进墙里。
 *
 * @param horizontalSlackM 横向允许超出量（米），见 [FOOTPRINT_SIDE_SLACK_M]：只有 5 cm，
 *   因为宽度是稳定特征，"窗比墙宽"必须判成放不下。
 * @param verticalSlackM 纵向允许超出量（米），见 [FOOTPRINT_OVERFLOW_SLACK_M]：20 cm，
 *   用来吸收前墙层高实测会漂的 19 cm。
 */
private fun footprintFits(
    record: PortholeRecord,
    host: HostPlane,
    horizontalSlackM: Float,
    verticalSlackM: Float,
): Boolean {
    val limitX = host.halfWidthM + horizontalSlackM
    val limitY = host.halfHeightM + verticalSlackM
    // 没有轮廓的窗（建窗中途 / 存档残缺）只用重心判：重心在墙上就算画在墙上
    val points = record.outline.ifEmpty { listOf(record.anchor) } + record.anchor
    return points.none { abs(it.x) > limitX || abs(it.y) > limitY }
}

/**
 * 墙面**尺寸匹配**的容差（米）。
 *
 * 取 5 cm：与 `PortholeRegistryCodec.RESTORE_WALL_SLACK_M` 同一个量级。
 * 只用于"这面墙是不是存档里的同一面"（宽度比对），**不用于**轮廓是否出墙 ——
 * 轮廓判定要能吸收前墙高度的扫描漂移，见 [FOOTPRINT_OVERFLOW_SLACK_M]。
 */
const val DEFAULT_WALL_SLACK_M: Float = 0.05f

/**
 * 轮廓**超出墙面矩形**的允许量（米）。
 *
 * 为什么不复用 5 cm 的尺寸容差：实测同一面前墙的高度会随房间扫描在 **3.21 / 3.40 m**
 * 之间变（差 19 cm，见 BUG-0279 §3.1），而默认大舷窗是把房间自己的真实窗洞描出来的：
 * 窗轮廓顶边在平面坐标里到 1.680 m，墙高 3.21 m（半高 1.605 m）时超出 **7.5 cm**。
 * 用 5 cm 判就越界 → 窗永远恢复成"悬浮" → `Portal` 不挂 → 玩家看到的是玻璃而不是星空
 * （2026-12-06 第三次复现，`porthole side` 显示 `玻璃 Portal=未挂`）。
 *
 * 取 20 cm 的依据：覆盖已实测的 19 cm 层高漂移，同时仍能拒绝"玩家把窗推出墙外"
 * （整块推出去是数十厘米到数米；实测侧墙整墙窗超出左墙 90 cm，仍保持悬浮）。
 * 吸附只挂 Portal / 挖孔，**不移动** `anchor` / `outline`，所以放宽这 15 cm
 * 不会让玩家的窗换位置。
 */
const val FOOTPRINT_OVERFLOW_SLACK_M: Float = 0.20f

/**
 * 轮廓**水平方向**超出墙面矩形的允许量（米）。
 *
 * ## 为什么横向要比纵向严得多（2026-12-10 真机第 7 次复现）
 *
 * 纵向那 20 cm 是给"同一面墙层高漂 19 cm"用的。横向没有这种漂移：墙的**宽度**
 * 是这面墙最稳定的特征（也是区分前墙与侧墙的依据）。把 20 cm 也用在横向，
 * 会让"1.38 m 的窗 vs 1.14 m 的墙"判成**放得下**：
 *
 * - `attachFloatingToFrontWall` 用**存档里那面墙**的宽度判来源，宽度对不上就不吸
 *   （存档写的是上一间房那面更宽的墙）⇒ 窗留在悬浮；
 * - `staleAutoWindows` 只看轮廓能不能塞进墙面矩形，横向 20 cm 余量把它判成"塞得进"
 *   ⇒ 自动窗也不重铺。
 *
 * 两条判据之间留下的这条缝，就是用户看到的"舷窗未贴墙、看不到外部画面"。
 * 横向收紧到 5 cm（与墙面尺寸容差同量级）之后，宽于墙的窗一律按"放不下"处理：
 * 自动窗重铺到当前墙，玩家窗保持悬浮。
 */
const val FOOTPRINT_SIDE_SLACK_M: Float = 0.05f

