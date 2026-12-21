package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 跃迁疾驰档的**梭形透镜**（R5 / R6，切片 2）：把窗外几何按"细长椭球"压缩。
 *
 * ## 一句话
 *
 * 以**眼睛**为原点、**船头**为 `+z`，画一个半长 [HALF_LENGTH_M]、半粗 `R = ratio × L` 的椭球
 * （"梭形"）。梭内的横向视距按 `ratio` 压缩、纵向按 [longitudinalScale] 轻压；梭外按 `1 - 1/u`
 * 平滑地放松回不压缩。
 *
 * ## 为什么"梭内保持直线"
 *
 * 判据是 `u ≤ 1` 时**整段都取同一个常数缩放**（对角线性映射）。线性映射把直线映成直线，
 * 所以梭内的光束**斜率变了但仍然是直的**——这正是需求要的"梭形区域内光束保持直线"。
 * 梭外用到 `u` 的**非线性**因子，两个端点的缩放不同 ⇒ 线段被拧弯（渲染层只有两个端点，
 * 表现为"斜率跟梭内不一致"）。
 *
 * ## 为什么不用后期通道
 *
 * 本项目窗外是 Portal，没有全屏后期（见 `warp-vision-filter.md` §2.2）。透镜只能做成
 * **几何映射**：在 Kotlin 侧把几何点算完再上载。
 *
 * ## 单位
 *
 * 全部是**米**，且都以眼睛为原点（Stage 里的点要先减 [Frame.map] 传入的 `eyeStageM`）。
 * 调用方每帧建一次 [Frame]（基向量只算一次），再对每个点调 [Frame.map]。
 */
object WarpLens {

    /** 梭形前后半长（米）：与舷窗距离同量级，决定"多远开始恢复直光"。 */
    const val HALF_LENGTH_M: Float = 12f

    /**
     * 纵向压缩权重：`0` = 前后完全不动，`1` = 与横向一样压。
     *
     * 取 0.25：需求要"前后方向扭曲程度更低"，但不能低到看不出来。
     */
    const val LONGITUDINAL_WEIGHT: Float = 0.25f

    /**
     * 逐档的 `R / L`（梭形半径比）：越低档越"胖"，顶档 [0.12] 已经是根细梭。
     *
     * 下标 = `tier.ordinal - ThrottleTier.JUMP_SECTOR.ordinal`。
     */
    private val RATIO = floatArrayOf(
        0.55f, // JUMP_SECTOR
        0.48f, // JUMP_GALACTIC
        0.41f, // JUMP_INTERGALACTIC
        0.34f, // JUMP_GROUP
        0.27f, // JUMP_CLUSTER
        0.20f, // JUMP_SUPERCLUSTER
        0.12f, // JUMP_OBSERVABLE
    )

    /** 该档的 `R / L`；低于 [MIN_TIER][WarpShearVision.MIN_TIER] 时退回最胖那一档。 */
    fun ratio(tier: ThrottleTier): Float {
        val index = tier.ordinal - ThrottleTier.JUMP_SECTOR.ordinal
        return RATIO[index.coerceIn(0, RATIO.size - 1)]
    }

    /** 以盘半径归一化，中心放大、外缘压密。半径 1 固定，放大时不会倒退或折叠。
     * 与 galaxyDisk.glsl 的逆投影配对，强度按入场档锁存，和眼距无关。 */
    fun projectionStrength(tier: ThrottleTier): Float = 1f / ratio(tier) - 1f

    /** 该档的梭形半径（米）：`ratio × HALF_LENGTH_M`。 */
    fun radiusM(tier: ThrottleTier): Float = ratio(tier) * HALF_LENGTH_M

    /** 该档的纵向缩放：`1` 往 `ratio` 靠 [LONGITUDINAL_WEIGHT]。 */
    fun longitudinalScale(tier: ThrottleTier): Float =
        1f - (1f - ratio(tier)) * LONGITUDINAL_WEIGHT

    /**
     * 归一化半径 `u`：`u ≤ 1` 即在梭内。
     *
     * @param point 相对**眼睛**的透镜系坐标（`+z` = 船头）
     */
    fun normalizedRadius(tier: ThrottleTier, point: Vec3): Float {
        val radius = radiusM(tier)
        val x = point.x / radius
        val y = point.y / radius
        val z = point.z / HALF_LENGTH_M
        return sqrt(x * x + y * y + z * z)
    }

    /** 该点是否在梭内（含边界）。 */
    fun contains(tier: ThrottleTier, point: Vec3): Boolean =
        normalizedRadius(tier, point) <= 1f

    /**
     * 压缩一个点（透镜系，`+z` = 船头）。
     *
     * ## 2026-11-15 改：从「分段线性」改成「随半径渐进的径向压缩」
     *
     * 旧实现（切片 2）梭内一律乘常数 `ratio`：梭内所有线**保持笔直**，但
     * 「越靠边缘越弯」这条观感根本不存在，梭内外的衔接也只有一阶导数断点。
     * 负责人 2026-11-15 的新判据是：
     *
     * | 位置 | 期望 |
     * | --- | --- |
     * | 中轴附近 | **越笔直**（横向系数 ≈ 1，不动） |
     * | 越靠梭壁 | 越被压（到梭壁时压到 `ratio`） |
     * | 梭外 / 更远 | **贴合梭形外壁**（横向半径钳到该 z 处的梭壁半径） |
     *
     * 落地成一句：横向半径 `r' = r × s`，`s = 1 − (1 − ratio) × t²`，`t = r / 梭壁半径(z)`；
     * `r'` 再钳到 `梭壁半径 × [HUG_FRACTION]`。`s` 随 `t` 单调下降 ⇒ 同一个 `z` 上
     * 越靠外的点被压得越多，穿过镜头的线段因此**中间直、边缘弯**；梭外的点横向停在
     * 同一面墙上，看起来就是沿外壁滑过去。
     *
     * 纵向仍乘 [longitudinalScale]（需求：前后扭曲更低，且不随横向位置变）。
     *
     * @return 压缩后的点（米，透镜系）
     */
    fun mapLocal(tier: ThrottleTier, point: Vec3): Vec3 = mapLocal(ratio(tier), point)

    /** 与星空拉伸共用连续的档位，首次充能从原投影过渡。 */
    internal fun visualRatio(level: Float): Float {
        val tiers = ThrottleTier.jumpTiers
        val step = level.coerceIn(0f, tiers.size.toFloat())
        val lower = step.toInt()
        val a = if (lower == 0) 1f else ratio(tiers[lower - 1])
        if (lower == tiers.size) return a
        return a + (ratio(tiers[lower]) - a) * (step - lower)
    }

    private fun mapLocal(ratio: Float, point: Vec3): Vec3 {
        if (ratio == 1f) return point
        val longitudinal = point.z * (1f - (1f - ratio) * LONGITUDINAL_WEIGHT)
        val transverse = sqrt(point.x * point.x + point.y * point.y)
        if (!(transverse > MINIMUM_TRANSVERSE_M)) return Vec3(0f, 0f, longitudinal)
        val wall = wallRadius(ratio, point.z)
        val squash =
            if (wall > MINIMUM_WALL_RADIUS_M) {
                val t = (transverse / wall).coerceIn(0f, 1f)
                1f - (1f - ratio) * t * t
            } else {
                // 梭外沿轴（|z| ≥ 半长）：没有"壁"可言，只保留最低压缩
                ratio
            }
        var mapped = transverse * squash
        if (wall > MINIMUM_WALL_RADIUS_M) {
            val blend = ((1f - ratio) / (1f - RATIO.first())).coerceIn(0f, 1f)
            mapped += (min(mapped, wall * HUG_FRACTION) - mapped) * blend
        }
        val scale = mapped / transverse
        return Vec3(point.x * scale, point.y * scale, longitudinal)
    }

    /**
     * 该 `z` 处的**梭壁横向半径**（米）：椭球面 `(x²+y²)/R² + z²/L² = 1` 解出的 `r`。
     *
     * `|z| ≥ L`（沿着轴出了梭）时返回 `0`：那里没有壁，调用方按"只做最低压缩"处理。
     *
     * @param tier 当前档位（决定 `R`）
     * @param zM 透镜系纵向坐标（米，`+z` = 船头）
     */
    fun transverseWallRadiusM(tier: ThrottleTier, zM: Float): Float = wallRadius(ratio(tier), zM)

    private fun wallRadius(ratio: Float, zM: Float): Float {
        val normalized = zM / HALF_LENGTH_M
        if (!normalized.isFinite() || normalized >= 1f || normalized <= -1f) return 0f
        return HALF_LENGTH_M * ratio * sqrt(1f - normalized * normalized)
    }

    /**
     * 一个跟随"船头方向"的透镜坐标系。
     *
     * ## 为什么要把基向量单独拎出来
     *
     * 星尘每帧要映射上百个端点。每点重建 `right / up` 会多出两次归一化与一次叉乘，
     * 在一帧预算里是纯浪费；这里让调用方每帧建一次，[map] 里只剩点乘。
     *
     * @param forward 船头方向（**单位向量**，Stage 系）
     * @param right 船头右手方向（**单位向量**）
     * @param up 船头上方向（**单位向量**）
     */
    class Frame(
        val forward: Vec3,
        val right: Vec3,
        val up: Vec3,
    ) {
        /**
         * 把 Stage 里的点映射一次。
         *
         * @param tier 当前档位（决定梭形粗细）
         * @param eyeStageM 眼睛位置（米，Stage）——透镜原点
         * @param pointStageM 待映射点（米，Stage）
         * @return 映射后的点（米，Stage）；`forward` 退化时原样返回
         */
        fun map(tier: ThrottleTier, eyeStageM: Vec3, pointStageM: Vec3): Vec3 =
            map(ratio(tier), eyeStageM, pointStageM)

        internal fun map(ratio: Float, eyeStageM: Vec3, pointStageM: Vec3): Vec3 {
            val relative = pointStageM - eyeStageM
            val local =
                Vec3(
                    Vec3.dot(relative, right),
                    Vec3.dot(relative, up),
                    Vec3.dot(relative, forward),
                )
            val mapped = mapLocal(ratio, local)
            return eyeStageM + right * mapped.x + up * mapped.y + forward * mapped.z
        }
    }

    /**
     * 由船头方向建坐标系；方向退化（零 / 非有限）时返回 `null`，调用方跳过映射。
     *
     * 选轴规则与罗盘一致：船头不贴近 `UP` 时用 `UP` 当参考轴，否则退回 `RIGHT`，
     * 避免叉乘结果塌成零向量。
     */
    fun frameOf(forwardStage: Vec3): Frame? {
        if (forwardStage.lengthSquared() < MIN_AXIS_LENGTH_SQUARED) return null
        val forward = forwardStage.normalized()
        if (!forward.x.isFinite() || !forward.y.isFinite() || !forward.z.isFinite()) return null
        val reference = if (abs(Vec3.dot(forward, Vec3.UP)) < AXIS_PARALLEL_LIMIT) Vec3.UP else Vec3.RIGHT
        val right = Vec3.cross(reference, forward).normalized()
        if (right.lengthSquared() < MIN_AXIS_LENGTH_SQUARED) return null
        val up = Vec3.cross(forward, right).normalized()
        return Frame(forward = forward, right = right, up = up)
    }

    /** 船头与参考轴"平行"的判定阈值（点积）；再大就用另一根参考轴。 */
    private const val AXIS_PARALLEL_LIMIT = 0.9f

    /**
     * 「贴合外壁」的收束比例：梭外的横向半径钳到 `梭壁 × 0.97`。
     *
     * 不能取 1.0：正好落在壁上会让同一批远端星点挤在一张零厚度的面上，
     * 观感是"一圈硬边"。0.97 留 3% 余量，视觉上仍是"贴着外壁滑"。
     */
    const val HUG_FRACTION = 0.97f

    /** 「有壁」的最小半径（米）：低于它按沿轴出梭处理，避免除零。 */
    private const val MINIMUM_WALL_RADIUS_M = 1e-4f

    /** 横向坐标"算作在轴上"的判据（米）：低于它直接只做纵向缩放。 */
    private const val MINIMUM_TRANSVERSE_M = 1e-6f

    /** 基向量退化的判定阈值（长度平方）。 */
    private const val MIN_AXIS_LENGTH_SQUARED = 1e-12f
}
