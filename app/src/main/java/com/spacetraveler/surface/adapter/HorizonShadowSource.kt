package com.spacetraveler.surface.adapter

import android.graphics.Bitmap
import android.graphics.Color
import com.pico.spatial.core.ecs.resource.TextureResource
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.HorizonMap
import com.spacetraveler.surface.HorizonMapFrame
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.TerrainHeightField

/**
 * 一次地平线图的**新结果**：三张贴图 + 它们对应的世界位置。
 *
 * 两者必须一起换。只换贴图不换框架 ⇒ 旧中心配新图，阴影整体错位半张图；
 * 只换框架不换贴图 ⇒ 一张图被搬到另一个位置解释，阴影整体乱掉。
 *
 * @param textures 方位顺序的 3 张贴图（0–2 / 3–5 / 6–7）
 * @param frame 图的世界位置；`null` = 这张图与位置无关（取证用的常量图），
 *   材质保留 `.usda` 里的默认取样基
 */
data class HorizonShadowUpdate(
    val textures: List<TextureResource>,
    val frame: HorizonMapFrame?,
)

/**
 * 地形自阴影的数据源（组合根的**唯一**开关，见 `modular-decoupling.mdc` §一）。
 *
 * 领域层与 `TerrainSurfaceRig` 只认这个接口；"烘一张真图"、"绑一张常量图"、
 * "不做自阴影"是三个实现，选哪个只在组合根出现一次。
 *
 * ## 降级约定（设计文档 §5）
 *
 * `null` 返回值一律解释为"这次没变化"，**不是**"关掉自阴影"。关掉只有一种写法：
 * 用 [Disabled]。这样"烘焙失败 / 还没烘好 / 玩家没走动"三种情况的处理完全一样 ——
 * 保留上一张图，无闪、无黑。
 */
interface HorizonShadowSource {
    /**
     * 按当前观察者位置推进一步，必要时产出新图。
     *
     * 实现必须自己判断"要不要重烘"（位移阈值 / 换天体 / 首帧），不要每帧都烘：
     * 这个函数在**主线程每帧**被调，烘焙是 26 万次高度采样的重活。
     *
     * @param observerBodyM 观察者位置（天体坐标系，米）
     * @param body 当前天体尺度（半径 / 种子 / 大气）
     * @param field 当前天体高度场（与碰撞、建块同源）
     * @return 有新图时返回它；没有变化返回 `null`
     */
    fun ensure(observerBodyM: DoubleVec3, body: BodyScale, field: TerrainHeightField): HorizonShadowUpdate?
}

/**
 * 不做自阴影（默认实现）。
 *
 * 返回 `null` 之后，材质的贴图槽保持 `.usda` 里的占位图（全黑），片元取样得到 0 ⇒
 * 仰角 0° ⇒ 阴影项 1 ⇒ 与"没有这个功能"逐像素一致。**不需要任何开关参数**，
 * 这就是设计文档 §2.3 把 0 编码成"没有遮挡"的理由。
 */
object DisabledHorizonShadowSource : HorizonShadowSource {
    override fun ensure(
        observerBodyM: DoubleVec3,
        body: BodyScale,
        field: TerrainHeightField,
    ): HorizonShadowUpdate? = null
}

/**
 * 常量图数据源：三张图全填同一个仰角（**取证专用**，产品路径不用）。
 *
 * ## 它验的是什么
 *
 * B1 判据（设计文档 §7）：把"不可能自然出现"的仰角图塞进去，看画面是否**整片**变暗。
 * 这一步只依赖"贴图绑上了 + 片元解码对 + 阴影项进了直射光"，
 * 与 UV、与烘焙、与太阳走向全都无关 —— 所以它能一次把 SDK 侧的不确定性清完。
 *
 * 选 90°（全遮挡）：仰角 90° 意味着"四周都是垂直墙"，太阳永远在地平线以下，
 * 阴影项恒 0。画面应从"地面正常受光"变成"只剩环境光"（亮度掉约 70%）。
 *
 * ## 为什么 UV 基不写
 *
 * 常量图与位置无关，任何 UV 都取到同一个值，所以 [HorizonShadowUpdate.frame] 给 `null`，
 * 材质保留 `.usda` 里的默认基。这样这一步**只**动贴图一个变量：
 * 如果同时写了基向量，"画面没变"就分不清是贴图没绑上还是基向量写歪了。
 *
 * @param elevationDeg 三张图统一填的仰角（度，0–90）
 * @param textureSize 贴图边长（像素）。64 是实测下限（更小拿不到有效 texel，KB 06 §4.0.9）
 */
class ConstantHorizonShadowSource(
    private val elevationDeg: Float = 90f,
    private val textureSize: Int = 64,
) : HorizonShadowSource {
    /** 已经产出的那次结果（只给一次：`ensure` 被每帧调用，重复绑定没有意义）。 */
    private var produced: HorizonShadowUpdate? = null

    override fun ensure(
        observerBodyM: DoubleVec3,
        body: BodyScale,
        field: TerrainHeightField,
    ): HorizonShadowUpdate? {
        produced?.let { return null }
        val encoded = HorizonMap.encodeElevationDeg(elevationDeg).toInt() and 0xFF
        val bitmap =
            Bitmap.createBitmap(textureSize, textureSize, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.argb(0xFF, encoded, encoded, encoded))
            }
        val texture = TextureResource.create(bitmap)
        return HorizonShadowUpdate(threeTextures(texture), frame = null).also { produced = it }
    }

    /** 同一张常量贴图可以被三张贴图槽共用（采样器设置来自材质，不来自贴图）。 */
    private fun threeTextures(texture: TextureResource): List<TextureResource> =
        List(HORIZON_TEXTURE_SLOTS) { texture }

    private companion object {
        /** 贴图张数：8 个方位 / 每张 3 个 = 3 张（见 `HorizonMap.TEXTURE_COUNT`）。 */
        const val HORIZON_TEXTURE_SLOTS = 3
    }
}
