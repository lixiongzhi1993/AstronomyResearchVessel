package com.spacetraveler.celestial.appearance

import com.spacetraveler.planet.AtmosphereProfile

/**
 * 一颗天体的**云带高度表**：四层云壳各自的海拔（米）、不透明度上限、垂直剖面参数。
 *
 * ## 为什么需要它（2026-11-27 调研的结论）
 *
 * 在此之前，云的四条渲染路径（T1 球面代理 / T2 CPU 光栅 / T2 GPU 窗面 / T3 贴地云穹顶）
 * 都硬读 [CloudField.SHELL_ALTITUDES_M] = 2 / 6 / 9 / 13 km —— 那是**地球**的云带。
 * 而 `planet.AtmosphereProfile` 早就算出了逐天体的云壳（`cloudShellBaseM/TopM`，
 * 按 `H本天体 / H原型` 缩放：火星 15–25 km、金星 45–70 km、2 g 温带行星 1.0–6.5 km），
 * 却**没有任何渲染路径读它** —— 日志说云在 15 km，画面把云放在 2–13 km。
 *
 * 本类就是那座缺失的桥：把剖面里的上下沿换成四层云壳的绝对高度。
 *
 * ## 怎么换算（保持地球档逐值不变）
 *
 * 地球档的四层是 2 / 6 / 9 / 13 km，即云带 `2–13 km`（厚 11 km）里的
 * `0 / 4/11 / 7/11 / 1` 四个位置。换一颗天体时**只换上下沿、保留这四个相对位置**，
 * 于是：
 *
 * - 地球（2–13 km）⇒ 逐值回到 `2 / 6 / 9 / 13` km，所有既有单测与画面不受影响；
 * - 火星（15–25 km）⇒ `15 / 18.6 / 21.4 / 25` km；
 * - 2 g 温带（1.0–6.5 km）⇒ `1.0 / 3.0 / 4.5 / 6.5` km。
 *
 * 垂直剖面的两个长度量（高斯半宽、带边软起落）按**厚度比例**缩放，否则金星这种
 * 25 km 厚的云带会被切成四张互不相接的薄片（半宽仍是 1.2 km，层间距却到了 9 km）。
 *
 * ## 不是什么
 *
 * - 不是"有没有云"：那仍是云量（`PlanetAppearance.cloudCoverage`）与
 *   `AtmosphereProfile.cloudCoverage01`。
 * - 不含 GPU 着色器的镜像：两份 GLSL 的 `psCloudShellAltitude` 仍是地球常数
 *   （改它要走 Editor + `spatialbundle` 构建回合），见交接文档的未完成项。
 *
 * @param altitudesM 四层云壳的高度（米，相对天体平均半径），必须**严格递增**
 * @param alphaMax 各层的不透明度上限（0–1），下标与 [altitudesM] 对齐
 * @param lobeHalfWidthM 体积云单个高斯透镜的半宽（米）
 * @param edgeRampM 云带上下沿的软起落厚度（米）
 * @param towerSoftM 云塔顶的软边厚度（米）：塔高截断处从这里开始压到 0
 * @param source 这一份高度表从哪儿来（日志 / 测试用，改动必须同步）
 */
data class CloudDeck(
    val altitudesM: DoubleArray,
    val alphaMax: DoubleArray,
    val lobeHalfWidthM: Double,
    val edgeRampM: Double,
    val towerSoftM: Double,
    val source: String,
) {
    init {
        require(altitudesM.size == SHELL_COUNT) { "云壳必须是 $SHELL_COUNT 层，收到 ${altitudesM.size}" }
        require(alphaMax.size == SHELL_COUNT) { "不透明度上限必须是 $SHELL_COUNT 个，收到 ${alphaMax.size}" }
        for (index in 1 until altitudesM.size) {
            require(altitudesM[index] > altitudesM[index - 1]) {
                "云壳必须严格递增：下标 $index 是 ${altitudesM[index]}，前一层是 ${altitudesM[index - 1]}"
            }
        }
        require(lobeHalfWidthM > 0.0 && lobeHalfWidthM.isFinite()) { "高斯半宽必须为正有限：$lobeHalfWidthM" }
        require(edgeRampM >= 0.0 && edgeRampM.isFinite()) { "带边软起落必须非负有限：$edgeRampM" }
    }

    /** 云带下沿（米）：最低那层。 */
    val baseAltitudeM: Double get() = altitudesM.first()

    /** 云带上沿（米）：最高那层。 */
    val topAltitudeM: Double get() = altitudesM.last()

    /** 云带厚度（米）。 */
    val thicknessM: Double get() = topAltitudeM - baseAltitudeM

    /**
     * 相对地球云带（11 km）的厚度比例。
     *
     * 只用于把"与厚度同量纲"的常量（半宽、软边）换成这颗天体的；不参与云量或密度。
     */
    val thicknessShare: Double get() = thicknessM / EARTH_THICKNESS_M

    /**
     * 高度 → 云带内的归一化位置（0 = 下沿，1 = 上沿）。
     *
     * @param altitudeM 相对平均半径的高度（米）；落在带外时被夹到端点
     */
    fun altitudeShareAt(altitudeM: Double): Double {
        if (thicknessM <= 0.0) return 0.0
        return ((altitudeM - baseAltitudeM) / thicknessM).coerceIn(0.0, 1.0)
    }

    /** 一行读数（日志用），例如 `云 15000–25000 m（4 层，半宽 1091 m）`。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "云 %.0f–%.0f m（%d 层，半宽 %.0f m）",
            baseAltitudeM,
            topAltitudeM,
            altitudesM.size,
            lobeHalfWidthM,
        )

    companion object {

        /** 层数：低云 / 主积云 / 中高云 / 卷云。四条渲染路径都按这个数走。 */
        const val SHELL_COUNT = 4

        /** 地球云带厚度（米）：2–13 km。[thicknessShare] 的分母。 */
        const val EARTH_THICKNESS_M = 11_000.0

        /**
         * 四层在地球云带内的相对位置：`0 / 4/11 / 7/11 / 1`。
         *
         * 由地球档的 2 / 6 / 9 / 13 km 反解（`(h − 2 km) / 11 km`）。换天体时保留这组比例，
         * 所以地球档回到原值时逐位相等（`2 + 4/11 × 11 = 6`）。
         */
        private val SHELL_SHARES: DoubleArray = doubleArrayOf(0.0, 4.0 / 11.0, 7.0 / 11.0, 1.0)

        /**
         * 地球档：与 [CloudField.SHELL_ALTITUDES_M] **逐值相同**。
         *
         * 这是所有渲染路径的默认值，也是两份 GLSL 常量（`psCloudShellAltitude`）对应的那一份。
         */
        val EARTH: CloudDeck =
            CloudDeck(
                altitudesM = CloudField.SHELL_ALTITUDES_M.copyOf(),
                alphaMax = CloudField.SHELL_ALPHA_MAX.copyOf(),
                lobeHalfWidthM = CloudField.VOLUME_LOBE_HALF_WIDTH_M,
                edgeRampM = CloudField.VOLUME_EDGE_RAMP_M,
                towerSoftM = CloudField.TOWER_TOP_SOFT_M,
                source = "地球档（CloudField 常量）",
            )

        /**
         * 由大气剖面取云带高度表。
         *
         * 剖面给的是**上下沿**（它按 `H本天体 / H原型` 缩放，口径是"云在固定气压面上"），
         * 中间两层的相对位置沿用地球的比例 —— 也就假设"云的垂直分布形状不随天体变"，
         * 这是本轮的简化，写在这里而不是散在四条路径里。
         *
         * @param profile 该天体的大气剖面（`AtmosphereProfile.of(body)`）
         * @return 高度表；剖面没有云壳（无大气档 / 上下沿重合）时返回 [EARTH]
         *  （此时云量必为 0，高度表不会被真正用到，但也不能返回一份非法数据）
         */
        fun of(profile: AtmosphereProfile): CloudDeck {
            val base = profile.cloudShellBaseM
            val top = profile.cloudShellTopM
            val thickness = top - base
            if (!(thickness > MIN_DECK_THICKNESS_M) || !base.isFinite() || !top.isFinite()) return EARTH
            val thicknessShare = thickness / EARTH_THICKNESS_M
            val altitudes = DoubleArray(SHELL_COUNT) { index -> base + SHELL_SHARES[index] * thickness }
            return CloudDeck(
                altitudesM = altitudes,
                alphaMax = CloudField.SHELL_ALPHA_MAX.copyOf(),
                lobeHalfWidthM = CloudField.VOLUME_LOBE_HALF_WIDTH_M * thicknessShare,
                edgeRampM = CloudField.VOLUME_EDGE_RAMP_M * thicknessShare,
                towerSoftM = CloudField.TOWER_TOP_SOFT_M * thicknessShare,
                source = "AtmosphereProfile（${profile.composition.title}）云壳 ${"%.0f".format(base)}–${"%.0f".format(top)} m",
            )
        }

        /**
         * 云带的最小可用厚度（米）。
         *
         * 低于它时四层壳会挤进彼此的软边里（半宽按厚度缩放后仍然重叠成一层），
         * 而"一层云"在这套四条路径里没有意义，直接退回地球档。
         */
        private const val MIN_DECK_THICKNESS_M = 100.0
    }
}
