package com.spacetraveler.navigation

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 轨道线**要不要重建**的唯一判据：船位动了多少 + 锁定换了没有。
 *
 * ## 为什么不能"每帧重建"
 *
 * 一条轨道线 240 段、8 条行星就是 7680 个顶点。`replaceWithMeshModel` 每次约 2.7 ms，
 * 60 Hz 下吃掉 16% 的主线程预算 —— 而这笔开销换来的位移往往不到 1 px
 * （超巡一帧走的距离在 30 AU 的系统里只让方向变几毫角秒）。
 *
 * 反过来也不能"只建一次"：船在系内超巡时会移动几十 AU，轨道线的形状会整体改变
 * （从"前方一大圈"变成"脚下一条线"），不重建就成了错位的假线。
 *
 * ## 判据为什么是**相对**位移
 *
 * 绝对位移阈值在两种尺度上都不对：
 * - 1 AU 处用 100 km 当阈值 → 每帧都重建；
 * - 30 AU 处用 100 km → 线早就歪了。
 *
 * 所以判据是"位移 / 到主星的距离"，含义是**视角变化量**：0.05% 在 2K 舷窗上
 * 约 0.03°≈1 px。这是"看不出来"的界限，与绝对尺度无关。
 *
 * @param toleranceFraction 相对位移容差（无量纲），见 [ORBIT_RING_MOVE_TOLERANCE_FRACTION]
 */
internal class OrbitRingRefreshGate(
    private val toleranceFraction: Double = ORBIT_RING_MOVE_TOLERANCE_FRACTION,
) {
    /** 上一次烘进网格的船位（AU）；`null` = 还没画过（下一次必然重建）。 */
    private var drawnXAu: Double? = null
    private var drawnYAu: Double = 0.0
    private var drawnZAu: Double = 0.0

    /** 上一次烘进网格的锁定行星名；`null` = 无锁定。 */
    private var drawnLocked: String? = null

    /** 上一次烘进网格发生在第几帧；[NO_FRAME_INDEX] = 还没画过 / 不参与帧门控。 */
    private var drawnFrameIndex: Long = NO_FRAME_INDEX

    /** 上一次烘进网格的轨道线条数（只读给状态日志用：问的是"画出来几条"）。 */
    private var drawnCount: Int = 0

    /** 已画出的轨道线条数（只读）。 */
    val drawnRingCount: Int
        get() = drawnCount

        /**
     * 判断这一帧要不要重建轨道线；判"要"时顺带记账。
     *
     * ## 两条判据并联：位移 + 帧数（2026-11-10 起，BUG-0065）
     *
     * 只按相对位移判定的写法在**低帧率设备**上会退化成「每帧重建」：模拟器超巡时一帧
     * 走约 0.0032 AU，在 3.3 AU 处就是 0.097% > 0.05% ⇒ 判据恒真，而一帧的耗时反过来
     * 让下一帧走得更远。实测单次重建 201–852 ms，帧率塌到 1 Hz 以下。
     *
     * 所以再加一条**帧数下限**：距上次重建不足 [ORBIT_RING_MIN_FRAME_GAP] 帧时，
     * 即便位移够了也先不重建。它把「重建频率」从"与帧率成反比"改成"与帧率成正比" ——
     * 慢帧设备自动重建得少，快帧设备仍然跟得上（真机 4 帧 = 56 ms，位移看不出来）。
     *
     * **换锁定不受帧门控约束**：玩家点了锁定，线必须立刻变亮变粗，
     * 晚 4 帧会让人觉得"点了没反应"。
     *
     * @param cruise 这一帧的船位
     * @param lockedPlanetName 这一帧锁定的行星名（`null` = 无锁定）
     * @param ringCount 这一帧会画出几条线（行星数；只用于状态日志）
     * @param frameIndex 调用方自增的帧序号；传 [NO_FRAME_INDEX]（默认）= 不做帧门控
     *   （单测与一次性路径用，行为与加帧门控之前完全一致）
     * @return true = 调用方应立即 `showOrbitRings`
     */
    fun shouldRefresh(
        cruise: SystemCruiseState,
        lockedPlanetName: String?,
        ringCount: Int,
        frameIndex: Long = NO_FRAME_INDEX,
        nearestHostAu: Double = Double.POSITIVE_INFINITY,
    ): Boolean {
        val lockedChanged = drawnXAu == null || drawnLocked != lockedPlanetName
        val movedEnough =
            drawnXAu != null &&
                eyeMovedAu(drawnXAu!!, drawnYAu, drawnZAu, cruise) >
                minOf(
                    max(MIN_MOVE_AU, toleranceFraction * cruise.distanceToStarAu()),
                    // 驶近卫星时，用母行星距离约束投影误差。原先日距门槛会跨过整条小轨道。
                    max(1e-9, toleranceFraction * nearestHostAu),
                )
        // 两条都短路在相减之前：`NO_FRAME_INDEX` 参与相减会溢出
        val frameGapSatisfied =
            frameIndex == NO_FRAME_INDEX ||
                drawnFrameIndex == NO_FRAME_INDEX ||
                frameIndex - drawnFrameIndex >= ORBIT_RING_MIN_FRAME_GAP
        val refresh = lockedChanged || drawnCount != ringCount || (movedEnough && frameGapSatisfied)
        if (refresh) {
            markDrawn(cruise, lockedPlanetName, ringCount, frameIndex)
        }
        return refresh
    }

    /**
     * 直接记账（不判定）：调用方自己刚把一组线烘进网格时用
     * （开局摆位、到站预装这类"不经过 [shouldRefresh]"的路径）。
     *
     * @param cruise 烘进网格时用的船位
     * @param lockedPlanetName 烘进网格时锁定的行星名
     * @param ringCount 烘进网格的条数
     * @param frameIndex 记账时的帧序号（[NO_FRAME_INDEX] = 不参与帧门控）
     */
    fun markDrawn(
        cruise: SystemCruiseState,
        lockedPlanetName: String?,
        ringCount: Int,
        frameIndex: Long = NO_FRAME_INDEX,
    ) {
        drawnXAu = cruise.xAu
        drawnYAu = cruise.yAu
        drawnZAu = cruise.zAu
        drawnLocked = lockedPlanetName
        drawnCount = ringCount
        drawnFrameIndex = frameIndex
    }

    /**
     * 清账：下一次判定必然重建。
     *
     * 换系统、重进超巡、退出跃迁后都要清 —— 旧系统的船位对新系统毫无意义。
     */
    fun reset() {
        drawnXAu = null
        drawnLocked = null
        drawnCount = 0
        drawnFrameIndex = NO_FRAME_INDEX
    }
}

/**
 * 两次船位之间的直线距离（AU）。
 *
 * @param xAu 旧 X（AU）
 * @param yAu 旧 Y（AU）
 * @param zAu 旧 Z（AU）
 * @param cruise 新船位
 */
internal fun eyeMovedAu(xAu: Double, yAu: Double, zAu: Double, cruise: SystemCruiseState): Double {
    val dx = cruise.xAu - xAu
    val dy = cruise.yAu - yAu
    val dz = cruise.zAu - zAu
    val squared = dx * dx + dy * dy + dz * dz
    return if (squared.isFinite()) sqrt(abs(squared)) else 0.0
}

/**
 * 相对位移容差：0.05%（视角变化约 0.03°，2K 舷窗上约 1 px）。
 *
 * 取 0.05% 而不是更小：超巡 200 km/s 时一帧走 3.2 km，在 1 AU 上相对位移 2×10⁻⁸ ——
 * 无论阈值多小都会"看起来每帧都在动"。按视角换算才是唯一稳定的判据。
 */
internal const val ORBIT_RING_MOVE_TOLERANCE_FRACTION = 5e-4

/**
 * 绝对位移下限（AU）：1 万 5 千 km。
 *
 * 防的是"船停在主星中心"这种退化船位（相对阈值变成 0 ⇒ 每帧重建）。
 */
internal const val MIN_MOVE_AU = 1e-4

/**
 * 两次轨道线重建之间的**最少帧数**（2026-11-10 起，BUG-0065）。
 *
 * ## 为什么必须有这条
 *
 * 相对位移判据（[ORBIT_RING_MOVE_TOLERANCE_FRACTION]）在**低帧率**下会恒真：
 * 模拟器超巡时一帧走约 0.0032 AU，在 3.3 AU 处就是 0.097% > 0.05%。
 * 实测于是每帧都过判据，单次重建 201–852 ms，帧率塌到 1 Hz。
 *
 * 帧数下限把重建频率从"与帧率成反比"扭成"与帧率成正比"：
 *
 * | 设备 | 帧间隔 | 4 帧 = | 这段时间走多远（0.0032 AU/帧） |
 * | --- | --- | --- | --- |
 * | 模拟器（超巡实测） | 109 ms | 436 ms | 0.013 AU（3.3 AU 处约 0.39% ≈ 13 px） |
 * | 真机 72 Hz | 14 ms | 56 ms | 0.0002 AU（看不出来） |
 *
 * ## 为什么是 4 而不是更大
 *
 * 13 条线的投影位移超过约 1 px 就会看出"线在跳"。模拟器上 4 帧已经是 13 px，
 * 再大就会明显脱节；想再降频只能先降**单次成本**（减顶点 / 合并重合的线），
 * 不能靠继续抬这个数。
 */
internal const val ORBIT_RING_MIN_FRAME_GAP = 4L

/**
 * "没有帧号"哨兵：`Long.MIN_VALUE`。
 *
 * 不用 `-1`：调用方的帧号从 0 开始自增，`0 - (-1) = 1` 会立刻满足帧门控，
 * 等于门控失效；而 `Long.MIN_VALUE` 在代码里显式短路，不参与相减（相减会溢出）。
 */
internal const val NO_FRAME_INDEX = Long.MIN_VALUE
