package com.spacetraveler.universe

import com.spacetraveler.math.StructureApproachGeometry
/**
 * 舷窗的**名义规格**（米）。
 *
 * ## 这里为什么只剩常量
 *
 * 2026-10-31 起，墙上只有**组合几何舷窗**（`window/render` 的 `PortholeVisual` +
 * `window/session` 的注册表），旧的矩形舷窗实现 `PortholeEntities` 已删除。
 * 但两件事仍然需要一组"装窗的名义尺寸"：
 *
 * 1. `RoomScan.bestWall` 要判断"这面墙放不放得下窗"，输入必须有一组宽高；
 * 2. 编辑器新建窗时要决定落点高度（窗台 + 半个窗高）。
 *
 * 所以这些常量**不是**某一扇窗的实际形状 —— 实际形状由注册表里的轮廓决定，
 * 组合窗可以比它大、比它小、甚至是三角形。它们只是"一扇标准窗的占位尺寸"。
 */

/** 名义窗宽（米）。只用于选墙与落点，不代表实际轮廓宽度。 */
const val WINDOW_WIDTH_M = 1.2f

/** 名义窗高（米）。只用于选墙与落点，不代表实际轮廓高度。 */
const val WINDOW_HEIGHT_M = 0.8f

/**
 * 窗台高（米）：名义窗框下沿离地高度。
 *
 * 0.95 m 时窗心 = 0.95 + 0.8/2 = 1.35 m，与 `cockpit-systems.md` §1.2 的
 * 「窗心离地 1.35 m」一致 —— 站立视线略下。
 */
const val WINDOW_SILL_HEIGHT_M = 0.95f

/**
 * 舷窗内的星空球半径（米）。
 *
 * ## 为什么仍是 10 m（2026-11-03 回退）
 *
 * 设计目标曾抬到 2000 m（侧头视差 < 0.01°，`sky-backdrop-and-approach.md` §2.3）。
 * 模拟器实测：半径 2000 m 时装上闪光壳 `半径=1840 m` 后约数秒
 * `SPC-…-SpatialInstance: Kill self because of LowMemory`（进程被杀）。
 * 大半径球面的网格/包围体进空间渲染池，触发与 KB C30 同类的资源压力。
 *
 * 产品默认因此**退回 10 m**；跟死眼位（消阶跃）仍保留，视差墙感要等真机
 * 远平面探针后再抬。探针用 `DEBUG_SKY_RADIUS_M`（2000 / 60000），**不要**再把
 * 未经验证的大半径写进产品常量。
 *
 * ## 2026-11-17 补测：1000 m 可用（单窗）
 *
 * 同一条 `DEBUG_SKY_RADIUS_M` 改成 1000 m 重装后，冷启进 Stage 三层照常建成、进程存活
 * 110 s（PSS 330 MB、无 swap）、画面正常（KB C71）。所以切片 D1 的"1 km 壳"**不再被
 * 这一条挡住**；2000 m 那次 OOM 未在新环境复现，也**没有**被推翻。
 * 改半径要走 D1 的接线（按带决定），不要直接改本常量。
 */
const val PORTHOLE_SKY_RADIUS_M = StructureApproachGeometry.DEFAULT_SKY_RADIUS_M
