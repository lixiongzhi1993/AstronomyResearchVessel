package com.spacetraveler.starmap

/**
 * 舱内那张全息沙盘的**几何与姿态**。
 *
 * ## 三层坐标，不要混
 *
 * | 层 | 单位 | 原点 | 谁用 |
 * | --- | --- | --- | --- |
 * | 世界（星图）坐标 | Mpc | 银河系 | `ChartCatalog` / `StarMapLock` / `StarMapTargets` |
 * | 沙盘坐标 | 米 | 沙盘中心（瞄准圈圆心） | 点云 / 飞船标记 / 微波背景壳 |
 * | Stage 坐标 | 米 | 玩家脚下 | 实体变换 |
 *
 * 沙盘中心在 Stage 里的位置由 [CENTER_HEIGHT_M] 与桌子摆位决定（见 `starmap/adapter`）；
 * 本文件的 [`sandboxPositionM`] 给的是**相对沙盘中心**的米数。
 *
 * ## 为什么点云不在每帧重算
 *
 * 世界→沙盘是 `(P − focus) × zoom` 这个**相似变换**：平移与等比缩放都能用实体变换表达。
 * 但直接把 `zoom` 放进实体缩放会让 `Float` 在 `focus × zoom ≈ 4×10⁶ m` 量级上
 * 丢掉 0.5 m 的精度（一个星系只有 2 cm），所以：
 *
 * - **平移**只改实体位置（精确，且每帧只写一次变换）；
 * - **缩放**在离散档位上重建顶点（顶点已乘好 `zoom`），重建之间用实体缩放做过渡。
 *
 * 这条分工是 `docs/knowledge-base/pico-emulator/06-api-surface.md` §7.4.1
 * （`replaceWithMeshModel ≈ 11.5 ms / 1000 顶点`）的直接后果：
 * 万级顶点每帧重传就是 100 ms 级卡顿，只能"离散重建 + 连续变换"。
 */
object StarMapSandbox {

    /**
     * 桌面（雷达屏）半径（米）。模型边界球与它**同半径**（见 [MODEL_RADIUS_M]）。
     *
     * Tripo 模型 `starmap/hologram_table_v1.glb` 原始尺度下桌面半径 0.411 m，这里缩到 0.34 m
     * （量测方法见 `app/src/main/assets/starmap/SOURCE.md`）。模型米 → 世界米的换算在
     * `StarMapTableModel.tableModelTransformScale()` 里，**不要**在这里直接写模型米数。
     */
    const val TABLE_RADIUS_M: Float = 0.34f

    /**
     * 桌面（雷达屏）离地高度（米）。
     *
     * 不是独立设计值，而是**从星图桌模型的比例推出来的**：模型原始桌面半径 0.411 m、
     * 桌面高 0.841 m；等比缩到 `TABLE_RADIUS_M` 之后，桌面高 = 0.34 × 0.841 / 0.411 ≈ 0.695 m。
     *
     * 换模型就要重新量这两个比值并改这里，否则球会半埋进桌面或浮在半空。
     */
    const val TABLE_HEIGHT_M: Float = 0.695f

    /**
     * 全息球底面与桌面上表面之间的悬浮间隙（米）。
     *
     * 5 cm：站在桌边平视能明确看出"球是浮在桌面上方"，又不会高到球顶挡住正前方舷窗。
     *
     * **不要改回负值或 0**：2026-11-14 之前沙盘中心只比桌面高 6 cm，而球半径 = 桌半径
     * = 0.34 m，于是球有 0.28 m 沉在桌面以下 —— 实机就是"只有上半球露出来、桌面绿雷达屏
     * 被橙色球壳整个盖住"（用户当天的反馈第 1 条）。
     */
    const val HOLOGRAM_FLOAT_GAP_M: Float = 0.05f

    /**
     * 沙盘里的模型边界球半径（米）。
     *
     * 这是**整个可观测宇宙的显示半径**：世界里的 15323 Mpc（壳 × 1.10）压成 34 cm。
     * 改它会同时改变点云密度与飞船标记大小，不是随手可调的观感值。
     *
     * **与 [TABLE_RADIUS_M] 恒等是需求**（用户 2026-11-13：「星图模型缩小到直径与圆柱
     * 桌面直径相同」）。写成同一个常量而不是两个数值，是为了让这条等式不可能因为
     * 以后单改一处而漂掉 —— `StarMapSandboxTest` 会直接断言两者相等。
     */
    const val MODEL_RADIUS_M: Float = TABLE_RADIUS_M

    /**
     * 沙盘中心离地高度（米）= 桌面高度 + 球半径 + 悬浮间隙。
     *
     * 这个式子把"球底面正好在桌面上方 [HOLOGRAM_FLOAT_GAP_M]"写成恒等式：
     * 球心比桌面高 `半径 + 间隙`，球底自然就在桌面上方 `间隙`。
     * 以前写成"桌面 + 6 cm"这种独立观感值时，改球半径就会重新穿模。
     */
    const val CENTER_HEIGHT_M: Float = TABLE_HEIGHT_M + MODEL_RADIUS_M + HOLOGRAM_FLOAT_GAP_M

    /** 整组外框从桌底到全息球顶，前缘还要覆盖向玩家伸出的控制面板。 */
    const val HALF_HEIGHT_M = (CENTER_HEIGHT_M + MODEL_RADIUS_M) * 0.5f
    const val CONSOLE_PROTRUDE_M = 0.055f
    const val HALF_DEPTH_M = TABLE_RADIUS_M + CONSOLE_PROTRUDE_M + 0.035f

    /**
     * 瞄准圈半径（米）。直径 16 mm，是 2026-11-13 那一版 64 mm 直径的 1/4。
     *
     * 旧圈在沙盘中心挡住瞄准点。飞船标记仍按这个半径的面积对齐
     * （见 [SHIP_MARKER_RADIUS_M]）。
     */
    const val RETICLE_RADIUS_M: Float = 0.008f

    /**
     * 瞄准圈内径 / 外径。
     *
     * 旧圈线宽是半径的 0.10，绝对宽度 3.2 mm。直径收到 1/4 之后若比例不变，
     * 线会变成 0.8 mm。这里把绝对线宽收到旧值的 1/2（1.6 mm），
     * 所以内径比是 `1 - 1.6/8 = 0.80`。
     */
    const val RETICLE_INNER_RATIO: Float = 0.80f

    /**
     * "面积翻到 2 倍"对应的半径倍数：√2 ≈ 1.4142。
     *
     * 为什么是 √2 不是 2：面积 ∝ 半径²，实体是等比缩放，所以半径乘 √2 正好面积 ×2。
     * 负责人 2026-11-15 的原话是"面积需增大到当前 2 倍左右"——按面积算，不按直径算。
     */
    private const val SHIP_MARKER_AREA_DOUBLE_FACTOR: Float = 1.41421356f

    /**
     * 飞船标记的实体缩放半径（米）。实体等比缩放，所以它同时决定长度与面积。
     *
     * ## 当前值怎么来的
     *
     * 起点是"与瞄准圈面积近似相等"（需求原文"大小与黄线圈面积近似相同即可"）：
     * 圈面积 πr² ⇒ 同面积半径就是同一个数，但飞船轮廓本身是长条（长约 2r、宽约 1r），
     * 所以取 0.82 倍让"长条的外接圆"与圈贴合。
     *
     * 在这之上再乘 [SHIP_MARKER_AREA_DOUBLE_FACTOR]（2026-11-15 负责人："飞船标识太小了，
     * 面积需增大到当前 2 倍左右"）⇒ 现在外接圆比黄圈**大一圈**（约 1.16 倍半径），这是刻意的。
     *
     * ## 注意：实际画出来的轮廓半径是它的一半
     *
     * 物体网格 [SHIP_OUTLINE] 归一化到"外接圆半径 0.5"（机头 +0.50），
     * 所以 0.5 × 这个值才是轮廓的实际外接圆半径。改大小只需要动这里。
     */
    const val SHIP_MARKER_RADIUS_M: Float =
        RETICLE_RADIUS_M * 0.82f * SHIP_MARKER_AREA_DOUBLE_FACTOR

    /**
     * 航点**实心绿色光点**的半径（米）。3.5 mm。
     *
     * 需求原文："航点绿色光点应该比星图中心的目标瞄准/锁定光圈更小"。
     * 瞄准圈半径 [RETICLE_RADIUS_M] = 8 mm，这里取它的 0.4375 倍 ⇒ 面积约 1/5。
     * 再小（< 2 mm）在 1.16 m 视距、模拟器 2.7 cm/px 的分辨率下会不足 1 像素。
     */
    const val WAYPOINT_DOT_RADIUS_M: Float = 0.0035f

    /**
     * 两个航点光点相距小于这个值（沙盘米）就**合并成一个**。9 mm。
     *
     * 判据是"看起来重合"：光点直径 7 mm，9 mm 时两个圆已经叠在一起、分不出是几个；
     * 12 mm 起就能看出是两颗。取 9 mm 是"不叠住"与"不误合并"的折中。
     * 注意这是**沙盘米**：地图放大时光点间距变大，所以同一对航点会在某个倍率上自动分开。
     */
    const val WAYPOINT_MERGE_RADIUS_M: Float = 0.009f

    /** 1 沙盘米对应多少 Mpc（开局尺度下）。 */
    fun mpcPerSandboxMeter(): Double =
        StarMapScale.modelBoundaryRadiusMpc() / MODEL_RADIUS_M.toDouble()

    /** 1 Mpc 对应多少沙盘米（开局尺度下）。 */
    fun sandboxMetersPerMpc(): Double =
        MODEL_RADIUS_M.toDouble() / StarMapScale.modelBoundaryRadiusMpc()

    /**
     * 世界点 → 相对沙盘中心的位移（米），**含当前放大倍数**。
     *
     * @param worldMpc 世界坐标（Mpc）
     * @param view 当前视角
     */
    fun sandboxPositionM(worldMpc: ChartVector, view: StarMapView): ChartVector =
        StarMapScale.sandboxPoint(worldMpc, view) * sandboxMetersPerMpc()

    /**
     * 顶点重建时用的局部坐标（米）：相对**重建那一刻的焦点**，已乘放大倍数。
     *
     * 之后只要把内容实体平移 `[contentOffsetM]`，就等价于"焦点走到了新位置"。
     * 放大倍数变了就必须重建 —— 那是唯一不能靠平移吸收的一项。
     *
     * @param worldMpc 世界坐标（Mpc）
     * @param buildFocusMpc 重建那一刻的焦点（Mpc）
     * @param view 当前视角（只用它的放大倍数）
     */
    fun localPointM(worldMpc: ChartVector, buildFocusMpc: ChartVector, view: StarMapView): ChartVector =
        (worldMpc - buildFocusMpc) * (StarMapScale.mapZoom(view) * sandboxMetersPerMpc())

    /**
     * 点云实体的平移量（米）：把"建在旧焦点上的顶点"搬回当前焦点下。
     *
     * `local(P) + offset = sandboxPositionM(P)` 必须成立，这条等式是本文件的核心不变式。
     *
     * @param buildFocusMpc 重建那一刻的焦点（Mpc）
     * @param view 当前视角
     */
    fun contentOffsetM(buildFocusMpc: ChartVector, view: StarMapView): ChartVector =
        (buildFocusMpc - view.focusMpc) * (StarMapScale.mapZoom(view) * sandboxMetersPerMpc())

    /**
     * 屏幕（沙盘）上的一个长度，换算成世界长度（Mpc）。
     *
     * 触摸盘的拖动量是米，要换成"焦点该走多少 Mpc"才能调 `StarMapView.panned`。
     *
     * @param meters 沙盘上的位移（米）
     * @param view 当前视角
     */
    fun worldLengthMpc(meters: Double, view: StarMapView): Double =
        meters / (StarMapScale.mapZoom(view) * sandboxMetersPerMpc())
}

/**
 * 沙盘内容的姿态：**世界坐标 → 沙盘显示**的旋转。
 *
 * 只有偏航与俯仰两个自由度，与 [ChartCamera] 的 (yaw, pitch) 是同一套角度：
 * 玩家"绕着桌子转"等价于"内容反向转"，所以这里用**内容旋转**表达，
 * 这样点云与飞船标记都不必重算，写一次实体四元数就够。
 *
 * 分量顺序 `(x, y, z, w)`，与 SDK 的 `Quat` 一致；语义是**局部 → 世界**。
 *
 * @param x 四元数 x
 * @param y 四元数 y
 * @param z 四元数 z
 * @param w 四元数 w
 */
data class ChartRotation(
    val x: Float,
    val y: Float,
    val z: Float,
    val w: Float,
) {

    /** 旋转一个向量（`this · v · this⁻¹`）。[direction] 不必是单位长度。 */
    fun rotate(direction: ChartVector): ChartVector {
        val tx = 2.0 * (y * direction.z - z * direction.y)
        val ty = 2.0 * (z * direction.x - x * direction.z)
        val tz = 2.0 * (x * direction.y - y * direction.x)
        return ChartVector(
            direction.x + w * tx + (y * tz - z * ty),
            direction.y + w * ty + (z * tx - x * tz),
            direction.z + w * tz + (x * ty - y * tx),
        )
    }

    companion object {

        /** 不旋转。 */
        val IDENTITY = ChartRotation(0f, 0f, 0f, 1f)

        /**
         * 偏航或俯仰相对上次上传变了大约 3°，光点法线就要重算。
         *
         * 光点网格的法线是在上传那一帧、按当时的内容旋转折进局部坐标的。
         * 之后内容旋转每帧都写到实体上，法线不重算就会被带到侧面，圆面变扁。
         *
         * @param builtYawRadians 上次上传时的偏航；NaN 表示还没上传过
         * @param builtPitchRadians 上次上传时的俯仰
         * @param yawRadians 当前偏航（弧度）
         * @param pitchRadians 当前俯仰（弧度）
         */
        fun rotationStale(
            builtYawRadians: Double,
            builtPitchRadians: Double,
            yawRadians: Double,
            pitchRadians: Double,
        ): Boolean {
            if (builtYawRadians.isNaN() || builtPitchRadians.isNaN()) return false
            return kotlin.math.abs(yawRadians - builtYawRadians) > ROTATION_REBUILD_RADIANS ||
                kotlin.math.abs(pitchRadians - builtPitchRadians) > ROTATION_REBUILD_RADIANS
        }

        /** 大约 3°。再小的拖动不必重传整团光点。 */
        const val ROTATION_REBUILD_RADIANS: Double = 0.05

        /**
         * 由偏航 + 俯仰构造内容旋转：`R = Rx(pitch) · Ry(yaw)`。
         *
         * 内容的实体变换要等于"世界坐标 → 画面坐标"的矩阵
         * （`ChartCamera.basis` 的三个轴构成的那个旋转）。
         * 那个矩阵等于 `Rx(pitch) · Ry(yaw)`：先绕 +Y 把方位转掉，再绕 +X 把俯仰转掉。
         * 写成 `Ry · Rx` 会让"先俯仰后偏航"，斜着转的时候画面会绕着一个倾斜轴滚，
         * 表现是星图在转动时自己歪掉。
         *
         * 俯仰正方向 = 从上往下看（与 [ChartCamera.basis] 的仰角同号）。
         *
         * @param yawRadians 偏航（弧度）
         * @param pitchRadians 俯仰（弧度）
         */
        fun yawPitch(yawRadians: Double, pitchRadians: Double): ChartRotation {
            val halfYaw = (yawRadians * 0.5).toFloat()
            val halfPitch = (pitchRadians * 0.5).toFloat()
            val yawQuat = ChartRotation(0f, kotlin.math.sin(halfYaw), 0f, kotlin.math.cos(halfYaw))
            val pitchQuat = ChartRotation(kotlin.math.sin(halfPitch), 0f, 0f, kotlin.math.cos(halfPitch))
            return pitchQuat.times(yawQuat)
        }
    }

    /** 四元数乘法：先应用 [other]，再应用自己（`this · other`）。 */
    fun times(other: ChartRotation): ChartRotation = ChartRotation(
        x = w * other.x + x * other.w + y * other.z - z * other.y,
        y = w * other.y - x * other.z + y * other.w + z * other.x,
        z = w * other.z + x * other.y - y * other.x + z * other.w,
        w = w * other.w - x * other.x - y * other.y - z * other.z,
    )
}

/**
 * 沙盘上的一帧"内容摆放"：实体位置、旋转，以及"顶点是按哪个放大倍数建的"。
 *
 * @param offsetM 内容实体相对沙盘中心的平移（米）
 * @param rotation 内容姿态
 * @param buildZoom 顶点重建时的放大倍数（= [StarMapScale.mapZoom]）
 * @param transientScale 位置上还差的倍数。光点实体不能乘它，见 [dotEntityScale]
 */
data class StarMapScenePose(
    val offsetM: ChartVector,
    val rotation: ChartRotation,
    val buildZoom: Double,
    val transientScale: Double,
) {
    companion object {

        /**
         * 由当前视角与"顶点重建时的焦点 + 放大倍数"算出这一帧的摆放。
         *
         * @param view 当前视角
         * @param buildFocusMpc 顶点重建时的焦点（Mpc）
         * @param buildZoom 顶点重建时的放大倍数
         */
        fun of(view: StarMapView, buildFocusMpc: ChartVector, buildZoom: Double): StarMapScenePose {
            val zoom = StarMapScale.mapZoom(view)
            return StarMapScenePose(
                offsetM = (buildFocusMpc - view.focusMpc) *
                    (zoom * StarMapSandbox.sandboxMetersPerMpc()),
                rotation = ChartRotation.yawPitch(view.yawRadians, view.pitchRadians),
                buildZoom = buildZoom,
                // 位置公式里仍记着这个倍数。光点网格不能拿它做实体缩放，否则点径一起变。
                transientScale = if (buildZoom > 0.0) zoom / buildZoom else 1.0,
            )
        }

        /**
         * 光点与体积雾实体的缩放。
         *
         * 放大已经写进顶点间距（[StarMapSandbox.localPointM]）。
         * 再把 [StarMapScenePose.transientScale] 乘到实体上，四边形半径会一起变大，
         * 光点就变成圆斑。间距靠重建顶点跟上，点径保持网格里的米数。
         */
        fun dotEntityScale(): Float = 1f
    }
}

/** 飞船位置标记在沙盘上的三种样子（需求原文第 3、5 条）。 */
enum class ShipMarkerStyle {

    /**
     * 不画，三种原因：飞船在模型边界外、不知道飞船在哪、微波背景壳不透明。
     *
     * 第三种与光点、絮状结构同一条判据（[StarMapScale.interiorVisible]）：
     * 眼睛在壳外，不透明壳把内部整层挡住，标记画了也看不见。
     */
    HIDDEN,

    /** 常规：绿色线框轮廓、内部透明。 */
    DOCKED_OUTLINE,

    /** 巡航 / 跃迁途中：红色半透明、无边框。 */
    TRANSIT_SOLID,
}

/**
 * 飞船位置标记这一帧的样子。
 *
 * @param style 画成什么样
 * @param positionM 相对沙盘中心的位置（米，**旋转前**；由内容实体继承旋转）
 * @param radiusM 标记外接圆半径（米），与瞄准圈面积近似相等
 * @param ageSeconds 距离上次切换样式过了多久（秒），用来做淡入
 */
data class ShipMarker(
    val style: ShipMarkerStyle,
    val positionM: ChartVector,
    val radiusM: Float,
    val ageSeconds: Float = 0f,
) {
    /** 是否要画。 */
    val visible: Boolean get() = style != ShipMarkerStyle.HIDDEN
}

/**
 * 由"飞船的世界位置 + 当前视角 + 是否在途中"算出标记。
 *
 * ## 为什么边界判断用**旋转前**的沙盘坐标
 *
 * 模型边界球是沙盘自己的球，旋转不会改变点到球心的距离，所以先判距离再旋转，
 * 与"先旋转再判"等价，但少一次四元数运算，也好在单测里直接断言数值。
 *
 * ## 壳不透明时不画（负责人 2026-11-15 决定）
 *
 * 眼睛在壳外，不透明的微波背景把内部整层挡住，标记也不例外。判据与光点、絮状结构
 * 共用 [StarMapScale.interiorVisible]，**不**另判"标记离球心是否在壳半径以内"：
 * 模型边界比壳大 10%，只藏壳内的那部分会在球壳边缘留下一颗孤立的绿点 ——
 * 与"地图外面不能留孤零零的点"是同一种毛病。
 *
 * @param shipWorldMpc 飞船的世界位置（Mpc）；`null` = 不知道在哪，标记隐藏
 * @param view 当前视角
 * @param inTransit 是否正在巡航 / 跃迁途中
 * @param ageSeconds 样式保持时间（秒）
 */
fun shipMarkerOf(
    shipWorldMpc: ChartVector?,
    view: StarMapView,
    inTransit: Boolean,
    ageSeconds: Float = 0f,
): ShipMarker {
    val hidden = ShipMarker(
        style = ShipMarkerStyle.HIDDEN,
        positionM = ChartVector.ZERO,
        radiusM = StarMapSandbox.SHIP_MARKER_RADIUS_M,
        ageSeconds = ageSeconds,
    )
    if (shipWorldMpc == null) return hidden
    // 壳不透明时内部整层不画（光点、絮状结构、标记）。这条先判：与位置无关，最便宜。
    if (!StarMapScale.interiorVisible(view)) return hidden
    // 边界判据与点云同一条（`insideModel`）：超出就不画，绝不在球外留一个孤零零的标记
    if (!StarMapScale.insideModel(shipWorldMpc, view)) return hidden
    return ShipMarker(
        style = if (inTransit) ShipMarkerStyle.TRANSIT_SOLID else ShipMarkerStyle.DOCKED_OUTLINE,
        positionM = StarMapSandbox.sandboxPositionM(shipWorldMpc, view),
        radiusM = StarMapSandbox.SHIP_MARKER_RADIUS_M,
        ageSeconds = ageSeconds,
    )
}
