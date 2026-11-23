package com.spacetraveler.surface.gpu

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.HorizonMap

/**
 * 地形自阴影（地平线图）在**某一个地形块**上的取样基：把片元的 object 空间位置
 * 映射成地平线图的贴图坐标。
 *
 * ## 为什么需要它（而不是在着色器里现算）
 *
 * `Custom Function` 拿不到 `sampler`，地平线图只能在节点图里采样（KB 06 §4.0.3）。
 * 节点图里没有"减去一个向量"以外的便利，所以这里把整个映射**预先折叠成 6 个数**：
 *
 * ```
 * u = dot(fragPos, eastScaled) + biasU
 * v = dot(fragPos, northScaled) + biasV
 * ```
 *
 * 其中 `fragPos` 是块内相对坐标（object 空间，米），`eastScaled = 东向 / SPAN_M`。
 * 折叠的依据是 `dot(fragPos + 偏移, 东向) / SPAN_M + 0.5`
 * = `dot(fragPos, 东向 / SPAN_M) + (dot(偏移, 东向) / SPAN_M + 0.5)`：
 * 乘性部分对所有块相同，加性部分逐块不同 —— 于是节点图只需要 2 个点积 + 2 个加法。
 *
 * ## 坐标系与单位
 *
 * - `eastBody` / `northBody`：**天体固定系**单位向量，构成地图的水平轴。
 *   方位下标从「东」往「北」量，与 [HorizonMap.AZIMUTH_OFFSETS] 一致。
 * - `eastScaledBody` / `northScaledBody`：上面两个方向除以 [HorizonMap.SPAN_M]，单位 1/米。
 * - `biasU` / `biasV`：无量纲，已含 `+0.5`（贴图中心对应 `u = v = 0.5`）。
 *
 * @param eastBody 地图"东"轴（天体坐标系，单位向量）
 * @param northBody 地图"北"轴（天体坐标系，单位向量）
 * @param eastScaledBody `eastBody / SPAN_M`（1/米）
 * @param northScaledBody `northBody / SPAN_M`（1/米）
 * @param biasU U 方向的加性偏移（无量纲）
 * @param biasV V 方向的加性偏移（无量纲）
 */
data class HorizonUvBasis(
    val eastBody: DoubleVec3,
    val northBody: DoubleVec3,
    val eastScaledBody: DoubleVec3,
    val northScaledBody: DoubleVec3,
    val biasU: Double,
    val biasV: Double,
) {
    companion object {
        /**
         * 由地图中心相对块锚点的偏移算出整套取样基。
         *
         * @param eastBody 地图"东"轴（天体坐标系，单位向量）
         * @param northBody 地图"北"轴（天体坐标系，单位向量）
         * @param mapCenterMinusChunkAnchorBodyM 地图中心 − 块锚点（天体坐标系，米）。
         *   **不是**地图中心本身：6.4e6 量级的大数进 float32 会被量化到米级，
         *   而这里只需要相对量，差值本身只有几千米。
         * @return 可直接写进材质的取样基
         */
        fun of(
            eastBody: DoubleVec3,
            northBody: DoubleVec3,
            mapCenterMinusChunkAnchorBodyM: DoubleVec3,
        ): HorizonUvBasis {
            val invSpan = 1.0 / HorizonMap.SPAN_M
            val offsetEastM = mapCenterMinusChunkAnchorBodyM.dot(eastBody)
            val offsetNorthM = mapCenterMinusChunkAnchorBodyM.dot(northBody)
            return HorizonUvBasis(
                eastBody = eastBody,
                northBody = northBody,
                eastScaledBody = eastBody * invSpan,
                northScaledBody = northBody * invSpan,
                // +0.5：贴图中心（地图中心）落在 u = v = 0.5，与 `HorizonMap.texelIndex` 同式。
                // 偏移取**反号**：fragPos 是相对块锚点的，块锚点又相对地图中心偏移，
                // 所以片元的地图坐标 = fragPos + 偏移，折叠到 uv 上就是减去偏移项。
                biasU = 0.5 - offsetEastM * invSpan,
                biasV = 0.5 - offsetNorthM * invSpan,
            )
        }
    }
}
