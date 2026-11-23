package com.spacetraveler.window.session

import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.shape.Point2

/**
 * 一面可以承载舷窗的墙面，配上给玩家看的方位名。
 *
 * ## 为什么不用渲染层的 `HostSurface`
 *
 * `window/session` 与平板 UI 不能依赖 `window/render`（那里有 `PlaneFrame` / `Quat` 等
 * 平台与三维类型）。组合根把 `HostSurface` 翻成这个纯数据再交给编辑器：
 * 换承载面来源（斜顶、弧形舱壁）只改组合根，编辑规则不用动。
 *
 * @param host 交给 `PortholeRecord.host` 的墙面描述（平面 id + 半尺寸）
 * @param label 给玩家看的方位名（`前墙` / `地板` …）；只用于界面与日志
 */
data class PortholeWallOption(
    val host: HostPlane,
    val label: String,
) {
    /** 平面标识；与 [host] 里的 `planeId` 同一个值。 */
    val planeId: PlaneId
        get() = host.planeId
}

/**
 * 换墙时的目标：当前墙面在列表里的**下一面**（到末尾回绕到第一面）。
 *
 * 顺序由调用方给定（组合根按"前 → 后 → 左右 → 地板 → 天花板"排），
 * 这样同一次按键的落点是确定的，调试与录像都可复现。
 *
 * @param walls 全部可承载面（顺序即换墙顺序）
 * @param currentPlane 当前窗所在的平面；`null` = 窗在悬浮，取第一面
 * @return 目标面；列表为空时返回 `null`
 */
fun nextWallOption(walls: List<PortholeWallOption>, currentPlane: PlaneId?): PortholeWallOption? {
    if (walls.isEmpty()) return null
    if (currentPlane == null) return walls.first()
    val index = walls.indexOfFirst { it.planeId == currentPlane }
    // 当前平面不在表里（房间换了 / 窗来自别的房间）：从第一面重新开始，而不是随机挑一面
    if (index < 0) return walls.first()
    return walls[(index + 1) % walls.size]
}

/**
 * 把一个平面坐标点夹进墙面矩形，四边各留 [marginM] 米。
 *
 * 用途：换墙时"尽量保持原相对位置"，但重心必须落在新墙内 —— 否则按 ADR-0006 D10
 * 会立刻判成重心出墙、窗变成悬浮，换墙就等于没换成。
 *
 * 墙面比两倍边距还窄时，夹到 0（墙面中心）：这时没有更好的解，中心至少是合法点。
 *
 * @param point 想放的重心（米，目标墙的平面坐标）
 * @param host 目标墙面
 * @param marginM 边距（米）
 */
fun clampIntoWall(point: Point2, host: HostPlane, marginM: Float = 0f): Point2 {
    val limitX = (host.halfWidthM - marginM).coerceAtLeast(0f)
    val limitY = (host.halfHeightM - marginM).coerceAtLeast(0f)
    return Point2(
        x = point.x.coerceIn(-limitX, limitX),
        y = point.y.coerceIn(-limitY, limitY),
    )
}
