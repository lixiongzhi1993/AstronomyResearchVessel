package com.spacetraveler.surface

import com.spacetraveler.math.SkyToBodyFrame

/**
 * **跨带体固系**：哪一档的画面向量需要换算到天体固定系，哪一档本来就是体固系。
 *
 * ## 为什么必须有这个单一判定（审查 2026-11-22 §3.1 / 缺口 #10）
 *
 * "同一片地表"要求四条路径用同一把尺子。改前这个判定挂在 `useEarthSkin` 上：
 * 只有真实地球皮肤才把天球方向换成天体固定系，其余天体把天球方向直接当地表方向用。
 * 到站船头 `(0,0,-1)` 时两系差 `(x,y,z) → (−x,y,−z)`（经度 180°），于是：
 *
 * - 程序化行星在 T0 圆面 / T1 球面代理上画的是"天球系的地表"；
 * - 同一颗行星在 T2 曲壳 / T3 地形块上画的是"天体固定系的地表"。
 * - 跨过 12° / 60° 时地貌换一片位置（实测点积 **−1.0**，见
 *   `SurfaceBandBodyFrameConsistencyTest`）。
 *
 * ## 判定只看档，不看天体
 *
 * [bodyFrameFor] 的签名里**没有**天体身份、也没有"是否真实皮肤"的参数 ——
 * 这是刻意的：这条规则不允许再按天体分叉。要加新档时才改这个函数，
 * 并且必须同时回答"它的几何在哪个系里"。
 *
 * ## 各档为什么是这个答案
 *
 * | 档 | 输入方向所在系 | 答案 |
 * | --- | --- | --- |
 * | [SurfaceBand.T0_IMPOSTOR]（圆面着色器，1.2°–12°） | 天球系（`SkyBody.direction`） | 换算 |
 * | [SurfaceBand.T1_SPHERE_PROXY]（顶点色球面，12°–60°） | 天球系（顶点是天球系的单位球） | 换算 |
 * | [SurfaceBand.T2_SHELL_BAND]（曲壳面片，60°–85°） | 天体固定系（`SurfaceBandGeometry` 在系内局部系里算） | 恒等 |
 * | [SurfaceBand.T3_TERRAIN]（地形块，≥85°） | 天体固定系（块顶点与锚点都是体坐标） | 恒等 |
 * | [SurfaceBand.T4_TOUCHDOWN]（落地 / 悬停） | 地形块同 T3 | 恒等 |
 */
object SurfaceBandBodyFrame {

    /**
     * 这一档把"档内方向"换成天体固定系方向时该用哪个映射。
     *
     * @param band 表现分带（见 [SurfaceBand]）
     * @param skyToBodyFrame 天球系 → 天体固定系 的映射（由到站船头决定，
     *   生产侧与 `PortholeSpace.skyToBodyFrameOf` 同一份）
     * @return `null` = 该档的几何本来就建在天体固定系里，**不要**再换算一次；
     *   非 `null` = 必须用它把方向换算过去（含光源方向，两者要同一个系）
     */
    fun bodyFrameFor(band: SurfaceBand, skyToBodyFrame: SkyToBodyFrame): SkyToBodyFrame? =
        when (band) {
            SurfaceBand.T0_IMPOSTOR,
            SurfaceBand.T1_SPHERE_PROXY,
            -> skyToBodyFrame

            SurfaceBand.T2_SHELL_BAND,
            SurfaceBand.T3_TERRAIN,
            SurfaceBand.T4_TOUCHDOWN,
            -> null
        }
}
