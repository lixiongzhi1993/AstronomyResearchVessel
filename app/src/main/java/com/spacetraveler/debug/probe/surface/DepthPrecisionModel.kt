package com.spacetraveler.debug.probe.surface

import kotlin.math.pow
import kotlin.math.tan

/**
 * V3 深度探针的**算术那一半**（纯逻辑，无 SDK、无 Android）。
 *
 * ## 要回答的问题
 *
 * 地面段要同时画「近 0.1 m」与「远 40 km」，深度比 4×10⁵。平台**用什么深度编码没有 API 可查**
 * （KB 06 §4.0.5 只记了"缓冲位宽不可选"）。三种编码的差距是**几个数量级**，所以必须实测；
 * 但实测之前先把"三种编码各自应该给出什么数字"算出来，这样量到的结果能立刻归类，
 * 而不是"看起来有点闪"。
 *
 * | 编码 | 远处（40 km）一个深度单位对应多少米 | 结论 |
 * | --- | --- | --- |
 * | 24 位定点（`0..1` 均匀） | ≈ 954 m | 40 km 档**完全不可用** |
 * | float32 普通 Z（`near..far` 投影） | ≈ 954 m | 同上（尾数等效 24 位） |
 * | float32 reversed-Z | ≈ 2 mm | 40 km 档**没问题** |
 *
 * 这三条就是"同样的浮点深度，换个公式差 5 个数量级"的证据（ADR-0003 §2.2 的 z-fighting 结论）。
 *
 * ## 2026-11-17 实测结论（模拟器，`模拟器已验证`）
 *
 * 四档逐档扫间隔后反演出的量子：**1 km → 0.4–1 m、4.65 km → 8–25 m、10.7 km → 120–150 m、
 * 40 km → 1 000–2 500 m**，`q ∝ z²` 成立 ⇒ 平台用的是**标准深度缓冲（非 reversed-Z、非对数深度）**，
 * 等效近平面 `n ≈ 0.05 m`（比上表按 `n = 0.1` 算的 954 m 大约 2 倍，属于近平面取值的差别）。
 * 另有两条同批结论：比较函数是 **`LEQUAL`**（`s`=0 共面时后画的块 100% 覆盖先画的块）；
 * **~150 km 以上深度判定不可靠**（200 km 档同一对照不再遮挡）。
 *
 * 完整证据与判据写法见 KB `pico-emulator/06-api-surface.md` §4.0.6；
 * 产品侧据此把壳半径定在 40 km（`docs/design/t3-terrain-implementation-plan.md` §6.4.2）。
 * 也就是说：本文件下半部分那三个 `*DepthResolutionM` 公式**不再是"三种可能"，而是"用来对照实测值"**
 * —— 谁与实测吻合谁就是平台的编码，现在已判定为 [fixedPointDepthResolutionM]（或等价的普通 float）。
 *
 * ## 近距离细档（2026-11-17 补测，`模拟器已验证`）
 *
 * 同一天又补测了 10 / 30 / 50 / 100 m 四档（名义距离；探针挂在宇宙世界时实体原点在窗心，
 * 有效距离比名义值小 4–5 m，见 KB 06 §4.0.7）：
 *
 * | 名义距离 | 实测量子 | 1 mm 够不够 |
 * | --- | --- | --- |
 * | 10 m | **28 µm** | 富余 35 倍 |
 * | 30 m | **0.5 mm** | 富余 2 倍（推荐当"毫米级"档） |
 * | 50 m | **1.0 mm** | 刚好卡在崖边（1 mm 时蓝块只剩 4%） |
 * | 100 m | **4.5 mm** | 不够 4 倍 |
 *
 * 所以"1 mm 量子"对应的距离是 **30–50 m**，反解公式给 29 m（[distanceForDepthResolutionM]）。
 * 实测比公式好 2–3 倍，方向是安全的；**不要**按公式把毫米级档放到 100 m。
 *
 * ## 测试图卡：一屏一档距离，每屏 3 格
 *
 * 4 档距离**不同时画**（4 行 × 8° 高在 ±9° 的窗孔里会互相遮住，斜上方那几格会落到窗框外，
 * 那时读到的"没画出来"是窗框造成的假象）。一屏只画一档距离的三格：
 *
 * ```
 * 一屏 = 一个距离（1 km / 4.65 km / 10.7 km / 40 km）    三列 = 间隔（0.1 m / 1 m / 10 m）
 * 每格 = 两个共面四边形：远块红色、近块蓝色（缩到 0.88，露出一圈红边当"这格画出来了"的信标）
 * ```
 *
 * 判读：**格心是蓝的 = 深度分辨得出这个间隔；格心变红/红蓝斑驳 = 分辨不出。**
 * 红色不是"装饰"：近块盖住远块时，深度若判不出前后，先画的远块会赢（`LESS` 相等即失败），
 * 于是格心由蓝变红 —— 这是一个**单向、可量**的判据，不依赖"闪不闪"的主观描述。
 *
 * 角向布局见 [chartCellsFor]：三格同高（俯仰 0）、偏航按 [COLUMN_STEP_DEG] 分开，
 * 每格角大小相同（距离只改世界尺寸）。
 */
object DepthPrecisionModel {

    /**
     * 图卡每格的半角（度），记为 **scale = 1** 时的基准值。
     *
     * 1.6° 是按「窗孔半角约 9°」给的：3 列 × (2 × 1.6° + 0.96° 间隙) 的横向半幅是 5.76°，
     * 正好落在窗内。**大窗（整墙风挡）上会按窗孔自动放大**（见 `DepthPrecisionChart`），
     * 所以这里不是"屏幕上最终多大"，而是"一屏三格放得下"的基准。
     */
    const val CELL_HALF_ANGLE_DEG: Double = 1.6

    /**
     * 相邻两列之间的**间隙**（相对半角）：0.6。
     *
     * 0.6 × 1.6° = 0.96° 的空白，足够在截图里把相邻两格分开（放大 4 倍后仍有 3.8°），
     * 又不至于让三格的横向半幅超出窗孔。
     */
    const val COLUMN_GAP_SHARE: Double = 0.6

    /**
     * 列间距（度）：`2 × 半角 + 间隙`。
     *
     * 写成派生值而不是另给一个常数：改半角时列间距必须跟着走，否则两格会叠在一起。
     */
    val COLUMN_STEP_DEG: Double get() = CELL_HALF_ANGLE_DEG * (2.0 + COLUMN_GAP_SHARE)

    /**
     * 三格布局的横向半幅（度）：`列距 + 半角`。
     *
     * 探针按窗孔缩放时用它当"设计半幅"（与 `GalaxyDistanceChart` 的 9° 同一角色）。
     */
    val DESIGN_HALF_SPAN_DEG: Double get() = COLUMN_STEP_DEG + CELL_HALF_ANGLE_DEG

    /**
     * 近块相对远块缩小的比例：0.88。
     *
     * 露出的一圈红边占半角的 12%（1.6° × 12% ≈ 0.19°，在大窗上按窗孔放大 4 倍后约 0.77°，
     * 2064 像素宽的截图上约 10–50 px），既足够判"这格画出来了"，又让格心留出足够大的
     * 纯色区域用于判前后。
     */
    const val NEAR_QUAD_SCALE: Double = 0.88

    /**
     * 图卡"抬头锚点"的距离（米）：**1.0**。
     *
     * ## 为什么非要有这么一个顶点
     *
     * 2026-11-17 实测（模拟器，同一进程 A/B）：**一整件网格的顶点若全部落在 ~10.24 km 之外，
     * 整件一个像素都不画**；同一份网格里只要有一个近处顶点，远处的格子照样画得出来
     * （`galaxy chart 5 1000 10000 20000 40000` 五块全命中 5.8–6.8 k px，
     * 而 `galaxy chart 20000 40000 60000` 差异像素 **0**）。
     *
     * 这说明"画到 1e12 m"那条旧结论（KB C69）**只在网格里含有近处顶点时成立** ——
     * 它当时的对照板就在 5 m，恰好把包围盒撑到了相机附近。判据本身没记录这件事，
     * 于是"整件都在远处"这种布局会被读成"远平面裁掉了"。
     *
     * 探针要量的距离恰恰是 10.7 km / 40 km，不补这个锚点就会读到"什么都没画出来"，
     * 与真实的深度结论无关。锚点是**零像素**的（半尺寸 1e-4 m，1 m 外 ≈ 0.006°），
     * 只为了让包围盒 / 顶点集里有一个近处证据。
     */
    const val NEAR_ANCHOR_DISTANCE_M: Double = 1.0

    /**
     * 锚点四边形的半尺寸（米）：1e-4。
     *
     * 不用 0：零面积的四边形会退化成 4 个重合顶点，平台侧对退化三角形的处理不可控；
     * 1e-4 m 在 1 m 外只占 0.006°，2064 像素宽、约 90° 视场下约 **0.14 px**，必然是零像素。
     */
    const val ANCHOR_HALF_SIZE_M: Double = 1e-4

    /** 列（间隔）方向上的偏航角（度）：左 / 中 / 右，由 [COLUMN_STEP_DEG] 派生。 */
    private val COLUMN_YAW_DEG: DoubleArray
        get() = DoubleArray(COLUMN_SEPARATION_M.size) { index ->
            (index - (COLUMN_SEPARATION_M.size - 1) / 2.0) * COLUMN_STEP_DEG
        }

    /**
     * 图卡的行距离（米）：**地面段阶梯**（`changes/2026-11-17-space-vs-ground-draw-distance.md` §2.3）。
     *
     * - 1 km：首片真几何壳（切片 D1 的第一档），浮点与深度都毫无风险；
     * - 4.65 km：地球站姿（1.7 m）的地平距，近带完整覆盖的距离；
     * - 10.7 km：地球 9 m 悬停的地平距，T3 的实际视距；
     * - 40 km：`k = 1.2` + 40 km 上限的那一档，最坏情况。
     */
    val ROW_DISTANCE_M = doubleArrayOf(1_000.0, 4_650.0, 10_700.0, 40_000.0)

    /**
     * 图卡的列间隔（米）：0.1 / 1 / 10。
     *
     * 0.1 m 是"贴地 9 m 时脚下顶点间距"的下限（L19 的 0.8 m 已经比它粗，
     * 但 V3 要量的是**深度**而不是顶点密度，所以留一档更严的）；
     * 10 m 是"深度明显够"的对照档 —— 如果连 10 m 都分不出来，说明不是精度问题而是根本没开深度测试。
     */
    val COLUMN_SEPARATION_M = doubleArrayOf(0.1, 1.0, 10.0)

    /**
     * `behind` 对照模式里蓝块退到红块**后面多远**（相对距离的份额）：0.1。
     *
     * ## 为什么不能用列间隔当后退量
     *
     * 2026-11-17 实测：`surface depth 40000 behind`（后退 10 m）与正常摆法
     * **逐像素几乎相同**（差值 > 20 的像素仅 58 个）。这有一个**无法排除的混淆**：
     * 若平台是 24 位定点深度，40 km 处一个深度单位≈954 m，10 m 的后退量会与红块
     * **量化到同一个深度值**，于是"后画的后赢"与"深度测试没开"给出同一张图。
     *
     * 所以对照模式必须把后退量推到**任何编码都分得开**的量级：
     * 0.1 × 40 km = 4 km，比 24 位定点在 44 km 处的量子（≈1.1 km）大 3.5 倍。
     * 代价是对照模式量不出精度 —— 它本来就只回答"深度测试到底在不在跑"，
     * 精度由正常摆法（列间隔 0.1 / 1 / 10 m）量。
     */
    const val BEHIND_OFFSET_SHARE: Double = 0.1

    /**
     * 测量矩阵的一格：一次「距离 × 间隔」试验。
     *
     * 注意它**不是同屏布局**：一屏只画一档距离（三格），因为 4 档距离 × 8° 高的格子
     * 在 ±9° 的窗孔里会互相遮住。矩阵只用来枚举试验与算判据。
     *
     * @param rowIndex 行号（0 = 最近的一档距离）
     * @param columnIndex 列号（0 = 最小的间隔）
     * @param distanceM 这一格离眼睛的距离（米）
     * @param separationM 两个共面四边形的前后间隔（米）
     * @param yawDeg 偏航角（度，右为正）：同一距离的三格在这里分开
     * @param pitchDeg 俯仰角（度，上为正）：同屏布局里恒为 0（见 [chartCellsFor]）
     */
    data class DepthChartCell(
        val rowIndex: Int,
        val columnIndex: Int,
        val distanceM: Double,
        val separationM: Double,
        val yawDeg: Double,
        val pitchDeg: Double,
    )

    /** 12 格**测量矩阵**（行 = 距离，列 = 间隔）。顺序稳定：先按行后按列。 */
    val CHART_CELLS: List<DepthChartCell> =
        ROW_DISTANCE_M.indices.flatMap { row ->
            COLUMN_SEPARATION_M.indices.map { column ->
                DepthChartCell(
                    rowIndex = row,
                    columnIndex = column,
                    distanceM = ROW_DISTANCE_M[row],
                    separationM = COLUMN_SEPARATION_M[column],
                    yawDeg = COLUMN_YAW_DEG[column],
                    pitchDeg = 0.0,
                )
            }
        }

    /**
     * 一个距离上**可同屏渲染**的三格（列 = 间隔，俯仰 0）。
     *
     * ## 为什么按距离拆成一屏一档
     *
     * 4 档距离若同时画，纵向要 4 × (2 × 半角) 再加间隙 ≈ 38° —— 而探针落在的这扇窗
     * 半角只有约 9°，斜上方那几格会落在窗框外，读出来的"没画出来"是**窗框**造成的假象。
     * 一屏一档距离，三格只占 5.76° 横向半幅，稳落在窗内；代价是要发 4 次指令、拍 4 张图。
     *
     * @param distanceM 这一屏的距离（米），必须为正
     * @param halfAngleDeg 每格半角（度）；探针按窗孔放大时传放大后的值
     * @param columnStepDeg 列间距（度）；默认按 [COLUMN_STEP_DEG] 等比于半角
     * @param separationOverrideM 覆盖三列的间隔（米）：给了就让**三格都用这个间隔**。
     *   用途是"抠临界值"——[COLUMN_SEPARATION_M] 只有三档（0.1 / 1 / 10 m），
     *   要二分出某一档距离上到底多小的间隔还能分辨，必须能自由给间隔。
     *   **允许 0**：0 = 两块完全共面，这是判"深度比较是 `LESS` 还是 `LEQUAL`"的唯一判据
     *   （`LESS` ⇒ 后画的近块被丢弃 ⇒ 格心红；`LEQUAL` ⇒ 后画的赢 ⇒ 格心蓝）。
     * @return 三格（顺序 = [COLUMN_SEPARATION_M] 的顺序，左 → 右）
     */
    fun chartCellsFor(
        distanceM: Double,
        halfAngleDeg: Double = CELL_HALF_ANGLE_DEG,
        columnStepDeg: Double = halfAngleDeg * (2.0 + COLUMN_GAP_SHARE),
        separationOverrideM: Double? = null,
    ): List<DepthChartCell> {
        require(distanceM > 0.0) { "距离必须为正，收到 $distanceM" }
        require(halfAngleDeg > 0.0) { "半角必须为正，收到 $halfAngleDeg" }
        require(columnStepDeg > 2.0 * halfAngleDeg) {
            "列间距 $columnStepDeg° 必须大于格宽 ${2.0 * halfAngleDeg}°（否则相邻两格重叠，判不出是哪一个）"
        }
        if (separationOverrideM != null) {
            require(separationOverrideM >= 0.0) { "覆盖间隔必须非负（0 = 完全共面），收到 $separationOverrideM" }
            require(separationOverrideM < distanceM) { "覆盖间隔 $separationOverrideM 必须小于距离 $distanceM" }
        }
        val rowIndex = ROW_DISTANCE_M.indexOfFirst { it == distanceM }
        return COLUMN_SEPARATION_M.mapIndexed { column, separation ->
            DepthChartCell(
                rowIndex = rowIndex,
                columnIndex = column,
                distanceM = distanceM,
                separationM = separationOverrideM ?: separation,
                yawDeg = (column - (COLUMN_SEPARATION_M.size - 1) / 2.0) * columnStepDeg,
                pitchDeg = 0.0,
            )
        }
    }

    /**
     * float32 在给定量级上的最小可分辨差（米）：`ulp(value)`。
     *
     * 用途是判"顶点坐标够不够细"：40 km 处 **3.9 mm**、6,371 km 处 **0.5 m**（ADR-0003 §2.2）。
     * 顶点是 float32，所以任何"把 6.4e6 直接放进顶点"的做法都会把 9 m 的命中距离量化掉。
     *
     * @param meters 坐标量级（米，取绝对值）
     * @return 该量级上一个 float32 步长（米）；传 0 或非有限值时返回 0
     */
    fun float32UlpMeters(meters: Double): Double {
        if (!meters.isFinite() || meters == 0.0) return 0.0
        val magnitude = kotlin.math.abs(meters)
        // 超过 float32 上限的量级在图形里根本不会出现，按上限算即可
        val asFloat = magnitude.coerceAtMost(Float.MAX_VALUE.toDouble()).toFloat()
        return Math.ulp(asFloat).toDouble()
    }

    /**
     * **定点（整数）深度**在距离 [distanceM] 处的分辨率（米）。
     *
     * 标准 OpenGL 透视映射 `d = f/(f−n) · (1 − n/z)`，`d ∈ [0,1]`，共 [bits] 位：
     *
     * `Δz = z² (f − n) / (f · n · 2^bits)`
     *
     * 24 位、`n = 0.1 m`、`f = 40 km` 时，40 km 处一个深度单位 ≈ **954 m** ——
     * 也就是说 40 km 档在这个编码下**连"前后"都分不出来**，不是"轻微闪烁"。
     *
     * @param distanceM 观察距离（米），必须 > [nearM] 且 ≤ [farM]
     * @param nearM 近平面（米）
     * @param farM 远平面（米）
     * @param bits 深度位数（定点时为整数位宽）
     */
    fun fixedPointDepthResolutionM(
        distanceM: Double,
        nearM: Double,
        farM: Double,
        bits: Int = 24,
    ): Double {
        require(distanceM > 0.0) { "距离必须为正，收到 $distanceM" }
        require(nearM > 0.0 && farM > nearM) { "需要 0 < near < far，收到 near=$nearM far=$farM" }
        require(distanceM <= farM) { "观察距离 $distanceM 不能超过远平面 $farM（超过时该距离根本画不出来）" }
        // 上限放到 64：这个函数也被用来反问"要多少位才够"，答案会超过 32 位（40 km 分辨 1 m ≈ 34 位）
        require(bits in 8..64) { "位宽必须在 8..64，收到 $bits" }
        return distanceM * distanceM * (farM - nearM) / (farM * nearM * 2.0.pow(bits))
    }

    /**
     * **反解**：要让 [distanceM] 处的量子达到 [resolutionM]，观察距离最远能到多少米。
     *
     * 就是 [fixedPointDepthResolutionM] 的逆：`z = sqrt(Δz · f · n · 2^bits / (f − n))`。
     *
     * ## 为什么需要这个函数（而不是查表）
     *
     * "哪一档能做到 1 mm" 是**设计问题**，而且答案随近平面变 —— 2026-11-17 实测平台的有效
     * 近平面在 0.05–0.14 m 之间（KB 06 §4.0.7），不是我们设的值。所以档位不能写死成"30 m"，
     * 必须能从实测的近平面反算。实测对照（`n = 0.05 m`、`f = 40 km`）：
     *
     * | 目标量子 | 反解距离 | 实测（名义距离） |
     * | --- | --- | --- |
     * | 1 mm | **29.0 m** | 30 m 档 0.5 mm、50 m 档 1.0 mm |
     * | 1 cm | 91.6 m | 100 m 档 4.5 mm（实测比公式好 2 倍） |
     * | 1 m | 916 m | 1 km 档 0.4–1 m |
     *
     * 实测比公式好的方向是**安全的**（真实能分辨的间隔更小），所以按公式取档位不会超出精度。
     *
     * @param resolutionM 目标量子（米），必须为正
     * @param nearM 近平面（米）
     * @param farM 远平面（米），必须 > [nearM]
     * @param bits 深度位数，默认 24
     * @return 该量子能维持的最大观察距离（米）；超过远平面时返回 `farM`（再远本来就不画）
     */
    fun distanceForDepthResolutionM(
        resolutionM: Double,
        nearM: Double,
        farM: Double,
        bits: Int = 24,
    ): Double {
        require(resolutionM > 0.0) { "目标量子必须为正，收到 $resolutionM" }
        require(nearM > 0.0 && farM > nearM) { "需要 0 < near < far，收到 near=$nearM far=$farM" }
        require(bits in 8..64) { "位宽必须在 8..64，收到 $bits" }
        val square = resolutionM * farM * nearM * 2.0.pow(bits) / (farM - nearM)
        return kotlin.math.sqrt(square).coerceAtMost(farM)
    }

    /**
     * **float32 普通 Z**（`near..far` 透视投影，非 reversed）在 [distanceM] 处的分辨率（米）。
     *
     * 深度值 `d ≈ f/(f−n)`（远处趋近 1），float32 在 `d ≈ 1` 附近一个步长是 `2^-24`，
     * 换算回距离与 24 位定点**同量级** —— 这正是"浮点深度天生更准"是误解的原因：
     * 精度损失来自**把 z 压进 [0,1] 的非线性映射**，不是来自"定点 vs 浮点"。
     *
     * @param distanceM 观察距离（米）
     * @param nearM 近平面（米）
     * @param farM 远平面（米）
     * @param mantissaBits float32 尾数位数（23 显式 + 1 隐含 = 24）
     */
    fun normalizedFloatDepthResolutionM(
        distanceM: Double,
        nearM: Double,
        farM: Double,
        mantissaBits: Int = 24,
    ): Double = fixedPointDepthResolutionM(distanceM, nearM, farM, bits = mantissaBits)

    /**
     * **reversed-Z float32** 在 [distanceM] 处的分辨率（米）。
     *
     * `d = (1/z − 1/f) / (1/n − 1/f)`：近处 `d ≈ 1`、远处 `d → 0`，
     * 于是远处落进 float32 的**小指数区**，一个步长变得极小。
     * `Δz = ulp(d) · z² · (1/n − 1/f)`。
     *
     * 40 km、`n = 0.1`、`f = 40 km` 时结果约 **2 mm** —— 与定点的 954 m 差 5 个数量级。
     *
     * @param distanceM 观察距离（米）
     * @param nearM 近平面（米）
     * @param farM 远平面（米）
     */
    fun reversedZFloatDepthResolutionM(
        distanceM: Double,
        nearM: Double,
        farM: Double,
    ): Double {
        require(distanceM > 0.0) { "距离必须为正，收到 $distanceM" }
        require(nearM > 0.0 && farM > nearM) { "需要 0 < near < far，收到 near=$nearM far=$farM" }
        // 恰好在远平面时 reversed-Z 的深度值 = 0，此时"一个深度单位"退化成 0（数学上确实如此），
        // 量出来的会是个无意义的 denormal —— 直接拒绝，让调用方把远平面放到观察距离之外。
        require(distanceM < farM) { "观察距离 $distanceM 必须严格小于远平面 $farM（否则深度值为 0）" }
        val depthValue = ((1.0 / distanceM) - (1.0 / farM)) / ((1.0 / nearM) - (1.0 / farM))
        val ulp = float32UlpMeters(depthValue)
        val slope = distanceM * distanceM * ((1.0 / nearM) - (1.0 / farM))
        return ulp * slope
    }

    /**
     * 某一格在给定编码下能否分辨（判据：**一个深度单位 < 间隔 / 4**）。
     *
     * 留 4 倍余量而不是"刚好大于间隔"：共面片段的深度差还要覆盖抖动、
     * 斜视时的局部斜率与"两个三角形内部插值误差"，贴边过线等于没解决。
     *
     * @param cell 图卡的一格
     * @param resolutionM 该距离上一个深度单位对应的米数
     */
    fun canResolve(cell: DepthChartCell, resolutionM: Double): Boolean =
        resolutionM * RESOLVE_SAFETY_FACTOR < cell.separationM

    /** 判"能不能分辨"时留的余量倍数：4（理由见 [canResolve]）。 */
    const val RESOLVE_SAFETY_FACTOR: Double = 4.0

    /**
     * 一格的世界半尺寸（米）：`distance × tan(半角)`。
     *
     * 图卡所有格子的**角大小相同**，所以远近两行的世界尺寸差 40 倍 ——
     * 这正是"按角径摆放"的做法（与天体 / 星点同一套口径）。
     *
     * @param cell 图卡的一格
     */
    fun cellHalfSizeM(cell: DepthChartCell): Double =
        cell.distanceM * tan(Math.toRadians(CELL_HALF_ANGLE_DEG))

    /**
     * 一行表格：三种编码在四档距离上的分辨率（米）。用于日志与文档。
     *
     * @param nearM 近平面（米）
     * @param farM 远平面（米）
     */
    fun resolutionTable(nearM: Double, farM: Double): List<String> =
        ROW_DISTANCE_M.map { distance ->
            val fixed = fixedPointDepthResolutionM(distance, nearM, farM)
            val normal = normalizedFloatDepthResolutionM(distance, nearM, farM)
            val reversed = reversedZFloatDepthResolutionM(distance, nearM, farM)
            "距离=${"%.0f".format(distance)}m 定点24=%.3gm 普通float=%.3gm reversedZ=%.3gm"
                .format(fixed, normal, reversed)
        }

    /**
     * "要多少位定点深度才够"（米 → 位）：`bits = ceil(log2(z²(f−n)/(f n Δz)))`。
     *
     * 用途：如果实测发现平台是定点深度，这条能直接算出"退回多少公里视距才够"，
     * 而不是靠试。
     *
     * @param distanceM 观察距离（米）
     * @param separationM 需要分辨的间隔（米）
     * @param nearM 近平面（米）
     * @param farM 远平面（米）
     */
    fun requiredFixedDepthBits(
        distanceM: Double,
        separationM: Double,
        nearM: Double,
        farM: Double,
    ): Int {
        require(separationM > 0.0) { "间隔必须为正，收到 $separationM" }
        val units = distanceM * distanceM * (farM - nearM) / (farM * nearM * separationM)
        return kotlin.math.ceil(kotlin.math.log2(units)).toInt()
    }

    /**
     * 深度比（近/远的比值），只用于日志与"口径统一"。
     *
     * 地面段 `0.1 m / 40 km = 4×10⁵`；太空段是另一个绘制上下文（~1e13），
     * **不能**与它互相代入（`changes/2026-11-17-space-vs-ground-draw-distance.md` §2.4）。
     */
    fun depthRatio(nearM: Double, farM: Double): Double {
        require(nearM > 0.0) { "近平面必须为正，收到 $nearM" }
        return farM / nearM
    }

    /** 图卡的一行说明（日志用）。 */
    fun describeCell(cell: DepthChartCell): String =
        "格 r${cell.rowIndex}c${cell.columnIndex} 距离=${"%.0f".format(cell.distanceM)}m " +
            "间隔=%.1fm 偏航=%.0f° 俯仰=%.0f° 半尺寸=%.0fm"
                .format(cell.separationM, cell.yawDeg, cell.pitchDeg, cellHalfSizeM(cell))

    /** 一行图卡概览（日志用）：距离数列 × 间隔数列。 */
    fun describeChart(): String =
        "行距离=" + ROW_DISTANCE_M.joinToString("/") { "%.0fm".format(it) } +
            " 列间隔=" + COLUMN_SEPARATION_M.joinToString("/") { "%.2fm".format(it) } +
            " 共 ${CHART_CELLS.size} 格 半角=${CELL_HALF_ANGLE_DEG}°"
}
