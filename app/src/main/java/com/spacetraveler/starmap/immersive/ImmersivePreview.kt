package com.spacetraveler.starmap.immersive

import com.spacetraveler.universe.blackbodySrgb
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 选中光圈里**加载出来的东西**长什么样（2026-12-04 需求星图第 3–7 条）。
 *
 * ## 为什么预览必须由"真实子结构"生成
 *
 * 需求反复写"点一个光点 → 光圈里加载出对应结构 → 再展开撑满立方体"。如果预览
 * 是另画一套示意图，就会出现"光圈里是一个旋涡、展开后是别的星系团"这种换脸。
 * 所以预览的几何**直接来自该结构的子结构表**（星系团的子结构 = 星系，行星系的
 * 子结构 = 天体），尺寸统一归一化到 `[-1, 1]` 的单位球，渲染层只按光圈半径缩放。
 *
 * ## 单位
 *
 * 本类所有坐标是**归一化坐标**（−1..1，单位球）；渲染层乘光圈半径即可，不含米。
 * 这样同一份预览既能画在 21 cm 的光圈里，也能画在 HUD-2 的 6 cm 缩略图里。
 *
 * ## 确定性
 *
 * 抖动全部由 [seed] 决定，同一结构每次点开位置一致（不会"每次点开都是新的星云"）。
 */
enum class ImmersivePreviewKind {

    /** 只有球壳（微波背景）：球面由选中球画，预览不带点。 */
    SPHERE,

    /** 宇宙网：稀疏光点 + 纤维雾。 */
    UNIVERSE_WEB,

    /** 星系团：雾 + 星系贴片 + 少量亮光点。 */
    CLUSTER_WISP,

    /** 星系：盘状光点（真实星场 / 螺旋兜底）。 */
    GALAXY_DISK,

    /** 行星系：轨道环 + 天体小球。 */
    ORBIT_SYSTEM,

    /** 天体：一颗球（带条带）。 */
    CELESTIAL_BODY,
}

/**
 * 预览里的一个光点。
 *
 * @param x 归一化 X（−1..1）
 * @param y 归一化 Y（−1..1）
 * @param z 归一化 Z（−1..1）
 * @param color 颜色（sRGB）
 * @param radius 半径（相对预览半径的比例，0.005 ≈ 21 cm 光圈上的 1 mm 光点）
 */
data class ImmersivePreviewPoint(
    val x: Float,
    val y: Float,
    val z: Float,
    val color: ImmersiveFogColor,
    val radius: Float,
)

/**
 * 预览里的一条轨道环。
 *
 * @param radius 轨道半径（相对预览半径的比例，0..1）
 * @param color 环色（sRGB）
 * @param thickness 环线宽（相对预览半径的比例）
 */
data class ImmersivePreviewOrbit(
    val radius: Float,
    val color: ImmersiveFogColor,
    val thickness: Float,
)

/**
 * 预览里的一片**星系二维贴图**（星系团内部用）。
 *
 * @param x 归一化 X
 * @param y 归一化 Y
 * @param z 归一化 Z
 * @param size 贴片半边长（相对预览半径的比例）
 * @param color 颜色（sRGB）
 * @param spinRad 绕视线方向的滚转角（弧度，确定性）
 */
data class ImmersivePreviewSprite(
    val x: Float,
    val y: Float,
    val z: Float,
    val size: Float,
    val color: ImmersiveFogColor,
    val spinRad: Float,
)

/**
 * 预览里那颗天体球的画法。
 *
 * @param color 基色（sRGB）
 * @param banded `true` = 画水平条带（气态行星 / 恒星）
 * @param seed 条带相位种子
 */
data class ImmersivePreviewBody(
    val color: ImmersiveFogColor,
    val banded: Boolean,
    val seed: Long,
)

/**
 * 一份完整的预览模型。
 *
 * @param kind 预览形态（决定渲染层怎么摆雾）
 * @param palette 该结构的雾配色
 * @param points 光点（归一化坐标）
 * @param orbits 轨道环
 * @param sprites 星系贴片
 * @param body 天体球；`null` = 不画球
 * @param seed 确定性种子
 */
data class ImmersivePreview(
    val kind: ImmersivePreviewKind,
    val palette: ImmersiveFogPalette,
    val points: List<ImmersivePreviewPoint> = emptyList(),
    val orbits: List<ImmersivePreviewOrbit> = emptyList(),
    val sprites: List<ImmersivePreviewSprite> = emptyList(),
    val body: ImmersivePreviewBody? = null,
    val seed: Long = 0L,
) {

    /** 有没有需要画的几何（纯球壳预览也算"有"：球由选中球层画）。 */
    val isEmpty: Boolean
        get() = points.isEmpty() && orbits.isEmpty() && sprites.isEmpty() && body == null
}

/**
 * 由"被选中的结构 + 它的真实子结构"生成预览模型（纯函数）。
 */
object ImmersivePreviewFactory {

    /** 星系盘最多画多少点：光圈 20 cm 上 720 点已能读成旋臂，再多人眼看不出。 */
    const val GALAXY_POINT_BUDGET: Int = 720

    /** 星系团最多画多少片星系贴图。 */
    const val CLUSTER_SPRITE_BUDGET: Int = 28

    /** 行星系最多画多少条轨道。 */
    const val ORBIT_BUDGET: Int = 8

    /**
     * 生成预览。
     *
     * @param structure 被选中的结构
     * @param children 它的子结构（星系团 → 星系；行星系 → 天体；可空）
     * @param palette 该结构的雾配色（由光谱算出）
     */
    fun of(
        structure: ImmersiveStructure,
        children: List<ImmersiveStructure>,
        palette: ImmersiveFogPalette,
    ): ImmersivePreview {
        val seed = seedOf(structure.id)
        val base = dotColorOf(structure)
        return when (structure.tier) {
            ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND -> ImmersivePreview(
                kind = ImmersivePreviewKind.SPHERE,
                palette = palette,
                seed = seed,
            )
            ImmersiveTier.OBSERVABLE_UNIVERSE -> universePreview(children, palette, base, seed)
            ImmersiveTier.GALAXY_CLUSTER -> clusterPreview(children, palette, base, seed)
            ImmersiveTier.GALAXY -> galaxyPreview(children, palette, base, seed)
            ImmersiveTier.PLANETARY_SYSTEM -> systemPreview(children, palette, base, seed)
            ImmersiveTier.CELESTIAL_BODY -> bodyPreview(structure, base, seed)
        }
    }

    // ------------------------------------------------------------ 各层预览

    /** 宇宙网：光点就是星系团区域，位置直接取自子结构（真实方向）。 */
    private fun universePreview(
        children: List<ImmersiveStructure>,
        palette: ImmersiveFogPalette,
        base: ImmersiveFogColor,
        seed: Long,
    ): ImmersivePreview {
        val points = children.map { child ->
            val direction = normalizedOrFallback(child)
            ImmersivePreviewPoint(
                x = direction.x * 0.92f,
                y = direction.y * 0.92f,
                z = direction.z * 0.92f,
                color = dotColorOf(child),
                radius = UNIVERSE_DOT_FRACTION,
            )
        }
        return ImmersivePreview(
            kind = ImmersivePreviewKind.UNIVERSE_WEB,
            palette = palette,
            points = points,
            seed = seed,
        )
    }

    /** 星系团：星系贴片 + 少量亮光点。 */
    private fun clusterPreview(
        children: List<ImmersiveStructure>,
        palette: ImmersiveFogPalette,
        base: ImmersiveFogColor,
        seed: Long,
    ): ImmersivePreview {
        val random = DeterministicRandom(seed)
        val sprites = children.take(CLUSTER_SPRITE_BUDGET).map { child ->
            val direction = normalizedOrFallback(child)
            // 位置沿真实方向，但把半径压到 0.75 内：贴片外缘不要贴住光圈边
            val radial = 0.22f + 0.53f * random.nextFloat()
            ImmersivePreviewSprite(
                x = direction.x * radial,
                y = direction.y * radial,
                z = direction.z * radial,
                size = 0.05f + 0.05f * random.nextFloat(),
                color = dotColorOf(child).lerp(base, 0.35f),
                spinRad = random.nextFloat() * PI.toFloat() * 2f,
            )
        }
        // 亮光点：星系贴片之间再撒一些"更远的成员"，让团看起来有纵深
        val points = ArrayList<ImmersivePreviewPoint>(CLUSTER_EXTRA_DOTS)
        repeat(CLUSTER_EXTRA_DOTS) {
            val direction = random.onSphere()
            val radial = 0.25f + 0.7f * random.nextFloat()
            points += ImmersivePreviewPoint(
                x = direction.x * radial,
                y = direction.y * radial,
                z = direction.z * radial,
                color = base.lerp(WHITE, 0.55f),
                radius = CLUSTER_DOT_FRACTION,
            )
        }
        return ImmersivePreview(
            kind = ImmersivePreviewKind.CLUSTER_WISP,
            palette = palette,
            points = points,
            sprites = sprites,
            seed = seed,
        )
    }

    /**
     * 星系：优先用真实子结构（行星系）的面内位置；没有子结构时用确定性螺旋兜底。
     *
     * 兜底也必须是**纯函数**：星图在星表尚未就绪时不能画一颗空白球。
     */
    private fun galaxyPreview(
        children: List<ImmersiveStructure>,
        palette: ImmersiveFogPalette,
        base: ImmersiveFogColor,
        seed: Long,
    ): ImmersivePreview {
        val points = ArrayList<ImmersivePreviewPoint>(GALAXY_POINT_BUDGET)
        if (children.size >= MIN_SPIRAL_FROM_CHILDREN) {
            for (child in children) {
                val direction = normalizedOrFallback(child)
                points += ImmersivePreviewPoint(
                    x = direction.x,
                    y = direction.y * GALAXY_THICKNESS,
                    z = direction.z,
                    color = dotColorOf(child),
                    radius = GALAXY_CHILD_DOT_FRACTION,
                )
            }
        }
        // 补足到预算：沿两条对数螺旋撒点（同一份种子每次一致）
        val random = DeterministicRandom(seed)
        val remaining = GALAXY_POINT_BUDGET - points.size
        repeat(remaining) {
            val arm = if (it % 2 == 0) 0.0 else PI
            val t = random.nextFloat()
            val radial = 0.16f + 0.82f * sqrt(t)
            val angle = (arm + radial * SPIRAL_TWIST_RAD + random.nextFloat() * 0.35f).toFloat()
            val thickness = (random.nextFloat() - 0.5f) * GALAXY_THICKNESS * (1.2f - radial * 0.6f)
            val tint = base.lerp(
                WHITE,
                (0.55f - radial * 0.45f).coerceIn(0f, 0.6f),
            )
            points += ImmersivePreviewPoint(
                x = (radial * cos(angle)).toFloat(),
                y = thickness,
                z = (radial * sin(angle)).toFloat(),
                color = tint,
                radius = GALAXY_STAR_DOT_FRACTION * (0.7f + 0.6f * random.nextFloat()),
            )
        }
        return ImmersivePreview(
            kind = ImmersivePreviewKind.GALAXY_DISK,
            palette = palette,
            points = points,
            seed = seed,
        )
    }

    /** 行星系：轨道环 + 天体小球；轨道半径来自子结构（天体）的真实轨道比例。 */
    private fun systemPreview(
        children: List<ImmersiveStructure>,
        palette: ImmersiveFogPalette,
        base: ImmersiveFogColor,
        seed: Long,
    ): ImmersivePreview {
        val orbits = ArrayList<ImmersivePreviewOrbit>(ORBIT_BUDGET)
        val points = ArrayList<ImmersivePreviewPoint>(ORBIT_BUDGET)
        for (child in children.take(ORBIT_BUDGET + 1)) {
            val fraction = child.orbitFraction.coerceIn(ORBIT_MIN_FRACTION, 1.0).toFloat()
            val color = dotColorOf(child).lerp(base, 0.45f)
            orbits += ImmersivePreviewOrbit(
                radius = fraction,
                color = color.lerp(base, 0.35f),
                thickness = ORBIT_THICKNESS_FRACTION,
            )
            // 天体在轨道上的位置：用子结构真实方向投到水平面，保留"谁在哪"
            val direction = normalizedOrFallback(child)
            val radial = sqrt(direction.x * direction.x + direction.z * direction.z)
            val azimuth = if (radial < 1e-4f) 0f else kotlin.math.atan2(direction.z, direction.x)
            points += ImmersivePreviewPoint(
                x = (fraction * cos(azimuth)).toFloat(),
                y = 0f,
                z = (fraction * sin(azimuth)).toFloat(),
                color = dotColorOf(child),
                radius = BODY_DOT_FRACTION,
            )
        }
        return ImmersivePreview(
            kind = ImmersivePreviewKind.ORBIT_SYSTEM,
            palette = palette,
            points = points,
            orbits = orbits,
            seed = seed,
        )
    }

    /** 天体：一颗球 + 条带。 */
    private fun bodyPreview(
        structure: ImmersiveStructure,
        base: ImmersiveFogColor,
        seed: Long,
    ): ImmersivePreview = ImmersivePreview(
        kind = ImmersivePreviewKind.CELESTIAL_BODY,
        palette = ImmersiveFog.paletteFor(structure),
        body = ImmersivePreviewBody(
            color = base,
            banded = structure.spectrumKelvin != null,
            seed = seed,
        ),
        seed = seed,
    )

    // ------------------------------------------------------------ 工具

    /**
     * 子结构相对自身容器中心的方向（归一化）。
     *
     * 子结构的 `centerM` 已经是立方体本地坐标；这里只用到方向，所以先减容器中心是
     * 更准确的，但预览不知道容器中心 —— 用原点近似的误差只影响几个百分点的构图。
     */
    private fun normalizedOrFallback(structure: ImmersiveStructure): Vec3Local {
        val length = sqrt(
            structure.centerM.x * structure.centerM.x +
                structure.centerM.y * structure.centerM.y +
                structure.centerM.z * structure.centerM.z,
        )
        if (length < 1e-5f) {
            return Vec3Local(0f, 0f, 1f)
        }
        return Vec3Local(
            structure.centerM.x / length,
            structure.centerM.y / length,
            structure.centerM.z / length,
        )
    }

    /** 光点颜色：有光谱用黑体色，没有光谱用该层基色；统一提亮一点。 */
    fun dotColorOf(structure: ImmersiveStructure): ImmersiveFogColor {
        val kelvin = structure.spectrumKelvin
        val base = if (kelvin != null) {
            val (red, green, blue) = blackbodySrgb(kelvin)
            ImmersiveFogColor(red, green, blue)
        } else {
            ImmersiveFog.baselineOf(structure.tier)
        }
        return base.lerp(WHITE, 0.22f)
    }

    /** 结构 id → 确定性种子（`String.hashCode` 足够，且与 JVM 版本无关）。 */
    fun seedOf(id: String): Long = id.hashCode().toLong() * 0x5DEECE66DL + 0xBL

    // ------------------------------------------------------------ 常量

    /** 宇宙网光点半径比例。 */
    private const val UNIVERSE_DOT_FRACTION: Float = 0.008f

    /** 星系团额外光点数。 */
    private const val CLUSTER_EXTRA_DOTS: Int = 84

    /** 星系团光点半径比例。 */
    private const val CLUSTER_DOT_FRACTION: Float = 0.006f

    /** 子结构数量达到它才认为"这是真实的盘"，否则补螺旋兜底。 */
    private const val MIN_SPIRAL_FROM_CHILDREN: Int = 12

    /** 星系盘厚（归一化半径的比例）。 */
    private const val GALAXY_THICKNESS: Float = 0.10f

    /** 螺旋臂扭转角（弧度）：2.4 ≈ 137°，两臂绕一圈多一点，读起来像旋涡。 */
    private const val SPIRAL_TWIST_RAD: Float = 2.4f

    /** 星系内子结构（行星系）光点 / 兜底星点半径比例。 */
    private const val GALAXY_CHILD_DOT_FRACTION: Float = 0.007f
    private const val GALAXY_STAR_DOT_FRACTION: Float = 0.0045f

    /** 轨道环最内半径比例（防止天体挤在中心重叠）。 */
    private const val ORBIT_MIN_FRACTION: Double = 0.12

    /** 轨道线宽（相对预览半径）。 */
    private const val ORBIT_THICKNESS_FRACTION: Float = 0.004f

    /** 行星系里天体小球半径比例。 */
    private const val BODY_DOT_FRACTION: Float = 0.012f

    private val WHITE = ImmersiveFogColor(1f, 1f, 1f)
}

/** 预览工厂内部用的三元组（不引入 SDK 类型）。 */
private data class Vec3Local(val x: Float, val y: Float, val z: Float)

/**
 * 确定性伪随机数（xorshift64*）：预览抖动不能用 `Random()`，否则每次点开都变样。
 *
 * @param seed 任意种子
 */
private class DeterministicRandom(seed: Long) {

    private var state: Long = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed

    /** 下一个 64 位。 */
    private fun next(): Long {
        var x = state
        x = x xor (x ushr 12)
        x = x xor (x shl 25)
        x = x xor (x ushr 27)
        state = x
        return x * 2685821657736338717L
    }

    /** [0, 1) 的 float。 */
    fun nextFloat(): Float = ((next() ushr 40).toInt() and 0xFFFFFF) / 16777216f

    /** 单位球面上一个方向。 */
    fun onSphere(): Vec3Local {
        val z = nextFloat() * 2f - 1f
        val angle = nextFloat() * (2f * PI.toFloat())
        val radial = sqrt((1f - z * z).coerceAtLeast(0f))
        return Vec3Local(radial * cos(angle), z, radial * sin(angle))
    }
}
