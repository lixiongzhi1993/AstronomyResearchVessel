package com.spacetraveler.surface

import com.spacetraveler.celestial.terrain.LandformKind
import com.spacetraveler.celestial.terrain.LandformRecipe
import com.spacetraveler.celestial.terrain.TerrainLandformField
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.universe.fnv1a64

/**
 * 把一组**地貌成形器**接到既有地形途径上：`基础途径 + 地貌偏移`。
 *
 * ## 为什么是"装饰"而不是第五条 `TerrainRelief`
 *
 * `TerrainRelief` 回答的是"形状**从哪来**"（程序化频带 / 真实 DEM / 两者混合）。
 * 地貌（坑 / 谷 / 锥 / 丘）回答的是"形状**长成什么样**"，它与形状来源正交：
 * 真实 DEM 上也能叠一层沙丘，程序化上也能叠一层陨石坑。做成装饰器之后，
 * 组合根只在一处决定"要不要给这颗星加地貌"，基础途径的数值逐位不变。
 *
 * ## 契约保持
 *
 * - **单位**：基础途径给米，地貌按"天体振幅的比例"乘成米，两者**在米里相加**；
 *   `heightPerAmplitude` 也按同一基准折回比例（与 [BlendedTerrainRelief] 同一条理由：
 *   比例只在同一条途径自己的振幅下才有量纲意义）。
 * - **零 = 海平面**：地貌偏移的均值为负（坑与谷都在挖低），会让零点整体下移一点点
 *   （实测量级是振幅的 1%–3%），不改变"零是海平面"这条语义 —— 只是海平面高度微调，
 *   `TerrainHeightField` 的碰撞 / 地平线 / 颜色三处读的是同一个场，不会分裂。
 * - **纯函数**：装饰器不持可变状态；地貌场的每次采样只依赖方向、足迹与种子。
 *
 * ## 不接真实高程途径
 *
 * 组合根只在 `procedural` 途径上包它（`PortholeEditorHost.terrainReliefFor`）：
 * 真实地球的高程是**观测事实**，在上面叠一层"按种子生成的陨石坑"等于伪造数据。
 * 这条限制与 `EarthSkinSuitability` 拒绝"给所有类地行星套同一片非洲"同源。
 *
 * @param base 基础生成途径（程序化频带）
 * @param landformField 地貌场（种子与配方已经定好）
 */
class LandformTerrainRelief(
    private val base: TerrainRelief,
    val landformField: TerrainLandformField,
) : TerrainRelief {

    /**
     * 途径标识：基础途径 id + 地貌配方。
     *
     * 两者都要进去：它被拼进 `PortholeEditorHost` 的高度场缓存键，
     * 只拼其中之一会让"关了地貌 / 换了地貌"仍然拿到旧地形（"改了没效果"的经典假象）。
     */
    override val id: String get() = "${base.id}+${landformField.id}"

    override val label: String get() = "${base.label} + 地貌（${landformField.id}）"

    /**
     * 振幅基准沿用基础途径。
     *
     * 地貌强度是"天体振幅的比例"，所以它必须与基础途径**同一个基准**：
     * 各自声明一个振幅会让"0.2 的坑"在两套量程下差出两倍。
     */
    override val preferredAmplitudeM: Double? get() = base.preferredAmplitudeM

    override val seaLevel01Override: Double? get() = base.seaLevel01Override

    override val usesRealElevation: Boolean get() = base.usesRealElevation

    override val usesRealAlbedo: Boolean get() = base.usesRealAlbedo

    /**
     * 地貌配方传给上层：T2 的 GPU 着色器按五个槽位把它们写进端口
     * （`planetSurface.glsl` 的地貌块与 `TerrainLandform.kt` 逐位同源，P2-B5b）。
     */
    override val landformRecipes: List<LandformRecipe> get() = landformField.recipes

    /**
     * 归一化高度：基础途径的比例 + 地貌的比例。
     *
     * 这里不再乘振幅：`TerrainRelief` 的契约要求该方法返回 `[-1, 1]` 量级，
     * 地貌的 `strength01` 本身就是比例，直接相加即可。
     */
    override fun heightPerAmplitude(x: Double, y: Double, z: Double, footprintM: Double): Double =
        base.heightPerAmplitude(x, y, z, footprintM) + landformField.unitOffsetAt(x, y, z, footprintM)

    /**
     * **在米里相加**：基础途径先按它自己的基准换成米，地貌再按调用方基准换成米。
     *
     * @param baseAmplitudeM 调用方的振幅基准（米）。没有声明 [preferredAmplitudeM] 的途径
     *   （程序化）就是"岩质 6 km / 卫星 3 km"，这也是地貌强度的换算基准
     */
    override fun heightMetersAt(
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
        baseAmplitudeM: Double,
    ): Double {
        val basis = preferredAmplitudeM ?: baseAmplitudeM
        val baseMeters = base.heightMetersAt(x, y, z, footprintM, baseAmplitudeM)
        return baseMeters + landformField.unitOffsetAt(x, y, z, footprintM) * basis
    }

    /** 底色仍来自基础途径：地貌只改几何，不改反照率（着色由既有色板 / 贴图负责）。 */
    override fun albedoInto(
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
        out: MutableLinearRgb,
    ): Boolean = base.albedoInto(x, y, z, footprintM, out)
}

/**
 * 地貌配方的**组合根规则**：哪一类天体长哪些地貌。
 *
 * ## 判据为什么是气候档而不是天体名
 *
 * 与 `SurfaceClimate` 同一条理由：同一类气候可以出现在不同天体上（火星与一颗程序化荒漠行星
 * 都该有峡谷与沙丘），而写死天体名会让新生成的行星自动"没有地貌"。
 *
 * | 气候档 | 地貌 | 依据 |
 * | --- | --- | --- |
 * | 无大气（卫星 / 矮行星） | 陨石坑（大 + 中两档）+ 稀疏火山 | 没有大气就没有风化与沉积，撞击坑与火山锥是唯一能长期留存的形态（月球、水星） |
 * | 干旱（火星） | 陨石坑（弱）+ 峡谷 + 沙丘 | 稀薄大气能留住沙丘，早期水流留下峡谷；坑被风沙部分填平，所以强度只有无大气档的一半 |
 * | 温带（地球类） | 峡谷（河谷）+ 沙丘（弱） | 活跃的水循环把撞击坑抹掉了；河谷与沙漠是能看见的两类 |
 * | 浓云（金星类） | 无 | 可见面是云顶，地表不可见；给它加地貌只会让"落地后与轨道上看到的不一致" |
 *
 * ## 种子只决定"有没有"，不决定"是什么"
 *
 * 火山是否出现由种子决定（约一半天体有），因为"这颗星有没有火山活动"是每颗星自己的性质；
 * 地貌的**位置**也全部来自种子（坑心 / 谷线 / 沙丘海），所以同种子同地貌。
 */
object Landforms {

    /**
     * 火焰是否长在这颗星上：种子派生的一位（约 50%）。
     *
     * 用 `fnv1a64` 而不是 `Random`：跨会话、跨 JVM 必须同一个答案。
     */
    fun hasVolcanism(seed: Long): Boolean = (fnv1a64("landform:volcanism") xor seed) and 1L == 0L

    /**
     * 给一颗天体挑地貌配方。
     *
     * @param climate 气候档（`BodyScale.climate`）
     * @param hasAtmosphere 是否有大气。气候档已经隐含它，这里再收一次是为了
     *   "气候档被判错时无大气星也不会长出沙丘"这条降级（沙丘需要风）
     * @param seed 地形种子（决定有没有火山、也决定所有位置）
     * @param bodyRadiusM 天体半径（米）：小天体上的特征尺度要等比压小，
     *   否则一颗 11 km 的卫星上会出现 45 km 的坑（比整颗星还大）
     * @return 配方表；空表表示"这颗星没有可加的地貌"
     */
    fun of(
        climate: SurfaceClimate,
        hasAtmosphere: Boolean,
        seed: Long,
        bodyRadiusM: Double,
    ): List<LandformRecipe> {
        if (bodyRadiusM <= 0.0 || !bodyRadiusM.isFinite()) return emptyList()
        val scale = featureScaleFactor(bodyRadiusM)
        val recipes = when (climate) {
            SurfaceClimate.AIRLESS -> {
                val base = mutableListOf(
                    LandformRecipe(
                        kind = LandformKind.CRATER_FIELD,
                        strength01 = 0.20,
                        featureScaleM = 45_000.0 * scale,
                        salt = CRATER_SALT_LARGE,
                        density01 = 0.45,
                    ),
                    LandformRecipe(
                        kind = LandformKind.CRATER_FIELD,
                        strength01 = 0.11,
                        featureScaleM = 12_000.0 * scale,
                        salt = CRATER_SALT_SMALL,
                        density01 = 0.65,
                    ),
                )
                if (hasVolcanism(seed)) {
                    base += LandformRecipe(LandformKind.VOLCANO, 0.30, 320_000.0 * scale)
                }
                base
            }
            SurfaceClimate.ARID -> listOf(
                LandformRecipe(
                    kind = LandformKind.CRATER_FIELD,
                    strength01 = 0.10,
                    featureScaleM = 45_000.0 * scale,
                    salt = CRATER_SALT_LARGE,
                    density01 = 0.25,
                ),
                LandformRecipe(
                    kind = LandformKind.CRATER_FIELD,
                    strength01 = 0.05,
                    featureScaleM = 12_000.0 * scale,
                    salt = CRATER_SALT_SMALL,
                    density01 = 0.40,
                ),
                LandformRecipe(LandformKind.CANYON, 0.22, 420_000.0),
                LandformRecipe(LandformKind.DUNE, 0.018, 700.0),
            )
            SurfaceClimate.TEMPERATE -> listOf(
                LandformRecipe(LandformKind.CANYON, 0.16, 560_000.0),
                LandformRecipe(LandformKind.DUNE, 0.010, 800.0),
            )
            SurfaceClimate.CLOUDED -> emptyList()
        }
        // 没有大气就没有风成沙丘：气候档判错时这条兜底必须生效（原则 1 的"模拟自洽"）
        if (!hasAtmosphere) return recipes.filter { it.kind != LandformKind.DUNE }
        return recipes
    }

    /**
     * 小天体的特征尺度压缩系数：`min(1, R / 600 km)`。
     *
     * 600 km 是"能撑起一颗完整陨石坑场"的最低半径量级（谷神星 470 km、灶神星 260 km
     * 都已经只能长较小的坑）。再小的天体（火卫一 11 km）按比例压到几公里，
     * 保持"坑比天体小一个量级以上"这条几何事实。
     */
    private fun featureScaleFactor(bodyRadiusM: Double): Double =
        (bodyRadiusM / SMALL_BODY_SCALE_RADIUS_M).coerceIn(0.05, 1.0)

    /**
     * 大坑的盐（同一天体的两组坑必须错开，否则大小坑完全同心）。
     *
     * 2026-11-23 起是 **public**：GPU 端口的槽位按盐认领（`PlanetSurfaceLandformPorts`），
     * 着色器里的 `PS_LF_SALT_CRATER_LARGE` 必须与它逐位相同。
     */
    const val CRATER_SALT_LARGE = 0x43524C47L

    /**
     * 中坑的盐（见 [CRATER_SALT_LARGE] 的可见性说明）。
     */
    const val CRATER_SALT_SMALL = 0x4352534DL

    /** 特征尺度开始压缩的天体半径（米），见 [featureScaleFactor]。 */
    private const val SMALL_BODY_SCALE_RADIUS_M = 600_000.0
}

/**
 * 组合根入口：给基础途径套上这颗天体该有的地貌。
 *
 * @param base 基础生成途径（**只有程序化途径可以被装饰**，见 [LandformTerrainRelief]）
 * @param climate 气候档
 * @param hasAtmosphere 是否有大气
 * @param seed 地形种子
 * @param bodyRadiusM 天体半径（米）：地貌的晶格尺度与"小天体压缩"都读它
 * @return 装饰后的途径；没有可加地貌时**原样返回 [base]**（不建多余对象、id 也不变）
 */
fun landformReliefOf(
    base: TerrainRelief,
    climate: SurfaceClimate,
    hasAtmosphere: Boolean,
    seed: Long,
    bodyRadiusM: Double,
): TerrainRelief {
    val recipes = Landforms.of(climate, hasAtmosphere, seed, bodyRadiusM)
    if (recipes.isEmpty()) return base
    return LandformTerrainRelief(base, TerrainLandformField(seed = seed, bodyRadiusM = bodyRadiusM, recipes = recipes))
}
