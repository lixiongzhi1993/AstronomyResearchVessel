package com.spacetraveler.surface

import com.spacetraveler.math.HorizontalPoint
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 贴地影子的**形状与浓度**：被投影物骨架 → 地面上一组 2D 胶囊（纯函数，不碰 SDK）。
 *
 * ## 为什么不是"一个椭圆"
 *
 * 椭圆只能表达"一坨"。飞船的俯视轮廓是机身（长轴）＋翼展（横向）＋两台引擎，
 * 人偶是躯干＋两条腿 —— 用椭圆画出来是一摊圆斑，读者认不出是谁的影子。
 * 这里改成**骨架子集**：每根骨头是一条 3D 圆柱（相对接地点），沿太阳方向投到地面
 * 就是一条 2D 胶囊；取所有胶囊的**并集**，轮廓就跟着物体走（含两翼之间、两腿之间的缺口）。
 *
 * ## 投影口径（这是唯一允许的算式）
 *
 * 骨架点 `P = (x, y, z)`（物体局部系，米；+Y 向上、+X 为长轴、+Z 为右方）先在水平面内
 * 按长轴方向转到 Stage，再沿**背太阳**方向按高度平移：
 *
 * ```
 * shiftM = min(MAX_HEIGHT_SHIFT_M, (heightM + y) / tan(太阳仰角))
 * stageXZ = anchor + rotate(x, z) + shiftM × (−normalize(sunStageXZ))
 * ```
 *
 * 高度不同 ⇒ 平移不同 ⇒ 低太阳时影子会**拉长**，这正是原椭圆模型用 `1/sin` 逼近的那件事，
 * 现在由几何本身给出，不再是拟合系数。
 *
 * ## 浓度
 *
 * 顶点 alpha = `MAX_OPACITY × 仰角斜坡 × 轮廓覆盖度`；屏幕结果是 `地形 × (1 − α)`，
 * 纯压暗、不盖纹理（渲染口径见 `GroundShadowDisc`）。
 */
object GroundShadow {

    /**
     * 影子最浓处的不透明度上限。
     *
     * 地形着色器把受光拆成环境 0.30 + 直射 0.70（见 `terrainChunk.glsl`），
     * 完全挡住直射时剩 `0.30 / (0.30 + 0.70) = 0.30`，即最多压暗 70%；
     * 取 0.62 留一点余量，避免影子边缘看起来像"地上破了个洞"。
     */
    const val MAX_OPACITY = 0.62f

    /** 太阳上分量低于它（≈2°）就整块不画：地形已进暮光，黑影会读成"地上一摊脏东西"。 */
    const val MIN_SUN_UP = 0.035

    /** 达到它就满浓度（≈20°）的上分量；`MIN_SUN_UP` 到它之间线性升浓。 */
    const val FULL_OPACITY_SUN_UP = 0.34

    /**
     * 单个骨架点因高度产生的水平平移上限（米）。
     *
     * 2° 太阳下 6 m 高的船体理论上要平移 171 m，那已经跑出地形流式边界外；
     * 截到 40 m（与流式覆盖半径同量级）后，影子会"贴边拉长"而不是整块消失。
     */
    const val MAX_HEIGHT_SHIFT_M = 40.0

    /**
     * 影子盘抬高量（米，Stage Y）。
     *
     * 贴地薄片与地形共面会 z-fighting；3 cm 在 1.65 m 眼高下看不出来，
     * 但足以让深度测试稳定通过（上坡时也不会被咬掉一块）。
     */
    const val GROUND_OFFSET_M = 0.03f

    /** 除零保护：`1 − sin²` 在正午会算成 0，tan 就会变成无穷。 */
    private const val MIN_TAN_DENOMINATOR = 1e-6

    /** 水平分量为 0（太阳在天顶）时的退化方向：取 +X，平移量本来就接近 0。 */
    private const val MIN_HORIZONTAL = 1e-9

    /**
     * 骨架的一段：一条 3D 圆柱（两端点 + 半径，米）。
     *
     * 坐标是**被投影物的局部系**：原点在接地点，+Y 向上，+X 为长轴（机头 / 面朝方向），
     * +Z 为右方。圆柱不区分"带盖"，投影后只是两点的胶囊。
     */
    data class Bone(
        /** A 端（局部，米）。 */
        val axM: Double,
        /** A 端高度（局部，米；从接地点向上为正）。 */
        val ayM: Double,
        /** A 端（局部，米，右方）。 */
        val azM: Double,
        /** B 端（局部，米）。 */
        val bxM: Double,
        /** B 端高度（局部，米）。 */
        val byM: Double,
        /** B 端（局部，米，右方）。 */
        val bzM: Double,
        /** 圆柱半径（米）：投影后就是胶囊的半径，也决定"看起来多粗"。 */
        val radiusM: Double,
    )

    /** 投影到地面后的 2D 胶囊（Stage 水平坐标，米）。 */
    data class Capsule(
        /** A 端（米，Stage X）。 */
        val axM: Double,
        /** A 端（米，Stage Z）。 */
        val azM: Double,
        /** B 端（米，Stage X）。 */
        val bxM: Double,
        /** B 端（米，Stage Z）。 */
        val bzM: Double,
        /** 半径（米）。 */
        val radiusM: Double,
    )

    /**
     * 一帧影子的完整描述：胶囊并集 + 浓度 + 包住它的水平矩形。
     *
     * 矩形含半影宽度，调用方可以直接拿它铺采样网格，不用再猜边界。
     */
    data class Shape(
        /** 所有胶囊（Stage 水平坐标，米）；空 = 没东西可画。 */
        val capsules: List<Capsule>,
        /** 中心浓度（0–1，已含仰角斜坡）。 */
        val opacity: Float,
        /** 半影宽度（米）：轮廓外这个距离内由 1 平滑降到 0。 */
        val penumbraM: Double,
        /** 覆盖矩形的最小 X（米，Stage）。 */
        val minXM: Double,
        /** 覆盖矩形的最大 X（米，Stage）。 */
        val maxXM: Double,
        /** 覆盖矩形的最小 Z（米，Stage）。 */
        val minZM: Double,
        /** 覆盖矩形的最大 Z（米，Stage）。 */
        val maxZM: Double,
    )

    /**
     * 把骨架投到地面上。
     *
     * @param anchor 被投影物的接地点（米，Stage 水平坐标）
     * @param heightM 骨架原点相对地面的抬升（米）：飞船悬在腿上有离地量时填它，人偶填 0
     * @param bones 骨架（局部系，见 [Bone]）；空列表 ⇒ 返回 `null`
     * @param axisX 长轴在 Stage 水平面内的方向（单位向量 X 分量）；非单位向量会被归一
     * @param axisZ 长轴方向（单位向量 Z 分量）
     * @param sunStageX 太阳方向（指向太阳，Stage 系）的 X 分量；只有水平部分参与平移
     * @param sunStageZ 同上，Z 分量
     * @param sunUp 太阳方向的上分量（= sin 仰角，0–1）
     * @param penumbraM 半影宽度（米）；非有限或 ≤0 时按 0.05 m 处理
     * @return 影子形状；太阳低于 [MIN_SUN_UP]、输入非有限、骨架退化时返回 `null`（本帧不画）
     */
    fun shapeOf(
        anchor: HorizontalPoint,
        heightM: Double,
        bones: List<Bone>,
        axisX: Double,
        axisZ: Double,
        sunStageX: Double,
        sunStageZ: Double,
        sunUp: Double,
        penumbraM: Double,
    ): Shape? {
        if (!sunUp.isFinite() || sunUp < MIN_SUN_UP) return null
        if (!heightM.isFinite()) return null
        if (!anchor.xM.isFinite() || !anchor.zM.isFinite()) return null
        if (bones.isEmpty()) return null

        val sinUp = sunUp.coerceIn(0.0, 1.0)
        val tanUp = sinUp / sqrt(max(MIN_TAN_DENOMINATOR, 1.0 - sinUp * sinUp))
        val perMeterShift = 1.0 / max(tanUp, MIN_TAN_DENOMINATOR)

        // 影子落在**背太阳**一侧：太阳在 +X 时影子朝 −X
        val horizontal = hypot(sunStageX, sunStageZ)
        val awayX = if (horizontal < MIN_HORIZONTAL) 1.0 else -sunStageX / horizontal
        val awayZ = if (horizontal < MIN_HORIZONTAL) 0.0 else -sunStageZ / horizontal

        // 长轴方向归一（调用方可能给未归一化的近似值）
        val axisLength = hypot(axisX, axisZ)
        val ux = if (axisLength < MIN_HORIZONTAL) 1.0 else axisX / axisLength
        val uz = if (axisLength < MIN_HORIZONTAL) 0.0 else axisZ / axisLength
        // 右方 = 长轴在水平面内顺时针转 90°：以 +Y 为上看是 (uz, −ux)，
        // 取 (−uz, ux) 让 +Z 落在右手侧（与 Stage 右手系一致，见 coding-standards）。
        val rx = -uz
        val rz = ux

        val penumbra = if (penumbraM.isFinite() && penumbraM > 0.0) penumbraM else 0.05

        val capsules = ArrayList<Capsule>(bones.size)
        var minX = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var minZ = Double.MAX_VALUE
        var maxZ = -Double.MAX_VALUE

        for (bone in bones) {
            val a = project(anchor, heightM, bone.axM, bone.ayM, bone.azM, ux, uz, rx, rz, awayX, awayZ, perMeterShift)
            val b = project(anchor, heightM, bone.bxM, bone.byM, bone.bzM, ux, uz, rx, rz, awayX, awayZ, perMeterShift)
            if (a == null || b == null) return null
            val radius = bone.radiusM
            if (!radius.isFinite() || radius <= 0.0) return null
            capsules.add(Capsule(a[0], a[1], b[0], b[1], radius))
            val reach = radius + penumbra
            for ((x, z) in listOf(a, b)) {
                minX = min(minX, x - reach)
                maxX = max(maxX, x + reach)
                minZ = min(minZ, z - reach)
                maxZ = max(maxZ, z + reach)
            }
        }

        return Shape(
            capsules = capsules,
            opacity = MAX_OPACITY * opacityRamp(sinUp),
            penumbraM = penumbra,
            minXM = minX,
            maxXM = maxX,
            minZM = minZ,
            maxZM = maxZ,
        )
    }

    /**
     * 一点被影子盖住的程度（0 = 完全在影子外，1 = 在伞影里）。
     *
     * 取所有胶囊的最大值：并集的覆盖度就是"被任意一根骨头盖住"。
     * 半影段用 smoothstep，边界不会出现硬台阶。
     *
     * @param xM 点（米，Stage X）
     * @param zM 点（米，Stage Z）
     * @return 0–1；输入非有限时返回 0
     */
    fun coverageAt(shape: Shape, xM: Double, zM: Double): Float {
        if (!xM.isFinite() || !zM.isFinite()) return 0f
        var best = 0.0
        val penumbra = max(shape.penumbraM, MIN_TAN_DENOMINATOR)
        for (capsule in shape.capsules) {
            val distance = distanceToSegment(xM, zM, capsule.axM, capsule.azM, capsule.bxM, capsule.bzM)
            if (distance >= capsule.radiusM + penumbra) continue
            val share = if (distance <= capsule.radiusM) {
                1.0
            } else {
                val t = 1.0 - (distance - capsule.radiusM) / penumbra
                t * t * (3.0 - 2.0 * t)
            }
            if (share > best) best = share
            if (best >= 1.0) return 1f
        }
        return best.toFloat()
    }

    /**
     * 仰角斜坡：`MIN_SUN_UP` 处 0，`FULL_OPACITY_SUN_UP` 处 1，中间 smoothstep。
     *
     * @param sinUp 太阳方向的上分量（sin 仰角）
     * @return 0–1 的系数（乘在 [MAX_OPACITY] 上）
     */
    fun opacityRamp(sinUp: Double): Float {
        val span = FULL_OPACITY_SUN_UP - MIN_SUN_UP
        if (span <= 0.0) return if (sinUp >= FULL_OPACITY_SUN_UP) 1f else 0f
        val position = ((sinUp - MIN_SUN_UP) / span).coerceIn(0.0, 1.0)
        return (position * position * (3.0 - 2.0 * position)).toFloat()
    }

    /**
     * 骨架点 → 地面点（Stage 水平坐标，米）。
     *
     * @return `[stageX, stageZ]`；输入非有限时返回 `null`
     */
    private fun project(
        anchor: HorizontalPoint,
        heightM: Double,
        localX: Double,
        localY: Double,
        localZ: Double,
        ux: Double,
        uz: Double,
        rx: Double,
        rz: Double,
        awayX: Double,
        awayZ: Double,
        perMeterShift: Double,
    ): DoubleArray? {
        if (!localX.isFinite() || !localY.isFinite() || !localZ.isFinite()) return null
        val shift = min(MAX_HEIGHT_SHIFT_M, max(0.0, (heightM + localY) * perMeterShift))
        // 局部 → Stage：长轴方向 × x + 右方 × z
        val stageX = anchor.xM + ux * localX + rx * localZ + awayX * shift
        val stageZ = anchor.zM + uz * localX + rz * localZ + awayZ * shift
        return doubleArrayOf(stageX, stageZ)
    }

    /** 点到线段的最短距离（二维；退化线段退化成点距离）。 */
    private fun distanceToSegment(
        px: Double,
        pz: Double,
        ax: Double,
        az: Double,
        bx: Double,
        bz: Double,
    ): Double {
        val abx = bx - ax
        val abz = bz - az
        val lengthSquared = abx * abx + abz * abz
        if (lengthSquared < MIN_HORIZONTAL) return hypot(px - ax, pz - az)
        val t = (((px - ax) * abx + (pz - az) * abz) / lengthSquared).coerceIn(0.0, 1.0)
        return hypot(px - (ax + abx * t), pz - (az + abz * t))
    }

    /**
     * 人偶的骨架：躯干 + 两条腿 + 头。
     *
     * 尺寸取 1.7 m 身高的人体：肩宽 0.52 m（半 0.26）、躯干厚 ≈ 0.32 m。
     * 正面看是"上粗下分叉"，所以躯干用一根竖直粗胶囊，两腿各一根细胶囊；
     * 腿在 +Z（右方）分开，不随朝向抖动（朝向只影响长轴旋转）。
     *
     * @return 骨架（局部系，原点在脚下；无法画影子的输入不会出现在这里）
     */
    fun avatarBones(): List<Bone> = listOf(
        Bone(
            axM = 0.0, ayM = 1.42, azM = 0.0,
            bxM = 0.0, byM = 0.62, bzM = 0.0,
            radiusM = 0.20,
        ),
        Bone(
            axM = 0.0, ayM = 1.62, azM = 0.0,
            bxM = 0.0, byM = 1.50, bzM = 0.0,
            radiusM = 0.12,
        ),
        Bone(
            axM = 0.0, ayM = 0.70, azM = -0.10,
            bxM = 0.02, byM = 0.02, bzM = -0.11,
            radiusM = 0.10,
        ),
        Bone(
            axM = 0.0, ayM = 0.70, azM = 0.10,
            bxM = 0.02, byM = 0.02, bzM = 0.11,
            radiusM = 0.10,
        ),
    )

    /**
     * 飞船的骨架：机身 + 翼展 + 尾部。
     *
     * 尺寸全部由调用方按 `ShipLandingGear` 的包围盒派生（不在这里写死船体数字），
     * 局部系：+X = 机头、+Z = 右翼、+Y 向上（原点在船体中心）。
     *
     * @param halfLengthM 机身半长（米，沿 +X）
     * @param halfWidthM 翼展半宽（米，沿 +Z）
     * @param halfHeightM 船体半高（米）
     * @return 骨架；任一尺寸非有限或 ≤0 时返回空列表（调用方据此不画影子）
     */
    fun shipBones(halfLengthM: Double, halfWidthM: Double, halfHeightM: Double): List<Bone> {
        if (!halfLengthM.isFinite() || !halfWidthM.isFinite() || !halfHeightM.isFinite()) return emptyList()
        if (halfLengthM <= 0.0 || halfWidthM <= 0.0 || halfHeightM <= 0.0) return emptyList()
        val fuselageRadius = min(halfWidthM, halfLengthM) * 0.20
        val wingRadius = halfWidthM * 0.16
        return listOf(
            // 机身：沿长轴贯穿，略抬起（船腹离地，投影会整体偏向背太阳一侧）
            Bone(
                axM = -halfLengthM * 0.92, ayM = -halfHeightM * 0.35, azM = 0.0,
                bxM = halfLengthM * 0.82, byM = -halfHeightM * 0.35, bzM = 0.0,
                radiusM = fuselageRadius,
            ),
            // 翼展：横向一根，放在重心略后（船的主要横向结构）
            Bone(
                axM = halfLengthM * 0.05, ayM = -halfHeightM * 0.25, azM = -halfWidthM * 0.90,
                bxM = halfLengthM * 0.05, byM = -halfHeightM * 0.25, bzM = halfWidthM * 0.90,
                radiusM = wingRadius,
            ),
            // 尾部：起落架后方较窄，给轮廓一个收口
            Bone(
                axM = -halfLengthM * 0.85, ayM = -halfHeightM * 0.20, azM = 0.0,
                bxM = -halfLengthM * 0.55, byM = -halfHeightM * 0.20, bzM = 0.0,
                radiusM = fuselageRadius * 0.9,
            ),
        )
    }

    /** 判断两个形状在画面上是否"看不出差别"（供适配层节流重建）。 */
    fun shapeAlmostEquals(previous: Shape, next: Shape, positionStepM: Double, opacityStep: Float): Boolean {
        if (abs(previous.opacity - next.opacity) > opacityStep) return false
        if (abs(previous.penumbraM - next.penumbraM) > positionStepM) return false
        if (previous.capsules.size != next.capsules.size) return false
        for (index in previous.capsules.indices) {
            val a = previous.capsules[index]
            val b = next.capsules[index]
            if (abs(a.axM - b.axM) > positionStepM) return false
            if (abs(a.azM - b.azM) > positionStepM) return false
            if (abs(a.bxM - b.bxM) > positionStepM) return false
            if (abs(a.bzM - b.bzM) > positionStepM) return false
            if (abs(a.radiusM - b.radiusM) > positionStepM) return false
        }
        return true
    }
}
