package com.spacetraveler.porthole

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3

/**
 * 把**整层"天"**的比例推到地表地形之外（BUG-0373）。
 *
 * ## 为什么这些层需要"推远"而不是"重建"
 *
 * 天球上每一层的顶点位置都是 `方向 × 半径` **直接烘**进网格的：
 *
 * | 层 | 烘法 | 出处 |
 * | --- | --- | --- |
 * | 银河带球 / 闪光壳 | 球面半径 = `skyRadiusM` / `skyCoverRadiusM` | `createStarfieldEntity` / `createSkyCoverMesh` |
 * | 星点 / 晕圈 / 轻量 / 程序化星点 | `direction × radiusM` | `StarPointMesh` 等 |
 * | 天体圆面 | `direction × radiusM`（四边形） | `createBodyImpostorMeshModel` |
 * | 轨道线 / 逃逸圈 / 世界视界线 | `direction × radiusM`（细长四边形带） | `OrbitRingMesh` |
 *
 * 材质统一是"读深度 + 不写深度"，于是**它们能否被地形挡住，完全取决于"地形比它们近"**。
 * 地表世界的天球半径沿用舱内那档（10 m），而地形画到 69–103 km —— 不变式正好相反：
 * 这些层在近处通过深度测试，画在地面**前面**（2026-12-12 真机截图：暖黄轨道线
 * 100% 落在地形区域里、小天体盘面挂在山坡上）。
 *
 * 等比缩放与重建网格在画面上完全等价（角度不变、只有距离变），代价只是一次
 * `TransformComponent` 写入；逐档重建会在起降过程中卡 0.5 s（KB C36 的内存账）。
 * 这条"缩放代替重建"的做法沿用 BUG-0217 对四次穹顶的结论，只是这里覆盖到天球上
 * 其余的全部层。
 *
 * ## 哪些层不在这个清单里
 *
 * ① 按实体位姿摆的层（星尘、行星球面代理、导航标记）：它们的位置与半径都由位姿决定，
 * 缩放会把半径和距离一起放大，画出来是"离得更远但更大"；② 中心恒星的光球 / 辉光 / 射流：
 * 只在大视角（≥ 12°）出现，贴地带看不到。两类的处理见 `docs/bugs/BUG-0373` 的「未覆盖」。
 *
 * @param world 世界级装配（`SharedUniverseWorld`）
 * @param scale 等比缩放；`1` = 网格自带半径。必须 > 0 且有限
 */
internal fun applySkyLayerScaleToWorld(world: SharedUniverseWorld, scale: Float) {
    if (!(scale > 0f) || !scale.isFinite()) return
    scaleSkyLayerEntity(world.sphere, scale)
    scaleSkyLayerEntity(world.starPoints, scale)
    scaleSkyLayerEntity(world.starHalos, scale)
    scaleSkyLayerEntity(world.lightStarPoints, scale)
    scaleSkyLayerEntity(world.proceduralStarPoints, scale)
    scaleSkyLayerEntity(world.deepSky, scale)
    scaleSkyLayerEntity(world.voidGalaxies, scale)
    scaleSkyLayerEntity(world.bodies, scale)
    scaleSkyLayerEntity(world.glare?.root, scale)
    // 逃逸圈 / 世界视界线：顶点是"Stage 方向 × 半径"（不进 `rotatingEntities`），
    // 但同样画在天球半径上，贴地时一样会浮在地面上方
    scaleSkyLayerEntity(world.escape, scale)
    scaleSkyLayerEntity(world.horizon, scale)
    for (groupIndex in world.orbitGroups.indices) {
        scaleSkyLayerEntity(world.orbitGroups[groupIndex], scale)
    }
    scaleSkyLayerEntity(world.cover?.entity, scale)
}

/**
 * 给一个"顶点已烘在半径上、实体在原点"的层写等比缩放。
 *
 * 拿不到 `TransformComponent`（实体构造方式变了 / 已拆）时**什么都不做**：
 * 推远失败只会让这一层重新落回地形里，不该让整帧渲染停摆。
 *
 * @param entity 目标实体；`null` 直接返回（层还没建 / 已退役）
 * @param scale 等比缩放；`1` = 网格自带半径
 */
internal fun scaleSkyLayerEntity(entity: Entity?, scale: Float) {
    if (entity == null) return
    val transform = entity.components[TransformComponent::class.java] ?: return
    runCatching { transform.setScaleVector(Vector3(scale, scale, scale)) }
        .onFailure {
            Log.w(
                TAG_SKY_LAYER_SCALE,
                "PORTHOLE-SPACE: 天空层缩放写入失败（缩放=${"%.3f".format(scale)}）" +
                    " -> ${it.javaClass.simpleName}: ${it.message}",
            )
        }
}

/**
 * 本文件的日志标签。
 *
 * 与 `PortholeSpace` 共用 `TAG_PORTHOLE_SPACE` 的**语义**（同一条链路要能一起 grep 出来），
 * 但常量名必须不同 —— 包里已经有一份同名的 `internal const val`。
 */
private const val TAG_SKY_LAYER_SCALE = TAG_PORTHOLE_SPACE
