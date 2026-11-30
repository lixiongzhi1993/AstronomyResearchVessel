package com.spacetraveler.surface

import com.spacetraveler.planet.BodyScale
import kotlin.math.PI
import kotlin.math.asin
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
     * 门外预装配带的视距倍数（无量纲）：**2.0**。
     *
     * ## 它治的是哪件事（BUG-0160 根因 F-b）
     *
     * 64 个槽位装配实测 **2629 ms**（均 41 ms / 最坏 121 ms 一份）。旧实现只在
     * `canUseTerrainBand` 为真时才 `attach` 并每帧泵装配，于是"世界什么时候出现在窗外"
     * 由**装配速度**决定：87 m 门时接管落在 **5.47 m**，抬到 545 m 之后仍落在 480 m。
     *
     * 预装配带把"装"与"画"拆开：进入本带就开始装配（[inPreloadBand]），门打开时
     * 槽位早已建好，`T3 地形接管` 不再等待 2.6 s。
     *
     * ## 为什么是 2.0（时间预算的反解，不是拍脑袋）
     *
     * 地球：`1.2 × D(h) = 2 × 100 km` ⇒ `D = 166.7 km` ⇒ **h = 2 180 m**。
     * 预装配带 2 180 → 545 m = **1 635 m** 的下降余量：
     *
     * | 下降速度 | 留给装配的时间 |
     * | --- | --- |
     * | 25 m/s（进场常速） | **65 s** |
     * | 100 m/s | 16 s |
     * | 200 m/s | **8.2 s** |
     *
     * 即使 200 m/s 也是实测 2.6 s 的 **3 倍余量**；再高（>250 m/s）已属于 `landing hover`
     * 之外的非常规进场，那时会退化成旧行为（门外开始装、门内继续装），不会画错。
     *
     * 为什么不取 3.0：装配期每帧要占 **41 ms** 的 CPU（实测均值），带子越早开、这段
     * 掉帧就越多地落在"还在看 T2 窗面"的巡航段上。2.0 是"够用"与"别提前占 CPU"的交点。
     */
    /**
     * 预装配带相对接管带的倍数（见 [inPreloadBand]）。
     *
     * ## 为什么是 3.0（2026-11-30 第二轮实测）
     *
     * 2.0（地球 2 180 m）时实测：门外 8.9 s 只装出 **7 块**（0.79 块/s，单块生成 ~1.2 s 量级），
     * 视距门一开仍差 2 块，接管被推到门后 1.7 s。倍数 3.0 把地球的上沿抬到 **4 900 m**，
     * 在 200–500 m/s 的下降剖面下多给约 6 s，足够补上缺的 2–3 块。
     *
     * 再往上没有收益：装配 + 上传的总耗时由单块生成速度决定（0.8 块/s），
     * 而不是"带宽不够"；抬得更高只会让高空段多跑几十秒重帧（实测 90–150 ms/帧）。
     */
    const val PRELOAD_REACH_MULTIPLE: Double = 3.0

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
     * 地面段还能不能用（切片 G1 的判据）。
     *
     * 判据只有一条：**要求的地平距 × k 不超过视距上限**。等价于"地形外缘能盖住地平线"。
     * 不满足就不该进 T3 —— 否则地平线外会露出"世界尽头"（一条硬边）。
     *
     * @param radiusM 天体平均半径（米）
     * @param altitudeM 眼睛离平均球面的高度（米）
     * @param ceilingM 视距上限（米）
     * @return `true` = 这一档可以收地形
     */
    fun canUseTerrainBand(
        radiusM: Double,
        altitudeM: Double,
        ceilingM: Double = GROUND_DRAW_CEILING_M,
    ): Boolean = GROUND_HORIZON_MARGIN * horizonDistanceM(radiusM, altitudeM) <= ceilingM

    /**
     * 起飞侧**退出**判据的滞回倍数（无量纲）：`1.03`。
     *
     * ## 它治的是什么（BUG-0160 复现 #7）
     *
     * 上升穿过接管高度（地球 545 m）的那一帧，`canUseTerrainBand` 立刻变假 ⇒ 整层地形
     * 被一帧收掉、T2 窗面才开始淡入 —— 玩家看到一次"窗外闪"。
     * 抬 3% 让"退出"发生在 **578 m** 而不是 545 m，同时把"悬停在边界附近每帧翻转"
     * 变成一条单向的路：**进带用 [canUseTerrainBand]，退带用 [canKeepTerrainBand]**。
     *
     * ## 为什么只有 3%
     *
     * 退带高度越高，地形外缘离地平面越远 —— 1.2 倍地平距的余量本来就是为了盖住
     * "地平线上一条天空缝"。3% 只多要 3 km 视距，远小于 100 km 上限；
     * 再大（例如 10%）会让 `1.2 × D` 逼近上限，余量被吃掉。
     *
     * **高度上的放大要算，不能直读 3%**：判据作用在**视距** `D` 上，而 `h ≈ D² / (2R)`
     * ⇒ 视距 +3% 在高度上是 **+6.1%**（地球 545 → 578.2 m，实测日志 `T3-EXIT 开始交接 578.4m`）。
     * 3% 是"视距余量"的口径，不是"高度余量"。
     *
     * 它是**单向**的：下降时不读这个倍数，否则"什么时候开始有地"会随上一帧状态漂移。
     */
    const val TERRAIN_BAND_EXIT_MULTIPLE: Double = 1.03

    /**
     * 已经在画 T3 时，这一帧还应不应该**继续**画（退带判据）。
     *
     * 与 [canUseTerrainBand] 的关系必须满足：`canUseTerrainBand == true ⇒ canKeepTerrainBand == true`
     * （退带判据更宽，否则刚接管就会被判退带）。单测 `SurfaceDrawDistanceTest` 锁住这条单调包含。
     *
     * @param radiusM 天体平均半径（米）
     * @param altitudeM 眼睛离**脚下接触面**的高度（米）
     * @param ceilingM 视距上限（米）
     * @return `true` = 还可以继续画（已超出接管带但仍在滞回区里）
     */
    fun canKeepTerrainBand(
        radiusM: Double,
        altitudeM: Double,
        ceilingM: Double = GROUND_DRAW_CEILING_M,
    ): Boolean =
        GROUND_HORIZON_MARGIN * horizonDistanceM(radiusM, altitudeM) <=
            ceilingM * TERRAIN_BAND_EXIT_MULTIPLE

    /**
     * 是否进入 **T3 门外预装配带**（装配开始，但**不接管**）。
     *
     * ## 与 [canUseTerrainBand] 的关系（单调包含，不许反过来）
     *
     * 本带比接管带**严格更宽**：`PRELOAD_REACH_MULTIPLE = 2.0 > 1.0`，
     * 所以 `canUseTerrainBand == true ⇒ inPreloadBand == true`。
     * 库里的代码只在 `!canUseTerrainBand` 分支里调它 —— 接管分支自己会装。
     * 反过来的写法（接管分支也判预装配）会让"装配完成"与"门是否打开"重新耦合。
     *
     * ## 只回答"该不该开始装"，不回答"能不能画"
     *
     * 预装配期槽位建出来就是 `isVisible = false`，画面上仍然是 T2 窗面。
     * 谁能画只有一个判据：[canUseTerrainBand]。
     *
     * @param radiusM 天体平均半径（米）
     * @param altitudeM 眼睛离**脚下接触面**的高度（米）—— 与接管判据同一个量
     * @param ceilingM 视距上限（米）
     * @return `true` = 本帧可以泵装配（不产生任何可见副作用）
     */
    fun inPreloadBand(
        radiusM: Double,
        altitudeM: Double,
        ceilingM: Double = GROUND_DRAW_CEILING_M,
    ): Boolean =
        GROUND_HORIZON_MARGIN * horizonDistanceM(radiusM, altitudeM) <=
            ceilingM * PRELOAD_REACH_MULTIPLE

    /**
     * 预装配带的**上沿**高度（米）：反解 `k × D(h) = 倍数 × 上限`。
     *
     * `h² + 2Rh − (倍数 × 上限 / k)² = 0` ⇒ `h = −R + √(R² + (倍数 × 上限 / k)²)`。
     * 地球给出 **≈ 2 180 m**（`上限 = 100 km`、`倍数 = 2`），接管高度 545 m 的 4 倍。
     *
     * 只给日志与单测用：产品路径判"在不在带内"必须走 [inPreloadBand]，
     * 不要拿 `h ≤ 这个值` 自己再判一遍（`h` 的量纲是离地高度，直接用会漏掉 `h < 0` 的盆地）。
     *
     * @param radiusM 天体平均半径（米）
     * @param ceilingM 视距上限（米）
     * @return 高度（米）
     */
    fun preloadCeilingAltitudeM(
        radiusM: Double,
        ceilingM: Double = GROUND_DRAW_CEILING_M,
    ): Double {
        require(radiusM > 0.0) { "天体半径必须为正，收到 $radiusM" }
        require(ceilingM > 0.0) { "视距上限必须为正，收到 $ceilingM" }
        val reachM = ceilingM * PRELOAD_REACH_MULTIPLE / GROUND_HORIZON_MARGIN
        return -radiusM + sqrt(radiusM * radiusM + reachM * reachM)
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
