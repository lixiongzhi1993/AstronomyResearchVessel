package com.spacetraveler.surface.gpu

import com.spacetraveler.celestial.terrain.LandformKind
import com.spacetraveler.celestial.terrain.LandformRecipe
import com.spacetraveler.surface.Landforms

/**
 * 着色器里的**一个地貌槽**：`(强度, 特征尺度, 密度)` 三连。
 *
 * ## 为什么是一个 vec3 而不是三个标量端口
 *
 * `planetSurface.glsl` 用 `vec3` 形参收地貌（`psLfCrater` / `psLfCanyon` / …），
 * 一个槽对应一个 `float3` 端口；拆成三个标量会让端口数从 5 个涨到 15 个，
 * 而 `inputs:Default_N` 是**按声明顺序**映射到 GLSL 形参的（KB 06 §4.0.4），
 * 端口越多，"顺序错一位"这种静默错误的机会越多。
 *
 * ## 单位与取值
 *
 * - [strength01]：最大起伏占天体振幅（`±amplitudeM`）的比例，`(0, 0.5]`；
 *   `<= 0` 表示**这一槽没有地貌**（GLSL 里立刻 `return 0.0`，零开销）
 * - [featureScaleM]：特征尺度（米）：坑 / 火山的晶格边长、峡谷噪声波长、沙丘脊波长
 * - [density01]：晶格里有特征的比例（`0–1`）；**峡谷 / 沙丘不读它**（着色器里对应形参的 z 分量被忽略，
 *   端口仍如实写配方里的值，便于日志回读，不伪造 0）
 *
 * @param strength01 强度（天体振幅的比例）
 * @param featureScaleM 特征尺度（米）
 * @param density01 密度（0–1）
 */
data class LandformSlot(
    val strength01: Double,
    val featureScaleM: Double,
    val density01: Double,
) {

    /** 这一槽是否真的有地貌（着色器同一判据：`strength01 > 0`）。 */
    val isActive: Boolean get() = strength01 > 0.0

    /** 端口的 x 分量（强度）。float32 足够：色板 / 振幅本来就只有 24 位有效位。 */
    val x: Float get() = strength01.toFloat()

    /**
     * 端口的 y 分量（特征尺度，米）。
     *
     * float32 在 5.6e5 m（类地峡谷 560 km）处的 ulp ≈ 0.03 m ——
     * 相对误差 5e-8，对"晶格边长"这种量完全无意义，所以不必走双端口。
     */
    val y: Float get() = featureScaleM.toFloat()

    /** 端口的 z 分量（密度）。峡谷 / 沙丘的成形公式不读它（端口如实透传配方值）。 */
    val z: Float get() = density01.toFloat()

    companion object {
        /** 空槽：`strength01 = 0` ⇒ 着色器直接返回 0（`.usda` 里的默认值也是它）。 */
        val NONE: LandformSlot = LandformSlot(0.0, 0.0, 0.0)
    }
}

/**
 * 五槽地貌的**端口写法**：与 `planetSurface.glsl` 的五个 `vec3` 形参一一对应。
 *
 * ## 槽位为什么是固定的
 *
 * 着色器把"坑 / 谷 / 锥 / 丘"四类公式写死成五个槽（大坑、中坑、峡谷、火山、沙丘），
 * 每类的**盐**也是常量（`PS_LF_SALT_CRATER_LARGE` 等）。盐决定坑心落在哪一格，
 * 盐错了就是"看得见的坑与撞得到的坑不是同一个"（`landing-and-terrain.md` §5.5）。
 * 所以槽位不是"按顺序塞"，而是**按语义认领**：
 *
 * | 槽 | 认领规则 |
 * | --- | --- |
 * | [craterLarge] | 陨石坑，且 `salt == Landforms.CRATER_SALT_LARGE` |
 * | [craterSmall] | 陨石坑，且 `salt == Landforms.CRATER_SALT_SMALL` |
 * | [canyon] | 第一条峡谷 |
 * | [volcano] | 第一条火山 |
 * | [dune] | 第一条沙丘 |
 *
 * ## [exact] 是 GPU 判据的一部分
 *
 * 配方里出现"第二个峡谷 / 第二个火山 / 第二个沙丘 / 盐不符的坑"时，五槽装不下，
 * 着色器会**少算**一类地貌 —— 那正是"画出来是平的、撞上去有坑"的形态。
 * 这时 [exact] 为 `false`，`PlanetSurfaceRecipe.supportsGpuPath` 直接拒绝接管、
 * 退回 CPU 光栅（判据写在 `PlanetSurfaceLandformPortsTest`）。
 *
 * @param craterLarge 大坑槽
 * @param craterSmall 中坑槽
 * @param canyon 峡谷槽
 * @param volcano 火山槽
 * @param dune 沙丘槽
 * @param exact 这五个槽能否**精确**表达这份配方（`false` = 必须退回 CPU）
 */
data class LandformPorts(
    val craterLarge: LandformSlot = LandformSlot.NONE,
    val craterSmall: LandformSlot = LandformSlot.NONE,
    val canyon: LandformSlot = LandformSlot.NONE,
    val volcano: LandformSlot = LandformSlot.NONE,
    val dune: LandformSlot = LandformSlot.NONE,
    val exact: Boolean = true,
) {

    /** 是否至少有一槽有地貌（决定日志里打"无地貌"还是"地貌=…"）。 */
    val anyActive: Boolean
        get() =
            craterLarge.isActive || craterSmall.isActive || canyon.isActive ||
                volcano.isActive || dune.isActive

    companion object {
        /** 没有任何地貌（`.usda` 里五个端口的默认值同此）。 */
        val NONE: LandformPorts = LandformPorts()
    }
}

/**
 * 把一串 [LandformRecipe] 装进五个 GPU 槽（纯函数，无副作用、可单测）。
 *
 * @param recipes 地貌配方（`Landforms.of` 的产出；顺序不影响结果）
 * @return 五槽写法 + 是否精确（见 [LandformPorts.exact]）
 */
fun landformPortsOf(recipes: List<LandformRecipe>): LandformPorts {
    if (recipes.isEmpty()) return LandformPorts.NONE
    var exact = true
    var craterLarge = LandformSlot.NONE
    var craterSmall = LandformSlot.NONE
    var canyon: LandformSlot? = null
    var volcano: LandformSlot? = null
    var dune: LandformSlot? = null
    for (recipe in recipes) {
        val slot = LandformSlot(recipe.strength01, recipe.featureScaleM, recipe.density01)
        when (recipe.kind) {
            LandformKind.CRATER_FIELD ->
                when (recipe.salt) {
                    Landforms.CRATER_SALT_LARGE -> {
                        // 同一种盐出现两次：GPU 只有一槽，第二份会被丢掉 ⇒ 不精确
                        if (craterLarge.isActive) exact = false else craterLarge = slot
                    }
                    Landforms.CRATER_SALT_SMALL -> {
                        if (craterSmall.isActive) exact = false else craterSmall = slot
                    }
                    // 未知的盐：GPU 常量里没有它，坑心会算到别的格子 ⇒ 不精确
                    else -> exact = false
                }
            LandformKind.CANYON -> if (canyon == null) canyon = slot else exact = false
            LandformKind.VOLCANO -> if (volcano == null) volcano = slot else exact = false
            LandformKind.DUNE -> if (dune == null) dune = slot else exact = false
        }
    }
    return LandformPorts(
        craterLarge = craterLarge,
        craterSmall = craterSmall,
        canyon = canyon ?: LandformSlot.NONE,
        volcano = volcano ?: LandformSlot.NONE,
        dune = dune ?: LandformSlot.NONE,
        exact = exact,
    )
}
