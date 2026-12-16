package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3

/**
 * 沉浸星图**每一层体积雾的形态**（2026-12-04 负责人需求星图第 1–6 条）。
 *
 * ## 为什么雾要有形态，而不是统一铺满立方体
 *
 * 需求逐条点名了不同的雾：
 *
 * | 层 | 雾的样子 | 为什么 |
 * | --- | --- | --- |
 * | 微波背景辐射 | 只在球壳**内部**，球外不画 | 需求第 1 条：球外的雾逻辑上应被球体遮挡 |
 * | 可观测宇宙 | 弥漫的紫色絮状雾 + 星光光点 | 需求第 3 条 |
 * | 星系团 | 对应光谱的团块雾 + 星系贴图 + 光点 | 需求第 4 条 |
 * | 星系 | 与星系形状接近的盘状雾 | 需求第 5 条 |
 * | 行星系 | 黄道面上一层**薄薄的**雾 | 需求第 6 条 |
 * | 天体 | 天体附近的薄雾（不做主体） | 需求第 6 条 |
 *
 * 同一个"24 块软边片围成的球"画不出这些差别，所以形态是场景数据的一部分，
 * 渲染层只按形态摆片，不再自己判断"这层该长什么样"。
 */
enum class ImmersiveFogShape {

    /** 球状雾团：雾的边界就是球面，球外一块都不摆（微波背景 / 天体附近）。 */
    SPHERE,

    /** 立方体状：铺满整个星图空间（可观测宇宙 / 星系团）。 */
    CUBE,

    /** 盘状：绕一个法线的扁雾盘（星系 / 行星系黄道面）。 */
    DISK,

    /** 絮状：沿若干条随机游走纤维摆片（可观测宇宙的宇宙网）。 */
    FILAMENT,
}

/**
 * 一帧里要画的**体积雾**。
 *
 * ## 坐标系
 *
 * 全部是立方体本地坐标（原点在立方体中心，米）。
 *
 * ## 与 [ImmersiveFogPalette] 的分工
 *
 * 调色板只回答"什么颜色、多浓"；本类回答"摆在哪、多大、什么形态、转多少"。
 * 渲染层把本类转成网格后**只写变换**（位置 / 缩放 / 透明度），不再逐帧重建。
 *
 * @param palette 配色与浓度
 * @param shape 形态（见 [ImmersiveFogShape]）
 * @param centerM 雾的几何中心（米）
 * @param radiusM 雾的包围半径（米）：球面 = 球半径；盘 = 盘半径；立方 = 半边长
 * @param flatten 沿 [axis] 方向的压扁比例（1 = 不压；盘状取 0.08–0.2）
 * @param axis 盘的压扁轴（单位向量，立方体本地坐标）；[ImmersiveFogShape.CUBE] 时忽略
 * @param opacity 整体透明度（0–1）：加载 / 展开过渡里淡入淡出
 * @param seed 确定性抖动种子（同一层每次重建位置一致，雾不会"跳"）
 * @param fitInside `true` = 雾片整体收进单位半径内（选中光圈里的目标雾用；
 *   外围层铺满立方体的雾用 `false`，让边缘互相重叠成连续雾）
 */
data class ImmersiveSceneFog(
    val palette: ImmersiveFogPalette,
    val shape: ImmersiveFogShape = ImmersiveFogShape.CUBE,
    val centerM: Vec3 = Vec3.ZERO,
    val radiusM: Double = 0.5,
    val flatten: Float = 1f,
    val axis: Vec3 = Vec3.UP,
    val opacity: Float = 1f,
    val seed: Long = 0L,
    val fitInside: Boolean = false,
) {

    /** 这一帧要不要画（浓度为 0 或完全透明时不画）。 */
    val visible: Boolean get() = palette.density > 0f && opacity > 0.001f

    /** 调试 / 日志一行。 */
    fun describe(): String =
        "$shape 半径=%.3fm 压扁=%.2f 透明=%.2f 浓度=%.2f".format(radiusM, flatten, opacity, palette.density)

    /** 只用来挂 [of] 这个"按层给形态"的构造入口（见文件末尾）。 */
    companion object
}

/**
 * 创建一个体积雾场景数据（按当前层 / 当前相位给形态）。
 *
 * 这个函数是"哪一层用什么形态"的**唯一口径**：渲染层与调试回执都读它，
 * 不要在别处再写一份 `when (tier)`。
 *
 * @param tier 当前内容层（容器层；壳态传 `COSMIC_MICROWAVE_BACKGROUND`）
 * @param palette 该层的配色
 * @param centerM 雾中心（通常是容器中心 + 平移，米）
 * @param radiusM 雾包围半径（米）
 * @param opacity 整体透明度
 * @param seed 确定性种子
 * @param fitInside `true` = 雾片收进单位半径（选中光圈内）；默认 `false`（铺满立方体）
 */
fun ImmersiveSceneFog.Companion.of(
    tier: ImmersiveTier,
    palette: ImmersiveFogPalette,
    centerM: Vec3,
    radiusM: Double,
    opacity: Float,
    seed: Long,
    fitInside: Boolean = false,
): ImmersiveSceneFog = when (tier) {
    // 需求第 1 条：微波背景的雾只在球壳内部，球外一块都不摆
    ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND -> ImmersiveSceneFog(
        palette = palette,
        shape = ImmersiveFogShape.SPHERE,
        centerM = centerM,
        radiusM = radiusM * MICROWAVE_INNER_FRACTION,
        opacity = opacity,
        seed = seed,
        fitInside = fitInside,
    )
    // 需求第 3 条：可观测宇宙是弥漫的紫色絮状雾
    ImmersiveTier.OBSERVABLE_UNIVERSE -> ImmersiveSceneFog(
        palette = palette,
        shape = ImmersiveFogShape.FILAMENT,
        centerM = centerM,
        radiusM = radiusM,
        opacity = opacity,
        seed = seed,
        fitInside = fitInside,
    )
    // 需求第 4 条：星系团是"一团体积雾 + 星系贴图 + 光点"
    ImmersiveTier.GALAXY_CLUSTER -> ImmersiveSceneFog(
        palette = palette,
        shape = ImmersiveFogShape.CUBE,
        centerM = centerM,
        radiusM = radiusM,
        opacity = opacity,
        seed = seed,
        fitInside = fitInside,
    )
    // 需求第 5 条：星系盘
    ImmersiveTier.GALAXY -> ImmersiveSceneFog(
        palette = palette,
        shape = ImmersiveFogShape.DISK,
        centerM = centerM,
        radiusM = radiusM,
        flatten = GALAXY_DISK_FLATTEN,
        axis = galaxyDiskAxis(seed),
        opacity = opacity,
        seed = seed,
        fitInside = fitInside,
    )
    // 需求第 6 条：黄道面一层薄雾
    ImmersiveTier.PLANETARY_SYSTEM -> ImmersiveSceneFog(
        palette = palette,
        shape = ImmersiveFogShape.DISK,
        centerM = centerM,
        radiusM = radiusM,
        flatten = ECLIPTIC_FLATTEN,
        // 星图没有自身朝向：黄道面取世界水平面（与"星图不旋转"同一口径）
        axis = Vec3.UP,
        opacity = opacity,
        seed = seed,
        fitInside = fitInside,
    )
    ImmersiveTier.CELESTIAL_BODY -> ImmersiveSceneFog(
        palette = palette,
        shape = ImmersiveFogShape.SPHERE,
        centerM = centerM,
        radiusM = radiusM,
        opacity = opacity,
        seed = seed,
        fitInside = fitInside,
    )
}

/**
 * 微波背景球内部的雾包围比例。
 *
 * 0.86：雾的包围球比壳略小；渲染层还会把每个雾片的中心压在 0.45 倍半径内、
 * 片半宽压到 0.35 倍半径，片子外缘因此不会穿出球面。
 * 这是需求第 1 条"球体外不应绘制体积雾"的实现口径。
 */
const val MICROWAVE_INNER_FRACTION: Double = 0.86

/** 星系盘的雾盘压扁比例：盘厚约为半径的 12%。 */
const val GALAXY_DISK_FLATTEN: Float = 0.12f

/** 黄道面雾盘的压扁比例：更薄，需求第 6 条写"薄薄的一层"。 */
const val ECLIPTIC_FLATTEN: Float = 0.06f

/**
 * 星系盘的倾角轴（确定性）：让不同星系看起来不是一个模子倒出来的。
 *
 * 只用两个方向的组合（不引入随机数），同一种子每次一致。
 *
 * @param seed 确定性种子
 */
internal fun galaxyDiskAxis(seed: Long): Vec3 {
    val mixed = ((seed * 6364136223846793005L + 1442695040888963407L) ushr 33).toInt()
    // 默认从正面观察时保留旋臂可读性，玩家仍可绕到侧面看见盘厚。
    val azimuth = (mixed and 0xFFFF).toDouble() / 65535.0 * Math.PI * 2.0
    val tilt = 0.38 + ((mixed ushr 16) and 0xFF).toDouble() / 255.0 * 0.62
    val horizontal = kotlin.math.sin(tilt)
    return Vec3(
        (horizontal * kotlin.math.cos(azimuth)).toFloat(),
        (horizontal * kotlin.math.sin(azimuth)).toFloat(),
        kotlin.math.cos(tilt).toFloat(),
    ).normalized()
}
