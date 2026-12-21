package com.spacetraveler.surface.cloud

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.smoothstep

/**
 * 一份可以直接写进 **GPU 天空穹顶**着色器（`surfaceSky`）的参数。
 *
 * ## 它比 [CloudDomeParams] 多了什么
 *
 * 云穹顶只画云（加法叠在顶点色天空之上）；天空穹顶要在**同一次片元**里把
 * 大气渐变与云合成，所以还需要渐变的两端：
 *
 * ```
 * out = mix(horizonSky, zenithSky, smoothstep(0, 12°, 仰角)) × 透射率 + 散射
 * ```
 *
 * ## 为什么天顶色是派生值而不是独立字段
 *
 * `zenithSky = horizonSky × zenithShares` 与顶点色天空穹顶、环境光贴图用的是**同一条**
 * 公式（`AtmosphereSky.shareAt`）。存两个独立颜色迟早出现"穹顶一套、环境光一套"的错位，
 * 所以这里只存份额，天顶色按需求一次（与 `GroundSkyLook.zenith` 同一条理由）。
 *
 * @property cloud 云层参数（太阳方向 / 光照 / 眼高 / 云量 / 时间；协议与云穹顶逐字相同）
 * @property horizonSky 地平线处的天空色（线性光）。用地形雾色**同一份**值，
 *   这样地平线上"地形消隐处"与"天空起始处"逐分量相接；阴天压暗不参与（云自己会压暗天空）
 * @property zenithShares 天顶相对地平线的逐通道份额（0–1；无大气时三通道相等）
 */
data class SurfaceSkyDomeParams(
    val cloud: CloudDomeParams,
    val horizonSky: LinearRgb,
    val zenithShares: LinearRgb,
) {

    /**
     * 天顶处的天空色（线性光）= 地平线色 × 逐通道份额。
     *
     * 夹在 `[0, 1]`：份额与地平线色都可能因浮点累积略超 1，而着色器输出超 1
     * 在加法混合下会让整片天顶饱和成白色（正是这次要修的现象）。
     */
    val zenithSky: LinearRgb
        get() =
            LinearRgb(
                (horizonSky.red * zenithShares.red).coerceIn(0f, 1f),
                (horizonSky.green * zenithShares.green).coerceIn(0f, 1f),
                (horizonSky.blue * zenithShares.blue).coerceIn(0f, 1f),
            )

    /** 一行读数：调试日志用（与 `cloud status` 的云参数行并列）。 */
    fun describe(): String =
        "地平线天空=(${"%.3f".format(horizonSky.red)}, ${"%.3f".format(horizonSky.green)}, " +
            "${"%.3f".format(horizonSky.blue)}) " +
            "天顶天空=(${"%.3f".format(zenithSky.red)}, ${"%.3f".format(zenithSky.green)}, " +
            "${"%.3f".format(zenithSky.blue)}) " + cloud.describe()

    companion object {

        /**
         * 由云参数与天空两端组装（**纯函数**，可 JVM 单测）。
         *
         * @param cloud 本帧云参数（[CloudDomeParams.of] 的产物）
         * @param horizonSky 地平线处的天空色（线性光；**不含**阴天压暗）
         * @param zenithShares 天顶逐通道份额（[com.spacetraveler.surface.AtmosphereSky.zenithShares]）
         * @return 一份可直接写端口的参数
         */
        fun of(cloud: CloudDomeParams, horizonSky: LinearRgb, zenithShares: LinearRgb): SurfaceSkyDomeParams =
            SurfaceSkyDomeParams(
                cloud = cloud,
                horizonSky = LinearRgb(
                    horizonSky.red.coerceIn(0f, 1f),
                    horizonSky.green.coerceIn(0f, 1f),
                    horizonSky.blue.coerceIn(0f, 1f),
                ),
                zenithShares = LinearRgb(
                    zenithShares.red.coerceIn(0f, 1f),
                    zenithShares.green.coerceIn(0f, 1f),
                    zenithShares.blue.coerceIn(0f, 1f),
                ),
            )
    }
}
