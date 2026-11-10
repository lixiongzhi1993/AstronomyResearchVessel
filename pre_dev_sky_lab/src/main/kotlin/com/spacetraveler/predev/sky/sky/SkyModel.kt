package com.spacetraveler.predev.sky.sky

import com.spacetraveler.predev.sky.color.LinearColor
import com.spacetraveler.predev.sky.galaxy.GalaxyModel
import com.spacetraveler.predev.sky.math.Vec3
import kotlin.math.acos
import kotlin.math.exp

/**
 * 天球：给定方向，返回该方向的线性光亮度。
 *
 * ## 分层与顺序（顺序即设计）
 *
 * | 层 | 做法 | 决定什么 |
 * | --- | --- | --- |
 * | 深空底色 | 常数 | 夜空不能是绝对黑 |
 * | 弥散光 | 从盘面内对 [GalaxyModel] 做视线积分（[InteriorGalaxySky]） | 银河带的位置 / 宽度 / 亮度梯度 / 旋臂交叉 |
 * | 尘埃（解析） | 与弥散光同一次积分的透射率 | 大暗隙 / 带内黑纹 |
 * | 尘埃（团块） | 太阳附近 2 kpc 内的离散云（[SkyLocalSources]） | 丝状细节 |
 * | 星点 | 按弥散光亮度抽方向（[SkyStarLayer]） | "带里星密、带外星疏"的颗粒感 |
 * | HII 区 / 球状星团 | 沿旋臂抽位置 / 绕银心球分布 | 粉红电离区、晕里的亮团 |
 * | 星系贴片 | 每个成员一颗独立的三维星系（[SkyGalaxyStamp]） | M31 / 麦哲伦云 / 团成员 |
 * | 团内弥漫光 | 团心方向的高斯（只在团模式） | 把成员"粘"在一起 |
 *
 * **顺序敏感**：尘埃压在所有发光体之上（吸收），成员星系压在自己背后的星点上。
 *
 * ## 确定性
 *
 * 所有随机量来自 [com.spacetraveler.predev.sky.math.DeterministicRandom]（一次性分布）
 * 或 [com.spacetraveler.predev.sky.math.CoordinateHash]（逐像素抖动）；
 * 同 seed 同像素，见 `SkyDirectionTest`。
 */
class SkyModel(val parameters: SkyParameters) {

    /** 银道坐标 ↔ 天球坐标的旋转。 */
    val frame: GalacticFrame = GalacticFrame(parameters.poleTiltDegrees, parameters.poleRollDegrees)

    /** 宿主星系的三维模型；星系团模式没有。 */
    val galaxyModel: GalaxyModel? =
        if (parameters.mode == SkyMode.GALAXY) GalaxyModel(parameters.galaxy) else null

    /** 从盘内对 [galaxyModel] 做视线积分。 */
    val interior: InteriorGalaxySky? = galaxyModel?.let { InteriorGalaxySky(parameters, it) }

    /** 太阳附近的离散天体（尘埃团 / HII / 球状星团）。 */
    val localSources: SkyLocalSources? = galaxyModel?.let {
        SkyLocalSources(parameters, it, interior!!.observerKpc)
    }

    /** 天球上的星系（近邻已知星系 / 暗星系 / 团成员）。 */
    val galaxyField: SkyGalaxyField = SkyGalaxyField(parameters, frame)

    /** 可复用的采样结果容器；每个线程各自持有一个（见 [newSample]）。 */
    class SkySample internal constructor() {
        /** 线性光（三通道），不含星点与星系贴片。 */
        val color: DoubleArray = DoubleArray(3)

        /** 尘埃透射率（1 = 完全透明）。 */
        var transmission: Double = 1.0

        /** 亮度（Rec.709），方便外面比较大小。 */
        fun luminance(): Double = 0.2126 * color[0] + 0.7152 * color[1] + 0.0722 * color[2]
    }

    /** 新建一个采样容器（线程安全的前提：不要跨线程共享）。 */
    fun newSample(): SkySample = SkySample()

    /** 采样一个方向上的**平滑层**（弥散光 + 尘埃 + 团内弥漫光，不含点状天体）。 */
    fun sample(direction: Vec3): LinearColor {
        val sample = newSample()
        sampleInto(direction, sample)
        return LinearColor(sample.color[0], sample.color[1], sample.color[2])
    }

    /**
     * 采样平滑层，同时给出尘埃透射率（星点层要用它来"被暗隙吃掉"）。
     *
     * @param out 调用方自备的容器（见 [newSample]），避免逐像素分配
     */
    fun sampleInto(direction: Vec3, out: SkySample) {
        val normalized = direction.normalized()
        out.color[0] = 0.0
        out.color[1] = 0.0
        out.color[2] = 0.0
        out.transmission = 1.0

        val sky = parameters.deepSpaceColor
        when (parameters.mode) {
            SkyMode.GALAXY -> {
                val integrator = interior ?: return
                val modelDirection = frame.toModelDirection(normalized)
                val transmission = integrator.integrate(modelDirection, out.color)
                out.transmission = transmission
                // 深空底色是"相机自己的背景"，不被前景尘埃吸收。
                out.color[0] += sky.r
                out.color[1] += sky.g
                out.color[2] += sky.b
            }

            SkyMode.CLUSTER -> {
                val glow = parameters.intraClusterGlow * clusterGlowProfile(normalized)
                val intraCluster = INTRA_CLUSTER_COLOR
                out.color[0] = sky.r + intraCluster.r * glow
                out.color[1] = sky.g + intraCluster.g * glow
                out.color[2] = sky.b + intraCluster.b * glow
            }
        }
    }

    // ------------------------------------------------------------------
    // 供指标 / 测试 / 集成读取的结构量
    // ------------------------------------------------------------------

    /** 天球上的星系个数（近邻 + 暗星系，或团成员）。 */
    fun galaxyCount(): Int = galaxyField.count()

    /** 团心方向（天球坐标）；星系模式也有值，供对齐用。 */
    fun clusterCoreDirection(): Vec3 = galaxyField.clusterCoreDirection()

    /** 成员星系中心方向（只读快照），供测试检查分布是否向团心聚集。 */
    fun clusterMemberDirections(): List<Vec3> = galaxyField.directions()

    /** 团核心弥漫光的空间分布：`1` 在核心，`0` 在远处。 */
    fun clusterGlowProfile(direction: Vec3): Double {
        val sigma = Math.toRadians(parameters.clusterCoreGlowDegrees) / 2.35
        if (sigma <= 0.0) return 0.0
        val cosAngle = direction.normalized().dot(clusterCoreDirection()).coerceIn(-1.0, 1.0)
        val angle = acos(cosAngle)
        return exp(-(angle * angle) / (2.0 * sigma * sigma))
    }

    /** 银道坐标 → 天球方向（给集成方对齐"银心在哪"用）。 */
    fun directionForGalactic(longitudeDegrees: Double, latitudeDegrees: Double): Vec3 =
        frame.directionForGalactic(longitudeDegrees, latitudeDegrees)

    /** 方向的银道坐标 `(l, b)`（度）。 */
    fun galacticCoordinates(direction: Vec3): Pair<Double, Double> =
        frame.galacticCoordinates(direction)

    private companion object {
        /** 团内弥漫光的颜色（偏黄白，像椭圆星系的光被摊开）。 */
        val INTRA_CLUSTER_COLOR: LinearColor = LinearColor(0.72, 0.66, 0.56)
    }
}
