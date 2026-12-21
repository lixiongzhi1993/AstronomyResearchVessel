package com.spacetraveler.portal

/**
 * 成对矩形传送门的**产品门控**：唯一决定"这对门该不该存在"的地方。
 *
 * ## 为什么要有它（而不是直接用调试开关）
 *
 * 2026-11-30 之前在 `DebugSwitches.DEBUG_PAIRED_PORTAL_DOOR` 上：门只在调试构建里存在，
 * 产品构建里干脆没有门。P6/P7 收口时把这条改成**产品条件**，并把条件写成一个纯函数，
 * 这样"门为什么没出现"永远只有一处可查，且能脱离模拟器单测。
 *
 * ## 条件为什么是这两个
 *
 * | 门 | 条件 | 为什么 |
 * | --- | --- | --- |
 * | 舱内门（`A1`/`B1`） | 舱内 Stage + **已停靠** | 门内是"另一端的地表"；没落地就没有目的地，摆一扇通向虚无的门是骗人的（R2） |
 * | 舱外门（`B2`/`A2`） | 地表 Stage + **已停靠** | 舱外门由交接单驱动（`SurfaceHandover`），交接单只在停靠后的地表 Stage 存在（R1） |
 *
 * **不把"舷窗共享世界建好了没有"算进可用性**：那是**建件**的前置（建不出来就下一帧再试），
 * 不是"该不该有门"。把它混进来会让"门还没建"与"门不该存在"两种状态在日志里分不开。
 *
 * ## 与调试开关的分工
 *
 * - 产品条件 → 本对象；
 * - **取证后门**（`door face away` 把门转 180°、`door walk` 假设眼位轨迹、`door place` 改舱外门）
 *   仍然在 `DebugSwitches` / 调试口令里，且只在调试通道可达（`first-principles.mdc` §四）。
 */
object PairedPortalAvailability {

    /**
     * 舱内门是否应当存在。
     *
     * @param inCabinStage 当前是不是舱内 Stage（`UniverseStage`）。地表 Stage 里的舱内门实体不存在（R7）。
     * @param docked 飞行会话是否已停靠（与存档 `docked` 同一判据，不另立口径）
     */
    fun cabinDoor(inCabinStage: Boolean, docked: Boolean): Boolean = inCabinStage && docked

    /**
     * 舱外门是否应当存在。
     *
     * @param inSurfaceStage 当前是不是地表 Stage。舱内 Stage 里没有舱外门实体（R6 / R7 的镜像）
     * @param docked 本份交接单是否来自一次真实停靠（悬停 / 飞越时不摆门）
     */
    fun exteriorDoor(inSurfaceStage: Boolean, docked: Boolean): Boolean = inSurfaceStage && docked
}
