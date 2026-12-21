package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.SystemCruiseState
import com.spacetraveler.navigation.SystemSkyFromCruise
import kotlin.math.sqrt

/**
 * 天体近域**逼停 / 强制降档 / 穿模刷回**的纯函数（降落准备 P0）。
 *
 * ## 与分带的关系
 *
 * - **设计：所有天体类型都允许降落**（恒星 / 行星 / 矮星 / 气巨等）；类型差异只影响后续登陆视觉，
 *   不进「能不能落」的门控。
 * - 本轮碰撞：一律语义平均球壳；主星不进 T3 高度场；行星 T3 解析高度留给后续。
 *
 * ## 强制退超巡：判据是**角径**，不是高度（2026-11-03 改）
 *
 * 负责人给的判据原话：「巡航模式靠近天体到天体占据全部视野时（天体快速放大，
 * 且全部视野指摄像机正视天体中心时天体占据 145 度视野）受到干扰退出巡航锁在低速模式」。
 *
 * 于是判据从"离表面 ≤ 亚光速上限 × 100 s"换成**物理半角 ≥ 72.5°**（145° 全视野的一半）。
 * 为什么角径比高度对：
 *
 * | 同一高度 3,000 km | 地球（R≈6,371 km） | 气巨（R≈70,000 km） |
 * | --- | --- | --- |
 * | 表面高度 | 3,000 km（已经在大气层里） | 3,000 km（还只是云顶上方一点点） |
 * | 物理半角 | 47.6° | 82.4° |
 *
 * 高度门槛要么对小的天体太松、要么对大的太紧；角径门槛对每个天体都等价于
 * "它在我视野里占满了" —— 这正是产品的表述，也与 `SurfaceBand` 的分带语言一致。
 *
 * ## 为什么还要一个"重新解锁"角（回滞）
 *
 * 退出与解锁用同一个角度会让规则自相矛盾：刚被踢出超巡的这一帧就满足"可以升档"，
 * 玩家一次推杆就抵消了干扰。所以升档锁在退出角上**锁存**，要退到
 * [CRUISE_REARM_HALF_ANGLE_DEG] 才解除 —— 那个值取的是
 * `SurfaceBandSpec.T1_T2_BOUNDARY_DEG`（60°），不是新造的魔法数：
 * 意思是"天体已经不再是球面代理那种铺满视野的状态了"。
 */
object SurfaceProximity {

    /** 1 AU 多少千米。数值唯一来源是 [com.spacetraveler.math.AstronomicalUnit]（ADR-0025）。 */
    const val KM_PER_AU = com.spacetraveler.math.AstronomicalUnit.KM_PER_AU

    /**
     * 1 AU 的米数。
     *
     * 近域碰撞（`SurfaceContact`）与刷回都要在米制下算，而船位存成 AU；
     * 两处各写一个 `1.495978707e11` 会因四舍五入让"离地 5 m"偏几十米。
     * 由 [KM_PER_AU] 派生，只此一处；`universe` 一侧直接用
     * `AstronomicalUnit.METERS_PER_AU`，不再为了一个常量依赖本包。
     */
    const val METERS_PER_AU = KM_PER_AU * 1_000.0

    /**
     * 退出超巡的物理半角（度）：**72.5°**（= 负责人给的 145° 全视野的一半）。
     *
     * 对应的表面高度是 `R × (1/sin72.5° − 1) = 0.0488 R`：
     * 地球约 311 km（已经进热层）、气巨约 3,400 km（云顶上方）。都与天体尺寸成比例，
     * 所以不会出现"小行星还没看见就被踢出来"这种失衡。
     */
    const val CRUISE_EXIT_HALF_ANGLE_DEG = 72.5

    /**
     * 解除"升档已锁"的物理半角（度）：**60°**。
     *
     * 直接取 `SurfaceBandSpec.T1_T2_BOUNDARY_DEG`：越过它就说明天体已经从
     * "铺满视野"退回到"能看见整颗球"的尺度。回滞宽度 12.5° 是有意偏大的 ——
     * 退出那一帧玩家通常还在往里冲，门槛太松会变成"推一下就回去了"。
     */
    const val CRUISE_REARM_HALF_ANGLE_DEG = 60.0

    /** [CRUISE_EXIT_HALF_ANGLE_DEG] 的弧度（比较一律用弧度，避免逐次换算的末位误差）。 */
    val CRUISE_EXIT_HALF_ANGLE_RAD: Double = Math.toRadians(CRUISE_EXIT_HALF_ANGLE_DEG)

    /** [CRUISE_REARM_HALF_ANGLE_DEG] 的弧度。 */
    val CRUISE_REARM_HALF_ANGLE_RAD: Double = Math.toRadians(CRUISE_REARM_HALF_ANGLE_DEG)

    /**
     * **逃逸锥全角（度）**：背对天体时允许重新升档的朝向范围。
     *
     * 产品要求（2026-11-03）："在天体干扰范围内，背对星体，中间区域 60 度范围内的朝向
     * 允许启动无限加速引擎"。`60°` 是**全角**，所以半角为 30° —— 锥轴是"背离天体中心"。
     *
     * 为什么必须给这个出口：干扰范围内一律禁升档，玩家贴着地表想走只能靠 200 km/s
     * 慢慢爬出 60° 解锁角（地球约 986 km，要 5 s 以上；大天体更久），
     * 而"背对星体"这个朝向**不可能再撞上去**，允许升档不会带来穿模风险。
     *
     * 锥外仍然完全禁升档 + 强制退超巡：转头面向星球就立刻被压回亚光速。
     */
    const val ESCAPE_CONE_FULL_ANGLE_DEG = 60.0

    /** [ESCAPE_CONE_FULL_ANGLE_DEG] 的半角（弧度）：与船头方向比较用。 */
    val ESCAPE_CONE_HALF_ANGLE_RAD: Double =
        Math.toRadians(ESCAPE_CONE_FULL_ANGLE_DEG / 2.0)

    /** 逃逸锥半角的余弦：`船头 · 背离天体方向 ≥ 它` 即在锥内。 */
    private val ESCAPE_CONE_COS: Double = kotlin.math.cos(ESCAPE_CONE_HALF_ANGLE_RAD)

    /**
     * 语义表面间隙（AU）：刷回时停在 `R + clearance`，避免贴在数学球面上抖。
     *
     * 取 `max(半径×0.1%, 100 km)`：巨星与小行星都够用。
     */
    fun clearanceAu(radiusAu: Double): Double {
        val byRadius = radiusAu * 0.001
        val byFloor = 100.0 / KM_PER_AU
        return maxOf(byRadius, byFloor)
    }

    /**
     * 是否应强制退出超巡（天体物理半角已到 [CRUISE_EXIT_HALF_ANGLE_DEG]）。
     *
     * @param halfAngleRad 天体的**物理**半角（弧度，`asin(R/d)`）。
     *   必须传物理值，不能传 `SkyBody.halfAngleDegrees` —— 后者被截在显示上限 60°，
     *   用它当判据永远到不了 72.5°。
     */
    fun shouldForceSublight(halfAngleRad: Double): Boolean {
        if (!halfAngleRad.isFinite()) return false
        return halfAngleRad >= CRUISE_EXIT_HALF_ANGLE_RAD
    }

    /**
     * 干扰已触发时，是否还要把当前档压到亚光速。
     *
     * ## 为什么不是"只对超巡"
     *
     * 旧组合根写成 `needForce && tier == SUPERCRUISE`：玩家在干扰范围边缘
     * （半角尚 < 72.5°）升到 `JUMP_SYSTEM` 后，系内船位**不再推进**
     * （`advanceSystemCruise` 只积分超巡 / 亚光速），半角卡在升档那一刻；
     * 再往里冲到 ≥ 72.5° 时强制退档分支因档位不是超巡而空转 ——
     * HUD 停在"行星系跃迁"、速度读数不变、恒星钉在前方。
     *
     * 产品判据是"受到干扰退出巡航**锁在低速模式**"，与当前是超巡还是跃迁无关：
     * 只要干扰成立且还没在亚光速，就必须压下来。
     *
     * @param interferenceActive [shouldForceSublight] 已为真
     * @param alreadySublight 当前是否已是亚光速（避免同档空操作）
     */
    fun shouldApplyForcedSublight(
        interferenceActive: Boolean,
        alreadySublight: Boolean,
    ): Boolean = interferenceActive && !alreadySublight

    /**
     * 是否已穿入或贴在间隙内（需要逼停并刷回）。
     *
     * @param surfaceAltitudeAu 离表面高度（AU）
     * @param radiusAu 天体半径（AU）
     */
    fun shouldSnapToSurface(surfaceAltitudeAu: Double, radiusAu: Double): Boolean {
        if (!surfaceAltitudeAu.isFinite() || !(radiusAu > 0.0)) return false
        return surfaceAltitudeAu <= clearanceAu(radiusAu)
    }

    /**
     * **带本帧位移**的安全壳刷回判据（无高度场天体专用，BUG-0201 的结构性修法）。
     *
     * ## 为什么不能直接用 [shouldSnapToSurface]
     *
     * 那个判据是 `离面 ≤ 间隙`（`<=`）。把船刷到 `R + 间隙` 之后，下一帧的离面高度
     * **恰好等于间隙** ⇒ 判据仍然成立 ⇒ 每帧都"刷回"（位置上是空操作）+ 每帧
     * `haltForwardSpeed()` + 每帧打一行"贴到地板"。2026-11-25 在黑洞 `BH-Test` 旁实测：
     * 速度钉在 2.6 km/s、`SURFACE-GATE: 贴到地板` 13 s 内 241 行。
     *
     * 正确的判据只问一句：**这一帧结束时还有没有穿在壳里**。
     *
     * | 情况 | 判 | 理由 |
     * | --- | --- | --- |
     * | 终点严格低于壳面 | 刷回 | 真的撞进去了（含"摆位就摆在壳内"） |
     * | 终点恰好停在壳面上 | **不刷回** | 静止在安全壳外，没有可纠正的量 |
     * | 本帧从壳内飞到壳外 | 不刷回 | 已经在外面，再钳位只是把船按住 |
     *
     * 留在外面的残余风险：一帧位移（亚光速 200 km/s × 16 ms = 3.2 km）远小于
     * `间隙`（≥100 km），所以不会"穿过去"；真正的高速穿越由超巡到干扰壳的钳制
     * （`clampOutsideCruiseShell`）先一步拦住。
     *
     * @param endSurfaceAltitudeAu 本帧**终点**的离面高度（AU）
     * @param radiusAu 天体半径（AU）
     */
    fun shouldSnapToClearanceShell(
        endSurfaceAltitudeAu: Double,
        radiusAu: Double,
    ): Boolean {
        if (!endSurfaceAltitudeAu.isFinite() || !(radiusAu > 0.0)) return false
        return endSurfaceAltitudeAu < clearanceAu(radiusAu) - CLEARANCE_COMPARE_TOLERANCE_AU
    }

    /**
     * 安全壳比较的容差（AU）：1 m。
     *
     * 刷回时目标距离是 `R + clearance`，再减回去只剩浮点末位误差（相对 1e-16 量级，
     * 折成 AU 远小于 1e-12）。取 1 m 既盖住误差，又不会把"其实还差几米"的穿模放过。
     */
    const val CLEARANCE_COMPARE_TOLERANCE_AU: Double = 1.0 / METERS_PER_AU

    /**
     * 是否**禁止升档**（天体干扰范围）。
     *
     * ## 判据与「强制退超巡」同源，但多一个锁存
     *
     * - 未锁存：半角 ≥ [CRUISE_EXIT_HALF_ANGLE_DEG] 就禁止（也就是"该被踢出去的那一帧"）；
     * - 已锁存：要一直禁到半角 **≤** [CRUISE_REARM_HALF_ANGLE_DEG] 为止。
     *
     * 锁存状态由调用方（组合根）保存：本对象是纯函数集合，不持状态，
     * 这样"什么时候锁、什么时候解"能被单测逐帧喂进去。
     *
     * @param halfAngleRad 最近天体的物理半角（弧度）
     * @param latched 上一帧是否已处在"升档已锁"状态
     */
    fun blocksUpshift(halfAngleRad: Double, latched: Boolean): Boolean {
        if (!halfAngleRad.isFinite()) return latched
        return if (latched) {
            halfAngleRad > CRUISE_REARM_HALF_ANGLE_RAD
        } else {
            shouldForceSublight(halfAngleRad)
        }
    }

    /**
     * 船头是否落在**逃逸锥**内（背对天体）。
     *
     * @param headingDotOutward `船头单位方向 · 背离天体中心单位方向`。
     *   只比内积、不解 acos：热循环里每帧一次，`acos` 没有额外信息。
     *   非有限值一律判**不在锥内**（宁可锁住也不要让异常值放开升档）。
     */
    fun isInEscapeCone(headingDotOutward: Double): Boolean {
        if (!headingDotOutward.isFinite()) return false
        return headingDotOutward >= ESCAPE_CONE_COS
    }

    /**
     * `船头 · 背离天体`：给 [isInEscapeCone] 用的内积。
     *
     * ## 坐标系要求（踩过坑）
     *
     * 三个方向参数必须在**同一个坐标系**里：`shipAu` / `bodyCenterAu` 是系内局部坐标（AU），
     * 所以 `heading` 也必须是**系内局部**分量。直接传姿态算出来的天球船头是错的 ——
     * 两者差一个由 `starStageDirection` 决定的旋转，只有主星恰好在天球 −Z 时才碰巧一致
     * （实测：面向行星被判成"背对"，见 BUG-0018）。
     * 生产路径请直接用 [escapeConeDotFromSkyHeading]，它内部完成换算。
     *
     * @param headingX/Y/Z 船头单位方向（**系内局部**坐标）
     * @param shipAu 语义船位（AU，双精度，系内局部）
     * @param bodyCenterAu 天体中心（AU，双精度，系内局部）
     * @return 内积；船位与天体中心重合（长度为 0）时返回 `-∞`（判不在锥内）
     */
    fun escapeConeDot(
        headingX: Double,
        headingY: Double,
        headingZ: Double,
        shipAu: DoubleVec3,
        bodyCenterAu: DoubleVec3,
    ): Double {
        val outX = shipAu.x - bodyCenterAu.x
        val outY = shipAu.y - bodyCenterAu.y
        val outZ = shipAu.z - bodyCenterAu.z
        val length = sqrt(outX * outX + outY * outY + outZ * outZ)
        if (!length.isFinite() || length <= 0.0) return Double.NEGATIVE_INFINITY
        return (headingX * outX + headingY * outY + headingZ * outZ) / length
    }

    /**
     * 用**天球船头**直接判"船头 · 背离天体"：内部先把船头换算成系内局部分量。
     *
     * ## ⚠️ 这里假定船头是"天球"口径（飞行态），贴地时不能用
     *
     * 换算固定走 `SystemSkyFromCruise.localDirectionOf`，等于**假定 `A` 是船体 → 天球**。
     * 贴地（T3 地形在画）时 `A` 已经是船体 → 天体固定系（`R = A⁻¹` 直接摆地形，见 BUG-0148 §10.4），
     * 再套这一层会把竖直分量转掉：2026-12-11 实测船头 60° 压向地面却被判成"背对天体"
     * （BUG-0375）。生产路径因此改走
     * `HeadingFrameBridge.localHeadingOf(...)` + [escapeConeDot]，由组合根按姿态口径分叉。
     *
     * 本函数保留给"确知是飞行态"的调用点与单测（它锁的是星向局部映射本身）。
     *
     * @param skyHeading 船头单位方向（**天球**坐标，来自 `FlightState.headingDirection()`）
     * @param starStageDirection 本系中心天体在天球上的方向（到站船头）
     * @param shipAu 语义船位（AU，双精度，系内局部）
     * @param bodyCenterAu 天体中心（AU，双精度，系内局部）
     * @return 内积，语义与 [escapeConeDot] 相同
     */
    fun escapeConeDotFromSkyHeading(
        skyHeading: Vec3,
        starStageDirection: Vec3,
        shipAu: DoubleVec3,
        bodyCenterAu: DoubleVec3,
    ): Double {
        val local = SystemSkyFromCruise.localDirectionOf(skyHeading, starStageDirection)
        return escapeConeDot(
            headingX = local.x.toDouble(),
            headingY = local.y.toDouble(),
            headingZ = local.z.toDouble(),
            shipAu = shipAu,
            bodyCenterAu = bodyCenterAu,
        )
    }

    /**
     * 本帧**生效的**升档锁。
     *
     * 与 [blocksUpshift] 的区别只有一条：处在逃逸锥内时放行。
     * 锁存状态仍然按 [blocksUpshift] 记（回滞不能因为转身而被重置），
     * 否则"转个身再转回来"就能绕过回滞。
     *
     * @param halfAngleRad 最近天体的物理半角（弧度）
     * @param latched 上一帧按 [blocksUpshift] 判出的锁存值
     * @param escapeCone 是否背对天体（[isInEscapeCone] 的结果）
     */
    fun upshiftLockedThisFrame(
        halfAngleRad: Double,
        latched: Boolean,
        escapeCone: Boolean,
    ): Boolean = blocksUpshift(halfAngleRad, latched) && !escapeCone

    /**
     * 本帧是否仍要**强制退超巡**。
     *
     * 逃逸锥内不压档，否则玩家一升档就会被同一帧的强制退超巡打回来。
     * 真正的触地（贴地刷回）不走这里，由调用方单独判 —— 那是安全行为，与朝向无关。
     *
     * @param interferenceActive [shouldForceSublight] 是否成立
     * @param escapeCone 是否背对天体
     */
    fun shouldForceSublightInCone(
        interferenceActive: Boolean,
        escapeCone: Boolean,
    ): Boolean = interferenceActive && !escapeCone

    /**
     * 多个天体的"最近干扰高度"：取最小值。
     *
     * 主星与行星**同时**能施加干扰（在双星或近距离行星旁飞行时两者都可能命中）。
     * 只用于日志读数；判据本身走半角（见 [shouldForceSublight]），
     * 因为角度对每个天体的尺寸都等价。
     *
     * @param altitudesAu 各天体表面高度（AU）；空列表 = 不在任何系统旁
     * @return 最近的高度（AU）；空列表返回 [Double.POSITIVE_INFINITY]（不锁）
     */
    fun nearestSurfaceAltitudeAu(altitudesAu: List<Double>): Double =
        altitudesAu.minOrNull() ?: Double.POSITIVE_INFINITY

    /**
     * 把船位刷到球心外 `R + clearance` 处（沿当前径向；若在球心则退到 −Z）。
     *
     * @param cruise 当前系内船位（原点=主星）
     * @param bodyLocalAu 天体在系内局部坐标（主星为 ZERO）
     * @param radiusAu 天体半径（AU）
     */
    fun snapOutsideBody(
        cruise: SystemCruiseState,
        bodyLocalAu: Vec3,
        radiusAu: Double,
    ): SystemCruiseState {
        val clearance = clearanceAu(radiusAu)
        return snapToDistanceAu(
            cruise = cruise,
            bodyLocalAu = DoubleVec3(bodyLocalAu.x.toDouble(), bodyLocalAu.y.toDouble(), bodyLocalAu.z.toDouble()),
            targetDistanceAu = radiusAu + clearance,
        )
    }

    /**
     * 把船位刷到距 [bodyLocalAu] 恰好 `targetDistanceAu` 处（沿当前径向；球心处退到 −Z）。
     *
     * ## 为什么单独一个双精度版本
     *
     * 落地碰撞的目标距离是 `表面半径 + 地形高度 + 5 m`，精度要求到米级；
     * 而 [Vec3] 是 Float，1 AU 处的 ULP 约 9 km —— 用 Float 中心点会把"离地 5 m"
     * 变成"离地 9 km ± 9 km"。所以真正的计算走 `DoubleVec3`，
     * [snapOutsideBody] 只是它的旧签名包装。
     *
     * @param cruise 当前系内船位（原点 = 主星）
     * @param bodyLocalAu 天体中心（AU，双精度）
     * @param targetDistanceAu 目标球心距（AU）；非有限或 ≤ 0 时原样返回
     */
    fun snapToDistanceAu(
        cruise: SystemCruiseState,
        bodyLocalAu: DoubleVec3,
        targetDistanceAu: Double,
    ): SystemCruiseState {
        if (!(targetDistanceAu > 0.0) || !targetDistanceAu.isFinite()) return cruise
        val dx = cruise.xAu - bodyLocalAu.x
        val dy = cruise.yAu - bodyLocalAu.y
        val dz = cruise.zAu - bodyLocalAu.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        if (dist >= targetDistanceAu) return cruise
        val (nx, ny, nz) =
            if (dist < 1e-12) {
                Triple(0.0, 0.0, -1.0)
            } else {
                Triple(dx / dist, dy / dist, dz / dist)
            }
        return SystemCruiseState(
            xAu = bodyLocalAu.x + nx * targetDistanceAu,
            yAu = bodyLocalAu.y + ny * targetDistanceAu,
            zAu = bodyLocalAu.z + nz * targetDistanceAu,
        )
    }

    /**
     * 主星在原点时的刷回（等价于 [snapOutsideBody] 且 body=0）。
     */
    fun snapOutsideStar(cruise: SystemCruiseState, starRadiusAu: Double): SystemCruiseState =
        snapOutsideBody(cruise, Vec3.ZERO, starRadiusAu)

    /**
     * [snapOutsideBody] 的**双精度中心点**版本：近域碰撞走这条（见 [snapToDistanceAu]）。
     *
     * @param cruise 当前系内船位
     * @param bodyLocalAu 天体中心（AU，双精度）
     * @param radiusAu 天体最低带半径（AU）
     */
    fun snapOutsideBodyDouble(
        cruise: SystemCruiseState,
        bodyLocalAu: DoubleVec3,
        radiusAu: Double,
    ): SystemCruiseState =
        snapToDistanceAu(cruise, bodyLocalAu, radiusAu + clearanceAu(radiusAu))

    /**
     * 把船位收到"半角恰好等于 [CRUISE_EXIT_HALF_ANGLE_DEG]"的那层壳上。
     *
     * ## 为什么需要它
     *
     * 超巡上限是 200c 量级，一帧（16 ms）可以走掉整个行星系。若只在**跨过去之后**才判
     * "该退出超巡"，飞船会先穿进天体、再被 [snapOutsideBody] 弹出来 —— 观感是"撞了一下"
     * 而不是"被干扰逼停"。有了这层钳制，跨过退出角的那一帧**正好停在壳上**，
     * 接着被强制降档，于是"退出超巡"发生在玩家看得见的那一层。
     *
     * @param cruise 本帧的语义船位（已经推进过）
     * @param bodyLocalAu 天体中心（系内局部坐标）
     * @param radiusAu 天体半径（AU）
     * @return 收到壳上的船位；已经在壳外时原样返回
     */
    fun clampOutsideCruiseShell(
        cruise: SystemCruiseState,
        bodyLocalAu: Vec3,
        radiusAu: Double,
    ): SystemCruiseState =
        clampOutsideCruiseShellDouble(
            cruise = cruise,
            bodyLocalAu = DoubleVec3(bodyLocalAu.x.toDouble(), bodyLocalAu.y.toDouble(), bodyLocalAu.z.toDouble()),
            radiusAu = radiusAu,
        )

    /**
     * [clampOutsideCruiseShell] 的**双精度中心点**版本。
     *
     * 超巡一帧可以跨掉整个行星系，中心点的 Float 误差（1 AU 处 9 km）在退出壳
     * （约 1.05 R）上会被放大成"提前/延后 9 km 被踢出超巡"，而退出那一帧是玩家最注意的
     * 一次切换，所以这里也一律走 Double。
     *
     * @param cruise 本帧的语义船位（已经推进过）
     * @param bodyLocalAu 天体中心（AU，双精度）
     * @param radiusAu 天体半径（AU）
     */
    fun clampOutsideCruiseShellDouble(
        cruise: SystemCruiseState,
        bodyLocalAu: DoubleVec3,
        radiusAu: Double,
    ): SystemCruiseState {
        if (!(radiusAu > 0.0) || !radiusAu.isFinite()) return cruise
        val shellDistance = radiusAu / kotlin.math.sin(CRUISE_EXIT_HALF_ANGLE_RAD)
        if (!shellDistance.isFinite() || shellDistance <= 0.0) return cruise
        return snapToDistanceAu(cruise, bodyLocalAu, shellDistance)
    }
}
