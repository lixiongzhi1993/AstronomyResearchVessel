package com.spacetraveler.flight

import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.warp.WarpLocation

/**
 * 层级（[WarpLocation]）的**自洽修正**：编制好的太阳系永远只可能在银河系里。
 *
 * ## 为什么需要它（2026-12-06 负责人反馈）
 *
 * 驾驶台「信息」页读到
 * `星系群 PGC 166084 / (虚拟)未知星系-II-J010653+670558-M094B / Sol / 太阳`，
 * 而同一块屏的「定位」页画的是**太阳系**（地球、火星、木星…）。两条信息互相否定：
 * 一个地方不可能既在某个程序化星系里、又在太阳系里。
 *
 * 根因不是显示层：`WarpLocation` 里 `systemId = "Sol"` 是真的，而
 * `clusterId / galaxyId` 是**上一次测试留在存档里**的程序化层级（`chart:group/...`）。
 * 也就是说这份层级本身违反了"编制好的母星系"应当满足的不变式：
 *
 * | 层级字段 | 太阳系只能是什么 | 为什么 |
 * | --- | --- | --- |
 * | `systemId` | `Sol`（[SolarSystem.ID]） | 唯一的编制行星系 |
 * | `galaxyId` | `galaxy:Milky Way`（[HomeGalaxy.ID]） | [HomeGalaxy] 的类注释：窗外那张母星系天球只在银河系内成立 |
 * | `clusterId` | `null` | 银河系是**我们所在的那一个**，不在任何星表团（OpenNGC / Abell）里 |
 *
 * 违反它会造成三处可见矛盾，而且**全部来自同一份数据**：
 *
 * 1. 信息页的四级链条把 `Sol` 挂在程序化星系下（本条反馈）；
 * 2. 定位页按 `systemId` 画太阳系 ⇒ 与信息页互相否定；
 * 3. `skyProfileOf` 按 `galaxyId` 选天图剖面 ⇒ 明明在太阳系，窗外却走程序化档，
 *    **不是**母星系那张烘好的银河全景。这一条最隐蔽：画面"看着也对"，只是不是设计的那一档。
 *
 * ## 为什么是"修正"而不是"报错"
 *
 * 违反不变式的来源有三种，都不能靠抛异常解决：
 *
 * - **旧存档**：玩家的盘上已经写坏了一份（[FlightSaveCodec] 会原样读回三个 id）；
 * - **调试摆位**：`forceLocationForDebug(session.location.copy(systemId = "Sol"))`
 *   只换第三级，前两级沿用摆位前的值 —— 这是层级被写坏的**主要入口**；
 * - **星图锁定 / 跃迁落点**：理论上 [WarpTargeting.locationAfterArrival] 会给对，
 *   但它依赖目标图的 `parentId`，不能把正确性压在一张外部数据表上。
 *
 * 所以统一在**会话层的两个入口**调一次：`FlightSession` 的 `location` 初值（存档 / 默认开局都从这里进）
 * 与 `forceLocationForDebug`。把**确定错了**的那两级改回唯一可能的值，其余层级原样返回。
 *
 * ## 为什么在 `flight` 而不是 `warp`
 *
 * `warp → universe` 是 `LayeringRules.frozenEdges` 里逐文件登记的冻结债务（只许减少）。
 * 本函数要读 [SolarSystem] / [HomeGalaxy] 两个身份，放进 `warp` 就等于给那份债务加一行；
 * 而它回答的是"**会话所在的层级**自不自洽"，归属本来就是飞控。`flight → warp / universe`
 * 不是冻结边，`FlightSession` 也已经在用两侧的模型。
 *
 * ## 不做的事
 *
 * - **不**检查"银河系里的系统是不是 Sol"：那只可能是"另一个编制行星系出现了"，
 *   该由新增那个系统的人显式决定父级，这里替它猜一个会掩盖真正的错误。
 * - **不**碰 `systemId`：太阳系是不是 `Sol` 由 `WarpLocation` 的写入方决定，
 *   这里只回答"`Sol` 的父级是谁"。
 */
object WarpHierarchy {

    /**
     * 把层级里**确定不自洽**的父级拉回唯一可能的值。
     *
     * 判据只有一条：`systemId == SolarSystem.ID` ⇒ `galaxyId = HomeGalaxy.ID`、`clusterId = null`。
     * 已经自洽时**返回同一个实例**（调用方可以按引用判"有没有改"，也避免每帧多分配）。
     *
     * @param location 任意来源的层级（存档 / 调试摆位 / 跃迁落点）
     * @return 自洽的层级；非太阳系层级原样返回
     */
    fun coherent(location: WarpLocation): WarpLocation {
        if (location.systemId != SolarSystem.ID) return location
        if (location.galaxyId == HomeGalaxy.ID && location.clusterId == null) return location
        return location.copy(clusterId = null, galaxyId = HomeGalaxy.ID)
    }
}
