package com.spacetraveler.interaction

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** 手球半径（米）：成人手掌半宽，与 `cockpit/GrabAim.HAND_RADIUS_M` 同一口径。 */
const val GRAB_HAND_RADIUS_M: Float = 0.055f

/**
 * 抓握壳的外扩余量（米）：**物体侧**的宽容度。
 *
 * 1 cm 的依据：真机上手指贴到部件表面时，掌心（手球球心）仍在表面外 1–2 cm
 * （掌心在手掌内部）。外扩放在物体侧，手侧半径就不必为了"抓得到"而调大 ——
 * 调大手半径会同时把"从 10 cm 外伸手"也算成贴住（BUG-0305 教训：两个量混一起就调不动）。
 */
const val GRAB_SHELL_SLACK_M: Float = 0.01f

/**
 * 可抓握物体的**凸体近似**（球 / 有朝向的长方体 / 胶囊 / 复合）：手球与它相交即算"贴住"。
 *
 * ## 为什么不用球体一个近似走到底
 *
 * 球体近似对"圆桌 / 摇杆底座"够用，对**细长或扁平**的整件装置就明显不准：
 * 传送门框是 `1.70 × 2.20 × 0.30 m` 的薄框，用半径 0.85 m 的球去近似，
 * 门洞正中、门后 0.8 m 的空中都会被判成"贴住"，站着不动也能把门搬走。
 * 反过来扁平件（桌面）用球近似会让"手悬在桌上方 30 cm"被判进范围。
 *
 * 所以每个部位按自己的实物形状登记一个凸体：球用于近似圆形的部件，
 * 长方体用于有明确长宽厚的装置（门框、桌面、仪表台），胶囊用于细长部件
 * （摇杆杆身、推杆推杆、镜筒），复合用于一件物品要拆几块才裹得住（外框、斜面）。
 *
 * ## 单位口径
 *
 * 全部 Stage 米。长方体用**三个单位轴 + 三个半尺寸**表示（不是四元数）：
 * 抓握判据只需要投影，写成轴向量在 JVM 里可直接测，也避免"局部→世界"转两次。
 */
sealed interface GrabShell {

    /**
     * 球壳：圆心 + 半径（米）。
     *
     * @param centerM 圆心（Stage 米）
     * @param radiusM 半径（米）：部件实物半径，不含手半径
     */
    data class Sphere(val centerM: Vec3, val radiusM: Float) : GrabShell

    /**
     * 长方体壳：中心 + 三个单位轴 + 三个半尺寸（米）。
     *
     * @param centerM 中心（Stage 米）
     * @param rightAxis 局部 `+X` 在世界里的方向（单位向量）
     * @param upAxis 局部 `+Y` 在世界里的方向（单位向量，通常 `+Y`）
     * @param forwardAxis 局部 `+Z` 在世界里的方向（单位向量）
     * @param halfExtentsM 三个半尺寸（米，`x/y/z` 对应上面三个轴）
     */
    data class Box(
        val centerM: Vec3,
        val rightAxis: Vec3,
        val upAxis: Vec3,
        val forwardAxis: Vec3,
        val halfExtentsM: Vec3,
    ) : GrabShell

    /**
     * 胶囊壳：从 [aM] 到 [bM] 的线段 + 半径（米）。
     *
     * 用于**细长部件**：摇杆杆身、速度推杆推杆、望远镜镜筒。用球近似这些部件，
     * 要么球太小（杆头摸得到、杆身摸不到），要么球太大（杆周围一圈空气都算贴着）。
     *
     * @param aM 线段一端（Stage 米）
     * @param bM 线段另一端（Stage 米）
     * @param radiusM 半径（米）：部件实际半径，不含手半径
     */
    data class Capsule(val aM: Vec3, val bM: Vec3, val radiusM: Float) : GrabShell

    /**
     * 圆柱壳：轴线 [axisM] 上从 `centerM − axis·halfHeightM` 到 `centerM + axis·halfHeightM`
     * 的实心圆柱，半径 [radiusM]（米）。
     *
     * 用于**圆盘 + 立柱**这类件：星图白桌（桌面是圆盘、下面是细立柱）、
     * 望远镜支架（三脚架底 + 立柱 + 叉体，三段圆柱拼）。
     *
     * 为什么不能用 [Capsule] 顶替：胶囊两端是半球，半径 0.34 m 的桌面用胶囊近似，
     * 会变成"桌面上方 34 cm 的空气也算贴着"（半球的球冠鼓出去），
     * 那正是这次要清掉的缺陷形态。胶囊的半径不跟着高度收口，圆柱会。
     *
     * @param centerM 圆柱几何中心（Stage 米）
     * @param axisM 轴线方向（单位向量，从底面指向顶面）
     * @param halfHeightM 半高（米）：总高 = 2 × 它
     * @param radiusM 半径（米）：部件实物半径，不含手半径
     */
    data class Cylinder(
        val centerM: Vec3,
        val axisM: Vec3,
        val halfHeightM: Float,
        val radiusM: Float,
    ) : GrabShell

    /**
     * 复合壳：一件物品由多个凸体拼成（仪表台 = 台面 + 屏幕斜面；舷窗外框 = 四段）。
     *
     * 判据取**所有子壳的最近距离** —— 手贴到任何一个子壳就算贴到这件物品。
     * 空列表视为"没有可抓区域"（返回 [Float.MAX_VALUE]），宁可抓不到，不要乱抓。
     *
     * @param shells 子壳（1–N 个，坐标系与判据一致：Stage 米）
     */
    data class Compound(val shells: List<GrabShell>) : GrabShell

    /**
     * 手球球心到本壳**表面**的距离（米）。
     *
     * @param handM 手球球心（Stage 米）
     * @return `0` = 手已经贴住或穿进去；否则是还差多远
     */
    fun gapM(handM: Vec3): Float =
        when (this) {
            is Sphere -> sphereGapM(this, handM)
            is Box -> boxGapM(this, handM)
            is Capsule -> capsuleGapM(this, handM)
            is Cylinder -> cylinderGapM(this, handM)
            is Compound -> shells.minOfOrNull { it.gapM(handM) } ?: Float.MAX_VALUE
        }

    /**
     * 手球是否与本壳相交（含外扩 [GRAB_SHELL_SLACK_M]）。
     *
     * @param handM 手球球心（Stage 米）
     * @param handRadiusM 手球半径（米）
     * @return `true` = 算作"贴住"，可以起抓
     */
    fun touches(handM: Vec3, handRadiusM: Float = GRAB_HAND_RADIUS_M): Boolean =
        gapM(handM) <= handRadiusM + GRAB_SHELL_SLACK_M

    /**
     * 以 [aroundM] 为心的**外接球半径**（米）：这一整套壳最远伸到多远。
     *
     * 存在理由：调试通道的"射线对准抓握点"仍要一个球（`aimedAtGrabPoint`），
     * 而壳本身不是球。用它换算，就不会在改成壳之后让调试射线悄悄失效。
     *
     * @param aroundM 球心（Stage 米；调用方传抓握点）
     * @return 半径（米）；退化壳按 `0` 计（不放大判定范围）
     */
    fun boundingRadiusM(aroundM: Vec3): Float =
        when (this) {
            is Sphere -> aroundM.distanceTo(centerM) + radiusM
            is Box -> aroundM.distanceTo(centerM) + halfExtentsM.length()
            is Capsule ->
                max(aroundM.distanceTo(aM), aroundM.distanceTo(bM)) + radiusM
            is Cylinder ->
                aroundM.distanceTo(centerM) + sqrt(halfHeightM * halfHeightM + radiusM * radiusM)
            is Compound -> shells.maxOfOrNull { it.boundingRadiusM(aroundM) } ?: 0f
        }

    /**
     * 把壳按四元数 [rotation]（壳所在局部 → 世界）转过去。
     *
     * 存在理由：抓握中的整件可以**跟手腕转**（用户 2026-12-08 补充需求，1° 步进），
     * 转过之后同一件东西的长边可能已经横在别的方向上。壳只平移不旋转的话，
     * 玩家转到 90° 就会"看得见的部分抓不到、空气里反而抓得到"。
     *
     * 球只需转圆心（半径旋转不变）；长方体要把三个轴一起转（否则盒子留在旧朝向）；
     * 胶囊两端点一起转即可（线段跟着走）。
     *
     * @param rotation 局部 → 世界（单位四元数；非单位会拉长轴，调用方负责归一）
     */
    fun rotatedBy(rotation: FlightQuat): GrabShell =
        when (this) {
            is Sphere -> copy(centerM = rotation.rotate(centerM))
            is Box ->
                copy(
                    centerM = rotation.rotate(centerM),
                    rightAxis = rotation.rotate(rightAxis),
                    upAxis = rotation.rotate(upAxis),
                    forwardAxis = rotation.rotate(forwardAxis),
                )
            is Capsule -> copy(aM = rotation.rotate(aM), bM = rotation.rotate(bM))
            is Cylinder -> copy(centerM = rotation.rotate(centerM), axisM = rotation.rotate(axisM))
            is Compound -> copy(shells = shells.map { it.rotatedBy(rotation) })
        }

    /**
     * 把壳按位移 [offsetM]（米）整体平移。
     *
     * 存在理由：各模块的表里登记的是**模块局部**尺寸（地板为 `y = 0` 的装配根坐标），
     * 而判定要世界坐标；先 [rotatedBy] 再平移，一次不漏。
     *
     * @param offsetM 位移（Stage 米）
     */
    fun translatedBy(offsetM: Vec3): GrabShell =
        when (this) {
            is Sphere -> copy(centerM = centerM + offsetM)
            is Box -> copy(centerM = centerM + offsetM)
            is Capsule -> copy(aM = aM + offsetM, bM = bM + offsetM)
            is Cylinder -> copy(centerM = centerM + offsetM)
            is Compound -> copy(shells = shells.map { it.translatedBy(offsetM) })
        }
}

/** 球壳：`max(|p − c| − r, 0)`。 */
private fun sphereGapM(shell: GrabShell.Sphere, handM: Vec3): Float {
    if (!shell.radiusM.isFinite() || shell.radiusM <= 0f) return Float.MAX_VALUE
    val distance = (handM - shell.centerM).length()
    return max(distance - shell.radiusM, 0f)
}

/**
 * 长方体壳：三轴各减半尺寸、负值截到 0，再求模 —— 得到"离最近的表面／棱／角还有多远"。
 *
 * 轴退化（长度平方过小）时判不出，返回 [Float.MAX_VALUE]（宁可抓不到，不要乱抓）。
 */
private fun boxGapM(shell: GrabShell.Box, handM: Vec3): Float {
    val right = shell.rightAxis
    val up = shell.upAxis
    val forward = shell.forwardAxis
    if (right.lengthSquared() < MIN_AXIS_LENGTH_SQUARED ||
        up.lengthSquared() < MIN_AXIS_LENGTH_SQUARED ||
        forward.lengthSquared() < MIN_AXIS_LENGTH_SQUARED
    ) {
        return Float.MAX_VALUE
    }
    val delta = handM - shell.centerM
    val localX = abs(Vec3.dot(delta, right.normalized())) - shell.halfExtentsM.x
    val localY = abs(Vec3.dot(delta, up.normalized())) - shell.halfExtentsM.y
    val localZ = abs(Vec3.dot(delta, forward.normalized())) - shell.halfExtentsM.z
    val dx = max(localX, 0f)
    val dy = max(localY, 0f)
    val dz = max(localZ, 0f)
    return sqrt(dx * dx + dy * dy + dz * dz)
}

/**
 * 胶囊壳：手球球心到**线段**的距离再减半径。
 *
 * 线段退化（两端重合）时按球处理 —— 那正是"没有方向的部件"，不是坏数据。
 */
private fun capsuleGapM(shell: GrabShell.Capsule, handM: Vec3): Float {
    if (!shell.radiusM.isFinite() || shell.radiusM <= 0f) return Float.MAX_VALUE
    val axis = shell.bM - shell.aM
    val axisLengthSquared = axis.lengthSquared()
    val t =
        if (axisLengthSquared < MIN_AXIS_LENGTH_SQUARED) {
            0f
        } else {
            (Vec3.dot(handM - shell.aM, axis) / axisLengthSquared).coerceIn(0f, 1f)
        }
    return max(handM.distanceTo(shell.aM + axis * t) - shell.radiusM, 0f)
}

/** 轴长度平方下限（0.1 mm 的平方）：更短说明姿态还没算出来。 */
private const val MIN_AXIS_LENGTH_SQUARED: Float = 1e-4f * 1e-4f

/**
 * 圆柱壳：**带端盖**的实心圆柱 SDF。
 *
 * ```
 * axial  = |dot(p − c, a)| − h        // 超出两端的高度，轴内为负
 * radial = |(p − c) − a·dot(p − c, a)| − r   // 超出侧面的距离，柱内为负
 * gap    = |(max(axial, 0), max(radial, 0))|
 * ```
 *
 * 两个分量各自截到 0 再求模，所以"从侧面上方掠过"与"从顶端正上方压下"得到的都是
 * 真实的最近距离；把任一分量当成整体（例如只用径向距离）会把端盖外的一整圈也算进来。
 *
 * 轴线退化（长度平方过小）时判不出，返回 [Float.MAX_VALUE]（宁可抓不到，不要乱抓）。
 */
private fun cylinderGapM(shell: GrabShell.Cylinder, handM: Vec3): Float {
    if (!shell.radiusM.isFinite() || shell.radiusM <= 0f) return Float.MAX_VALUE
    if (!shell.halfHeightM.isFinite() || shell.halfHeightM <= 0f) return Float.MAX_VALUE
    if (shell.axisM.lengthSquared() < MIN_AXIS_LENGTH_SQUARED) return Float.MAX_VALUE
    val axis = shell.axisM.normalized()
    val delta = handM - shell.centerM
    val axial = abs(Vec3.dot(delta, axis))
    val radial = (delta - axis * Vec3.dot(delta, axis)).length()
    val outAxial = max(axial - shell.halfHeightM, 0f)
    val outRadial = max(radial - shell.radiusM, 0f)
    return sqrt(outAxial * outAxial + outRadial * outRadial)
}
