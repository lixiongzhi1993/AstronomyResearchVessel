package com.spacetraveler.surface.cloud

/**
 * 一层体积云的**物理与形态参数**（`design/tellux-visual-alignment.md` §1.1 表）。
 *
 * ## 为什么每层都要带完整参数，而不是靠全局系数
 *
 * tellux 的三层云不是"同一团云的三个副本"：低云与中云的 `densityScale` 是 0.2，
 * 高云是 **0.003**（差 66 倍）；高云的 `shapeDetailAmount = 0`（7.5 km 处 30 m 细节
 * 小于一个像素，算了也只是噪点）；投影只由低云与中云参与。
 * 这三条一旦塞进全局系数，就会出现"调好了低云、高云变成棉被"的来回拉锯
 * （§1.2 的原话：**写进每层参数，而不是靠全局系数调**）。
 *
 * ## 单位与坐标
 *
 * 高度一律是**米**，相对天体平均球面；厚度是云底到云顶的竖直距离。
 * 本类不持有时变状态：同一份参数每帧给出同一结论（纯数据，可被 JVM 单测逐点比对）。
 *
 * @param name 层名（日志与调试面板用）：`低云` / `中云` / `高云`
 * @param channel 天气图通道：0 = R（低云）、1 = G（中云）、2 = B（高云）
 * @param bottomAltitudeM 云底高度（米）
 * @param thicknessM 云层厚度（米，竖直）
 * @param densityScale 密度尺度（乘在覆盖度重映射之后，决定这一层"多实"）
 * @param shapeAmount 形状噪声振幅（1 = 全量；高云 0.4，因为它更接近一层薄纱）
 * @param shapeDetailAmount 细节侵蚀振幅（高云 0：亚像素细节没有意义）
 * @param filterWidth 覆盖度重映射的**绝对**软边宽度（天气值单位，0.20 / 0.20 / 0.30）：
 *   天气值越过窗口后走多远到满密度。2026-11-28 晚 C-D 之前它是"可成云余量的比例"，
 *   云底余量 0.24 时相当于 0.073，密度被压成 0/1（见 `CloudProfile.coverageDensity`）。
 * @param coverageScale 本层分到的云量份额（1.0 / 0.5 / 0.25）：见 [CloudProfile.overcastShare]
 * @param castsShadow 是否参与太阳方向的云影步进（高云不投影，见 §1.2）
 */
data class CloudLayerSpec(
    val name: String,
    val channel: Int,
    val bottomAltitudeM: Double,
    val thicknessM: Double,
    val densityScale: Double,
    val shapeAmount: Double,
    val shapeDetailAmount: Double,
    val filterWidth: Double,
    val coverageScale: Double,
    val castsShadow: Boolean,
) {
    init {
        require(bottomAltitudeM >= 0.0 && bottomAltitudeM.isFinite()) { "云底高度必须 ≥ 0：$bottomAltitudeM" }
        require(thicknessM > 0.0 && thicknessM.isFinite()) { "云层厚度必须 > 0：$thicknessM" }
        require(densityScale >= 0.0) { "密度尺度必须 ≥ 0：$densityScale" }
        require(channel in 0..2) { "天气图通道必须是 0..2：$channel" }
        require(filterWidth > 0.0 && filterWidth <= 1.0) { "滤宽必须在 (0, 1]：$filterWidth" }
        require(coverageScale > 0.0 && coverageScale <= 1.0) { "云量份额必须在 (0, 1]：$coverageScale" }
    }

    /** 云顶高度（米，相对平均球面）。 */
    val topAltitudeM: Double get() = bottomAltitudeM + thicknessM

    /**
     * 某高度在本层内的归一化位置 `h ∈ [0, 1]`。
     *
     * 云底以下返回 0、云顶以上返回 1（**夹住**而不是返回负数/超 1）：
     * 调用方用它算剖面与细节混权，返回域外值会让 `pow(h, bias)` 变成 NaN。
     */
    fun heightFraction(altitudeM: Double): Double {
        if (!altitudeM.isFinite()) return 0.0
        val t = (altitudeM - bottomAltitudeM) / thicknessM
        return t.coerceIn(0.0, 1.0)
    }

    /** 该高度是否落在云层内（含边界）。 */
    fun contains(altitudeM: Double): Boolean =
        altitudeM.isFinite() && altitudeM >= bottomAltitudeM && altitudeM <= topAltitudeM

    companion object {
        /**
         * 低云（天气图 R）：云底 **1500 m**、厚 900 m、密度 0.2、形状 1、细节 1、软宽 0.20、投影。
         *
         * ## 云底为什么从 750 m 抬到 1500 m（2026-11-29，用户反馈「云层看起来太低」）
         *
         * 贴地机位看到的是**仰角**，不是海拔：同一条云在第 `d` 米水平距离处的仰角是
         * `atan((云底 − 眼高) / d)`。云底 750 m 时 3 km 处只有 **14°**、6 km 处 7°，
         * 整片可见天区里云只落在近地平线的一条带上（实测截图里云带集中在 0–15°）。
         * 抬到 1500 m 后同一距离的仰角翻倍（3 km → 27°、6 km → 14°），云才占满天顶到
         * 中天，单朵云也有足够的角尺寸看出体积（原则 2「远处也要有辨识度」）。
         *
         * 1500 m 也是**晴好积云**的真实云底量级（凝结高度 1–2 km）：再高（>2.5 km）会
         * 变成高原稀薄积云，贴地仰视时云太远、又回到"一条带"的问题。
         *
         * 软宽 0.20 是 2026-11-28 晚 C-D 的标定值：密度必须是连续场，形状腐蚀才有得刻
         * （模型读数见 `tools/emulator/cloud_layer_area_model.py`）。
         */
        val LOW =
            CloudLayerSpec(
                name = "低云",
                channel = 0,
                bottomAltitudeM = 1500.0,
                thicknessM = 900.0,
                densityScale = 0.2,
                shapeAmount = 1.0,
                shapeDetailAmount = 1.0,
                filterWidth = 0.20,
                coverageScale = COVERAGE_SCALE_LOW,
                castsShadow = true,
            )

        /**
         * 中云（天气图 G）：云底 **3200 m**、厚 1600 m，软宽同低云的 0.20，其余同低云。
         *
         * ## 云底为什么从 1000 m 抬到 3200 m（2026-11-29）
         *
         * 旧值是 **bug 级**的：`LOW` 是 750–1400 m，`MID` 是 1000–2200 m —— 两层在
         * 1000–1400 m 完全重叠，同一条视线会在 400 m 内连穿两层相似密度的云。
         * 画面上两层被读成**一层糊**（云的"规整、分不出层次"有一半来自这里，
         * 不全是噪声的问题）。抬到 3200 m 后三层各有独立高度带：
         *
         * | 层 | 高度带 | 角色 |
         * | --- | --- | --- |
         * | 低云 | 1500–2400 m（含起伏 ±72/±225） | 主体积云 |
         * | 中云 | 3200–4800 m（±128/±400） | 高层云 / 雨层云 |
         * | 高云 | 7500–8000 m | 卷云 |
         *
         * 3200 m 落在真实的中云下限（2–4 km）。上下两层的起伏余量最坏是
         * `2400 + 225 = 2625 m` 与 `3200 − 128 = 3072 m`，仍留 447 m 空隙，不会串层。
         */
        val MID =
            CloudLayerSpec(
                name = "中云",
                channel = 1,
                bottomAltitudeM = 3200.0,
                thicknessM = 1600.0,
                densityScale = 0.2,
                shapeAmount = 1.0,
                shapeDetailAmount = 1.0,
                filterWidth = 0.20,
                coverageScale = COVERAGE_SCALE_MID,
                castsShadow = true,
            )

        /**
         * 高云（天气图 B）：云底 7500 m、厚 500 m、密度 **0.006**、形状 0.4、细节 **0**、软宽 0.30、不投影。
         *
         * 密度比低云小 33 倍 + 细节 0 + 不投影：三条合起来才是"薄透的卷云"，
         * 少任何一条都会变成"高处的棉被"（§1.2）。
         *
         * ## 密度 0.003 → 0.006（2026-11-29）
         *
         * 0.003 配 500 m 厚，斜径最坏也只有 `α = 1 − exp(−0.003·0.08·500) ≈ 11%`，
         * 且 0.25 的份额把覆盖率再压到 0.11 —— 模型读数**面积与平均不透明度都是 0**，
         * 即这一层从来没被画出来过（`cloud_layer_area_model.py` 三次不同份额都是 0.000）。
         * 0.006 把单层上限抬到 ~21%，配合份额 0.80（见 [COVERAGE_SCALE_HIGH]）
         * 才有"天顶一层薄卷云"：模型 面积(>0.2)=11.6%、平均 6.1%，并集 49.2%。
         */
        val HIGH =
            CloudLayerSpec(
                name = "高云",
                channel = 2,
                bottomAltitudeM = 7500.0,
                thicknessM = 500.0,
                densityScale = 0.006,
                shapeAmount = 0.4,
                shapeDetailAmount = 0.0,
                filterWidth = 0.30,
                coverageScale = COVERAGE_SCALE_HIGH,
                castsShadow = false,
            )

        /**
         * 高层云 / 卷层云（T4，2026-12-03）：云底 **5600 m**、厚 400 m。
         *
         * ## 为什么在低 / 中 / 高之间再插一层
         *
         * 三层配方的高度带是 1500–2400 / 3200–4800 / 7500–8000 m，中间 **4800–7500 m
         * 有 2.7 km 的空档**。贴地仰视时这段空档对应 12–40° 仰角（3–8 km 水平距离），
         * 正是玩家抬头看天的中央区域 —— 于是画面上只有"近处低云 + 远处高云"，
         * 中间是一片干净的蓝，读起来像两层贴纸而没有大气的层积感（T4 判据要的
         * "两层以上视差 / 遮挡"就发生在这一带）。
         *
         * 5600 m 是高层云的实测下限（altostratus 2–5.5 km、cirrostratus 5–8 km），
         * 取 5600 m 让它落在空档正中：与中云顶（含起伏 5200 m）、高云底（含起伏 7460 m）
         * 各留 > 360 m 的空隙，不串层（[CloudProfileTest] 锁这条）。
         *
         * ## 为什么密度只有 0.03、软宽只有 0.08
         *
         * 单层不透明度上限是 `1 − exp(−density · 0.08 · 厚度)`：0.03 × 0.08 × 400 ≈ 0.96
         * ⇒ 至多 62% 的遮蔽，是"隔着一层灰白纱还看得见蓝天"的那一档。取 0.2 会变成
         * 第二层雨层云，把中云与高云全挡住 —— 层数上去了，画面反而更像一层糊。
         *
         * 软宽 0.08（不是 0.25）：`cdLayerDensity` 是 `(weather − factor) / filter`，
         * 这个量是**绝对软宽**，不随密度缩放。0.25 配 0.03 的密度时整层平均不透明度
         * 只有 0.000（2026-12-03 离线模型实测）—— 常量看着对、画面上这一层等于不存在。
         * 改这里必须跑 `tools/emulator/cloud_layer_area_model.py`：目标区间是
         * 单层面积 0.13–0.18、平均不透明度 0.12–0.16、五层并集仍在 0.40–0.50。
         */
        val MID_HIGH =
            CloudLayerSpec(
                name = "高层云",
                channel = 1,
                bottomAltitudeM = 5600.0,
                thicknessM = 400.0,
                densityScale = 0.03,
                shapeAmount = 0.7,
                shapeDetailAmount = 0.4,
                filterWidth = 0.08,
                coverageScale = COVERAGE_SCALE_MID_HIGH,
                castsShadow = false,
            )

        /**
         * 卷云（T4，2026-12-03）：云底 **9400 m**、厚 500 m，整条链路里最薄的一层。
         *
         * ## 为什么还要在 7500–8000 m 之上再加一层
         *
         * 7500 m 的高云本来命名为"卷云"，但它按 500 m 厚、密度 0.006 画出来更像
         * 一层薄高层云。真实天空中卷云的**视差**最明显：它离眼 8–10 km，
         * 玩家走 50 m、抬头看它偏 0.3°；低云（1.5 km）同距离要偏 1.9°。T4 要的
         * "两层以上视差"有一条可读的判据就是这两层的角位移不同（见交付文档的截图读数）。
         *
         * 9400 m 而不是 10 500 m：`CLOUD_CEILING_M` 抬到 9900 m 之后，
         * 230 km 的斜径仍在 `CD_MAX_DISTANCE_M`（200 km）之内，远段不会被硬切。
         *
         * 密度 0.006 × 0.08 × 500 ≈ 0.24 ⇒ 最厚处 21% 遮蔽：只在太阳附近与高处
         * 显示为一层丝缕，不会把 7500 m 那层盖掉。
         *
         * 软宽 0.12 与高层云同一个教训（见 [MID_HIGH]）：0.35 时整层平均不透明度
         * 只有 0.000，模型里卷云恒为 0；0.12 让它有 15% 的天区超过 5% 不透明度、
         * 平均 6.5% —— 抬头能看出"最上面还有一层慢慢平移的丝"。
         */
        val HIGH_TOP =
            CloudLayerSpec(
                name = "卷云",
                channel = 2,
                bottomAltitudeM = 9400.0,
                thicknessM = 500.0,
                densityScale = 0.006,
                shapeAmount = 0.3,
                shapeDetailAmount = 0.0,
                filterWidth = 0.12,
                coverageScale = COVERAGE_SCALE_HIGH_TOP,
                castsShadow = false,
            )

        /**
         * 每层分到的「云量份额」。
         *
         * ## 为什么必须分份额（2026-11-28 贴地实测）
         *
         * `coverage` 的语义是**整片天**有多少云。三层各自按同一个 0.44 生成，
         * 视线穿过三层时云面积是并集：`1 − (1 − 0.44)³ ≈ 82%`，实测直接是**满云**，
         * 蓝天一块不剩。份额取"三层独立时并集仍等于目标"的解：`1 − (1 − c)^(1/3)`
         * 在 c = 0.44 时每层约 0.176；再按层的物理属性分：低云是主角拿满
         * （积云本来就集中在低层），中云是高层云 / 雨层云拿一半，高云是卷云拿四分之一。
         *
         * 这三个数**只影响面积，不影响单朵云的形状**；改它要重扫云量
         * （`tools/emulator/cloud_cover_sweep.py`）。
         *
         * ## 高云份额 0.25 → 0.80（2026-11-29）
         *
         * 份额 0.25 时高云的覆盖率只有 `0.44 × 0.25 = 0.11`，天气阈值被推到 0.93 以上，
         * 噪声几乎碰不到 —— 模型三层读数里高云恒为 **0.000**（这一层等于不存在）。
         * 0.80 让卷云回到"天顶有一条薄纱"，配合密度 0.006 的并集是 49.2%，
         * 仍在「蓝天为主、有洞」的区间内。
         */
        const val COVERAGE_SCALE_LOW: Double = 1.0

        /**
         * 中云份额：见 [COVERAGE_SCALE_LOW]。
         *
         * ## 0.5 → 0.70（2026-11-29 晚，GPU 合成天空路径上的分层实测）
         *
         * 0.5 时中云的有效云量是 `0.44 × 0.5 = 0.22`，`cdCoverageWindow` 的幂次
         * （γ = 1.21）把它压到 0.16，天气阈值被推到 0.90 以上 —— 中云几乎不出现。
         * 结果是"云只有地平线一圈、上方一片纯蓝"，正是负责人说的「云层太低」。
         * 0.70 让中云出现在 20–40° 仰角带；只影响面积，不改单朵云的形状。
         */
        const val COVERAGE_SCALE_MID: Double = 0.70

        /** 高云份额：见 [COVERAGE_SCALE_LOW]（0.25 时该层恒为 0，2026-11-29 抬到 0.80 → 0.90）。 */
        const val COVERAGE_SCALE_HIGH: Double = 0.90

        /**
         * 高层云份额（T4）：0.55。
         *
         * 与其它层同一口径：份额只影响面积，不影响单朵云的形状。0.55 取在中云 0.70
         * 与"再小就画不出来"之间 —— 该层单层不透明度上限已经只有 62%，
         * 份额再低会让天气阈值高于噪声值域（[COVERAGE_SCALE_HIGH] 的注释里记过 0.25
         * 时整层恒为 0 的教训）。0.55 的模型读数：面积 0.152、平均不透明度 0.136。
         */
        const val COVERAGE_SCALE_MID_HIGH: Double = 0.55

        /**
         * 卷云份额（T4）：0.60。
         *
         * 该层单层上限 21%（密度 0.006 × 厚 500 m），比高层云还薄，所以份额给得比它高一点；
         * 再高就会在天顶连成一条连续的丝带（密度挡得住单点厚度，挡不住面积）。
         * 0.60 的模型读数：面积(>5%) 0.158、平均不透明度 0.065。
         */
        const val COVERAGE_SCALE_HIGH_TOP: Double = 0.60

        /**
         * 五层（由低到高）。顺序即步进顺序：先穿低云，最后穿卷云。
         *
         * T4（2026-12-03）从三层扩到五层：低云 / 中云 / **高层云** / 高云 / **卷云**。
         * 三层时 4800–7500 m 是空档，抬头看天的中央区域只有蓝天；插进高层云之后
         * 才有"低云压在一层纱下面、纱上面还有卷云"的层积感（见 [MID_HIGH] / [HIGH_TOP]）。
         */
        val DEFAULT_LAYERS: List<CloudLayerSpec> = listOf(LOW, MID, MID_HIGH, HIGH, HIGH_TOP)

        /**
         * 云带总上界（米）：最高一层 `HIGH_TOP.topAltitudeM` = 9900 m。
         *
         * 这个数是"视线最远要走到哪里"的口径来源之一（另一个是 `CD_MAX_DISTANCE_M`
         * 的 200 km）：T4 加卷云时从 8000 抬到 9900，抬之前要确认远段仍在 200 km 内，
         * 否则最高一层会被 `CD_MAX_DISTANCE_M` 硬切出一条边。
         */
        const val CLOUD_CEILING_M: Double = 9900.0
    }
}
