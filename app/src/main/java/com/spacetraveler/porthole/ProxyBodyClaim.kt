package com.spacetraveler.porthole

import com.spacetraveler.universe.SkyBody

/**
 * 在窗外天体表里认领"生产者描述的那一颗天体"（`Planet.name` / `Moon.name`）。
 *
 * ## 为什么不能直接比 `SkyBody.label`
 *
 * `SkyBody.label` 是**显示名**：生成行星系里它是 `VirtualDesignation.planetNameOf(...)` 的代号
 * （例：`(虚拟)未知岩石行星-IV-J054521-385740-30M1X-b`），而生产者的 `Planet.name` 是
 * `"$systemId $letter"`（例：`chart:group/1014/g0/s4 b`）。两者只在母星系里恰好相同
 * （BUG-0117 的同一课：T2 曲壳带曾这么写，整片生成宇宙都进不了带）。
 *
 * 这里是这条判据的**第三个**漏掉的消费者（前两个是 T2 认领与接近评估，见 BUG-0178 / BUG-0180）：
 * 只比 `label` 时，生成行星系里的行星**永远升不到 T1 球面代理**，≥ 12° 仍是一张平贴片。
 *
 * 认领口径统一走 [SkyBody.matchesBodyName]：**有 `bodyId` 就只认它**，`bodyId == null`
 * 的老快照才退回比 `label`（与 `systemBodyTargetsOf` 同一条规则）。
 *
 * @param bodies 本帧的窗外天体（`updateCruiseSkyBodies` 摊出来的那份，主星在前）
 * @param producedName 生产者的天体名（`Planet.name` / `Moon.name`）
 * @return 认领到的天体；没有这一颗时 `null`
 */
internal fun proxyBodyClaimOf(bodies: List<SkyBody>, producedName: String): SkyBody? =
    bodies.firstOrNull { it.matchesBodyName(producedName) }
