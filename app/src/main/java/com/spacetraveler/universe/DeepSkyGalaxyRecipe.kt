package com.spacetraveler.universe

import com.spacetraveler.galaxy.ArmCountSource
import com.spacetraveler.galaxy.GalaxyArmCatalog
import com.spacetraveler.galaxy.GalaxyArmLayout
import com.spacetraveler.galaxy.GalaxyFactory
import com.spacetraveler.galaxy.GalaxyParameters
import com.spacetraveler.galaxy.GalaxySeeds
import com.spacetraveler.galaxy.GalaxyShape
import com.spacetraveler.galaxy.KnownGalaxy
import com.spacetraveler.math.DeterministicRandom

/**
 * 把**真实星表**（`DeepSkyCatalog`）里的一个天体接到星系生成算法上。
 *
 * ## 为什么需要这一层
 *
 * `com.spacetraveler.galaxy` 是纯算法包，它不知道 OpenNGC / Abell 这些星表的存在；
 * 而星表里有"形态、角径、轴比、位置角"这类**显示上最值钱的**信息。
 * 这个文件是两者的**唯一接缝**：星表字段 → [GalaxyParameters] 配方。
 *
 * 于是同一颗星系在三处用的是同一份配方：
 *
 * | 用在哪 | 取什么 |
 * | --- | --- |
 * | 天球图集贴片（`DeepSkyAtlas`） | 按**形态格**烘的代表性星系（[tileRecipeOf]） |
 * | 跃迁目标的三维点云模型（`GalaxyModelRig`） | 按该天体的身份取（[recipeOf]） |
 * | 进入后的内部天球（`InteriorSkyRadiance`，`GalaxySkyModel` 的继任者） | 同上，必须与贴片同 id 同配方 |
 *
 * ## 依赖方向
 *
 * 本文件**允许** import `com.spacetraveler.galaxy`（纯算法在下），
 * 但**不允许** import `com.pico.spatial.*` / `android.*` —— 它要能被 JVM 单测直接调。
 *
 * ## 单位
 *
 * 星表侧的长轴 / 短轴是**角分**，位置角是**度**；配方侧长度是 **kpc**、角度是**度**。
 * 两者只在 [armScaleOf] 里发生一次换算（角分 → 度 → 无量纲缩放），其余字段不跨单位。
 */
object DeepSkyGalaxyRecipe {

    /**
     * 本项目"整片天空"的总 seed。
     *
     * 取值是 ASCII "SPACETRA"（0x53 0x50 0x41 0x43 0x45 0x54 0x52 0x41）：
     * 只要这个数不变，同一颗星表天体在任何设备、任何启动顺序下都生成同一颗星系。
     * **改这个数等于换一个宇宙**（所有星系都会变），除策划要求外不要动。
     */
    const val SKY_WORLD_SEED: Long = 0x5350414345545241L

    /**
     * 配方随机流的域常量：把"形态参数"与"星点 / 尘埃"两条流分开。
     *
     * 不分开时，改一个形态参数会连带让星点全部错位（见 `GalaxySampler` 文件头的同一条教训）。
     */
    private const val SHAPE_STREAM_SALT: Long = 0x1D8E4E27C7BC3B1FL

    /**
     * 图集格的配方随机流域常量。
     *
     * 与星表天体的流分开：图集格是"每类形态一个代表"，不该与某颗真实星系共用随机序列。
     */
    private const val TILE_STREAM_SALT: Long = 0x6A09E667F3BCC908L

    /**
     * 星表名字里的已知星系编号（小写）→ `GalaxyArmCatalog` 的 id。
     *
     * 星表里的名字形如 `M31 Andromeda Galaxy` / `NGC 5128`，
     * 这里把常见别名折到子项目那张 11 颗近邻星系表上，好让 M31 用它自己的
     * 两条主臂 + 10 kpc 环，而不是随机抽一个条数。
     *
     * 只收"一定同一天体"的别名（NGC 编号按 NED 的对应关系），不做模糊匹配：
     * 匹配错了会让一颗星系长成另一颗的样子，这种错误在画面上几乎无法归因。
     */
    private val KNOWN_ID_ALIASES: Map<String, String> = mapOf(
        "m31" to "m31",
        "ngc224" to "m31",
        "m33" to "m33",
        "ngc598" to "m33",
        "m51" to "m51",
        "ngc5194" to "m51",
        "m81" to "m81",
        "ngc3031" to "m81",
        "m83" to "m83",
        "ngc5236" to "m83",
        "m87" to "m87",
        "ngc4486" to "m87",
        "m101" to "m101",
        "ngc5457" to "m101",
        "m104" to "m104",
        "ngc4594" to "m104",
        "cena" to "cena",
        "ngc5128" to "cena",
        "lmc" to "lmc",
        "smc" to "smc",
    )

    /**
     * 星表名字 → 已知星系 id（`GalaxyArmCatalog` 的键）。
     *
     * 名字里的空白被忽略（`M 31` 与 `M31` 等价），大小写不敏感。
     * 匹配三样：整名、第一个词、去掉空格后的第二个词；都查不到返回 `null`。
     *
     * @param name 星表显示名（例如 `M31 Andromeda Galaxy`）
     * @return `GalaxyArmCatalog` 里存在的 id；不是已知近邻星系时为 `null`
     */
    fun knownIdOf(name: String): String? {
        val compact = name.lowercase().filter { !it.isWhitespace() }
        // 先试"整名去空格"（例如 "m31andromedagalaxy" 不会命中，但 "ngc5128" 会）
        KNOWN_ID_ALIASES[compact]?.let { return if (GalaxyArmCatalog.known(it) != null) it else null }
        // 再试打头的那个编号词（"m31 andromeda..." → "m31"）
        val firstToken = name.trim().split(' ', '\t').firstOrNull()?.lowercase()
        if (firstToken != null) {
            KNOWN_ID_ALIASES[firstToken]?.let { return if (GalaxyArmCatalog.known(it) != null) it else null }
        }
        // 最后试前两个词拼起来（"cen a" → "cena"）
        val tokens = name.trim().split(' ', '\t')
        if (tokens.size >= 2) {
            val pair = (tokens[0] + tokens[1]).lowercase()
            KNOWN_ID_ALIASES[pair]?.let { return if (GalaxyArmCatalog.known(it) != null) it else null }
        }
        return null
    }

    /**
     * 该天体的**身份键**：已知近邻星系用星表 id，其余用完整名字（小写）。
     *
     * 身份键决定 seed，因此同一个天体换一次排序、换一次加载顺序都还是同一颗星系。
     *
     * @param deepSky 星表天体
     * @return 身份键（非空）
     */
    fun identityOf(deepSky: DeepSkyObject): String =
        knownIdOf(deepSky.name) ?: deepSky.name.lowercase()

    /**
     * 该天体的星系 seed（64 位）。
     *
     * @param deepSky 星表天体
     * @param worldSeed 整片天空的总 seed，默认 [SKY_WORLD_SEED]
     */
    fun seedOf(deepSky: DeepSkyObject, worldSeed: Long = SKY_WORLD_SEED): Long =
        GalaxySeeds.forCatalogue(worldSeed, identityOf(deepSky))

    /**
     * 形态大类（`GalaxyShape`）。
     *
     * ## 星表形态不够用时会怎样
     *
     * OpenNGC 的 `Hubble` 只有类与阶段，没有"大设计 / 絮状"这一维，所以按阶段码推断：
     *
     * | 阶段码 | 字母 | 判为 |
     * | --- | --- | --- |
     * | 0–2 | a / ab / b | 大设计旋涡（臂紧、对比强） |
     * | 3–5 | bc / c / cd | 多臂旋涡（臂松、长短不一） |
     * | 6–7 | d / m | 絮状旋涡（臂短而碎） |
     *
     * 没有形态记录时按类型给一个**最常见**的样子，而不是随机：
     * 星系对 / 三重 → 多臂（视觉上像两三个亮核）；
     * 星系群 / 星系团 → 椭圆（整团被一个巨大弥漫光包住）；
     * 其余星系 → 絮状（晚型占多数）。
     *
     * @param deepSky 星表天体
     * @return 形态大类
     */
    fun shapeOf(deepSky: DeepSkyObject): GalaxyShape {
        val morphology = deepSky.morphology ?: return shapeOfType(deepSky.type)
        return when (morphology.galaxyClass) {
            GalaxyClass.ELLIPTICAL -> GalaxyShape.ELLIPTICAL
            GalaxyClass.LENTICULAR -> GalaxyShape.LENTICULAR
            GalaxyClass.BARRED_SPIRAL -> GalaxyShape.BARRED_SPIRAL
            GalaxyClass.IRREGULAR -> GalaxyShape.IRREGULAR
            GalaxyClass.UNKNOWN -> shapeOfType(deepSky.type)
            GalaxyClass.SPIRAL -> when (morphology.stage.coerceIn(0, 7)) {
                in 0..2 -> GalaxyShape.GRAND_DESIGN_SPIRAL
                in 3..5 -> GalaxyShape.MULTI_ARM_SPIRAL
                else -> GalaxyShape.FLOCCULENT_SPIRAL
            }
        }
    }

    /**
     * 按**天体类型**给形态（只用于"形态列缺记录"的情形）。
     *
     * @param type 深空类型
     * @return 形态大类
     */
    private fun shapeOfType(type: DeepSkyType): GalaxyShape = when (type) {
        DeepSkyType.GALAXY_PAIR,
        DeepSkyType.GALAXY_TRIPLE,
        DeepSkyType.GALAXY_GROUP,
        -> GalaxyShape.MULTI_ARM_SPIRAL
        DeepSkyType.GALAXY_CLUSTER -> GalaxyShape.ELLIPTICAL
        else -> GalaxyShape.FLOCCULENT_SPIRAL
    }

    /**
     * 角径缩放：让"同类星系也有大有小"，同时不让 M31 变成三倍大的银河。
     *
     * 公式与子项目 `GalaxyFactory.build(known, seed)` 完全一致
     * （`cbrt(角径° / 1.2)` 夹到 `0.75–1.45`）：立方根是因为角径跨越两个数量级，
     * 线性折算会让大星系大得离谱、小星系缩成一个点。
     *
     * @param majorAxisArcmin 长轴（角分）；非正值按 1′ 处理
     */
    private fun armScaleOf(majorAxisArcmin: Float): Double =
        Math.cbrt((majorAxisArcmin.coerceAtLeast(0.1f) / 60.0).coerceIn(0.1, 12.0) / 1.2)
            .coerceIn(0.75, 1.45)

    /**
     * 星表天体 → 星系配方（**唯一入口**，三处显示都调它）。
     *
     * 已知近邻星系走 `GalaxyFactory.build(known, seed)`：形态、条数、二级结构（环 / 臂刺 / 潮汐尾）
     * 都按实测写死，seed 只决定星点与尘埃的"脏点"。
     * 其余天体走"按形态 + seed 随机"，同 seed 同配方。
     *
     * @param deepSky 星表天体
     * @param worldSeed 整片天空的总 seed，默认 [SKY_WORLD_SEED]
     * @return 该天体的星系配方
     */
    fun recipeOf(deepSky: DeepSkyObject, worldSeed: Long = SKY_WORLD_SEED): GalaxyParameters {
        val seed = seedOf(deepSky, worldSeed)
        val known: KnownGalaxy? = knownIdOf(deepSky.name)?.let { GalaxyArmCatalog.known(it) }
        if (known != null) return GalaxyFactory.build(known, seed)

        val shape = shapeOf(deepSky)
        // 形态参数的随机流与星点 / 尘埃分开：改形态不会让星点整体错位。
        val random = DeterministicRandom(seed xor SHAPE_STREAM_SALT)
        val layout = GalaxyArmLayout.randomFor(shape, random)
        return GalaxyFactory.build(
            shape = shape,
            layout = layout,
            seed = seed,
            random = random,
            armScale = armScaleOf(deepSky.majorAxisArcmin),
        )
    }

    /**
     * 图集某一格**该烘成哪颗星系**（形态图集 0–25 格）。
     *
     * ## 为什么图集也要过配方
     *
     * 图集是"远处星系长什么样"的唯一像素来源（天球外层与团成员都从这里取）。
     * 以前每格是解析函数画的（`deepSkyTileIntensity`），形状与真实星系的三层结构（弥散光 /
     * 尘埃 / 星点）无关；现在每格烘一颗**真正的**配方星系，远处星系与贴脸时的模型才像同一个宇宙。
     *
     * ## 每格的形态约定
     *
     * | 格 | 形态 | 阶段码含义 |
     * | --- | --- | --- |
     * | 0–7 | 椭圆 | 椭率 E0–E7（E0 球，E7 很扁） |
     * | 8–15 | 无棒旋涡 | 阶段 Sa–Sm（螺距由紧到松） |
     * | 16–23 | 棒旋 | 阶段 SBa–SBm |
     * | 24 | 透镜 | — |
     * | 25 | 不规则 | — |
     *
     * 26–31 不是星系（辉光 / 星团 / 星云），返回 `null`，仍由解析函数烘。
     *
     * @param tileIndex 图集格号（`deepSkyTileOf` / `tileOfGalaxyMorphology` 的输出）
     * @param worldSeed 整片天空的总 seed
     * @return 该格的配方；非星系格返回 `null`
     */
    fun tileRecipeOf(tileIndex: Int, worldSeed: Long = SKY_WORLD_SEED): GalaxyParameters? {
        if (tileIndex !in 0..TILE_IRREGULAR) return null
        val seed = GalaxySeeds.forCatalogue(worldSeed, "atlas-tile-$tileIndex")
        val random = DeterministicRandom(seed xor TILE_STREAM_SALT)

        // 每格的形态、条数、螺距都是**显示约定**：图集要一眼能分出"这是哪一类"，
        // 所以同类格子之间只差阶段码决定的那一维（椭率 / 螺距），不让 seed 再抽条数。
        val (shape, layout, stage) = when (tileIndex) {
            in TILE_ELLIPTICAL_BASE until TILE_SPIRAL_BASE ->
                Triple(GalaxyShape.ELLIPTICAL, NO_ARMS_LAYOUT, tileIndex - TILE_ELLIPTICAL_BASE)
            in TILE_SPIRAL_BASE until TILE_BARRED_SPIRAL_BASE -> {
                val stage = tileIndex - TILE_SPIRAL_BASE
                val shape = when (stage) {
                    in 0..2 -> GalaxyShape.GRAND_DESIGN_SPIRAL
                    in 3..5 -> GalaxyShape.MULTI_ARM_SPIRAL
                    else -> GalaxyShape.FLOCCULENT_SPIRAL
                }
                Triple(shape, layoutOfStage(stage, barred = false), stage)
            }
            in TILE_BARRED_SPIRAL_BASE until TILE_LENTICULAR -> {
                val stage = tileIndex - TILE_BARRED_SPIRAL_BASE
                Triple(GalaxyShape.BARRED_SPIRAL, layoutOfStage(stage, barred = true), stage)
            }
            TILE_LENTICULAR -> Triple(GalaxyShape.LENTICULAR, NO_ARMS_LAYOUT, 0)
            else -> Triple(GalaxyShape.IRREGULAR, ONE_ARM_LAYOUT, 0)
        }

        val built = GalaxyFactory.build(
            shape = shape,
            layout = layout,
            seed = seed,
            random = random,
            armScale = 1.0,
        )
        return when (shape) {
            // 椭圆的"阶段"就是椭率：E0 正圆、E7 的轴比约 0.3。
            // `GalaxyFactory` 只给 0.72–1.0 的随机扁度，图集需要能分出 E0 与 E7，所以在这里覆盖。
            GalaxyShape.ELLIPTICAL -> built.copy(bulgeFlattening = 1.0 - 0.10 * stage)
            // 阶段码 → 螺距：Sa 紧（8.5°）、Sm 松（22.5°）。这是图集"由紧到松"那一行的唯一区别。
            GalaxyShape.GRAND_DESIGN_SPIRAL,
            GalaxyShape.MULTI_ARM_SPIRAL,
            GalaxyShape.BARRED_SPIRAL,
            GalaxyShape.FLOCCULENT_SPIRAL,
            -> built.copy(armPitchDegrees = 8.5 + 2.0 * stage)
            else -> built
        }
    }

    /**
     * 图集格的旋臂布局（条数按阶段给）。
     *
     * 条数不随机：图集格是"这一类长什么样"的代表，随机条数会让每次重新生成都换一个样子，
     * 而这两格的区别本来只应该体现在螺距上。
     *
     * @param stage 阶段码 0–7
     * @param barred 是否棒旋（棒旋多一条臂间短臂，视觉上更"碎"）
     */
    private fun layoutOfStage(stage: Int, barred: Boolean): GalaxyArmLayout {
        val major = if (stage <= 3) 2 else 3
        val minor = when {
            barred -> 1
            stage <= 2 -> 0
            stage <= 5 -> 2
            else -> 3
        }
        return GalaxyArmLayout(
            majorArmCount = major,
            minorArmCount = minor,
            minorContrast = if (minor == 0) 0.0 else 0.30,
            source = ArmCountSource.MORPHOLOGY,
            reference = "形态图集的阶段码约定（${if (barred) "棒旋" else "旋涡"}）",
        )
    }

    /** 没有旋臂的布局（椭圆 / 透镜）。 */
    private val NO_ARMS_LAYOUT = GalaxyArmLayout(
        majorArmCount = 0,
        minorArmCount = 0,
        minorContrast = 0.0,
        source = ArmCountSource.MORPHOLOGY,
        reference = "椭圆 / 透镜：没有旋臂",
    )

    /** 一条臂的布局（不规则星系：一条棒 / 一段臂）。 */
    private val ONE_ARM_LAYOUT = GalaxyArmLayout(
        majorArmCount = 1,
        minorArmCount = 0,
        minorContrast = 0.0,
        source = ArmCountSource.MORPHOLOGY,
        reference = "不规则：一条棒 / 一段臂",
    )
}
