package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.gpu.HorizonUvBasis

/**
 * 地平线图在世界里的**位置与朝向**：一个中心点 + 两条水平轴。
 *
 * ## 为什么要单独记这个（而不是只记一张贴图）
 *
 * 贴图里存的是"从某个中心、沿某个朝向量出来的仰角"。贴图本身不携带位置信息，
 * 所以片元必须知道「这张图覆盖哪里」才能查对纹素。三件事缺一不可：
 *
 * 1. **中心**：图中心对应 `u = v = 0.5`。重烘时中心会跟着玩家走，旧图配新中心会整体错位半张图。
 * 2. **轴**：方位 0 是"东"，这个"东"是哪条向量由烘焙时决定。换天体 / 换落点后必须同步。
 * 3. **半跨**：由 [HorizonMap.HALF_SPAN_M] 固定，不随图变化，所以不进本类。
 *
 * ## 轴怎么选
 *
 * 与天体自转轴无关（本项目尚未有自转朝向的权威约定），只用"本地切平面里任取一组
 * 正交基"，规则固定、可复现：以天体坐标 `(0,1,0)` 为参考方向（太接近极点时换 `(1,0,0)`），
 * `east = normalize(reference × up)`、`north = up × east`。
 *
 * **规则只对 CPU 可见**：GPU 拿到的是算好的两条向量，所以这条规则一旦改了，
 * 已有贴图仍然自洽（中心与轴一起烘、一起传），不存在"规则变了但图没变"的错配。
 *
 * @param centerBodyM 地图中心（天体坐标系，米）。6.4e6 量级的绝对值只在本类内用 double 处理，
 *   传给着色器前一定先减块锚点（见 [HorizonUvBasis.of]）
 * @param centerDirection 地图中心方向（天体坐标系，单位向量）
 * @param eastBody 地图"东"轴（天体坐标系，单位向量）
 * @param northBody 地图"北"轴（天体坐标系，单位向量）
 * @param bakedAtSerial 烘焙序号（只用于日志与"这次要不要重绑"的判断，不参与坐标）
 */
data class HorizonMapFrame(
    val centerBodyM: DoubleVec3,
    val centerDirection: DoubleVec3,
    val eastBody: DoubleVec3,
    val northBody: DoubleVec3,
    val bakedAtSerial: Long,
) {
    /**
     * 算某个地形块的取样基。
     *
     * @param chunkAnchorBodyM 块锚点（天体坐标系，米）
     * @return 可直接写进材质的取样基
     */
    fun uvBasisFor(chunkAnchorBodyM: DoubleVec3): HorizonUvBasis =
        HorizonUvBasis.of(
            eastBody = eastBody,
            northBody = northBody,
            mapCenterMinusChunkAnchorBodyM = centerBodyM - chunkAnchorBodyM,
        )

    companion object {
        /** 参考方向与本地"上"的夹角余弦上限：超过它说明接近极点，换一个参考轴。 */
        private const val POLE_COS_LIMIT = 0.9

        /**
         * 以给定中心方向建一帧。
         *
         * @param centerDirection 地图中心方向（天体坐标系，会被归一化）
         * @param radiusM 天体半径（米），用来把方向还原成绝对位置
         * @param heightM 中心处地形高度（米，相对海平面）：`centerBodyM = direction × (R + h)`。
         *   它只影响"中心附近几十米的高差"，而一个纹素是 8 m —— 用错高度最多错几个纹素，
         *   但用错**半径**会差千米级，所以这个参数不能省。
         * @param serial 烘焙序号（日志用）
         * @return 地图框架
         */
        fun of(centerDirection: DoubleVec3, radiusM: Double, heightM: Double, serial: Long): HorizonMapFrame {
            val up = centerDirection.normalized()
            val reference =
                if (kotlin.math.abs(up.y) > POLE_COS_LIMIT) DoubleVec3(1.0, 0.0, 0.0) else DoubleVec3(0.0, 1.0, 0.0)
            val east = reference.cross(up).normalized()
            val north = up.cross(east).normalized()
            return HorizonMapFrame(
                centerBodyM = up * (radiusM + heightM),
                centerDirection = up,
                eastBody = east,
                northBody = north,
                bakedAtSerial = serial,
            )
        }
    }
}
