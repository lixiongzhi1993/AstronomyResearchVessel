package com.spacetraveler.surface

/**
 * 换天体时地形槽位池的**生命周期判据**（纯逻辑、无 SDK 依赖，JVM 可测）。
 *
 * ## 为什么这条判据要独立成一个函数
 *
 * 设计 [`landing-and-terrain.md`](../../../../docs/design/landing-and-terrain.md) §6.5 拍板
 * 「槽位**整个会话不销毁**，只换内容」，依据是 `createWithMeshModel` 属于**对象成本**
 * （顶点数涨 60 倍只涨 1.6 倍）—— 销毁重建等于把这份成本再付一遍。
 *
 * 槽位里的三样东西（`MeshResource`、`ModelEntity`、每槽 `ShaderGraphMaterial`）都**不依赖天体**：
 * 地形块的顶点数恒为 `(GRID_QUADS+1)² + 4×GRID_QUADS = 721`，半径只改
 * `replaceWithMeshModel` 的**位置载荷**，不改资源尺寸。
 *
 * 2026-12-10 之前 `TerrainSurfaceRig.attach` 换天体时无条件 `pool.close()`，
 * 于是每换一颗行星就重付 36/64 份建件（BUG-0351）。把判据放在这里，
 * 是为了让这条契约能在 JVM 测试里被断言，而不是只能靠读 rig 的代码推断。
 */
object TerrainSlotLifetime {
    /**
     * 换天体时是否**复用**已建好的槽位。
     *
     * @param builtSlotCount 当前已建成的槽位数（[com.spacetraveler.surface.adapter.TerrainMeshPool.readySlotCount]）
     * @param slotCapacity 目标槽位数（环带 36 / 瓦片流 64，由载体路径决定）
     * @return `true` = 已建满，可原样复用（只藏内容、清占用记账）；
     *   `false` = 没建满（上一次装配被打断 / 失败）或容量无效，必须重建
     */
    fun reuseOnBodyChange(builtSlotCount: Int, slotCapacity: Int): Boolean =
        slotCapacity > 0 && builtSlotCount >= slotCapacity
}
