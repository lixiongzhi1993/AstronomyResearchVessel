package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalaxyArmLayout
import com.spacetraveler.galaxy.GalaxyFactory
import com.spacetraveler.galaxy.GalaxyParameters
import com.spacetraveler.galaxy.GalaxySeeds
import com.spacetraveler.galaxy.GalaxyShape
import com.spacetraveler.math.DeterministicRandom

/**
 * 星系稳定 id → **星系配方**（`GalaxyBake` / `GalaxyCloudBuilder` 的输入）。
 *
 * ## 为什么需要它
 *
 * 程序化星系只有一个 id（`WarpTarget.id`，例如 `galaxy:ahead-2`），
 * 而贴脸模型要的是一整份 [GalaxyParameters]。`DeepSkyGalaxyRecipe` 那条路
 * 从星表天体出发（有真实形态 / 角径），这里没有星表记录，只能**由 id 派生**。
 *
 * 于是同一颗星系在三处共用一份配方：
 * 内部天球（`InteriorSkyRadiance`，经 `GalaxySkyRadianceSource` 进贴图）、远处贴片（`GalacticSkyLayout` 的顶点色）、
 * 贴脸模型（本文件）。三者的形态判定都读 [GalacticSkyLayout.morphologyOfGalaxy]，
 * 所以"远处看成椭圆、贴脸变成旋涡"不会发生。
 *
 * ## 依赖方向
 *
 * 本文件允许 import `com.spacetraveler.galaxy`（纯算法在下），不允许 import
 * `com.pico.spatial.*` / `android.*` —— 它要能被 JVM 单测直接调。
 *
 * ## 随机从哪来
 *
 * seed 走 [GalaxySeeds.forCatalogue]（与星表天体同一条派生链），
 * 于是"同一个 id 在任何设备、任何启动顺序下都是同一颗星系"。
 */
object GalaxyModelRecipe {

    /**
     * 形态参数的随机流域常量。
     *
     * 与点云 / 尘埃的随机流分开：改一次形态参数不该让整片星点错位
     * （`GalaxySampler` 文件头记的同一条教训）。
     */
    private const val SHAPE_STREAM_SALT: Long = 0x2545F4914F6CDD1DL

    /**
     * 程序化星系的整体角径缩放。
     *
     * 与 `GalacticSkyLayout` 的顶点亮度同一条口径：程序化星系不比真实星系大，
     * 所以不给随机缩放（`1.0`）。真的需要"有大有小"时改这里，别在调用点传参 ——
     * 三处显示必须同时变，否则模型与贴片对不上。
     */
    private const val ARM_SCALE = 1.0

    /**
     * 取一个程序化星系的配方。
     *
     * @param galaxyId 星系稳定 id（`WarpTarget.id`）；空串按"未知星系"处理，仍给同一份配方
     * @return 该星系的配方；同 id 永远同一份
     */
    fun of(galaxyId: String): GalaxyParameters {
        val seed = GalaxySeeds.forCatalogue(IDENTITY_SALT, galaxyId)
        val shape = shapeOf(galaxyId)
        val random = DeterministicRandom(seed xor SHAPE_STREAM_SALT)
        val layout = GalaxyArmLayout.randomFor(shape, random)
        val recipe = GalaxyFactory.build(
            shape = shape,
            layout = layout,
            seed = seed,
            random = random,
            armScale = ARM_SCALE,
        )
        if (recipe.armCount == 0) return recipe
        // 臂数多、螺距角过小时，倾斜投影会让连续亮脊看起来像同心环。
        // 只限制程序化配方的缠绕程度，星点、尘带、远近视图共用修正后的参数。
        val pitch = recipe.armPitchDegrees + 1.9 * (recipe.armCount - 2)
        return recipe.copy(
            armPitchDegrees = pitch,
            armPitchDriftDegrees = recipe.armPitchDriftDegrees.coerceAtLeast(15.0 - pitch),
        )
    }

    /**
     * 该星系的形态大类（与 `GalacticSkyLayout.morphologyOfGalaxy` 同源）。
     *
     * 椭圆走椭圆分支，其余一律按**多臂旋涡**：程序化星系没有星表阶段码，
     * 而多臂是最常见的晚型样子，贴脸时也最容易看出旋臂结构。
     *
     * @param galaxyId 星系稳定 id
     */
    fun shapeOf(galaxyId: String): GalaxyShape =
        when (GalacticSkyLayout.morphologyOfGalaxy(galaxyId).galaxyClass) {
            GalaxyClass.ELLIPTICAL -> GalaxyShape.ELLIPTICAL
            else -> GalaxyShape.MULTI_ARM_SPIRAL
        }

    /**
     * 身份键的域盐：与星表天体（`DeepSkyGalaxyRecipe.identityOf`）分开。
     *
     * 不分开的话，一个程序化 id 恰好与某个星表名字相同时会生成同一颗星系 ——
     * 那种"两颗星系长得一模一样"在画面上无法归因。
     */
    private const val IDENTITY_SALT: Long = 0x50524F43454455L
}
