package com.spacetraveler.avatar

import com.spacetraveler.math.LinearRgb

/**
 * 虚拟形象**随身隐形光源**的交付参数（域数据，**不含 SDK 类型**）。
 *
 * ## 为什么需要它
 *
 * 地表 Stage 的间接光只有"天空 + 地面反弹"两段（`SurfaceAmbientLight`）。
 * 2026-11-24 用户反馈：把地面反弹份额抬到 0.40 后**地面附近整体太亮**，
 * 要求"降低地面反光，改为玩家出舱后的角色模型自带隐形光源照亮四周"。
 *
 * 于是把"照亮玩家四周"这件事从**全局 IBL** 换成**挂在形象上的点光源**：
 * - 全局 IBL 抬高会同时照亮整艘船与所有 PBR 面，玩家站远站近都一样亮，没有空间感；
 * - 随身光只照玩家附近（1.5–8 m），走过去才亮、走开就暗 —— 这是"人在场"的因果。
 *
 * ## 单位与坐标
 *
 * - 位置：`Stage` 坐标，形象容器（`scale = 1`）的**局部**米；挂在 `root` 而不是 GLB 那一层，
 *   否则会被 [AvatarRig.DISPLAY_SCALE] 二次缩放。
 * - 强度：`PointLightComponent.intensity` 的单位是**流明（lumens）**（官方 API 注释的
 *   `intensity = 1500f // Measured in lumens`），不是"1–100 的强度档"。
 *   平台只把这盏灯作用在**会受光的材质**（`PhysicallyBasedMaterial`）上；本项目的
 *   地表地形是自写着色器图（`terrainChunk.glsl`，光照在片元里自己算），**不受点光源影响**
 *   —— 所以"照亮地面"只能由 [AvatarLampGlow] 的贴地光池负责，本灯的贡献落在 PBR
 *   实体（飞船 / 形象）上。这条分工见
 *   `docs/changes/2026-11-25-avatar-lamp-and-third-person-stick.md` §2.2。
 */
object AvatarLamp {

    /**
     * 光源在形象局部坐标里的高度（米）。
     *
     * 1.15 m ≈ 1.60 m 身高形象的胸口高度：
     * - 放头顶（1.6 m）会在地上打出一个过亮的小圆斑，像手电筒顶在头上；
     * - 放脚下（0 m）会把船腹与小腿阴影照得极不自然，且离地太近会先烧亮地面。
     *
     * 光源是**隐形**的：它没有 `ModelComponent`，只贡献辐照，不画任何几何。
     */
    const val HEIGHT_M: Float = 1.15f

    /**
     * 点光源的衰减半径（米）。
     *
     * 8 m：足够照亮玩家四周（含走到船腹下方时的机腹）与舱外光柱附近，
     * 又不会把整片地形变成白昼 —— 超过 10 m 就接近"全局补光"，
     * 与"降低地面反光"的初衷相反。
     */
    const val ATTENUATION_RADIUS_M: Float = 8f

    /**
     * 默认强度（**流明**，见 `PointLightComponent.intensity`）。
     *
     * 800 lm ≈ 60 W 白炽灯的亮度：比官方示例（1500 lm / 2 m）弱一档，因为本灯的半径
     * 是 8 m、又挂在胸口，取太亮会把 PBR 的机腹与形象照到泛白。
     *
     * 平台**没有**把这盏灯作用到地表地形上（地形是自写着色器图，见类注释），
     * 所以这个数只影响 PBR 实体；地面亮度由 [AvatarLampGlow] 单独负责，两者不要互相补偿。
     */
    const val DEFAULT_INTENSITY: Float = 800f

    /** 允许的强度下限（0 = 关灯）。 */
    const val MIN_INTENSITY: Float = 0f

    /**
     * 允许的强度上限（原生量纲）。
     *
     * 2000 与太阳平行光的量级同阶（`SystemLightModel` 的白天档就是 2000 lx）；
     * 再大已经不是"随身灯"，而是"把太阳装在口袋里"，扫值时也不需要。
     */
    const val MAX_INTENSITY: Float = 2000f

    /**
     * 随身光的颜色（线性光）：略偏暖的白。
     *
     * `(1.00, 0.94, 0.86)` ≈ 3400 K 的暖白：夜面 / 暮光里给人造光的感觉，
     * 又不会像纯橙光那样把船壳染成单色。与舱内灯、光柱的色温同一族。
     */
    val COLOR: LinearRgb = LinearRgb(1.00f, 0.94f, 0.86f)

    /**
     * 把任意输入夹到合法强度；非有限值按 0（宁可关灯，也不要 NaN 交给原生侧）。
     *
     * @param value 期望强度（原生量纲）
     * @return `0…[MAX_INTENSITY]` 的有限值
     */
    fun clampIntensity(value: Float): Float {
        if (!value.isFinite()) return MIN_INTENSITY
        return value.coerceIn(MIN_INTENSITY, MAX_INTENSITY)
    }
}
