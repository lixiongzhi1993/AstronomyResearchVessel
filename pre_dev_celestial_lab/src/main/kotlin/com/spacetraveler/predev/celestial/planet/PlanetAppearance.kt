package com.spacetraveler.predev.celestial.planet

import com.spacetraveler.predev.celestial.color.LinearColor
import com.spacetraveler.predev.celestial.math.Vec3

/** 天体类型：决定渲染器走哪条表面着色分支。 */
enum class SurfaceKind {
    /** 岩石行星：大陆 / 海洋 / 山脉 / 极冠。 */
    ROCKY,

    /** 气态巨行星：纬向带纹 / 涡旋 / 无固体表面。 */
    GAS,

    /** 冰质天体：冰壳 / 裂隙 / 次表面通透。 */
    ICE,
}

/** 预置外观。名字只用于命令行与文件名，不参与渲染分支。 */
enum class PlanetPreset(val commandName: String) {
    EARTHLIKE("earthlike"),
    DESERT("desert"),
    GAS_GIANT("gas-giant"),
    ICE("ice"),
    ;

    companion object {
        /** 按命令行名解析；未知名字抛错并列出可用值。 */
        fun parse(name: String): PlanetPreset =
            entries.firstOrNull { it.commandName.equals(name, ignoreCase = true) }
                ?: error("未知预置 `$name`，可用：${entries.joinToString(", ") { it.commandName }}")
    }
}

/** 大气参数（只描述"边缘光"这一层，还没做体积散射）。 */
data class AtmosphereSpec(
    /** 边缘光颜色（线性）。 */
    val color: LinearColor,
    /** 强度：越大边缘越亮；0 = 没有大气。 */
    val strength: Double,
    /** Fresnel 指数：越大边缘越"窄"（更像致密大气）。 */
    val rimPower: Double,
)

/** 光照参数。方向是**从天体指向光源**的单位向量。 */
data class LightSpec(
    /** 主光方向（单位向量）。 */
    val direction: Vec3,
    /** 主光强度（线性，可 > 1）。 */
    val intensity: Double,
    /** 环境光（线性），决定背光面是否全黑。 */
    val ambient: Double,
)

/**
 * 一颗天体的"外观配方"：所有可调参数集中在这里，渲染器只读它。
 *
 * ## 集成到父项目时的约定
 *
 * 半径在本子项目里归一化为 1；[seaLevel] 等阈值都是**归一化高程**（0–1）。
 * 父项目里用真实半径（米）时，只乘半径，不要改这里的比例参数 ——
 * 否则预研阶段调好的观感会全部漂移。
 *
 * @property palette 语义随 [kind] 变化：
 * - `ROCKY`：深海 / 浅海 / 低地 / 高地 / 峰顶（5 段）
 * - `GAS`：暗带 / 中间调 / 亮带 / 涡旋（4 段，循环使用）
 * - `ICE`：深盆 / 冰架 / 冰原 / 脊线 / 峰顶（5 段）
 */
data class PlanetAppearance(
    val preset: PlanetPreset,
    val seed: Long,
    val kind: SurfaceKind,
    val palette: List<LinearColor>,
    /** 海平面（归一化高程）；`GAS` 不使用。 */
    val seaLevel: Double,
    /** 大尺度地貌频率：越大"大陆"越多。 */
    val continentScale: Double,
    /** 大陆域扭曲强度：越大海岸线越碎。 */
    val continentWarp: Double,
    /** 山脉脊状噪声权重（0–1）。 */
    val ridgeStrength: Double,
    /** 气态带纹频率（`GAS` 使用）。 */
    val bandFrequency: Double,
    /** 带纹湍流强度（`GAS` 使用）。 */
    val bandTurbulence: Double,
    /** 涡旋强度（`GAS` 使用）。 */
    val stormStrength: Double,
    /** 云量（0 = 无云，1 = 全云）。 */
    val cloudCoverage: Double,
    /** 云层频率。 */
    val cloudScale: Double,
    /**
     * 云层颜色（线性）。
     *
     * 默认是地球式白色；金星这类"整颗被硫酸云覆盖"的天体需要偏黄的云色，
     * 所以它必须是配方参数，而不是渲染器里的常量。
     */
    val cloudColor: LinearColor = LinearColor(0.92, 0.95, 1.0),
    /** 次表面通透感（冰 / 浅海），0–1。 */
    val subsurface: Double,
    val atmosphere: AtmosphereSpec,
    val light: LightSpec,
) {
    init {
        require(palette.size >= 4) { "palette 至少 4 段（现在是 ${palette.size}）" }
        require(seaLevel in 0.0..1.0) { "seaLevel 必须在 0–1（现在是 $seaLevel）" }
        require(cloudCoverage in 0.0..1.0) { "cloudCoverage 必须在 0–1（现在是 $cloudCoverage）" }
    }

    /** 主光方向归一化后的副本（调用方不必自己归一化）。 */
    val sunDirection: Vec3 get() = light.direction.normalized()

    companion object {
        /**
         * 按预置生成外观配方。
         *
         * @param seed 显式种子；同一 seed 必须给出同一颗天体。
         */
        fun of(preset: PlanetPreset, seed: Long): PlanetAppearance {
            val light = LightSpec(
                direction = Vec3(0.55, 0.38, 0.74),
                intensity = 1.35,
                ambient = 0.045,
            )
            return when (preset) {
                PlanetPreset.EARTHLIKE -> PlanetAppearance(
                    preset = preset,
                    seed = seed,
                    kind = SurfaceKind.ROCKY,
                    palette = listOf(
                        srgb(6, 24, 58), // 深海
                        srgb(22, 78, 122), // 浅海
                        srgb(42, 92, 52), // 低地
                        srgb(104, 92, 62), // 高地
                        srgb(226, 232, 238), // 峰顶
                    ),
                    seaLevel = 0.46,
                    continentScale = 1.55,
                    continentWarp = 0.85,
                    ridgeStrength = 0.45,
                    bandFrequency = 0.0,
                    bandTurbulence = 0.0,
                    stormStrength = 0.0,
                    // 0.50：42% 时云层实际盖住大半张脸，地球会洗成白球。
                    cloudCoverage = 0.50,
                    cloudScale = 2.35,
                    subsurface = 0.25,
                    atmosphere = AtmosphereSpec(
                        color = srgb(96, 158, 255),
                        strength = 0.95,
                        rimPower = 3.1,
                    ),
                    light = light,
                )

                PlanetPreset.DESERT -> PlanetAppearance(
                    preset = preset,
                    seed = seed,
                    kind = SurfaceKind.ROCKY,
                    palette = listOf(
                        srgb(58, 32, 18), // 深盆
                        srgb(120, 74, 34), // 浅盆
                        srgb(186, 132, 74), // 沙原
                        srgb(150, 108, 66), // 岩地
                        srgb(236, 222, 198), // 高台
                    ),
                    seaLevel = 0.30,
                    continentScale = 1.85,
                    continentWarp = 1.35,
                    ridgeStrength = 0.62,
                    bandFrequency = 0.0,
                    bandTurbulence = 0.0,
                    stormStrength = 0.0,
                    cloudCoverage = 0.10,
                    cloudScale = 3.1,
                    subsurface = 0.0,
                    atmosphere = AtmosphereSpec(
                        color = srgb(255, 176, 120),
                        strength = 0.55,
                        rimPower = 3.6,
                    ),
                    light = light,
                )

                PlanetPreset.GAS_GIANT -> PlanetAppearance(
                    preset = preset,
                    seed = seed,
                    kind = SurfaceKind.GAS,
                    palette = listOf(
                        srgb(92, 64, 46), // 暗带
                        srgb(176, 136, 96), // 中间调
                        srgb(238, 214, 178), // 亮带
                        srgb(214, 156, 106), // 涡旋
                    ),
                    seaLevel = 0.0,
                    continentScale = 0.0,
                    continentWarp = 0.0,
                    ridgeStrength = 0.0,
                    bandFrequency = 8.5,
                    bandTurbulence = 1.55,
                    stormStrength = 0.65,
                    cloudCoverage = 0.0,
                    cloudScale = 0.0,
                    subsurface = 0.0,
                    atmosphere = AtmosphereSpec(
                        color = srgb(255, 206, 160),
                        strength = 0.75,
                        rimPower = 3.9,
                    ),
                    light = light,
                )

                PlanetPreset.ICE -> PlanetAppearance(
                    preset = preset,
                    seed = seed,
                    kind = SurfaceKind.ICE,
                    palette = listOf(
                        srgb(18, 48, 78), // 深盆
                        srgb(58, 122, 154), // 冰架
                        srgb(186, 214, 228), // 冰原
                        srgb(226, 240, 246), // 脊线
                        srgb(252, 254, 255), // 峰顶
                    ),
                    seaLevel = 0.34,
                    continentScale = 1.7,
                    continentWarp = 0.55,
                    ridgeStrength = 0.72,
                    bandFrequency = 0.0,
                    bandTurbulence = 0.0,
                    stormStrength = 0.0,
                    cloudCoverage = 0.22,
                    cloudScale = 2.8,
                    subsurface = 0.75,
                    atmosphere = AtmosphereSpec(
                        color = srgb(150, 214, 255),
                        strength = 1.05,
                        rimPower = 2.7,
                    ),
                    light = light,
                )
            }
        }

        /** 预置里用 8 位 sRGB 写色号，可读性比一串 0–1 小数好。 */
        private fun srgb(red: Int, green: Int, blue: Int): LinearColor =
            LinearColor.fromSrgb255(red, green, blue)
    }
}
