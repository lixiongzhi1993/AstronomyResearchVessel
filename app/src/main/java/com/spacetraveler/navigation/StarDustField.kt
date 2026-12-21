package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightDynamics
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3
import com.spacetraveler.warp.WarpLens
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 船外近处尘埃的**宇宙（Stage）坐标**相对运动模型（P1，2026-11-05）。
 *
 * ## 一句话原理
 *
 * 尘埃在宇宙里静止，观察者在动。Stage（舱室）里位置相对锚点为 `p` 的尘埃：
 *
 * ```
 * v_rel(p) = −( v_stage + ω_stage × p )
 * v_stage = Δ · v_body
 * ω_stage = Δ · ω_body
 * ```
 *
 * **一份**粒子状态服务所有舷窗；每扇窗只做「固定球裁剪 + 烘自己的网格」。
 * `window.rotation` 不再参与算方向（见 [StarDustRig] / `placeStarDust`）。
 *
 * ## 几何烘在哪、实体怎么摆
 *
 * 光条坐标 = `p_stage − windowCenter`（父空间本就「窗心原点 + Stage 轴向」）。
 * 实体四元数 = [residualRotation]（Stage），实体位置 = 该窗的残余平移（Stage）。
 * **不再**乘窗面旋转——那正是 BUG-0039 #3 六向反向嫌疑链上的一环。
 *
 * ## 性能
 *
 * 世界粒子数 = **各窗预算之和 × [STAR_DUST_PARTICLE_OVERPROVISION]**（默认 ≈800）。
 * 每窗网格条数 = 该窗预算 [StarDustAperture.streakBudget]（≤ [MAX_STREAKS_PER_WINDOW] = 160 条
 * = 640 顶点 ≈ 6–8 ms）。重烘每帧最多一扇窗（轮转），单窗实际刷新 ≈ `帧率 ÷ 窗数`。
 *
 * ## 粒子为什么必须只存在于「看得见的视锥」里
 *
 * 2026-11-05 之前是"锚点周围一个大体积 + 每窗拿固定球凑 160 条"。实测那套做法下
 * 0.56 m 侧窗的 160 条里只有 **12 条**真正穿过窗孔，4.58 m 外的 0.5 m 小窗只有 **1 条** ——
 * 顶点全花在看不见的地方。改成「粒子只在各窗的孔径视锥里出生」之后，
 * 每窗烘出的条数**就是**玩家看到的条数，预算才有意义（见 [StarDustAperture]）。
 *
 * @param particleCount 粒子**容量**（不是每窗条数）；实际参与积分的是各窗预算之和 × 过采样倍数
 * @param seed 随机种子；同一种子 ⇒ 同一批初始位置
 */
class StarDustField(
    private val particleCount: Int = WORLD_PARTICLE_COUNT,
    seed: Long = DEFAULT_SEED,
) {

    private val random = Random(seed)

    /**
     * 粒子位置（米，**Stage 轴向、相对锚点**），按 `index * 3 + {0,1,2}` 摊平。
     *
     * 权威体积是锚点周围半径 [WORLD_RADIUS_M] 的球；各窗再用固定球裁出可见子集。
     */
    private val positions = FloatArray(particleCount * 3)

    /** 本帧视觉流速（米/秒，Stage）；由 [advance] 写入。 */
    private var velocityStageField: Vec3 = Vec3.ZERO

    /** 本帧角速度（rad/s，Stage）；由 [advance] 写入。 */
    private var angularStageField: Vec3 = Vec3.ZERO

    /** 每颗粒子固定的长度分位 `[0,1)`。 */
    private val lengthQuantiles = FloatArray(particleCount) { random.nextFloat() }

    private var lengthMotion: Float = 0f
    private var lengthTier: ThrottleTier = ThrottleTier.SUBLIGHT

    /**
     * 是否按「疾驰档」的光束长度取长度（见 [StarDustLengthTable.shearLengthMeters]）。
     *
     * 由 [advance] 每帧写入：疾驰档窗外没有天球，光束是唯一内容，所以长度表整体
     * 拉到"能穿过整个窗"的量级；退出疾驰档立刻回到普通拖尾表。
     */
    private var shearBeams: Boolean = false
    private var visualJumpLevel: Float? = null
    private var lensRatio = 1f

    /**
     * 疾驰档的梭形透镜（R5/R6）；`null` = 本帧不做几何压缩。
     *
     * 每帧由 [advance] 按飞船速度方向建一次：透镜原点 = 眼睛、`+z` = 船头
     * （见 [WarpLens]）。只在 `shear` 为真时非空。
     */
    private var lensFrame: WarpLens.Frame? = null
    private val levelCounts = IntArray(StarDustLengthTable.LEVEL_COUNT)

    /** 最近一次为某扇窗烘好的光条（Stage，相对该窗心）；仅缓存供 [streaks] 调试读。 */
    private var snapshot: List<StarDustStreak> = emptyList()

    var activity: Float = 0f
        private set

    var intensity: Float = 0f
        private set

    /**
     * 尘埃相对飞船的运动方向（Stage，单位向量）；速度为零时为零向量。
     *
     * 日志若要「流向·窗外」，由 [StarDustRig] 再投影进窗局部。
     */
    var flowDirectionStage: Vec3 = Vec3.ZERO
        private set

    var recycledParticleCount: Long = 0L
        private set

    /** 本帧角速度模（rad/s）；[StarDustRig] 算逐窗残余转动用。 */
    var angularSpeedRadPerSecond: Float = 0f
        private set

    /** 本帧眼睛位置（米，Stage）；贴脸剔除与孔径视锥用。 */
    private var eyeStageM: Vec3 = Vec3.ZERO

    /** 本帧锚点（米，Stage）；粒子位置存的是**相对锚点**，判视锥要先变回 Stage。 */
    private var anchorStageM: Vec3 = Vec3.ZERO

    /** 本帧各窗的孔径视锥（顺序与窗下标一致）。 */
    private var apertures: List<StarDustAperture> = emptyList()

    /** 各窗的累计预算权（与 [apertures] 对齐），重生时按它抽窗。 */
    private var apertureCumulativeBudget: IntArray = IntArray(0)

    /**
     * 实际参与积分的粒子数 = `round(Σ预算 × 过采样倍数)`，夹在容量内。
     *
     * 过采样的理由：粒子流动会不断离开视锥再重生，稳态占用是**期望值**；
     * 2 倍过采样让每扇窗在任何时刻都有 ≥ 预算的候选，条数才不会随机塌。
     */
    private var activeParticleCount: Int = 0

    init {
        // 容量内的初始位置全部归零：没有孔径视锥时不会有粒子参与积分，
        // 第一次 advance 带上 apertures 后会就地重生到各自视锥里。
        repeat(particleCount) { index -> respawn(index) }
    }

    /** 最近一次重烘的长度档直方图（1 档 → 下标 0）。 */
    fun levelHistogram(): IntArray = levelCounts.copyOf()

    /** 本帧视觉流速（Stage，米/秒）；逐窗残余平移用。 */
    fun velocityStageField(): Vec3 = velocityStageField

    /**
     * 本帧梭形透镜的船头方向（Stage，单位向量）。
     *
     * 红移遮罩要贴在**同一颗梭形**上，所以它必须从透镜这一份拿朝向 ——
     * 自己再用头姿 / 速度算一次就会出现"水幕歪了、星线没歪"。
     *
     * @return 单位向量；本帧不做透镜（`shear = false` 或速度退化）时为零向量
     */
    fun lensForwardStage(): Vec3 = lensFrame?.forward ?: Vec3.ZERO

    /** 本帧角速度（Stage，rad/s）；逐窗残余转动用。 */
    fun angularStageField(): Vec3 = angularStageField

    /**
     * 调试读最近一次 [bakeForWindow] 的光条；尚未烘过时对「单位窗」烘一份。
     */
    fun streaks(): List<StarDustStreak> {
        if (snapshot.isEmpty()) {
            snapshot =
                bakeForWindow(
                    window =
                        StarDustWindowFrame(
                            // 调试兜底用的"单位窗"，不属于任何真实舷窗：给一个负数 id，
                            // 避免与 `windowId`（从 1 起）撞车后串到别的窗的逐窗状态上
                            windowId = DEBUG_UNIT_WINDOW_ID,
                            centerStageM = Vec3.ZERO,
                            rightAxis = Vec3.RIGHT,
                            upAxis = Vec3.UP,
                            outwardAxis = Vec3.FORWARD,
                            rotation = FlightQuat.IDENTITY,
                            apertureHalfWidthM = 0.3f,
                            apertureHalfHeightM = 0.3f,
                        ),
                    anchorStageM = Vec3.ZERO,
                )
        }
        return snapshot
    }

    /**
     * 推进一帧：在 Stage 里积分粒子、更新亮度、重算各窗孔径的预算。
     *
     * 残余刚体运动按**窗**计时，见 [StarDustRig]（一份世界场不能共用一个残余时钟，
     * 否则烘一扇窗会把其余窗的补间清掉）。
     *
     * @param deltaSeconds 距上一帧秒数；`≤0` 或非有限值忽略
     * @param velocityStageKmPerSecond 飞船速度（真实 km/s，**Stage**）
     * @param angularStageRadPerSecond 飞船角速度（rad/s，**Stage**）
     * @param eyeStageM 眼睛位置（米，Stage）
     * @param anchorStageM 锚点 = 回转中心（米，Stage）
     * @param apertures 本帧各窗的孔径视锥；空 = 没有可见窗，粒子不参与积分
     * @param tier 当前速度档
     * @param shear 是否处于疾驰档（光束长度改走 [StarDustLengthTable.shearLengthMeters]，
     *   端点再过一遍 [WarpLens] 的梭形压缩）
     */
    fun advance(
        deltaSeconds: Float,
        velocityStageKmPerSecond: Vec3,
        angularStageRadPerSecond: Vec3,
        eyeStageM: Vec3 = Vec3.ZERO,
        anchorStageM: Vec3 = Vec3.ZERO,
        apertures: List<StarDustAperture> = emptyList(),
        tier: ThrottleTier = ThrottleTier.SUBLIGHT,
        shear: Boolean = false,
        stretchLevel: Float? = null,
    ) {
        if (!(deltaSeconds > 0f) || !deltaSeconds.isFinite()) return
        val stepSeconds = deltaSeconds.coerceAtMost(FlightDynamics.MAX_STEP_SECONDS)

        val speedKmPerSecond = velocityStageKmPerSecond.length()
        val speedNormalized =
            (speedKmPerSecond / FlightDynamics.CRUISE_SPEED_KM_PER_SECOND).coerceIn(0f, 1f)
        val angularSpeed = angularStageRadPerSecond.length()
        angularSpeedRadPerSecond = angularSpeed
        val turnNormalized = (angularSpeed / FlightDynamics.ROLL_RATE_RAD_PER_SECOND).coerceIn(0f, 1f)
        activity = maxOf(speedNormalized, turnNormalized)
        lengthTier = tier
        shearBeams = shear
        visualJumpLevel = stretchLevel
        lensRatio = if (stretchLevel == null) WarpLens.ratio(tier) else WarpLens.visualRatio(stretchLevel)
        lensFrame =
            if (shear) {
                WarpLens.frameOf(velocityStageKmPerSecond)
            } else {
                null
            }
        lengthMotion =
            maxOf(StarDustLengthTable.speedFraction(tier, speedKmPerSecond), turnNormalized)

        val visualRate =
            if (speedNormalized < MOVING_SPEED_NORMALIZED) {
                0f
            } else {
                VISUAL_RATE_MIN + (VISUAL_RATE_MAX - VISUAL_RATE_MIN) * speedNormalized
            }
        val flow =
            if (visualRate > 0f) velocityStageKmPerSecond.normalized() * visualRate else Vec3.ZERO
        if (speedKmPerSecond > SPEED_EPSILON_KM_PER_SECOND) {
            flowDirectionStage = velocityStageKmPerSecond.normalized() * -1f
        }
        velocityStageField = flow
        angularStageField = angularStageRadPerSecond
        this.eyeStageM = eyeStageM
        this.anchorStageM = anchorStageM
        applyApertures(apertures)

        integrate(stepSeconds)
        intensity = nextIntensity(intensity, activity, stepSeconds)
    }

    /**
     * 换上本帧的孔径视锥，并重算实际参与积分的粒子数。
     *
     * **不整体重生粒子**：预算随眼睛移动会在取整边界上跳一格，整体重生会让整层星尘瞬移。
     * 少掉的粒子留在原地、多出来的粒子第一次被积分时发现自己不在任何视锥里，就地重生 ——
     * 一帧内自愈，看不出跳变。
     */
    private fun applyApertures(next: List<StarDustAperture>) {
        apertures = next
        var total = 0
        val cumulative = IntArray(next.size)
        next.forEachIndexed { index, aperture ->
            total += aperture.streakBudget
            cumulative[index] = total
        }
        apertureCumulativeBudget = cumulative
        activeParticleCount =
            (total * STAR_DUST_PARTICLE_OVERPROVISION)
                .toInt()
                .coerceIn(0, particleCount)
    }

    /**
     * 为**一扇窗**烘光条：孔径视锥裁剪 → Stage（相对窗心）线段。
     *
     * @param window 窗面基底（这里会用眼在锚点的兜底孔径；正式路径请用 [bakeForWindow] 的孔径重载）
     * @param anchorStageM 锚点（米，Stage）
     * @return 至多 [StarDustAperture.streakBudget] 条；坐标相对 [StarDustWindowFrame.centerStageM]
     */
    fun bakeForWindow(
        window: StarDustWindowFrame,
        anchorStageM: Vec3,
    ): List<StarDustStreak> = bakeForWindow(starDustApertureOf(window, eyeStageM), anchorStageM)

    /**
     * 为**一扇窗**烘光条：孔径视锥裁剪 → Stage（相对窗心）线段。
     *
     * @param aperture 该窗的孔径视锥（决定裁剪与条数预算）
     * @param anchorStageM 锚点（米，Stage）
     * @return 恒 ≤ [StarDustAperture.streakBudget] 条；坐标相对 `aperture.window.centerStageM`
     */
    fun bakeForWindow(
        aperture: StarDustAperture,
        anchorStageM: Vec3,
    ): List<StarDustStreak> {
        val streaks = buildWindowStreaks(aperture, anchorStageM)
        snapshot = streaks
        return streaks
    }

    private fun integrate(stepSeconds: Float) {
        for (index in 0 until activeParticleCount) {
            val base = index * 3
            val position = Vec3(positions[base], positions[base + 1], positions[base + 2])
            val motion = motionAt(position)
            val next = position + motion * stepSeconds
            if (isInsideAperture(next + anchorStageM)) {
                positions[base] = next.x
                positions[base + 1] = next.y
                positions[base + 2] = next.z
            } else {
                respawn(index)
                recycledParticleCount++
            }
        }
    }

    private fun motionAt(positionFromAnchor: Vec3): Vec3 =
        starDustRelativeVelocity(
            shipVelocity = velocityStageField,
            shipAngular = angularStageField,
            positionFromAnchor = positionFromAnchor,
        )

    /**
     * 该 Stage 点是否还被**至少一扇**窗看得见。
     *
     * 尘埃体积不是球 / 走廊，而是**各窗孔径视锥的并集**：看不见的空间不养粒子，
     * 顶点就不会花在玩家永远看不到的地方（见 [StarDustAperture]）。
     *
     * @param pointStageM 点（米，Stage）
     */
    private fun isInsideAperture(pointStageM: Vec3): Boolean =
        apertures.any { aperture -> aperture.containsStage(pointStageM) }

    /**
     * 重生一颗粒子：**按预算权重抽一扇窗，再在该窗视锥内均匀取点**。
     *
     * ## 为什么按预算而不是按体积
     *
     * 观感的不变量是"每立体角多少条"。视锥体积 ∝ `Ω × 深度³ / 3`，深度范围各窗相同，
     * 所以**粒子数 ∝ Ω** 就等于**条数密度 ∝ Ω** —— 大窗粒子多、小窗粒子少，
     * 但两者在视野里看起来一样密。
     *
     * ## 为什么必须沿视锥全长均匀
     *
     * 所有粒子的轴向速度分量**完全相同**（`v_rel` 的轴向项与位置无关），
     * 所以"只在远端一小段出生"会让全部粒子永远挤成一薄片同步推进：
     * 薄片进入裁剪范围时条数顶到上限，滑出去后掉到个位数（BUG-0032 #2 实测 160 ↔ 17）。
     * 全长均匀出生时轴向分布恒为均匀（进出通量相等），条数只在小幅波动。
     *
     * @param index 粒子下标
     */
    private fun respawn(index: Int) {
        val base = index * 3
        val aperture = pickAperture() ?: run {
            positions[base] = 0f
            positions[base + 1] = 0f
            positions[base + 2] = 0f
            return
        }
        val stagePoint = aperture.sampleStagePoint(random)
        val fromAnchor = stagePoint - anchorStageM
        positions[base] = fromAnchor.x
        positions[base + 1] = fromAnchor.y
        positions[base + 2] = fromAnchor.z
    }

    /**
     * 按各窗预算做加权抽样，选一扇窗重生。
     *
     * @return 抽中的孔径；没有任何可见窗（全零预算）时返回 `null`
     */
    private fun pickAperture(): StarDustAperture? {
        if (apertures.isEmpty()) return null
        val total = apertureCumulativeBudget.lastOrNull() ?: 0
        if (total <= 0) return null
        val pick = random.nextFloat() * total
        for (index in apertures.indices) {
            if (pick < apertureCumulativeBudget[index]) return apertures[index]
        }
        return apertures.last()
    }

    private fun buildWindowStreaks(
        aperture: StarDustAperture,
        anchorStageM: Vec3,
    ): List<StarDustStreak> {
        val window = aperture.window
        val windowOffset = window.centerStageM - anchorStageM
        val budget = aperture.streakBudget
        if (budget <= 0) return emptyList()

        // 候选 = 本帧仍在**这扇窗视锥里**的粒子（粒子本来就只在视锥里养，
        // 这里再判一次是因为同一颗粒子可能被相邻窗的视锥重叠覆盖）
        val candidates = ArrayList<Int>(budget * 2)
        for (index in 0 until activeParticleCount) {
            val base = index * 3
            val fromAnchor = Vec3(positions[base], positions[base + 1], positions[base + 2])
            if (!aperture.containsStage(fromAnchor + anchorStageM)) continue
            candidates += index
        }
        if (candidates.isEmpty()) return emptyList()

        // 候选多于预算时**等步长抽稀**，不做"取最近 N 条"：
        // 取最近会让深度分布偏向近处、远端变空；等步长保留"沿视锥全长均匀"的分布。
        val limit = minOf(candidates.size, budget)
        val stride = candidates.size.toFloat() / limit

        val cumulative = StarDustLengthTable.cumulativeWeights(lengthMotion)
        levelCounts.fill(0)
        val streaks = ArrayList<StarDustStreak>(limit)
        for (slot in 0 until limit) {
            val index = candidates[(slot * stride).toInt().coerceAtMost(candidates.size - 1)]
            val base = index * 3
            val fromAnchor = Vec3(positions[base], positions[base + 1], positions[base + 2])
            val head = fromAnchor - windowOffset
            val motion = motionAt(fromAnchor)
            val motionSpeed = motion.length()
            val direction =
                if (motionSpeed > MOTION_EPSILON_METERS_PER_SECOND) {
                    motion / motionSpeed
                } else {
                    val radial = head.normalized()
                    if (radial.length() < 0.5f) continue
                    radial
                }
            // 贴脸剔除：眼睛到该点的距离（不再依赖"眼相对锚点"的中间量）
            if ((head - (eyeStageM - window.centerStageM)).length() < EYE_FADE_NEAR_M) continue
            val level = StarDustLengthTable.levelOfQuantile(lengthQuantiles[index], cumulative)
            levelCounts[level - 1]++
            // 疾驰档：光束长度整体拉到"能穿过整个窗"的量级（窗外没有天球，光束是唯一内容）
            val nominalLength =
                if (shearBeams) {
                    val jump = visualJumpLevel
                    if (jump == null) StarDustLengthTable.shearLengthMeters(lengthTier, level)
                    else StarDustLengthTable.interpolatedLengthMeters(jump, level)
                } else {
                    StarDustLengthTable.lengthMeters(lengthTier, level)
                }
            val clipped =
                minOf(
                    nominalLength,
                    lengthBeforeGlass(head, direction, window.outwardAxis),
                )
            val length = maxOf(clipped, StarDustLengthTable.STAR_DOT_LENGTH_M)
            val tail = head - direction * length
            val lens = lensFrame
            if (lens == null) {
                streaks +=
                    StarDustStreak(
                        tail = tail,
                        head = head,
                        intensity = streakEnergy(length),
                    )
            } else {
                // 疾驰档（R5/R6）：两个端点各自过一遍梭形透镜。
                // 梭内是同一个线性缩放 ⇒ 光束斜率变了但仍然是直的；
                // 梭外因子随 `u` 变 ⇒ 两端缩放不同，线段被拧弯（见 `WarpLens`）。
                val windowStage = window.centerStageM
                val headStage = head + windowStage
                val tailStage = tail + windowStage
                streaks +=
                    StarDustStreak(
                        tail = lens.map(lensRatio, eyeStageM, tailStage) - windowStage,
                        head = lens.map(lensRatio, eyeStageM, headStage) - windowStage,
                        intensity = streakEnergy(length),
                    )
            }
        }
        return streaks
    }

    /**
     * 沿拖尾反方向最多多长才不穿过玻璃平面（米，Stage 相对窗心）。
     *
     * 窗外半空间：`p · outward ≥ NEAR_DEPTH`。运动朝窗外（`direction · outward > 0`）时
     * 尾端朝玻璃，需要截断。
     */
    private fun lengthBeforeGlass(head: Vec3, direction: Vec3, outward: Vec3): Float {
        val towardOutside = Vec3.dot(direction, outward)
        if (towardOutside <= MOTION_EPSILON_METERS_PER_SECOND) return Float.MAX_VALUE
        val headOut = Vec3.dot(head, outward)
        val distanceToGlass = headOut - STAR_DUST_NEAR_DEPTH_M
        if (distanceToGlass <= 0f) return 0f
        return distanceToGlass / towardOutside
    }
}

/**
 * 一段星尘场的当前状态，给渲染层摆实体用（**Stage 轴向**）。
 *
 * ```
 * 实体四元数 = residualRotation          （不再乘窗面旋转）
 * 实体位置   = residualTravelM           （Stage，相对窗心父空间）
 * ```
 *
 * @property flowDirectionLocal 流向投影到**该窗局部**（只给日志「流向·窗外」；可为零）
 * @property residualRotation 残余转动（Stage）；`ω = 0` 时是单位阵
 * @property residualTravelM 残余平移（米，Stage）
 * @property intensity 本帧亮度（0–1）
 */
data class StarDustFrame(
    val flowDirectionLocal: Vec3,
    val residualRotation: FlightQuat,
    val residualTravelM: Vec3,
    val intensity: Float,
)

/**
 * 刚体相对速度场：`v_rel(p) = −(v + ω × p)`。
 *
 * `p` 必须是相对**回转中心（锚点）**的位置，与坐标系（Stage / 窗局部）无关，
 * 只要 `v` / `ω` / `p` 在同一系。
 *
 * @param shipVelocity 飞船速度 / 视觉流速
 * @param shipAngular 飞船角速度（rad/s）
 * @param positionFromAnchor 粒子相对锚点的位置
 */
fun starDustRelativeVelocity(
    shipVelocity: Vec3,
    shipAngular: Vec3,
    positionFromAnchor: Vec3,
): Vec3 = (shipVelocity + Vec3.cross(shipAngular, positionFromAnchor)) * -1f

/**
 * 兼容旧调用：窗局部位置 + 窗心相对锚点偏移 → 先合成 `p` 再求场。
 *
 * @param windowOffsetLocal 窗心相对锚点（与 [positionLocal] 同系）
 */
fun starDustRelativeVelocity(
    shipVelocity: Vec3,
    shipAngular: Vec3,
    positionLocal: Vec3,
    windowOffsetLocal: Vec3,
): Vec3 =
    starDustRelativeVelocity(
        shipVelocity = shipVelocity,
        shipAngular = shipAngular,
        positionFromAnchor = positionLocal - windowOffsetLocal,
    )

/**
 * 粒子容量（**不是**每窗条数，也不是实际参与积分的数量）。
 *
 * 实际参与积分的数量 = `Σ各窗预算 × [STAR_DUST_PARTICLE_OVERPROVISION]`，按窗数与窗大小浮动。
 * 容量按最坏情况预留：8 扇窗全部顶到 [MAX_STREAKS_PER_WINDOW] × 2 倍过采样 = 2560；
 * 取 4096 留一倍余量，代价只是约 48 KB 的浮点数组（**容量不进每帧成本**，只有 active 部分被积分）。
 */
private const val WORLD_PARTICLE_COUNT = 4096

/** 单窗网格光条上限（160 × 4 = 640 顶点，预算不变）。 */
const val MAX_STREAKS_PER_WINDOW = 160

/**
 * 粒子数相对「各窗预算之和」的过采样倍数。
 *
 * 2.0：粒子不断离开视锥再重生，稳态占用是**期望值**（均值 = 总粒子 × 该窗权重）。
 * 2 倍时每扇窗的候选数期望 2 × 预算、标准差 ≈ √(2×预算)（40 条窗约 9 条），
 * 出现"候选跌破预算"的概率在 4σ 以外；1 倍则平均一半时间不够，条数会持续抖动。
 */
private const val STAR_DUST_PARTICLE_OVERPROVISION = 2f

/**
 * [StarDustField.streaks] 兜底用的"单位窗" id。
 *
 * 取负数：真实舷窗 id 从 1 起（见 `PortholeSpace`），负数永不撞车，
 * 这条只在调试读数还没烘过任何窗时出现，不参与任何逐窗计时。
 */
private const val DEBUG_UNIT_WINDOW_ID = -1L

private const val DEFAULT_SEED = 20261101L

/** 玻璃近深（米）：窗心沿窗外方向小于它的点视为在玻璃内侧。 */
internal const val STAR_DUST_NEAR_DEPTH_M = 0.8f

/**
 * 单窗重烘的**最早**间隔（秒）。
 *
 * 不是实际刷新周期：实际 = `帧数 ÷ 窗数`（每帧最多烘一扇，平台顶点预算所限），
 * 6 扇窗时约 10–12 Hz。这个常量只决定"刚到 0.025 s 就不再等"，
 * 在窗数 ≥ 2 时永远被轮转拖后，改它不会让画面更快。
 */
const val STAR_DUST_SNAPSHOT_INTERVAL_SECONDS = 0.025f

/**
 * **外周窗**（B 档，注视区外的活跃窗）单窗重烘的最早间隔（秒）。
 *
 * 10 Hz：B 档窗的 Portal 还开着（能看见），但它在视野外周，外周对运动的敏感度虽然
 * 高于分辨率，却低于注视中心 —— 10 Hz 足以让星尘"连续流动"（同一份 `residualRotation`
 * 在 GPU 侧按时间外推，见 `StarDustRig.framesNow`），不会像休眠窗那样完全停。
 *
 * 为什么是 0.1 而不是更大：条数预算不变（不改星尘密度），只是重烘变慢；
 * 拉到 0.25 s（4 Hz）时转头扫过外周窗能看出"条纹一段一段跳"（换算依据：
 * 转 90°/s 时 4 Hz 每步 22.5°，条间相位对不上）。
 */
const val STAR_DUST_PERIPHERAL_INTERVAL_SECONDS = 0.1f

private const val VISUAL_RATE_MAX = 9.0f
private const val VISUAL_RATE_MIN = 0.6f
private const val ENERGY_REFERENCE_LENGTH_M = 0.18f
private const val ENERGY_MIN_FACTOR = 0.35f
private const val EYE_FADE_NEAR_M = 0.55f
private const val MOVING_SPEED_NORMALIZED = 0.02f
private const val SPEED_EPSILON_KM_PER_SECOND = 1e-6f
private const val MOTION_EPSILON_METERS_PER_SECOND = 1e-5f
private const val ANGULAR_EPSILON_RAD_PER_SECOND = 1e-4f
private const val ACTIVITY_DEADBAND = 0.02f
private const val INTENSITY_FADE_SECONDS = 0.25f
private const val INTENSITY_BASE = 0.16f
private const val INTENSITY_PER_ACTIVITY = 0.50f

private fun streakEnergy(lengthM: Float): Float {
    if (lengthM <= ENERGY_REFERENCE_LENGTH_M) return 1f
    val ratio = ENERGY_REFERENCE_LENGTH_M / lengthM
    return sqrt(ratio).coerceIn(ENERGY_MIN_FACTOR, 1f)
}

private fun nextIntensity(current: Float, activity: Float, stepSeconds: Float): Float {
    val target =
        if (activity < ACTIVITY_DEADBAND) {
            0f
        } else {
            INTENSITY_BASE + INTENSITY_PER_ACTIVITY * activity
        }
    val fadeRate = (INTENSITY_BASE + INTENSITY_PER_ACTIVITY) / INTENSITY_FADE_SECONDS
    val maxStep = fadeRate * stepSeconds
    val difference = target - current
    if (abs(difference) <= maxStep) return target
    return (current + if (difference > 0f) maxStep else -maxStep).coerceIn(0f, 1f)
}
