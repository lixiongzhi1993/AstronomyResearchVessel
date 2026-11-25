// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyParameters.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.*；Vec3 → DoubleVec3（父项目已有的双精度类型）；无其它算法改动
package com.spacetraveler.galaxy

import com.spacetraveler.math.LinearColor
import com.spacetraveler.math.DeterministicRandom

/**
 * 银河系一类的**棒旋星系**配方（外部观察视角）。
 *
 * ## 为什么单独一套参数，而不是复用 `SkyParameters`
 *
 * `SkyParameters` 描述的是"站在银河系**内部**抬头看到的天"：一条亮带 + 星云 + 星场，
 * 全部投影到无限远球面上。外部视角正好反过来——星系是一个有厚度的三维天体，
 * 关键观感来自**盘面、棒、核球、尘埃带之间谁挡住谁**。两者的几何量（kpc vs 角度）
 * 与可调参数几乎没有交集，硬塞进一个数据类只会让两边都读不懂。
 *
 * ## 单位
 *
 * - 长度：千秒差距（kpc）。`diskRadiusKpc = 16` 约等于银河系可见盘半径。
 * - 角度：度（`...Degrees` 后缀），渲染内部换成弧度。
 * - 亮度：线性光，允许 > 1，最后由色调映射压回显示范围。
 *
 * ## 参照对象
 *
 * 银河系（SBbc 型棒旋星系）这一**类**：薄盘 + 厚盘 + 棒 + 核球 + 对数螺旋臂 +
 * 盘面尘埃带 + 少量球状星团。具体数值是量级选取，不是某篇论文的拟合；
 * 艺术调整见 `docs/findings/2026-11-08-galaxy-exterior-particle-scene.md` §5。
 *
 * @param seed 星场与尘埃团块的种子；同 seed 同像素
 */
data class GalaxyParameters(
    val seed: Long,

    // ---- 恒星盘 ----
    /** 薄盘标长（kpc）。银河系量级 2.5–2.7；这里取 2.6。 */
    val diskScaleLengthKpc: Double = 2.6,
    /** 薄盘标高（kpc）。年轻星族 0.2–0.3；取 0.30 让侧视时盘面有可辨厚度。 */
    val diskScaleHeightKpc: Double = 0.30,
    /** 厚盘标高（kpc）。实际约 0.7–1.0。 */
    val thickDiskScaleHeightKpc: Double = 0.90,
    /** 厚盘占盘面恒星的比例（质量），实际约 10%。 */
    val thickDiskFraction: Double = 0.10,
    /** 盘面截断半径（kpc）：超过它密度平滑归零，避免盘边缘像被刀切。 */
    val diskRadiusKpc: Double = 16.0,

    // ---- 棒与核球 ----
    /** 核球有效半径（kpc）。银河系核球约 1 kpc（长轴方向更大）。 */
    val bulgeEffectiveRadiusKpc: Double = 0.95,
    /** 核球压扁比：短轴 / 长轴。0.70 让侧视时核球是"椭"的，不是球。 */
    val bulgeFlattening: Double = 0.70,
    /** 棒半长（kpc）。银河系长棒约 4–5。 */
    val barHalfLengthKpc: Double = 5.0,
    /** 棒半宽（kpc）。 */
    val barHalfWidthKpc: Double = 1.15,
    /** 棒半高（kpc）。 */
    val barHalfHeightKpc: Double = 0.50,
    /** 棒相对 +X 轴在盘面内的方位角（度）。银河系棒与太阳–银心连线约 25–30°。 */
    val barAngleDegrees: Double = 28.0,

    // ---- 旋臂 ----
    /**
     * 主旋臂条数（对数螺线，沿圆周等角分布）。
     *
     * `0` 表示**没有旋臂**（椭圆 / 透镜星系），此时 [armBoost] 应同时为 0，
     * 否则盘面会在相位残差里出现一条假的亮弧。
     *
     * 银河系不是 2 条：它有 4 条主臂（人马-船底、盾牌-半人马、矩尺、英仙），
     * 其中 2 条占主导、2 条较弱，另有一条局部的猎户臂。见 [GalaxyArmLayout]。
     */
    val armCount: Int = 2,
    /**
     * 次级旋臂条数（`0` = 只有主臂，`2` = 与主臂互成 90° 的四臂结构）。
     *
     * 次级臂相对主臂错开**半个臂间距**（`π / secondaryArmCount` 的方位相位），
     * 所以 2 主 + 2 次 = 四臂等角分布，2 主 + 4 次 = 六臂。
     */
    val secondaryArmCount: Int = 4,
    /** 旋臂倾角（度，螺距角）。银河系量级 12–14°；14° 在盘面上卷得更开，便于看清。 */
    val armPitchDegrees: Double = 14.0,
    /** 旋臂起始半径（kpc）：银河系的臂从棒端开始，约 4 kpc。 */
    val armStartRadiusKpc: Double = 4.2,
    /** 旋臂在起始处的半宽（kpc，按高斯 σ 折算）。 */
    val armWidthKpc: Double = 1.35,
    /** 旋臂宽度随半径增长率（kpc/kpc）：外圈臂更宽、更"絮"。 */
    val armWidthGrowth: Double = 0.10,
    /** 旋臂沿半径方向的相位抖动（弧度）：小尺度弯折，叠在 [armBendRadians] 上。 */
    val armFeathering: Double = 0.30,
    /**
     * 外圈相对臂根的螺距变化（度）。
     *
     * 正值外圈更开。真实旋臂的螺距随半径变（Seigar & James 1998），不是一条数学螺线。
     * 0 = 整条臂同一个螺距。
     */
    val armPitchDriftDegrees: Double = 0.0,
    /**
     * 沿对数半径的慢弯折（弧度，直接加在方位角上）。
     *
     * 与 [armFeathering] 的差别：这是一整条臂的弯曲度，频率由 [armBendCycles] 决定；
     * feathering 是更碎的抖动。0 = 只有螺距漂移。
     */
    val armBendRadians: Double = 0.0,
    /** 慢弯折从臂根到盘缘大约走几个周期。 */
    val armBendCycles: Double = 1.4,
    /**
     * 次级臂相对主臂的螺距差（度）。
     *
     * 只偏几度：差距太大时，短臂会在外盘扫过主臂。1–4° 让它留在臂间，又不是主臂的复制品。
     */
    val minorArmPitchOffsetDegrees: Double = 2.5,
    /** 次级臂宽度 / 主臂宽度。臂间的小臂更细。 */
    val minorArmWidthScale: Double = 0.58,
    /**
     * 次级臂开始处，在「臂根 → 盘缘」这段半径上的比例。
     *
     * 0 = 从主臂同一个半径长出。0.15 左右让小臂晚一点出现，读成臂间的一段，而不是第二条主臂。
     */
    val minorArmInnerFraction: Double = 0.12,
    /** 次级臂结束处的半径比例。小于 1 时小臂在盘缘之前淡出。 */
    val minorArmOuterFraction: Double = 0.86,
    /**
     * 主臂在盘缘之前淡出的比例。1 = 一直延伸到盘边。
     *
     * 絮状星系用 0.6–0.8，臂段到不了盘边。
     */
    val armOuterFraction: Double = 1.0,
    /**
     * 拖尾侧宽度 / 前缘宽度。
     *
     * 前缘朝尘埃（激波一侧）更窄；下游老星弥散，拖尾更宽（Roberts 1969 的年龄序）。
     * 1 = 两侧一样宽。
     */
    val armTrailingWidthRatio: Double = 1.0,
    /** 次级 N 臂的对比度（相对主臂）。 */
    val secondaryArmContrast: Double = 0.30,
    /** 主旋臂的整体相位（度）：绕银心转一下，换 seed 时臂的起始角不同。 */
    val armPhaseDegrees: Double = 0.0,
    /**
     * 臂脊相对臂间的发光增量。
     *
     * 2.10 让臂脊约为臂间的 5.5 倍（`interArmFloor = 0.22`）。
     * 絮状星系（M33 一类）要把它压到 0.6–1.0，否则会画出一条并不存在的大设计旋臂。
     */
    val armBoost: Double = 2.10,
    /** 臂间底光。不能为 0：臂间是"暗"，不是"黑"。 */
    val interArmFloor: Double = 0.22,
    /**
     * 臂间盘面里的年轻星（蓝）占比。
     *
     * 0.10 是旋涡星系的量级；椭圆 / 透镜星系要压到 0.02，否则一个没有旋臂的
     * 椭圆会因为"10% 的蓝星"整片发青——蓝光是旋臂的标记，不是盘的标记。
     */
    val diskYoungStarShare: Double = 0.10,
    /** 臂脊处额外叠加的年轻星占比（与 [diskYoungStarShare] 相加）。 */
    val armYoungStarBoost: Double = 0.72,

    // ---- 尘埃 ----
    /** 尘埃盘标长（kpc）。尘埃比恒星更集中在内侧，取 3.2 已偏外，便于看出暗带延伸到盘外圈。 */
    val dustScaleLengthKpc: Double = 3.4,
    /** 尘埃标高（kpc）。真实尘埃盘很薄（约 0.1 kpc）；0.075 让侧视时暗带极锐。 */
    val dustScaleHeightKpc: Double = 0.075,
    /**
     * 尘埃带相对旋臂脊线的角偏移（度）：尘埃集中在臂的凹侧（内缘）。
     *
     * 13° 在 R = 9 kpc 处对应横跨臂脊约 2.0 kpc（≈ 2.6 个臂宽 σ），
     * 暗纹因此**贴着**旋臂而不是**压在**旋臂上——这是"亮带 + 边缘暗纹"的关键。
     * 早先取 6° 时暗纹落在臂脊 1.2σ 处，把一条亮带劈成两半，读起来就是一条黑线。
     */
    val dustArmOffsetDegrees: Double = 11.0,
    /** 尘埃带半宽（kpc）。比恒星臂窄，所以在臂的内缘形成细暗纹。 */
    val dustArmWidthKpc: Double = 0.32,
    /** 尘埃带的附加密度增益（臂内 vs 臂间）。 */
    val dustGain: Double = 1.0,
    /**
     * 尘埃层中面的**波纹振幅**（kpc，单侧峰值）。
     *
     * 为什么需要它：尘埃用 `exp(-|y − 中面|/h)` 的解析薄片铺满盘面时，`h = 0.075`
     * 只有 75 pc，而站在盘内的观察者恰好落在中面上，于是 `b = 0` 的视线可以**整条**
     * 躺在薄片里走十几 kpc —— 光学厚度累积到 8.85，把银河带正中间刻成一条 360° 的
     * 窄暗槽（2026-11-24 实测：`l = 0°` 中心线只剩峰值的 0.28）。
     *
     * 真实尘埃盘不是平板：翘曲之外还有**波纹（corrugation）**，中面沿方位起伏
     * ±0.1–0.3 kpc。波纹让中面在视线上反复穿过观察者所在的 `y`，任何一条视线都只能
     * **断续**命中薄片，于是暗纹变成团块 / 细丝，而不是一条等宽槽。
     *
     * 0.30 kpc = 4 倍 [dustScaleHeightKpc]：小于 2 倍时波纹盖不住薄片厚度，
     * 中心线仍会被吃掉；大于 0.5 时外盘侧视会看出"尘埃层与恒星盘分层"。
     */
    val dustCorrugationKpc: Double = 0.30,
    /**
     * 尘埃吸收系数：每 kpc、密度 1 时的光学深度。
     *
     * 20 是"能看出暗纹、但不会把旋臂吃成黑线"的量级（暗纹处透射率 ≈ 0.80）。
     * 早先取 62 时，视线穿过臂内暗带的光学深度约 0.7，再叠上尘埃团块就把臂压到近黑，
     * 整条旋臂从"亮带"读成了"黑线"——那是画家不会犯、真实照片里也不会出现的错误。
     * 取 20 而不是 40：用户看过 40（透射率 0.64）后仍觉得暗纹偏抢眼，要求"几乎只有亮带"。
     */
    val dustTauPerKpc: Double = 20.0,

    // ---- 盘面扰动 ----
    /** 外盘翘曲振幅（kpc）。银河系外盘确实翘；0.30 kpc 在侧视时刚好能看出盘面不是刀片。 */
    val warpAmplitudeKpc: Double = 0.30,
    /** 翘曲的方位相位（度）。 */
    val warpPhaseDegrees: Double = 35.0,

    // ---- 亮度（线性光，已含"能被看见"的艺术放大） ----
    /** 盘面（老星族）亮度增益。 */
    val diskGain: Double = 3.0,
    /** 旋臂（年轻星族）亮度增益。 */
    val youngDiskGain: Double = 4.0,
    /** 核球增益：核球是整张图最亮的部分，必须能压出 HDR 高光。 */
    val bulgeGain: Double = 1.5,
    /** 棒增益。 */
    val barGain: Double = 2.4,
    /** 恒星星晕（很淡的大尺度包层）。 */
    val haloGain: Double = 0.008,
    /** 整体曝光，乘在最终线性颜色上。 */
    val exposure: Double = 1.0,
    /**
     * 除主旋臂之外的**宏观结构**：环、臂刺 / 羽毛、m=1 不对称、外盘增厚、
     * 盒状核球、棒端亮结、核星团、HII 链、潮汐尾……
     *
     * 默认空表 = 只有盘 + 棒 + 核球 + 主 / 次旋臂（旧行为）。有观测资料的星系由
     * [GalaxyStructureFactory.catalogue] 填入实测结构；没有资料的由
     * [GalaxyStructureFactory.randomFor] 按观测频率抽。
     */
    val features: List<GalaxyFeature> = emptyList(),
) {
    init {
        require(diskScaleLengthKpc > 0.0) { "diskScaleLengthKpc 必须 > 0" }
        require(diskRadiusKpc > armStartRadiusKpc) { "盘半径必须大于旋臂起始半径" }
        require(armCount in 0..8) { "armCount 必须在 0–8（现在是 $armCount）" }
        require(secondaryArmCount in 0..8) { "secondaryArmCount 必须在 0–8（现在是 $secondaryArmCount）" }
        require(armCount > 0 || armBoost == 0.0) {
            "armCount = 0 时 armBoost 必须为 0，否则会画出一条并不存在的亮弧"
        }
        require(bulgeEffectiveRadiusKpc > 0.0) { "bulgeEffectiveRadiusKpc 必须 > 0" }
        require(dustTauPerKpc >= 0.0) { "dustTauPerKpc 不能为负" }
        require(armPitchDriftDegrees in -18.0..18.0) { "螺距漂移必须在 ±18°" }
        require(armBendRadians in 0.0..1.2) { "臂弯折必须在 0–1.2 弧度" }
        require(armBendCycles in 0.0..5.0) { "臂弯折周期必须在 0–5" }
        require(minorArmPitchOffsetDegrees in -12.0..12.0) { "次级臂螺距差必须在 ±12°" }
        require(minorArmWidthScale in 0.2..1.2) { "次级臂宽度比例必须在 0.2–1.2" }
        require(minorArmInnerFraction in 0.0..0.8) { "次级臂内缘比例必须在 0–0.8" }
        require(minorArmOuterFraction in 0.3..1.05) { "次级臂外缘比例必须在 0.3–1.05" }
        require(minorArmOuterFraction > minorArmInnerFraction) { "次级臂外缘必须在内缘之外" }
        require(armOuterFraction in 0.45..1.05) { "主臂外缘比例必须在 0.45–1.05" }
        require(armTrailingWidthRatio in 1.0..3.5) { "拖尾宽度比必须在 1–3.5" }
        require(armCount > 0 || features.none { it.kind == GalaxyFeatureKind.ARM_BRANCH }) {
            "armCount = 0 的星系不能带臂分支：那会画出一条没有主臂的孤立刻丝"
        }
        features.filterIsInstance<RingFeature>().forEach { ring ->
            require(ring.radiusKpc <= diskRadiusKpc * 1.02) {
                "环半径 ${ring.radiusKpc} kpc 超出盘半径 $diskRadiusKpc kpc，会变成悬浮的光圈"
            }
        }
    }

    companion object {
        /**
         * 银河系一类棒旋星系的默认配方。
         *
         * ## 为什么 seed 要改形态，不只是改星点
         *
         * 如果 seed 只影响星点 / 尘埃的随机位置，每个 seed 画出来的都是**同一个星系**，
         * 只是"脏点"不同——那就等于临摹某个具体星系，换 seed 也不会产生新结构。
         * 这里让 seed 同时决定棒角、棒长、螺距角、旋臂起始半径与相位、翘曲相位、暗纹偏移，
         * 于是在同一个类型（SBbc 棒旋）下每个 seed 都是一颗不同的星系。
         *
         * 取值范围刻意收窄（螺距 12–16°、棒角 20–36°、暗纹偏移 9–13°），
         * 保证怎么抽都还是"银河系这一类"——尤其暗纹偏移不能落回 6° 以下，
         * 那会把暗纹压到臂脊上（见 `docs/findings/2026-11-08-galaxy-arm-brightness-and-dust-lanes.md`）。
         *
         * ## 旋臂条数是实测结构，不参与随机
         *
         * 银河系是**四臂**星系：人马-船底臂、盾牌-半人马臂（这两条占主导）、
         * 矩尺臂、英仙臂，另有一条局部的猎户臂（太阳就在它附近）。
         * 所以这里固定 `armCount = 2, secondaryArmCount = 2`（2 强 + 2 弱，等角四臂），
         * 不让 seed 把条数抽成 3 或 5——条数不是"脏点"级别的自由度。
         * 依据见 [GalaxyArmLayout]。
         */
        fun milkyWay(seed: Long): GalaxyParameters {
            val random = DeterministicRandom(seed xor 0x9E3779B97F4A7C15uL.toLong())
            val layout = GalaxyArmLayout.milkyWay()
            // 先抽成局部量：宏观结构（环 / 尾巴 / 臂刺）的半径要按盘半径与棒长折算。
            val diskScaleLength = random.nextBetween(2.40, 2.85)
            val diskRadius = random.nextBetween(15.0, 17.5)
            val barAngle = random.nextBetween(20.0, 36.0)
            val barHalfLength = random.nextBetween(4.2, 6.0)
            val armPitch = random.nextBetween(12.0, 16.0)
            val armStart = random.nextBetween(3.8, 4.7)
            val armPhase = random.nextBetween(0.0, 360.0)
            val warpPhase = random.nextBetween(0.0, 360.0)
            val dustOffset = random.nextBetween(9.0, 13.0)
            val style = DeterministicRandom(seed xor 0x51A7C0DEL)
            return GalaxyParameters(
                seed = seed,
                diskScaleLengthKpc = diskScaleLength,
                diskRadiusKpc = diskRadius,
                barAngleDegrees = barAngle,
                barHalfLengthKpc = barHalfLength,
                armPitchDegrees = armPitch,
                armStartRadiusKpc = armStart,
                armPhaseDegrees = armPhase,
                warpPhaseDegrees = warpPhase,
                dustArmOffsetDegrees = dustOffset,
                armPitchDriftDegrees = style.nextBetween(-3.0, 5.0),
                armBendRadians = style.nextBetween(0.05, 0.16),
                armBendCycles = style.nextBetween(0.9, 1.8),
                minorArmPitchOffsetDegrees = style.nextBetween(1.2, 3.0),
                minorArmWidthScale = style.nextBetween(0.48, 0.66),
                minorArmInnerFraction = 0.06,
                minorArmOuterFraction = style.nextBetween(0.80, 0.96),
                armTrailingWidthRatio = style.nextBetween(1.35, 2.0),
                armWidthGrowth = style.nextBetween(0.06, 0.14),
                armCount = layout.majorArmCount,
                secondaryArmCount = layout.minorArmCount,
                secondaryArmContrast = layout.minorContrast,
                // 银河系的二级结构按实测写死；seed 只改星点与尘埃。
                features = GalaxyStructureFactory.catalogue(
                    id = "milkyway",
                    diskRadiusKpc = diskRadius,
                    barHalfLengthKpc = barHalfLength,
                    barAngleDegrees = barAngle,
                ),
            )
        }
    }
}

/**
 * 星族颜色（线性光）。
 *
 * 颜色不是随便挑的暖冷对比，而是按"这类星族里谁在发光"取：
 * - 核球 / 棒：G、K 巨星为主 → 偏黄橙；
 * - 盘面（老）：混合 → 暖白；
 * - 旋臂（年轻）：O、B 型星 → 蓝白；
 * - HII 区：氢复合线 → 粉红；
 * - 球状星团：老年贫金属星 → 偏黄白。
 */
object GalaxyPalette {
    /** 盘面老星族：暖白。 */
    val oldDisk: LinearColor = LinearColor.fromSrgb255(255, 236, 208)

    /** 旋臂年轻星族：蓝白。0.30 的红通道让它在暖色盘面上确实"偏蓝"。 */
    val youngArm: LinearColor = LinearColor.fromSrgb255(128, 172, 255)

    /** 旋臂里最热的 O 型星：更蓝、更暗，用来点缀。 */
    val hotYoung: LinearColor = LinearColor.fromSrgb255(120, 160, 255)

    /** 核球 / 棒：黄橙。 */
    val bulge: LinearColor = LinearColor.fromSrgb255(255, 198, 140)

    /** 恒星星晕：淡黄白。 */
    val halo: LinearColor = LinearColor.fromSrgb255(255, 226, 190)

    /** HII 电离氢区：粉红。 */
    val hii: LinearColor = LinearColor.fromSrgb255(255, 86, 110)

    /** 球状星团：偏黄白。 */
    val globular: LinearColor = LinearColor.fromSrgb255(255, 232, 202)

    /** 尘埃红化：透过尘埃的星光偏红（蓝光被散射掉更多）。 */
    val dustReddening: LinearColor = LinearColor(1.0, 0.92, 0.82)

    /** 盘面中心（棒与核球的交界）：比核球更白，避免整块橙成一片。 */
    val coreWhite: LinearColor = LinearColor.fromSrgb255(255, 228, 190)

    /**
     * 红超巨星：橙红。
     *
     * 旋臂里少数几颗会从蓝白星群里"跳"出来，给星点色谱加一个暖色端；
     * 全是蓝白星会让旋臂像一块均匀的蓝布。
     */
    val redSupergiant: LinearColor = LinearColor.fromSrgb255(255, 156, 108)
}
