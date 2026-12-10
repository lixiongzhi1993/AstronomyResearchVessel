package com.spacetraveler.window.demo

import android.util.Log
import com.spacetraveler.debug.DEBUG_OBSERVATION_PORTHOLES
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.RoomSurfaceSet
import com.spacetraveler.window.render.SurfaceKind
import com.spacetraveler.window.session.PortholeRegistry

/**
 * **默认舷窗布置**：前墙 + 左右两侧。
 *
 * | 面 | 装什么 | 什么时候装 |
 * | --- | --- | --- |
 * | 前墙 | 整墙观察窗（标点几何 → 切角矩形兜底） | 注册表为空，或刚丢弃过放不进当前房间的自动窗 |
 * | 左 / 右墙 | 侧舷窗（圆形，见 [installSideWallViewport]） | 与上面同一批；另有一次性的老存档补齐（[sideBackfill]） |
 * | 天顶 / 地面 / 左 / 右 / 后 | 五向观察舷窗（调试开关，默认关） | [DEBUG_OBSERVATION_PORTHOLES] 为 true 且本次刚铺前墙 |
 *
 * **后墙不装**：用户 2026-12-10 晚改口「增加前方，左右方位的舷窗，不要后舷窗」——
 * 此前落地的 `installRearWallViewport` 已删除，`SurfaceKind.BACK` 只在调试开关下出现。
 *
 * ## 为什么整段不写在组合根里
 *
 * 这是"按房间几何摆几扇窗"的领域决策，不需要帧节拍、Stage 生命周期或平台句柄；
 * 抽出来之后组合根只留一行调用（`HostBudgetTest` 的结构预算不必为它上调）。
 * 顺带把"先标点几何、失败回退切角矩形"的顺序规则集中在一处。
 *
 * ## 幂等性
 *
 * `sync()` 每次房间扫描都会调用本函数（玩家可能在任意时刻重扫），所以三件事都必须幂等：
 * 前墙只在"该铺"时铺、侧墙只在"这面墙上还没有窗"时装、调试五向窗只在"本次刚铺了前墙"时装。
 *
 * ## 与船头无关
 *
 * 舷窗是观察口，不定义船头（`docs/design/flight-controls.md` §4）：窗开在哪面墙上
 * 都不改变 `Δ` / `A`，也不影响星尘流向。
 *
 * @param registry 舷窗注册表（唯一写者）
 * @param surfaces 本次房间扫描的承载面表
 * @param refit 本次恢复是否刚丢弃过"放不进当前房间"的自动窗；为 true 且前墙空着时重铺整墙窗
 * @param sideBackfill 是否补一次老存档缺失的侧舷窗（本机升级后第一次启动为 true；
 *   补齐并落盘后置 false，此后玩家删掉侧窗不会被强行装回）
 */
fun installDefaultPortholes(
    registry: PortholeRegistry,
    surfaces: RoomSurfaceSet,
    refit: Boolean = false,
    sideBackfill: Boolean = false,
): DefaultPortholeLayoutResult {
    val front = surfaces.first(SurfaceKind.FRONT)
    val registryWasEmpty = registry.snapshot().isEmpty()
    val frontMissing =
        registryWasEmpty ||
            (refit && registry.snapshot().none { it.host?.planeId == front?.planeId })
    val frontId =
        if (frontMissing && front != null) {
            installWholeWallViewport(registry, front, label = "前墙整墙窗")
        } else {
            if (frontMissing && front == null) {
                Log.w(TAG_DEFAULT_PORTHOLE, "DEFAULT-PORTHOLE: 前墙没有进承载面表，默认布置跳过")
            }
            null
        }
    val laidNow = frontId != null
    val side = installMissingSideViewports(registry, surfaces, sideBackfill || laidNow)
    val observation =
        if (laidNow && DEBUG_OBSERVATION_PORTHOLES) {
            installObservationPortholes(registry, surfaces)
                .also { Log.i(TAG_DEFAULT_PORTHOLE, "DEFAULT-PORTHOLE: 五向观察舷窗 ${it.describe()}") }
                .placed
                .size
        } else {
            0
        }
    return DefaultPortholeLayoutResult(
        frontId = frontId,
        sidePlaced = side.placed,
        sideComplete = side.complete,
        observationCount = observation,
    )
}

/**
 * 一扇"整墙观察窗"：先按墙面真实墙皮撒点取凸包（[installMarkedWallViewport]），
 * 墙面太小 / 采样点退化时回退切角矩形（[installFlightViewport]）。
 *
 * @param label 日志里的人读名（前墙用；侧墙不走这条规则）
 */
private fun installWholeWallViewport(
    registry: PortholeRegistry,
    surface: HostSurface,
    label: String,
): Long? {
    val markedId = installMarkedWallViewport(registry, surface, surface.patches)
    if (markedId != null) {
        Log.i(TAG_DEFAULT_PORTHOLE, "DEFAULT-PORTHOLE: $label 已装上（标点几何）id=$markedId 面=${surface.describe()}")
        return markedId
    }
    val flightId = installFlightViewport(registry, surface)
    if (flightId != null) {
        Log.i(TAG_DEFAULT_PORTHOLE, "DEFAULT-PORTHOLE: $label 标点几何不可用，回退切角矩形 id=$flightId 面=${surface.describe()}")
    }
    return flightId
}

/**
 * 给**左 / 右墙上还没有窗**的方位各装一扇侧舷窗。
 *
 * 幂等：该墙上已有任何窗（玩家自己装的也算）就跳过，所以每次房间重扫调用都安全。
 *
 * @param enabled 为 false 时整段跳过（老存档补齐标志已置位，且本次没在铺默认布置）
 * @return 新装扇数，以及"本次扫描存在的侧墙是否都已有窗"
 */
private fun installMissingSideViewports(
    registry: PortholeRegistry,
    surfaces: RoomSurfaceSet,
    enabled: Boolean,
): SideViewportBackfill {
    if (!enabled) return SideViewportBackfill(placed = 0, complete = false)
    var placed = 0
    var wallCount = 0
    var coveredCount = 0
    for (kind in listOf(SurfaceKind.LEFT, SurfaceKind.RIGHT)) {
        val surface = surfaces.first(kind)
        if (surface == null) {
            Log.i(TAG_DEFAULT_PORTHOLE, "SIDE-VIEWPORT: 本次扫描没有 ${kind.name} 墙 → 跳过该侧")
            continue
        }
        wallCount += 1
        if (registry.snapshot().any { it.host?.planeId == surface.planeId }) {
            Log.i(TAG_DEFAULT_PORTHOLE, "SIDE-VIEWPORT: ${kind.name} 墙(平面=${surface.planeId.value})已有舷窗 → 不重复装")
            coveredCount += 1
            continue
        }
        val id = installSideWallViewport(registry, surface)
        if (id == null) {
            Log.w(TAG_DEFAULT_PORTHOLE, "SIDE-VIEWPORT: ${kind.name} 墙放不下侧舷窗（${surface.describe()}）")
        } else {
            placed += 1
            coveredCount += 1
        }
    }
    Log.i(
        TAG_DEFAULT_PORTHOLE,
        "SIDE-VIEWPORT: 本次新增 $placed 扇，侧墙 $coveredCount/$wallCount 已有窗",
    )
    // 只有"侧墙存在且都装上了"才算补齐完成；某侧墙这次没扫到时不置位，
    // 下次换到有左右墙的房间还能再补（判据仍然是"这面墙上没有窗"）。
    return SideViewportBackfill(placed = placed, complete = wallCount > 0 && coveredCount == wallCount)
}

/**
 * [installMissingSideViewports] 的结果。
 *
 * @param placed 本次新装上的侧舷窗数量
 * @param complete 本次扫描存在的侧墙是否全部已有窗（用来决定要不要落"已补齐"标志）
 */
private data class SideViewportBackfill(val placed: Int, val complete: Boolean)

/**
 * [installDefaultPortholes] 的结果，只用于日志与调试回执。
 *
 * @param frontId 前墙整墙窗的 id（本次没铺 / 装不上为 `null`）
 * @param sidePlaced 本次新装上的侧舷窗数量（左 / 右各最多一扇）
 * @param sideComplete 侧墙是否已全部有窗（组合根据此落"侧舷窗已补齐"标志）
 * @param observationCount 调试开关打开时额外装上的五向观察窗数量（默认 0）
 */
data class DefaultPortholeLayoutResult(
    val frontId: Long?,
    val sidePlaced: Int,
    val sideComplete: Boolean,
    val observationCount: Int,
)

/** 与舷窗其它模块同一个标签，方便一次筛出整条链路。 */
private const val TAG_DEFAULT_PORTHOLE = "SpaceTraveler"
