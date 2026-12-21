package com.spacetraveler.interaction

/**
 * 一件可抓握部位在本帧的**候选**（仲裁输入）。
 *
 * 为什么要单独存在：现行 6 个抓握模块各自在自己 `update()` 里"判命中 + 推状态机"，
 * 判定带副作用，无法跨模块公平比较。候选层只回答两个纯事实——"我是谁""手离我多远"，
 * 是否起抓由仲裁层给的 token 决定（见 [`GrabArbiter`] 与 `docs/design/interaction-arbitration.md`）。
 *
 * @param partId 部位稳定 id（[GrabCatalog] 的 id；未知 id 排在同间隙的最后，不抛异常）
 * @param moduleId 产生它的模块（`cockpit` / `furniture` / `porthole` / `telescope` / `tablet` /
 *   `nav.anchor`）；只用于日志与归属断言，不参与排序
 * @param gapM 手球表面到该部位近似壳的距离（米，≤0 = 已经相交）；无手部数据时不要造候选
 * @param insideReach 该模块自己的"够得到"判据是否成立；**各自阈值不同**（平板 0.095 m、
 *   其余 0.065 m、锚点模型 12 cm 球），仲裁只比较 [gapM] 的米数，不比较谁的门槛宽
 */
data class GrabOffer(
    val partId: String,
    val moduleId: String,
    val gapM: Float,
    val insideReach: Boolean,
)
