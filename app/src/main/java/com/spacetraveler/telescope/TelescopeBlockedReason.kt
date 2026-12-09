package com.spacetraveler.telescope

import java.util.Locale

/**
 * 望远镜"装不上"的**玩家可读原因**（纯函数，2026-12-08 用户口径）。
 *
 * ## 为什么需要这条文案
 *
 * 望远镜必须贴墙（R14），而球冠舷窗要占墙面上的一个圆。房间的墙由房间扫描给出，
 * 真机上很可能只有一两面墙、且已经被玩家自己的舷窗占位。此时 `chooseWallAnchorX`
 * 直接返回 `null` —— 整机**永远装不上**，但玩家看不到任何解释：hud-4 里
 * 「天文望远镜」一直是"已收起"，点它也没反应。
 *
 * 用户的处置口径（2026-12-08 三选一）是：
 * **保持"放不下"，但要说清原因 + 给下一步**（不缩小球冠、不改成悬空摆放、
 * 不自动挤开已有舷窗）。本函数的输出就是那句话。
 *
 * ## 文案口径
 *
 * - 一行能读完（hud-4 页脚只有一块 640×512 面板的一行宽度）；
 * - 先说结论（放不下），再说「为什么」，最后说「怎么办」；
 * - 数字用米、保留两位小数（与项目其它读数一致）。
 *
 * @param wallWidthsM 候选墙面的宽度（米，水平方向全长）；空 = 房间还没有可用的竖直墙
 * @return 给玩家看的一行短句；永远非空（没墙时也有话说）
 */
fun telescopeBlockedReason(wallWidthsM: List<Float>): String {
    if (wallWidthsM.isEmpty()) {
        return "望远镜放不下：还没有可用的竖直墙 · 先扫出一面墙"
    }
    val widest = wallWidthsM.maxOrNull() ?: 0f
    return String.format(
        Locale.US,
        "望远镜放不下：最宽墙 %.2f m 已被舷窗占满 · 挪开舷窗或换更大的房间",
        widest.toDouble(),
    )
}
