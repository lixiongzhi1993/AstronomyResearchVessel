package com.spacetraveler.warp

import com.spacetraveler.universe.BodyAddress

/**
 * `WarpLocation` ⇄ [BodyAddress] 的**唯一换系出口**。
 *
 * ## 为什么必须只有一处
 *
 * 这两份类型描述的是同一件事（飞船在宇宙的哪一层），字段名与默认值也一致。
 * 一旦在多个地方各写一遍映射，加一格（例如将来的扇区）时必然漏掉一处，
 * 表现为"存档里读回的层级比运行时少一级"，而 HUD 上只是少了一个名字 ——
 * 极难定位（`modular-decoupling.mdc` 的"唯一写者 / 唯一出口"要求）。
 *
 * 两份类型不合并的理由见 [BodyAddress] 的类注释：地址是**可序列化的编号**，
 * 层级是**驾驶会话的状态**；一个要进存档格式，一个要跟着跃迁状态机走。
 */
object WarpAddress {

    /**
     * 层级 → 地址。
     *
     * @param location 飞行会话的所在层级（只读）
     */
    fun of(location: WarpLocation): BodyAddress =
        BodyAddress(
            clusterId = location.clusterId,
            galaxyId = location.galaxyId,
            systemId = location.systemId,
        )

    /**
     * 地址 → 层级。
     *
     * 逆映射必须与 [of] 逐字段对称：地址里 `null` 的格子读回来仍是 `null`，
     * 不能顺手补一个"最近的上级" —— 那会让"团外深空"变成"某个团内"。
     *
     * @param address 存档 / 日志里的地址
     */
    fun locationOf(address: BodyAddress): WarpLocation =
        WarpLocation(
            clusterId = address.clusterId,
            galaxyId = address.galaxyId,
            systemId = address.systemId,
        )
}
