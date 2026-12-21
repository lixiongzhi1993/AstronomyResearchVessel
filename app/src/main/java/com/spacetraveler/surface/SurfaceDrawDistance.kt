package com.spacetraveler.surface

import com.spacetraveler.planet.BodyScale
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 「能看多远」的三段口径（R-T3-3，`changes/2026-11-17-space-vs-ground-draw-distance.md`）。
 *
 * ## 三个量纲不同的答案，**不许互相代入**
 *
 * | 段 | 张角区间 | 可见极限 | 允许缩水吗 |
 * | --- | --- | --- | --- |
 * | 太空段 | `θ < 60°` | [SPACE_DRAW_DISTANCE_M]（**能力门槛**，不是每帧参数） | ❌ 任何地形精度理由都不许 |
 * | 表面接管带 | `60° ≤ θ < θ_ground` | 由太空段**单调降到**地面段，按 [handoverDrawDistanceM] **对数**插值 | ✅ 但必须单调 |
 * | 地面段 | `θ ≥ θ_ground` | [groundDrawDistanceM]，上界是**地平距** | ✅ 这就是缩水的目的 |
 *
 * ## 为什么地面段不能写死 40 km
 *
 * `h = 9 m` 时：1 km 小行星的地平距只有 134 m、地球 10.71 km、木星 35.5 km ——
 * 同一高度差 265 倍。写死 40 km 在小行星上等于"视距比整颗星还大 40 倍"。
 *
 * ## 为什么接管带要按**对数**插值
 *
 * 太空段 1e12 m、地面段 1.3e4 m，比值 7.7×10⁷。线性插值在 `t = 0.5` 给出 **5×10¹¹ m**,
 * 等于"前一半行程几乎没缩水、后一半瞬间塌下来"。对数插值在中点给几何平均
 * `√(1e12 × 1.3e4) ≈ 1.1×10⁸ m`，观感是均匀收敛。
 *
 * ## 纯逻辑
 *
 * 不 import 任何平台 SDK，也不读任何全局状态 —— 所以"视觉像不像真天体"这件事
 * 有一半能在 JVM 里判死（`SurfaceDrawDistanceTest`）。
 */
object SurfaceDrawDistance {

    /**
     * 太空段的绘制尺度下限（米）。
     *
     * **这是能力门槛，不是每帧参数**：KB C69 实测 Portal 远平面在 **1e12 m（≈6.7 AU）**
     * 仍不裁切天体。它的用途只有一条 —— 任何"为了地面精度"的改动都不许把这个数字改小。
     *
     * 星与远天体在壳上按**角径**摆放，真实距离不进渲染，所以这个门槛与地面段互不影响。
     */
    const val SPACE_DRAW_DISTANCE_M: Double = 1.0e12

    /**
     * 地面段的视距上限（米）：**100 km**（2026-11-30 由 40 km 抬高，见下方三条实测判据）。
     *
     * 它与 [SPACE_DRAW_DISTANCE_M] **不是同一类量**：这里封顶是"地面画不到更远"，
     * 太空段那个是"远平面能画多远的**能力**门槛"，两者不许互相代入。
     *
     * ## 这个数决定什么（唯一的派生量）
     *
     * `canUseTerrainBand` 的入口高度 = 反解 `k × D(h_max) = 上限` ⇒ **地球 545 m**
     * （旧值 40 km ⇒ 87 m）。也就是说：**这个数就是"真几何世界从多高开始存在"**。
     * 抬高它 = 把"窗外从一张画变成一片地"的那一刻往上挪。用户 2026-11-30 报的
     * "降落过程画面突变" 里最硬的一层就是它（BUG-0160 根因 F-a）。
     *
     * ## 为什么是 100 km（三条判据，全部有实测依据）
     *
     * | 约束 | 上限 | 依据 |
     * | --- | --- | --- |
     * | 天空层深度排序 | `1.5 × 上限 ≤ 150 km` ⇒ 上限 ≤ **100 km** | `changes/2026-11-17-depth-buffer-measured.md` §2.4：200 km 档实测"不再遮挡" |
     * | 规划器覆盖视野地平 | 5 m–4.9 km 都够（64 槽位不变） | `TiledTerrainPlannerTest` 的零空洞用例（俯视 600/2000 m 逐点采样） |
     * | 到顶高度 | 越大越好（旧值 87 m 太低） | 545 m = 旧值 6.3 倍，已高于飞行模式地板 `SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M`（100 m） |
     *
     * 三条同时满足的最大值就是 100 km：再往上，天空层半径 `1.5 × 上限` 会越过
     * 150 km 那条深度可靠线（穹顶不再被地形正确遮挡 ⇒ BUG-0217 会以另一种形式回来）。
     *
     * ## 抬高它**不改变**低空的任何行为
     *
     * `groundDrawDistanceM` 是 `min(k × D(h), 上限)`：h ≤ 87 m 时 `k × D(h) ≤ 40 km`
     * 远小于新上限，取值与旧版**逐位相同**。所以这次改动的可见差异只出现在
     * **87 m – 545 m** 这一段（旧版这里是 T2 画的地，新版是真几何）。
     */
    const val GROUND_DRAW_CEILING_M: Double = 100_000.0

    /**
     * 地平距余量 `k = 1.2`（2026-11-17 负责人拍板）。
     *
     * 越过切点的部分被球面自身挡在地平线以下、**看不见**，所以 1.2 不多看到地面，
     * 买的是**离散化安全**：无大气天体的地平线是硬边、没有雾遮挡，外环三角形 / 裙边
     * 差 1–2 px 就会露一条天空缝。
     *
     * 代价：深度比与三角预算同步 ×1.2；因 [GROUND_DRAW_CEILING_M] 封顶，"到顶高度"
     * 从 126 m 降到 **545 m**（2026-11-30 把上限抬到 100 km 之前是 87 m）。
     */
    const val GROUND_HORIZON_MARGIN: Double = 1.2

    /**
     * 2026-12-11 晚：`TAKEOVER_EDGE_GAP_DEG` / `TAKEOVER_EDGE_GAP_KEEP_DEG` /
     * `PRELOAD_REACH_MULTIPLE` 三条常量**已删除**。
     *
     * 它们服务的判据是"渲染距离够不够到地平线"（距离口径 → 角差口径 → 预装配带），
     * 前提都是"渲染距离 = 真实覆盖"。远带压缩（[TerrainRenderCompression]）把这个前提
     * 换掉了：渲染距离恒 ≤ 100 km，真实覆盖由压缩系数吸收，于是"够不够"不再是个问题。
     * 取代它们的是三条东西：
     *
     * | 原来的问题 | 现在回答它的地方 |
     * | --- | --- |
     * | 这一档要画多远 | [horizonReachM]（真实）/ [groundDrawDistanceM]（渲染） |
     * | 这一档要缩多少 | [TerrainRenderCompression.factorFor] |
     * | 外缘比地平线低几度（只进日志） | [terrainEdgeGapDeg] |
     *
     * 角差在 800 m 处是 0°、1 396 m 处是 0.05° 的历史表格留在
     * [`docs/design/t3-takeover-altitude-research.md`](../../../docs/design/t3-takeover-altitude-research.md) §2，
     * 不再参与任何取舍。
     */

    /**
     * 眼睛离地高度的下限（米）。
     *
     * 贴地滑行 / 趴下时真实眼高可以低于 1 m，但 `D(h) = √(2Rh + h²)` 在 `h → 0` 时
     * 会给出 **0 m 视距**（什么都不画）。取 0.5 m 只是拒绝"退化到 0"，
     * 不是对玩家姿态的建模（那是 T4 出舱的事）。地球 0.5 m ⇒ 2.52 km 视距。
     */
    const val MIN_EYE_ALTITUDE_M: Double = 0.5

    /**
     * 表面接管带的起点（弧度）：60°。
     *
     * 与 T2 曲壳带的起点**是同一个角**（`SurfaceBand` 的分带），不是另设一个。
     * 两个不同的起点会让"画法切换"与"视距开始缩水"错拍，表现为天空比地面先稳住。
     */
    const val HANDOVER_START_ANGLE_RAD: Double = PI / 3.0

    /**
     * 地平距（米）：从眼睛到**几何地平线**的直线距离。
     *
     * `D(h) = √(2Rh + h²)`。与 [BodyScale.horizonDistanceM] 是同一条公式，
     * 这里重复一份是为了让本对象的每个函数都能**单独**被调用（不强制先造 `BodyScale`）；
     * 两处数值一致性由单测锁住，不需要两个真值来源。
     *
     * @param radiusM 天体平均半径（米）
     * @param altitudeM 眼睛离平均球面的高度（米）；低于 [MIN_EYE_ALTITUDE_M] 按它算
     */
    fun horizonDistanceM(radiusM: Double, altitudeM: Double): Double {
        require(radiusM > 0.0) { "天体半径必须为正，收到 $radiusM" }
        val h = altitudeM.coerceAtLeast(MIN_EYE_ALTITUDE_M)
        return sqrt(2.0 * radiusM * h + h * h)
    }

    /**
     * 地面段视距（米）：`min(k × D(h), 上限)`。
     *
     * **每帧由 `h` 重算**，不是常数；`k` 不碰高度，只乘在 `D(h)` 的结果上。
     *
     * @param radiusM 天体平均半径（米）
     * @param altitudeM 眼睛离平均球面的高度（米）
     * @param ceilingM 视距上限（米），默认 [GROUND_DRAW_CEILING_M]；V3 若判定深度不够，调它
     * @return 视距（米），范围 `(0, ceilingM]`
     */
    fun groundDrawDistanceM(
        radiusM: Double,
        altitudeM: Double,
        ceilingM: Double = GROUND_DRAW_CEILING_M,
    ): Double {
        require(ceilingM > 0.0) { "视距上限必须为正，收到 $ceilingM" }
        val wanted = GROUND_HORIZON_MARGIN * horizonDistanceM(radiusM, altitudeM)
        return minOf(wanted, ceilingM)
    }

    /**
     * 地面段**不夹上限**的视距（米）：`k × D(h)`。
     *
     * 与 [groundDrawDistanceM] 只差"夹不夹上限"：
     * - [groundDrawDistanceM] 是**渲染空间**的量（夹到 100 km），给雾与着色器用；
     * - 本函数是**真实空间**的量，给远带压缩（[TerrainRenderCompression.factorFor]）与
     *   "计划能不能画到地平线"的判据用。
     *
     * 两者不许互相代入：15 km 高度上本函数给 524 km、[groundDrawDistanceM] 给 100 km，
     * 差 5 倍。压缩系数就是 `本函数 / 上限`。
     *
     * @param radiusM 天体平均半径（米）
     * @param altitudeM 眼离**脚下接触面**的高度（米）
     * @return 要求的真实覆盖（米），可能远大于 [GROUND_DRAW_CEILING_M]
     */
    fun horizonReachM(radiusM: Double, altitudeM: Double): Double =
        GROUND_HORIZON_MARGIN * horizonDistanceM(radiusM, altitudeM)

    /**
     * 地面段还能不能用 —— **2026-12-11 晚已取消**。
     *
     * 旧判据（`k·D ≤ 上限`、后来改成角差 ≤ 0.05°）问的都是"**渲染距离**够不够到地平线"。
     * 远带压缩（[TerrainRenderCompression]）把渲染距离恒定压到 100 km 以内之后，
     * 这件事变成"压缩系数是多少"，不再构成"能不能画"的取舍；而"哪个角归真几何"
     * 已由球面代理 → 曲壳带的分带（`SurfaceBandSpec` 的 60°）回答。
     *
     * 结论：**只剩一个判据** —— 有岩质高度场就交给真几何（用户 2026-12-11：
     * 「整个登陆过程应该是分级加载，而不是窗户弄贴图」）。所以本函数已删除，
     * 产品路径不再有"视距不够就退回 T2"这条分支。
     *
     * 想查"这一档要压缩多少"用 [TerrainRenderCompression.factorFor]；
     * 想查"地形外缘比真地平线低几度"用 [terrainEdgeGapDeg]（只进日志）。
     */


    /**
     * **地形外缘相对真地平线的俯角差**（度，≥ 0）—— 角差口径的唯一计算处。
     *
     * ## 为什么用俯角而不是距离
     *
     * 屏幕上"地面短了一截"的量是**角**：外缘在视野里的俯角减去地平线的俯角。
     * 距离口径（`1.2·D ≤ 上限`）在低空等于把这个角差压到 0，但在高空会把
     * "差 1 km"与"差 100 km"当成同一类否定 —— 前者是 0 px，后者是 3°。
     *
     * ## 公式
     *
     * 俯角 `ψ(d) = atan2(h + R(1 − cos φ), R sin φ)`，`φ = d / R`。
     * 两端都代同一个 `ψ`：外缘代 `min(k·D, 上限)`（与 [groundDrawDistanceM] 同一个数，
     * 规划器画到哪由它决定），地平线代 `D(h)`。
     *
     * ## 它假设了什么
     *
     * 假设覆盖真的达到 `min(k·D, 上限)`。实际覆盖由分块预算决定（`TiledTerrainPlanner`
     * 再把覆盖夹到地平线）；预算不够时外缘更靠内 ⇒ 真实角差更大，但现行距离判据
     * 也假设同一个量，所以本变更不会让这一条变差。真机读数见
     * `docs/design/t3-takeover-altitude-research.md` §3。
     *
     * @param radiusM 天体平均半径（米）
     * @param altitudeM 眼睛离**脚下接触面**的高度（米）
     * @param ceilingM 视距上限（米）
     * @return 角差（度）；`h ≤ 0` 或退化输入返回 0
     */
    fun terrainEdgeGapDeg(
        radiusM: Double,
        altitudeM: Double,
        ceilingM: Double = GROUND_DRAW_CEILING_M,
    ): Double {
        require(radiusM > 0.0) { "天体半径必须为正，收到 $radiusM" }
        val horizonM = horizonDistanceM(radiusM, altitudeM)
        if (horizonM <= 0.0) return 0.0
        val heightM = altitudeM.coerceAtLeast(0.0)
        val coveredM = minOf(groundDrawDistanceM(radiusM, altitudeM, ceilingM), horizonM)
        return (dipAngleDeg(radiusM, heightM, coveredM) - dipAngleDeg(radiusM, heightM, horizonM))
            .coerceAtLeast(0.0)
    }

    /**
     * 眼在 `heightM` 高度俯视距自己 `distanceM` 远处那一点时的俯角（度）。
     *
     * 平面近似会在高空直接出错（100 km 处球面已经"掉"了 785 m，与 800 m 的眼高同量级），
     * 所以必须带 `R(1 − cos φ)` 这一项 —— 它正是"那一点在水平面之下多少米"。
     */
    private fun dipAngleDeg(radiusM: Double, heightM: Double, distanceM: Double): Double {
        if (distanceM <= 0.0) return 90.0
        val phi = distanceM / radiusM
        val dropM = heightM + radiusM * (1.0 - cos(phi))
        val horizontalM = radiusM * sin(phi)
        return atan2(dropM, horizontalM) * 180.0 / PI
    }

    /**
     * 地面段的上边界角 `θ_ground`（弧度）：**反解** `k × D(h_max) = 上限`。
     *
     * `h² + 2Rh − (上限/k)² = 0` ⇒ `h = −R + √(R² + (上限/k)²)`，再取
     * `θ = asin(R / (R + h))`。
     *
     * **不要在别处写 85° 或 89.6°**：`k = 1.2` + 100 km 上限在地球上给出 **h ≈ 545 m、
     * θ ≈ 89.25°**（2026-11-30 之前上限是 40 km ⇒ 87 m / 89.70°）；85° 对应的是
     * h = 24.3 km、地平线 557 km —— 那个角要 668 km 视距才够。
     *
     * @param radiusM 天体平均半径（米）
     * @param ceilingM 视距上限（米）
     * @return 角度（弧度）；小天体上可能远小于 [HANDOVER_START_ANGLE_RAD]（见 [handoverFraction]）
     */
    fun groundCeilingAngleRad(
        radiusM: Double,
        ceilingM: Double = GROUND_DRAW_CEILING_M,
    ): Double {
        require(radiusM > 0.0) { "天体半径必须为正，收到 $radiusM" }
        require(ceilingM > 0.0) { "视距上限必须为正，收到 $ceilingM" }
        val reachM = ceilingM / GROUND_HORIZON_MARGIN
        val altitudeM = -radiusM + sqrt(radiusM * radiusM + reachM * reachM)
        return asin(radiusM / (radiusM + altitudeM))
    }

    /**
     * 本帧在接管带里的进度 `t ∈ [0, 1]`（`0` = 纯太空段，`1` = 纯地面段）。
     *
     * 内部是 `smoothstep`（`t²(3−2t)`）：两端导数为 0，所以"开始缩水"与"缩到地面尺度"
     * 都不会出现速度突变。**这个 `t` 同时用于天球朝向的 `slerp`**（R-T3-4）——
     * 两个不同步的插值会让"世界缩小的速度"与"天空对齐的速度"错拍。
     *
     * ## 退化情形（小天体）
     *
     * 1 km 小行星上 `θ_ground ≈ 1.67° < 60°`：**视距上限从来不是约束**，
     * 所以一旦允许进 T3（`θ ≥ 60°`）地面视距就完全够用 ⇒ 直接 `t = 1`，接管带退化成硬切。
     * 这不是"没考虑小天体"，而是小天体上接管带**本来就不存在**。
     *
     * @param halfAngleRad 天体本帧的半角（弧度，`asin(R/(R+h))`）
     * @param radiusM 天体平均半径（米）
     * @param ceilingM 视距上限（米）
     */
    fun handoverFraction(
        halfAngleRad: Double,
        radiusM: Double,
        ceilingM: Double = GROUND_DRAW_CEILING_M,
    ): Double {
        val groundAngleRad = groundCeilingAngleRad(radiusM, ceilingM)
        if (groundAngleRad <= HANDOVER_START_ANGLE_RAD) {
            return if (halfAngleRad >= HANDOVER_START_ANGLE_RAD) 1.0 else 0.0
        }
        val raw =
            (halfAngleRad - HANDOVER_START_ANGLE_RAD) /
                (groundAngleRad - HANDOVER_START_ANGLE_RAD)
        val t = raw.coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    /**
     * 接管带里的可见极限（米）：太空段与地面段之间的**对数**插值。
     *
     * `d(t) = exp(lerp(ln d_space, ln d_ground, t))`。`t = 0` 给太空段、`t = 1` 给地面段，
     * 中间**严格单调递减**（单测锁住），所以"缩水"不会回头。
     *
     * @param spaceDrawDistanceM 太空段可见极限（米），必须 ≥ [SPACE_DRAW_DISTANCE_M]
     * @param groundDrawDistanceM 地面段视距（米）
     * @param t 接管带进度，0..1（越界会被夹住）
     * @return 本帧可见极限（米）
     */
    fun handoverDrawDistanceM(
        spaceDrawDistanceM: Double,
        groundDrawDistanceM: Double,
        t: Double,
    ): Double {
        require(spaceDrawDistanceM > 0.0) { "太空段视距必须为正，收到 $spaceDrawDistanceM" }
        require(groundDrawDistanceM > 0.0) { "地面段视距必须为正，收到 $groundDrawDistanceM" }
        require(spaceDrawDistanceM >= SPACE_DRAW_DISTANCE_M) {
            "太空段视距 $spaceDrawDistanceM 低于能力门槛 $SPACE_DRAW_DISTANCE_M：任何地形精度理由都不许降它"
        }
        val progress = t.coerceIn(0.0, 1.0)
        if (progress <= 0.0) return spaceDrawDistanceM
        if (progress >= 1.0) return groundDrawDistanceM
        val logDistance =
            ln(spaceDrawDistanceM) + (ln(groundDrawDistanceM) - ln(spaceDrawDistanceM)) * progress
        return exp(logDistance)
    }

    /**
     * 表面角位移（弧度）：`σ = s / R`。
     *
     * **它就是"星空相对当地地平线转过的角"**（R-T3-4），与天体半径无关 ——
     * 所以任何与天空相关的阈值都必须用它（角度），不能用米：
     * 地球 **111.2 km = 1°**，1 km 小行星 **17.5 m = 1°**。
     *
     * @param distanceM 沿地表走的弧长（米）
     * @param radiusM 天体平均半径（米）
     */
    fun surfaceAngularTravelRad(distanceM: Double, radiusM: Double): Double {
        require(radiusM > 0.0) { "天体半径必须为正，收到 $radiusM" }
        return distanceM / radiusM
    }

    /**
     * 半角（弧度）→ 高度（米），`h = R(1/sinθ − 1)`。
     *
     * 与 [BodyScale.altitudeForHalfAngleM] 是同一条公式；放在这里是为了让
     * "由 θ_ground 反查高度"这类自检不必再造一个 `BodyScale`。
     *
     * @param halfAngleRad 半角（弧度）
     * @param radiusM 天体平均半径（米）
     * @return 高度（米）；`θ ≥ 90°` 给 0，`θ ≤ 0` 给 `+∞`
     */
    fun altitudeForHalfAngleM(halfAngleRad: Double, radiusM: Double): Double {
        require(radiusM > 0.0) { "天体半径必须为正，收到 $radiusM" }
        val sine = sin(halfAngleRad)
        if (sine <= 1e-9) return Double.POSITIVE_INFINITY
        return radiusM * (1.0 / sine - 1.0)
    }
}
