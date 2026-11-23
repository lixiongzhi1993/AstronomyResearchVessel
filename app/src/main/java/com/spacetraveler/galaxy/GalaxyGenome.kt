// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyGenome.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.*；Vec3 → DoubleVec3（父项目已有的双精度类型）；无其它算法改动
package com.spacetraveler.galaxy

import com.spacetraveler.math.DeterministicRandom

/**
 * 星系的**基因串**：用一串字母 + 数字直接写出这颗星系的结构参数。
 *
 * ## 为什么不再用单个整数当 seed
 *
 * 64 位整数已经能区分 2^64 颗星系，容量从来不是问题。问题是它**读不出来**：
 * `18364758544493064720` 看不出是棒旋还是椭圆、几条臂、螺距多少；
 * 也没法"想把它改成 3 臂"——只能盲试下一个数。
 *
 * 基因串把 seed 从"随机数的起点"变成"参数的清单"：
 * 同一个串永远给出同一颗星系，而且**改哪一段就改哪个结构**。
 *
 * ## 格式（v1，固定 9 段，用 `-` 分隔）
 *
 * ```
 * SBb-A22-P14-R16-B052-D11-T20-W030-K000-X7X9B
 *  │   │   │   │   │    │   │   │    │    └ X：4 位 base36 噪声码（0–9 A–Z，星点 / 尘埃团块的脏点）
 *  │   │   │   │   │    │   │   │    └───── K：环半径，单位 0.1 kpc（000 = 没有环）
 *  │   │   │   │   │    │   │   └────────── W：翘曲振幅，单位 0.01 kpc
 *  │   │   │   │   │    │   └────────────── T：尘埃吸收系数，每 kpc 的光学深度
 *  │   │   │   │   │    └────────────────── D：尘埃带相对臂脊的角度偏移（度）
 *  │   │   │   │   └─────────────────────── B：棒半长，单位 0.1 kpc（000 = 没有棒）
 *  │   │   │   └─────────────────────────── R：盘半径（kpc，整数）
 *  │   │   └─────────────────────────────── P：旋臂螺距角（度）
 *  │   └─────────────────────────────────── A：主臂数 + 次臂数（各一位，如 22 = 2 主 + 2 次）
 *  └─────────────────────────────────────── 形态分类（Sa … SBc / S0 / E0…E7 / Irr / Floc / M）
 * ```
 *
 * 形态分类用哈勃序列的通行写法：`Sa Sb Sc Sd`（无棒）、`SBa SBb SBc`（有棒）、
 * `S0`（透镜）、`E0`–`E7`（椭圆，数字 = 扁度等级）、`Irr`（不规则）、
 * `Floc`（絮状旋涡）、`M`（多臂旋涡）。大小写不敏感，输出统一成规范写法。
 *
 * ## 数字 seed 仍然可用
 *
 * `parseSpec("7")` 会把 `7` 当成"旧式 seed"：按 [fromSeed] 展开成一条基因串。
 * 这样旧命令、旧脚本、旧图注都不会断，只是它们现在也能看到展开后的基因串。
 *
 * ## 不变式
 *
 * - 同一个基因串 → 逐像素相同的星系（星点种子由串本身哈希得到，不含任何时间 / 平台因素）；
 * - `parse(format(g)) == g`，且 `format(parse(g.format())) == g.format()`（规范化）；
 * - 串里写的结构参数一定生效：盘半径、螺距、臂数、棒长、尘埃偏移 / 吸收、翘曲、环。
 *
 * @param morphology 形态分类的规范写法（"SBb" / "E3" / "Floc" …）
 * @param majorArmCount 主旋臂条数（0–8）
 * @param minorArmCount 次级旋臂条数（0–8，与主臂错开半个臂间距）
 * @param armPitchDegrees 旋臂螺距角（度，0–45）
 * @param diskRadiusKpc 盘半径（kpc，6–30）
 * @param barHalfLengthTenthsKpc 棒半长，单位 0.1 kpc（0 = 没有棒，0–99）
 * @param dustArmOffsetDegrees 尘埃带相对臂脊的角偏移（度，0–24）
 * @param dustTauPerKpc 尘埃吸收系数（每 kpc、密度 1 的光学深度，0–60）
 * @param warpHundredthsKpc 外盘翘曲振幅，单位 0.01 kpc（0–99）
 * @param ringRadiusTenthsKpc 环半径，单位 0.1 kpc（0 = 没有环）
 * @param noiseToken 噪声码（0–1679615，写成 4 位 base36）：只影响星点 / 尘埃团块的位置，不影响结构
 */
data class GalaxyGenome(
    val morphology: String,
    val majorArmCount: Int,
    val minorArmCount: Int,
    val armPitchDegrees: Int,
    val diskRadiusKpc: Int,
    val barHalfLengthTenthsKpc: Int,
    val dustArmOffsetDegrees: Int,
    val dustTauPerKpc: Int,
    val warpHundredthsKpc: Int,
    val ringRadiusTenthsKpc: Int,
    val noiseToken: Int,
) {
    init {
        require(morphology in MORPHOLOGY_BY_TOKEN) {
            "未知形态分类：\"$morphology\"；可用：${MORPHOLOGY_BY_TOKEN.keys.joinToString(" / ")}"
        }
        require(majorArmCount in 0..8) { "主旋臂条数必须在 0–8（现在是 $majorArmCount）" }
        require(minorArmCount in 0..8) { "次级旋臂条数必须在 0–8（现在是 $minorArmCount）" }
        require(majorArmCount + minorArmCount <= 8) {
            "主臂 + 次臂最多 8 条（现在是 ${majorArmCount} + ${minorArmCount}），再多就分不清臂了"
        }
        require(armPitchDegrees in 0..45) { "螺距角必须在 0–45°（现在是 $armPitchDegrees°）" }
        require(diskRadiusKpc in MIN_DISK_RADIUS_KPC..MAX_DISK_RADIUS_KPC) {
            "盘半径必须在 $MIN_DISK_RADIUS_KPC–$MAX_DISK_RADIUS_KPC kpc（现在是 $diskRadiusKpc kpc）"
        }
        require(barHalfLengthTenthsKpc in 0..99) { "棒半长必须在 0.0–9.9 kpc（现在是 ${barHalfLengthTenthsKpc / 10.0} kpc）" }
        require(barHalfLengthTenthsKpc <= diskRadiusKpc * 10) {
            "棒半长 ${barHalfLengthTenthsKpc / 10.0} kpc 超出盘半径 $diskRadiusKpc kpc，会画成一根穿出盘外的棍子"
        }
        require(dustArmOffsetDegrees in 0..24) { "尘埃偏移必须在 0–24°（现在是 $dustArmOffsetDegrees°）" }
        require(dustTauPerKpc in 0..60) { "尘埃吸收系数必须在 0–60 /kpc（现在是 $dustTauPerKpc /kpc）" }
        require(warpHundredthsKpc in 0..99) { "翘曲振幅必须在 0.00–0.99 kpc（现在是 ${warpHundredthsKpc / 100.0} kpc）" }
        require(ringRadiusTenthsKpc >= 0) { "环半径不能为负（现在是 $ringRadiusTenthsKpc）" }
        require(ringRadiusTenthsKpc == 0 || ringRadiusTenthsKpc <= maxRingTenths()) {
            "环半径 ${ringRadiusTenthsKpc / 10.0} kpc 必须在盘半径的 ${"%.0f".format(MAX_RING_RADIUS_FRACTION * 100)}% 以内" +
                "（$diskRadiusKpc kpc 的盘最多 ${maxRingTenths() / 10.0} kpc）"
        }
        require(noiseToken in 0..MAX_NOISE_CODE) {
            "噪声码必须在 0–$MAX_NOISE_CODE（X 段是 4 位 base36：0–9 A–Z）"
        }
    }

    /** 形态分类对应的结构大类（盘 / 棒 / 臂的相对权重由它决定）。 */
    val shape: GalaxyShape get() = MORPHOLOGY_BY_TOKEN.getValue(morphology).shape

    /** 椭圆星系的扁度等级（E0–E7，0–7）；其他形态为 `null`。 */
    val ellipticityIndex: Int? get() = MORPHOLOGY_BY_TOKEN.getValue(morphology).ellipticityIndex

    /**
     * 椭圆的轴比（短轴 / 长轴）：`E0` = 正圆 1.00，每级减 0.05，`E7` = 0.65。
     *
     * 与 [`GalaxyFactory`] 写进配方的 `bulgeFlattening` 是同一个数。放在这里是为了让
     * 描述文案和建模读同一个来源 —— 两边各写一份必然漂成"文案说 0.65、画出来 0.70"。
     * 非椭圆形态返回 `null`（它们的扁度由形态自己的默认值决定）。
     */
    val bulgeFlattening: Double? get() = ellipticityIndex?.let { 1.0 - 0.05 * it }

    /** 有没有棒。`B000` 表示没有棒，此时模型里的棒增益会被压成 0。 */
    val hasBar: Boolean get() = barHalfLengthTenthsKpc > 0

    /** 棒半长（kpc）。 */
    val barHalfLengthKpc: Double get() = barHalfLengthTenthsKpc / 10.0

    /** 环半径（kpc）；0 = 没有环。 */
    val ringRadiusKpc: Double get() = ringRadiusTenthsKpc / 10.0

    /** 翘曲振幅（kpc）。 */
    val warpAmplitudeKpc: Double get() = warpHundredthsKpc / 100.0

    /** 环半径上限（单位 0.1 kpc）：超过盘半径的这一比例就会变成悬浮的光圈。 */
    private fun maxRingTenths(): Int = (diskRadiusKpc * 10 * MAX_RING_RADIUS_FRACTION).toInt()

    /**
     * 规范化的基因串。同一颗星系只有一种写法（大小写、前导零都统一），
     * 这样才能拿它当文件名、当"这颗星系叫什么"的答案。
     */
    fun format(): String = buildString {
        append(morphology)
        append("-A").append(majorArmCount).append(minorArmCount)
        append("-P").append("%02d".format(armPitchDegrees))
        append("-R").append("%02d".format(diskRadiusKpc))
        append("-B").append("%03d".format(barHalfLengthTenthsKpc))
        append("-D").append("%02d".format(dustArmOffsetDegrees))
        append("-T").append("%02d".format(dustTauPerKpc))
        append("-W").append("%03d".format(warpHundredthsKpc))
        append("-K").append("%03d".format(ringRadiusTenthsKpc))
        append("-X").append(base36Encode(noiseToken))
    }

    /**
     * 给界面与日志用的一句话描述。
     *
     * 为什么要有它：基因串虽然可读，但"P14 / B052 / W030"仍需要对照表；
     * 状态栏直接写出"棒 5.2 kpc、螺距 14°"才真的让人看懂自己生成了什么。
     */
    fun describe(): String = buildString {
        val spec = MORPHOLOGY_BY_TOKEN.getValue(morphology)
        append(morphology).append("（").append(spec.label).append("）")

        // 没有臂的形态（椭圆 / 透镜）不写臂数与螺距：写了是噪声，还会让人以为"0 条臂、螺距 11°"
        // 是个可调参数 —— 其实这两个量对它们根本不存在。
        if (majorArmCount + minorArmCount > 0) {
            append(" · ").append(majorArmCount).append(" 主 + ").append(minorArmCount).append(" 次臂")
            append(" · 螺距 ").append(armPitchDegrees).append("°")
        } else {
            append(" · 无臂")
        }

        // 椭圆没有盘：同一个 `diskRadiusKpc` 描述的是半长轴，叫"盘半径"会让人去找那不存在的盘。
        if (spec.shape == GalaxyShape.ELLIPTICAL) {
            append(" · 有效半径 ").append(diskRadiusKpc).append(" kpc")
            append(" · 轴比 ").append("%.2f".format(bulgeFlattening ?: 1.0))
        } else {
            append(" · 盘半径 ").append(diskRadiusKpc).append(" kpc")
        }

        append(" · 棒 ").append(if (hasBar) "%.1f kpc".format(barHalfLengthKpc) else "无")
        if (dustTauPerKpc > 0) {
            append(" · 尘埃偏移 ").append(dustArmOffsetDegrees).append("° / 吸收 ")
                .append(dustTauPerKpc).append(" 每 kpc")
        } else {
            append(" · 无尘埃")
        }
        append(" · 翘曲 ").append("%.2f kpc".format(warpAmplitudeKpc))
        append(" · 环 ").append(if (ringRadiusTenthsKpc > 0) "%.1f kpc".format(ringRadiusKpc) else "无")
    }

    /** 旋臂布局：条数由基因串给定，来源记成 [ArmCountSource.GENOME]。 */
    fun layout(): GalaxyArmLayout = GalaxyArmLayout(
        majorArmCount = majorArmCount,
        minorArmCount = minorArmCount,
        // 次臂对比度沿用银河系量级的 0.62：次臂是"看得见但更弱"，不是另一组主臂。
        minorContrast = if (minorArmCount > 0) 0.62 else 0.0,
        source = ArmCountSource.GENOME,
        reference = "基因串 A$majorArmCount$minorArmCount",
    )

    /**
     * 星点 / 尘埃团块的种子：由**整条串**哈希得到。
     *
     * 不能用 `noiseToken` 单独当种子：`X` 只有 4 位 base36（约 170 万种），若只有它决定星点，
     * 改盘半径不会改星点位置——两颗结构不同的星系会长出**同一片星场**，一眼看出是假的。
     */
    fun noiseSeed(): Long = stableHash(format())

    /** 按基因串造配方。 */
    fun toParameters(): GalaxyParameters = GalaxyFactory.build(this)

    companion object {

        /** 盘半径下限（kpc）：再小就放不下棒 + 臂 + 核球这三层结构。 */
        const val MIN_DISK_RADIUS_KPC = 6

        /** 盘半径上限（kpc）：银河系约 15–17；30 是"大两倍"的巨盘星系。 */
        const val MAX_DISK_RADIUS_KPC = 30

        /** 环的半径上限占盘半径的比例：与 `GalaxyStructureFactory` 的取值一致。 */
        private const val MAX_RING_RADIUS_FRACTION = 0.94

        /**
         * X 段的取值范围：4 位 base36。
         *
         * 为什么不用十六进制：前缀已经是 `X`，用户会写 `X7X9B` 这种"字母里带 X"的码，
         * 而 `X` 不是十六进制数字。换成 0–9 A–Z 后，任何 4 位字母数字都合法，
         * 36^4 = 1 679 616 种组合也够用（星点脏点不需要密码学强度）。
         */
        private const val NOISE_CODE_COUNT = 36 * 36 * 36 * 36

        /** X 段的最大取值（[NOISE_CODE_COUNT] - 1）。 */
        const val MAX_NOISE_CODE = NOISE_CODE_COUNT - 1

        /** 36 进制字符表：先数字后字母，与 [base36Encode] 的移位顺序一致。 */
        private const val BASE36_ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"

        /**
         * 数字 seed 抽形态时的权重（千分比，合计 [SHAPE_WEIGHT_TOTAL]）。
         *
         * 为什么不再对 7 种形态等概率：等概率会让椭圆占 1/7 ≈ 14%，
         * 而哈勃序列在流量限制样本里的量级是 —— 旋涡（含棒）约 2/3、透镜 + 椭圆约 1/4、
         * 不规则只占个位数百分比；且旋涡里约四成有棒。等概率的后果是"翻十次有三次是没臂的球"，
         * 随机生成的星表看起来比真实宇宙单调（见 `sky-observable-truth.mdc`：
         * 参照的是**哪一类天体**，不是某一张照片）。
         *
         * 权重怎么调：改这里一个数就够，不需要动 `fromSeed` 的其它部分 ——
         * 形态是唯一入口，其余字段都由 `shape` 派生。
         */
        private val SHAPE_WEIGHTS: List<Pair<GalaxyShape, Int>> = listOf(
            GalaxyShape.BARRED_SPIRAL to 260,
            GalaxyShape.MULTI_ARM_SPIRAL to 150,
            GalaxyShape.GRAND_DESIGN_SPIRAL to 140,
            GalaxyShape.FLOCCULENT_SPIRAL to 130,
            GalaxyShape.ELLIPTICAL to 160,
            GalaxyShape.LENTICULAR to 120,
            GalaxyShape.IRREGULAR to 40,
        )

        /** 权重合计（千分比）：`SHAPE_WEIGHTS` 的和必须等于它，否则末位形态的被抽中概率会被截断。 */
        private const val SHAPE_WEIGHT_TOTAL = 1000

        /**
         * 按 [SHAPE_WEIGHTS] 抽一个形态。
         *
         * 实现是"减权法"而不是"构造 1000 个元素的数组再取下标"：前者一次 `nextInt` 就够，
         * 且权重表改起来只看一行数字。末位兜底返回最后一个形态，避免浮点/取整误差落到表外。
         */
        private fun weightedShape(random: DeterministicRandom): GalaxyShape {
            var remaining = random.nextInt(SHAPE_WEIGHT_TOTAL)
            for ((shape, weight) in SHAPE_WEIGHTS) {
                remaining -= weight
                if (remaining < 0) return shape
            }
            return SHAPE_WEIGHTS.last().first
        }

        /** 把 0–[MAX_NOISE_CODE] 写成固定 4 位 base36（大写字面量，便于对读）。 */
        private fun base36Encode(value: Int): String {
            var remaining = value.coerceIn(0, MAX_NOISE_CODE)
            val buffer = CharArray(4)
            for (position in 3 downTo 0) {
                buffer[position] = BASE36_ALPHABET[remaining % 36]
                remaining /= 36
            }
            return String(buffer)
        }

        /** 解析 4 位 base36；长度或字符不合法时返回 `null`（由调用方给出带上下文的错误消息）。 */
        private fun base36Decode(text: String): Int? {
            if (text.length != 4) return null
            var value = 0
            for (character in text) {
                val digit = BASE36_ALPHABET.indexOf(character)
                if (digit < 0) return null
                value = value * 36 + digit
            }
            return value
        }

        /** 一条形态分类的展开：结构大类 + 中文名 + 椭圆扁度等级。 */
        private data class MorphologySpec(
            val shape: GalaxyShape,
            val label: String,
            val ellipticityIndex: Int? = null,
        )

        /** 规范写法 → 展开。键即 [GalaxyGenome.morphology] 的合法取值。 */
        private val MORPHOLOGY_BY_TOKEN: Map<String, MorphologySpec> = buildMap {
            put("Sa", MorphologySpec(GalaxyShape.GRAND_DESIGN_SPIRAL, "无棒旋涡 Sa"))
            put("Sb", MorphologySpec(GalaxyShape.GRAND_DESIGN_SPIRAL, "无棒旋涡 Sb"))
            put("Sc", MorphologySpec(GalaxyShape.GRAND_DESIGN_SPIRAL, "无棒旋涡 Sc"))
            put("Sd", MorphologySpec(GalaxyShape.FLOCCULENT_SPIRAL, "无棒旋涡 Sd（臂很碎）"))
            put("SBa", MorphologySpec(GalaxyShape.BARRED_SPIRAL, "棒旋 SBa"))
            put("SBb", MorphologySpec(GalaxyShape.BARRED_SPIRAL, "棒旋 SBb"))
            put("SBc", MorphologySpec(GalaxyShape.BARRED_SPIRAL, "棒旋 SBc"))
            put("S0", MorphologySpec(GalaxyShape.LENTICULAR, "透镜 S0"))
            put("Irr", MorphologySpec(GalaxyShape.IRREGULAR, "不规则 Irr"))
            put("Floc", MorphologySpec(GalaxyShape.FLOCCULENT_SPIRAL, "絮状旋涡"))
            put("M", MorphologySpec(GalaxyShape.MULTI_ARM_SPIRAL, "多臂旋涡"))
            for (index in 0..7) {
                put("E$index", MorphologySpec(GalaxyShape.ELLIPTICAL, "椭圆 E$index", ellipticityIndex = index))
            }
        }

        /** 小写 / 混合大小写 → 规范写法的查找表。 */
        private val CANONICAL_BY_UPPERCASE: Map<String, String> =
            MORPHOLOGY_BY_TOKEN.keys.associateBy { it.uppercase() }

        /** 基因串的段数与各段前缀，供错误信息与测试使用。 */
        private val FIELD_PREFIXES = listOf("形态", "A", "P", "R", "B", "D", "T", "W", "K", "X")

        /**
         * 一条串的规范写法（大小写、空格都归一）。写进诊断信息里，避免"用户输入了什么就是什么"。
         */
        fun canonicalize(text: String): String = parse(text).format()

        /**
         * 解析一条基因串。
         *
         * 严格按固定段序，不做"缺省即默认值"的宽容解析：少写一段就意味着一颗没被说清的星系，
         * 悄悄补默认值会让人以为"我写的是 3 臂"，画出来却是 2 臂。
         *
         * @throws IllegalArgumentException 段数、前缀、数值范围任一处不合法（消息里带正确写法）
         */
        fun parse(text: String): GalaxyGenome {
            val fields = text.trim().uppercase().split('-')
            require(fields.size == 10) {
                "基因串要 10 段（形态-A-P-R-B-D-T-W-K-X），现在是 ${fields.size} 段：" +
                    "示例 SBb-A22-P14-R16-B052-D11-T20-W030-K000-X7X9B"
            }
            val morphologyToken = fields[0]
            val morphology = CANONICAL_BY_UPPERCASE[morphologyToken]
                ?: throw IllegalArgumentException(
                    "未知形态 \"${fields[0].lowercase()}\"；可用：" +
                        MORPHOLOGY_BY_TOKEN.keys.joinToString(" / "),
                )
            fun field(index: Int, prefix: String): String {
                val value = fields[index]
                require(value.startsWith(prefix)) {
                    "第 ${index + 1} 段应以 $prefix 开头（${FIELD_PREFIXES[index]}），现在是 \"$value\""
                }
                return value.substring(prefix.length)
            }

            val arms = field(1, "A")
            require(arms.length == 2) { "臂数段要两位（主 + 次），如 A22；现在是 \"A$arms\"" }
            val major = arms[0].digitToIntOrNull()
            val minor = arms[1].digitToIntOrNull()
            require(major != null && minor != null) { "臂数段必须是两位数字，如 A22；现在是 \"A$arms\"" }
            if (major + minor > 8) throw IllegalArgumentException("主臂 + 次臂最多 8 条（现在是 $major + $minor）")

            fun number(index: Int, prefix: String): Int {
                val raw = field(index, prefix)
                require(raw.isNotEmpty() && raw.all { it.isDigit() }) {
                    "${prefix}段必须是数字，现在是 \"$prefix$raw\""
                }
                return raw.toInt()
            }

            return GalaxyGenome(
                morphology = morphology,
                majorArmCount = major,
                minorArmCount = minor,
                armPitchDegrees = number(2, "P"),
                diskRadiusKpc = number(3, "R"),
                barHalfLengthTenthsKpc = number(4, "B"),
                dustArmOffsetDegrees = number(5, "D"),
                dustTauPerKpc = number(6, "T"),
                warpHundredthsKpc = number(7, "W"),
                ringRadiusTenthsKpc = number(8, "K"),
                noiseToken = base36Decode(field(9, "X"))
                    ?: throw IllegalArgumentException(
                        "X 段是 4 位 base36（0–9 A–Z），现在是 \"${fields[9]}\"",
                    ),
            )
        }

        /**
         * 把"用户输入的一条 seed"解析成基因串。
         *
         * 数字 → [fromSeed] 展开（兼容旧命令 / 旧脚本）；
         * 其他 → 当作基因串解析。
         */
        fun parseSpec(text: String): GalaxyGenome {
            val trimmed = text.trim()
            require(trimmed.isNotEmpty()) { "seed 不能为空" }
            val legacy = trimmed.toLongOrNull()
            return if (legacy != null) fromSeed(legacy) else parse(trimmed)
        }

        /** 输入是否是一个旧式数字 seed（界面据此提示"这会被展开成基因串"）。 */
        fun isLegacySeed(text: String): Boolean = text.trim().toLongOrNull() != null

        /**
         * 数字 seed → 基因串。
         *
         * 同一个数字永远展开成同一条串，所以旧图、旧命令仍然可复现，
         * 只是"7"背后那颗星系从此有了名字（例如 `SBb-A22-P14-R16-…`）。
         *
         * 各字段的范围与 [GalaxyFactory] 的随机范围一致，保证展开出来的星系
         * 与"按种子随机生成"的那一类是同一种东西。
         */
        fun fromSeed(seed: Long): GalaxyGenome {
            val random = DeterministicRandom(seed)
            val shape = weightedShape(random)
            val layout = GalaxyArmLayout.randomFor(shape, random)
            val morphology = when (shape) {
                GalaxyShape.ELLIPTICAL -> "E${random.nextInt(8)}"
                GalaxyShape.BARRED_SPIRAL -> listOf("SBa", "SBb", "SBc")[random.nextInt(3)]
                GalaxyShape.GRAND_DESIGN_SPIRAL -> listOf("Sa", "Sb", "Sc")[random.nextInt(3)]
                GalaxyShape.FLOCCULENT_SPIRAL -> "Floc"
                GalaxyShape.MULTI_ARM_SPIRAL -> "M"
                GalaxyShape.LENTICULAR -> "S0"
                GalaxyShape.IRREGULAR -> "Irr"
            }
            val radius = random.nextBetween(9.0, 17.5).toInt()
            val barTenths = when (shape) {
                GalaxyShape.ELLIPTICAL -> 0
                GalaxyShape.LENTICULAR -> (random.nextBetween(1.6, 2.6) * 10).toInt()
                GalaxyShape.BARRED_SPIRAL -> (random.nextBetween(3.2, 5.2) * 10).toInt()
                GalaxyShape.GRAND_DESIGN_SPIRAL -> (random.nextBetween(2.0, 3.0) * 10).toInt()
                GalaxyShape.MULTI_ARM_SPIRAL -> (random.nextBetween(1.6, 2.6) * 10).toInt()
                GalaxyShape.FLOCCULENT_SPIRAL -> (random.nextBetween(1.4, 2.2) * 10).toInt()
                GalaxyShape.IRREGULAR -> (random.nextBetween(0.9, 1.8) * 10).toInt()
            }
            return GalaxyGenome(
                morphology = morphology,
                majorArmCount = layout.majorArmCount,
                minorArmCount = layout.minorArmCount,
                armPitchDegrees = random.nextBetween(10.0, 20.0).toInt(),
                diskRadiusKpc = radius,
                barHalfLengthTenthsKpc = barTenths.coerceAtMost(radius * 10),
                dustArmOffsetDegrees = random.nextBetween(9.0, 13.0).toInt(),
                dustTauPerKpc = when (shape) {
                    GalaxyShape.ELLIPTICAL -> 0
                    GalaxyShape.LENTICULAR -> random.nextBetween(28.0, 44.0).toInt()
                    GalaxyShape.BARRED_SPIRAL -> random.nextBetween(20.0, 32.0).toInt()
                    GalaxyShape.GRAND_DESIGN_SPIRAL -> random.nextBetween(22.0, 34.0).toInt()
                    GalaxyShape.MULTI_ARM_SPIRAL -> random.nextBetween(16.0, 26.0).toInt()
                    GalaxyShape.FLOCCULENT_SPIRAL -> random.nextBetween(10.0, 18.0).toInt()
                    GalaxyShape.IRREGULAR -> random.nextBetween(6.0, 14.0).toInt()
                }.coerceIn(0, 60),
                warpHundredthsKpc = (random.nextBetween(0.20, 0.40) * 100).toInt(),
                ringRadiusTenthsKpc = 0,
                noiseToken = Math.floorMod(seed xor (seed ushr 13) xor (seed ushr 29), NOISE_CODE_COUNT.toLong()).toInt(),
            )
        }

        /**
         * 字符串 → 64 位：FNV-1a 再走 splitmix64 finalizer。
         *
         * 为什么不用 `String.hashCode()`：它只有 32 位，两条不同基因串有约 1/40 亿的概率撞上同一片星场；
         * 换成 64 位 + 末位混合，碰撞概率降到可以忽略，且跨平台一致（`hashCode` 的实现虽然稳定，
         * 但不该被当成可复现性的一部分）。
         */
        private fun stableHash(text: String): Long {
            var hash = -3750763034362895579L // FNV-1a 64 位偏移基
            for (character in text) {
                hash = hash xor character.code.toLong()
                hash *= 1099511628211L // FNV 质数
            }
            var mixed = hash
            mixed = (mixed xor (mixed ushr 30)) * -4658895280553007687L
            mixed = (mixed xor (mixed ushr 27)) * -7723592293110705685L
            return mixed xor (mixed ushr 31)
        }
    }
}
