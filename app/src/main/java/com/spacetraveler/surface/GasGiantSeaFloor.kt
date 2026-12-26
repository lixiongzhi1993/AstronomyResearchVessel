package com.spacetraveler.surface

import com.spacetraveler.atmosphere.GasGiantDescent
import com.spacetraveler.atmosphere.GasGiantSeaSkin
import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind

/**
 * 站在**光谱海面**上的气巨 / 冰巨地表外观（P2-B10 第二阶段，2026-11-30）。
 *
 * ## 为什么需要这一层
 *
 * 气巨的出舱落点不是岩石，而是**流体层顶（10 bar）那张光学面**。地表侧
 * （`TerrainSurfaceRig`）原先只认岩质，`SurfaceWorldRig.attach` 对非岩质直接
 * `return false`，于是 `EgressGate` 永远停在 `BLOCKED_TERRAIN`（"这里站不住"）。
 *
 * 物理上"站得住"是成立的：舱内早就在用一张**恒 0 的伪高度场**
 * （`TerrainHeightField.flat`，见 `landing-and-terrain.md` §11 #10）做碰撞与落点判定，
 * 接触面 = 流体层顶。出舱只是把同一张场拿去做地形网格 —— 海面本来就是平的。
 *
 * ## 颜色的唯一来源
 *
 * 脚下这片"地"必须与 T2 窗面看到的**同一片海**（原则 2 的"同一片地表"）。
 * 所以色板**不在这里另起一套**，直接取 [GasGiantSeaSkin.palette]（p0 海面 / p1 亮部 /
 * p2 云受光 / p3 云暗部 / p4 云墙），与 `SurfaceBandAssembly.withGasGiantSeaPalette`
 * 喂给 GPU 窗面的是同一份。
 *
 * 条带色板（`PlanetPreset.GAS_GIANT`）只保留给 T0 圆盘与 T1 球面代理 ——
 * 那是"从太空看这颗星"的颜色，不是"站在云顶上看脚下"的颜色。
 */
object GasGiantSeaFloor {

    /**
     * 出舱时脚下这片海的地表外观。
     *
     * @param kind 表面类别（只接受 [PlanetSurfaceKind.GAS_GIANT] / [PlanetSurfaceKind.ICE_GIANT]）
     * @param body 天体尺度（种子决定光谱色，气候档决定云量）
     * @return 条带外观的副本，色板换成光谱海色板
     */
    fun appearanceOf(kind: PlanetSurfaceKind, body: BodyScale): PlanetAppearance {
        val skin = skinOf(kind, body)
        return PlanetAppearanceSource.appearanceOf(kind, body).copy(palette = skin.palette)
    }

    /**
     * 气巨地表的**白昼天空色**：云墙色（线性光）。
     *
     * 站在流体层顶上抬头看到的是不透明的云墙，不是蓝色天空。
     * 传给 `groundSkyLook(daySky = …)` 之后，穹顶基色 / 地表雾色 / 环境光三处一起换色，
     * 不会出现"地面是灰白海面、天空是地球蓝"的错位。
     *
     * @param kind 表面类别
     * @param body 天体尺度（种子决定云墙色）
     */
    fun daySkyColorOf(kind: PlanetSurfaceKind, body: BodyScale): LinearRgb {
        val wall = skinOf(kind, body).cloudWall
        return LinearRgb(wall.r.toFloat(), wall.g.toFloat(), wall.b.toFloat())
    }

    /**
     * 该天体是不是"可站在流体层顶"的气态天体。
     *
     * 地表侧只用这一个判据决定是否走光谱海分支，不要在别处再写一遍
     * `kind == GAS_GIANT || kind == ICE_GIANT`。
     */
    fun isSeaFloor(kind: PlanetSurfaceKind): Boolean =
        kind == PlanetSurfaceKind.GAS_GIANT || kind == PlanetSurfaceKind.ICE_GIANT

    /** 光谱海配方（色板 + 下降剖面的唯一入口，与 T2 窗面同一个构造）。 */
    private fun skinOf(kind: PlanetSurfaceKind, body: BodyScale): GasGiantSeaSkin =
        GasGiantSeaSkin.of(body.appearanceSeed, GasGiantDescent.forPlanet(kind))
}
