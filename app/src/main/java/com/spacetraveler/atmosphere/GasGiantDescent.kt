package com.spacetraveler.atmosphere

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.planet.PlanetSurfaceKind
import kotlin.math.exp
import kotlin.math.max

/**
 * 气巨 / 冰巨的**下降场景**：把"眼在高程轴上的位置"换算成三个看得见的量。
 *
 * ## 为什么需要它（P2-B10，2026-11-30）
 *
 * 2026-11-23 的画面口径只回答"停在流体层顶时看到什么"：光谱海 + 完全不透明云墙 +
 * 贴身云团。天空既然是**一块不透明的墙**，高度就不改变画面 —— 模拟器实测木星
 * 45 km 与 3 km 的窗区平均差只有 **2.5/255**，玩家从外面降到海面**没有任何进度感**。
 *
 * 本类只做一件事：给"下降"提供三个可断言的量，全部是眼高的纯函数。
 *
 * | 量 | 含义 | 用在哪 |
 * | --- | --- | --- |
 * | [zoneOf] | 在云顶之上 / 云层里 / 云层之下 | 档位闸（云顶之上不进 T2）与文档口径 |
 * | [whiteout] | 云内白化比例（0–1，1 = 整扇窗只剩云） | 进云过渡（0.85 平台边界那道切换被它盖住） |
 * | [depthGain] | 越深越暗的亮度系数（流体层顶最暗） | 光谱海 / 云墙 / 云团的统一衰减 |
 *
 * ## 高度轴从哪来
 *
 * 全部沿用 [`DeepAtmosphereProfile`]，不新造数字：
 *
 * - **云顶** = 1 bar 层（木星 85 km / 冰巨 70 km）。它是唯一有实测锚点的高程
 *   （Galileo 探针 1 → 10 bar 约 80–90 km）；
 * - **云底** = 云顶下 `DECK_THICKNESS_SCALE` 个标高。木星 H = 36.9 km ⇒
 *   `85 − 1.7 × 36.9 ≈ 22 km`，正好落在"木星云层 95 / 58 / 22 km"的最低一层上
 *   （2026-11-23 深度剖面调研）。冰巨同式得 ≈ 18 km。
 *
 * ## 为什么白化在云顶恰好是 1
 *
 * 云顶之上属于 `PROXY` 档（球外看条带云顶），云顶之下属于 `T2` 窗面。两档之间是
 * **平台边界硬切**（`landing-and-terrain.md` §10.2：T1→T2 不做交叉淡入）。把白化做成
 * "云顶 = 1"，那次切换的两侧就都是纯白 ⇒ 硬切被白光盖住，不需要第二条绘制路径。
 *
 * ## 不读天体半径
 *
 * 只读深度剖面（1 bar 高程 + 标高），与 B9 的"尺度只由眼高 / 距离决定"同一条原则。
 *
 * @param cloudTopAltitudeM 云顶高程（米，相对流体层顶；= 1 bar 层）
 * @param cloudBaseAltitudeM 云底高程（米，相对流体层顶）
 * @param scaleHeightM 等温标高（米），来自深度剖面
 */
class GasGiantDescent(
    val cloudTopAltitudeM: Double,
    val cloudBaseAltitudeM: Double,
    val scaleHeightM: Double,
) {

    /** 云层厚度（米）：白化从云顶降到云底正好走完。 */
    val deckThicknessM: Double = (cloudTopAltitudeM - cloudBaseAltitudeM).coerceAtLeast(1.0)

    /**
     * 眼高 [altitudeM] 落在哪个区间。
     *
     * @param altitudeM 相对流体层顶的高程（米）；负值按 0 处理
     */
    fun zoneOf(altitudeM: Double): DescentZone {
        val altitude = max(altitudeM, 0.0)
        return when {
            altitude > cloudTopAltitudeM -> DescentZone.OUTSIDE_DECK
            altitude >= cloudBaseAltitudeM -> DescentZone.IN_DECK
            else -> DescentZone.BELOW_DECK
        }
    }

    /**
     * 云内白化比例（0–1）：云底 0、云顶 1，中间线性。
     *
     * 线性而不是指数：这一段是**过渡带**，判据要能直接写成
     * "45 km 处 > 0.3、3 km 处 = 0"，指数会让两端都贴边、中间不可断言。
     *
     * @param altitudeM 相对流体层顶的高程（米）
     */
    fun whiteout(altitudeM: Double): Double =
        ((max(altitudeM, 0.0) - cloudBaseAltitudeM) / deckThicknessM).coerceIn(0.0, 1.0)

    /**
     * 眼上方还剩多少大气（1 = 流体层顶，向高空指数衰减）。
     *
     * 与 [`DeepAtmosphereProfile.columnFactorAt`] 同一个式子，本类自己算一遍是为了
     * **不依赖剖面对象**（纯函数可测；GLSL 镜像也只要两个数）。
     *
     * @param altitudeM 相对流体层顶的高程（米）
     */
    fun columnFactor(altitudeM: Double): Double =
        exp(-max(altitudeM, 0.0) / scaleHeightM.coerceAtLeast(1.0))

    /**
     * 深度亮度系数：流体层顶 **1 − [DEPTH_DROP]**，向高空单调升到 1。
     *
     * 物理依据：水平视线穿过的气柱在 10 bar 层远长于 1 bar 层，吸收更多 ⇒ 更暗。
     * 上限刻意压到 [DEPTH_DROP]=0.25：再暗会把光谱海与云墙一起压成黑，B9 的
     * 涟漪 / 云团对比度会掉到不可辨（离线实测 `相邻差` 与亮度近似成正比）。
     *
     * @param altitudeM 相对流体层顶的高程（米）
     */
    fun depthGain(altitudeM: Double): Double = 1.0 - DEPTH_DROP * columnFactor(altitudeM)

    /**
     * 蓝通道系数：在整体衰减之上**再压一层**蓝（越深越暖）：流体层顶 1 − [DEPTH_DROP] − [BLUE_DROP]。
     *
     * 只压蓝不压红绿，是"深大气偏暖"的最低成本表达（真实机制是甲烷 / 氨吸收，
     * 这里不建吸收谱，只给画面一个方向）。必须**比 [depthGain] 更小**，否则压出来是偏冷。
     *
     * @param altitudeM 相对流体层顶的高程（米）
     */
    fun blueGain(altitudeM: Double): Double =
        1.0 - (DEPTH_DROP + BLUE_DROP) * columnFactor(altitudeM)

    /**
     * 眼高在云层厚度里的相对位置（0 = 流体层顶，1 = 云底；云层里按 1 夹住）。
     *
     * 只作为 [seaFogDistanceM] 的无量纲输入；**不是**档位判据（档位用 [zoneOf]）。
     *
     * @param altitudeM 相对流体层顶的高程（米）
     */
    fun deckRatio(altitudeM: Double): Double =
        (max(altitudeM, 0.0) / cloudBaseAltitudeM.coerceAtLeast(1.0)).coerceIn(0.0, 1.0)

    /**
     * 海面距离雾的**特征距离**（米）：越高越短（视线穿过的气柱越长）。
     *
     * ## 为什么必须随眼高变（2026-11-30 第二轮，用户指定补 3–20 km 段）
     *
     * 第一版把特征距离写死 900 m。因为 [GasGiantSeaSkin.SEA_FOG_MAX] 是 0.72，
     * 任何超过 ≈ 2.5 km 的液面都被混到 72% 云墙色 ⇒ **3 km 与 20 km 的窗面几乎同色**
     * （模拟器实测相邻两档只有 **3.01/255**，刚过判据）。
     *
     * 物理上这正是"气柱光学厚度"：眼高 20 km 时眼到液面之间有 20 km 的云与雾，
     * 3 km 时只有 3 km。所以特征距离随眼高缩短：
     * `L(h) = L0 · (1 + NEAR_GAIN · (1 − h/h_base))`。
     *
     * - 流体层顶 `h = 0`：`L = 900 × 5 = 4 500 m` —— 海面在 3 km 内基本看得清（雾 ≈ 38%）；
     * - 云底 `h = h_base`：`L = 900 m` —— 保持现行"远处没有硬地平线"的观感；
     * - 贴地 5 m：命中距离只有 5 m 量级，两种取值下雾都 < 1%，**B9 的贴地判据不受影响**。
     *
     * @param altitudeM 相对流体层顶的高程（米）
     * @return 雾的特征距离（米，> 0）
     */
    fun seaFogDistanceM(altitudeM: Double): Double =
        SEA_FOG_BASE_DISTANCE_M *
            (1.0 + SEA_FOG_NEAR_GAIN * (1.0 - deckRatio(altitudeM)))

    /** 诊断读数：这颗天体按哪一条下降剖面画（截不到空间层时靠日志取证）。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "云顶=%.0fkm 云底=%.0fkm 白化@45km=%.2f 亮度@0m=%.2f 雾距@0m=%.0fm 雾距@3km=%.0fm",
            cloudTopAltitudeM / 1_000.0,
            cloudBaseAltitudeM / 1_000.0,
            whiteout(45_000.0),
            depthGain(0.0),
            seaFogDistanceM(0.0),
            seaFogDistanceM(3_000.0),
        )

    companion object {

        /**
         * 云层厚度折合几个标高。
         *
         * 1.7 的依据：木星 `85 − 1.7 × 36.9 ≈ 22.3 km`，与深度剖面调研里
         * "木星云层 95 / 58 / 22 km"的最低一层吻合。冰巨同式得 ≈ 18 km，
         * 也在"更薄、更集中"的描述范围内。
         */
        const val DECK_THICKNESS_SCALE: Double = 1.7

        /** 流体层顶相对 1 bar 层的最大压暗比例（见 [depthGain]）。 */
        const val DEPTH_DROP: Double = 0.25

        /** 蓝通道在流体层顶的额外衰减比例（见 [blueGain]）。 */
        const val BLUE_DROP: Double = 0.18

        /**
         * 海面距离雾在**云底**的特征距离（米）：900 m ⇒ 2.5 km 之外液面基本被云墙色吃掉。
         *
         * 与改版前同一个值，位置从 `GasGiantSeaSkin` 挪到这里，因为现在它随眼高变
         * （见 [seaFogDistanceM]）。着色器镜像名 `PS_GAS_SEA_FOG_M`。
         */
        const val SEA_FOG_BASE_DISTANCE_M: Double = 900.0

        /**
         * 流体层顶相对云底的雾距放大倍数：4 ⇒ 5 m 眼高时特征距离 4 500 m。
         *
         * 依据是"气柱光学厚度随眼高缩短"这一条方向，不是拟合：取 4 是因为
         * 3 km 处雾距 ≈ 4.0 km（液面 62% 可见、仍有涟漪），20 km 处 ≈ 1.27 km（液面被云打淡）。
         * 再大（>6）会让贴地远处的液面出现一条硬地平线；再小（<2）则 3→20 km 又拉不开差。
         * 着色器镜像名 `PS_GAS_SEA_FOG_NEAR_GAIN`。
         */
        const val SEA_FOG_NEAR_GAIN: Double = 4.0


        /** 云内的"白"：中性偏冷，模拟多次散射后的云体亮度（线性光）。 */
        val WHITEOUT_COLOR: LinearColor = LinearColor(0.84, 0.86, 0.90)

        /**
         * 由表面类别取下降剖面。
         *
         * @param kind `GAS_GIANT` / `ICE_GIANT`；岩质调用方不该来问（退化为气巨剖面）
         */
        fun forPlanet(kind: PlanetSurfaceKind): GasGiantDescent =
            of(DeepAtmosphereProfile.forPlanet(kind))

        /**
         * 由深度剖面构造。
         *
         * @param profile 深度剖面（1 bar 高程与标高是唯一来源）
         */
        fun of(profile: DeepAtmosphereProfile): GasGiantDescent {
            val top = profile.oneBarAltitudeM
            return GasGiantDescent(
                cloudTopAltitudeM = top,
                cloudBaseAltitudeM = top - DECK_THICKNESS_SCALE * profile.scaleHeightM,
                scaleHeightM = profile.scaleHeightM,
            )
        }
    }
}

/** 下降过程的三个区间：场景口径的唯一分类（见 [GasGiantDescent]）。 */
enum class DescentZone {
    /** 云顶之上：窗外应看到**球外**的云顶（`PROXY` 条带球），不进 T2。 */
    OUTSIDE_DECK,

    /** 云层里：整扇窗被云白化，越往下越淡、越亮回海面。 */
    IN_DECK,

    /** 云层之下：当前的光谱海 + 云墙 + 贴身云团（不透明天空）。 */
    BELOW_DECK,
}
