package com.spacetraveler.starmap

import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.warp.WarpLocation

/**
 * 飞行侧 → 星图的**一帧只读快照**。
 *
 * ## 为什么要有这一层（ADR-0028 D1）
 *
 * 星图需要知道"飞船在哪、在不在途中、上一站到了哪一层、锁了谁"。这些事实分散在飞行会话里，
 * 而会话会在场景重建时被整体替换。如果星图直接持有会话（或每加一类数据就加一个构造回调），
 * 星图的公开面会变成"飞行状态的平面镜像"，两边都得跟着改。
 *
 * 所以约定：**组合根每帧组装一份不可变快照，星图只读它**。
 * 新增一类数据 = 这个类加一个字段 + 组合根填一行，`StarMapSandboxHost.frame` 的签名不变。
 *
 * ## 不做什么
 *
 * - 不含 SDK 类型（[ChartVector] 是本项目自己的坐标值）。
 * - 不含可变对象（`WarpLocation` / `WarpTarget` 都是只读数据类）。
 * - 不含协程 / `Flow`：快照在渲染帧内同步产生、同步消费，星图从不等待它。
 *
 * @param shipWorldMpc 飞船在星图上的世界位置（Mpc）；`null` = 解析不到（飞船标志与起点段都不画）
 * @param inTransit 是否正在巡航 / 跃迁途中。飞船标志的样式与起点段的颜色**共用这一个布尔**
 * @param shipLocation 飞船所在层级（只读）。用来判"抵达了新层级"与"下一站在哪一层"
 * @param lockedTarget 飞行会话当前锁定的目标（只读镜像）；`null` = 没有锁定
 * @param routeInProgress 航线算不算"在路上"：进「团内虚空」那一帧跃迁相位会回到 `IDLE`、
 *   档位仍是跃迁档，只看相位会让航点层在最需要它的那一段消失
 */
data class StarMapFlightFeed(
    val shipWorldMpc: ChartVector?,
    val inTransit: Boolean,
    val shipLocation: WarpLocation? = null,
    val lockedTarget: WarpTarget? = null,
    val routeInProgress: Boolean = false,
    val remainingIds: List<String> = emptyList(),
) {

    /** 没有飞行会话时的空快照：星图不动、不画标记。 */
    companion object {

        val IDLE = StarMapFlightFeed(
            shipWorldMpc = null,
            inTransit = false,
        )
    }
}
